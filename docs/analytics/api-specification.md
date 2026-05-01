# Полная спецификация API Finance App

Подробное описание всех HTTP-эндпоинтов системы. Источник истины — Java-код (DTO, контроллеры, валидации).

**Базовый URL (внешний, через Nginx):** `http://localhost`
**Прямой доступ к gateway:** `http://localhost:8080`
**Прямой доступ к сервисам:** см. таблицу портов в [README.md](../../README.md).

---

## Общие соглашения

### Заголовки

| Заголовок | Когда обязателен | Описание |
|-----------|------------------|----------|
| `Content-Type: application/json` | На всех POST/PUT с JSON-телом | Кроме `multipart/form-data` для CSV-импорта |
| `Authorization: Bearer <accessToken>` | На всех защищённых эндпоинтах | JWT, выданный Auth Service |
| `X-User-Id` | Только при прямом обращении к downstream-сервису, минуя gateway | Long. При запросе через gateway добавляется автоматически после JWT-валидации |

### Стандартный формат ошибки

Все сервисы возвращают JSON одной структуры (поле `validationErrors` присутствует только при ошибках валидации):

```json
{
  "status": 400,
  "error": "Validation Error",
  "message": "Ошибка валидации входных данных",
  "timestamp": "2026-04-18T12:34:56.789",
  "validationErrors": {
    "email": "Некорректный формат email",
    "password": "Пароль должен быть от 6 до 100 символов"
  }
}
```

`@JsonInclude(NON_NULL)` — поля со значением `null` опускаются.

### Стандартные HTTP-коды

| Код | Когда возникает |
|-----|-----------------|
| 200 OK | Успешный GET/PUT/DELETE с телом |
| 201 Created | Успешный POST с созданием ресурса |
| 204 No Content | Успешный DELETE без тела |
| 400 Bad Request | Ошибка валидации, бизнес-конфликт |
| 401 Unauthorized | Нет JWT, невалидный JWT, неверные креды |
| 403 Forbidden | Аутентифицирован, но нет прав |
| 404 Not Found | Ресурс не найден или не принадлежит пользователю |
| 409 Conflict | Email уже занят |
| 500 Internal Server Error | Непредвиденная ошибка |

---

# 1. Auth Service

**Базовый путь:** `/api/v1/auth`
**Прямой порт:** `8081`

## 1.1. POST /api/v1/auth/register

**Сервис:** auth-service
**Описание:** Регистрация нового пользователя. Возвращает access + refresh токены — после успешной регистрации пользователь сразу залогинен.
**Аутентификация:** Публичный (без JWT)

**Тело запроса (JSON):**

| Поле | Тип | Обязательный | Валидация | Описание |
|------|-----|--------------|-----------|----------|
| `email` | string | Да | `@NotBlank`, `@Email` | Email пользователя |
| `password` | string | Да | `@NotBlank`, `@Size(min=6, max=100)` | Пароль |
| `firstName` | string | Нет | — | Имя |
| `lastName` | string | Нет | — | Фамилия |

**Пример запроса:**
```json
{
  "email": "ivan.petrov@example.com",
  "password": "Pass1234!",
  "firstName": "Иван",
  "lastName": "Петров"
}
```

**Успешный ответ (201 Created):**

| Поле | Тип | Описание |
|------|-----|----------|
| `accessToken` | string | JWT (HS256). Передавать в `Authorization: Bearer <token>` |
| `refreshToken` | string | UUID. Использовать на `/refresh` |
| `expiresIn` | long | Время жизни access-токена в секундах (3600) |

**Пример ответа:**
```json
{
  "accessToken": "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxIiwiZW1haWwiOiJpdmFuLnBldHJvdkBleGFtcGxlLmNvbSIsImlhdCI6MTcxMzQ1NjAwMCwiZXhwIjoxNzEzNDU5NjAwfQ.signature",
  "refreshToken": "550e8400-e29b-41d4-a716-446655440000",
  "expiresIn": 3600
}
```

**Ошибки:**

| Код | Условие | Тело ответа |
|-----|---------|-------------|
| 400 | Невалидные данные (пустой email, короткий пароль) | `{ "status": 400, "error": "Validation Error", "message": "Ошибка валидации входных данных", "validationErrors": { ... } }` |
| 409 | Email уже зарегистрирован | `{ "status": 409, "error": "Conflict", "message": "Пользователь с email ivan.petrov@example.com уже существует" }` |

---

## 1.2. POST /api/v1/auth/login

**Сервис:** auth-service
**Описание:** Аутентификация пользователя. При успехе все ранее выданные refresh-токены пользователя инвалидируются (token rotation).
**Аутентификация:** Публичный

**Тело запроса:**

| Поле | Тип | Обязательный | Валидация |
|------|-----|--------------|-----------|
| `email` | string | Да | `@NotBlank`, `@Email` |
| `password` | string | Да | `@NotBlank` |

**Пример запроса:**
```json
{ "email": "ivan.petrov@example.com", "password": "Pass1234!" }
```

**Успешный ответ (200 OK):** Структура совпадает с `/register`.

**Ошибки:**

| Код | Условие | Тело ответа |
|-----|---------|-------------|
| 400 | Невалидные данные | `validationErrors` |
| 401 | Email не найден или неверный пароль | `{ "status": 401, "error": "Unauthorized", "message": "Неверный email или пароль" }` |

> **Важно:** Сообщение «Неверный email или пароль» одинаково для обоих случаев — защита от enumeration-атак.

---

## 1.3. POST /api/v1/auth/refresh

**Сервис:** auth-service
**Описание:** Обновление access-токена по refresh-токену. Старый refresh инвалидируется, выдаётся новый.
**Аутентификация:** Публичный

**Тело запроса:**

| Поле | Тип | Обязательный | Валидация |
|------|-----|--------------|-----------|
| `refreshToken` | string | Да | `@NotBlank` |

**Успешный ответ (200 OK):** Структура совпадает с `/login`.

**Ошибки:**

| Код | Условие | Тело ответа |
|-----|---------|-------------|
| 400 | Пустой refreshToken | `validationErrors` |
| 401 | Refresh не найден / отозван | `{ "status": 401, "error": "Unauthorized", "message": "Refresh token невалиден или отозван" }` |
| 401 | Refresh просрочен | `{ "status": 401, "error": "Unauthorized", "message": "Refresh token просрочен" }` |
| 404 | Пользователь удалён | `{ "status": 404, "error": "Not Found", "message": "Пользователь с id N не найден" }` |

---

## 1.4. GET /api/v1/auth/me

**Сервис:** auth-service
**Описание:** Получить данные текущего пользователя.
**Аутентификация:** Требуется JWT

**Заголовки запроса:**

| Заголовок | Обязательный | Описание |
|-----------|--------------|----------|
| `Authorization` | Да | `Bearer <accessToken>` |

**Успешный ответ (200 OK):**

| Поле | Тип | Описание |
|------|-----|----------|
| `id` | long | ID пользователя |
| `email` | string | Email |
| `firstName` | string\|null | Имя |
| `lastName` | string\|null | Фамилия |
| `createdAt` | string (ISO-8601) | Дата регистрации |

**Пример ответа:**
```json
{
  "id": 1,
  "email": "ivan.petrov@example.com",
  "firstName": "Иван",
  "lastName": "Петров",
  "createdAt": "2026-04-18T12:00:00.000"
}
```

**Ошибки:**

| Код | Условие |
|-----|---------|
| 401 | Нет/невалидный/просроченный JWT |

---

# 2. Portfolio Service

**Базовый путь:** `/api/v1/portfolio`
**Прямой порт:** `8082`
**Все эндпоинты требуют JWT.** При вызове через gateway `X-User-Id` добавляется автоматически.

## 2.1. POST /api/v1/portfolio/trades

**Сервис:** portfolio-service
**Описание:** Создать сделку. После сохранения автоматически пересчитывается позиция по тикеру.
**Аутентификация:** Требуется JWT

**Тело запроса:**

| Поле | Тип | Обязательный | Валидация | Описание |
|------|-----|--------------|-----------|----------|
| `ticker` | string | Да | `@NotBlank`, `@Size(max=20)` | Тикер инструмента |
| `instrumentType` | enum | Да | `@NotNull` | `STOCK`, `BOND`, `ETF` |
| `tradeType` | enum | Да | `@NotNull` | `BUY` или `SELL` |
| `quantity` | int | Да | `@NotNull`, `@Positive` | Количество |
| `price` | decimal(18,6) | Да | `@NotNull`, `@Positive` | Цена за единицу |
| `commission` | decimal(18,6) | Нет | `@PositiveOrZero` | Комиссия. Default 0 |
| `currency` | string | Нет | `@Size(max=3)` | Default `RUB` |
| `tradeDate` | string (yyyy-MM-dd) | Да | `@NotNull` | Дата сделки |
| `notes` | string | Нет | `@Size(max=500)` | Заметка |

**Пример запроса:**
```json
{
  "ticker": "SBER",
  "instrumentType": "STOCK",
  "tradeType": "BUY",
  "quantity": 100,
  "price": 250.50,
  "commission": 50,
  "currency": "RUB",
  "tradeDate": "2026-04-01",
  "notes": "Покупка после дивидендной отсечки"
}
```

**Успешный ответ (201 Created):**

| Поле | Тип | Описание |
|------|-----|----------|
| `id` | long | ID сделки |
| `ticker` | string | |
| `instrumentType` | enum | |
| `tradeType` | enum | |
| `quantity` | int | |
| `price` | decimal | |
| `commission` | decimal | |
| `currency` | string | |
| `tradeDate` | date | |
| `source` | enum | `MANUAL` или `CSV_IMPORT` |
| `notes` | string\|null | |
| `createdAt` | datetime | |
| `updatedAt` | datetime | |

**Ошибки:**

| Код | Условие | Тело ответа |
|-----|---------|-------------|
| 400 | Невалидные данные | `validationErrors` |
| 400 | SELL без покрытия (не хватает бумаг) | `{ "status": 400, "error": "Bad Request", "message": "Недостаточно бумаг SBER: доступно 50, запрошено 100" }` |
| 401 | Нет JWT | |

---

## 2.2. GET /api/v1/portfolio/trades

**Сервис:** portfolio-service
**Описание:** Постраничный список сделок пользователя.
**Аутентификация:** Требуется JWT

**Параметры запроса (Spring Pageable):**

| Параметр | Тип | Default | Описание |
|----------|-----|---------|----------|
| `page` | int | 0 | Номер страницы (от 0) |
| `size` | int | 20 | Размер страницы |
| `sort` | string | `tradeDate,desc` | Сортировка, например `tradeDate,desc` или `price,asc` |

**Успешный ответ (200 OK) — Page<TradeResponse>:**

```json
{
  "content": [ /* массив TradeResponse */ ],
  "pageable": { "pageNumber": 0, "pageSize": 20, "sort": { "sorted": true } },
  "totalElements": 42,
  "totalPages": 3,
  "first": true,
  "last": false,
  "number": 0,
  "size": 20,
  "numberOfElements": 20,
  "empty": false
}
```

---

## 2.3. GET /api/v1/portfolio/trades/{tradeId}

**Сервис:** portfolio-service
**Описание:** Получить сделку по ID. Возвращает только сделки текущего пользователя.

**Параметры пути:**

| Параметр | Тип | Описание |
|----------|-----|----------|
| `tradeId` | long | ID сделки |

**Успешный ответ (200 OK):** `TradeResponse` (см. 2.1).

**Ошибки:**

| Код | Условие |
|-----|---------|
| 404 | Сделка не найдена или не принадлежит пользователю |

---

## 2.4. PUT /api/v1/portfolio/trades/{tradeId}

**Сервис:** portfolio-service
**Описание:** Обновить сделку. Если меняется тикер — пересчитываются позиции по обоим (старому и новому).

**Тело запроса:** `TradeRequest` (см. 2.1).

**Успешный ответ (200 OK):** `TradeResponse`.

**Ошибки:**

| Код | Условие |
|-----|---------|
| 400 | Невалидные данные / SELL без покрытия |
| 404 | Сделка не найдена |

---

## 2.5. DELETE /api/v1/portfolio/trades/{tradeId}

**Сервис:** portfolio-service
**Описание:** Удалить сделку. Позиция пересчитывается; если `total_quantity` опускается до 0 — позиция удаляется.

**Успешный ответ:** `204 No Content` (без тела).

**Ошибки:**

| Код | Условие |
|-----|---------|
| 404 | Сделка не найдена |

---

## 2.6. POST /api/v1/portfolio/trades/import

**Сервис:** portfolio-service
**Описание:** Массовый импорт сделок из CSV-файла. Поддерживается `,` и `;` как разделитель, кодировка UTF-8 (с BOM).
**Content-Type:** `multipart/form-data`
**Лимит размера файла:** 10 МБ

**Параметры формы:**

| Параметр | Тип | Описание |
|----------|-----|----------|
| `file` | file (.csv) | CSV-файл со сделками |

**Формат CSV:**

| Колонка | Обязательная | Тип | Описание |
|---------|--------------|-----|----------|
| `date` | Да | yyyy-MM-dd | Дата сделки |
| `ticker` | Да | string | Тикер |
| `type` | Да | `BUY`/`SELL` | Тип сделки |
| `quantity` | Да | int (>0) | Количество |
| `price` | Да | decimal (>0) | Цена |
| `commission` | Нет | decimal (≥0) | Комиссия. Default 0 |
| `instrument_type` | Нет | `STOCK`/`BOND`/`ETF` | Тип. Default `STOCK` |

**Пример CSV:**
```csv
date,ticker,type,quantity,price,commission,instrument_type
2026-04-01,SBER,BUY,100,250.50,50,STOCK
2026-04-02,GAZP,BUY,50,180.00,30,STOCK
```

**Дедупликация:** Строка считается дубликатом, если в БД уже есть Trade с тем же `(userId, ticker, tradeDate, quantity, price)`.

**Успешный ответ (200 OK):**

| Поле | Тип | Описание |
|------|-----|----------|
| `imported` | int | Количество успешно импортированных строк |
| `skipped` | int | Пропущено (ошибки + дубликаты) |
| `duplicates` | int | Из них дубликаты |
| `errors` | array of string \| null | Сообщения об ошибках по строкам |

**Пример ответа:**
```json
{
  "imported": 8,
  "skipped": 2,
  "duplicates": 1,
  "errors": ["Строка 5: некорректная дата '01.13.2026'"]
}
```

**Ошибки:**

| Код | Условие | Тело ответа |
|-----|---------|-------------|
| 400 | Файл пустой / не .csv / отсутствуют обязательные колонки | `{ "status": 400, "error": "CSV Import Error", "message": "..." }` |
| 413 | Файл больше 10 МБ | Стандартный Spring 413 |

---

## 2.7. GET /api/v1/portfolio/positions

**Сервис:** portfolio-service
**Описание:** Текущие позиции пользователя. Показатели цены/value/PnL могут быть `null`, пока котировки не пришли из Kafka.

**Успешный ответ (200 OK):** `List<PortfolioPositionResponse>`

| Поле | Тип | Описание |
|------|-----|----------|
| `ticker` | string | |
| `instrumentName` | string\|null | Из справочника `instruments` |
| `instrumentType` | enum | |
| `totalQuantity` | int | |
| `averagePrice` | decimal(18,6) | VWAP |
| `totalInvested` | decimal(18,2) | |
| `currentPrice` | decimal\|null | Из Kafka |
| `currentValue` | decimal\|null | `currentPrice × totalQuantity` |
| `unrealizedPnl` | decimal\|null | `currentValue − totalInvested` |
| `unrealizedPnlPercent` | decimal\|null | `unrealizedPnl / totalInvested × 100` |
| `priceUpdatedAt` | datetime\|null | |
| `recalculatedAt` | datetime | |

---

## 2.8. GET /api/v1/portfolio/summary

**Сервис:** portfolio-service
**Описание:** Сводка по портфелю: суммы стоимости, вложений, PnL.

**Успешный ответ (200 OK):**

| Поле | Тип | Описание |
|------|-----|----------|
| `totalValue` | decimal\|null | Сумма `currentValue` всех позиций. `null` если хоть одна позиция без цены |
| `totalInvested` | decimal | Сумма `totalInvested` |
| `unrealizedPnl` | decimal\|null | `totalValue − totalInvested` |
| `unrealizedPnlPercent` | decimal\|null | |
| `numberOfPositions` | int | |

**Пример:**
```json
{
  "totalValue": 30050.00,
  "totalInvested": 25050.00,
  "unrealizedPnl": 5000.00,
  "unrealizedPnlPercent": 19.9601,
  "numberOfPositions": 2
}
```

---

## 2.9. GET /api/v1/portfolio/allocation

**Сервис:** portfolio-service
**Описание:** Распределение портфеля по типам инструментов (для pie-chart).

**Успешный ответ (200 OK):**

| Поле | Тип | Описание |
|------|-----|----------|
| `items` | array | Список аллокаций |
| `items[].instrumentType` | enum | |
| `items[].value` | decimal | Сумма `currentValue` (или `totalInvested` fallback) |
| `items[].percent` | decimal | `value / totalValue × 100` |
| `items[].positionCount` | int | Количество позиций этого типа |
| `totalValue` | decimal | |

---

## 2.10. GET /api/v1/portfolio/pnl

**Сервис:** portfolio-service
**Описание:** PnL по позициям (для bar-chart).

**Успешный ответ (200 OK):**

| Поле | Тип | Описание |
|------|-----|----------|
| `items` | array | Список PnL по позициям |
| `items[].ticker` | string | |
| `items[].instrumentName` | string\|null | |
| `items[].unrealizedPnl` | decimal\|null | |
| `items[].unrealizedPnlPercent` | decimal\|null | |
| `items[].currentValue` | decimal\|null | |
| `items[].totalInvested` | decimal | |
| `totalPnl` | decimal | Сумма всех `unrealizedPnl` |

---

# 3. Planner Service

**Базовый путь:** `/api/v1/planner`
**Прямой порт:** `8083`

## 3.1. GET /api/v1/planner/params

**Сервис:** planner-service
**Описание:** Получить сохранённые параметры планировщика для текущего пользователя. Эндпоинт всегда возвращает 200 — для пользователя без сохранённых параметров возвращается DTO с нулевыми значениями (см. ниже).

**Успешный ответ (200 OK):**

| Поле | Тип | Описание |
|------|-----|----------|
| `id` | long\|null | `null`, если параметры не сохранялись |
| `initialCapital` | decimal(18,2) | Начальный капитал; `0`, если не сохранено |
| `monthlySavings` | decimal(18,2) | Ежемесячные пополнения; `0`, если не сохранено |
| `expectedReturn` | decimal(8,4) | Годовая доходность, %; `0`, если не сохранено |
| `horizonYears` | int | Горизонт, лет; `0`, если не сохранено |
| `createdAt` | datetime\|null | `null`, если не сохранялось |
| `updatedAt` | datetime\|null | `null`, если не сохранялось |

**Контракт «не сохранено»:** клиент отличает «нового» пользователя по `id == null`. Раньше отсутствие параметров возвращало 404; поведение изменено для упрощения UX дашборда (см. `docs/learning-journal/015_fix_planner_params_empty_state.md`).

**Ошибки:** для этого эндпоинта 404 не выбрасывается. Стандартный 401 от api-gateway при отсутствии/невалидности JWT.

---

## 3.2. PUT /api/v1/planner/params

**Сервис:** planner-service
**Описание:** Сохранить или обновить параметры (upsert).

**Тело запроса:**

| Поле | Тип | Обязательный | Валидация | Описание |
|------|-----|--------------|-----------|----------|
| `initialCapital` | decimal | Да | `@NotNull`, `@DecimalMin("0")` | |
| `monthlySavings` | decimal | Да | `@NotNull`, `@DecimalMin("0")` | |
| `expectedReturn` | decimal | Да | `@NotNull`, `@DecimalMin("-100")`, `@DecimalMax("1000")` | % годовых |
| `horizonYears` | int | Да | `@NotNull`, `@Min(1)`, `@Max(100)` | |

**Пример запроса:**
```json
{
  "initialCapital": 1000000,
  "monthlySavings": 50000,
  "expectedReturn": 10,
  "horizonYears": 15
}
```

**Успешный ответ (200 OK):** `PlannerParamsResponse` (см. 3.1).

**Ошибки:**

| Код | Условие |
|-----|---------|
| 400 | Невалидные данные |

---

## 3.3. POST /api/v1/planner/calculate

**Сервис:** planner-service
**Описание:** Stateless-расчёт прогноза по переданным параметрам. Не сохраняет в БД. Используется фронтендом для интерактивного пересчёта при движении ползунков.

**Тело запроса:**

| Поле | Тип | Обязательный | Валидация |
|------|-----|--------------|-----------|
| `initialCapital` | decimal | Да | `@NotNull`, `@DecimalMin("0")` |
| `monthlySavings` | decimal | Да | `@NotNull`, `@DecimalMin("0")` |
| `expectedReturn` | decimal | Да | `@NotNull`, `@DecimalMin("-100")`, `@DecimalMax("1000")` |
| `horizonYears` | int | Да | `@NotNull`, `@Min(0)`, `@Max(100)` |

> Отличие от `/params`: тут `horizonYears` может быть 0 — для отображения «начальной точки» графика.

**Успешный ответ (200 OK):**

| Поле | Тип | Описание |
|------|-----|----------|
| `totalContributions` | decimal | `monthlySavings × 12 × horizonYears` |
| `totalReturn` | decimal | `finalCapital − initialCapital − totalContributions` |
| `finalCapital` | decimal | Капитал на конец горизонта |
| `yearlyData` | array | Помесячно агрегированные годы |
| `yearlyData[].year` | int | 1, 2, ..., horizonYears |
| `yearlyData[].capitalStart` | decimal | Капитал на начало года |
| `yearlyData[].contributions` | decimal | Сумма пополнений за год (= monthlySavings × 12) |
| `yearlyData[].investmentReturn` | decimal | Прирост от инвестиций за год |
| `yearlyData[].capitalEnd` | decimal | Капитал на конец года |

Формула расчёта — см. [business-rules.md](business-rules.md#planner).

---

## 3.4. GET /api/v1/planner/projection

**Сервис:** planner-service
**Описание:** Прогноз по сохранённым параметрам пользователя.

**Успешный ответ (200 OK):** `ProjectionResponse` (см. 3.3) — если у пользователя есть сохранённые параметры.

**Пустое состояние (204 No Content):** если у пользователя ещё нет сохранённых параметров (`id == null` после загрузки через `GET /params`), эндпоинт возвращает **204 No Content** с пустым телом. Так фронтенд однозначно отличает «прогноз отсутствует» от «прогноз есть, но он нулевой». Подробности и причина — `docs/learning-journal/016_planner_projection_204_and_dead_code_cleanup.md`.

**Ошибки:** 401 от api-gateway при отсутствии/невалидности JWT. 404 для «параметры не сохранены» больше не возвращается.

---

# 4. Net Worth Service

**Базовый путь:** `/api/v1/networth`
**Прямой порт:** `8084`

## 4.1. GET /api/v1/networth/assets

**Сервис:** networth-service
**Описание:** Список активов пользователя.

**Успешный ответ (200 OK):** `List<AssetResponse>`

| Поле | Тип | Описание |
|------|-----|----------|
| `id` | long | |
| `name` | string | |
| `category` | enum | См. ниже |
| `value` | decimal(18,2) | |
| `currency` | string(3) | Default `RUB` |
| `notes` | string\|null | |
| `createdAt` | datetime | |
| `updatedAt` | datetime | |

**Категории активов (`AssetCategory`):**
- `DEPOSIT` — депозит/вклад
- `REAL_ESTATE` — недвижимость
- `VEHICLE` — транспорт
- `CASH` — наличные/счёт
- `OTHER` — другое

---

## 4.2. POST /api/v1/networth/assets

**Сервис:** networth-service
**Описание:** Создать актив.

**Тело запроса:**

| Поле | Тип | Обязательный | Валидация |
|------|-----|--------------|-----------|
| `name` | string | Да | `@NotBlank`, `@Size(max=255)` |
| `category` | enum | Да | `@NotNull` |
| `value` | decimal | Да | `@NotNull`, `@DecimalMin("0")` |
| `currency` | string | Нет | `@Size(max=3)` |
| `notes` | string | Нет | `@Size(max=500)` |

**Пример:**
```json
{ "name": "Накопительный счёт", "category": "DEPOSIT", "value": 750000, "currency": "RUB" }
```

**Успешный ответ (201 Created):** `AssetResponse`.

**Ошибки:** 400 на невалидные данные.

---

## 4.3. PUT /api/v1/networth/assets/{assetId}

**Сервис:** networth-service
**Описание:** Обновить актив.

**Тело запроса:** `AssetRequest` (см. 4.2).

**Успешный ответ (200 OK):** `AssetResponse`.

**Ошибки:**

| Код | Условие | Тело |
|-----|---------|------|
| 404 | Актив не найден или не принадлежит пользователю | `{ "status": 404, "error": "Not Found", "message": "Актив с id N не найден" }` |

---

## 4.4. DELETE /api/v1/networth/assets/{assetId}

**Сервис:** networth-service
**Описание:** Удалить актив.

**Успешный ответ:** `204 No Content`.

**Ошибки:** 404.

---

## 4.5. GET /api/v1/networth/liabilities

Аналог 4.1 для обязательств. Категории `LiabilityCategory`:
- `MORTGAGE` — ипотека
- `LOAN` — кредит/заём
- `DEBT` — долг
- `OTHER` — другое

## 4.6. POST /api/v1/networth/liabilities

Аналог 4.2 (см. валидации). Возврат `LiabilityResponse`, статус `201 Created`.

## 4.7. PUT /api/v1/networth/liabilities/{liabilityId}

Аналог 4.3. 404 на «Обязательство с id N не найдено».

## 4.8. DELETE /api/v1/networth/liabilities/{liabilityId}

Аналог 4.4.

---

## 4.9. GET /api/v1/networth/summary

**Сервис:** networth-service
**Описание:** Расчёт чистой стоимости. Делает REST-вызов к portfolio-service для получения `portfolioValue`. При сбое возвращает `portfolioValue = 0`.

**Успешный ответ (200 OK):**

| Поле | Тип | Описание |
|------|-----|----------|
| `totalAssets` | decimal | Сумма ручных активов |
| `portfolioValue` | decimal | Стоимость портфеля (0 при недоступности portfolio-service) |
| `totalAssetsWithPortfolio` | decimal | `totalAssets + portfolioValue` |
| `totalLiabilities` | decimal | Сумма обязательств |
| `netWorth` | decimal | `totalAssetsWithPortfolio − totalLiabilities` |
| `numberOfAssets` | int | |
| `numberOfLiabilities` | int | |

**Пример:**
```json
{
  "totalAssets": 750000,
  "portfolioValue": 30050.00,
  "totalAssetsWithPortfolio": 780050.00,
  "totalLiabilities": 80000,
  "netWorth": 700050.00,
  "numberOfAssets": 1,
  "numberOfLiabilities": 1
}
```

---

## 4.10. POST /api/v1/networth/snapshots

**Сервис:** networth-service
**Описание:** Создать снэпшот текущего Net Worth (фиксирует значения на сегодня).

**Тело запроса:** Нет.

**Успешный ответ (201 Created):**

| Поле | Тип | Описание |
|------|-----|----------|
| `id` | long | |
| `snapshotDate` | date | `LocalDate.now()` |
| `totalAssets` | decimal | Включая portfolioValue |
| `totalLiabilities` | decimal | |
| `netWorth` | decimal | |
| `portfolioValue` | decimal\|null | |
| `createdAt` | datetime | |

> На одну дату может быть несколько снэпшотов (нет уникального constraint на `(user_id, snapshot_date)`).

---

## 4.11. GET /api/v1/networth/history

**Сервис:** networth-service
**Описание:** История снэпшотов, отсортированная по `snapshotDate ASC` (старые первыми).

**Успешный ответ (200 OK):** `List<NetWorthSnapshotResponse>` (см. 4.10).

---

# 5. API Gateway

**Прямой порт:** `8080`

## Маршрутизация

API Gateway использует Spring Cloud Gateway. Маршруты:

| Path-предикат | Целевой сервис | URL (профиль docker) |
|----|----|----|
| `/api/v1/auth/**` | auth-service | `http://auth-service:8081` |
| `/api/v1/portfolio/**` | portfolio-service | `http://portfolio-service:8082` |
| `/api/v1/planner/**` | planner-service | `http://planner-service:8083` |
| `/api/v1/networth/**` | networth-service | `http://networth-service:8084` |

## Поведение JWT-фильтра (`JwtAuthGlobalFilter`, order = -1)

**Публичные пути (без JWT):**
- `/actuator/**` (любые actuator-эндпоинты gateway)
- `/api/v1/auth/register`
- `/api/v1/auth/login`
- `/api/v1/auth/refresh`

**Все остальные пути требуют валидный JWT.**

**Алгоритм:**
1. Извлекается заголовок `Authorization`. Если нет/не начинается с `Bearer ` — 401.
2. Токен парсится и верифицируется HMAC-SHA подписью с секретом `jwt.secret`.
3. При невалидной подписи или истёкшем сроке — 401.
4. Из claim `sub` извлекается `userId` (Long).
5. К запросу добавляется заголовок `X-User-Id: <userId>`, и запрос проксируется в downstream.

**Ответ при ошибке (401):**
```json
{ "status": 401, "error": "Unauthorized", "message": "Требуется аутентификация" }
```
Content-Type: `application/json`.

## CORS

Разрешён только для origin `http://localhost:5173` (Vite dev). Методы `GET, POST, PUT, DELETE, OPTIONS`. Все заголовки. `allow-credentials: true`. `max-age: 3600`.

## Прочие эндпоинты gateway

- `GET /actuator/health` — стандартный Spring Boot Actuator
- `GET /actuator/gateway/routes` — список зарегистрированных маршрутов (включён через `management.endpoint.gateway.enabled=true`)

---

## Сводная таблица всех эндпоинтов

| # | Метод | Путь | Сервис | JWT | Статус-коды |
|---|-------|------|--------|-----|-------------|
| 1 | POST | `/api/v1/auth/register` | auth | ❌ | 201, 400, 409 |
| 2 | POST | `/api/v1/auth/login` | auth | ❌ | 200, 400, 401 |
| 3 | POST | `/api/v1/auth/refresh` | auth | ❌ | 200, 400, 401, 404 |
| 4 | GET | `/api/v1/auth/me` | auth | ✅ | 200, 401 |
| 5 | POST | `/api/v1/portfolio/trades` | portfolio | ✅ | 201, 400, 401 |
| 6 | GET | `/api/v1/portfolio/trades` | portfolio | ✅ | 200, 401 |
| 7 | GET | `/api/v1/portfolio/trades/{id}` | portfolio | ✅ | 200, 401, 404 |
| 8 | PUT | `/api/v1/portfolio/trades/{id}` | portfolio | ✅ | 200, 400, 401, 404 |
| 9 | DELETE | `/api/v1/portfolio/trades/{id}` | portfolio | ✅ | 204, 401, 404 |
| 10 | POST | `/api/v1/portfolio/trades/import` | portfolio | ✅ | 200, 400, 401, 413 |
| 11 | GET | `/api/v1/portfolio/positions` | portfolio | ✅ | 200, 401 |
| 12 | GET | `/api/v1/portfolio/summary` | portfolio | ✅ | 200, 401 |
| 13 | GET | `/api/v1/portfolio/allocation` | portfolio | ✅ | 200, 401 |
| 14 | GET | `/api/v1/portfolio/pnl` | portfolio | ✅ | 200, 401 |
| 15 | GET | `/api/v1/planner/params` | planner | ✅ | 200, 401 |
| 16 | PUT | `/api/v1/planner/params` | planner | ✅ | 200, 400, 401 |
| 17 | POST | `/api/v1/planner/calculate` | planner | ✅ | 200, 400, 401 |
| 18 | GET | `/api/v1/planner/projection` | planner | ✅ | 200, 204, 401 |
| 19 | GET | `/api/v1/networth/assets` | networth | ✅ | 200, 401 |
| 20 | POST | `/api/v1/networth/assets` | networth | ✅ | 201, 400, 401 |
| 21 | PUT | `/api/v1/networth/assets/{id}` | networth | ✅ | 200, 400, 401, 404 |
| 22 | DELETE | `/api/v1/networth/assets/{id}` | networth | ✅ | 204, 401, 404 |
| 23 | GET | `/api/v1/networth/liabilities` | networth | ✅ | 200, 401 |
| 24 | POST | `/api/v1/networth/liabilities` | networth | ✅ | 201, 400, 401 |
| 25 | PUT | `/api/v1/networth/liabilities/{id}` | networth | ✅ | 200, 400, 401, 404 |
| 26 | DELETE | `/api/v1/networth/liabilities/{id}` | networth | ✅ | 204, 401, 404 |
| 27 | GET | `/api/v1/networth/summary` | networth | ✅ | 200, 401 |
| 28 | POST | `/api/v1/networth/snapshots` | networth | ✅ | 201, 401 |
| 29 | GET | `/api/v1/networth/history` | networth | ✅ | 200, 401 |

**Итого:** 29 функциональных эндпоинтов + actuator-эндпоинты на каждом сервисе.
