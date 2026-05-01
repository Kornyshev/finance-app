# 015. Фикс GET /planner/params — 200 с дефолтами вместо 404 для нового пользователя

**Дата:** 2026-05-01
**Шаг плана:** Технический долг (вне 22 шагов плана) — устранение UX-бага, выявленного на дашборде
**Время работы агента:** ~30 минут

## Что было сделано

`GET /api/v1/planner/params` для свежезарегистрированного пользователя
(который ещё не сохранял параметры планировщика) возвращал `404 Not Found`
с телом `PlannerParamsNotFoundException`. Это семантически неверно
(пустое состояние ≠ «ресурс не найден») и ломало UX дашборда: фронтенд
получал 404, виджет «Прогноз» оставался пустым.

Фикс — точечный, на стороне backend (`planner-service`):
изменён только сервис-слой `PlannerParamsService#getParams(userId)`. Вместо
`orElseThrow(...)` теперь `orElseGet(this::defaultParams)`, где
`defaultParams()` возвращает `PlannerParamsResponse` с нулевыми значениями
и `null` в служебных полях (`id`, `createdAt`, `updatedAt`).

Контроллер, репозиторий, маппер, DTO, схема БД и Liquibase **не тронуты** —
минимальное изменение по принципу маленьких итеративных шагов из CLAUDE.md.

### Изменённые / созданные файлы

| Файл | Что |
|------|-----|
| `services/planner-service/src/main/java/com/financeapp/planner/service/PlannerParamsService.java` | `getParams` теперь возвращает дефолтный DTO вместо исключения; добавлен приватный `defaultParams()`; убран импорт `PlannerParamsNotFoundException` |
| `services/planner-service/src/test/java/com/financeapp/planner/service/PlannerParamsServiceTest.java` | **Новый** — 2 unit-теста: «нет параметров → дефолты» и «параметры есть → результат маппера без изменений» |

Класс исключения `PlannerParamsNotFoundException` **не удалён**: он всё ещё
зарегистрирован в `GlobalExceptionHandler#handleParamsNotFound`. Это
безвредная подушка безопасности на случай, если кто-то добавит ещё один
сервис-метод и захочет бросать это исключение. Удалять — out of scope
рефакторинг.

## Какие технологии и концепции задействованы

- **HTTP 404 vs пустое состояние.** 404 семантически означает: «адрес не
  существует» или «по этому id ничего не найдено и это исключительная
  ситуация». Пустое состояние пользователя (ничего не сохранил → ожидаемо,
  не ошибка) — это `200 OK` с пустым/дефолтным телом. Именно так работают
  REST-эндпоинты типа «GET /preferences» в большинстве production-приложений.
  Аналогия из QA: ошибка ассерта vs пустой результат `findElement` —
  разные категории, разная обработка.

- **`Optional.map(...).orElseGet(...)`** — Java-идиоматичная замена
  `if/else` для «либо отдать преобразованный результат, либо посчитать
  дефолт». В отличие от `orElse(...)`, `orElseGet(...)` принимает
  `Supplier` и не вычисляет дефолт, если значение есть. Здесь это не
  принципиально (метод `defaultParams()` дёшев), но это считается best
  practice.

- **Lombok `@Builder`** — позволяет строить DTO с явным указанием полей
  без позиционного конструктора. Удобнее читать и легче расширять
  (добавление поля не ломает существующие билдеры).

- **Mockito + `verifyNoInteractions(...)`** — в тесте «нет параметров →
  дефолты» мы доказываем, что маппер вообще не вызывался. Это страховка
  от «ленивого» рефакторинга, который случайно прогонит null через
  маппер и упадёт NPE.

- **`@ExtendWith(MockitoExtension.class)`** — JUnit 5 расширение, которое
  инициализирует моки и `@InjectMocks` без явного `MockitoAnnotations.openMocks()`
  в `@BeforeEach`.

## Архитектурные решения в этом шаге

### Option A (плоские дефолты), а не Option B (флаг `configured`)

Альтернативой было добавить в `PlannerParamsResponse` поле
`boolean configured` (true / false). Не выбрано:
- Меняет публичный контракт DTO. Все уже работающие клиенты получили бы
  новое поле (Jackson простит, но всё равно изменение API).
- Фронтенд уже умеет различать «новый пользователь» по другим признакам
  (на дашборде «Настройте параметры в Планировщике» показывается всегда,
  без флага).
- Если в будущем понадобится флаг — добавим тогда; YAGNI.

Если бы в DTO нашлось поле с `@NotNull` валидацией на ответе (т.е.
сериализация null была бы запрещена), пришлось бы откатиться на Option B
и зафиксировать в `## Принятые допущения`. Проверка показала: в
`PlannerParamsResponse` нет валидационных аннотаций — все поля
сериализуются как `null`/`0` без проблем.

### Изменение в сервисе, а не в контроллере

Контроллер тонкий: `return ResponseEntity.ok(paramsService.getParams(userId))`.
Логика «что отдать, если в БД ничего нет» — это бизнес-логика, и её место
в сервисе. Контроллер не трогаем. Это соответствует слоистой архитектуре
из CLAUDE.md (Controller → Service → Repository).

### Не убираем `PlannerParamsNotFoundException` и его обработчик

Класс исключения, маппинг в 404 в `GlobalExceptionHandler`, импорт DTO
`ErrorResponse` — всё это формально стало мёртвым кодом. Но удаление —
отдельная задача очистки и не приносит функциональной ценности
прямо сейчас. Маленькие итеративные шаги: фикс — отдельно, чистка —
отдельно.

## Ключевые фрагменты кода с пояснениями

### Service-метод после фикса

```java
/**
 * Получить сохранённые параметры пользователя.
 * Если пользователь ещё не настраивал планировщик — возвращаем DTO
 * с нулевыми значениями вместо 404. «Пустое состояние» для нового
 * пользователя — нормальная ситуация, а не «ресурс не найден»:
 * фронтенд по этим нулям сам показывает подсказку «настройте параметры».
 */
public PlannerParamsResponse getParams(Long userId) {
    return paramsRepository.findByUserId(userId)
            .map(paramsMapper::toResponse)
            .orElseGet(this::defaultParams);
}

/**
 * DTO с дефолтными (нулевыми) значениями для пользователя без сохранённых параметров.
 * id и timestamps остаются null — это сигнал «параметры ещё не сохранялись».
 */
private PlannerParamsResponse defaultParams() {
    return PlannerParamsResponse.builder()
            .id(null)
            .initialCapital(BigDecimal.ZERO)
            .monthlySavings(BigDecimal.ZERO)
            .expectedReturn(BigDecimal.ZERO)
            .horizonYears(0)
            .createdAt(null)
            .updatedAt(null)
            .build();
}
```

`id == null` + `createdAt == null` фактически работают как неявный флаг
«не сохранено» — фронтенд может различить новые и сохранённые параметры,
если когда-нибудь понадобится, без изменения схемы DTO.

### Тест «нет параметров → дефолты»

```java
@Test
@DisplayName("getParams — нет сохранённых параметров → возвращает DTO с нулевыми значениями (не 404)")
void getParams_whenNoParamsExist_returnsDefaults() {
    Long userId = 42L;
    when(paramsRepository.findByUserId(userId)).thenReturn(Optional.empty());

    PlannerParamsResponse response = service.getParams(userId);

    assertThat(response).isNotNull();
    assertThat(response.getId()).isNull();
    assertThat(response.getInitialCapital()).isEqualByComparingTo(BigDecimal.ZERO);
    // ... остальные поля
    verifyNoInteractions(paramsMapper);
}
```

Ключевое: `verifyNoInteractions(paramsMapper)` — доказываем, что путь
«нет сущности → не лезем в маппер». Если кто-то случайно поменяет реализацию
на `findByUserId(userId).orElse(new PlannerParams()).map(toResponse)`,
тест упадёт и подскажет, что сломали контракт.

## Принятые допущения

Существенных допущений не было — Option A технически возможна (нет
`@NotNull` на полях DTO ответа), defaults однозначны (нулевые значения
для всех числовых полей, null для служебных).

## Обнаружено вне скоупа

### Side-эффект на `GET /api/v1/planner/projection`

Метод-эндпоинт `PlannerController#getProjection` вызывает тот же
`paramsService.getParams(userId)`. До фикса: для пользователя без
параметров эндпоинт возвращал 404 (через выброс исключения). После фикса:
эндпоинт получит DTO с нулями, прогонит расчёт через
`ProjectionCalculationService.calculate(0, 0, 0, 0)` и вернёт **200** с
пустым прогнозом (`yearlyData = []`, `finalCapital = 0`).

В Javadoc-комментарии контроллера явно написано: «Возвращает 404, если
параметры не сохранены». После моего фикса это уже неправда — комментарий
устарел, но **трогать его — out of scope** по условию задачи (поправить
только `GET /params`).

Анализ влияния на фронтенд: `DashboardView.loadForecast()` (фикс из шага
014) сначала вызывает `getParams()`, потом `getProjection()`. Раньше оба
вернули бы 404, попадали в `catch` → виджет показывал «Настройте
параметры». Теперь оба возвращают 200 с нулями → виджет покажет «прогноз
~0 ₽» вместо подсказки. Это новый минорный UX-баг.

**Рекомендация для отдельной задачи:**
- Либо обновить `getProjection` так, чтобы он возвращал 404 / 204 / пустой
  список явно, когда параметры не сохранены (по `params.getId() == null`).
- Либо в `DashboardView` различать «реально пользовательский прогноз» и
  «нулевой» по флагу из `params.id == null` и продолжать показывать
  подсказку.
- Либо оставить как есть — пустой график тоже валидное состояние, но
  тогда обновить устаревший Javadoc контроллера.

Согласно CLAUDE.md я **STOP** и не правлю это в текущей задаче. Передаю
владельцу проекта на решение.

### Мёртвый код после фикса

Класс `PlannerParamsNotFoundException` и его обработчик
`GlobalExceptionHandler#handleParamsNotFound` больше не достижимы
из текущего кода. Удаление — отдельная задача чистки.

## Что нового можно узнать (ссылки)

- [Martin Fowler — Avoid Returning Null](https://www.martinfowler.com/articles/refactoring-helper-classes.html#NullObject) — паттерн Null Object: вернуть «пустой» объект вместо null/исключения.
- [REST API Design — 404 vs Empty Response](https://stackoverflow.blog/2020/03/02/best-practices-for-rest-api-design/) — когда 404 уместен, а когда лучше 200 с пустым телом.
- [Java `Optional` — `orElse` vs `orElseGet`](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/util/Optional.html#orElseGet(java.util.function.Supplier)) — почему `orElseGet` предпочтительнее, когда дефолт «дорогой» в вычислении.
- [Mockito `verifyNoInteractions`](https://javadoc.io/doc/org.mockito/mockito-core/latest/org/mockito/Mockito.html#verifyNoInteractions(java.lang.Object...)) — доказываем, что мок вообще не вызывался.

## Возможные проблемы и подводные камни

- **Семантическая двусмысленность нулей.** Если пользователь *явно сохранил*
  `initialCapital = 0` (нелепо, но возможно), фронтенд не отличит его от
  «не сохранял ничего». Сейчас это не проблема, потому что фронтенд не
  пытается различить эти случаи. Если когда-нибудь понадобится — добавить
  `boolean configured` поле или различать по `id == null`.
- **`@NotNull`-валидация в `PlannerParamsRequest`** запрещает PUT с нулём
  на этих полях (initialCapital `@DecimalMin("0.01")` и т.п.). То есть
  пользователь физически не может сохранить «нулевые» параметры — значит
  семантическая двусмысленность из предыдущего пункта на практике
  невозможна.
- **`getProjection`** теперь не возвращает 404 — см. секцию
  `## Обнаружено вне скоупа`. Это потенциально влияет на DashboardView.
- **Кэш фронтенда**: если фронт раньше где-то жёстко обрабатывал 404
  (например, в API-клиенте) — после фикса этот код станет мёртвым. Не моя
  забота, но стоит проверить при следующей фронт-задаче.

## Связь с предыдущими шагами

- Шаг **014** (фикс Kafka deserialization): тот фикс относился к Kafka,
  но в этой же сессии я ранее правил `DashboardView.loadForecast()`,
  чтобы он подгружал реальные параметры пользователя через
  `GET /planner/params`. Тогда выяснилось, что для нового пользователя
  endpoint отвечает 404 — фронт обрабатывал это через `try/catch` и
  показывал подсказку. Этот шаг (015) устраняет источник 404 в backend,
  что является правильным архитектурным решением.
- Шаг **008** (Planner Service) — изначально 404 был задизайнен как
  «параметры не найдены». Сейчас архитектура переосмыслена: пустое
  состояние — это нормально для нового пользователя, не ошибка.
- Шаг **013** (system analysis) — `api-specification.md` для эндпоинта
  `GET /planner/params` указывает «404 если нет параметров». После
  этого фикса спецификация устарела — обновление документации логично
  отнести к отдельной задаче чистки.

## Верификация

### Unit-тесты

```bash
docker run --rm -v $PWD:/app -w /app eclipse-temurin:21-jdk-alpine \
  sh -c "./gradlew :services:planner-service:test --console=plain --no-daemon"
```

Результат: `BUILD SUCCESSFUL in 1m 41s`. Все 5 существующих тестов
`ProjectionCalculationServiceTest` + 2 новых
`PlannerParamsServiceTest` прошли.

(Хостовый Gradle падает на этапе configuration из-за известной
несовместимости локального JDK 25 с Gradle 8.12 — поэтому тесты
прогоняются внутри Docker-контейнера с JDK 21, как делает реальная
docker-compose сборка.)

### Curl: пользователь без сохранённых параметров

```bash
TOKEN=<свежий токен только что зарегистрированного пользователя>
curl -i http://localhost/api/v1/planner/params -H "Authorization: Bearer $TOKEN"
```

Ответ:
```
HTTP/1.1 200 OK
Content-Type: application/json

{"id":null,"initialCapital":0,"monthlySavings":0,"expectedReturn":0,"horizonYears":0,"createdAt":null,"updatedAt":null}
```

### Curl: regression — пользователь с сохранёнными параметрами

```bash
curl -X PUT http://localhost/api/v1/planner/params -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"initialCapital":5000000,"monthlySavings":100000,"expectedReturn":12,"horizonYears":15}'

curl -i http://localhost/api/v1/planner/params -H "Authorization: Bearer $TOKEN"
```

Ответ:
```
HTTP/1.1 200 OK
{"id":1,"initialCapital":5000000.00,"monthlySavings":100000.00,"expectedReturn":12.0000,"horizonYears":15,"createdAt":"...","updatedAt":"..."}
```

Реальные значения, не дефолты. Регрессии нет.
