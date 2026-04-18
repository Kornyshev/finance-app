# Каталог ошибок Finance App

Все возможные ошибки HTTP, которые возвращают сервисы. Источник — код Java-исключений и `GlobalExceptionHandler` каждого сервиса.

---

## Стандартный формат `ErrorResponse`

```json
{
  "status": 400,
  "error": "Validation Error",
  "message": "Описание ошибки",
  "timestamp": "2026-04-18T12:34:56.789",
  "validationErrors": {
    "email": "Некорректный формат email"
  }
}
```

| Поле | Тип | Когда заполнено |
|------|-----|-----------------|
| `status` | int | Всегда |
| `error` | string | Всегда; короткая категория («Bad Request», «Not Found», «Conflict», «Internal Server Error», «Validation Error», «CSV Import Error») |
| `message` | string | Всегда; детали на русском |
| `timestamp` | datetime (ISO-8601) | Всегда |
| `validationErrors` | Map<String,String> | Только при HTTP 400 от валидации (Map: имя поля → сообщение) |

`@JsonInclude(NON_NULL)` — поля `null` опускаются.

---

## 1. Ошибки аутентификации (401, 403)

### 401 Unauthorized — Требуется аутентификация (gateway)

| Параметр | Значение |
|----------|----------|
| Сервис | api-gateway |
| Источник | `JwtAuthGlobalFilter.unauthorizedResponse()` |
| Условие | Защищённый путь без заголовка `Authorization`, или с невалидным/просроченным JWT, или подпись не верна |

Тело:
```json
{ "status": 401, "error": "Unauthorized", "message": "Требуется аутентификация" }
```

> Этот ответ возвращает сам gateway — не доходя до downstream-сервиса.

### 401 Unauthorized — Требуется аутентификация (auth-service)

| Параметр | Значение |
|----------|----------|
| Сервис | auth-service |
| Источник | `SecurityConfig` AuthenticationEntryPoint |
| Условие | Прямое обращение к защищённому эндпоинту auth-service (`/api/v1/auth/me`) без JWT |

Тело:
```json
{ "status": 401, "error": "Unauthorized", "message": "Требуется аутентификация" }
```

### 401 Unauthorized — Неверный email или пароль

| Параметр | Значение |
|----------|----------|
| Сервис | auth-service |
| Исключение | `InvalidCredentialsException` |
| Обработчик | `GlobalExceptionHandler.handleInvalidCredentials()` |
| Условие | На `/login` email не найден ИЛИ пароль не совпадает |

Тело:
```json
{
  "status": 401,
  "error": "Unauthorized",
  "message": "Неверный email или пароль",
  "timestamp": "2026-04-18T12:34:56.789"
}
```

> Сообщение унифицировано — защита от перебора email-ов (enumeration attack).

### 401 Unauthorized — Refresh token невалиден или отозван

| Параметр | Значение |
|----------|----------|
| Сервис | auth-service |
| Исключение | `InvalidTokenException` |
| Обработчик | `GlobalExceptionHandler.handleInvalidToken()` |
| Условие | На `/refresh` указан токен, который не существует в БД, или у него `revoked = true` |

Тело:
```json
{ "status": 401, "error": "Unauthorized", "message": "Refresh token невалиден или отозван" }
```

### 401 Unauthorized — Refresh token просрочен

| Параметр | Значение |
|----------|----------|
| Сервис | auth-service |
| Исключение | `InvalidTokenException` (другое сообщение) |
| Условие | На `/refresh` `expiresAt < now()` |

Тело:
```json
{ "status": 401, "error": "Unauthorized", "message": "Refresh token просрочен" }
```

### 403 Forbidden — Доступ запрещён

| Параметр | Значение |
|----------|----------|
| Сервис | auth-service |
| Источник | `SecurityConfig.AccessDeniedHandler` |
| Условие | Аутентифицированный пользователь не имеет прав (в MVP не используется — ролей нет) |

Тело:
```json
{ "status": 403, "error": "Forbidden", "message": "Доступ запрещён" }
```

> Для downstream-сервисов (portfolio, planner, networth) аналогичные 401/403 не настроены — gateway уже отфильтровал неаутентифицированные запросы.

---

## 2. Ошибки валидации (400)

Универсальная категория. Возникает на всех endpoint-ах с `@Valid`-аннотированным телом запроса при нарушении ограничений (`@NotBlank`, `@Email`, `@Size`, `@Min`, `@Max`, `@Positive`, `@DecimalMin`, и т.п.).

| Параметр | Значение |
|----------|----------|
| Сервис | auth-service, portfolio-service, planner-service, networth-service |
| Исключение | `MethodArgumentNotValidException` (Spring) |
| Обработчик | `GlobalExceptionHandler.handleValidation()` (есть в каждом сервисе, все используют `error = "Validation Error"`) |

Тело (единое для всех сервисов):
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

**Карта типичных нарушений валидации:**

| Эндпоинт | Поле | Возможное сообщение |
|----------|------|---------------------|
| POST /api/v1/auth/register | email | «Email обязателен», «Некорректный формат email» |
| POST /api/v1/auth/register | password | «Пароль обязателен», «Пароль должен быть от 6 до 100 символов» |
| POST /api/v1/auth/login | email | «Email обязателен», «Некорректный формат email» |
| POST /api/v1/auth/login | password | «Пароль обязателен» |
| POST /api/v1/auth/refresh | refreshToken | «Refresh token обязателен» |
| POST /PUT trades | ticker | «Тикер обязателен», «Тикер не должен превышать 20 символов» |
| POST /PUT trades | instrumentType | «Тип инструмента обязателен» |
| POST /PUT trades | tradeType | «Тип сделки обязателен» |
| POST /PUT trades | quantity | «Количество обязательно», «Количество должно быть положительным» |
| POST /PUT trades | price | «Цена обязательна», «Цена должна быть положительной» |
| POST /PUT trades | commission | «Комиссия не может быть отрицательной» |
| POST /PUT trades | currency | «Валюта — код из 3 символов» |
| POST /PUT trades | tradeDate | «Дата сделки обязательна» |
| POST /PUT trades | notes | «Заметка не должна превышать 500 символов» |
| PUT planner/params | initialCapital | `@NotNull`, `@DecimalMin("0")` |
| PUT planner/params | monthlySavings | `@NotNull`, `@DecimalMin("0")` |
| PUT planner/params | expectedReturn | `@NotNull`, `@DecimalMin("-100")`, `@DecimalMax("1000")` |
| PUT planner/params | horizonYears | `@NotNull`, `@Min(1)`, `@Max(100)` |
| POST planner/calculate | horizonYears | `@NotNull`, `@Min(0)`, `@Max(100)` |
| POST/PUT assets/liabilities | name | «Имя обязательно», «Имя не более 255 символов» |
| POST/PUT assets/liabilities | category | `@NotNull` |
| POST/PUT assets/liabilities | value | `@NotNull`, `@DecimalMin("0")` |

---

## 3. Ошибки бизнес-логики (400, 409)

### 409 Conflict — Email уже зарегистрирован

| Параметр | Значение |
|----------|----------|
| Сервис | auth-service |
| Исключение | `EmailAlreadyExistsException` |
| Обработчик | `GlobalExceptionHandler.handleEmailExists()` |
| Условие | На `/register` указан email, который уже есть в `users` |

Тело:
```json
{
  "status": 409,
  "error": "Conflict",
  "message": "Пользователь с email ivan.petrov@example.com уже существует",
  "timestamp": "2026-04-18T12:34:56.789"
}
```

### 400 Bad Request — Недостаточно бумаг для SELL

| Параметр | Значение |
|----------|----------|
| Сервис | portfolio-service |
| Исключение | `InsufficientQuantityException` |
| Обработчик | `GlobalExceptionHandler` (mapped to 400) |
| Условие | На POST/PUT `/trades` со SELL запрошено количество больше, чем у пользователя есть на этот тикер. Также возникает при CSV-импорте для конкретной строки (но строка просто пропускается, в HTTP-ответ это не идёт). |

Тело:
```json
{
  "status": 400,
  "error": "Bad Request",
  "message": "Недостаточно бумаг SBER: доступно 50, запрошено 100",
  "timestamp": "2026-04-18T12:34:56.789"
}
```

### 400 Bad Request — Ошибка CSV-импорта

| Параметр | Значение |
|----------|----------|
| Сервис | portfolio-service |
| Исключение | `CsvImportException` |
| Обработчик | `GlobalExceptionHandler` |
| Условие | Файл пустой / не `.csv` / отсутствует обязательная колонка / повреждён формат, делающий парсинг невозможным |

Тело:
```json
{
  "status": 400,
  "error": "CSV Import Error",
  "message": "Файл не является CSV: trades.txt",
  "timestamp": "2026-04-18T12:34:56.789"
}
```

> **Важно:** Ошибки **отдельных строк** в CSV не приводят к 400. Они складываются в `errors[]` поля `ImportResultResponse` и возвращаются с HTTP 200.

---

## 4. Ошибки доступа к ресурсу (404)

### 404 Not Found — Сделка не найдена

| Параметр | Значение |
|----------|----------|
| Сервис | portfolio-service |
| Исключение | `TradeNotFoundException` |
| Условие | GET/PUT/DELETE `/trades/{id}` — сделка не существует или принадлежит другому пользователю (запрос всегда фильтруется по `userId`) |

Тело:
```json
{ "status": 404, "error": "Not Found", "message": "Сделка с id 42 не найдена" }
```

### 404 Not Found — Пользователь не найден

| Параметр | Значение |
|----------|----------|
| Сервис | auth-service |
| Исключение | `UserNotFoundException` |
| Условие | На `/refresh`: refresh-токен валиден, но пользователь с этим userId уже удалён. Маловероятно, но возможно. |

Тело:
```json
{ "status": 404, "error": "Not Found", "message": "Пользователь с id 7 не найден" }
```

### 404 Not Found — Параметры планировщика не найдены

| Параметр | Значение |
|----------|----------|
| Сервис | planner-service |
| Исключение | `PlannerParamsNotFoundException` |
| Условие | GET `/params` или GET `/projection` — пользователь ещё не сохранял параметры |

Тело:
```json
{ "status": 404, "error": "Not Found", "message": "Параметры планировщика не найдены для пользователя с id 1" }
```

### 404 Not Found — Актив не найден

| Параметр | Значение |
|----------|----------|
| Сервис | networth-service |
| Исключение | `AssetNotFoundException` |
| Условие | PUT/DELETE `/assets/{id}` — актив не существует или не принадлежит пользователю |

Тело:
```json
{ "status": 404, "error": "Not Found", "message": "Актив с id 5 не найден" }
```

### 404 Not Found — Обязательство не найдено

| Параметр | Значение |
|----------|----------|
| Сервис | networth-service |
| Исключение | `LiabilityNotFoundException` |
| Условие | PUT/DELETE `/liabilities/{id}` — обязательство не существует или не принадлежит пользователю |

Тело:
```json
{ "status": 404, "error": "Not Found", "message": "Обязательство с id 5 не найдено" }
```

---

## 5. Системные ошибки (413, 500, 503)

### 413 Payload Too Large — CSV-файл больше 10 МБ

| Параметр | Значение |
|----------|----------|
| Сервис | portfolio-service |
| Источник | Spring Boot `MaxUploadSizeExceededException` (default-обработчик) |
| Условие | POST `/trades/import` с файлом размером > 10 МБ (лимит `spring.servlet.multipart.max-file-size`) |

Тело: стандартный Spring-ответ (формат может варьироваться). Если разработать кастомный handler — выровнять под `ErrorResponse`.

### 500 Internal Server Error — Внутренняя ошибка сервера

| Параметр | Значение |
|----------|----------|
| Сервис | все backend-сервисы |
| Исключение | Любое непойманное (`Exception` в generic handler `GlobalExceptionHandler`) |
| Условие | Непредвиденная ошибка: NPE, проблема с БД, network timeout |

Тело (общий шаблон):
```json
{
  "status": 500,
  "error": "Internal Server Error",
  "message": "Внутренняя ошибка сервера",
  "timestamp": "2026-04-18T12:34:56.789"
}
```

> Текст ошибки **не раскрывается клиенту** — это безопасность. В логах сервиса полный stack trace.

### 503 Service Unavailable — Downstream недоступен

| Параметр | Значение |
|----------|----------|
| Сервис | api-gateway (косвенно), networth-service (внутренний REST к portfolio) |
| Источник | Spring Cloud Gateway по умолчанию возвращает 503 при отсутствии downstream / connection refused. Кастомного обработчика нет. |
| Условие | Целевой сервис не запустился, или его контейнер упал |

Тело: стандартный Spring 503, обычно без структуры `ErrorResponse`.

> **Особый случай (networth-service):** при недоступности portfolio-service `NetWorthSummaryResponse.portfolioValue = 0`, ошибка **не пробрасывается** наверх. Это **graceful degradation** на уровне приложения, а не HTTP-ошибка.

---

## 6. Сводная таблица всех ошибок

| HTTP | Код ошибки (`error`) | Сервис | Исключение / Источник | Условие |
|------|----------------------|--------|------------------------|---------|
| 400 | Validation Error | все backend-сервисы | `MethodArgumentNotValidException` | Валидация входных данных |
| 400 | Bad Request | portfolio | `InsufficientQuantityException` | SELL без покрытия |
| 400 | CSV Import Error | portfolio | `CsvImportException` | Битый CSV / нет колонок / не .csv |
| 401 | Unauthorized | gateway | JwtAuthGlobalFilter | Нет/невалидный JWT на защищённом пути |
| 401 | Unauthorized | auth | AuthenticationEntryPoint | Доступ к `/me` без JWT |
| 401 | Unauthorized | auth | `InvalidCredentialsException` | Неверный email/пароль |
| 401 | Unauthorized | auth | `InvalidTokenException` | Refresh невалиден/отозван/просрочен |
| 403 | Forbidden | auth | AccessDeniedHandler | Аутентифицирован, нет прав (в MVP не используется) |
| 404 | Not Found | auth | `UserNotFoundException` | userId не найден (на refresh) |
| 404 | Not Found | portfolio | `TradeNotFoundException` | Сделка не найдена / не своя |
| 404 | Not Found | planner | `PlannerParamsNotFoundException` | Нет сохранённых параметров |
| 404 | Not Found | networth | `AssetNotFoundException` | Актив не найден / не свой |
| 404 | Not Found | networth | `LiabilityNotFoundException` | Обязательство не найдено / не своё |
| 409 | Conflict | auth | `EmailAlreadyExistsException` | Email уже занят |
| 413 | (Spring default) | portfolio | `MaxUploadSizeExceededException` | CSV > 10 МБ |
| 500 | Internal Server Error | все | `Exception` | Любая неожиданная ошибка |
| 503 | (Spring Cloud default) | gateway | Downstream connection error | Сервис не запущен / упал |

---

## 7. Реакции frontend

| HTTP | Реакция Vue SPA |
|------|-----------------|
| 400 (валидация) | Показать ошибки под полями формы (по `validationErrors`) |
| 400 (бизнес) | Показать toast/alert с `message` |
| 401 | Если на `/refresh` — выкинуть на /login. На обычных запросах — попытаться `refresh`, потом повторить запрос. На второй 401 — выкинуть на /login. |
| 403 | В MVP не возникает. На будущее — toast «Нет доступа». |
| 404 | На страницах CRUD — показать «Не найдено», на других — toast. |
| 409 | На /register — показать «Email уже занят» под полем email. |
| 500/503 | Toast «Сервис временно недоступен. Попробуйте позже». На Dashboard — `Promise.allSettled` гарантирует что один упавший виджет не сломает остальные. |

---

## 8. Что НЕ обрабатывается специально (TODO)

- **429 Too Many Requests** — rate limiting не настроен в gateway. Пока никаких ограничений на частоту запросов нет.
- **400 при невалидной enum-строке** (например, `"tradeType": "TRANSFER"`) — Spring выбросит `HttpMessageNotReadableException`, который не обрабатывается явно → 500. Желательно добавить отдельный handler.
- **Различение «не найден» и «не принадлежит пользователю»** — в обоих случаях возвращается 404 (сейчас намеренно, для предотвращения leak информации о существовании ресурсов чужих пользователей).
- **Корреляция логов** — в `ErrorResponse` нет `traceId`. В будущем — добавить через MDC + Spring Sleuth.
