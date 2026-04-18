# 009. Net Worth Service — расчёт чистой стоимости

**Дата:** 2026-03-14
**Шаг плана:** Net Worth Service (из architecture_overview.md, раздел 3.5)
**Время работы агента:** ~25 минут

## Что было сделано

Реализован Net Worth Service — микросервис для расчёта чистой стоимости пользователя. Агрегирует ручные активы (вклады, недвижимость, автомобили), стоимость портфеля из Portfolio Service (REST-вызов) и обязательства (ипотека, кредиты). Хранит историю снэпшотов для графика динамики.

**Созданные файлы:**
- Enums: `AssetCategory` (DEPOSIT, REAL_ESTATE, VEHICLE, CASH, OTHER), `LiabilityCategory` (MORTGAGE, LOAN, DEBT, OTHER)
- Entities: `Asset`, `Liability`, `NetWorthSnapshot`
- Liquibase: 3 миграции (assets, liabilities, networth_snapshots)
- DTOs: `AssetRequest`, `AssetResponse`, `LiabilityRequest`, `LiabilityResponse`, `NetWorthSummaryResponse`, `NetWorthSnapshotResponse`, `PortfolioSummaryResponse`, `ErrorResponse`
- Repositories: `AssetRepository`, `LiabilityRepository`, `NetWorthSnapshotRepository`
- Mappers: `AssetMapper`, `LiabilityMapper`
- Services: `AssetService`, `LiabilityService`, `NetWorthCalculationService` (с REST-клиентом), `SnapshotService`
- Controllers: `AssetController`, `LiabilityController`, `NetWorthController`
- Exceptions: `AssetNotFoundException`, `LiabilityNotFoundException`, `GlobalExceptionHandler`
- Config: `RestClientConfig` (бин RestClient для вызовов к portfolio-service)
- Тесты: 4 тестовых класса, 17 unit-тестов (6 + 4 + 4 + 3)

## Какие технологии и концепции задействованы

- **RestClient (Spring 6.1+)** — современный синхронный HTTP-клиент. Рекомендуется для servlet-приложений (в отличие от WebClient, который предназначен для реактивных приложений). Позволяет делать межсервисные REST-вызовы с fluent API: `restClient.get().uri(...).header(...).retrieve().body(...)`.

- **Graceful Degradation** — паттерн отказоустойчивости. Если portfolio-service недоступен, Net Worth Service не падает с ошибкой, а возвращает `portfolioValue = 0`. Пользователь видит расчёт без портфеля (лучше частичный результат, чем ошибка 500).

- **Snapshot Pattern** — сохранение «слепка» данных на определённый момент. `NetWorthSnapshot` фиксирует состояние Net Worth на дату. Позволяет строить график динамики, даже если активы/обязательства изменились. Аналогия из QA: как скриншот тестового отчёта — фиксируешь результат, даже если потом баг пофиксили.

- **Enum-категории** — `AssetCategory` и `LiabilityCategory` ограничивают допустимые значения на уровне Java-типов. В БД хранятся как строки (`@Enumerated(EnumType.STRING)`), что удобнее числовых ID: в SQL-запросах видно `'MORTGAGE'` вместо `2`.

- **Межсервисное взаимодействие (REST)** — Net Worth Service вызывает Portfolio Service по HTTP для получения стоимости портфеля. Заголовок `X-User-Id` пробрасывается, чтобы Portfolio Service знал, чей портфель запрашивается.

## Архитектурные решения в этом шаге

### REST вместо Kafka для стоимости портфеля
**Решение:** Синхронный REST-вызов к Portfolio Service.
**Почему:** В MVP операция расчёта Net Worth выполняется по запросу пользователя (не в фоне). Синхронный вызов проще, результат нужен здесь и сейчас.
**Альтернатива:** Kafka-консьюмер мог бы кэшировать стоимость портфеля локально. Это убрало бы синхронную зависимость, но добавило бы сложность (eventual consistency, кэш-таблица). Kafka-зависимость оставлена в build.gradle.kts на будущее.

### Graceful Degradation при недоступности Portfolio Service
**Решение:** При ошибке REST-вызова возвращаем `portfolioValue = 0` и логируем предупреждение.
**Почему:** Net Worth без портфеля всё равно полезен (показывает ручные активы − обязательства). Ошибка 500 из-за временной недоступности Portfolio Service — плохой UX.

### Снэпшоты по запросу, не автоматические
**Решение:** Пользователь явно нажимает «Создать снэпшот» (`POST /api/v1/networth/snapshots`).
**Почему:** В MVP достаточно. Автоматическое создание по cron (раз в день/неделю) можно добавить позже через `@Scheduled`.

### Два отдельных Controller для Assets и Liabilities
**Решение:** `AssetController` и `LiabilityController` — раздельные контроллеры, а не один с параметром `type`.
**Почему:** Разные базовые пути (`/assets` и `/liabilities`), разные DTO (категории), разная семантика. Единый контроллер усложнил бы код без выгоды.

## Ключевые фрагменты кода с пояснениями

### REST-вызов к Portfolio Service с fallback

```java
// Получить стоимость портфеля из portfolio-service.
// Если portfolio-service недоступен — возвращаем 0 (graceful degradation).
BigDecimal fetchPortfolioValue(Long userId) {
    try {
        PortfolioSummaryResponse summary = portfolioRestClient.get()
                .uri("/api/v1/portfolio/summary")       // Путь к эндпоинту
                .header("X-User-Id", userId.toString()) // Проброс идентификатора
                .retrieve()                              // Выполнить запрос
                .body(PortfolioSummaryResponse.class);   // Десериализовать JSON → DTO

        if (summary != null && summary.getTotalValue() != null) {
            return summary.getTotalValue();
        }
    } catch (Exception e) {
        // Ловим ВСЕ исключения: Connection refused, timeout, 500 от портфеля...
        log.warn("Не удалось получить стоимость портфеля для userId={}: {}",
                userId, e.getMessage());
    }
    return BigDecimal.ZERO;  // Fallback: портфель = 0
}
```

**Зачем отдельный метод:** Изоляция логики REST-вызова. В тестах можно проверить поведение при недоступности портфеля.

### Формула расчёта Net Worth

```java
public NetWorthSummaryResponse calculateNetWorth(Long userId) {
    // 1. Ручные активы: sum(asset.value) для всех активов пользователя
    BigDecimal totalAssets = assets.stream()
            .map(Asset::getValue)
            .reduce(BigDecimal.ZERO, BigDecimal::add);

    // 2. Портфель: REST-вызов к portfolio-service
    BigDecimal portfolioValue = fetchPortfolioValue(userId);

    // 3. Обязательства: sum(liability.value)
    BigDecimal totalLiabilities = liabilities.stream()
            .map(Liability::getValue)
            .reduce(BigDecimal.ZERO, BigDecimal::add);

    // 4. Net Worth = (активы + портфель) - обязательства
    BigDecimal totalAssetsWithPortfolio = totalAssets.add(portfolioValue);
    BigDecimal netWorth = totalAssetsWithPortfolio.subtract(totalLiabilities);
    // ...
}
```

**Пример расчёта:**
- Вклад: 500K + Квартира: 15M = 15.5M (ручные активы)
- Портфель: 2M (из portfolio-service)
- Ипотека: 5M (обязательство)
- **Net Worth = (15.5M + 2M) - 5M = 12.5M**

### Создание снэпшота с привязкой к текущему расчёту

```java
@Transactional
public NetWorthSnapshotResponse createSnapshot(Long userId) {
    // Рассчитываем ТЕКУЩИЙ Net Worth
    NetWorthSummaryResponse summary = calculationService.calculateNetWorth(userId);

    // Сохраняем снэпшот с сегодняшней датой
    NetWorthSnapshot snapshot = NetWorthSnapshot.builder()
            .userId(userId)
            .snapshotDate(LocalDate.now())
            .totalAssets(summary.getTotalAssetsWithPortfolio())
            .totalLiabilities(summary.getTotalLiabilities())
            .netWorth(summary.getNetWorth())
            .portfolioValue(summary.getPortfolioValue())
            .build();

    snapshot = snapshotRepository.save(snapshot);
    return toResponse(snapshot);
}
```

**Зачем сохраняем `portfolioValue` отдельно:** Чтобы на графике истории можно было видеть, какую долю Net Worth составлял портфель на каждую дату.

## Что нового можно узнать (ссылки)

- [Spring RestClient — официальная документация](https://docs.spring.io/spring-framework/reference/integration/rest-clients.html#rest-restclient) — новый синхронный HTTP-клиент (замена RestTemplate)
- [Graceful Degradation vs Circuit Breaker](https://docs.spring.io/spring-cloud-circuitbreaker/reference/) — для продакшена стоит изучить Spring Cloud Circuit Breaker (Resilience4j) для более умной обработки отказов

## Возможные проблемы и подводные камни

1. **Portfolio Service недоступен** — текущая реализация просто возвращает 0. В продакшене стоит добавить Circuit Breaker (Resilience4j), чтобы после N ошибок не тратить время на таймауты, а сразу fallback'ить.

2. **Множественные снэпшоты в один день** — текущая реализация разрешает создавать несколько снэпшотов за одну дату. Для графика это может быть проблемой. Решение: добавить unique constraint на (user_id, snapshot_date) или показывать на графике только последний снэпшот за день.

3. **Валюты не конвертируются** — если у пользователя актив в USD, а обязательство в RUB, они складываются «как есть» (числа без конвертации). Для MVP приемлемо, но в будущем нужен сервис конвертации валют.

4. **RestClient таймаут** — по умолчанию RestClient не имеет таймаута. Если portfolio-service «зависнет», запрос к Net Worth тоже зависнет. Решение: настроить `HttpClient` с connection timeout и read timeout.

## Связь с предыдущими шагами

- **Шаг 001 (структура):** Использует монорепо-структуру со stub-файлами — NetWorthServiceApplication.java, Dockerfile, пустые пакеты были готовы.
- **Шаг 002 (Docker Compose):** networth-db (PostgreSQL, порт 5444) уже настроен в docker-compose.yml.
- **Шаг 004 (API Gateway):** Маршрут `/api/v1/networth/**` → networth-service:8084 уже настроен.
- **Шаг 006 (Portfolio Service):** Net Worth вызывает `GET /api/v1/portfolio/summary` для получения `totalValue`. Portfolio Service возвращает `PortfolioSummaryResponse` с полями `totalValue`, `totalInvested`, `numberOfPositions`.
- **Следующий шаг:** Kafka-интеграция (market-data → portfolio), фронтенд (Vue.js Dashboard), или автоматические снэпшоты по cron.
