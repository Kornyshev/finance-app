# 006b. Portfolio Service — Deep Dive

**Дата:** 2026-03-12
**Шаг плана:** Step 1.2 — Portfolio Service (CRUD Trades, Positions)
**Связанный файл:** [006_portfolio_service.md](./006_portfolio_service.md) — краткая версия

---

## 1. Пошаговая хронология реализации

### Шаг 0: Анализ существующего скелета

**Что:** Перед написанием кода нужно было понять, что уже есть в проекте.

**Действия:**
1. Прочитали существующий `build.gradle.kts` — в нём уже были базовые зависимости (Spring Web, JPA, Validation, Kafka, Liquibase, PostgreSQL), но не было H2 для тестов и Prometheus для метрик.
2. Прочитали `application.yml` — была только базовая конфигурация без профилей (local/docker/test), без разделения datasource по профилям.
3. Прочитали `PortfolioServiceApplication.java` — стандартная точка входа, уже существовала.
4. Нашли `.gitkeep` файлы в пустых пакетах — они были созданы на шаге 0.1 (структура проекта) как заглушки для пустых директорий. После заполнения пакетов файлами `.gitkeep` были удалены.

**Результат:** Чёткое понимание того, что нужно добавить и что уже есть.

### Шаг 0.5: Изучение паттернов Auth Service

**Что:** Portfolio Service должен следовать тем же паттернам, что и Auth Service. Перед началом кодирования были прочитаны ВСЕ файлы Auth Service.

**Действия:**
1. Прочитали Entity (`User.java`, `RefreshToken.java`) — паттерн: `@Entity`, `@Table`, `@Getter/@Setter`, `@NoArgsConstructor/@AllArgsConstructor/@Builder`, `@CreationTimestamp/@UpdateTimestamp`.
2. Прочитали DTO (`RegisterRequest.java`, `AuthResponse.java`, `ErrorResponse.java`) — паттерн: Lombok `@Builder`, Jakarta Validation аннотации.
3. Прочитали Repository (`UserRepository.java`) — паттерн: `extends JpaRepository`, derived query methods.
4. Прочитали Service (`AuthService.java`) — паттерн: `@Service`, `@RequiredArgsConstructor`, `@Transactional`.
5. Прочитали Controller (`AuthController.java`) — паттерн: `@RestController`, `@RequestMapping`, `@Valid @RequestBody`.
6. Прочитали `GlobalExceptionHandler` — паттерн: `@RestControllerAdvice`, отдельный `@ExceptionHandler` для каждого типа ошибок.
7. Прочитали тесты (`AuthServiceTest.java`) — паттерн: `@ExtendWith(MockitoExtension.class)`, `@Mock`, `@InjectMocks`, `@DisplayName`, AssertJ assertions.
8. Прочитали Liquibase changeset — паттерн: YAML формат, `databaseChangeLog` → `changeSet` → `createTable`/`createIndex`.

**Результат:** Полная картина архитектурных паттернов. Все классы Portfolio Service написаны по тем же шаблонам.

**Почему это важно:** Консистентность. Когда все сервисы написаны одинаково, QA-инженеру или разработчику проще переключаться между ними — структура предсказуема.

### Шаг 1: build.gradle.kts + application.yml

**Что:** Обновление конфигурации сборки и профилей приложения.

**Действия:**
1. В `build.gradle.kts` добавили:
   - `runtimeOnly("io.micrometer:micrometer-registry-prometheus")` — для экспорта метрик в Prometheus
   - `testRuntimeOnly("com.h2database:h2")` — in-memory БД для тестов

2. В `application.yml` переписали полностью:
   - Общие настройки: JPA validate, Liquibase, Kafka, Actuator
   - Профиль `local`: PostgreSQL на `localhost:5442`, show-sql=true
   - Профиль `docker`: PostgreSQL на `portfolio-db:5432` (внутри Docker-сети)
   - Профиль `test`: H2 in-memory, **исключение KafkaAutoConfiguration**

**Результат:** Сервис может запускаться в трёх режимах без изменения кода.

**Ключевое решение — исключение Kafka в тестах:**
```yaml
spring:
  autoconfigure:
    exclude: org.springframework.boot.autoconfigure.kafka.KafkaAutoConfiguration
```
Без этой строки Spring Boot при старте тестов попытается создать `KafkaTemplate`, `ConsumerFactory` и другие бины. Они попытаются подключиться к Kafka брокеру на `localhost:9092`. Подключение упадёт по таймауту (~60 секунд), и тесты провалятся.

### Шаг 2: Liquibase миграции

**Что:** Создание схемы БД через Liquibase (4 файла).

**Действия:**
1. `db.changelog-master.yaml` — корневой файл, подключает все миграции в порядке:
   ```yaml
   databaseChangeLog:
     - include:
         file: db/changelog/001-create-trades-table.yaml
     - include:
         file: db/changelog/002-create-portfolio-positions-table.yaml
     - include:
         file: db/changelog/003-create-import-history-table.yaml
   ```
   **Порядок важен!** Liquibase выполняет миграции сверху вниз. Если одна таблица ссылается на другую (foreign key), зависимая должна быть ниже.

2. `001-create-trades-table.yaml` — основная таблица сделок (13 колонок + 2 индекса)
3. `002-create-portfolio-positions-table.yaml` — кэш позиций (12 колонок + unique constraint + индекс)
4. `003-create-import-history-table.yaml` — история импорта CSV (9 колонок + индекс)

**Результат:** При запуске приложения Liquibase автоматически создаёт все 3 таблицы и записывает в системную таблицу `DATABASECHANGELOG`, какие changeset'ы уже применены.

**Почему Liquibase, а не `ddl-auto: create`?**
- `ddl-auto: create` пересоздаёт таблицы при каждом запуске — данные теряются
- `ddl-auto: update` пытается «подогнать» схему, но часто делает это неправильно (не удаляет лишние колонки, не меняет типы)
- Liquibase — это «git для БД»: каждое изменение явное, ревёрсивное, версионированное

### Шаг 3: Enums + Entities + DTOs

**Что:** Создание доменной модели (11 файлов).

**Действия:**
1. **Enums** (3 файла):
   - `InstrumentType` — STOCK, BOND, ETF
   - `TradeType` — BUY, SELL
   - `TradeSource` — MANUAL, CSV_IMPORT

2. **Entities** (3 файла):
   - `Trade` — сущность сделки (source of truth)
   - `PortfolioPosition` — кэш позиции
   - `ImportHistory` — история импорта (для будущего функционала)

3. **DTOs** (5 файлов):
   - `TradeRequest` — входящие данные с валидацией
   - `TradeResponse` — ответ API для сделки
   - `PortfolioPositionResponse` — ответ API для позиции
   - `PortfolioSummaryResponse` — сводка по портфелю
   - `ErrorResponse` — унифицированный ответ при ошибках

**Результат:** Полная доменная модель без ошибок компиляции.

### Шаг 4: Repositories + Exceptions + Mapper

**Что:** Инфраструктурный слой (6 файлов).

**Действия:**
1. `TradeRepository` — 3 метода запросов (findByUserId с Pageable, findByUserIdAndId, findByUserIdAndTicker)
2. `PortfolioPositionRepository` — 3 метода (findByUserId, findByUserIdAndTicker, deleteByUserIdAndTicker)
3. `TradeNotFoundException` — бросается когда сделка с указанным id не найдена
4. `InsufficientQuantityException` — бросается при попытке продать больше, чем есть
5. `GlobalExceptionHandler` — перехватывает все исключения и возвращает стандартный JSON
6. `TradeMapper` — преобразование Entity ↔ DTO (3 метода: toEntity, toResponse, updateEntity)

**Результат:** Все зависимости для сервисного слоя готовы.

### Шаг 5: Services

**Что:** Бизнес-логика (3 файла).

**Действия:**
1. `PortfolioCalculationService` — расчёт VWAP, пересчёт позиций
2. `TradeService` — CRUD сделок с валидацией и автоматическим пересчётом
3. `PortfolioQueryService` — чтение позиций и формирование сводки

**Результат:** Полная бизнес-логика без ошибок.

### Шаг 6: Controllers

**Что:** REST API (2 файла).

**Действия:**
1. `TradeController` — 5 эндпоинтов для CRUD сделок
2. `PortfolioController` — 2 эндпоинта для чтения портфеля

**Результат:** Все эндпоинты готовы.

### Шаг 7: Unit Tests + Build

**Что:** Написание тестов и проверка сборки.

**Действия:**
1. Создали директорию `src/test/java/com/financeapp/portfolio/service/`
2. Написали `TradeServiceTest` — 6 тестов
3. Написали `PortfolioCalculationServiceTest` — 5 тестов
4. Запустили `./gradlew :services:portfolio-service:build`

**Результат сборки:**
```
> Task :services:portfolio-service:compileJava
> Task :services:portfolio-service:processResources
> Task :services:portfolio-service:classes
> Task :services:portfolio-service:resolveMainClassName
> Task :services:portfolio-service:bootJar
> Task :services:portfolio-service:jar
> Task :services:portfolio-service:assemble
> Task :services:portfolio-service:compileTestJava
> Task :services:portfolio-service:processTestResources NO-SOURCE
> Task :services:portfolio-service:testClasses
> Task :services:portfolio-service:test
> Task :services:portfolio-service:check
> Task :services:portfolio-service:build

BUILD SUCCESSFUL in 9s
7 actionable tasks: 7 executed
```

**Результат тестов:**
- `TradeServiceTest`: **6 tests, 0 failures, 0 errors** (0.055s)
- `PortfolioCalculationServiceTest`: **5 tests, 0 failures, 0 errors** (0.578s)
- **Итого: 11 тестов, все зелёные**

Сборка прошла с первой попытки без ошибок.

### Шаг 8: Финализация

**Что:** Удаление `.gitkeep` файлов из заполненных директорий.

**Действия:** Удалены 9 файлов `.gitkeep` из пакетов: config, controller, service, repository, entity, dto, mapper, exception, db/changelog.

**Почему:** `.gitkeep` нужны только для того, чтобы git отслеживал пустые директории. После добавления реальных файлов они становятся ненужными.

---

## 2. Проблемы и их решения

### Проблема: отсутствие ошибок при реализации

Реализация Portfolio Service прошла **без ошибок компиляции и тестирования** с первой попытки. Это результат:

1. **Предварительного анализа** — перед написанием каждого класса были прочитаны аналогичные классы из Auth Service
2. **Следования устоявшимся паттернам** — все Entity, DTO, Service, Controller написаны по одному шаблону
3. **Планирования** — перед реализацией был составлен подробный план с указанием каждого файла и его содержимого

### Потенциальные проблемы, которые МОГЛИ бы возникнуть (и как их предотвратили)

#### 2.1. BigDecimal.divide без RoundingMode

**Проблема:** Если написать `buyTotal.divide(BigDecimal.valueOf(buyQuantity))` без указания scale и RoundingMode, при бесконечном результате (например, 100 / 3 = 33.333...) Java бросит:
```
java.lang.ArithmeticException: Non-terminating decimal expansion; no exact representable decimal result.
```

**Как предотвратили:** Всегда указываем scale и RoundingMode:
```java
BigDecimal averagePrice = buyTotal.divide(BigDecimal.valueOf(buyQuantity), 6, RoundingMode.HALF_UP);
```

**Правило:** При ЛЮБОМ делении BigDecimal ВСЕГДА указывать: (делитель, кол-во знаков после запятой, режим округления).

#### 2.2. Kafka в тестах

**Проблема:** Без исключения KafkaAutoConfiguration Spring Boot попытается создать Kafka-бины и подключиться к брокеру. Тесты упадут с таймаутом.

**Как предотвратили:** В профиле `test` добавили:
```yaml
spring:
  autoconfigure:
    exclude: org.springframework.boot.autoconfigure.kafka.KafkaAutoConfiguration
```

#### 2.3. Unique Constraint violation

**Проблема:** Таблица `portfolio_positions` имеет unique constraint на `(user_id, ticker)`. Если при пересчёте позиции создать новый объект `PortfolioPosition` вместо обновления существующего, БД бросит `DataIntegrityViolationException`.

**Как предотвратили:** В `PortfolioCalculationService.recalculatePosition()` сначала ищем существующую позицию:
```java
PortfolioPosition position = positionRepository.findByUserIdAndTicker(userId, ticker)
        .orElse(PortfolioPosition.builder()  // создаём новую только если не нашли
                .userId(userId)
                .ticker(ticker)
                .build());
```

#### 2.4. Смена тикера при обновлении сделки

**Проблема:** Если пользователь при обновлении сделки меняет тикер (например, ошибся и записал SBER вместо GAZP), нужно пересчитать позиции ОБОИХ тикеров. Иначе старая позиция (SBER) будет содержать неправильные данные.

**Как предотвратили:**
```java
String oldTicker = trade.getTicker();
String newTicker = request.getTicker().toUpperCase();

// ... обновляем сделку ...

calculationService.recalculatePosition(userId, newTicker);
if (!oldTicker.equals(newTicker)) {
    calculationService.recalculatePosition(userId, oldTicker);
}
```

#### 2.5. @Transactional на deleteByUserIdAndTicker

**Проблема:** Spring Data JPA требует `@Transactional` для delete-методов, определённых по имени (derived delete). Без этого будет:
```
org.springframework.dao.InvalidDataAccessApiUsageException: No EntityManager with actual transaction available
```

**Как предотвратили:** Метод `recalculatePosition()`, который вызывает `deleteByUserIdAndTicker()`, помечен `@Transactional`, поэтому delete-операция выполняется в контексте этой транзакции.

---

## 3. Из чего состоит Portfolio Service — полная структура

### Дерево файлов

```
services/portfolio-service/
├── build.gradle.kts                          # Зависимости Gradle
├── Dockerfile                                # Сборка Docker-образа
└── src/
    ├── main/
    │   ├── java/com/financeapp/portfolio/
    │   │   ├── PortfolioServiceApplication.java    # Точка входа
    │   │   ├── config/                             # (пусто — для будущих конфигов)
    │   │   ├── controller/
    │   │   │   ├── TradeController.java            # REST API: CRUD сделок
    │   │   │   └── PortfolioController.java        # REST API: позиции и сводка
    │   │   ├── dto/
    │   │   │   ├── TradeRequest.java               # Входящие данные сделки
    │   │   │   ├── TradeResponse.java              # Ответ API: сделка
    │   │   │   ├── PortfolioPositionResponse.java  # Ответ API: позиция
    │   │   │   ├── PortfolioSummaryResponse.java   # Ответ API: сводка
    │   │   │   └── ErrorResponse.java              # Ответ API: ошибка
    │   │   ├── entity/
    │   │   │   ├── InstrumentType.java             # Enum: STOCK, BOND, ETF
    │   │   │   ├── TradeType.java                  # Enum: BUY, SELL
    │   │   │   ├── TradeSource.java                # Enum: MANUAL, CSV_IMPORT
    │   │   │   ├── Trade.java                      # JPA Entity: сделка
    │   │   │   ├── PortfolioPosition.java          # JPA Entity: позиция
    │   │   │   └── ImportHistory.java              # JPA Entity: история импорта
    │   │   ├── exception/
    │   │   │   ├── TradeNotFoundException.java      # 404
    │   │   │   ├── InsufficientQuantityException.java  # 400
    │   │   │   └── GlobalExceptionHandler.java     # Перехват всех ошибок
    │   │   ├── mapper/
    │   │   │   └── TradeMapper.java                # Entity ↔ DTO
    │   │   ├── repository/
    │   │   │   ├── TradeRepository.java            # Доступ к trades
    │   │   │   └── PortfolioPositionRepository.java  # Доступ к positions
    │   │   ├── service/
    │   │   │   ├── TradeService.java               # CRUD сделок + валидация
    │   │   │   ├── PortfolioCalculationService.java  # Пересчёт VWAP
    │   │   │   └── PortfolioQueryService.java      # Чтение позиций/сводки
    │   │   ├── kafka/                              # (пусто — для будущего consumer)
    │   │   └── csv/                                # (пусто — для будущего CSV импорта)
    │   └── resources/
    │       ├── application.yml                     # Конфигурация + профили
    │       └── db/changelog/
    │           ├── db.changelog-master.yaml         # Корневой changelog
    │           ├── 001-create-trades-table.yaml     # Миграция: trades
    │           ├── 002-create-portfolio-positions-table.yaml  # Миграция: positions
    │           └── 003-create-import-history-table.yaml       # Миграция: import_history
    └── test/
        └── java/com/financeapp/portfolio/service/
            ├── TradeServiceTest.java               # 6 unit-тестов
            └── PortfolioCalculationServiceTest.java  # 5 unit-тестов
```

### Подробное описание каждого класса

#### Пакет `entity` — модели данных (JPA сущности)

**`InstrumentType.java`** (enum)
- Зачем: определяет тип финансового инструмента
- Значения: `STOCK` (акция), `BOND` (облигация), `ETF` (биржевой фонд)
- Хранится в БД как строка (`@Enumerated(EnumType.STRING)`)
- Используется в: `Trade`, `PortfolioPosition`, `TradeRequest`

**`TradeType.java`** (enum)
- Зачем: определяет направление сделки
- Значения: `BUY` (покупка), `SELL` (продажа)
- Используется в: `Trade`, `TradeRequest`, `TradeService` (для валидации), `PortfolioCalculationService` (для расчёта)

**`TradeSource.java`** (enum)
- Зачем: определяет откуда появилась сделка
- Значения: `MANUAL` (ввёл пользователь), `CSV_IMPORT` (импорт из файла)
- Используется в: `Trade`, `TradeMapper` (при создании всегда MANUAL)

**`Trade.java`** (JPA Entity)
- Зачем: **source of truth** для портфеля — каждая покупка/продажа сохраняется как отдельная запись
- Связи: не имеет прямых FK (userId — просто Long, не ссылка на User), потому что User живёт в другом микросервисе (auth-service) и другой БД
- Ключевые аннотации:
  - `@Entity` + `@Table(name = "trades")` — маппинг на таблицу БД
  - `@Id` + `@GeneratedValue(strategy = GenerationType.IDENTITY)` — автоинкремент
  - `@Enumerated(EnumType.STRING)` — enum сохраняется как текст, не как число
  - `@Column(precision = 18, scale = 6)` — точность для финансовых значений (18 цифр, 6 после запятой)
  - `@Builder.Default` — значение по умолчанию при использовании Builder-паттерна
  - `@CreationTimestamp` / `@UpdateTimestamp` — Hibernate автоматически проставляет дату создания/обновления

**`PortfolioPosition.java`** (JPA Entity)
- Зачем: **кэш** для быстрого чтения текущего состояния портфеля. Без него для каждого GET /positions пришлось бы пересчитывать все сделки.
- Ключевая особенность: `@UniqueConstraint(columnNames = {"user_id", "ticker"})` — у одного пользователя может быть только одна позиция по конкретному тикеру
- Поля `currentPrice`, `currentValue`, `unrealizedPnl`, `unrealizedPnlPercent` — сейчас null, будут заполняться когда подключим Kafka consumer для получения котировок от Market Data Service

**`ImportHistory.java`** (JPA Entity)
- Зачем: для будущего функционала импорта сделок из CSV
- Сейчас: таблица создана, Entity описана, но контроллер и сервис для импорта ещё не реализованы
- Поля: filename, broker, tradesImported, tradesSkipped, status, errorDetails

#### Пакет `dto` — объекты передачи данных

**Зачем нужны DTO?** Это ключевой принцип: **никогда не возвращать Entity напрямую из контроллера**. Причины:
1. **Безопасность** — Entity может содержать поля, которые не нужно показывать клиенту (например, внутренний userId)
2. **Стабильность API** — можно менять Entity (добавлять поля, переименовывать) без изменения API
3. **Валидация** — аннотации валидации живут на DTO, а не на Entity

**`TradeRequest.java`**
- Зачем: входящие данные от клиента для создания/обновления сделки
- Валидация (Jakarta Validation):
  - `@NotBlank(message = "Тикер обязателен")` — ticker не может быть null или пустой строкой
  - `@NotNull(message = "Тип инструмента обязателен")` — instrumentType обязателен
  - `@Positive(message = "Количество должно быть положительным")` — quantity > 0
  - `@Positive(message = "Цена должна быть положительной")` — price > 0
  - `@PositiveOrZero(message = "Комиссия не может быть отрицательной")` — commission >= 0
  - `@Size(max = 3)` — currency максимум 3 символа (RUB, USD, EUR)
  - `@Size(max = 500)` — notes максимум 500 символов
- Сообщения на русском — учебный проект, удобнее для чтения

**`TradeResponse.java`**
- Зачем: ответ API при возврате сделки
- Отличия от Entity: нет `userId` (он и так известен из заголовка), есть все остальные поля

**`PortfolioPositionResponse.java`**
- Зачем: ответ API для текущей позиции по тикеру
- Содержит: ticker, instrumentType, totalQuantity, averagePrice, totalInvested, currentPrice (null пока), currentValue (null), unrealizedPnl (null), unrealizedPnlPercent (null), timestamps

**`PortfolioSummaryResponse.java`**
- Зачем: агрегированная сводка по всему портфелю
- Содержит: totalValue, totalInvested, unrealizedPnl, unrealizedPnlPercent, numberOfPositions

**`ErrorResponse.java`**
- Зачем: единый формат ошибок для всех эндпоинтов
- `@JsonInclude(JsonInclude.Include.NON_NULL)` — поля со значением null не попадают в JSON. Например, для 404 ошибки поле `validationErrors` не будет в ответе.

#### Пакет `repository` — доступ к данным

**`TradeRepository.java`**
```java
public interface TradeRepository extends JpaRepository<Trade, Long> {
    Page<Trade> findByUserId(Long userId, Pageable pageable);
    Optional<Trade> findByUserIdAndId(Long userId, Long id);
    List<Trade> findByUserIdAndTicker(Long userId, String ticker);
}
```
- `extends JpaRepository<Trade, Long>` — наследует стандартные методы: `save()`, `findById()`, `delete()`, `findAll()`
- Spring Data JPA **автоматически генерирует SQL** из имён методов:
  - `findByUserId` → `SELECT * FROM trades WHERE user_id = ? ORDER BY ... LIMIT ... OFFSET ...`
  - `findByUserIdAndId` → `SELECT * FROM trades WHERE user_id = ? AND id = ?`
  - `findByUserIdAndTicker` → `SELECT * FROM trades WHERE user_id = ? AND ticker = ?`
- `Page<Trade>` — результат с пагинацией (содержит: content, totalElements, totalPages, number)
- `Optional<Trade>` — может вернуть пустой Optional (вместо null)
- **Все запросы фильтруются по userId** — пользователь видит только свои данные

**`PortfolioPositionRepository.java`**
```java
public interface PortfolioPositionRepository extends JpaRepository<PortfolioPosition, Long> {
    List<PortfolioPosition> findByUserId(Long userId);
    Optional<PortfolioPosition> findByUserIdAndTicker(Long userId, String ticker);
    void deleteByUserIdAndTicker(Long userId, String ticker);
}
```
- `deleteByUserIdAndTicker` — удаляет позицию когда все бумаги проданы. Требует `@Transactional` в вызывающем методе.

#### Пакет `exception` — обработка ошибок

**`TradeNotFoundException.java`**
```java
public class TradeNotFoundException extends RuntimeException {
    public TradeNotFoundException(Long tradeId) {
        super("Сделка с id " + tradeId + " не найдена");
    }
}
```
- Бросается в `TradeService.getTradeById()`, `updateTrade()`, `deleteTrade()`
- Перехватывается `GlobalExceptionHandler` → HTTP 404

**`InsufficientQuantityException.java`**
```java
public class InsufficientQuantityException extends RuntimeException {
    public InsufficientQuantityException(String ticker, int available, int requested) {
        super("Недостаточно бумаг " + ticker + ": доступно " + available + ", запрошено " + requested);
    }
}
```
- Бросается в `TradeService.validateSellQuantity()` когда пытаются продать больше, чем есть
- Перехватывается `GlobalExceptionHandler` → HTTP 400

**`GlobalExceptionHandler.java`**
- Аннотация `@RestControllerAdvice` — Spring перехватывает все исключения из всех контроллеров и направляет в этот класс
- 4 обработчика:
  1. `TradeNotFoundException` → 404 Not Found
  2. `InsufficientQuantityException` → 400 Bad Request
  3. `MethodArgumentNotValidException` → 400 Validation Error (с картой ошибок по полям)
  4. `Exception` (catch-all) → 500 Internal Server Error

**Аналогия из QA:** `GlobalExceptionHandler` — это как глобальный обработчик ошибок в тестовом фреймворке. Вместо того чтобы в каждом тесте писать try-catch, фреймворк сам ловит исключения и формирует отчёт. Здесь то же самое: вместо try-catch в каждом контроллере — один глобальный обработчик.

#### Пакет `mapper` — преобразование данных

**`TradeMapper.java`**
- `@Component` — Spring создаёт один экземпляр и внедряет его в сервисы
- Три метода:
  - `toEntity(TradeRequest, Long userId)` → Trade — при создании сделки
  - `toResponse(Trade)` → TradeResponse — при возврате клиенту
  - `updateEntity(Trade, TradeRequest)` → void — при обновлении (мутирует существующий объект)
- Логика:
  - `ticker.toUpperCase()` — тикеры всегда в верхнем регистре
  - `commission` → если null, ставим BigDecimal.ZERO
  - `currency` → если null, ставим "RUB"
  - `source` → всегда MANUAL (при ручном вводе)

#### Пакет `service` — бизнес-логика

**`PortfolioCalculationService.java`** — **самый важный класс**
- Единственная ответственность: пересчёт позиций из сделок
- `recalculatePosition(userId, ticker)`:
  1. Достаёт все сделки пользователя по тикеру
  2. Считает суммарное количество покупок и продаж
  3. Если `totalQuantity ≤ 0` → удаляет позицию (все продано)
  4. Рассчитывает VWAP (средневзвешенная цена покупки)
  5. Создаёт или обновляет позицию
  6. Если есть `currentPrice` (из Kafka) → рассчитывает PnL
- `recalculateAll(userId)` — пересчитывает ВСЕ позиции (для массовых операций)

**`TradeService.java`** — CRUD сделок
- `createTrade`: валидация SELL → сохранение → пересчёт позиции
- `getTrades`: пагинированный список
- `getTradeById`: одна сделка по id
- `updateTrade`: обновление + пересчёт (двух тикеров при смене)
- `deleteTrade`: удаление + пересчёт
- Все мутации помечены `@Transactional` — если пересчёт упадёт, сделка откатится

**`PortfolioQueryService.java`** — чтение портфеля
- `getPositions(userId)` → список всех позиций
- `getSummary(userId)` → сводка: totalInvested, totalValue, PnL, количество позиций
- Отделён от CalculationService по принципу CQRS (Command/Query): один пишет, другой читает

#### Пакет `controller` — REST API

**`TradeController.java`**
- Base path: `/api/v1/portfolio/trades`
- 5 эндпоинтов (подробнее в секции 4)
- `@RequestHeader("X-User-Id") Long userId` — userId из заголовка, проставленного API Gateway
- `@Valid` — включает валидацию TradeRequest
- `@PageableDefault(size = 20, sort = "tradeDate")` — пагинация по умолчанию

**`PortfolioController.java`**
- Base path: `/api/v1/portfolio`
- 2 эндпоинта: GET /positions, GET /summary

---

## 4. Как пользоваться сервисом — полная инструкция

### 4.1. Запуск

#### Вариант A: Локально через Gradle (рекомендуется для разработки)

```bash
# 1. Запустить PostgreSQL (portfolio-db)
docker compose up portfolio-db -d

# 2. Дождаться запуска БД
docker compose ps  # Статус должен быть "healthy"

# 3. Запустить сервис с профилем "local"
SPRING_PROFILES_ACTIVE=local ./gradlew :services:portfolio-service:bootRun
```

Сервис запустится на `http://localhost:8082`.

#### Вариант B: Через API Gateway (как в production)

```bash
# 1. Запустить всю инфраструктуру
docker compose up -d

# 2. Запустить auth-service и api-gateway (нужны для JWT)
SPRING_PROFILES_ACTIVE=local ./gradlew :services:auth-service:bootRun &
SPRING_PROFILES_ACTIVE=local ./gradlew :services:api-gateway:bootRun &
SPRING_PROFILES_ACTIVE=local ./gradlew :services:portfolio-service:bootRun &

# 3. Запросы идут через Gateway на порту 8080
# Gateway валидирует JWT и добавляет X-User-Id
```

### 4.2. Проверка что сервис работает

```bash
# Health check
curl http://localhost:8082/actuator/health

# Ожидаемый ответ:
{
  "status": "UP",
  "components": {
    "db": { "status": "UP" },
    "diskSpace": { "status": "UP" },
    "ping": { "status": "UP" }
  }
}
```

```bash
# Prometheus метрики
curl http://localhost:8082/actuator/prometheus
# Вернёт текстовый формат с метриками JVM, HTTP, HikariCP и т.д.
```

### 4.3. curl-команды для каждого эндпоинта

> **Важно:** При прямом обращении к portfolio-service нужно вручную передавать заголовок `X-User-Id`. При обращении через API Gateway этот заголовок проставляется автоматически из JWT-токена.

#### Создание сделки (BUY)

```bash
curl -X POST http://localhost:8082/api/v1/portfolio/trades \
  -H "Content-Type: application/json" \
  -H "X-User-Id: 1" \
  -d '{
    "ticker": "SBER",
    "instrumentType": "STOCK",
    "tradeType": "BUY",
    "quantity": 10,
    "price": 265.50,
    "commission": 5.30,
    "currency": "RUB",
    "tradeDate": "2025-01-15",
    "notes": "Первая покупка Сбера"
  }'
```

Ответ (201 Created):
```json
{
  "id": 1,
  "ticker": "SBER",
  "instrumentType": "STOCK",
  "tradeType": "BUY",
  "quantity": 10,
  "price": 265.500000,
  "commission": 5.300000,
  "currency": "RUB",
  "tradeDate": "2025-01-15",
  "source": "MANUAL",
  "notes": "Первая покупка Сбера",
  "createdAt": "2026-03-12T20:10:00.123",
  "updatedAt": "2026-03-12T20:10:00.123"
}
```

#### Создание сделки (BUY — ещё одна покупка того же тикера)

```bash
curl -X POST http://localhost:8082/api/v1/portfolio/trades \
  -H "Content-Type: application/json" \
  -H "X-User-Id: 1" \
  -d '{
    "ticker": "SBER",
    "instrumentType": "STOCK",
    "tradeType": "BUY",
    "quantity": 20,
    "price": 280.00,
    "tradeDate": "2025-02-10"
  }'
```

Теперь позиция SBER: 30 акций, VWAP = (10×265.50 + 20×280.00) / 30 = (2655 + 5600) / 30 = 275.166667.

#### Создание сделки (SELL)

```bash
curl -X POST http://localhost:8082/api/v1/portfolio/trades \
  -H "Content-Type: application/json" \
  -H "X-User-Id: 1" \
  -d '{
    "ticker": "SBER",
    "instrumentType": "STOCK",
    "tradeType": "SELL",
    "quantity": 5,
    "price": 290.00,
    "tradeDate": "2025-03-01"
  }'
```

Теперь позиция SBER: 25 акций (30 - 5), VWAP не меняется (275.166667).

#### Создание сделки (SELL — ошибка: недостаточно бумаг)

```bash
curl -X POST http://localhost:8082/api/v1/portfolio/trades \
  -H "Content-Type: application/json" \
  -H "X-User-Id: 1" \
  -d '{
    "ticker": "SBER",
    "instrumentType": "STOCK",
    "tradeType": "SELL",
    "quantity": 100,
    "price": 290.00,
    "tradeDate": "2025-03-01"
  }'
```

Ответ (400 Bad Request):
```json
{
  "status": 400,
  "error": "Bad Request",
  "message": "Недостаточно бумаг SBER: доступно 25, запрошено 100",
  "timestamp": "2026-03-12T20:12:00.456"
}
```

#### Получение списка сделок (с пагинацией)

```bash
# Первая страница (по умолчанию: page=0, size=20, sort=tradeDate,asc)
curl http://localhost:8082/api/v1/portfolio/trades \
  -H "X-User-Id: 1"

# С параметрами пагинации
curl "http://localhost:8082/api/v1/portfolio/trades?page=0&size=5&sort=tradeDate,desc" \
  -H "X-User-Id: 1"
```

Ответ (200 OK):
```json
{
  "content": [
    {
      "id": 3,
      "ticker": "SBER",
      "tradeType": "SELL",
      "quantity": 5,
      "price": 290.000000,
      "tradeDate": "2025-03-01",
      ...
    },
    {
      "id": 2,
      "ticker": "SBER",
      "tradeType": "BUY",
      "quantity": 20,
      "price": 280.000000,
      "tradeDate": "2025-02-10",
      ...
    }
  ],
  "pageable": {
    "pageNumber": 0,
    "pageSize": 5,
    "sort": { "sorted": true, "direction": "DESC", "property": "tradeDate" }
  },
  "totalElements": 3,
  "totalPages": 1,
  "last": true,
  "first": true,
  "numberOfElements": 3
}
```

**Параметры пагинации:**
- `page` — номер страницы (начиная с 0)
- `size` — количество элементов на странице (по умолчанию 20)
- `sort` — поле и направление сортировки (например: `sort=tradeDate,desc` или `sort=ticker,asc`)

#### Получение сделки по ID

```bash
curl http://localhost:8082/api/v1/portfolio/trades/1 \
  -H "X-User-Id: 1"
```

Ответ (200 OK): один объект TradeResponse.

#### Получение несуществующей сделки

```bash
curl http://localhost:8082/api/v1/portfolio/trades/999 \
  -H "X-User-Id: 1"
```

Ответ (404 Not Found):
```json
{
  "status": 404,
  "error": "Not Found",
  "message": "Сделка с id 999 не найдена",
  "timestamp": "2026-03-12T20:15:00.789"
}
```

#### Обновление сделки

```bash
curl -X PUT http://localhost:8082/api/v1/portfolio/trades/1 \
  -H "Content-Type: application/json" \
  -H "X-User-Id: 1" \
  -d '{
    "ticker": "SBER",
    "instrumentType": "STOCK",
    "tradeType": "BUY",
    "quantity": 15,
    "price": 260.00,
    "tradeDate": "2025-01-15",
    "notes": "Исправил количество"
  }'
```

Ответ (200 OK): обновлённый TradeResponse. Позиция автоматически пересчитана.

#### Удаление сделки

```bash
curl -X DELETE http://localhost:8082/api/v1/portfolio/trades/3 \
  -H "X-User-Id: 1"
```

Ответ: **204 No Content** (пустое тело). Позиция автоматически пересчитана.

#### Получение текущих позиций портфеля

```bash
curl http://localhost:8082/api/v1/portfolio/positions \
  -H "X-User-Id: 1"
```

Ответ (200 OK):
```json
[
  {
    "ticker": "SBER",
    "instrumentType": "STOCK",
    "totalQuantity": 30,
    "averagePrice": 270.333333,
    "totalInvested": 8110.00,
    "currentPrice": null,
    "currentValue": null,
    "unrealizedPnl": null,
    "unrealizedPnlPercent": null,
    "priceUpdatedAt": null,
    "recalculatedAt": "2026-03-12T20:10:00.456"
  }
]
```

> **Примечание:** `currentPrice`, `currentValue`, `unrealizedPnl`, `unrealizedPnlPercent` сейчас null, потому что Kafka consumer ещё не подключён. Когда Market Data Service начнёт отправлять котировки через Kafka, эти поля заполнятся.

#### Получение сводки (summary)

```bash
curl http://localhost:8082/api/v1/portfolio/summary \
  -H "X-User-Id: 1"
```

Ответ (200 OK):
```json
{
  "totalValue": null,
  "totalInvested": 8110.00,
  "unrealizedPnl": null,
  "unrealizedPnlPercent": null,
  "numberOfPositions": 1
}
```

> `totalValue` будет null пока нет текущих цен. `totalInvested` — сумма `averagePrice × totalQuantity` по всем позициям.

#### Ошибка валидации (пустой body)

```bash
curl -X POST http://localhost:8082/api/v1/portfolio/trades \
  -H "Content-Type: application/json" \
  -H "X-User-Id: 1" \
  -d '{}'
```

Ответ (400 Bad Request):
```json
{
  "status": 400,
  "error": "Validation Error",
  "message": "Ошибка валидации входных данных",
  "validationErrors": {
    "ticker": "Тикер обязателен",
    "instrumentType": "Тип инструмента обязателен",
    "tradeType": "Тип сделки обязателен",
    "quantity": "Количество обязательно",
    "price": "Цена обязательна",
    "tradeDate": "Дата сделки обязательна"
  },
  "timestamp": "2026-03-12T20:20:00.123"
}
```

#### Эндпоинты круговой диаграммы (allocation) и P&L

Эти эндпоинты **пока не реализованы**. Данные для них можно получить из существующих эндпоинтов:
- **Allocation (круговая диаграмма):** GET /positions → клиент считает долю каждой позиции от totalInvested
- **P&L (столбчатая диаграмма):** GET /positions → поля unrealizedPnl и unrealizedPnlPercent для каждой позиции (заполнятся после подключения Kafka)

#### CSV-импорт

**Пока не реализован.** Таблица `import_history` создана, Entity описана, но контроллер и сервис будут добавлены позже.

### 4.4. Как посмотреть данные в БД

#### Подключение к PostgreSQL

```bash
# Через docker exec
docker exec -it finance-portfolio-db psql -U postgres -d portfolio_db

# Или через psql с хоста
psql -h localhost -p 5442 -U postgres -d portfolio_db
# Пароль: postgres
```

#### Полезные SQL-запросы

```sql
-- Все таблицы
\dt

-- Все сделки пользователя 1
SELECT id, ticker, trade_type, quantity, price, trade_date
FROM trades
WHERE user_id = 1
ORDER BY trade_date;

-- Все позиции пользователя 1
SELECT ticker, total_quantity, average_price, total_invested,
       current_price, current_value, unrealized_pnl
FROM portfolio_positions
WHERE user_id = 1;

-- Проверка VWAP: ручной расчёт vs позиция
SELECT
  t.ticker,
  SUM(CASE WHEN t.trade_type = 'BUY' THEN t.quantity ELSE 0 END) as buy_qty,
  SUM(CASE WHEN t.trade_type = 'SELL' THEN t.quantity ELSE 0 END) as sell_qty,
  SUM(CASE WHEN t.trade_type = 'BUY' THEN t.quantity * t.price ELSE 0 END) /
  NULLIF(SUM(CASE WHEN t.trade_type = 'BUY' THEN t.quantity ELSE 0 END), 0) as manual_vwap,
  pp.average_price as cached_vwap
FROM trades t
LEFT JOIN portfolio_positions pp ON pp.user_id = t.user_id AND pp.ticker = t.ticker
WHERE t.user_id = 1
GROUP BY t.ticker, pp.average_price;

-- Liquibase: какие миграции применены
SELECT id, filename, dateexecuted, orderexecuted
FROM databasechangelog
ORDER BY orderexecuted;

-- Liquibase: lock (если что-то зависло)
SELECT * FROM databasechangeloglock;
```

### 4.5. Как запустить тесты

```bash
# Только Portfolio Service тесты
./gradlew :services:portfolio-service:test

# С подробным выводом
./gradlew :services:portfolio-service:test --info

# Полная сборка (компиляция + тесты + jar)
./gradlew :services:portfolio-service:build

# Тесты всех сервисов
./gradlew test
```

Результаты тестов: `services/portfolio-service/build/reports/tests/test/index.html`

### 4.6. Как посмотреть логи

```bash
# При запуске через Gradle — логи прямо в консоли

# Через Docker (когда будет контейнеризация)
docker logs finance-portfolio-service

# Уровень логирования можно менять через application.yml или переменные окружения
# logging.level.com.financeapp.portfolio=DEBUG
```

При профиле `local` включён `show-sql: true` — в логах видны все SQL-запросы:
```
Hibernate: select t1_0.id,t1_0.ticker,... from trades t1_0 where t1_0.user_id=?
```

---

## 5. Бизнес-логика с пояснениями

### 5.1. VWAP — средневзвешенная цена покупки

**Формула:**
```
VWAP = SUM(buy.quantity × buy.price) / SUM(buy.quantity)
```

**Пример с числами:**

| # | Тип | Тикер | Кол-во | Цена |
|---|-----|-------|--------|------|
| 1 | BUY | SBER  | 10     | 100  |
| 2 | BUY | SBER  | 20     | 150  |
| 3 | SELL| SBER  | 5      | 180  |

Расчёт:
```
buyQuantity = 10 + 20 = 30
buyTotal = (10 × 100) + (20 × 150) = 1000 + 3000 = 4000
sellQuantity = 5

VWAP = 4000 / 30 = 133.333333
totalQuantity = 30 - 5 = 25
totalInvested = 133.333333 × 25 = 3333.33
```

**Важно:** продажи НЕ влияют на VWAP. VWAP — это средняя цена именно ПОКУПКИ. Это стандартный подход, который используют все брокерские приложения (Тинькофф Инвестиции, Сбер Инвестор и т.д.).

### 5.2. PnL (Profit and Loss) — прибыль/убыток

**Формулы:**
```
currentValue = currentPrice × totalQuantity
unrealizedPnl = currentValue - totalInvested
unrealizedPnlPercent = (unrealizedPnl / totalInvested) × 100
```

**Пример:**

Из примера выше: SBER, 25 акций, VWAP = 133.33, totalInvested = 3333.33.

Предположим, текущая цена (currentPrice) = 160.00:
```
currentValue = 160.00 × 25 = 4000.00
unrealizedPnl = 4000.00 - 3333.33 = 666.67 (прибыль)
unrealizedPnlPercent = (666.67 / 3333.33) × 100 = 20.00%
```

Если currentPrice = 120.00:
```
currentValue = 120.00 × 25 = 3000.00
unrealizedPnl = 3000.00 - 3333.33 = -333.33 (убыток)
unrealizedPnlPercent = (-333.33 / 3333.33) × 100 = -10.00%
```

**"Unrealized"** — нереализованный, потому что бумаги ещё не проданы. Фактическая прибыль/убыток фиксируется только при продаже.

> **Сейчас** PnL = null, потому что currentPrice = null (нет данных из Kafka). После подключения Kafka consumer — PnL заполнится автоматически.

### 5.3. Как работает пересчёт позиций

Ключевой принцип: **trades = source of truth, positions = cache**.

Каждый раз, когда изменяется сделка (create/update/delete), вызывается:
```
calculationService.recalculatePosition(userId, ticker)
```

Этот метод:
1. Загружает **ВСЕ** сделки пользователя по данному тикеру
2. Пересчитывает позицию с нуля (не инкрементально!)
3. Сохраняет результат в `portfolio_positions`

**Почему пересчёт с нуля, а не инкрементальный?**

Инкрементальный подход (прибавить/вычесть дельту) быстрее, но:
- Сложнее реализовать для updateTrade (нужно отменить старую дельту и применить новую)
- Ошибка накапливается: если где-то потеряется точность, кэш навсегда рассинхронизируется
- Для MVP пересчёт из ~10-100 сделок занимает миллисекунды

**Порядок вызовов при createTrade (BUY):**
```
1. TradeController.createTrade(userId=1, request)
2.   → TradeService.createTrade(1, request)
3.     → tradeMapper.toEntity(request, 1) → Trade объект
4.     → tradeRepository.save(trade) → INSERT INTO trades
5.     → calculationService.recalculatePosition(1, "SBER")
6.       → tradeRepository.findByUserIdAndTicker(1, "SBER") → все сделки
7.       → подсчёт VWAP, totalQuantity, totalInvested
8.       → positionRepository.findByUserIdAndTicker(1, "SBER") → существующая позиция или new
9.       → positionRepository.save(position) → INSERT/UPDATE portfolio_positions
10.    → tradeMapper.toResponse(trade) → TradeResponse
11.  → 201 Created + JSON
```

Весь этот процесс (шаги 2-10) выполняется **в одной транзакции** (`@Transactional`). Если на шаге 8 произойдёт ошибка, шаг 4 (INSERT INTO trades) откатится.

### 5.4. Что происходит при SELL

При продаже:
1. **Валидация:** проверяем, что у пользователя достаточно бумаг
   ```
   currentQuantity = SUM(buy.quantity) - SUM(sell.quantity)
   if currentQuantity < sellQuantity → throw InsufficientQuantityException
   ```
2. **Сохранение сделки:** INSERT INTO trades (trade_type = 'SELL')
3. **Пересчёт позиции:**
   - `totalQuantity` уменьшается
   - `averagePrice` (VWAP) **НЕ меняется** — средняя цена покупки не зависит от продаж
   - `totalInvested = averagePrice × totalQuantity` — уменьшается пропорционально

**Пример:**
```
До продажи:  30 акций SBER, VWAP = 133.33, totalInvested = 4000.00
Продаём:     5 акций
После:       25 акций SBER, VWAP = 133.33 (не изменился!), totalInvested = 3333.33
```

### 5.5. Что происходит когда все бумаги проданы

Если `totalQuantity = buyQuantity - sellQuantity ≤ 0`:
```java
if (totalQuantity <= 0) {
    positionRepository.deleteByUserIdAndTicker(userId, ticker);
    return;
}
```

Позиция **полностью удаляется** из таблицы `portfolio_positions`. Сделки при этом **остаются** в таблице `trades` — это история, она не удаляется.

Если потом пользователь снова купит акции того же тикера, создастся новая позиция с новой средней ценой.

### 5.6. Как работает валидация

**Два уровня валидации:**

1. **Jakarta Validation (на DTO)** — проверяет формат входных данных:
   - Тикер не пустой (`@NotBlank`)
   - Количество положительное (`@Positive`)
   - Цена положительная (`@Positive`)
   - Дата обязательна (`@NotNull`)
   - Если валидация не прошла → 400 с `validationErrors` (map: поле → сообщение)

2. **Бизнес-валидация (в Service)** — проверяет бизнес-правила:
   - Нельзя продать больше, чем есть → 400 `InsufficientQuantityException`
   - Нельзя получить несуществующую сделку → 404 `TradeNotFoundException`

**Порядок выполнения:** Spring сначала проверяет Jakarta Validation (на уровне контроллера, до вызова сервиса). Если DTO невалиден, сервис даже не вызывается.

---

## 6. Kafka-интеграция

### Текущее состояние

Kafka consumer **пока не реализован**. В `build.gradle.kts` уже подключена зависимость `spring-kafka`, но consumer-код ещё не написан.

### Как будет работать (план)

1. **Market Data Service** (уже реализован) публикует котировки в Kafka топик `market-data.quotes`
2. **Portfolio Service** подпишется на этот топик через `@KafkaListener`
3. При получении новой цены:
   - Обновит `currentPrice` и `priceUpdatedAt` в `portfolio_positions`
   - Пересчитает `currentValue`, `unrealizedPnl`, `unrealizedPnlPercent`
4. Пакет `kafka/` в структуре проекта уже создан для будущего consumer-класса

### Kafka исключён в тестах

```yaml
# application.yml (профиль test)
spring:
  autoconfigure:
    exclude: org.springframework.boot.autoconfigure.kafka.KafkaAutoConfiguration
```

Это означает, что Spring Boot не будет создавать Kafka-бины (`KafkaTemplate`, `ConsumerFactory`, etc.) в тестовом окружении. Без этого тесты попытаются подключиться к Kafka broker и упадут.

---

## 7. Модель данных

### Таблица `trades` (source of truth)

| Поле | Тип | Nullable | Описание |
|------|-----|----------|----------|
| `id` | bigint (PK, auto) | NO | Уникальный ID сделки |
| `user_id` | bigint | NO | ID пользователя (из auth-service) |
| `ticker` | varchar(20) | NO | Тикер инструмента (SBER, GAZP, LKOH...) |
| `instrument_type` | varchar(20) | NO | Тип: STOCK, BOND, ETF |
| `trade_type` | varchar(10) | NO | Тип сделки: BUY, SELL |
| `quantity` | int | NO | Количество (штук/лотов) |
| `price` | decimal(18,6) | NO | Цена за единицу |
| `commission` | decimal(18,6) | YES | Комиссия брокера (по умолчанию 0) |
| `currency` | varchar(3) | NO | Валюта (по умолчанию RUB) |
| `trade_date` | date | NO | Дата совершения сделки |
| `source` | varchar(20) | NO | Источник: MANUAL, CSV_IMPORT |
| `notes` | varchar(500) | YES | Заметка пользователя |
| `created_at` | timestamp | YES | Дата создания записи (автоматически) |
| `updated_at` | timestamp | YES | Дата последнего обновления (автоматически) |

**Индексы:**
- `idx_trades_user_id` — по `user_id` (для быстрого получения списка сделок)
- `idx_trades_user_ticker` — по `(user_id, ticker)` (для быстрого расчёта позиции)

**Почему decimal(18,6)?** 18 цифр всего, 6 после запятой. Это позволяет хранить цены от 0.000001 до 999,999,999,999.999999. Для российского рынка (где цены бывают от 0.001 рубля до миллионов) этого более чем достаточно.

### Таблица `portfolio_positions` (кэш)

| Поле | Тип | Nullable | Описание |
|------|-----|----------|----------|
| `id` | bigint (PK, auto) | NO | Уникальный ID позиции |
| `user_id` | bigint | NO | ID пользователя |
| `ticker` | varchar(20) | NO | Тикер |
| `instrument_type` | varchar(20) | NO | Тип инструмента |
| `total_quantity` | int | NO | Текущее количество (buy - sell) |
| `average_price` | decimal(18,6) | NO | VWAP — средневзвешенная цена покупки |
| `total_invested` | decimal(18,2) | NO | Вложено = averagePrice × totalQuantity |
| `current_price` | decimal(18,6) | YES | Текущая рыночная цена (из Kafka, пока null) |
| `current_value` | decimal(18,2) | YES | Текущая стоимость = currentPrice × totalQuantity |
| `unrealized_pnl` | decimal(18,2) | YES | Нереализованная прибыль = currentValue - totalInvested |
| `unrealized_pnl_percent` | decimal(10,4) | YES | Нереализованная прибыль в % |
| `price_updated_at` | timestamp | YES | Когда обновлялась currentPrice |
| `recalculated_at` | timestamp | YES | Когда пересчитывалась позиция |

**Ограничения:**
- `uq_positions_user_ticker` — UNIQUE(user_id, ticker): одна позиция на тикер

**Индексы:**
- `idx_positions_user_id` — по `user_id`

**Почему totalInvested — decimal(18,2), а averagePrice — decimal(18,6)?**
- averagePrice — цена одной бумаги, нужна высокая точность (6 знаков после запятой)
- totalInvested — сумма в рублях, точность до копеек (2 знака) достаточна

### Таблица `import_history` (для будущего CSV импорта)

| Поле | Тип | Nullable | Описание |
|------|-----|----------|----------|
| `id` | bigint (PK, auto) | NO | ID записи |
| `user_id` | bigint | NO | ID пользователя |
| `filename` | varchar(255) | NO | Имя загруженного файла |
| `broker` | varchar(100) | YES | Название брокера |
| `trades_imported` | int | YES | Количество импортированных сделок |
| `trades_skipped` | int | YES | Количество пропущенных сделок |
| `status` | varchar(20) | NO | Статус: PENDING, COMPLETED, FAILED |
| `error_details` | text | YES | Детали ошибки (если failed) |
| `imported_at` | timestamp | YES | Дата импорта |

### Liquibase миграции

| Файл | Что делает |
|------|-----------|
| `db.changelog-master.yaml` | Корневой файл, подключает все миграции в порядке |
| `001-create-trades-table.yaml` | Создаёт таблицу trades + 2 индекса |
| `002-create-portfolio-positions-table.yaml` | Создаёт таблицу portfolio_positions + unique constraint + индекс |
| `003-create-import-history-table.yaml` | Создаёт таблицу import_history + индекс |

Каждая миграция — один `changeSet` с уникальным `id`. Liquibase сохраняет применённые changeSet'ы в системную таблицу `DATABASECHANGELOG` и повторно их не выполняет.

### Связи между таблицами

```
trades ──────────────┐
  (user_id, ticker)  │  PortfolioCalculationService
                     ▼  пересчитывает позиции
portfolio_positions ─┘

import_history ─────── (отдельная, для будущего CSV)
```

Между таблицами **нет Foreign Key** (нет `REFERENCES`). Причины:
- `user_id` ссылается на `users` в **другой БД** (auth-service) — FK невозможен
- `portfolio_positions` пересчитывается из `trades` программно, а не через FK
- Для микросервисной архитектуры это нормально: каждый сервис владеет своей БД

---

## 8. Конфигурация

### application.yml — построчный разбор

```yaml
server:
  port: 8082                    # Порт сервиса. Каждый микросервис — свой порт.
                                # auth=8081, portfolio=8082, planner=8083, etc.

spring:
  application:
    name: portfolio-service     # Имя для логов, мониторинга, Eureka (если будет)

  jpa:
    hibernate:
      ddl-auto: validate        # НЕ менять схему БД (Liquibase управляет). Только
                                # проверить что Entity совпадают с таблицами.
                                # Альтернативы: create (удалит данные!),
                                # update (ненадёжно), none (не проверять)
    show-sql: false             # Не логировать SQL (включим в профиле local)
    open-in-view: false         # Отключает "Open Session in View" —
                                # антипаттерн, при котором Hibernate-сессия
                                # остаётся открытой до конца HTTP-запроса.
                                # Может приводить к N+1 проблемам и утечкам
                                # соединений.

  liquibase:
    change-log: classpath:db/changelog/db.changelog-master.yaml
                                # Путь к корневому changelog-файлу Liquibase.
                                # classpath: = внутри JAR, в папке resources.

  kafka:
    bootstrap-servers: ${KAFKA_BOOTSTRAP_SERVERS:localhost:9092}
                                # Адрес Kafka брокера. ${...} — переменная
                                # окружения с fallback-значением localhost:9092
    consumer:
      group-id: portfolio-service   # Consumer group. Все инстансы portfolio-service
                                    # в одной группе — Kafka распределит партиции
      auto-offset-reset: earliest   # При первом подключении — читать с начала.
                                    # Альтернатива: latest (только новые)

management:
  endpoints:
    web:
      exposure:
        include: health,info,prometheus   # Какие Actuator-эндпоинты открыть.
                                          # health — проверка здоровья
                                          # info — информация о приложении
                                          # prometheus — метрики в формате Prometheus
  endpoint:
    health:
      show-details: always      # Показывать детали в /actuator/health
                                # (статус каждого компонента: db, diskSpace и т.д.)
```

**Профиль local:**
```yaml
spring:
  config:
    activate:
      on-profile: local           # Активируется при SPRING_PROFILES_ACTIVE=local
  datasource:
    url: jdbc:postgresql://localhost:5442/portfolio_db
                                  # localhost:5442 — порт БД на хосте
                                  # (docker-compose пробрасывает 5442→5432)
    username: ${DB_USERNAME:postgres}
    password: ${DB_PASSWORD:postgres}
  jpa:
    show-sql: true                # Включаем логирование SQL для отладки
```

**Профиль docker:**
```yaml
spring:
  config:
    activate:
      on-profile: docker          # Внутри Docker-сети
  datasource:
    url: jdbc:postgresql://portfolio-db:5432/portfolio_db
                                  # portfolio-db — имя контейнера в docker-compose
                                  # 5432 — стандартный порт PostgreSQL (внутри Docker)
    username: ${POSTGRES_USER:postgres}
    password: ${POSTGRES_PASSWORD:postgres}
```

**Профиль test:**
```yaml
spring:
  config:
    activate:
      on-profile: test
  datasource:
    url: jdbc:h2:mem:portfolio_test_db;DB_CLOSE_DELAY=-1
                                  # H2 in-memory БД
                                  # DB_CLOSE_DELAY=-1 — не закрывать БД пока JVM жива
                                  # Без этого H2 закроется после закрытия последнего
                                  # подключения, и следующий тест не найдёт таблиц
    driver-class-name: org.h2.Driver
    username: sa
    password:                     # пустой пароль (для тестов ок)
  jpa:
    hibernate:
      ddl-auto: none              # Не создавать схему через Hibernate
                                  # Liquibase создаст всё сам
    database-platform: org.hibernate.dialect.H2Dialect
                                  # Hibernate должен знать диалект SQL для H2
  liquibase:
    change-log: classpath:db/changelog/db.changelog-master.yaml
  autoconfigure:
    exclude: org.springframework.boot.autoconfigure.kafka.KafkaAutoConfiguration
                                  # НЕ создавать Kafka-бины в тестах
```

### Dockerfile — построчный разбор

```dockerfile
# === Стадия 1: сборка (build stage) ===
FROM eclipse-temurin:21-jdk-alpine AS build
# eclipse-temurin — JDK от Eclipse Adoptium (бывший AdoptOpenJDK)
# 21-jdk-alpine — Java 21, полный JDK (нужен для компиляции), Alpine Linux (маленький)
# AS build — имя стадии для ссылки из второй стадии

WORKDIR /app
# Рабочая директория внутри контейнера

COPY ../../gradlew .
COPY ../../gradle gradle
COPY ../../build.gradle.kts .
COPY ../../settings.gradle.kts .
COPY services/portfolio-service services/portfolio-service
# Копируем Gradle wrapper + конфиги + исходники сервиса
# НЕ копируем node_modules, .git, другие сервисы — уменьшаем контекст сборки

RUN chmod +x gradlew && ./gradlew :services:portfolio-service:bootJar --no-daemon
# chmod +x — даём права на выполнение
# bootJar — создаёт исполняемый JAR (не обычный jar, а Spring Boot fat jar)
# --no-daemon — не запускать Gradle daemon (не нужен в Docker)

# === Стадия 2: runtime ===
FROM eclipse-temurin:21-jre-alpine
# 21-jre-alpine — только JRE (без компилятора), ещё меньше
# Итоговый образ НЕ содержит исходники, Gradle, JDK — только JRE + JAR

WORKDIR /app

COPY --from=build /app/services/portfolio-service/build/libs/*.jar app.jar
# Копируем готовый JAR из стадии build

EXPOSE 8082
# Документация: сервис слушает на порту 8082 (не открывает реально, просто метаинформация)

ENTRYPOINT ["java", "-jar", "app.jar"]
# Команда запуска: java -jar app.jar
# ENTRYPOINT (а не CMD) — нельзя переопределить при docker run
```

**Преимущества multi-stage build:**
- Стадия build ~500MB (JDK + Gradle + зависимости)
- Финальный образ ~200MB (только JRE + JAR)
- Исходники и инструменты сборки НЕ попадают в production-образ

### build.gradle.kts — зависимости

```kotlin
dependencies {
    // === Runtime зависимости ===

    implementation("org.springframework.boot:spring-boot-starter-web")
    // Spring MVC: @RestController, @GetMapping, ResponseEntity, Jackson JSON и т.д.
    // Встроенный Tomcat-сервер

    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    // Spring Data JPA: @Entity, JpaRepository, @Transactional
    // Hibernate как ORM-провайдер
    // HikariCP как connection pool

    implementation("org.springframework.boot:spring-boot-starter-validation")
    // Jakarta Validation: @Valid, @NotNull, @Positive, @Size
    // Hibernate Validator как имплементация

    implementation("org.springframework.kafka:spring-kafka")
    // Kafka клиент: KafkaTemplate (producer), @KafkaListener (consumer)
    // Пока используется как зависимость, consumer ещё не написан

    implementation("org.liquibase:liquibase-core")
    // Liquibase: управление миграциями БД
    // Автоматически запускается при старте Spring Boot

    runtimeOnly("org.postgresql:postgresql")
    // JDBC-драйвер для PostgreSQL
    // runtimeOnly — нужен только в runtime, не при компиляции

    runtimeOnly("io.micrometer:micrometer-registry-prometheus")
    // Экспорт метрик в формате Prometheus (/actuator/prometheus)
    // runtimeOnly — автоматически подключается через Spring Boot auto-configuration

    // === Test зависимости ===

    testRuntimeOnly("com.h2database:h2")
    // H2 in-memory БД для unit-тестов
    // testRuntimeOnly — только для тестов, только в runtime
}
```

> **Примечание:** зависимости `spring-boot-starter-test` (JUnit 5, Mockito, AssertJ) подключены через корневой `build.gradle.kts` для всех сервисов. Lombok тоже подключён глобально.

---

## 9. Как Portfolio Service взаимодействует с другими сервисами

### Схема взаимодействия

```
Browser/Frontend
     │
     ▼
┌──────────────┐   JWT token
│  API Gateway  │────────────────────────────────────┐
│  (port 8080)  │                                    │
└──────┬───────┘                                    │
       │ X-User-Id: 1                               │
       ▼                                            ▼
┌──────────────────┐                        ┌──────────────┐
│ Portfolio Service │                        │ Auth Service  │
│   (port 8082)    │                        │  (port 8081)  │
└──────────────────┘                        └──────────────┘
       ▲
       │ Kafka (будущее)
       │ market-data.quotes
┌──────┴───────────┐
│ Market Data Svc   │
│   (port 8085)     │
└──────────────────┘
```

### 9.1. Получение userId (от API Gateway)

**Как это работает:**
1. Пользователь отправляет запрос с JWT-токеном: `Authorization: Bearer <token>`
2. **API Gateway** (port 8080) получает запрос
3. Gateway вызывает Auth Service для валидации токена
4. Auth Service проверяет подпись и срок действия → возвращает userId
5. Gateway добавляет заголовок `X-User-Id: <userId>` к запросу
6. Gateway проксирует запрос в Portfolio Service
7. Portfolio Service читает userId из заголовка: `@RequestHeader("X-User-Id") Long userId`

**Почему нет Spring Security в Portfolio Service?**
- JWT уже проверен на Gateway → дублировать проверку незачем
- Без Spring Security сервис проще: нет `SecurityFilterChain`, `AuthenticationProvider`, etc.
- Доверяем Gateway как единой точке входа

**Важно для тестирования:** при прямом обращении к Portfolio Service (без Gateway) заголовок `X-User-Id` нужно передавать вручную. Это удобно для тестирования: можно имитировать любого пользователя без JWT.

### 9.2. Получение котировок (из Kafka — будущее)

**Как будет работать:**
1. **Market Data Service** (уже реализован) получает котировки с MOEX ISS
2. Публикует их в Kafka-топик `market-data.quotes` (3 партиции, compaction)
3. **Portfolio Service** подпишется через `@KafkaListener(topics = "market-data.quotes")`
4. При получении новой цены для тикера, который есть в портфеле:
   - Обновит `currentPrice` и `priceUpdatedAt` в `portfolio_positions`
   - Пересчитает `currentValue = currentPrice × totalQuantity`
   - Пересчитает `unrealizedPnl = currentValue - totalInvested`
   - Пересчитает `unrealizedPnlPercent`

**Настройки Kafka:**
- `group-id: portfolio-service` — все инстансы Portfolio Service в одной consumer group
- `auto-offset-reset: earliest` — при первом подключении прочитать все сообщения (чтобы получить последние цены)
- В `application.yml` (test): Kafka отключён через `exclude: KafkaAutoConfiguration`

### 9.3. Эндпоинты для других сервисов

**Net Worth Service** (будущий) будет вызывать Portfolio Service для получения общей стоимости портфеля:
- `GET /api/v1/portfolio/summary` → `PortfolioSummaryResponse` (totalValue, totalInvested)
- Вызов будет через HTTP (RestTemplate или WebClient) внутри Docker-сети

**Маршрутизация в API Gateway:**
```yaml
- id: portfolio-service
  uri: http://localhost:8082        # профиль local
  # uri: http://portfolio-service:8082  # профиль docker
  predicates:
    - Path=/api/v1/portfolio/**     # все запросы /api/v1/portfolio/* → portfolio-service
```

---

## Приложение: Полный список Unit-тестов

### TradeServiceTest (6 тестов)

| # | Тест | Что проверяет |
|---|------|-------------|
| 1 | `createTrade_buy_savesAndRecalculates` | BUY сохраняет сделку и вызывает recalculatePosition |
| 2 | `createTrade_sellInsufficientQuantity_throwsException` | SELL при нехватке бумаг бросает InsufficientQuantityException, save НЕ вызывается |
| 3 | `getTrades_returnsPagedResults` | Возвращает Page с правильным количеством элементов |
| 4 | `getTradeById_notFound_throwsException` | Несуществующий id бросает TradeNotFoundException |
| 5 | `updateTrade_success_updatesAndRecalculates` | Update вызывает mapper.updateEntity + save + recalculate |
| 6 | `deleteTrade_success_deletesAndRecalculates` | Delete вызывает repository.delete + recalculate |

### PortfolioCalculationServiceTest (5 тестов)

| # | Тест | Что проверяет |
|---|------|-------------|
| 1 | `recalculatePosition_singleBuy_createsPosition` | Одна покупка 10×100 → позиция(qty=10, vwap=100, invested=1000) |
| 2 | `recalculatePosition_multipleBuys_calculatesVWAP` | Покупки 10×150 + 20×180 → VWAP=170, qty=30, invested=5100 |
| 3 | `recalculatePosition_buyAndSell_reducesQuantity` | Покупка 20×200, продажа 5 → qty=15, VWAP=200 (не меняется!), invested=3000 |
| 4 | `recalculatePosition_allSold_deletesPosition` | Купили 10, продали 10 → позиция УДАЛЕНА (delete, не save) |
| 5 | `recalculatePosition_noTrades_deletesPosition` | Нет сделок → позиция УДАЛЕНА |

### Паттерн тестирования (для QA-инженера)

Все тесты следуют паттерну **Arrange-Act-Assert** (AAA):

```java
@Test
@DisplayName("описание на русском")
void methodName_scenario_expectedResult() {
    // Arrange — подготовка данных и моков
    when(repo.findByX(...)).thenReturn(...);

    // Act — вызов тестируемого метода
    var result = service.doSomething(...);

    // Assert — проверка результата
    assertThat(result.getField()).isEqualTo(expected);
    verify(repo).save(any());  // проверка вызовов
}
```

**Используемые инструменты:**
- **JUnit 5** (`@Test`, `@DisplayName`, `@ExtendWith`) — фреймворк тестирования
- **Mockito** (`@Mock`, `@InjectMocks`, `when/thenReturn`, `verify`) — мокирование зависимостей
- **AssertJ** (`assertThat(...).isEqualTo(...)`) — fluent assertions (удобнее стандартных JUnit assertions)
- **ArgumentCaptor** — перехват аргумента, переданного в мок (для проверки, ЧТО именно было сохранено)
