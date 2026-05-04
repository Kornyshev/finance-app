# 018. Фикс гонки аутентификации при reload страницы

**Дата:** 2026-05-02
**Шаг плана:** доводка MVP, фикс UX-бага после исследования
`docs/learning-journal/auth-session-investigation.md`
**Время работы агента:** ~25 минут

## Что было сделано

Исправлена race condition между асинхронной первичной инициализацией auth-стора
и навигационным гардом Vue Router, из-за которой пользователь после логина при
любом reload страницы выкидывался на `/login`, несмотря на полностью валидную
сессию (`/refresh` и `/me` отвечали 200, но уже **после** того, как гард
успевал отредиректить).

Изменения в трёх файлах фронтенда:

- `frontend/src/stores/auth.ts` — функция `initialize()` теперь мемоизирует
  свой промис в переменной `initializePromise`, объявленной в скоупе фабрики
  стора. Все параллельные вызовы (router guard и `main.ts`) ждут одну и ту же
  in-flight операцию вместо запуска дублирующих `/refresh` + `/me`. После
  успешного завершения промис остаётся резолвнутым, повторные `await` на нём —
  no-op.
- `frontend/src/router/index.ts` — `router.beforeEach` стал асинхронным.
  Первой строкой гарда теперь `await authStore.initialize()`. Если init ещё
  в полёте — гард честно ждёт. Если уже завершён — `await` мгновенно
  резолвится.
- `frontend/src/main.ts` — оставлено `authStore.initialize().then(() => app.mount(...))`
  как есть: оно даёт маленький UX-бонус (mount происходит после первого resolve,
  поэтому первый кадр сразу отрисовывает правильный экран без мигания через
  `/login`).

Удалены все диагностические `console.log`-операторы с префиксами `[BOOT]`,
`[STORE]`, `[ROUTER]`, добавленные на этапе диагностики бага.

Контейнер `finance-frontend` пересобран (`docker compose up -d --build frontend`),
поднят и в состоянии `Up`.

## Какие технологии и концепции задействованы

- **Vue Router `beforeEach` (async)** — навигационный гард в Vue Router 4 умеет
  быть асинхронным: если он возвращает `Promise`, роутер дожидается его
  резолва перед тем, как принять решение о переходе. Это базовый механизм,
  чтобы синхронизировать переходы с асинхронной загрузкой состояния (auth,
  feature flags, permissions). Аналогия для QA: это как `before()`-хук в
  тестовом фреймворке, который ждёт прогрева окружения, прежде чем пустить
  тесты.
- **Promise memoization (idempotent async init)** — приём, при котором функция
  возвращает один и тот же промис при любых последующих вызовах. Один из
  канонических способов сделать «инициализирующее» действие идемпотентным,
  без лишних сетевых запросов и без необходимости тащить сложный конечный
  автомат состояний. Аналогия: cache key для retry в Cypress / Playwright,
  где мы не хотим, чтобы один и тот же `cy.task('seed')` бежал дважды
  параллельно.
- **Pinia setup-store (composition API)** — Pinia в setup-style позволяет
  держать «скрытые» переменные в скоупе фабрики стора, не экспортируя их в
  возвращаемый объект. Идеально для приватных служебных штук вроде
  `initializePromise`, которые не должны попасть в DevTools / в реактивную
  систему.
- **Async navigation guards в SPA** — общая концепция, не привязанная к Vue.
  Аналогичный паттерн нужен в React Router 6 (`loader` функции), Angular
  (`CanActivate` с `Promise<boolean>`), Next.js (`middleware` async).
  Проблема всюду одинаковая: первичный рендер не должен принимать решение о
  доступе раньше, чем закончится async-загрузка состояния.

## Архитектурные решения в этом шаге

- **Где объявить `initializePromise` — в модуле или в скоупе фабрики стора?**
  Выбран скоуп фабрики (внутри `defineStore(... () => { ... })`). Альтернатива
  — модульный `let` на верхнем уровне файла. Оба варианта в Pinia setup-store
  технически эквивалентны: фабрика выполняется один раз на регистрацию стора,
  и переменные в её замыкании живут столько же, сколько модуль. Внутри фабрики
  чище визуально (не нужно объяснять, почему в файле два разных уровня
  «приватного состояния»), и совпадает со стилем уже существующих рефов
  `user`/`isLoading` — поэтому выбран этот вариант.
- **Сохранили ли мы `.then(app.mount)` в `main.ts`?** Да. Вышло, что после
  фикса гарда оно стало менее критичным (гард теперь сам ждёт init), но
  `await` в `main.ts` всё равно даёт UX-выигрыш: при reload с валидной
  сессией mount происходит уже после resolve, и пользователь не видит ни
  кадра пустого/login-состояния. Без `await` тут был бы кратковременный
  flicker.
- **`initializePromise` после фейла переустанавливается?** Нет. После любого
  завершения промис остаётся резолвнутым — последующие вызовы `initialize()`
  будут no-op. Это сознательный выбор: `initialize` — именно first-bootstrap,
  не «recover after failure». Восстановление после провала refresh — это
  другой сценарий (новый login или 401-interceptor), и для него нужен
  отдельный путь, не повторный init.

## Ключевые фрагменты кода с пояснениями

```ts
// stores/auth.ts — мемоизация промиса
let initializePromise: Promise<void> | null = null

async function initialize(): Promise<void> {
  // Ключевой трюк: если промис уже создан — возвращаем тот же.
  // Параллельные вызовы (main.ts + router guard) разделят одну
  // in-flight операцию.
  if (initializePromise) return initializePromise

  // IIFE — async-функция выполняется немедленно, её промис кэшируется.
  initializePromise = (async () => {
    const refreshToken = localStorage.getItem('refreshToken')
    if (!refreshToken) return

    try {
      isLoading.value = true
      const response = await authApi.refresh({ refreshToken })
      setAccessToken(response.accessToken)
      localStorage.setItem('refreshToken', response.refreshToken)
      user.value = await authApi.getMe()
    } catch {
      localStorage.removeItem('refreshToken')
      setAccessToken(null)
    } finally {
      isLoading.value = false
    }
  })()

  return initializePromise
}
```

```ts
// router/index.ts — async guard, ждущий первичной инициализации
router.beforeEach(async (to) => {
  const authStore = useAuthStore()

  // Этот await — и есть фикс гонки. До этой строки гард читал
  // user.value === null и редиректил на /login раньше, чем
  // /refresh и /me успевали ответить.
  await authStore.initialize()

  if (to.meta.requiresAuth === false) {
    if (authStore.isAuthenticated) return { name: 'dashboard' }
    return true
  }
  if (!authStore.isAuthenticated) return { name: 'login' }
  return true
})
```

## Принятые допущения

- **Допущение:** `initializePromise` объявлен внутри фабрики стора, а не в
  модульном скоупе.
- **Альтернативы:** объявить как `let initializePromise: Promise<void> | null = null`
  в верхнем теле файла (до `export const useAuthStore`).
- **Почему выбрано это:** соответствует существующему стилю файла (все
  переменные хранения состояния — `user`, `isLoading` — внутри фабрики);
  технически эквивалентно, поскольку фабрика setup-store выполняется один
  раз на жизнь модуля.
- **Как откатить, если неверно:** перенести `let initializePromise = ...` на
  модульный скоуп выше `export const useAuthStore`; на поведение это не
  повлияет.

## Обнаружено вне скоупа

Нет. Все наблюдения из стадии исследования (`auth-session-investigation.md`)
остались в том документе и не блокируют этот фикс. В частности:
- Отсутствие backend-эндпоинта `/auth/logout` и неотзываемые на logout
  refresh-токены — отдельная задача (см. roadmap, миграция на httpOnly cookie).
- `revokeAllByUserId` при каждом login (single-session per user) — отдельный
  UX-вопрос, требующий обсуждения с владельцем.
- Refresh-токены в БД plaintext — отдельная security-задача.

## Что нового можно узнать (ссылки)

- Vue Router 4: Navigation Guards — async behaviour:
  https://router.vuejs.org/guide/advanced/navigation-guards.html
- Pinia setup-stores и приватное состояние:
  https://pinia.vuejs.org/core-concepts/#Setup-Stores
- Шаблон «Promise memoization для async init» в JS-приложениях:
  https://martinfowler.com/articles/patterns-of-distributed-systems/idempotent-receiver.html
  (концептуально близко — про идемпотентность операций)

## Возможные проблемы и подводные камни

- **Если `initialize()` зависнет** (например, network timeout без catch) —
  гард тоже зависнет, и пользователь увидит «вечно висящую» страницу. У нас
  весь сетевой код обёрнут в `try/catch`, поэтому промис всегда резолвится.
  Но это место хрупкое: если в будущем добавить новые await-операции внутри
  `initialize`, нужно гарантировать, что любой их сбой попадает в общий
  `catch` — иначе bootstrap UI зависнет.
- **`initializePromise` не сбрасывается после fail.** Это ОК для full-page
  reload, но если в будущем понадобится «попробовать заново без перезагрузки»
  (например, при переключении окружения), потребуется отдельная функция
  `resetInitialization()` или явный сброс в `logout()`. Сейчас не нужно.
- **Race с `login()`/`register()`.** Если пользователь как-то умудрится
  вызвать `login()` параллельно с in-flight `initialize()` — `user.value`
  может быть перезаписан в неочевидном порядке. На практике это исключено:
  на странице `/login` нет авто-вызова `initialize()` (он отрабатывает на
  старте до маунта формы), и `login()` срабатывает только по клику. Но
  стоит держать в голове.
- **Console полностью чистая после фикса.** Если кто-то снова добавит
  отладочные `console.log` для трассировки — стоит грепать
  `\[BOOT\]|\[STORE\]|\[ROUTER\]` перед PR'ом.

## Связь с предыдущими шагами

- Шаг **010** (`010_frontend_spa_skeleton.md`) и **010b** заложили
  Pinia + Vue Router + axios-инфраструктуру; именно там появился исходный
  `initialize()` без мемоизации и синхронный `beforeEach`.
- Шаг **исследования** (`auth-session-investigation.md`, без номера —
  временный файл) описал текущую схему auth и сформулировал гипотезу о
  race condition. Console-эксперимент с метками `[BOOT]/[STORE]/[ROUTER]`
  подтвердил гипотезу до старта этого шага.
- Этот шаг (**018**) — точечный фикс UX-бага, не меняющий ни архитектуру
  токенов, ни backend, ни структуру стора. Является промежуточной точкой
  на пути к будущей миграции на httpOnly cookie (Option 2 из исследования),
  которая, скорее всего, станет одной из последующих задач.
