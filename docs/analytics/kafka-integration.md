# Спецификация Kafka-интеграции

Полное описание событийной архитектуры Finance App: топики, форматы сообщений, producers, consumers, гарантии доставки.

**Брокер:** Apache Kafka 7.7.1 (KRaft mode, без Zookeeper)
**Контейнер:** `finance-kafka`
**Внутренний listener:** `kafka:29092` (для сервисов внутри docker-сети)
**Внешний listener:** `localhost:9092` (для отладки с хоста)
**Создание топиков:** `infrastructure/kafka/create-topics.sh` (через init-контейнер `kafka-init`)

---

## 1. Сводная таблица топиков

| Топик | Партиций | Cleanup Policy | Replication | Ключ сообщения | Формат значения | Producer | Consumer(s) |
|-------|----------|----------------|-------------|----------------|-----------------|----------|-------------|
| `market-data.quotes` | 3 | compact | 1 | `ticker` (string) | JSON `QuoteMessage` | market-data-service | portfolio-service |
| `market-data.instruments` | 1 | compact | 1 | `ticker` (string) | JSON `InstrumentMessage` | market-data-service | portfolio-service |
| `market-data.currencies` | 1 | compact | 1 | `pair` (string) | JSON `CurrencyRateMessage` | market-data-service | portfolio-service |

**Cleanup policy = compact:** Kafka хранит только последнее сообщение на каждый ключ. Идеально для текущего состояния (последняя котировка SBER, последний курс USDRUB).

**Партиционирование:** ключ → hash → партиция. Гарантирует, что сообщения по одному тикеру всегда обрабатываются одним consumer-инстансом по порядку.

---

## 2. Топик `market-data.quotes`

### Назначение
Передача обновлённых биржевых котировок от Market Data Service (источник: MOEX ISS) к Portfolio Service для пересчёта `current_price`, `current_value`, `unrealized_pnl` всех позиций.

### Формат сообщения (`QuoteMessage`)

| Поле | Тип Java | Тип JSON | Обязательное | Описание |
|------|----------|----------|--------------|----------|
| `ticker` | `String` | string | Да | Тикер инструмента (SBER, GAZP) |
| `board` | `String` | string | Нет | Биржевая площадка (TQBR, TQOB) |
| `price` | `BigDecimal` | number | Да | Текущая цена |
| `previousClose` | `BigDecimal` | number | Нет | Цена закрытия предыдущего дня |
| `change` | `BigDecimal` | number | Нет | Изменение в абсолюте (`price − previousClose`) |
| `changePercent` | `BigDecimal` | number | Нет | Изменение в процентах |
| `volume` | `Long` | number | Нет | Объём торгов сегодня |
| `timestamp` | `LocalDateTime` | string (ISO-8601) | Нет | Время котировки |

### Пример сообщения

```json
{
  "ticker": "SBER",
  "board": "TQBR",
  "price": 285.50,
  "previousClose": 280.20,
  "change": 5.30,
  "changePercent": 1.89,
  "volume": 12500000,
  "timestamp": "2026-04-18T14:30:00"
}
```

**Ключ Kafka:** `"SBER"` (строка-тикер)

### Расписание публикации

| Параметр | Значение |
|----------|----------|
| Cron | `0 */30 10-18 * * MON-FRI` |
| Описание | Каждые 30 минут с 10:00 до 18:00 в рабочие дни |
| Источник | `MarketDataScheduler.updateQuotes()` |
| Тикеры | SBER, GAZP, LKOH, GMKN, ROSN, YNDX, TCSG, NVTK, PLZL, MGNT (10 шт.) |
| Сообщений за один прогон | До 10 (по одному на тикер) |
| Сообщений в торговый день | До 16 прогонов × 10 тикеров = 160 |

### Действия consumer-а (Portfolio Service)

При получении сообщения `MarketDataConsumer.handleQuote()` (group-id `portfolio-service`):

1. Валидирует поля (`ticker`, `price` не null).
2. Находит **все** записи `portfolio_positions` с этим тикером (для всех пользователей).
3. Для каждой позиции:
   - `current_price = message.price`
   - `price_updated_at = NOW()`
   - `current_value = current_price × total_quantity` (округление до 2 знаков, HALF_UP)
   - `unrealized_pnl = current_value − total_invested`
   - `unrealized_pnl_percent = (unrealized_pnl / total_invested) × 100` (4 знака; null если `total_invested = 0`)
4. Сохраняет позиции (одна транзакция через `@Transactional`).
5. Логирует: `"Updated price SBER=285.5 for N positions"`.

**Идемпотентность:** Повторное сообщение с той же ценой даёт тот же результат — это безопасно при `at-least-once` доставке.

---

## 3. Топик `market-data.instruments`

### Назначение
Передача метаданных инструментов (короткое имя, тип, валюта, лот, номинал) для наполнения справочника `instruments` в Portfolio Service. Используется на UI для отображения «понятного» имени инструмента вместо тикера.

### Формат сообщения (`InstrumentMessage`)

| Поле | Тип Java | Тип JSON | Обязательное | Описание |
|------|----------|----------|--------------|----------|
| `ticker` | `String` | string | Да | SECID из MOEX |
| `shortName` | `String` | string | Нет | Короткое имя (Сбербанк) |
| `fullName` | `String` | string | Нет | Полное наименование |
| `type` | `String` | string | Нет | Тип (`STOCK` — захардкожен) |
| `board` | `String` | string | Нет | Биржевая площадка |
| `currency` | `String` | string | Нет | Валюта инструмента |
| `lotSize` | `Integer` | number | Нет | Размер лота |
| `faceValue` | `BigDecimal` | number | Нет | Номинал (для облигаций) |

### Пример сообщения

```json
{
  "ticker": "SBER",
  "shortName": "Сбербанк",
  "fullName": "Сбербанк России ПАО ао",
  "type": "STOCK",
  "board": "TQBR",
  "currency": "RUB",
  "lotSize": 10,
  "faceValue": 3.00
}
```

### Расписание публикации

| Параметр | Значение |
|----------|----------|
| Cron | `0 0 7 * * *` |
| Описание | Ежедневно в 07:00 |
| Источник | `MarketDataScheduler.updateInstruments()` |

### Действия consumer-а

`MarketDataConsumer.handleInstrument()`:

1. Валидирует `ticker` не null.
2. Через `instrumentRepository.findByTicker(ticker)` — найти существующий или создать новый `Instrument`.
3. Обновить все поля из сообщения.
4. Сохранить.

**Upsert-логика:** на каждый ticker — одна запись в БД (UNIQUE constraint).

---

## 4. Топик `market-data.currencies`

### Назначение
Передача курсов валют от ЦБ РФ для наполнения таблицы `currency_rates`. Используется (на будущее) для пересчёта позиций в иностранной валюте в RUB.

### Формат сообщения (`CurrencyRateMessage`)

| Поле | Тип Java | Тип JSON | Обязательное | Описание |
|------|----------|----------|--------------|----------|
| `pair` | `String` | string | Да | Валютная пара (`USDRUB`, `EURRUB`, `CNYRUB`) |
| `rate` | `BigDecimal` | number | Да | Курс |
| `date` | `LocalDate` | string (yyyy-MM-dd) | Нет | Дата котировки |
| `source` | `String` | string | Нет | Источник (`CBR`) |

### Пример сообщения

```json
{
  "pair": "USDRUB",
  "rate": 92.5634,
  "date": "2026-04-18",
  "source": "CBR"
}
```

### Расписание публикации

| Параметр | Значение |
|----------|----------|
| Cron | `0 0 18 * * *` |
| Описание | Ежедневно в 18:00 |
| Источник | `MarketDataScheduler.updateCurrencies()` → `CbrApiClient` (XML, Windows-1251) |

### Действия consumer-а

`MarketDataConsumer.handleCurrencyRate()`:

1. Валидирует `pair`, `rate` не null.
2. `currencyRateRepository.findByPair(pair)` — найти/создать.
3. Обновить `rate`, `rateDate`, `source`, `updatedAt`.
4. Сохранить.

---

## 5. Sequence-диаграммы

### 5.1. Поток обновления котировок (MOEX → Kafka → Portfolio)

```mermaid
sequenceDiagram
    autonumber
    participant Cron as Spring @Scheduled
    participant MDS as Market Data Service
    participant MOEX as MOEX ISS API
    participant Kafka as Kafka<br/>(market-data.quotes)
    participant PS as Portfolio Service
    participant DB as portfolio_db

    Cron->>MDS: updateQuotes() (каждые 30 мин 10-18 MON-FRI)
    loop по 10 тикерам
        MDS->>MOEX: GET /engines/stock/markets/shares/boards/TQBR/securities.json
        MOEX-->>MDS: JSON {securities, marketdata}
        MDS->>MDS: parseBlock() → QuoteMessage
        MDS->>Kafka: send(topic=market-data.quotes,<br/>key=ticker, value=QuoteMessage)
        Kafka-->>MDS: ack
    end

    Note over Kafka,PS: Compact: только последнее сообщение по ключу

    Kafka->>PS: deliver QuoteMessage
    PS->>PS: validate (ticker, price)
    PS->>DB: SELECT * FROM portfolio_positions WHERE ticker=?
    DB-->>PS: List<PortfolioPosition>
    loop для каждой позиции
        PS->>PS: current_value = price × total_quantity
        PS->>PS: unrealized_pnl = current_value - total_invested
        PS->>PS: unrealized_pnl_percent = pnl/invested×100
    end
    PS->>DB: UPDATE portfolio_positions ... (batch)
    PS-->>Kafka: commit offset
```

### 5.2. Поток обновления курсов валют (CBR → Kafka → Portfolio)

```mermaid
sequenceDiagram
    autonumber
    participant Cron as Spring @Scheduled
    participant MDS as Market Data Service
    participant CBR as CBR API<br/>(www.cbr.ru/scripts/XML_daily.asp)
    participant Kafka as Kafka<br/>(market-data.currencies)
    participant PS as Portfolio Service
    participant DB as portfolio_db

    Cron->>MDS: updateCurrencies() (00:00:18)
    MDS->>CBR: GET XML_daily.asp
    CBR-->>MDS: XML (Windows-1251)
    MDS->>MDS: декодирование → DOM<br/>фильтр: USD, EUR, CNY
    loop для каждой валюты
        MDS->>MDS: rate = value / nominal<br/>(round HALF_UP, 4 dp)
        MDS->>Kafka: send(topic=market-data.currencies,<br/>key=pair, value=CurrencyRateMessage)
    end
    Kafka->>PS: deliver CurrencyRateMessage
    PS->>DB: upsert currency_rates by pair
```

### 5.3. Поток обновления метаданных инструментов

```mermaid
sequenceDiagram
    autonumber
    participant Cron as Spring @Scheduled
    participant MDS as Market Data Service
    participant MOEX as MOEX ISS API
    participant Kafka as Kafka<br/>(market-data.instruments)
    participant PS as Portfolio Service
    participant DB as portfolio_db

    Cron->>MDS: updateInstruments() (07:00)
    MDS->>MOEX: GET .../securities.json
    MOEX-->>MDS: JSON metadata
    loop по тикерам
        MDS->>MDS: build InstrumentMessage<br/>(ticker, shortName, fullName, ...)
        MDS->>Kafka: send(key=ticker, value=InstrumentMessage)
    end
    Kafka->>PS: deliver
    PS->>DB: SELECT FROM instruments WHERE ticker=?
    PS->>DB: INSERT or UPDATE
```

---

## 6. Конфигурация Producer (Market Data Service)

```yaml
spring:
  kafka:
    bootstrap-servers: ${KAFKA_BOOTSTRAP_SERVERS:localhost:9092}
    producer:
      key-serializer: org.apache.kafka.common.serialization.StringSerializer
      value-serializer: org.springframework.kafka.support.serializer.JsonSerializer
      properties:
        # Не пишем заголовок __TypeId__ с FQN продьюсерского класса.
        # Контракт между сервисами — JSON-схема, а не имя Java-класса.
        spring.json.add.type.headers: false
```

**Ключ:** строка (StringSerializer) — `ticker` или `pair`.
**Значение:** Java-объект → JSON через JsonSerializer.

**Заголовки сообщения:**
- `__TypeId__` **не записывается** (`spring.json.add.type.headers: false`). Раньше Spring Kafka по умолчанию писал в этот заголовок FQN продьюсерского класса (`com.financeapp.marketdata.dto.QuoteMessage`), что приводило к `ClassNotFoundException` на стороне portfolio-service — у него этого класса нет в classpath. Решение — отключить запись заголовка глобально на продьюсере и явно задавать целевой тип на консьюмере (см. §7). Подробности — `docs/learning-journal/014_fix_kafka_deserialization.md`.

**Acks:** default (`acks=1`) — продюсер ждёт ack от leader, не ждёт реплик. В одно-узловом кластере это эквивалент `acks=all`.

**Замечание про другие топики:** настройка `add.type.headers=false` применяется ко всем сообщениям продьюсера, включая `market-data.instruments` и `market-data.currencies`. Когда консьюмеры этих топиков «активируются», их потребуется аналогично настроить с явным целевым типом (выделенная `ContainerFactory`, как для quotes — см. §7).

---

## 7. Конфигурация Consumer (Portfolio Service)

```yaml
spring:
  kafka:
    bootstrap-servers: ${KAFKA_BOOTSTRAP_SERVERS:localhost:9092}
    consumer:
      group-id: portfolio-service
      auto-offset-reset: earliest
```

**Кастомный `KafkaConsumerConfig`** содержит **две** независимые фабрики, чтобы изолировать настройки десериализации топика `market-data.quotes` от остальных:

### 7.1. Общая фабрика — `kafkaListenerContainerFactory`

Используется листенерами топиков `market-data.instruments` и `market-data.currencies`.

- KEY: `ErrorHandlingDeserializer` обёртка над `StringDeserializer`
- VALUE: `ErrorHandlingDeserializer` обёртка над `JsonDeserializer`
- **Trusted packages:** `com.financeapp.portfolio.kafka, com.financeapp.marketdata.dto`
- Целевой тип резолвится из заголовка `__TypeId__` (унаследованное MVP-поведение). После того, как продьюсер перестал писать `__TypeId__` (см. §6), эти листенеры будут падать на десериализации до тех пор, пока им тоже не выделят отдельные фабрики с явным `VALUE_DEFAULT_TYPE` — известный технический долг.

### 7.2. Фабрика для `market-data.quotes` — `quotesListenerContainerFactory`

Используется единственным листенером `MarketDataConsumer#handleQuote`.

- KEY/VALUE-обёртки те же (`ErrorHandlingDeserializer` + `JsonDeserializer`)
- **`spring.json.use.type.headers = false`** — не читаем `__TypeId__` из заголовков (его всё равно нет благодаря §6, но защищаемся явно).
- **`spring.json.value.default.type = com.financeapp.portfolio.kafka.QuoteMessage`** — десериализуем тело сразу в локальный DTO portfolio-service.
- **Trusted packages намеренно НЕ заданы:** при `use.type.headers=false` они не используются.

**Зачем отдельная фабрика:** единственный способ дать `JsonDeserializer` свой `VALUE_DEFAULT_TYPE` именно под этот топик — выделить под него независимый `ConsumerFactory`. Иначе пришлось бы менять контракт остальных листенеров (instruments/currencies), что вне скоупа их собственных задач.

**При сбое десериализации** (любая из фабрик) сообщение пропускается (логируется), consumer не падает — заслуга `ErrorHandlingDeserializer`.

**Auto-commit:** Spring Kafka по умолчанию использует **manual ack-mode = batch**. Offset фиксируется после успешной обработки batch-а сообщений.

---

## 8. Гарантии доставки

### Типы доставки

Используется **at-least-once delivery**:
- Producer ждёт ack (`acks=1`) — сообщение точно записано в Kafka.
- Consumer обрабатывает сообщение и затем коммитит offset. Если consumer упал между обработкой и коммитом — после рестарта сообщение придёт повторно.

**Альтернатива (exactly-once)** требовала бы транзакционного producer-а и transactional consumer + idempotent producer; в учебном проекте не используется.

### Идемпотентность consumer-ов

Все три handler-а в Portfolio Service — **идемпотентны**:

| Handler | Почему идемпотентный |
|---------|----------------------|
| `handleQuote` | UPDATE одних и тех же полей одним и тем же значением → результат не меняется при повторе |
| `handleInstrument` | Upsert по уникальному `ticker` |
| `handleCurrencyRate` | Upsert по уникальному `pair` |

**Дубликаты безопасны.** Это критично, потому что at-least-once допускает повторы.

### Что происходит при перезапуске consumer

1. Consumer стартует, подключается к Kafka.
2. Запрашивает свой последний committed offset для group `portfolio-service`.
3. Начинает читать с этого offset+1.
4. Если offset не существует (новая group) — `auto-offset-reset=earliest` → читает все сообщения с самого начала топика.

**Compact policy + earliest** означает: при первом запуске consumer получит **по последнему сообщению на каждый ticker** (то есть актуальное состояние мира) — не нужно реплеить всю историю.

### Что происходит при недоступности Kafka

- **Producer** (Market Data Service): при попытке `send()` → таймаут → `KafkaProducerException`. В коде scheduler-а ловится try/catch, ошибка логируется, следующий запуск произойдёт по расписанию.
- **Consumer** (Portfolio Service): Spring Kafka бесконечно retry-ит подключение (с back-off). Логи будут спамить «Connection refused», но сервис не падает. После восстановления Kafka — consumer возобновляет работу с последнего committed offset.

### Что происходит при сбое обработки сообщения в consumer

Если handler выбросил исключение:
- Транзакция (`@Transactional`) откатывается.
- Spring Kafka **не коммитит** offset.
- Сообщение будет переотправлено (несколько раз; точное число настраивается через `RetryTemplate`, по умолчанию — несколько секунд retry, потом DLT, если настроен; в нашем случае DLT нет).
- При перманентной ошибке consumer может «застрять» — нужно мониторить lag.

### Order guarantees

- В рамках одной партиции — **строгий порядок**.
- Между партициями — нет гарантий.
- Так как `key=ticker`, сообщения по одному тикеру всегда в одной партиции → по одному тикеру порядок сохраняется.

---

## 9. Lag и мониторинг

```bash
# Список consumer groups
docker exec finance-kafka kafka-consumer-groups \
  --bootstrap-server kafka:29092 --list

# Lag по группе portfolio-service
docker exec finance-kafka kafka-consumer-groups \
  --bootstrap-server kafka:29092 \
  --describe --group portfolio-service
```

Поле `LAG > 0` — consumer не успевает или упал.

**Сброс offset (форс-реплей):**
```bash
docker compose stop portfolio-service

docker exec finance-kafka kafka-consumer-groups \
  --bootstrap-server kafka:29092 \
  --group portfolio-service --reset-offsets --to-earliest \
  --topic market-data.quotes --execute

docker compose start portfolio-service
```

---

## 10. Будущие топики (планируется)

В MVP реализованы только три топика «наружу» (от Market Data → Portfolio). В планах могут появиться:

- `portfolio.events` — события создания/обновления сделок и позиций (для Net Worth Service: реактивно подписываться на изменения портфеля вместо REST-вызова).
- `auth.user-events` — события регистрации пользователя (для будущего welcome-email сервиса).
- `networth.snapshots` — события создания снэпшотов (для аналитики).

Сейчас все эти потребности покрыты REST-вызовами или пользовательскими действиями.

---

## 11. Расхождения и заметки

- **`KAFKA_BOOTSTRAP_SERVERS` env у networth-service** — выставлен в docker-compose, но `@KafkaListener`-ов в коде нет. Заготовка под будущее. Пока избыточная конфигурация.
- **Topics создаются init-контейнером**, а не самими сервисами. Если init-контейнер упал — топики не создадутся, и producer/consumer выдадут warning «Topic not found, attempting to create». Default-настройка Spring Kafka НЕ создаёт топики автоматически — нужно либо вручную, либо через init-контейнер.
- **DTO между сервисами разные** (`com.financeapp.marketdata.dto.QuoteMessage` vs `com.financeapp.portfolio.kafka.QuoteMessage`). Контракт между сервисами — JSON-схема, а не Java-класс. С 014-задачи продьюсер не пишет `__TypeId__`, а консьюмер для quotes явно задаёт `VALUE_DEFAULT_TYPE = com.financeapp.portfolio.kafka.QuoteMessage` через `quotesConsumerFactory` (см. §7.2). Coupling по FQN-классу между сервисами — анти-паттерн в микросервисах.
