# 005b. Market Data Service — Deep Dive

**Дата:** 2026-03-11
**Шаг плана:** Phase 2 — Market Data Service (сбор рыночных данных)
**Время работы агента:** ~25 минут
**Результат:** 14 файлов создано, 3 обновлено, 21 тест — все зелёные

---

## 1. Пошаговая хронология реализации

### Шаг 1. Анализ документации и существующей инфраструктуры

Прежде чем писать код, были изучены три ключевых документа:

1. **`docs/architecture/architecture-overview.md`** (разделы 3.6 и 4)
   - Определяет Market Data Service как stateless-сервис на порту 8085
   - Указывает три Kafka-топика: `market-data.quotes`, `market-data.instruments`, `market-data.currencies`
   - Содержит точный JSON-формат для каждого сообщения
   - Описывает расписание: котировки каждые 30 минут, инструменты и валюты раз в сутки

2. **`docs/analytics/financial-data-apis-research-ru.md`**
   - MOEX ISS API: эндпоинты, формат ответа (блоки `columns`/`data`), параметры оптимизации
   - ЦБ РФ API: эндпоинт `XML_daily.asp`, кодировка Windows-1251, формат XML с элементами `<Valute>`
   - Оба API бесплатные и не требуют аутентификации

3. **`docs/guides/implementation_plan.md`**
   - Market Data Service — Фаза 2, идёт после Auth Service + API Gateway
   - Ключевые deliverables: MOEX/CBR клиенты, Kafka Producer, Scheduler, тесты парсинга

**Результат:** Сформировано полное представление о том, что должен делать сервис и какие API использовать.

### Шаг 2. Анализ существующего скелета

Был исследован уже существующий скелет сервиса:

```
services/market-data-service/
├── build.gradle.kts          ← 3 зависимости (web, webflux, kafka)
├── Dockerfile                ← Двухстадийная сборка (готов)
├── src/main/java/.../
│   ├── MarketDataServiceApplication.java  ← @SpringBootApplication (минимальный)
│   ├── client/.gitkeep       ← Пустой placeholder
│   ├── config/.gitkeep
│   ├── dto/.gitkeep
│   ├── kafka/.gitkeep
│   └── scheduler/.gitkeep
└── src/main/resources/
    └── application.yml       ← Порт 8085 + базовая Kafka-конфигурация
```

**Ключевые находки:**
- Dockerfile полностью готов, менять не нужно
- `build.gradle.kts` уже содержит `spring-boot-starter-webflux` и `spring-kafka`
- `application.yml` содержит только минимум — порт и Kafka bootstrap-servers
- Все пакеты — пустые placeholders с `.gitkeep`
- Kafka-топики уже созданы в `infrastructure/kafka/create-topics.sh`

**Также изучены:**
- Auth Service (как эталон конвенций: тесты, DTO, конфигурация)
- Корневой `build.gradle.kts` (общие зависимости: actuator, lombok, spring-boot-starter-test)
- `docker-compose.yml` (Kafka на `kafka:29092` внутри Docker, `localhost:9092` снаружи)

### Шаг 3. Планирование архитектуры

Был разработан план реализации из 6 последовательных задач:

```
Task 1: build.gradle.kts + application.yml + @EnableScheduling
    ↓
Task 2: DTOs (QuoteMessage, InstrumentMessage, CurrencyRateMessage)
    ↓
Task 3: Config (WebClientConfig, MarketDataProperties)
    ↓
Task 4: API Clients (MoexApiClient, CbrApiClient)
    ↓
Task 5: Kafka Producer + Scheduler
    ↓
Task 6: Health Indicator + Unit Tests
```

**Почему такой порядок:** Каждая задача зависит от предыдущей. DTOs не зависят ни от чего. Клиенты зависят от DTOs и WebClient. Scheduler зависит от клиентов и продюсера. Тесты зависят от всего.

### Шаг 4. Обновление конфигурации (Task 1)

**build.gradle.kts** — добавлена одна зависимость:

```kotlin
runtimeOnly("io.micrometer:micrometer-registry-prometheus")
```

**Зачем:** Prometheus-метрики для мониторинга. Без этой зависимости endpoint `/actuator/prometheus` возвращает 404. Такая же проблема уже встречалась при реализации API Gateway.

**application.yml** — полная замена содержимого. Добавлены:
- URL для MOEX ISS и ЦБ РФ
- Названия трёх Kafka-топиков
- Cron-выражения для трёх расписаний
- Список тикеров по умолчанию (10 blue chips)
- Три профиля: local, docker, test
- Actuator endpoints

**MarketDataServiceApplication.java** — добавлена аннотация `@EnableScheduling`:

```java
@SpringBootApplication
@EnableScheduling  // ← Добавлено
public class MarketDataServiceApplication { ... }
```

**Зачем `@EnableScheduling`:** Без этой аннотации Spring не сканирует методы с `@Scheduled`. Сервис запустится, но ни один scheduler-метод никогда не вызовется. Аналогия из QA: это как забыть включить test runner в CI — тесты существуют, но не запускаются.

**Команда:** Изменения в 3 файлах одновременно через Edit/Write инструменты.

### Шаг 5. Создание DTOs (Task 2)

Созданы три DTO-класса — по одному на каждый Kafka-топик:

| DTO | Топик | Ключ | Поля |
|-----|-------|------|------|
| `QuoteMessage` | `market-data.quotes` | ticker | ticker, board, price, previousClose, change, changePercent, volume, timestamp |
| `InstrumentMessage` | `market-data.instruments` | ticker | ticker, shortName, fullName, type, board, currency, lotSize, faceValue |
| `CurrencyRateMessage` | `market-data.currencies` | pair | pair, rate, date, source |

Все DTO используют стандартный набор Lombok-аннотаций:
```java
@Data                 // геттеры/сеттеры/toString/equals/hashCode
@NoArgsConstructor    // пустой конструктор (нужен для десериализации)
@AllArgsConstructor   // конструктор со всеми полями
@Builder              // паттерн Builder для удобного создания
```

**Важное решение:** Использовать `BigDecimal` для всех денежных значений (price, rate и т.д.), а не `double`. Причина — `double` теряет точность при десятичных дробях (например, `0.1 + 0.2 != 0.3`). В финансовых приложениях это критично. `BigDecimal` гарантирует точные вычисления.

### Шаг 6. Создание конфигурационных классов (Task 3)

**WebClientConfig.java** — два бина WebClient:
1. `moexWebClient` — baseUrl из `market-data.moex.base-url`, буфер 2 МБ
2. `cbrWebClient` — baseUrl из `market-data.cbr.url`, буфер 512 КБ

**MarketDataProperties.java** — `@ConfigurationProperties(prefix = "market-data")`:

```java
@ConfigurationProperties(prefix = "market-data")
public class MarketDataProperties {
    private Moex moex;
    private Cbr cbr;
    private Topics topics;
    private Schedule schedule;
    private List<String> tickers;
    // вложенные static классы...
}
```

**Зачем `@ConfigurationProperties`:** Это типобезопасная альтернатива разрозненным `@Value` аннотациям. Вместо `@Value("${market-data.topics.quotes}")` в каждом классе, вся конфигурация собирается в один объект. Преимущества: IDE автодополнение, валидация на старте, один источник правды. Аналогия из QA: это как Page Object — все локаторы страницы в одном месте, а не разбросаны по тестам.

### Шаг 7. Создание API-клиентов (Task 4)

**MoexApiClient.java** — самый сложный класс в сервисе (250 строк):

Основная сложность — формат ответа MOEX ISS. API возвращает JSON НЕ в привычном формате `{key: value}`, а в табличном формате с разделёнными колонками и данными:

```json
{
  "securities": {
    "columns": ["SECID", "SHORTNAME", "PREVPRICE"],
    "data": [
      ["SBER", "Сбербанк", 283.20],
      ["GAZP", "ГАЗПРОМ ао", 150.10]
    ]
  }
}
```

Jackson не может автоматически десериализовать это в обычный POJO. Поэтому был создан универсальный парсер `parseBlock()`, который конвертирует `columns + data` в `List<Map<String, Object>>`.

**CbrApiClient.java** — клиент для ЦБ РФ (112 строк):

Главная сложность — ЦБ возвращает XML в кодировке **Windows-1251**, а не UTF-8. Если просто получить ответ как `String`, символы кириллицы будут повреждены. Решение: получаем как `byte[]` и конвертируем вручную через `Charset.forName("Windows-1251")`.

Вторая сложность — десятичный разделитель. ЦБ использует **запятую** (`88,7520`), а Java ожидает **точку** (`88.7520`). Перед созданием `BigDecimal` нужен `replace(",", ".")`.

### Шаг 8. Создание Kafka Producer и Scheduler (Task 5)

**MarketDataProducer.java** — три метода send для каждого типа сообщений.

**MarketDataScheduler.java** — оркестрация: три `@Scheduled` метода:

```
updateQuotes()      → MoexApiClient.fetchQuotes()      → MarketDataProducer.sendQuote()
updateInstruments() → MoexApiClient.fetchInstruments()  → MarketDataProducer.sendInstrument()
updateCurrencies()  → CbrApiClient.fetchCurrencyRates() → MarketDataProducer.sendCurrencyRate()
```

Каждый метод оборачивает вызов в `try-catch`, чтобы ошибка одного scheduler-а не влияла на другие. `AtomicReference<LocalDateTime>` хранит время последнего успешного обновления для health-индикатора.

### Шаг 9. Создание Health Indicator (Task 6, часть 1)

**MarketDataHealthIndicator.java** — реализует `HealthIndicator` из Spring Boot Actuator:

- `UP` — котировки обновлялись менее 2 часов назад
- `UNKNOWN` — котировки ещё ни разу не загружались (сервис только запустился)
- `DOWN` — котировки не обновлялись более 2 часов

Для каждого типа данных показывает `lastUpdate` timestamp.

### Шаг 10. Создание unit-тестов (Task 6, часть 2)

Были созданы 4 тестовых класса:

| Тестовый класс | Тестов | Что тестирует |
|----------------|--------|---------------|
| `MoexApiClientTest` | 8 | Парсинг JSON MOEX ISS, фильтрация тикеров, null-значения, ошибки API, parseBlock() |
| `CbrApiClientTest` | 6 | Парсинг XML ЦБ, фильтрация валют, запятая как разделитель, дата, номинал, ошибки |
| `MarketDataProducerTest` | 3 | Отправка в правильный топик с правильным ключом |
| `MarketDataSchedulerTest` | 4 | Оркестрация client→producer, обновление timestamps, поведение при ошибке |

Особенность тестов WebClient — цепочка из 4 mock-объектов:

```
WebClient → RequestHeadersUriSpec → RequestHeadersSpec → ResponseSpec → Mono
```

Все стабы в `@BeforeEach` помечены `lenient()`, потому что в тестах на ошибки часть цепочки не вызывается (как было в API Gateway — `UnnecessaryStubbingException`).

### Шаг 11. Сборка и запуск тестов

```bash
./gradlew :services:market-data-service:build
```

**Результат:** `BUILD SUCCESSFUL in 3s`. Все 21 тест прошли с первого раза.

Детализация по тестовым классам (из XML-отчётов):
- `MoexApiClientTest` — 8 tests, 0 failures, 0.025s
- `CbrApiClientTest` — 6 tests, 0 failures, 0.586s
- `MarketDataProducerTest` — 3 tests, 0 failures, 0.098s
- `MarketDataSchedulerTest` — 4 tests, 0 failures, 0.035s

**Факт:** Это единственный сервис в проекте, который собрался с первого раза без единой ошибки. Auth Service потребовал 4+ итерации (SecurityConfig, JwtFilter), API Gateway — 3 итерации (два конструктора JwtUtil, lenient() в тестах, prometheus). Market Data Service — 0 итераций исправлений. Причина: опыт предыдущих шагов (особенно lenient() для WebClient mock-цепочек и micrometer-registry-prometheus для Actuator).

### Шаг 12. Верификация запуска

Сервис запущен с test-профилем (без Kafka и без schedulers):

```bash
java -jar services/market-data-service/build/libs/market-data-service-0.1.0-SNAPSHOT.jar \
     --spring.profiles.active=test
```

**Результат:** Сервис стартовал на порту 8085.

Проверены endpoints:
- `GET /actuator/health` → `{"status":"UP"}` (HTTP 200)
- `GET /actuator/prometheus` → метрики в формате Prometheus (HTTP 200)

**Замечание о health:** Ожидался статус `UNKNOWN` (котировки ещё не загружались), но `/actuator/health` показал `UP`. Это потому что `management.endpoint.health.show-details=when-authorized` — без авторизации детали (включая кастомные статусы) не показываются. Общий агрегированный статус Spring отображает как `UP`.

### Шаг 13. Очистка placeholder-файлов

Удалены все `.gitkeep` файлы из директорий `client/`, `config/`, `dto/`, `kafka/`, `scheduler/` — они больше не нужны, потому что в этих директориях появились реальные Java-файлы.

### Шаг 14. Обновление MEMORY.md

Обновлён файл памяти агента:
- Добавлен статус: "Market Data Service completed (2026-03-10)"
- Добавлена секция "Market Data Service Details" с ключевыми деталями для будущих сессий

---

## 2. Проблемы и их решения

### Проблема: Отсутствие проблем (!)

В этой сессии **не было ни одной ошибки компиляции или запуска**. Это необычно — предыдущие сервисы требовали множество итераций:

| Сервис | Количество итераций исправлений | Основные проблемы |
|--------|--------------------------------|-------------------|
| Auth Service | 4+ | 403 vs 401, SecurityConfig, два конструктора в filter |
| API Gateway | 3 | Два конструктора JwtUtil, UnnecessaryStubbingException, Prometheus 404 |
| **Market Data Service** | **0** | Ни одной |

**Причины успеха с первого раза:**

1. **Опыт с lenient():** В API Gateway столкнулись с `UnnecessaryStubbingException` при мокировании WebClient цепочки в `@BeforeEach`. Урок усвоен — все общие стабы сразу помечены `lenient()`.

2. **Опыт с Prometheus:** В API Gateway `/actuator/prometheus` возвращал 404 — забыли `micrometer-registry-prometheus`. Здесь зависимость добавлена сразу в первом шаге.

3. **Опыт с конструкторами:** В API Gateway JwtUtil имел два конструктора → Spring не мог определить какой использовать. Здесь все компоненты имеют строго один конструктор (через `@RequiredArgsConstructor`).

4. **Отсутствие Spring Security:** Auth Service и API Gateway включают Spring Security с её сложной конфигурацией. Market Data Service — чисто backend-сервис без аутентификации, что убирает целый класс проблем.

5. **Отсутствие базы данных:** Нет JPA, нет Liquibase, нет миграций, нет тестового H2 — меньше точек отказа.

### Потенциальные проблемы (предотвращены на этапе проектирования)

#### 2.1. Windows-1251 кодировка ЦБ РФ

**Проблема (предотвращена):** ЦБ РФ отдаёт XML в кодировке Windows-1251. Если получить ответ как `String` через WebClient, символы кириллицы будут искажены (mojibake), потому что WebClient по умолчанию декодирует как UTF-8.

**Решение:** Получаем ответ как `byte[]` (сырые байты без декодирования), затем конвертируем вручную:

```java
byte[] xmlBytes = cbrWebClient.get()
        .retrieve()
        .bodyToMono(byte[].class)  // НЕ String.class!
        .block();

String xml = new String(xmlBytes, Charset.forName("Windows-1251"));
```

**Аналогия из QA:** Это как тестирование файлового импорта — нельзя предполагать кодировку, нужно явно указать. Если тест читает CSV в неправильной кодировке, кириллические данные будут мусором.

#### 2.2. Запятая как десятичный разделитель

**Проблема (предотвращена):** ЦБ использует запятую (`88,7520`), а Java `BigDecimal` ожидает точку (`88.7520`).

**Решение:** `getTextContent(valute, "Value").replace(",", ".")`

#### 2.3. Номинал валюты

**Проблема (предотвращена):** ЦБ указывает курс не всегда за 1 единицу валюты. Например, японская иена: `Nominal=100`, `Value=59.3470`. Это значит 59.35 рублей за **100** иен, а не за 1.

**Решение:** Делим Value на Nominal: `rate = value.divide(BigDecimal.valueOf(nominal), 4, RoundingMode.HALF_UP)`

#### 2.4. MOEX ISS возвращает null для неактивных инструментов

**Проблема (предотвращена):** На доске TQBR сотни инструментов, но не все торгуются каждый день. Для неактивных `LAST` = `null`.

**Решение:** Фильтр `.filter(row -> row.get("LAST") != null)` пропускает инструменты без текущей цены.

#### 2.5. Scheduler не отключается в тестах

**Проблема (предотвращена):** Если scheduler работает во время тестов, он может попытаться обратиться к MOEX API — тесты станут нестабильными (зависимость от внешнего API).

**Решение:** В test-профиле cron-выражения установлены в `"-"` — стандартный способ отключить `@Scheduled` в Spring Boot:

```yaml
# test profile
market-data:
  schedule:
    quotes-cron: "-"      # отключить
    instruments-cron: "-"
    currencies-cron: "-"
```

---

## 3. Из чего состоит Market Data Service — полная структура

### 3.1. Общая диаграмма классов

```
MarketDataServiceApplication
    ├── @EnableScheduling         — включает Spring Scheduler
    │
    ├── config/
    │   ├── WebClientConfig       — бины WebClient для MOEX и ЦБ
    │   └── MarketDataProperties  — @ConfigurationProperties (YAML → Java)
    │
    ├── dto/
    │   ├── QuoteMessage          — Kafka-сообщение: котировка
    │   ├── InstrumentMessage     — Kafka-сообщение: метаданные инструмента
    │   └── CurrencyRateMessage   — Kafka-сообщение: курс валюты
    │
    ├── client/
    │   ├── MoexApiClient         — HTTP-клиент для MOEX ISS API
    │   └── CbrApiClient          — HTTP-клиент для ЦБ РФ API
    │
    ├── kafka/
    │   └── MarketDataProducer    — Kafka-продюсер (3 метода send)
    │
    ├── scheduler/
    │   └── MarketDataScheduler   — Планировщик (3 метода @Scheduled)
    │
    └── health/
        └── MarketDataHealthIndicator — Кастомный health check
```

### 3.2. Поток данных

```
┌──────────────────────┐
│    MOEX ISS API      │  JSON (columns/data)
│  iss.moex.com/iss    │─────────────────────┐
└──────────────────────┘                     │
                                              ▼
┌──────────────────────┐              ┌──────────────────┐
│    ЦБ РФ API         │  XML         │  MoexApiClient   │
│  cbr.ru/scripts/     │──────┐       │  CbrApiClient    │
└──────────────────────┘      │       └────────┬─────────┘
                               │                │
                               ▼                ▼
                        ┌──────────────────────────┐
                        │   MarketDataScheduler     │  @Scheduled
                        │   (оркестрация)           │  cron-выражения
                        └───────────┬──────────────┘
                                    │
                                    ▼
                        ┌──────────────────────────┐
                        │   MarketDataProducer      │
                        │   KafkaTemplate.send()    │
                        └───────────┬──────────────┘
                                    │
                    ┌───────────────┼───────────────┐
                    ▼               ▼               ▼
            ┌──────────┐   ┌──────────────┐   ┌──────────────┐
            │ quotes   │   │ instruments  │   │ currencies   │
            │ (3 part) │   │ (1 part)     │   │ (1 part)     │
            └──────────┘   └──────────────┘   └──────────────┘
                    │               │               │
                    ▼               ▼               ▼
            ┌─────────────────────────────────────────────┐
            │  Consumers (будущие):                        │
            │  portfolio-service, networth-service          │
            └─────────────────────────────────────────────┘
```

### 3.3. Детальное описание каждого класса

#### MarketDataServiceApplication.java

```java
@SpringBootApplication
@EnableScheduling
public class MarketDataServiceApplication { ... }
```

- **`@SpringBootApplication`** — стандартная аннотация, включает auto-configuration, component scan и property source
- **`@EnableScheduling`** — активирует Spring Task Scheduler. Без неё `@Scheduled` аннотации на методах будут проигнорированы. Это глобальная настройка — одна на всё приложение

#### WebClientConfig.java

```java
@Configuration
public class WebClientConfig {

    @Bean
    public WebClient moexWebClient(@Value("${market-data.moex.base-url}") String baseUrl) {
        return WebClient.builder()
                .baseUrl(baseUrl)
                .codecs(configurer -> configurer
                        .defaultCodecs()
                        .maxInMemorySize(2 * 1024 * 1024))  // 2 МБ
                .build();
    }

    @Bean
    public WebClient cbrWebClient(@Value("${market-data.cbr.url}") String baseUrl) { ... }
}
```

- **`@Configuration`** — указывает Spring, что класс содержит определения бинов
- **`@Bean`** — метод создаёт бин, который Spring сохраняет в контексте и инжектит по имени
- **`WebClient`** — реактивный HTTP-клиент из Spring WebFlux. В отличие от `RestTemplate`, неблокирующий. Аналогия из QA: это как async HTTP-клиент в тестах (например, `okhttp3.OkHttpClient` с `enqueue()`)
- **`maxInMemorySize`** — лимит буфера для ответов. По умолчанию 256 КБ. MOEX может возвращать большие JSON (все инструменты доски TQBR), поэтому увеличено до 2 МБ
- **Зачем два бина:** `moexWebClient` настроен на `https://iss.moex.com/iss`, `cbrWebClient` — на `http://www.cbr.ru/scripts/XML_daily.asp`. Каждый клиент получает «свой» WebClient через dependency injection по имени параметра

#### MarketDataProperties.java

```java
@Data
@Component
@ConfigurationProperties(prefix = "market-data")
public class MarketDataProperties {
    private Moex moex;           // market-data.moex.base-url
    private Cbr cbr;             // market-data.cbr.url
    private Topics topics;       // market-data.topics.quotes/instruments/currencies
    private Schedule schedule;   // market-data.schedule.quotes-cron/...
    private List<String> tickers; // market-data.tickers[0..9]
}
```

- **`@ConfigurationProperties(prefix = "market-data")`** — привязывает все свойства из YAML с префиксом `market-data` к полям этого класса. Spring автоматически маппит:
  - `market-data.moex.base-url` → `properties.getMoex().getBaseUrl()`
  - `market-data.topics.quotes` → `properties.getTopics().getQuotes()`
  - `market-data.tickers` (массив YAML) → `List<String> tickers`
- **Вложенные static-классы** (`Moex`, `Cbr`, `Topics`, `Schedule`) — группируют связанные свойства. `@Data` от Lombok генерирует геттеры/сеттеры для каждого
- **Зачем отдельный класс вместо `@Value`:** Централизация. Без него каждый класс получал бы конфигурацию через `@Value("${market-data.topics.quotes}")` — дублирование строковых ключей, риск опечатки, нет IDE-подсказок

#### QuoteMessage.java / InstrumentMessage.java / CurrencyRateMessage.java

DTO-классы для Kafka-сообщений. Формат соответствует спецификации из `architecture-overview.md`.

Ключевые типы полей:
- **`BigDecimal`** для денежных значений (price, rate) — точность без потерь
- **`LocalDateTime`** для timestamp — ISO-8601 формат при сериализации в JSON
- **`LocalDate`** для date (курс валюты) — только дата без времени
- **`Long`** для volume — объёмы торгов могут быть очень большими

#### MoexApiClient.java

**Самый сложный класс сервиса.** Четыре публичных метода:

| Метод | Эндпоинт MOEX ISS | Что возвращает |
|-------|-------------------|----------------|
| `fetchQuotes(tickers)` | `/engines/stock/markets/shares/boards/TQBR/securities.json` | `List<QuoteMessage>` |
| `fetchBondQuotes(tickers)` | `/engines/stock/markets/bonds/boards/TQOB/securities.json` | `List<QuoteMessage>` |
| `fetchInstruments()` | `/engines/stock/markets/shares/boards/TQBR/securities.json` | `List<InstrumentMessage>` |
| `fetchDividends(ticker)` | `/securities/{ticker}/dividends.json` | `JsonNode` (сырой) |

**Архитектурное решение:** `fetchQuotes` и `fetchBondQuotes` делегируют приватному `fetchBoardQuotes(tickers, market, board)`. Это DRY — логика парсинга одинаковая, отличаются только URL-параметры (`shares`/`bonds`, `TQBR`/`TQOB`).

**Ключевой метод — `parseBlock()`:**

```java
List<Map<String, Object>> parseBlock(JsonNode root, String blockName) {
    JsonNode columns = block.get("columns");  // ["SECID", "LAST", ...]
    JsonNode data = block.get("data");         // [["SBER", 285.5, ...], ...]

    // Результат: [{SECID=SBER, LAST=285.5, ...}, ...]
    for (JsonNode row : data) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < columns.size() && i < row.size(); i++) {
            map.put(columns.get(i).asText(), nodeToValue(row.get(i)));
        }
        result.add(map);
    }
}
```

**Зачем `parseBlock` нужен:** MOEX ISS возвращает данные в табличном формате — отдельно массив колонок и отдельно массив строк данных. Jackson не может автоматически маппить это на POJO. `parseBlock` конвертирует в `List<Map<String, Object>>` — удобный промежуточный формат, из которого можно извлекать значения по имени колонки.

**Аналогия из QA:** Это похоже на чтение CSV-файла: первая строка — заголовки (columns), остальные — данные (data). `parseBlock` выполняет роль CSV-парсера, превращая позиционные данные в именованные.

**Видимость метода:** `parseBlock` имеет package-private видимость (без модификатора) — чтобы его можно было тестировать напрямую из `MoexApiClientTest` (тест в том же пакете).

**Вспомогательные конвертеры:**
- `nodeToValue(JsonNode)` — конвертирует JSON-ноду в Java-объект (null → null, число → Long/Double, текст → String)
- `toBigDecimal(Object)` — безопасная конвертация из Object в BigDecimal (обрабатывает null, Number, String)
- `toLong(Object)`, `toInteger(Object)` — аналогичные конвертеры
- `asString(Object)` — безопасный toString()

**Обработка ошибок:** Каждый публичный метод обёрнут в `try-catch(Exception)`. При ошибке — логирование и возврат пустого списка. Это позволяет scheduler-у продолжать работу с другими задачами.

#### CbrApiClient.java

**Ключевая особенность:** XML-парсинг через JDK встроенный `DocumentBuilderFactory`:

```java
// 1. Получаем сырые байты (не String!)
byte[] xmlBytes = cbrWebClient.get().retrieve().bodyToMono(byte[].class).block();

// 2. Декодируем Windows-1251 → String
String xml = new String(xmlBytes, Charset.forName("Windows-1251"));

// 3. Парсим XML через DOM
Document doc = DocumentBuilderFactory.newInstance()
        .newDocumentBuilder()
        .parse(new ByteArrayInputStream(xml.getBytes()));

// 4. Извлекаем дату из корневого элемента
String dateStr = doc.getDocumentElement().getAttribute("Date");  // "09.03.2026"
LocalDate date = LocalDate.parse(dateStr, CBR_DATE_FORMAT);      // dd.MM.yyyy

// 5. Итерируем <Valute> элементы
NodeList valuteNodes = doc.getElementsByTagName("Valute");
```

**Решение не использовать Jackson для XML:**
- `jackson-dataformat-xml` мог бы упростить парсинг
- Но Windows-1251 кодировка создаёт проблемы с автоматической десериализацией
- JDK `DocumentBuilderFactory` работает без дополнительных зависимостей
- Для простой структуры XML (один уровень вложенности) DOM-парсинг достаточен

**Метод `parseRatesXml()`** имеет package-private видимость — для прямого тестирования без мокирования WebClient.

#### MarketDataProducer.java

Простой класс-обёртка над `KafkaTemplate`:

```java
public void sendQuote(QuoteMessage quote) {
    kafkaTemplate.send(
        properties.getTopics().getQuotes(),  // "market-data.quotes"
        quote.getTicker(),                    // ключ: "SBER"
        quote                                 // значение: QuoteMessage (→ JSON)
    );
}
```

- **`KafkaTemplate<String, Object>`** — String для ключа (тикер/пара), Object для значения (разные DTO)
- **Ключ сообщения** критически важен для compact-топиков: Kafka хранит только последнее сообщение с данным ключом. Ключ `SBER` → последняя котировка Сбербанка
- **Сериализация:** `JsonSerializer` из `application.yml` автоматически конвертирует объект в JSON

#### MarketDataScheduler.java

Оркестрационный компонент:

```java
@Scheduled(cron = "${market-data.schedule.quotes-cron}")  // "0 */30 10-18 * * MON-FRI"
public void updateQuotes() {
    try {
        List<QuoteMessage> quotes = moexApiClient.fetchQuotes(properties.getTickers());
        quotes.forEach(producer::sendQuote);  // method reference
        lastQuotesUpdate.set(LocalDateTime.now());
    } catch (Exception e) {
        log.error("Ошибка при обновлении котировок", e);
    }
}
```

- **`@Scheduled(cron = "${...}")`** — cron-выражение берётся из application.yml. Можно переопределить через ENV-переменную
- **`AtomicReference<LocalDateTime>`** — thread-safe хранилище timestamp. `@Scheduled` методы выполняются в отдельном потоке, поэтому обычная переменная не гарантирует видимость изменений из другого потока (health check)
- **`@Getter` на AtomicReference** — Lombok генерирует `getLastQuotesUpdate()` который возвращает `AtomicReference`, а не значение. HealthIndicator вызывает `.get()` на AtomicReference
- **try-catch на уровне метода** — если упадёт один scheduler (например, MOEX недоступен), другие продолжат работать (ЦБ может быть доступен)

#### MarketDataHealthIndicator.java

```java
@Component
public class MarketDataHealthIndicator implements HealthIndicator {

    @Override
    public Health health() {
        LocalDateTime lastQuotes = scheduler.getLastQuotesUpdate().get();

        if (lastQuotes == null) {
            return Health.status("UNKNOWN")
                    .withDetail("reason", "Котировки ещё не загружались")
                    .build();
        }

        if (Duration.between(lastQuotes, LocalDateTime.now()).compareTo(MAX_QUOTES_AGE) > 0) {
            return Health.down()
                    .withDetail("reason", "Котировки не обновлялись более 2 часов")
                    .build();
        }

        return Health.up()
                .withDetail("lastQuotesUpdate", lastQuotes.toString())
                .build();
    }
}
```

- **`HealthIndicator`** — интерфейс Spring Boot Actuator. Каждая реализация автоматически регистрируется и отображается в `/actuator/health`
- **Три статуса:**
  - `UNKNOWN` — сервис только запустился, ещё ни разу не обновлял данные
  - `UP` — котировки свежие (менее 2 часов)
  - `DOWN` — котировки устарели (более 2 часов) — значит что-то сломалось
- **`withDetail()`** — добавляет поля в JSON-ответ health endpoint (видны при `show-details=always` или с авторизацией)

---

## 4. Как пользоваться сервисом — полная инструкция

### 4.1. Запуск через Gradle (локальная разработка)

```bash
# 1. Собрать JAR
./gradlew :services:market-data-service:build

# 2. Запустить с профилем local
java -jar services/market-data-service/build/libs/market-data-service-0.1.0-SNAPSHOT.jar \
     --spring.profiles.active=local

# Или с test-профилем (без schedulers, без Kafka):
java -jar services/market-data-service/build/libs/market-data-service-0.1.0-SNAPSHOT.jar \
     --spring.profiles.active=test
```

**Разница профилей:**
- `local` — schedulers включены (cron активен), Kafka на `localhost:9092`, DEBUG-логирование
- `docker` — schedulers включены, Kafka на `kafka:29092` (Docker-сеть)
- `test` — schedulers **отключены** (cron = `"-"`), всё остальное по умолчанию

### 4.2. Запуск через Docker Compose

```bash
# Сначала запустить инфраструктуру (если ещё не запущена):
docker compose up -d

# Market Data Service пока не добавлен в docker-compose.yml,
# но Dockerfile готов. Можно собрать и запустить вручную:
docker build -f services/market-data-service/Dockerfile -t market-data-service .
docker run -p 8085:8085 \
    --network finance-app_finance-app-network \
    -e SPRING_PROFILES_ACTIVE=docker \
    market-data-service
```

### 4.3. Проверка работоспособности

```bash
# Health check
curl http://localhost:8085/actuator/health
# Ответ: {"status":"UP"}

# Prometheus метрики
curl http://localhost:8085/actuator/prometheus
# Ответ: метрики в формате Prometheus (текст)

# Health с деталями (если show-details=always):
# Увидите lastQuotesUpdate, lastInstrumentsUpdate, lastCurrenciesUpdate
```

### 4.4. Проверка данных в Kafka

Для проверки нужен работающий Kafka-кластер:

```bash
# Запустить Kafka (если не запущена):
docker compose up -d kafka kafka-init

# Подождать пока топики создадутся (~5 секунд)

# Прочитать котировки из топика (будет ждать новые сообщения):
docker exec -it finance-kafka \
    kafka-console-consumer --bootstrap-server localhost:9092 \
    --topic market-data.quotes \
    --from-beginning \
    --property print.key=true \
    --property key.separator=" → "

# Пример вывода:
# SBER → {"ticker":"SBER","board":"TQBR","price":285.50,"previousClose":283.20,...}
# GAZP → {"ticker":"GAZP","board":"TQBR","price":152.40,...}

# Прочитать инструменты:
docker exec -it finance-kafka \
    kafka-console-consumer --bootstrap-server localhost:9092 \
    --topic market-data.instruments \
    --from-beginning \
    --property print.key=true

# Прочитать курсы валют:
docker exec -it finance-kafka \
    kafka-console-consumer --bootstrap-server localhost:9092 \
    --topic market-data.currencies \
    --from-beginning \
    --property print.key=true

# Посмотреть список топиков:
docker exec -it finance-kafka \
    kafka-topics --list --bootstrap-server localhost:9092

# Посмотреть описание топика (партиции, replicas):
docker exec -it finance-kafka \
    kafka-topics --describe --topic market-data.quotes \
    --bootstrap-server localhost:9092
```

### 4.5. Ручной вызов обновления

На данный момент в сервисе **нет REST-эндпоинтов** для ручного вызова обновления. Данные обновляются только по расписанию (cron).

**Обходные пути для ручного тестирования:**

1. **Временно изменить cron** на ближайшее время:
   ```bash
   java -jar services/market-data-service/build/libs/market-data-service-0.1.0-SNAPSHOT.jar \
        --market-data.schedule.quotes-cron="*/10 * * * * *"  # каждые 10 секунд
   ```

2. **Вызвать MOEX ISS напрямую** (для проверки парсинга):
   ```bash
   # Котировки TQBR:
   curl -s "https://iss.moex.com/iss/engines/stock/markets/shares/boards/TQBR/securities.json?iss.meta=off&iss.only=marketdata&marketdata.columns=SECID,LAST,VOLTODAY&securities.columns=SECID" | python3 -m json.tool | head -30

   # Курсы ЦБ:
   curl -s "http://www.cbr.ru/scripts/XML_daily.asp" | iconv -f windows-1251 -t utf-8 | head -30
   ```

### 4.6. Проверка логов и статуса scheduler

```bash
# При local-профиле включен DEBUG — видны все отправленные сообщения:
# 2026-03-11 10:30:00 INFO  - Начало обновления котировок...
# 2026-03-11 10:30:01 DEBUG - Отправлена котировка: SBER = 285.50
# 2026-03-11 10:30:01 DEBUG - Отправлена котировка: GAZP = 152.40
# 2026-03-11 10:30:01 INFO  - Обновлено 10 котировок

# При ошибке:
# 2026-03-11 10:30:00 ERROR - Ошибка при обновлении котировок
# java.lang.RuntimeException: Connection refused
#     at ...
```

### 4.7. Запуск тестов

```bash
# Все тесты market-data-service:
./gradlew :services:market-data-service:test

# С подробным выводом:
./gradlew :services:market-data-service:test --info

# Конкретный тестовый класс:
./gradlew :services:market-data-service:test --tests "com.financeapp.marketdata.client.MoexApiClientTest"

# HTML-отчёт:
open services/market-data-service/build/reports/tests/test/index.html
```

---

## 5. Интеграции с внешними API

### 5.1. MOEX ISS API

**Что такое MOEX ISS:** Информационно-статистический сервер Московской биржи. Предоставляет бесплатный доступ к рыночным данным через REST API.

**Ограничения:**
- Данные с задержкой **15 минут** (бесплатный доступ)
- Рекомендуемый rate limit: **1-5 запросов в секунду**
- Пагинация: по умолчанию 100 строк, можно увеличить до 500
- Аутентификация **не требуется**

#### Используемые эндпоинты:

**1. Котировки акций (TQBR)**

```
GET https://iss.moex.com/iss/engines/stock/markets/shares/boards/TQBR/securities.json
    ?iss.meta=off
    &iss.only=securities,marketdata
    &securities.columns=SECID,SHORTNAME,PREVPRICE
    &marketdata.columns=SECID,LAST,VOLTODAY,CHANGE,CHANGEPCT,UPDATETIME
```

**Параметры оптимизации:**
- `iss.meta=off` — убирает метаданные, уменьшает размер ответа
- `iss.only=securities,marketdata` — запрашивает только нужные блоки (вместо всех 4+)
- `securities.columns=...` — запрашивает только нужные колонки

**Пример ответа:**

```json
{
  "securities": {
    "columns": ["SECID", "SHORTNAME", "PREVPRICE"],
    "data": [
      ["SBER", "Сбербанк", 283.20],
      ["GAZP", "ГАЗПРОМ ао", 150.10]
    ]
  },
  "marketdata": {
    "columns": ["SECID", "LAST", "VOLTODAY", "CHANGE", "CHANGEPCT", "UPDATETIME"],
    "data": [
      ["SBER", 285.50, 15234500, 2.30, 0.81, "15:30:00"],
      ["GAZP", 152.40, 8765400, 2.30, 1.53, "15:30:00"]
    ]
  }
}
```

**Как парсится:**

1. `parseBlock(root, "securities")` → `[{SECID=SBER, SHORTNAME=Сбербанк, PREVPRICE=283.2}, ...]`
2. `parseBlock(root, "marketdata")` → `[{SECID=SBER, LAST=285.5, VOLTODAY=15234500, ...}, ...]`
3. Индексируем securities по SECID для O(1) поиска
4. Для каждой строки marketdata: находим соответствующую строку securities, собираем `QuoteMessage`
5. Фильтруем по запрошенным тикерам (если список не пустой)
6. Фильтруем по `LAST != null` (убираем неторгуемые инструменты)

**2. Котировки облигаций (TQOB)**

```
GET https://iss.moex.com/iss/engines/stock/markets/bonds/boards/TQOB/securities.json
    ?iss.meta=off&iss.only=securities,marketdata...
```

Формат ответа идентичен акциям. Парсинг использует тот же `fetchBoardQuotes()`.

**3. Справочник инструментов**

```
GET https://iss.moex.com/iss/engines/stock/markets/shares/boards/TQBR/securities.json
    ?iss.meta=off
    &iss.only=securities
    &securities.columns=SECID,SHORTNAME,SECNAME,LOTSIZE,FACEVALUE
```

Возвращает только блок `securities` (без `marketdata`). Каждая строка маппится в `InstrumentMessage` с фиксированными значениями `type="STOCK"`, `board="TQBR"`, `currency="RUB"`.

**4. Дивидендный календарь**

```
GET https://iss.moex.com/iss/securities/SBER/dividends.json?iss.meta=off
```

Возвращает `JsonNode` без маппинга — для будущего использования.

### 5.2. ЦБ РФ API

**Эндпоинт:**

```
GET http://www.cbr.ru/scripts/XML_daily.asp
```

**Характеристики:**
- **Полностью бесплатный**, без аутентификации, без rate limit
- **Обновляется раз в сутки** — вечером предыдущего дня публикуются курсы на следующий рабочий день
- **Кодировка ответа: Windows-1251** (не UTF-8!)
- Содержит курсы 30+ валют

**Пример ответа (XML):**

```xml
<?xml version="1.0" encoding="windows-1251"?>
<ValCurs Date="09.03.2026" name="Foreign Currency Market">
    <Valute ID="R01235">
        <NumCode>840</NumCode>
        <CharCode>USD</CharCode>
        <Nominal>1</Nominal>
        <Name>Доллар США</Name>
        <Value>88,7520</Value>
        <VunitRate>88,752</VunitRate>
    </Valute>
    <Valute ID="R01239">
        <NumCode>978</NumCode>
        <CharCode>EUR</CharCode>
        <Nominal>1</Nominal>
        <Name>Евро</Name>
        <Value>96,1250</Value>
        <VunitRate>96,125</VunitRate>
    </Valute>
    <!-- ... ещё 30+ валют ... -->
</ValCurs>
```

**Как парсится:**

1. Получаем `byte[]` через WebClient (`bodyToMono(byte[].class)`)
2. Декодируем: `new String(xmlBytes, Charset.forName("Windows-1251"))`
3. Парсим через `DocumentBuilderFactory.newInstance().newDocumentBuilder().parse()`
4. Извлекаем дату: `doc.getDocumentElement().getAttribute("Date")` → парсим `dd.MM.yyyy`
5. Итерируем `<Valute>` элементы
6. Фильтруем по `TARGET_CURRENCIES` (USD, EUR, CNY)
7. Извлекаем `Nominal` и `Value`:
   - `Value` содержит запятую → `replace(",", ".")`
   - `rate = value / nominal` (учитываем номинал)
8. Формируем `pair = charCode + "RUB"` (например, `USDRUB`)

### 5.3. Обработка ошибок внешних API

**Стратегия:** Graceful degradation — при ошибке сервис продолжает работать.

**MoexApiClient:**
```java
try {
    JsonNode root = moexWebClient.get().uri(uri).retrieve()
            .bodyToMono(JsonNode.class).block();
    // ... парсинг ...
} catch (Exception e) {
    log.error("Ошибка при получении котировок с MOEX (board={})", board, e);
    return Collections.emptyList();  // Возвращаем пустой список, не бросаем исключение
}
```

**CbrApiClient:**
```java
try {
    byte[] xmlBytes = cbrWebClient.get().retrieve()
            .bodyToMono(byte[].class).block();
    // ... парсинг ...
} catch (Exception e) {
    log.error("Ошибка при получении курсов валют от ЦБ РФ", e);
    return Collections.emptyList();
}
```

**MarketDataScheduler:**
```java
try {
    List<QuoteMessage> quotes = moexApiClient.fetchQuotes(...);
    quotes.forEach(producer::sendQuote);
    lastQuotesUpdate.set(LocalDateTime.now());  // Обновляем только при успехе
} catch (Exception e) {
    log.error("Ошибка при обновлении котировок", e);
    // lastQuotesUpdate НЕ обновляется → HealthIndicator покажет устаревшие данные
}
```

**Каскад обработки:**
1. **Уровень клиента:** ловит WebClient/парсинг ошибки → возвращает пустой список
2. **Уровень scheduler:** ловит любые оставшиеся ошибки → логирует, не обновляет timestamp
3. **Уровень health:** проверяет timestamp → если устарел → статус DOWN

**Сценарии ошибок:**

| Ситуация | Результат | Влияние на health |
|----------|-----------|-------------------|
| MOEX ISS недоступен | `fetchQuotes()` → пустой список, лог ERROR | `lastQuotesUpdate` не обновляется → через 2 часа DOWN |
| ЦБ РФ недоступен | `fetchCurrencyRates()` → пустой список, лог ERROR | `lastCurrenciesUpdate` не обновляется |
| Kafka недоступен | `KafkaTemplate.send()` может бросить исключение | Scheduler поймает → timestamp не обновится |
| MOEX вернул невалидный JSON | Jackson бросит `JsonProcessingException` | Пустой список, лог ERROR |
| ЦБ вернул невалидный XML | DOM-парсер бросит `SAXException` | Пустой список, лог ERROR |
| Timeout при обращении к API | WebClient бросит `WebClientRequestException` | Пустой список, лог ERROR |

---

## 6. Kafka — что и как публикуется

### 6.1. Топики

| Топик | Партиции | Cleanup Policy | Ключ | Значение | Producer | Consumers |
|-------|----------|---------------|------|----------|----------|-----------|
| `market-data.quotes` | 3 | compact | ticker (`SBER`) | `QuoteMessage` JSON | market-data-service | portfolio-service, networth-service |
| `market-data.instruments` | 1 | compact | ticker (`SBER`) | `InstrumentMessage` JSON | market-data-service | portfolio-service |
| `market-data.currencies` | 1 | compact | pair (`USDRUB`) | `CurrencyRateMessage` JSON | market-data-service | portfolio-service, networth-service |

### 6.2. Формат сообщений

**market-data.quotes:**
```json
{
  "ticker": "SBER",
  "board": "TQBR",
  "price": 285.50,
  "previousClose": 283.20,
  "change": 2.30,
  "changePercent": 0.81,
  "volume": 15234500,
  "timestamp": "2026-03-11T10:30:00"
}
```

**market-data.instruments:**
```json
{
  "ticker": "SBER",
  "shortName": "Сбербанк",
  "fullName": "Сбербанк России ПАО ао",
  "type": "STOCK",
  "board": "TQBR",
  "currency": "RUB",
  "lotSize": 10,
  "faceValue": null
}
```

**market-data.currencies:**
```json
{
  "pair": "USDRUB",
  "rate": 88.7520,
  "date": "2026-03-09",
  "source": "CBR"
}
```

### 6.3. Ключи сообщений — зачем и как

**Зачем ключ:** В compact-топиках ключ определяет, какие сообщения оставить при log compaction. Kafka хранит **только последнее сообщение** с данным ключом.

**Пример:**
```
Offset 1: SBER → {price: 280.00, ...}
Offset 2: GAZP → {price: 150.00, ...}
Offset 3: SBER → {price: 285.50, ...}  ← После compaction останется только это
```

Это означает, что топик `market-data.quotes` в итоге содержит ОДНУ актуальную котировку на каждый тикер — не историю. Новый consumer при подключении (`--from-beginning`) получит последние цены сразу.

### 6.4. Compact Policy — почему выбрана

**Альтернативы:**
- `delete` — стандартная политика, сообщения удаляются через retention.ms (по умолчанию 7 дней)
- `compact` — сообщения не удаляются по времени, вместо этого Kafka периодически удаляет старые значения с тем же ключом

**Почему `compact`:**
Нам нужен «reference data store» — всегда актуальные данные по каждому инструменту. Consumer (portfolio-service), который запускается впервые или перезапускается, должен получить **текущие** цены. С `delete` policy и `latest` offset consumer пропустит все данные до своего запуска.

**Аналогия из QA:** Compact-топик — это как «latest test report» (а не «all test runs»). Вас интересует текущий статус каждого теста, а не вся история запусков.

### 6.5. Проверка содержимого топиков

```bash
# Прочитать ВСЕ сообщения (с начала):
docker exec -it finance-kafka \
    kafka-console-consumer --bootstrap-server localhost:9092 \
    --topic market-data.quotes \
    --from-beginning \
    --property print.key=true \
    --property key.separator=" → "

# Прочитать только НОВЫЕ сообщения (ждать realtime):
docker exec -it finance-kafka \
    kafka-console-consumer --bootstrap-server localhost:9092 \
    --topic market-data.quotes

# Посчитать сообщения в топике:
docker exec -it finance-kafka \
    kafka-run-class kafka.tools.GetOffsetShell \
    --broker-list localhost:9092 \
    --topic market-data.quotes

# Описание топика (партиции, replicas, cleanup policy):
docker exec -it finance-kafka \
    kafka-topics --describe --topic market-data.quotes \
    --bootstrap-server localhost:9092
```

---

## 7. Конфигурация

### 7.1. application.yml — полный разбор

```yaml
server:
  port: 8085                    # Порт сервиса (уникальный для каждого микросервиса)

spring:
  application:
    name: market-data-service   # Имя в Eureka/Consul (если будет discovery)
  kafka:
    bootstrap-servers: ${KAFKA_BOOTSTRAP_SERVERS:localhost:9092}
    # ↑ ENV-переменная с fallback на localhost (для локальной разработки)
    producer:
      key-serializer: org.apache.kafka.common.serialization.StringSerializer
      # ↑ Ключ сообщения — строка (тикер или валютная пара)
      value-serializer: org.springframework.kafka.support.serializer.JsonSerializer
      # ↑ Значение — объект, сериализуемый в JSON через Jackson
```

**Блок `market-data`** — кастомные свойства приложения:

```yaml
market-data:
  moex:
    base-url: https://iss.moex.com/iss
    # ↑ Базовый URL для MOEX ISS API. Все запросы — относительно него.
    # Например: baseUrl + "/engines/stock/markets/shares/boards/TQBR/securities.json"

  cbr:
    url: http://www.cbr.ru/scripts/XML_daily.asp
    # ↑ Полный URL API ЦБ. HTTP (не HTTPS!) — так задокументировано ЦБ.
    # ЦБ поддерживает и HTTPS, но в документации указан HTTP.

  topics:
    quotes: market-data.quotes
    instruments: market-data.instruments
    currencies: market-data.currencies
    # ↑ Имена Kafka-топиков. Могут быть переопределены через ENV-переменные.
    # Совпадают с именами из infrastructure/kafka/create-topics.sh

  schedule:
    quotes-cron: "0 */30 10-18 * * MON-FRI"
    # ↑ Секунды=0, Каждые 30 минут, Часы 10-18, Любой день месяца,
    #   Любой месяц, Понедельник-Пятница.
    # Пример: 10:00, 10:30, 11:00, ..., 18:00, 18:30

    instruments-cron: "0 0 7 * * *"
    # ↑ Каждый день в 7:00 утра

    currencies-cron: "0 0 18 * * *"
    # ↑ Каждый день в 18:00 (когда ЦБ публикует новые курсы)

  tickers:
    - SBER    # Сбербанк
    - GAZP    # Газпром
    - LKOH    # ЛУКОЙЛ
    - GMKN    # Норникель
    - ROSN    # Роснефть
    - YNDX    # Яндекс
    - TCSG    # Тинькофф (TCS Group)
    - NVTK    # НОВАТЭК
    - PLZL    # Полюс Золото
    - MGNT    # Магнит
    # ↑ Список тикеров для ежедневного опроса. Топ-10 blue chips.
    # Можно расширить или заменить через ENV/config.
```

**Блок `management`** — настройки Spring Actuator:

```yaml
management:
  endpoints:
    web:
      exposure:
        include: health,info,prometheus
        # ↑ Только 3 эндпоинта доступны. По умолчанию — только health.
  endpoint:
    health:
      show-details: when-authorized
      # ↑ Детали health (lastQuotesUpdate и т.д.) видны только с авторизацией.
      # В dev можно поставить "always" для удобства отладки.
```

### 7.2. Профили — что переопределяет каждый

**local** (локальная разработка):
```yaml
logging:
  level:
    com.financeapp.marketdata: DEBUG
    # ↑ Включает DEBUG-логирование для всего пакета.
    # Видны все отправленные котировки, инструменты, курсы.
```

**docker** (Docker Compose):
```yaml
spring:
  kafka:
    bootstrap-servers: kafka:29092
    # ↑ Внутренний Docker-слушатель Kafka (не localhost:9092).
    # Имя "kafka" — это имя контейнера в docker-compose.yml.
```

**test** (юнит-тесты и CI):
```yaml
market-data:
  schedule:
    quotes-cron: "-"
    instruments-cron: "-"
    currencies-cron: "-"
    # ↑ "-" — специальное значение Spring, отключающее @Scheduled.
    # Без этого schedulers могут запуститься в тестах и обратиться к внешним API.
```

### 7.3. Cron-выражения — подробный разбор

Spring cron использует 6 полей (не 5 как unix cron):

```
┌──────── секунды (0-59)
│ ┌────── минуты (0-59)
│ │ ┌──── часы (0-23)
│ │ │ ┌── день месяца (1-31)
│ │ │ │ ┌ месяц (1-12)
│ │ │ │ │ ┌ день недели (MON-SUN)
│ │ │ │ │ │
0 */30 10-18 * * MON-FRI
```

**Расшифровка `0 */30 10-18 * * MON-FRI`:**
- `0` — на 0-й секунде
- `*/30` — каждые 30 минут (0, 30)
- `10-18` — с 10:00 до 18:30
- `*` — любой день месяца
- `*` — любой месяц
- `MON-FRI` — только рабочие дни

**Итого:** Запуск в 10:00, 10:30, 11:00, ..., 18:00, 18:30 по местному времени сервера, только пн-пт.

### 7.4. Dockerfile — каждый слой

```dockerfile
# --- Стадия 1: Сборка ---
FROM eclipse-temurin:21-jdk-alpine AS build
# ↑ Базовый образ: OpenJDK 21 (JDK, не JRE) на Alpine Linux (минимальный размер).
# JDK нужен для компиляции. "AS build" — именованная стадия.

WORKDIR /app
# ↑ Рабочая директория внутри контейнера

COPY ../../gradlew .
COPY ../../gradle gradle
COPY ../../build.gradle.kts .
COPY ../../settings.gradle.kts .
# ↑ Копируем Gradle wrapper и корневую конфигурацию.
# Пути "../../" — потому что Dockerfile лежит в services/market-data-service/

COPY services/market-data-service services/market-data-service
# ↑ Копируем исходники только этого сервиса (не всех).
# Это минимизирует кэш-инвалидацию Docker-слоёв.

RUN chmod +x gradlew && ./gradlew :services:market-data-service:bootJar --no-daemon
# ↑ Собираем fat JAR. --no-daemon — не запускать Gradle daemon в контейнере.

# --- Стадия 2: Запуск ---
FROM eclipse-temurin:21-jre-alpine
# ↑ JRE (не JDK!) — только runtime, без компилятора. Размер образа ~3x меньше.

WORKDIR /app

COPY --from=build /app/services/market-data-service/build/libs/*.jar app.jar
# ↑ Копируем собранный JAR из стадии build. Всё остальное (Gradle, исходники) отбрасывается.

EXPOSE 8085
# ↑ Документация: сервис слушает на порту 8085. Не открывает порт — для этого нужен -p при docker run.

ENTRYPOINT ["java", "-jar", "app.jar"]
# ↑ Команда запуска. Можно добавить JVM-флаги: ENTRYPOINT ["java", "-Xmx256m", "-jar", "app.jar"]
```

**Результат:** Два образа:
- Build-стадия: ~500 МБ (JDK + Gradle + исходники) — отбрасывается
- Runtime-стадия: ~200 МБ (JRE + JAR) — финальный образ

### 7.5. build.gradle.kts — каждая зависимость

```kotlin
dependencies {
    implementation("org.springframework.boot:spring-boot-starter-web")
    // ↑ Встроенный Tomcat + Spring MVC.
    // Зачем: для Actuator эндпоинтов (/health, /info, /prometheus).
    // Market Data Service не имеет своих REST-контроллеров,
    // но Actuator требует web-сервер.

    implementation("org.springframework.boot:spring-boot-starter-webflux")
    // ↑ Реактивный HTTP-клиент (WebClient).
    // Зачем: для неблокирующих запросов к MOEX ISS и ЦБ РФ.
    // WebClient — современная замена RestTemplate.
    // Мы используем его в блокирующем режиме (.block()),
    // но при необходимости можно перейти на реактивный.

    implementation("org.springframework.kafka:spring-kafka")
    // ↑ KafkaTemplate и Kafka-конфигурация.
    // Зачем: для публикации сообщений в 3 Kafka-топика.
    // Включает KafkaAutoConfiguration для spring.kafka.* свойств.

    runtimeOnly("io.micrometer:micrometer-registry-prometheus")
    // ↑ Экспорт метрик в формате Prometheus.
    // Зачем: без этой зависимости /actuator/prometheus возвращает 404.
    // runtimeOnly — не нужна при компиляции, только при запуске.
}
```

**Зависимости из корневого build.gradle.kts** (наследуются автоматически):
- `spring-boot-starter-actuator` — `/actuator/*` эндпоинты
- `lombok` — `@Data`, `@Builder`, `@RequiredArgsConstructor`, `@Slf4j`
- `spring-boot-starter-test` — JUnit 5, Mockito, AssertJ для тестов

**Чего НЕТ (и почему):**
- `spring-boot-starter-data-jpa` — нет базы данных (stateless)
- `liquibase-core` — нет миграций
- `postgresql` — нет БД
- `h2` (test) — нет БД
- `spring-boot-starter-security` — нет аутентификации (сервис не exposed через Gateway напрямую)
- `jackson-dataformat-xml` — XML ЦБ парсится через JDK DOM (не нужна внешняя библиотека)
- `spring-boot-starter-validation` — нет входящих запросов для валидации

---

## Связь с предыдущими шагами

- **Шаг 0.1 (структура):** Использован скелет `services/market-data-service/` с `build.gradle.kts` и `Dockerfile`
- **Шаг 0.2 (Docker Compose):** Kafka-топики уже созданы в `infrastructure/kafka/create-topics.sh`. Docker-профиль использует `kafka:29092`
- **Шаг 1.1 (Auth Service):** Паттерны тестирования (Mockito + AssertJ + `@DisplayName` на русском). Опыт с `micrometer-registry-prometheus`
- **API Gateway:** Опыт с `lenient()` для WebClient mock-цепочек. Опыт с Actuator endpoints
- **Будущие шаги:** Portfolio Service и Net Worth Service будут **потреблять** данные из топиков `market-data.*` через Kafka Consumer
