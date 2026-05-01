# 014. Фикс ClassNotFoundException при десериализации Kafka-сообщений котировок

**Дата:** 2026-05-01
**Шаг плана:** Технический долг (вне 22 шагов плана) — устранение бага из MVP-набора
**Время работы агента:** ~1.5 часа (Phase 1 — исследование, Phase 2 — реализация и проверка)

## Что было сделано

В `portfolio-service` при получении котировок из Kafka постоянно падал
`java.lang.ClassNotFoundException: com.financeapp.marketdata.dto.QuoteMessage`.
Причина — Spring Kafka `JsonSerializer` на стороне продьюсера (market-data-service)
писал FQN своего класса в заголовок `__TypeId__`, а консьюмер пытался загрузить
этот класс из своего classpath, где его нет (каждый сервис владеет своим
DTO-пакетом).

Фикс расцеплен на две стороны:

1. **market-data-service (producer):** в `application.yml` добавлено свойство
   `spring.kafka.producer.properties.spring.json.add.type.headers: false` —
   `JsonSerializer` больше не пишет `__TypeId__` в заголовки.
2. **portfolio-service (consumer):** в `KafkaConsumerConfig` создана отдельная
   `quotesConsumerFactory` + `quotesListenerContainerFactory` именно для топика
   `market-data.quotes`. Новая фабрика игнорирует `__TypeId__`
   (`USE_TYPE_INFO_HEADERS=false`) и десериализует тело сразу в локальный
   `com.financeapp.portfolio.kafka.QuoteMessage` (`VALUE_DEFAULT_TYPE`).
   `@KafkaListener#handleQuote` переключён на новую фабрику через
   `containerFactory = "quotesListenerContainerFactory"`. Существующая общая
   фабрика, обслуживающая топики `instruments` и `currencies`, **не тронута**.

Изменённые файлы (только то, что относится к данной задаче):

- `services/market-data-service/src/main/resources/application.yml` (+7 строк)
- `services/portfolio-service/src/main/java/com/financeapp/portfolio/config/KafkaConsumerConfig.java` (рефакторинг + новая пара бинов)
- `services/portfolio-service/src/main/java/com/financeapp/portfolio/kafka/MarketDataConsumer.java` (+1 атрибут `containerFactory` на одном листенере + комментарий)

DTO `com.financeapp.portfolio.kafka.QuoteMessage` уже существовал и
**побайтово совпадал по полям** с продьюсерским — менять не пришлось.

## Какие технологии и концепции задействованы

- **Spring Kafka `JsonSerializer` / `JsonDeserializer`** — мост между Java-объектами
  и JSON-байтами в Kafka-сообщениях. По умолчанию `JsonSerializer` записывает
  служебный заголовок `__TypeId__` с FQN передаваемого класса, чтобы консьюмер
  мог автоматически десериализовать в «такой же» класс. Аналогия из QA: как
  Allure прицепляет к шагу теста id класса — удобно для трассировки, но если
  отчёт открывают в другом окружении без этого класса в classpath — упадёт.

- **`__TypeId__` header — антипаттерн в микросервисах.** Заголовок жёстко
  связывает продьюсера и консьюмера по **полному имени Java-класса**. Это
  ломает базовое свойство микросервисов — независимое развитие. Контракт
  должен быть на уровне **JSON-структуры**, а не имени класса. Поэтому в
  межсервисной интеграции `add.type.headers` следует выключать всегда.

- **`USE_TYPE_INFO_HEADERS=false` + `VALUE_DEFAULT_TYPE`** — пара настроек на
  стороне консьюмера, которая говорит десериализатору: «не смотри в заголовки,
  всегда грузи в этот один тип». Аналогия: как контракт API — клиент знает,
  что вернёт сервер, и парсит в свой тип, не доверяя заголовкам.

- **`ConcurrentKafkaListenerContainerFactory` per topic.** Кафка-листенер в
  Spring выбирает фабрику по имени бина. Можно завести несколько фабрик с
  разными десериализаторами — например, для каждого топика свой типизированный
  консьюмер. Минус — больше boilerplate, плюс — каждый топик независим.

- **`ErrorHandlingDeserializer`** — обёртка над «настоящим» десериализатором.
  Если внутренний `JsonDeserializer` падает (например, на битом JSON или
  ClassNotFoundException) — она ловит исключение, сообщение помечается как
  «poison», но контейнер продолжает работать. Без неё один битый message
  остановил бы весь потребитель навсегда (он бы крутился в ретраях).

- **Compact-топики Kafka** — `cleanup.policy=compact` (как в нашем
  `market-data.quotes`) хранит **последнее** значение по каждому ключу.
  Поэтому «отравленные» сообщения остаются в топике до тех пор, пока продьюсер
  не пришлёт новый payload по тому же ключу. Это и причина того, что просто
  пересобрать сервис недостаточно — нужен целевой сброс Kafka-volume'а.

## Архитектурные решения в этом шаге

### Вариант B (отдельная фабрика для quotes), а не Вариант A (общая)

Альтернативой было выставить `USE_TYPE_INFO_HEADERS=false` +
`VALUE_DEFAULT_TYPE=QuoteMessage` на **общей** фабрике консьюмера. Это
немедленно сломало бы листенеры `instruments` и `currencies` — у них тип по
умолчанию станет `QuoteMessage`, и десериализатор начнёт ругаться на
«лишние» поля чужого DTO.

Принцип «маленькие итеративные шаги» из CLAUDE.md прямо требует не лезть в
out-of-scope. Поэтому выбран Вариант B: новая фабрика только для quotes.
Старая фабрика остаётся как была — `instruments` и `currencies` продолжают
падать с тем же ClassNotFoundException, но это вне скоупа задачи и
зафиксировано в разделе `## Обнаружено вне скоупа` ниже.

### Декомпозиция producer/consumer DTO

DTO нельзя «расшарить» через общую gradle-библиотеку, потому что это создаст
обратную связь: изменение поля в продьюсере потребует пересборки и редеплоя
консьюмера. Каждый сервис владеет своим DTO; контракт — структура JSON,
зафиксированная в `docs/analytics/kafka-integration.md`. Совпадение полей
поддерживается ревью и интеграционными тестами (последних в проекте пока нет).

### Trusted packages в новой фабрике — намеренно опущены

`JsonDeserializer.TRUSTED_PACKAGES` имеет смысл только когда десериализатор
читает FQN из заголовков. При `USE_TYPE_INFO_HEADERS=false` это свойство
не используется. В новой `quotesConsumerFactory` оно не указывается — меньше
конфигурации, меньше места для ошибки.

## Ключевые фрагменты кода с пояснениями

### Producer (market-data-service): отключение __TypeId__

```yaml
spring:
  kafka:
    producer:
      key-serializer: org.apache.kafka.common.serialization.StringSerializer
      value-serializer: org.springframework.kafka.support.serializer.JsonSerializer
      properties:
        # Не пишем заголовок __TypeId__ с FQN продьюсерского класса.
        # Иначе консьюмеры из других сервисов, у которых нет класса
        # com.financeapp.marketdata.dto.QuoteMessage в classpath, падают
        # с ClassNotFoundException при попытке загрузить тип из заголовка.
        spring.json.add.type.headers: false
```

`spring.kafka.producer.properties.*` — общий «канал» Spring Kafka для проброса
произвольных свойств в `Map<String,Object>` продьюсера. Точечные настройки
(`key-serializer`, `value-serializer`) идут отдельно; всё, что Spring Kafka
не вынес в отдельные ключи — через `properties:`.

### Consumer (portfolio-service): отдельная фабрика для quotes

```java
/**
 * Отдельная ConsumerFactory именно для топика market-data.quotes.
 * USE_TYPE_INFO_HEADERS=false говорит десериализатору: «не смотри в заголовки,
 * всегда десериализуй в указанный default тип». Целевой тип — локальный
 * portfolio.kafka.QuoteMessage. Это разрывает связку по FQN-классу с продьюсером.
 */
@Bean
public ConsumerFactory<String, QuoteMessage> quotesConsumerFactory() {
    Map<String, Object> props = baseProps();
    props.put(JsonDeserializer.USE_TYPE_INFO_HEADERS, false);
    props.put(JsonDeserializer.VALUE_DEFAULT_TYPE,
            "com.financeapp.portfolio.kafka.QuoteMessage");
    // trusted.packages намеренно не указываем — при USE_TYPE_INFO_HEADERS=false
    // эта настройка не используется.
    return new DefaultKafkaConsumerFactory<>(props);
}

@Bean
public ConcurrentKafkaListenerContainerFactory<String, QuoteMessage> quotesListenerContainerFactory() {
    ConcurrentKafkaListenerContainerFactory<String, QuoteMessage> factory =
            new ConcurrentKafkaListenerContainerFactory<>();
    factory.setConsumerFactory(quotesConsumerFactory());
    return factory;
}
```

`baseProps()` — общий приватный метод, который возвращает свежий `HashMap`
с `bootstrap-servers`, `group-id`, `auto-offset-reset` и обёрткой
`ErrorHandlingDeserializer`. Базовые свойства идентичны для обеих фабрик —
DRY, и нет соблазна забыть `ErrorHandlingDeserializer` в новой фабрике.

### Wire листенера на новую фабрику

```java
// Используем выделенную фабрику quotesListenerContainerFactory, которая
// игнорирует __TypeId__ из заголовков и десериализует тело сразу
// в локальный portfolio.kafka.QuoteMessage. Так мы не зависим от FQN
// продьюсерского класса (находится в чужом сервисе market-data-service).
@KafkaListener(topics = "market-data.quotes", groupId = "portfolio-service",
        containerFactory = "quotesListenerContainerFactory")
@Transactional
public void handleQuote(QuoteMessage quote) { ... }
```

Изменение точечное: только атрибут `containerFactory` и комментарий. Тело
метода и сигнатура (с локальным DTO) не тронуты — они изначально были
правильными, не работала только инфраструктура десериализации.

## Принятые допущения

- **Допущение:** Кросс-совместимость JSON-payload между старым (с
  `__TypeId__`) и новым (без него) форматами не требуется — после фикса
  старые «отравленные» сообщения в Kafka должны быть удалены через сброс
  volume'а `finance-app_kafka-data`.
- **Альтернативы:** Включить десериализатору одновременно
  `USE_TYPE_INFO_HEADERS=false` И оставить старый код продьюсера, чтобы он
  ещё какое-то время писал заголовок. Тогда без сброса Kafka работало бы.
- **Почему выбрано это:** В учебном проекте нет требования backward
  compatibility; запуск через `docker volume rm finance-app_kafka-data`
  допустим. Зато код одной из сторон чище.
- **Как откатить, если неверно:** Включить
  `spring.json.add.type.headers: true` обратно (или просто удалить строку —
  это значение по умолчанию). Консьюмер при этом продолжит работать
  правильно, потому что `USE_TYPE_INFO_HEADERS=false` игнорирует входящий
  заголовок независимо от его наличия.

## Обнаружено вне скоупа

**Та же проблема существует для топиков `market-data.instruments` и
`market-data.currencies`.** Их листенеры в `MarketDataConsumer` всё ещё
используют общую `kafkaListenerContainerFactory`, которая читает
`__TypeId__` из заголовков и пытается загрузить
`com.financeapp.marketdata.dto.InstrumentMessage` /
`com.financeapp.marketdata.dto.CurrencyRateMessage` — этих классов нет в
classpath portfolio-service.

Фикс продьюсера (`add.type.headers=false`) **глобален** для всего
`market-data-service` и распространяется на все три топика, которые он
публикует. На момент написания этой записи активно публикуются только
котировки (`updateQuotes` cron `0 */30 10-18 * * MON-FRI`); планируемые
расписания для `instruments` (`0 0 7 * * *`) и `currencies` (`0 0 18 * * *`)
проверены в логах — они тоже отрабатывают согласно cron, но потенциальные
проблемы консьюмера будут обнаружены только при следующем срабатывании
расписания этих листенеров.

Когда потоки `instruments` / `currencies` потребуются «вживую», их
консьюмеры в portfolio-service (и в любых других сервисах, которые
подключатся) необходимо настроить аналогично:
- завести отдельные `ContainerFactory` с `USE_TYPE_INFO_HEADERS=false` и
  явным `VALUE_DEFAULT_TYPE`,
- переключить `@KafkaListener` на эти фабрики,
- проверить, что локальные DTO в portfolio-service существуют и совпадают
  по полям.

Это известная задача на будущее, **намеренно вне скоупа** этого фикса
согласно требованию задачи.

## Ключевые ссылки для углублённого изучения

- [Spring Kafka — Serialization, Deserialization, Message Conversion](https://docs.spring.io/spring-kafka/reference/kafka/serdes.html) — официальная документация по JSON (де)сериализации.
- [JsonDeserializer — Type Mapping](https://docs.spring.io/spring-kafka/reference/kafka/serdes.html#json-trusted-mapping-types) — как `__TypeId__` и trusted-packages работают вместе.
- [Spring Kafka — Configuring a `ConsumerFactory`](https://docs.spring.io/spring-kafka/reference/kafka/receiving-messages.html#kafka-listener-annotation) — как несколько фабрик уживаются в одном приложении.
- [Confluent — Schema Evolution and Compatibility](https://docs.confluent.io/platform/current/schema-registry/avro.html) — почему FQN-coupling антипаттерн (там же — мотивация Schema Registry на будущее).

## Возможные проблемы и подводные камни

- **Compact-топики не «забывают» битые сообщения.** До сброса
  `finance-app_kafka-data` старые отравленные payload'ы с `__TypeId__`
  оставались в логе и продолжали падать у консьюмера на каждом ребалансе.
  Перезапуск контейнеров без сброса volume не помогает.
- **`VALUE_DEFAULT_TYPE` принимает строку, а не `Class<?>`.** Если опечатка в
  FQN — Spring Kafka не упадёт на старте, а молча начнёт падать на каждом
  сообщении в рантайме. Стоит покрыть тестами.
- **`ErrorHandlingDeserializer`** ловит исключения, но без явного
  `CommonErrorHandler` poisoned-сообщения тихо «теряются» из обработки
  (offset комитится). В нашем случае это допустимо — следующая котировка по
  тому же ключу перезапишет состояние. В критических сценариях нужен DLT
  (dead-letter topic).
- **Глобальный `add.type.headers=false` на producer'е затрагивает все
  топики**. Любой будущий консьюмер этого продьюсера должен явно знать,
  во что десериализовать сообщение (через `@KafkaListener` с типизированным
  параметром + соответствующая фабрика).
- **Совместимость DTO — на ревью.** Если кто-то добавит поле в продьюсерский
  `QuoteMessage`, локальный DTO консьюмера придётся обновить вручную.
  Jackson по умолчанию игнорирует unknown-поля (мы не выставляли
  `FAIL_ON_UNKNOWN_PROPERTIES=true`), поэтому несовпадение не сразу заметно.

## Связь с предыдущими шагами

- Шаг **011** (`full_integration.md`) — там был добавлен Kafka consumer в
  portfolio-service, который как раз и содержал зашитую проблему: листенер
  использовал `containerFactory = "kafkaListenerContainerFactory"` без
  выключения `USE_TYPE_INFO_HEADERS` и без `VALUE_DEFAULT_TYPE`.
- Шаг **013** (`system_analysis_artifacts.md`) — в `kafka-integration.md`
  уже отмечено, что договор между сервисами должен быть на уровне JSON,
  а не Java-классов; этот фикс приводит реализацию в соответствие
  с задокументированной архитектурой.
- Сегодняшний предыдущий точечный фикс (удаление orphan Kafka из
  networth-service) и эта задача — оба относятся к чистке Kafka-инфраструктуры
  по результатам аудита `PROJECT_STATUS_REPORT_2026-05-01.md` (раздел
  «Средние проблемы»).

## Верификация

1. Поднят стек, воспроизведена ошибка до фикса:
   ```
   Caused by: java.lang.ClassNotFoundException: com.financeapp.marketdata.dto.QuoteMessage
   ```

2. После применения фикса выполнен **целевой сброс Kafka-volume'а** (без
   потери данных в БД):
   ```bash
   docker compose stop kafka kafka-init market-data-service portfolio-service
   docker compose rm -f kafka kafka-init market-data-service portfolio-service
   docker volume rm finance-app_kafka-data
   docker compose up -d --build
   ```
   `kafka-init` корректно отработал на свежем volume благодаря
   `--if-not-exists` в `infrastructure/kafka/create-topics.sh` — топики
   созданы при старте, никаких deviations не потребовалось.

3. **Тест 1 (синтетическая котировка через CLI):**
   ```bash
   echo 'SBER:{"ticker":"SBER","board":"TQBR","price":300.50,...}' \
     | docker exec -i finance-kafka kafka-console-producer \
         --bootstrap-server kafka:29092 --topic market-data.quotes \
         --property "parse.key=true" --property "key.separator=:"
   ```
   После создания тестовой позиции SBER через REST консьюмер залогировал:
   ```
   c.f.portfolio.kafka.MarketDataConsumer : Обновлена цена SBER = 300.50 для 1 позиций
   ```

4. **Тест 2 (реальный продьюсер по cron @ 18:30):**
   ```
   c.f.m.scheduler.MarketDataScheduler : Начало обновления котировок...
   c.f.marketdata.client.MoexApiClient : Получено 8 котировок с MOEX (board=TQBR)
   c.f.m.scheduler.MarketDataScheduler : Обновлено 8 котировок
   c.f.portfolio.kafka.MarketDataConsumer : Обновлена цена SBER = 320.35 для 1 позиций
   ```

5. **`docker compose logs portfolio-service --since 10m | grep "ClassNotFoundException.*QuoteMessage"`**
   → 0 результатов.

6. **`docker compose ps`** → все 12 долгоживущих контейнеров healthy
   (kafka-init корректно завершился после создания топиков).

7. Данные в БД сохранены (auth/portfolio/planner/networth volumes не
   тронуты).
