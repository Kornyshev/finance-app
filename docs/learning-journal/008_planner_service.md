# 008. Planner Service — планировщик капитала

**Дата:** 2026-03-13
**Шаг плана:** Step 2 — Planner Service (из implementation_plan.md)
**Время работы агента:** ~20 минут

## Что было сделано

Реализован Planner Service — микросервис для планирования роста капитала. Это самый простой сервис в проекте: без Kafka, без Spring Security, без зависимостей от других сервисов.

**Созданные файлы:**
- `build.gradle.kts` — добавлены micrometer-prometheus и H2 для тестов
- `application.yml` — профили local/docker/test + open-in-view: false
- Liquibase миграция: таблица `planner_params` с unique constraint на `user_id`
- Entity: `PlannerParams` (один набор параметров на пользователя)
- DTOs: `PlannerParamsRequest`, `PlannerParamsResponse`, `ProjectionRequest`, `ProjectionResponse`, `YearlyDataPoint`, `ErrorResponse`
- Exception: `PlannerParamsNotFoundException`, `GlobalExceptionHandler`
- Repository: `PlannerParamsRepository` (findByUserId)
- Mapper: `PlannerParamsMapper` (toEntity, toResponse, updateEntity)
- Services: `PlannerParamsService` (CRUD с upsert), `ProjectionCalculationService` (расчёт прогноза)
- Controller: `PlannerController` (4 эндпоинта)
- Тесты: `ProjectionCalculationServiceTest` (5 тестов)

## Какие технологии и концепции задействованы

- **BigDecimal** — класс Java для точной арифметики с десятичными числами. В отличие от `double`, не теряет точность при финансовых расчётах. Например, `0.1 + 0.2` в double даёт `0.30000000000000004`, а в BigDecimal — ровно `0.3`. Для финансовых приложений это критически важно.

- **Upsert-паттерн** — подход "создать или обновить". Вместо отдельных POST (создание) и PUT (обновление), один PUT-эндпоинт проверяет: есть запись → обновляем, нет → создаём. Упрощает API и клиентский код: фронтенд просто отправляет PUT, не думая, есть ли уже запись.

- **Stateless endpoint** — POST `/calculate` принимает параметры в теле запроса и возвращает расчёт, ничего не сохраняя в БД. Идеально для интерактивных элементов (ползунки на фронтенде), где результат нужен мгновенно и часто меняется.

- **Liquibase unique constraint** — ограничение на уровне БД, гарантирующее один набор параметров на пользователя. Даже если два запроса придут одновременно, БД не даст создать дубликат (аналог assertion на уровне данных).

- **@CreationTimestamp / @UpdateTimestamp** — аннотации Hibernate для автоматического заполнения дат создания и обновления. Не нужно вручную устанавливать `LocalDateTime.now()`.

## Архитектурные решения в этом шаге

### Один набор параметров на пользователя
**Решение:** `userId` с unique constraint. PUT делает upsert.
**Почему:** Пользователю нужен один активный набор параметров для планирования. Множественные наборы усложнили бы UX без явной выгоды в MVP.
**Альтернатива:** Множественные планы (как портфели) — можно добавить позже.

### Два способа расчёта прогноза
**Решение:** POST `/calculate` (stateless) и GET `/projection` (по сохранённым параметрам).
**Почему:** Stateless endpoint нужен для интерактивных ползунков — пользователь двигает слайдер, фронтенд мгновенно отправляет запрос и показывает результат. GET `/projection` — для сохранённого плана (дашборд, отчёт).

### ProjectionCalculationService без зависимостей
**Решение:** Чистый расчётный сервис без `@Autowired`, репозиториев и внешних зависимостей.
**Почему:** Делает сервис тривиально тестируемым (не нужны моки), переиспользуемым и предсказуемым. Аналогия из QA: это как utility-метод в тестовом фреймворке — принимает данные, возвращает результат, без side effects.

## Ключевые фрагменты кода с пояснениями

### Формула помесячного начисления доходности

```java
// Месячная ставка = годовая / 100 / 12
// Для 10% годовых: 10 / 100 / 12 = 0.00833...
BigDecimal monthlyRate = annualReturn
        .divide(BigDecimal.valueOf(100), CALC_SCALE, RoundingMode.HALF_UP)
        .divide(BigDecimal.valueOf(12), CALC_SCALE, RoundingMode.HALF_UP);

// Каждый месяц: капитал * ставка = доход, затем прибавляем доход + пополнение
for (int month = 1; month <= 12; month++) {
    BigDecimal investmentReturn = capital.multiply(monthlyRate);
    capital = capital.add(investmentReturn).add(monthlySavings);
}
```

**Зачем CALC_SCALE = 10:** BigDecimal.divide() ОБЯЗАТЕЛЬНО требует указания scale и RoundingMode. Без них `1 / 3` бросит `ArithmeticException` (бесконечная десятичная дробь). CALC_SCALE = 10 — высокая точность для промежуточных вычислений, результат округляется до 2 знаков для отображения.

### Upsert в PlannerParamsService

```java
@Transactional
public PlannerParamsResponse saveOrUpdateParams(Long userId, PlannerParamsRequest request) {
    // Ищем существующие параметры
    PlannerParams params = paramsRepository.findByUserId(userId).orElse(null);

    if (params == null) {
        // Первый раз — создаём новую запись
        params = paramsMapper.toEntity(request, userId);
    } else {
        // Уже есть — обновляем поля (id и timestamps сохраняются)
        paramsMapper.updateEntity(params, request);
    }

    params = paramsRepository.save(params);
    return paramsMapper.toResponse(params);
}
```

**Зачем @Transactional:** Хотя здесь нет сложной многошаговой логики, `@Transactional` гарантирует, что findByUserId + save выполняются в одной транзакции. Без неё в условиях конкурентных запросов два потока могли бы оба получить `null` и попытаться создать дубликат (unique constraint спасёт, но с ошибкой вместо graceful upsert).

### Тест без моков — чистая математика

```java
// Сервис создаётся напрямую, без Spring и без моков
private final ProjectionCalculationService service = new ProjectionCalculationService();

@Test
void calculate_initialCapitalOnly_compoundMonthly() {
    ProjectionResponse result = service.calculate(
            new BigDecimal("1000000"), BigDecimal.ZERO, new BigDecimal("10"), 10);

    // Допуск ±100₽ — помесячное начисление даёт ~2,707,041₽
    assertThat(result.getFinalCapital().doubleValue())
            .isCloseTo(2707041.0, Offset.offset(100.0));
}
```

**Почему без моков:** `ProjectionCalculationService` — чистая функция (принимает данные, возвращает результат, нет зависимостей). Аналогия из QA: это как тестирование калькулятора — не нужен Selenium, достаточно вызвать метод и проверить результат.

## Что нового можно узнать (ссылки)

- [BigDecimal в Java — официальная документация](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/math/BigDecimal.html) — почему double не подходит для финансов
- [Spring Data JPA — Query Methods](https://docs.spring.io/spring-data/jpa/reference/jpa/query-methods.html) — как Spring автоматически генерирует запросы по имени метода (findByUserId → SELECT * WHERE user_id = ?)

## Возможные проблемы и подводные камни

1. **BigDecimal.divide без scale** — самая частая ошибка. `new BigDecimal("1").divide(new BigDecimal("3"))` бросит `ArithmeticException`. ВСЕГДА указывать scale и RoundingMode.

2. **Конкуренция при upsert** — если два запроса одновременно попытаются создать параметры для одного userId, unique constraint отклонит второй. В MVP это приемлемо; в продакшене можно использовать `INSERT ... ON CONFLICT UPDATE` на уровне SQL.

3. **Точность формулы** — помесячное начисление (monthly compounding) даёт другой результат, чем годовое. 1M₽ при 10% за 10 лет: помесячное → ~2,707,041₽, годовое → ~2,593,742₽. Разница ~113K₽. Важно документировать, какая формула используется.

4. **Отрицательная доходность** — формула корректно обрабатывает отрицательные значения expectedReturn (капитал уменьшается), но стоит добавить пометку на UI.

## Связь с предыдущими шагами

- **Шаг 001 (структура):** Использует монорепо-структуру с stub-файлами — PlannerServiceApplication.java, Dockerfile, пустые пакеты с .gitkeep уже были готовы.
- **Шаг 002 (Docker Compose):** planner-db (PostgreSQL, порт 5443) уже настроен в docker-compose.yml.
- **Шаг 006 (Portfolio Service):** Повторяет те же паттерны — слоистая архитектура (Controller → Service → Repository), DTO/Entity разделение, GlobalExceptionHandler, X-User-Id из API Gateway. Planner Service проще: нет Kafka, нет пересчёта позиций, один entity вместо трёх.
- **Следующий шаг:** Kafka-интеграция для market-data → portfolio, или Networth Service для объединения данных.
