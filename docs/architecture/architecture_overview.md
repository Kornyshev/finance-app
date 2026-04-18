# Архитектура системы: Finance App

> **Версия:** 1.0 (MVP)
> **Дата:** март 2026
> **Статус:** Проект — требует ревью и утверждения

---

## 1. Обзор системы (C4 Level 1 — Context)

Система «Finance App» — это веб-приложение для управления личными финансами. Пользователь взаимодействует с ним через браузер. Система получает рыночные данные из внешних источников (MOEX ISS API) и предоставляет функционал управления портфелем, планирования капитала и расчёта чистой стоимости.

```mermaid
C4Context
    title Контекстная диаграмма Finance App (C4 Level 1)

    Person(user, "Инвестор", "Частный инвестор, управляет личными финансами")

    System(financeApp, "Finance App", "Веб-приложение для управления личными финансами")

    System_Ext(moexApi, "MOEX ISS API", "Бесплатный API Московской биржи: котировки, метаданные инструментов, дивиденды, купоны")
    System_Ext(cbrApi, "ЦБ РФ XML API", "Официальные курсы валют к рублю")

    Rel(user, financeApp, "Использует", "HTTPS")
    Rel(financeApp, moexApi, "Запрашивает котировки и метаданные", "HTTPS/JSON")
    Rel(financeApp, cbrApi, "Запрашивает курсы валют", "HTTP/XML")
```

---

## 2. Контейнерная диаграмма (C4 Level 2 — Containers)

```mermaid
C4Container
    title Контейнерная диаграмма Finance App (C4 Level 2)

    Person(user, "Инвестор")

    Container_Boundary(frontend_boundary, "Frontend") {
        Container(spa, "Vue.js SPA", "Vue 3, TypeScript, Vite", "Пользовательский интерфейс")
    }

    Container(nginx, "Nginx", "Reverse Proxy", "Маршрутизация запросов, раздача статики")

    Container_Boundary(backend_boundary, "Backend Microservices") {
        Container(gateway, "API Gateway", "Spring Boot, Spring Cloud Gateway", "Единая точка входа, маршрутизация, JWT-валидация")
        Container(authService, "Auth Service", "Spring Boot, Spring Security", "Регистрация, логин, выдача JWT")
        Container(portfolioService, "Portfolio Service", "Spring Boot, Spring Data JPA", "Сделки, позиции, P&L, импорт CSV")
        Container(plannerService, "Planner Service", "Spring Boot", "Планировщик капитала, расчёты, прогнозы")
        Container(networthService, "Net Worth Service", "Spring Boot", "Расчёт чистой стоимости, агрегация")
        Container(marketDataService, "Market Data Service", "Spring Boot, Scheduler", "Сбор котировок из MOEX ISS, публикация в Kafka")
    }

    ContainerDb(authDb, "Auth DB", "PostgreSQL", "Пользователи, токены")
    ContainerDb(portfolioDb, "Portfolio DB", "PostgreSQL", "Сделки, позиции, инструменты")
    ContainerDb(plannerDb, "Planner DB", "PostgreSQL", "Планы, параметры, цели")
    ContainerDb(networthDb, "Net Worth DB", "PostgreSQL", "Активы, обязательства, снэпшоты")

    ContainerQueue(kafka, "Apache Kafka", "KRaft mode", "Брокер сообщений")

    System_Ext(moexApi, "MOEX ISS API")
    System_Ext(cbrApi, "ЦБ РФ API")

    Rel(user, nginx, "HTTPS")
    Rel(nginx, spa, "Раздаёт статику")
    Rel(nginx, gateway, "Проксирует /api/*")
    Rel(spa, nginx, "API-запросы")

    Rel(gateway, authService, "REST")
    Rel(gateway, portfolioService, "REST")
    Rel(gateway, plannerService, "REST")
    Rel(gateway, networthService, "REST")

    Rel(authService, authDb, "JDBC")
    Rel(portfolioService, portfolioDb, "JDBC")
    Rel(plannerService, plannerDb, "JDBC")
    Rel(networthService, networthDb, "JDBC")

    Rel(marketDataService, moexApi, "HTTP/JSON")
    Rel(marketDataService, cbrApi, "HTTP/XML")
    Rel(marketDataService, kafka, "Публикует котировки")
    Rel(portfolioService, kafka, "Читает котировки")
    Rel(networthService, kafka, "Читает котировки")
```

---

## 3. Микросервисы — детальное описание

### 3.1 API Gateway

| Параметр | Значение |
|----------|----------|
| **Имя** | `api-gateway` |
| **Технологии** | Spring Boot 3.x, Spring Cloud Gateway |
| **Порт** | 8080 |
| **БД** | Нет |
| **Ответственность** | Единая точка входа для всех REST-запросов от фронтенда. Маршрутизация к нужному сервису. Валидация JWT-токена (без обращения к Auth Service — через shared secret). Rate limiting (опционально). CORS-настройки |
| **Взаимодействие** | Принимает запросы от Nginx, маршрутизирует к auth/portfolio/planner/networth сервисам |

**Маршруты:**
```
/api/v1/auth/**     → auth-service:8081
/api/v1/portfolio/** → portfolio-service:8082
/api/v1/planner/**  → planner-service:8083
/api/v1/networth/** → networth-service:8084
```

### 3.2 Auth Service

| Параметр | Значение |
|----------|----------|
| **Имя** | `auth-service` |
| **Технологии** | Spring Boot 3.x, Spring Security, jjwt |
| **Порт** | 8081 |
| **БД** | `auth_db` (PostgreSQL) |
| **Ответственность** | Регистрация пользователей, логин (выдача JWT access + refresh token), обновление токена, валидация |

**API endpoints (предварительно):**
```
POST /api/v1/auth/register    — регистрация
POST /api/v1/auth/login       — логин (возвращает access + refresh tokens)
POST /api/v1/auth/refresh     — обновление access token
GET  /api/v1/auth/me          — информация о текущем пользователе
```

### 3.3 Portfolio Service

| Параметр | Значение |
|----------|----------|
| **Имя** | `portfolio-service` |
| **Технологии** | Spring Boot 3.x, Spring Data JPA, Kafka Consumer |
| **Порт** | 8082 |
| **БД** | `portfolio_db` (PostgreSQL) |
| **Ответственность** | Центральный сервис MVP. Управление сделками (CRUD), расчёт позиций портфеля, P&L, импорт CSV, получение актуальных цен из Kafka |

**API endpoints (предварительно):**
```
# Сделки
POST   /api/v1/portfolio/trades          — добавить сделку
GET    /api/v1/portfolio/trades          — список сделок (с пагинацией, фильтрами)
GET    /api/v1/portfolio/trades/{id}     — сделка по ID
PUT    /api/v1/portfolio/trades/{id}     — обновить сделку
DELETE /api/v1/portfolio/trades/{id}     — удалить сделку
POST   /api/v1/portfolio/trades/import   — импорт из CSV/Excel

# Портфель (вычисляемые данные)
GET    /api/v1/portfolio/positions        — текущие позиции (кэш из сделок + актуальные цены)
GET    /api/v1/portfolio/summary          — сводка: общая стоимость, P&L, аллокация
GET    /api/v1/portfolio/allocation       — распределение по классам активов (для диаграммы)
GET    /api/v1/portfolio/pnl              — P&L по позициям (для столбчатой диаграммы)
```

**Kafka:**
- Consumer: топик `market-data.quotes` — получает актуальные цены
- Consumer: топик `market-data.instruments` — получает метаданные инструментов (названия, тикеры, сектора, типы)

### 3.4 Planner Service

| Параметр | Значение |
|----------|----------|
| **Имя** | `planner-service` |
| **Технологии** | Spring Boot 3.x, Spring Data JPA |
| **Порт** | 8083 |
| **БД** | `planner_db` (PostgreSQL) |
| **Ответственность** | Планировщик капитала. Сохранение параметров пользователя (капитал, сбережения, доходность, горизонт). Расчёт прогноза роста капитала. Генерация данных для графика и таблицы |

**API endpoints (предварительно):**
```
# Параметры планирования
GET    /api/v1/planner/params            — текущие параметры пользователя
PUT    /api/v1/planner/params            — сохранить/обновить параметры

# Расчёты (не требуют сохранения — чистые вычисления)
POST   /api/v1/planner/calculate         — расчёт прогноза (принимает параметры, возвращает массив точек для графика)
GET    /api/v1/planner/projection        — прогноз на основе сохранённых параметров
GET    /api/v1/planner/table             — таблица по годам (капитал, взносы, доход)
```

**Примечание:** Planner Service в MVP не зависит от Kafka. Текущий капитал может вводиться вручную или подтягиваться из Portfolio Service через REST.

### 3.5 Net Worth Service

| Параметр | Значение |
|----------|----------|
| **Имя** | `networth-service` |
| **Технологии** | Spring Boot 3.x, Spring Data JPA, Kafka Consumer |
| **Порт** | 8084 |
| **БД** | `networth_db` (PostgreSQL) |
| **Ответственность** | Расчёт чистой стоимости (активы − обязательства). Агрегирует: стоимость портфеля (из Portfolio Service или Kafka), ручные активы (вклады, недвижимость), обязательства (кредиты). Хранит историю для графика динамики |

**API endpoints (предварительно):**
```
# Активы (ручной ввод)
GET    /api/v1/networth/assets           — список активов
POST   /api/v1/networth/assets           — добавить актив
PUT    /api/v1/networth/assets/{id}      — обновить
DELETE /api/v1/networth/assets/{id}      — удалить

# Обязательства
GET    /api/v1/networth/liabilities      — список обязательств
POST   /api/v1/networth/liabilities      — добавить
PUT    /api/v1/networth/liabilities/{id} — обновить
DELETE /api/v1/networth/liabilities/{id} — удалить

# Сводка
GET    /api/v1/networth/summary          — чистая стоимость: активы, обязательства, итого
GET    /api/v1/networth/history          — история Net Worth по месяцам (для графика)
```

**Межсервисное взаимодействие:**
- REST: вызывает `portfolio-service` `/api/v1/portfolio/summary` для получения стоимости портфеля
- Kafka: подписан на `market-data.quotes` для актуализации стоимости портфельной части (альтернатива REST-вызову, если хотим избежать синхронных зависимостей)

### 3.6 Market Data Service

| Параметр | Значение |
|----------|----------|
| **Имя** | `market-data-service` |
| **Технологии** | Spring Boot 3.x, Spring Scheduler, Kafka Producer, WebClient |
| **Порт** | 8085 |
| **БД** | Нет (stateless, данные в Kafka) |
| **Ответственность** | Периодический сбор рыночных данных из MOEX ISS API и ЦБ РФ. Публикация в Kafka-топики. Единственный сервис, который обращается к внешним API |

**Расписание (по умолчанию):**
- Котировки: каждые 30 минут в рабочие дни (10:00–19:00 MSK)
- Метаданные инструментов: раз в сутки (в 7:00 MSK)
- Курсы валют ЦБ: раз в сутки (в 18:00 MSK, когда ЦБ обновляет курсы)

**Kafka:**
- Producer: `market-data.quotes` — текущие цены
- Producer: `market-data.instruments` — справочник инструментов
- Producer: `market-data.currencies` — курсы валют

---

## 4. Apache Kafka — топики

### 4.1 Список топиков

| Топик | Тип | Ключ | Значение | Политика хранения | Producer | Consumer(s) |
|-------|-----|------|----------|-------------------|----------|-------------|
| `market-data.quotes` | Compact | ticker (SBER, GAZP...) | JSON: {ticker, price, change, volume, timestamp} | Compact (последняя цена на тикер) | market-data-service | portfolio-service, networth-service |
| `market-data.instruments` | Compact | ticker | JSON: {ticker, name, type, sector, board, faceValue, ...} | Compact (актуальный справочник) | market-data-service | portfolio-service |
| `market-data.currencies` | Compact | pair (USDRUB, EURRUB) | JSON: {pair, rate, date, source} | Compact | market-data-service | portfolio-service, networth-service |

### 4.2 Почему compact-топики

Для справочных данных (котировки, инструменты, валюты) compact-топики — правильный выбор:
- Хранят только последнее значение по ключу (тикер)
- Не растут бесконечно
- Consumer при старте получает полный «снэпшот» всех текущих цен
- Это классический паттерн для reference data в Kafka

### 4.3 Формат сообщений (примеры)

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
  "timestamp": "2026-03-09T15:30:00+03:00"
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
  "sector": "FINANCIALS",
  "currency": "RUB",
  "lotSize": 10,
  "faceValue": null
}
```

**market-data.currencies:**
```json
{
  "pair": "USDRUB",
  "rate": 88.75,
  "date": "2026-03-09",
  "source": "CBR"
}
```

---

## 5. Базы данных — ER-диаграммы

### 5.1 Auth DB

```mermaid
erDiagram
    users {
        bigint id PK
        varchar email UK "Уникальный email"
        varchar password_hash "BCrypt hash"
        varchar first_name
        varchar last_name
        boolean enabled "Активен ли аккаунт"
        timestamp created_at
        timestamp updated_at
    }

    refresh_tokens {
        bigint id PK
        bigint user_id FK
        varchar token UK "Refresh token (UUID)"
        timestamp expires_at
        boolean revoked
        timestamp created_at
    }

    users ||--o{ refresh_tokens : "имеет"
```

### 5.2 Portfolio DB

```mermaid
erDiagram
    trades {
        bigint id PK
        bigint user_id "ID пользователя (из JWT)"
        varchar ticker "Тикер инструмента (SBER, GAZP...)"
        varchar instrument_type "STOCK, BOND, ETF"
        varchar trade_type "BUY или SELL"
        decimal quantity "Количество (в штуках или лотах)"
        decimal price "Цена за единицу"
        decimal commission "Комиссия брокера"
        varchar currency "Валюта сделки (RUB)"
        date trade_date "Дата сделки"
        varchar source "MANUAL, CSV_IMPORT"
        varchar notes "Комментарий"
        timestamp created_at
        timestamp updated_at
    }

    portfolio_positions {
        bigint id PK
        bigint user_id
        varchar ticker UK "Уникальный для пользователя"
        varchar instrument_type
        decimal total_quantity "Суммарное количество"
        decimal average_price "Средневзвешенная цена покупки"
        decimal total_invested "Суммарные вложения"
        decimal current_price "Последняя цена из Kafka"
        decimal current_value "total_quantity * current_price"
        decimal unrealized_pnl "current_value - total_invested"
        decimal unrealized_pnl_percent
        timestamp price_updated_at "Когда обновлена current_price"
        timestamp recalculated_at "Когда пересчитана позиция"
    }

    import_history {
        bigint id PK
        bigint user_id
        varchar filename "Имя загруженного файла"
        varchar broker "BCS, TINKOFF..."
        integer trades_imported "Сколько сделок создано"
        integer trades_skipped "Сколько пропущено (дубликаты)"
        varchar status "SUCCESS, PARTIAL, FAILED"
        text error_details "Детали ошибок"
        timestamp imported_at
    }

    trades ||--o{ import_history : "создаётся при импорте"
```

**Ключевые моменты:**
- `portfolio_positions` — это **кэш**, пересчитываемый при каждой новой сделке и при обновлении цены из Kafka
- `trades` — **источник истины**. Позиции всегда можно пересчитать из сделок
- `user_id` хранится как число (из JWT-claim), без внешнего ключа — сервисы не имеют доступа к БД друг друга

### 5.3 Planner DB

```mermaid
erDiagram
    planner_params {
        bigint id PK
        bigint user_id UK "Один набор параметров на пользователя"
        decimal initial_capital "Начальный капитал"
        decimal monthly_savings "Ежемесячные сбережения"
        decimal expected_return "Ожидаемая годовая доходность (%)"
        integer horizon_years "Горизонт планирования (лет)"
        timestamp created_at
        timestamp updated_at
    }
```

**Примечание:** Planner Service — самый простой. Хранит только параметры. Расчёты происходят на лету (формула сложного процента + ежемесячные пополнения).

### 5.4 Net Worth DB

```mermaid
erDiagram
    assets {
        bigint id PK
        bigint user_id
        varchar name "Название (Квартира, Вклад в Сбере...)"
        varchar category "DEPOSIT, REAL_ESTATE, VEHICLE, CASH, OTHER"
        decimal value "Оценочная стоимость"
        varchar currency "RUB"
        varchar notes
        timestamp created_at
        timestamp updated_at
    }

    liabilities {
        bigint id PK
        bigint user_id
        varchar name "Название (Ипотека, Автокредит...)"
        varchar category "MORTGAGE, LOAN, DEBT, OTHER"
        decimal value "Остаток долга"
        varchar currency "RUB"
        varchar notes
        timestamp created_at
        timestamp updated_at
    }

    networth_snapshots {
        bigint id PK
        bigint user_id
        date snapshot_date "Дата снэпшота"
        decimal total_assets "Сумма всех активов (включая портфель)"
        decimal total_liabilities "Сумма обязательств"
        decimal net_worth "total_assets - total_liabilities"
        decimal portfolio_value "Стоимость портфеля на дату"
        timestamp created_at
    }

    assets ||--o{ networth_snapshots : "учитывается в"
    liabilities ||--o{ networth_snapshots : "учитывается в"
```

**Примечание:** `networth_snapshots` создаётся периодически (раз в день/неделю) для построения графика динамики Net Worth.

---

## 6. Инфраструктура — Docker Compose

### 6.1 Список контейнеров

| Контейнер | Образ | Порт (host:container) | Зависимости |
|-----------|-------|----------------------|-------------|
| `nginx` | nginx:alpine | 80:80 | spa, api-gateway |
| `spa` | (сборка из frontend/) | - (статика через nginx) | - |
| `api-gateway` | (сборка) | 8080:8080 | auth-service, portfolio-service, planner-service, networth-service |
| `auth-service` | (сборка) | 8081:8081 | auth-db |
| `portfolio-service` | (сборка) | 8082:8082 | portfolio-db, kafka |
| `planner-service` | (сборка) | 8083:8083 | planner-db |
| `networth-service` | (сборка) | 8084:8084 | networth-db, kafka |
| `market-data-service` | (сборка) | 8085:8085 | kafka |
| `auth-db` | postgres:15-alpine | 5441:5432 | - |
| `portfolio-db` | postgres:15-alpine | 5442:5432 | - |
| `planner-db` | postgres:15-alpine | 5443:5432 | - |
| `networth-db` | postgres:15-alpine | 5444:5432 | - |
| `kafka` | confluentinc/cp-kafka (KRaft) | 9092:9092 | - |
| `prometheus` | prom/prometheus | 9090:9090 | все сервисы |
| `grafana` | grafana/grafana | 3000:3000 | prometheus |

**Итого: 15 контейнеров.**

### 6.2 Сети

```
finance-app-network (bridge)
├── Все контейнеры в одной сети
├── Сервисы обращаются друг к другу по имени контейнера
└── Порты наружу только для: nginx (80), grafana (3000), prometheus (9090)
```

### 6.3 Volumes

```
volumes:
  auth-db-data:       # Персистентные данные Auth DB
  portfolio-db-data:  # Персистентные данные Portfolio DB
  planner-db-data:    # Персистентные данные Planner DB
  networth-db-data:   # Персистентные данные Net Worth DB
  kafka-data:         # Данные Kafka
  grafana-data:       # Дашборды Grafana
  prometheus-data:    # Данные Prometheus
```

---

## 7. Структура репозитория (монорепо)

```
finance-app/
├── services/
│   ├── api-gateway/
│   │   ├── src/main/java/com/financeapp/gateway/
│   │   ├── src/main/resources/application.yml
│   │   ├── src/test/
│   │   ├── build.gradle.kts
│   │   └── Dockerfile
│   ├── auth-service/
│   │   ├── src/main/java/com/financeapp/auth/
│   │   │   ├── config/
│   │   │   ├── controller/
│   │   │   ├── service/
│   │   │   ├── repository/
│   │   │   ├── entity/
│   │   │   ├── dto/
│   │   │   └── exception/
│   │   ├── src/main/resources/
│   │   │   ├── application.yml
│   │   │   └── db/changelog/
│   │   ├── src/test/
│   │   ├── build.gradle.kts
│   │   └── Dockerfile
│   ├── portfolio-service/
│   │   ├── src/main/java/com/financeapp/portfolio/
│   │   │   ├── config/
│   │   │   ├── controller/
│   │   │   ├── service/
│   │   │   ├── repository/
│   │   │   ├── entity/
│   │   │   ├── dto/
│   │   │   ├── mapper/
│   │   │   ├── kafka/
│   │   │   ├── csv/
│   │   │   └── exception/
│   │   ├── src/main/resources/
│   │   │   ├── application.yml
│   │   │   └── db/changelog/
│   │   ├── src/test/
│   │   ├── build.gradle.kts
│   │   └── Dockerfile
│   ├── planner-service/
│   │   └── ... (аналогичная структура)
│   ├── networth-service/
│   │   └── ... (аналогичная структура)
│   └── market-data-service/
│       └── ... (аналогичная структура, без db/changelog)
├── frontend/
│   ├── src/
│   │   ├── api/          # HTTP-клиенты к backend
│   │   ├── components/   # Переиспользуемые компоненты
│   │   ├── views/        # Страницы (Dashboard, Portfolio, Planner, NetWorth)
│   │   ├── router/       # Vue Router
│   │   ├── stores/       # Pinia stores
│   │   ├── composables/  # Vue composables (хуки)
│   │   ├── types/        # TypeScript типы
│   │   └── utils/        # Утилиты
│   ├── package.json
│   ├── tsconfig.json
│   ├── vite.config.ts
│   └── Dockerfile
├── infrastructure/
│   ├── docker/           # Дополнительные Dockerfile если нужны
│   ├── nginx/
│   │   └── nginx.conf
│   ├── prometheus/
│   │   └── prometheus.yml
│   ├── grafana/
│   │   └── dashboards/
│   └── kafka/
│       └── create-topics.sh
├── docs/
│   ├── architecture/
│   │   ├── architecture-overview.md    ← ЭТОТ ДОКУМЕНТ
│   │   ├── adr/                        # Architecture Decision Records
│   │   └── diagrams/
│   ├── api/
│   │   └── endpoints.md
│   ├── analytics/
│   │   ├── business-requirements.md
│   │   └── mvp-decisions.md
│   └── guides/
│       └── local-setup.md
├── tests/
│   ├── e2e/              # E2E тесты (позже)
│   ├── performance/      # Нагрузочные тесты (позже)
│   └── contract/         # Контрактные тесты (позже)
├── docker-compose.yml
├── docker-compose.monitoring.yml    # Отдельный файл для Prometheus + Grafana
├── settings.gradle.kts              # Gradle multi-project
├── build.gradle.kts                 # Корневой Gradle
├── .github/
│   └── workflows/
│       └── build.yml                # GitHub Actions (отключён, workflow_dispatch)
├── .gitignore
└── README.md
```

---

## 8. Потоки данных (Data Flow)

### 8.1 Добавление сделки (основной сценарий)

```mermaid
sequenceDiagram
    actor User
    participant SPA as Vue.js SPA
    participant GW as API Gateway
    participant PS as Portfolio Service
    participant DB as Portfolio DB

    User->>SPA: Заполняет форму сделки (BUY SBER, 100 шт, 285₽)
    SPA->>GW: POST /api/v1/portfolio/trades (+ JWT)
    GW->>GW: Валидация JWT
    GW->>PS: POST /api/v1/portfolio/trades
    PS->>DB: INSERT INTO trades
    PS->>PS: Пересчёт portfolio_positions для SBER
    PS->>DB: UPSERT portfolio_positions
    PS-->>GW: 201 Created (trade + обновлённая позиция)
    GW-->>SPA: 201 Created
    SPA->>User: Обновляет таблицу портфеля
```

### 8.2 Обновление котировок (фоновый процесс)

```mermaid
sequenceDiagram
    participant Scheduler as Market Data Service
    participant MOEX as MOEX ISS API
    participant Kafka as Apache Kafka
    participant PS as Portfolio Service
    participant DB as Portfolio DB

    Scheduler->>MOEX: GET /iss/engines/stock/markets/shares/boards/TQBR/securities.json
    MOEX-->>Scheduler: JSON с котировками (все акции)
    Scheduler->>Scheduler: Фильтрация по тикерам в портфеле (опционально — все)
    Scheduler->>Kafka: Publish to market-data.quotes (по одному сообщению на тикер)

    Kafka-->>PS: Consume market-data.quotes
    PS->>PS: Обновить current_price в portfolio_positions
    PS->>DB: UPDATE portfolio_positions SET current_price = ..., current_value = ...
```

### 8.3 Просмотр портфеля

```mermaid
sequenceDiagram
    actor User
    participant SPA as Vue.js SPA
    participant GW as API Gateway
    participant PS as Portfolio Service
    participant DB as Portfolio DB

    User->>SPA: Открывает страницу Portfolio
    SPA->>GW: GET /api/v1/portfolio/positions (+ JWT)
    GW->>PS: GET /api/v1/portfolio/positions
    PS->>DB: SELECT * FROM portfolio_positions WHERE user_id = ?
    DB-->>PS: Список позиций с актуальными ценами
    PS-->>GW: JSON: [{ticker, quantity, avgPrice, currentPrice, pnl, ...}]
    GW-->>SPA: Данные портфеля
    SPA->>User: Отрисовка таблицы + диаграмм
```

### 8.4 Планировщик капитала

```mermaid
sequenceDiagram
    actor User
    participant SPA as Vue.js SPA
    participant GW as API Gateway
    participant PL as Planner Service

    User->>SPA: Вводит параметры (капитал 5М, сбережения 100К/мес, доходность 10%, 15 лет)
    SPA->>GW: POST /api/v1/planner/calculate
    GW->>PL: POST /api/v1/planner/calculate
    PL->>PL: Расчёт по формуле сложного процента
    PL-->>GW: JSON: [{year: 1, capital: 6.8M}, {year: 2, capital: 8.7M}, ...]
    GW-->>SPA: Массив точек
    SPA->>User: Отрисовка графика + таблица по годам

    Note over SPA: При движении ползунка доходности —
    Note over SPA: повторный POST /calculate с новым значением
```

---

## 9. Безопасность (JWT flow)

### 9.1 Аутентификация

```mermaid
sequenceDiagram
    actor User
    participant SPA as Vue.js SPA
    participant GW as API Gateway
    participant Auth as Auth Service
    participant DB as Auth DB

    User->>SPA: Ввод email + пароль
    SPA->>GW: POST /api/v1/auth/login
    GW->>Auth: POST /api/v1/auth/login
    Auth->>DB: Поиск пользователя по email
    Auth->>Auth: Проверка BCrypt hash
    Auth->>DB: Создание refresh_token
    Auth-->>GW: {accessToken, refreshToken, expiresIn}
    GW-->>SPA: Токены
    SPA->>SPA: Сохранение accessToken в memory, refreshToken в httpOnly cookie

    Note over SPA,GW: Все последующие запросы: Authorization: Bearer {accessToken}
    Note over GW: Gateway валидирует JWT (shared secret), не обращается к Auth Service
```

### 9.2 JWT Structure

```
Header: {"alg": "HS256", "typ": "JWT"}
Payload: {
  "sub": "123",           // user_id
  "email": "user@mail.ru",
  "iat": 1709980000,
  "exp": 1709983600       // 1 час
}
Signature: HMAC-SHA256(header + payload, SECRET_KEY)
```

- **Access token:** 1 час, хранится в памяти SPA (не в localStorage!)
- **Refresh token:** 30 дней, httpOnly cookie
- **Shared secret:** одинаковый у Auth Service и API Gateway (через переменные окружения)

---

## 10. Мониторинг

### 10.1 Spring Actuator endpoints

Каждый сервис предоставляет:
```
/actuator/health       — статус сервиса (UP/DOWN)
/actuator/prometheus   — метрики для Prometheus
/actuator/info         — информация о сервисе
```

### 10.2 Prometheus targets

```yaml
# prometheus/prometheus.yml
scrape_configs:
  - job_name: 'api-gateway'
    metrics_path: '/actuator/prometheus'
    static_configs:
      - targets: ['api-gateway:8080']
  - job_name: 'auth-service'
    metrics_path: '/actuator/prometheus'
    static_configs:
      - targets: ['auth-service:8081']
  # ... аналогично для каждого сервиса
```

### 10.3 Базовый Grafana Dashboard

Метрики для первого дашборда:
- JVM Memory (heap/non-heap) по сервисам
- HTTP Request Rate + Latency (p50, p95, p99) по сервисам
- HTTP Error Rate (4xx, 5xx)
- Kafka consumer lag
- Database connection pool (active, idle, waiting)
- Uptime по сервисам

---

## 11. Принятые технические решения (ADR Summary)

| ID | Решение | Обоснование |
|----|---------|-------------|
| ADR-001 | Микросервисная архитектура | Учебная ценность, опыт проектирования распределённых систем |
| ADR-002 | Kafka для рыночных данных | Decoupling сервиса котировок от потребителей, compact-топики для справочников |
| ADR-003 | PostgreSQL per service | Database-per-service pattern, изоляция данных |
| ADR-004 | JWT без Keycloak | Простота MVP, понимание механизма аутентификации. Keycloak — позже |
| ADR-005 | Event Sourcing Lite для портфеля | Сделки как источник истины, позиции как кэш. Простота, аудируемость |
| ADR-006 | API Gateway (Spring Cloud Gateway) | Единая точка входа, централизованная JWT-валидация, маршрутизация |
| ADR-007 | Vue.js + TypeScript | Пологая кривая обучения, строгая типизация |
| ADR-008 | Gradle Kotlin DSL | Современный инструмент сборки, обучение |
| ADR-009 | Liquibase | Enterprise-подход к миграциям БД |
| ADR-010 | Code-first API | SpringDoc + аннотации → автогенерация OpenAPI |

---

*Документ подготовлен: март 2026. Ожидает ревью.*
