# Troubleshooting — что делать, если что-то не работает

Сборник типичных проблем при запуске и отладке Finance App, плюс готовые команды для диагностики.

---

## Быстрая диагностика

Если «всё сломалось» — начните с этих 3 шагов:

```bash
# 1. Какой статус контейнеров?
docker compose ps

# 2. Что в логах за последние 100 строк (всех сервисов)?
docker compose logs --tail=100

# 3. Если ситуация безнадёжна — полная переустановка:
docker compose down -v
docker compose up -d --build
```

---

## 1. Контейнер не запускается / сразу падает

**Симптом:** в `docker compose ps` контейнер в статусе `Exited (N)` или `Restarting`.

**Шаги:**

```bash
# 1. Посмотреть последние логи
docker compose logs --tail=200 <service-name>

# 2. Запустить в foreground (видно stdout сразу)
docker compose up <service-name>
```

**Типичные причины:**

| Симптом в логах | Причина | Решение |
|-----------------|---------|---------|
| `Connection refused` к БД | БД ещё не готова | Подождать (healthcheck решает) или перезапустить сервис |
| `Liquibase failed: ChangeLogParseException` | Битая миграция в `db/changelog/` | Проверить YAML-синтаксис, запустить локально `./gradlew :services:<svc>:test` |
| `Address already in use: 0.0.0.0:8081` | Внутри контейнера два процесса на одном порту | Очень редко; обычно решается `docker compose down && docker compose up -d` |
| `OutOfMemoryError` | Не хватает RAM (особенно при сборке) | Увеличить Memory в Docker Desktop до 8 GB+ |
| `no main manifest attribute` | Сломан JAR | Очистить кэш сборки: `./gradlew clean && docker compose build --no-cache <svc>` |

---

## 2. Порт занят на хосте

**Симптом:**
```
Error response from daemon: Bind for 0.0.0.0:8080 failed: port is already allocated
```

**Найти, кто занял порт:**
```bash
lsof -i :8080
# или
sudo lsof -nP -iTCP:8080 -sTCP:LISTEN
```

**Решения:**

1. Завершить процесс, занимающий порт:
   ```bash
   kill <PID>
   ```
2. Поменять порт на хосте через `.env`:
   ```bash
   # .env
   AUTH_DB_PORT=5541       # вместо 5441
   ```
   Имена переменных см. в `.env.example`. Для портов backend (8080–8085) — нужно править `docker-compose.yml` напрямую (там сейчас захардкожены `"8081:8081"` и т.п.).

3. Часто конфликты вызывает другой docker-проект: `docker ps` покажет все запущенные контейнеры.

---

## 3. PostgreSQL: Liquibase ошибки

### Симптом: `Validation Failed: 1 changes have validation failures`

**Причина:** ранее применённая миграция была отредактирована (изменился `md5sum`), но БД хранит старый чексуммирующий хеш в таблице `databasechangelog`.

**Решение (для dev-окружения):**
```bash
docker compose down -v       # удалить тома БД
docker compose up -d         # БД создастся заново, миграции применятся с нуля
```

### Симптом: `relation "users" does not exist`

**Причина:** Liquibase не отработал, но `ddl-auto: validate` уже искал таблицу.

**Решение:** проверить логи `auth-service`:
```bash
docker compose logs auth-service | grep -i liquibase
```

Если миграция не применилась — см. предыдущий пункт (полная очистка).

### Подключиться к БД и посмотреть changelog

```bash
docker exec -it finance-auth-db psql -U postgres -d auth_db \
  -c "SELECT id, author, filename, dateexecuted FROM databasechangelog;"
```

---

## 4. Kafka не подключается

### Симптом: `Connection to node -1 (kafka:29092) could not be established`

**Шаги:**

```bash
# 1. Здоров ли Kafka-контейнер?
docker compose ps kafka
docker compose logs --tail=100 kafka

# 2. Healthcheck
docker exec finance-kafka \
  kafka-broker-api-versions --bootstrap-server localhost:9092

# 3. Видит ли его другой сервис изнутри сети?
docker exec finance-portfolio-service ping -c 2 kafka
```

### Симптом: producer/consumer работает, но топики не создаются

**Причина:** kafka-init упал.

```bash
docker compose logs finance-kafka-init
```

Если упал — пересоздать топики руками:
```bash
docker exec finance-kafka kafka-topics --create \
  --bootstrap-server kafka:29092 \
  --topic market-data.quotes --partitions 3 --replication-factor 1 \
  --config cleanup.policy=compact
```

### Симптом: consumer не получает сообщения

**Проверка lag:**
```bash
docker exec finance-kafka \
  kafka-consumer-groups --bootstrap-server kafka:29092 \
  --describe --group portfolio-service
```

Если `LAG = 0` и сообщений в топике нет — проверьте, что producer (market-data-service) их отправляет:
```bash
docker compose logs market-data-service | grep -i sent
```

Принудительная отправка котировки руками — в [service-testing-guide.md](service-testing-guide.md#kafka--практическое-тестирование).

### Симптом: `ClassCastException` или `Unable to deserialize` в consumer

**Причина:** trusted packages не настроены или `__TypeId__` header не совпадает.

```bash
docker compose logs portfolio-service | grep -i deserial
```

Проверить настройки в `services/portfolio-service/src/main/resources/application.yml`, секция `spring.kafka.consumer.properties.spring.json.trusted.packages` — должно быть `*` или явный пакет producer-а.

---

## 5. API Gateway возвращает 503 Service Unavailable

**Причина:** downstream-сервис недоступен (упал или ещё не стартовал).

```bash
# 1. Проверить статус всех сервисов
docker compose ps

# 2. Посмотреть, какие маршруты сконфигурированы
curl -s http://localhost:8080/actuator/gateway/routes | jq .

# 3. Проверить downstream напрямую
curl -i http://localhost:8082/actuator/health   # portfolio-service
```

Если downstream `unhealthy` — лезть в его логи (`docker compose logs <svc>`).

**Порядок старта в docker-compose:**
- `auth-service` стартует после `auth-db (healthy)`
- `api-gateway` — после `auth-service (healthy)`
- `portfolio-service` — после `portfolio-db (healthy) + kafka (healthy)`
- `networth-service` — после `networth-db + portfolio-service (healthy)`

При первом запуске ждите 1–3 минуты — Spring Boot стартует не быстро.

---

## 6. API Gateway возвращает 401 Unauthorized

**Причина:** проблема с JWT.

| Симптом | Причина | Решение |
|---------|---------|---------|
| `401 Missing or invalid Authorization header` | Не передан заголовок | Добавить `-H "Authorization: Bearer $TOKEN"` |
| `401 Token expired` | access-токен истёк (1 час) | Получить новый через `/api/v1/auth/refresh` |
| `401 Invalid signature` | Разные `JWT_SECRET` у auth-service и api-gateway | Проверить env: `docker compose exec auth-service env | grep JWT`, то же для gateway |
| `401` на `/api/v1/auth/login` | Маловероятно (login публичен) | Проверить, что запрос реально приходит на login, а не на другой путь |

Декодировать токен (без проверки подписи) можно через https://jwt.io.

---

## 7. Фронтенд не загружается

### Симптом: `localhost` показывает белый экран или 502

```bash
# 1. Запущен ли frontend-контейнер?
docker compose ps frontend
docker compose logs frontend

# 2. Отдаётся ли html?
curl -s http://localhost | head -20
```

### Симптом: UI открывается, но запросы /api/* падают с 502

**Причина:** nginx внутри frontend-контейнера не может подключиться к `api-gateway:8080`.

```bash
# Проверить, видит ли frontend gateway:
docker exec finance-frontend wget -qO- http://api-gateway:8080/actuator/health

# Если нет — оба контейнера должны быть в одной сети:
docker network inspect finance-app_finance-app-network
```

### Симптом: CORS ошибки в консоли браузера

CORS настроен только для `http://localhost:5173` (Vite dev). При запуске через Docker UI идёт по `http://localhost` и проксируется nginx — CORS не нужен. Если упорно лезет CORS — значит фронт обращается к gateway напрямую (`http://localhost:8080/...`) вместо `/api/...`. Проверьте `frontend/src/api/axios.ts`.

---

## 8. Docker Desktop на macOS — типичные проблемы

### "Out of disk space" / "no space left on device"

```bash
# Очистить неиспользуемые образы и контейнеры
docker system prune -a --volumes

# Проверить занятое место
docker system df
```

В Docker Desktop: **Settings → Resources → Disk image size** — увеличить до 60+ GB.

### Сборка очень медленная

- Включите **Use Rosetta for x86/amd64 emulation on Apple Silicon** (Settings → General) — на M-чипах обычно ускоряет.
- Для Java-сборки: используйте Gradle daemon на хосте (`./gradlew build`) и только потом `docker compose up`. Ещё быстрее — multi-stage Dockerfile с кэшем зависимостей (уже сделано).

### DNS-резолвинг внутри контейнеров не работает

```bash
docker exec finance-portfolio-service nslookup kafka
# должно вернуть IP из подсети 172.x.x.x
```

Если не работает — Docker Desktop → **Settings → Troubleshoot → Reset to factory defaults** (последняя мера).

### Контейнер «висит» в `Created`

```bash
docker compose down
docker compose up -d
```

Иногда помогает только перезапуск Docker Desktop.

---

## 9. Сборка Gradle падает

### Симптом: `Unsupported class file major version 65`

**Причина:** Gradle запускается на Java < 21.

```bash
java -version          # должен показать 21
echo $JAVA_HOME
```

Установите JDK 21 через `sdk install java 21-tem` (SDKMAN) или `brew install openjdk@21`.

### Симптом: `Could not resolve all dependencies`

```bash
./gradlew --refresh-dependencies build
```

Проверить интернет/прокси.

---

## 10. JWT — особенности

- **Access-токен живёт 1 час** (`access-expiration: 3600000` в `auth-service/application.yml`)
- **Refresh-токен живёт 30 дней** (`refresh-expiration: 2592000000`)
- **Refresh token rotation:** при каждом `/refresh` старый refresh инвалидируется, выдаётся новый
- **Секрет (JWT_SECRET) должен быть одинаковым** у `auth-service` и `api-gateway` — переопределить можно через `.env`

Посмотреть текущий секрет в работающем контейнере:
```bash
docker compose exec auth-service env | grep JWT_SECRET
docker compose exec api-gateway   env | grep JWT_SECRET
```

Они должны совпадать. Если нет — поправьте `.env` и `docker compose up -d` (без `down`).

---

## 11. Данные потерялись после перезапуска

`docker compose down` сохраняет тома, `docker compose down -v` — удаляет.

Список томов:
```bash
docker volume ls | grep finance-app
```

Бэкап БД:
```bash
docker exec finance-portfolio-db \
  pg_dump -U postgres portfolio_db > portfolio_backup.sql
```

Восстановление:
```bash
docker exec -i finance-portfolio-db \
  psql -U postgres portfolio_db < portfolio_backup.sql
```

---

## 12. «Чистая» переустановка

Когда уже непонятно, что сломалось:

```bash
# Полная остановка и очистка томов
docker compose down -v

# Очистка образов проекта (опционально)
docker images | grep finance | awk '{print $3}' | xargs docker rmi

# Полная пересборка без кэша
docker compose build --no-cache

# Запуск
docker compose up -d
```

Если даже это не помогло:
```bash
docker system prune -a --volumes    # снесёт ВСЁ кэшированное по Docker
```

---

## Куда идти дальше

- [local-setup.md](local-setup.md) — полное руководство по запуску
- [service-testing-guide.md](service-testing-guide.md) — проверка каждого сервиса
- [docs/architecture/architecture_overview.md](../architecture/architecture_overview.md) — архитектура
