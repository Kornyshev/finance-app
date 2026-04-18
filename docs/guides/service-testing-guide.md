# Руководство по проверке каждого микросервиса

Этот документ описывает каждый из 6 микросервисов: эндпоинты, БД-подключения, работа с Kafka, команды для логов и перезапуска.

> Все примеры предполагают, что система запущена через `docker compose up -d`.
> Получение JWT-токена — см. [local-setup.md](local-setup.md#33-логин-и-сохранение-jwt). Везде ниже подразумевается переменная `$TOKEN`.

---

## Общее: команды Docker Compose

```bash
docker compose ps                      # статус всех контейнеров
docker compose logs -f <service-name>  # логи одного сервиса (follow)
docker compose logs --tail=100 <name>  # последние 100 строк
docker compose restart <service-name>  # перезапустить один сервис
docker compose stop <service-name>     # остановить
docker compose up -d <service-name>    # поднять
```

Имена сервисов (как в `docker-compose.yml`):
`auth-service`, `api-gateway`, `portfolio-service`, `planner-service`, `networth-service`, `market-data-service`, `kafka`, `auth-db`, `portfolio-db`, `planner-db`, `networth-db`, `frontend`.

### Подключение к PostgreSQL

Все БД доступны как с хоста (по проброшенным портам), так и из контейнера. Учётные данные везде одинаковы: **user `postgres`, password `postgres`** (см. `.env.example`).

| Сервис | Host | Host-порт | Internal host | Internal port | DB name |
|--------|------|-----------|---------------|---------------|---------|
| auth-service | `localhost` | `5441` | `auth-db` | `5432` | `auth_db` |
| portfolio-service | `localhost` | `5442` | `portfolio-db` | `5432` | `portfolio_db` |
| planner-service | `localhost` | `5443` | `planner-db` | `5432` | `planner_db` |
| networth-service | `localhost` | `5444` | `networth-db` | `5432` | `networth_db` |

Через `psql` с хоста (требует установленного `postgresql-client`):
```bash
psql -h localhost -p 5441 -U postgres -d auth_db
# пароль: postgres
```

Через контейнер (если `psql` нет на хосте):
```bash
docker exec -it finance-auth-db psql -U postgres -d auth_db
```

В IntelliJ IDEA/DataGrip: **Database → New → PostgreSQL** → Host `localhost`, Port `5441` (для auth), User `postgres`, Password `postgres`, Database `auth_db`.

---

## 1. Auth Service

**Назначение:** регистрация пользователей, логин, выпуск и обновление JWT-токенов.

**Порт:** `8081` (прямой), также доступен через API Gateway: `http://localhost/api/v1/auth/*`
**База данных:** `auth_db` (host-порт 5441)
**Kafka:** не используется

### REST-эндпоинты

| Метод | Путь | Описание | Защищён JWT |
|-------|------|----------|-------------|
| POST | `/api/v1/auth/register` | Регистрация | ❌ |
| POST | `/api/v1/auth/login` | Логин, получение access + refresh | ❌ |
| POST | `/api/v1/auth/refresh` | Обновление access по refresh | ❌ |
| GET | `/api/v1/auth/me` | Текущий пользователь | ✅ |

### Примеры curl

**Регистрация:**
```bash
curl -X POST http://localhost:8081/api/v1/auth/register \
  -H "Content-Type: application/json" \
  -d '{"email":"user1@test.com","password":"Pass1234!","firstName":"Иван","lastName":"Петров"}'
```

**Логин:**
```bash
curl -X POST http://localhost:8081/api/v1/auth/login \
  -H "Content-Type: application/json" \
  -d '{"email":"user1@test.com","password":"Pass1234!"}'
```

**Refresh токена:**
```bash
curl -X POST http://localhost:8081/api/v1/auth/refresh \
  -H "Content-Type: application/json" \
  -d '{"refreshToken":"<сюда refresh-token из логина>"}'
```

**Текущий пользователь:**
```bash
curl -s http://localhost:8081/api/v1/auth/me \
  -H "Authorization: Bearer $TOKEN"
```

### Просмотр данных в БД

```bash
docker exec -it finance-auth-db psql -U postgres -d auth_db \
  -c "SELECT id, email, first_name, last_name, created_at FROM users;"

docker exec -it finance-auth-db psql -U postgres -d auth_db \
  -c "SELECT id, user_id, expires_at FROM refresh_tokens;"
```

### Логи и перезапуск
```bash
docker compose logs -f auth-service
docker compose restart auth-service
```

---

## 2. API Gateway

**Назначение:** единая точка входа, JWT-валидация, маршрутизация, CORS.

**Порт:** `8080`
**База данных:** нет (stateless)
**Kafka:** нет

### Маршруты

| Путь | Куда |
|------|------|
| `/api/v1/auth/**` | auth-service:8081 |
| `/api/v1/portfolio/**` | portfolio-service:8082 |
| `/api/v1/planner/**` | planner-service:8083 |
| `/api/v1/networth/**` | networth-service:8084 |

### Публичные эндпоинты (без JWT)
- `/api/v1/auth/register`
- `/api/v1/auth/login`
- `/api/v1/auth/refresh`
- `/actuator/**`

Все остальные требуют заголовок `Authorization: Bearer <token>`. Gateway извлекает `userId` из JWT и добавляет заголовок `X-User-Id` для downstream-сервисов.

### Проверка маршрутизации

```bash
# Без JWT — должен вернуть 401
curl -i http://localhost:8080/api/v1/portfolio/positions

# С JWT — проксируется в portfolio-service
curl -s http://localhost:8080/api/v1/portfolio/positions \
  -H "Authorization: Bearer $TOKEN"

# Health и список маршрутов
curl -s http://localhost:8080/actuator/health
curl -s http://localhost:8080/actuator/gateway/routes | jq .
```

### Логи и перезапуск
```bash
docker compose logs -f api-gateway
docker compose restart api-gateway
```

---

## 3. Portfolio Service

**Назначение:** учёт сделок, расчёт позиций (VWAP), P&L, импорт CSV, потребление котировок из Kafka.

**Порт:** `8082` (прямой), `http://localhost/api/v1/portfolio/*` (через gateway)
**База данных:** `portfolio_db` (host-порт 5442)
**Kafka:** consumer для `market-data.quotes`, `market-data.instruments`, `market-data.currencies` (consumer-group `portfolio-service`)

### REST-эндпоинты

| Метод | Путь | Описание |
|-------|------|----------|
| POST | `/api/v1/portfolio/trades` | Создать сделку |
| GET | `/api/v1/portfolio/trades` | Список сделок (пагинация) |
| GET | `/api/v1/portfolio/trades/{id}` | Получить сделку |
| PUT | `/api/v1/portfolio/trades/{id}` | Обновить сделку |
| DELETE | `/api/v1/portfolio/trades/{id}` | Удалить сделку |
| POST | `/api/v1/portfolio/trades/import` | Импорт сделок из CSV (multipart) |
| GET | `/api/v1/portfolio/positions` | Текущие позиции |
| GET | `/api/v1/portfolio/summary` | Сводка портфеля |
| GET | `/api/v1/portfolio/allocation` | Распределение по типам |
| GET | `/api/v1/portfolio/pnl` | P&L по позициям |

### Примеры curl

**Создать сделку:**
```bash
curl -X POST http://localhost:8082/api/v1/portfolio/trades \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer $TOKEN" \
  -d '{
    "ticker":"SBER","instrumentType":"STOCK","tradeType":"BUY",
    "quantity":100,"price":250.50,"commission":50,
    "currency":"RUB","tradeDate":"2026-04-01"
  }'
```

**Список сделок (с пагинацией):**
```bash
curl -s "http://localhost:8082/api/v1/portfolio/trades?page=0&size=20&sort=tradeDate,desc" \
  -H "Authorization: Bearer $TOKEN"
```

**Импорт CSV:**

Создайте файл `trades.csv`:
```csv
ticker,instrumentType,tradeType,quantity,price,commission,currency,tradeDate
SBER,STOCK,BUY,100,250.50,50,RUB,2026-04-01
GAZP,STOCK,BUY,50,180.00,30,RUB,2026-04-02
LKOH,STOCK,SELL,10,7800.00,40,RUB,2026-04-03
```

Загрузите:
```bash
curl -X POST http://localhost:8082/api/v1/portfolio/trades/import \
  -H "Authorization: Bearer $TOKEN" \
  -F "file=@trades.csv"
```

Лимит файла — 10 МБ.

**Сводка/распределение/P&L:**
```bash
curl -s http://localhost:8082/api/v1/portfolio/summary    -H "Authorization: Bearer $TOKEN"
curl -s http://localhost:8082/api/v1/portfolio/allocation -H "Authorization: Bearer $TOKEN"
curl -s http://localhost:8082/api/v1/portfolio/pnl        -H "Authorization: Bearer $TOKEN"
```

### Просмотр данных в БД

```bash
docker exec -it finance-portfolio-db psql -U postgres -d portfolio_db -c "\dt"

docker exec -it finance-portfolio-db psql -U postgres -d portfolio_db \
  -c "SELECT id, user_id, ticker, trade_type, quantity, price, trade_date FROM trades ORDER BY trade_date DESC;"

docker exec -it finance-portfolio-db psql -U postgres -d portfolio_db \
  -c "SELECT user_id, ticker, total_quantity, average_price, current_price, unrealized_pnl FROM portfolio_positions;"

docker exec -it finance-portfolio-db psql -U postgres -d portfolio_db \
  -c "SELECT ticker, short_name, instrument_type, currency FROM instruments;"

docker exec -it finance-portfolio-db psql -U postgres -d portfolio_db \
  -c "SELECT pair, rate, rate_date FROM currency_rates ORDER BY rate_date DESC LIMIT 10;"
```

### Kafka в Portfolio Service

Сервис подписан на 3 топика:
- **`market-data.quotes`** — обновляет `current_price`, `current_value` и `unrealized_pnl` для всех позиций по тикеру
- **`market-data.instruments`** — upsert в таблицу `instruments`
- **`market-data.currencies`** — upsert в таблицу `currency_rates`

Как руками отправить котировку и проверить что позиция обновилась — см. раздел [Kafka — практическое тестирование](#kafka--практическое-тестирование) ниже.

### Логи и перезапуск
```bash
docker compose logs -f portfolio-service
docker compose restart portfolio-service
```

---

## 4. Planner Service

**Назначение:** хранение параметров планировщика, расчёт прогноза капитала (сложный процент с ежемесячными пополнениями).

**Порт:** `8083` (прямой), `http://localhost/api/v1/planner/*` (через gateway)
**База данных:** `planner_db` (host-порт 5443)
**Kafka:** не используется

### REST-эндпоинты

| Метод | Путь | Описание |
|-------|------|----------|
| GET | `/api/v1/planner/params` | Сохранённые параметры пользователя |
| PUT | `/api/v1/planner/params` | Сохранить/обновить параметры (upsert) |
| POST | `/api/v1/planner/calculate` | Stateless-расчёт по переданным параметрам |
| GET | `/api/v1/planner/projection` | Расчёт по сохранённым параметрам |

### Примеры curl

**Сохранить параметры:**
```bash
curl -X PUT http://localhost:8083/api/v1/planner/params \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer $TOKEN" \
  -d '{"initialCapital":1000000,"monthlySavings":50000,"expectedReturn":10,"horizonYears":15}'
```

**Stateless расчёт (для UI-ползунков):**
```bash
curl -X POST http://localhost:8083/api/v1/planner/calculate \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer $TOKEN" \
  -d '{"initialCapital":500000,"monthlySavings":30000,"expectedReturn":12,"horizonYears":20}'
```

**Прогноз из БД:**
```bash
curl -s http://localhost:8083/api/v1/planner/projection \
  -H "Authorization: Bearer $TOKEN"
```

### Просмотр данных в БД

```bash
docker exec -it finance-planner-db psql -U postgres -d planner_db \
  -c "SELECT user_id, initial_capital, monthly_savings, expected_return, horizon_years FROM planner_params;"
```

### Логи и перезапуск
```bash
docker compose logs -f planner-service
docker compose restart planner-service
```

---

## 5. Net Worth Service

**Назначение:** учёт активов и обязательств, расчёт чистой стоимости с учётом стоимости портфеля (REST к portfolio-service), снэпшоты.

**Порт:** `8084` (прямой), `http://localhost/api/v1/networth/*` (через gateway)
**База данных:** `networth_db` (host-порт 5444)
**Kafka:** consumer-group настроена, но `@KafkaListener` не используется

**Внешняя зависимость:** REST к `http://portfolio-service:8082` для получения `portfolioValue`. При недоступности — graceful degradation (`portfolioValue = 0`).

### REST-эндпоинты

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
| GET | `/api/v1/networth/summary` | Сводка (assets, liabilities, portfolioValue, netWorth) |
| POST | `/api/v1/networth/snapshots` | Создать снэпшот текущего Net Worth |
| GET | `/api/v1/networth/history` | История снэпшотов |

### Примеры curl

**Добавить актив:**
```bash
curl -X POST http://localhost:8084/api/v1/networth/assets \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer $TOKEN" \
  -d '{"name":"Накопительный счёт","category":"DEPOSIT","value":750000,"currency":"RUB"}'
```

Категории активов: `DEPOSIT`, `REAL_ESTATE`, `VEHICLE`, `CASH`, `OTHER`.

**Добавить обязательство:**
```bash
curl -X POST http://localhost:8084/api/v1/networth/liabilities \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer $TOKEN" \
  -d '{"name":"Потребительский кредит","category":"LOAN","value":80000,"currency":"RUB"}'
```

Категории обязательств: `MORTGAGE`, `LOAN`, `DEBT`, `OTHER`.

**Сводка:**
```bash
curl -s http://localhost:8084/api/v1/networth/summary \
  -H "Authorization: Bearer $TOKEN"
```

**Снэпшот и история:**
```bash
curl -X POST http://localhost:8084/api/v1/networth/snapshots -H "Authorization: Bearer $TOKEN"
curl -s   http://localhost:8084/api/v1/networth/history    -H "Authorization: Bearer $TOKEN"
```

### Просмотр данных в БД

```bash
docker exec -it finance-networth-db psql -U postgres -d networth_db \
  -c "SELECT id, user_id, name, category, value, currency FROM assets;"

docker exec -it finance-networth-db psql -U postgres -d networth_db \
  -c "SELECT id, user_id, name, category, value, currency FROM liabilities;"

docker exec -it finance-networth-db psql -U postgres -d networth_db \
  -c "SELECT user_id, snapshot_date, total_assets, total_liabilities, portfolio_value, net_worth FROM networth_snapshots ORDER BY snapshot_date DESC;"
```

### Логи и перезапуск
```bash
docker compose logs -f networth-service
docker compose restart networth-service
```

---

## 6. Market Data Service

**Назначение:** периодический сбор котировок MOEX и курсов ЦБ, отправка в Kafka.

**Порт:** `8085`
**База данных:** нет (stateless)
**Kafka:** producer для топиков `market-data.quotes`, `market-data.instruments`, `market-data.currencies`

### Расписание (cron)

| Что | Cron | Описание |
|-----|------|----------|
| Котировки | `0 */30 10-18 * * MON-FRI` | Каждые 30 мин в рабочие часы |
| Инструменты | `0 0 7 * * *` | Ежедневно в 7:00 |
| Курсы валют | `0 0 18 * * *` | Ежедневно в 18:00 |

### Мониторимые тикеры
SBER, GAZP, LKOH, GMKN, ROSN, YNDX, TCSG, NVTK, PLZL, MGNT.

### REST-эндпоинты
Нет (только scheduler + producer).

### Внешние интеграции
- MOEX ISS: `https://iss.moex.com/iss`
- ЦБ РФ: `http://www.cbr.ru/scripts/XML_daily.asp`

### Логи и перезапуск
```bash
docker compose logs -f market-data-service
docker compose restart market-data-service
```

В логах ищите строки вида:
```
Sent quote: SBER=251.30
Sent instrument: SBER
Sent currency rate: USD/RUB=...
```

Если хочется немедленно протестировать без ожидания cron — отправьте котировку руками (см. ниже).

---

## Kafka — практическое тестирование

### Подключение к Kafka-контейнеру

```bash
docker exec -it finance-kafka bash
# теперь у нас есть kafka-topics, kafka-console-producer, kafka-console-consumer
```

### Список топиков

```bash
docker exec finance-kafka \
  kafka-topics --list --bootstrap-server kafka:29092
```

Ожидаемые топики:
```
market-data.quotes
market-data.instruments
market-data.currencies
__consumer_offsets
```

### Описание топика

```bash
docker exec finance-kafka \
  kafka-topics --describe --bootstrap-server kafka:29092 --topic market-data.quotes
```

### Прочитать сообщения из топика

```bash
# Все сообщения с самого начала, по одному в строку:
docker exec finance-kafka \
  kafka-console-consumer --bootstrap-server kafka:29092 \
  --topic market-data.quotes --from-beginning --timeout-ms 5000

# То же с ключами:
docker exec finance-kafka \
  kafka-console-consumer --bootstrap-server kafka:29092 \
  --topic market-data.quotes --from-beginning \
  --property print.key=true --property key.separator=' = ' --timeout-ms 5000
```

> Используем `--timeout-ms`, иначе consumer будет висеть в ожидании новых сообщений.

### Отправить сообщение руками (проверка Portfolio Consumer)

Сценарий: убедиться, что Portfolio Service получает котировку и обновляет цену позиции.

**Шаг 1.** Создайте сделку для тикера `SBER` (см. раздел Portfolio выше).

**Шаг 2.** Проверьте, что текущая цена пуста или старая:
```bash
docker exec -it finance-portfolio-db psql -U postgres -d portfolio_db \
  -c "SELECT ticker, current_price, current_value, unrealized_pnl FROM portfolio_positions WHERE ticker='SBER';"
```

**Шаг 3.** Отправьте котировку руками:
```bash
docker exec -i finance-kafka \
  kafka-console-producer --bootstrap-server kafka:29092 \
  --topic market-data.quotes \
  --property "parse.key=true" --property "key.separator=:" <<EOF
SBER:{"ticker":"SBER","price":300.50,"timestamp":"2026-04-18T12:00:00Z"}
EOF
```

> Точная JSON-схема `QuoteMessage` — в коде `services/portfolio-service/src/main/java/.../kafka/QuoteMessage.java`. Если поля отличаются — сверьтесь с DTO и поправьте payload.

**Шаг 4.** Через 1–2 секунды проверьте позицию:
```bash
docker exec -it finance-portfolio-db psql -U postgres -d portfolio_db \
  -c "SELECT ticker, current_price, current_value, unrealized_pnl FROM portfolio_positions WHERE ticker='SBER';"
```

`current_price` должен стать 300.50, `current_value = 300.50 × quantity`, `unrealized_pnl` пересчитан.

**Шаг 5.** Логи consumer:
```bash
docker compose logs --tail=50 portfolio-service | grep -i quote
```

### Состояние consumer-групп

Посмотреть, какие группы есть и какой у них offset/lag:
```bash
docker exec finance-kafka \
  kafka-consumer-groups --bootstrap-server kafka:29092 --list

docker exec finance-kafka \
  kafka-consumer-groups --bootstrap-server kafka:29092 \
  --describe --group portfolio-service
```

Если `LAG > 0` — consumer не успевает или упал, проверьте логи `portfolio-service`.

### Сброс offset (перечитать все сообщения с начала)

```bash
docker compose stop portfolio-service

docker exec finance-kafka \
  kafka-consumer-groups --bootstrap-server kafka:29092 \
  --group portfolio-service --reset-offsets --to-earliest \
  --topic market-data.quotes --execute

docker compose start portfolio-service
```

---

## Frontend (Vue SPA)

**Порт:** `80` (через nginx внутри контейнера `finance-frontend`)
**Базовый URL:** `http://localhost`
**API base:** все запросы идут на `/api/*` и проксируются nginx-ом в `api-gateway:8080`.

### Просмотр логов nginx
```bash
docker compose logs -f frontend
```

### Перезапуск
```bash
docker compose restart frontend
```

### Локальная разработка фронта (вне Docker)
```bash
cd frontend
npm install
npm run dev          # http://localhost:5173
# Vite проксирует /api → http://localhost:8080 (api-gateway должен быть запущен)
```
