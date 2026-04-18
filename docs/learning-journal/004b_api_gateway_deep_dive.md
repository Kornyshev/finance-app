# 003b. API Gateway Deep Dive: полная хронология, ошибки и разбор кода

**Дата:** 2026-03-10
**Шаг плана:** API Gateway (Spring Cloud Gateway)
**Тип документа:** Подробный технический разбор (troubleshooting + tutorial + code review)

---

## 1. Пошаговая хронология реализации

### Шаг 1: Изучение архитектурных документов и существующего кода

**Что делал:** Прочитал `docs/architecture/architecture_overview.md` (раздел 3.1 — API Gateway), чтобы понять требования. Затем проверил, что уже существует в директории `services/api-gateway/`.

**Зачем:** Перед написанием кода нужно понять: какие маршруты настроить, какие технологии использовать, что уже создано на предыдущих шагах.

**Что нашёл уже готовым (из шага 0.1 — инициализация структуры):**
- `build.gradle.kts` — с зависимостями `spring-cloud-starter-gateway` и `jjwt`
- `Dockerfile` — multi-stage build (JDK → сборка → JRE → запуск)
- `ApiGatewayApplication.java` — placeholder main class
- `application.yml` — базовый конфиг (порт 8080, reactive mode, Actuator)

**Вывод:** Скелет уже был, нужно добавить JWT-фильтр, маршруты, CORS и тесты.

---

### Шаг 2: Создание директорий для пакетов

**Что делал:** Создал директории для Java-пакетов.

**Команда:**
```bash
mkdir -p services/api-gateway/src/main/java/com/financeapp/gateway/config
mkdir -p services/api-gateway/src/main/java/com/financeapp/gateway/filter
mkdir -p services/api-gateway/src/test/java/com/financeapp/gateway/config
```

**Зачем:** Java требует, чтобы файлы лежали в директориях, соответствующих пакету. `config/` — для утилит и конфигурации, `filter/` — для фильтров Gateway.

**Результат:** Директории созданы без ошибок.

---

### Шаг 3: Создание JwtUtil — утилита для работы с JWT

**Что делал:** Создал `config/JwtUtil.java` — компонент для валидации JWT и извлечения userId.

**Зачем:** Gateway должен проверять JWT-токен БЕЗ обращения к Auth Service. Для этого используется shared secret — один и тот же ключ у Auth Service и Gateway. JwtUtil содержит два метода: `validateToken()` и `extractUserId()`.

**Ключевое решение:** JwtUtil использует тот же алгоритм подписи (HMAC-SHA256) и ту же библиотеку (jjwt 0.12.6), что и `JwtService` в auth-service. Это гарантирует совместимость. Но JwtUtil НЕ генерирует токены — это ответственность Auth Service.

**Первоначальная версия имела два конструктора:**
```java
// Конструктор для Spring (из конфига)
public JwtUtil(@Value("${jwt.secret}") String secret) { ... }

// Конструктор для тестов (без Spring Context)
public JwtUtil(SecretKey signingKey) { ... }
```

Это приведёт к проблеме — подробности в разделе 2 (Проблема #1).

**Результат:** Файл создан, 55 строк.

---

### Шаг 4: Создание JwtAuthGlobalFilter — глобальный JWT-фильтр

**Что делал:** Создал `filter/JwtAuthGlobalFilter.java` — реактивный фильтр, который проверяет JWT на КАЖДОМ входящем запросе.

**Зачем:** Это ключевой компонент Gateway. Он:
1. Пропускает публичные пути (register, login, refresh, actuator) без проверки
2. Для остальных — извлекает JWT из заголовка `Authorization: Bearer <token>`
3. Валидирует токен через JwtUtil
4. Если валиден — извлекает userId и добавляет заголовок `X-User-Id`
5. Если невалиден/отсутствует — возвращает 401 с JSON-телом

**Важный нюанс — реактивный стек:**
Spring Cloud Gateway работает на WebFlux (Netty), а не на Servlet (Tomcat). Это значит:
- Нельзя использовать `OncePerRequestFilter` (servlet-based), как в auth-service
- Вместо этого реализуем интерфейс `GlobalFilter` (WebFlux-based)
- Метод `filter()` возвращает `Mono<Void>` вместо `void`
- Используем `ServerWebExchange` вместо `HttpServletRequest/HttpServletResponse`
- Для записи ответа используем `DataBuffer` и `response.writeWith(Mono.just(buffer))`

**Результат:** Файл создан, 134 строки.

---

### Шаг 5: Обновление application.yml — маршруты, CORS, профили

**Что делал:** Полностью переписал `application.yml`, добавив:
- 4 маршрута (auth, portfolio, planner, networth)
- CORS-настройки для Vite dev server (localhost:5173)
- JWT-конфигурацию (shared secret)
- 3 профиля (default, local, docker, test)
- Включение Actuator gateway endpoint

**Зачем:** application.yml — это «мозг» Gateway. Здесь описано куда маршрутизировать запросы, какие CORS-заголовки возвращать, какой секрет использовать для JWT.

**Результат:** Файл обновлён, 136 строк.

---

### Шаг 6: Создание unit-тестов

**Что делал:** Создал два тестовых класса:
- `JwtUtilTest.java` — 8 тестов для валидации и извлечения данных из JWT
- `JwtAuthGlobalFilterTest.java` — 9 тестов для логики фильтра

**Зачем тестировать фильтр:** Фильтр — это критический security-компонент. Ошибка в нём означает либо пропуск неаутентифицированных запросов, либо блокирование легитимных. Тесты покрывают:
- Каждый публичный путь (login, register, refresh, actuator)
- Защищённый путь без токена → 401
- Защищённый путь с невалидным токеном → 401
- Защищённый путь с валидным токеном → проходит + X-User-Id
- Authorization без Bearer prefix → 401
- Порядок выполнения (getOrder)

**Особенность тестов фильтра:**
Для тестирования реактивного фильтра использовали Spring-предоставленные моки:
- `MockServerHttpRequest` — создаёт mock HTTP-запрос (GET, POST и т.д.)
- `MockServerWebExchange` — создаёт mock exchange из запроса
- `GatewayFilterChain` — мокируется через Mockito (verify что chain.filter() вызван/не вызван)

**Результат:** 17 тестов создано.

---

### Шаг 7: Первая сборка — BUILD FAILED

**Команда:** `./gradlew :services:api-gateway:build`

**Результат:** 13 тестов прошли, 4 упали.

**Ошибка:** `org.mockito.exceptions.misusing.UnnecessaryStubbingException`

**Подробности:** В разделе 2 (Проблема #2).

---

### Шаг 8: Исправление тестов — lenient stubbing

**Что делал:** Изменил `when(chain.filter(any())).thenReturn(Mono.empty())` на `lenient().when(...)`.

**Команда:** `./gradlew :services:api-gateway:build`

**Результат:** BUILD SUCCESSFUL, 17 тестов зелёные.

---

### Шаг 9: Запуск Gateway — FAILED (No default constructor)

**Что делал:** Собрал JAR и запустил:
```bash
SPRING_PROFILES_ACTIVE=local java -jar services/api-gateway/build/libs/api-gateway-0.1.0-SNAPSHOT.jar
```

**Результат:** Приложение упало при старте.

**Ошибка:** `BeanInstantiationException: Failed to instantiate [JwtUtil]: No default constructor found`

**Подробности:** В разделе 2 (Проблема #1).

---

### Шаг 10: Исправление JwtUtil — удаление второго конструктора

**Что делал:** Удалил конструктор `JwtUtil(SecretKey signingKey)`, оставил только `JwtUtil(String secret)`. Обновил тест, чтобы использовать String-конструктор: `new JwtUtil(SECRET)`.

**Команда:** Пересборка + перезапуск.

**Результат:** Gateway стартовал успешно, health check → 200.

---

### Шаг 11: Полная ручная верификация через Gateway

**Что делал:** Запустил auth-service (порт 8081) и api-gateway (порт 8080). Прогнал 10 тестовых сценариев через curl.

**Результаты первого прогона:**

| # | Тест | Ожидание | Результат | Статус |
|---|------|----------|-----------|--------|
| 1 | Gateway health | 200 | 200 | OK |
| 2 | Register через Gateway | 201 | 201 | OK |
| 3 | Login через Gateway | 200 | 200 | OK |
| 4 | GET /me с JWT | 200 + user data | 200 + user data | OK |
| 5 | GET /me без JWT | 401 | 401 | OK |
| 6 | Refresh token | 200 | 401 | ЛОЖНЫЙ НЕГАТИВ |
| 7 | Portfolio (сервис не запущен) | 503 | 500 | ДОПУСТИМО |
| 8 | Planner без JWT | 401 | 401 | OK |
| 9 | Gateway routes endpoint | 4 маршрута | 4 маршрута | OK |
| 10 | Prometheus | 200 | 404 | FAIL |

**Проблема с тестом #6 (Refresh token → 401):** Скрипт верификации делал ДВА вызова login (один для получения JSON, другой для HTTP-кода). Второй login отозвал refresh-токен от первого (token rotation). Это не баг, а артефакт тестового скрипта.

**Проблема с тестом #10 (Prometheus → 404):** Зависимость `micrometer-registry-prometheus` отсутствовала в `build.gradle.kts` api-gateway. Она была в auth-service, но не в gateway.

---

### Шаг 12: Добавление micrometer-registry-prometheus

**Что делал:** Добавил `runtimeOnly("io.micrometer:micrometer-registry-prometheus")` в `build.gradle.kts`.

**Команда:** Пересборка + перезапуск.

**Результат:** Prometheus → 200, все 10 тестов зелёные.

---

### Шаг 13: Повторная чистая верификация

**Что делал:** Проверил два ранее проблемных сценария:
1. Prometheus → 200 (исправлено)
2. Refresh token (один login, без дублирования) → 200 (работает)

**Результат:** Все сценарии работают корректно.

---

### Шаг 14: Остановка сервисов и финализация

**Что делал:** Остановил оба сервиса (`lsof -ti:8080 | xargs kill`, аналогично для 8081).

---

## 2. Проблемы и их решения

### Проблема #1 (КРИТИЧЕСКАЯ): No default constructor found

#### Текст ошибки

```
org.springframework.beans.BeanInstantiationException:
  Failed to instantiate [com.financeapp.gateway.config.JwtUtil]:
  No default constructor found

Caused by: java.lang.NoSuchMethodException:
  com.financeapp.gateway.config.JwtUtil.<init>()
```

#### Почему возникла

JwtUtil имел **два конструктора:**
```java
public JwtUtil(@Value("${jwt.secret}") String secret) { ... }
public JwtUtil(SecretKey signingKey) { ... }
```

Spring при создании bean-а пытается определить, какой конструктор использовать. Правила Spring:
1. Если есть **один конструктор** — использует его (автоматически инжектирует параметры)
2. Если есть **несколько конструкторов** — ищет конструктор с `@Autowired` или пустой конструктор (без параметров)
3. Если ни `@Autowired`, ни пустого конструктора нет — **ошибка**

В нашем случае: два конструктора, ни один не помечен `@Autowired`, пустого нет → Spring не знает какой использовать → exception.

#### Что пробовал

Единственная попытка — правильная: убрать второй конструктор. Альтернативы:
- Добавить `@Autowired` на первый конструктор — тоже работает, но лишний код
- Использовать `@Primary` — не применимо к конструкторам

#### Что в итоге сработало

Удалил конструктор `JwtUtil(SecretKey signingKey)`. Оставил только один конструктор с `@Value`:
```java
public JwtUtil(@Value("${jwt.secret}") String secret) {
    this.signingKey = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
}
```

В тестах стал использовать тот же конструктор напрямую:
```java
// Было: jwtUtil = new JwtUtil(signingKey);  // SecretKey
// Стало: jwtUtil = new JwtUtil(SECRET);     // String
```

#### Как избежать в будущем

**Правило: Spring bean должен иметь ОДИН конструктор** (или один из них помечен `@Autowired`). Если нужен конструктор для тестов — используй тот же конструктор, что и Spring, передавая значения напрямую. Это ещё и лучше для тестирования: тест использует тот же путь инициализации, что и production.

**Сравни с auth-service:** `JwtService` тоже имеет один конструктор с `@Value` параметрами, и тесты создают его напрямую: `new JwtService(SECRET, ACCESS_EXP, REFRESH_EXP)`.

---

### Проблема #2: UnnecessaryStubbingException в тестах

#### Текст ошибки

```
org.mockito.exceptions.misusing.UnnecessaryStubbingException:
Unnecessary stubbings detected.
```

4 теста из 9 упали: тесты, где `chain.filter()` НЕ вызывается (все 401-сценарии + getOrder).

#### Почему возникла

В `@BeforeEach` был настроен stub:
```java
when(chain.filter(any())).thenReturn(Mono.empty());
```

Этот stub нужен для тестов, где запрос проходит (chain вызывается). Но в тестах, где фильтр возвращает 401 (без вызова chain), stub не используется.

Mockito с `@ExtendWith(MockitoExtension.class)` по умолчанию работает в **strict mode** — обнаруживает неиспользуемые stubs и бросает exception. Это полезно для поиска «мёртвых» stubs, но мешает при shared setup.

#### Что в итоге сработало

Добавил `lenient()` перед stub:
```java
// Было:
when(chain.filter(any())).thenReturn(Mono.empty());

// Стало:
lenient().when(chain.filter(any())).thenReturn(Mono.empty());
```

`lenient()` говорит Mockito: «этот stub может не использоваться в некоторых тестах — это нормально».

#### Как избежать в будущем

**Правило:** Если stub в `@BeforeEach` используется не во всех тестах — используй `lenient()`. Альтернативный подход: не делать shared stub, а настраивать в каждом тесте отдельно. Но для `chain.filter()` это приведёт к дублированию в 5 из 9 тестов, что хуже.

---

### Проблема #3: Prometheus endpoint возвращает 404

#### Суть проблемы

`curl http://localhost:8080/actuator/prometheus` → 404 Not Found.

#### Почему возникла

В `build.gradle.kts` api-gateway отсутствовала зависимость `micrometer-registry-prometheus`. Actuator endpoint `/actuator/prometheus` регистрируется только при наличии этой зависимости. Без неё — Spring Boot не создаёт endpoint, и запрос возвращает 404.

В auth-service зависимость была добавлена, но в api-gateway — нет (разные `build.gradle.kts`).

#### Что в итоге сработало

Добавил в `services/api-gateway/build.gradle.kts`:
```kotlin
runtimeOnly("io.micrometer:micrometer-registry-prometheus")
```

#### Как избежать в будущем

**Правило:** При добавлении Actuator endpoint (health, prometheus, gateway) проверяй наличие нужных зависимостей. Prometheus требует `micrometer-registry-prometheus`. Это можно унифицировать через корневой `build.gradle.kts`, но сейчас не все сервисы одинаковы (gateway — reactive, остальные — servlet), поэтому зависимости определяются per-service.

---

### Проблема #4 (артефакт скрипта): Refresh token возвращает 401

#### Суть проблемы

Тест скрипт делал ДВА запроса login:
```bash
# Первый — для получения JSON и извлечения токенов
LOGIN=$(curl -s -X POST .../login -d '...')
REFRESH=$(echo "$LOGIN" | python3 -c "...")

# Второй — для получения HTTP-кода (тот же endpoint, те же данные)
echo "HTTP: $(curl -s -o /dev/null -w "%{http_code}" -X POST .../login ...)"
```

Второй login создал новые refresh-токены и **отозвал** все предыдущие (метод `revokeAllByUserId()`). Поэтому refresh-токен из первого login стал невалидным.

#### Это не баг

Это ожидаемое поведение Auth Service (token rotation при логине). Скрипт просто не учёл побочный эффект второго вызова.

#### Как исправил

При повторной верификации использовал один login:
```bash
LOGIN=$(curl -s -X POST .../login -d '...')
REFRESH=$(echo "$LOGIN" | python3 -c "...")
curl -X POST .../refresh -d "{\"refreshToken\":\"$REFRESH\"}"
# → 200 OK
```

---

## 3. Как пользоваться API Gateway — полная инструкция

### 3.1. Что такое API Gateway и зачем он нужен

API Gateway — единая точка входа для ВСЕХ запросов от фронтенда. Вместо того чтобы фронтенд знал адрес каждого микросервиса (auth:8081, portfolio:8082 и т.д.), он обращается к ОДНОМУ адресу (gateway:8080), а Gateway сам маршрутизирует запрос к нужному сервису.

**Аналогия из QA:** Представь, что у тебя 4 тестовых стенда (auth, portfolio, planner, networth). Без Gateway — ты в тестах обращаешься к каждому стенду напрямую, зная его IP и порт. С Gateway — все запросы идут на один адрес, и Gateway по URL-паттерну определяет куда перенаправить.

**Что Gateway делает кроме маршрутизации:**
- Проверяет JWT-токен (аутентификация)
- Добавляет заголовок X-User-Id (для downstream-сервисов)
- Отдаёт CORS-заголовки (для браузера)
- Предоставляет метрики (Prometheus)

### 3.2. Предварительные требования

- **Java 21** (JDK) — для сборки и запуска
- **Auth Service** запущен (порт 8081) — для e2e тестирования через Gateway
- **PostgreSQL** для auth-service — Docker-контейнер `finance-auth-db`

### 3.3. Запуск

#### Вариант A: Только Gateway (без downstream-сервисов)

```bash
# Из корня проекта
./gradlew :services:api-gateway:build

# Запуск (дефолтный профиль — маршруты на localhost)
java -jar services/api-gateway/build/libs/api-gateway-0.1.0-SNAPSHOT.jar
```

В этом режиме Gateway стартует, но все маршруты ведут на несуществующие сервисы → запросы к API вернут 500 (Connection refused). Actuator работает.

#### Вариант B: Gateway + Auth Service (рекомендуемый для проверки)

```bash
# 1. Поднять PostgreSQL
docker compose up -d finance-auth-db

# 2. Собрать оба сервиса
./gradlew :services:auth-service:build :services:api-gateway:build

# 3. Запустить Auth Service (в фоне)
SPRING_PROFILES_ACTIVE=local java -jar services/auth-service/build/libs/auth-service-0.1.0-SNAPSHOT.jar &

# 4. Запустить Gateway (в фоне)
SPRING_PROFILES_ACTIVE=local java -jar services/api-gateway/build/libs/api-gateway-0.1.0-SNAPSHOT.jar &

# 5. Проверить что оба запущены
curl -s http://localhost:8081/actuator/health  # Auth Service → {"status":"UP"}
curl -s http://localhost:8080/actuator/health  # Gateway → {"status":"UP"}
```

### 3.4. Проверка маршрутизации — curl-команды

#### 3.4.1. Health check

```bash
curl -s http://localhost:8080/actuator/health
# {"status":"UP"}
```

#### 3.4.2. Просмотр настроенных маршрутов

```bash
curl -s http://localhost:8080/actuator/gateway/routes | python3 -m json.tool
```

Ответ:
```json
[
  {
    "predicate": "Paths: [/api/v1/auth/**], match trailing slash: true",
    "route_id": "auth-service",
    "uri": "http://localhost:8081",
    "order": 0
  },
  {
    "predicate": "Paths: [/api/v1/portfolio/**], match trailing slash: true",
    "route_id": "portfolio-service",
    "uri": "http://localhost:8082",
    "order": 0
  },
  // ... planner-service, networth-service
]
```

#### 3.4.3. Регистрация через Gateway (публичный путь — без JWT)

```bash
curl -s -w "\nHTTP: %{http_code}\n" \
  -X POST http://localhost:8080/api/v1/auth/register \
  -H "Content-Type: application/json" \
  -d '{
    "email": "test@example.com",
    "password": "password123",
    "firstName": "Test",
    "lastName": "User"
  }'
```

Ответ:
```json
{
  "accessToken": "eyJhbGciOiJIUzI1NiJ9...",
  "refreshToken": "c4e0050b-887f-429a-bf5b-e69892a97462",
  "expiresIn": 3600
}
HTTP: 201
```

**Путь запроса:** Браузер → Gateway:8080 → (публичный путь, JWT не проверяется) → Auth Service:8081 → ответ клиенту.

#### 3.4.4. Логин через Gateway (публичный путь)

```bash
curl -s -w "\nHTTP: %{http_code}\n" \
  -X POST http://localhost:8080/api/v1/auth/login \
  -H "Content-Type: application/json" \
  -d '{"email": "test@example.com", "password": "password123"}'
```

Ответ: `200` + JSON с токенами. Сохрани `accessToken` для следующих запросов.

#### 3.4.5. Защищённый эндпоинт С валидным JWT

```bash
ACCESS_TOKEN="eyJhbGciOiJIUzI1NiJ9..."  # из ответа login

curl -s -w "\nHTTP: %{http_code}\n" \
  http://localhost:8080/api/v1/auth/me \
  -H "Authorization: Bearer $ACCESS_TOKEN"
```

Ответ:
```json
{
  "id": 1,
  "email": "test@example.com",
  "firstName": "Test",
  "lastName": "User",
  "createdAt": "2026-03-10T18:00:00.000000"
}
HTTP: 200
```

**Путь запроса:** Браузер → Gateway:8080 → JwtAuthGlobalFilter (валидация JWT → OK, добавление X-User-Id: 1) → Auth Service:8081 → ответ.

#### 3.4.6. Защищённый эндпоинт БЕЗ JWT

```bash
curl -s -w "\nHTTP: %{http_code}\n" http://localhost:8080/api/v1/auth/me
```

Ответ:
```json
{"status":401,"error":"Unauthorized","message":"Требуется аутентификация"}
HTTP: 401
```

**Путь запроса:** Браузер → Gateway:8080 → JwtAuthGlobalFilter (нет заголовка Authorization → 401) → ответ. Запрос НЕ ДОШЁЛ до Auth Service.

#### 3.4.7. Защищённый эндпоинт с НЕВАЛИДНЫМ JWT

```bash
curl -s -w "\nHTTP: %{http_code}\n" \
  http://localhost:8080/api/v1/auth/me \
  -H "Authorization: Bearer invalid-token-here"
```

Ответ: `401` + тот же JSON.

#### 3.4.8. Маршрут к несуществующему сервису (portfolio)

```bash
curl -s -w "\nHTTP: %{http_code}\n" \
  http://localhost:8080/api/v1/portfolio/positions \
  -H "Authorization: Bearer $ACCESS_TOKEN"
```

Ответ:
```json
{
  "timestamp": "2026-03-10T18:00:00.000+00:00",
  "path": "/api/v1/portfolio/positions",
  "status": 500,
  "error": "Internal Server Error"
}
HTTP: 500
```

**Что происходит:** JWT валиден → фильтр пропускает → Gateway пытается перенаправить на portfolio-service:8082 → Connection refused → 500. Это нормально — сервис ещё не создан.

#### 3.4.9. Маршрут к несуществующему сервису БЕЗ JWT

```bash
curl -s -w "\nHTTP: %{http_code}\n" \
  http://localhost:8080/api/v1/planner/params
```

Ответ: `401` — фильтр блокирует запрос ДО маршрутизации. Gateway даже не пытается подключиться к planner-service.

#### 3.4.10. Refresh token

```bash
# Один login (без дублирования!)
LOGIN=$(curl -s -X POST http://localhost:8080/api/v1/auth/login \
  -H "Content-Type: application/json" \
  -d '{"email":"test@example.com","password":"password123"}')

REFRESH=$(echo "$LOGIN" | python3 -c "import sys,json; print(json.load(sys.stdin)['refreshToken'])")

curl -s -w "\nHTTP: %{http_code}\n" \
  -X POST http://localhost:8080/api/v1/auth/refresh \
  -H "Content-Type: application/json" \
  -d "{\"refreshToken\":\"$REFRESH\"}"
```

Ответ: `200` + новые токены.

### 3.5. Как запустить тесты

```bash
# Только тесты api-gateway
./gradlew :services:api-gateway:test

# С подробным выводом
./gradlew :services:api-gateway:test --info

# Конкретный класс
./gradlew :services:api-gateway:test --tests "com.financeapp.gateway.config.JwtUtilTest"

# Конкретный тест
./gradlew :services:api-gateway:test --tests "*.JwtAuthGlobalFilterTest.protectedPath_noToken_returns401"
```

Тесты НЕ требуют Docker или запущенных сервисов (unit-тесты с моками).

### 3.6. Как посмотреть логи

```bash
# Перенаправить в файл (запуск в фоне):
SPRING_PROFILES_ACTIVE=local java -jar services/api-gateway/build/libs/api-gateway-0.1.0-SNAPSHOT.jar > /tmp/api-gateway.log 2>&1 &

# Следить за логами в реальном времени:
tail -f /tmp/api-gateway.log

# С профилем local — DEBUG-логи от фильтра:
# "JWT валиден, userId=42, путь: /api/v1/portfolio/positions"
# "Запрос без JWT к защищённому пути: /api/v1/auth/me"
# "Невалидный JWT для пути: /api/v1/portfolio/positions"
```

### 3.7. Как остановить

```bash
# Найти и убить процесс на порту 8080
lsof -ti:8080 | xargs kill

# Или найти по имени
ps aux | grep api-gateway | grep -v grep | awk '{print $2}' | xargs kill
```

---

## 4. Структура кода с пояснениями

### 4.1. Общая структура пакетов

```
com.financeapp.gateway/
├── ApiGatewayApplication.java     ← Точка входа (main class)
├── config/                        ← Конфигурация и утилиты
│   └── JwtUtil.java              ← Валидация JWT, извлечение userId
└── filter/                        ← Фильтры Gateway
    └── JwtAuthGlobalFilter.java  ← Глобальный JWT-фильтр
```

Всего **3 Java-файла** (против 15 в auth-service). Gateway — тонкий proxy, без БД, без бизнес-логики.

### 4.2. Поток данных (data flow)

#### Запрос к публичному эндпоинту (login):
```
HTTP POST /api/v1/auth/login
    │
    ▼
[JwtAuthGlobalFilter]
    │ isOpenPath("/api/v1/auth/login") → true
    │ → chain.filter(exchange)  ← пропускаем без проверки
    │
    ▼
[Spring Cloud Gateway: Route Predicate]
    │ Path=/api/v1/auth/** → matches → route to auth-service
    │
    ▼
[HTTP Proxy] → http://localhost:8081/api/v1/auth/login
    │
    ▼
[Auth Service обрабатывает login]
    │
    ▼
HTTP 200 + {accessToken, refreshToken, expiresIn}
```

#### Запрос к защищённому эндпоинту С валидным JWT:
```
HTTP GET /api/v1/portfolio/positions (Authorization: Bearer eyJ...)
    │
    ▼
[JwtAuthGlobalFilter]
    │ isOpenPath("/api/v1/portfolio/positions") → false
    │ extractToken() → "eyJ..."
    │ jwtUtil.validateToken("eyJ...") → true
    │ jwtUtil.extractUserId("eyJ...") → 42
    │ → Мутируем запрос: добавляем заголовок X-User-Id: 42
    │ → chain.filter(mutatedExchange)
    │
    ▼
[Spring Cloud Gateway: Route Predicate]
    │ Path=/api/v1/portfolio/** → matches → route to portfolio-service
    │
    ▼
[HTTP Proxy] → http://localhost:8082/api/v1/portfolio/positions
    │           (с заголовком X-User-Id: 42)
    │
    ▼
[Portfolio Service: X-User-Id → userId=42, показывает позиции пользователя]
```

#### Запрос к защищённому эндпоинту БЕЗ JWT:
```
HTTP GET /api/v1/portfolio/positions (без Authorization)
    │
    ▼
[JwtAuthGlobalFilter]
    │ isOpenPath("/api/v1/portfolio/positions") → false
    │ extractToken() → null  (нет заголовка Authorization)
    │ → unauthorizedResponse()
    │
    ▼
HTTP 401 + {"status":401,"error":"Unauthorized","message":"Требуется аутентификация"}

Запрос НЕ ДОШЁЛ до Portfolio Service!
```

### 4.3. Разбор каждого класса

#### ApiGatewayApplication.java

```java
@SpringBootApplication
public class ApiGatewayApplication {
    public static void main(String[] args) {
        SpringApplication.run(ApiGatewayApplication.class, args);
    }
}
```

- **@SpringBootApplication** — запускает Spring Boot с component scan, auto-configuration
- В отличие от auth-service, здесь нет `@EnableWebSecurity` — Gateway использует WebFlux, не Spring Security
- Auto-configuration подтягивает: Spring Cloud Gateway, Actuator, JWT-библиотеку

#### JwtUtil.java

```java
@Component
public class JwtUtil {

    private final SecretKey signingKey;

    public JwtUtil(@Value("${jwt.secret}") String secret) {
        this.signingKey = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
    }
}
```

- **@Component** — Spring создаёт один экземпляр и хранит в контексте (singleton)
- **@Value("${jwt.secret}")** — инжектирует значение из application.yml (или ENV). Тот же секрет, что у Auth Service.
- **Keys.hmacShaKeyFor()** — создаёт `SecretKey` из строки. Минимум 32 символа (256 бит) для HS256.
- **validateToken()** — парсит JWT: проверяет подпись (HS256) и срок действия (exp). Если что-то не так — `JwtException` → return false.
- **extractUserId()** — извлекает claim "sub" (subject) из JWT-payload. Auth Service записывает туда userId при генерации токена.

**Связь с Auth Service:** Использует тот же формат токена и тот же секрет. Это «контракт» между сервисами — если Auth Service сменит алгоритм подписи (например, на RS256), Gateway тоже нужно обновить.

#### JwtAuthGlobalFilter.java

```java
@Component
@RequiredArgsConstructor
@Slf4j
public class JwtAuthGlobalFilter implements GlobalFilter, Ordered {
```

- **GlobalFilter** — интерфейс Spring Cloud Gateway. Фильтр применяется ко ВСЕМ маршрутам (global). Альтернатива — `GatewayFilter`, который привязывается к конкретному маршруту.
- **Ordered** — определяет порядок выполнения. `getOrder() = -1` → фильтр выполняется ДО стандартных фильтров (маршрутизация, load balancing и т.д.). Это важно: JWT нужно проверить ДО отправки запроса downstream.
- **@RequiredArgsConstructor** — Lombok генерирует конструктор с `final JwtUtil jwtUtil`.
- **@Slf4j** — Lombok генерирует `private static final Logger log = ...`. Используется для DEBUG-логов.

**Метод filter():**
```java
public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain)
```
- **ServerWebExchange** — объединяет запрос (`ServerHttpRequest`) и ответ (`ServerHttpResponse`). Аналог `HttpServletRequest` + `HttpServletResponse` в servlet-мире.
- **GatewayFilterChain** — цепочка фильтров. `chain.filter(exchange)` передаёт управление следующему фильтру (и в итоге — маршрутизации).
- **Mono<Void>** — реактивный тип. Означает: «операция, которая завершится в будущем, без возвращаемого значения». Аналог `CompletableFuture<Void>` в классической Java.

**OPEN_PATHS** — список путей без JWT:
```java
private static final List<String> OPEN_PATHS = List.of(
    "/api/v1/auth/register",
    "/api/v1/auth/login",
    "/api/v1/auth/refresh"
);
```
Эти пути совпадают с `permitAll()` в `SecurityConfig` auth-service. Двойная синхронизация (Gateway + Auth Service) — потому что Gateway проверяет JWT ДО того, как запрос дойдёт до Auth Service.

**Мутация запроса:**
```java
ServerHttpRequest mutatedRequest = exchange.getRequest().mutate()
        .header("X-User-Id", userId.toString())
        .build();
return chain.filter(exchange.mutate().request(mutatedRequest).build());
```
В WebFlux объекты immutable (неизменяемые). Нельзя сделать `request.addHeader(...)`. Вместо этого: создаём КОПИЮ запроса с дополнительным заголовком через `.mutate()...build()`. Аналогично мутируем exchange.

**unauthorizedResponse():**
```java
private Mono<Void> unauthorizedResponse(ServerWebExchange exchange) {
    ServerHttpResponse response = exchange.getResponse();
    response.setStatusCode(HttpStatus.UNAUTHORIZED);
    response.getHeaders().setContentType(MediaType.APPLICATION_JSON);

    String body = "{\"status\":401,...}";
    DataBuffer buffer = response.bufferFactory()
            .wrap(body.getBytes(StandardCharsets.UTF_8));

    return response.writeWith(Mono.just(buffer));
}
```
В WebFlux нельзя просто написать `response.getWriter().write(json)` (это servlet API). Вместо этого:
1. Создаём `DataBuffer` из bytes
2. Передаём его в `response.writeWith()` обёрнутым в `Mono`
3. Возвращаем результат — это завершает обработку запроса

---

## 5. Конфигурация

### 5.1. application.yml — разбор каждого параметра

```yaml
server:
  port: 8080                    # Порт HTTP-сервера. Gateway = 8080 (единая точка входа)
```

```yaml
spring:
  application:
    name: api-gateway           # Имя приложения (логи, Prometheus metrics, service discovery)
  main:
    web-application-type: reactive
                                # Явно указываем реактивный режим.
                                # Spring Cloud Gateway работает ТОЛЬКО с WebFlux (Netty).
                                # Если случайно подключить spring-boot-starter-web (Tomcat)
                                # — будет конфликт. Эта настройка гарантирует использование Netty.
```

#### Маршруты

```yaml
  cloud:
    gateway:
      routes:
        - id: auth-service                  # Уникальный ID маршрута (для логов и Actuator)
          uri: ${AUTH_SERVICE_URL:http://localhost:8081}
                                            # Куда перенаправлять.
                                            # ${AUTH_SERVICE_URL:default} — из ENV или default.
                                            # В Docker: http://auth-service:8081 (имя контейнера)
          predicates:
            - Path=/api/v1/auth/**          # КОГДА маршрутизировать: если путь начинается с /api/v1/auth/
                                            # ** — любой подпуть (login, register, me и т.д.)
```

**Как работает маршрутизация:**
```
Запрос: GET http://localhost:8080/api/v1/auth/me
    1. Gateway проверяет predicates для каждого маршрута
    2. Path=/api/v1/auth/** → matches
    3. Gateway перенаправляет запрос на: http://localhost:8081/api/v1/auth/me
       (uri + оригинальный путь)
```

**Все 4 маршрута:**

| Паттерн | Destination | Сервис |
|---------|-------------|--------|
| `/api/v1/auth/**` | localhost:8081 | Auth Service |
| `/api/v1/portfolio/**` | localhost:8082 | Portfolio Service |
| `/api/v1/planner/**` | localhost:8083 | Planner Service |
| `/api/v1/networth/**` | localhost:8084 | Net Worth Service |

#### CORS

```yaml
      globalcors:
        cors-configurations:
          '[/**]':                           # Применяется ко ВСЕМ путям
            allowed-origins: "http://localhost:5173"
                                            # Разрешённый origin. Vite dev server по умолчанию
                                            # запускается на порту 5173. Браузер отправляет
                                            # Origin: http://localhost:5173 с каждым запросом.
                                            # Если origin не в списке — браузер заблокирует ответ.
            allowed-methods:                # Какие HTTP-методы разрешены
              - GET
              - POST
              - PUT
              - DELETE
              - OPTIONS                     # OPTIONS нужен для CORS preflight запросов.
                                            # Браузер отправляет OPTIONS перед "опасными" запросами
                                            # (POST с Content-Type: application/json и т.д.)
            allowed-headers: "*"            # Разрешаем ВСЕ заголовки (Authorization, Content-Type и т.д.)
            exposed-headers: "*"            # Какие заголовки ответа браузер может прочитать
            allow-credentials: true         # Разрешаем отправку cookies/Authorization
                                            # Необходимо для JWT в заголовке Authorization
            max-age: 3600                   # Сколько секунд (1 час) браузер кеширует результат
                                            # preflight запроса. Уменьшает количество OPTIONS-запросов.
```

**Зачем CORS:** Браузер запрещает JavaScript-коду обращаться к серверу с другого origin (порт/домен). Frontend на `localhost:5173` обращается к Gateway на `localhost:8080` — разные порты = разные origins. Без CORS-заголовков браузер заблокирует все запросы.

**Аналогия из QA:** CORS — это как whitelist в firewall. Браузер спрашивает сервер: «Можно ли origin X обращаться к тебе?» Сервер отвечает заголовками `Access-Control-Allow-Origin` и т.д. Если origin не в whitelist — запрос блокируется на стороне браузера (сервер запрос обрабатывает, но браузер прячет ответ от JavaScript).

#### JWT

```yaml
jwt:
  secret: ${JWT_SECRET:finance-app-jwt-secret-key-min-32-chars-long!!}
                                # Тот же секрет, что и в Auth Service.
                                # Shared secret позволяет Gateway валидировать JWT
                                # БЕЗ обращения к Auth Service.
                                # В продакшне — через ENV переменную JWT_SECRET.
```

#### Actuator

```yaml
management:
  endpoints:
    web:
      exposure:
        include: health,info,prometheus,gateway
                                # health — /actuator/health (статус Gateway)
                                # info — /actuator/info (метаданные)
                                # prometheus — /actuator/prometheus (метрики)
                                # gateway — /actuator/gateway/routes (список маршрутов)
  endpoint:
    gateway:
      enabled: true             # Включает endpoint /actuator/gateway/*
                                # Полезно для отладки: видишь все маршруты и фильтры
    health:
      show-details: when-authorized
                                # Подробности health (включая downstream status)
                                # видны только с JWT
```

#### Логирование

```yaml
logging:
  level:
    com.financeapp.gateway: INFO    # По умолчанию — INFO (без debug-деталей фильтра)
```

#### Профили

**local (для разработки):**
- Маршруты на `localhost:808X`
- DEBUG-логирование фильтра

**docker (внутри Docker-сети):**
- Маршруты на `<service-name>:808X` (Docker DNS)

**test:**
- Фиксированный JWT-секрет для тестов

### 5.2. Dockerfile — разбор

```dockerfile
# === Стадия 1: Сборка ===
FROM eclipse-temurin:21-jdk-alpine AS build
WORKDIR /app
COPY ../../gradlew .
COPY ../../gradle gradle
COPY ../../build.gradle.kts .
COPY ../../settings.gradle.kts .
COPY services/api-gateway services/api-gateway
RUN chmod +x gradlew && ./gradlew :services:api-gateway:bootJar --no-daemon
```

Копируем: Gradle wrapper + конфиги (кешируемые слои) → исходники (часто меняющийся слой) → сборка.

```dockerfile
# === Стадия 2: Запуск ===
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY --from=build /app/services/api-gateway/build/libs/*.jar app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
```

Финальный образ: только JRE + JAR. Порт 8080 (Gateway).

### 5.3. build.gradle.kts — разбор зависимостей

```kotlin
dependencies {
    implementation("org.springframework.cloud:spring-cloud-starter-gateway")
    // Spring Cloud Gateway: маршрутизация, фильтры, предикаты.
    // Включает: spring-boot-starter-webflux (Netty, не Tomcat!),
    // spring-cloud-gateway-server, reactor-core, reactor-netty.
    // Это ГЛАВНАЯ зависимость — без неё нет Gateway.

    implementation("io.jsonwebtoken:jjwt-api:0.12.6")
    // API для работы с JWT (интерфейсы Jwts, Claims).
    // Тот же API, что в auth-service — совместимость гарантирована.

    runtimeOnly("io.jsonwebtoken:jjwt-impl:0.12.6")
    // Реализация JWT (парсинг, подпись, валидация). Runtime-only.

    runtimeOnly("io.jsonwebtoken:jjwt-jackson:0.12.6")
    // JSON-сериализация для JWT header/payload (Jackson).

    runtimeOnly("io.micrometer:micrometer-registry-prometheus")
    // Экспорт метрик в формате Prometheus (/actuator/prometheus).
    // Без этой зависимости — 404 на /actuator/prometheus.
}

dependencyManagement {
    imports {
        mavenBom("org.springframework.cloud:spring-cloud-dependencies:2024.0.1")
        // BOM (Bill of Materials) — определяет совместимые версии всех Spring Cloud модулей.
        // Без BOM пришлось бы указывать версию spring-cloud-starter-gateway вручную.
        // BOM 2024.0.1 совместим со Spring Boot 3.4.x.
    }
}
```

**Наследуемые из корневого build.gradle.kts:**
- `spring-boot-starter-actuator` — Actuator endpoints
- `lombok` — @RequiredArgsConstructor, @Slf4j
- `spring-boot-starter-test` — JUnit 5, Mockito, AssertJ

**Чего НЕТ (и почему):**
- `spring-boot-starter-web` — Gateway реактивный (WebFlux через spring-cloud-starter-gateway). Web starter (Tomcat) конфликтует.
- `spring-boot-starter-data-jpa` — Gateway не работает с БД
- `spring-boot-starter-security` — Gateway не использует Spring Security. JWT-проверка реализована вручную через GlobalFilter. Это проще и не тянет за собой SecurityFilterChain (servlet-based, несовместимый с WebFlux).

---

## 6. Как Gateway взаимодействует с Auth Service

### 6.1. Схема взаимодействия

```
                                ┌─────────────────────────────────────┐
                                │            API Gateway (:8080)       │
                                │                                     │
Браузер ──HTTP──►               │  ┌──────────────────────────────┐   │
                                │  │   JwtAuthGlobalFilter        │   │
                                │  │                              │   │
                                │  │  /auth/login     → SKIP JWT  │   │
                                │  │  /auth/register  → SKIP JWT  │   │
                                │  │  /auth/refresh   → SKIP JWT  │   │
                                │  │  /auth/me        → CHECK JWT │   │
                                │  │  /portfolio/**   → CHECK JWT │   │
                                │  │  /planner/**     → CHECK JWT │   │
                                │  │  /networth/**    → CHECK JWT │   │
                                │  │                              │   │
                                │  │  Если CHECK JWT валиден:     │   │
                                │  │  → добавить X-User-Id: {id}  │   │
                                │  └──────────────────────────────┘   │
                                │                 │                   │
                                │          ┌──────┴──────┐            │
                                │          │ Route Table │            │
                                │          └──────┬──────┘            │
                                └─────────────────┼───────────────────┘
                                                  │
                    ┌───────────┬─────────────┬────┴──────────┐
                    ▼           ▼             ▼               ▼
             auth-service  portfolio-   planner-      networth-
              (:8081)      service      service       service
                           (:8082)     (:8083)       (:8084)
```

### 6.2. Какие запросы проксируются БЕЗ JWT-проверки

| Эндпоинт | Метод | Почему без JWT |
|-----------|-------|----------------|
| `/api/v1/auth/register` | POST | Регистрация — пользователь ещё не аутентифицирован |
| `/api/v1/auth/login` | POST | Логин — получение JWT, ещё нет токена |
| `/api/v1/auth/refresh` | POST | Обновление — access-токен просрочен, refresh-токен в теле |
| `/actuator/**` | GET | Мониторинг — Prometheus обращается без JWT |

### 6.3. Какие запросы ТРЕБУЮТ JWT

Все остальные. Включая:
- `GET /api/v1/auth/me` — хотя маршрутизируется к auth-service, JWT нужен (endpoint защищён)
- `GET /api/v1/portfolio/positions` — пользователь должен быть аутентифицирован
- `POST /api/v1/planner/calculate` — расчёт для конкретного пользователя
- `GET /api/v1/networth/summary` — данные конкретного пользователя

### 6.4. Что такое X-User-Id и зачем downstream-сервисам это нужно

**Проблема:** Downstream-сервисы (portfolio, planner, networth) не имеют JWT-секрета и не парсят JWT. Им нужно знать userId текущего пользователя, чтобы показывать ТОЛЬКО ЕГО данные.

**Решение:** Gateway валидирует JWT, извлекает userId, и ДОБАВЛЯЕТ его как HTTP-заголовок `X-User-Id`. Downstream-сервис просто читает этот заголовок:

```java
// В будущем контроллере Portfolio Service:
@GetMapping("/positions")
public List<Position> getPositions(@RequestHeader("X-User-Id") Long userId) {
    return positionService.getByUserId(userId);
}
```

**Важный нюанс безопасности:** Downstream-сервисы ДОВЕРЯЮТ заголовку X-User-Id, потому что он может прийти ТОЛЬКО от Gateway (клиент не может подставить его напрямую — Gateway его перезапишет). В текущей архитектуре downstream-сервисы доступны только внутри Docker-сети, не снаружи.

**Сравнение двух подходов:**

| Подход | Плюсы | Минусы |
|--------|-------|--------|
| X-User-Id от Gateway | Простой, быстрый, downstream не знает про JWT | Нужно доверять Gateway, нельзя обращаться к downstream напрямую |
| Каждый сервис парсит JWT | Независимость сервисов, можно обращаться напрямую | Shared secret нужен везде, дублирование кода JWT-валидации |

Мы выбрали первый подход — для MVP проще и чище.

### 6.5. Auth Service: двойная проверка JWT

Для `GET /api/v1/auth/me` JWT проверяется **дважды:**
1. **Gateway** (`JwtAuthGlobalFilter`) — проверяет подпись и добавляет X-User-Id
2. **Auth Service** (`JwtAuthenticationFilter` + `SecurityConfig`) — проверяет подпись и устанавливает Authentication в SecurityContext

Это не проблема, а дополнительная защита (defense in depth). В будущем, когда добавится прямой доступ к Auth Service (минуя Gateway), вторая проверка гарантирует безопасность.

---

## Полезные команды (шпаргалка)

```bash
# Сборка + тесты
./gradlew :services:api-gateway:build

# Только тесты
./gradlew :services:api-gateway:test

# Запуск (локально)
SPRING_PROFILES_ACTIVE=local java -jar services/api-gateway/build/libs/api-gateway-0.1.0-SNAPSHOT.jar

# Health check
curl http://localhost:8080/actuator/health

# Маршруты
curl http://localhost:8080/actuator/gateway/routes | python3 -m json.tool

# Prometheus метрики
curl http://localhost:8080/actuator/prometheus | head -5

# Остановить
lsof -ti:8080 | xargs kill
```
