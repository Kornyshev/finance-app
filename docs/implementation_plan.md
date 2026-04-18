# Пошаговый план реализации MVP — задачи для агента

> **Назначение:** Этот документ описывает последовательность задач для реализации MVP финансового приложения. Каждый шаг — это одна атомарная задача, которую можно передать агенту (Claude Code) как промпт.
>
> **Как использовать:**
> 1. Перед каждым шагом — прочитай раздел «Что изучить» (ссылки и пояснения)
> 2. Передай агенту промпт из раздела «Задача для агента»
> 3. Проверь результат по чеклисту «Ожидаемый результат»
> 4. Если всё ок — коммит и переход к следующему шагу
>
> **Принципы:**
> - Каждый шаг завершается работающим кодом (или документом), который можно проверить
> - Шаги идут от инфраструктуры к бизнес-логике
> - Unit-тесты пишутся вместе с кодом, не отдельно
> - После каждого шага — git commit

---

## Фаза 0. Подготовка репозитория

### Шаг 0.1 — Создание репозитория и базовой структуры

**Что нужно сделать вручную (не агент):**
1. Создать репозиторий `finance-app` на GitHub (public)
2. Клонировать его локально
3. Скопировать документы в `docs/`:
   - `docs/architecture/architecture-overview.md`
   - `docs/analytics/business-requirements.md`
   - `docs/analytics/mvp-decisions.md`
   - `docs/analytics/financial-data-apis-research-ru.md`

**Задача для агента:**
```
Инициализируй структуру монорепозитория для микросервисного проекта Finance App.

Контекст: Прочитай docs/architecture/architecture-overview.md — там описана полная архитектура.

Создай:
1. Корневые файлы: settings.gradle.kts, build.gradle.kts, .gitignore, README.md
2. Структуру директорий для всех сервисов (services/api-gateway, services/auth-service, services/portfolio-service, services/planner-service, services/networth-service, services/market-data-service)
3. Структуру frontend/ (пока пустая, с README)
4. Структуру infrastructure/ (nginx/, prometheus/, grafana/, kafka/)
5. Структуру tests/ (e2e/, performance/, contract/ — пока пустые с README)
6. Структуру docs/ (оставь существующие файлы, добавь подпапки)

Gradle: multi-project build, Kotlin DSL, Java 21. Каждый сервис — подпроект.
Корневой build.gradle.kts должен содержать общие настройки (Java version, encoding, dependency management).

В README.md напиши краткое описание проекта, список микросервисов и инструкцию "как запустить" (пока заглушка).

.gitignore: стандартный для Java/Gradle + Node.js + IDE файлы.
```

**Ожидаемый результат:**
- [ ] Структура директорий соответствует architecture-overview.md (раздел 7)
- [ ] `./gradlew build` выполняется без ошибок (пустые подпроекты)
- [ ] README.md содержит описание проекта и список сервисов
- [ ] .gitignore покрывает Java, Gradle, Node.js, IDE

---

### Шаг 0.2 — Docker Compose: инфраструктурные сервисы

**Что изучить:** Docker Compose volumes, networks, healthchecks. KRaft mode для Kafka (без Zookeeper).

**Задача для агента:**
```
Создай docker-compose.yml с инфраструктурными сервисами (без бэкенд-приложений).

Контекст: Прочитай docs/architecture/architecture-overview.md, раздел 6.

Включи:
1. PostgreSQL (4 инстанса: auth-db:5441, portfolio-db:5442, planner-db:5443, networth-db:5444)
   - Каждый со своей volume для персистентности
   - Healthcheck (pg_isready)
   - Начальные креды через environment variables (.env файл)

2. Kafka (один брокер, KRaft mode — без Zookeeper)
   - Порт 9092
   - Volume для данных
   - Healthcheck
   - Автосоздание топиков через environment или отдельный init-контейнер:
     market-data.quotes (compact), market-data.instruments (compact), market-data.currencies (compact)

3. Общая сеть finance-app-network (bridge)

4. Файл .env с переменными (пароли БД, порты)

Также создай docker-compose.monitoring.yml (отдельный файл, запускается опционально):
1. Prometheus (порт 9090) с конфигом prometheus/prometheus.yml
2. Grafana (порт 3000) с volume для дашбордов

Создай базовые конфиги:
- infrastructure/prometheus/prometheus.yml (пустые targets, будут добавлены позже)
- infrastructure/nginx/nginx.conf (заглушка)

Проверь что всё поднимается: docker compose up -d и все контейнеры healthy.
```

**Ожидаемый результат:**
- [ ] `docker compose up -d` поднимает 4 PostgreSQL + Kafka
- [ ] Все контейнеры в статусе healthy через 30 секунд
- [ ] Kafka-топики созданы (проверить через kafka-topics --list)
- [ ] `docker compose -f docker-compose.monitoring.yml up -d` поднимает Prometheus + Grafana
- [ ] Grafana доступна на localhost:3000

---

## Фаза 1. Auth Service — аутентификация

### Шаг 1.1 — Скелет Auth Service

**Что изучить:** Spring Boot 3 стартеры, Spring Security, JWT (jjwt библиотека), BCrypt. Слоистая архитектура: Controller → Service → Repository.

**Задача для агента:**
```
Создай полностью работающий Auth Service.

Контекст: Прочитай docs/architecture/architecture-overview.md, разделы 3.2 и 9.

Технологии: Spring Boot 3.x, Spring Security, Spring Data JPA, PostgreSQL, jjwt, Lombok.
Сборка: Gradle Kotlin DSL. Java 21.
Liquibase для миграций БД.

Реализуй:

1. Entity: User (id, email, passwordHash, firstName, lastName, enabled, createdAt, updatedAt)
2. Entity: RefreshToken (id, userId, token, expiresAt, revoked, createdAt)

3. Liquibase миграции: создание таблиц users, refresh_tokens

4. DTO: RegisterRequest, LoginRequest, AuthResponse (accessToken, refreshToken, expiresIn), UserResponse

5. Service: AuthService
   - register(RegisterRequest) → AuthResponse
   - login(LoginRequest) → AuthResponse  
   - refreshToken(String refreshToken) → AuthResponse
   - getCurrentUser(Long userId) → UserResponse

6. Service: JwtService
   - generateAccessToken(User) → String
   - generateRefreshToken() → String
   - validateToken(String token) → boolean
   - extractUserId(String token) → Long
   - Конфиг: jwt.secret, jwt.access-expiration=3600000 (1 час), jwt.refresh-expiration=2592000000 (30 дней)

7. Controller: AuthController
   - POST /api/v1/auth/register
   - POST /api/v1/auth/login
   - POST /api/v1/auth/refresh
   - GET  /api/v1/auth/me (требует JWT)

8. Exception handling: GlobalExceptionHandler с @ControllerAdvice
   - EmailAlreadyExistsException → 409
   - InvalidCredentialsException → 401
   - InvalidTokenException → 401

9. Security config: все эндпоинты /api/v1/auth/register и /api/v1/auth/login — публичные, остальные — требуют JWT

10. application.yml с профилями local/dev/prod. Подключение к auth-db.

11. Dockerfile (multi-stage: gradle build → JRE runtime)

12. Unit-тесты: AuthServiceTest, JwtServiceTest (минимум 5 тестов каждый)

13. Actuator: /actuator/health и /actuator/prometheus

Комментарии в коде — на русском (учебный проект).
Переменные, классы, методы — на английском.
```

**Ожидаемый результат:**
- [ ] Сервис стартует, подключается к auth-db
- [ ] POST /register создаёт пользователя, возвращает токены
- [ ] POST /login с валидными кредами — возвращает токены
- [ ] POST /login с невалидными — 401
- [ ] GET /me с валидным JWT — возвращает пользователя
- [ ] GET /me без JWT — 401
- [ ] Liquibase миграции применяются при старте
- [ ] Unit-тесты проходят: `./gradlew :services:auth-service:test`
- [ ] Dockerfile собирается

---

### Шаг 1.2 — API Gateway

**Что изучить:** Spring Cloud Gateway, маршрутизация, фильтры, JWT-валидация на уровне gateway.

**Задача для агента:**
```
Создай API Gateway на Spring Cloud Gateway.

Контекст: Прочитай docs/architecture/architecture-overview.md, раздел 3.1.

Реализуй:

1. Маршруты:
   /api/v1/auth/**      → auth-service:8081
   /api/v1/portfolio/**  → portfolio-service:8082
   /api/v1/planner/**   → planner-service:8083
   /api/v1/networth/**  → networth-service:8084

2. JWT-фильтр (GatewayFilter):
   - Извлекает токен из заголовка Authorization: Bearer ...
   - Валидирует подпись (shared secret из конфига)
   - Извлекает userId и добавляет в заголовок X-User-Id (чтобы downstream-сервисы знали, кто запрашивает)
   - Пропускает запросы к /api/v1/auth/register и /api/v1/auth/login без проверки

3. CORS-настройки (разрешить localhost:5173 — Vite dev server)

4. application.yml с профилями

5. Dockerfile

6. Actuator endpoints

Маршруты пока ведут на сервисы которых ещё нет — это нормально, gateway просто вернёт 503.
```

**Ожидаемый результат:**
- [ ] Gateway стартует на порту 8080
- [ ] Запрос к /api/v1/auth/login проксируется на auth-service
- [ ] Запрос с невалидным JWT — 401 от Gateway (не от downstream)
- [ ] CORS-заголовки присутствуют в ответе

---

## Фаза 2. Market Data Service — котировки

### Шаг 2.1 — Market Data Service

**Что изучить:** Spring Scheduler (@Scheduled), WebClient (реактивный HTTP-клиент), Kafka Producer, MOEX ISS API (см. docs/analytics/financial-data-apis-research-ru.md).

**Задача для агента:**
```
Создай Market Data Service — сервис сбора рыночных данных.

Контекст: 
- Архитектура: docs/architecture/architecture-overview.md, разделы 3.6, 4
- API источники: docs/analytics/financial-data-apis-research-ru.md

Реализуй:

1. MOEX ISS клиент (MoexApiClient):
   - fetchQuotes(List<String> tickers) — получить текущие цены акций с TQBR
   - fetchBondQuotes(List<String> tickers) — цены облигаций с TQOB
   - fetchInstruments() — справочник всех инструментов
   - fetchDividends(String ticker) — дивидендный календарь
   Использовать WebClient. Парсинг JSON-ответов MOEX ISS (формат с блоками columns/data).

2. CBR клиент (CbrApiClient):
   - fetchCurrencyRates() — курсы валют (XML парсинг, кодировка Windows-1251)

3. Kafka Producer:
   - Публикация в market-data.quotes (ключ = ticker)
   - Публикация в market-data.instruments (ключ = ticker)
   - Публикация в market-data.currencies (ключ = pair)
   Формат сообщений — JSON (см. architecture-overview, раздел 4.3)

4. Scheduler:
   - Котировки: каждые 30 минут (настраиваемый cron)
   - Инструменты: раз в сутки
   - Валюты: раз в сутки
   Расписание вынесено в application.yml

5. application.yml: URL MOEX ISS, URL CBR, cron-выражения, Kafka bootstrap-servers

6. Dockerfile

7. Unit-тесты: тесты парсинга ответов MOEX ISS (использовать моки, не реальные запросы)

8. Health check: статус последнего успешного обновления котировок

Сервис stateless — без базы данных. Все данные публикуются в Kafka.
```

**Ожидаемый результат:**
- [ ] Сервис стартует и подключается к Kafka
- [ ] По расписанию (или при ручном вызове) забирает данные из MOEX ISS
- [ ] Сообщения появляются в Kafka-топиках (проверить через kafka-console-consumer)
- [ ] Unit-тесты парсинга проходят
- [ ] Логи показывают статус сбора данных

---

## Фаза 3. Portfolio Service — ядро приложения

### Шаг 3.1 — CRUD сделок

**Что изучить:** Spring Data JPA, Entity mapping, DTO/Entity маппинг, валидация (@Valid), пагинация.

**Задача для агента:**
```
Создай Portfolio Service — начни с CRUD операций для сделок.

Контекст: docs/architecture/architecture-overview.md, разделы 3.3, 5.2

Реализуй:

1. Entities: Trade, PortfolioPosition (см. ER-диаграмму в architecture-overview)

2. Liquibase миграции: таблицы trades, portfolio_positions, import_history

3. DTOs:
   - TradeRequest (для создания/обновления)
   - TradeResponse
   - PortfolioPositionResponse
   - PortfolioSummaryResponse (общая стоимость, P&L, количество позиций)

4. Repository: TradeRepository, PortfolioPositionRepository

5. Service: TradeService
   - createTrade(userId, TradeRequest) → TradeResponse
     При создании: сохранить сделку + пересчитать PortfolioPosition для этого тикера
   - getTrades(userId, пагинация, фильтры) → Page<TradeResponse>
   - getTradeById(userId, tradeId) → TradeResponse
   - updateTrade(userId, tradeId, TradeRequest) → TradeResponse
     При обновлении: пересчитать PortfolioPosition
   - deleteTrade(userId, tradeId)
     При удалении: пересчитать PortfolioPosition (или удалить если нет больше сделок)

6. Service: PortfolioCalculationService
   - recalculatePosition(userId, ticker) — пересчёт одной позиции из всех сделок
   - recalculateAll(userId) — полный пересчёт всех позиций

7. Controller: TradeController (см. API endpoints в architecture-overview)

8. Controller: PortfolioController
   - GET /api/v1/portfolio/positions
   - GET /api/v1/portfolio/summary

9. Exception handling (ControllerAdvice): TradeNotFoundException, ValidationException

10. Получение userId из заголовка X-User-Id (устанавливается API Gateway)

11. application.yml, Dockerfile

12. Unit-тесты: TradeServiceTest, PortfolioCalculationServiceTest (минимум по 5 тестов)
    Тестовые сценарии: создание BUY, создание SELL, расчёт средневзвешенной цены, P&L

Kafka пока не подключаем — current_price будет null. Подключим на следующем шаге.
```

**Ожидаемый результат:**
- [ ] CRUD сделок работает через API
- [ ] При создании BUY-сделки — появляется/обновляется позиция
- [ ] При создании SELL-сделки — количество уменьшается
- [ ] Средневзвешенная цена рассчитывается корректно
- [ ] GET /positions возвращает текущие позиции
- [ ] Unit-тесты проходят

---

### Шаг 3.2 — Kafka Consumer для котировок

**Что изучить:** Spring Kafka, @KafkaListener, десериализация JSON, обновление данных из Kafka.

**Задача для агента:**
```
Добавь в Portfolio Service получение котировок из Kafka.

Контекст: docs/architecture/architecture-overview.md, разделы 4, 8.2

Реализуй:

1. Kafka Consumer для топика market-data.quotes:
   - При получении сообщения с новой ценой — обновить current_price, current_value, unrealized_pnl в portfolio_positions
   - Обновлять только для тикеров, которые есть в портфеле пользователя

2. Kafka Consumer для топика market-data.instruments:
   - Сохранять метаданные инструментов (название, сектор, тип) в локальную таблицу instruments (создать entity + миграцию)
   - Эти данные нужны для отображения названий и для диаграммы по секторам

3. Конфигурация Kafka в application.yml

4. Обновить PortfolioPositionResponse — добавить instrumentName, sector

5. Добавить API endpoint:
   GET /api/v1/portfolio/allocation — распределение по типам инструментов (для круговой диаграммы)
   GET /api/v1/portfolio/pnl — P&L по позициям (для столбчатой диаграммы)

6. Unit-тесты для Kafka consumer логики (с моками)
```

**Ожидаемый результат:**
- [ ] При появлении сообщения в Kafka — цены в portfolio_positions обновляются
- [ ] GET /positions возвращает позиции с актуальными ценами и P&L
- [ ] GET /allocation возвращает данные для круговой диаграммы
- [ ] GET /pnl возвращает данные для столбчатой диаграммы

---

### Шаг 3.3 — Импорт CSV

**Что изучить:** Apache Commons CSV (или OpenCSV), multipart file upload в Spring, обработка ошибок парсинга.

**Задача для агента:**
```
Добавь в Portfolio Service импорт сделок из CSV-файла.

Реализуй:

1. POST /api/v1/portfolio/trades/import — принимает multipart/form-data с CSV-файлом

2. CsvImportService:
   - Парсинг CSV (определение разделителя, кодировки)
   - Маппинг колонок CSV → TradeRequest
   - Для MVP: поддержка простого формата (дата, тикер, тип, количество, цена, комиссия)
   - Валидация каждой строки
   - Пропуск дубликатов (по дата + тикер + количество + цена)
   - Сохранение в trades с source=CSV_IMPORT
   - Запись в import_history

3. DTO: ImportResultResponse (imported, skipped, errors)

4. Обработка ошибок: файл не CSV, пустой файл, невалидные данные

5. Unit-тесты с тестовыми CSV-файлами (положить в src/test/resources)
```

**Ожидаемый результат:**
- [ ] POST /import с валидным CSV — создаёт сделки, возвращает статистику
- [ ] Дубликаты пропускаются
- [ ] Невалидные строки не ломают весь импорт
- [ ] Unit-тесты проходят

---

## Фаза 4. Planner Service

### Шаг 4.1 — Планировщик капитала

**Что изучить:** Формула сложного процента с регулярными пополнениями (FV = PV × (1+r)^n + PMT × ((1+r)^n - 1) / r).

**Задача для агента:**
```
Создай Planner Service — планировщик капитала.

Контекст: docs/architecture/architecture-overview.md, разделы 3.4, 5.3

Реализуй:

1. Entity: PlannerParams (id, userId, initialCapital, monthlySavings, expectedReturn, horizonYears)

2. Liquibase миграция

3. DTOs: PlannerParamsRequest, PlannerParamsResponse, ProjectionRequest, ProjectionResponse, YearlyDataPoint

4. Service: PlannerParamsService — CRUD для параметров (один набор на пользователя)

5. Service: ProjectionCalculationService
   - calculate(initialCapital, monthlySavings, annualReturn, horizonYears) → List<YearlyDataPoint>
   - YearlyDataPoint: {year, capitalStart, contributions, investmentReturn, capitalEnd}
   - Формула: помесячное начисление (monthlyRate = annualRate / 12)
   - Каждый месяц: capital = capital * (1 + monthlyRate) + monthlySavings

6. Controller: PlannerController
   - GET  /api/v1/planner/params
   - PUT  /api/v1/planner/params
   - POST /api/v1/planner/calculate — принимает параметры, возвращает массив точек
     (этот эндпоинт не требует сохранения — чистый расчёт, для ползунка на фронтенде)
   - GET  /api/v1/planner/projection — расчёт на основе сохранённых параметров

7. application.yml, Dockerfile

8. Unit-тесты: ProjectionCalculationServiceTest
   - Тест: 1 000 000₽ начальный, 0 пополнений, 10% годовых, 10 лет → ~2 593 742₽
   - Тест: 0 начальный, 100 000₽/мес, 10% годовых, 10 лет → ~20 484 504₽
   - Тест: горизонт 0 лет → начальный капитал без изменений
```

**Ожидаемый результат:**
- [ ] POST /calculate с параметрами — возвращает массив точек по годам
- [ ] Расчёты математически корректны (проверить вручную)
- [ ] PUT /params сохраняет, GET /params возвращает
- [ ] Unit-тесты проходят

---

## Фаза 5. Net Worth Service

### Шаг 5.1 — Чистая стоимость

**Задача для агента:**
```
Создай Net Worth Service — расчёт чистой стоимости.

Контекст: docs/architecture/architecture-overview.md, разделы 3.5, 5.4

Реализуй:

1. Entities: Asset, Liability, NetWorthSnapshot

2. Liquibase миграции

3. CRUD для активов и обязательств (контроллеры, сервисы, репозитории)

4. NetWorthCalculationService:
   - calculateNetWorth(userId) → NetWorthSummary
   - Агрегация: ручные активы + стоимость портфеля (REST-вызов к portfolio-service) - обязательства
   - REST-клиент к portfolio-service (WebClient или RestTemplate)

5. SnapshotService:
   - createSnapshot(userId) — создаёт снэпшот текущего Net Worth
   - getHistory(userId) → List<NetWorthSnapshot> — для графика

6. Контроллеры (см. API в architecture-overview)

7. application.yml, Dockerfile

8. Unit-тесты
```

**Ожидаемый результат:**
- [ ] CRUD активов и обязательств работает
- [ ] GET /summary возвращает Net Worth (с учётом портфеля через REST)
- [ ] Unit-тесты проходят

---

## Фаза 6. Frontend — Vue.js SPA

### Шаг 6.1 — Скелет приложения

**Что изучить:** Vue 3 Composition API, Vue Router, Pinia (state management), Axios, Tailwind CSS.

**Задача для агента:**
```
Создай Vue.js SPA — скелет приложения с навигацией и аутентификацией.

Технологии: Vue 3, TypeScript, Vite, Vue Router, Pinia, Axios, Tailwind CSS.

Реализуй:

1. Инициализация проекта (Vite + Vue + TypeScript)

2. Tailwind CSS настройка

3. Маршруты (Vue Router):
   /login — страница логина
   /register — страница регистрации
   / — Dashboard (защищённый)
   /portfolio — Портфель (защищённый)
   /planner — Планировщик (защищённый)
   /networth — Чистая стоимость (защищённый)

4. Layout:
   - Sidebar навигация (Dashboard, Portfolio, Planner, Net Worth)
   - Header с именем пользователя и кнопкой Logout
   - Тёмная тема (по умолчанию)

5. Auth:
   - Pinia store для аутентификации (authStore)
   - Хранение access token в памяти (НЕ localStorage)
   - Axios interceptor: автоматическое добавление Authorization header
   - Axios interceptor: при 401 — попытка refresh, при неудаче — redirect на /login
   - Navigation guard: защита маршрутов для неаутентифицированных

6. API-клиент:
   - api/auth.ts — register, login, refresh, me
   - Базовый URL через VITE_API_URL environment variable

7. Страницы-заглушки для Dashboard, Portfolio, Planner, Net Worth (просто заголовок)

8. Dockerfile (multi-stage: npm build → nginx для раздачи статики)

9. Vite proxy config: /api → http://localhost:8080 (для dev-режима)
```

**Ожидаемый результат:**
- [ ] `npm run dev` запускает dev-сервер
- [ ] Регистрация и логин работают (через API Gateway → Auth Service)
- [ ] После логина — попадаем на Dashboard
- [ ] Навигация между страницами работает
- [ ] Без логина — редирект на /login
- [ ] Тёмная тема, sidebar, адаптивный layout

---

### Шаг 6.2 — Страница Portfolio

**Задача для агента:**
```
Реализуй страницу Portfolio во Vue.js SPA.

Реализуй:

1. Таблица позиций:
   - Колонки: Тикер, Название, Тип, Кол-во, Средняя цена, Текущая цена, Стоимость, P&L (₽), P&L (%)
   - Цветовая индикация P&L (зелёный/красный)
   - Сортировка по колонкам
   - Итоговая строка (общая стоимость, общий P&L)

2. Круговая диаграмма распределения по типам (Chart.js или ECharts)

3. Столбчатая диаграмма P&L по позициям

4. Форма добавления сделки (модальное окно):
   - Поля: тикер, тип (BUY/SELL), количество, цена, дата, комментарий
   - Валидация на фронтенде
   - Отправка на POST /api/v1/portfolio/trades

5. Кнопка импорта CSV (модальное окно с file upload)

6. API-клиенты:
   - api/portfolio.ts — getTrades, createTrade, getPositions, getSummary, getAllocation, getPnl, importCsv

7. Pinia store: portfolioStore
```

**Ожидаемый результат:**
- [ ] Таблица позиций отображает данные из API
- [ ] Диаграммы рендерятся корректно
- [ ] Форма добавления сделки работает (создаёт сделку, обновляет таблицу)
- [ ] Импорт CSV работает

---

### Шаг 6.3 — Страница Planner

**Задача для агента:**
```
Реализуй страницу Planner (Планировщик капитала) во Vue.js SPA.

Реализуй:

1. Форма ввода параметров:
   - Начальный капитал (number input)
   - Ежемесячные сбережения (number input)
   - Ожидаемая доходность (ползунок/slider, диапазон 1–30%, шаг 0.5%)
   - Горизонт (ползунок, 1–30 лет)

2. Линейный график роста капитала (Chart.js или ECharts):
   - Ось X: годы
   - Ось Y: капитал (₽)
   - Одна линия, перестраивается при изменении любого параметра
   - Debounce на перерисовку (300ms)

3. Таблица по годам под графиком:
   - Год, Капитал на начало, Взносы за год, Доход от инвестиций, Капитал на конец

4. Кнопка "Сохранить параметры" — PUT /api/v1/planner/params
5. При загрузке страницы — GET /api/v1/planner/params (если есть сохранённые)

6. API-клиент: api/planner.ts
7. Pinia store: plannerStore
```

**Ожидаемый результат:**
- [ ] При движении ползунка доходности — график перестраивается в реальном времени
- [ ] Таблица по годам обновляется синхронно с графиком
- [ ] Сохранение и загрузка параметров работают

---

### Шаг 6.4 — Страница Net Worth и Dashboard

**Задача для агента:**
```
Реализуй страницы Net Worth и Dashboard.

Net Worth:
1. Главное число — текущий Net Worth (крупно, по центру)
2. Два списка: Активы и Обязательства (с возможностью добавления/редактирования/удаления)
3. Итоги: сумма активов, сумма обязательств, Net Worth
4. Линейный график динамики Net Worth по месяцам (из снэпшотов)

Dashboard (главная):
1. Виджет Net Worth (число + изменение)
2. Виджет Портфель (общая стоимость + дневное изменение)
3. Виджет Прогноз ("через 10 лет: ~X ₽" — из Planner)
4. Навигационные карточки к модулям

API-клиенты: api/networth.ts
Pinia stores: networthStore
```

**Ожидаемый результат:**
- [ ] Dashboard показывает сводку из всех модулей
- [ ] Net Worth CRUD работает
- [ ] График динамики отображается

---

## Фаза 7. Интеграция и Docker

### Шаг 7.1 — Полный Docker Compose

**Задача для агента:**
```
Обнови docker-compose.yml — добавь все микросервисы и фронтенд.

1. Добавь контейнеры для всех 6 сервисов (сборка из Dockerfile каждого)
2. Добавь сборку фронтенда (nginx с статикой)
3. Обнови nginx.conf:
   - / → SPA (фронтенд)
   - /api/* → api-gateway:8080
4. Добавь healthcheck для каждого сервиса
5. Настрой depends_on с condition: service_healthy
6. Обнови prometheus.yml — добавь все сервисы как targets

Убедись что docker compose up -d поднимает всю систему и она работает.
```

**Ожидаемый результат:**
- [ ] `docker compose up -d` поднимает все 15 контейнеров
- [ ] Приложение доступно на localhost (через nginx)
- [ ] Регистрация → логин → работа с портфелем — полный flow
- [ ] Prometheus собирает метрики со всех сервисов
- [ ] Grafana показывает базовый дашборд

---

### Шаг 7.2 — GitHub Actions (учебный)

**Задача для агента:**
```
Создай GitHub Actions workflow (.github/workflows/build.yml).

Требования:
- Триггер: workflow_dispatch (только ручной запуск)
- Jobs:
  1. Build & Test Backend (каждый сервис):
     - Checkout
     - Setup Java 21
     - Gradle build + test
     - Upload test results
  2. Build Frontend:
     - Checkout
     - Setup Node.js
     - npm install + build + lint
  3. Docker Build (опционально):
     - Build Docker images для всех сервисов (без push)

Не должен запускаться при push или PR — только вручную.
```

**Ожидаемый результат:**
- [ ] Файл .github/workflows/build.yml создан
- [ ] При пуше в GitHub — ничего не запускается
- [ ] При ручном запуске через GitHub UI — билд проходит

---

## Фаза 8. Полировка и документация

### Шаг 8.1 — README и документация запуска

**Задача для агента:**
```
Обнови README.md проекта.

Включи:
1. Описание проекта (что это, зачем)
2. Архитектурная диаграмма (Mermaid — упрощённая)
3. Технологический стек (таблица)
4. Как запустить:
   - Предварительные требования (Docker, Java 21, Node.js)
   - Быстрый старт: docker compose up -d
   - Доступ: localhost (приложение), localhost:3000 (Grafana)
5. Как запустить для разработки (каждый сервис отдельно)
6. Структура проекта (дерево)
7. API документация (ссылка на Swagger UI)
8. Лицензия (MIT)

Также создай docs/guides/local-setup.md с подробной инструкцией по локальной разработке.
```

---

## Сводная таблица шагов (обновлённая — с аналитикой)

| Фаза | Шаг | Название | Тип | Зависимости | Сложность |
|------|-----|----------|-----|-------------|-----------|
| 0 | 0.1 | Структура репозитория | DEV | — | Низкая |
| 0 | 0.2 | Docker Compose (инфра) | DEV | 0.1 | Средняя |
| 1 | 1.0 | **Аналитика: Auth** (User Stories + API Spec) | BA/SA | — | Средняя |
| 1 | 1.1 | Auth Service | DEV | 0.2, 1.0 | Высокая |
| 1 | 1.2 | API Gateway | DEV | 1.1 | Средняя |
| 2 | 2.0 | **Аналитика: Market Data** (интеграционная спецификация) | SA | — | Средняя |
| 2 | 2.1 | Market Data Service | DEV | 0.2, 2.0 | Высокая |
| 3 | 3.0 | **Аналитика: Portfolio** (User Stories + бизнес-правила + API Spec) | BA/SA | — | Высокая |
| 3 | 3.1 | Portfolio Service (CRUD) | DEV | 1.2, 3.0 | Высокая |
| 3 | 3.2 | Portfolio + Kafka | DEV | 2.1, 3.1 | Средняя |
| 3 | 3.3 | Portfolio + CSV Import | DEV | 3.1 | Средняя |
| 4 | 4.0 | **Аналитика: Planner** (User Stories + формулы) | BA/SA | — | Средняя |
| 4 | 4.1 | Planner Service | DEV | 1.2, 4.0 | Средняя |
| 5 | 5.0 | **Аналитика: Net Worth** (User Stories + API Spec) | BA/SA | — | Средняя |
| 5 | 5.1 | Net Worth Service | DEV | 1.2, 3.1, 5.0 | Средняя |
| 6 | 6.1 | Frontend: скелет + auth | DEV | 1.1, 1.2 | Высокая |
| 6 | 6.2 | Frontend: Portfolio | DEV | 3.1, 3.2 | Высокая |
| 6 | 6.3 | Frontend: Planner | DEV | 4.1 | Средняя |
| 6 | 6.4 | Frontend: NetWorth + Dashboard | DEV | 5.1 | Средняя |
| 7 | 7.1 | Полный Docker Compose | DEV | Все сервисы | Средняя |
| 7 | 7.2 | GitHub Actions | DEV | 7.1 | Низкая |
| 8 | 8.1 | README и документация | DOC | 7.1 | Низкая |

**Итого: 22 шага** (17 DEV + 4 BA/SA + 1 DOC).

Аналитические шаги (*.0) создаются **здесь, в чате** — я подготовлю документы, ты ревьюишь и сохраняешь в `docs/analytics/`. Шаги DEV выполняются агентом.

---

## Порядок работы с агентом

### Перед каждым шагом:
1. Прочитай раздел «Что изучить» — пойми, что будет делать агент
2. Убедись что предыдущий шаг завершён и закоммичен

### Во время работы:
1. Передай промпт агенту
2. Дождись завершения
3. Проверь результат по чеклисту
4. Если что-то не работает — попроси агента исправить (конкретно указывая проблему)

### После каждого шага:
1. Запусти тесты: `./gradlew test` (для backend) или `npm run test` (для frontend)
2. Если всё ок — `git add . && git commit -m "feat: описание"`
3. Переходи к следующему шагу

---

*Документ подготовлен: март 2026.*
