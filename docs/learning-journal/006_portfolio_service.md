# 006. Portfolio Service — CRUD сделок и расчёт позиций

**Дата:** 2026-03-12
**Шаг плана:** Step 1.2 — Portfolio Service (CRUD Trades, Positions)
**Время работы агента:** ~20 минут

## Что было сделано

Реализован полноценный микросервис для управления инвестиционным портфелем:

### Созданные файлы (~30):
- **build.gradle.kts** — добавлены H2 (тесты), micrometer-registry-prometheus
- **application.yml** — 3 профиля (local/docker/test), исключение KafkaAutoConfiguration в тестах
- **Liquibase миграции** — 3 таблицы: trades, portfolio_positions, import_history
- **3 enum** — InstrumentType, TradeType, TradeSource
- **3 entity** — Trade, PortfolioPosition, ImportHistory
- **5 DTO** — TradeRequest, TradeResponse, PortfolioPositionResponse, PortfolioSummaryResponse, ErrorResponse
- **2 repository** — TradeRepository, PortfolioPositionRepository
- **3 exception** — TradeNotFoundException, InsufficientQuantityException, GlobalExceptionHandler
- **1 mapper** — TradeMapper
- **3 service** — PortfolioCalculationService, TradeService, PortfolioQueryService
- **2 controller** — TradeController, PortfolioController
- **2 тест-класса** — TradeServiceTest (6 тестов), PortfolioCalculationServiceTest (5 тестов)

## Какие технологии и концепции задействованы

- **Spring Data JPA** — ORM для работы с PostgreSQL. Описываем таблицы как Java-классы (Entity) с аннотациями `@Entity`, `@Table`. Repository-интерфейсы автоматически генерируют SQL по имени метода (например, `findByUserIdAndTicker` → `SELECT * FROM trades WHERE user_id = ? AND ticker = ?`).

- **Liquibase** — версионирование схемы БД. Работает как "git для базы данных": каждое изменение описывается в YAML-файле (changeset) и применяется один раз при старте. Если добавить новую таблицу — создаём новый changeset, Liquibase сам поймёт, какие миграции уже применены.

- **Jakarta Validation** — декларативная валидация входных данных. Вместо ручных `if (field == null)` используем аннотации `@NotNull`, `@Positive`, `@Size` прямо на полях DTO. Spring автоматически проверяет и возвращает 400 с описанием ошибок.

- **@Transactional** — управление транзакциями. Гарантирует, что несколько операций (сохранение сделки + пересчёт позиции) выполняются атомарно: либо обе успешны, либо обе откатываются. Аналогия из тестирования: это как setup/teardown — если тест упал, все изменения откатываются.

- **@RestControllerAdvice** — глобальный обработчик ошибок. Перехватывает исключения из всех контроллеров и преобразует в стандартный JSON-ответ. Без него Spring вернёт HTML-страницу с ошибкой.

- **BigDecimal** — точная арифметика для финансовых расчётов. `double` и `float` теряют точность (например, `0.1 + 0.2 != 0.3`). BigDecimal хранит числа как строки и считает точно, но требует явно указывать `RoundingMode` при делении.

- **VWAP (Volume-Weighted Average Price)** — средневзвешенная цена покупки. Формула: `sum(buy.qty * buy.price) / sum(buy.qty)`. Используется для расчёта средней цены входа в позицию.

- **H2 Database** — in-memory БД для тестов. Запускается в памяти, не требует внешнего PostgreSQL. Liquibase применяет те же миграции, что и в production — тесты работают с реальной схемой.

## Архитектурные решения в этом шаге

### 1. Trades = Source of Truth, Positions = Cache
Позиции портфеля (`portfolio_positions`) — кэш, который ВСЕГДА пересчитывается из всех сделок (`trades`). При любой мутации (create/update/delete trade) вызывается `recalculatePosition()`.

**Альтернатива:** инкрементальный пересчёт (прибавить/вычесть дельту). Быстрее, но сложнее и рискованнее — ошибка накапливается. Пересчёт из всех сделок надёжнее для MVP.

### 2. Три сервиса вместо одного
- `TradeService` — CRUD сделок
- `PortfolioCalculationService` — пересчёт позиций (write)
- `PortfolioQueryService` — чтение позиций и сводки (read)

Разделение по принципу CQRS (Command Query Responsibility Segregation): запись и чтение в разных сервисах. Упрощает тестирование и будущее масштабирование.

### 3. userId из заголовка X-User-Id
API Gateway валидирует JWT и проставляет `X-User-Id`. Portfolio Service не имеет Spring Security — доверяет Gateway. Это упрощает сервис и избегает дублирования JWT-логики.

### 4. Kafka отключён в тестах
`spring.autoconfigure.exclude: KafkaAutoConfiguration` — без этого тесты будут пытаться подключиться к Kafka broker и падать с таймаутом.

## Ключевые фрагменты кода с пояснениями

### VWAP-расчёт позиции

```java
// PortfolioCalculationService.java
@Transactional
public void recalculatePosition(Long userId, String ticker) {
    List<Trade> trades = tradeRepository.findByUserIdAndTicker(userId, ticker);

    // Суммируем все покупки отдельно от продаж
    int buyQuantity = 0;
    BigDecimal buyTotal = BigDecimal.ZERO;
    int sellQuantity = 0;

    for (Trade trade : trades) {
        if (trade.getTradeType() == TradeType.BUY) {
            buyQuantity += trade.getQuantity();
            // buyTotal = сумма (цена × количество) для всех покупок
            buyTotal = buyTotal.add(
                trade.getPrice().multiply(BigDecimal.valueOf(trade.getQuantity()))
            );
        } else {
            sellQuantity += trade.getQuantity();
        }
    }

    int totalQuantity = buyQuantity - sellQuantity;

    // Если все бумаги проданы — удаляем позицию из кэша
    if (totalQuantity <= 0) {
        positionRepository.deleteByUserIdAndTicker(userId, ticker);
        return;
    }

    // VWAP = sum(buy.qty × buy.price) / sum(buy.qty)
    // Обязательно указываем scale и RoundingMode,
    // иначе BigDecimal бросит ArithmeticException для бесконечных дробей
    BigDecimal averagePrice = buyTotal.divide(
        BigDecimal.valueOf(buyQuantity), 6, RoundingMode.HALF_UP
    );
}
```

### Валидация продажи

```java
// TradeService.java — проверка перед продажей
private void validateSellQuantity(Long userId, String ticker, int sellQuantity) {
    var trades = tradeRepository.findByUserIdAndTicker(userId, ticker);
    // Считаем текущее количество: покупки минус продажи
    int currentQuantity = trades.stream()
            .mapToInt(t -> t.getTradeType() == TradeType.BUY
                    ? t.getQuantity() : -t.getQuantity())
            .sum();

    if (currentQuantity < sellQuantity) {
        throw new InsufficientQuantityException(ticker, currentQuantity, sellQuantity);
    }
}
```

### GlobalExceptionHandler — обработка ошибок валидации

```java
// Перехватываем MethodArgumentNotValidException (Spring бросает при @Valid)
@ExceptionHandler(MethodArgumentNotValidException.class)
public ResponseEntity<ErrorResponse> handleValidation(MethodArgumentNotValidException ex) {
    // Собираем все ошибки валидации в map: поле → сообщение
    Map<String, String> validationErrors = new HashMap<>();
    ex.getBindingResult().getFieldErrors().forEach(fieldError ->
            validationErrors.put(fieldError.getField(), fieldError.getDefaultMessage())
    );

    // Возвращаем 400 с validationErrors
    // @JsonInclude(NON_NULL) — если нет ошибок валидации, поле не попадёт в JSON
    ErrorResponse error = ErrorResponse.builder()
            .status(400)
            .error("Validation Error")
            .message("Ошибка валидации входных данных")
            .validationErrors(validationErrors)
            .build();
    return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(error);
}
```

## Что нового можно узнать (ссылки)

- [Spring Data JPA — Query Methods](https://docs.spring.io/spring-data/jpa/reference/jpa/query-methods.html) — как Spring генерирует SQL из имён методов
- [BigDecimal Best Practices](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/math/BigDecimal.html) — почему BigDecimal, а не double для финансов
- [VWAP (Investopedia)](https://www.investopedia.com/terms/v/vwap.asp) — объяснение формулы средневзвешенной цены

## Возможные проблемы и подводные камни

1. **BigDecimal.divide без RoundingMode** — если результат деления бесконечный (например, 1/3), Java бросит `ArithmeticException`. Всегда указывайте `scale` и `RoundingMode.HALF_UP`.

2. **Kafka в тестах** — без `spring.autoconfigure.exclude: KafkaAutoConfiguration` тесты будут пытаться подключиться к Kafka и упадут с таймаутом ~60 секунд.

3. **Unique constraint (user_id, ticker)** — при пересчёте позиции важно сначала проверить `findByUserIdAndTicker`, а не создавать новую — иначе `DataIntegrityViolationException`.

4. **updateTrade со сменой тикера** — нужно пересчитать позиции ОБОИХ тикеров (старого и нового). Легко забыть про старый.

5. **currentPrice = null** — пока Kafka не подключён, все позиции имеют `currentValue = null`, `unrealizedPnl = null`. Фронтенд должен это учитывать.

## Связь с предыдущими шагами

- **Step 0.1** (структура) → использовали готовый скелет с пустыми пакетами
- **Step 0.2** (Docker) → portfolio-db (PostgreSQL на порту 5442) уже настроен в docker-compose
- **Step 1.1** (Auth Service) → повторяем те же паттерны (Entity, DTO, Service, Repository, тесты с Mockito)
- **API Gateway** → проставляет X-User-Id заголовок, portfolio-service его читает из `@RequestHeader`
- **Market Data Service** → в будущем будет отправлять котировки в Kafka, portfolio-service подпишется и обновит `currentPrice`
