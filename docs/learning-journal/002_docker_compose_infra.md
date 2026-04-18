# 002. Docker Compose: инфраструктурные сервисы

**Дата:** 2026-03-10
**Шаг плана:** Шаг 0.2 — Docker Compose: инфраструктурные сервисы
**Время работы агента:** ~15 минут

## Что было сделано

Создана Docker Compose конфигурация для инфраструктуры Finance App:

- **docker-compose.yml** — 4 PostgreSQL + Kafka (KRaft) + kafka-init контейнер
- **docker-compose.monitoring.yml** — Prometheus + Grafana (опциональный)
- **.env.example** / **.env** — переменные окружения (пароли, порты)
- **infrastructure/kafka/create-topics.sh** — обновлён для работы внутри контейнера
- **infrastructure/grafana/provisioning/** — автоподключение Prometheus как datasource

Итого 7 контейнеров, все прошли проверку healthcheck.

## Какие технологии и концепции задействованы

- **Docker Compose** — инструмент для описания и запуска multi-container Docker-приложений. Вместо запуска каждого контейнера вручную (`docker run ...`) описываем всё в YAML-файле и запускаем одной командой. Аналогия из QA: это как `docker-compose.yml` — это «тест-план» для инфраструктуры: описываешь что нужно поднять, в каком порядке, с какими зависимостями.

- **PostgreSQL** — реляционная база данных. Мы используем паттерн «database-per-service»: у каждого микросервиса своя изолированная БД. Это гарантирует, что сервисы не могут напрямую читать/писать в чужие таблицы — только через API.

- **Apache Kafka (KRaft mode)** — распределённый брокер сообщений. KRaft mode — это новый режим работы Kafka без Zookeeper (отдельного сервиса координации). Раньше Kafka требовал Zookeeper для хранения метаданных кластера, теперь всё встроено. Это упрощает инфраструктуру (на 1 контейнер меньше).

- **Compact-топики** — специальный тип Kafka-топиков, где хранится только последнее значение по ключу. Для котировок: ключ = тикер (SBER), значение = цена. Kafka хранит только ПОСЛЕДНЮЮ цену для каждого тикера, не растёт бесконечно.

- **Prometheus** — система мониторинга. Сама «приходит» к сервисам по HTTP и забирает метрики (pull-модель). Каждый Spring Boot сервис будет отдавать метрики на `/actuator/prometheus`.

- **Grafana** — визуализация метрик. Рисует дашборды на основе данных из Prometheus. Provisioning позволяет автоматически настроить datasource при старте контейнера.

- **Docker Healthcheck** — механизм проверки «здоровья» контейнера. Docker периодически выполняет команду внутри контейнера и помечает его как healthy/unhealthy. Это позволяет запускать зависимые сервисы только после готовности инфраструктуры (`depends_on: condition: service_healthy`).

## Архитектурные решения в этом шаге

### 1. Два отдельных Docker Compose файла

```bash
docker compose up -d                                    # Основная инфраструктура
docker compose -f docker-compose.monitoring.yml up -d   # Мониторинг (опционально)
```

Мониторинг — отдельный файл, потому что:
- Не нужен для разработки (экономит ресурсы)
- Prometheus + Grafana потребляют CPU для scraping
- Разделение ответственности: основная инфра vs observability

### 2. Kafka: три типа listeners

```yaml
KAFKA_LISTENERS: PLAINTEXT://0.0.0.0:29092,CONTROLLER://0.0.0.0:9093,EXTERNAL://0.0.0.0:9092
KAFKA_ADVERTISED_LISTENERS: PLAINTEXT://kafka:29092,EXTERNAL://localhost:9092
```

- **PLAINTEXT (29092)** — для сервисов внутри Docker-сети (обращаются по имени `kafka:29092`)
- **CONTROLLER (9093)** — внутренний протокол KRaft (выборы лидера, метаданные)
- **EXTERNAL (9092)** — для подключения с хост-машины (`localhost:9092`, для разработки)

Без разделения listeners Kafka «рекламировала» бы один адрес, который не работает в обеих сетях.

### 3. kafka-init вместо `KAFKA_CREATE_TOPICS`

```yaml
kafka-init:
  image: confluentinc/cp-kafka:7.7.1
  depends_on:
    kafka:
      condition: service_healthy
  entrypoint: ["/bin/bash", "/scripts/create-topics.sh"]
```

Используем отдельный init-контейнер вместо переменной `KAFKA_CREATE_TOPICS`, потому что:
- Полный контроль над параметрами топиков (`cleanup.policy=compact`, partitions)
- Прозрачность: скрипт легко читать и дебажить
- Init-контейнер запускается один раз и останавливается

### 4. Monitoring подключается к внешней сети

```yaml
# docker-compose.monitoring.yml
networks:
  finance-app-network:
    external: true
    name: finance-app_finance-app-network
```

Мониторинг живёт в отдельном Compose-файле, но подключается к сети основного. Docker Compose создаёт сеть с именем `{project}_{network}`, поэтому указываем `finance-app_finance-app-network`. Без этого Prometheus не сможет обратиться к сервисам по имени.

## Ключевые фрагменты кода с пояснениями

### Healthcheck для PostgreSQL

```yaml
healthcheck:
  # pg_isready — утилита PostgreSQL, проверяет готовность к подключению
  # -U postgres — пользователь
  # -d auth_db — конкретная база данных
  test: ["CMD-SHELL", "pg_isready -U ${POSTGRES_USER} -d ${AUTH_DB_NAME}"]
  interval: 10s      # проверять каждые 10 секунд
  timeout: 5s        # если за 5 секунд нет ответа — считать unhealthy
  retries: 5         # 5 неудачных попыток подряд → unhealthy
  start_period: 10s  # первые 10 секунд не считать неудачи (время на старт)
```

### Kafka KRaft — ключевые переменные

```yaml
environment:
  # Уникальный ID кластера (любая строка, но одинаковая для всех нод)
  CLUSTER_ID: "finance-app-kafka-cluster-01"

  # Эта нода — и брокер (обрабатывает сообщения), и контроллер (управляет метаданными)
  # В production это разделяют на разные ноды
  KAFKA_PROCESS_ROLES: broker,controller

  # Голосование за лидера: нода 1 на порту 9093
  KAFKA_CONTROLLER_QUORUM_VOTERS: 1@kafka:9093

  # Для single-node кластера: replication factor = 1
  KAFKA_OFFSETS_TOPIC_REPLICATION_FACTOR: 1
```

### Grafana Provisioning — автоподключение Prometheus

```yaml
# infrastructure/grafana/provisioning/datasources/prometheus.yml
apiVersion: 1
datasources:
  - name: Prometheus
    type: prometheus
    access: proxy        # Grafana обращается к Prometheus сама (не через браузер)
    url: http://prometheus:9090  # Имя контейнера в Docker-сети
    isDefault: true      # По умолчанию использовать этот datasource
```

Без provisioning пришлось бы вручную добавлять Prometheus через UI Grafana после каждого пересоздания контейнера.

## Что нового можно узнать (ссылки)

- [Docker Compose Healthcheck](https://docs.docker.com/reference/compose-file/services/#healthcheck) — официальная документация по healthcheck
- [Kafka KRaft mode](https://kafka.apache.org/documentation/#kraft) — документация по работе Kafka без Zookeeper
- [Grafana Provisioning](https://grafana.com/docs/grafana/latest/administration/provisioning/) — автоматическая настройка Grafana через файлы

## Возможные проблемы и подводные камни

- **Docker Desktop должен быть запущен.** На macOS `docker compose up` упадёт с «Cannot connect to Docker daemon», если Docker Desktop не запущен. Запуск: `open -a Docker`.
- **Порты могут быть заняты.** Если на хосте уже работает PostgreSQL (порт 5432) или другой сервис, Docker не сможет пробросить порт. Поэтому мы используем нестандартные порты: 5441-5444 для БД.
- **Kafka стартует медленно (~20-30 секунд).** Healthcheck с `start_period: 30s` даёт время на инициализацию. Без этого Docker может пометить Kafka как unhealthy раньше времени.
- **`docker compose down` НЕ удаляет volumes.** Данные PostgreSQL и Kafka сохраняются между перезапусками. Для полной очистки: `docker compose down -v`.
- **Имя Docker-сети содержит имя проекта.** Docker Compose создаёт сеть `{directory_name}_{network_name}`. Если переименовать папку проекта, мониторинг перестанет видеть основную сеть.

## Связь с предыдущими шагами

Этот шаг использует:
- **Шаг 0.1** — структуру `infrastructure/` (nginx, prometheus, grafana, kafka)
- **architecture_overview.md, раздел 6** — список контейнеров, портов, volumes, сетей

На следующих шагах каждый микросервис будет подключаться к этой инфраструктуре:
- Auth Service → auth-db:5432 (внутри Docker-сети, порт контейнера)
- Portfolio Service → portfolio-db:5432 + kafka:29092
- И т.д.
