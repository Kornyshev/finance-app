# CLAUDE.md — Инструкции для агента

> Этот файл читается агентом (Claude Code) автоматически при каждом запуске.
> Все правила обязательны к исполнению.

---

## Проект

**Finance App** — учебный микросервисный проект для управления личными финансами.
Владелец проекта — QA Automation Engineer, изучающий full-stack разработку.

## Документация

Перед началом любой задачи — прочитай релевантные документы:
- `docs/architecture/architecture_overview.md` — архитектура, микросервисы, БД, Kafka
- `docs/analytics/mvp_decisions.md` — принятые решения по MVP
- `docs/analytics/business_requirements.md` — бизнес-требования
- `docs/analytics/analytics_approach.md` — подход к аналитике (User Stories, Acceptance Criteria)
- `docs/implementation_plan.md` — пошаговый план реализации

## Язык

- **Код** (переменные, методы, классы): English
- **Комментарии в коде**: Русский (учебный проект)
- **Документация**: Русский
- **Git commits**: English (формат: `feat: add trade CRUD to portfolio-service`)

## Стек

- Backend: Java 21, Spring Boot 3.x, Gradle Kotlin DSL
- Frontend: Vue 3, TypeScript, Vite, Tailwind CSS
- DB: PostgreSQL 15, Liquibase (YAML)
- Messaging: Apache Kafka (KRaft)
- Auth: Spring Security + JWT
- Monitoring: Spring Actuator + Prometheus + Grafana

## Стандарты кода

- Слоистая архитектура: Controller → Service → Repository
- DTO для входных/выходных данных (никогда не возвращать Entity напрямую)
- Валидация через Jakarta Validation (@Valid, @NotNull, @Size и т.д.)
- Exception handling через @ControllerAdvice
- Каждый сервис — отдельный Spring Boot проект в `services/`
- Unit-тесты обязательны для Service-слоя (JUnit 5 + Mockito)

## Правила для Git

- Атомарные коммиты: один коммит — одно логическое изменение
- Не коммитить: .env файлы с реальными секретами, node_modules, build артефакты

---

## ОБЯЗАТЕЛЬНО: Учебный журнал (Learning Journal)

**После каждой выполненной задачи** агент ОБЯЗАН создать файл учебного журнала.

### Расположение
```
docs/learning-journal/
├── 001_project_structure.md
├── 002_docker_compose_infra.md
├── 003_auth_service.md
├── ...
```

### Формат файла

```markdown
# [Номер]. [Название шага]

**Дата:** [дата]
**Шаг плана:** [ссылка на шаг из implementation_plan.md]
**Время работы агента:** [примерная оценка]

## Что было сделано

[Краткое описание: какие файлы созданы/изменены, что реализовано]

## Какие технологии и концепции задействованы

[Список технологий с кратким объяснением ЗАЧЕМ каждая нужна в этом контексте]

Пример:
- **Spring Data JPA** — ORM-фреймворк для работы с БД. Позволяет описывать таблицы как Java-классы (Entity) и автоматически генерирует SQL-запросы через интерфейсы Repository.
- **Liquibase** — инструмент для версионирования схемы БД. Работает как "git для базы данных": каждое изменение описывается в changelog-файле и применяется автоматически при старте приложения.

## Архитектурные решения в этом шаге

[Какие решения были приняты и ПОЧЕМУ. Какие альтернативы существовали.]

## Ключевые фрагменты кода с пояснениями

[2-3 самых важных/интересных фрагмента кода с подробными комментариями]

```java
// Пример: почему используем @Transactional здесь
@Transactional
public TradeResponse createTrade(Long userId, TradeRequest request) {
    // Сохраняем сделку и пересчитываем позицию в одной транзакции,
    // чтобы данные всегда были консистентны.
    // Если пересчёт упадёт — сделка тоже откатится.
    Trade trade = tradeMapper.toEntity(request, userId);
    tradeRepository.save(trade);
    recalculatePosition(userId, request.getTicker());
    return tradeMapper.toResponse(trade);
}
```

## Что нового можно узнать (ссылки)

[2-3 ссылки на документацию или статьи для углублённого изучения]

## Возможные проблемы и подводные камни

[Что может пойти не так, на что обратить внимание]

## Связь с предыдущими шагами

[Как этот шаг связан с тем, что было сделано раньше]
```

### Правила нумерации
- Трёхзначный номер с ведущими нулями: 001, 002, ..., 010, ...
- Номер ВСЕГДА инкрементируется — посмотри последний файл в `docs/learning-journal/` и возьми следующий номер
- Если папка пустая — начинай с 001

### Правила содержания
- Писать на русском (это учебный материал)
- Объяснять так, будто читатель — опытный QA-инженер, но начинающий в backend/frontend разработке
- Не просто ПЕРЕЧИСЛЯТЬ технологии, а ОБЪЯСНЯТЬ зачем каждая нужна
- Приводить аналогии с QA/тестированием, где уместно
- Фрагменты кода — с подробными комментариями

---

## Структура проекта

```
finance-app/
├── services/           # Микросервисы (Spring Boot)
│   ├── api-gateway/
│   ├── auth-service/
│   ├── portfolio-service/
│   ├── planner-service/
│   ├── networth-service/
│   └── market-data-service/
├── frontend/           # Vue.js SPA
├── infrastructure/     # Docker, Nginx, Prometheus, Grafana, Kafka конфиги
├── docs/               # Документация
│   ├── analytics/      # BA и SA документы
│   ├── architecture/   # Архитектура, ADR, диаграммы
│   ├── api/            # API-спецификации
│   ├── guides/         # Гайды и планы
│   └── learning-journal/  # Учебный журнал (создаётся автоматически)
├── tests/              # E2E, performance, contract тесты (позже)
├── docker-compose.yml
└── CLAUDE.md           # ← ЭТОТ ФАЙЛ
```
