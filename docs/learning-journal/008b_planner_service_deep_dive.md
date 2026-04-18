# 008b. Planner Service — подробный разбор планировщика капитала (Deep Dive)

**Дата:** 2026-03-14
**Шаг плана:** Step 4.1 — Planner Service (из implementation_plan.md)
**Связанный файл:** `008_planner_service.md` — краткая версия (обзор)

> Этот документ — расширенный deep dive исключительно по Planner Service.
> Если ты опытный QA-инженер и хочешь понять, как устроен планировщик капитала изнутри,
> проверить математику, написать тесты или просто разобраться в каждой строке кода — этот документ для тебя.

---

## Содержание

1. [Пошаговая хронология реализации](#1-пошаговая-хронология-реализации-planner-service)
2. [Проблемы и их решения](#2-проблемы-и-их-решения)
3. [Структура кода](#3-структура-кода-planner-service)
4. [Как пользоваться сервисом](#4-как-пользоваться-сервисом--полная-инструкция)
5. [Бизнес-логика и формулы](#5-бизнес-логика-и-формулы-с-пояснениями)
6. [Модель данных](#6-модель-данных)
7. [Тесты](#7-тесты)
8. [Конфигурация](#8-конфигурация)
9. [Взаимодействие с другими сервисами](#9-как-planner-service-взаимодействует-с-другими-сервисами)

---

## 1. Пошаговая хронология реализации Planner Service

### Шаг 1: Создание структуры пакетов и entry point

**Что:** Создание базового Spring Boot приложения `PlannerServiceApplication.java` и пакетной структуры.

**Зачем:** Каждый микросервис — это самостоятельный Spring Boot проект. Структура пакетов следует convention проекта:
```
com.financeapp.planner/
├── config/        ← конфигурационные бины (пока пустой)
├── controller/    ← REST-контроллеры
├── dto/           ← Data Transfer Objects (входные/выходные данные API)
├── entity/        ← JPA-сущности (маппинг на таблицы БД)
├── exception/     ← кастомные исключения + обработчик
├── mapper/        ← конвертеры Entity ↔ DTO
├── repository/    ← интерфейсы Spring Data JPA
└── service/       ← бизнес-логика
```

**Результат:** Spring Boot стартует на порту 8083, без ошибок, пустой контекст.

---

### Шаг 2: Liquibase-миграция — создание таблицы planner_params

**Что:** Написан файл миграции `001-create-planner-params-table.yaml` и master-changelog.

**Зачем:** Liquibase — это "git для базы данных". Вместо того чтобы вручную выполнять `CREATE TABLE` через pgAdmin, описываем схему в YAML-файле. При старте приложения Liquibase сам проверяет, какие миграции уже применены (через свою таблицу `databasechangelog`), и применяет только новые.

**Команда сборки:**
```bash
./gradlew :services:planner-service:bootRun --args='--spring.profiles.active=local'
```

**Результат:** При первом старте Liquibase создаёт таблицу `planner_params` в базе `planner_db`. При повторном старте — ничего не делает (миграция уже применена).

---

### Шаг 3: Entity — JPA-сущность PlannerParams

**Что:** Создан класс `PlannerParams` с аннотациями JPA и Lombok.

**Зачем:** Entity — это Java-класс, который Hibernate "маппит" на строку в таблице БД. Каждое поле класса соответствует колонке. При вызове `repository.save(params)` Hibernate автоматически генерирует SQL `INSERT` или `UPDATE`.

**Ключевое решение:** `@Column(unique = true)` на `userId` — один набор параметров на пользователя.

---

### Шаг 4: DTOs — 6 классов для входных и выходных данных

**Что:** Созданы все DTO: `PlannerParamsRequest`, `PlannerParamsResponse`, `ProjectionRequest`, `ProjectionResponse`, `YearlyDataPoint`, `ErrorResponse`.

**Зачем:** Принцип "никогда не возвращай Entity из контроллера". DTO позволяет:
- Контролировать, какие поля видны клиенту (например, `userId` НЕ входит в `PlannerParamsResponse`)
- Добавлять валидацию только на входные DTO, не загрязняя Entity
- Менять структуру API независимо от структуры БД

**Ключевое решение:** Два отдельных Request-класса (`PlannerParamsRequest` и `ProjectionRequest`), хотя поля почти одинаковые. Разница — `horizonYears`: для сохранения `@Min(1)`, для расчёта `@Min(0)` (чтобы можно было рассчитать "нулевой" прогноз).

---

### Шаг 5: Repository, Mapper, Exception

**Что:** Созданы вспомогательные слои: `PlannerParamsRepository`, `PlannerParamsMapper`, `PlannerParamsNotFoundException`, `GlobalExceptionHandler`.

**Зачем:** Каждый слой выполняет одну задачу:
- **Repository:** доступ к БД (Spring Data автоматически генерирует SQL)
- **Mapper:** конвертация Entity ↔ DTO (изоляция слоёв)
- **Exception:** специфичные ошибки бизнес-логики
- **GlobalExceptionHandler:** единообразные ответы при ошибках (не HTML-стектрейсы, а JSON)

---

### Шаг 6: PlannerParamsService — CRUD с upsert

**Что:** Реализованы два метода: `getParams()` и `saveOrUpdateParams()`.

**Зачем:** Бизнес-правило — один набор параметров на пользователя. PUT-запрос проверяет:
- Есть запись для userId → обновляет поля
- Нет записи → создаёт новую

**Ключевой момент:** `@Transactional` на `saveOrUpdateParams()` гарантирует, что `findByUserId` + `save` — одна атомарная операция. Без транзакции при конкурентных запросах оба потока могут получить `null` и попытаться создать две записи (unique constraint спасёт, но с неприятной ошибкой).

---

### Шаг 7: ProjectionCalculationService — формула расчёта

**Что:** Реализована формула помесячного начисления доходности.

**Зачем:** Это ядро всего сервиса. Один метод `calculate()` принимает 4 параметра и возвращает полный прогноз с годовой детализацией.

**Ключевое решение:** Сервис не имеет зависимостей (нет `@Autowired`, нет репозиториев). Это чистая функция. В тестах создаётся напрямую: `new ProjectionCalculationService()`.

---

### Шаг 8: PlannerController — 4 REST-эндпоинта

**Что:** Создан контроллер с эндпоинтами для управления параметрами и расчёта прогнозов.

**Зачем:** Контроллер — точка входа для HTTP-запросов. Он не содержит бизнес-логику, а делегирует всё в сервисный слой. Каждый метод контроллера — тонкая обёртка: принимает запрос → вызывает сервис → возвращает ответ.

---

### Шаг 9: Unit-тесты — 5 тестов для ProjectionCalculationService

**Что:** Написаны 5 unit-тестов, покрывающих основные сценарии и граничные случаи.

**Зачем:** Тесты проверяют математическую корректность формулы. Поскольку `ProjectionCalculationService` — чистая функция, тесты не требуют моков, Spring-контекста или базы данных. Это самый быстрый тип тестов.

**Результат запуска:**
```
./gradlew :services:planner-service:test
BUILD SUCCESSFUL — 5 tests passed
```

---

### Шаг 10: Конфигурация, Dockerfile, маршрут в API Gateway

**Что:** Настроен `application.yml` с тремя профилями (local/docker/test), создан `Dockerfile` для контейнеризации, добавлен маршрут в API Gateway для проксирования запросов к `/api/v1/planner/**`.

---

## 2. Проблемы и их решения

### Проблема 1: ArithmeticException при делении BigDecimal

**Текст ошибки:**
```
java.lang.ArithmeticException: Non-terminating decimal expansion;
no exact representable decimal result.
```

**Почему возникла:** При вычислении `monthlyRate = annualReturn / 100 / 12` результат деления `10 / 12` даёт бесконечную десятичную дробь `0.8333...`. BigDecimal по умолчанию пытается представить результат точно, но это невозможно.

**Что пробовали:** Первоначальный код без scale:
```java
// ❌ Так НЕЛЬЗЯ — бросит ArithmeticException
BigDecimal monthlyRate = annualReturn.divide(BigDecimal.valueOf(1200));
```

**Что сработало:** Явное указание масштаба и режима округления:
```java
// ✅ Правильно — указываем точность и округление
BigDecimal monthlyRate = annualReturn
    .divide(BigDecimal.valueOf(100), 10, RoundingMode.HALF_UP)
    .divide(BigDecimal.valueOf(12), 10, RoundingMode.HALF_UP);
```

**Как избежать в будущем:** **ПРАВИЛО:** каждый вызов `BigDecimal.divide()` ВСЕГДА должен содержать 3 аргумента: `(divisor, scale, RoundingMode)`. Без исключений. Даже если вы уверены, что результат конечный (для единообразия кода).

**Аналогия из QA:** Это как assertion без таймаута — может работать 100 раз, а на 101-й упасть. BigDecimal без scale — аналогичная бомба замедленного действия.

---

### Проблема 2: Неверные контрольные значения в тестах (annual vs monthly compounding)

**Суть проблемы:** При написании тестов первоначально использовались контрольные значения для **годового** начисления, а реализован **помесячный** расчёт.

**Пример расхождения:**
- Формула годового начисления: `1,000,000 × (1 + 0.10)^10 = 2,593,742₽`
- Формула помесячного начисления: `1,000,000 × (1 + 0.10/12)^120 = 2,707,041₽`
- **Разница: 113,299₽** (4.4% — значительно для финансовых тестов!)

**Что сработало:** Пересчитали контрольные значения по формуле помесячного начисления. Формула для FV аннуитета:
```
FV = PMT × [((1 + r)^n - 1) / r]
где r = годовая_ставка / 12, n = число_месяцев
```

Для 100K/мес, 10% годовых, 10 лет:
```
r = 0.10 / 12 ≈ 0.008333
n = 120
FV = 100,000 × [((1.008333)^120 - 1) / 0.008333] ≈ 20,484,504₽
```

**Как избежать:** При написании тестов для финансовых расчётов — **всегда сначала проверять формулу вручную** или в Excel/Google Sheets. Не доверять онлайн-калькуляторам без уточнения типа начисления.

---

### Проблема 3: Разница валидации между PlannerParamsRequest и ProjectionRequest

**Суть:** `horizonYears` в `PlannerParamsRequest` имеет `@Min(1)`, а в `ProjectionRequest` — `@Min(0)`.

**Почему:** Сохранять план с горизонтом 0 лет не имеет бизнес-смысла ("ничего не планируем"). Но для stateless-расчёта (`POST /calculate`) горизонт 0 — это граничный случай, который фронтенд может отправить, и сервис должен корректно вернуть `finalCapital = initialCapital`.

**Решение:** Два отдельных DTO с разной валидацией, а не один общий. Да, дублирование полей, но разная бизнес-семантика.

---

### Проблема 4: Race condition при одновременном создании параметров

**Суть:** Если два запроса `PUT /params` для одного userId приходят одновременно, оба могут увидеть `findByUserId() = null` и попытаться создать две записи.

**Корневая причина:** Оптимистичный upsert (find → check → insert) без блокировки на уровне БД.

**Как обрабатывается:**
1. `@Transactional` уменьшает окно гонки (Spring открывает транзакцию)
2. UNIQUE constraint на `user_id` не даст второму INSERT выполниться
3. Второй запрос получит `DataIntegrityViolationException` → `GlobalExceptionHandler` вернёт 500

**Как сделать лучше (в продакшене):**
```sql
INSERT INTO planner_params (user_id, initial_capital, ...)
VALUES (?, ?, ...)
ON CONFLICT (user_id)
DO UPDATE SET initial_capital = EXCLUDED.initial_capital, ...
```
Или `@Lock(LockModeType.PESSIMISTIC_WRITE)` на `findByUserId()`.

**Для MVP:** Приемлемо. Конкурентное создание параметров одним пользователем — крайне маловероятный сценарий.

---

## 3. Структура кода Planner Service

### Общая архитектура (слоистая)

```
HTTP-запрос
    ↓
┌─────────────────────┐
│   PlannerController  │  ← Принимает HTTP, вызывает сервисы, возвращает ResponseEntity
│                     │     @RestController, @RequestMapping("/api/v1/planner")
└─────────┬───────────┘
          ↓
┌─────────────────────────────────────────────┐
│            Service Layer                     │
│  ┌──────────────────┐  ┌──────────────────┐ │
│  │PlannerParamsService│  │ProjectionCalcSvc │ │
│  │ CRUD + upsert     │  │ Чистый расчёт    │ │
│  │ @Transactional     │  │ Нет зависимостей │ │
│  └────────┬──────────┘  └──────────────────┘ │
└───────────┼──────────────────────────────────┘
            ↓
┌─────────────────────┐
│PlannerParamsRepository│  ← Автогенерация SQL, findByUserId
│ extends JpaRepository │     Интерфейс — Spring Data создаёт реализацию
└─────────┬───────────┘
          ↓
┌─────────────────────┐
│   PostgreSQL (БД)    │  ← Таблица planner_params
│   planner-db:5432    │     Liquibase управляет схемой
└─────────────────────┘
```

**Вспомогательные классы:**
```
PlannerParamsMapper          ← Entity ↔ DTO конвертация (@Component)
GlobalExceptionHandler       ← Обработка ошибок (@RestControllerAdvice)
PlannerParamsNotFoundException ← Кастомное исключение (extends RuntimeException)
ErrorResponse                ← DTO ошибки (@JsonInclude для скрытия null-полей)
```

---

### Подробно по каждому классу

#### 3.1 `PlannerServiceApplication.java`

```java
@SpringBootApplication
public class PlannerServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(PlannerServiceApplication.class, args);
    }
}
```

| Аннотация | Что делает |
|-----------|-----------|
| `@SpringBootApplication` | Объединяет 3 аннотации: `@Configuration` (класс — источник бинов), `@EnableAutoConfiguration` (Spring сам подключает нужные модули), `@ComponentScan` (сканирует пакет и подпакеты для поиска `@Component`, `@Service`, `@Controller` и т.д.) |

**Аналогия из QA:** Это как `TestRunner` в JUnit — точка входа, которая находит и запускает всё остальное.

---

#### 3.2 `PlannerParams.java` (entity)

```java
@Entity                                    // ← Hibernate: этот класс — таблица в БД
@Table(name = "planner_params")            // ← Имя таблицы (без этого: по имени класса)
@Getter @Setter                            // ← Lombok: getters/setters для всех полей
@NoArgsConstructor                         // ← Lombok: конструктор без аргументов (нужен JPA)
@AllArgsConstructor                        // ← Lombok: конструктор со всеми аргументами
@Builder                                   // ← Lombok: паттерн Builder для создания объектов
public class PlannerParams {

    @Id                                    // ← Это поле — первичный ключ
    @GeneratedValue(strategy = IDENTITY)   // ← БД генерирует id автоматически (BIGSERIAL)
    private Long id;

    @Column(name = "user_id",              // ← Имя колонки в БД
            nullable = false,              // ← NOT NULL constraint
            unique = true)                 // ← UNIQUE constraint (один набор на юзера)
    private Long userId;

    @Column(name = "initial_capital",
            nullable = false,
            precision = 18,                // ← Всего 18 цифр
            scale = 2)                     // ← Из них 2 после запятой → макс: 9,999,999,999,999,999.99
    private BigDecimal initialCapital;

    @Column(name = "monthly_savings", nullable = false, precision = 18, scale = 2)
    private BigDecimal monthlySavings;

    @Column(name = "expected_return",
            nullable = false,
            precision = 8,                 // ← 8 цифр: до 9999.9999%
            scale = 4)                     // ← 4 знака после запятой (точность ставки)
    private BigDecimal expectedReturn;

    @Column(name = "horizon_years", nullable = false)
    private Integer horizonYears;

    @CreationTimestamp                      // ← Hibernate автоматически ставит дату создания
    @Column(name = "created_at", updatable = false)  // ← При UPDATE не перезаписывается
    private LocalDateTime createdAt;

    @UpdateTimestamp                        // ← Hibernate автоматически обновляет при каждом save()
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
```

**Зачем `precision` и `scale`:** Представь, что `initialCapital` = `1234567890123456.78`. Это 18 цифр (precision=18), из них 2 после точки (scale=2). Если бы precision был 10, максимум — `99999999.99`. Для реальных крупных портфелей 18 цифр достаточно.

**Зачем `expectedReturn` имеет scale=4:** Чтобы хранить доходность с точностью до сотых долей процента (например, 10.5025%). В большинстве случаев хватило бы scale=2, но лучше заложить запас.

---

#### 3.3 DTOs — входные и выходные данные

##### `PlannerParamsRequest.java` — ввод для сохранения

```java
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class PlannerParamsRequest {

    @NotNull(message = "Начальный капитал обязателен")
    @DecimalMin(value = "0", message = "Начальный капитал не может быть отрицательным")
    private BigDecimal initialCapital;

    @NotNull(message = "Ежемесячные пополнения обязательны")
    @DecimalMin(value = "0", message = "Ежемесячные пополнения не могут быть отрицательными")
    private BigDecimal monthlySavings;

    @NotNull(message = "Ожидаемая доходность обязательна")
    @DecimalMin(value = "-100", message = "Доходность не может быть меньше -100%")
    @DecimalMax(value = "1000", message = "Доходность не может превышать 1000%")
    private BigDecimal expectedReturn;

    @NotNull(message = "Горизонт инвестирования обязателен")
    @Min(value = 1, message = "Горизонт должен быть от 1 года")
    @Max(value = 100, message = "Горизонт не может превышать 100 лет")
    private Integer horizonYears;
}
```

| Аннотация | Что делает | Зачем |
|-----------|-----------|-------|
| `@NotNull` | Поле не может быть null (отсутствовать в JSON) | Не дать отправить `{}` пустым |
| `@DecimalMin("0")` | Минимальное значение BigDecimal | Капитал и сбережения ≥ 0 |
| `@DecimalMin("-100")` | Минимум −100% | Потерять > 100% капитала физически нельзя |
| `@DecimalMax("1000")` | Максимум 1000% | Защита от абсурдных значений |
| `@Min(1)` / `@Max(100)` | Диапазон Integer | Горизонт: 1–100 лет (0 не имеет смысла для сохранения) |

**Сообщения на русском** — потому что это учебный проект. В production обычно используют message bundles для i18n.

##### `ProjectionRequest.java` — ввод для stateless расчёта

Те же поля, те же валидации, но `horizonYears` — `@Min(0)` вместо `@Min(1)`. Причина: stateless endpoint должен обрабатывать граничный случай "горизонт 0", например, когда фронтенд-ползунок стоит на нуле.

##### `PlannerParamsResponse.java` — вывод сохранённых параметров

```java
public class PlannerParamsResponse {
    private Long id;                     // ← ID записи в БД (для клиента)
    private BigDecimal initialCapital;
    private BigDecimal monthlySavings;
    private BigDecimal expectedReturn;
    private Integer horizonYears;
    private LocalDateTime createdAt;     // ← Когда параметры были созданы
    private LocalDateTime updatedAt;     // ← Когда последний раз обновлены
}
```

**Обрати внимание:** `userId` НЕ входит в ответ. Клиент и так знает свой userId (из JWT). Возвращать его — утечка информации (другой пользователь мог бы увидеть внутренний ID).

##### `ProjectionResponse.java` — результат расчёта

```java
public class ProjectionResponse {
    private BigDecimal totalContributions;  // ← Сумма всех пополнений за весь период
    private BigDecimal totalReturn;         // ← Суммарный инвестиционный доход
    private BigDecimal finalCapital;        // ← Итоговый капитал
    private List<YearlyDataPoint> yearlyData; // ← Детализация по годам
}
```

##### `YearlyDataPoint.java` — одна строка годовой таблицы

```java
public class YearlyDataPoint {
    private int year;                      // ← Номер года (1, 2, 3, ...)
    private BigDecimal capitalStart;       // ← Капитал на начало года
    private BigDecimal contributions;      // ← Пополнения за год (monthlySavings × 12)
    private BigDecimal investmentReturn;   // ← Инвестиционный доход за год
    private BigDecimal capitalEnd;         // ← Капитал на конец года
}
```

**Инвариант:** `capitalEnd = capitalStart + contributions + investmentReturn` (с погрешностью округления).

##### `ErrorResponse.java` — ответ при ошибке

```java
@JsonInclude(JsonInclude.Include.NON_NULL)   // ← null-поля не включаются в JSON
public class ErrorResponse {
    private int status;                       // ← HTTP-код (400, 404, 500)
    private String error;                     // ← Тип ошибки ("Not Found", "Validation Error")
    private String message;                   // ← Человекочитаемое описание
    private Map<String, String> validationErrors; // ← null для 404/500, заполнено для 400

    @Builder.Default
    private LocalDateTime timestamp = LocalDateTime.now(); // ← Время возникновения ошибки
}
```

**Зачем `@JsonInclude(NON_NULL)`:** Для ошибок 404 и 500 поле `validationErrors` не нужно. Без этой аннотации Jackson включил бы `"validationErrors": null` в JSON, что выглядит грязно.

---

#### 3.4 `PlannerParamsRepository.java`

```java
public interface PlannerParamsRepository extends JpaRepository<PlannerParams, Long> {
    Optional<PlannerParams> findByUserId(Long userId);
}
```

**Как это работает:** Spring Data JPA видит имя метода `findByUserId` и автоматически генерирует SQL:
```sql
SELECT * FROM planner_params WHERE user_id = ?
```

Не нужно писать SQL вручную. Соглашение об именовании (`findBy` + `UserId`) — это "магия" Spring Data.

**Почему `Optional`:** Метод может не найти запись (новый пользователь). `Optional` заставляет вызывающий код явно обработать этот случай: `.orElseThrow()` или `.orElse(null)`.

**Аналогия из QA:** Как когда в Page Object пишешь метод `findElement()` — он может вернуть элемент или null. `Optional` — типобезопасная альтернатива null.

---

#### 3.5 `PlannerParamsMapper.java`

```java
@Component   // ← Spring создаст один экземпляр и будет инжектировать в сервисы
public class PlannerParamsMapper {

    // Запрос → Entity (для создания новой записи)
    public PlannerParams toEntity(PlannerParamsRequest request, Long userId) {
        return PlannerParams.builder()
                .userId(userId)                           // ← userId не из DTO, а из заголовка
                .initialCapital(request.getInitialCapital())
                .monthlySavings(request.getMonthlySavings())
                .expectedReturn(request.getExpectedReturn())
                .horizonYears(request.getHorizonYears())
                .build();
        // id, createdAt, updatedAt — не указываем,
        // БД сгенерирует id, Hibernate заполнит timestamps
    }

    // Entity → Response DTO (для ответа клиенту)
    public PlannerParamsResponse toResponse(PlannerParams entity) {
        return PlannerParamsResponse.builder()
                .id(entity.getId())
                .initialCapital(entity.getInitialCapital())
                .monthlySavings(entity.getMonthlySavings())
                .expectedReturn(entity.getExpectedReturn())
                .horizonYears(entity.getHorizonYears())
                .createdAt(entity.getCreatedAt())
                .updatedAt(entity.getUpdatedAt())
                .build();
        // userId НЕ включается в ответ — это внутренняя информация
    }

    // Обновить существующую Entity данными из запроса
    public void updateEntity(PlannerParams entity, PlannerParamsRequest request) {
        entity.setInitialCapital(request.getInitialCapital());
        entity.setMonthlySavings(request.getMonthlySavings());
        entity.setExpectedReturn(request.getExpectedReturn());
        entity.setHorizonYears(request.getHorizonYears());
        // id, userId, createdAt — не трогаем (остаются прежними)
        // updatedAt — Hibernate обновит автоматически (@UpdateTimestamp)
    }
}
```

**Зачем нужен Mapper (а не делать маппинг прямо в сервисе):**
- Единое место для конвертации — если структура DTO изменится, правим один класс
- Тестируемость — можно замокать маппер в тесте сервиса
- Принцип Single Responsibility — сервис отвечает за логику, маппер — за конвертацию

---

#### 3.6 `PlannerParamsNotFoundException.java`

```java
public class PlannerParamsNotFoundException extends RuntimeException {
    public PlannerParamsNotFoundException(Long userId) {
        super("Параметры планировщика не найдены для пользователя с id " + userId);
    }
}
```

**Зачем отдельное исключение (а не бросать просто RuntimeException):**
- `GlobalExceptionHandler` может обработать его специфично: вернуть HTTP 404 (а не 500)
- Имя исключения говорит само за себя — в логах сразу видно, что произошло
- Клиент получает осмысленное сообщение вместо стектрейса

---

#### 3.7 `GlobalExceptionHandler.java`

```java
@RestControllerAdvice   // ← Перехватывает исключения из ВСЕХ контроллеров этого сервиса
public class GlobalExceptionHandler {

    // 1. Параметры не найдены → 404
    @ExceptionHandler(PlannerParamsNotFoundException.class)
    public ResponseEntity<ErrorResponse> handleParamsNotFound(PlannerParamsNotFoundException ex) {
        ErrorResponse error = ErrorResponse.builder()
                .status(404)
                .error("Not Found")
                .message(ex.getMessage())   // ← "Параметры планировщика не найдены..."
                .build();
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(error);
    }

    // 2. Ошибка валидации → 400
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> handleValidation(MethodArgumentNotValidException ex) {
        Map<String, String> validationErrors = new HashMap<>();
        ex.getBindingResult().getFieldErrors().forEach(fieldError ->
                validationErrors.put(
                    fieldError.getField(),           // ← "initialCapital"
                    fieldError.getDefaultMessage()    // ← "Начальный капитал обязателен"
                )
        );

        ErrorResponse error = ErrorResponse.builder()
                .status(400)
                .error("Validation Error")
                .message("Ошибка валидации входных данных")
                .validationErrors(validationErrors)   // ← Карта: поле → ошибка
                .build();
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(error);
    }

    // 3. Любое другое исключение → 500
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleGeneral(Exception ex) {
        ErrorResponse error = ErrorResponse.builder()
                .status(500)
                .error("Internal Server Error")
                .message("Внутренняя ошибка сервера")   // ← Не показываем стектрейс!
                .build();
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(error);
    }
}
```

**Порядок обработчиков важен:** Spring выбирает самый специфичный `@ExceptionHandler`. `PlannerParamsNotFoundException` наследуется от `RuntimeException` → `Exception`, поэтому для него сработает первый обработчик, а не третий.

---

#### 3.8 `PlannerParamsService.java`

```java
@Service                        // ← Spring: этот класс — бизнес-логика
@RequiredArgsConstructor        // ← Lombok: конструктор с final-полями (→ dependency injection)
public class PlannerParamsService {

    private final PlannerParamsRepository paramsRepository;
    private final PlannerParamsMapper paramsMapper;

    // Получить параметры по userId. Бросает 404, если не найдены.
    public PlannerParamsResponse getParams(Long userId) {
        PlannerParams params = paramsRepository.findByUserId(userId)
                .orElseThrow(() -> new PlannerParamsNotFoundException(userId));
        return paramsMapper.toResponse(params);
    }

    // Upsert: создать новые или обновить существующие параметры
    @Transactional
    public PlannerParamsResponse saveOrUpdateParams(Long userId, PlannerParamsRequest request) {
        PlannerParams params = paramsRepository.findByUserId(userId)
                .orElse(null);

        if (params == null) {
            params = paramsMapper.toEntity(request, userId);   // Создаём
        } else {
            paramsMapper.updateEntity(params, request);         // Обновляем
        }

        params = paramsRepository.save(params);                 // INSERT или UPDATE
        return paramsMapper.toResponse(params);
    }
}
```

**Почему `getParams()` без `@Transactional`:** Один SELECT-запрос не требует транзакции. Spring автоматически обернёт его в транзакцию на уровне репозитория.

**Почему `saveOrUpdateParams()` С `@Transactional`:** Два запроса к БД (SELECT + INSERT/UPDATE) должны быть в одной транзакции, чтобы состояние данных не изменилось между ними.

---

#### 3.9 `ProjectionCalculationService.java`

Полный код с подробными комментариями:

```java
@Service
public class ProjectionCalculationService {

    private static final int CALC_SCALE = 10;   // Промежуточная точность
    private static final int MONEY_SCALE = 2;    // Денежная точность (копейки)

    public ProjectionResponse calculate(
            BigDecimal initialCapital,    // Начальный капитал
            BigDecimal monthlySavings,    // Ежемесячные пополнения
            BigDecimal annualReturn,      // Годовая доходность в % (10.0 = 10%)
            int horizonYears              // Горизонт в годах
    ) {
        // Граничный случай: горизонт 0 — ничего не считаем
        if (horizonYears == 0) {
            return ProjectionResponse.builder()
                    .totalContributions(BigDecimal.ZERO.setScale(MONEY_SCALE, RoundingMode.HALF_UP))
                    .totalReturn(BigDecimal.ZERO.setScale(MONEY_SCALE, RoundingMode.HALF_UP))
                    .finalCapital(initialCapital.setScale(MONEY_SCALE, RoundingMode.HALF_UP))
                    .yearlyData(List.of())     // Пустой список — нет данных по годам
                    .build();
        }

        // Шаг 1: Вычисляем месячную ставку
        // Пример: 10% годовых → 10 / 100 / 12 = 0.0083333333
        BigDecimal monthlyRate = annualReturn
                .divide(BigDecimal.valueOf(100), CALC_SCALE, RoundingMode.HALF_UP)
                .divide(BigDecimal.valueOf(12), CALC_SCALE, RoundingMode.HALF_UP);

        BigDecimal capital = initialCapital;
        List<YearlyDataPoint> yearlyData = new ArrayList<>();

        // Шаг 2: Итерация по годам
        for (int year = 1; year <= horizonYears; year++) {
            BigDecimal capitalStart = capital;           // Запоминаем капитал на начало года
            BigDecimal yearContributions = BigDecimal.ZERO;

            // Шаг 3: Итерация по месяцам внутри года
            for (int month = 1; month <= 12; month++) {
                BigDecimal investmentReturn = capital.multiply(monthlyRate);
                capital = capital.add(investmentReturn).add(monthlySavings);
                yearContributions = yearContributions.add(monthlySavings);
            }

            // Доход за год = конец_года - начало_года - пополнения
            BigDecimal yearReturn = capital.subtract(capitalStart).subtract(yearContributions);

            yearlyData.add(YearlyDataPoint.builder()
                    .year(year)
                    .capitalStart(capitalStart.setScale(MONEY_SCALE, RoundingMode.HALF_UP))
                    .contributions(yearContributions.setScale(MONEY_SCALE, RoundingMode.HALF_UP))
                    .investmentReturn(yearReturn.setScale(MONEY_SCALE, RoundingMode.HALF_UP))
                    .capitalEnd(capital.setScale(MONEY_SCALE, RoundingMode.HALF_UP))
                    .build());
        }

        // Шаг 4: Итоговые значения
        BigDecimal totalContributions = monthlySavings
                .multiply(BigDecimal.valueOf(12L * horizonYears));
        BigDecimal totalReturn = capital.subtract(initialCapital).subtract(totalContributions);

        return ProjectionResponse.builder()
                .totalContributions(totalContributions.setScale(MONEY_SCALE, RoundingMode.HALF_UP))
                .totalReturn(totalReturn.setScale(MONEY_SCALE, RoundingMode.HALF_UP))
                .finalCapital(capital.setScale(MONEY_SCALE, RoundingMode.HALF_UP))
                .yearlyData(yearlyData)
                .build();
    }
}
```

---

#### 3.10 `PlannerController.java`

```java
@RestController                           // ← @Controller + @ResponseBody (все методы возвращают JSON)
@RequestMapping("/api/v1/planner")        // ← Базовый путь для всех эндпоинтов
@RequiredArgsConstructor                  // ← Lombok: constructor injection
public class PlannerController {

    private final PlannerParamsService paramsService;
    private final ProjectionCalculationService calculationService;

    // GET /api/v1/planner/params — получить параметры
    @GetMapping("/params")
    public ResponseEntity<PlannerParamsResponse> getParams(
            @RequestHeader("X-User-Id") Long userId) {    // ← Заголовок от API Gateway
        return ResponseEntity.ok(paramsService.getParams(userId));
    }

    // PUT /api/v1/planner/params — создать/обновить параметры
    @PutMapping("/params")
    public ResponseEntity<PlannerParamsResponse> saveOrUpdateParams(
            @RequestHeader("X-User-Id") Long userId,
            @Valid @RequestBody PlannerParamsRequest request) {  // ← @Valid запускает валидацию
        return ResponseEntity.ok(paramsService.saveOrUpdateParams(userId, request));
    }

    // POST /api/v1/planner/calculate — stateless расчёт (для ползунков)
    @PostMapping("/calculate")
    public ResponseEntity<ProjectionResponse> calculate(
            @Valid @RequestBody ProjectionRequest request) {     // ← Без X-User-Id!
        ProjectionResponse projection = calculationService.calculate(
                request.getInitialCapital(),
                request.getMonthlySavings(),
                request.getExpectedReturn(),
                request.getHorizonYears()
        );
        return ResponseEntity.ok(projection);
    }

    // GET /api/v1/planner/projection — расчёт по сохранённым параметрам
    @GetMapping("/projection")
    public ResponseEntity<ProjectionResponse> getProjection(
            @RequestHeader("X-User-Id") Long userId) {
        PlannerParamsResponse params = paramsService.getParams(userId); // ← Бросит 404 если нет
        ProjectionResponse projection = calculationService.calculate(
                params.getInitialCapital(),
                params.getMonthlySavings(),
                params.getExpectedReturn(),
                params.getHorizonYears()
        );
        return ResponseEntity.ok(projection);
    }
}
```

**Почему `POST /calculate` без `X-User-Id`:** Этот endpoint не работает с БД. Он принимает параметры → считает → возвращает результат. Не важно, кто вызвал — ответ будет одинаковым. Используется для интерактивных ползунков на фронтенде.

---

## 4. Как пользоваться сервисом — полная инструкция

### 4.1 Запуск через Docker Compose

```bash
# 1. Перейти в корень проекта
cd ~/Projects/finance-app

# 2. Скопировать конфиг (если ещё не сделано)
cp .env.example .env

# 3. Запустить только нужные сервисы (БД планировщика + сам сервис + Gateway)
docker compose up -d planner-db

# 4. Подождать пока БД стартует
docker compose logs -f planner-db
# Ожидаем: "database system is ready to accept connections"
```

### 4.2 Запуск локально через Gradle

```bash
# Из корня проекта
./gradlew :services:planner-service:bootRun --args='--spring.profiles.active=local'
```

Сервис стартует на порту `8083`. При первом запуске Liquibase создаёт таблицу `planner_params`.

### 4.3 Проверка работоспособности

```bash
# Health check
curl http://localhost:8083/actuator/health
```

Ожидаемый ответ (сервис здоров, БД доступна):
```json
{
  "status": "UP",
  "components": {
    "db": {
      "status": "UP",
      "details": {
        "database": "PostgreSQL",
        "validationQuery": "isValid()"
      }
    },
    "diskSpace": {
      "status": "UP"
    },
    "ping": {
      "status": "UP"
    }
  }
}
```

---

### 4.4 curl-команды для каждого эндпоинта

#### PUT /api/v1/planner/params — сохранение параметров

```bash
curl -X PUT http://localhost:8083/api/v1/planner/params \
  -H "Content-Type: application/json" \
  -H "X-User-Id: 1" \
  -d '{
    "initialCapital": 1000000,
    "monthlySavings": 50000,
    "expectedReturn": 10.0,
    "horizonYears": 10
  }'
```

**Ответ (200 OK) — первый вызов (создание):**
```json
{
  "id": 1,
  "initialCapital": 1000000.00,
  "monthlySavings": 50000.00,
  "expectedReturn": 10.0000,
  "horizonYears": 10,
  "createdAt": "2026-03-14T15:30:00.123456",
  "updatedAt": "2026-03-14T15:30:00.123456"
}
```

**Повторный вызов с другими данными (обновление):**
```bash
curl -X PUT http://localhost:8083/api/v1/planner/params \
  -H "Content-Type: application/json" \
  -H "X-User-Id: 1" \
  -d '{
    "initialCapital": 2000000,
    "monthlySavings": 100000,
    "expectedReturn": 8.0,
    "horizonYears": 5
  }'
```

**Ответ (200 OK) — тот же id, обновлённые данные:**
```json
{
  "id": 1,
  "initialCapital": 2000000.00,
  "monthlySavings": 100000.00,
  "expectedReturn": 8.0000,
  "horizonYears": 5,
  "createdAt": "2026-03-14T15:30:00.123456",
  "updatedAt": "2026-03-14T15:35:00.456789"
}
```

**Ошибка валидации (400):**
```bash
curl -X PUT http://localhost:8083/api/v1/planner/params \
  -H "Content-Type: application/json" \
  -H "X-User-Id: 1" \
  -d '{
    "initialCapital": -100,
    "expectedReturn": 2000,
    "horizonYears": 200
  }'
```

Ответ:
```json
{
  "status": 400,
  "error": "Validation Error",
  "message": "Ошибка валидации входных данных",
  "validationErrors": {
    "initialCapital": "Начальный капитал не может быть отрицательным",
    "monthlySavings": "Ежемесячные пополнения обязательны",
    "expectedReturn": "Доходность не может превышать 1000%",
    "horizonYears": "Горизонт не может превышать 100 лет"
  },
  "timestamp": "2026-03-14T15:36:00.000000"
}
```

---

#### GET /api/v1/planner/params — получение сохранённых параметров

```bash
curl http://localhost:8083/api/v1/planner/params \
  -H "X-User-Id: 1"
```

**Ответ (200 OK):**
```json
{
  "id": 1,
  "initialCapital": 1000000.00,
  "monthlySavings": 50000.00,
  "expectedReturn": 10.0000,
  "horizonYears": 10,
  "createdAt": "2026-03-14T15:30:00.123456",
  "updatedAt": "2026-03-14T15:30:00.123456"
}
```

**Ошибка — параметры не сохранены (404):**
```bash
curl http://localhost:8083/api/v1/planner/params \
  -H "X-User-Id: 999"
```

Ответ:
```json
{
  "status": 404,
  "error": "Not Found",
  "message": "Параметры планировщика не найдены для пользователя с id 999",
  "timestamp": "2026-03-14T15:37:00.000000"
}
```

---

#### POST /api/v1/planner/calculate — расчёт прогноза (stateless)

```bash
curl -X POST http://localhost:8083/api/v1/planner/calculate \
  -H "Content-Type: application/json" \
  -d '{
    "initialCapital": 1000000,
    "monthlySavings": 50000,
    "expectedReturn": 10.0,
    "horizonYears": 5
  }'
```

**Ответ (200 OK) — полный прогноз с годовой детализацией:**
```json
{
  "totalContributions": 3000000.00,
  "totalReturn": 1149006.24,
  "finalCapital": 5149006.24,
  "yearlyData": [
    {
      "year": 1,
      "capitalStart": 1000000.00,
      "contributions": 600000.00,
      "investmentReturn": 134557.85,
      "capitalEnd": 1734557.85
    },
    {
      "year": 2,
      "capitalStart": 1734557.85,
      "contributions": 600000.00,
      "investmentReturn": 215135.41,
      "capitalEnd": 2549693.26
    },
    {
      "year": 3,
      "capitalStart": 2549693.26,
      "contributions": 600000.00,
      "investmentReturn": 303618.12,
      "capitalEnd": 3453311.38
    },
    {
      "year": 4,
      "capitalStart": 3453311.38,
      "contributions": 600000.00,
      "investmentReturn": 400797.44,
      "capitalEnd": 4454108.82
    },
    {
      "year": 5,
      "capitalStart": 4454108.82,
      "contributions": 600000.00,
      "investmentReturn": 94897.42,
      "capitalEnd": 5149006.24
    }
  ]
}
```

> **Примечание:** Числа приведены для иллюстрации формата. Реальные значения могут немного отличаться из-за промежуточных округлений BigDecimal.

---

#### GET /api/v1/planner/projection — прогноз по сохранённым параметрам

```bash
curl http://localhost:8083/api/v1/planner/projection \
  -H "X-User-Id: 1"
```

**Ответ:** Такой же формат, как у `POST /calculate`, но параметры берутся из БД.

**Если параметры не сохранены (404):**
```json
{
  "status": 404,
  "error": "Not Found",
  "message": "Параметры планировщика не найдены для пользователя с id 1",
  "timestamp": "2026-03-14T15:40:00.000000"
}
```

---

### 4.5 Как посмотреть данные в БД

**Подключение к PostgreSQL через Docker:**
```bash
docker exec -it finance-planner-db psql -U postgres -d planner_db
```

**Или через psql с хоста (порт 5443):**
```bash
psql -h localhost -p 5443 -U postgres -d planner_db
```

**Полезные SQL-запросы:**

```sql
-- Посмотреть все сохранённые параметры
SELECT * FROM planner_params;

-- Параметры конкретного пользователя
SELECT * FROM planner_params WHERE user_id = 1;

-- Проверить, что unique constraint работает
SELECT user_id, COUNT(*) FROM planner_params GROUP BY user_id HAVING COUNT(*) > 1;
-- (Должен вернуть пустой результат — дубликатов быть не может)

-- Посмотреть миграции Liquibase
SELECT id, filename, dateexecuted FROM databasechangelog;

-- Посмотреть индексы
SELECT indexname, indexdef FROM pg_indexes WHERE tablename = 'planner_params';
```

---

### 4.6 Как запустить тесты

```bash
# Все тесты Planner Service
./gradlew :services:planner-service:test

# С подробным выводом
./gradlew :services:planner-service:test --info

# Конкретный тестовый класс
./gradlew :services:planner-service:test --tests "com.financeapp.planner.service.ProjectionCalculationServiceTest"

# Конкретный тест
./gradlew :services:planner-service:test --tests "*ProjectionCalculationServiceTest.calculate_initialCapitalOnly_compoundMonthly"
```

**Ожидаемый вывод:**
```
> Task :services:planner-service:test
ProjectionCalculationServiceTest > 1M₽ initial, 0 monthly, 10% annual, 10 years → ~2,707,041₽ PASSED
ProjectionCalculationServiceTest > 0₽ initial, 100K₽/month, 10% annual, 10 years → ~20,484,504₽ PASSED
ProjectionCalculationServiceTest > Horizon 0 → empty list, finalCapital = initialCapital PASSED
ProjectionCalculationServiceTest > Combined: 500K initial + 50K/month, 8% annual, 5 years PASSED
ProjectionCalculationServiceTest > Zero return → capital grows only by contributions PASSED

BUILD SUCCESSFUL
5 tests completed, 5 passed
```

---

### 4.7 Как посмотреть логи

```bash
# Если запущен через Docker Compose
docker compose logs -f planner-service

# Если запущен локально — вывод прямо в терминал
# Ключевые строки при старте:
# "Tomcat started on port 8083"
# "Started PlannerServiceApplication in X.XXX seconds"
# "ChangeSet db/changelog/001-create-planner-params-table.yaml::001-create... ran successfully"
```

**Включить логирование SQL (профиль local):**
В `application.yml` для профиля `local` уже включен `show-sql: true`. SQL-запросы видны в логах:
```
Hibernate: select p1_0.id,p1_0.initial_capital,... from planner_params p1_0 where p1_0.user_id=?
```

---

## 5. Бизнес-логика и формулы с пояснениями

### 5.1 Формула помесячного начисления (Monthly Compounding)

**Математическая запись:**

Пусть:
- `C₀` — начальный капитал
- `S` — ежемесячные пополнения
- `r` — годовая доходность (в долях, например 0.10 = 10%)
- `m` — месячная ставка = `r / 12`
- `n` — общее количество месяцев = `horizonYears × 12`

Капитал после `k` месяцев:

```
C(k) = C(k-1) × (1 + m) + S
```

Или в развёрнутом виде (формула будущей стоимости):

```
C(n) = C₀ × (1 + m)ⁿ + S × [((1 + m)ⁿ - 1) / m]
       ─────────────     ────────────────────────
       Рост начального   Будущая стоимость
       капитала          аннуитета (FV annuity)
```

### 5.2 Пошаговый пример расчёта

**Входные данные:**
- Начальный капитал: **1 000 000₽**
- Ежемесячные пополнения: **50 000₽**
- Доходность: **10% годовых**
- Горизонт: **5 лет**

**Месячная ставка:**
```
m = 10% / 12 = 0.8333...% = 0.008333...
```

#### Месяц 1:
```
Капитал на начало: 1 000 000.00₽
Инвестиционный доход: 1 000 000.00 × 0.008333 = 8 333.33₽
Пополнение: 50 000.00₽
Капитал на конец: 1 000 000.00 + 8 333.33 + 50 000.00 = 1 058 333.33₽
```

#### Месяц 2:
```
Капитал на начало: 1 058 333.33₽
Инвестиционный доход: 1 058 333.33 × 0.008333 = 8 819.44₽
Пополнение: 50 000.00₽
Капитал на конец: 1 058 333.33 + 8 819.44 + 50 000.00 = 1 117 152.77₽
```

#### Месяц 3:
```
Капитал на начало: 1 117 152.77₽
Инвестиционный доход: 1 117 152.77 × 0.008333 = 9 309.61₽
Пополнение: 50 000.00₽
Капитал на конец: 1 117 152.77 + 9 309.61 + 50 000.00 = 1 176 462.38₽
```

#### Месяц 4:
```
Капитал на начало: 1 176 462.38₽
Инвестиционный доход: 1 176 462.38 × 0.008333 = 9 803.85₽
Пополнение: 50 000.00₽
Капитал на конец: 1 176 462.38 + 9 803.85 + 50 000.00 = 1 236 266.23₽
```

**Обрати внимание:** Доход растёт каждый месяц! 8 333₽ → 8 819₽ → 9 310₽ → 9 804₽. Это и есть "магия сложного процента" — доход начисляется не только на начальный капитал, но и на ранее полученный доход и пополнения.

#### Итог за год 1:
```
capitalStart:      1 000 000.00₽
contributions:       600 000.00₽   (50 000 × 12)
investmentReturn:    134 557.85₽   (приблизительно)
capitalEnd:        1 734 557.85₽
```

**Проверка:** `1 000 000 + 600 000 + 134 557.85 = 1 734 557.85 ✓`

---

### 5.3 Как формируется YearlyDataPoint

Для каждого года `year` от 1 до `horizonYears`:

| Поле | Откуда берётся | Пример (год 1) |
|------|---------------|----------------|
| `year` | Счётчик цикла | 1 |
| `capitalStart` | Значение `capital` на начало года (перед первым месяцем) | 1 000 000.00 |
| `contributions` | `monthlySavings × 12` (сумма за 12 месяцев) | 600 000.00 |
| `investmentReturn` | `capitalEnd - capitalStart - contributions` (обратный расчёт) | 134 557.85 |
| `capitalEnd` | Значение `capital` после 12 месяцев расчёта | 1 734 557.85 |

**Почему `investmentReturn` вычисляется "от обратного":** Потому что каждый месяц доход начисляется на разную сумму (капитал растёт). Проще вычислить итоговый капитал помесячно, а потом "вычесть" пополнения и начальный капитал.

---

### 5.4 Граничные случаи

#### Доходность 0%:
```
monthlyRate = 0 / 100 / 12 = 0
investmentReturn = capital × 0 = 0
capital += 0 + monthlySavings

Результат: капитал растёт ТОЛЬКО за счёт пополнений.
finalCapital = initialCapital + monthlySavings × 12 × horizonYears
totalReturn = 0
```

#### Ежемесячные пополнения 0:
```
Каждый месяц: capital += capital × monthlyRate + 0
Результат: классический сложный процент без пополнений.
FV = PV × (1 + r/12)^(12 × years)
```

#### Горизонт 0 лет:
```
Специальная обработка в начале метода:
return ProjectionResponse(
    totalContributions = 0,
    totalReturn = 0,
    finalCapital = initialCapital,
    yearlyData = [] (пустой)
)
```
Сервис не входит в цикл расчёта — просто возвращает начальный капитал "как есть".

#### Отрицательная доходность (например, −5%):
```
monthlyRate = -5 / 100 / 12 = -0.00417
investmentReturn = capital × (-0.00417) = отрицательное число

Результат: капитал УМЕНЬШАЕТСЯ каждый месяц (но если есть пополнения,
они компенсируют потери). totalReturn будет отрицательным.
```

Формула работает корректно для отрицательных ставок — математика BigDecimal не различает знак.

---

### 5.5 Как работает ползунок на фронтенде

```
┌─────────────────────────────────────────────┐
│  Планировщик капитала                        │
│                                              │
│  Начальный капитал:  [=====●=====] 1 000 000 │  ← Пользователь двигает ползунок
│  Пополнения/мес:     [===●=======]    50 000 │
│  Доходность:         [====●======]      10%  │
│  Горизонт:           [======●====]    10 лет │
│                                              │
│  ┌──────────────────────────────┐            │
│  │ 📈 График роста капитала     │            │  ← Мгновенно обновляется
│  │    (обновляется в реальном   │            │
│  │     времени при движении)    │            │
│  └──────────────────────────────┘            │
│                                              │
│  [💾 Сохранить план]                         │  ← Сохраняет через PUT /params
└─────────────────────────────────────────────┘
```

**Поток данных:**

1. Пользователь двигает любой ползунок
2. Фронтенд отправляет `POST /api/v1/planner/calculate` с текущими значениями всех ползунков
3. Сервер считает прогноз и возвращает `ProjectionResponse`
4. Фронтенд обновляет график и таблицу
5. **Ничего не сохраняется в БД** — это stateless endpoint

6. Когда пользователь доволен результатом, нажимает "Сохранить"
7. Фронтенд отправляет `PUT /api/v1/planner/params` с теми же значениями
8. Параметры сохраняются (или обновляются) в БД
9. Теперь `GET /api/v1/planner/projection` будет возвращать прогноз по сохранённым параметрам

**Зачем два отдельных эндпоинта:**
- `POST /calculate` — дёшевый (нет БД), быстрый, можно вызывать 10 раз в секунду при движении ползунка
- `PUT /params` + `GET /projection` — работают с БД, для "серьёзных" операций (дашборд, отчёты)

---

## 6. Модель данных

### 6.1 Таблица `planner_params`

```
┌──────────────────────────────────────────────────────┐
│                    planner_params                      │
├────────────────┬──────────────┬───────────────────────┤
│ Колонка        │ Тип          │ Ограничения           │
├────────────────┼──────────────┼───────────────────────┤
│ id             │ BIGINT       │ PK, AUTO_INCREMENT    │
│ user_id        │ BIGINT       │ NOT NULL, UNIQUE      │
│ initial_capital│ DECIMAL(18,2)│ NOT NULL              │
│ monthly_savings│ DECIMAL(18,2)│ NOT NULL              │
│ expected_return│ DECIMAL(8,4) │ NOT NULL              │
│ horizon_years  │ INT          │ NOT NULL              │
│ created_at     │ TIMESTAMP    │ DEFAULT CURRENT_TIME  │
│ updated_at     │ TIMESTAMP    │ DEFAULT CURRENT_TIME  │
└────────────────┴──────────────┴───────────────────────┘

Индексы:
- PRIMARY KEY (id)
- idx_planner_params_user_id UNIQUE (user_id)
```

**Зачем каждое поле:**

| Поле | Зачем | Пример значения |
|------|-------|-----------------|
| `id` | Уникальный идентификатор записи. Нужен для JPA (@Id). | 1, 2, 3... |
| `user_id` | Связь с пользователем из Auth Service. UNIQUE — один план на юзера. | 42 |
| `initial_capital` | Сколько денег у пользователя сейчас. Отправная точка расчёта. | 1000000.00 |
| `monthly_savings` | Сколько пользователь планирует откладывать каждый месяц. | 50000.00 |
| `expected_return` | Ожидаемая годовая доходность портфеля (в процентах). | 10.0000 |
| `horizon_years` | На сколько лет вперёд строить прогноз. | 10 |
| `created_at` | Когда параметры были впервые сохранены. Не обновляется при PUT. | 2026-03-14 15:30:00 |
| `updated_at` | Когда параметры были обновлены последний раз. | 2026-03-14 16:45:00 |

**Зачем UNIQUE на `user_id`:**
- Бизнес-правило: один активный план на пользователя (MVP)
- Защита на уровне БД: даже если код допустит дубликат, БД откажет
- Оптимизация: `findByUserId` использует уникальный индекс → O(log n) поиск

---

### 6.2 Liquibase-миграция

**Файл:** `001-create-planner-params-table.yaml`

```yaml
databaseChangeLog:
  - changeSet:
      id: 001-create-planner-params-table    # Уникальный ID миграции
      author: finance-app                     # Кто создал
      changes:
        - createTable:
            tableName: planner_params
            columns:
              # ... определение колонок (см. выше)
        - createIndex:
            indexName: idx_planner_params_user_id
            tableName: planner_params
            unique: true                      # UNIQUE индекс
            columns:
              - column:
                  name: user_id
```

**Что Liquibase делает при старте приложения:**

1. Проверяет таблицу `databasechangelog` (создаёт при первом запуске)
2. Читает `db.changelog-master.yaml` → находит ссылку на `001-...yaml`
3. Проверяет: changeSet `001-create-planner-params-table` уже применён?
4. Если нет → выполняет `CREATE TABLE` и `CREATE INDEX`, записывает в `databasechangelog`
5. Если да → пропускает (идемпотентность)

**Аналогия из QA:** Liquibase — как миграции в тестовых фреймворках. Например, в Allure: перед запуском тестов подготавливается окружение. Если окружение уже готово — подготовка пропускается.

**Связь с JPA:** `application.yml` содержит `ddl-auto: validate` — Hibernate НЕ создаёт таблицы сам, а только ПРОВЕРЯЕТ, что Entity соответствует существующей схеме. Если Liquibase не создала таблицу, а Hibernate пытается validate → ошибка при старте.

---

## 7. Тесты

### 7.1 Обзор тестового класса

**Файл:** `ProjectionCalculationServiceTest.java`
**Фреймворки:** JUnit 5 + AssertJ
**Spring-контекст:** НЕ нужен (сервис создаётся напрямую)

```java
class ProjectionCalculationServiceTest {
    // Не нужны @SpringBootTest, @MockBean, @Autowired
    // ProjectionCalculationService — чистая функция, тестируем напрямую
    private final ProjectionCalculationService service = new ProjectionCalculationService();
}
```

### 7.2 Подробно по каждому тесту

#### Тест 1: Только начальный капитал (compound growth)

```java
@Test
@DisplayName("1M₽ initial, 0 monthly, 10% annual, 10 years → ~2,707,041₽")
void calculate_initialCapitalOnly_compoundMonthly()
```

| Параметр | Значение |
|----------|----------|
| initialCapital | 1 000 000₽ |
| monthlySavings | 0₽ |
| expectedReturn | 10% |
| horizonYears | 10 |

**Контрольное значение:** ~2 707 041₽

**Откуда это число:** `FV = 1 000 000 × (1 + 0.10/12)^120 = 1 000 000 × 2.707041... ≈ 2 707 041₽`

**Что проверяется:**
- `finalCapital ≈ 2 707 041 (±100₽)`
- `totalContributions = 0.00` (пополнений не было)
- `totalReturn ≈ 1 707 041` (весь рост — от процентов)
- `yearlyData.size() = 10`
- Первый год: `capitalStart = 1 000 000.00`, `contributions = 0.00`

---

#### Тест 2: Только ежемесячные пополнения (FV annuity)

```java
@Test
@DisplayName("0₽ initial, 100K₽/month, 10% annual, 10 years → ~20,484,504₽")
void calculate_monthlySavingsOnly_compoundMonthly()
```

| Параметр | Значение |
|----------|----------|
| initialCapital | 0₽ |
| monthlySavings | 100 000₽ |
| expectedReturn | 10% |
| horizonYears | 10 |

**Контрольное значение:** ~20 484 504₽

**Откуда:** `FV = 100 000 × [((1 + 0.10/12)^120 - 1) / (0.10/12)] ≈ 20 484 504₽`

**Что проверяется:**
- `finalCapital ≈ 20 484 504 (±100₽)`
- `totalContributions = 12 000 000.00` (100K × 12 × 10)
- `yearlyData.size() = 10`

**Внимание:** Без начального капитала финальная сумма — 20.5M₽, из которых 12M₽ — чистые пополнения, а 8.5M₽ — инвестиционный доход. Сложный процент удвоил "стоимость" пополнений!

---

#### Тест 3: Горизонт 0 — граничный случай

```java
@Test
@DisplayName("Horizon 0 → empty list, finalCapital = initialCapital")
void calculate_zeroHorizon_returnsInitialCapital()
```

| Параметр | Значение |
|----------|----------|
| initialCapital | 500 000₽ |
| monthlySavings | 50 000₽ |
| expectedReturn | 12% |
| horizonYears | **0** |

**Что проверяется:**
- `finalCapital = 500 000.00` (начальный капитал без изменений)
- `totalContributions = 0.00`
- `totalReturn = 0.00`
- `yearlyData` — пустой список

**Зачем нужен этот тест:** Фронтенд-ползунок "горизонт" может стоять на 0. Сервис не должен падать с ошибкой или деление на ноль — он должен вернуть "ничего не произошло".

---

#### Тест 4: Комбинированный (капитал + пополнения)

```java
@Test
@DisplayName("Combined: 500K initial + 50K/month, 8% annual, 5 years")
void calculate_combinedCapitalAndSavings()
```

| Параметр | Значение |
|----------|----------|
| initialCapital | 500 000₽ |
| monthlySavings | 50 000₽ |
| expectedReturn | 8% |
| horizonYears | 5 |

**Что проверяется:**
- `finalCapital > totalInvested` (500K + 50K × 60 = 3.5M₽ — вложено, финал должен быть больше)
- `totalContributions = 3 000 000.00`
- `totalReturn > 0` (инвестиционный доход положительный)
- `yearlyData.size() = 5`
- **Монотонность:** `capitalEnd[year N] > capitalEnd[year N-1]` (каждый год — рост)

**Зачем проверка монотонности:** Если формула содержит ошибку (например, не добавляет пополнения), капитал может неожиданно "просесть" в каком-то году. Проверка "каждый год больше предыдущего" ловит такие баги.

---

#### Тест 5: Нулевая доходность (0%)

```java
@Test
@DisplayName("Zero return → capital grows only by contributions")
void calculate_zeroReturn_onlyContributions()
```

| Параметр | Значение |
|----------|----------|
| initialCapital | 100 000₽ |
| monthlySavings | 10 000₽ |
| expectedReturn | **0%** |
| horizonYears | 3 |

**Ожидаемый результат:**
```
finalCapital = 100 000 + (10 000 × 36) = 460 000₽
totalReturn = 0.00₽ (нет процентов)
```

**Зачем нужен этот тест:**
- Проверяет, что при `monthlyRate = 0` формула не ломается (умножение на 0)
- Проверяет, что `totalReturn = 0` (нет "паразитного" дохода из-за ошибок округления)
- Проверяет базовый кейс: "копилка без процентов"

---

### 7.3 Как проверить математическую корректность

**Способ 1: Google Sheets / Excel**

```
Ячейка A1: 1000000 (начальный капитал)
Ячейка B1: 50000 (ежемесячные пополнения)
Ячейка C1: =10/100/12 (месячная ставка)

Ячейка A2: =A1*(1+$C$1)+$B$1  ← Капитал после 1 месяца
Перетащить A2 на 120 строк вниз (10 лет × 12 месяцев)

Ячейка A121 = итоговый капитал
```

**Способ 2: Формула FV в Excel**
```
=FV(10%/12, 120, -50000, -1000000, 0)
```
Знак минус для PV и PMT — convention Excel (расход = отрицательный).

**Способ 3: Python**
```python
capital = 1_000_000
monthly_rate = 0.10 / 12
for month in range(120):
    capital = capital * (1 + monthly_rate) + 50_000
print(f"Final: {capital:,.2f}")
```

**Допуск ±100₽:** BigDecimal с CALC_SCALE=10 даёт промежуточные округления, которые могут отличаться от Excel (15 значащих цифр double) на несколько рублей. Допуск 100₽ покрывает эту разницу.

---

## 8. Конфигурация

### 8.1 application.yml — каждый параметр

```yaml
# === Общие настройки (все профили) ===

server:
  port: 8083           # Порт HTTP. Planner = 8083 (auth=8081, portfolio=8082, planner=8083)

spring:
  application:
    name: planner-service   # Имя сервиса. Используется в логах, Eureka, Actuator

  jpa:
    hibernate:
      ddl-auto: validate    # VALIDATE = не создавай/не удаляй таблицы,
                            # только проверь, что Entity соответствует схеме БД.
                            # Если не соответствует → ошибка при старте.
                            # Создание таблиц — работа Liquibase, не Hibernate.

    show-sql: false         # По умолчанию SQL не показывается в логах
                            # (переопределяется в профиле local)

    open-in-view: false     # По умолчанию Spring держит JPA Session открытой
                            # на всё время HTTP-запроса (включая отрисовку view).
                            # Это позволяет lazy loading в контроллере,
                            # но считается антипаттерном — может вызвать
                            # неожиданные SQL-запросы. Отключаем.

  liquibase:
    change-log: classpath:db/changelog/db.changelog-master.yaml
                            # Путь к master-changelog. Liquibase читает его
                            # при старте и применяет все changeSets по порядку.

# === Actuator (мониторинг) ===
management:
  endpoints:
    web:
      exposure:
        include: health,info,prometheus
                            # Какие эндпоинты доступны через HTTP:
                            # /actuator/health — статус сервиса (UP/DOWN)
                            # /actuator/info — метаинформация (version, build)
                            # /actuator/prometheus — метрики для Prometheus

  endpoint:
    health:
      show-details: always  # Показывать детали здоровья (db, diskSpace)
                            # а не только общий статус UP/DOWN
```

**Профиль `local`:**
```yaml
spring:
  datasource:
    url: jdbc:postgresql://localhost:5443/planner_db
                            # Подключение к БД на хосте (порт 5443 проброшен из Docker)
    username: ${DB_USERNAME:postgres}
                            # Берёт из переменной окружения DB_USERNAME,
                            # если не задана — использует "postgres"
    password: ${DB_PASSWORD:postgres}
  jpa:
    show-sql: true          # В development режиме показываем SQL для дебага
```

**Профиль `docker`:**
```yaml
spring:
  datasource:
    url: jdbc:postgresql://planner-db:5432/planner_db
                            # Внутри Docker-сети контейнеры обращаются
                            # друг к другу по имени сервиса (planner-db).
                            # Порт — стандартный PostgreSQL 5432 (не проброшенный 5443).
```

**Профиль `test`:**
```yaml
spring:
  datasource:
    url: jdbc:h2:mem:planner_test_db;DB_CLOSE_DELAY=-1
                            # H2 — in-memory БД. Создаётся при старте теста,
                            # уничтожается при завершении.
                            # DB_CLOSE_DELAY=-1 — не закрывать БД пока JVM работает
                            # (иначе может закрыться между тестами).
    driver-class-name: org.h2.Driver
  jpa:
    hibernate:
      ddl-auto: none        # Даже в тестах Hibernate НЕ создаёт схему.
                            # Liquibase всё ещё применяет миграции.
    database-platform: org.hibernate.dialect.H2Dialect
                            # Подсказка Hibernate: используй SQL-синтаксис H2
                            # (отличается от PostgreSQL в некоторых деталях)
```

---

### 8.2 Dockerfile — каждый слой

```dockerfile
# ── Этап 1: Сборка (build stage) ──
FROM eclipse-temurin:21-jdk-alpine AS build
# eclipse-temurin — официальный образ Java от Adoptium.
# 21-jdk-alpine — Java 21 Development Kit на Alpine Linux (минимальный размер).
# JDK нужен для КОМПИЛЯЦИИ (javac), но не для запуска.
# AS build — даём имя этому этапу, чтобы ссылаться из следующего.

WORKDIR /app
# Рабочая директория внутри контейнера.

COPY ../../gradlew .
COPY ../../gradle gradle
COPY ../../build.gradle.kts .
COPY ../../settings.gradle.kts .
COPY services/planner-service services/planner-service
# Копируем только необходимые файлы:
# - Gradle wrapper (для запуска сборки)
# - Корневые build-файлы (содержат общие настройки для всех сервисов)
# - Только папку planner-service (не весь проект)

RUN chmod +x gradlew && ./gradlew :services:planner-service:bootJar --no-daemon
# chmod +x — делаем gradlew исполняемым
# :services:planner-service:bootJar — собираем "fat JAR" (JAR с зависимостями)
# --no-daemon — не запускаем Gradle daemon (в Docker он не нужен)

# ── Этап 2: Запуск (runtime stage) ──
FROM eclipse-temurin:21-jre-alpine
# JRE (не JDK!) — только runtime, без компилятора.
# Размер: JRE-alpine ~170MB, JDK-alpine ~380MB. Экономия ~210MB.

WORKDIR /app

COPY --from=build /app/services/planner-service/build/libs/*.jar app.jar
# Берём собранный JAR из build-стадии (build stage).
# *.jar — единственный JAR в каталоге (planner-service-0.1.0-SNAPSHOT.jar).

EXPOSE 8083
# Декларация порта. Docker не открывает его автоматически,
# но Docker Compose и Kubernetes используют эту информацию.

ENTRYPOINT ["java", "-jar", "app.jar"]
# Команда запуска. Профиль передаётся через переменные окружения:
# SPRING_PROFILES_ACTIVE=docker
```

**Зачем multi-stage build:**
- Build-стадия содержит JDK (тяжёлый), исходники, Gradle — всё это НЕ нужно в runtime
- Runtime-стадия содержит только JRE + один JAR-файл
- Результат: ~200MB вместо ~500MB

---

### 8.3 build.gradle.kts — каждая зависимость

```kotlin
dependencies {
    // ── Основные зависимости (implementation) ──

    implementation("org.springframework.boot:spring-boot-starter-web")
    // Включает: Tomcat (веб-сервер), Spring MVC, Jackson (JSON).
    // Без неё нет HTTP-эндпоинтов. Это основа REST API.

    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    // Включает: Hibernate (ORM), Spring Data JPA (репозитории).
    // Позволяет описывать таблицы как @Entity и использовать JpaRepository.
    // Автоматически генерирует SQL из имён методов (findByUserId).

    implementation("org.springframework.boot:spring-boot-starter-validation")
    // Включает: Hibernate Validator (реализация Jakarta Validation).
    // Позволяет использовать @NotNull, @Min, @Max, @DecimalMin и т.д.
    // Без неё @Valid в контроллере НЕ будет работать (аннотации игнорируются).

    implementation("org.liquibase:liquibase-core")
    // Управление миграциями БД. При старте читает changelog и создаёт/обновляет таблицы.
    // Гарантирует, что схема БД всегда соответствует коду.

    // ── Runtime-зависимости (не нужны при компиляции) ──

    runtimeOnly("org.postgresql:postgresql")
    // JDBC-драйвер для PostgreSQL. Нужен только при ЗАПУСКЕ (не при компиляции).
    // Spring Boot автоматически находит этот драйвер и подключается к БД.

    runtimeOnly("io.micrometer:micrometer-registry-prometheus")
    // Экспорт метрик в формате Prometheus (через /actuator/prometheus).
    // Prometheus периодически scrape'ит этот эндпоинт и сохраняет метрики.
    // Grafana визуализирует метрики из Prometheus.

    // ── Тестовые зависимости ──

    testRuntimeOnly("com.h2database:h2")
    // In-memory БД для тестов. При запуске тестов вместо PostgreSQL
    // используется H2 (быстрее, не требует внешнюю БД).
    // testRuntimeOnly = нужна только при ЗАПУСКЕ тестов (не при компиляции).
}
```

**Что НЕ подключено (и почему):**

| Зависимость | Почему не нужна |
|-------------|----------------|
| `spring-boot-starter-security` | Нет аутентификации — доверяем X-User-Id от Gateway |
| `spring-kafka` | Нет Kafka-взаимодействия — stateless сервис |
| `spring-cloud-starter-gateway` | Это не Gateway, а downstream-сервис |
| `mockito` / `spring-boot-starter-test` | Подключены в корневом build.gradle.kts через `subprojects` |

---

## 9. Как Planner Service взаимодействует с другими сервисами

### 9.1 Получение userId

```
Браузер                API Gateway (8080)           Planner Service (8083)
   │                        │                              │
   │  POST /api/v1/planner  │                              │
   │  Authorization: Bearer │                              │
   │  eyJhbGciOiJIUz...     │                              │
   │───────────────────────>│                              │
   │                        │                              │
   │                        │ 1. Извлечь JWT из заголовка  │
   │                        │ 2. Декодировать payload      │
   │                        │ 3. Найти userId в claims     │
   │                        │ 4. Добавить заголовок:       │
   │                        │    X-User-Id: 42             │
   │                        │                              │
   │                        │  POST /api/v1/planner        │
   │                        │  X-User-Id: 42               │
   │                        │─────────────────────────────>│
   │                        │                              │
   │                        │                              │ 5. Читает X-User-Id
   │                        │                              │    из @RequestHeader
   │                        │                              │
   │                        │         200 OK               │
   │                        │<─────────────────────────────│
   │         200 OK         │                              │
   │<───────────────────────│                              │
```

**Почему Planner Service доверяет X-User-Id:** Потому что API Gateway — единственная точка входа. Прямые запросы к Planner Service (минуя Gateway) невозможны в production (закрыто файрволом). В development — возможны, но это допустимо для MVP.

**Безопасность:** В production стоит добавить проверку, что запрос пришёл от Gateway (например, shared secret или mTLS). Но для MVP — overhead.

---

### 9.2 Маршрутизация в API Gateway

В `application.yml` API Gateway:
```yaml
spring:
  cloud:
    gateway:
      routes:
        - id: planner-service
          uri: http://planner-service:8083    # Docker-сеть (профиль docker)
          predicates:
            - Path=/api/v1/planner/**         # Все запросы /api/v1/planner/* → Planner
```

Gateway пропускает запрос "как есть" (path, body, query params), добавляя только `X-User-Id`.

---

### 9.3 Связь с Portfolio Service

**Текущее состояние (MVP):** Planner Service **никак не связан** с Portfolio Service. Начальный капитал вводится пользователем вручную.

**Почему:** Planner Service — инструмент "что если". Пользователь может:
- Ввести реальный капитал (узнав его из Portfolio)
- Ввести гипотетическое значение для моделирования

**Будущая интеграция (после MVP):**
```
Фронтенд:
┌─────────────────────────────────────────────┐
│  Начальный капитал: [1 500 000₽]  [📋 Из портфеля]  │
│                                                       │
│  При нажатии "Из портфеля":                          │
│  1. Frontend → GET /api/v1/portfolio/summary          │
│  2. Получает totalValue = 1 500 000₽                 │
│  3. Подставляет в поле "Начальный капитал"            │
└─────────────────────────────────────────────┘
```

Planner Service **сам** не вызывает Portfolio Service. Это делает фронтенд, подставляя значение в запрос к Planner.

---

### 9.4 Кто может вызывать Planner Service

| Кто вызывает | Какой эндпоинт | Зачем |
|--------------|---------------|-------|
| **Фронтенд** (через Gateway) | `PUT /params` | Сохранить параметры планирования |
| **Фронтенд** (через Gateway) | `GET /params` | Загрузить сохранённые параметры |
| **Фронтенд** (через Gateway) | `POST /calculate` | Мгновенный расчёт при движении ползунков |
| **Фронтенд** (через Gateway) | `GET /projection` | Показать прогноз на дашборде |
| **Networth Service** (будущее) | `GET /projection` | Получить прогноз для сводного отчёта |
| **Prometheus** | `/actuator/prometheus` | Сбор метрик для мониторинга |

---

### 9.5 Полная карта портов и подключений Planner Service

```
┌──────────────────────────────────────────────┐
│            Docker Compose Network             │
│                                              │
│  ┌──────────────┐    ┌──────────────────┐   │
│  │  API Gateway  │───>│ Planner Service  │   │
│  │  :8080        │    │ :8083            │   │
│  └──────────────┘    └────────┬─────────┘   │
│                               │              │
│                       ┌───────▼────────┐    │
│                       │  planner-db    │    │
│                       │  PostgreSQL    │    │
│                       │  :5432 (int)   │    │
│                       │  :5443 (ext)   │    │
│                       └────────────────┘    │
│                                              │
│  ┌──────────────┐                            │
│  │  Prometheus   │───> :8083/actuator/prom.  │
│  │  :9090        │                            │
│  └──────────────┘                            │
└──────────────────────────────────────────────┘

Внешний доступ (с хоста):
  - http://localhost:8080/api/v1/planner/** (через Gateway)
  - http://localhost:8083/api/v1/planner/** (напрямую, для dev)
  - psql -h localhost -p 5443 (прямой доступ к БД)
```
