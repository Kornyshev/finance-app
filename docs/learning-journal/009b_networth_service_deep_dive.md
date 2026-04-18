# 009b. Net Worth Service — детальный разбор

**Дата:** 2026-03-14
**Шаг плана:** Net Worth Service (из architecture_overview.md, раздел 3.5)
**Тип документа:** Deep Dive (подробный разбор всего кода сервиса)

> Этот документ описывает **ТОЛЬКО Net Worth Service** — микросервис расчёта чистой стоимости пользователя. Разбор максимально подробный: каждый файл, каждый метод, каждое решение.

---

## 1. Хронология создания

### Что уже было готово ДО начала работы

Из шага 001 (монорепо-структура) и шага 002 (Docker Compose) были подготовлены:

1. **Stub-файлы** — заглушки `NetWorthServiceApplication.java`, `Dockerfile`, пустые пакеты в `services/networth-service/`
2. **Docker Compose** — в `docker-compose.yml` настроен `networth-db` (PostgreSQL, порт 5444 на хосте → 5432 внутри контейнера)
3. **API Gateway** — маршрут `/api/v1/networth/**` → `networth-service:8084` уже настроен
4. **Gradle** — networth-service включён в `settings.gradle.kts` как подпроект

### Порядок создания файлов

Файлы создавались в строгом порядке «снизу вверх» — от фундамента к верхним слоям:

| # | Слой | Файлы | Зачем именно в таком порядке |
|---|------|-------|------------------------------|
| 1 | Enums | `AssetCategory`, `LiabilityCategory` | Нужны для Entity (аннотация `@Enumerated`) |
| 2 | Entity | `Asset`, `Liability`, `NetWorthSnapshot` | Нужны для Repository (generic-тип `JpaRepository<Asset, Long>`) |
| 3 | Liquibase | 3 миграции + master changelog | Создают таблицы в БД для Entity |
| 4 | DTO | 8 классов (Request/Response) | Нужны для Mapper и Controller |
| 5 | Repository | 3 интерфейса | Нужны для Service |
| 6 | Mapper | `AssetMapper`, `LiabilityMapper` | Нужны для Service (конвертация Entity ↔ DTO) |
| 7 | Exception | 2 исключения + `GlobalExceptionHandler` | Нужны для Service (бросаем) и Controller (ловим) |
| 8 | Config | `RestClientConfig` | Нужен для `NetWorthCalculationService` (инъекция `RestClient`) |
| 9 | Service | 4 сервиса | Нужны для Controller |
| 10 | Controller | 3 контроллера | Верхний слой — принимает HTTP-запросы |
| 11 | application.yml | Конфигурация 3 профилей | Настройки БД, Kafka, portfolio URL |
| 12 | build.gradle.kts | Зависимости | Добавлены `micrometer-prometheus`, `H2` |
| 13 | Tests | 4 тестовых класса, 17 тестов | Проверяют бизнес-логику Service-слоя |

**Почему именно такой порядок?** Каждый последующий слой зависит от предыдущего. Если создать Service до Entity — код не скомпилируется, потому что Service использует `AssetRepository`, который типизирован `JpaRepository<Asset, Long>`. Аналогия из QA: как тест-план → тест-кейсы → тест-скрипты. Нельзя написать скрипт, пока нет кейса.

### Итоговая статистика

- **26 файлов создано** (не считая обновлённых)
- **17 unit-тестов** в 4 тестовых классах
- **3 Liquibase-миграции** (3 таблицы, 4 индекса)
- **11 REST-эндпоинтов** (4 assets + 4 liabilities + 3 networth)
- **Компиляция:** успешна с первого раза
- **Тесты:** все 17 прошли с первого запуска

---

## 2. Проблемы, которые пришлось решать

### Проблема 1: Выбор HTTP-клиента (RestClient vs WebClient vs RestTemplate)

**Контекст:** Для расчёта Net Worth нужно получить стоимость портфеля из `portfolio-service` по HTTP. Spring предлагает три HTTP-клиента:

| Клиент | Стек | Назначение |
|--------|------|------------|
| `RestTemplate` | servlet | Устаревший (deprecated в Spring 6.1) |
| `WebClient` | reactive (WebFlux) | Для реактивных приложений |
| `RestClient` | servlet | Новый, рекомендуемый для servlet-приложений |

**Решение:** `RestClient` (Spring 6.1+).

**Почему:**
1. `networth-service` использует `spring-boot-starter-web` (servlet-стек, Tomcat), а не WebFlux
2. `RestTemplate` объявлен deprecated — Spring рекомендует мигрировать на `RestClient`
3. `WebClient` тянет за собой `spring-boot-starter-webflux` + Reactor Netty — избыточно для синхронного вызова
4. `RestClient` имеет fluent API, аналогичный `WebClient`, но работает синхронно

**Что было бы не так с WebClient:**
```groovy
// Если бы использовали WebClient, нужно было бы добавить:
implementation("org.springframework.boot:spring-boot-starter-webflux")
// Это затянуло бы в проект Reactor Netty и весь реактивный стек — ~15 MB зависимостей
// для ОДНОГО синхронного HTTP-вызова. Избыточно.
```

**Аналогия из QA:** Как выбор между Selenium WebDriver (тяжёлый, много фич) и HttpClient (лёгкий, для API-тестов). Для API-тестов не нужен Selenium — так же и WebClient не нужен для одного REST-вызова.

### Проблема 2: Что делать, если Portfolio Service недоступен?

**Контекст:** Net Worth = (ручные активы + портфель) − обязательства. Портфель получается по REST из другого сервиса. Если тот упал — что возвращать пользователю?

**Варианты:**

| Вариант | Поведение | Проблема |
|---------|-----------|----------|
| Вернуть 500 | Пользователь видит «Internal Server Error» | Плохой UX. Net Worth без портфеля всё равно полезен |
| Вернуть 503 | «Service Unavailable» | Пользователь не понимает, что часть данных доступна |
| Graceful Degradation | portfolioValue = 0, расчёт продолжается | Пользователь видит частичный результат |

**Решение:** Graceful Degradation. Если `portfolio-service` недоступен (Connection refused, timeout, HTTP 500), `fetchPortfolioValue()` ловит ВСЕ исключения, логирует `warn`, и возвращает `BigDecimal.ZERO`.

```java
// Ключевое решение: catch(Exception e) — ловим ВСЕ исключения.
// Не catch(RestClientException e), потому что может прилететь:
// - java.net.ConnectException (сервис выключен)
// - java.net.SocketTimeoutException (сервис завис)
// - HttpClientErrorException (4xx)
// - HttpServerErrorException (5xx)
// - JsonParseException (сервис вернул невалидный JSON)
// Для Net Worth MVP все эти случаи = portfolioValue=0
catch (Exception e) {
    log.warn("Не удалось получить стоимость портфеля для userId={}: {}",
            userId, e.getMessage());
}
return BigDecimal.ZERO;
```

**Аналогия из QA:** Как обработка flaky-зависимостей в тестах. Если мок-сервер не ответил — тест не падает, а помечается как «данные недоступны» (soft assertion), и остальные проверки выполняются.

### Проблема 3: Мокирование RestClient в тестах

**Контекст:** `RestClient` имеет fluent API — цепочку вызовов `get().uri().header().retrieve().body()`. Каждый метод возвращает новый объект. Чтобы замокировать, нужно создать mock для каждого звена цепочки.

**Сложность:** RestClient использует **5 уровней вложенных интерфейсов:**

```
RestClient                        → .get()
  └→ RequestHeadersUriSpec        → .uri("/path")
      └→ RequestHeadersSpec       → .header("key", "val")
          └→ RequestHeadersSpec   → .retrieve()
              └→ ResponseSpec     → .body(Class)
                  └→ T (результат)
```

**Решение:** Helper-метод `mockPortfolioRestClient()` создаёт всю цепочку моков:

```java
@SuppressWarnings("unchecked")  // Подавляем предупреждение о raw types
private void mockPortfolioRestClient(BigDecimal totalValue) {
    // 1. Готовим ожидаемый ответ
    PortfolioSummaryResponse summary = PortfolioSummaryResponse.builder()
            .totalValue(totalValue)
            .build();

    // 2. Создаём мок для каждого звена fluent API
    RestClient.RequestHeadersUriSpec requestHeadersUriSpec = mock(RestClient.RequestHeadersUriSpec.class);
    RestClient.RequestHeadersSpec requestHeadersSpec = mock(RestClient.RequestHeadersSpec.class);
    RestClient.ResponseSpec responseSpec = mock(RestClient.ResponseSpec.class);

    // 3. Связываем моки в цепочку
    when(portfolioRestClient.get()).thenReturn(requestHeadersUriSpec);       // get() → uriSpec
    when(requestHeadersUriSpec.uri(anyString())).thenReturn(requestHeadersSpec); // uri() → headersSpec
    when(requestHeadersSpec.header(anyString(), anyString())).thenReturn(requestHeadersSpec); // header() → headersSpec
    when(requestHeadersSpec.retrieve()).thenReturn(responseSpec);            // retrieve() → responseSpec
    when(responseSpec.body(PortfolioSummaryResponse.class)).thenReturn(summary); // body() → DTO
}
```

**Почему `@SuppressWarnings("unchecked")`:** Внутренние интерфейсы RestClient используют generics (`RequestHeadersUriSpec<S>`), а Mockito не может вывести generic-тип при `mock()`. Компилятор выдаёт «unchecked cast» — это безопасно в контексте тестов.

**Альтернатива:** Вместо мокирования RestClient можно было бы использовать `MockRestServiceServer` (из `spring-test`), но он работает только с `RestTemplate`, а не с `RestClient`. Для `RestClient` в тестах сообщество пока рекомендует именно ручное мокирование или WireMock (для интеграционных тестов).

### Проблема 4: Snapshot хранит totalAssets — какую именно сумму?

**Контекст:** В `NetWorthSummaryResponse` есть два поля, связанных с активами:
- `totalAssets` — только ручные активы (вклады, недвижимость и т.д.)
- `totalAssetsWithPortfolio` — ручные активы + стоимость портфеля

Какое из них сохранять в снэпшот?

**Решение:** В `NetWorthSnapshot.totalAssets` сохраняем `totalAssetsWithPortfolio` (с портфелем), а `portfolioValue` сохраняем отдельно.

```java
NetWorthSnapshot snapshot = NetWorthSnapshot.builder()
        .totalAssets(summary.getTotalAssetsWithPortfolio())  // ← ВСЕ активы (ручные + портфель)
        .totalLiabilities(summary.getTotalLiabilities())
        .netWorth(summary.getNetWorth())
        .portfolioValue(summary.getPortfolioValue())         // ← Отдельно: сколько из активов — портфель
        .build();
```

**Почему:** На графике истории пользователь хочет видеть полную картину (включая портфель). А отдельное поле `portfolioValue` позволяет отобразить на графике разбивку: «вот сколько — ручные активы, а вот сколько — инвестиции».

### Проблема 5: Множественные снэпшоты в один день

**Контекст:** Пользователь может нажать «Создать снэпшот» несколько раз за день. В базе появятся дубли по дате.

**Текущее решение:** Разрешаем создавать несколько снэпшотов за одну дату. Для графика это некритично — можно показывать последний или все.

**Альтернативы для будущего:**
1. **UNIQUE constraint** на `(user_id, snapshot_date)` — при повторном создании будет конфликт, нужно делать `ON CONFLICT UPDATE`
2. **Проверка в Service** — если снэпшот за сегодня уже есть, обновить его вместо создания нового
3. **Фильтрация при выдаче** — `findByUserIdOrderBySnapshotDateAsc` группирует по дате и берёт последний

---

## 3. Структура кода (все файлы и пакеты)

### Дерево файлов

```
services/networth-service/
├── Dockerfile
├── build.gradle.kts
└── src/
    ├── main/
    │   ├── java/com/financeapp/networth/
    │   │   ├── NetWorthServiceApplication.java    # Точка входа Spring Boot
    │   │   ├── config/
    │   │   │   └── RestClientConfig.java          # Бин RestClient для portfolio-service
    │   │   ├── controller/
    │   │   │   ├── AssetController.java           # CRUD /api/v1/networth/assets
    │   │   │   ├── LiabilityController.java       # CRUD /api/v1/networth/liabilities
    │   │   │   └── NetWorthController.java        # /summary, /snapshots, /history
    │   │   ├── dto/
    │   │   │   ├── AssetRequest.java              # Входной DTO для создания/обновления актива
    │   │   │   ├── AssetResponse.java             # Выходной DTO актива
    │   │   │   ├── LiabilityRequest.java          # Входной DTO для создания/обновления обязательства
    │   │   │   ├── LiabilityResponse.java         # Выходной DTO обязательства
    │   │   │   ├── NetWorthSummaryResponse.java   # Сводка Net Worth (текущий расчёт)
    │   │   │   ├── NetWorthSnapshotResponse.java  # Снэпшот (сохранённый расчёт)
    │   │   │   ├── PortfolioSummaryResponse.java  # DTO для десериализации ответа portfolio-service
    │   │   │   └── ErrorResponse.java             # Стандартная ошибка с полем validationErrors
    │   │   ├── entity/
    │   │   │   ├── AssetCategory.java             # Enum: DEPOSIT, REAL_ESTATE, VEHICLE, CASH, OTHER
    │   │   │   ├── LiabilityCategory.java         # Enum: MORTGAGE, LOAN, DEBT, OTHER
    │   │   │   ├── Asset.java                     # JPA-сущность: актив пользователя
    │   │   │   ├── Liability.java                 # JPA-сущность: обязательство пользователя
    │   │   │   └── NetWorthSnapshot.java          # JPA-сущность: снэпшот Net Worth
    │   │   ├── exception/
    │   │   │   ├── AssetNotFoundException.java         # 404 для актива
    │   │   │   ├── LiabilityNotFoundException.java     # 404 для обязательства
    │   │   │   └── GlobalExceptionHandler.java         # @RestControllerAdvice
    │   │   ├── mapper/
    │   │   │   ├── AssetMapper.java               # Entity ↔ DTO конвертация для активов
    │   │   │   └── LiabilityMapper.java           # Entity ↔ DTO конвертация для обязательств
    │   │   ├── repository/
    │   │   │   ├── AssetRepository.java           # JpaRepository для assets
    │   │   │   ├── LiabilityRepository.java       # JpaRepository для liabilities
    │   │   │   └── NetWorthSnapshotRepository.java # JpaRepository для snapshots
    │   │   └── service/
    │   │       ├── AssetService.java              # CRUD логика для активов
    │   │       ├── LiabilityService.java          # CRUD логика для обязательств
    │   │       ├── NetWorthCalculationService.java # Расчёт Net Worth + REST-вызов к portfolio
    │   │       └── SnapshotService.java           # Создание и получение снэпшотов
    │   └── resources/
    │       ├── application.yml                    # Конфигурация (3 профиля)
    │       └── db/changelog/
    │           ├── db.changelog-master.yaml        # Master changelog
    │           ├── 001-create-assets-table.yaml    # Таблица assets
    │           ├── 002-create-liabilities-table.yaml # Таблица liabilities
    │           └── 003-create-networth-snapshots-table.yaml # Таблица networth_snapshots
    └── test/
        └── java/com/financeapp/networth/service/
            ├── AssetServiceTest.java              # 6 тестов
            ├── LiabilityServiceTest.java          # 4 теста
            ├── NetWorthCalculationServiceTest.java # 4 теста
            └── SnapshotServiceTest.java           # 3 теста
```

### Потоки данных между слоями

```
HTTP-запрос (JSON)
    │
    ▼
Controller (принимает @RequestBody, валидирует @Valid, извлекает X-User-Id)
    │
    ▼
Service (бизнес-логика: CRUD, расчёт Net Worth, снэпшоты)
    │                    │
    ▼                    ▼
Repository (JPA)    RestClient (HTTP → portfolio-service)
    │                    │
    ▼                    ▼
Entity (JPA)        PortfolioSummaryResponse (DTO)
    │
    ▼
Mapper (Entity → Response DTO)
    │
    ▼
Controller (ResponseEntity → JSON)
```

### Разбор каждого файла

#### 3.1. Enums — `AssetCategory.java` и `LiabilityCategory.java`

```java
public enum AssetCategory {
    DEPOSIT,        // Банковский вклад
    REAL_ESTATE,    // Недвижимость
    VEHICLE,        // Транспорт
    CASH,           // Наличные
    OTHER           // Прочее
}
```

```java
public enum LiabilityCategory {
    MORTGAGE,   // Ипотека
    LOAN,       // Кредит
    DEBT,       // Долг
    OTHER       // Прочее
}
```

**Зачем Enum, а не String?** Ограничивает допустимые значения на уровне типов. Если фронтенд пришлёт `"category": "INVALID"`, Jackson бросит `HttpMessageNotReadableException` — запрос не дойдёт до Service-слоя.

**Хранение в БД:** `@Enumerated(EnumType.STRING)` в Entity. В таблице хранится текст `'DEPOSIT'`, а не число `0`. Преимущество: в SQL-запросах видно категорию по имени, а не по порядковому номеру.

#### 3.2. Entity — `Asset.java`

```java
@Entity
@Table(name = "assets")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class Asset {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)  // PostgreSQL BIGSERIAL
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;  // Без FK — auth-service в другой БД

    @Column(nullable = false, length = 255)
    private String name;  // "Вклад в Сбере", "Квартира на Тверской"

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private AssetCategory category;  // DEPOSIT, REAL_ESTATE, ...

    @Column(nullable = false, precision = 18, scale = 2)
    private BigDecimal value;  // Стоимость в валюте

    @Column(nullable = false, length = 3)
    @Builder.Default
    private String currency = "RUB";  // По умолчанию — рубли

    @Column(length = 500)
    private String notes;  // Заметки (опционально)

    @CreationTimestamp                          // Hibernate автоматически ставит при INSERT
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp                            // Hibernate автоматически обновляет при UPDATE
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
```

**Ключевые аннотации:**
- `@Builder.Default` — без неё `currency` в Builder будет `null`, даже если в поле указано `= "RUB"`. Lombok Builder **игнорирует** default-значения полей, если не указать `@Builder.Default`.
- `@CreationTimestamp` / `@UpdateTimestamp` — аннотации **Hibernate** (не JPA). Автоматически заполняют поля `createdAt` и `updatedAt`. Аналог `DEFAULT CURRENT_TIMESTAMP` в SQL, но на уровне Java.
- `precision = 18, scale = 2` — число с 18 значащими цифрами и 2 знаками после запятой. Максимум: `9999999999999999.99` (16 разрядов до запятой). Для финансов BigDecimal обязателен — `double` даёт погрешности округления.

**Почему `userId` — Long, а не ссылка на User Entity?** Потому что таблица `users` находится в **другой базе данных** (`auth_db` на порту 5441). JPA FK работают только в пределах одной БД. Связь между сервисами — через API, не через FK.

#### 3.3. Entity — `Liability.java`

Структура идентична `Asset`, отличается только:
- Таблица: `liabilities`
- Enum: `LiabilityCategory` (MORTGAGE, LOAN, DEBT, OTHER)

#### 3.4. Entity — `NetWorthSnapshot.java`

```java
@Entity
@Table(name = "networth_snapshots")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class NetWorthSnapshot {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "snapshot_date", nullable = false)
    private LocalDate snapshotDate;  // ← LocalDate, не LocalDateTime! Один снэпшот = один день

    @Column(name = "total_assets", nullable = false, precision = 18, scale = 2)
    private BigDecimal totalAssets;       // Ручные активы + портфель

    @Column(name = "total_liabilities", nullable = false, precision = 18, scale = 2)
    private BigDecimal totalLiabilities;  // Сумма обязательств

    @Column(name = "net_worth", nullable = false, precision = 18, scale = 2)
    private BigDecimal netWorth;          // totalAssets - totalLiabilities

    @Column(name = "portfolio_value", precision = 18, scale = 2)
    private BigDecimal portfolioValue;    // Сколько из totalAssets — портфель (nullable!)

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;      // ← А вот тут LocalDateTime — время создания записи
}
```

**Отличия от Asset/Liability:**
- Нет `@UpdateTimestamp` — снэпшоты НЕ обновляются, они immutable (записали и забыли)
- `snapshotDate` — `LocalDate` (без времени): «снэпшот на 14 марта 2026», не «на 14:32:15»
- `portfolioValue` — nullable в БД (без `nullable = false`): если портфель не был доступен при создании снэпшота

#### 3.5. DTO — Request/Response

**AssetRequest (входной):**

```java
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class AssetRequest {

    @NotBlank(message = "Название актива обязательно")
    @Size(max = 255, message = "Название не должно превышать 255 символов")
    private String name;

    @NotNull(message = "Категория актива обязательна")
    private AssetCategory category;

    @NotNull(message = "Стоимость обязательна")
    @DecimalMin(value = "0", message = "Стоимость не может быть отрицательной")
    private BigDecimal value;

    @Size(max = 3, message = "Валюта — код из 3 символов")
    private String currency;  // Опционально, default = RUB (в Mapper)

    @Size(max = 500, message = "Заметка не должна превышать 500 символов")
    private String notes;     // Опционально
}
```

**Валидация:**
- `@NotBlank` — не пустая строка и не null (строже, чем `@NotNull`)
- `@DecimalMin("0")` — стоимость ≥ 0. Актив с отрицательной стоимостью — это обязательство
- Сообщения на русском — отображаются в `validationErrors` ответа

**AssetResponse (выходной):**
```java
public class AssetResponse {
    private Long id;
    private String name;
    private AssetCategory category;
    private BigDecimal value;
    private String currency;
    private String notes;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
```

Без аннотаций валидации — это выходной DTO, его не валидируют.

**NetWorthSummaryResponse (сводка расчёта):**

```java
public class NetWorthSummaryResponse {
    private BigDecimal totalAssets;              // Сумма ручных активов
    private BigDecimal portfolioValue;           // Стоимость портфеля (из portfolio-service)
    private BigDecimal totalAssetsWithPortfolio;  // totalAssets + portfolioValue
    private BigDecimal totalLiabilities;          // Сумма обязательств
    private BigDecimal netWorth;                  // totalAssetsWithPortfolio - totalLiabilities
    private Integer numberOfAssets;               // Количество активов
    private Integer numberOfLiabilities;          // Количество обязательств
}
```

Это «текущий» расчёт — каждый раз пересчитывается заново из БД + REST.

**PortfolioSummaryResponse (ответ portfolio-service):**

```java
public class PortfolioSummaryResponse {
    private BigDecimal totalValue;       // ← Используется для Net Worth
    private BigDecimal totalInvested;    // Не используется, но десериализуется
    private Integer numberOfPositions;    // Не используется
}
```

Этот DTO повторяет структуру ответа `GET /api/v1/portfolio/summary` из `portfolio-service`. Jackson при десериализации игнорирует неизвестные поля (по умолчанию), поэтому можно не описывать все поля.

**ErrorResponse (ошибка):**

```java
@JsonInclude(JsonInclude.Include.NON_NULL)  // Поля с null НЕ включаются в JSON
public class ErrorResponse {
    private int status;                       // HTTP-код (404, 400, 500)
    private String error;                     // "Not Found", "Validation Error"
    private String message;                   // "Актив с id 999 не найден"
    private Map<String, String> validationErrors;  // {"name": "Название актива обязательно"}

    @Builder.Default
    private LocalDateTime timestamp = LocalDateTime.now();
}
```

`@JsonInclude(NON_NULL)` — если ошибка не связана с валидацией, поле `validationErrors` будет `null` и не попадёт в JSON. Без этой аннотации в JSON было бы `"validationErrors": null` — это загрязняет ответ.

#### 3.6. Repository — интерфейсы JPA

```java
public interface AssetRepository extends JpaRepository<Asset, Long> {
    List<Asset> findByUserId(Long userId);           // SELECT * FROM assets WHERE user_id = ?
    Optional<Asset> findByUserIdAndId(Long userId, Long id);  // WHERE user_id = ? AND id = ?
}
```

**Зачем `findByUserIdAndId`, а не просто `findById`?** Безопасность. `findById(42)` вернёт актив с `id=42` ЛЮБОГО пользователя. `findByUserIdAndId(1, 42)` вернёт актив 42 ТОЛЬКО если он принадлежит пользователю 1. Без этого пользователь мог бы редактировать/удалять чужие активы, подставив чужой ID в URL.

**Аналогия из QA:** Это как IDOR-проверка (Insecure Direct Object Reference). `findByUserIdAndId` — встроенная защита от IDOR на уровне Repository.

```java
public interface NetWorthSnapshotRepository extends JpaRepository<NetWorthSnapshot, Long> {
    List<NetWorthSnapshot> findByUserIdOrderBySnapshotDateAsc(Long userId);
    // SELECT * FROM networth_snapshots WHERE user_id = ? ORDER BY snapshot_date ASC
}
```

**`OrderBySnapshotDateAsc`** — Spring Data JPA автоматически генерирует `ORDER BY snapshot_date ASC` из имени метода. Для графика нужна хронологическая сортировка (от старых к новым).

#### 3.7. Mapper — `AssetMapper.java`

```java
@Component  // Spring-бин, инжектируется в Service
public class AssetMapper {

    // Request DTO → Entity (для создания)
    public Asset toEntity(AssetRequest request, Long userId) {
        return Asset.builder()
                .userId(userId)                // userId приходит из заголовка, НЕ из тела запроса
                .name(request.getName())
                .category(request.getCategory())
                .value(request.getValue())
                .currency(request.getCurrency() != null ? request.getCurrency() : "RUB")
                .notes(request.getNotes())
                .build();
    }

    // Entity → Response DTO (для выдачи)
    public AssetResponse toResponse(Asset entity) {
        return AssetResponse.builder()
                .id(entity.getId())
                .name(entity.getName())
                .category(entity.getCategory())
                .value(entity.getValue())
                .currency(entity.getCurrency())
                .notes(entity.getNotes())
                .createdAt(entity.getCreatedAt())
                .updatedAt(entity.getUpdatedAt())
                .build();
    }

    // Обновление существующей Entity полями из Request
    public void updateEntity(Asset entity, AssetRequest request) {
        entity.setName(request.getName());
        entity.setCategory(request.getCategory());
        entity.setValue(request.getValue());
        if (request.getCurrency() != null) {     // Не затираем валюту, если не передали
            entity.setCurrency(request.getCurrency());
        }
        entity.setNotes(request.getNotes());     // Заметку можно очистить (null)
    }
}
```

**Три метода маппера:**
1. `toEntity()` — при создании нового актива. `userId` передаётся отдельно (из заголовка `X-User-Id`)
2. `toResponse()` — при выдаче клиенту. Включает `id`, `createdAt`, `updatedAt`
3. `updateEntity()` — при обновлении. Мутирует существующую Entity вместо создания новой

**Почему `updateEntity()` мутирует, а не создаёт новую Entity?** Потому что JPA отслеживает (dirty checking) изменения в managed-объекте. Если получить Entity из БД, изменить поля и вызвать `save()` — JPA сгенерирует `UPDATE SET name=... WHERE id=...`. Если создать новую Entity с тем же `id` — JPA может запутаться (detached entity).

**Почему не MapStruct?** MapStruct — генератор мапперов, который автоматически создаёт код маппинга на этапе компиляции. Для 2 маппера с 3 методами каждый — это overengineering. Ручные мапперы проще читать и отлаживать.

#### 3.8. Exceptions — `AssetNotFoundException.java`

```java
public class AssetNotFoundException extends RuntimeException {
    public AssetNotFoundException(Long assetId) {
        super("Актив с id " + assetId + " не найден");
    }
}
```

**Extends `RuntimeException`**, а не `Exception`. Почему?
- `RuntimeException` — unchecked exception. Не нужно объявлять `throws` в сигнатуре метода
- Spring `@ExceptionHandler` ловит оба типа, но unchecked проще использовать в лямбдах и Stream API
- Конвенция Spring: бизнес-исключения обычно наследуют `RuntimeException`

#### 3.9. GlobalExceptionHandler — `@RestControllerAdvice`

```java
@RestControllerAdvice  // Ловит исключения из ВСЕХ контроллеров этого приложения
public class GlobalExceptionHandler {

    // 404 — актив не найден
    @ExceptionHandler(AssetNotFoundException.class)
    public ResponseEntity<ErrorResponse> handleAssetNotFound(AssetNotFoundException ex) {
        ErrorResponse error = ErrorResponse.builder()
                .status(HttpStatus.NOT_FOUND.value())    // 404
                .error("Not Found")
                .message(ex.getMessage())                 // "Актив с id 999 не найден"
                .build();
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(error);
    }

    // 400 — ошибка валидации (@Valid)
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> handleValidation(MethodArgumentNotValidException ex) {
        Map<String, String> validationErrors = new HashMap<>();
        ex.getBindingResult().getFieldErrors().forEach(fieldError ->
                validationErrors.put(
                    fieldError.getField(),             // "name"
                    fieldError.getDefaultMessage()     // "Название актива обязательно"
                )
        );
        ErrorResponse error = ErrorResponse.builder()
                .status(HttpStatus.BAD_REQUEST.value())  // 400
                .error("Validation Error")
                .message("Ошибка валидации входных данных")
                .validationErrors(validationErrors)       // {"name": "...", "value": "..."}
                .build();
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(error);
    }

    // 500 — любое непредвиденное исключение
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleGeneral(Exception ex) {
        ErrorResponse error = ErrorResponse.builder()
                .status(HttpStatus.INTERNAL_SERVER_ERROR.value())
                .error("Internal Server Error")
                .message("Внутренняя ошибка сервера")     // НЕ показываем ex.getMessage() наружу
                .build();
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(error);
    }
}
```

**Порядок обработки:** Spring выбирает наиболее специфичный `@ExceptionHandler`. `AssetNotFoundException` ловится своим обработчиком (404), `NullPointerException` — общим (`Exception.class`, 500).

**Безопасность:** `handleGeneral()` НЕ показывает `ex.getMessage()` наружу — там может быть SQL-запрос, stack trace, путь к файлу. Вместо этого — фиксированная строка.

#### 3.10. Config — `RestClientConfig.java`

```java
@Configuration
public class RestClientConfig {

    @Bean
    public RestClient portfolioRestClient(
            @Value("${services.portfolio.url}") String portfolioBaseUrl) {
        return RestClient.builder()
                .baseUrl(portfolioBaseUrl)  // "http://localhost:8082" или "http://portfolio-service:8082"
                .build();
    }
}
```

**Зачем отдельный `@Configuration`?** Чтобы `RestClient` был Spring-бином и инжектировался в `NetWorthCalculationService` через конструктор. Без этого пришлось бы создавать `RestClient` внутри сервиса — это затруднило бы тестирование (нельзя подменить mock).

**`@Value("${services.portfolio.url}")`** — берёт URL из `application.yml`. Разные значения для разных профилей:
- `local`: `http://localhost:8082` (portfolio-service на хосте)
- `docker`: `http://portfolio-service:8082` (по Docker-сети)
- `test`: `http://localhost:9999` (фиктивный, в тестах RestClient мокается)

#### 3.11. Service — `AssetService.java`

```java
@Service
@RequiredArgsConstructor  // Lombok генерирует конструктор для final-полей
public class AssetService {

    private final AssetRepository assetRepository;
    private final AssetMapper assetMapper;

    // 1. Получить все активы пользователя
    public List<AssetResponse> getAssets(Long userId) {
        return assetRepository.findByUserId(userId).stream()
                .map(assetMapper::toResponse)   // Entity → Response DTO
                .toList();                       // Stream → List
    }

    // 2. Создать актив
    @Transactional
    public AssetResponse createAsset(Long userId, AssetRequest request) {
        Asset asset = assetMapper.toEntity(request, userId);  // DTO → Entity
        asset = assetRepository.save(asset);                   // INSERT
        return assetMapper.toResponse(asset);                  // Entity → Response DTO
    }

    // 3. Обновить актив
    @Transactional
    public AssetResponse updateAsset(Long userId, Long assetId, AssetRequest request) {
        Asset asset = assetRepository.findByUserIdAndId(userId, assetId)
                .orElseThrow(() -> new AssetNotFoundException(assetId));  // 404 если не найден
        assetMapper.updateEntity(asset, request);  // Мутация полей Entity
        asset = assetRepository.save(asset);        // UPDATE
        return assetMapper.toResponse(asset);
    }

    // 4. Удалить актив
    @Transactional
    public void deleteAsset(Long userId, Long assetId) {
        Asset asset = assetRepository.findByUserIdAndId(userId, assetId)
                .orElseThrow(() -> new AssetNotFoundException(assetId));
        assetRepository.delete(asset);              // DELETE
    }
}
```

**Паттерн «Найди или брось исключение»:**
```java
assetRepository.findByUserIdAndId(userId, assetId)
        .orElseThrow(() -> new AssetNotFoundException(assetId));
```
Это Java-идиома для `Optional`. Если актив не найден — бросается исключение, которое ловится `GlobalExceptionHandler` и превращается в HTTP 404.

**`@Transactional`:** Все CUD-операции (Create, Update, Delete) обёрнуты в транзакцию. Если что-то упадёт после `save()` — изменения откатятся. `getAssets()` — read-only, транзакция не нужна.

#### 3.12. Service — `NetWorthCalculationService.java`

```java
@Service
@RequiredArgsConstructor
@Slf4j  // Lombok: создаёт поле `private static final Logger log = ...`
public class NetWorthCalculationService {

    private final AssetRepository assetRepository;
    private final LiabilityRepository liabilityRepository;
    private final RestClient portfolioRestClient;  // Инжектируется из RestClientConfig

    public NetWorthSummaryResponse calculateNetWorth(Long userId) {
        // Шаг 1: Ручные активы из БД
        List<Asset> assets = assetRepository.findByUserId(userId);
        BigDecimal totalAssets = assets.stream()
                .map(Asset::getValue)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        // Шаг 2: Портфель из portfolio-service (REST)
        BigDecimal portfolioValue = fetchPortfolioValue(userId);

        // Шаг 3: Обязательства из БД
        List<Liability> liabilities = liabilityRepository.findByUserId(userId);
        BigDecimal totalLiabilities = liabilities.stream()
                .map(Liability::getValue)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        // Шаг 4: Формула
        BigDecimal totalAssetsWithPortfolio = totalAssets.add(portfolioValue);
        BigDecimal netWorth = totalAssetsWithPortfolio.subtract(totalLiabilities);

        return NetWorthSummaryResponse.builder()
                .totalAssets(totalAssets)
                .portfolioValue(portfolioValue)
                .totalAssetsWithPortfolio(totalAssetsWithPortfolio)
                .totalLiabilities(totalLiabilities)
                .netWorth(netWorth)
                .numberOfAssets(assets.size())
                .numberOfLiabilities(liabilities.size())
                .build();
    }

    // Package-private (без модификатора) — доступен для тестов в том же пакете
    BigDecimal fetchPortfolioValue(Long userId) {
        try {
            PortfolioSummaryResponse summary = portfolioRestClient.get()
                    .uri("/api/v1/portfolio/summary")       // Путь к эндпоинту portfolio-service
                    .header("X-User-Id", userId.toString()) // Проброс userId
                    .retrieve()                              // Выполнить HTTP-запрос
                    .body(PortfolioSummaryResponse.class);   // JSON → DTO

            if (summary != null && summary.getTotalValue() != null) {
                return summary.getTotalValue();
            }
        } catch (Exception e) {
            log.warn("Не удалось получить стоимость портфеля для userId={}: {}",
                    userId, e.getMessage());
        }
        return BigDecimal.ZERO;
    }
}
```

**`fetchPortfolioValue()` — package-private (не private, не public):**
Модификатор доступа опущен намеренно. Метод доступен из тестов в том же пакете (`com.financeapp.networth.service`), что позволяет тестировать его поведение отдельно. В продакшен-коде другие классы из других пакетов его не увидят.

**Цепочка `reduce(BigDecimal.ZERO, BigDecimal::add)`:**
Это суммирование Stream'а BigDecimal. `BigDecimal.ZERO` — начальное значение (identity). `BigDecimal::add` — функция аккумуляции. Если список пустой — вернётся `ZERO`.

#### 3.13. Service — `SnapshotService.java`

```java
@Service
@RequiredArgsConstructor
public class SnapshotService {

    private final NetWorthSnapshotRepository snapshotRepository;
    private final NetWorthCalculationService calculationService;

    @Transactional
    public NetWorthSnapshotResponse createSnapshot(Long userId) {
        // 1. Рассчитать текущий Net Worth (включая REST-вызов к portfolio)
        NetWorthSummaryResponse summary = calculationService.calculateNetWorth(userId);

        // 2. Создать Entity снэпшота
        NetWorthSnapshot snapshot = NetWorthSnapshot.builder()
                .userId(userId)
                .snapshotDate(LocalDate.now())                        // Сегодняшняя дата
                .totalAssets(summary.getTotalAssetsWithPortfolio())    // ← С портфелем!
                .totalLiabilities(summary.getTotalLiabilities())
                .netWorth(summary.getNetWorth())
                .portfolioValue(summary.getPortfolioValue())          // Отдельно: доля портфеля
                .build();

        // 3. Сохранить в БД
        snapshot = snapshotRepository.save(snapshot);

        // 4. Вернуть Response DTO
        return toResponse(snapshot);
    }

    public List<NetWorthSnapshotResponse> getHistory(Long userId) {
        return snapshotRepository.findByUserIdOrderBySnapshotDateAsc(userId).stream()
                .map(this::toResponse)
                .toList();
    }

    // Приватный маппер (не выносим в отдельный Mapper, т.к. используется только здесь)
    private NetWorthSnapshotResponse toResponse(NetWorthSnapshot snapshot) {
        return NetWorthSnapshotResponse.builder()
                .id(snapshot.getId())
                .snapshotDate(snapshot.getSnapshotDate())
                .totalAssets(snapshot.getTotalAssets())
                .totalLiabilities(snapshot.getTotalLiabilities())
                .netWorth(snapshot.getNetWorth())
                .portfolioValue(snapshot.getPortfolioValue())
                .createdAt(snapshot.getCreatedAt())
                .build();
    }
}
```

**Почему маппер `toResponse()` приватный и внутри Service?** Потому что `NetWorthSnapshot` → `NetWorthSnapshotResponse` — тривиальное преобразование (все поля совпадают), используется только в этом сервисе. Выносить в отдельный `@Component` — избыточно.

**`@Transactional` на `createSnapshot()`:** Расчёт + сохранение должны быть атомарными. Если `save()` упадёт — ничего страшного (данные не изменились). Но `@Transactional` также гарантирует, что JPA сессия «жива» на протяжении всего метода.

#### 3.14. Controllers

**AssetController:**
```java
@RestController
@RequestMapping("/api/v1/networth/assets")
@RequiredArgsConstructor
public class AssetController {

    private final AssetService assetService;

    @GetMapping
    public ResponseEntity<List<AssetResponse>> getAssets(
            @RequestHeader("X-User-Id") Long userId) {     // ← Заголовок, не path variable
        return ResponseEntity.ok(assetService.getAssets(userId));
    }

    @PostMapping
    public ResponseEntity<AssetResponse> createAsset(
            @RequestHeader("X-User-Id") Long userId,
            @Valid @RequestBody AssetRequest request) {      // ← @Valid запускает валидацию
        AssetResponse response = assetService.createAsset(userId, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);  // 201 Created
    }

    @PutMapping("/{assetId}")
    public ResponseEntity<AssetResponse> updateAsset(
            @RequestHeader("X-User-Id") Long userId,
            @PathVariable Long assetId,
            @Valid @RequestBody AssetRequest request) {
        return ResponseEntity.ok(assetService.updateAsset(userId, assetId, request));  // 200 OK
    }

    @DeleteMapping("/{assetId}")
    public ResponseEntity<Void> deleteAsset(
            @RequestHeader("X-User-Id") Long userId,
            @PathVariable Long assetId) {
        assetService.deleteAsset(userId, assetId);
        return ResponseEntity.noContent().build();  // 204 No Content
    }
}
```

**Паттерн извлечения userId из заголовка:**
Все контроллеры Net Worth Service получают `userId` из заголовка `X-User-Id`. Этот заголовок добавляет API Gateway после проверки JWT-токена. Net Worth Service **доверяет** API Gateway — не проверяет токен сам.

**HTTP-коды:**
- `GET` → 200 OK
- `POST` → 201 Created
- `PUT` → 200 OK
- `DELETE` → 204 No Content

**NetWorthController:**
```java
@RestController
@RequestMapping("/api/v1/networth")
@RequiredArgsConstructor
public class NetWorthController {

    private final NetWorthCalculationService calculationService;
    private final SnapshotService snapshotService;

    @GetMapping("/summary")     // Текущий расчёт (не сохраняется)
    public ResponseEntity<NetWorthSummaryResponse> getSummary(
            @RequestHeader("X-User-Id") Long userId) {
        return ResponseEntity.ok(calculationService.calculateNetWorth(userId));
    }

    @PostMapping("/snapshots")  // Создать снэпшот (сохраняется в БД)
    public ResponseEntity<NetWorthSnapshotResponse> createSnapshot(
            @RequestHeader("X-User-Id") Long userId) {
        NetWorthSnapshotResponse snapshot = snapshotService.createSnapshot(userId);
        return ResponseEntity.status(HttpStatus.CREATED).body(snapshot);
    }

    @GetMapping("/history")     // История снэпшотов (для графика)
    public ResponseEntity<List<NetWorthSnapshotResponse>> getHistory(
            @RequestHeader("X-User-Id") Long userId) {
        return ResponseEntity.ok(snapshotService.getHistory(userId));
    }
}
```

---

## 4. Инструкция по использованию (curl-команды)

### Предварительные условия

```bash
# 1. Поднять инфраструктуру (БД, Kafka)
docker compose up -d networth-db kafka

# 2. Запустить portfolio-service (для расчёта Net Worth с портфелем)
cd services/portfolio-service && ../../gradlew bootRun --args='--spring.profiles.active=local'

# 3. Запустить networth-service
cd services/networth-service && ../../gradlew bootRun --args='--spring.profiles.active=local'
```

Сервис доступен на `http://localhost:8084`.

Все запросы требуют заголовок `X-User-Id` — идентификатор пользователя.

---

### 4.1. Создать актив — `POST /api/v1/networth/assets`

```bash
curl -X POST http://localhost:8084/api/v1/networth/assets \
  -H "Content-Type: application/json" \
  -H "X-User-Id: 1" \
  -d '{
    "name": "Вклад в Сбере",
    "category": "DEPOSIT",
    "value": 500000,
    "currency": "RUB",
    "notes": "Срок: 12 мес, ставка 18%"
  }'
```

**Ожидаемый ответ (201 Created):**
```json
{
  "id": 1,
  "name": "Вклад в Сбере",
  "category": "DEPOSIT",
  "value": 500000.00,
  "currency": "RUB",
  "notes": "Срок: 12 мес, ставка 18%",
  "createdAt": "2026-03-14T10:30:00",
  "updatedAt": "2026-03-14T10:30:00"
}
```

**Ещё примеры создания активов:**

```bash
# Квартира
curl -X POST http://localhost:8084/api/v1/networth/assets \
  -H "Content-Type: application/json" \
  -H "X-User-Id: 1" \
  -d '{
    "name": "Квартира на Тверской",
    "category": "REAL_ESTATE",
    "value": 15000000
  }'

# Автомобиль
curl -X POST http://localhost:8084/api/v1/networth/assets \
  -H "Content-Type: application/json" \
  -H "X-User-Id: 1" \
  -d '{
    "name": "Toyota Camry 2024",
    "category": "VEHICLE",
    "value": 3500000,
    "notes": "Оценочная стоимость на вторичном рынке"
  }'
```

**Допустимые значения `category`:** `DEPOSIT`, `REAL_ESTATE`, `VEHICLE`, `CASH`, `OTHER`

**Если пропустить обязательное поле (ошибка валидации, 400):**

```bash
curl -X POST http://localhost:8084/api/v1/networth/assets \
  -H "Content-Type: application/json" \
  -H "X-User-Id: 1" \
  -d '{
    "category": "DEPOSIT",
    "value": 500000
  }'
```

**Ответ (400 Bad Request):**
```json
{
  "status": 400,
  "error": "Validation Error",
  "message": "Ошибка валидации входных данных",
  "validationErrors": {
    "name": "Название актива обязательно"
  },
  "timestamp": "2026-03-14T10:30:00"
}
```

### 4.2. Получить все активы — `GET /api/v1/networth/assets`

```bash
curl http://localhost:8084/api/v1/networth/assets \
  -H "X-User-Id: 1"
```

**Ожидаемый ответ (200 OK):**
```json
[
  {
    "id": 1,
    "name": "Вклад в Сбере",
    "category": "DEPOSIT",
    "value": 500000.00,
    "currency": "RUB",
    "notes": "Срок: 12 мес, ставка 18%",
    "createdAt": "2026-03-14T10:30:00",
    "updatedAt": "2026-03-14T10:30:00"
  },
  {
    "id": 2,
    "name": "Квартира на Тверской",
    "category": "REAL_ESTATE",
    "value": 15000000.00,
    "currency": "RUB",
    "notes": null,
    "createdAt": "2026-03-14T10:31:00",
    "updatedAt": "2026-03-14T10:31:00"
  }
]
```

**Для пользователя без активов** — вернёт пустой массив `[]` (200 OK, не 404).

### 4.3. Обновить актив — `PUT /api/v1/networth/assets/{id}`

```bash
curl -X PUT http://localhost:8084/api/v1/networth/assets/1 \
  -H "Content-Type: application/json" \
  -H "X-User-Id: 1" \
  -d '{
    "name": "Вклад в Сбере (пополнен)",
    "category": "DEPOSIT",
    "value": 600000,
    "notes": "Пополнение 100К, ставка 18%"
  }'
```

**Ожидаемый ответ (200 OK):**
```json
{
  "id": 1,
  "name": "Вклад в Сбере (пополнен)",
  "category": "DEPOSIT",
  "value": 600000.00,
  "currency": "RUB",
  "notes": "Пополнение 100К, ставка 18%",
  "createdAt": "2026-03-14T10:30:00",
  "updatedAt": "2026-03-14T10:35:00"
}
```

**Если актив не найден (404):**

```bash
curl -X PUT http://localhost:8084/api/v1/networth/assets/999 \
  -H "Content-Type: application/json" \
  -H "X-User-Id: 1" \
  -d '{"name": "Тест", "category": "OTHER", "value": 100}'
```

**Ответ (404 Not Found):**
```json
{
  "status": 404,
  "error": "Not Found",
  "message": "Актив с id 999 не найден",
  "timestamp": "2026-03-14T10:35:00"
}
```

### 4.4. Удалить актив — `DELETE /api/v1/networth/assets/{id}`

```bash
curl -X DELETE http://localhost:8084/api/v1/networth/assets/1 \
  -H "X-User-Id: 1"
```

**Ожидаемый ответ:** `204 No Content` (пустое тело).

**Если актив не найден:** 404 (аналогично update).

### 4.5. Создать обязательство — `POST /api/v1/networth/liabilities`

```bash
curl -X POST http://localhost:8084/api/v1/networth/liabilities \
  -H "Content-Type: application/json" \
  -H "X-User-Id: 1" \
  -d '{
    "name": "Ипотека",
    "category": "MORTGAGE",
    "value": 5000000,
    "notes": "Банк: Сбер, ставка 11%, до 2035"
  }'
```

**Ожидаемый ответ (201 Created):**
```json
{
  "id": 1,
  "name": "Ипотека",
  "category": "MORTGAGE",
  "value": 5000000.00,
  "currency": "RUB",
  "notes": "Банк: Сбер, ставка 11%, до 2035",
  "createdAt": "2026-03-14T10:40:00",
  "updatedAt": "2026-03-14T10:40:00"
}
```

**Ещё примеры:**

```bash
# Автокредит
curl -X POST http://localhost:8084/api/v1/networth/liabilities \
  -H "Content-Type: application/json" \
  -H "X-User-Id: 1" \
  -d '{
    "name": "Автокредит",
    "category": "LOAN",
    "value": 800000,
    "notes": "Осталось 24 платежа"
  }'

# Долг другу
curl -X POST http://localhost:8084/api/v1/networth/liabilities \
  -H "Content-Type: application/json" \
  -H "X-User-Id: 1" \
  -d '{
    "name": "Долг Василию",
    "category": "DEBT",
    "value": 50000
  }'
```

**Допустимые значения `category`:** `MORTGAGE`, `LOAN`, `DEBT`, `OTHER`

### 4.6. Получить все обязательства — `GET /api/v1/networth/liabilities`

```bash
curl http://localhost:8084/api/v1/networth/liabilities \
  -H "X-User-Id: 1"
```

**Ожидаемый ответ (200 OK):**
```json
[
  {
    "id": 1,
    "name": "Ипотека",
    "category": "MORTGAGE",
    "value": 5000000.00,
    "currency": "RUB",
    "notes": "Банк: Сбер, ставка 11%, до 2035",
    "createdAt": "2026-03-14T10:40:00",
    "updatedAt": "2026-03-14T10:40:00"
  }
]
```

### 4.7. Обновить обязательство — `PUT /api/v1/networth/liabilities/{id}`

```bash
curl -X PUT http://localhost:8084/api/v1/networth/liabilities/1 \
  -H "Content-Type: application/json" \
  -H "X-User-Id: 1" \
  -d '{
    "name": "Ипотека (досрочное погашение)",
    "category": "MORTGAGE",
    "value": 4500000,
    "notes": "Погасили 500К досрочно"
  }'
```

**Ожидаемый ответ (200 OK):** обновлённое обязательство.

### 4.8. Удалить обязательство — `DELETE /api/v1/networth/liabilities/{id}`

```bash
curl -X DELETE http://localhost:8084/api/v1/networth/liabilities/1 \
  -H "X-User-Id: 1"
```

**Ожидаемый ответ:** `204 No Content`.

### 4.9. Получить сводку Net Worth — `GET /api/v1/networth/summary`

```bash
curl http://localhost:8084/api/v1/networth/summary \
  -H "X-User-Id: 1"
```

**Ожидаемый ответ (200 OK):**
```json
{
  "totalAssets": 15500000.00,
  "portfolioValue": 2000000.00,
  "totalAssetsWithPortfolio": 17500000.00,
  "totalLiabilities": 5000000.00,
  "netWorth": 12500000.00,
  "numberOfAssets": 2,
  "numberOfLiabilities": 1
}
```

**Что происходит при вызове:**
1. Из БД достаются все активы пользователя → суммируются
2. REST-запрос к `portfolio-service` → получаем стоимость портфеля
3. Из БД достаются все обязательства → суммируются
4. Формула: `Net Worth = (активы + портфель) - обязательства`
5. Результат НЕ сохраняется — это «текущий» расчёт на лету

**Если portfolio-service выключен:**
```json
{
  "totalAssets": 15500000.00,
  "portfolioValue": 0.00,
  "totalAssetsWithPortfolio": 15500000.00,
  "totalLiabilities": 5000000.00,
  "netWorth": 10500000.00,
  "numberOfAssets": 2,
  "numberOfLiabilities": 1
}
```

`portfolioValue = 0` — graceful degradation.

### 4.10. Создать снэпшот — `POST /api/v1/networth/snapshots`

```bash
curl -X POST http://localhost:8084/api/v1/networth/snapshots \
  -H "X-User-Id: 1"
```

**Ожидаемый ответ (201 Created):**
```json
{
  "id": 1,
  "snapshotDate": "2026-03-14",
  "totalAssets": 17500000.00,
  "totalLiabilities": 5000000.00,
  "netWorth": 12500000.00,
  "portfolioValue": 2000000.00,
  "createdAt": "2026-03-14T10:45:00"
}
```

**Что происходит при вызове:**
1. Вызывается `calculateNetWorth()` (полный расчёт, включая REST)
2. Результат сохраняется в таблицу `networth_snapshots` с текущей датой
3. Возвращается сохранённый снэпшот

**Тело запроса НЕ нужно** — снэпшот создаётся на основе текущих данных.

### 4.11. Получить историю — `GET /api/v1/networth/history`

```bash
curl http://localhost:8084/api/v1/networth/history \
  -H "X-User-Id: 1"
```

**Ожидаемый ответ (200 OK):**
```json
[
  {
    "id": 1,
    "snapshotDate": "2026-01-01",
    "totalAssets": 10000000.00,
    "totalLiabilities": 5500000.00,
    "netWorth": 4500000.00,
    "portfolioValue": 1000000.00,
    "createdAt": "2026-01-01T12:00:00"
  },
  {
    "id": 2,
    "snapshotDate": "2026-02-01",
    "totalAssets": 12000000.00,
    "totalLiabilities": 5250000.00,
    "netWorth": 6750000.00,
    "portfolioValue": 1500000.00,
    "createdAt": "2026-02-01T12:00:00"
  },
  {
    "id": 3,
    "snapshotDate": "2026-03-14",
    "totalAssets": 17500000.00,
    "totalLiabilities": 5000000.00,
    "netWorth": 12500000.00,
    "portfolioValue": 2000000.00,
    "createdAt": "2026-03-14T10:45:00"
  }
]
```

**Сортировка:** от старых к новым (ASC) — для графика динамики.

**Пустая история:** вернёт `[]` (200 OK).

---

## 5. Бизнес-логика и формулы

### Формула расчёта Net Worth

```
Net Worth = (Ручные активы + Стоимость портфеля) − Обязательства

Где:
  Ручные активы = SUM(asset.value) для всех активов пользователя
  Стоимость портфеля = portfolio-service.GET(/summary).totalValue
  Обязательства = SUM(liability.value) для всех обязательств пользователя
```

### Пример расчёта (пошагово)

**Исходные данные пользователя `userId=1`:**

| Тип | Название | Категория | Сумма |
|-----|----------|-----------|-------|
| Актив | Вклад в Сбере | DEPOSIT | 500 000 ₽ |
| Актив | Квартира на Тверской | REAL_ESTATE | 15 000 000 ₽ |
| Актив (портфель) | 50 акций SBER × 280₽ | — | 14 000 ₽ |
| Актив (портфель) | 100 акций LKOH × 7200₽ | — | 720 000 ₽ |
| Актив (портфель) | Остальные позиции | — | 1 266 000 ₽ |
| Обязательство | Ипотека | MORTGAGE | 5 000 000 ₽ |

**Шаг 1. Ручные активы из `assets` таблицы:**
```
totalAssets = 500 000 + 15 000 000 = 15 500 000 ₽
```

**Шаг 2. Стоимость портфеля из `portfolio-service`:**
```
GET http://portfolio-service:8082/api/v1/portfolio/summary
X-User-Id: 1

Ответ: {"totalValue": 2000000.00, ...}
→ portfolioValue = 2 000 000 ₽
```

**Шаг 3. Обязательства из `liabilities` таблицы:**
```
totalLiabilities = 5 000 000 ₽
```

**Шаг 4. Итоговый расчёт:**
```
totalAssetsWithPortfolio = 15 500 000 + 2 000 000 = 17 500 000 ₽
netWorth = 17 500 000 - 5 000 000 = 12 500 000 ₽
```

**Результат:**
```json
{
  "totalAssets": 15500000.00,
  "portfolioValue": 2000000.00,
  "totalAssetsWithPortfolio": 17500000.00,
  "totalLiabilities": 5000000.00,
  "netWorth": 12500000.00,
  "numberOfAssets": 2,
  "numberOfLiabilities": 1
}
```

### Граничные случаи

| Сценарий | totalAssets | portfolioValue | totalLiabilities | netWorth |
|----------|-----------|----------------|------------------|----------|
| Обычный | 15.5M | 2M | 5M | **12.5M** |
| Portfolio-service недоступен | 15.5M | **0** | 5M | **10.5M** |
| Нет активов, нет обязательств | 0 | 0 | 0 | **0** |
| Только обязательства | 0 | 0 | 300K | **-300K** |
| Portfolio вернул null totalValue | 15.5M | **0** | 5M | **10.5M** |

**Отрицательный Net Worth допустим** — это означает, что долги превышают активы.

---

## 6. Межсервисное взаимодействие

### Диаграмма взаимодействия

```
Клиент (curl / фронтенд)
    │
    │ HTTP (через API Gateway)
    │ X-User-Id: 1 (добавляет Gateway)
    ▼
┌──────────────────────────────┐
│  Net Worth Service (:8084)   │
│                              │
│  NetWorthCalculationService  │
│       │                      │
│       │ RestClient.get()     │
│       │ .uri("/api/v1/       │
│       │   portfolio/summary")│
│       │ .header("X-User-Id", │
│       │   userId)            │
│       ▼                      │
│   HTTP GET ──────────────────┼──→ Portfolio Service (:8082)
│                              │         │
│   PortfolioSummaryResponse   │ ←───────┘
│   { totalValue: 2000000 }    │      JSON
│                              │
│   + assets (из своей БД)     │──→ networth-db (:5444)
│   + liabilities (из своей БД)│──→ networth-db (:5444)
│                              │
│   = Net Worth                │
└──────────────────────────────┘
```

### Как Net Worth Service вызывает Portfolio Service

**1. Конфигурация RestClient (бин):**

```java
// RestClientConfig.java — создаёт бин один раз при старте приложения
@Bean
public RestClient portfolioRestClient(
        @Value("${services.portfolio.url}") String portfolioBaseUrl) {
    return RestClient.builder()
            .baseUrl(portfolioBaseUrl)  // Запоминает base URL
            .build();
}
```

**2. Использование RestClient (при каждом запросе):**

```java
// NetWorthCalculationService.java — вызывается каждый раз при GET /summary или POST /snapshots
PortfolioSummaryResponse summary = portfolioRestClient.get()     // HTTP GET
        .uri("/api/v1/portfolio/summary")   // URL = baseUrl + "/api/v1/portfolio/summary"
        .header("X-User-Id", userId.toString())  // Проброс userId
        .retrieve()                              // Выполнить запрос
        .body(PortfolioSummaryResponse.class);   // Десериализовать JSON → Java-объект
```

**3. Что делает Portfolio Service при этом вызове:**

```java
// PortfolioController.java (portfolio-service) — получает X-User-Id и считает totalValue
@GetMapping("/summary")
public ResponseEntity<PortfolioSummaryResponse> getSummary(
        @RequestHeader("X-User-Id") Long userId) {
    return ResponseEntity.ok(portfolioQueryService.getSummary(userId));
}
```

Portfolio Service суммирует `quantity × currentPrice` для всех позиций пользователя и возвращает `totalValue`.

### Обработка ошибок при межсервисном вызове

```java
BigDecimal fetchPortfolioValue(Long userId) {
    try {
        // ... REST-вызов ...
    } catch (Exception e) {
        // Логируем предупреждение (не ошибку — это ожидаемая ситуация)
        log.warn("Не удалось получить стоимость портфеля для userId={}: {}",
                userId, e.getMessage());
        // Пример лога: WARN — Не удалось получить стоимость портфеля для userId=1:
        //               Connection refused: /localhost:8082
    }
    return BigDecimal.ZERO;  // Graceful degradation
}
```

**Возможные исключения и что с ними происходит:**

| Исключение | Причина | Обработка |
|-----------|---------|-----------|
| `java.net.ConnectException` | portfolio-service выключен | `catch(Exception)` → `portfolioValue = 0` |
| `java.net.SocketTimeoutException` | portfolio-service завис (нет таймаута по умолчанию!) | `catch(Exception)` → `portfolioValue = 0` |
| `HttpClientErrorException.NotFound` | Эндпоинт не существует (404) | `catch(Exception)` → `portfolioValue = 0` |
| `HttpServerErrorException` | portfolio-service вернул 500 | `catch(Exception)` → `portfolioValue = 0` |
| `RestClientException` | Ошибка сериализации/десериализации | `catch(Exception)` → `portfolioValue = 0` |

### Проброс X-User-Id через всю цепочку

```
Клиент → JWT токен → API Gateway → [проверяет JWT, извлекает userId]
                                       │
                                       │ X-User-Id: 1
                                       ▼
                                  Net Worth Service → [использует для запроса к БД]
                                       │
                                       │ X-User-Id: 1 (пробрасывает)
                                       ▼
                                  Portfolio Service → [использует для запроса к БД]
```

**Важно:** `X-User-Id` — единственная «ниточка», связывающая данные пользователя между сервисами. Без этого заголовка ни один сервис не знает, чьи данные запрашиваются.

---

## 7. Модель данных (БД)

### Таблица `assets`

```sql
CREATE TABLE assets (
    id          BIGINT       PRIMARY KEY AUTO_INCREMENT,
    user_id     BIGINT       NOT NULL,
    name        VARCHAR(255) NOT NULL,
    category    VARCHAR(20)  NOT NULL,   -- 'DEPOSIT', 'REAL_ESTATE', 'VEHICLE', 'CASH', 'OTHER'
    value       DECIMAL(18,2) NOT NULL,  -- Стоимость
    currency    VARCHAR(3)   NOT NULL DEFAULT 'RUB',
    notes       VARCHAR(500),             -- Заметки (nullable)
    created_at  TIMESTAMP    DEFAULT CURRENT_TIMESTAMP,
    updated_at  TIMESTAMP    DEFAULT CURRENT_TIMESTAMP
);

-- Индекс: быстрый поиск активов пользователя
CREATE INDEX idx_assets_user_id ON assets(user_id);
```

### Таблица `liabilities`

```sql
CREATE TABLE liabilities (
    id          BIGINT       PRIMARY KEY AUTO_INCREMENT,
    user_id     BIGINT       NOT NULL,
    name        VARCHAR(255) NOT NULL,
    category    VARCHAR(20)  NOT NULL,   -- 'MORTGAGE', 'LOAN', 'DEBT', 'OTHER'
    value       DECIMAL(18,2) NOT NULL,
    currency    VARCHAR(3)   NOT NULL DEFAULT 'RUB',
    notes       VARCHAR(500),
    created_at  TIMESTAMP    DEFAULT CURRENT_TIMESTAMP,
    updated_at  TIMESTAMP    DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_liabilities_user_id ON liabilities(user_id);
```

### Таблица `networth_snapshots`

```sql
CREATE TABLE networth_snapshots (
    id               BIGINT       PRIMARY KEY AUTO_INCREMENT,
    user_id          BIGINT       NOT NULL,
    snapshot_date    DATE         NOT NULL,  -- DATE, не TIMESTAMP
    total_assets     DECIMAL(18,2) NOT NULL,
    total_liabilities DECIMAL(18,2) NOT NULL,
    net_worth        DECIMAL(18,2) NOT NULL,
    portfolio_value  DECIMAL(18,2),          -- Nullable (портфель мог быть недоступен)
    created_at       TIMESTAMP    DEFAULT CURRENT_TIMESTAMP
);

-- Индекс 1: поиск снэпшотов пользователя
CREATE INDEX idx_networth_snapshots_user_id ON networth_snapshots(user_id);

-- Индекс 2: составной индекс для поиска по дате
CREATE INDEX idx_networth_snapshots_user_date ON networth_snapshots(user_id, snapshot_date);
```

### Liquibase-миграции

**Master changelog** (`db.changelog-master.yaml`):
```yaml
databaseChangeLog:
  - include:
      file: db/changelog/001-create-assets-table.yaml
  - include:
      file: db/changelog/002-create-liabilities-table.yaml
  - include:
      file: db/changelog/003-create-networth-snapshots-table.yaml
```

Порядок подключения файлов важен — они выполняются последовательно. Если бы `networth_snapshots` ссылалась на `assets` через FK — нужно было бы создавать `assets` первой.

**Формат миграции (пример для assets):**
```yaml
databaseChangeLog:
  - changeSet:
      id: 001-create-assets-table    # Уникальный ID (проверяется в DATABASECHANGELOG)
      author: finance-app             # Кто создал
      changes:
        - createTable:
            tableName: assets
            columns:
              - column:
                  name: id
                  type: bigint
                  autoIncrement: true
                  constraints:
                    primaryKey: true
                    nullable: false
              - column:
                  name: user_id
                  type: bigint
                  constraints:
                    nullable: false
              # ... остальные колонки
        - createIndex:                 # Индекс создаётся В ТОМ ЖЕ changeSet
            indexName: idx_assets_user_id
            tableName: assets
            columns:
              - column:
                  name: user_id
```

**Как Liquibase отслеживает миграции:** При старте приложения Liquibase проверяет таблицу `DATABASECHANGELOG`. Если `changeSet` с `id=001-create-assets-table` уже выполнен — он пропускается. Это гарантирует, что миграция применяется ровно один раз.

### ER-диаграмма

```
┌─────────────────────┐    ┌─────────────────────┐    ┌──────────────────────────┐
│       assets        │    │    liabilities       │    │   networth_snapshots     │
├─────────────────────┤    ├─────────────────────┤    ├──────────────────────────┤
│ id          BIGINT  │    │ id          BIGINT  │    │ id              BIGINT   │
│ user_id     BIGINT  │    │ user_id     BIGINT  │    │ user_id         BIGINT   │
│ name       VARCHAR  │    │ name       VARCHAR  │    │ snapshot_date   DATE     │
│ category   VARCHAR  │    │ category   VARCHAR  │    │ total_assets    DECIMAL  │
│ value      DECIMAL  │    │ value      DECIMAL  │    │ total_liabilities DECIMAL│
│ currency   VARCHAR  │    │ currency   VARCHAR  │    │ net_worth       DECIMAL  │
│ notes      VARCHAR  │    │ notes      VARCHAR  │    │ portfolio_value DECIMAL  │
│ created_at TIMESTAMP│    │ created_at TIMESTAMP│    │ created_at      TIMESTAMP│
│ updated_at TIMESTAMP│    │ updated_at TIMESTAMP│    └──────────────────────────┘
└─────────────────────┘    └─────────────────────┘

Связи: Все 3 таблицы связаны через user_id (логическая связь, без FK)
       networth_snapshots = «фотография» данных из assets + liabilities + portfolio на дату
```

**Почему нет FK между таблицами?**
1. `user_id` ссылается на `users` таблицу в другой базе данных (`auth_db`) — FK невозможен
2. `networth_snapshots` — это копия данных на момент создания, не ссылка на активы/обязательства. Даже если актив удалят — снэпшот останется с теми значениями, что были

---

## 8. Тесты

### Обзор тестового покрытия

| Тестовый класс | Тестируемый сервис | Кол-во тестов | Что проверяется |
|----------------|-------------------|---------------|-----------------|
| `AssetServiceTest` | `AssetService` | 6 | CRUD: get, create, update, update-404, delete, delete-404 |
| `LiabilityServiceTest` | `LiabilityService` | 4 | get, create, update-404, delete |
| `NetWorthCalculationServiceTest` | `NetWorthCalculationService` | 4 | Полный расчёт, пустые данные + portfolio down, отрицательный NW, portfolio null value |
| `SnapshotServiceTest` | `SnapshotService` | 3 | Создание снэпшота (ArgumentCaptor), получение истории, пустая история |
| **Итого** | | **17** | |

### Структура тестов (общий паттерн)

Все тесты используют единообразную структуру:

```java
@ExtendWith(MockitoExtension.class)        // Подключает Mockito без поднятия Spring
class SomeServiceTest {

    @Mock                                    // Создаёт mock-объект
    private SomeRepository someRepository;

    @InjectMocks                             // Создаёт реальный объект с подстановкой моков
    private SomeService someService;

    @Test
    @DisplayName("описание на русском")      // Читаемое имя в отчёте тестов
    void methodName_scenario_expectedResult() {
        // Arrange — подготовка данных и моков
        when(someRepository.findById(1L)).thenReturn(Optional.of(entity));

        // Act — вызов тестируемого метода
        SomeResponse result = someService.getById(1L);

        // Assert — проверка результата
        assertThat(result.getName()).isEqualTo("expected");
        verify(someRepository).findById(1L);  // Проверка, что mock был вызван
    }
}
```

**`@ExtendWith(MockitoExtension.class)`** — альтернатива `@SpringBootTest`. НЕ поднимает Spring-контекст, НЕ создаёт бины, НЕ подключается к БД. Работает в ~10 раз быстрее. Подходит для unit-тестов, где нужно протестировать логику Service, замокав его зависимости.

### Детальный разбор: `AssetServiceTest` (6 тестов)

```java
@ExtendWith(MockitoExtension.class)
class AssetServiceTest {

    @Mock private AssetRepository assetRepository;
    @Mock private AssetMapper assetMapper;
    @InjectMocks private AssetService assetService;
```

**Тест 1: `getAssets_returnsUserAssets`**
```java
@Test
@DisplayName("getAssets — возвращает список активов пользователя")
void getAssets_returnsUserAssets() {
    Long userId = 1L;
    Asset asset = createAsset(1L, userId, "Вклад в Сбере", AssetCategory.DEPOSIT, "500000");
    AssetResponse response = createAssetResponse(1L, "Вклад в Сбере", AssetCategory.DEPOSIT, "500000");

    when(assetRepository.findByUserId(userId)).thenReturn(List.of(asset));
    when(assetMapper.toResponse(asset)).thenReturn(response);

    List<AssetResponse> result = assetService.getAssets(userId);

    assertThat(result).hasSize(1);
    assertThat(result.get(0).getName()).isEqualTo("Вклад в Сбере");
    assertThat(result.get(0).getValue()).isEqualByComparingTo("500000");
}
```

**Что проверяем:** Что `getAssets()` вызывает `findByUserId`, маппит через `toResponse`, и возвращает правильный список.

**Тест 2: `createAsset_savesAndReturnsResponse`**
```java
@Test
void createAsset_savesAndReturnsResponse() {
    // Arrange
    when(assetMapper.toEntity(request, userId)).thenReturn(asset);
    when(assetRepository.save(asset)).thenReturn(asset);
    when(assetMapper.toResponse(asset)).thenReturn(expectedResponse);

    // Act
    AssetResponse result = assetService.createAsset(userId, request);

    // Assert
    assertThat(result.getName()).isEqualTo("Квартира");
    verify(assetRepository).save(asset);  // Проверяем, что save() был вызван
}
```

**Тест 3: `updateAsset_updatesExistingAsset`**
```java
@Test
void updateAsset_updatesExistingAsset() {
    when(assetRepository.findByUserIdAndId(userId, assetId)).thenReturn(Optional.of(existingAsset));
    when(assetRepository.save(existingAsset)).thenReturn(existingAsset);
    when(assetMapper.toResponse(existingAsset)).thenReturn(expectedResponse);

    AssetResponse result = assetService.updateAsset(userId, assetId, request);

    assertThat(result.getName()).isEqualTo("Вклад обновлённый");
    verify(assetMapper).updateEntity(existingAsset, request);  // Проверяем мутацию
    verify(assetRepository).save(existingAsset);
}
```

**`verify(assetMapper).updateEntity(...)`** — важная проверка. Без неё тест не заметит, если `updateEntity()` не был вызван (и актив не обновился).

**Тест 4: `updateAsset_notFound_throwsException`**
```java
@Test
void updateAsset_notFound_throwsException() {
    when(assetRepository.findByUserIdAndId(userId, assetId)).thenReturn(Optional.empty());

    assertThatThrownBy(() -> assetService.updateAsset(userId, assetId, request))
            .isInstanceOf(AssetNotFoundException.class);

    verify(assetRepository, never()).save(any());  // save() НЕ должен вызываться
}
```

**`verify(assetRepository, never()).save(any())`** — проверка «отрицательного» поведения. Если актив не найден — сохранение не должно произойти.

**Тесты 5-6: аналогичны для `deleteAsset`** — проверяют вызов `delete()` и бросание `AssetNotFoundException`.

### Детальный разбор: `NetWorthCalculationServiceTest` (4 теста)

**Тест 1: Полный расчёт**
```java
@Test
@DisplayName("calculateNetWorth — активы + портфель - обязательства")
void calculateNetWorth_fullCalculation() {
    // Ручные активы: 500K + 15M = 15.5M
    List<Asset> assets = List.of(
            createAsset("Вклад", AssetCategory.DEPOSIT, "500000"),
            createAsset("Квартира", AssetCategory.REAL_ESTATE, "15000000")
    );
    when(assetRepository.findByUserId(userId)).thenReturn(assets);

    // Обязательства: ипотека 5M
    List<Liability> liabilities = List.of(
            createLiability("Ипотека", LiabilityCategory.MORTGAGE, "5000000")
    );
    when(liabilityRepository.findByUserId(userId)).thenReturn(liabilities);

    // Портфель: 2M (мокаем RestClient)
    mockPortfolioRestClient(new BigDecimal("2000000"));

    NetWorthSummaryResponse result = calculationService.calculateNetWorth(userId);

    assertThat(result.getTotalAssets()).isEqualByComparingTo("15500000");
    assertThat(result.getPortfolioValue()).isEqualByComparingTo("2000000");
    assertThat(result.getTotalAssetsWithPortfolio()).isEqualByComparingTo("17500000");
    assertThat(result.getTotalLiabilities()).isEqualByComparingTo("5000000");
    assertThat(result.getNetWorth()).isEqualByComparingTo("12500000");
    assertThat(result.getNumberOfAssets()).isEqualTo(2);
    assertThat(result.getNumberOfLiabilities()).isEqualTo(1);
}
```

**`isEqualByComparingTo("12500000")`** — сравнивает BigDecimal по значению, а не по объекту. `new BigDecimal("12500000")` и `new BigDecimal("12500000.00")` — это разные объекты, но `isEqualByComparingTo` считает их равными.

**Тест 2: Пустые данные + portfolio недоступен**
```java
@Test
void calculateNetWorth_emptyData_portfolioUnavailable() {
    when(assetRepository.findByUserId(userId)).thenReturn(Collections.emptyList());
    when(liabilityRepository.findByUserId(userId)).thenReturn(Collections.emptyList());
    mockPortfolioRestClientFailure();  // ← Портфель бросает RuntimeException

    NetWorthSummaryResponse result = calculationService.calculateNetWorth(userId);

    assertThat(result.getTotalAssets()).isEqualByComparingTo("0");
    assertThat(result.getPortfolioValue()).isEqualByComparingTo("0");   // Graceful degradation
    assertThat(result.getNetWorth()).isEqualByComparingTo("0");
    assertThat(result.getNumberOfAssets()).isEqualTo(0);
}
```

**Тест 3: Отрицательный Net Worth**
```java
@Test
void calculateNetWorth_onlyLiabilities_negativeNetWorth() {
    when(assetRepository.findByUserId(userId)).thenReturn(Collections.emptyList());
    when(liabilityRepository.findByUserId(userId)).thenReturn(List.of(
            createLiability("Кредит", LiabilityCategory.LOAN, "300000")
    ));
    mockPortfolioRestClientFailure();

    NetWorthSummaryResponse result = calculationService.calculateNetWorth(userId);

    assertThat(result.getNetWorth()).isEqualByComparingTo("-300000");  // Отрицательный!
}
```

**Тест 4: Portfolio вернул null totalValue**
```java
@Test
void calculateNetWorth_portfolioNullValue_treatsAsZero() {
    when(assetRepository.findByUserId(userId)).thenReturn(List.of(
            createAsset("Наличные", AssetCategory.CASH, "100000")
    ));
    when(liabilityRepository.findByUserId(userId)).thenReturn(Collections.emptyList());
    mockPortfolioRestClient(null);  // ← totalValue = null (нет позиций с ценами)

    NetWorthSummaryResponse result = calculationService.calculateNetWorth(userId);

    assertThat(result.getPortfolioValue()).isEqualByComparingTo("0");   // null → 0
    assertThat(result.getNetWorth()).isEqualByComparingTo("100000");
}
```

**Этот тест покрывает сценарий:** Portfolio Service работает, но у пользователя нет позиций → `totalValue = null`.

### Helper-методы для мокирования RestClient

```java
// Успешный REST-вызов — мокаем всю цепочку fluent API
@SuppressWarnings("unchecked")
private void mockPortfolioRestClient(BigDecimal totalValue) {
    PortfolioSummaryResponse summary = PortfolioSummaryResponse.builder()
            .totalValue(totalValue).build();

    // Каждое звено цепочки — отдельный mock
    RestClient.RequestHeadersUriSpec requestHeadersUriSpec = mock(RestClient.RequestHeadersUriSpec.class);
    RestClient.RequestHeadersSpec requestHeadersSpec = mock(RestClient.RequestHeadersSpec.class);
    RestClient.ResponseSpec responseSpec = mock(RestClient.ResponseSpec.class);

    // Связываем: get() → uri() → header() → retrieve() → body()
    when(portfolioRestClient.get()).thenReturn(requestHeadersUriSpec);
    when(requestHeadersUriSpec.uri(anyString())).thenReturn(requestHeadersSpec);
    when(requestHeadersSpec.header(anyString(), anyString())).thenReturn(requestHeadersSpec);
    when(requestHeadersSpec.retrieve()).thenReturn(responseSpec);
    when(responseSpec.body(PortfolioSummaryResponse.class)).thenReturn(summary);
}

// Ошибка REST-вызова — uri() бросает исключение
@SuppressWarnings("unchecked")
private void mockPortfolioRestClientFailure() {
    RestClient.RequestHeadersUriSpec requestHeadersUriSpec = mock(RestClient.RequestHeadersUriSpec.class);

    when(portfolioRestClient.get()).thenReturn(requestHeadersUriSpec);
    when(requestHeadersUriSpec.uri(anyString()))
            .thenThrow(new RuntimeException("Connection refused"));
    // Дальше не мокаем — цепочка прервётся на uri()
}
```

**Почему `mockPortfolioRestClientFailure()` бросает исключение на `uri()`, а не на `get()`?** Чтобы исключение произошло внутри `try-catch` блока метода `fetchPortfolioValue()`. Если бросить на `get()` — тоже сработает, но `uri()` ближе к реальному поведению (ошибка соединения происходит при установке URI).

### Детальный разбор: `SnapshotServiceTest` (3 теста)

**Тест 1: Создание снэпшота с ArgumentCaptor**

```java
@Test
@DisplayName("createSnapshot — создаёт снэпшот на основе текущего расчёта")
void createSnapshot_calculatesAndSaves() {
    Long userId = 1L;

    // Мокаем расчёт Net Worth
    NetWorthSummaryResponse summary = NetWorthSummaryResponse.builder()
            .totalAssets(new BigDecimal("15500000"))
            .portfolioValue(new BigDecimal("2000000"))
            .totalAssetsWithPortfolio(new BigDecimal("17500000"))
            .totalLiabilities(new BigDecimal("5000000"))
            .netWorth(new BigDecimal("12500000"))
            .numberOfAssets(2)
            .numberOfLiabilities(1)
            .build();
    when(calculationService.calculateNetWorth(userId)).thenReturn(summary);

    // Мокаем сохранение в репозиторий
    NetWorthSnapshot savedSnapshot = NetWorthSnapshot.builder()
            .id(1L).userId(userId).snapshotDate(LocalDate.now())
            .totalAssets(new BigDecimal("17500000"))
            .totalLiabilities(new BigDecimal("5000000"))
            .netWorth(new BigDecimal("12500000"))
            .portfolioValue(new BigDecimal("2000000"))
            .createdAt(LocalDateTime.now())
            .build();
    when(snapshotRepository.save(any(NetWorthSnapshot.class))).thenReturn(savedSnapshot);

    // Act
    NetWorthSnapshotResponse result = snapshotService.createSnapshot(userId);

    // Assert: проверяем ответ
    assertThat(result.getNetWorth()).isEqualByComparingTo("12500000");
    assertThat(result.getTotalAssets()).isEqualByComparingTo("17500000");
    assertThat(result.getPortfolioValue()).isEqualByComparingTo("2000000");

    // Assert: проверяем, ЧТО ИМЕННО было сохранено (ArgumentCaptor)
    ArgumentCaptor<NetWorthSnapshot> captor = ArgumentCaptor.forClass(NetWorthSnapshot.class);
    verify(snapshotRepository).save(captor.capture());  // Перехватываем аргумент save()
    NetWorthSnapshot captured = captor.getValue();
    assertThat(captured.getUserId()).isEqualTo(userId);
    assertThat(captured.getSnapshotDate()).isEqualTo(LocalDate.now());
    assertThat(captured.getTotalAssets()).isEqualByComparingTo("17500000");
}
```

**`ArgumentCaptor`** — мощный инструмент Mockito. Позволяет перехватить аргумент, переданный в mock-метод, и проверить его содержимое. Это важнее, чем проверка `result` — ведь `result` зависит от мока `save()`, а `captor` показывает, что Service **действительно** создал правильный снэпшот.

**Аналогия из QA:** Как проверка тела HTTP-запроса к стороннему API. Мы не только проверяем ответ пользователю, но и то, ЧТО отправили в зависимый сервис (или в БД).

---

## 9. Конфигурация

### application.yml — полный разбор

```yaml
# === Общие настройки (для всех профилей) ===
server:
  port: 8084                    # Порт Net Worth Service

spring:
  application:
    name: networth-service       # Имя приложения (для Eureka, логирования)
  jpa:
    hibernate:
      ddl-auto: validate         # Hibernate ТОЛЬКО проверяет схему, НЕ создаёт таблицы
                                  # Таблицы создаёт Liquibase
    show-sql: false              # Не показывать SQL по умолчанию
    open-in-view: false          # Отключить Open Session in View (анти-паттерн)
  liquibase:
    change-log: classpath:db/changelog/db.changelog-master.yaml
  kafka:
    bootstrap-servers: ${KAFKA_BOOTSTRAP_SERVERS:localhost:9092}
    consumer:
      group-id: networth-service
      auto-offset-reset: earliest  # При первом подключении — читать с начала

# URL portfolio-service (для REST-вызовов)
services:
  portfolio:
    url: ${PORTFOLIO_SERVICE_URL:http://localhost:8082}

# Actuator: health, info, prometheus
management:
  endpoints:
    web:
      exposure:
        include: health,info,prometheus
  endpoint:
    health:
      show-details: always       # Показывать детали health-чеков (DB, Kafka)
```

**`ddl-auto: validate`** — критически важная настройка. Значения:
- `create` — Hibernate удаляет и создаёт таблицы (удалит данные!)
- `update` — Hibernate модифицирует существующие таблицы (опасно в проде)
- `validate` — Hibernate ТОЛЬКО проверяет, что Entity совпадает со схемой. Если не совпадает — приложение не стартует
- `none` — Hibernate ничего не делает

В нашем проекте таблицы создаёт Liquibase, а Hibernate проверяет. Это разделение ответственности.

**`open-in-view: false`** — отключает Spring OpenSessionInView interceptor. По умолчанию Spring держит Hibernate-сессию открытой на протяжении всего HTTP-запроса (включая рендеринг View). Это может привести к неожиданным lazy-loading запросам к БД в Controller-слое. Рекомендуется отключать.

### Профиль: local

```yaml
---
spring:
  config:
    activate:
      on-profile: local
  datasource:
    url: jdbc:postgresql://localhost:5444/networth_db   # Порт 5444 на хосте
    username: ${DB_USERNAME:postgres}
    password: ${DB_PASSWORD:postgres}
  jpa:
    show-sql: true              # В dev-режиме показываем SQL в консоли
```

**Порт 5444:** В `docker-compose.yml` настроен маппинг `5444:5432` для `networth-db`. Порт 5432 — стандартный PostgreSQL, но каждый сервис имеет свою БД на своём порту (auth=5441, portfolio=5442, planner=5443, networth=5444).

### Профиль: docker

```yaml
---
spring:
  config:
    activate:
      on-profile: docker
  datasource:
    url: jdbc:postgresql://networth-db:5432/networth_db  # По имени Docker-контейнера
    username: ${POSTGRES_USER:postgres}
    password: ${POSTGRES_PASSWORD:postgres}

services:
  portfolio:
    url: http://portfolio-service:8082  # По имени Docker-сервиса
```

**Внутри Docker-сети** контейнеры общаются по имени сервиса (`networth-db`, `portfolio-service`), а не по `localhost`. Порт — внутренний (5432, не 5444).

### Профиль: test

```yaml
---
spring:
  config:
    activate:
      on-profile: test
  datasource:
    url: jdbc:h2:mem:networth_test_db;DB_CLOSE_DELAY=-1   # H2 in-memory
    driver-class-name: org.h2.Driver
    username: sa
    password:
  jpa:
    hibernate:
      ddl-auto: none             # Liquibase создаёт схему, Hibernate не трогает
    database-platform: org.hibernate.dialect.H2Dialect
  liquibase:
    change-log: classpath:db/changelog/db.changelog-master.yaml
  autoconfigure:
    exclude: org.springframework.boot.autoconfigure.kafka.KafkaAutoConfiguration
                                  # ↑ Исключаем Kafka (не нужна в unit-тестах)

services:
  portfolio:
    url: http://localhost:9999   # Фиктивный URL (в тестах RestClient мокается)
```

**`DB_CLOSE_DELAY=-1`** — без этого H2 удаляет БД, как только закрывается последнее соединение. `-1` означает «держать БД до завершения JVM». Нужно, чтобы Liquibase-миграции, применённые при инициализации, оставались доступными для тестов.

**Исключение Kafka:** `KafkaAutoConfiguration` при старте пытается подключиться к Kafka-брокеру. В тестах брокера нет → тест упадёт при инициализации. Исключение отключает автоконфигурацию.

### build.gradle.kts — зависимости

```kotlin
dependencies {
    // Web (Spring MVC, Tomcat, RestClient)
    implementation("org.springframework.boot:spring-boot-starter-web")

    // JPA (Hibernate, Spring Data JPA)
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")

    // Валидация (@Valid, @NotNull, @Size)
    implementation("org.springframework.boot:spring-boot-starter-validation")

    // Kafka (зарезервировано для будущего, пока не используется)
    implementation("org.springframework.kafka:spring-kafka")

    // Liquibase (миграции БД)
    implementation("org.liquibase:liquibase-core")

    // PostgreSQL драйвер (только в runtime — для компиляции не нужен)
    runtimeOnly("org.postgresql:postgresql")

    // Prometheus метрики (для мониторинга)
    runtimeOnly("io.micrometer:micrometer-registry-prometheus")

    // H2 (только для тестов — in-memory БД)
    testRuntimeOnly("com.h2database:h2")
}
```

**`runtimeOnly` vs `implementation`:**
- `implementation` — нужен при компиляции (import-ы в коде)
- `runtimeOnly` — нужен только при запуске (драйвер загружается через SPI, а не через import)
- `testRuntimeOnly` — нужен только при запуске тестов

### Dockerfile — мультиступенчатая сборка

```dockerfile
# Этап 1: Сборка (build stage)
FROM eclipse-temurin:21-jdk-alpine AS build
WORKDIR /app
COPY ../../gradlew .
COPY ../../gradle gradle
COPY ../../build.gradle.kts .
COPY ../../settings.gradle.kts .
COPY services/networth-service services/networth-service
RUN chmod +x gradlew && ./gradlew :services:networth-service:bootJar --no-daemon

# Этап 2: Запуск (runtime stage)
FROM eclipse-temurin:21-jre-alpine   # JRE (без компилятора) — образ ~80 MB вместо ~400 MB
WORKDIR /app
COPY --from=build /app/services/networth-service/build/libs/*.jar app.jar
EXPOSE 8084
ENTRYPOINT ["java", "-jar", "app.jar"]
```

**Мультиступенчатая сборка:** В финальный образ попадает ТОЛЬКО `app.jar` (из этапа `build`). Исходники, Gradle, JDK — не попадают. Это уменьшает размер образа с ~400 MB до ~80 MB.

**`eclipse-temurin:21-jre-alpine`** — минимальный образ с Java 21 Runtime (без JDK). Alpine Linux — легковесный дистрибутив (~5 MB).

---

## Связь с другими шагами

| Шаг | Связь |
|-----|-------|
| 001 (структура) | Stub-файлы, пустые пакеты, `settings.gradle.kts` |
| 002 (Docker Compose) | `networth-db` (PostgreSQL, порт 5444) |
| 004 (API Gateway) | Маршрут `/api/v1/networth/**` → `networth-service:8084` |
| 006 (Portfolio Service) | REST-вызов `GET /api/v1/portfolio/summary` для `totalValue` |
| Следующий шаг | Kafka-интеграция, фронтенд (Vue.js Dashboard), или автоматические снэпшоты по cron |
