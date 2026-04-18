# 013. Аналитические артефакты системы (System Analysis)

**Дата:** 2026-04-18
**Шаг плана:** Аналитика (BA/SA) — финализация документации
**Время работы агента:** ~2 часа

## Что было сделано

Создан полный набор аналитических артефактов для Finance App. Все документы написаны на русском, полностью основаны на реальном Java-коде сервисов (DTO, контроллеры, сущности, миграции, Kafka-handlers). Никаких «домыслов» — каждое утверждение проверено по коду.

### Созданные документы (в `docs/analytics/`)

| # | Файл | Объём | Назначение |
|---|------|-------|------------|
| 1 | `glossary.md` | ~70 терминов | Единый словарь бизнес- и технических терминов |
| 2 | `api-specification.md` | 29 эндпоинтов | Полная спецификация всех HTTP-API с DTO, валидациями, кодами ошибок |
| 3 | `error-catalog.md` | 8 категорий | Каталог HTTP-ошибок (исключения → статусы → JSON-тела) |
| 4 | `data-model.md` | 4 БД, 11 таблиц | Схема всех PostgreSQL-баз + 5 Mermaid ER-диаграмм |
| 5 | `kafka-integration.md` | 3 топика | Спецификация Kafka: форматы, расписания, sequence-диаграммы, гарантии доставки |
| 6 | `integration-map.md` | C4 + 5 sequence | Полная карта взаимодействий: REST, Kafka, внешние API, сетевая топология |
| 7 | `business-rules.md` | 39 правил | Бизнес-правила с формулами (VWAP, P&L, сложный процент, Net Worth) и числовыми примерами |
| 8 | `user-stories.md` | 32 истории | User Stories с Acceptance Criteria по всем модулям |

### Что было сделано перед написанием

Перед составлением артефактов проведено глубокое реверс-инжиниринг через 5 параллельных агентов, которые извлекли:
- Все REST-контроллеры с подписями методов и кодами ответов
- Все DTO с полным набором валидационных аннотаций (`@NotNull`, `@DecimalMin`, `@Size` и т.д.) и их параметрами
- Все JPA-сущности и Liquibase-миграции (источник истины — миграции, не сущности)
- Бизнес-логику сервисов (формулы расчётов в BigDecimal с округлениями)
- Kafka-конфигурации (producer/consumer factories, trusted packages)
- Spring Security и JWT-фильтры (с конкретным JJWT-кодом верификации)
- Глобальные обработчики исключений (`@RestControllerAdvice`)

## Какие технологии и концепции задействованы

- **Reverse engineering от кода к спецификации** — обратный путь: обычно сначала пишут SRS, потом код. Здесь мы сделали наоборот: код (он уже работает) → формальная аналитика. Это типичная задача системного аналитика, который пришёл на legacy-проект.

- **Mermaid-диаграммы (ER, sequence, C4)** — текстовый DSL для диаграмм. Преимущество: версионируется в git, легко править, рендерится в GitHub/GitLab/IDE без отдельного редактора. Аналогия из QA: как TestNG XML описывает тест-сьют — текстом, без UI.

- **Acceptance Criteria в формате Given-When-Then (Gherkin)** — стандарт BDD. Each AC описывает один тест-кейс: предусловия → действие → ожидаемый результат. QA-инженер легко конвертирует в Cucumber/Karate/Selenide-тесты.

- **C4 model** — иерархия диаграмм: Context → Container → Component → Code. Здесь использован Container-уровень: контейнеры (services, БД, Kafka), без деталей внутри них.

- **Liquibase как источник истины для схемы БД** — потому что Hibernate-сущности могут «соврать» (ddl-auto: validate означает, что сущность должна СООТВЕТСТВОВАТЬ схеме, но автор сущности может ошибиться в `@Column(name=...)`. Источник истины — Liquibase changelog YAML.

- **At-least-once delivery + идемпотентность** — стандартный паттерн обработки Kafka-сообщений. Kafka гарантирует «не потеряет», но не гарантирует «не дублирует». Поэтому handler должен быть таким, чтобы повторное выполнение не ломало данные.

- **Token Rotation** — security-паттерн для refresh-токенов. На каждый refresh старый токен инвалидируется, выдаётся новый. Защита от долгоживущих утечек.

## Архитектурные решения в этом шаге

### Источник истины при противоречиях кода и старых документов
Если, например, в `architecture_overview.md` указано «portfolio-service использует MongoDB», а в коде PostgreSQL — **код побеждает**. Старая документация исправляется.

В нашем случае ни одного критичного противоречия не нашлось — старая аналитика (`mvp_decisions.md`, `architecture_overview.md`) хорошо соответствует коду.

### Никаких ссылок на дополнительные внешние артефакты
Каждый из 8 документов **самодостаточен**. Читатель API-spec не должен открывать data-model, чтобы понять структуру ответа эндпоинта. Это даёт некоторое дублирование (например, поля `TradeResponse` повторяются в `api-specification.md` и `data-model.md`), но критично для удобства чтения.

### Не описывать функциональность, которой нет
Например, **реализованный P&L** (от закрытых позиций) — отдельная фича, в коде её нет. В `business-rules.md` прямо указано, что её **нет**, и помечено как «известное ограничение MVP». Аналогично — мультивалютность, дивиденды.

### `error-catalog.md` отдельный документ, а не часть API spec
Альтернатива — описывать ошибки рядом с каждым эндпоинтом. Так и сделано в `api-specification.md` (каждый эндпоинт имеет таблицу «Ошибки»). Но `error-catalog.md` даёт **обратную проекцию**: «Вот ErrorResponse — какие исключения его порождают, в каких сервисах». Полезно для тестировщика, который пишет тест-кейсы на негативные сценарии.

### User Stories группируются по модулям, не по приоритету
Альтернатива — приоритизация (P0/P1/P2). Но поскольку мы документируем **уже реализованную** функциональность, приоритет не имеет смысла. Группировка по модулям удобнее для тест-дизайна.

## Ключевые фрагменты кода с пояснениями

### Извлечение формулы VWAP из Java-кода

В коде:
```java
// PortfolioCalculationService.recalculatePosition()
int buyQuantity = 0;
BigDecimal buyTotal = BigDecimal.ZERO;
for (Trade trade : trades) {
    if (trade.getTradeType() == TradeType.BUY) {
        buyQuantity += trade.getQuantity();
        buyTotal = buyTotal.add(
            trade.getPrice().multiply(BigDecimal.valueOf(trade.getQuantity()))
        );
    }
}
BigDecimal averagePrice = buyTotal.divide(
    BigDecimal.valueOf(buyQuantity), 6, RoundingMode.HALF_UP
);
```

В `business-rules.md`:

> $$\text{VWAP} = \frac{\sum_{i \in BUY} (\text{price}_i \times \text{quantity}_i)}{\sum_{i \in BUY} \text{quantity}_i}$$
>
> **Округление:** до 6 знаков, HALF_UP.
> **Важно:** в формуле учитываются ТОЛЬКО BUY-сделки.

Дальше — числовой пример, чтобы QA смог построить тест.

### Выявление расхождения «есть консьюмер группа, но нет listener»

В коде `networth-service/application.yml`:
```yaml
spring:
  kafka:
    bootstrap-servers: ${KAFKA_BOOTSTRAP_SERVERS:localhost:9092}
    consumer:
      group-id: networth-service
```

Но `grep -r '@KafkaListener' services/networth-service` — ничего не находит.

Вывод занесён в `kafka-integration.md`:
> `KAFKA_BOOTSTRAP_SERVERS` env у networth-service выставлен в docker-compose, но `@KafkaListener`-ов в коде нет. Заготовка под будущее. Пока избыточная конфигурация.

Этот тип «orphan-конфигурации» легко пропустить, если только смотреть на YAML. Системный анализ должен сводить YAML и Java вместе.

### Mermaid sequence-диаграмма для Net Worth с graceful degradation

```
sequenceDiagram
    par Параллельно собираем данные
        NS->>NDB: SELECT SUM(value) FROM assets WHERE user_id=1
        NDB-->>NS: totalAssets=750000
    and
        NS->>NDB: SELECT SUM(value) FROM liabilities WHERE user_id=1
        NDB-->>NS: totalLiabilities=80000
    and
        NS->>PS: GET /api/v1/portfolio/summary
        alt portfolio-service доступен
            PS-->>NS: 200 + {totalValue: 30050, ...}
        else portfolio-service недоступен
            PS--xNS: timeout / 5xx
            NS->>NS: log.warn(...)<br/>portfolioValue = 0
        end
    end
```

`par/and` показывает, что три источника данных опрашиваются параллельно. `alt/else` показывает graceful degradation. Эта диаграмма — основа теста: «Останови portfolio-service, вызови /networth/summary — должен вернуть 200 с portfolioValue=0».

## Что нового можно узнать (ссылки)

- [Mermaid Sequence Diagrams](https://mermaid.js.org/syntax/sequenceDiagram.html) — синтаксис sequence-диаграмм
- [Mermaid ER Diagrams](https://mermaid.js.org/syntax/entityRelationshipDiagram.html) — для модели данных
- [C4 Model](https://c4model.com/) — иерархическая модель архитектурных диаграмм Саймона Брауна
- [BDD: Given-When-Then by Martin Fowler](https://martinfowler.com/bliki/GivenWhenThen.html) — про формат AC
- [Liquibase YAML changelog format](https://docs.liquibase.com/concepts/changelogs/yaml-format.html) — спецификация changelog-ов
- [JJWT (Java JWT)](https://github.com/jwtk/jjwt) — библиотека, используемая в auth-service и gateway

## Возможные проблемы и подводные камни

- **Документация устаревает быстрее кода.** Через 3 месяца этот набор может разойтись с реальностью. Лучший компромисс — генерировать часть из кода (например, OpenAPI spec из Spring + springdoc-openapi). Но для учебного проекта ручное описание полезно — оно заставляет ПРОЧИТАТЬ код, а не просто срендерить.

- **Mermaid-диаграммы плохо рендерятся в сложных случаях.** Очень большие sequence-диаграммы (>20 шагов) становятся нечитаемыми. Если поток сложнее — лучше разбить на несколько и связать ссылками.

- **Числовые примеры расчётов** (особенно сложного процента в planner) — точные значения вычислить вручную сложно из-за CALC_SCALE=10 и помесячного компаундинга. Я указал «приблизительно». QA при создании тестов должен получить точное эталонное значение, прогнав сам сервис.

- **Acceptance Criteria могут не покрывать НЕ-функциональные требования** (производительность, безопасность под нагрузкой, восстановление после disaster). Это нормально для функциональной аналитики, но для полного теста надо добавлять отдельные NFR-документы.

- **Расхождения между сервисами в названии полей `error`** — в auth-service это «Bad Request», в остальных — «Validation Error». Обнаружено при написании `error-catalog.md`. Это **технический долг**: желательно унифицировать. Пока задокументировано «как есть».

- **`category` в assets/liabilities** — enum значения в коде (`DEPOSIT, REAL_ESTATE, VEHICLE, CASH, OTHER`) не полностью совпадают со списком из README/PROJECT_STATUS_REPORT, где упоминалось «8 категорий». Источник истины — enum в коде. Несоответствие задокументировано в API spec.

## Связь с предыдущими шагами

- Шаг **011** (full integration) и **012** (project finalization) дали стабильное состояние кода, на котором можно было основать аналитику.
- Документы дополняют, но не дублируют:
  - `architecture_overview.md` — высокоуровневая архитектура (cluster-уровень)
  - `mvp_decisions.md` — принятые решения и их альтернативы
  - **новые `analytics/*` документы** — формальная спецификация уже реализованного MVP
- Гайды из шага 012 (`docs/guides/local-setup.md`, `service-testing-guide.md`, `troubleshooting.md`) — операционная документация (как запустить и проверить).
  Гайды этого шага — аналитическая документация (что система должна делать и как именно).

Вместе три набора документации (architecture, analytics, guides) дают полное покрытие проекта от уровня бизнес-аналитика до DevOps-инженера.

Следующий разумный шаг — `7.2` (CI/CD GitHub Actions), который теперь сможет ссылаться на `business-rules.md` для написания корректных тестов и на `error-catalog.md` для негативных сценариев.
