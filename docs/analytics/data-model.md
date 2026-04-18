# Модель данных Finance App

Описание схем всех четырёх PostgreSQL баз данных. Источник истины — Liquibase changelog в `services/*/src/main/resources/db/changelog/`. Java-сущности (`@Entity`) могут отличаться: в спорном случае правильна **схема Liquibase**.

**Принципы:**
- По одной БД на сервис (database-per-service).
- Связи между БД — только логические (через `user_id`); реальные FK между БД отсутствуют.
- Все БД на PostgreSQL 15. Liquibase управляет миграциями.

---

## 1. База данных `auth_db` (Auth Service)

**Порт (host):** 5441 → 5432 (внутри контейнера)
**Liquibase master:** `db.changelog-master.yaml`, в порядке: 001, 002

### Таблица `users`

Пользователи системы.

| Колонка | Тип PostgreSQL | Nullable | Default | Constraint | Описание |
|---------|----------------|----------|---------|------------|----------|
| `id` | BIGINT | NO | AUTO_INCREMENT | PRIMARY KEY | ID пользователя |
| `email` | VARCHAR(255) | NO | — | UNIQUE | Email (используется для логина) |
| `password_hash` | VARCHAR(255) | NO | — | — | BCrypt hash (60 символов) |
| `first_name` | VARCHAR(100) | YES | — | — | Имя |
| `last_name` | VARCHAR(100) | YES | — | — | Фамилия |
| `enabled` | BOOLEAN | NO | true | — | Активен ли аккаунт |
| `created_at` | TIMESTAMP | YES | CURRENT_TIMESTAMP | — | Дата регистрации |
| `updated_at` | TIMESTAMP | YES | CURRENT_TIMESTAMP | — | Последнее обновление |

**Primary Key:** `id`
**Уникальные ограничения:** `email`
**Индексы:** `idx_users_email` на `email`

---

### Таблица `refresh_tokens`

Активные и отозванные refresh-токены пользователей.

| Колонка | Тип PostgreSQL | Nullable | Default | Constraint | Описание |
|---------|----------------|----------|---------|------------|----------|
| `id` | BIGINT | NO | AUTO_INCREMENT | PRIMARY KEY | ID записи |
| `user_id` | BIGINT | NO | — | FK → users(id) ON DELETE CASCADE | Владелец токена |
| `token` | VARCHAR(255) | NO | — | UNIQUE | UUID-строка |
| `expires_at` | TIMESTAMP | NO | — | — | Дата истечения |
| `revoked` | BOOLEAN | NO | false | — | Отозван ли (token rotation) |
| `created_at` | TIMESTAMP | YES | CURRENT_TIMESTAMP | — | Когда выпущен |

**Primary Key:** `id`
**Foreign Keys:** `fk_refresh_tokens_user_id` (`user_id` → `users.id`, ON DELETE CASCADE)
**Уникальные ограничения:** `token`
**Индексы:**
- `idx_refresh_tokens_token` (`token`)
- `idx_refresh_tokens_user_id` (`user_id`)

### ER-диаграмма `auth_db`

```mermaid
erDiagram
    USERS ||--o{ REFRESH_TOKENS : "owns"

    USERS {
        bigint id PK
        varchar(255) email UK
        varchar(255) password_hash
        varchar(100) first_name
        varchar(100) last_name
        boolean enabled
        timestamp created_at
        timestamp updated_at
    }

    REFRESH_TOKENS {
        bigint id PK
        bigint user_id FK
        varchar(255) token UK
        timestamp expires_at
        boolean revoked
        timestamp created_at
    }
```

---

## 2. База данных `portfolio_db` (Portfolio Service)

**Порт (host):** 5442 → 5432
**Liquibase master:** в порядке 001..005

### Таблица `trades`

Каждая сделка — отдельная строка. Является источником данных для расчёта позиций.

| Колонка | Тип PostgreSQL | Nullable | Default | Constraint | Описание |
|---------|----------------|----------|---------|------------|----------|
| `id` | BIGINT | NO | AUTO_INCREMENT | PRIMARY KEY | |
| `user_id` | BIGINT | NO | — | — | Владелец сделки (логическая связь с auth_db.users) |
| `ticker` | VARCHAR(20) | NO | — | — | Тикер инструмента (SBER, GAZP, ...) |
| `instrument_type` | VARCHAR(20) | NO | — | — | enum: STOCK, BOND, ETF |
| `trade_type` | VARCHAR(10) | NO | — | — | enum: BUY, SELL |
| `quantity` | INT | NO | — | — | Количество (>0) |
| `price` | DECIMAL(18,6) | NO | — | — | Цена за единицу |
| `commission` | DECIMAL(18,6) | YES | 0 | — | Комиссия |
| `currency` | VARCHAR(3) | NO | RUB | — | ISO 4217 |
| `trade_date` | DATE | NO | — | — | Дата сделки |
| `source` | VARCHAR(20) | NO | MANUAL | — | enum: MANUAL, CSV_IMPORT |
| `notes` | VARCHAR(500) | YES | — | — | Заметка пользователя |
| `created_at` | TIMESTAMP | YES | CURRENT_TIMESTAMP | — | |
| `updated_at` | TIMESTAMP | YES | CURRENT_TIMESTAMP | — | |

**Primary Key:** `id`
**Индексы:**
- `idx_trades_user_id` (`user_id`)
- `idx_trades_user_ticker` (`user_id`, `ticker`)

> Уникальный constraint на «дубликаты» специально не задан — несколько одинаковых сделок (например, две покупки в один день) допустимы. Дедупликация происходит только на уровне CSV-импорта.

---

### Таблица `portfolio_positions`

Текущая позиция по тикеру у пользователя. Поддерживается уникальность `(user_id, ticker)` — у одного пользователя только одна запись по тикеру.

| Колонка | Тип PostgreSQL | Nullable | Default | Constraint | Описание |
|---------|----------------|----------|---------|------------|----------|
| `id` | BIGINT | NO | AUTO_INCREMENT | PRIMARY KEY | |
| `user_id` | BIGINT | NO | — | — | Владелец позиции |
| `ticker` | VARCHAR(20) | NO | — | — | |
| `instrument_type` | VARCHAR(20) | NO | — | — | enum: STOCK, BOND, ETF |
| `total_quantity` | INT | NO | — | — | Итоговое количество (BUY−SELL) |
| `average_price` | DECIMAL(18,6) | NO | — | — | VWAP по BUY-сделкам |
| `total_invested` | DECIMAL(18,2) | NO | — | — | `average_price × total_quantity` |
| `current_price` | DECIMAL(18,6) | YES | — | — | Из Kafka (`market-data.quotes`) |
| `current_value` | DECIMAL(18,2) | YES | — | — | `current_price × total_quantity` |
| `unrealized_pnl` | DECIMAL(18,2) | YES | — | — | `current_value − total_invested` |
| `unrealized_pnl_percent` | DECIMAL(10,4) | YES | — | — | `pnl / invested × 100` |
| `price_updated_at` | TIMESTAMP | YES | — | — | Когда пришла последняя цена |
| `recalculated_at` | TIMESTAMP | YES | CURRENT_TIMESTAMP | — | Когда пересчитана |

**Primary Key:** `id`
**Уникальные ограничения:** `uq_positions_user_ticker` (`user_id`, `ticker`)
**Индексы:** `idx_positions_user_id` (`user_id`)

> Когда `total_quantity ≤ 0`, запись физически удаляется (см. бизнес-правила).

---

### Таблица `import_history`

История CSV-импортов. Используется для аудита и UI «История импортов» (планируется).

| Колонка | Тип PostgreSQL | Nullable | Default | Constraint | Описание |
|---------|----------------|----------|---------|------------|----------|
| `id` | BIGINT | NO | AUTO_INCREMENT | PRIMARY KEY | |
| `user_id` | BIGINT | NO | — | — | Кто импортировал |
| `filename` | VARCHAR(255) | NO | — | — | Имя загруженного файла |
| `broker` | VARCHAR(100) | YES | — | — | Брокер (если идентифицирован) |
| `trades_imported` | INT | YES | 0 | — | Успешно загружено |
| `trades_skipped` | INT | YES | 0 | — | Пропущено |
| `status` | VARCHAR(20) | NO | — | — | `COMPLETED` или `COMPLETED_WITH_ERRORS` |
| `error_details` | TEXT | YES | — | — | Список ошибок (если были) |
| `imported_at` | TIMESTAMP | YES | CURRENT_TIMESTAMP | — | |

**Индексы:** `idx_import_history_user_id` (`user_id`)

---

### Таблица `instruments`

Справочник инструментов. Наполняется из Kafka-топика `market-data.instruments`.

| Колонка | Тип PostgreSQL | Nullable | Default | Constraint | Описание |
|---------|----------------|----------|---------|------------|----------|
| `id` | BIGINT | NO | AUTO_INCREMENT | PRIMARY KEY | |
| `ticker` | VARCHAR(20) | NO | — | UNIQUE | Уникален в системе |
| `short_name` | VARCHAR(100) | YES | — | — | Короткое имя (Сбербанк) |
| `full_name` | VARCHAR(255) | YES | — | — | Полное имя |
| `instrument_type` | VARCHAR(20) | YES | — | — | STOCK / BOND / ETF |
| `board` | VARCHAR(10) | YES | — | — | Биржевой код (TQBR, TQOB) |
| `currency` | VARCHAR(3) | YES | — | — | RUB / USD / EUR |
| `lot_size` | INT | YES | — | — | Размер лота |
| `face_value` | DECIMAL(18,6) | YES | — | — | Номинал (для облигаций) |
| `updated_at` | TIMESTAMP | YES | CURRENT_TIMESTAMP | — | |

**Индексы:** `idx_instruments_ticker` (`ticker`)

---

### Таблица `currency_rates`

Курсы валют. Из Kafka-топика `market-data.currencies`.

| Колонка | Тип PostgreSQL | Nullable | Default | Constraint | Описание |
|---------|----------------|----------|---------|------------|----------|
| `id` | BIGINT | NO | AUTO_INCREMENT | PRIMARY KEY | |
| `pair` | VARCHAR(10) | NO | — | UNIQUE | Например `USDRUB` |
| `rate` | DECIMAL(18,6) | NO | — | — | Текущий курс |
| `rate_date` | DATE | YES | — | — | Дата котировки |
| `source` | VARCHAR(50) | YES | — | — | `CBR` / `MOEX` |
| `updated_at` | TIMESTAMP | YES | CURRENT_TIMESTAMP | — | |

### ER-диаграмма `portfolio_db`

```mermaid
erDiagram
    TRADES ||..|| PORTFOLIO_POSITIONS : "aggregated_into"
    INSTRUMENTS ||..o{ TRADES : "described_by_ticker"
    INSTRUMENTS ||..o{ PORTFOLIO_POSITIONS : "described_by_ticker"
    IMPORT_HISTORY ||..o{ TRADES : "produced"

    TRADES {
        bigint id PK
        bigint user_id
        varchar(20) ticker
        varchar(20) instrument_type
        varchar(10) trade_type
        int quantity
        decimal price
        decimal commission
        varchar(3) currency
        date trade_date
        varchar(20) source
        varchar(500) notes
        timestamp created_at
        timestamp updated_at
    }

    PORTFOLIO_POSITIONS {
        bigint id PK
        bigint user_id
        varchar(20) ticker
        varchar(20) instrument_type
        int total_quantity
        decimal average_price
        decimal total_invested
        decimal current_price
        decimal current_value
        decimal unrealized_pnl
        decimal unrealized_pnl_percent
        timestamp price_updated_at
        timestamp recalculated_at
    }

    INSTRUMENTS {
        bigint id PK
        varchar(20) ticker UK
        varchar(100) short_name
        varchar(255) full_name
        varchar(20) instrument_type
        varchar(10) board
        varchar(3) currency
        int lot_size
        decimal face_value
        timestamp updated_at
    }

    CURRENCY_RATES {
        bigint id PK
        varchar(10) pair UK
        decimal rate
        date rate_date
        varchar(50) source
        timestamp updated_at
    }

    IMPORT_HISTORY {
        bigint id PK
        bigint user_id
        varchar(255) filename
        varchar(100) broker
        int trades_imported
        int trades_skipped
        varchar(20) status
        text error_details
        timestamp imported_at
    }
```

> Линии `..` — логические связи (по `ticker`), реальных FK нет, потому что `instruments` могут отсутствовать в момент создания сделки.

---

## 3. База данных `planner_db` (Planner Service)

**Порт (host):** 5443 → 5432
**Liquibase master:** только 001

### Таблица `planner_params`

Сохранённые параметры планировщика. У пользователя — максимум одна запись.

| Колонка | Тип PostgreSQL | Nullable | Default | Constraint | Описание |
|---------|----------------|----------|---------|------------|----------|
| `id` | BIGINT | NO | AUTO_INCREMENT | PRIMARY KEY | |
| `user_id` | BIGINT | NO | — | UNIQUE | Один пользователь — одна запись |
| `initial_capital` | DECIMAL(18,2) | NO | — | — | Начальный капитал |
| `monthly_savings` | DECIMAL(18,2) | NO | — | — | Ежемесячные пополнения |
| `expected_return` | DECIMAL(8,4) | NO | — | — | Годовая доходность, % |
| `horizon_years` | INT | NO | — | — | Горизонт, лет |
| `created_at` | TIMESTAMP | YES | CURRENT_TIMESTAMP | — | |
| `updated_at` | TIMESTAMP | YES | CURRENT_TIMESTAMP | — | |

**Уникальные ограничения:** `user_id`
**Индексы:** `idx_planner_params_user_id` (`user_id`, UNIQUE)

### ER-диаграмма `planner_db`

```mermaid
erDiagram
    PLANNER_PARAMS {
        bigint id PK
        bigint user_id UK
        decimal initial_capital
        decimal monthly_savings
        decimal expected_return
        int horizon_years
        timestamp created_at
        timestamp updated_at
    }
```

---

## 4. База данных `networth_db` (Net Worth Service)

**Порт (host):** 5444 → 5432
**Liquibase master:** в порядке 001..003

### Таблица `assets`

Активы пользователя (вне портфеля).

| Колонка | Тип PostgreSQL | Nullable | Default | Constraint | Описание |
|---------|----------------|----------|---------|------------|----------|
| `id` | BIGINT | NO | AUTO_INCREMENT | PRIMARY KEY | |
| `user_id` | BIGINT | NO | — | — | Владелец |
| `name` | VARCHAR(255) | NO | — | — | Название актива |
| `category` | VARCHAR(20) | NO | — | — | enum: DEPOSIT, REAL_ESTATE, VEHICLE, CASH, OTHER |
| `value` | DECIMAL(18,2) | NO | — | — | Стоимость (≥ 0) |
| `currency` | VARCHAR(3) | NO | RUB | — | |
| `notes` | VARCHAR(500) | YES | — | — | |
| `created_at` | TIMESTAMP | YES | CURRENT_TIMESTAMP | — | |
| `updated_at` | TIMESTAMP | YES | CURRENT_TIMESTAMP | — | |

**Индексы:** `idx_assets_user_id` (`user_id`)

---

### Таблица `liabilities`

Обязательства пользователя.

| Колонка | Тип PostgreSQL | Nullable | Default | Constraint | Описание |
|---------|----------------|----------|---------|------------|----------|
| `id` | BIGINT | NO | AUTO_INCREMENT | PRIMARY KEY | |
| `user_id` | BIGINT | NO | — | — | Владелец |
| `name` | VARCHAR(255) | NO | — | — | Название |
| `category` | VARCHAR(20) | NO | — | — | enum: MORTGAGE, LOAN, DEBT, OTHER |
| `value` | DECIMAL(18,2) | NO | — | — | Сумма (≥ 0) |
| `currency` | VARCHAR(3) | NO | RUB | — | |
| `notes` | VARCHAR(500) | YES | — | — | |
| `created_at` | TIMESTAMP | YES | CURRENT_TIMESTAMP | — | |
| `updated_at` | TIMESTAMP | YES | CURRENT_TIMESTAMP | — | |

**Индексы:** `idx_liabilities_user_id` (`user_id`)

---

### Таблица `networth_snapshots`

Снэпшоты Net Worth, для построения графика динамики.

| Колонка | Тип PostgreSQL | Nullable | Default | Constraint | Описание |
|---------|----------------|----------|---------|------------|----------|
| `id` | BIGINT | NO | AUTO_INCREMENT | PRIMARY KEY | |
| `user_id` | BIGINT | NO | — | — | Владелец |
| `snapshot_date` | DATE | NO | — | — | Дата снэпшота |
| `total_assets` | DECIMAL(18,2) | NO | — | — | Включая `portfolio_value` |
| `total_liabilities` | DECIMAL(18,2) | NO | — | — | Сумма обязательств |
| `net_worth` | DECIMAL(18,2) | NO | — | — | Итог |
| `portfolio_value` | DECIMAL(18,2) | YES | — | — | Из portfolio-service на момент снэпшота |
| `created_at` | TIMESTAMP | YES | CURRENT_TIMESTAMP | — | |

**Индексы:**
- `idx_networth_snapshots_user_id` (`user_id`)
- `idx_networth_snapshots_user_date` (`user_id`, `snapshot_date`)

> Уникального constraint на `(user_id, snapshot_date)` нет — на одну дату можно сделать несколько снэпшотов.

### ER-диаграмма `networth_db`

```mermaid
erDiagram
    ASSETS {
        bigint id PK
        bigint user_id
        varchar(255) name
        varchar(20) category
        decimal value
        varchar(3) currency
        varchar(500) notes
        timestamp created_at
        timestamp updated_at
    }
    LIABILITIES {
        bigint id PK
        bigint user_id
        varchar(255) name
        varchar(20) category
        decimal value
        varchar(3) currency
        varchar(500) notes
        timestamp created_at
        timestamp updated_at
    }
    NETWORTH_SNAPSHOTS {
        bigint id PK
        bigint user_id
        date snapshot_date
        decimal total_assets
        decimal total_liabilities
        decimal net_worth
        decimal portfolio_value
        timestamp created_at
    }
```

---

## 5. Объединённая логическая модель

Все четыре БД связаны через `user_id`. Реальные FK между БД невозможны (database-per-service), но логически граф такой:

```mermaid
erDiagram
    USERS ||--o{ REFRESH_TOKENS : "auth_db"
    USERS ||--o{ TRADES : "portfolio_db (logical)"
    USERS ||--o{ PORTFOLIO_POSITIONS : "portfolio_db (logical)"
    USERS ||--o{ IMPORT_HISTORY : "portfolio_db (logical)"
    USERS ||--|| PLANNER_PARAMS : "planner_db (logical, 1:1)"
    USERS ||--o{ ASSETS : "networth_db (logical)"
    USERS ||--o{ LIABILITIES : "networth_db (logical)"
    USERS ||--o{ NETWORTH_SNAPSHOTS : "networth_db (logical)"

    TRADES ||..|| PORTFOLIO_POSITIONS : "aggregated_by_ticker"
    INSTRUMENTS ||..o{ PORTFOLIO_POSITIONS : "metadata_via_ticker"
    INSTRUMENTS ||..o{ TRADES : "metadata_via_ticker"

    USERS {
        bigint id PK
        varchar(255) email UK
        varchar(255) password_hash
    }

    REFRESH_TOKENS {
        bigint id PK
        bigint user_id FK
    }

    TRADES {
        bigint id PK
        bigint user_id
        varchar(20) ticker
    }

    PORTFOLIO_POSITIONS {
        bigint id PK
        bigint user_id
        varchar(20) ticker
    }

    IMPORT_HISTORY {
        bigint id PK
        bigint user_id
    }

    INSTRUMENTS {
        bigint id PK
        varchar(20) ticker UK
    }

    PLANNER_PARAMS {
        bigint id PK
        bigint user_id UK
    }

    ASSETS {
        bigint id PK
        bigint user_id
    }

    LIABILITIES {
        bigint id PK
        bigint user_id
    }

    NETWORTH_SNAPSHOTS {
        bigint id PK
        bigint user_id
    }
```

---

## 6. Соглашения о типах данных

| Категория | Тип PostgreSQL | Применение |
|-----------|----------------|------------|
| Идентификаторы | `BIGINT` | Все PK и FK |
| Цены / курсы / коэффициенты | `DECIMAL(18,6)` | `price`, `commission`, `average_price`, `current_price`, `rate`, `face_value` |
| Денежные суммы | `DECIMAL(18,2)` | `total_invested`, `current_value`, `value`, `total_assets`, и т.п. |
| Проценты | `DECIMAL(10,4)` или `DECIMAL(8,4)` | `unrealized_pnl_percent`, `expected_return` |
| Количество | `INT` | `quantity`, `total_quantity`, `lot_size`, `horizon_years` |
| Тикеры | `VARCHAR(20)` | `ticker` |
| Валюта | `VARCHAR(3)` | ISO 4217 (RUB, USD, EUR) |
| Enum-поля | `VARCHAR(N)` | `instrument_type`, `trade_type`, `category`, и т.п. — Hibernate `@Enumerated(STRING)` |
| Заметки | `VARCHAR(500)` | `notes` |
| Имена | `VARCHAR(255)` | `name`, `email` |
| Аудит | `TIMESTAMP` | `created_at`, `updated_at` (default `CURRENT_TIMESTAMP`) |
| Даты бизнес-событий | `DATE` | `trade_date`, `snapshot_date`, `rate_date` |

---

## 7. Замечания и расхождения

- **Кэшированный `current_price` в `portfolio_positions`** — денормализация для скорости. Источник правды — Kafka-топик `market-data.quotes`. После сброса БД позиции остаются, но `current_price` будет null до следующего сообщения из Kafka.
- **`enabled` в `users`** — поле есть в схеме (default true), но в MVP не используется для деактивации (нет UI/API). Заготовка под будущее.
- **`instruments`/`currency_rates` без `user_id`** — общесистемные справочники, не персональные.
- **Каскадное удаление** реализовано только для `refresh_tokens` → `users`. Удаление пользователя в auth_db **не удаляет** его данные в других БД (потребует отдельного процесса очистки в продакшене).
- **Дата `tradeDate`** — поле `DATE` (без времени), потому что биржевая сделка имеет смысл на уровне дня для расчёта позиции.
- **`current_value` пересчитывается лениво** — только при поступлении новой котировки (Kafka). API `/positions` отдаёт текущее значение из БД, не пересчитывая на лету.
