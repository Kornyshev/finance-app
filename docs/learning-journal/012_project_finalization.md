# 012. Финализация проекта — аудит, документация и руководства

**Дата:** 2026-04-18
**Шаг плана:** Шаг 8.1 (документация) + ревизия инфраструктуры (Шаг 7.1)
**Время работы агента:** ~1 час

## Что было сделано

Финальный аудит проекта перед завершением MVP: полное обследование всех артефактов, исправление мелких неточностей в инфраструктуре, переписан README, созданы три развёрнутых руководства по работе с проектом.

### Аудит и исправления
- Прочитаны все 6 микросервисов (`application.yml`, `Dockerfile`, контроллеры, Kafka-конфиги, Liquibase-миграции)
- Прочитан фронтенд (Vue 3 SPA, nginx-конфиг, Vite-конфиг)
- Прочитаны инфраструктурные конфиги (nginx, prometheus, kafka init script, monitoring compose)
- **Сверены порты, имена БД, Kafka-топики, JWT-настройки** — расхождений между сервисами и `docker-compose.yml` не обнаружено
- **Исправлено:** `JWT_SECRET` теперь явно пробрасывается в `auth-service` и `api-gateway` через `docker-compose.yml` + добавлен в `.env.example` и `.env`
- **Подтверждено:** `frontend/nginx.conf` корректно проксирует `/api/` в `http://api-gateway:8080`

### Документация
- **README.md** — полностью переписан: точная архитектурная диаграмма, актуальная таблица предварительных требований (Docker Desktop 4.30+, 6 GB RAM, список свободных портов), реальные команды Quick Start, корректные ссылки на гайды и план реализации
- **docs/guides/local-setup.md** (новый) — полный сценарий запуска через Docker Compose, smoke-тесты для каждого сервиса, **15-шаговый E2E-сценарий** через `curl` от регистрации до Net Worth со снэпшотом
- **docs/guides/service-testing-guide.md** (новый) — по каждому из 6 микросервисов: эндпоинты с реальными `curl`-примерами, подключение к БД через `psql`/`docker exec`, отдельный раздел про Kafka (список топиков, чтение через `kafka-console-consumer`, ручная отправка котировки и проверка обновления цены позиции в `portfolio-service`)
- **docs/guides/troubleshooting.md** (новый) — 12 разделов по типичным проблемам: контейнер не стартует, занятый порт, Liquibase-ошибки, Kafka, 503/401 в gateway, проблемы фронтенда, особенности Docker Desktop на macOS, JWT-нюансы, чистая переустановка

## Какие технологии и концепции задействованы

- **Docker Compose `${VAR:-default}`** — синтаксис позволяет дать env-переменной значение по умолчанию. Так система запускается даже без `.env` файла, но позволяет переопределить любое значение. Аналогия из QA: как опциональный параметр в API-схеме — если не передал, берётся дефолт.

- **Spring profiles (`local`, `docker`, `test`)** — один и тот же `application.yml` может содержать несколько секций, разделённых `---`. Активный профиль (`SPRING_PROFILES_ACTIVE=docker`) выбирает нужную. Это даёт разные настройки БД и Kafka для запуска внутри Docker-сети vs на хосте без дублирования файлов.

- **Kafka consumer groups** — несколько инстансов сервиса с одной `group.id` делят между собой партиции топика. В нашем случае `portfolio-service` имеет одну реплику, поэтому получает все партиции. Аналогия: как очередь с несколькими worker-ами — Kafka сам балансирует.

- **Liquibase changelog как «git для БД»** — каждая миграция (001-create-users, 002-create-refresh-tokens) применяется один раз и фиксируется в служебной таблице `databasechangelog`. Поправить применённую миграцию нельзя — нужна новая. Это гарантирует, что схема БД во всех окружениях идентична.

- **`pg_isready` в healthcheck** — лёгкая команда, проверяющая, готов ли PostgreSQL принимать соединения. Без неё `depends_on` ждёт только запуск контейнера, а не готовность сервиса внутри. Аналогия из QA: разница между «сервер ответил на TCP» и «приложение реально работает».

- **Spring Cloud Gateway lazy resolution** — gateway не падает, если маршрут указывает на ещё не запущенный сервис. URI резолвится только при поступлении запроса. Поэтому `api-gateway` может стартовать раньше `portfolio-service` — главное, чтобы при первом запросе тот уже работал.

## Архитектурные решения в этом шаге

### JWT_SECRET через .env, а не хардкод в docker-compose
Было: каждый сервис брал секрет из дефолта в своём `application.yml`. Сейчас: переменная `JWT_SECRET` единожды задаётся в `.env`, а в compose явно пробрасывается в оба контейнера. Это:
- Гарантирует, что auth-service и api-gateway всегда используют **один и тот же** секрет (раньше при ручном переопределении в одном `application.yml` — рассинхронизация).
- Соответствует принципу 12-factor app: **конфигурация отдельно от кода**.

Альтернатива — Docker secrets / HashiCorp Vault — оверкилл для учебного проекта.

### Три отдельных руководства, а не один большой документ
Принцип «one document — one purpose»:
- `local-setup.md` — для **новичка**, который только что склонировал проект
- `service-testing-guide.md` — для **разработчика/тестировщика**, который хочет проверить конкретный сервис
- `troubleshooting.md` — для **любого**, у кого что-то сломалось

Альтернатива — один монстр-документ — труднее искать нужный раздел и сложнее поддерживать.

### `JWT_SECRET` имеет дефолт даже в compose
Может показаться плохой практикой («секрет в репозитории»). Но это **учебный** проект, и приоритет — простота запуска: `git clone && docker compose up -d` должно работать без правки файлов. В production-настройке обязательно убрать дефолт и читать только из vault.

## Ключевые фрагменты кода с пояснениями

### docker-compose.yml — пробрасывание JWT_SECRET
```yaml
auth-service:
  environment:
    SPRING_PROFILES_ACTIVE: docker
    POSTGRES_USER: ${POSTGRES_USER:-postgres}
    POSTGRES_PASSWORD: ${POSTGRES_PASSWORD:-postgres}
    JWT_SECRET: ${JWT_SECRET:-finance-app-jwt-secret-key-min-32-chars-long!!}
    # ↑ Если в .env есть JWT_SECRET — берём его.
    # Иначе — дефолт (синхронизирован с api-gateway ниже).

api-gateway:
  environment:
    SPRING_PROFILES_ACTIVE: docker
    JWT_SECRET: ${JWT_SECRET:-finance-app-jwt-secret-key-min-32-chars-long!!}
    # ↑ Тот же самый. Если auth подписал — gateway сможет проверить.
```

### Полный E2E через curl (фрагмент из local-setup.md)
```bash
# Получить JWT и сразу использовать
TOKEN=$(curl -s -X POST http://localhost/api/v1/auth/login \
  -H "Content-Type: application/json" \
  -d '{"email":"demo@finance.app","password":"Demo1234!"}' \
  | jq -r .accessToken)

# Создать сделку через gateway (gateway сам провалидирует JWT и пробросит X-User-Id)
curl -X POST http://localhost/api/v1/portfolio/trades \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer $TOKEN" \
  -d '{"ticker":"SBER","instrumentType":"STOCK","tradeType":"BUY",
       "quantity":100,"price":250.50,"commission":50,
       "currency":"RUB","tradeDate":"2026-04-01"}'
```

### Ручная отправка котировки в Kafka (для проверки consumer-а)
```bash
docker exec -i finance-kafka \
  kafka-console-producer --bootstrap-server kafka:29092 \
  --topic market-data.quotes \
  --property "parse.key=true" --property "key.separator=:" <<EOF
SBER:{"ticker":"SBER","price":300.50,"timestamp":"2026-04-18T12:00:00Z"}
EOF
# Через 1-2 сек смотрим в БД portfolio_db — current_price у SBER должен стать 300.50
```

## Что нового можно узнать (ссылки)

- [Docker Compose: Environment variable substitution](https://docs.docker.com/compose/environment-variables/env-file/) — синтаксис `${VAR:-default}`
- [Spring Boot Profiles](https://docs.spring.io/spring-boot/reference/features/profiles.html) — multi-profile YAML
- [Apache Kafka Quick Start: kafka-console-producer/consumer](https://kafka.apache.org/quickstart) — базовые CLI-инструменты
- [The Twelve-Factor App](https://12factor.net/config) — почему конфигурация должна быть в окружении

## Возможные проблемы и подводные камни

- **`.env` загружается только в момент `docker compose up`.** Если меняете `.env` — нужно либо `docker compose up -d` (поднимет с новыми env), либо `docker compose down && up`. Просто `restart` не подхватит новые переменные.
- **JWT_SECRET в `.env` должен быть длиной не менее 32 символов** — иначе Spring Security упадёт при подписи (HS256 требует минимум 256 бит).
- **При смене JWT_SECRET все ранее выпущенные токены становятся невалидными** — пользователям нужно перелогиниться. Refresh-токены тоже не сработают.
- **`docker compose down -v` удаляет ВСЕ тома** — включая БД пользователей. В прод-окружении такого не делайте; для dev — норма.
- **Гайды содержат `localhost:8081`-обращения напрямую к сервисам** — это работает только потому, что мы пробросили порты на хост в `docker-compose.yml`. В реальном продакшене порты сервисов не должны торчать наружу — только gateway.
- **Раздел про ручную отправку котировки** требует, чтобы JSON-схема `QuoteMessage` совпадала с DTO в коде portfolio-service. Если разработчик переименует поле — пример в гайде сломается. **TODO:** в будущем добавить ссылку на DTO из гайда.

## Связь с предыдущими шагами

- Шаг **011** закрыл реализацию (Kafka consumer, фронт, полный compose) — здесь финализируется операционная часть: документация для запуска и отладки.
- Гайд `service-testing-guide.md` — естественное продолжение `006_portfolio_service.md` и `005b_market_data_service_deep_dive.md`: там описано, **как написан** код; здесь — **как его проверить**.
- README теперь правильно ссылается на план реализации (`docs/implementation_plan.md`), на бизнес-требования и на новые гайды — раньше ссылка `docs/guides/implementation_plan.md` была битой (план лежит выше по дереву).
- Это последний учебный журнал перед переходом к шагу **7.2 (CI/CD GitHub Actions)** — следующий этап MVP.
