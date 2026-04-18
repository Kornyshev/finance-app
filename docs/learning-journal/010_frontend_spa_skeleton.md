# 010. Frontend SPA — скелет приложения с навигацией и аутентификацией

**Дата:** 2026-03-15
**Шаг плана:** Шаг 5.1 — Vue.js SPA skeleton (docs/guides/implementation_plan.md)
**Время работы агента:** ~30 минут

## Что было сделано

Создан полный скелет Vue.js SPA приложения (27 файлов):

- **Конфигурация** (8 файлов): package.json, tsconfig (3 шт.), vite.config.ts, postcss/tailwind конфиги, index.html, env.d.ts
- **Стили** (1): Tailwind CSS с тёмной темой
- **Типы** (2): TypeScript-интерфейсы для auth и API
- **API-слой** (2): Axios instance с JWT interceptors + auth API
- **Store** (1): Pinia-хранилище авторизации
- **Router** (1): Vue Router с navigation guards
- **Layout** (3): AppLayout, TheSidebar, TheHeader
- **Views** (6): Login, Register + 4 заглушки (Dashboard, Portfolio, Planner, NetWorth)
- **Entry** (2): App.vue, main.ts
- **Docker** (3): Dockerfile (multi-stage), .dockerignore, nginx.conf

## Какие технологии и концепции задействованы

- **Vue 3 (Composition API)** — фреймворк для UI. Composition API (`<script setup>`) заменяет Options API: вместо объекта с data/methods/computed используются функции `ref()`, `computed()`, что ближе к обычному TypeScript-коду.
- **Vite** — сборщик нового поколения. В отличие от Webpack, использует ES-модули браузера в dev-режиме (мгновенный HMR). В продакшене — Rollup для бандлинга.
- **TypeScript** — строгая типизация для Vue. Три tsconfig: корневой (ссылки), app (src/ с strict), node (vite.config). Аналогия с QA: как типы assertion'ов в TypeScript-тестах — ошибки ловятся до запуска.
- **Tailwind CSS 3.4** — utility-first CSS фреймворк. Вместо написания CSS-классов используются готовые утилиты прямо в HTML (`bg-slate-800 text-white p-6`). `darkMode: 'class'` — тёмная тема через CSS-класс на `<html>`.
- **Pinia** — менеджер состояния для Vue 3. Замена Vuex. Хранит данные пользователя, токен авторизации. Аналогия: как TestContext в тестах — глобальное хранилище данных, доступное из любого компонента.
- **Vue Router** — маршрутизация SPA. Navigation guards проверяют авторизацию перед каждым переходом. Аналогия: как beforeEach hook в тестовых фреймворках — выполняется перед каждым "тестом" (страницей).
- **Axios** — HTTP-клиент. Interceptors позволяют автоматически добавлять JWT токен ко всем запросам и обрабатывать 401-ошибки (refresh token flow).

## Архитектурные решения в этом шаге

### 1. Хранение токенов: безопасность vs удобство

| Токен | Где хранится | Почему |
|-------|-------------|--------|
| Access token | Переменная в closure (`axios.ts`) | Недоступен из DevTools/XSS — в отличие от localStorage |
| Refresh token | localStorage | Бэкенд возвращает его в JSON body, а не httpOnly cookie. Компромисс: при XSS-атаке refresh token доступен, но это единственный вариант без изменения бэкенда |

**Альтернатива:** httpOnly cookie для refresh token — безопаснее, но требует изменения бэкенда (Set-Cookie header).

### 2. Два экземпляра Axios

Создано два Axios instance:
- `api` (axios.ts) — с interceptors для автоматического JWT и refresh
- `plainAxios` (auth.ts) — без interceptors

Зачем: если бы auth API (login/register/refresh) использовал основной экземпляр, то при 401 на `/auth/refresh` interceptor попытался бы сделать refresh → бесконечный цикл.

### 3. Router layout с вложенными маршрутами

```
/login     → LoginView (без layout)
/register  → RegisterView (без layout)
/          → AppLayout > DashboardView
/portfolio → AppLayout > PortfolioView
```

Публичные маршруты рендерятся без sidebar/header. Защищённые — вложены в `AppLayout` как `children`. Vue Router автоматически рендерит `AppLayout` + дочерний компонент через `<RouterView />`.

### 4. Ручное создание проекта (без `npm create vite@latest`)

Каждый файл создан вручную — для полного понимания, что делает каждый конфиг. В реальных проектах обычно используют scaffolding-инструменты.

## Ключевые фрагменты кода с пояснениями

### 1. Axios interceptor — refresh token queue

```typescript
// api/axios.ts — Response interceptor
api.interceptors.response.use(
  (response) => response,
  async (error) => {
    const originalRequest = error.config as AxiosRequestConfig & { _retry?: boolean }

    // Если не 401 или уже повторяли — пробрасываем ошибку дальше
    if (error.response?.status !== 401 || originalRequest._retry) {
      return Promise.reject(error)
    }

    // Если refresh УЖЕ идёт (другой запрос запустил) — ставим в очередь
    // Это решает проблему "10 параллельных запросов получили 401"
    if (isRefreshing) {
      return new Promise<string>((resolve, reject) => {
        failedQueue.push({ resolve, reject })
      }).then((token) => {
        // Когда refresh завершится — retry с новым токеном
        originalRequest.headers = { ...originalRequest.headers, Authorization: `Bearer ${token}` }
        return api(originalRequest)
      })
    }

    // Первый запрос с 401 — запускает refresh
    originalRequest._retry = true
    isRefreshing = true
    // ... выполняем refresh, при успехе — processQueue(null, newToken)
  },
)
```

**Зачем очередь:** Представим: access token истёк. Три запроса одновременно получили 401. Без очереди каждый запустит свой refresh — два из трёх получат ошибку (refresh token одноразовый). С очередью: первый запрос делает refresh, два других ждут. После успешного refresh — все три retry с новым токеном.

### 2. Pinia store — initialize при перезагрузке страницы

```typescript
// stores/auth.ts
async function initialize(): Promise<void> {
  const refreshToken = localStorage.getItem('refreshToken')
  if (!refreshToken) return  // Нет refresh token → не авторизован

  try {
    isLoading.value = true
    // Вызываем /auth/refresh → получаем новый access token
    const response = await authApi.refresh({ refreshToken })
    setAccessToken(response.accessToken)
    localStorage.setItem('refreshToken', response.refreshToken)
    // Загружаем данные пользователя
    user.value = await authApi.getMe()
  } catch {
    // Refresh token невалиден (истёк или отозван) — очищаем
    localStorage.removeItem('refreshToken')
    setAccessToken(null)
  } finally {
    isLoading.value = false
  }
}
```

**Зачем:** Access token хранится только в памяти (переменная). При перезагрузке страницы он теряется. `initialize()` восстанавливает сессию: берёт refresh token из localStorage → вызывает API → получает новый access token. Вызывается в `main.ts` ДО монтирования приложения.

### 3. Navigation guard — защита маршрутов

```typescript
// router/index.ts
router.beforeEach((to) => {
  const authStore = useAuthStore()

  if (to.meta.requiresAuth === false) {
    // Авторизованный пользователь на /login → редирект на главную
    if (authStore.isAuthenticated) {
      return { name: 'dashboard' }
    }
    return true
  }

  // Неавторизованный пользователь на защищённый маршрут → /login
  if (!authStore.isAuthenticated) {
    return { name: 'login' }
  }

  return true
})
```

**Аналогия с тестами:** Navigation guard работает как `@BeforeEach` в JUnit — выполняется перед каждым переходом. Проверяет "предусловие" (авторизацию) и решает, пускать ли пользователя.

## Что нового можно узнать (ссылки)

- [Vue 3 Composition API](https://vuejs.org/guide/extras/composition-api-faq.html) — почему Composition API лучше Options API для TypeScript
- [Axios Interceptors](https://axios-http.com/docs/interceptors) — как работают перехватчики запросов/ответов
- [Pinia Documentation](https://pinia.vuejs.org/) — менеджер состояния для Vue 3

## Возможные проблемы и подводные камни

1. **CORS при разработке:** Vite proxy (`/api → localhost:8080`) решает проблему CORS в dev-режиме. В production Nginx проксирует API. Если забыть proxy — браузер заблокирует запросы.
2. **Refresh token в localStorage:** При XSS-атаке злоумышленник может украсть refresh token. Для учебного проекта — допустимый компромисс. В продакшене: httpOnly cookie + CSRF protection.
3. **Race condition при refresh:** Без очереди (failedQueue) параллельные 401-запросы сломают авторизацию — каждый попытается использовать одноразовый refresh token.
4. **Vite warnings о dynamic/static imports:** При сборке Vite предупреждает, что `auth.ts` и `stores/auth.ts` импортируются и статически, и динамически. Это ожидаемо: динамические импорты в `axios.ts` — намеренные (lazy import для избежания циклических зависимостей).
5. **Tailwind CSS 3.4 vs 4.x:** Выбрана версия 3.4 — больше документации и примеров, явный `tailwind.config.js`. В 4.x конфигурация через CSS (@theme) — менее привычна.

## Связь с предыдущими шагами

- **Auth Service (шаг 1.1):** Frontend вызывает эндпоинты `/auth/register`, `/auth/login`, `/auth/refresh`, `/auth/me` — все реализованы в auth-service.
- **API Gateway (шаг 1.2):** Все запросы проходят через gateway (порт 8080). CORS настроен для `localhost:5173`. Gateway добавляет `X-User-Id` header для downstream сервисов.
- **Nginx (шаг 0.2):** `infrastructure/nginx/nginx.conf` уже настроен для SPA (`try_files $uri /index.html`) и проксирования API. `frontend/nginx.conf` — отдельный конфиг для standalone Docker-контейнера фронтенда.
- **Все сервисы (portfolio, planner, networth):** Заглушки View-компонентов подготовлены для будущей интеграции с API этих сервисов.
