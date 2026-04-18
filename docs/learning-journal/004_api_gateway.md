# 004. API Gateway: маршрутизация и JWT-валидация

**Дата:** 2026-03-10
**Шаг плана:** API Gateway (Spring Cloud Gateway)
**Время работы агента:** ~15 минут

## Что было сделано

Создан API Gateway — единая точка входа для всех REST-запросов от фронтенда.

### Созданные/изменённые файлы

- `config/JwtUtil.java` — утилита для валидации JWT и извлечения userId (shared secret с Auth Service)
- `filter/JwtAuthGlobalFilter.java` — глобальный фильтр аутентификации (проверяет JWT на всех маршрутах, кроме публичных)
- `application.yml` — маршруты к 4 микросервисам, CORS-настройки, JWT-конфигурация, профили local/docker/test
- `build.gradle.kts` — добавлен micrometer-registry-prometheus
- `JwtUtilTest.java` — 8 unit-тестов
- `JwtAuthGlobalFilterTest.java` — 9 unit-тестов

Итого 17 тестов, все зелёные.

## Какие технологии и концепции задействованы

- **Spring Cloud Gateway** — реактивный API Gateway на базе Spring WebFlux и Netty (не Tomcat!). Принимает все входящие запросы и маршрутизирует их к нужному микросервису. Аналогия из QA: это как reverse proxy (Nginx) с программируемой логикой — можно добавить фильтры (проверка JWT, логирование, rate limiting).

- **GlobalFilter (Spring Cloud Gateway)** — фильтр, который применяется ко ВСЕМ маршрутам. В отличие от servlet-based OncePerRequestFilter (auth-service), работает с реактивными типами (Mono, Flux). Интерфейс `Ordered` определяет порядок выполнения.

- **Reactive Stack (WebFlux + Netty)** — Spring Cloud Gateway использует реактивный стек вместо servlet-based (Tomcat). Это значит: неблокирующий I/O, меньше потоков, лучше масштабируется для proxy-задач. Но API другой: `ServerWebExchange` вместо `HttpServletRequest`, `Mono<Void>` вместо void.

- **Shared Secret** — Gateway и Auth Service используют один и тот же JWT-секрет. Gateway валидирует токен БЕЗ обращения к Auth Service — это ключевое архитектурное решение для производительности.

- **X-User-Id заголовок** — после валидации JWT, Gateway добавляет заголовок `X-User-Id` к запросу, передаваемому downstream-сервису. Downstream-сервис доверяет этому заголовку (потому что Gateway уже проверил JWT). Аналогия: это как тест-фикстура, которая подготавливает контекст (userId) для всех последующих шагов.

## Архитектурные решения в этом шаге

### 1. GlobalFilter vs GatewayFilterFactory
**Выбор:** GlobalFilter (применяется ко всем маршрутам).
**Почему:** JWT-аутентификация нужна для ВСЕХ защищённых маршрутов. GlobalFilter проще — один фильтр с exclusion-list для публичных путей. GatewayFilterFactory пришлось бы подключать к каждому маршруту отдельно.

### 2. Маршруты в YAML vs Java-конфигурация
**Выбор:** YAML (application.yml).
**Почему:** Маршруты статичны и хорошо читаются в YAML. Java-конфигурация (RouteLocatorBuilder) нужна для динамических маршрутов или сложной логики — у нас простой pattern matching.

### 3. CORS на уровне Gateway
**Выбор:** CORS настроен в Gateway, а не в каждом микросервисе.
**Почему:** Все запросы от браузера идут через Gateway. CORS-заголовки нужно возвращать из точки, куда обращается браузер. Настройка CORS в каждом сервисе — дублирование.

## Ключевые фрагменты кода с пояснениями

### 1. JwtAuthGlobalFilter — реактивный JWT-фильтр

```java
@Override
public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
    String path = exchange.getRequest().getURI().getPath();

    // Публичные пути — пропускаем
    if (isOpenPath(path)) {
        return chain.filter(exchange);
    }

    String token = extractToken(exchange.getRequest());

    if (token == null || !jwtUtil.validateToken(token)) {
        return unauthorizedResponse(exchange);  // Mono<Void> — реактивный ответ
    }

    // Мутируем запрос: добавляем X-User-Id
    Long userId = jwtUtil.extractUserId(token);
    ServerHttpRequest mutatedRequest = exchange.getRequest().mutate()
            .header("X-User-Id", userId.toString())
            .build();

    return chain.filter(exchange.mutate().request(mutatedRequest).build());
}
```

**Отличие от servlet-фильтра:** В servlet-мире мы вызываем `filterChain.doFilter(request, response)` и потом выполнение продолжается. В реактивном мире мы ВОЗВРАЩАЕМ `Mono<Void>` — это «обещание» что работа будет выполнена. Не нужно вызывать `doFilter` — мы возвращаем результат `chain.filter()`.

### 2. Маршруты в YAML

```yaml
spring:
  cloud:
    gateway:
      routes:
        - id: auth-service
          uri: ${AUTH_SERVICE_URL:http://localhost:8081}
          predicates:
            - Path=/api/v1/auth/**
```

**predicates** — условия для маршрутизации. `Path=/api/v1/auth/**` означает: все запросы начинающиеся с `/api/v1/auth/` направляются на auth-service. Gateway передаёт запрос AS-IS (с тем же путём), не модифицируя URL.

## Что нового можно узнать (ссылки)

- [Spring Cloud Gateway Reference](https://docs.spring.io/spring-cloud-gateway/reference/) — официальная документация: маршруты, фильтры, предикаты
- [Project Reactor Reference](https://projectreactor.io/docs/core/release/reference/) — основы реактивного программирования (Mono, Flux)
- [CORS in Spring Cloud Gateway](https://docs.spring.io/spring-cloud-gateway/reference/spring-cloud-gateway/cors-configuration.html) — настройка CORS

## Возможные проблемы и подводные камни

1. **Два конструктора в Spring Bean:** JwtUtil изначально имел два конструктора (String для Spring, SecretKey для тестов). Spring не смог определить какой использовать → `No default constructor found`. Решение: один конструктор, тесты используют его напрямую.

2. **Reactive vs Servlet:** Spring Cloud Gateway — реактивный. Нельзя использовать `jakarta.servlet.*`, `OncePerRequestFilter`, `HttpServletRequest`. Нужны `ServerWebExchange`, `GlobalFilter`, `Mono<Void>`.

3. **Downstream service unavailable:** Когда маршрут ведёт на несуществующий сервис (portfolio:8082 пока не запущен), Gateway возвращает 500 (connection refused). В будущем можно добавить fallback через Circuit Breaker (Resilience4j).

4. **Shared secret sync:** JWT-секрет должен быть одинаковым у Auth Service и Gateway. Если обновить секрет в одном месте, но не в другом — все токены станут невалидными. В Docker Compose оба сервиса читают из одной ENV-переменной `JWT_SECRET`.

## Связь с предыдущими шагами

- **Шаг 0.1 (структура):** Использовали созданный скелет `services/api-gateway/` с build.gradle.kts и Dockerfile
- **Шаг 1.1 (Auth Service):** Gateway использует тот же JWT-секрет и формат токена. Тесты JwtUtil генерируют токены с тем же форматом (sub=userId, email claim) — гарантия совместимости.
