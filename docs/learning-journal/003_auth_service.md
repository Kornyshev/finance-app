# 003. Auth Service: аутентификация через JWT

**Дата:** 2026-03-10
**Шаг плана:** Шаг 1.1 — Auth Service (JWT-аутентификация)
**Время работы агента:** ~40 минут

## Что было сделано

Создан полностью работающий Auth Service — первый микросервис в проекте. Реализует регистрацию, логин, обновление токенов и получение информации о текущем пользователе.

### Созданные файлы

**Entities (JPA):**
- `entity/User.java` — пользователь (email, passwordHash, firstName, lastName)
- `entity/RefreshToken.java` — refresh-токен (userId, token, expiresAt, revoked)

**Liquibase миграции:**
- `db/changelog/db.changelog-master.yaml` — мастер-файл
- `001-create-users-table.yaml` — таблица users с unique-индексом на email
- `002-create-refresh-tokens-table.yaml` — таблица refresh_tokens с FK на users

**Repositories:**
- `UserRepository.java` — findByEmail, existsByEmail
- `RefreshTokenRepository.java` — findByTokenAndRevokedFalse, revokeAllByUserId

**DTOs:**
- `RegisterRequest`, `LoginRequest`, `RefreshTokenRequest` — входные
- `AuthResponse`, `UserResponse`, `ErrorResponse` — выходные

**Services:**
- `JwtService.java` — генерация/валидация JWT, извлечение userId
- `AuthService.java` — бизнес-логика: register, login, refreshToken, getCurrentUser

**Security:**
- `JwtAuthenticationFilter.java` — фильтр извлечения JWT из заголовка Authorization
- `SecurityConfig.java` — конфигурация Spring Security (stateless, CSRF off, JWT)

**Controller:**
- `AuthController.java` — REST-эндпоинты: POST /register, /login, /refresh; GET /me

**Exceptions:**
- 4 кастомных исключения + GlobalExceptionHandler (@ControllerAdvice)

**Тесты:**
- `JwtServiceTest.java` — 10 unit-тестов
- `AuthServiceTest.java` — 11 unit-тестов

**Конфигурация:**
- `application.yml` — профили local/docker/test, JWT-настройки, Actuator

## Какие технологии и концепции задействованы

- **Spring Security** — фреймворк для аутентификации и авторизации. В контексте этого сервиса настроен как stateless (без сессий): каждый запрос должен содержать JWT-токен. Аналогия из QA: это как guard-clauses в тестах — если нет нужных предусловий (токена), тест (запрос) не будет выполнен.

- **JWT (JSON Web Token)** — формат токена для передачи аутентификационных данных. Состоит из 3 частей: header.payload.signature. Payload содержит userId и email, подписан секретным ключом (HMAC-SHA256). Сервер не хранит состояние сессии — вся информация внутри токена. Библиотека: `jjwt 0.12.6`.

- **BCrypt** — алгоритм хеширования паролей. Вместо хранения пароля в открытом виде, сохраняем его хеш. BCrypt специально медленный (cost factor = 10 по умолчанию), что защищает от brute-force атак. Даже при утечке БД, восстановить пароли практически невозможно.

- **Refresh Token Rotation** — при обновлении access-токена старый refresh-токен отзывается и выдаётся новый. Это защищает от повторного использования украденного refresh-токена: если злоумышленник использует украденный токен, а легитимный пользователь уже его обновил — токен будет невалиден.

- **Spring Data JPA** — ORM-фреймворк. Позволяет описывать таблицы как Java-классы (@Entity) и работать с БД через интерфейсы (Repository). SQL генерируется автоматически из имён методов (findByEmail → `SELECT * FROM users WHERE email = ?`).

- **Liquibase** — версионирование схемы БД. Каждое изменение описывается в YAML changelog-файле. При старте приложения Liquibase проверяет, какие миграции уже применены (через таблицу `databasechangelog`), и применяет новые. Это как git для структуры базы данных.

- **Jakarta Validation** — декларативная валидация входных данных через аннотации (@Email, @Size, @NotBlank). Ошибки валидации автоматически преобразуются в понятные JSON-ответы через GlobalExceptionHandler.

- **OncePerRequestFilter** — базовый класс для фильтров, который гарантирует вызов ровно один раз за HTTP-запрос (важно при forward/redirect). Наш JwtAuthenticationFilter наследует его и проверяет заголовок Authorization при каждом запросе.

## Архитектурные решения в этом шаге

### 1. Stateless JWT vs Sessions
**Выбор:** JWT без серверных сессий.
**Почему:** В микросервисной архитектуре сессии создают проблемы — нужен sticky session или распределённое хранилище (Redis). JWT самодостаточен: любой сервис может проверить токен без обращения к Auth Service.
**Альтернатива:** Redis-sessions — проще в реализации, но добавляет зависимость от Redis для каждого сервиса.

### 2. Access + Refresh Token Pair
**Выбор:** Короткоживущий access (1 час) + долгоживущий refresh (30 дней).
**Почему:** Access-токен проверяется без обращения к БД (быстро), но если утечёт — ограниченный ущерб (1 час). Refresh-токен хранится в БД и может быть отозван.
**Альтернатива:** Один долгоживущий токен — проще, но при утечке сложно отозвать.

### 3. Refresh Token как UUID (не JWT)
**Выбор:** UUID строка, хранится в БД.
**Почему:** Refresh-токен нужно уметь отзывать (при логауте, смене пароля). UUID в БД — полный контроль над жизненным циклом. JWT-refresh нельзя отозвать без blacklist.

### 4. userId как principal (не UserDetails)
**Выбор:** В SecurityContext хранится только userId (Long), не полный объект пользователя.
**Почему:** Для MVP этого достаточно. Контроллер получает userId из `Authentication.getPrincipal()` и запрашивает данные через сервис. Не нужен тяжёлый UserDetailsService.

### 5. Custom accessDeniedHandler для 401
**Выбор:** Настраиваем и authenticationEntryPoint, и accessDeniedHandler.
**Почему:** В Spring Security 6.4+ (Spring Boot 3.4.x) anonymous-запросы к protected-эндпоинтам попадают в `accessDeniedHandler` (не в `authenticationEntryPoint`). Без кастомного handler'а возвращается 403 вместо 401. Наш handler проверяет: если аутентификация null или anonymous — возвращает 401, иначе — 403.

## Ключевые фрагменты кода с пояснениями

### 1. SecurityConfig — обработка 401/403

```java
// В Spring Security 6.4+ anonymous-запросы к protected-эндпоинтам
// попадают в accessDeniedHandler, а не в authenticationEntryPoint.
// Поэтому проверяем тип аутентификации и возвращаем правильный код:
.exceptionHandling(exceptions -> exceptions
        .authenticationEntryPoint((request, response, authException) -> {
            // Вызывается для AuthenticationException (401)
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write(
                    "{\"status\":401,\"error\":\"Unauthorized\",...}");
        })
        .accessDeniedHandler((request, response, accessDeniedException) -> {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth == null || auth instanceof AnonymousAuthenticationToken) {
                // Не аутентифицирован → 401, не 403
                response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                // ...
            } else {
                // Аутентифицирован, но нет прав → 403
                response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                // ...
            }
        }))
```

**Ключевой урок:** В Spring Security 6.4 (Boot 3.4) `ExceptionTranslationFilter` направляет `AccessDeniedException` от anonymous-запросов в `accessDeniedHandler`, а не в `authenticationEntryPoint`. Это изменение поведения относительно документации и более ранних версий. Без custom `accessDeniedHandler` API возвращает 403 с пустым телом вместо 401 с JSON.

### 2. JwtAuthenticationFilter — извлечение и валидация токена

```java
@Override
protected void doFilterInternal(HttpServletRequest request,
        HttpServletResponse response, FilterChain filterChain)
        throws ServletException, IOException {

    // 1. Извлекаем токен из заголовка "Authorization: Bearer <token>"
    String token = extractToken(request);

    // 2. Если токен есть и валиден — устанавливаем аутентификацию
    if (token != null && jwtService.validateToken(token)) {
        Long userId = jwtService.extractUserId(token);

        // Создаём Authentication с userId как principal
        // List.of() — пустой список authorities (в MVP нет ролей)
        UsernamePasswordAuthenticationToken authentication =
                new UsernamePasswordAuthenticationToken(userId, null, List.of());

        SecurityContextHolder.getContext().setAuthentication(authentication);
    }
    // 3. Если токена нет — просто пропускаем дальше.
    //    Spring Security сам отклонит запрос к protected-эндпоинтам.

    filterChain.doFilter(request, response);
}
```

**Аналогия из QA:** Этот фильтр работает как middleware в тестовом фреймворке — проверяет предусловия (наличие токена) перед каждым «тестом» (запросом). Если предусловие выполнено — обогащает контекст (устанавливает userId). Если нет — пропускает, и дальше уже фреймворк решает, нужна ли аутентификация.

### 3. AuthService — Token Rotation при refresh

```java
public AuthResponse refreshToken(String refreshTokenValue) {
    // 1. Ищем refresh-токен в БД (только не отозванные)
    RefreshToken storedToken = refreshTokenRepository
            .findByTokenAndRevokedFalse(refreshTokenValue)
            .orElseThrow(() -> new InvalidTokenException("..."));

    // 2. Проверяем срок действия
    if (storedToken.getExpiresAt().isBefore(LocalDateTime.now())) {
        storedToken.setRevoked(true);        // Помечаем просроченный
        refreshTokenRepository.save(storedToken);
        throw new InvalidTokenException("...");
    }

    // 3. TOKEN ROTATION: отзываем старый токен
    storedToken.setRevoked(true);
    refreshTokenRepository.save(storedToken);

    // 4. Генерируем новую пару токенов
    User user = userRepository.findById(storedToken.getUserId())
            .orElseThrow(() -> new UserNotFoundException("..."));

    return generateTokenPair(user);
}
```

**Почему Token Rotation важен:** Если злоумышленник украл refresh-токен и использует его — легитимный пользователь при следующем обновлении обнаружит, что его токен уже отозван. Это сигнал о компрометации. Без rotation украденный токен мог бы использоваться параллельно с легитимным.

## Что нового можно узнать (ссылки)

- [Spring Security Architecture](https://docs.spring.io/spring-security/reference/servlet/architecture.html) — как работает цепочка фильтров (SecurityFilterChain). Критически важно для понимания порядка обработки запроса.
- [JWT Introduction](https://jwt.io/introduction) — визуальное объяснение структуры JWT-токена и алгоритмов подписи.
- [OWASP JWT Security Cheat Sheet](https://cheatsheetseries.owasp.org/cheatsheets/JSON_Web_Token_for_Java_Cheat_Sheet.html) — best practices по безопасности JWT (какие атаки возможны, как защищаться).

## Возможные проблемы и подводные камни

1. **Spring Security 6.4 и 403 vs 401:** В Spring Boot 3.4.x anonymous-запросы к protected-эндпоинтам возвращают 403 (не 401) если не настроен custom `accessDeniedHandler`. Документация Spring Security описывает поведение, при котором `authenticationEntryPoint` должен вызываться для anonymous-запросов, но на практике в 6.4 это не так. Решение: настроить оба handler'а.

2. **JWT Secret в application.yml:** Текущий секрет задан как дефолт (`${JWT_SECRET:finance-app-jwt-...}`). В продакшне ОБЯЗАТЕЛЬНО переопределить через переменную окружения. Если секрет утечёт — все выданные токены скомпрометированы.

3. **Refresh Token в БД без cleanup:** Отозванные и просроченные refresh-токены остаются в таблице. Со временем таблица будет расти. Нужен scheduled job для очистки (будет добавлен позже).

4. **H2 для тестов vs PostgreSQL для prod:** Тестовый профиль использует H2 (in-memory). Некоторые PostgreSQL-специфичные SQL-конструкции могут работать в H2, но не в Postgres и наоборот. Liquibase помогает, но стоит иметь integration-тесты с реальным Postgres (Testcontainers — в будущем).

5. **Один секрет для всех JWT:** Все access-токены подписаны одним ключом. Если другой микросервис будет проверять JWT — он тоже должен знать секрет. В будущем можно перейти на асимметричные ключи (RS256): Auth Service подписывает private key, остальные проверяют public key.

## Связь с предыдущими шагами

- **Шаг 0.1 (структура проекта):** Использовали созданную структуру `services/auth-service/` с Gradle-конфигурацией. Добавили зависимости (spring-security, jjwt, validation) в `build.gradle.kts`.

- **Шаг 0.2 (Docker Compose):** Auth Service подключается к PostgreSQL-контейнеру `finance-auth-db` (порт 5441). Liquibase-миграции автоматически создают таблицы при первом запуске. Actuator-метрики доступны для Prometheus.

- **Следующий шаг:** Auth Service будет использоваться всеми остальными микросервисами для проверки JWT-токенов. API Gateway будет проксировать запросы с заголовком Authorization.
