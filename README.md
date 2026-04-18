# Finance App

Веб-приложение для управления личными финансами. Учебный микросервисный проект на Java/Spring Boot и Vue 3.

## Что умеет

- **Портфель** — учёт сделок, позиций, P&L, импорт сделок из CSV, распределение по типам инструментов
- **Планировщик капитала** — прогноз роста капитала с учётом ежемесячных пополнений и доходности
- **Чистая стоимость (Net Worth)** — расчёт собственного капитала (активы − обязательства), история по снэпшотам
- **Рыночные данные** — автоматический сбор котировок MOEX ISS и курсов валют ЦБ РФ, доставка в портфель через Kafka

## Архитектура

```
              ┌──────────────────────┐
              │  Vue 3 SPA + Nginx   │  :80
              └──────────┬───────────┘
                         │  /api/*
              ┌──────────┴───────────┐
              │   API Gateway (JWT)  │  :8080
              └─┬────┬────┬────┬─────┘
                │    │    │    │
        ┌───────┘    │    │    └─────────┐
        │            │    │              │
   ┌────┴───┐  ┌─────┴──┐ │  ┌───────────┴────┐
   │  Auth  │  │Portfolio│ │  │   Net Worth   │
   │ :8081  │  │  :8082 │ │  │     :8084     │
   └────┬───┘  └────┬───┘ │  └───────┬───────┘
        │           │     │          │ REST
        │           │     │          ▼
        │           │     │    portfolio-service
        │           │     │
   auth-db    portfolio-db │   networth-db
                           │
                     ┌─────┴────┐
                     │  Planner │  :8083
                     └─────┬────┘
                           │
                       planner-db

                Apache Kafka (KRaft) :9092
                ▲                          ▲
                │ produce                  │ consume
   ┌────────────┴────────┐       ┌─────────┴──────────┐
   │ Market Data Service │       │  Portfolio Service │
   │       :8085         │       │ (KafkaListener)    │
   └─────────┬───────────┘       └────────────────────┘
             │
        MOEX ISS, ЦБ РФ
```

## Микросервисы

| Сервис | Порт | Описание |
|--------|------|----------|
| **API Gateway** | 8080 | Маршрутизация, JWT-валидация, CORS |
| **Auth Service** | 8081 | Регистрация, логин, JWT access/refresh-токены |
| **Portfolio Service** | 8082 | Сделки, позиции, P&L, импорт CSV, Kafka consumer цен |
| **Planner Service** | 8083 | Параметры планировщика, прогноз капитала |
| **Net Worth Service** | 8084 | Активы, обязательства, чистая стоимость, снэпшоты |
| **Market Data Service** | 8085 | Сбор котировок MOEX, курсов ЦБ, отправка в Kafka |

## Технологический стек

| Слой | Технологии |
|------|------------|
| Backend | Java 21, Spring Boot 3.x, Spring Cloud Gateway, Spring Security, Spring Kafka, Spring Data JPA |
| Сборка | Gradle Kotlin DSL (multi-project) |
| Frontend | Vue 3, TypeScript, Vite 6, Tailwind CSS, Pinia, Vue Router, Axios, Chart.js |
| БД | PostgreSQL 15 (по одной БД на сервис), Liquibase YAML-миграции |
| Messaging | Apache Kafka 7.7.1 (KRaft, без Zookeeper) |
| Auth | JWT (HS256), BCrypt, refresh token rotation |
| Мониторинг | Spring Boot Actuator + Prometheus + Grafana (опционально) |
| Инфраструктура | Docker, Docker Compose, Nginx |

## Предварительные требования

- **Docker Desktop** для macOS 4.30+ (Compose V2)
- Минимум **6 GB RAM** доступно для Docker (Settings → Resources)
- Свободные порты: **80, 8080–8085, 5441–5444, 9092** (для запуска через Docker)
- Только для разработки на хосте: **JDK 21**, **Node.js 20+**

## Быстрый старт

```bash
# 1. Клонировать репозиторий
git clone <repo-url>
cd finance-app

# 2. (Опционально) Скопировать переменные окружения
#    Все значения имеют дефолты, .env файл не обязателен
cp .env.example .env

# 3. Собрать и поднять всю систему (13 контейнеров)
docker compose up -d --build

# 4. Проверить статус (через 1–3 минуты после запуска)
docker compose ps
```

Когда все контейнеры в статусе **healthy** — приложение готово.

### URL после запуска

| URL | Что |
|-----|-----|
| http://localhost | Vue SPA (UI) |
| http://localhost:8080/actuator/health | Health API Gateway |
| http://localhost:8081/actuator/health | Health Auth Service |
| http://localhost:8082/actuator/health | Health Portfolio Service |
| http://localhost:8083/actuator/health | Health Planner Service |
| http://localhost:8084/actuator/health | Health Net Worth Service |
| http://localhost:8085/actuator/health | Health Market Data Service |

### Проверка работоспособности (smoke-тест)

```bash
# Регистрация
curl -X POST http://localhost/api/v1/auth/register \
  -H "Content-Type: application/json" \
  -d '{"email":"demo@finance.app","password":"Demo1234!","firstName":"Demo","lastName":"User"}'

# Логин (получить JWT)
curl -X POST http://localhost/api/v1/auth/login \
  -H "Content-Type: application/json" \
  -d '{"email":"demo@finance.app","password":"Demo1234!"}'
```

Подробный сценарий со всеми эндпоинтами — в [docs/guides/local-setup.md](docs/guides/local-setup.md).

### Остановка

```bash
docker compose down            # остановить, сохранив данные
docker compose down -v         # остановить и удалить тома (полная очистка БД и Kafka)
```

### Мониторинг (опционально)

```bash
docker compose -f docker-compose.monitoring.yml up -d
# Grafana:    http://localhost:3000  (логин/пароль: admin/admin)
# Prometheus: http://localhost:9090
```

## Разработка на хосте

```bash
# Поднять только инфраструктуру (БД + Kafka)
docker compose up -d auth-db portfolio-db planner-db networth-db kafka kafka-init

# Собрать всё
./gradlew build

# Запустить отдельный сервис
./gradlew :services:auth-service:bootRun --args='--spring.profiles.active=local'

# Запустить тесты
./gradlew test

# Запустить фронтенд (Vite dev server)
cd frontend
npm install
npm run dev          # http://localhost:5173
```

## Структура проекта

```
finance-app/
├── services/                       # Микросервисы (Spring Boot)
│   ├── api-gateway/                # Spring Cloud Gateway, JWT-фильтр
│   ├── auth-service/               # Регистрация, логин, токены
│   ├── portfolio-service/          # Сделки, позиции, Kafka consumer
│   ├── planner-service/            # Прогноз капитала
│   ├── networth-service/           # Активы и обязательства
│   └── market-data-service/        # MOEX/ЦБ → Kafka
├── frontend/                       # Vue 3 SPA + Nginx
├── infrastructure/
│   ├── nginx/                      # Резервный конфиг nginx
│   ├── kafka/create-topics.sh      # Создание топиков при старте
│   ├── prometheus/prometheus.yml   # Targets для всех сервисов
│   └── grafana/                    # Provisioning datasource + dashboards
├── docs/
│   ├── analytics/                  # Бизнес-требования, MVP-решения
│   ├── architecture/               # Архитектура, ADR, диаграммы
│   ├── guides/                     # Гайды (см. ниже)
│   ├── learning-journal/           # Учебный журнал по шагам
│   └── implementation_plan.md      # План реализации (22 шага)
├── tests/                          # E2E, нагрузочные тесты (заготовка)
├── docker-compose.yml              # Основная оркестрация (13 контейнеров)
├── docker-compose.monitoring.yml   # Prometheus + Grafana
├── settings.gradle.kts
└── CLAUDE.md                       # Инструкции для AI-агента
```

## Документация

- **[Полное руководство по запуску](docs/guides/local-setup.md)** — подробные команды, полный E2E-сценарий через curl
- **[Руководство по проверке сервисов](docs/guides/service-testing-guide.md)** — все эндпоинты, подключение к БД, работа с Kafka
- **[Troubleshooting](docs/guides/troubleshooting.md)** — типичные проблемы и их решение
- [Архитектура системы](docs/architecture/architecture_overview.md)
- [Бизнес-требования](docs/analytics/finance_app_business_requirements.md)
- [Решения по MVP](docs/analytics/mvp_decisions.md)
- [План реализации](docs/implementation_plan.md)
- [Учебный журнал](docs/learning-journal/)

## Лицензия

MIT
