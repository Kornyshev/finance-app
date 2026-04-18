# User Stories с Acceptance Criteria

Полный набор пользовательских историй, покрывающий реализованную функциональность Finance App. Используется аналитиками, разработчиками и QA как основа для тест-дизайна.

**Формат:**
```
US-XXX: Заголовок
Как [роль], я хочу [действие], чтобы [ценность].

Acceptance Criteria:
- AC-N: Given [условие] When [действие] Then [результат]
```

**Роли:**
- 👤 **Пользователь** — зарегистрированный аккаунт
- 🆕 **Гость** — незарегистрированный посетитель

---

## Модуль: Аутентификация (Auth)

### US-001: Регистрация нового пользователя

**Как** Гость,
**я хочу** зарегистрироваться по email и паролю,
**чтобы** получить доступ к функциям ведения личных финансов.

**Acceptance Criteria:**
- AC-1: Given я на странице регистрации When ввожу валидный email, пароль (≥6 символов), имя, фамилию и нажимаю «Зарегистрироваться» Then получаю HTTP 201, JWT-токены и автоматически перенаправляюсь на Dashboard.
- AC-2: Given email уже зарегистрирован When отправляю форму с этим email Then получаю HTTP 409 «Пользователь с email X уже существует» и форма не отправляется повторно.
- AC-3: Given я ввожу пароль короче 6 символов When отправляю форму Then получаю HTTP 400 с сообщением «Пароль должен быть от 6 до 100 символов» под полем пароля.
- AC-4: Given я ввожу некорректный email When отправляю форму Then получаю HTTP 400 «Некорректный формат email».
- AC-5: Given поле email или password пустое When отправляю форму Then получаю HTTP 400 «Email обязателен» / «Пароль обязателен».
- AC-6: Given успешная регистрация When сервер сохраняет пользователя Then в БД `users` появляется запись с BCrypt-хешем пароля (НЕ открытый текст).
- AC-7: Given я зарегистрировался When получаю ответ Then ответ содержит `accessToken` (JWT), `refreshToken` (UUID) и `expiresIn=3600`.

---

### US-002: Логин

**Как** Пользователь,
**я хочу** войти в систему по email и паролю,
**чтобы** получить доступ к моим данным.

**Acceptance Criteria:**
- AC-1: Given я на странице логина When ввожу корректные email и пароль Then получаю HTTP 200 и JWT-токены.
- AC-2: Given email не зарегистрирован When отправляю форму Then получаю HTTP 401 «Неверный email или пароль» (одинаковый текст для всех кейсов 401).
- AC-3: Given пароль не подходит When отправляю форму Then получаю HTTP 401 «Неверный email или пароль» (НЕ говорим, что email существует — защита от enumeration).
- AC-4: Given у меня были предыдущие активные refresh-токены When я успешно логинюсь Then все мои предыдущие refresh-токены становятся `revoked = true` (token rotation).
- AC-5: Given форма пустая When отправляю Then получаю HTTP 400 с указанием обязательных полей.

---

### US-003: Обновление JWT по refresh-токену

**Как** Пользователь,
**я хочу** получать новый access-токен без повторного ввода пароля,
**чтобы** оставаться в системе после истечения часового access.

**Acceptance Criteria:**
- AC-1: Given у меня валидный неотозванный refresh-токен When делаю POST /api/v1/auth/refresh Then получаю HTTP 200 с новой парой токенов.
- AC-2: Given я использовал refresh-токен When снова отправляю тот же токен Then получаю HTTP 401 «Refresh token невалиден или отозван» (старый токен инвалидирован после первого refresh).
- AC-3: Given refresh-токен просрочен (>30 дней) When отправляю его Then получаю HTTP 401 «Refresh token просрочен», и токен помечается revoked.
- AC-4: Given фронтенд получает 401 на любом запросе When автоматически делает refresh Then успешный refresh приводит к повторению исходного запроса с новым токеном.
- AC-5: Given несколько параллельных запросов получили 401 When фронт делает один refresh Then все ожидающие запросы получают новый токен и не делают второй refresh (queue-based refresh logic).

---

### US-004: Просмотр данных текущего пользователя

**Как** Пользователь,
**я хочу** видеть мои данные (имя, email, дату регистрации),
**чтобы** убедиться, что вошёл в нужный аккаунт.

**Acceptance Criteria:**
- AC-1: Given я аутентифицирован When делаю GET /api/v1/auth/me Then получаю HTTP 200 с моими `id`, `email`, `firstName`, `lastName`, `createdAt`.
- AC-2: Given я не аутентифицирован When делаю GET /api/v1/auth/me Then получаю HTTP 401 «Требуется аутентификация».

---

### US-005: Защита эндпоинтов без JWT

**Как** Архитектор системы,
**я хочу,** чтобы любой защищённый эндпоинт без JWT возвращал 401,
**чтобы** данные пользователей не утекали анонимам.

**Acceptance Criteria:**
- AC-1: Given любой эндпоинт кроме /register, /login, /refresh, /actuator When запрос без заголовка Authorization Then API Gateway возвращает HTTP 401 «Требуется аутентификация», запрос не доходит до downstream.
- AC-2: Given невалидная подпись JWT When запрос с поддельным токеном Then HTTP 401.
- AC-3: Given access-токен истёк When запрос с таким токеном Then HTTP 401.
- AC-4: Given валидный JWT When запрос приходит на downstream-сервис Then к запросу добавлен заголовок `X-User-Id: <userId>`.

---

## Модуль: Портфель (Portfolio)

### US-101: Создание сделки

**Как** Пользователь,
**я хочу** добавить сделку (покупка или продажа инструмента),
**чтобы** учесть её в портфеле и пересчитать позицию.

**Acceptance Criteria:**
- AC-1: Given я на странице «Портфель» When нажимаю «Добавить сделку», заполняю валидно (тикер, тип BUY/SELL, количество, цена, дата) и сохраняю Then получаю HTTP 201 с TradeResponse и таблица позиций обновляется.
- AC-2: Given я создаю BUY-сделку When сохраняю Then позиция по этому тикеру создаётся (или обновляется): `total_quantity` увеличивается, VWAP пересчитывается.
- AC-3: Given у меня уже есть 100 SBER When создаю SELL на 50 Then позиция обновляется: `total_quantity = 50`, VWAP не меняется.
- AC-4: Given у меня 50 SBER When пытаюсь продать 100 Then получаю HTTP 400 «Недостаточно бумаг SBER: доступно 50, запрошено 100».
- AC-5: Given у меня 100 SBER When SELL ровно 100 Then позиция удаляется из БД (`total_quantity ≤ 0`).
- AC-6: Given поле обязательное пустое (ticker/instrumentType/tradeType/quantity/price/tradeDate) When отправляю форму Then HTTP 400 с `validationErrors`.
- AC-7: Given quantity ≤ 0 или price ≤ 0 When отправляю Then HTTP 400 «Количество должно быть положительным» / «Цена должна быть положительной».
- AC-8: Given currency пустая When отправляю Then принимается с default = `RUB`.
- AC-9: Given commission не указана When отправляю Then принимается с default = 0.
- AC-10: Given сделка успешно создана Then `source = MANUAL`, `created_at` и `updated_at` авто-проставлены.

---

### US-102: Просмотр списка сделок

**Как** Пользователь,
**я хочу** видеть список моих сделок с пагинацией и сортировкой,
**чтобы** просмотреть историю операций.

**Acceptance Criteria:**
- AC-1: Given у меня есть сделки When открываю GET /api/v1/portfolio/trades Then получаю Page<TradeResponse> с дефолтным размером 20.
- AC-2: Given я указываю `?page=0&size=10&sort=tradeDate,desc` Then получаю первые 10 сделок, отсортированные по `tradeDate` убыв.
- AC-3: Given у меня нет сделок When делаю GET Then получаю пустой `content: []`, `totalElements: 0`.
- AC-4: Given существуют сделки других пользователей When делаю GET Then они НЕ возвращаются (фильтрация по `X-User-Id`).

---

### US-103: Просмотр одной сделки

**Как** Пользователь,
**я хочу** получить детали сделки по ID,
**чтобы** проверить или отредактировать.

**Acceptance Criteria:**
- AC-1: Given у меня есть сделка с id=42 When делаю GET /trades/42 Then получаю HTTP 200 с TradeResponse.
- AC-2: Given сделка id=42 принадлежит другому пользователю When делаю GET Then HTTP 404 «Сделка с id 42 не найдена».
- AC-3: Given сделки с id=99 не существует When делаю GET Then HTTP 404.

---

### US-104: Редактирование сделки

**Как** Пользователь,
**я хочу** обновить любую из моих сделок,
**чтобы** исправить ошибочно введённые данные.

**Acceptance Criteria:**
- AC-1: Given сделка существует и моя When PUT /trades/{id} с валидным телом Then HTTP 200 с обновлённой TradeResponse.
- AC-2: Given я меняю ticker (например, GAZP → SBER) When сохраняю Then пересчитываются позиции по обоим тикерам (старый и новый).
- AC-3: Given я меняю BUY на SELL или увеличиваю количество SELL When не хватает бумаг Then HTTP 400 InsufficientQuantity.
- AC-4: Given сделка не моя When PUT Then HTTP 404.

---

### US-105: Удаление сделки

**Как** Пользователь,
**я хочу** удалить ошибочно созданную сделку,
**чтобы** позиция пересчиталась корректно.

**Acceptance Criteria:**
- AC-1: Given сделка моя When DELETE /trades/{id} Then HTTP 204 без тела.
- AC-2: Given это была единственная BUY по тикеру When удаляю её Then позиция по этому тикеру удаляется (поскольку `total_quantity = 0`).
- AC-3: Given сделка не моя When DELETE Then HTTP 404.

---

### US-106: Импорт сделок из CSV

**Как** Пользователь,
**я хочу** массово загрузить сделки из CSV-файла (брокерская выписка),
**чтобы** не вводить каждую вручную.

**Acceptance Criteria:**
- AC-1: Given у меня есть валидный CSV (колонки `date,ticker,type,quantity,price`, опционально `commission,instrument_type`) When загружаю Then получаю ImportResultResponse с `imported = N`.
- AC-2: Given CSV содержит дубликат (та же `userId+ticker+date+qty+price` как уже в БД) When загружаю Then дубликат не вставляется, `duplicates++`, `skipped++`, в `errors` ничего.
- AC-3: Given в строке некорректная дата When парсю Then `errors[]` содержит «Строка N: ...», `skipped++`, остальные строки обрабатываются.
- AC-4: Given файл не .csv (например, .txt) When загружаю Then HTTP 400 «CSV Import Error».
- AC-5: Given файл больше 10 МБ When загружаю Then HTTP 413.
- AC-6: Given в CSV отсутствует обязательная колонка When загружаю Then HTTP 400, **весь файл отклоняется** (никакая строка не сохранена).
- AC-7: Given строка SELL и в этой выгрузке (вместе с тем, что в БД) недостаточно бумаг When обрабатываю Then строка пропускается с ошибкой, позиция не «уходит в минус».
- AC-8: Given CSV использует `;` как разделитель Then разделитель автоматически определяется.
- AC-9: Given CSV в UTF-8 с BOM Then читается корректно (без `\uFEFF` в первом поле).
- AC-10: Given успешный импорт Then в `import_history` создаётся запись со `status = COMPLETED` или `COMPLETED_WITH_ERRORS`.
- AC-11: Given после импорта Then позиции пересчитываются по всем затронутым тикерам.
- AC-12: Given импортированные сделки Then их `source = CSV_IMPORT`.

---

### US-107: Просмотр позиций

**Как** Пользователь,
**я хочу** видеть мои текущие позиции с количеством, средней ценой, текущей стоимостью и P&L,
**чтобы** оценить состояние портфеля.

**Acceptance Criteria:**
- AC-1: Given у меня есть позиции When GET /positions Then получаю `List<PortfolioPositionResponse>` с полями ticker, instrumentName, totalQuantity, averagePrice, totalInvested, currentPrice/Value/Pnl.
- AC-2: Given на тикер ещё не приходила котировка When смотрю позицию Then `currentPrice`, `currentValue`, `unrealizedPnl`, `unrealizedPnlPercent` = `null`.
- AC-3: Given пришла котировка из Kafka Then `current_value = price × quantity`, `unrealized_pnl = current_value − total_invested` (округление до 2 знаков).
- AC-4: Given в справочнике `instruments` есть запись по тикеру Then `instrumentName` заполнено `shortName` оттуда.
- AC-5: Given у меня нет позиций When GET Then получаю `[]`.

---

### US-108: Сводка портфеля

**Как** Пользователь,
**я хочу** видеть суммарные показатели портфеля,
**чтобы** быстро оценить общее состояние.

**Acceptance Criteria:**
- AC-1: Given у меня есть позиции с ценами When GET /summary Then `totalValue = Σ(currentValue)`, `totalInvested = Σ(totalInvested)`, `unrealizedPnl = totalValue − totalInvested`, `unrealizedPnlPercent`, `numberOfPositions`.
- AC-2: Given хотя бы одна позиция без `currentValue` When GET Then `totalValue`, `unrealizedPnl`, `unrealizedPnlPercent = null`. `totalInvested` всё равно считается.
- AC-3: Given нет позиций When GET Then `numberOfPositions = 0`, `totalInvested = 0`, остальные null.

---

### US-109: Распределение портфеля (allocation)

**Как** Пользователь,
**я хочу** видеть круговую диаграмму распределения по типам инструментов,
**чтобы** оценить диверсификацию.

**Acceptance Criteria:**
- AC-1: Given у меня позиции STOCK на 80% и BOND на 20% When GET /allocation Then получаю `items` с `instrumentType, value, percent, positionCount`.
- AC-2: Given у позиции нет `currentValue` When считается аллокация Then используется fallback `totalInvested`.
- AC-3: Given totalValue = 0 Then percent = 0 (без деления на ноль).

---

### US-110: P&L по позициям

**Как** Пользователь,
**я хочу** видеть прибыль/убыток по каждой позиции,
**чтобы** понять, какие активы прибыльные.

**Acceptance Criteria:**
- AC-1: Given у меня позиции с ценами When GET /pnl Then `items[]` с `ticker, instrumentName, unrealizedPnl, unrealizedPnlPercent, currentValue, totalInvested`, и `totalPnl` суммарно.
- AC-2: Given позиция без цены When GET Then `unrealizedPnl, unrealizedPnlPercent, currentValue = null`, но `totalInvested` есть.

---

## Модуль: Планировщик (Planner)

### US-201: Сохранение параметров планировщика

**Как** Пользователь,
**я хочу** сохранить мои параметры (начальный капитал, ежемесячные сбережения, ожидаемая доходность, горизонт),
**чтобы** не вводить их каждый раз.

**Acceptance Criteria:**
- AC-1: Given валидные параметры When PUT /params первый раз Then запись создаётся в БД, HTTP 200 с PlannerParamsResponse.
- AC-2: Given у меня уже есть параметры When PUT /params снова Then существующая запись обновляется (upsert), `created_at` сохраняется, `updated_at` меняется.
- AC-3: Given expectedReturn = -150% When PUT Then HTTP 400 (нарушение `@DecimalMin(-100)`).
- AC-4: Given expectedReturn = 1500% When PUT Then HTTP 400 (нарушение `@DecimalMax(1000)`).
- AC-5: Given horizonYears = 0 When PUT Then HTTP 400 (минимум 1 в `/params`).
- AC-6: Given horizonYears = 101 When PUT Then HTTP 400 (максимум 100).
- AC-7: Given initialCapital или monthlySavings отрицательны When PUT Then HTTP 400 (`@DecimalMin(0)`).

---

### US-202: Получение параметров

**Как** Пользователь,
**я хочу** получить мои сохранённые параметры,
**чтобы** UI отобразил их в полях/ползунках.

**Acceptance Criteria:**
- AC-1: Given я уже сохранял параметры When GET /params Then HTTP 200 с PlannerParamsResponse.
- AC-2: Given я ещё не сохранял When GET Then HTTP 404 «Параметры планировщика не найдены для пользователя с id N».

---

### US-203: Stateless расчёт прогноза (для UI-ползунков)

**Как** Пользователь,
**я хочу** видеть, как меняется итоговый капитал при движении ползунков,
**чтобы** интерактивно подобрать стратегию.

**Acceptance Criteria:**
- AC-1: Given валидные параметры When POST /calculate Then HTTP 200 с ProjectionResponse: `totalContributions`, `totalReturn`, `finalCapital`, `yearlyData[]`.
- AC-2: Given expectedReturn = 0 When /calculate Then расчёт корректен: только savings × месяцы (линейный рост).
- AC-3: Given monthlySavings = 0 When /calculate Then чистый сложный процент: `finalCapital = initial × (1 + monthlyRate)^(12 × Y)`.
- AC-4: Given horizonYears = 0 When /calculate Then `yearlyData = []`, `totalContributions = 0`, `totalReturn = 0`, `finalCapital = initialCapital`.
- AC-5: Given фронт меняет значение ползунка When debounce 300мс Then делается один запрос /calculate (не на каждое движение).
- AC-6: Given расчёт сделан Then результат не сохраняется в БД.
- AC-7: Given expectedReturn = 10%, monthlySavings = 50000, initial = 1000000, horizon = 1 Then `finalCapital ≈ 1 728 920` (приблизительно), `totalContributions = 600 000`.

---

### US-204: Прогноз по сохранённым параметрам

**Как** Пользователь,
**я хочу** получить прогноз на основе моих сохранённых параметров,
**чтобы** виджет на Dashboard показал «мой» прогноз.

**Acceptance Criteria:**
- AC-1: Given я сохранял параметры When GET /projection Then HTTP 200 с ProjectionResponse.
- AC-2: Given я не сохранял When GET /projection Then HTTP 404.

---

## Модуль: Net Worth

### US-301: Добавление актива

**Как** Пользователь,
**я хочу** добавить актив (депозит, недвижимость и т.д.),
**чтобы** учесть его в Net Worth.

**Acceptance Criteria:**
- AC-1: Given я на странице Net Worth When нажимаю «Добавить актив», ввожу name, category, value Then HTTP 201 с AssetResponse, актив появляется в списке.
- AC-2: Given category не из enum (DEPOSIT, REAL_ESTATE, VEHICLE, CASH, OTHER) When отправляю Then HTTP 400.
- AC-3: Given value < 0 When отправляю Then HTTP 400 «value: ≥ 0».
- AC-4: Given name пустое When отправляю Then HTTP 400 «Имя обязательно».
- AC-5: Given currency не указана Then default `RUB`.

---

### US-302: Просмотр списка активов

**Как** Пользователь,
**я хочу** видеть все мои активы,
**чтобы** проверить и при необходимости отредактировать.

**Acceptance Criteria:**
- AC-1: Given у меня есть активы When GET /assets Then получаю `List<AssetResponse>`.
- AC-2: Given нет активов When GET Then `[]`.
- AC-3: Given активы других пользователей When GET Then они не возвращаются.

---

### US-303: Редактирование актива

**Как** Пользователь,
**я хочу** обновить значение или название актива,
**чтобы** Net Worth был актуален.

**Acceptance Criteria:**
- AC-1: Given актив существует и мой When PUT /assets/{id} Then HTTP 200 с обновлённой AssetResponse.
- AC-2: Given актив не мой When PUT Then HTTP 404 «Актив с id N не найден».
- AC-3: Given валидация фейлит Then HTTP 400.

---

### US-304: Удаление актива

**Как** Пользователь,
**я хочу** удалить актив, который больше не релевантен,
**чтобы** Net Worth корректно отражал реальность.

**Acceptance Criteria:**
- AC-1: Given актив мой When DELETE Then HTTP 204.
- AC-2: Given не мой Then HTTP 404.

---

### US-305: CRUD обязательств

**Как** Пользователь,
**я хочу** управлять моими обязательствами (ипотека, кредиты),
**чтобы** Net Worth учитывал долги.

**Acceptance Criteria:** Аналогично US-301..304, но для `/liabilities`. Категории: `MORTGAGE`, `LOAN`, `DEBT`, `OTHER`.

---

### US-306: Расчёт Net Worth

**Как** Пользователь,
**я хочу** видеть моё текущее значение Net Worth,
**чтобы** оценить общее финансовое состояние.

**Acceptance Criteria:**
- AC-1: Given у меня есть активы и обязательства When GET /summary Then получаю NetWorthSummaryResponse: `totalAssets`, `portfolioValue`, `totalAssetsWithPortfolio`, `totalLiabilities`, `netWorth = totalAssetsWithPortfolio − totalLiabilities`, `numberOfAssets`, `numberOfLiabilities`.
- AC-2: Given portfolio-service доступен When GET /summary Then `portfolioValue` берётся из `GET /portfolio/summary` (totalValue).
- AC-3: Given portfolio-service недоступен When GET /summary Then `portfolioValue = 0`, расчёт продолжается без ошибки (HTTP 200), в логах warning.
- AC-4: Given у пользователя нет позиций или цен When GET /summary Then `portfolioValue = 0`.
- AC-5: Given обязательства > активов + портфеля When GET Then `netWorth < 0` (валидно).

---

### US-307: Создание снэпшота Net Worth

**Как** Пользователь,
**я хочу** зафиксировать значение Net Worth на сегодня,
**чтобы** в будущем построить график динамики.

**Acceptance Criteria:**
- AC-1: Given я на странице Net Worth When POST /snapshots Then HTTP 201 с NetWorthSnapshotResponse, в БД создаётся запись.
- AC-2: Given сегодня уже создавал снэпшот When создаю ещё один Then создаётся **второй** снэпшот на ту же `snapshot_date` (множественные снэпшоты разрешены).
- AC-3: Given portfolio-service недоступен When создаю снэпшот Then снэпшот сохраняется с `portfolio_value = 0`.
- AC-4: Given в снэпшот фиксируются значения Then `total_assets` включает `portfolio_value`.

---

### US-308: История Net Worth

**Как** Пользователь,
**я хочу** видеть график Net Worth по снэпшотам,
**чтобы** понять, растёт ли мой капитал.

**Acceptance Criteria:**
- AC-1: Given у меня есть снэпшоты When GET /history Then получаю `List<NetWorthSnapshotResponse>`, отсортированные по `snapshot_date ASC` (старые первые).
- AC-2: Given нет снэпшотов When GET Then `[]`.
- AC-3: Given на одну дату несколько снэпшотов When GET Then возвращаются ВСЕ.

---

## Модуль: Dashboard

### US-401: Просмотр дашборда

**Как** Пользователь,
**я хочу** видеть на главной странице сводку трёх модулей,
**чтобы** быстро оценить состояние финансов.

**Acceptance Criteria:**
- AC-1: Given я залогинен When открываю /dashboard Then вижу три виджета: «Net Worth», «Портфель», «Прогноз».
- AC-2: Given Net Worth Service недоступен When загружается Dashboard Then виджет «Net Worth» показывает «Нет данных», остальные два загружаются (Promise.allSettled).
- AC-3: Given на Dashboard есть навигационные карточки When кликаю карточку Then переход на соответствующий раздел.
- AC-4: Given виджет «Прогноз» When загружается Then использует фиксированные параметры (1 млн, 50 тыс/мес, 10%, 10 лет) — TODO: использовать сохранённые из Planner.

---

## Модуль: Маршрутизация и общие правила

### US-501: CORS для dev-фронта

**Как** Разработчик фронта,
**я хочу** делать AJAX-запросы с `localhost:5173` (Vite) на `localhost:8080`,
**чтобы** разрабатывать без сборки SPA.

**Acceptance Criteria:**
- AC-1: Given Vite dev на 5173 When фронт делает запрос на gateway Then браузер получает CORS-заголовки и запрос проходит.
- AC-2: Given другой origin When делает запрос Then браузер блокирует (CORS).
- AC-3: Given preflight OPTIONS When приходит Then ответ HTTP 200 с правильными заголовками, max-age=3600.

---

### US-502: Публичные эндпоинты не требуют JWT

**Как** Гость,
**я хочу** иметь возможность зарегистрироваться и залогиниться,
**чтобы** начать пользоваться системой.

**Acceptance Criteria:**
- AC-1: Given я не залогинен When делаю POST /register, /login, /refresh Then JWT не требуется, ответ корректный.
- AC-2: Given я делаю /actuator/health Then JWT не требуется, ответ корректный.
- AC-3: Given любой другой путь When без JWT Then HTTP 401.

---

## Модуль: Рыночные данные (Market Data)

### US-601: Автоматическое получение котировок

**Как** Архитектор,
**я хочу,** чтобы котировки MOEX автоматически обновлялись в портфеле,
**чтобы** пользователь видел актуальные значения P&L.

**Acceptance Criteria:**
- AC-1: Given Market Data Service запущен Then `@Scheduled(cron="0 */30 10-18 * * MON-FRI")` срабатывает каждые 30 мин в рабочие часы.
- AC-2: Given scheduler запустился When делает GET к MOEX ISS Then парсит JSON, для каждого из 10 мониторимых тикеров отправляет `QuoteMessage` в `market-data.quotes`.
- AC-3: Given MOEX недоступен When scheduler запускается Then ошибка ловится и логируется WARN, следующий прогон по расписанию.
- AC-4: Given Kafka недоступна When producer пытается отправить Then ошибка логируется, прогон завершается, позиции не обновляются (но и не падает).

---

### US-602: Обновление цен в позициях

**Как** Пользователь,
**я хочу,** чтобы при поступлении новой котировки в Kafka мои позиции автоматически обновлялись,
**чтобы** не делать ручного refresh.

**Acceptance Criteria:**
- AC-1: Given в `market-data.quotes` появилось сообщение `{ticker:"SBER", price:300}` When `MarketDataConsumer.handleQuote` срабатывает Then у всех `portfolio_positions` где `ticker=SBER`: `current_price = 300`, `current_value = 300 × qty`, `unrealized_pnl = current_value − total_invested`, `price_updated_at = NOW()`.
- AC-2: Given у пользователя позиция по тикеру отсутствует When сообщение приходит Then ничего не обновляется (нет ошибок).
- AC-3: Given одно и то же сообщение пришло дважды (at-least-once) When обработано Then результат идентичен (идемпотентность).
- AC-4: Given consumer упал и перезапустился Then с offset продолжается чтение с последнего committed; потерянных сообщений нет.

---

### US-603: Обновление справочника инструментов

**Как** Пользователь,
**я хочу,** чтобы рядом с тикером в позициях отображалось понятное имя (например, «Сбербанк»),
**чтобы** не запоминать тикеры.

**Acceptance Criteria:**
- AC-1: Given Scheduler ежедневно в 07:00 запускает `updateInstruments()` When получены данные с MOEX Then для каждого тикера отправляется `InstrumentMessage` в `market-data.instruments`.
- AC-2: Given consumer получил InstrumentMessage Then в таблице `instruments` upsert по `ticker` (создаётся новая или обновляется существующая запись).
- AC-3: Given в `instruments` есть запись по `ticker=SBER` When GET /portfolio/positions Then `instrumentName = "Сбербанк"` в ответе.

---

### US-604: Обновление курсов валют

**Как** Архитектор системы,
**я хочу,** чтобы курсы валют ЦБ обновлялись ежедневно,
**чтобы** в будущем мультивалютные позиции конвертировались в RUB.

**Acceptance Criteria:**
- AC-1: Given Scheduler в 18:00 ежедневно запускает `updateCurrencies()` When отвечает CBR API XML Then парсится Windows-1251 XML, извлекаются USD/EUR/CNY → отправляются в `market-data.currencies`.
- AC-2: Given consumer получил CurrencyRateMessage Then в `currency_rates` upsert по `pair`.
- AC-3: Given CBR недоступен When scheduler запускается Then warning в лог, следующий прогон через сутки.

---

## Сводная таблица US → реализующие компоненты

| US | Модуль | Сервис(ы) | Эндпоинт |
|----|--------|-----------|----------|
| US-001..005 | Auth | auth-service, gateway | /auth/* + JWT-фильтр |
| US-101..110 | Portfolio | portfolio-service | /portfolio/* |
| US-201..204 | Planner | planner-service | /planner/* |
| US-301..308 | Net Worth | networth-service (+ portfolio для summary) | /networth/* |
| US-401 | Dashboard | frontend (агрегация трёх API) | — |
| US-501..502 | Cross-cutting | gateway | — |
| US-601..604 | Market Data | market-data-service + portfolio-service consumer | Kafka |

**Итого:** 32 функциональные User Stories, покрывающие весь MVP.
