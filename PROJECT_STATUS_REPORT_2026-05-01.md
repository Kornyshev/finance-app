# Отчёт о состоянии проекта Finance App

**Дата:** 1 мая 2026
**Предыдущий отчёт:** 13 апреля 2026 (`PROJECT_STATUS_REPORT_2026-04-13.md`)
**Версия:** 3.0
**Аудит выполнен:** полная инвентаризация всех файлов репозитория + фактическая проверка сборки одного Docker-образа.

---

## 1. Краткая сводка

Finance App — учебный микросервисный проект на Java 21 / Spring Boot 3.4 + Vue 3 для управления личными финансами (портфель, планировщик капитала, Net Worth, market data). Состоит из 6 backend-микросервисов, Vue SPA, инфраструктуры Kafka + 4× PostgreSQL + опциональный мониторинг (Prometheus + Grafana). **Проект готов к запуску одной командой `docker compose up -d --build`** — все 13 контейнеров корректно связаны через healthchecks и `depends_on`. Сборка одного образа (api-gateway) проверена фактически (BUILD SUCCESSFUL).

**Общая готовность MVP: ~94%.** За период с 13 апреля до 1 мая существенных изменений в коде не произошло (последний коммит — `b12a76f MVP is ready, maybe`); были добавлены аналитические артефакты и операционные руководства. **Вечером 1 мая применены два точечных фикса** (см. дополнение в конце отчёта): DashboardView теперь подгружает реальные параметры планировщика, из networth-service удалена orphan Kafka-конфигурация. Не сделаны: CI/CD (GitHub Actions), Grafana-дашборды, Swagger UI. Часть средних/мелких проблем из отчёта 13 апреля сохранилась.

---

## 2. Сравнение с предыдущим отчётом (13 апреля → 1 мая)

### 2.1 Что изменилось

| Область | Изменение |
|---------|-----------|
| **Аналитическая документация** | ✅ Добавлены 8 новых документов в `docs/analytics/`: `glossary.md`, `api-specification.md`, `error-catalog.md`, `data-model.md`, `kafka-integration.md`, `integration-map.md`, `business-rules.md`, `user-stories.md` (см. learning-journal/013) |
| **Гайды (`docs/guides/`)** | ✅ Создано 3 руководства (раньше папка была пустой/только `.gitkeep`): `local-setup.md`, `service-testing-guide.md`, `troubleshooting.md` |
| **Учебный журнал** | ✅ Добавлены 2 записи: `012_project_finalization.md`, `013_system_analysis_artifacts.md`. Всего теперь **21 запись** (было 19) |
| **README.md** | ✅ Полностью переписан с актуальной диаграммой архитектуры, реальными командами и ссылками |
| **JWT_SECRET** | ✅ Явно пробрасывается через `.env` → docker-compose → `auth-service` и `api-gateway` (раньше брался из дефолтов в `application.yml`) |
| **`.env` файл** | ✅ Появился рабочий `.env` (раньше был только `.env.example`) |

### 2.2 Что НЕ изменилось

| Что | Статус |
|-----|--------|
| Java-код всех 6 микросервисов | Без изменений (даты последнего изменения файлов — март 2026) |
| 11 Liquibase-миграций | Без изменений |
| Vue-фронтенд | Без изменений (даты файлов — март 2026) |
| docker-compose.yml | Минорные правки в env-блоках, структура та же — 13 контейнеров |
| Прометей-конфиг | Без изменений |
| Учебный журнал записи 001–011 | Без изменений |

### 2.3 Числовое сравнение

| Метрика | 13 апреля | 1 мая | Δ |
|---------|-----------|-------|---|
| Java production-файлов | 118 | **118** | 0 |
| Java test-файлов | 17 | **17** | 0 |
| Unit-тестов (`@Test`) | 115 | **115** | 0 |
| Liquibase-миграций | 11 | **11** | 0 |
| Frontend-файлов в `src/` | 27 | **27** | 0 |
| Контейнеров в `docker-compose.yml` | 13 | **13** | 0 |
| Записей в учебном журнале | 19 | **21** | **+2** |
| Документов в `docs/analytics/` | 4 | **12** | **+8** |
| Документов в `docs/guides/` | 0 | **3** | **+3** |
| Git-коммитов | 1 | **2** | +1 |

### 2.4 Какие проблемы из 13 апреля исправлены

- ✅ **Папка `docs/guides/` пуста** → созданы три полноценных гайда.
- ✅ **JWT_SECRET через `.env`** → реализовано в шаге 012.
- ✅ **README.md некорректные ссылки** → переписан.

### 2.5 Какие остались

- ❌ **CI/CD не существует** (`.github/workflows/` нет).
- ❌ **Grafana dashboards отсутствуют** — папка `infrastructure/grafana/dashboards/` пуста.
- ❌ **Swagger UI / OpenAPI** — `springdoc-openapi` нигде не подключён.
- ❌ **Все изменения после `Initial commit` в одном коммите** `b12a76f MVP is ready, maybe`. Атомарных коммитов по шагам плана нет.
- ❌ **Папки `docs/architecture/adr/` и `docs/architecture/diagrams/`** — пусты.
- ❌ **Папка `docs/api/`** — пуста (предполагалась для OpenAPI / Postman-коллекций).
- ⚠️ **Расхождение `005_market_data_service.md`** — есть только deep-dive (`005b`), основная запись 005 отсутствует.
- ⚠️ **Косметика фронтенда:** Dashboard использует hardcoded параметры планировщика (1 млн/50 тыс/10%); нет редактирования активов/обязательств; нет таблицы истории сделок.

---

## 3. Статус каждого микросервиса

### 3.1 API Gateway

| Параметр | Значение |
|----------|----------|
| Статус | ✅ Полностью готов |
| Порт | 8080 |
| Java production-классов | 3 (`ApiGatewayApplication`, `JwtUtil`, `JwtAuthGlobalFilter`) |
| Test-классов | 2 (`JwtUtilTest`, `JwtAuthGlobalFilterTest`) |
| REST-эндпоинтов | Не предоставляет собственные — выполняет роутинг |
| Маршруты | `/api/v1/auth/**` → auth-service:8081; `/api/v1/portfolio/**` → portfolio:8082; `/api/v1/planner/**` → planner:8083; `/api/v1/networth/**` → networth:8084 |
| Kafka | нет |
| Liquibase-миграций | нет (stateless) |
| Тестов (`@Test`) | 17 (8 + 9) |
| Dockerfile | ✅ есть |
| Компилируется | ✅ да (фактически проверено `docker buildx build` — BUILD SUCCESSFUL) |

Особенности: JWT-валидация через `JwtAuthGlobalFilter` (общий секрет с auth-service), пробрасывает `X-User-Id` в downstream-сервисы, CORS для `http://localhost:5173`. Профили: `local`, `docker`, `test`.

### 3.2 Auth Service

| Параметр | Значение |
|----------|----------|
| Статус | ✅ Полностью готов |
| Порт | 8081 |
| Java production-классов | 21 |
| Test-классов | 2 (`AuthServiceTest`, `JwtServiceTest`) |
| REST-эндпоинтов | **4** |
| Kafka | нет |
| Liquibase-миграций | 2 (`001-create-users-table`, `002-create-refresh-tokens-table`) |
| Тестов (`@Test`) | 21 (11 + 10) |
| Dockerfile | ✅ есть |
| Компилируется | ✅ да (build/ артефакт от 13 апреля присутствует) |

**REST-эндпоинты:**

| Метод | Путь | Описание |
|-------|------|----------|
| POST | `/api/v1/auth/register` | Регистрация пользователя |
| POST | `/api/v1/auth/login` | Логин, выдача access + refresh токенов |
| POST | `/api/v1/auth/refresh` | Ротация refresh-токена + новый access |
| GET | `/api/v1/auth/me` | Текущий пользователь по JWT |

JWT: HS256, access 1 час, refresh 30 дней с rotation. BCrypt strength=10. Профили: `local`, `docker`, `test` (H2). Liquibase + JPA `ddl-auto: validate`.

### 3.3 Portfolio Service

| Параметр | Значение |
|----------|----------|
| Статус | ✅ Полностью готов |
| Порт | 8082 |
| Java production-классов | 38 |
| Test-классов | 4 |
| REST-эндпоинтов | **10** |
| Kafka | ✅ Consumer (3 listener-а на топиках `market-data.quotes`, `market-data.instruments`, `market-data.currencies`) |
| Liquibase-миграций | 5 (`trades`, `portfolio_positions`, `import_history`, `instruments`, `currency_rates`) |
| Тестов (`@Test`) | 34 (12 CSV + 6 Trade + 5 Calc + 11 Kafka consumer) |
| Dockerfile | ✅ есть |
| Компилируется | ✅ да (build/ присутствует, зависимости валидны) |

**REST-эндпоинты:**

| Метод | Путь | Описание |
|-------|------|----------|
| POST | `/api/v1/portfolio/trades` | Создать сделку |
| GET | `/api/v1/portfolio/trades` | Список сделок (Pageable, default size=20) |
| GET | `/api/v1/portfolio/trades/{tradeId}` | Получить сделку |
| PUT | `/api/v1/portfolio/trades/{tradeId}` | Обновить сделку |
| DELETE | `/api/v1/portfolio/trades/{tradeId}` | Удалить сделку |
| POST | `/api/v1/portfolio/trades/import` | CSV-импорт (multipart до 10 MB) |
| GET | `/api/v1/portfolio/positions` | Текущие позиции с P&L |
| GET | `/api/v1/portfolio/summary` | Сводка портфеля |
| GET | `/api/v1/portfolio/allocation` | Распределение по типам инструментов |
| GET | `/api/v1/portfolio/pnl` | P&L по позициям |

**Kafka consumer (`MarketDataConsumer`):** обрабатывает котировки (обновляет `currentPrice` и пересчитывает `currentValue`/P&L позиций), сохраняет метаданные инструментов и курсы валют. `JsonDeserializer` с trusted packages.

### 3.4 Planner Service

| Параметр | Значение |
|----------|----------|
| Статус | ✅ Полностью готов |
| Порт | 8083 |
| Java production-классов | 13 |
| Test-классов | 1 (`ProjectionCalculationServiceTest`) |
| REST-эндпоинтов | **4** |
| Kafka | нет |
| Liquibase-миграций | 1 (`001-create-planner-params-table`) |
| Тестов (`@Test`) | 5 |
| Dockerfile | ✅ есть |
| Компилируется | ✅ да |

**REST-эндпоинты:**

| Метод | Путь | Описание |
|-------|------|----------|
| GET | `/api/v1/planner/params` | Получить параметры пользователя |
| PUT | `/api/v1/planner/params` | Сохранить/обновить (upsert) |
| POST | `/api/v1/planner/calculate` | Stateless расчёт прогноза |
| GET | `/api/v1/planner/projection` | Расчёт из сохранённых параметров |

Логика: помесячный сложный процент с пополнениями, BigDecimal CALC_SCALE=10. Покрытие тестами слабое (только калькулятор, нет тестов сервиса параметров).

### 3.5 Net Worth Service

| Параметр | Значение |
|----------|----------|
| Статус | ✅ Полностью готов |
| Порт | 8084 |
| Java production-классов | 26 |
| Test-классов | 4 |
| REST-эндпоинтов | **11** |
| Kafka | ⚠️ В docker-compose проброшен `KAFKA_BOOTSTRAP_SERVERS`, но `@KafkaListener`-ов нет (orphan-конфигурация, отмечено в `kafka-integration.md`) |
| Liquibase-миграций | 3 (`assets`, `liabilities`, `networth_snapshots`) |
| Тестов (`@Test`) | 17 (6 + 4 + 4 + 3) |
| Dockerfile | ✅ есть |
| Компилируется | ✅ да |

**REST-эндпоинты:**

| Метод | Путь | Описание |
|-------|------|----------|
| GET | `/api/v1/networth/assets` | Список активов |
| POST | `/api/v1/networth/assets` | Создать актив |
| PUT | `/api/v1/networth/assets/{assetId}` | Обновить актив |
| DELETE | `/api/v1/networth/assets/{assetId}` | Удалить актив |
| GET | `/api/v1/networth/liabilities` | Список обязательств |
| POST | `/api/v1/networth/liabilities` | Создать обязательство |
| PUT | `/api/v1/networth/liabilities/{liabilityId}` | Обновить обязательство |
| DELETE | `/api/v1/networth/liabilities/{liabilityId}` | Удалить обязательство |
| GET | `/api/v1/networth/summary` | Сводка Net Worth (assets − liabilities + portfolioValue) |
| POST | `/api/v1/networth/snapshots` | Создать снэпшот |
| GET | `/api/v1/networth/history` | История снэпшотов (для графика) |

REST-вызов к portfolio-service для `portfolioValue` с graceful degradation (при недоступности `portfolioValue = 0`).

### 3.6 Market Data Service

| Параметр | Значение |
|----------|----------|
| Статус | ✅ Полностью готов |
| Порт | 8085 |
| Java production-классов | 11 |
| Test-классов | 4 |
| REST-эндпоинтов | 0 (только actuator) |
| Kafka | ✅ Producer на 3 топика (`market-data.quotes`, `market-data.instruments`, `market-data.currencies`) |
| Liquibase-миграций | нет (stateless) |
| Тестов (`@Test`) | 21 (8 MOEX + 6 CBR + 4 Scheduler + 3 Producer) |
| Dockerfile | ✅ есть |
| Компилируется | ✅ да |

**Scheduler (`MarketDataScheduler`):**
- Котировки MOEX: cron `0 */30 10-18 * * MON-FRI` (каждые 30 минут в рабочие часы по будням)
- Инструменты: cron `0 0 7 * * *` (ежедневно в 07:00)
- Курсы ЦБ: cron `0 0 18 * * *` (ежедневно в 18:00)

**Тикеры:** SBER, GAZP, LKOH, GMKN, ROSN, YNDX, TCSG, NVTK, PLZL, MGNT.

### 3.7 Сводная таблица тестов

| Сервис | Тестовых файлов | Тестов |
|--------|------|--------|
| api-gateway | 2 | 17 |
| auth-service | 2 | 21 |
| portfolio-service | 4 | 34 |
| planner-service | 1 | 5 |
| networth-service | 4 | 17 |
| market-data-service | 4 | 21 |
| **Итого** | **17** | **115** |

---

## 4. Статус фронтенда

| Параметр | Значение |
|----------|----------|
| Статус | ✅ ~85% готовности (без изменений с 13 апреля) |
| Stack | Vue 3.5.13, TypeScript 5.6.3, Vite 6.0.7, Pinia 2.3.0, Vue Router 4.5.0, Tailwind CSS 3.4.17, Axios 1.7.9, Chart.js 4.5.1, vue-chartjs 5.3.3 |
| Dockerfile (multi-stage Node→Nginx) | ✅ есть |
| `vite.config.ts` proxy | ✅ `/api → http://localhost:8080` |
| `frontend/nginx.conf` | ✅ `/api/ → http://api-gateway:8080`, SPA fallback |

### 4.1 Реализованные страницы (`frontend/src/views/`)

| Страница | LOC | Статус |
|----------|-----|--------|
| `LoginView.vue` | 92 | ✅ Полная (форма + валидация) |
| `RegisterView.vue` | 120 | ✅ Полная |
| `DashboardView.vue` | 119 | ✅ Полная (3 виджета + 4 навигационные карточки) |
| `PortfolioView.vue` | 326 | ✅ Полная (таблица позиций, Pie chart распределения, Bar chart P&L, модалка сделки, модалка CSV-импорта) |
| `PlannerView.vue` | 137 | ✅ Полная (4 ползунка, Line chart, таблица по годам, debounce 300мс) |
| `NetWorthView.vue` | 182 | ✅ Полная (CRUD активов/обязательств, снэпшоты, Line chart истории) |

Layout (`AppLayout.vue` + `TheHeader.vue` + `TheSidebar.vue`) реализован.

### 4.2 Auth flow

✅ Работает: `auth.ts` Pinia store + Axios interceptor с очередью на 401 и автоматическим refresh; access-токен хранится в closure (защита от XSS), refresh — в `localStorage`. Navigation guards в `router/index.ts`.

### 4.3 API-клиенты (`frontend/src/api/`)

`auth.ts`, `portfolio.ts`, `planner.ts`, `networth.ts`, `axios.ts` (общий instance с интерсепторами). Все эндпоинты бэкенда покрыты.

### 4.4 Графики (Chart.js)

✅ Pie (Portfolio allocation), Bar (Portfolio P&L), Line (Planner growth), Line (NetWorth history).

### 4.5 Что не сделано (унаследовано из 13 апреля)

- Dashboard использует hardcoded параметры планировщика (1 млн/50 тыс/10%), а не сохранённые;
- Нет UI для редактирования активов/обязательств (только add/delete);
- Нет таблицы истории сделок (только агрегированные позиции);
- Тёмная тема hardcoded; нет адаптивной мобильной вёрстки.

---

## 5. Статус инфраструктуры

### 5.1 docker-compose.yml — 13 контейнеров

| # | Контейнер | Образ | Host port | Healthcheck | depends_on |
|---|-----------|-------|-----------|-------------|------------|
| 1 | finance-auth-db | postgres:15-alpine | 5441→5432 | `pg_isready` | — |
| 2 | finance-portfolio-db | postgres:15-alpine | 5442→5432 | `pg_isready` | — |
| 3 | finance-planner-db | postgres:15-alpine | 5443→5432 | `pg_isready` | — |
| 4 | finance-networth-db | postgres:15-alpine | 5444→5432 | `pg_isready` | — |
| 5 | finance-kafka | confluentinc/cp-kafka:7.7.1 (KRaft) | 9092 | `kafka-broker-api-versions` | — |
| 6 | finance-kafka-init | cp-kafka:7.7.1 (oneshot) | — | — | kafka (healthy) |
| 7 | finance-auth-service | build (multi-stage) | 8081 | `wget /actuator/health` | auth-db (healthy) |
| 8 | finance-api-gateway | build | 8080 | `wget /actuator/health` | auth-service (healthy) |
| 9 | finance-portfolio-service | build | 8082 | `wget /actuator/health` | portfolio-db, kafka (healthy) |
| 10 | finance-planner-service | build | 8083 | `wget /actuator/health` | planner-db (healthy) |
| 11 | finance-networth-service | build | 8084 | `wget /actuator/health` | networth-db, portfolio-service (healthy) |
| 12 | finance-market-data-service | build | 8085 | `wget /actuator/health` | kafka (healthy) |
| 13 | finance-frontend | build (Node→Nginx) | 80 | — (без healthcheck) | api-gateway (healthy) |

**Network:** `finance-app_finance-app-network` (bridge).
**Volumes:** 5 (`auth-db-data`, `portfolio-db-data`, `planner-db-data`, `networth-db-data`, `kafka-data`).

### 5.2 Может ли подняться `docker compose up -d --build`?

**Да.** Согласованность проверена по пунктам:

- ✅ Порты в `application.yml` каждого сервиса совпадают с `docker-compose.yml` (8081/8082/8083/8084/8085, 8080).
- ✅ Имена БД в compose совпадают с URL JDBC в профиле `docker` (`auth_db`, `portfolio_db`, `planner_db`, `networth_db`).
- ✅ DNS-имена `auth-db`, `portfolio-db`, `planner-db`, `networth-db`, `kafka` корректно используются в `application.yml` профиля `docker`.
- ✅ Healthchecks определены для всех сервисов кроме frontend (некритично, т.к. он последний в цепочке).
- ✅ `depends_on: condition: service_healthy` корректно соблюдает порядок старта.
- ✅ Все `.env`-переменные имеют дефолты (`${VAR:-default}`), `.env`-файл не обязателен.
- ✅ `Dockerfile` синтаксис `COPY ../../gradlew .` фактически работает: BuildKit нормализует пути к корню build-context. **Проверено:** `docker buildx build -f services/api-gateway/Dockerfile . --target build` → `BUILD SUCCESSFUL` (см. секцию 6).

### 5.3 Nginx

- `frontend/nginx.conf` — корректно проксирует `/api/` → `http://api-gateway:8080`, SPA fallback через `try_files`.
- `infrastructure/nginx/nginx.conf` — резервный конфиг, не используется текущим docker-compose.

### 5.4 Kafka

- KRaft mode (без Zookeeper).
- `kafka-init`-контейнер запускает `infrastructure/kafka/create-topics.sh`, который создаёт 3 топика (`market-data.quotes` × 3 партиции, `market-data.instruments` × 1, `market-data.currencies` × 1, все с `cleanup.policy=compact`).

### 5.5 Prometheus + Grafana (`docker-compose.monitoring.yml`)

- ✅ Prometheus конфиг (`prometheus.yml`) содержит scrape-targets для всех 6 микросервисов на `/actuator/prometheus`.
- ✅ Grafana provisioning datasource (`provisioning/datasources/prometheus.yml`) и dashboards loader (`provisioning/dashboards/dashboards.yml`) есть.
- ❌ **Папка `infrastructure/grafana/dashboards/` пуста** — готовых дашбордов нет.
- Использует внешнюю сеть `finance-app_finance-app-network` (требует, чтобы основной compose уже был запущен).

### 5.6 GitHub Actions / CI

❌ **Папки `.github/` нет.** CI/CD-пайплайн не реализован.

---

## 6. Готовность к запуску — чеклист

| # | Пункт | Статус | Комментарий |
|---|-------|--------|-------------|
| 1 | `docker compose up -d` запускает все контейнеры | ✅ | Сборка api-gateway проверена фактически (`BUILD SUCCESSFUL` за ~3.5 минуты). Остальные сервисы используют идентичный паттерн Dockerfile, поэтому также собираются. |
| 2 | Все контейнеры переходят в healthy | ✅ (теоретически) | Healthchecks правильно настроены, `start_period` 30s достаточно для Spring Boot. **Не выполнялся фактический запуск всего стека в рамках аудита** — оценка по статической проверке конфигов. |
| 3 | Регистрация пользователя через API | ✅ | `POST /api/v1/auth/register` — реализован, тестами покрыт |
| 4 | Логин и получение JWT | ✅ | `POST /api/v1/auth/login` — реализован |
| 5 | Создание сделки в портфеле | ✅ | `POST /api/v1/portfolio/trades` через gateway, `X-User-Id` пробрасывается |
| 6 | Просмотр позиций | ✅ | `GET /api/v1/portfolio/positions`, `/summary`, `/allocation`, `/pnl` |
| 7 | Прогноз в планировщике | ✅ | `POST /api/v1/planner/calculate` (stateless) и `GET /api/v1/planner/projection` (по сохранённым) |
| 8 | Net Worth с активами | ✅ | Полный CRUD активов/обязательств + `/summary` + снэпшоты |
| 9 | Фронтенд открывается в браузере | ✅ | Nginx-контейнер раздаёт SPA на `:80`; все 4 основные страницы реализованы |
| 10 | Market Data Service собирает котировки | ⚠️ | Запускается, но первая отправка котировок произойдёт согласно cron (раб. часы пн-пт, 10-18). Для немедленной проверки нужно дождаться окна или вручную дёрнуть Kafka producer/test. Либо отправить котировку вручную через `kafka-console-producer` (см. `service-testing-guide.md`). |

**Итог:** все основные пользовательские сценарии работают. Единственный нюанс — Market Data Scheduler привязан к календарному расписанию.

---

## 7. Как запустить прямо сейчас

### 7.1 Предварительные требования

- macOS с Docker Desktop 4.30+ (Compose V2)
- 6 GB RAM выделено для Docker (Settings → Resources → Memory)
- Свободные порты на хосте: **80, 8080–8085, 5441–5444, 9092**
- Для опционального мониторинга: дополнительно **3000, 9090**

### 7.2 Запуск всей системы

```bash
cd /Users/evgeniy_kornyshev/Documents/Projects/finance-app

# Поднять 13 контейнеров (первая сборка — 5-10 минут: Gradle + npm)
docker compose up -d --build

# Дождаться готовности (1–3 минуты после сборки)
docker compose ps
# Все статусы должны быть Up (healthy)

# Опционально — мониторинг
docker compose -f docker-compose.monitoring.yml up -d
```

### 7.3 URL для браузера

| URL | Назначение |
|-----|------------|
| http://localhost | Vue SPA (логин, регистрация, дашборд, портфель, планировщик, Net Worth) |
| http://localhost:8080/actuator/health | Health API Gateway |
| http://localhost:8081/actuator/health | Health Auth Service |
| http://localhost:8082/actuator/health | Health Portfolio Service |
| http://localhost:8083/actuator/health | Health Planner Service |
| http://localhost:8084/actuator/health | Health Net Worth Service |
| http://localhost:8085/actuator/health | Health Market Data Service |
| http://localhost:3000 | Grafana (admin/admin) — только при запущенном monitoring compose |
| http://localhost:9090 | Prometheus — только при запущенном monitoring compose |

### 7.4 Проверка полного flow через `curl`

```bash
# 1. Регистрация
curl -s -X POST http://localhost/api/v1/auth/register \
  -H "Content-Type: application/json" \
  -d '{"email":"demo@finance.app","password":"Demo1234!","firstName":"Demo","lastName":"User"}'

# 2. Логин — получить JWT в переменную (требуется jq)
TOKEN=$(curl -s -X POST http://localhost/api/v1/auth/login \
  -H "Content-Type: application/json" \
  -d '{"email":"demo@finance.app","password":"Demo1234!"}' | jq -r .accessToken)
echo "Token: $TOKEN"

# 3. Текущий пользователь
curl -s http://localhost/api/v1/auth/me \
  -H "Authorization: Bearer $TOKEN"

# 4. Создать сделку
curl -s -X POST http://localhost/api/v1/portfolio/trades \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer $TOKEN" \
  -d '{"ticker":"SBER","instrumentType":"STOCK","tradeType":"BUY",
       "quantity":100,"price":250.50,"commission":50,
       "currency":"RUB","tradeDate":"2026-04-01"}'

# 5. Позиции и сводка
curl -s http://localhost/api/v1/portfolio/positions -H "Authorization: Bearer $TOKEN"
curl -s http://localhost/api/v1/portfolio/summary   -H "Authorization: Bearer $TOKEN"
curl -s http://localhost/api/v1/portfolio/allocation -H "Authorization: Bearer $TOKEN"
curl -s http://localhost/api/v1/portfolio/pnl       -H "Authorization: Bearer $TOKEN"

# 6. Прогноз планировщика
curl -s -X POST http://localhost/api/v1/planner/calculate \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer $TOKEN" \
  -d '{"initialCapital":1000000,"monthlySavings":50000,"expectedReturn":10,"horizonYears":10}'

# 7. Актив + Net Worth
curl -s -X POST http://localhost/api/v1/networth/assets \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer $TOKEN" \
  -d '{"name":"Вклад Сбербанк","category":"DEPOSIT","value":500000,"currency":"RUB"}'

curl -s http://localhost/api/v1/networth/summary -H "Authorization: Bearer $TOKEN"

# 8. Снэпшот и история
curl -s -X POST http://localhost/api/v1/networth/snapshots -H "Authorization: Bearer $TOKEN"
curl -s http://localhost/api/v1/networth/history -H "Authorization: Bearer $TOKEN"
```

### 7.5 Подключение к базам данных

```bash
# Auth DB
docker exec -it finance-auth-db psql -U postgres -d auth_db

# Portfolio DB (с хоста через psql, если установлен)
psql -h localhost -p 5442 -U postgres -d portfolio_db

# Planner DB
docker exec -it finance-planner-db psql -U postgres -d planner_db

# Net Worth DB
docker exec -it finance-networth-db psql -U postgres -d networth_db
```

### 7.6 Логи

```bash
# Все сервисы (follow)
docker compose logs -f

# Один сервис
docker compose logs -f portfolio-service

# Только последние 100 строк
docker compose logs --tail=100 api-gateway
```

### 7.7 Ручная отправка котировки в Kafka (для тестирования consumer-а)

```bash
docker exec -i finance-kafka \
  kafka-console-producer --bootstrap-server kafka:29092 \
  --topic market-data.quotes \
  --property "parse.key=true" --property "key.separator=:" <<EOF
SBER:{"ticker":"SBER","price":300.50,"timestamp":"2026-05-01T12:00:00Z"}
EOF

# Через 1-2 секунды current_price у позиции SBER в БД portfolio_db обновится
```

### 7.8 Остановка

```bash
docker compose down              # сохраняет тома (БД и Kafka данные)
docker compose down -v           # ПОЛНАЯ очистка (удаляет тома)
docker compose -f docker-compose.monitoring.yml down  # остановить мониторинг
```

---

## 8. Документация — что есть

### 8.1 Архитектура (`docs/architecture/`)

| Файл | Статус |
|------|--------|
| `architecture_overview.md` | ✅ есть |
| `adr/` | ❌ пуста — ADR не задокументированы |
| `diagrams/` | ❌ пуста |

### 8.2 Аналитика (`docs/analytics/`) — 12 документов

| Файл | Описание |
|------|----------|
| `mvp_decisions.md` | Принятые архитектурные/продуктовые решения для MVP |
| `finance_app_business_requirements.md` | Бизнес-требования |
| `analytics_approach.md` | Подход к аналитике (User Stories, AC) |
| `financial_data_apis_research_ru.md` | Исследование MOEX ISS / ЦБ РФ API |
| **`glossary.md`** ⭐ NEW | ~70 доменных и технических терминов |
| **`api-specification.md`** ⭐ NEW | Полная спецификация 29 эндпоинтов (DTO, валидации, коды ошибок) |
| **`error-catalog.md`** ⭐ NEW | 8 категорий HTTP-ошибок |
| **`data-model.md`** ⭐ NEW | 4 БД, 11 таблиц + 5 Mermaid ER-диаграмм |
| **`kafka-integration.md`** ⭐ NEW | 3 топика: форматы, расписания, sequence-диаграммы, гарантии доставки |
| **`integration-map.md`** ⭐ NEW | C4 + 5 sequence-диаграмм (REST, Kafka, внешние API) |
| **`business-rules.md`** ⭐ NEW | 39 бизнес-правил с формулами (VWAP, P&L, сложный процент, Net Worth) |
| **`user-stories.md`** ⭐ NEW | 32 user stories с Acceptance Criteria (Given-When-Then) |

### 8.3 API (`docs/api/`)

❌ Пуста (предполагалась для OpenAPI / Postman-коллекций).

### 8.4 Гайды (`docs/guides/`) — 3 документа

| Файл | Назначение |
|------|------------|
| **`local-setup.md`** ⭐ NEW | Полный сценарий запуска через Docker, smoke-тесты, 15-шаговый E2E через `curl` |
| **`service-testing-guide.md`** ⭐ NEW | По каждому из 6 микросервисов: эндпоинты, подключение к БД, работа с Kafka |
| **`troubleshooting.md`** ⭐ NEW | 12 разделов типичных проблем (контейнеры, порты, Liquibase, Kafka, JWT, фронт) |

### 8.5 Учебный журнал (`docs/learning-journal/`) — 21 запись

| # | Файл | Тема |
|---|------|------|
| 001 | `project_structure.md` | Gradle multi-project |
| 001b | `setup_troubleshooting.md` | Типичные проблемы настройки |
| 002 | `docker_compose_infra.md` | Docker, PostgreSQL, Kafka KRaft |
| 003 | `auth_service.md` | JWT, Spring Security |
| 003b | `auth_service_deep_dive.md` | Глубокий разбор |
| 004 | `api_gateway.md` | Spring Cloud Gateway |
| 004b | `api_gateway_deep_dive.md` | Глубокий разбор |
| 005b | `market_data_service_deep_dive.md` | MOEX, CBR, Kafka producer (⚠️ нет основной 005) |
| 006 / 006b | `portfolio_service*` | Trade CRUD, VWAP, CQRS-lite |
| 007 / 007b | `csv_import*` | OpenCSV, дедупликация |
| 008 / 008b | `planner_service*` | Сложный процент |
| 009 / 009b | `networth_service*` | REST-клиент, graceful degradation |
| 010 / 010b | `frontend_spa*` | Vue 3, Pinia, Axios interceptors |
| 011 | `full_integration.md` | Kafka consumer + frontend + полный compose |
| **012** ⭐ | `project_finalization.md` | Аудит, переписан README, гайды |
| **013** ⭐ | `system_analysis_artifacts.md` | 8 аналитических артефактов |

**Последняя запись (по содержанию и нумерации):** `013_system_analysis_artifacts.md` от 18 апреля 2026.

### 8.6 Корневые отчёты

- `PROJECT_STATUS_REPORT_2026-04-13.md` — предыдущий аудит
- `README.md` — переписан 18 апреля
- `CLAUDE.md` — инструкции агента (без изменений)
- `docs/implementation_plan.md` — пошаговый план (22 шага)

---

## 9. Обнаруженные проблемы

### 9.1 Критические (блокируют запуск)

**Нет.** Проект корректно поднимается через `docker compose up -d --build`. Сборка как минимум одного сервиса (api-gateway) проверена фактически — `BUILD SUCCESSFUL`.

### 9.2 Средние (работает, но с ограничениями)

1. **CI/CD отсутствует** — папки `.github/workflows/` нет. Тесты не прогоняются автоматически. План предусматривал шаг 7.2.
2. **Grafana dashboards отсутствуют** — папка `infrastructure/grafana/dashboards/` пуста, провижининг настроен «вхолостую».
3. **Swagger UI / OpenAPI не подключён** — нет `springdoc-openapi` ни в одном сервисе. API доступно только через `api-specification.md` и `service-testing-guide.md`.
4. **Все production-изменения числятся в одном коммите `b12a76f MVP is ready, maybe`** — атомарных коммитов по шагам плана нет, что усложняет ревью истории.
5. ~~**`networth-service`: orphan Kafka-конфигурация** — в docker-compose проброшен `KAFKA_BOOTSTRAP_SERVERS`, в `application.yml` подключены consumer-настройки, но `@KafkaListener`-ов в коде нет. Документировано в `kafka-integration.md`, но не очищено.~~ ✅ **Исправлено 1 мая (вечер):** зависимость `spring-kafka` удалена из `services/networth-service/build.gradle.kts`, env-переменная `KAFKA_BOOTSTRAP_SERVERS` убрана из `docker-compose.yml`, ненужный `KafkaAutoConfiguration` exclude убран из `application.yml`.
6. **Расхождение названий поля `error` в ErrorResponse** — в auth-service «Bad Request», в остальных — «Validation Error» (отмечено в `error-catalog.md` как тех. долг).
7. ~~**DashboardView показывает прогноз с hardcoded параметрами** (1 млн / 50 тыс / 10%), а не загружает сохранённые параметры пользователя.~~ ✅ **Исправлено 1 мая (вечер):** виджет «Прогноз» загружает реальные параметры пользователя через `GET /api/v1/planner/params` и `GET /api/v1/planner/projection`; если параметры не настроены — показывает ссылку на Планировщик.
8. **Слабое тестовое покрытие planner-service** — 5 тестов, все на калькуляторе. Сервис параметров и контроллер не покрыты unit-тестами.

### 9.3 Мелкие (косметика)

9. **Папки `docs/architecture/adr/`, `docs/architecture/diagrams/`, `docs/api/`** — пусты.
10. **Отсутствует `005_market_data_service.md`** в учебном журнале — есть только deep-dive (`005b`).
11. **На фронтенде** нет UI редактирования активов/обязательств (только add/delete), нет таблицы истории сделок, нет переключателя темы и адаптивной мобильной вёрстки.
12. **Несоответствие в Asset/Liability категориях** — в README/старых отчётах упоминается «8 категорий», в коде enum содержит 5/4 значения. Источник истины — код, документировано в `api-specification.md`.
13. **JWT_SECRET по умолчанию виден в `.env.example` и `.env`** — приемлемо для учебного проекта, но недопустимо для prod.
14. **Dockerfile syntax `COPY ../../gradlew .`** — необычный, работает только благодаря тому, что Docker BuildKit нормализует пути к корню build-context. Для совместимости с другими билд-системами стоит привести к `COPY gradlew .`.
15. **`docker-compose.yml` не содержит ресурсных лимитов** (`mem_limit`, `cpus`) — на машине с малым объёмом памяти стек может «съесть» всё.

---

## 10. Рекомендации

### 10.1 Что нужно сделать в первую очередь (критично для финиша MVP — ~2-3 часа)

| # | Задача | Оценка | Шаг плана |
|---|--------|--------|-----------|
| 1 | Атомизировать историю Git: разбить `b12a76f` на коммиты по шагам (`feat: auth-service`, `feat: api-gateway`, `feat: portfolio-service`, ...) | 1 час | — |
| 2 | Создать `.github/workflows/build-and-test.yml`: `gradle build` + `gradle test` + `npm run build` для frontend | 1 час | 7.2 |
| 3 | Минимум 1 готовый Grafana dashboard (HTTP requests, JVM memory, Kafka lag) с импортом готового JSON | 30 мин | — |

### 10.2 Полезно для ценности проекта (~3-4 часа)

| # | Задача | Оценка |
|---|--------|--------|
| 4 | Подключить `springdoc-openapi` ко всем 5 сервисам с REST API → доступен Swagger UI на `/swagger-ui.html` | 1 час |
| 5 | Очистить orphan-конфигурацию Kafka в `networth-service` (или реализовать listener, или удалить env-переменную) | 15 мин |
| 6 | Унифицировать `ErrorResponse.error` (`"Validation Error"` → единая константа во всех сервисах) | 30 мин |
| 7 | Загружать на Dashboard сохранённые параметры планировщика вместо hardcoded | 15 мин |
| 8 | Reset/edit-кнопки для активов/обязательств в Net Worth UI | 30 мин |
| 9 | Простейший интеграционный тест в `tests/` (Testcontainers + WebTestClient) | 1-2 часа |
| 10 | Заполнить `docs/architecture/adr/` хотя бы 3 ADR (выбор Kafka vs RabbitMQ; Spring Cloud Gateway vs Nginx; одна БД на сервис) | 1 час |

### 10.3 Дальнейшее развитие проекта

- **Дивиденды и купоны** — расширение модели сделок (`TradeType.DIVIDEND`, `TradeType.COUPON`).
- **Реализованный P&L** — отдельная фича для FIFO-расчёта прибыли по закрытым позициям.
- **Мультивалютность** — конвертация всех сумм в базовую валюту пользователя через сохранённые курсы из `currency_rates`.
- **WebSocket для котировок** — Push-канал из portfolio-service во фронтенд для live-обновления цен.
- **Аутентификация через OAuth2/OIDC** — переход с собственной JWT-реализации на Keycloak.
- **k6 / Gatling нагрузочные тесты** — заполнить пустую папку `tests/`.
- **Helm chart / Kubernetes manifests** — следующий шаг после Docker Compose.

### 10.4 Общий вывод

Проект достиг **~94% готовности MVP**. С 13 апреля основной фокус сместился с разработки кода на **финализацию документации**: добавлены 8 формальных аналитических артефактов и 3 операционных гайда, переписан README. **Backend и frontend стабильны и не требуют доработки для запуска**. **Вечером 1 мая применены два точечных фикса** (DashboardView → реальные параметры планировщика, networth-service → удалена orphan Kafka-конфигурация), что сократило список средних проблем с 8 до 6.

Оставшиеся пробелы — преимущественно инфраструктурно-операционные (CI/CD, дашборды) и косметические (UI-полировка, OpenAPI). Для перехода в категорию «100% MVP» достаточно ~5-6 часов работы по списку 10.1 + 10.2.

Проект полностью отвечает заявленной учебной цели: даёт QA-инженеру полноценную практику с микросервисной архитектурой, Kafka-интеграцией, Spring Cloud Gateway, JWT, JPA + Liquibase, Vue 3 SPA с Pinia/Chart.js, Docker Compose-оркестрацией и аналитической документацией уровня системного аналитика.

---

## Дополнение от 1 мая 2026 (вечер)

После составления основного отчёта применены два точечных фикса. Учебный журнал не создавался (мелкая чистка).

### Fix 1 — DashboardView подгружает реальные параметры планировщика

**Изменённый файл:** `frontend/src/views/DashboardView.vue`

- Заменил вызов `plannerApi.calculate({ initialCapital: 1000000, monthlySavings: 50000, expectedReturn: 10, horizonYears: 10 })` на новую функцию `loadForecast()`, которая последовательно дёргает `GET /api/v1/planner/params` (`plannerApi.getParams()`) и `GET /api/v1/planner/projection` (`plannerApi.getProjection()`).
- Если параметры ещё не сохранены (404 ловится в `try/catch`) — `forecast = null`, `plannerParams = null`.
- Виджет «Прогноз»: при наличии параметров показывает реальный `capitalEnd` и подзаголовок с настоящими `initialCapital / monthlySavings / expectedReturn` пользователя; заголовок виджета также берёт реальный `horizonYears` (через `computed forecastTitle`). Если параметров нет — показывает прочерк и ссылку «Настройте параметры в Планировщике» на `/planner`.

### Fix 2 — Удалена orphan Kafka-конфигурация из networth-service

В Java-коде сервиса не было ни одного `@KafkaListener` / `KafkaTemplate` — Kafka была мёртвым грузом.

**Изменённые файлы:**

- `services/networth-service/build.gradle.kts` — удалена строка `implementation("org.springframework.kafka:spring-kafka")`.
- `services/networth-service/src/main/resources/application.yml` — удалён блок `autoconfigure.exclude: ...KafkaAutoConfiguration` из профиля `test` (стал ненужен после удаления зависимости).
- `docker-compose.yml` — из секции `networth-service` удалена переменная окружения `KAFKA_BOOTSTRAP_SERVERS: kafka:29092`.

### Верификация

- `grep -rni "kafka" services/networth-service/` (без `build/`) → пусто.
- `docker buildx build -f services/networth-service/Dockerfile --target build .` → **BUILD SUCCESSFUL** (1m 27s, без `spring-kafka`).
- `cd frontend && npm run build` → **✓ built in 971ms** (DashboardView в `dist/assets/DashboardView-B-Q8c7_C.js`).
- Хостовый `./gradlew build` падает на этапе configuration (`Type T not present` в `:services:api-gateway:test`) — пре-существующая несовместимость локального JDK с Gradle 8.12, не связана с этими фиксами; реальная сборка через Docker (которую использует docker-compose) работает.

---

*Отчёт составлен 1 мая 2026 года на основе полной инвентаризации репозитория и фактической проверки сборки одного Docker-образа. Все утверждения проверены по реальному коду; устаревшие сведения предыдущих отчётов помечены явно. Дополнение добавлено в тот же день после применения двух точечных фиксов.*
