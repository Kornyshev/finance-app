# 002b. Auth Service Deep Dive: полная хронология, ошибки и разбор кода

**Дата:** 2026-03-10
**Шаг плана:** Шаг 1.1 — Auth Service (JWT-аутентификация)
**Тип документа:** Подробный технический разбор (troubleshooting + tutorial + code review)

---

## 1. Пошаговая хронология реализации

### Шаг 1.1.1 — Добавление зависимостей в build.gradle.kts

**Что делал:** Добавил специфичные зависимости auth-service в `services/auth-service/build.gradle.kts`. Общие зависимости (Actuator, Lombok, тесты) уже были объявлены в корневом `build.gradle.kts`.

**Зачем:** Каждый микросервис имеет свой набор зависимостей. Auth Service требует Spring Security, JPA, валидацию, JWT-библиотеку и драйвер PostgreSQL. Другим сервисам (например, market-data) Security может быть не нужна.

**Результат:** Файл `services/auth-service/build.gradle.kts` — 14 строк с 11 зависимостями.

---

### Шаг 1.1.2 — Создание JPA-сущностей (Entity)

**Что делал:** Создал два Java-класса в пакете `entity/`:
- `User.java` — таблица `users` (id, email, passwordHash, firstName, lastName, enabled, timestamps)
- `RefreshToken.java` — таблица `refresh_tokens` (id, userId, token, expiresAt, revoked, createdAt)

**Зачем:** Entity — это Java-представление таблицы в БД. JPA (Hibernate) автоматически маппит поля объекта на колонки таблицы. Вместо написания SQL (`INSERT INTO users (email, password_hash) VALUES (?, ?)`) мы пишем `userRepository.save(user)`.

**Какие аннотации использованы:**
- `@Entity` — помечает класс как JPA-сущность (привязана к таблице)
- `@Table(name = "users")` — явно указывает имя таблицы (без этого Hibernate использовал бы имя класса)
- `@Id` + `@GeneratedValue(strategy = IDENTITY)` — первичный ключ, автоинкремент на стороне БД
- `@Column(nullable = false, unique = true)` — ограничения на колонку
- `@Builder.Default` — значение по умолчанию при использовании паттерна Builder (enabled = true, revoked = false)
- `@CreationTimestamp` / `@UpdateTimestamp` — Hibernate автоматически заполняет при создании/обновлении

**Результат:** Оба файла скомпилировались без ошибок.

---

### Шаг 1.1.3 — Создание Liquibase-миграций

**Что делал:** Создал 3 файла в `src/main/resources/db/changelog/`:
- `db.changelog-master.yaml` — мастер-файл, который перечисляет все миграции
- `001-create-users-table.yaml` — создание таблицы users + индекс на email
- `002-create-refresh-tokens-table.yaml` — создание таблицы refresh_tokens + FK + индексы

**Зачем:** Liquibase — это «Git для базы данных». Каждое изменение схемы описывается в отдельном файле (changeSet). При старте приложения Liquibase проверяет таблицу `databasechangelog` в БД — какие миграции уже применены — и выполняет только новые.

**Аналогия из QA:** Представь, что у тебя есть тестовая среда, которую нужно поднимать с нуля. Вместо ручного создания таблиц ты описываешь все изменения в файлах, и Liquibase применяет их автоматически — как скрипт подготовки тестовых данных, но для структуры БД.

**Команду не выполнял:** Миграции применяются автоматически при старте Spring Boot (настройка `spring.liquibase.change-log` в application.yml).

---

### Шаг 1.1.4 — Создание Repository-интерфейсов

**Что делал:** Создал два интерфейса в пакете `repository/`:
- `UserRepository` — extends `JpaRepository<User, Long>`, методы `findByEmail()`, `existsByEmail()`
- `RefreshTokenRepository` — extends `JpaRepository<RefreshToken, Long>`, методы `findByTokenAndRevokedFalse()`, `revokeAllByUserId()`

**Зачем:** Spring Data JPA автоматически генерирует реализацию репозитория по имени метода. `findByEmail(String email)` → `SELECT * FROM users WHERE email = ?`. Не нужно писать SQL вручную.

**Особенность:** Метод `revokeAllByUserId()` использует кастомный JPQL-запрос через `@Query`, потому что Spring Data не может автоматически сгенерировать UPDATE-запрос из имени метода. Аннотация `@Modifying` обязательна для UPDATE/DELETE-запросов.

---

### Шаг 1.1.5 — Создание DTO (Data Transfer Objects)

**Что делал:** Создал 6 классов в пакете `dto/`:
- **Входные:** `RegisterRequest`, `LoginRequest`, `RefreshTokenRequest`
- **Выходные:** `AuthResponse`, `UserResponse`, `ErrorResponse`

**Зачем:** DTO отделяют внутреннюю модель данных (Entity) от API-контракта. Это важно по нескольким причинам:
1. **Безопасность:** Entity содержит passwordHash — его нельзя возвращать клиенту
2. **Гибкость:** Можно менять структуру БД, не ломая API (и наоборот)
3. **Валидация:** На DTO навешиваются аннотации валидации (@Email, @Size), которые неуместны на Entity

**Аналогия из QA:** DTO — это как контракт API в Swagger/OpenAPI. Он описывает что именно клиент отправляет и получает, независимо от внутренней реализации. В тестировании ты проверяешь API по контракту, не зная как устроена БД.

---

### Шаг 1.1.6 — Создание кастомных исключений и GlobalExceptionHandler

**Что делал:** Создал 4 исключения и 1 обработчик в пакете `exception/`:
- `EmailAlreadyExistsException` → 409 Conflict
- `InvalidCredentialsException` → 401 Unauthorized
- `InvalidTokenException` → 401 Unauthorized
- `UserNotFoundException` → 404 Not Found
- `GlobalExceptionHandler` → `@RestControllerAdvice` перехватывает все исключения

**Зачем:** Без `GlobalExceptionHandler` Spring Boot при любом RuntimeException вернёт клиенту HTML-страницу с stack trace (или JSON с внутренними деталями). Это:
1. Небезопасно (раскрывает внутренности)
2. Неудобно для фронтенда (нестандартный формат)
3. Непредсказуемо (разные ошибки — разные форматы)

С `@RestControllerAdvice` ВСЕ ошибки возвращаются в едином формате `ErrorResponse`:
```json
{
  "status": 409,
  "error": "Conflict",
  "message": "Пользователь с email test@example.com уже существует",
  "timestamp": "2026-03-10T18:00:00"
}
```

**Аналогия из QA:** `GlobalExceptionHandler` — это как централизованный reporter в тестовом фреймворке. Вместо того чтобы каждый тест обрабатывал ошибки по-своему, reporter перехватывает все исключения и форматирует их единообразно.

---

### Шаг 1.1.7 — Создание JwtService

**Что делал:** Создал `JwtService.java` в пакете `service/` — сервис для генерации, валидации и парсинга JWT-токенов.

**Зачем:** Вынесение JWT-логики в отдельный сервис позволяет:
1. Тестировать JWT-логику изолированно (без Spring Security)
2. Переиспользовать в фильтре и в AuthService
3. При необходимости заменить алгоритм подписи (например, с HS256 на RS256) в одном месте

**Ключевые решения:**
- Секрет читается из конфига через `@Value("${jwt.secret}")`
- Access token — JWT с полезной нагрузкой (userId, email)
- Refresh token — UUID (не JWT), потому что его нужно отзывать через БД
- Конструктор принимает параметры напрямую (не через @Autowired), что упрощает тестирование

---

### Шаг 1.1.8 — Создание AuthService

**Что делал:** Создал `AuthService.java` — основная бизнес-логика аутентификации. 4 публичных метода: `register()`, `login()`, `refreshToken()`, `getCurrentUser()`.

**Зачем:** Service-слой содержит бизнес-логику, отделённую от HTTP-деталей (контроллер) и от доступа к данным (репозиторий). Это позволяет тестировать бизнес-логику без поднятия сервера.

**Ключевые решения:**
- `@Transactional` на методах register/login/refreshToken — все операции с БД в одной транзакции. Если что-то упадёт — все изменения откатятся.
- Общий приватный метод `generateTokens()` — DRY-принцип, используется в register, login и refreshToken.
- При логине вызывается `revokeAllByUserId()` — все старые refresh-токены пользователя отзываются. Это значит, что логин с другого устройства «выкинет» предыдущую сессию.

---

### Шаг 1.1.9 — Создание JwtAuthenticationFilter

**Что делал:** Создал `JwtAuthenticationFilter.java` в пакете `config/` — фильтр, который перехватывает каждый HTTP-запрос и проверяет JWT.

**Зачем:** Spring Security работает на основе цепочки фильтров (filter chain). Наш фильтр добавляется ПЕРЕД стандартным `UsernamePasswordAuthenticationFilter` и делает:
1. Извлекает токен из заголовка `Authorization: Bearer <token>`
2. Валидирует JWT (подпись + срок действия)
3. Если валиден — извлекает userId и устанавливает `Authentication` в `SecurityContext`
4. Если невалиден или отсутствует — просто пропускает запрос дальше (без аутентификации)

**Аналогия из QA:** Этот фильтр — как middleware/interceptor в Playwright или RestAssured. Перед каждым запросом проверяются предусловия (есть ли токен?), и если есть — обогащается контекст.

---

### Шаг 1.1.10 — Создание SecurityConfig

**Что делал:** Создал `SecurityConfig.java` — конфигурация Spring Security через `SecurityFilterChain` bean.

**Зачем:** Определяет правила безопасности:
- Какие эндпоинты публичные (не требуют JWT)
- Какие требуют аутентификации
- Где в цепочке стоит наш JWT-фильтр
- Что возвращать при ошибках аутентификации/авторизации

**Здесь возникла главная проблема сессии** — подробности в разделе 2.

---

### Шаг 1.1.11 — Создание AuthController

**Что делал:** Создал `AuthController.java` — REST-контроллер с 4 эндпоинтами.

**Зачем:** Контроллер — это «входная точка» HTTP-запросов. Он:
1. Принимает HTTP-запрос
2. Десериализует JSON в DTO
3. Валидирует входные данные (@Valid)
4. Вызывает сервис
5. Возвращает HTTP-ответ с правильным статус-кодом

**Ключевой момент:** В методе `me()` userId извлекается из `Authentication.getPrincipal()`, который был установлен нашим `JwtAuthenticationFilter`. Контроллер НЕ знает про JWT напрямую — он получает уже готовый userId.

---

### Шаг 1.1.12 — Настройка application.yml с профилями

**Что делал:** Обновил `application.yml` — добавил 3 Spring-профиля (local, docker, test), JWT-конфигурацию и Actuator-настройки.

**Зачем:** Разные окружения требуют разных настроек:
- `local` — БД на localhost:5441, show-sql=true для отладки
- `docker` — БД на auth-db:5432 (внутри Docker-сети)
- `test` — H2 in-memory (для unit-тестов, без Docker)

---

### Шаг 1.1.13 — Создание unit-тестов

**Что делал:** Создал 2 тестовых класса:
- `JwtServiceTest.java` — 10 тестов (генерация, валидация, парсинг JWT)
- `AuthServiceTest.java` — 11 тестов (register, login, refreshToken, getCurrentUser)

**Команда:** `./gradlew :services:auth-service:test`

**Результат:** 21 тест — все зелёные (BUILD SUCCESSFUL).

---

### Шаг 1.1.14 — Сборка и запуск для ручной проверки

**Что делал:**
1. Собрал проект: `./gradlew :services:auth-service:build`
2. Запустил: `SPRING_PROFILES_ACTIVE=local java -jar services/auth-service/build/libs/auth-service-0.1.0-SNAPSHOT.jar`
3. Проверил все эндпоинты через curl

**Результаты проверки (первый запуск):**

| Эндпоинт | Сценарий | Ожидание | Результат |
|----------|----------|----------|-----------|
| POST /register | Новый пользователь | 201 | 201 |
| POST /login | Верный пароль | 200 | 200 |
| GET /me | С JWT | 200 | 200 |
| POST /refresh | Валидный токен | 200 | 200 |
| POST /login | Неверный пароль | 401 | 401 |
| POST /register | Дублирующий email | 409 | 409 |
| GET /me | **Без JWT** | **401** | **403** |
| /actuator/health | — | 200 | 200 |
| /actuator/prometheus | — | 200 | 200 |

Все тесты прошли, кроме одного — GET /me без JWT возвращал **403 вместо 401**.

---

### Шаг 1.1.15 — Отладка проблемы 403 vs 401 (подробности в разделе 2)

Три попытки исправления, затем обнаружение корневой причины и финальный фикс.

---

### Шаг 1.1.16 — Финальная верификация

**Что делал:** После фикса пересобрал проект и прогнал ВСЕ тесты заново.

**Команда:** `./gradlew :services:auth-service:build` (включает unit-тесты)

**Ручная проверка:** Все 9 сценариев — корректные ответы, включая 401 для GET /me без JWT.

---

## 2. Проблемы и их решения

### Проблема #1 (КРИТИЧЕСКАЯ): GET /me без JWT возвращает 403 вместо 401

#### Текст ошибки

Не было ошибки в логах. Curl показывал:
```
HTTP/1.1 403
Content-Length: 0
(нет Content-Type)
```

Ожидалось:
```
HTTP/1.1 401
Content-Type: application/json;charset=UTF-8
{"status":401,"error":"Unauthorized","message":"Требуется аутентификация"}
```

#### Почему возникла

В Spring Security существует два обработчика ошибок:
- **`authenticationEntryPoint`** — вызывается когда пользователь не аутентифицирован (должен вернуть 401)
- **`accessDeniedHandler`** — вызывается когда пользователь аутентифицирован, но не имеет прав (должен вернуть 403)

**Теоретически** для анонимного запроса (без JWT) Spring Security должен:
1. `AnonymousAuthenticationFilter` → установить `AnonymousAuthenticationToken`
2. `AuthorizationFilter` → проверить `anyRequest().authenticated()` → fail для anonymous
3. `ExceptionTranslationFilter` → поймать `AccessDeniedException` → обнаружить, что auth = anonymous → вызвать `authenticationEntryPoint` (401)

**На практике** в Spring Security 6.4 (Spring Boot 3.4.3) запрос попадал в `accessDeniedHandler`, а не в `authenticationEntryPoint`. Дефолтный `AccessDeniedHandlerImpl` вызывал `response.sendError(403)`, который:
1. Устанавливал статус 403
2. Пытался перенаправить на `/error` (Spring Boot error endpoint)
3. `/error` тоже требовал аутентификации → каскадная ошибка
4. Итоговый ответ: 403 с пустым телом (Content-Length: 0)

Это изменение поведения в Spring Security 6.4+ по сравнению с документацией и предыдущими версиями.

#### Что пробовал

**Попытка 1: Добавить authenticationEntryPoint с sendError(401)**
```java
.exceptionHandling(exceptions -> exceptions
    .authenticationEntryPoint((req, res, ex) -> {
        res.sendError(HttpServletResponse.SC_UNAUTHORIZED);
    }))
```
**Результат:** Всё ещё 403. Причина: `authenticationEntryPoint` вообще не вызывался — запрос шёл через `accessDeniedHandler`.

**Попытка 2: Отключить anonymous-аутентификацию**
```java
.anonymous(AbstractHttpConfigurer::disable)
```
**Результат:** Всё ещё 403. Причина: Без anonymous-аутентификации `Authentication` = null. `ExceptionTranslationFilter` проверяет `isAnonymous(null)` → false → всё равно вызывает `accessDeniedHandler`.

**Попытка 3: Включить anonymous обратно + писать ответ напрямую (не через sendError)**
```java
.authenticationEntryPoint((req, res, ex) -> {
    res.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
    res.setContentType("application/json;charset=UTF-8");
    res.getWriter().write("{...}");
})
```
**Результат:** Всё ещё 403 с пустым телом. Причина: `authenticationEntryPoint` по-прежнему не вызывался — проблема была не в формате ответа, а в маршрутизации.

**Дополнительная проблема с попытками 1-3:** При каждой пересборке запускался новый процесс через `java -jar`, НО старый процесс на порту 8081 не был остановлен. Команда `java -jar` с неверным именем JAR-файла (`auth-service-0.0.1-SNAPSHOT.jar` вместо `auth-service-0.1.0-SNAPSHOT.jar`) завершалась ошибкой `Unable to access jarfile`, и curl продолжал попадать на СТАРЫЙ экземпляр сервиса (без фикса).

#### Что в итоге сработало

Финальное решение: настроить **оба** обработчика — и `authenticationEntryPoint`, и `accessDeniedHandler`:

```java
.exceptionHandling(exceptions -> exceptions
    .authenticationEntryPoint((request, response, authException) -> {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write(
            "{\"status\":401,\"error\":\"Unauthorized\",\"message\":\"...\"}");
    })
    .accessDeniedHandler((request, response, accessDeniedException) -> {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || auth instanceof AnonymousAuthenticationToken) {
            // Неаутентифицированный → 401
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write("{\"status\":401,...}");
        } else {
            // Аутентифицирован, но нет прав → 403
            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write("{\"status\":403,...}");
        }
    }))
```

Плюс: убедились, что СТАРЫЙ процесс на порту 8081 остановлен (`lsof -ti:8081 | xargs kill`), и запустили НОВЫЙ с правильным именем JAR.

#### Как избежать в будущем

1. **Всегда настраивай оба обработчика** (`authenticationEntryPoint` + `accessDeniedHandler`) в SecurityConfig для stateless JWT API.
2. **Всегда убивай старый процесс** перед запуском нового: `lsof -ti:PORT | xargs kill`.
3. **Проверяй имя JAR-файла** — версия может отличаться от ожидаемой (0.1.0 vs 0.0.1).
4. **Пиши ответ напрямую** (`response.setStatus()` + `response.getWriter().write()`) вместо `response.sendError()` — `sendError()` перенаправляет на `/error`, который тоже может быть защищён.

---

### Проблема #2: Имя JAR-файла не совпадало с ожидаемым

#### Суть проблемы
Команда `java -jar services/auth-service/build/libs/auth-service-0.0.1-SNAPSHOT.jar` падала с `Error: Unable to access jarfile`.

#### Корневая причина
Версия проекта определена в корневом `build.gradle.kts` как `version = "0.1.0-SNAPSHOT"`, а не `0.0.1-SNAPSHOT`. Соответственно, JAR-файл назывался `auth-service-0.1.0-SNAPSHOT.jar`.

#### Как обнаружили
```bash
ls services/auth-service/build/libs/
# auth-service-0.1.0-SNAPSHOT-plain.jar
# auth-service-0.1.0-SNAPSHOT.jar
```

#### Как избежать
Использовать glob-паттерн или проверять содержимое директории перед запуском:
```bash
java -jar services/auth-service/build/libs/auth-service-*.jar
# или
ls services/auth-service/build/libs/
```

---

## 3. Как пользоваться Auth Service — полная инструкция

### 3.1. Предварительные требования

- **Java 21** (JDK) — для сборки и запуска
- **Docker** — для PostgreSQL (если не установлен локально)
- **curl** или Postman — для тестирования API

### 3.2. Запуск PostgreSQL через Docker Compose

```bash
# Из корня проекта (finance-app/)
docker compose up -d finance-auth-db

# Проверить что контейнер запущен и healthy:
docker ps --format "table {{.Names}}\t{{.Status}}"
# Ожидаемый вывод:
# finance-auth-db   Up X minutes (healthy)
```

БД доступна на `localhost:5441`, credentials: `postgres/postgres`, БД: `auth_db`.

### 3.3. Сборка проекта

```bash
# Из корня проекта
./gradlew :services:auth-service:build

# Результат: BUILD SUCCESSFUL
# JAR: services/auth-service/build/libs/auth-service-0.1.0-SNAPSHOT.jar
```

Сборка включает компиляцию + unit-тесты. Если тесты падают — сборка прерывается.

### 3.4. Запуск сервиса

```bash
# Вариант 1: локальный запуск (подключение к PostgreSQL на localhost:5441)
SPRING_PROFILES_ACTIVE=local java -jar services/auth-service/build/libs/auth-service-0.1.0-SNAPSHOT.jar

# Вариант 2: запуск через Gradle (удобно для разработки)
SPRING_PROFILES_ACTIVE=local ./gradlew :services:auth-service:bootRun
```

Сервис стартует на порту **8081**. При первом запуске Liquibase автоматически создаст таблицы `users` и `refresh_tokens` в БД.

### 3.5. Проверка что сервис работает

```bash
curl http://localhost:8081/actuator/health
# {"status":"UP"}
```

### 3.6. Полная проверка API — curl-команды с примерами

#### 3.6.1. Регистрация нового пользователя

**Запрос:**
```bash
curl -s -X POST http://localhost:8081/api/v1/auth/register \
  -H "Content-Type: application/json" \
  -d '{
    "email": "john@example.com",
    "password": "mypassword123",
    "firstName": "John",
    "lastName": "Doe"
  }'
```

**Успешный ответ (201 Created):**
```json
{
  "accessToken": "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxIiwiZW1haWwiOiJqb2huQGV4YW1wbGUuY29tIiwiaWF0IjoxNzEwMDkzNjAwLCJleHAiOjE3MTAwOTcyMDB9.xxxxx",
  "refreshToken": "6a301b87-38e7-4795-ad0c-f9680bea5e64",
  "expiresIn": 3600
}
```

**Ошибка — дублирующий email (409 Conflict):**
```json
{
  "status": 409,
  "error": "Conflict",
  "message": "Пользователь с email john@example.com уже существует",
  "timestamp": "2026-03-10T18:00:00"
}
```

**Ошибка — невалидные данные (400 Bad Request):**
```bash
curl -s -X POST http://localhost:8081/api/v1/auth/register \
  -H "Content-Type: application/json" \
  -d '{"email": "not-an-email", "password": "123"}'
```
```json
{
  "status": 400,
  "error": "Validation Error",
  "message": "Ошибка валидации входных данных",
  "timestamp": "2026-03-10T18:00:00",
  "validationErrors": {
    "email": "Некорректный формат email",
    "password": "Пароль должен быть от 6 до 100 символов"
  }
}
```

#### 3.6.2. Логин

**Запрос:**
```bash
curl -s -X POST http://localhost:8081/api/v1/auth/login \
  -H "Content-Type: application/json" \
  -d '{
    "email": "john@example.com",
    "password": "mypassword123"
  }'
```

**Успешный ответ (200 OK):**
```json
{
  "accessToken": "eyJhbGciOiJIUzI1NiJ9...",
  "refreshToken": "20c9524d-4c57-4267-b195-5306e5f2796b",
  "expiresIn": 3600
}
```

**Ошибка — неверный пароль (401 Unauthorized):**
```json
{
  "status": 401,
  "error": "Unauthorized",
  "message": "Неверный email или пароль",
  "timestamp": "2026-03-10T18:00:00"
}
```

**Важно:** При каждом логине все предыдущие refresh-токены пользователя отзываются. Это значит, что логин с нового устройства «выкинет» старую сессию.

#### 3.6.3. Получение профиля текущего пользователя

**Запрос (нужен JWT в заголовке Authorization):**
```bash
# Подставь свой access token из ответа login/register:
ACCESS_TOKEN="eyJhbGciOiJIUzI1NiJ9..."

curl -s http://localhost:8081/api/v1/auth/me \
  -H "Authorization: Bearer $ACCESS_TOKEN"
```

**Успешный ответ (200 OK):**
```json
{
  "id": 1,
  "email": "john@example.com",
  "firstName": "John",
  "lastName": "Doe",
  "createdAt": "2026-03-10T18:00:00.000000"
}
```

**Ошибка — без токена (401 Unauthorized):**
```bash
curl -s http://localhost:8081/api/v1/auth/me
```
```json
{
  "status": 401,
  "error": "Unauthorized",
  "message": "Требуется аутентификация"
}
```

#### 3.6.4. Обновление токена (Refresh)

**Запрос:**
```bash
REFRESH_TOKEN="20c9524d-4c57-4267-b195-5306e5f2796b"

curl -s -X POST http://localhost:8081/api/v1/auth/refresh \
  -H "Content-Type: application/json" \
  -d "{\"refreshToken\": \"$REFRESH_TOKEN\"}"
```

**Успешный ответ (200 OK):**
```json
{
  "accessToken": "eyJhbGciOiJIUzI1NiJ9...(НОВЫЙ)",
  "refreshToken": "6f728bb8-f03c-47dc-968c-f0fc5074b796(НОВЫЙ)",
  "expiresIn": 3600
}
```

**Важно:** Старый refresh-токен отзывается (token rotation). Повторное использование того же refresh-токена вернёт 401.

#### 3.6.5. Мониторинг

```bash
# Health check
curl http://localhost:8081/actuator/health

# Prometheus-метрики (для системы мониторинга)
curl http://localhost:8081/actuator/prometheus | head -5

# Info (базовая информация о приложении)
curl http://localhost:8081/actuator/info
```

#### 3.6.6. Полный E2E сценарий в одном скрипте

```bash
#!/bin/bash
# Полный сценарий: регистрация → логин → профиль → refresh

echo "1. Регистрация"
REGISTER=$(curl -s -X POST http://localhost:8081/api/v1/auth/register \
  -H "Content-Type: application/json" \
  -d '{"email":"e2e@test.com","password":"test123456","firstName":"E2E","lastName":"Test"}')
echo "$REGISTER" | python3 -m json.tool

echo ""
echo "2. Логин"
LOGIN=$(curl -s -X POST http://localhost:8081/api/v1/auth/login \
  -H "Content-Type: application/json" \
  -d '{"email":"e2e@test.com","password":"test123456"}')
echo "$LOGIN" | python3 -m json.tool

# Извлекаем токены
ACCESS=$(echo "$LOGIN" | python3 -c "import sys,json; print(json.load(sys.stdin)['accessToken'])")
REFRESH=$(echo "$LOGIN" | python3 -c "import sys,json; print(json.load(sys.stdin)['refreshToken'])")

echo ""
echo "3. Профиль (GET /me с JWT)"
curl -s http://localhost:8081/api/v1/auth/me \
  -H "Authorization: Bearer $ACCESS" | python3 -m json.tool

echo ""
echo "4. Обновление токена"
curl -s -X POST http://localhost:8081/api/v1/auth/refresh \
  -H "Content-Type: application/json" \
  -d "{\"refreshToken\":\"$REFRESH\"}" | python3 -m json.tool

echo ""
echo "5. Попытка использовать старый refresh (должен быть 401)"
curl -s -X POST http://localhost:8081/api/v1/auth/refresh \
  -H "Content-Type: application/json" \
  -d "{\"refreshToken\":\"$REFRESH\"}" | python3 -m json.tool
```

### 3.7. Как посмотреть данные в БД

```bash
# Подключение к PostgreSQL через psql в Docker-контейнере
docker exec -it finance-auth-db psql -U postgres -d auth_db

# Или с хоста (если psql установлен):
psql -h localhost -p 5441 -U postgres -d auth_db
# Пароль: postgres
```

**Полезные SQL-запросы:**

```sql
-- Посмотреть всех пользователей
SELECT id, email, first_name, last_name, enabled, created_at FROM users;

-- Посмотреть refresh-токены (последние 10)
SELECT id, user_id, token, expires_at, revoked, created_at
FROM refresh_tokens ORDER BY created_at DESC LIMIT 10;

-- Посмотреть активные (не отозванные) refresh-токены
SELECT * FROM refresh_tokens WHERE revoked = false;

-- Посмотреть примененные Liquibase-миграции
SELECT id, filename, dateexecuted, orderexecuted FROM databasechangelog;

-- Количество пользователей
SELECT COUNT(*) FROM users;
```

### 3.8. Как запустить тесты

```bash
# Только unit-тесты auth-service
./gradlew :services:auth-service:test

# С подробным выводом (видны имена тестов)
./gradlew :services:auth-service:test --info

# Запуск конкретного тестового класса
./gradlew :services:auth-service:test --tests "com.financeapp.auth.service.JwtServiceTest"

# Запуск конкретного теста
./gradlew :services:auth-service:test --tests "com.financeapp.auth.service.AuthServiceTest.login_success_returnsTokens"
```

**Тесты используют H2 in-memory** (профиль test), поэтому Docker с PostgreSQL не нужен.

### 3.9. Как посмотреть логи

```bash
# При запуске через java -jar — логи идут в stdout:
SPRING_PROFILES_ACTIVE=local java -jar services/auth-service/build/libs/auth-service-0.1.0-SNAPSHOT.jar

# Перенаправить в файл:
SPRING_PROFILES_ACTIVE=local java -jar services/auth-service/build/libs/auth-service-0.1.0-SNAPSHOT.jar > /tmp/auth-service.log 2>&1 &

# Следить за логами в реальном времени:
tail -f /tmp/auth-service.log

# Важные вещи в логах при старте:
# - "Tomcat started on port 8081" — сервер запущен
# - "Successfully acquired change log lock" — Liquibase начала работу
# - "ChangeSet ... ran successfully" — миграция применена
# - "Using generated security password" — предупреждение от Spring Security (можно игнорировать)
```

---

## 4. Структура кода с пояснениями

### 4.1. Общая структура пакетов

```
com.financeapp.auth/
├── AuthServiceApplication.java    ← Точка входа (main class)
├── config/                        ← Конфигурация (Security, фильтры)
│   ├── JwtAuthenticationFilter.java
│   └── SecurityConfig.java
├── controller/                    ← REST-эндпоинты (HTTP-слой)
│   └── AuthController.java
├── dto/                           ← Data Transfer Objects (входные/выходные данные API)
│   ├── AuthResponse.java
│   ├── ErrorResponse.java
│   ├── LoginRequest.java
│   ├── RefreshTokenRequest.java
│   ├── RegisterRequest.java
│   └── UserResponse.java
├── entity/                        ← JPA-сущности (маппинг на таблицы БД)
│   ├── RefreshToken.java
│   └── User.java
├── exception/                     ← Кастомные исключения + глобальный обработчик
│   ├── EmailAlreadyExistsException.java
│   ├── GlobalExceptionHandler.java
│   ├── InvalidCredentialsException.java
│   ├── InvalidTokenException.java
│   └── UserNotFoundException.java
├── repository/                    ← Доступ к данным (Spring Data JPA)
│   ├── RefreshTokenRepository.java
│   └── UserRepository.java
└── service/                       ← Бизнес-логика
    ├── AuthService.java
    └── JwtService.java
```

### 4.2. Поток данных (data flow)

**Запрос регистрации:**
```
HTTP POST /api/v1/auth/register
    │
    ▼
[JwtAuthenticationFilter]  — нет токена, пропускаем
    │
    ▼
[SecurityConfig]  — /register в списке permitAll → пропускаем
    │
    ▼
[AuthController.register()]  — @Valid проверяет RegisterRequest
    │                           (если невалидный → MethodArgumentNotValidException → GlobalExceptionHandler → 400)
    ▼
[AuthService.register()]  — проверяет email, хеширует пароль, сохраняет в БД, генерирует токены
    │
    ├──→ [UserRepository.existsByEmail()]  — SQL: SELECT EXISTS(... WHERE email = ?)
    ├──→ [PasswordEncoder.encode()]  — BCrypt хеширование
    ├──→ [UserRepository.save()]  — SQL: INSERT INTO users (...)
    ├──→ [JwtService.generateAccessToken()]  — создаёт JWT
    ├──→ [JwtService.generateRefreshToken()]  — создаёт UUID
    └──→ [RefreshTokenRepository.save()]  — SQL: INSERT INTO refresh_tokens (...)
    │
    ▼
HTTP 201 Created + AuthResponse (accessToken, refreshToken, expiresIn)
```

**Запрос GET /me с JWT:**
```
HTTP GET /api/v1/auth/me (Authorization: Bearer eyJ...)
    │
    ▼
[JwtAuthenticationFilter]  — извлекает токен, валидирует, устанавливает userId в SecurityContext
    │
    ▼
[SecurityConfig]  — /me требует authenticated() → SecurityContext содержит userId → OK
    │
    ▼
[AuthController.me()]  — извлекает userId из Authentication.getPrincipal()
    │
    ▼
[AuthService.getCurrentUser()]  — ищет пользователя по userId
    │
    └──→ [UserRepository.findById()]  — SQL: SELECT * FROM users WHERE id = ?
    │
    ▼
HTTP 200 OK + UserResponse (id, email, firstName, lastName, createdAt)
```

### 4.3. Разбор каждого класса

#### AuthServiceApplication.java
```java
@SpringBootApplication
public class AuthServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(AuthServiceApplication.class, args);
    }
}
```
- **Зачем:** Точка входа Spring Boot. `@SpringBootApplication` = `@Configuration` + `@EnableAutoConfiguration` + `@ComponentScan`.
- `@ComponentScan` автоматически находит все классы с `@Service`, `@Controller`, `@Repository`, `@Component`, `@Configuration` в пакете `com.financeapp.auth` и его подпакетах.

#### User.java (Entity)
- **@Entity** — JPA-аннотация: этот класс маппится на таблицу в БД
- **@Table(name = "users")** — имя таблицы (по умолчанию было бы "user", но "user" — зарезервированное слово в PostgreSQL)
- **@Id + @GeneratedValue(strategy = IDENTITY)** — первичный ключ, автоинкремент. `IDENTITY` означает, что БД сама генерирует ID (SERIAL в PostgreSQL)
- **@Column(nullable = false, unique = true)** — NOT NULL + UNIQUE constraint. Эти constraints проверяются на уровне БД (а не JPA)
- **@Column(name = "password_hash")** — явное указание имени колонки (camelCase → snake_case)
- **@Builder.Default** — если используешь Builder-паттерн, значение по умолчанию берётся из `@Builder.Default`, а не из инициализатора поля. Без неё `User.builder().build()` вернёт `enabled = null`
- **@CreationTimestamp** — Hibernate автоматически устанавливает текущее время при INSERT
- **@UpdateTimestamp** — Hibernate автоматически обновляет при каждом UPDATE
- **@Getter/@Setter** — Lombok генерирует геттеры/сеттеры для всех полей
- **@NoArgsConstructor/@AllArgsConstructor** — Lombok генерирует конструкторы (нужны JPA и Builder)
- **@Builder** — Lombok генерирует паттерн Builder: `User.builder().email("...").build()`

#### RefreshToken.java (Entity)
- **userId** (Long, а не User @ManyToOne) — осознанный выбор. FK-связь через JPA (@ManyToOne) усложняет код для MVP. Long userId + SQL FK constraint в Liquibase-миграции даёт такую же целостность данных, но проще в обращении.
- **@Builder.Default private Boolean revoked = false** — новые токены по умолчанию не отозваны

#### UserRepository.java
```java
public interface UserRepository extends JpaRepository<User, Long> {
    Optional<User> findByEmail(String email);
    boolean existsByEmail(String email);
}
```
- **JpaRepository<User, Long>** — наследует CRUD-методы для сущности User с ключом Long: `save()`, `findById()`, `findAll()`, `delete()` и др.
- **findByEmail** — Spring Data автоматически генерирует: `SELECT * FROM users WHERE email = ?`. Возвращает `Optional` — может быть пустым, если пользователь не найден.
- **existsByEmail** — генерирует: `SELECT EXISTS(SELECT 1 FROM users WHERE email = ?)`. Более эффективно чем `findByEmail`, когда нужно только проверить существование.

#### RefreshTokenRepository.java
```java
Optional<RefreshToken> findByTokenAndRevokedFalse(String token);

@Modifying
@Query("UPDATE RefreshToken rt SET rt.revoked = true WHERE rt.userId = :userId AND rt.revoked = false")
void revokeAllByUserId(Long userId);
```
- **findByTokenAndRevokedFalse** — Spring Data: `SELECT * FROM refresh_tokens WHERE token = ? AND revoked = false`. Суффикс `False` в имени метода = `WHERE ... = false`.
- **@Modifying + @Query** — кастомный JPQL-запрос. `@Modifying` обязательна для UPDATE/DELETE. Без неё Spring Data бросит исключение. Обрати внимание: JPQL оперирует именами JAVA-полей (`rt.revoked`, `rt.userId`), а не именами колонок (`revoked`, `user_id`).

#### JwtService.java
- **Конструктор с @Value** — вместо `@Autowired`. Это позволяет создать экземпляр в тестах напрямую: `new JwtService(secret, accessExp, refreshExp)` — без поднятия Spring Context.
- **Keys.hmacShaKeyFor()** — создаёт `SecretKey` из строки. Минимум 256 бит (32 символа) для HMAC-SHA256. Если короче — бросит исключение.
- **Jwts.builder()...compact()** — jjwt fluent API для создания JWT. `compact()` кодирует в формат `header.payload.signature`.
- **Jwts.parser().verifyWith(key).build().parseSignedClaims(token)** — jjwt 0.12 API. Старые версии использовали `setSigningKey()`. Если подпись невалидна или токен просрочен — бросает `JwtException`.
- **claims.getSubject()** — извлекает claim "sub" (subject). Мы записываем туда userId при генерации.

#### AuthService.java
- **@Transactional** — все операции с БД внутри метода выполняются в одной транзакции. Если что-то упадёт (например, при сохранении refresh-токена после создания пользователя) — ВСЁ откатится, включая создание пользователя. Это гарантирует консистентность данных.
- **passwordEncoder.encode()** — BCrypt хеширование. Каждый вызов генерирует РАЗНЫЙ хеш для одного и того же пароля (из-за случайной salt). Поэтому сравнение идёт через `matches()`, а не через `equals()`.
- **passwordEncoder.matches(rawPassword, hashedPassword)** — BCrypt сравнение. Из хеша извлекается salt, хешируется rawPassword с этой salt, и результаты сравниваются.
- **Token Rotation** (в refreshToken): старый refresh-токен отзывается (`setRevoked(true)`) перед генерацией нового. Если злоумышленник украдёт refresh-токен и использует его — легитимный пользователь при следующем обновлении обнаружит, что его токен уже отозван.

#### JwtAuthenticationFilter.java
- **extends OncePerRequestFilter** — гарантирует один вызов на запрос (важно при forward/include)
- **@Component** — регистрирует как Spring bean, чтобы можно было инжектировать в SecurityConfig
- **extractToken()** — проверяет заголовок `Authorization`, ожидает формат `Bearer <token>`. Если заголовка нет или формат другой — возвращает null.
- **SecurityContextHolder.getContext().setAuthentication()** — устанавливает аутентификацию для текущего запроса. Spring Security ниже по цепочке фильтров увидит этот объект и пропустит запрос.
- **List.of()** — пустой список authorities (ролей). В MVP нет ролей, поэтому пустой. Но параметр обязателен — без него `UsernamePasswordAuthenticationToken` будет считаться «не аутентифицированным».

#### SecurityConfig.java
- **@EnableWebSecurity** — включает Spring Security. Без неё конфигурация игнорируется.
- **@RequiredArgsConstructor** — Lombok генерирует конструктор с `final` полями. Spring автоматически инжектирует `JwtAuthenticationFilter`.
- **.csrf(AbstractHttpConfigurer::disable)** — отключает CSRF-защиту. CSRF актуален для форм (когда браузер автоматически отправляет cookie). В stateless API с JWT (токен передаётся в заголовке, не в cookie) CSRF не нужен.
- **.sessionManagement(STATELESS)** — Spring Security НЕ создаёт HTTP-сессии. Каждый запрос аутентифицируется заново через JWT.
- **.requestMatchers(...).permitAll()** — эти URL доступны без аутентификации
- **.anyRequest().authenticated()** — все остальные URL требуют аутентификации
- **.addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class)** — наш фильтр вставляется ПЕРЕД стандартным. Это важно: JWT-фильтр должен обработать токен ДО того, как Spring Security проверит аутентификацию.

#### AuthController.java
- **@RestController** = `@Controller` + `@ResponseBody`. Все методы автоматически сериализуют возвращаемое значение в JSON.
- **@RequestMapping("/api/v1/auth")** — базовый путь для всех эндпоинтов контроллера
- **@Valid @RequestBody** — `@RequestBody` десериализует JSON в объект, `@Valid` запускает валидацию аннотаций (@NotBlank, @Email и т.д.). При ошибке валидации бросается `MethodArgumentNotValidException` → перехватывается `GlobalExceptionHandler`.
- **ResponseEntity.status(HttpStatus.CREATED)** — явно указываем 201 для регистрации (по умолчанию было бы 200)
- **Authentication authentication** — Spring Security автоматически инжектирует текущий объект аутентификации. `getPrincipal()` возвращает то, что мы установили в фильтре — userId (Long).

#### GlobalExceptionHandler.java
- **@RestControllerAdvice** — глобальный перехватчик исключений для ВСЕХ контроллеров. Работает как try-catch на уровне приложения.
- **@ExceptionHandler(ClassName.class)** — метод вызывается когда выбрасывается указанное исключение
- **buildResponse()** — приватный helper для DRY: все ошибки форматируются одинаково
- **MethodArgumentNotValidException** — специальное исключение от `@Valid`. Содержит список FieldError с информацией о каждом невалидном поле.

---

## 5. Конфигурация

### 5.1. application.yml — разбор каждого параметра

```yaml
server:
  port: 8081                    # Порт HTTP-сервера. Auth Service = 8081 (по договорённости)
```

```yaml
spring:
  application:
    name: auth-service          # Имя приложения (для логов, мониторинга, service discovery)
  jpa:
    hibernate:
      ddl-auto: validate        # Hibernate ПРОВЕРЯЕТ что Entity соответствуют таблицам,
                                # но НЕ создаёт/меняет их. Создание — через Liquibase.
                                # Варианты: none, validate, create, create-drop, update
                                # validate — самый безопасный для prod: если Entity не совпадает
                                # с таблицей — приложение не запустится (fail fast)
    show-sql: false             # Не показывать SQL-запросы в логах (для prod)
    open-in-view: false         # Отключает "Open Session in View" — анти-паттерн,
                                # при котором Hibernate-сессия живёт до конца HTTP-запроса.
                                # С false — сессия закрывается при выходе из @Transactional метода.
                                # Это предотвращает N+1 проблему и lazy loading exceptions.
  liquibase:
    change-log: classpath:db/changelog/db.changelog-master.yaml
                                # Путь к мастер-файлу Liquibase.
                                # При старте приложения Liquibase:
                                # 1. Подключается к БД
                                # 2. Проверяет таблицу databasechangelog
                                # 3. Применяет новые changeSet-ы
```

```yaml
jwt:
  secret: ${JWT_SECRET:finance-app-jwt-secret-key-min-32-chars-long!!}
                                # Секретный ключ для подписи JWT.
                                # ${JWT_SECRET:default} — берёт из переменной окружения,
                                # если не задана — использует дефолт (для dev).
                                # В prod ОБЯЗАТЕЛЬНО задать через ENV!
                                # Минимум 32 символа (256 бит) для HMAC-SHA256.
  access-expiration: 3600000    # Время жизни access-токена: 3600000 мс = 1 час
  refresh-expiration: 2592000000 # Время жизни refresh-токена: 2592000000 мс = 30 дней
```

```yaml
management:
  endpoints:
    web:
      exposure:
        include: health,info,prometheus
                                # Какие Actuator-эндпоинты доступны по HTTP.
                                # health — /actuator/health (liveness/readiness)
                                # info — /actuator/info (метаданные приложения)
                                # prometheus — /actuator/prometheus (метрики в формате Prometheus)
  endpoint:
    health:
      show-details: when-authorized
                                # Подробности health check (включая статус БД) видны
                                # только аутентифицированным пользователям.
                                # Анонимный запрос увидит только {"status":"UP"}.
```

**Профиль local:**
```yaml
spring:
  config:
    activate:
      on-profile: local         # Этот блок применяется только при SPRING_PROFILES_ACTIVE=local
  datasource:
    url: jdbc:postgresql://localhost:5441/auth_db
                                # Подключение к PostgreSQL на хосте. Порт 5441 (не стандартный 5432)
                                # потому что у нас 4 PostgreSQL-контейнера на разных портах.
    username: ${DB_USERNAME:postgres}
    password: ${DB_PASSWORD:postgres}
  jpa:
    show-sql: true              # В dev-режиме показываем SQL для отладки
```

**Профиль docker:**
```yaml
spring:
  config:
    activate:
      on-profile: docker        # Для запуска внутри Docker-контейнера
  datasource:
    url: jdbc:postgresql://auth-db:5432/auth_db
                                # Внутри Docker-сети контейнеры обращаются по имени сервиса.
                                # auth-db — имя сервиса в docker-compose.yml
                                # Порт 5432 — стандартный порт PostgreSQL (внутри контейнера)
    username: ${POSTGRES_USER:postgres}
    password: ${POSTGRES_PASSWORD:postgres}
```

**Профиль test:**
```yaml
spring:
  config:
    activate:
      on-profile: test          # Для unit-тестов
  datasource:
    url: jdbc:h2:mem:auth_test_db;DB_CLOSE_DELAY=-1
                                # H2 in-memory БД. Данные существуют только в памяти,
                                # исчезают при завершении теста.
                                # DB_CLOSE_DELAY=-1 — не закрывать БД пока JVM работает
                                # (иначе закроется между тестами)
    driver-class-name: org.h2.Driver
    username: sa
    password:                   # H2 по умолчанию не требует пароля
  jpa:
    hibernate:
      ddl-auto: none            # Не используем Hibernate для создания таблиц
                                # (Liquibase создаёт их через те же миграции)
    database-platform: org.hibernate.dialect.H2Dialect
                                # Указываем Hibernate использовать H2-совместимый SQL

jwt:
  secret: test-jwt-secret-key-at-least-32-characters!!
                                # Фиксированный секрет для тестов (детерминированность)
  access-expiration: 3600000
  refresh-expiration: 2592000000
```

### 5.2. Liquibase changelog — разбор каждой миграции

#### db.changelog-master.yaml
```yaml
databaseChangeLog:
  - include:
      file: db/changelog/001-create-users-table.yaml
  - include:
      file: db/changelog/002-create-refresh-tokens-table.yaml
```
Мастер-файл просто перечисляет все миграции в порядке выполнения. При добавлении новой таблицы — добавляем строку `- include: file: ...003-...yaml`.

#### 001-create-users-table.yaml
**Создаёт:**
- Таблица `users` с 8 колонками
- Индекс `idx_users_email` на колонку email

**Колонки:**
| Колонка | Тип | Ограничения | Зачем |
|---------|-----|-------------|-------|
| id | bigint | PK, auto-increment | Первичный ключ |
| email | varchar(255) | NOT NULL, UNIQUE | Логин пользователя |
| password_hash | varchar(255) | NOT NULL | BCrypt-хеш пароля |
| first_name | varchar(100) | nullable | Имя |
| last_name | varchar(100) | nullable | Фамилия |
| enabled | boolean | NOT NULL, default true | Можно деактивировать пользователя |
| created_at | timestamp | default CURRENT_TIMESTAMP | Когда зарегистрировался |
| updated_at | timestamp | default CURRENT_TIMESTAMP | Когда последний раз обновлялся |

**Индекс на email:** ускоряет поиск по email (используется при login). Без индекса — full table scan; с индексом — O(log n) через B-tree.

#### 002-create-refresh-tokens-table.yaml
**Создаёт:**
- Таблица `refresh_tokens` с 6 колонками
- Foreign key на users(id) с CASCADE DELETE
- Индексы на token и user_id

**Колонки:**
| Колонка | Тип | Ограничения | Зачем |
|---------|-----|-------------|-------|
| id | bigint | PK, auto-increment | Первичный ключ |
| user_id | bigint | NOT NULL, FK→users(id) | Связь с пользователем |
| token | varchar(255) | NOT NULL, UNIQUE | UUID refresh-токена |
| expires_at | timestamp | NOT NULL | Дата истечения (30 дней) |
| revoked | boolean | NOT NULL, default false | Отозван ли токен |
| created_at | timestamp | default CURRENT_TIMESTAMP | Когда создан |

**FK с CASCADE DELETE:** При удалении пользователя из `users` все его refresh-токены автоматически удаляются. Это предотвращает «осиротевшие» записи.

**Индексы:**
- `idx_refresh_tokens_token` — ускоряет `findByTokenAndRevokedFalse()` (поиск по UUID)
- `idx_refresh_tokens_user_id` — ускоряет `revokeAllByUserId()` (массовое обновление по user_id)

### 5.3. Dockerfile — разбор каждого слоя

```dockerfile
# === СТАДИЯ 1: Сборка (build) ===
FROM eclipse-temurin:21-jdk-alpine AS build
# Базовый образ: Eclipse Temurin JDK 21 на Alpine Linux (минимальный размер).
# JDK нужен для компиляции Java-кода. Alpine — ~5 МБ вместо ~100 МБ Ubuntu.

WORKDIR /app
# Рабочая директория внутри контейнера

COPY ../../gradlew .
COPY ../../gradle gradle
COPY ../../build.gradle.kts .
COPY ../../settings.gradle.kts .
# Копируем Gradle wrapper и конфигурацию из корня монорепозитория.
# Эти слои кешируются Docker-ом — если файлы не менялись, пересборка быстрая.

COPY services/auth-service services/auth-service
# Копируем исходники сервиса. Этот слой меняется часто → идёт последним.

RUN chmod +x gradlew && ./gradlew :services:auth-service:bootJar --no-daemon
# Собираем fat JAR (включает все зависимости).
# --no-daemon — не запускаем Gradle Daemon в контейнере (экономия памяти).

# === СТАДИЯ 2: Запуск (runtime) ===
FROM eclipse-temurin:21-jre-alpine
# JRE (не JDK) — только для запуска (нет компилятора). Образ меньше на ~200 МБ.

WORKDIR /app
COPY --from=build /app/services/auth-service/build/libs/*.jar app.jar
# Копируем собранный JAR из стадии build. Всё остальное (исходники, Gradle, зависимости)
# остаётся в стадии build и НЕ попадает в финальный образ.

EXPOSE 8081
# Документация: сервис слушает порт 8081. Не открывает порт реально — это делает docker-compose.

ENTRYPOINT ["java", "-jar", "app.jar"]
# Команда запуска. В docker-compose можно добавить переменные окружения
# (SPRING_PROFILES_ACTIVE=docker, JWT_SECRET=...) через environment:.
```

**Multi-stage build:** Финальный образ содержит только JRE + JAR (~300 МБ), а не JDK + Gradle + исходники (~800 МБ).

### 5.4. build.gradle.kts — разбор каждой зависимости

```kotlin
dependencies {
    // === IMPLEMENTATION (включаются в classpath при компиляции и запуске) ===

    implementation("org.springframework.boot:spring-boot-starter-web")
    // Встроенный Tomcat + Spring MVC (REST-контроллеры, @RequestMapping, JSON-сериализация)
    // Без этого нет HTTP-сервера.

    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    // Spring Data JPA + Hibernate ORM.
    // Позволяет работать с БД через Java-объекты (@Entity) и интерфейсы (Repository).
    // Включает: Hibernate Core, JDBC, Transaction Management.

    implementation("org.springframework.boot:spring-boot-starter-security")
    // Spring Security: SecurityFilterChain, аутентификация, авторизация, BCryptPasswordEncoder.
    // Без этого невозможно защитить эндпоинты.

    implementation("org.springframework.boot:spring-boot-starter-validation")
    // Jakarta Bean Validation: @Valid, @NotBlank, @Email, @Size.
    // Без этого аннотации валидации на DTO не работают.

    implementation("org.liquibase:liquibase-core")
    // Инструмент миграции БД. Автоматически выполняет SQL-скрипты при старте.
    // Альтернатива: Flyway (аналогичный инструмент, но использует SQL-файлы вместо YAML).

    implementation("io.jsonwebtoken:jjwt-api:0.12.6")
    // API для работы с JWT: интерфейсы Jwts, Claims, JwtBuilder.
    // Это только контракт (интерфейсы), реализация — в jjwt-impl.

    // === RUNTIME ONLY (включаются только при запуске, не при компиляции) ===

    runtimeOnly("io.jsonwebtoken:jjwt-impl:0.12.6")
    // Реализация JWT: парсинг, подпись, валидация.
    // runtimeOnly — потому что код зависит от API (jjwt-api), не от реализации.

    runtimeOnly("io.jsonwebtoken:jjwt-jackson:0.12.6")
    // JSON-сериализация для JWT (header и payload).
    // Нужен для корректной работы с Jackson (который уже есть в Spring Boot).

    runtimeOnly("org.postgresql:postgresql")
    // JDBC-драйвер PostgreSQL. Нужен только в runtime — JPA работает через абстрактный JDBC.
    // runtimeOnly — код не импортирует PostgreSQL-специфичные классы.

    runtimeOnly("io.micrometer:micrometer-registry-prometheus")
    // Экспорт метрик в формате Prometheus (/actuator/prometheus).
    // Micrometer — это фасад для метрик (как SLF4J для логов), Prometheus — одна из реализаций.

    // === TEST ONLY ===

    testRuntimeOnly("com.h2database:h2")
    // H2 — in-memory SQL БД для тестов. Не нужен Docker, данные в памяти.
    // testRuntimeOnly — используется только при запуске тестов (не при компиляции).
}
```

**Зависимости из корневого build.gradle.kts** (наследуются всеми сервисами):
```kotlin
"implementation"("org.springframework.boot:spring-boot-starter-actuator")
// Эндпоинты мониторинга: /actuator/health, /actuator/prometheus, /actuator/info

"compileOnly"("org.projectlombok:lombok")
"annotationProcessor"("org.projectlombok:lombok")
// Lombok: @Getter, @Setter, @Builder, @RequiredArgsConstructor, @Data, @NoArgsConstructor.
// compileOnly + annotationProcessor — Lombok работает во время компиляции,
// генерирует код, и НЕ включается в итоговый JAR.

"testImplementation"("org.springframework.boot:spring-boot-starter-test")
// JUnit 5 + Mockito + AssertJ + Spring Test utilities.
// Всё что нужно для тестирования Spring Boot приложения.
```

---

## Полезные команды (шпаргалка)

```bash
# Сборка + тесты
./gradlew :services:auth-service:build

# Только тесты
./gradlew :services:auth-service:test

# Запуск (локально)
SPRING_PROFILES_ACTIVE=local java -jar services/auth-service/build/libs/auth-service-0.1.0-SNAPSHOT.jar

# Проверка здоровья
curl http://localhost:8081/actuator/health

# Остановить процесс на порту
lsof -ti:8081 | xargs kill

# Подключение к БД
docker exec -it finance-auth-db psql -U postgres -d auth_db

# Логи Docker-контейнера
docker logs finance-auth-db
```
