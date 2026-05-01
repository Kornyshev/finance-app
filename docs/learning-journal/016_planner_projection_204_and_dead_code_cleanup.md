# 016. Семантика пустого состояния в /planner/projection (204) + чистка мёртвого кода

**Дата:** 2026-05-01
**Шаг плана:** Технический долг — финализация семантики empty-state в planner-service
**Время работы агента:** ~30 минут

## Что было сделано

Две связанные правки в `planner-service`, оформленные одной задачей,
потому что вторая (чистка мёртвого кода) — прямое следствие первой.

### Fix 1 — `GET /api/v1/planner/projection` возвращает 204 для нового пользователя

После задачи **015** метод `paramsService.getParams(userId)` для пользователя
без сохранённых параметров возвращает дефолтный DTO с нулями и `id == null`.
Эндпоинт `/projection` использует тот же сервис-метод и до сих пор бездумно
прогонял эти нули через `ProjectionCalculationService.calculate(0,0,0,0)`,
возвращая семантически пустой 200 с `finalCapital=0`. Это ломало UX
дашборда: фронтенд получал «успешный» прогноз с нулями вместо ошибки и
не показывал подсказку «Настройте параметры в Планировщике».

Теперь контроллер проверяет `params.getId() == null` и возвращает
**`204 No Content`** с пустым телом. Расчёт прогноза вообще не запускается —
это и логически правильно (не было параметров — не было расчёта), и
немного дешевле.

### Fix 2 — Удалён мёртвый код `PlannerParamsNotFoundException` + его обработчик

Класс `PlannerParamsNotFoundException` стал мёртвым после задачи 015 —
сервис-слой больше не выбрасывает это исключение нигде. `@ExceptionHandler`
для него в `GlobalExceptionHandler` тоже не вызывается. Оба удалены.

Перед удалением выполнен `grep -rn "PlannerParamsNotFoundException"
services/planner-service/` — после задачи 015 нашлись ровно две точки:
сама декларация класса и его handler. После удаления grep возвращает 0
совпадений.

### Изменённые / созданные / удалённые файлы

| Файл | Тип | Что |
|------|-----|-----|
| `services/planner-service/src/main/java/com/financeapp/planner/controller/PlannerController.java` | M | В `getProjection`: проверка `params.id == null` → `ResponseEntity.noContent()`; обновлён Javadoc |
| `services/planner-service/src/main/java/com/financeapp/planner/exception/PlannerParamsNotFoundException.java` | D | Удалён — мёртвый код |
| `services/planner-service/src/main/java/com/financeapp/planner/exception/GlobalExceptionHandler.java` | M | Удалён `@ExceptionHandler(PlannerParamsNotFoundException.class)` и неиспользуемый импорт |
| `services/planner-service/src/test/java/com/financeapp/planner/controller/PlannerControllerTest.java` | A (new) | 2 unit-теста: `getProjection_whenNoParamsExist_returns204` и `getProjection_whenParamsExist_returns200WithProjection` (regression) |

## Какие технологии и концепции задействованы

- **HTTP 204 No Content vs 200/OK с пустым телом vs 404 Not Found.** Это
  семантически разные ответы:
  - `200 OK` + пустой/нулевой объект — «успех, есть данные, но они нулевые».
    В нашем случае вводит фронт в заблуждение (нулевой прогноз — валидный?).
  - `404 Not Found` — «адресуемого ресурса нет». Подходит, если ресурс
    был и его удалили, или его никогда не существовало по этому id.
    Пустое состояние нового пользователя — не тот случай.
  - `204 No Content` — «запрос обработан, ответа нет». Идеально подходит
    для «параметры не настроены, прогноза тоже нет». Фронт по статус-коду
    однозначно различает «есть данные» / «нет данных».

- **Маркер «не сохранено» через `id == null`** — преднамеренный дизайн из
  задачи 015: вместо нового поля `boolean configured` в DTO используется
  факт «id присвоен только при сохранении в БД, до этого null».
  Этот же паттерн встречается в JPA: `@GeneratedValue` присваивает id
  только после `repository.save(...)`. Использование такого маркера —
  легитимная практика; альтернатива (флаг) добавила бы поле в DTO без
  необходимости.

- **Ripple effect (волновой эффект изменений в shared call paths).** Один
  публичный метод сервиса (`getParams`) использовался в двух эндпоинтах
  (`/params` и `/projection`). Изменение его контракта в задаче 015
  изменило поведение обоих, но автор задачи 015 явно зафиксировал это в
  `## Обнаружено вне скоупа`. Эта задача (016) закрывает «волну».

- **Mockito `verifyNoInteractions(mock)` vs `verify(mock, never()).method(...)`.**
  Первое строже — доказывает, что мок **вообще** не вызывался. Идеально
  для проверки short-circuit (как в случае «return 204 → калькулятор не
  должен запускаться»). Второе — что **конкретный** метод не вызывался,
  но другие могли.

- **`any()` и примитивные типы в Mockito.** При попытке использовать `any()`
  вместо `anyInt()` для параметра `int horizonYears` Mockito бросает
  `InvalidUseOfMatchersException`: `any()` возвращает `null`, который не
  unbox'ится в примитив. В моём первом проходе теста я попался на эту
  грабли — fix: либо использовать `anyInt()`, либо вообще отказаться от
  matchers и сравнивать по конкретным значениям. Я выбрал второе для
  ясности.

## Архитектурные решения в этом шаге

### 204, а не 404 или 200 с зашитым флагом

Альтернативы:
- **Вернуть 404.** Семантически почти ОК, но 404 в HTTP — это часто
  «ошибка» с точки зрения метрик и логов (api-gateway/Prometheus считает
  `4xx` отдельно). Для нормального состояния «новый пользователь без
  параметров» это создаёт ложный сигнал тревоги.
- **Оставить 200 + поле `configured: false` в `ProjectionResponse`.**
  Меняет контракт DTO. Фронту нужно проверять флаг на каждый запрос.
  Лишняя сложность.
- **204 No Content** — единственный ответ, который семантически точно
  значит «запрос ОК, но контента нет». Фронтенд в `axios` получит
  `response.status === 204` и `response.data === ''` (пустая строка) —
  попадает в `try/catch` через `response.data?.dataPoints?.length` или
  легко обрабатывается явной проверкой. По сути, эквивалентно ошибке
  для UX, но без статус-кода `4xx/5xx`.

### Контроллер, а не сервис

Альтернатива была: вынести логику в сервис, чтобы он возвращал
`Optional<ProjectionResponse>`. Это «чище» с точки зрения слоистой
архитектуры (контроллер тонкий). Но:
- Потребовало бы нового сервиса `ProjectionService` (сейчас контроллер
  делает оркестровку: `paramsService.getParams(...)` →
  `calculationService.calculate(...)` напрямую).
- Это уже скоуп-краулер: для одного эндпоинта вводить новый сервис ради
  «чистоты». YAGNI.

Решено: проверка в контроллере, две строчки и понятный комментарий.

### Удалить мёртвый код в этой же задаче

CLAUDE.md требует «маленькие итеративные шаги». Можно было оставить
чистку на отдельную задачу. Но:
- Удаление 1 файла + 5 строк handler'а — действительно маленький шаг.
- Это **прямое следствие** задачи 015 и должно быть сделано близко по
  времени, чтобы не забыть.
- В ТЗ этой задачи владелец проекта явно одобрил оба фикса как один
  cohesive task.

Поэтому объединено.

## Ключевые фрагменты кода с пояснениями

### Контроллер — short-circuit для пустого состояния

```java
/**
 * Расчёт прогноза по сохранённым параметрам.
 * Возвращает 200 с прогнозом, если у пользователя есть сохранённые параметры.
 * Возвращает 204 No Content, если параметры ещё не настроены.
 */
@GetMapping("/projection")
public ResponseEntity<ProjectionResponse> getProjection(
        @RequestHeader("X-User-Id") Long userId) {
    PlannerParamsResponse params = paramsService.getParams(userId);

    // Если у пользователя нет сохранённых параметров (params.id == null),
    // прогноз не имеет смысла: математически он будет пустым (нули). В этом
    // случае возвращаем 204 No Content, чтобы фронтенд мог показать
    // подсказку «Настройте параметры в Планировщике» вместо нулевого
    // прогноза. Эндпоинт GET /params при этом продолжает возвращать 200
    // с дефолтами — там это семантически уместно.
    if (params.getId() == null) {
        return ResponseEntity.noContent().build();
    }

    ProjectionResponse projection = calculationService.calculate(
            params.getInitialCapital(),
            params.getMonthlySavings(),
            params.getExpectedReturn(),
            params.getHorizonYears()
    );
    return ResponseEntity.ok(projection);
}
```

`params.getId() == null` — единственный достоверный способ отличить
«дефолтный DTO из задачи 015» от «реально сохранённые параметры».
Все остальные поля могли бы случайно совпасть с нулями (хотя
`@DecimalMin("0.01")` валидация в `PlannerParamsRequest` это исключает).

### Тест на короткое замыкание

```java
@Test
@DisplayName("getProjection — нет сохранённых параметров → 204 No Content, калькулятор не вызывается")
void getProjection_whenNoParamsExist_returns204() {
    Long userId = 42L;
    PlannerParamsResponse defaults = PlannerParamsResponse.builder()
            .id(null)  // ключевой признак «не сохранено»
            .initialCapital(BigDecimal.ZERO)
            // ...
            .build();
    when(paramsService.getParams(userId)).thenReturn(defaults);

    ResponseEntity<ProjectionResponse> response = controller.getProjection(userId);

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
    assertThat(response.getBody()).isNull();
    verifyNoInteractions(calculationService);  // не должны были даже пытаться считать
}
```

`verifyNoInteractions(calculationService)` — это не косметика. Если
кто-то по ошибке поменяет местами `if` и `calculate(...)`, тест поймает
лишний вызов калькулятора.

## Принятые допущения

Существенных допущений не было — всё решение однозначно следует из
архитектурного решения владельца проекта (204 как ответ для пустого
состояния).

## Обнаружено вне скоупа

- **`docs/analytics/api-specification.md`** содержит описание эндпоинта
  `GET /planner/projection` со старой семантикой («404 если параметры
  не сохранены»). После этой задачи правильный ответ — 204. Документация
  устарела. **Не правлю** — это отдельная задача обновления аналитической
  документации (либо в шаге обновления `api-specification.md` целиком,
  либо точечно, на усмотрение владельца проекта).
- **Frontend (`DashboardView.loadForecast()`)** в текущей реализации
  вызывает `plannerApi.getProjection()` через axios и оборачивает
  ошибки в `try/catch`. С 204-ответом axios не выбросит исключение —
  он вернёт response с `status: 204` и `data: ""` (или `null`). В
  результате `points?.length` в `loadForecast` корректно даст falsy,
  `forecast.value` останется `null`, виджет покажет подсказку — то есть
  фронт **в текущей реализации работает правильно** без изменений.
  Однако это совпадение, а не явный контракт. Если frontend будет
  рефакториться, обработать 204 явно. **Не правлю** — фронт вне скоупа
  по требованию задачи.

## Что нового можно узнать (ссылки)

- [RFC 9110 — HTTP Semantics, §15.3.5 (204 No Content)](https://www.rfc-editor.org/rfc/rfc9110#name-204-no-content) — официальная семантика 204.
- [REST API Tutorial — Why 204 over 200/empty?](https://restfulapi.net/http-status-codes/) — практический разбор разницы.
- [Spring `ResponseEntity.noContent()`](https://docs.spring.io/spring-framework/docs/current/javadoc-api/org/springframework/http/ResponseEntity.html#noContent()) — типобезопасный способ вернуть 204.
- [Mockito `verifyNoInteractions`](https://javadoc.io/doc/org.mockito/mockito-core/latest/org/mockito/Mockito.html#verifyNoInteractions(java.lang.Object...)) — для тестирования short-circuit.
- [Mockito Argument Matchers + primitives](https://javadoc.io/doc/org.mockito/mockito-core/latest/org/mockito/ArgumentMatchers.html) — почему для `int` нужен `anyInt()`, а не `any()`.

## Возможные проблемы и подводные камни

- **Если кто-то поменяет дизайн `getParams`** и вернёт DTO с `id != null`
  для нового пользователя (например, начнёт записывать «черновую»
  запись в БД при первом обращении), `/projection` начнёт возвращать
  200 с нулевым прогнозом снова. Текущая инвариант: `id == null`
  означает «не сохранено». Тестом это не покрыть — это договор между
  двумя файлами.
- **Удалённый `PlannerParamsNotFoundException`** в коммитах на других
  ветках/PR может ещё использоваться. Если у кого-то в WIP-ветке есть
  ссылка на этот класс, при merge будут конфликты. Сейчас в проекте
  одна ветка main → не критично.
- **Axios и 204.** В axios v1 (используется фронтом) `response.data` для
  204 = пустая строка `""` (а не `null`). Если фронт когда-нибудь
  попытается сделать `response.data.dataPoints`, упадёт `TypeError`.
  Сейчас не падает только потому, что в `loadForecast` использован
  optional chaining: `points?.length`.
- **Кэширование на CDN/прокси.** 204-ответы по умолчанию кешируются
  слабее, чем 200. В нашем случае кеша нет (актуальные данные
  пользователя), но если будет — поведение надо проверить.

## Связь с предыдущими шагами

- Шаг **008** (`planner_service.md`) — здесь был задизайнен
  `PlannerParamsNotFoundException` → 404 как «единственно правильный»
  ответ для отсутствующих параметров. Сейчас архитектура переосмыслена.
- Шаг **015** (`015_fix_planner_params_empty_state.md`) — сменил
  `getParams` с «throw → 404» на «return defaults → 200». Это
  отрезало `PlannerParamsNotFoundException` от всех call-сайтов.
  В разделе `## Обнаружено вне скоупа` был зафиксирован side effect
  на `/projection` — задача 016 этот side effect устраняет.
- Шаг **013** (`system_analysis_artifacts.md`) — `api-specification.md`
  для `/projection` нужно обновить (см. `## Обнаружено вне скоупа`).
- Эта задача **закрывает «волну»** изменений, начатую в 015.

## Верификация

### Unit-тесты (Docker JDK 21 + Gradle 8.12)

```bash
docker run --rm -v $PWD:/app -w /app eclipse-temurin:21-jdk-alpine \
  sh -c "./gradlew :services:planner-service:test --console=plain --no-daemon"
```

`BUILD SUCCESSFUL in 1m 13s`. Все 9 тестов прошли:
- 5 существующих в `ProjectionCalculationServiceTest`
- 2 из задачи 015 в `PlannerParamsServiceTest`
- 2 новых в `PlannerControllerTest` (включая 204 short-circuit и
  regression на 200 с реальным прогнозом)

(Хостовый Gradle падает на JDK 25 / Gradle 8.12 incompat — стандартная
обходная схема через Docker, как в задачах 014/015.)

### Curl: пользователь без параметров

```
GET /api/v1/planner/params       → HTTP/1.1 200 OK
                                   {"id":null,"initialCapital":0,...}

GET /api/v1/planner/projection   → HTTP/1.1 204 No Content
                                   (empty body)
```

### Curl: regression — пользователь с сохранёнными параметрами

После `PUT /params` с initialCapital=5,000,000, monthlySavings=100,000,
expectedReturn=12%, horizonYears=15:

```
GET /api/v1/planner/projection   → HTTP/1.1 200 OK
                                   {"totalContributions":18000000.0,
                                    "totalReturn":56937029.63,
                                    "finalCapital":79937029.63,
                                    "yearlyData":[...15 элементов...]}
```

Реальный прогноз — 79,937,029.63 ₽ за 15 лет при 12% годовых.
Регрессии нет.

### grep на мёртвый код

```bash
grep -rn "PlannerParamsNotFoundException" services/planner-service/
# (no output — exit code 1, что и означает «нет совпадений»)
```

Класс полностью удалён, handler удалён, импорт убран — нигде в коде
больше не упоминается.
