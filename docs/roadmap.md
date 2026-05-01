# Project Roadmap

Обзор технического долга и планируемой работы. Раздел MVP описывает
работы, которые планируются после завершения текущего MVP-скоупа
(см. `docs/analytics/mvp_decisions.md` для определения скоупа).

## Технический долг

### SpringDoc OpenAPI integration

**Статус:** Решение принято в `mvp_decisions.md` Q20, реализация отложена.

**Что нужно:** Подключить `springdoc-openapi-starter-webmvc-ui` во все
backend-сервисы, обеспечить доступность Swagger UI и `/v3/api-docs`,
аннотировать ключевые контроллеры (`@Operation`, `@ApiResponse`,
`@Schema` где это улучшает читаемость).

**Зачем:** Автогенерация OpenAPI-спецификации из кода устраняет
расхождение между документацией и реальностью; Swagger UI ускоряет
ручное тестирование; даёт стандартный machine-readable contract для
будущих клиентов.

**Скоуп:** Каждый из 6 сервисов
(`api-gateway`, `auth-service`, `portfolio-service`,
`planner-service`, `networth-service`, `market-data-service`).

## Post-MVP

### Брокерские адаптеры импорта сделок

**Статус:** Решение MVP — generic CSV-импорт
(см. `mvp_decisions.md` Q4). Адаптеры под конкретные брокерские
форматы — отдельные задачи.

#### Тинькофф адаптер

Парсер выгрузки операций из Тинькофф Инвестиции (формат на момент
реализации задачи). Отображает поля Тинькофф на канонический формат,
с которым работает `CsvImportService`. Паттерн: Anti-Corruption Layer.

#### БКС адаптер

Аналогично для БКС.

## Ссылки

- Решения по архитектуре: `docs/analytics/mvp_decisions.md`
- Бизнес-требования: `docs/analytics/finance_app_business_requirements.md`
- Журнал изменений: `docs/learning-journal/`
