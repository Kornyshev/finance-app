# 011. Полная интеграция — Kafka consumers, фронтенд и Docker Compose

**Дата:** 2026-04-13
**Шаг плана:** Шаги 3.2, 6.2, 6.3, 6.4, 7.1 из implementation_plan.md
**Время работы агента:** ~1 час

## Что было сделано

Выполнена финализация MVP: добавлены недостающие Kafka-консьюмеры, реализованы все фронтенд-страницы и настроена полная Docker-оркестрация.

### Бэкенд (portfolio-service — шаг 3.2)
- **Kafka consumers** для трёх топиков: `market-data.quotes`, `market-data.instruments`, `market-data.currencies`
- **Новые entity**: `Instrument` (справочник инструментов), `CurrencyRate` (курсы валют)
- **Liquibase миграции**: 004 (instruments), 005 (currency_rates)
- **Новые эндпоинты**: `GET /allocation` (круговая диаграмма), `GET /pnl` (столбчатая диаграмма)
- **Обновлён** `PortfolioPositionResponse` — добавлено поле `instrumentName`
- **12 unit-тестов** для `MarketDataConsumer`

### Фронтенд (шаги 6.2, 6.3, 6.4)
- **PortfolioView**: таблица позиций с сортировкой, круговая и столбчатая диаграммы (Chart.js), модалки для сделки и CSV-импорта
- **PlannerView**: 4 ползунка с debounce-пересчётом, линейный график, таблица по годам
- **NetWorthView**: CRUD активов/обязательств, снэпшоты, график динамики
- **DashboardView**: виджеты Net Worth, Portfolio, Forecast + навигационные карточки
- **API-клиенты**: `portfolio.ts`, `planner.ts`, `networth.ts`
- **Pinia stores**: `portfolioStore`, `plannerStore`, `networthStore`
- **Типы**: `portfolio.ts`, `planner.ts`, `networth.ts`

### Инфраструктура (шаг 7.1)
- **docker-compose.yml**: 13 сервисов (4 БД + Kafka + kafka-init + 6 микросервисов + frontend)
- **Healthchecks** для всех сервисов с `depends_on: condition: service_healthy`
- **Prometheus**: раскомментированы targets для всех 6 микросервисов
- **Frontend nginx.conf**: добавлен API proxy к api-gateway
- **README.md**: обновлён раздел "Быстрый старт" с рабочими командами

## Какие технологии и концепции задействованы

- **@KafkaListener (Spring Kafka)** — аннотация для подписки на Kafka-топики. Аналогия из QA: это как подписка на webhook — когда в топик приходит сообщение, вызывается метод. Spring автоматически десериализует JSON в Java-объект.

- **JsonDeserializer + Trusted Packages** — Kafka по умолчанию не позволяет десериализовать произвольные классы (защита от атак). Мы явно указываем, из каких пакетов разрешена десериализация.

- **Chart.js + vue-chartjs** — библиотека для визуализации данных в браузере. `vue-chartjs` — обёртка, которая превращает Chart.js в Vue-компоненты (`<Pie>`, `<Bar>`, `<Line>`).

- **Pinia stores** — централизованное хранилище состояния для Vue 3. Аналогия из QA: это как Page Object в UI-тестах — инкапсулирует взаимодействие с данными, а компоненты только отображают.

- **Docker Compose depends_on + healthcheck** — оркестрация порядка запуска. `condition: service_healthy` гарантирует, что сервис не стартует, пока зависимость не пройдёт healthcheck. Аналогия: как предусловие в тесте — если фикстура не готова, тест не начинается.

- **Promise.allSettled** — загрузка данных из нескольких сервисов параллельно на Dashboard. В отличие от `Promise.all`, не прерывается при ошибке одного из запросов — остальные виджеты всё равно отобразятся.

## Архитектурные решения в этом шаге

### Kafka Consumer обновляет ВСЕ позиции по тикеру
Когда приходит котировка SBER=250, обновляются позиции **всех** пользователей с SBER, а не одного. Это правильно: цена акции одинакова для всех. Альтернатива — обновлять по запросу пользователя — была бы медленнее и создавала бы нагрузку на внешний API.

### Frontend использует totalInvested как fallback для currentValue
Если Kafka ещё не прислал цену, таблица показывает `totalInvested` вместо пустоты. Пользователь видит хотя бы сумму вложений, а не "нет данных".

### Dashboard использует Promise.allSettled
Если один сервис не отвечает (например, planner-service), остальные виджеты всё равно отображаются. Graceful degradation на уровне UI.

## Ключевые фрагменты кода с пояснениями

```java
// Kafka consumer: обновление цены для всех пользователей с данным тикером
@KafkaListener(topics = "market-data.quotes", groupId = "portfolio-service")
@Transactional
public void handleQuote(QuoteMessage quote) {
    // Находим ВСЕ позиции по тикеру (все пользователи)
    List<PortfolioPosition> positions = positionRepository.findByTicker(quote.getTicker());
    for (PortfolioPosition position : positions) {
        position.setCurrentPrice(quote.getPrice());
        // Пересчитываем P&L: currentValue = цена × кол-во, pnl = currentValue - totalInvested
        BigDecimal currentValue = quote.getPrice()
                .multiply(BigDecimal.valueOf(position.getTotalQuantity()));
        position.setCurrentValue(currentValue);
        position.setUnrealizedPnl(currentValue.subtract(position.getTotalInvested()));
    }
}
```

```typescript
// Debounce-пересчёт на фронтенде: график обновляется через 300мс после последнего изменения ползунка
watch(() => [store.params.initialCapital, store.params.monthlySavings,
             store.params.expectedReturn, store.params.horizonYears], () => {
  if (debounceTimer) clearTimeout(debounceTimer)
  debounceTimer = setTimeout(() => { store.calculate() }, 300)
}, { deep: true })
```

```yaml
# Docker Compose: порядок запуска с healthcheck
auth-service:
  depends_on:
    auth-db:
      condition: service_healthy  # Ждём, пока PostgreSQL не будет ready
  healthcheck:
    test: ["CMD-SHELL", "wget -qO- http://localhost:8081/actuator/health || exit 1"]
```

## Что нового можно узнать (ссылки)

- [Spring Kafka — Consumer](https://docs.spring.io/spring-kafka/reference/kafka/receiving-messages/listener-annotation.html) — официальная документация по @KafkaListener
- [Chart.js — Getting Started](https://www.chartjs.org/docs/latest/getting-started/) — визуализация данных
- [Docker Compose — depends_on](https://docs.docker.com/reference/compose-file/services/#depends_on) — управление зависимостями

## Возможные проблемы и подводные камни

- **Kafka Trusted Packages**: если producer использует другой пакет для DTO (например, `com.financeapp.marketdata.dto`), а consumer — свой (`com.financeapp.portfolio.kafka`), нужно указать оба в `TRUSTED_PACKAGES`. Иначе десериализация упадёт.
- **Docker build context**: все Dockerfiles используют `context: .` (корень проекта), потому что Gradle build нуждается в корневых файлах (settings.gradle.kts, gradlew). Из папки сервиса Gradle не соберётся.
- **Порядок запуска**: networth-service зависит от portfolio-service (REST-вызов). Если portfolio-service не успеет стартовать, net worth вернёт portfolioValue=0 (graceful degradation), а не 500.

## Связь с предыдущими шагами

Этот шаг замыкает все предыдущие:
- **Шаг 3.2** (Kafka consumer) связывает Market Data Service (шаг 2.1) с Portfolio Service (шаг 3.1): котировки наконец обновляют цены в позициях
- **Шаги 6.2-6.4** превращают фронтенд-скелет (шаг 6.1) в работающее приложение
- **Шаг 7.1** объединяет всё в единый docker-compose: БД (шаг 0.2) + все сервисы + фронтенд
- Теперь система полностью функциональна: от регистрации до просмотра портфеля с реальными данными
