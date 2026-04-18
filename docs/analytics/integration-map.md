# Карта интеграций Finance App

Все взаимодействия между компонентами системы: REST между сервисами, Kafka, внешние API, frontend ↔ backend.

---

## 1. REST-вызовы между сервисами

| Источник | Назначение | Метод | Путь | Зачем | Fallback при недоступности |
|----------|-----------|-------|------|-------|---------------------------|
| Frontend (Vue) | API Gateway (через Nginx) | * | `/api/*` | Все клиентские запросы | toast «Сервис недоступен», `Promise.allSettled` на Dashboard |
| API Gateway | auth-service | * | `/api/v1/auth/**` | Маршрутизация регистрации, логина, refresh, /me | 503 наружу |
| API Gateway | portfolio-service | * | `/api/v1/portfolio/**` | Сделки, позиции, импорт | 503 наружу |
| API Gateway | planner-service | * | `/api/v1/planner/**` | Параметры, расчёт прогноза | 503 наружу |
| API Gateway | networth-service | * | `/api/v1/networth/**` | Активы, обязательства, snapshot | 503 наружу |
| networth-service | portfolio-service | GET | `/api/v1/portfolio/summary` | Получение `totalValue` для расчёта Net Worth | `portfolioValue = 0` (graceful degradation), Net Worth считается без портфеля |

> **Примечание:** Только один service-to-service REST-вызов — `networth → portfolio`. Все остальные межсервисные данные передаются через Kafka.

### Заголовки в межсервисных REST-вызовах

| Заголовок | От кого | К кому | Зачем |
|-----------|---------|--------|-------|
| `X-User-Id` | API Gateway | downstream-сервис | Идентификация пользователя после JWT-валидации gateway |
| `X-User-Id` | networth-service | portfolio-service | Прокидывание контекста пользователя (Net Worth берёт `X-User-Id` из своего входящего запроса) |

---

## 2. Kafka-взаимодействия

| Producer | Topic | Consumer | Зачем |
|----------|-------|----------|-------|
| market-data-service | `market-data.quotes` | portfolio-service | Обновление `current_price`, пересчёт PnL по позициям |
| market-data-service | `market-data.instruments` | portfolio-service | Наполнение справочника инструментов (имена, лоты, валюта) |
| market-data-service | `market-data.currencies` | portfolio-service | Сохранение курсов валют (USD/EUR/CNY → RUB) |

Подробнее — в [kafka-integration.md](kafka-integration.md).

---

## 3. Внешние API

| Сервис | Внешний API | URL | Формат | Аутентификация | Частота вызова | При недоступности |
|--------|-------------|-----|--------|----------------|----------------|---------------------|
| market-data-service | MOEX ISS (котировки) | `https://iss.moex.com/iss/engines/stock/markets/shares/boards/TQBR/securities.json` | JSON | Не требуется (публичный) | Каждые 30 мин 10:00–18:00 MON–FRI | Логируется WARN, `MarketDataScheduler.updateQuotes()` пропускает прогон, следующий — по расписанию |
| market-data-service | MOEX ISS (облигации) | `https://iss.moex.com/iss/engines/stock/markets/bonds/boards/TQOB/securities.json` | JSON | Не требуется | По тому же расписанию | Аналогично |
| market-data-service | MOEX ISS (метаданные) | `https://iss.moex.com/iss/engines/stock/markets/shares/boards/TQBR/securities.json?iss.only=securities` | JSON | Не требуется | Ежедневно 07:00 | Аналогично |
| market-data-service | ЦБ РФ (курсы валют) | `http://www.cbr.ru/scripts/XML_daily.asp` | XML (Windows-1251) | Не требуется | Ежедневно 18:00 | Аналогично |

### Особенности внешних API

**MOEX ISS:**
- Публичный API без авторизации.
- Возвращает «блочный» JSON: `{"securities": {"columns": [...], "data": [[...], ...]}}`.
- Парсится в `Map<String, Object>` через `MoexApiClient.parseBlock()`.
- Значимые поля: `SECID, SHORTNAME, LAST, PREVPRICE, CHANGE, CHANGEPCT, VOLTODAY, UPDATETIME, LOTSIZE, FACEVALUE`.

**ЦБ РФ:**
- Кодировка ответа — Windows-1251 (исторический legacy).
- XML с корнем `<ValCurs Date="dd.MM.yyyy">`, дочерние `<Valute>` с `<CharCode>, <Nominal>, <Value>`.
- Десятичный разделитель — запятая (`"59,34"`), нужно заменять на точку.
- Реальный курс = `Value / Nominal` (например, JPY: 59.34 за 100 yen → 0.5934 за 1 yen).

---

## 4. C4 Container Diagram

```mermaid
graph TB
    subgraph "Внешний мир"
        User[👤 Пользователь<br/>Web Browser]
        MOEX[📈 MOEX ISS API<br/>iss.moex.com]
        CBR[🏦 ЦБ РФ<br/>cbr.ru]
    end

    subgraph "Frontend Container"
        Nginx[Nginx :80<br/>SPA + reverse proxy]
        Vue[Vue 3 SPA<br/>built artifacts]
    end

    subgraph "Gateway Layer"
        Gateway[API Gateway :8080<br/>Spring Cloud Gateway<br/>JWT validation]
    end

    subgraph "Backend Services"
        Auth[Auth Service :8081]
        Portfolio[Portfolio Service :8082]
        Planner[Planner Service :8083]
        NetWorth[Net Worth Service :8084]
        MarketData[Market Data Service :8085<br/>Scheduler-only]
    end

    subgraph "Data Layer"
        AuthDB[(auth_db<br/>PostgreSQL :5441)]
        PortfolioDB[(portfolio_db<br/>PostgreSQL :5442)]
        PlannerDB[(planner_db<br/>PostgreSQL :5443)]
        NetWorthDB[(networth_db<br/>PostgreSQL :5444)]
    end

    subgraph "Messaging"
        Kafka[Apache Kafka :9092<br/>KRaft mode<br/>3 topics, compact policy]
    end

    User -->|HTTPS / HTTP| Nginx
    Nginx -->|static| Vue
    Nginx -->|/api/*| Gateway

    Gateway -->|REST<br/>+ X-User-Id| Auth
    Gateway -->|REST<br/>+ X-User-Id| Portfolio
    Gateway -->|REST<br/>+ X-User-Id| Planner
    Gateway -->|REST<br/>+ X-User-Id| NetWorth

    Auth --> AuthDB
    Portfolio --> PortfolioDB
    Planner --> PlannerDB
    NetWorth --> NetWorthDB

    NetWorth -.->|REST GET /summary<br/>+ X-User-Id| Portfolio

    MarketData -->|HTTP GET<br/>JSON| MOEX
    MarketData -->|HTTP GET<br/>XML Win-1251| CBR

    MarketData -->|produce<br/>quotes/instruments/currencies| Kafka
    Kafka -->|consume<br/>group portfolio-service| Portfolio

    style Gateway fill:#dbeafe,stroke:#1e40af
    style Kafka fill:#fef3c7,stroke:#a16207
    style MOEX fill:#fce7f3,stroke:#9d174d
    style CBR fill:#fce7f3,stroke:#9d174d
    style User fill:#d1fae5,stroke:#065f46
```

**Тип связей:**
- `→` сплошные стрелки — синхронные вызовы (HTTP)
- `-.→` пунктирные — опциональные/graceful (с fallback)
- Kafka обозначен как два потока (produce/consume)

---

## 5. Sequence-диаграммы ключевых потоков

### 5.1. Регистрация и авторизация

```mermaid
sequenceDiagram
    autonumber
    actor U as Пользователь
    participant FE as Vue SPA
    participant N as Nginx
    participant GW as API Gateway
    participant AS as Auth Service
    participant DB as auth_db

    U->>FE: Заполняет форму регистрации
    FE->>N: POST /api/v1/auth/register
    N->>GW: проксирование
    GW->>GW: путь публичный → пропускает без JWT
    GW->>AS: POST /api/v1/auth/register
    AS->>DB: SELECT users WHERE email=?
    DB-->>AS: empty
    AS->>AS: passwordEncoder.encode(password)<br/>(BCrypt strength=10)
    AS->>DB: INSERT users(...)
    DB-->>AS: id=1
    AS->>AS: jwtService.generateAccessToken(user)<br/>jwtService.generateRefreshToken() (UUID)
    AS->>DB: INSERT refresh_tokens(user_id=1, token=UUID, expires_at, revoked=false)
    AS-->>GW: 201 Created<br/>{accessToken, refreshToken, expiresIn}
    GW-->>N: 201
    N-->>FE: 201
    FE->>FE: store accessToken (closure)<br/>localStorage.set(refreshToken)
    FE->>U: redirect /dashboard

    Note over U,DB: Дальше пользователь делает защищённые запросы
    U->>FE: Действие на UI
    FE->>N: GET /api/v1/auth/me<br/>Authorization: Bearer <accessToken>
    N->>GW: проксирование
    GW->>GW: JwtAuthGlobalFilter:<br/>validate → extract userId<br/>→ inject X-User-Id
    GW->>AS: GET /api/v1/auth/me<br/>X-User-Id: 1
    AS-->>GW: 200 OK + UserResponse
    GW-->>FE: 200
```

### 5.2. Добавление сделки и пересчёт портфеля

```mermaid
sequenceDiagram
    autonumber
    actor U as Пользователь
    participant FE as Vue SPA
    participant GW as API Gateway
    participant PS as Portfolio Service
    participant DB as portfolio_db

    U->>FE: Заполняет форму "Добавить сделку"<br/>(SBER, BUY, 100, 250.50)
    FE->>GW: POST /api/v1/portfolio/trades<br/>Authorization: Bearer ...
    GW->>GW: JWT validate → X-User-Id=1
    GW->>PS: POST .../trades + X-User-Id

    PS->>PS: @Valid TradeRequest<br/>(если SELL — validateSellQuantity)
    PS->>DB: INSERT trades(...)
    DB-->>PS: trade.id=42

    PS->>PS: PortfolioCalculationService.recalculatePosition(userId=1, ticker="SBER")
    PS->>DB: SELECT * FROM trades WHERE user_id=1 AND ticker='SBER'
    DB-->>PS: List<Trade>
    PS->>PS: Считаем VWAP, totalQuantity, totalInvested
    PS->>DB: SELECT * FROM portfolio_positions WHERE user_id=1 AND ticker='SBER'
    alt totalQuantity > 0 AND позиция существует
        PS->>DB: UPDATE portfolio_positions SET avg_price=, total_qty=, total_invested=, recalculated_at=NOW()
    else totalQuantity > 0 AND позиции нет
        PS->>DB: INSERT portfolio_positions(...)
    else totalQuantity ≤ 0
        PS->>DB: DELETE FROM portfolio_positions WHERE user_id=1 AND ticker='SBER'
    end

    PS-->>GW: 201 Created + TradeResponse
    GW-->>FE: 201
    FE->>FE: pinia store update<br/>refresh table
```

### 5.3. Обновление котировок (asynchronous)

```mermaid
sequenceDiagram
    autonumber
    participant Cron as @Scheduled
    participant MDS as Market Data Service
    participant MOEX as MOEX ISS API
    participant K as Kafka<br/>(market-data.quotes)
    participant PS as Portfolio Service
    participant DB as portfolio_db

    Cron->>MDS: updateQuotes() (10:00, 10:30, ...)
    MDS->>MOEX: GET securities.json
    MOEX-->>MDS: JSON
    MDS->>MDS: parse → List<QuoteMessage>
    loop по тикерам
        MDS->>K: send(key=SBER, value={ticker:SBER, price:285.5, ...})
    end

    Note right of K: Compact: только последнее на ticker

    K->>PS: deliver QuoteMessage (group=portfolio-service)
    PS->>PS: handleQuote() @Transactional
    PS->>DB: SELECT * FROM portfolio_positions WHERE ticker=SBER
    DB-->>PS: List (все пользователи)
    loop для каждой позиции
        PS->>PS: current_price = 285.5<br/>current_value = 285.5 × qty<br/>unrealized_pnl = current_value - total_invested<br/>unrealized_pnl_percent = pnl/invested×100
    end
    PS->>DB: UPDATE portfolio_positions ...
    PS-->>K: commit offset
```

### 5.4. Расчёт Net Worth (с REST к portfolio)

```mermaid
sequenceDiagram
    autonumber
    actor U as Пользователь
    participant FE as Vue SPA
    participant GW as API Gateway
    participant NS as Net Worth Service
    participant PS as Portfolio Service
    participant NDB as networth_db
    participant PDB as portfolio_db

    U->>FE: Открывает /dashboard или /networth
    FE->>GW: GET /api/v1/networth/summary
    GW->>GW: JWT validate → X-User-Id=1
    GW->>NS: GET /summary + X-User-Id=1

    par Параллельно собираем данные
        NS->>NDB: SELECT SUM(value) FROM assets WHERE user_id=1
        NDB-->>NS: totalAssets=750000
    and
        NS->>NDB: SELECT SUM(value) FROM liabilities WHERE user_id=1
        NDB-->>NS: totalLiabilities=80000
    and
        NS->>PS: GET /api/v1/portfolio/summary<br/>X-User-Id: 1
        alt portfolio-service доступен
            PS->>PDB: SELECT * FROM portfolio_positions WHERE user_id=1
            PS-->>NS: 200 + {totalValue: 30050, ...}
        else portfolio-service недоступен
            PS--xNS: timeout / 5xx
            NS->>NS: log.warn(...)<br/>portfolioValue = 0
        end
    end

    NS->>NS: totalAssetsWithPortfolio = 750000 + 30050 = 780050<br/>netWorth = 780050 - 80000 = 700050

    NS-->>GW: 200 OK + NetWorthSummaryResponse
    GW-->>FE: 200
    FE->>FE: render widget "Net Worth: 700,050 ₽"
```

### 5.5. Импорт CSV-сделок

```mermaid
sequenceDiagram
    autonumber
    actor U as Пользователь
    participant FE as Vue SPA
    participant GW as API Gateway
    participant PS as Portfolio Service
    participant DB as portfolio_db

    U->>FE: Открывает модалку "Импорт CSV"<br/>выбирает trades.csv
    FE->>GW: POST /api/v1/portfolio/trades/import<br/>multipart/form-data
    GW->>PS: проксирование с X-User-Id

    PS->>PS: validate file: .csv? size ≤ 10MB?
    alt битый файл
        PS-->>GW: 400 CSV Import Error
    else файл OK
        PS->>PS: parse CSV (auto-detect ; или ,)<br/>UTF-8 + BOM
        loop для каждой строки
            PS->>PS: validate: date, ticker, type, qty>0, price>0
            alt parse error в строке
                PS->>PS: errors.add("Строка N: ...")
                PS->>PS: skipped++
            else строка OK
                PS->>DB: existsByUserIdAndTickerAndTradeDateAndQuantityAndPrice?
                alt дубликат
                    PS->>PS: duplicates++ skipped++
                else не дубликат
                    alt SELL
                        PS->>PS: проверить available qty (БД + batch buffer)
                        alt insufficient
                            PS->>PS: errors.add(...) skipped++
                        else OK
                            PS->>DB: INSERT trades(..., source=CSV_IMPORT)
                            PS->>PS: imported++
                            PS->>PS: tickerSet.add(ticker)
                        end
                    else BUY
                        PS->>DB: INSERT trades(...)
                        PS->>PS: imported++
                        PS->>PS: tickerSet.add(ticker)
                    end
                end
            end
        end
        loop для каждого тикера в tickerSet
            PS->>PS: recalculatePosition(userId, ticker)
            PS->>DB: UPDATE/INSERT portfolio_positions
        end
        PS->>DB: INSERT import_history(filename, imported, skipped, status)
        PS-->>GW: 200 OK<br/>ImportResultResponse{imported, skipped, duplicates, errors}
    end
    GW-->>FE: 200
    FE->>FE: показать summary "Импортировано N, пропущено M"
```

---

## 6. Сетевая топология

```mermaid
graph LR
    subgraph "Host network"
        Browser
    end

    subgraph "Docker bridge: finance-app-network"
        F[finance-frontend:80]
        G[finance-api-gateway:8080]
        A[finance-auth-service:8081]
        P[finance-portfolio-service:8082]
        L[finance-planner-service:8083]
        N[finance-networth-service:8084]
        M[finance-market-data-service:8085]
        K[finance-kafka:29092]
        DB1[(finance-auth-db)]
        DB2[(finance-portfolio-db)]
        DB3[(finance-planner-db)]
        DB4[(finance-networth-db)]
    end

    Browser -->|localhost:80| F
    Browser -->|localhost:8080| G
    Browser -.->|localhost:5441-5444| DB1
    Browser -.->|localhost:9092| K

    F -->|api-gateway:8080| G
    G --> A
    G --> P
    G --> L
    G --> N

    A --> DB1
    P --> DB2
    L --> DB3
    N --> DB4
    N --> P

    M --> K
    P --> K
```

**Проброшенные порты на хост (docker-compose ports):**
- 80 → frontend
- 8080–8085 → backend-сервисы
- 5441–5444 → PostgreSQL (для отладки IDE/psql)
- 9092 → Kafka (внешний listener)

**Внутренние имена в docker-сети:**
- Все сервисы доступны друг другу по имени контейнера: `auth-service`, `portfolio-service`, `kafka`, `auth-db`, и т.д.

---

## 7. Зависимости запуска (depends_on chain)

```mermaid
graph TD
    AuthDB[auth-db] --> Auth[auth-service]
    PortfolioDB[portfolio-db] --> Portfolio[portfolio-service]
    PlannerDB[planner-db] --> Planner[planner-service]
    NetworthDB[networth-db] --> NetWorth[networth-service]

    Kafka[kafka] --> KafkaInit[kafka-init]
    Kafka --> Portfolio
    Kafka --> MarketData[market-data-service]

    Auth --> Gateway[api-gateway]
    Gateway --> Frontend[frontend]

    Portfolio --> NetWorth

    style Gateway fill:#dbeafe
    style Kafka fill:#fef3c7
```

Все depends_on используют `condition: service_healthy` (для kafka-init и frontend — без healthy-условия).

---

## 8. Сводка типов взаимодействия

| Тип | Описание | Где используется | Гарантии |
|-----|----------|------------------|----------|
| Synchronous REST | HTTP request-response | Frontend ↔ Gateway, Gateway ↔ services, NetWorth ↔ Portfolio | Timeout по умолчанию (~30 сек) |
| Asynchronous Event (Kafka) | Producer публикует, Consumer асинхронно обрабатывает | Market Data → Portfolio | At-least-once, идемпотентные handlers |
| Database direct | JDBC через JPA/Hibernate | service ↔ его БД | ACID транзакции |
| External HTTP | RestClient/HttpClient к внешним сервисам | Market Data → MOEX/CBR | try/catch, лог при сбое, следующий прогон по cron |

---

## 9. SLA / Resilience patterns

| Сценарий | Поведение системы |
|----------|-------------------|
| Auth service упал | 503 на gateway. Фронт показывает ошибку. Существующие JWT остаются валидны до истечения (gateway проверяет подпись локально). |
| Portfolio service упал | Net Worth Summary вернёт `portfolioValue = 0` (graceful). Сделки и позиции недоступны. |
| Planner service упал | Dashboard widget «Прогноз» не отрисуется (`Promise.allSettled`). Остальное работает. |
| Net Worth service упал | Активы/обязательства недоступны. Остальное работает. |
| Market Data service упал | Котировки перестают обновляться. Позиции продолжают показывать последнюю известную цену из БД. Не критично. |
| Kafka упал | Consumer (Portfolio) ретраит подключение бесконечно. Сообщения не теряются (compact). После восстановления всё подхватится. Producer (Market Data) залогирует ошибку и продолжит по cron. |
| MOEX/CBR упал | Очередной прогон scheduler-а пропускается. Следующий — по расписанию. |
| Любая БД упала | Сервис не сможет обработать запросы → 500/503. Восстановление автоматическое после возврата БД (HikariCP пере-создаст коннект-пул). |

---

## 10. Чек-лист изменений при добавлении нового сервиса

При добавлении нового микросервиса (например, `notification-service`):

1. Создать новый Spring Boot модуль в `services/`.
2. Добавить новую БД в `docker-compose.yml` (если нужна).
3. Добавить сервис в `docker-compose.yml` с healthcheck и `depends_on`.
4. Прописать маршрут в `api-gateway/application.yml` (`/api/v1/notification/**`).
5. Добавить сервис как scrape target в `infrastructure/prometheus/prometheus.yml`.
6. Если использует Kafka — добавить новый топик в `infrastructure/kafka/create-topics.sh`.
7. Создать чек-листы: глоссарий обновить, добавить раздел в API spec, описать в data-model и kafka-integration.
8. Учебный журнал.
