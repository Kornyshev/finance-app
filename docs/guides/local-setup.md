# Полное руководство по локальному запуску

Это руководство покрывает запуск всего проекта Finance App через Docker Compose, проверку работоспособности всех сервисов и полный пользовательский сценарий через `curl`.

---

## 1. Предварительные требования

### Что должно быть установлено

| Инструмент | Минимальная версия | Зачем |
|------------|--------------------|-------|
| **Docker Desktop** для macOS | 4.30+ | Контейнеризация всех сервисов |
| Docker Compose V2 | 2.27+ | Идёт в комплекте с Docker Desktop |
| `curl` | любая | Для smoke-тестов API |
| `jq` (опционально) | любая | Для удобного парсинга JSON-ответов |

> **Только для разработки на хосте** (не нужно для Docker-запуска): JDK 21, Node.js 20+, npm.

### Ресурсы Docker Desktop

Откройте **Docker Desktop → Settings → Resources** и убедитесь, что выделено:

- **CPU:** не менее 4 ядер
- **Memory:** не менее 6 GB (рекомендуется 8 GB — Java-сервисы прожорливы)
- **Disk image size:** не менее 40 GB

### Свободные порты

Проект использует следующие порты на хосте:

| Порт | Сервис |
|------|--------|
| 80 | Nginx (фронтенд + проксирование `/api/*`) |
| 8080 | API Gateway |
| 8081 | Auth Service |
| 8082 | Portfolio Service |
| 8083 | Planner Service |
| 8084 | Net Worth Service |
| 8085 | Market Data Service |
| 5441 | PostgreSQL `auth_db` |
| 5442 | PostgreSQL `portfolio_db` |
| 5443 | PostgreSQL `planner_db` |
| 5444 | PostgreSQL `networth_db` |
| 9092 | Kafka (внешний listener) |
| 3000 | Grafana (опционально) |
| 9090 | Prometheus (опционально) |

Проверить занятость порта:
```bash
lsof -i :8080
```

---

## 2. Запуск всего проекта

### Шаг 1. Подготовить переменные окружения (опционально)

Все переменные имеют разумные дефолты в `docker-compose.yml`, поэтому `.env` файл **не обязателен**. Если хотите переопределить (например, JWT-секрет или порты):

```bash
cp .env.example .env
# отредактируйте .env при необходимости
```

### Шаг 2. Поднять всю систему

```bash
docker compose up -d --build
```

Что произойдёт:
1. Docker соберёт 6 backend-образов через Gradle (первый раз — 5–10 минут)
2. Соберётся frontend-образ через `npm install` + `vite build`
3. Запустятся 4 PostgreSQL, Kafka, kafka-init (создаст топики и завершится), 6 микросервисов и frontend
4. Healthchecks подождут готовности зависимостей перед стартом следующего контейнера

### Шаг 3. Проверить статус контейнеров

```bash
docker compose ps
```

Ожидаемый результат — все контейнеры в статусе `Up` или `running`, у сервисов с healthcheck — `(healthy)`:

```
NAME                            STATUS
finance-auth-db                 Up (healthy)
finance-portfolio-db            Up (healthy)
finance-planner-db              Up (healthy)
finance-networth-db             Up (healthy)
finance-kafka                   Up (healthy)
finance-kafka-init              Exited (0)        ← так и должно быть, init-контейнер
finance-auth-service            Up (healthy)
finance-api-gateway             Up (healthy)
finance-portfolio-service       Up (healthy)
finance-planner-service         Up (healthy)
finance-networth-service        Up (healthy)
finance-market-data-service     Up (healthy)
finance-frontend                Up
```

> Если какой-то сервис в `unhealthy` или `restarting`, см. [troubleshooting.md](troubleshooting.md).

### Шаг 4. Открыть приложение

| URL | Что |
|-----|-----|
| http://localhost | Vue 3 SPA — главное приложение |
| http://localhost:8080/actuator/health | Health API Gateway |
| http://localhost/api/v1/auth/me | Защищённый эндпоинт (вернёт 401 без JWT) |

### Шаг 5. Остановка

```bash
# Остановить все контейнеры (данные БД и Kafka остаются)
docker compose down

# Полная очистка (удаляются тома: данные БД, сообщения Kafka)
docker compose down -v
```

---

## 3. Полный сценарий проверки через curl

Ниже — полный E2E-сценарий: регистрация → логин → создание сделки → просмотр портфеля → планировщик → активы → Net Worth.

### 3.1. Health check всех сервисов

```bash
for port in 8080 8081 8082 8083 8084 8085; do
  echo "=== Port $port ==="
  curl -s http://localhost:$port/actuator/health
  echo
done
```

Ожидаемый ответ для каждого:
```json
{"status":"UP"}
```

### 3.2. Регистрация пользователя

**Эндпоинт:** `POST /api/v1/auth/register`

```bash
curl -X POST http://localhost/api/v1/auth/register \
  -H "Content-Type: application/json" \
  -d '{
    "email": "demo@finance.app",
    "password": "Demo1234!",
    "firstName": "Demo",
    "lastName": "User"
  }'
```

Ожидаемый ответ (HTTP 201):
```json
{
  "accessToken": "eyJhbGciOi...",
  "refreshToken": "eyJhbGciOi...",
  "tokenType": "Bearer",
  "expiresIn": 3600,
  "user": {
    "id": 1,
    "email": "demo@finance.app",
    "firstName": "Demo",
    "lastName": "User"
  }
}
```

### 3.3. Логин и сохранение JWT

**Эндпоинт:** `POST /api/v1/auth/login`

```bash
TOKEN=$(curl -s -X POST http://localhost/api/v1/auth/login \
  -H "Content-Type: application/json" \
  -d '{"email":"demo@finance.app","password":"Demo1234!"}' \
  | grep -o '"accessToken":"[^"]*"' | cut -d'"' -f4)

echo "JWT: $TOKEN"
```

С `jq`:
```bash
TOKEN=$(curl -s -X POST http://localhost/api/v1/auth/login \
  -H "Content-Type: application/json" \
  -d '{"email":"demo@finance.app","password":"Demo1234!"}' | jq -r .accessToken)
```

### 3.4. Получить текущего пользователя

**Эндпоинт:** `GET /api/v1/auth/me`

```bash
curl -s http://localhost/api/v1/auth/me \
  -H "Authorization: Bearer $TOKEN"
```

Ожидаемый ответ:
```json
{"id":1,"email":"demo@finance.app","firstName":"Demo","lastName":"User"}
```

### 3.5. Создать сделку

**Эндпоинт:** `POST /api/v1/portfolio/trades`

```bash
curl -X POST http://localhost/api/v1/portfolio/trades \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer $TOKEN" \
  -d '{
    "ticker": "SBER",
    "instrumentType": "STOCK",
    "tradeType": "BUY",
    "quantity": 100,
    "price": 250.50,
    "commission": 50,
    "currency": "RUB",
    "tradeDate": "2026-04-01"
  }'
```

Ожидаемый ответ (HTTP 201):
```json
{
  "id": 1,
  "ticker": "SBER",
  "instrumentType": "STOCK",
  "tradeType": "BUY",
  "quantity": 100,
  "price": 250.50,
  "commission": 50,
  "currency": "RUB",
  "tradeDate": "2026-04-01"
}
```

Создадим ещё одну сделку для разнообразия:
```bash
curl -X POST http://localhost/api/v1/portfolio/trades \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer $TOKEN" \
  -d '{"ticker":"GAZP","instrumentType":"STOCK","tradeType":"BUY","quantity":50,"price":180.00,"commission":30,"currency":"RUB","tradeDate":"2026-04-02"}'
```

### 3.6. Посмотреть позиции портфеля

**Эндпоинт:** `GET /api/v1/portfolio/positions`

```bash
curl -s http://localhost/api/v1/portfolio/positions \
  -H "Authorization: Bearer $TOKEN"
```

### 3.7. Сводка портфеля

**Эндпоинт:** `GET /api/v1/portfolio/summary`

```bash
curl -s http://localhost/api/v1/portfolio/summary \
  -H "Authorization: Bearer $TOKEN"
```

### 3.8. Распределение по типам активов

**Эндпоинт:** `GET /api/v1/portfolio/allocation`

```bash
curl -s http://localhost/api/v1/portfolio/allocation \
  -H "Authorization: Bearer $TOKEN"
```

### 3.9. P&L по позициям

**Эндпоинт:** `GET /api/v1/portfolio/pnl`

```bash
curl -s http://localhost/api/v1/portfolio/pnl \
  -H "Authorization: Bearer $TOKEN"
```

> На этом этапе цены ещё могут быть не подгружены из Kafka (Market Data Service шлёт котировки по расписанию). Ручная отправка котировки описана в [service-testing-guide.md](service-testing-guide.md#kafka).

### 3.10. Сохранить параметры планировщика

**Эндпоинт:** `PUT /api/v1/planner/params`

```bash
curl -X PUT http://localhost/api/v1/planner/params \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer $TOKEN" \
  -d '{
    "initialCapital": 1000000,
    "monthlySavings": 50000,
    "expectedReturn": 10,
    "horizonYears": 10
  }'
```

### 3.11. Получить прогноз (stateless расчёт)

**Эндпоинт:** `POST /api/v1/planner/calculate`

```bash
curl -X POST http://localhost/api/v1/planner/calculate \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer $TOKEN" \
  -d '{
    "initialCapital": 1000000,
    "monthlySavings": 50000,
    "expectedReturn": 10,
    "horizonYears": 10
  }'
```

Ответ содержит `dataPoints` — массив `{year, value}` для построения графика.

### 3.12. Прогноз из сохранённых параметров

**Эндпоинт:** `GET /api/v1/planner/projection`

```bash
curl -s http://localhost/api/v1/planner/projection \
  -H "Authorization: Bearer $TOKEN"
```

### 3.13. Добавить актив (Net Worth)

**Эндпоинт:** `POST /api/v1/networth/assets`

```bash
curl -X POST http://localhost/api/v1/networth/assets \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer $TOKEN" \
  -d '{
    "name": "Вклад в Сбербанке",
    "category": "DEPOSIT",
    "value": 500000,
    "currency": "RUB"
  }'
```

И обязательство:
```bash
curl -X POST http://localhost/api/v1/networth/liabilities \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer $TOKEN" \
  -d '{
    "name": "Ипотека",
    "category": "MORTGAGE",
    "value": 3000000,
    "currency": "RUB"
  }'
```

### 3.14. Сводка Net Worth

**Эндпоинт:** `GET /api/v1/networth/summary`

```bash
curl -s http://localhost/api/v1/networth/summary \
  -H "Authorization: Bearer $TOKEN"
```

Ответ покажет: `totalAssets`, `totalLiabilities`, `portfolioValue` (получено REST-вызовом к portfolio-service), `netWorth = totalAssets + portfolioValue − totalLiabilities`.

### 3.15. Создать снэпшот и посмотреть историю

```bash
curl -X POST http://localhost/api/v1/networth/snapshots \
  -H "Authorization: Bearer $TOKEN"

curl -s http://localhost/api/v1/networth/history \
  -H "Authorization: Bearer $TOKEN"
```

---

## 4. Запуск через UI (фронтенд)

После запуска `docker compose up -d`:

1. Откройте http://localhost
2. Нажмите **«Зарегистрироваться»**, заполните форму
3. После успешной регистрации произойдёт автоматический логин
4. На Dashboard видны три виджета: Net Worth, Портфель, Прогноз
5. Перейдите в раздел **«Портфель»** → нажмите «Добавить сделку» или «Импорт CSV»
6. Перейдите в **«Планировщик»** → подвигайте ползунки (график пересчитается через 300 мс)
7. Перейдите в **«Net Worth»** → добавьте активы и обязательства

---

## 5. Полная переустановка

Если что-то пошло не так и хочется начать с чистого листа:

```bash
docker compose down -v                    # удалить контейнеры + тома
docker compose build --no-cache           # пересобрать образы без кэша
docker compose up -d                      # поднять заново
```

> Подробнее о типичных проблемах — в [troubleshooting.md](troubleshooting.md).
