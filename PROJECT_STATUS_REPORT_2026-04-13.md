# Отчёт о состоянии проекта Finance App

**Дата:** 13 апреля 2026  
**Предыдущий отчёт:** 9 апреля 2026  
**Версия:** 2.0

---

## 1. Что изменилось с прошлого отчёта (9 апреля)

### Краткая сводка

За 4 дня проект совершил скачок с **~60% до ~90% готовности MVP**. Были закрыты все ранее незавершённые шаги бэкенда и фронтенда.

### Что было сделано

**Бэкенд (portfolio-service, шаг 3.2):**
- Реализован Kafka consumer (`MarketDataConsumer`) с 3 слушателями: котировки, инструменты, курсы валют
- Создана entity `Instrument` (справочник инструментов) + Liquibase миграция 004
- Создана entity `CurrencyRate` (курсы валют) + Liquibase миграция 005
- Создан `KafkaConsumerConfig` с `JsonDeserializer` и trusted packages
- Добавлены 2 новых эндпоинта: `GET /allocation` и `GET /pnl`
- Обновлён `PortfolioPositionResponse` — добавлено поле `instrumentName`
- Обновлён `PortfolioQueryService` — методы `getAllocation()` и `getPnl()`
- Добавлен метод `findByTicker()` в `PortfolioPositionRepository`
- Написано **11 unit-тестов** для `MarketDataConsumerTest`

**Фронтенд (шаги 6.2, 6.3, 6.4):**
- Установлены зависимости `chart.js` и `vue-chartjs`
- Созданы 3 API-клиента: `portfolio.ts`, `planner.ts`, `networth.ts`
- Созданы 3 Pinia store: `portfolioStore`, `plannerStore`, `networthStore`
- Созданы 3 файла типов: `portfolio.ts`, `planner.ts`, `networth.ts`
- **PortfolioView** — полная реализация: таблица позиций с сортировкой, диаграммы, модалки сделки и CSV-импорта
- **PlannerView** — полная реализация: ползунки, график, таблица по годам, debounce 300мс
- **NetWorthView** — полная реализация: CRUD активов/обязательств, снэпшоты, график динамики
- **DashboardView** — полная реализация: 3 виджета (Net Worth, Портфель, Прогноз) + навигационные карточки

**Инфраструктура (шаг 7.1):**
- `docker-compose.yml` расширен с 7 до 13 контейнеров — добавлены все 6 микросервисов + frontend
- Healthchecks с `depends_on: condition: service_healthy` для всех сервисов
- `infrastructure/prometheus/prometheus.yml` — раскомментированы targets для всех 6 сервисов
- `frontend/nginx.conf` — добавлен `proxy_pass` для `/api/` к api-gateway
- README.md — обновлён раздел "Быстрый старт" с рабочими командами

**Документация:**
- Создан `docs/learning-journal/011_full_integration.md` — учебный журнал финальной интеграции

### Закрытые шаги плана

| Шаг | Название | Был 9 апреля | Стал 13 апреля |
|-----|----------|--------------|----------------|
| 3.2 | Portfolio + Kafka consumer | ❌ Не начат | ✅ Выполнен |
| 6.2 | Frontend: Portfolio | ❌ Заглушка | ✅ Выполнен |
| 6.3 | Frontend: Planner | ❌ Заглушка | ✅ Выполнен |
| 6.4 | Frontend: Net Worth + Dashboard | ❌ Заглушки | ✅ Выполнен |
| 7.1 | Полный Docker Compose | ❌ Не начат | ✅ Выполнен |

### Числовое сравнение

| Метрика | 9 апреля | 13 апреля | Изменение |
|---------|----------|-----------|-----------|
| Java-файлов (production) | 102 | 118 | +16 |
| Java-файлов (тесты) | 16 | 17 | +1 |
| Unit-тестов (@Test) | 104 | **115** | **+11** |
| Liquibase миграций | 9 | **11** | **+2** |
| Frontend-файлов в src/ | 18 | **27** | **+9** |
| Контейнеров в docker-compose | 7 | **13** | **+6** |
| Записей в учебном журнале | 18 | **19** | **+1** |

---

## 2. Общий статус проекта

### Процент готовности

| Область | 9 апреля | 13 апреля | Комментарий |
|---------|----------|-----------|-------------|
| Бэкенд | ~90% | **~100%** | Все сервисы реализованы, Kafka интеграция работает |
| Фронтенд | ~25% | **~85%** | Все страницы реализованы, диаграммы работают |
| Инфраструктура | ~50% | **~85%** | Полный Docker Compose, Prometheus targets активны |
| CI/CD | 0% | **0%** | GitHub Actions не созданы |
| **Общий MVP** | **~60%** | **~90%** | Осталось: CI/CD, Grafana dashboards, полировка |

### Статус сервисов

| Сервис | Статус | Комментарий |
|--------|--------|-------------|
| API Gateway | ✅ Полностью готов | Без изменений с 9 апреля |
| Auth Service | ✅ Полностью готов | Без изменений с 9 апреля |
| Portfolio Service | ✅ Полностью готов | **НОВОЕ:** Kafka consumer, /allocation, /pnl |
| Planner Service | ✅ Полностью готов | Без изменений с 9 апреля |
| Net Worth Service | ✅ Полностью готов | Без изменений с 9 апреля |
| Market Data Service | ✅ Полностью готов | Без изменений с 9 апреля |

---

## 3. Детальный статус по каждому микросервису

### 3.1 API Gateway — ✅ Полностью готов

**Порт:** 8080 | **Java-файлов:** 3 main + 2 test | **Тестов:** 17 | **Изменений с 9 апреля:** нет

**Маршруты:**

| Путь | Цель |
|------|------|
| `/api/v1/auth/**` | auth-service:8081 |
| `/api/v1/portfolio/**` | portfolio-service:8082 |
| `/api/v1/planner/**` | planner-service:8083 |
| `/api/v1/networth/**` | networth-service:8084 |

- JWT-валидация через `JwtAuthGlobalFilter` (shared secret с Auth Service)
- CORS разрешён для `http://localhost:5173`
- Публичные эндпоинты: `/api/v1/auth/register`, `/api/v1/auth/login`, `/api/v1/auth/refresh`, `/actuator/**`
- Kafka: нет
- Dockerfile: есть
- База данных: нет (stateless)

---

### 3.2 Auth Service — ✅ Полностью готов

**Порт:** 8081 | **Java-файлов:** 21 main + 2 test | **Тестов:** 21 | **Изменений с 9 апреля:** нет

**REST-эндпоинты:**

| Метод | Путь | Описание |
|-------|------|----------|
| POST | `/api/v1/auth/register` | Регистрация |
| POST | `/api/v1/auth/login` | Логин, получение JWT |
| POST | `/api/v1/auth/refresh` | Обновление JWT |
| GET | `/api/v1/auth/me` | Текущий пользователь (JWT) |

- JWT: access token (1 час) + refresh token (30 дней, rotation)
- Пароли: BCrypt (strength=10)
- Kafka: нет
- Liquibase: 2 миграции (users, refresh_tokens)
- Dockerfile: есть

---

### 3.3 Portfolio Service — ✅ Полностью готов

**Порт:** 8082 | **Java-файлов:** 38 main + 4 test | **Тестов:** 34 | **ЗНАЧИТЕЛЬНЫЕ ИЗМЕНЕНИЯ с 9 апреля**

**REST-эндпоинты:**

| Метод | Путь | Описание | Статус |
|-------|------|----------|--------|
| POST | `/api/v1/portfolio/trades` | Создать сделку | был |
| GET | `/api/v1/portfolio/trades` | Список сделок (пагинация) | был |
| GET | `/api/v1/portfolio/trades/{id}` | Получить сделку | был |
| PUT | `/api/v1/portfolio/trades/{id}` | Обновить сделку | был |
| DELETE | `/api/v1/portfolio/trades/{id}` | Удалить сделку | был |
| POST | `/api/v1/portfolio/trades/import` | Импорт CSV | был |
| GET | `/api/v1/portfolio/positions` | Позиции портфеля | был |
| GET | `/api/v1/portfolio/summary` | Сводка портфеля | был |
| GET | `/api/v1/portfolio/allocation` | Распределение по типам | **НОВЫЙ** |
| GET | `/api/v1/portfolio/pnl` | P&L по позициям | **НОВЫЙ** |

**Kafka — НОВОЕ (шаг 3.2):**

| Топик | Роль | Действие |
|-------|------|----------|
| `market-data.quotes` | Consumer | Обновляет `currentPrice`, пересчитывает `currentValue` и P&L для всех позиций по тикеру |
| `market-data.instruments` | Consumer | Сохраняет/обновляет метаданные инструмента в таблице `instruments` |
| `market-data.currencies` | Consumer | Сохраняет/обновляет курс валюты в таблице `currency_rates` |

**Новые entity (с 9 апреля):**
- `Instrument` — ticker (unique), shortName, fullName, instrumentType, board, currency, lotSize, faceValue
- `CurrencyRate` — pair (unique), rate, rateDate, source

**Новые DTO:**
- `AllocationResponse` — items (instrumentType, value, percent, positionCount), totalValue
- `PnlResponse` — items (ticker, instrumentName, unrealizedPnl, unrealizedPnlPercent, currentValue, totalInvested), totalPnl

**Обновлённый DTO:**
- `PortfolioPositionResponse` — добавлено поле `instrumentName`

**Liquibase:** 5 миграций (было 3 → +2 новых: instruments, currency_rates)
**Dockerfile:** есть

**Тесты:**

| Класс | Тестов | Статус |
|-------|--------|--------|
| `TradeServiceTest` | 6 | был |
| `PortfolioCalculationServiceTest` | 5 | был |
| `CsvImportServiceTest` | 12 | был |
| `MarketDataConsumerTest` | 11 | **НОВЫЙ** |
| **Итого** | **34** | было 23 → +11 |

---

### 3.4 Market Data Service — ✅ Полностью готов

**Порт:** 8085 | **Java-файлов:** 11 main + 4 test | **Тестов:** 21 | **Изменений с 9 апреля:** нет

**Kafka Producer:**

| Метод | Топик | Описание |
|-------|-------|----------|
| `sendQuote()` | `market-data.quotes` | Котировки (ключ = ticker) |
| `sendInstrument()` | `market-data.instruments` | Метаданные (ключ = ticker) |
| `sendCurrencyRate()` | `market-data.currencies` | Курсы валют (ключ = pair) |

**Расписание (Scheduler):**
- Котировки: каждые 30 мин, пн-пт, 10:00-18:00
- Инструменты: ежедневно в 7:00
- Курсы валют: ежедневно в 18:00

**Мониторимые тикеры:** SBER, GAZP, LKOH, GMKN, ROSN, YNDX, TCSG, NVTK, PLZL, MGNT

- REST-эндпоинты: нет (scheduler-only)
- База данных: нет (stateless)
- Liquibase: нет
- Dockerfile: есть

---

### 3.5 Planner Service — ✅ Полностью готов

**Порт:** 8083 | **Java-файлов:** 15 main + 1 test | **Тестов:** 5 | **Изменений с 9 апреля:** нет

**REST-эндпоинты:**

| Метод | Путь | Описание |
|-------|------|----------|
| GET | `/api/v1/planner/params` | Получить параметры |
| PUT | `/api/v1/planner/params` | Сохранить/обновить (upsert) |
| POST | `/api/v1/planner/calculate` | Stateless расчёт |
| GET | `/api/v1/planner/projection` | Расчёт из сохранённых параметров |

- Kafka: нет
- Liquibase: 1 миграция (planner_params)
- Dockerfile: есть

---

### 3.6 Net Worth Service — ✅ Полностью готов

**Порт:** 8084 | **Java-файлов:** 30 main + 4 test | **Тестов:** 17 | **Изменений с 9 апреля:** нет

**REST-эндпоинты (11 штук):**

| Метод | Путь | Описание |
|-------|------|----------|
| GET | `/api/v1/networth/assets` | Список активов |
| POST | `/api/v1/networth/assets` | Создать актив |
| PUT | `/api/v1/networth/assets/{id}` | Обновить актив |
| DELETE | `/api/v1/networth/assets/{id}` | Удалить актив |
| GET | `/api/v1/networth/liabilities` | Список обязательств |
| POST | `/api/v1/networth/liabilities` | Создать обязательство |
| PUT | `/api/v1/networth/liabilities/{id}` | Обновить обязательство |
| DELETE | `/api/v1/networth/liabilities/{id}` | Удалить обязательство |
| GET | `/api/v1/networth/summary` | Сводка Net Worth |
| POST | `/api/v1/networth/snapshots` | Создать снэпшот |
| GET | `/api/v1/networth/history` | История снэпшотов |

- REST-вызов к portfolio-service для получения стоимости портфеля
- Graceful degradation: portfolioValue = 0 при недоступности portfolio-service
- Kafka: consumer группа настроена в application.yml, но `@KafkaListener` не используется
- Liquibase: 3 миграции (assets, liabilities, networth_snapshots)
- Dockerfile: есть

---

## 4. Детальный статус фронтенда

### Общий статус: ⚠️ ~85% готовности

**Было 9 апреля:** скелет + авторизация (18 файлов, 3 страницы-заглушки)  
**Стало 13 апреля:** полноценное SPA (27 файлов, все страницы реализованы)

### Зависимости

| Пакет | Версия | Статус |
|-------|--------|--------|
| Vue 3 | 3.5.13 | был |
| Vue Router | 4.5.0 | был |
| Pinia | 2.3.0 | был |
| Axios | 1.7.9 | был |
| Tailwind CSS | 3.4.17 | был |
| TypeScript | 5.6.3 | был |
| Vite | 6.0.7 | был |
| **Chart.js** | **4.5.1** | **НОВЫЙ** |
| **vue-chartjs** | **5.3.3** | **НОВЫЙ** |

### Реализованные страницы

| Страница | 9 апреля | 13 апреля | Что реализовано |
|----------|----------|-----------|-----------------|
| LoginView | ✅ Полная | ✅ Полная | Без изменений |
| RegisterView | ✅ Полная | ✅ Полная | Без изменений |
| DashboardView | ⚠️ Приветствие | ✅ **Полная** | 3 виджета (Net Worth, Портфель, Прогноз) + 4 навигационные карточки |
| PortfolioView | ❌ Заглушка | ✅ **Полная** | Таблица позиций (9 колонок, сортировка), Pie chart (распределение), Bar chart (P&L), модалка сделки, модалка CSV-импорта |
| PlannerView | ❌ Заглушка | ✅ **Полная** | 4 ползунка (капитал, сбережения, доходность, горизонт), Line chart, таблица по годам, debounce 300мс, сохранение параметров |
| NetWorthView | ❌ Заглушка | ✅ **Полная** | Главное число Net Worth, CRUD активов (5 категорий), CRUD обязательств (4 категории), снэпшоты, Line chart истории |

### Созданные файлы (с 9 апреля)

| Тип | Файл | Назначение |
|-----|------|------------|
| API-клиент | `api/portfolio.ts` | createTrade, getTrades, deleteTrade, importCsv, getPositions, getSummary, getAllocation, getPnl |
| API-клиент | `api/planner.ts` | getParams, saveParams, calculate, getProjection |
| API-клиент | `api/networth.ts` | CRUD assets/liabilities, getSummary, createSnapshot, getHistory |
| Pinia store | `stores/portfolio.ts` | positions, summary, allocation, pnl, loadAll, createTrade, deleteTrade, importCsv |
| Pinia store | `stores/planner.ts` | params, dataPoints, loadParams, calculate, saveParams |
| Pinia store | `stores/networth.ts` | assets, liabilities, summary, history, CRUD операции, createSnapshot |
| Типы | `types/portfolio.ts` | TradeRequest/Response, PositionResponse, AllocationResponse, PnlResponse, PageResponse |
| Типы | `types/planner.ts` | PlannerParamsRequest/Response, YearlyDataPoint, ProjectionResponse |
| Типы | `types/networth.ts` | AssetRequest/Response, LiabilityRequest/Response, NetWorthSummaryResponse, SnapshotResponse |

### Аутентификация: ✅ Работает

- JWT access token хранится в closure (защита от XSS)
- Refresh token в localStorage (для восстановления сессии)
- Axios interceptor с refresh-очередью для параллельных 401-запросов
- Navigation guards для защищённых маршрутов

### Графики/диаграммы: ✅ Работают

- **Pie chart** (Portfolio) — распределение по типам инструментов
- **Bar chart** (Portfolio) — P&L по позициям (зелёный/красный)
- **Line chart** (Planner) — рост капитала по годам
- **Line chart** (Net Worth) — динамика чистой стоимости по снэпшотам

### Что осталось доделать

- Страница Portfolio не показывает список прошлых сделок (только позиции) — нет таблицы с историей сделок
- Dashboard показывает прогноз с жёстко зашитыми параметрами (1 млн, 50 тыс/мес, 10%) вместо сохранённых
- Нет кнопок редактирования для активов/обязательств (только добавление/удаление)
- Нет тёмной/светлой темы переключателя (тёмная тема жёстко включена)
- Нет адаптивной вёрстки для мобильных устройств

---

## 5. Детальный статус инфраструктуры

### 5.1 docker-compose.yml — полный список контейнеров

**13 сервисов (было 7 на 9 апреля — добавлено 6):**

| Контейнер | Образ | Порт | depends_on | healthcheck | Статус |
|-----------|-------|------|------------|-------------|--------|
| finance-auth-db | postgres:15-alpine | 5441 | — | pg_isready | был |
| finance-portfolio-db | postgres:15-alpine | 5442 | — | pg_isready | был |
| finance-planner-db | postgres:15-alpine | 5443 | — | pg_isready | был |
| finance-networth-db | postgres:15-alpine | 5444 | — | pg_isready | был |
| finance-kafka | cp-kafka:7.7.1 | 9092 | — | kafka-broker-api-versions | был |
| finance-kafka-init | cp-kafka:7.7.1 | — | kafka (healthy) | — | был |
| **finance-auth-service** | build from Dockerfile | 8081 | auth-db (healthy) | wget actuator/health | **НОВЫЙ** |
| **finance-api-gateway** | build from Dockerfile | 8080 | auth-service (healthy) | wget actuator/health | **НОВЫЙ** |
| **finance-portfolio-service** | build from Dockerfile | 8082 | portfolio-db, kafka (healthy) | wget actuator/health | **НОВЫЙ** |
| **finance-planner-service** | build from Dockerfile | 8083 | planner-db (healthy) | wget actuator/health | **НОВЫЙ** |
| **finance-networth-service** | build from Dockerfile | 8084 | networth-db, portfolio-service (healthy) | wget actuator/health | **НОВЫЙ** |
| **finance-market-data-service** | build from Dockerfile | 8085 | kafka (healthy) | wget actuator/health | **НОВЫЙ** |
| **finance-frontend** | build from frontend/Dockerfile | 80 | api-gateway (healthy) | — | **НОВЫЙ** |

### 5.2 Можно ли запустить всё одной командой?

**Да.** `docker compose up -d --build` поднимает все 13 контейнеров.

Цепочка зависимостей:
```
БД (4x PostgreSQL) → auth-service → api-gateway → frontend
              kafka → portfolio-service → networth-service
              kafka → market-data-service
              planner-db → planner-service
```

Все `.env` переменные имеют значения по умолчанию (через синтаксис `${VAR:-default}`), поэтому `.env` файл не обязателен.

### 5.3 Nginx

**`infrastructure/nginx/nginx.conf`** — reverse proxy для Docker-среды (не используется текущим docker-compose)

**`frontend/nginx.conf`** — конфиг внутри frontend-контейнера:
- `/` → SPA (try_files → index.html)
- `/api/` → `proxy_pass http://api-gateway:8080`
- Статика кэшируется на 1 год

**Статус 9 апреля:** proxy к API Gateway не был настроен  
**Статус 13 апреля:** ✅ Настроен

### 5.4 Kafka

**Топики (создаются через kafka-init):**

| Топик | Партиции | cleanup.policy | Producer | Consumer |
|-------|----------|----------------|----------|----------|
| `market-data.quotes` | 3 | compact | Market Data Service | Portfolio Service |
| `market-data.instruments` | 1 | compact | Market Data Service | Portfolio Service |
| `market-data.currencies` | 1 | compact | Market Data Service | Portfolio Service |

**Статус 9 апреля:** producer работает, consumer отсутствовал  
**Статус 13 апреля:** ✅ Полная цепочка Producer → Kafka → Consumer

### 5.5 Prometheus / Grafana

**Prometheus (`docker-compose.monitoring.yml`):**
- Все 6 микросервисов настроены как targets в `prometheus.yml`
- **Статус 9 апреля:** targets были закомментированы
- **Статус 13 апреля:** ✅ Все targets активны

**Grafana:**
- Datasource (Prometheus) провизионируется автоматически
- Dashboards: папка `infrastructure/grafana/dashboards/` **пуста** (только `.gitkeep`)
- **Статус:** ❌ Нет готовых дашбордов

### 5.6 GitHub Actions

**Статус:** ❌ Директория `.github/workflows/` не существует

---

## 6. Таблица соответствия плану реализации

Источник: `docs/implementation_plan.md` (22 шага)

| Фаза | Шаг | Название | Тип | Статус 9 апреля | Статус 13 апреля | Комментарий |
|------|-----|----------|-----|-----------------|------------------|-------------|
| 0 | 0.1 | Структура репозитория | DEV | ✅ | ✅ | — |
| 0 | 0.2 | Docker Compose (инфра) | DEV | ✅ | ✅ | — |
| 1 | 1.0 | Аналитика: Auth | BA/SA | ⚠️ | ⚠️ | User Stories в analytics_approach.md |
| 1 | 1.1 | Auth Service | DEV | ✅ | ✅ | — |
| 1 | 1.2 | API Gateway | DEV | ✅ | ✅ | — |
| 2 | 2.0 | Аналитика: Market Data | SA | ⚠️ | ⚠️ | Исследование API в отдельном документе |
| 2 | 2.1 | Market Data Service | DEV | ✅ | ✅ | — |
| 3 | 3.0 | Аналитика: Portfolio | BA/SA | ⚠️ | ⚠️ | Бизнес-правила в analytics_approach.md |
| 3 | 3.1 | Portfolio Service (CRUD) | DEV | ✅ | ✅ | — |
| 3 | 3.2 | Portfolio + Kafka | DEV | ❌ | ✅ | **ЗАКРЫТ:** consumer + /allocation + /pnl |
| 3 | 3.3 | Portfolio + CSV Import | DEV | ✅ | ✅ | — |
| 4 | 4.0 | Аналитика: Planner | BA/SA | ⚠️ | ⚠️ | Формулы в analytics_approach.md |
| 4 | 4.1 | Planner Service | DEV | ✅ | ✅ | — |
| 5 | 5.0 | Аналитика: Net Worth | BA/SA | ⚠️ | ⚠️ | Шаблон в analytics_approach.md |
| 5 | 5.1 | Net Worth Service | DEV | ✅ | ✅ | — |
| 6 | 6.1 | Frontend: скелет + auth | DEV | ✅ | ✅ | — |
| 6 | 6.2 | Frontend: Portfolio | DEV | ❌ | ✅ | **ЗАКРЫТ:** таблица, диаграммы, модалки |
| 6 | 6.3 | Frontend: Planner | DEV | ❌ | ✅ | **ЗАКРЫТ:** ползунки, график, таблица |
| 6 | 6.4 | Frontend: NetWorth + Dashboard | DEV | ❌ | ✅ | **ЗАКРЫТ:** CRUD, снэпшоты, виджеты |
| 7 | 7.1 | Полный Docker Compose | DEV | ❌ | ✅ | **ЗАКРЫТ:** 13 контейнеров, healthchecks |
| 7 | 7.2 | GitHub Actions | DEV | ❌ | ❌ | Не начат |
| 8 | 8.1 | README и документация | DOC | ⚠️ | ⚠️ | README обновлён, но docs/guides/ пуст |

### Сводка

- **DEV-шаги выполнены:** 15 из 17 (было 10 → **+5 за 4 дня**)
- **DEV-шаги не выполнены:** 2 (GitHub Actions, частично README)
- **BA/SA-шаги:** 4 — частично покрыты общими документами

---

## 7. Инструкция по запуску

### 7.1 Запуск всего проекта целиком

```bash
# 1. Клонировать репозиторий
git clone https://github.com/your-username/finance-app.git
cd finance-app

# 2. (Опционально) Скопировать .env — не обязательно, все переменные имеют дефолты
cp .env.example .env

# 3. Поднять всю систему (первый раз — долгая сборка Gradle + npm)
docker compose up -d --build

# 4. Дождаться готовности всех контейнеров (1-3 минуты)
docker compose ps
# Все контейнеры должны быть в статусе "healthy" или "running"

# 5. (Опционально) Мониторинг
docker compose -f docker-compose.monitoring.yml up -d
```

**URL для браузера:**

| URL | Описание |
|-----|----------|
| http://localhost | Фронтенд (Vue.js SPA) |
| http://localhost:8080/actuator/health | API Gateway health |
| http://localhost:3000 | Grafana (admin/admin) — с monitoring compose |
| http://localhost:9090 | Prometheus — с monitoring compose |

**Проверка полного flow через curl:**

```bash
# 1. Регистрация
curl -s -X POST http://localhost/api/v1/auth/register \
  -H "Content-Type: application/json" \
  -d '{"email":"demo@finance.app","password":"Demo1234!","firstName":"Demo","lastName":"User"}'

# 2. Логин (сохранить token)
TOKEN=$(curl -s -X POST http://localhost/api/v1/auth/login \
  -H "Content-Type: application/json" \
  -d '{"email":"demo@finance.app","password":"Demo1234!"}' | grep -o '"accessToken":"[^"]*"' | cut -d'"' -f4)
echo "Token: $TOKEN"

# 3. Текущий пользователь
curl -s http://localhost/api/v1/auth/me \
  -H "Authorization: Bearer $TOKEN"

# 4. Создать сделку
curl -s -X POST http://localhost/api/v1/portfolio/trades \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer $TOKEN" \
  -d '{"ticker":"SBER","instrumentType":"STOCK","tradeType":"BUY","quantity":100,"price":250.50,"commission":50,"currency":"RUB","tradeDate":"2026-04-01"}'

# 5. Сводка портфеля
curl -s http://localhost/api/v1/portfolio/summary \
  -H "Authorization: Bearer $TOKEN"

# 6. Распределение портфеля (новый эндпоинт)
curl -s http://localhost/api/v1/portfolio/allocation \
  -H "Authorization: Bearer $TOKEN"

# 7. Расчёт прогноза
curl -s -X POST http://localhost/api/v1/planner/calculate \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer $TOKEN" \
  -d '{"initialCapital":1000000,"monthlySavings":50000,"expectedReturn":10,"horizonYears":10}'

# 8. Добавить актив
curl -s -X POST http://localhost/api/v1/networth/assets \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer $TOKEN" \
  -d '{"name":"Вклад Сбербанк","category":"DEPOSIT","value":500000,"currency":"RUB"}'

# 9. Net Worth
curl -s http://localhost/api/v1/networth/summary \
  -H "Authorization: Bearer $TOKEN"
```

### 7.2 Запуск отдельных сервисов для разработки

**Шаг 1: Поднять только инфраструктуру**

```bash
# Поднять БД + Kafka (без микросервисов)
docker compose up -d auth-db portfolio-db planner-db networth-db kafka kafka-init
```

**Шаг 2: Запустить сервис из IDE или терминала**

```bash
# Собрать проект (требуется JDK 21)
export JAVA_HOME=/path/to/jdk-21
./gradlew build

# Запустить конкретный сервис (в отдельном терминале каждый)
./gradlew :services:auth-service:bootRun --args='--spring.profiles.active=local'
./gradlew :services:api-gateway:bootRun --args='--spring.profiles.active=local'
./gradlew :services:portfolio-service:bootRun --args='--spring.profiles.active=local'
./gradlew :services:planner-service:bootRun --args='--spring.profiles.active=local'
./gradlew :services:networth-service:bootRun --args='--spring.profiles.active=local'
./gradlew :services:market-data-service:bootRun --args='--spring.profiles.active=local'
```

**Из IDE (IntelliJ IDEA):** запустить `*Application.java` с VM option `-Dspring.profiles.active=local`

**Шаг 3: Запустить фронтенд**

```bash
cd frontend
npm install
npm run dev
# → Vite на http://localhost:5173, proxy /api → http://localhost:8080
```

---

## 8. Учебный журнал — обновлённая сводка

| # | Файл | Дата | Тема |
|---|------|------|------|
| 001 | `project_structure.md` | 09.03.2026 | Gradle multi-project, структура директорий |
| 001b | `setup_troubleshooting.md` | 09.03.2026 | Типичные проблемы настройки |
| 002 | `docker_compose_infra.md` | 10.03.2026 | Docker Compose, PostgreSQL 4x, Kafka KRaft |
| 003 | `auth_service.md` | 10.03.2026 | JWT, Spring Security, BCrypt, token rotation |
| 003b | `auth_service_deep_dive.md` | 10.03.2026 | Глубокий разбор Auth Service (66 KB) |
| 004 | `api_gateway.md` | 10.03.2026 | Spring Cloud Gateway, reactive, GlobalFilter |
| 004b | `api_gateway_deep_dive.md` | 10.03.2026 | Глубокий разбор Gateway (55 KB) |
| 005b | `market_data_service_deep_dive.md` | 11.03.2026 | MOEX ISS, CBR, Kafka producer (68 KB) |
| 006 | `portfolio_service.md` | 12.03.2026 | Trade CRUD, VWAP, CQRS-lite |
| 006b | `portfolio_service_deep_dive.md` | 12.03.2026 | Глубокий разбор Portfolio (78 KB) |
| 007 | `csv_import.md` | 13.03.2026 | OpenCSV, дедупликация, fail-soft |
| 007b | `csv_import_deep_dive.md` | 13.03.2026 | Глубокий разбор CSV Import (52 KB) |
| 008 | `planner_service.md` | 13.03.2026 | Сложный процент, upsert, stateless |
| 008b | `planner_service_deep_dive.md` | 14.03.2026 | Глубокий разбор Planner (91 KB) |
| 009 | `networth_service.md` | 14.03.2026 | REST-клиент, graceful degradation |
| 009b | `networth_service_deep_dive.md` | 14.03.2026 | Глубокий разбор Net Worth (101 KB) |
| 010 | `frontend_spa_skeleton.md` | 15.03.2026 | Vue 3, Router, Pinia, Axios interceptors |
| 010b | `frontend_spa_deep_dive.md` | 15.03.2026 | Глубокий разбор Frontend (101 KB) |
| **011** | **`full_integration.md`** | **13.04.2026** | **НОВЫЙ: Kafka consumers, все frontend-страницы, полный Docker Compose** |

**Новые записи с 9 апреля:** 1 файл (`011_full_integration.md`)

**Наблюдение:** отсутствует файл `005_market_data_service.md` (основная запись) — есть только deep dive версия.

---

## 9. Обнаруженные проблемы

### 9.1 Критические (блокируют запуск)

Нет критических проблем. Проект запускается через `docker compose up -d --build`.

**Исправлено с 9 апреля:**
- ~~docker-compose.yml не содержит микросервисы~~ → ✅ Теперь содержит все 13 контейнеров
- ~~Kafka consumer в portfolio-service отсутствует~~ → ✅ Реализован
- ~~Фронтенд-страницы — заглушки~~ → ✅ Все реализованы

### 9.2 Средние (ухудшают опыт)

1. **CI/CD не существует** (шаг 7.2) — `.github/workflows/` не создана. Тесты не прогоняются автоматически.

2. **Grafana dashboards отсутствуют** — Prometheus собирает метрики, но визуализация не настроена. Папка `infrastructure/grafana/dashboards/` пуста.

3. **Swagger UI / OpenAPI не подключён** — нет зависимости `springdoc-openapi` ни в одном сервисе. Документация API доступна только в коде и README.

4. **Dashboard показывает прогноз с hardcoded параметрами** — вместо загрузки сохранённых параметров пользователя, использует фиксированные значения (1 млн, 50 тыс/мес, 10%).

5. **Все файлы в одном Git-коммите** — весь код числится как untracked. Нет атомарных коммитов по шагам, как рекомендует план.

6. **`docs/guides/` пуст** (только `.gitkeep`) — нет `local-setup.md` с подробной инструкцией по разработке.

### 9.3 Мелкие (косметика)

7. **Нет редактирования активов/обязательств** — в Net Worth можно только добавить и удалить, но не редактировать через UI.

8. **Нет таблицы истории сделок** на странице Portfolio — видны только позиции, но не отдельные сделки.

9. **Отсутствует файл `005_market_data_service.md`** — есть только deep dive (005b).

10. **Нет TODO/FIXME в Java-коде** — код чист, что хорошо, но нет маркеров для будущей работы.

11. **Порядок запуска критичен** — auth-service должен стартовать раньше gateway. В Docker Compose это решено через depends_on, но при ручном запуске нужно соблюдать порядок.

---

## 10. Что осталось до полной готовности MVP

### Оставшиеся задачи (по приоритету)

| # | Задача | Приоритет | Оценка | Шаг плана |
|---|--------|-----------|--------|-----------|
| 1 | GitHub Actions workflow (workflow_dispatch) | Высокий | 1 час | 7.2 |
| 2 | Grafana dashboards (хотя бы 1 базовый) | Средний | 1-2 часа | — |
| 3 | Git: атомарные коммиты для всего кода | Средний | 30 мин | — |
| 4 | `docs/guides/local-setup.md` | Низкий | 30 мин | 8.1 |
| 5 | Dashboard: загрузка сохранённых параметров Planner | Низкий | 15 мин | — |
| 6 | Net Worth: кнопка редактирования актива/обязательства | Низкий | 30 мин | — |
| 7 | Swagger UI (springdoc-openapi) | Низкий | 1 час | — |

### Оценка оставшейся работы

**Общий объём:** ~5-6 часов до полной готовности MVP

Из них:
- **Обязательно для MVP:** задачи 1-3 (~2 часа)
- **Желательно:** задачи 4-7 (~3-4 часа)

### Рекомендуемый порядок

1. **Сначала** — сделать атомарные Git-коммиты (feat: auth-service, feat: api-gateway, и т.д.)
2. **Затем** — создать GitHub Actions workflow
3. **Затем** — создать базовый Grafana dashboard
4. **По желанию** — мелкие улучшения фронтенда и документации

### Общий вывод

Проект прошёл путь от **~60% (9 апреля)** до **~90% (13 апреля)**. Все критические функции MVP реализованы: полный бэкенд, полный фронтенд с диаграммами, полная Docker-оркестрация, Kafka-интеграция между Market Data Service и Portfolio Service. Оставшиеся задачи — это инфраструктурная полировка (CI/CD, мониторинг) и косметические улучшения.

---

*Отчёт составлен 13 апреля 2026 года на основе полного аудита репозитория. Сравнение с отчётом от 9 апреля 2026.*
