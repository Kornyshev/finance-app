# 017. Контрактный mismatch фронта и API планировщика — починка PlannerView и Dashboard

**Дата:** 2026-05-01
**Шаг плана:** Технический долг — правка фронтенда после задач 015–016
**Время работы агента:** ~45 минут (Phase 1 диагностика + Phase 2 фикс и верификация)

## Что было сделано

После задач 015 и 016 (бэкенд начал отдавать 200/204 вместо 404 для
пустого состояния планировщика) на странице `/planner` для нового
пользователя возникал «белый экран» + ошибка в консоли браузера:

```
TypeError: Cannot read properties of undefined (reading 'length')
  at Proxy.<anonymous> (PlannerView-CMraArB0.js:1:5451)
```

**Корневая причина (давний, до задач 015/016):** контрактный mismatch
между frontend-типом и реальным ответом API.
- Frontend-тип `ProjectionResponse` объявлял поле `dataPoints: YearlyDataPoint[]`.
- Backend всегда возвращал поле `yearlyData` (см. `docs/analytics/api-specification.md` §3.3, контроллер `PlannerController#calculate` → `ProjectionResponse.yearlyData`).
- Соответственно строка `dataPoints.value = result.dataPoints` в стore
  присваивала **`undefined`** вместо массива. Любое последующее
  `dataPoints.length` падало.

**Почему баг прятался до сих пор:** до задачи 015 эндпоинт
`GET /planner/params` возвращал 404 для нового пользователя. Frontend
ловил исключение в `loadParams`, попадал в catch-ветку — но всё равно
вызывал `calculate()` с дефолтными ползунковыми параметрами
(`1M / 50K / 10% / 10y`). Это значит, что mismatch ВСЕГДА существовал —
даже для пользователей с сохранёнными параметрами `chartData()` тихо
возвращал `null`, и страница «работала» только в вырожденном смысле:
без графика, но без краша. После задачи 015 try-ветка `loadParams`
стала всегда срабатывать (200 вместо 404), переписывала ползунковые
дефолты на нули из бэкенда, после чего шаблон/computed страницы
доходил до прямого `.length` (без `?.`) — и начал падать видимо.

**Бонусная находка:** виджет «Прогноз» на дашборде из-за того же
mismatch **никогда не показывал реальные числа** — даже
пользователям с сохранёнными параметрами. Защита `points?.length` в
`DashboardView.loadForecast()` корректно превращала `undefined.length`
в `undefined` и уводила рендер в подсказку «Настройте параметры в
Планировщике». Пользователь думал, что параметры не сохранены, хотя
они были.

### Изменённые файлы

| Файл | Тип | Что |
|------|-----|-----|
| `frontend/src/types/planner.ts` | M | `ProjectionResponse.dataPoints` → `ProjectionResponse.yearlyData` |
| `frontend/src/stores/planner.ts` | M | (a) state-поле `dataPoints` → `yearlyData`; (b) в `calculate()` присваиваем `result.yearlyData`; (c) в `loadParams()` если `saved.id == null` — НЕ перезаписываем разумные дефолты ползунков нулями из бэкенда, ставим `hasSavedParams = false` и считаем прогноз по дефолтам |
| `frontend/src/views/PlannerView.vue` | M | Все ссылки `store.dataPoints` → `store.yearlyData`; в `chartData()` добавлен defensive `?.` (`!store.yearlyData?.length`) — единственное место с optional chaining, на API-границе |
| `frontend/src/views/DashboardView.vue` | M | Одна строка: `projection.dataPoints` → `projection.yearlyData` (после переименования типа TS-проверка иначе блокирует сборку) |
| `docs/learning-journal/planner-view-bug-investigation.md` | D | Удалён — содержание свернуто в этот журнал |

## Какие технологии и концепции задействованы

- **Контракт между сервисами как имена JSON-полей.** В микросервисной
  архитектуре или в раскладке frontend↔backend контракт — это **JSON-
  схема** (имена полей и их типы), а не Java/TS-имена классов.
  Несовпадение `dataPoints` vs `yearlyData` — нарушение этого
  контракта, которое Java-сторона зафиксировала в DTO и `api-specification.md`,
  а TypeScript-сторона тихо проигнорировала. **Урок:** генерировать
  типы из OpenAPI/Schema, а не писать вручную (см. SpringDoc OpenAPI
  task в `docs/roadmap.md`).

- **Latent bug surfaced by adjacent change.** Баг существовал давно,
  но был «прикрыт» поведением 404 в `getParams`. Когда в задаче 015
  поведение поменяли на 200 → код-путь, который раньше не доходил
  до краша, дошёл. Это иллюстрирует **ripple effect** в тестировании:
  изменение одного эндпоинта может проявить латентные баги, не
  относящиеся напрямую к нему.

- **`?.` (optional chaining) как граничная страховка, а не «по всему коду».**
  Цеплять `?.` к каждому обращению — антипаттерн (теряется тип-
  безопасность, маскируются логические ошибки). Здесь он добавлен
  ровно в одном месте — на границе с внешним API/store, где источник
  данных асинхронный и потенциально пустой. Остальные `.length` в
  шаблоне (line 99) сейчас тоже работают, потому что store
  гарантирует начальное значение `[]`. Если кто-то снова сломает
  контракт — упадёт громко, что лучше тихого «нулевого» рендера.

- **`saved.id == null` как маркер «не сохранено».** Этот паттерн был
  введён в задаче 015 (бэкенд возвращает дефолтный DTO с `id == null`).
  Здесь фронт явно его использует: если `id == null` — не перезаписываем
  ползунки нулями, иначе пользователь сразу теряет сенсибл-дефолты
  формы.

- **`vue-tsc --noEmit && vite build`.** Frontend-Dockerfile запускает
  TypeScript-проверку перед сборкой. Это значит: переименование поля
  в `ProjectionResponse` автоматически валит build везде, где осталось
  старое имя. Так я обнаружил, что DashboardView тоже ссылается на
  `dataPoints` — без правки одной строки в нём сборка не прошла бы.

## Архитектурные решения в этом шаге

### Переименовать поле в типе вместо адаптера в store

Альтернатива — оставить тип как `dataPoints`, но в `calculate()`
делать `dataPoints.value = result.yearlyData as unknown as YearlyDataPoint[]`
или вводить адаптер. Не выбрано: тип должен описывать реальный
контракт API, а не желаемый. Адаптер — это лишний слой и место для
будущих ошибок.

### `saved.id == null` → не перезаписывать ползунки нулями

Альтернативы:
- **Перезаписывать всё равно.** Тогда ползунки сразу обнуляются для
  нового пользователя — он не видит «образец» расчёта, должен
  настраивать всё с нуля. Хуже UX.
- **Вернуть пустую страницу с подсказкой «Настройте параметры»
  (как Dashboard).** Слишком радикально — Planner — это и есть страница
  настройки. Подсказка избыточна.

Выбрано: **сохранить разумные стартовые значения формы как «образец
для калькуляции»**. После задачи 015 это стало проще, чем раньше,
потому что бэкенд явно отличает «сохранено» от «нет» через `id`.

### Defensive `?.` только на одной строке

Вместо «обмазать страницу `?.` со всех сторон» — добавил optional
chaining только в `chartData()`. Это API-граница (читаем из стора,
который читает из axios). Остальные `.length` в шаблоне доверяют
инвариантам стора (`yearlyData` всегда `YearlyDataPoint[]`, никогда
не undefined). Если этот инвариант нарушится — упадёт громко, что
правильное поведение для поиска регрессии.

### Один минимальный фикс на DashboardView (не «безусловное no-touch»)

В Phase 1 владелец проекта решил «No code change needed in Dashboard»
исходя из ожидания, что Dashboard уже использует канонический
контракт. Это оказалось неверно — Dashboard тоже на `dataPoints`.
Без правки одной строки `vue-tsc --noEmit` валит сборку, и фикс не
доезжает. Решение: применить ту же одну-в-одну точечную правку имени
поля. Это естественное расширение контрактного фикса, не отдельная
доработка.

## Ключевые фрагменты кода с пояснениями

### `loadParams()` — корректное отличие нового пользователя от существующего

```ts
async function loadParams(): Promise<void> {
  try {
    const saved = await plannerApi.getParams()
    // Если у пользователя нет сохранённых параметров (id == null),
    // бэкенд возвращает дефолтные нули. Не перезаписываем разумные
    // стартовые значения формы (1M / 50K / 10% / 10y) этими нулями —
    // иначе пользователь увидит пустой калькулятор. Просто фиксируем,
    // что параметры ещё не сохранены, и считаем прогноз по дефолтам.
    if (saved.id == null) {
      hasSavedParams.value = false
      await calculate()
      return
    }
    params.value = {
      initialCapital: saved.initialCapital,
      monthlySavings: saved.monthlySavings,
      expectedReturn: saved.expectedReturn,
      horizonYears: saved.horizonYears,
    }
    hasSavedParams.value = true
    await calculate()
  } catch {
    // Сетевая ошибка / сервис недоступен — рассчитываем по текущим дефолтам
    await calculate()
  }
}
```

`hasSavedParams` теперь корректно влияет на надпись на кнопке
(«Сохранить параметры» vs «Обновить параметры»). До фикса у нового
пользователя кнопка ошибочно говорила «Обновить» — потому что
`hasSavedParams = true` ставился в любом случае при попадании в try.

### `chartData()` — defensive guard на одной строке

```ts
function chartData() {
  if (!store.yearlyData?.length) return null   // ← `?.` страхует от будущих контракт-рассинхронов
  return {
    labels: store.yearlyData.map(d => `${d.year} год`),
    datasets: [{
      label: 'Капитал (₽)',
      data: store.yearlyData.map(d => d.capitalEnd),
      ...
    }],
  }
}
```

Внутри `return { ... }` `.map(...)` уже обращается к `store.yearlyData`
без `?.` — это безопасно, потому что guard выше отсёк случай
`undefined`/`empty`.

## Принятые допущения

Существенных допущений не было. Контракт `yearlyData` подтверждён по
коду backend (`PlannerController`, `ProjectionCalculationService`),
по `api-specification.md` §3.3, и по живым curl-ответам в верификации
ниже.

## Обнаружено вне скоупа

- **Двойной вызов `POST /calculate`** при загрузке Planner-страницы
  (явный из `loadParams()` + от `watch` на изменение `params.*` после
  записи новых значений в форму). Не баг, шум. Декомпозиция:
  отдельная задача-оптимизация. Зафиксировано в Phase 1 отчёте.
- **Стартовые дефолты `params` (1M / 50K / 10% / 10y)** в стor'е —
  оставлены как есть по решению владельца. Может стать отдельной
  задачей, если UX потребует пустой формы.
- **Консьюмеры топиков `instruments` / `currencies`** в
  portfolio-service после задачи 014 формально остались на «старом»
  поведении — общая `kafkaListenerContainerFactory` без
  `VALUE_DEFAULT_TYPE`. Сейчас они не активируются (cron расписания
  не сработали в момент тестирования), но при следующем срабатывании
  начнут падать с тем же ClassNotFoundException, что и раньше для
  quotes. Уже зафиксировано в журнале 014. Не действую.

## Что нового можно узнать (ссылки)

- [Vue 3 Composition API — `defineStore` setup syntax](https://pinia.vuejs.org/core-concepts/#setup-stores) — почему стор-объект экспортирует `params`, `yearlyData` и т.д. как `ref`-ы.
- [TypeScript `vue-tsc` build pipeline](https://github.com/vuejs/language-tools/tree/master/packages/vue-tsc) — почему типы фронта проверяются на этапе билда, а не «на бегу».
- [Optional Chaining (`?.`) — MDN](https://developer.mozilla.org/en-US/docs/Web/JavaScript/Reference/Operators/Optional_chaining) — точечный инструмент против `Cannot read properties of undefined`.
- [The Twelve-Factor App — Backing Services & Contracts](https://12factor.net/backing-services) — про важность стабильных контрактов.
- [OpenAPI generator for TypeScript](https://openapi-generator.tech/docs/generators/typescript-axios) — как избежать таких mismatch'ей в будущем (тип генерируется из спеки, а не пишется руками).

## Возможные проблемы и подводные камни

- **Защита `?.` усыпляет бдительность.** Optional chaining превращает
  «упало» в «тихо ничего». Если завтра поле опять переименуют — в
  `chartData()` вернётся `null`, страница покажет «Нет данных», а
  ошибки в консоли не будет. Поэтому `?.` нужен только на API-
  границе, и нужен мониторинг/тесты, ловящие этот тихий fallback.
- **`saved.id == null`** — текущая инвариант контракта (введена в
  015). Если бэкенд начнёт сохранять «черновую» запись при первом
  обращении (id != null с нулями) — фронт сломается тонко: загрузит
  нули в форму. Тестом это не покрывается, это договор между
  файлами.
- **TS-проверка зависит от того, что `vue-tsc --noEmit` запущен в
  CI/билде.** Если разработчик использует только Vite dev server
  (без `tsc`), он может пропустить ошибку типа. CI-проверка обязательна.
- **Бонусный фикс DashboardView** — теперь виджет «Прогноз» начнёт
  показывать реальные числа. Если это сломает чьё-то ожидание
  поведения (e.g., скриншоты в гайдах) — это позитивное изменение,
  но видимое.

## Связь с предыдущими шагами

- Задачи **015** (`/params` 404 → 200) и **016** (`/projection` 404 → 204)
  поменяли backend-поведение пустого состояния. Они ввели маркер
  `id == null`, который этот фикс на фронте теперь использует напрямую.
- В журналах 015 и 016 были разделы `## Обнаружено вне скоупа`,
  предупреждавшие о фронтенд-зависимостях. Эта задача (017) их закрывает.
- Задача **010** (`frontend_spa_skeleton.md`) — здесь были созданы
  изначальные типы и stor для планировщика, в которых и закрался
  mismatch имени поля. Не было OpenAPI-генерации (см. `docs/roadmap.md`
  → SpringDoc OpenAPI integration), поэтому ошибка не ловилась
  автоматически.

## Верификация

### Cборка фронтенда

```bash
docker compose up -d --build frontend
```

`vue-tsc --noEmit` прошёл без ошибок (это и есть фактическая
проверка, что все ссылки на поле `dataPoints` устранены — иначе
TS-checker свалил бы билд). Контейнер `finance-frontend` в статусе
`Up`. Bundles перегенерены (новые хеши: `PlannerView-ZhyQWywr.js`,
`DashboardView-so6szJ6w.js`). `grep dataPoints` по содержимому новых
бандлов — **0** совпадений; `grep yearlyData` — присутствует.

### API-уровневая верификация (headless)

Поскольку браузерный UI-тест требует пользовательского взаимодействия,
ниже — проверка тех же HTTP-вызовов, которые делают компоненты.

**Case A — пользователь без сохранённых параметров** (репродуцирует
краш PlannerView):

```
GET /api/v1/planner/params
→ 200 {"id":null,"initialCapital":0,"monthlySavings":0,"expectedReturn":0,"horizonYears":0,"createdAt":null,"updatedAt":null}

POST /api/v1/planner/calculate (с дефолтами формы 1M/50k/10%/10y)
→ 200 keys=[totalContributions, totalReturn, finalCapital, yearlyData]  yearlyData length=10  finalCapital=12,949,290.4
```

С контрактным фиксом frontend читает `result.yearlyData` (массив 10
элементов) — `chartData()` вернёт корректный объект, страница
отрендерится. `if (saved.id == null)` срабатывает в `loadParams` —
ползунки остаются `1M/50K/10/10`, `hasSavedParams = false`, кнопка
покажет «Сохранить параметры».

**Case B — пользователь с сохранёнными параметрами + бонус
DashboardView:**

```
PUT /api/v1/planner/params {initialCapital:5000000, monthlySavings:100000, expectedReturn:12, horizonYears:15}
→ 200

GET /api/v1/planner/params
→ 200 {"id":3,"initialCapital":5000000.00,"monthlySavings":100000.00,"expectedReturn":12.0000,"horizonYears":15,...}

GET /api/v1/planner/projection
→ HTTP/1.1 200 OK
→ keys=[totalContributions, totalReturn, finalCapital, yearlyData]  yearlyData length=15  finalCapital=79,937,029.63  last point capitalEnd=79,937,029.63
```

С контрактным фиксом DashboardView читает `projection.yearlyData[14].capitalEnd`
— виджет покажет `~79 937 030 ₽` вместо подсказки «Настройте
параметры». PlannerView загрузит сохранённые `5M/100K/12/15` в форму
и нарисует график с 15 точками.

### Итоговый чек содержимого фронтенд-бандлов

```
PlannerView-ZhyQWywr.js  → yearlyData: 1 ref / dataPoints: 0 refs
DashboardView-so6szJ6w.js → yearlyData: 1 ref / dataPoints: 0 refs
```

Минификация Vite ужимает поле до одного использования; стор-логика
живёт в общем chunk'е. Главное — нет ни одного `dataPoints`.

### Браузерная верификация

В рамках headless-агента полная браузерная верификация невозможна.
Владельцу проекта рекомендуется:
1. Открыть `http://localhost` в Chrome/Firefox.
2. Зарегистрировать нового пользователя.
3. Перейти на вкладку «Planner» — страница должна полноценно
   отрисоваться (ползунки, график, таблица), без `TypeError` в
   DevTools Console.
4. Сохранить нестандартные параметры (5M / 100K / 12% / 15 лет).
5. Перейти на «Dashboard» — виджет «Прогноз» должен показать
   реальное число `~79 937 030 ₽`, а не подсказку.
