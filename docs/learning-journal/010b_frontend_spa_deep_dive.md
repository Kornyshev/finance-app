# 010b. Frontend SPA — скелет приложения: подробный разбор

**Дата:** 2026-03-15
**Шаг плана:** Фаза 6, Шаг 6.1 — Скелет приложения (docs/implementation_plan.md)
**Связанный журнал:** [010_frontend_spa_skeleton.md](010_frontend_spa_skeleton.md)

---

## 1. Пошаговая хронология реализации

### Шаг 1: Анализ бэкенда перед началом работы

Прежде чем писать код фронтенда, нужно было точно понять, с каким API он будет общаться. Были проанализированы:

- **Auth Service** (`services/auth-service/`) — контроллер `AuthController.java`, DTO-классы (`LoginRequest`, `RegisterRequest`, `RefreshTokenRequest`, `AuthResponse`, `UserResponse`).
- **API Gateway** (`services/api-gateway/`) — конфигурация маршрутов в `application.yml`, CORS-настройки (разрешён `localhost:5173`), JWT-фильтр (`JwtAuthGlobalFilter.java`).

Результат: полная картина эндпоинтов, их путей, полей запросов/ответов, и механизма авторизации.

**Аналогия для QA:** Это как изучение API-спецификации перед написанием автотестов — без понимания контракта невозможно написать корректный клиент.

### Шаг 2: Создание структуры директорий

```bash
mkdir -p frontend/src/{api,components/layout,router,stores,types,views}
```

Создана следующая структура:
```
frontend/src/
├── api/              # HTTP-клиенты (Axios)
├── components/
│   └── layout/       # Компоненты каркаса (sidebar, header)
├── router/           # Маршрутизация
├── stores/           # Pinia-хранилища (глобальное состояние)
├── types/            # TypeScript-интерфейсы
└── views/            # Страницы приложения
```

Ошибок не было — директории создавались впервые, конфликтов быть не могло.

### Шаг 3: Конфигурационные файлы (Phase 1)

Порядок создания:
1. `package.json` — зависимости и npm-скрипты
2. `tsconfig.json` + `tsconfig.app.json` + `tsconfig.node.json` — TypeScript-конфигурация
3. `vite.config.ts` — сборщик, плагин Vue, proxy, alias
4. `postcss.config.js` + `tailwind.config.js` — CSS-пайплайн
5. `index.html` — точка входа HTML
6. `env.d.ts` — декларация типов для Vite и `.vue`-файлов

**Почему именно в таком порядке:** Конфигурация — фундамент проекта. Без `package.json` нельзя установить зависимости. Без tsconfig — TypeScript не будет работать. Без vite.config — сборщик не запустится.

### Шаг 4: Стили и типы (Phase 2-3)

1. `src/style.css` — Tailwind-директивы + базовые стили для тёмной темы
2. `src/types/auth.ts` — TypeScript-интерфейсы, зеркало бэкенд-DTO
3. `src/types/api.ts` — общий тип ответа ошибки

### Шаг 5: API-слой (Phase 4)

1. `src/api/axios.ts` — основной Axios instance с JWT-interceptors
2. `src/api/auth.ts` — функции авторизации (login, register, refresh, getMe)

Ключевое решение: два отдельных экземпляра Axios (подробно в разделе 5).

### Шаг 6: Store, Router, Layout (Phase 5-7)

1. `src/stores/auth.ts` — Pinia-хранилище с логикой авторизации
2. `src/router/index.ts` — маршруты + navigation guard
3. `src/components/layout/TheSidebar.vue` — боковая панель навигации
4. `src/components/layout/TheHeader.vue` — шапка с именем и кнопкой выхода
5. `src/components/layout/AppLayout.vue` — общий каркас страниц

### Шаг 7: Views и Entry Point (Phase 8-9)

1. `src/views/LoginView.vue` — форма входа
2. `src/views/RegisterView.vue` — форма регистрации
3. `src/views/DashboardView.vue` — заглушка главной
4. `src/views/PortfolioView.vue` — заглушка
5. `src/views/PlannerView.vue` — заглушка
6. `src/views/NetWorthView.vue` — заглушка
7. `src/App.vue` — корневой компонент
8. `src/main.ts` — точка входа JavaScript

### Шаг 8: Docker (Phase 10)

1. `Dockerfile` — multi-stage build (node → nginx)
2. `.dockerignore` — исключения при копировании
3. `nginx.conf` — конфигурация Nginx для SPA

### Шаг 9: Установка зависимостей и верификация

```bash
cd frontend && npm install
# → 149 пакетов установлено, 0 уязвимостей

npm run type-check
# → vue-tsc --noEmit — прошёл без ошибок

npm run build
# → vue-tsc + vite build — 10 файлов в dist/, 53KB gzipped
```

**Результат сборки:**
```
dist/index.html                          0.45 kB │ gzip:  0.31 kB
dist/assets/index-hfK0XBvc.css           9.27 kB │ gzip:  2.60 kB
dist/assets/NetWorthView-CgPR0sbD.js     0.59 kB │ gzip:  0.44 kB
dist/assets/PortfolioView-DVgSg6l4.js    0.59 kB │ gzip:  0.44 kB
dist/assets/PlannerView-kmINl0d-.js      0.60 kB │ gzip:  0.44 kB
dist/assets/DashboardView-Bv-90XuI.js    0.71 kB │ gzip:  0.49 kB
dist/assets/AppLayout-BwSLguqm.js        1.95 kB │ gzip:  0.96 kB
dist/assets/LoginView-CKYAubkA.js        2.73 kB │ gzip:  1.35 kB
dist/assets/RegisterView-DVMj2Sfo.js     3.87 kB │ gzip:  1.54 kB
dist/assets/index-BxivDwwR.js          137.10 kB │ gzip: 53.05 kB
```

Обратите внимание: каждый View — отдельный JS-файл. Это результат **code splitting** (ленивая загрузка через `() => import(...)` в router). Браузер загрузит только тот View, который пользователь открыл.

---

## 2. Проблемы и их решения

### Проблема 1: Vite warnings о dynamic/static imports

**Предупреждения при сборке:**
```
(!) src/api/auth.ts is dynamically imported by src/api/axios.ts
    but also statically imported by src/stores/auth.ts,
    dynamic import will not move module into another chunk.

(!) src/stores/auth.ts is dynamically imported by src/api/axios.ts
    but also statically imported by src/components/layout/TheHeader.vue,
    src/main.ts, src/router/index.ts, src/views/DashboardView.vue,
    src/views/LoginView.vue, src/views/RegisterView.vue,
    dynamic import will not move module into another chunk.
```

**Почему возникает:** В файле `api/axios.ts` используются **динамические импорты** (`await import('@/api/auth')` и `await import('@/stores/auth')`), но эти же модули **статически** импортируются из других файлов. Vite сообщает, что динамический импорт не вынесет модуль в отдельный chunk, потому что он уже включён в основной бандл через статический импорт.

**Почему это не проблема:** Динамические импорты в `axios.ts` сделаны **не для code splitting**, а для **разрыва циклических зависимостей**. Цепочка:
```
axios.ts → (статический) → auth.ts → (статический) → axios.ts  ← ЦИКЛ!
axios.ts → (статический) → stores/auth.ts → (статический) → router → ... → axios.ts  ← ЦИКЛ!
```

Lazy `import()` разрывает цикл: модуль загружается в момент вызова, а не при инициализации файла.

**Как избежать в будущем:** Это осознанный паттерн. Альтернатива — вынести `setAccessToken`/`getAccessToken` в отдельный файл (`token.ts`), чтобы разорвать зависимость. Но lazy import — стандартный и простой подход.

### Проблема 2 (потенциальная): Refresh token — не httpOnly cookie

**Суть:** Бэкенд Auth Service возвращает refresh token в JSON body ответа (`AuthResponse.refreshToken`), а не через `Set-Cookie: HttpOnly`. Фронтенд сохраняет его в `localStorage`.

**Почему это проблема:** При XSS-атаке (межсайтовый скриптинг) злоумышленник может выполнить `localStorage.getItem('refreshToken')` и украсть токен.

**Почему принято такое решение:** Для смены на httpOnly cookie нужно модифицировать бэкенд (Auth Service), что выходит за рамки текущего шага. Для учебного проекта — допустимый компромисс.

**Как защищает текущая архитектура:**
- Access token хранится в **closure** (переменная в `axios.ts`) — недоступен через `localStorage` или `sessionStorage`.
- Access token живёт 1 час — даже при утечке окно атаки ограничено.
- Refresh token в localStorage — единственное слабое место.

**Как исправить в будущем:** Модифицировать `AuthController.java` в auth-service — возвращать refresh token через `Set-Cookie: HttpOnly; Secure; SameSite=Strict`, а не в JSON body.

---

## 3. Структура проекта с пояснениями

```
frontend/
├── index.html              # HTML-точка входа (как index.jsp в Spring MVC)
├── package.json            # Зависимости и скрипты (как build.gradle.kts)
├── package-lock.json       # Фиксированные версии (как gradle.lock)
├── tsconfig.json           # Корневой TS-конфиг (ссылки на подконфиги)
├── tsconfig.app.json       # TS для src/ (strict mode, path aliases)
├── tsconfig.node.json      # TS для vite.config.ts (Node.js окружение)
├── vite.config.ts          # Конфиг сборщика (как раздел build в Gradle)
├── postcss.config.js       # PostCSS плагины (Tailwind + Autoprefixer)
├── tailwind.config.js      # Настройки Tailwind CSS (тема, цвета)
├── env.d.ts                # Декларации типов для .vue файлов
├── Dockerfile              # Multi-stage сборка
├── .dockerignore           # Исключения для Docker
├── nginx.conf              # Nginx для standalone контейнера
│
└── src/
    ├── main.ts             # Точка входа JS (как main() в Spring Boot)
    ├── App.vue             # Корневой компонент (как @SpringBootApplication)
    ├── style.css           # Глобальные стили (Tailwind directives)
    │
    ├── api/                # HTTP-клиенты
    │   ├── axios.ts        # Базовый Axios + interceptors
    │   └── auth.ts         # Auth API функции
    │
    ├── components/         # Переиспользуемые Vue-компоненты
    │   └── layout/         # Компоненты каркаса
    │       ├── AppLayout.vue    # Общая обёртка (sidebar + header + content)
    │       ├── TheSidebar.vue   # Боковая навигация
    │       └── TheHeader.vue    # Верхняя шапка
    │
    ├── router/             # Маршрутизация
    │   └── index.ts        # Определение маршрутов + guards
    │
    ├── stores/             # Глобальное состояние (Pinia)
    │   └── auth.ts         # Store авторизации
    │
    ├── types/              # TypeScript-интерфейсы
    │   ├── auth.ts         # DTO авторизации
    │   └── api.ts          # Общие API-типы
    │
    └── views/              # Страницы (по одной на маршрут)
        ├── LoginView.vue
        ├── RegisterView.vue
        ├── DashboardView.vue
        ├── PortfolioView.vue
        ├── PlannerView.vue
        └── NetWorthView.vue
```

### Подробный разбор каждой директории

---

### `src/api/` — HTTP-клиент

**Аналогия для бэкендера:** Это как `RestClient` (или `WebClient`) в Spring — обёртка над HTTP-запросами. В бэкенде вы делаете `restClient.get().uri("/api").retrieve()`, здесь — `axios.get('/api')`.

#### `api/axios.ts` — основной Axios instance

Этот файл — **сердце HTTP-коммуникации**. Он делает три вещи:

**1. Хранит access token в closure:**
```typescript
// Переменная НЕ экспортируется — доступ только через get/set функции.
// Это обычная переменная модуля, а не ref() из Vue.
// Она НЕ реактивна — UI не перерендерится при её изменении.
// И это правильно: токен — инфраструктурная деталь, а не данные для отображения.
let accessToken: string | null = null

export function getAccessToken(): string | null {
  return accessToken
}

export function setAccessToken(token: string | null): void {
  accessToken = token
}
```

Почему **closure, а не localStorage**: переменная `accessToken` живёт в памяти JavaScript-процесса. Она недоступна через DevTools → Application → Local Storage, и недоступна для XSS-скриптов, которые обычно ищут токены именно в localStorage/sessionStorage/cookies.

Почему **НЕ `ref()`** из Vue: токен используется только в Axios interceptors. Ему не нужна реактивность (никакой компонент не отображает значение токена). `ref()` добавил бы ненужный overhead.

**2. Создаёт Axios instance с baseURL:**
```typescript
const api = axios.create({
  baseURL: '/api/v1',
  headers: { 'Content-Type': 'application/json' },
})
```

`baseURL: '/api/v1'` означает, что `api.get('/auth/me')` отправит GET на `/api/v1/auth/me`. В dev-режиме Vite proxy перенаправит это на `http://localhost:8080/api/v1/auth/me` (API Gateway).

**Аналогия:** Это как `@FeignClient(url = "http://api-gateway:8080/api/v1")` в Spring — централизованная конфигурация базового URL.

**3. Настраивает interceptors** — подробно в разделе 5.

#### `api/auth.ts` — функции авторизации

```typescript
// Отдельный экземпляр Axios БЕЗ interceptors
const plainAxios = axios.create({
  baseURL: '/api/v1',
  headers: { 'Content-Type': 'application/json' },
})
```

**Критически важно:** `plainAxios` — это **другой** экземпляр Axios. У него **нет** interceptors. Зачем:

Представьте, что `authApi.refresh()` использует основной `api`:
1. Refresh token невалиден → бэкенд возвращает 401
2. Response interceptor в `api` видит 401 → пытается сделать refresh
3. Refresh снова даёт 401 → interceptor снова пытается refresh
4. **Бесконечный цикл!**

Поэтому auth-запросы идут через «чистый» Axios без interceptors. Если refresh не сработал — просто бросается ошибка, и вызывающий код (store) решает что делать.

**Аналогия:** Это как иметь два HTTP-клиента в бэкенде: один с retry-логикой, другой — без. Запрос на проверку «жив ли сервис» не должен сам ретраиться бесконечно.

Функции auth API:
| Функция | HTTP-метод | Путь | Назначение |
|---------|-----------|------|------------|
| `register(data)` | POST | `/auth/register` | Регистрация нового пользователя |
| `login(data)` | POST | `/auth/login` | Вход по email + password |
| `refresh(data)` | POST | `/auth/refresh` | Обновление access token |
| `getMe()` | GET | `/auth/me` | Получение данных текущего пользователя |

Обратите внимание на `getMe()`:
```typescript
async getMe(): Promise<UserResponse> {
  const response = await plainAxios.get<UserResponse>('/auth/me', {
    headers: { Authorization: `Bearer ${getAccessToken()}` },
  })
  return response.data
}
```

`getMe()` **вручную** добавляет Authorization header, потому что использует `plainAxios` (без request interceptor). Это единственный защищённый эндпоинт в auth API — остальные публичные.

---

### `src/components/layout/` — каркас приложения

**Аналогия:** В Spring MVC есть концепция layout/template (Thymeleaf Layout Dialect, Tiles). В Vue — это компоненты-обёртки, которые определяют общую структуру страницы.

#### `AppLayout.vue` — главный каркас

```vue
<template>
  <div class="flex h-screen">           <!-- Flex-контейнер на всю высоту экрана -->
    <TheSidebar />                       <!-- Боковая панель (слева, фиксированная ширина) -->
    <div class="flex-1 flex flex-col overflow-hidden">  <!-- Правая часть (растягивается) -->
      <TheHeader />                      <!-- Шапка (сверху, фиксированная высота) -->
      <main class="flex-1 overflow-auto p-6">           <!-- Контент (скроллится) -->
        <RouterView />                   <!-- Сюда рендерится текущая страница -->
      </main>
    </div>
  </div>
</template>
```

Визуальная схема:
```
┌──────────────────────────────────────────────────┐
│                    AppLayout                      │
│  ┌──────────┬───────────────────────────────────┐ │
│  │          │         TheHeader                 │ │
│  │          │  ┌─────────────────────────────┐  │ │
│  │ TheSide  │  │  имя пользователя │ Logout  │  │ │
│  │  bar     │  └─────────────────────────────┘  │ │
│  │          ├───────────────────────────────────┤ │
│  │ Dashboard│                                   │ │
│  │ Portfolio│         <RouterView />             │ │
│  │ Planner  │    (здесь рендерится текущий View) │ │
│  │ Net Worth│                                   │ │
│  │          │                                   │ │
│  └──────────┴───────────────────────────────────┘ │
└──────────────────────────────────────────────────┘
```

**Ключевой момент — `<RouterView />`:** Этот специальный компонент Vue Router — «слот», куда вставляется текущая страница. Когда пользователь переходит по маршруту `/portfolio`, Vue Router рендерит `PortfolioView.vue` **внутри** этого `<RouterView />`, а AppLayout остаётся на месте.

**Аналогия:** Это как `@yield('content')` в Blade (Laravel) или `<div th:replace="~{content}">` в Thymeleaf — шаблон страницы с «дыркой» для контента.

#### `TheSidebar.vue` — навигация

```typescript
const navItems = [
  { name: 'dashboard', label: 'Dashboard', icon: '📊', path: '/' },
  { name: 'portfolio', label: 'Portfolio', icon: '💼', path: '/portfolio' },
  { name: 'planner',   label: 'Planner',   icon: '📈', path: '/planner' },
  { name: 'networth',  label: 'Net Worth',  icon: '🏦', path: '/networth' },
]
```

Навигация описана как **данные** (массив объектов), а не захардкожена в HTML. Это позволяет легко добавлять/удалять пункты меню — достаточно добавить объект в массив.

**Определение активного маршрута:**
```typescript
function isActive(item: { name: string; path: string }): boolean {
  if (item.path === '/') {
    return route.path === '/'           // Dashboard активен ТОЛЬКО на точном '/'
  }
  return route.path.startsWith(item.path)  // Portfolio активен на '/portfolio', '/portfolio/123'
}
```

Для Dashboard проверяем **точное совпадение** (`=== '/'`), иначе Dashboard подсвечивался бы на **всех** страницах (каждый путь начинается с `/`). Для остальных пунктов — `startsWith`, чтобы подсвечивать родительский пункт при навигации по вложенным страницам.

**`<RouterLink>` вместо `<a href>`:** Обычные HTML-ссылки перезагружают всю страницу. `<RouterLink>` перехватывает клик, обновляет URL через History API и рендерит нужный компонент — **без перезагрузки страницы**. Это суть SPA (Single Page Application).

#### `TheHeader.vue` — шапка

```vue
<template>
  <header class="h-16 bg-dark-card border-b border-dark-border flex items-center justify-end px-6">
    <div class="flex items-center gap-4">
      <span class="text-sm text-slate-400">{{ authStore.displayName }}</span>
      <button @click="authStore.logout()">Logout</button>
    </div>
  </header>
</template>
```

`authStore.displayName` — computed property из Pinia store. Показывает:
- `"Иван Иванов"` — если задано имя и фамилия
- `"Иван"` — если задано только имя
- `"user@example.com"` — если имя не задано

`@click="authStore.logout()"` — вызывает действие `logout()` из store, которое очищает токены и редиректит на `/login`.

---

### `src/router/` — маршрутизация

**Аналогия:** Это как `@RequestMapping` в Spring MVC — маппинг URL → обработчик. Только в Vue маппинг URL → компонент.

Подробный разбор маршрутов и guards — в разделах 5 и 6.

---

### `src/stores/` — глобальное состояние (Pinia)

**Аналогия:** Pinia store — это как `@Service` в Spring, который хранит состояние в памяти и доступен из любого места. В Spring обычно `@Service` stateless (не хранит состояние), но в Vue store — это **именно** хранилище данных.

В бэкенде состояние пользователя хранится в БД. Во фронтенде — в Pinia store (в памяти браузера). При перезагрузке страницы состояние теряется и восстанавливается через `initialize()` — вызов refresh API.

Подробный разбор authStore — в разделе 5.

---

### `src/types/` — TypeScript-интерфейсы

**Аналогия:** Это как DTO-классы в Java (`LoginRequest.java`, `AuthResponse.java`). Но в TypeScript интерфейсы существуют **только на этапе компиляции** — в скомпилированном JavaScript их нет. Они нужны для:
- Автодополнения в IDE
- Проверки типов при компиляции (`vue-tsc --noEmit`)
- Документации — видно, какие поля ожидает API

#### `types/auth.ts`

| Интерфейс | Бэкенд-аналог | Поля | Описание |
|-----------|---------------|------|----------|
| `LoginRequest` | `LoginRequest.java` | `email`, `password` | Тело POST /auth/login |
| `RegisterRequest` | `RegisterRequest.java` | `email`, `password`, `firstName?`, `lastName?` | Тело POST /auth/register |
| `AuthResponse` | `AuthResponse.java` | `accessToken`, `refreshToken`, `expiresIn` | Ответ на login/register/refresh |
| `UserResponse` | `UserResponse.java` | `id`, `email`, `firstName`, `lastName`, `createdAt` | Ответ GET /auth/me |

Обратите внимание на отличия от Java:
- `firstName?: string` — знак `?` означает опциональное поле (как `@Nullable` в Java)
- `firstName: string | null` — union type (значение может быть string ИЛИ null)
- `?` — поле может **отсутствовать** в объекте. `| null` — поле **присутствует**, но может быть null

В `RegisterRequest` firstName/lastName — опциональные (`?`), потому что пользователь может не заполнить эти поля при регистрации. В `UserResponse` — `string | null`, потому что API **всегда** возвращает эти поля, но они могут быть null.

#### `types/api.ts`

```typescript
export interface ErrorResponse {
  status: number     // HTTP-статус (401, 404, 500)
  error: string      // Краткое описание ("Unauthorized", "Not Found")
  message: string    // Подробное сообщение ("Invalid credentials")
  timestamp: string  // ISO-дата ошибки
}
```

Это формат ошибок, который возвращает бэкенд через `@ControllerAdvice`. Пока не используется в коде фронтенда, но подготовлен для будущих страниц.

---

### `src/views/` — страницы

**Аналогия:** Каждый View — это как отдельная HTML-страница в классическом веб-приложении. Но в SPA все Views загружаются динамически без перезагрузки.

**Соглашение о именовании:** `*View.vue` — суффикс View обозначает, что это компонент-страница (рендерится на маршрут), а не переиспользуемый UI-компонент.

`LoginView.vue` и `RegisterView.vue` — полноценные формы с обработкой ошибок. Остальные (`DashboardView`, `PortfolioView`, `PlannerView`, `NetWorthView`) — заглушки с заголовком и описанием, будут реализованы в следующих шагах.

---

## 4. Как пользоваться — полная инструкция

### Установка и запуск

#### 1. Установка зависимостей

```bash
cd frontend
npm install
```

Команда `npm install` читает `package.json`, скачивает все зависимости в папку `node_modules/` и создаёт `package-lock.json` (фиксированные версии).

**Аналогия:** Это как `./gradlew build` в Java — скачивание зависимостей из репозитория (npm registry вместо Maven Central).

#### 2. Запуск dev-сервера

```bash
npm run dev
```

Выведет:
```
VITE v6.4.1  ready in XXX ms

  ➜  Local:   http://localhost:5173/
  ➜  Network: use --host to expose
```

**Что происходит:** Vite запускает dev-сервер на порту 5173. Он не компилирует весь проект заранее — вместо этого трансформирует каждый файл по запросу браузера. Это обеспечивает мгновенный старт (< 500ms) даже на больших проектах.

**Hot Module Replacement (HMR):** При изменении файла — обновляется только изменённый компонент без перезагрузки страницы. Состояние формы (введённый текст) сохраняется.

#### 3. Открытие в браузере

Откройте `http://localhost:5173/` в браузере.

**Что произойдёт:**
1. Браузер загрузит `index.html`
2. `index.html` загрузит `main.ts`
3. `main.ts` вызовет `authStore.initialize()` — попытка восстановить сессию
4. Refresh token в localStorage отсутствует → `initialize()` завершается моментально
5. Приложение монтируется, router переходит на `/`
6. Navigation guard видит: `isAuthenticated === false` → редирект на `/login`
7. Рендерится `LoginView.vue`

#### 4. Страница /login — что увидите

Экран входа в тёмной теме:
- Заголовок **"Finance App"** по центру сверху
- Карточка с формой на тёмном фоне:
  - Заголовок **"Вход"**
  - Поле **Email** — `<input type="email">`, placeholder "user@example.com"
  - Поле **Пароль** — `<input type="password">`, placeholder "••••••"
  - Кнопка **"Войти"** — синяя, на всю ширину
  - Ссылка **"Нет аккаунта? Зарегистрироваться"** — ведёт на `/register`

Если введены неправильные данные и бэкенд возвращает ошибку — над формой появится красная плашка с текстом ошибки из API (поле `message` из ответа).

#### 5. Как зарегистрироваться

1. На странице `/login` нажмите **"Зарегистрироваться"**
2. Откроется форма с полями:
   - **Имя** (необязательное) — placeholder "Иван"
   - **Фамилия** (необязательное) — placeholder "Иванов"
   - **Email** (обязательное) — placeholder "user@example.com"
   - **Пароль** (обязательное, минимум 6 символов) — placeholder "Минимум 6 символов"
3. Нажмите **"Зарегистрироваться"**
4. Если успешно:
   - Бэкенд вернёт `AuthResponse` с access + refresh token
   - `authStore.register()` сохранит токены
   - Вызовет `authApi.getMe()` для получения данных пользователя
   - Router перенаправит на Dashboard (`/`)

#### 6. Как залогиниться

1. Введите email и пароль на странице `/login`
2. Нажмите **"Войти"**
3. Фронтенд отправит POST на `/api/v1/auth/login` с `{ email, password }`
4. Если успешно — то же, что при регистрации: сохранение токенов, загрузка профиля, редирект

**Если бэкенд не запущен:** Увидите ошибку "Ошибка при входе. Попробуйте ещё раз." (фоллбэк-сообщение, так как Axios не получит response от сервера).

#### 7. Что увидите после логина — Dashboard

После успешного входа откроется Dashboard:
- **Слева** — sidebar с 4 пунктами меню (Dashboard подсвечен синим)
- **Сверху** — header с именем пользователя (или email) и кнопкой Logout
- **По центру** — карточка "Добро пожаловать, [Имя]! Здесь будет сводная информация по вашим финансам."

#### 8. Навигация между страницами

Кликните на любой пункт в sidebar:
- **Dashboard** (`/`) — приветствие с именем
- **Portfolio** (`/portfolio`) — заглушка "Инвестиционный портфель — сделки и позиции."
- **Planner** (`/planner`) — заглушка "Финансовый планировщик — прогноз роста капитала."
- **Net Worth** (`/networth`) — заглушка "Чистое состояние — активы и обязательства."

Переходы происходят **мгновенно** — без перезагрузки страницы. Sidebar и header **не перерисовываются** — обновляется только центральная часть (содержимое `<RouterView />`).

Текущий пункт меню подсвечивается синим цветом (`bg-blue-600/20 text-blue-400`).

#### 9. Logout

Нажмите кнопку **"Logout"** в правом верхнем углу header.

Что произойдёт:
1. `authStore.logout()` вызывается
2. `user.value = null` — данные пользователя очищаются
3. `setAccessToken(null)` — access token обнуляется
4. `localStorage.removeItem('refreshToken')` — refresh token удаляется
5. `router.push('/login')` — редирект на страницу входа

#### 10. Защита маршрутов

Если неавторизованный пользователь попытается зайти на `/portfolio`:
1. Navigation guard (`router.beforeEach`) сработает
2. `authStore.isAuthenticated` вернёт `false` (нет user)
3. Пользователь будет перенаправлен на `/login`

Если **авторизованный** пользователь зайдёт на `/login`:
1. Navigation guard увидит `meta.requiresAuth === false` → публичный маршрут
2. Но `authStore.isAuthenticated === true` → пользователь уже вошёл
3. Редирект на Dashboard (`/`) — нет смысла показывать форму входа

#### 11. Сохранение сессии при перезагрузке

1. Пользователь залогинен, обновляет страницу (F5)
2. Всё состояние в памяти теряется (Pinia, access token в closure)
3. `main.ts` вызывает `authStore.initialize()` **ДО** монтирования приложения
4. `initialize()` находит refresh token в localStorage
5. Отправляет POST `/api/v1/auth/refresh` с этим токеном
6. Получает новый access token + обновлённый refresh token
7. Вызывает GET `/api/v1/auth/me` — получает данные пользователя
8. Приложение монтируется с восстановленной сессией

**Если refresh token истёк (прошло > 30 дней):**
- `authApi.refresh()` вернёт ошибку
- `initialize()` поймает её в `catch`
- Очистит localStorage от невалидного refresh token
- Приложение монтируется без авторизации
- Router редиректнет на `/login`

#### 12. Docker-сборка

```bash
cd frontend
docker build -t finance-app-frontend .
```

Запуск контейнера:
```bash
docker run -p 3000:80 finance-app-frontend
```

Откройте `http://localhost:3000` — увидите собранное SPA. Но без бэкенда авторизация работать не будет (нет proxy на API Gateway).

#### 13. Проверка TypeScript

```bash
npm run type-check
```

Команда `vue-tsc --noEmit` проверяет все `.ts` и `.vue` файлы на ошибки типов. `--noEmit` означает, что файлы не компилируются в JavaScript — только проверка.

**Аналогия:** Это как `javac` без создания `.class` файлов — чисто проверка корректности кода.

#### 14. Production-сборка

```bash
npm run build
```

Команда выполняет:
1. `vue-tsc --noEmit` — проверка типов (если ошибки — сборка остановится)
2. `vite build` — компиляция TypeScript, бандлинг, минификация, tree-shaking

Результат появляется в `dist/`:
```
dist/
├── index.html           # HTML с ссылками на бандлы
└── assets/
    ├── index-xxx.css    # Все стили (Tailwind + кастомные), минифицированы
    ├── index-xxx.js     # Основной бандл (Vue + Router + Pinia + Axios)
    ├── LoginView-xxx.js # Lazy-loaded чанк
    ├── RegisterView-xxx.js
    ├── AppLayout-xxx.js
    ├── DashboardView-xxx.js
    ├── PortfolioView-xxx.js
    ├── PlannerView-xxx.js
    └── NetWorthView-xxx.js
```

---

## 5. Аутентификация — подробный разбор

### Общая архитектура auth-flow

```
┌─────────────────────────────────────────────────────────────────────────┐
│                          БРАУЗЕР                                        │
│                                                                         │
│  ┌─────────┐    ┌──────────┐    ┌──────────┐    ┌──────────────────┐   │
│  │ Login   │───▶│ authStore│───▶│ authApi  │───▶│ plainAxios      │   │
│  │ View    │    │ (Pinia)  │    │ (auth.ts)│    │ (без interceptor)│   │
│  └─────────┘    └──────────┘    └──────────┘    └────────┬─────────┘   │
│                       │                                   │             │
│                       │ setAccessToken()                  │             │
│                       ▼                                   │             │
│                 ┌──────────┐                              │             │
│                 │ closure  │                              │             │
│                 │ (axios.ts)│                             │             │
│                 └──────────┘                              │             │
│                       │                                   │             │
│                       │ Bearer token                      │             │
│                       ▼                                   │             │
│  ┌─────────┐    ┌──────────┐                              │             │
│  │ Portfolio│───▶│ api      │                              │             │
│  │ View    │    │ (axios)  │                              │             │
│  └─────────┘    │ + interc.│                              │             │
│                 └────┬─────┘                              │             │
│                      │                                    │             │
└──────────────────────┼────────────────────────────────────┼─────────────┘
                       │                                    │
                       ▼                                    ▼
              ┌─────────────────────────────────────────────────┐
              │          Vite Proxy (dev) / Nginx (prod)         │
              │              /api → localhost:8080               │
              └─────────────────────┬───────────────────────────┘
                                    │
                                    ▼
              ┌─────────────────────────────────────────────────┐
              │              API Gateway (:8080)                 │
              │    JWT фильтр → route → downstream service       │
              └─────────────────────┬───────────────────────────┘
                                    │
                                    ▼
              ┌─────────────────────────────────────────────────┐
              │              Auth Service (:8081)                │
              │    /register, /login, /refresh, /me              │
              └─────────────────────────────────────────────────┘
```

### authStore (Pinia) — подробный разбор

```typescript
export const useAuthStore = defineStore('auth', () => {
  // --- СОСТОЯНИЕ ---

  // Данные текущего пользователя. null = не авторизован.
  const user = ref<UserResponse | null>(null)

  // Флаг загрузки (для показа спиннера при initialize)
  const isLoading = ref(false)

  // --- ГЕТТЕРЫ (computed properties) ---

  // true, если пользователь авторизован
  const isAuthenticated = computed(() => user.value !== null)

  // Отображаемое имя пользователя
  const displayName = computed(() => {
    if (!user.value) return ''
    if (user.value.firstName) {
      return user.value.lastName
        ? `${user.value.firstName} ${user.value.lastName}`  // "Иван Иванов"
        : user.value.firstName                                // "Иван"
    }
    return user.value.email                                    // "user@example.com"
  })
```

**`ref()` vs `computed()`:**
- `ref()` — реактивная переменная. Можно читать и писать: `user.value = newUser`.
- `computed()` — производное значение. Автоматически пересчитывается при изменении зависимостей. Только для чтения.

**Аналогия:** `ref()` — как поле класса (`private User user`). `computed()` — как метод-геттер, который вычисляет значение на лету (`getDisplayName()`). Но с магией: Vue отслеживает зависимости и обновляет UI, когда computed-значение меняется.

```typescript
  // --- ДЕЙСТВИЯ ---

  // Восстановление сессии при перезагрузке страницы
  async function initialize(): Promise<void> {
    const refreshToken = localStorage.getItem('refreshToken')
    if (!refreshToken) return  // Нет сохранённого refresh token — нечего восстанавливать

    try {
      isLoading.value = true
      // 1. Обновляем access token через refresh endpoint
      const response = await authApi.refresh({ refreshToken })
      setAccessToken(response.accessToken)
      // 2. Сохраняем НОВЫЙ refresh token (бэкенд выдаёт новый при каждом refresh)
      localStorage.setItem('refreshToken', response.refreshToken)
      // 3. Загружаем данные пользователя
      user.value = await authApi.getMe()
    } catch {
      // Refresh token невалиден (истёк или отозван бэкендом)
      localStorage.removeItem('refreshToken')
      setAccessToken(null)
    } finally {
      isLoading.value = false
    }
  }
```

**Почему `initialize()` вызывается ДО `app.mount('#app')`:**

```typescript
// main.ts
const authStore = useAuthStore()
authStore.initialize().then(() => {
  app.mount('#app')    // ← Приложение монтируется ПОСЛЕ initialize
})
```

Если бы `app.mount()` вызывался сразу, произошло бы:
1. Приложение монтируется → router переходит на `/`
2. Navigation guard видит `isAuthenticated === false` → редирект на `/login`
3. Пользователь видит форму входа
4. Через 200ms `initialize()` завершается → `isAuthenticated = true`
5. Но пользователь уже на `/login` → нужен ещё один редирект

С текущим подходом: приложение не монтируется, пока не определён статус авторизации. Пользователь **не видит мерцания** login → dashboard.

```typescript
  // Вход в систему
  async function login(data: LoginRequest): Promise<void> {
    const response = await authApi.login(data)    // POST /auth/login
    setAccessToken(response.accessToken)            // Сохраняем в closure
    localStorage.setItem('refreshToken', response.refreshToken)  // Сохраняем в localStorage
    user.value = await authApi.getMe()              // Загружаем профиль
  }

  // Регистрация — аналогично login
  async function register(data: RegisterRequest): Promise<void> {
    const response = await authApi.register(data)
    setAccessToken(response.accessToken)
    localStorage.setItem('refreshToken', response.refreshToken)
    user.value = await authApi.getMe()
  }

  // Выход
  function logout(): void {
    user.value = null                               // Очищаем данные пользователя
    setAccessToken(null)                             // Очищаем access token
    localStorage.removeItem('refreshToken')          // Удаляем refresh token
    router.push('/login')                            // Редирект на страницу входа
  }
```

**Обратите внимание:** `login()` и `register()` **не ловят ошибки**. Ошибка пробрасывается вверх — в компонент (LoginView / RegisterView), который показывает сообщение пользователю. Это разделение ответственности: store делает бизнес-логику, view — обработку UI-ошибок.

### Где хранится access token

```
┌─────────────────────────────────────────────────────────┐
│                    api/axios.ts                          │
│                                                         │
│  ┌─ модульная область видимости ───────────────────┐    │
│  │                                                 │    │
│  │  let accessToken: string | null = null  ◀── closure  │
│  │                                                 │    │
│  │  export function getAccessToken() { ... }       │    │
│  │  export function setAccessToken() { ... }       │    │
│  │                                                 │    │
│  └─────────────────────────────────────────────────┘    │
│                                                         │
│  const api = axios.create(...)                          │
│  api.interceptors.request.use(...)  ← читает токен      │
│  api.interceptors.response.use(...) ← обновляет токен    │
│                                                         │
└─────────────────────────────────────────────────────────┘
```

Переменная `accessToken` — **приватная** для модуля `axios.ts`. Она не экспортируется напрямую. Доступ — только через функции `getAccessToken()` и `setAccessToken()`.

**Почему НЕ localStorage:**
| Хранилище | XSS-доступ | DevTools-доступ | Перезагрузка |
|-----------|-----------|-----------------|-------------|
| `localStorage` | `localStorage.getItem('token')` | Application → Local Storage | Сохраняется |
| Closure (переменная) | Недоступен | Недоступен | **Теряется** |

Потеря при перезагрузке — это **фича**: при каждой загрузке страницы мы получаем **новый** access token через refresh. Старый токен (если был скомпрометирован) больше не действует.

### Request interceptor — добавление JWT

```typescript
api.interceptors.request.use((config) => {
  const token = getAccessToken()
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  return config
})
```

**Как это работает:**
1. Любой компонент вызывает `api.get('/portfolio/positions')`
2. **Перед** отправкой запроса Axios вызывает request interceptor
3. Interceptor читает access token из closure
4. Если токен есть — добавляет header `Authorization: Bearer eyJhbGciOi...`
5. Запрос уходит на сервер

**Аналогия:** Это как `ClientHttpRequestInterceptor` в Spring RestTemplate или `ExchangeFilterFunction` в WebClient — фильтр, который модифицирует каждый запрос перед отправкой.

**Почему interceptor, а не ручное добавление в каждом запросе:**
```typescript
// ❌ БЕЗ interceptor — нужно помнить про header в КАЖДОМ запросе
api.get('/portfolio', { headers: { Authorization: `Bearer ${token}` } })
api.get('/planner', { headers: { Authorization: `Bearer ${token}` } })
api.post('/trades', data, { headers: { Authorization: `Bearer ${token}` } })

// ✅ С interceptor — header добавляется автоматически
api.get('/portfolio')
api.get('/planner')
api.post('/trades', data)
```

### Response interceptor — refresh token queue

Это самая сложная часть фронтенда. Разберём пошагово.

**Сценарий:** Access token истёк (прошёл 1 час). Пользователь нажал кнопку, которая отправляет 3 API-запроса параллельно.

```
Запрос 1 ──▶ сервер ──▶ 401 Unauthorized
Запрос 2 ──▶ сервер ──▶ 401 Unauthorized
Запрос 3 ──▶ сервер ──▶ 401 Unauthorized
```

**Без очереди (failedQueue) — проблема:**
```
Запрос 1: получил 401 → вызывает POST /auth/refresh (refreshToken = "abc123")
Запрос 2: получил 401 → вызывает POST /auth/refresh (refreshToken = "abc123")
Запрос 3: получил 401 → вызывает POST /auth/refresh (refreshToken = "abc123")

Бэкенд: refresh token "abc123" использован первым запросом → выдан новый "def456"
Бэкенд: refresh token "abc123" уже недействителен → 401 для запросов 2 и 3
Результат: logout! Пользователь потерял сессию.
```

**С очередью — решение:**
```
Запрос 1: получил 401 → isRefreshing = false → начинает refresh
                        isRefreshing = true

Запрос 2: получил 401 → isRefreshing = true → в очередь (ждёт)
Запрос 3: получил 401 → isRefreshing = true → в очередь (ждёт)

Запрос 1: refresh успешен → новый token → processQueue() → retry всех из очереди
         Запрос 2: retry с новым токеном → 200 OK
         Запрос 3: retry с новым токеном → 200 OK

Запрос 1: retry с новым токеном → 200 OK

Результат: все 3 запроса успешно выполнены, пользователь ничего не заметил.
```

Разбор кода по строкам:

```typescript
// Флаг: идёт ли сейчас процесс refresh
let isRefreshing = false

// Очередь запросов, ожидающих завершения refresh
let failedQueue: Array<{
  resolve: (token: string) => void   // Вызвать, когда refresh успешен
  reject: (error: unknown) => void    // Вызвать, когда refresh провалился
}> = []

// Обработать все запросы в очереди: либо retry (token), либо reject (error)
function processQueue(error: unknown, token: string | null): void {
  failedQueue.forEach((promise) => {
    if (token) {
      promise.resolve(token)  // Каждый ожидающий запрос получит новый токен
    } else {
      promise.reject(error)    // Каждый ожидающий запрос получит ошибку
    }
  })
  failedQueue = []  // Очищаем очередь
}

api.interceptors.response.use(
  (response) => response,  // Успешный ответ — пропускаем без изменений
  async (error) => {
    const originalRequest = error.config as AxiosRequestConfig & { _retry?: boolean }

    // Шаг 1: Фильтрация
    // Если ошибка не 401 — это не проблема авторизации, пробрасываем дальше.
    // Если _retry = true — это уже повторный запрос после refresh, не зацикливаемся.
    if (error.response?.status !== 401 || originalRequest._retry) {
      return Promise.reject(error)
    }

    // Шаг 2: Проверка — refresh уже идёт?
    if (isRefreshing) {
      // Да → создаём Promise, который "повиснет" до завершения refresh
      return new Promise<string>((resolve, reject) => {
        failedQueue.push({ resolve, reject })  // Добавляем в очередь
      }).then((token) => {
        // Когда processQueue() вызовет resolve(token) — retry запрос
        originalRequest.headers = {
          ...originalRequest.headers,
          Authorization: `Bearer ${token}`
        }
        return api(originalRequest)  // Повторяем оригинальный запрос
      })
    }

    // Шаг 3: Первый запрос с 401 — запускаем refresh
    originalRequest._retry = true     // Помечаем как "повторный" (защита от цикла)
    isRefreshing = true                // Блокируем другие запросы от параллельного refresh

    const refreshToken = localStorage.getItem('refreshToken')
    if (!refreshToken) {
      // Нет refresh token → logout
      isRefreshing = false
      processQueue(error, null)
      const { useAuthStore } = await import('@/stores/auth')
      useAuthStore().logout()
      return Promise.reject(error)
    }

    try {
      // Вызываем refresh через plainAxios (без interceptors!)
      const { authApi } = await import('@/api/auth')
      const response = await authApi.refresh({ refreshToken })
      const newToken = response.accessToken

      // Обновляем токены
      setAccessToken(newToken)
      localStorage.setItem('refreshToken', response.refreshToken)

      // Уведомляем все ожидающие запросы в очереди
      processQueue(null, newToken)

      // Повторяем оригинальный запрос с новым токеном
      originalRequest.headers = {
        ...originalRequest.headers,
        Authorization: `Bearer ${newToken}`
      }
      return api(originalRequest)
    } catch (refreshError) {
      // Refresh не удался — logout
      processQueue(refreshError, null)  // Все ожидающие запросы получат ошибку
      const { useAuthStore } = await import('@/stores/auth')
      useAuthStore().logout()
      return Promise.reject(refreshError)
    } finally {
      isRefreshing = false  // Снимаем блокировку
    }
  },
)
```

**Обратите внимание на `await import(...)`:** Это **динамический импорт**. Модуль загружается в момент вызова, а не при инициализации файла. Зачем:

```
axios.ts ← import ← auth.ts ← import ← axios.ts   ← ЦИКЛ при статическом импорте!
```

Динамический `import()` разрывает цикл: `axios.ts` не зависит от `auth.ts` при загрузке. Только когда interceptor реально сработает (401), он загрузит `auth.ts`.

### Refresh token в localStorage

Бэкенд Auth Service возвращает refresh token в JSON body:
```json
{
  "accessToken": "eyJhbGciOi...",
  "refreshToken": "550e8400-e29b-41d4-a716-446655440000",
  "expiresIn": 3600
}
```

Фронтенд сохраняет его:
```typescript
localStorage.setItem('refreshToken', response.refreshToken)
```

**Почему не httpOnly cookie:** Бэкенд должен был бы отправлять `Set-Cookie: refreshToken=...; HttpOnly; Secure; SameSite=Strict` header. Текущий бэкенд этого не делает — возвращает токен в JSON. Для учебного проекта — приемлемо.

### Navigation guard — router.beforeEach

```typescript
router.beforeEach((to) => {
  const authStore = useAuthStore()

  // Проверка 1: Это публичный маршрут?
  if (to.meta.requiresAuth === false) {
    // Да, но если пользователь УЖЕ авторизован — зачем ему /login?
    if (authStore.isAuthenticated) {
      return { name: 'dashboard' }  // Редирект на главную
    }
    return true  // Пускаем на /login или /register
  }

  // Проверка 2: Это защищённый маршрут. Авторизован ли пользователь?
  if (!authStore.isAuthenticated) {
    return { name: 'login' }  // Нет → редирект на /login
  }

  return true  // Да → пропускаем
})
```

**Аналогия:** Это как `SecurityFilterChain` в Spring Security:
- `to.meta.requiresAuth === false` → как `.requestMatchers("/auth/**").permitAll()`
- `!authStore.isAuthenticated` → как `.anyRequest().authenticated()`
- `return { name: 'login' }` → как `.formLogin()`

**Таблица маршрутов:**

| Путь | Компонент | Требует авторизации | Обёрнут в AppLayout |
|------|-----------|---------------------|---------------------|
| `/login` | LoginView | Нет (`meta.requiresAuth: false`) | Нет |
| `/register` | RegisterView | Нет (`meta.requiresAuth: false`) | Нет |
| `/` | DashboardView | Да (по умолчанию) | Да (child of `/`) |
| `/portfolio` | PortfolioView | Да | Да |
| `/planner` | PlannerView | Да | Да |
| `/networth` | NetWorthView | Да | Да |

**Почему по умолчанию `requiresAuth = true`:** Guard проверяет `to.meta.requiresAuth === false`. Если мета-поле не задано — условие не выполнится, и guard перейдёт к проверке авторизации. Это **безопасный подход**: новые маршруты по умолчанию защищены. Нужно явно пометить маршрут как публичный.

### Что происходит при истечении access token

1. Access token живёт 1 час (настроено на бэкенде: `expiresIn = 3600`)
2. Пользователь работает, через 1 час отправляет запрос
3. API Gateway проверяет JWT → токен просрочен → возвращает 401
4. Axios response interceptor перехватывает 401
5. Interceptor извлекает refresh token из localStorage
6. Отправляет POST `/auth/refresh` через plainAxios
7. Бэкенд проверяет refresh token → он валиден (живёт 30 дней) → возвращает новый access token
8. Interceptor обновляет access token в closure и refresh token в localStorage
9. Оригинальный запрос повторяется с новым access token
10. Пользователь ничего не замечает — данные загружаются как обычно

### Что происходит при истечении refresh token

1. Refresh token живёт 30 дней
2. Пользователь не заходил в приложение 31 день
3. `main.ts` вызывает `authStore.initialize()`
4. `initialize()` берёт refresh token из localStorage → отправляет на бэкенд
5. Бэкенд: refresh token просрочен → 401
6. `initialize()` ловит ошибку в `catch`
7. Удаляет невалидный refresh token из localStorage
8. Приложение монтируется без авторизации
9. Router переводит на `/login`
10. Пользователь видит форму входа и логинится заново

---

## 6. Layout и UI

### Sidebar — боковая навигация

Sidebar занимает **фиксированную ширину** 256px (`w-64` = 16rem = 256px при base font 16px).

Состоит из двух зон:
1. **Логотип** — высота 64px (`h-16`), текст "Finance App" белым bold шрифтом
2. **Навигация** — список из 4 пунктов с иконками (emoji)

Каждый пункт меню — `<RouterLink>`:
```html
<RouterLink to="/portfolio" class="flex items-center gap-3 px-3 py-2.5 rounded-lg">
  <span>💼</span>
  <span>Portfolio</span>
</RouterLink>
```

**Активный пункт** (текущая страница):
- Фон: синий с прозрачностью 20% (`bg-blue-600/20`)
- Текст: синий (`text-blue-400`)

**Неактивный пункт:**
- Текст: серый (`text-slate-400`)
- При наведении: фон slate-700/50, текст светлее (`hover:text-slate-200`)

### Header — верхняя шапка

Header — горизонтальная полоса высотой 64px (`h-16`). Содержимое выровнено вправо (`justify-end`):
- Имя пользователя (или email) серым текстом
- Кнопка "Logout" — при наведении текст белеет и появляется фон

### Тёмная тема

Тёмная тема реализована через три компонента:

**1. Tailwind config (`tailwind.config.js`):**
```javascript
darkMode: 'class'  // Тёмная тема активируется CSS-классом, а не медиа-запросом
```

Два режима `darkMode`:
- `'media'` — определяется настройками ОС пользователя (`prefers-color-scheme: dark`)
- `'class'` — определяется CSS-классом на `<html>` — даёт полный контроль

**2. HTML (`index.html`):**
```html
<html lang="ru" class="dark">
```

Класс `dark` на корневом элементе активирует все `dark:` утилиты Tailwind. Сейчас тёмная тема — единственная (нет переключателя светлая/тёмная). При необходимости можно добавить toggle, который будет добавлять/убирать этот класс.

**3. Кастомные цвета:**
```javascript
colors: {
  'dark-bg': '#0f172a',       // Основной фон (slate-900)
  'dark-card': '#1e293b',     // Фон карточек (slate-800) — чуть светлее
  'dark-border': '#334155',   // Рамки (slate-700) — ещё светлее
}
```

Зачем кастомные цвета, если есть стандартные `slate-900`/`slate-800`? Для **семантики**: `bg-dark-card` говорит «это фон карточки», а не «это конкретный оттенок серого». Если решим сменить цветовую схему — меняем только в `tailwind.config.js`.

**4. Глобальные стили (`style.css`):**
```css
@layer base {
  html.dark {
    color-scheme: dark;  /* Подсказка браузеру: scrollbar, input будут в тёмных тонах */
  }
  body {
    @apply min-h-screen;  /* Body всегда занимает минимум высоту экрана */
  }
}
```

`color-scheme: dark` — малоизвестное, но важное свойство. Без него:
- Полоса прокрутки будет белой на тёмном фоне
- Стандартные элементы форм (checkbox, radio) будут светлыми
- Автозаполнение браузера может показать белый фон в input-полях

### Tailwind CSS — как работает

**Концепция:** Вместо написания CSS-классов с произвольными именами (.card-header, .btn-primary), Tailwind предоставляет маленькие утилиты, каждая из которых делает ровно одну вещь:

```html
<!-- Традиционный CSS -->
<div class="card-header">...</div>
/* styles.css */
.card-header {
  height: 64px;
  display: flex;
  align-items: center;
  padding: 0 24px;
  border-bottom: 1px solid #334155;
}

<!-- Tailwind CSS -->
<div class="h-16 flex items-center px-6 border-b border-dark-border">...</div>
<!-- Стили прямо в HTML, не нужен отдельный CSS-файл -->
```

**Ключевые утилиты, использованные в проекте:**

| Утилита | CSS-аналог | Описание |
|---------|-----------|----------|
| `flex` | `display: flex` | Flex-контейнер |
| `items-center` | `align-items: center` | Вертикальное центрирование |
| `justify-end` | `justify-content: flex-end` | Прижать вправо |
| `gap-4` | `gap: 1rem` | Отступ между flex-элементами |
| `w-64` | `width: 16rem` | Ширина 256px |
| `h-16` | `height: 4rem` | Высота 64px |
| `h-screen` | `height: 100vh` | Высота экрана |
| `p-6` | `padding: 1.5rem` | Отступ 24px со всех сторон |
| `px-3` | `padding-left/right: 0.75rem` | Горизонтальный отступ |
| `py-2.5` | `padding-top/bottom: 0.625rem` | Вертикальный отступ |
| `mb-1` | `margin-bottom: 0.25rem` | Нижний отступ |
| `text-xl` | `font-size: 1.25rem` | Размер текста |
| `font-bold` | `font-weight: 700` | Жирный шрифт |
| `text-white` | `color: #fff` | Белый текст |
| `text-slate-400` | `color: #94a3b8` | Серый текст |
| `bg-dark-card` | `background: #1e293b` | Фон карточки (кастомный) |
| `border` | `border-width: 1px` | Рамка |
| `border-dark-border` | `border-color: #334155` | Цвет рамки (кастомный) |
| `rounded-lg` | `border-radius: 0.5rem` | Скругление углов |
| `rounded-xl` | `border-radius: 0.75rem` | Большее скругление |
| `transition-colors` | `transition: color, bg...` | Плавное изменение цвета |
| `hover:bg-slate-700/50` | `&:hover { bg: rgba(...) }` | Фон при наведении с прозрачностью |
| `overflow-hidden` | `overflow: hidden` | Скрыть выходящий контент |
| `overflow-auto` | `overflow: auto` | Скролл при переполнении |
| `min-h-screen` | `min-height: 100vh` | Минимум — высота экрана |
| `antialiased` | `font-smoothing: antialiased` | Сглаживание шрифтов |

**Как Tailwind работает с Vite:**
```
postcss.config.js      →  PostCSS при сборке вызывает:
  1. tailwindcss plugin →  Сканирует все файлы из content[] (tailwind.config.js)
                           Собирает использованные утилиты
                           Генерирует ТОЛЬКО нужный CSS (tree-shaking)
  2. autoprefixer      →  Добавляет -webkit-/-moz- префиксы для старых браузеров
```

Результат: в финальной сборке **9.27 KB CSS** (gzip: 2.60 KB) — только используемые утилиты. Полный Tailwind без tree-shaking — ~3 MB.

### Адаптивность

В текущей реализации адаптивность для мобильных устройств **не реализована**. Sidebar имеет фиксированную ширину 256px и **не скрывается** на узких экранах. На мобильном устройстве sidebar займёт значительную часть экрана.

Для будущей реализации:
- Скрывать sidebar на мобильных (`hidden md:flex`)
- Добавить кнопку-гамбургер в header для открытия sidebar
- Sidebar будет overlay (поверх контента) на мобильных

---

## 7. Взаимодействие с бэкендом

### Vite proxy

```typescript
// vite.config.ts
server: {
  port: 5173,
  proxy: {
    '/api': {
      target: 'http://localhost:8080',  // API Gateway
      changeOrigin: true,
    },
  },
}
```

**Как это работает в dev-режиме:**

```
Браузер: GET http://localhost:5173/api/v1/auth/me
                        │
                        ▼
            Vite Dev Server (:5173)
                        │
    URL начинается с '/api'? → ДА → proxy
                        │
                        ▼
            http://localhost:8080/api/v1/auth/me
                        │
                        ▼
              API Gateway (:8080)
                        │
                        ▼
              Auth Service (:8081)
```

**Зачем proxy:** Без proxy браузер отправил бы запрос на `localhost:5173/api/...`, и Vite вернул бы 404 (такого файла нет). С proxy — запрос перенаправляется на бэкенд.

**`changeOrigin: true`:** Меняет header `Host` в проксированном запросе с `localhost:5173` на `localhost:8080`. Нужно, чтобы бэкенд не отклонил запрос из-за несовпадения Host.

**В production** proxy не нужен — Nginx напрямую маршрутизирует `/api` на API Gateway (настроено в `infrastructure/nginx/nginx.conf`).

### Базовый API-клиент

Два экземпляра Axios (подробно в разделах 3 и 5):

| Instance | Файл | baseURL | Interceptors | Использование |
|----------|------|---------|-------------|---------------|
| `api` | `axios.ts` | `/api/v1` | Request (JWT) + Response (401 refresh) | Все защищённые запросы |
| `plainAxios` | `auth.ts` | `/api/v1` | Нет | Auth API (login, register, refresh, getMe) |

### VITE_API_URL

В плане было указано использование `VITE_API_URL` environment variable для базового URL. В реализации **не используется** — вместо этого `baseURL: '/api/v1'` (относительный путь). Причина:

- В dev-режиме Vite proxy перенаправляет `/api` на `localhost:8080`
- В production Nginx делает то же самое
- Относительный URL работает в обоих случаях — нет необходимости в переменной окружения

Если бы потребовалось обращаться к API напрямую (без proxy), можно было бы использовать:
```typescript
// .env
VITE_API_URL=http://localhost:8080

// axios.ts
const api = axios.create({
  baseURL: import.meta.env.VITE_API_URL + '/api/v1',
})
```

### Полный путь запроса

```
LoginView.vue
  │ authStore.login({ email, password })
  ▼
stores/auth.ts
  │ authApi.login(data)
  ▼
api/auth.ts
  │ plainAxios.post('/auth/login', data)
  ▼
Axios (plainAxios)
  │ POST http://localhost:5173/api/v1/auth/login  { email, password }
  ▼
Vite Proxy (dev) / Nginx (prod)
  │ POST http://localhost:8080/api/v1/auth/login  { email, password }
  ▼
API Gateway (:8080)
  │ Route: /api/v1/auth/** → auth-service:8081
  │ JWT фильтр: /auth/login — публичный маршрут → пропускаем
  │ POST http://auth-service:8081/api/v1/auth/login  { email, password }
  ▼
Auth Service (:8081)
  │ AuthController.login() → AuthService.login()
  │ → Проверка email/password → Генерация JWT → Сохранение refresh token в БД
  │ Response: { accessToken: "eyJ...", refreshToken: "550e...", expiresIn: 3600 }
  ▼
(обратно по цепочке)
  ▼
stores/auth.ts
  │ setAccessToken(response.accessToken)          // В closure
  │ localStorage.setItem('refreshToken', ...)     // В localStorage
  │ user.value = await authApi.getMe()             // Загрузить профиль
  ▼
LoginView.vue
  │ router.push('/')  // Перейти на Dashboard
```

---

## 8. Конфигурация

### `package.json` — зависимости

**Аналогия:** Это как `build.gradle.kts` — описание проекта, зависимостей и скриптов сборки.

#### Метаданные
```json
{
  "name": "finance-app-frontend",   // Имя пакета (не публикуется)
  "private": true,                    // Запрет случайной публикации в npm registry
  "version": "0.1.0",                // Версия (семантическое версионирование)
  "type": "module",                   // ES Modules (import/export) вместо CommonJS (require)
}
```

`"type": "module"` — критически важно. Без этого Node.js использует CommonJS, и `import/export` в конфигах (`postcss.config.js`, `tailwind.config.js`) не работали бы.

#### Скрипты

```json
"scripts": {
  "dev": "vite",                              // Запуск dev-сервера
  "build": "vue-tsc --noEmit && vite build",  // Type-check + продакшн-сборка
  "preview": "vite preview",                   // Просмотр собранного dist/ через мини-сервер
  "type-check": "vue-tsc --noEmit"             // Только проверка типов
}
```

**Аналогия:** Это как tasks в Gradle:
| npm | Gradle |
|-----|--------|
| `npm run dev` | `./gradlew bootRun` |
| `npm run build` | `./gradlew build` |
| `npm run type-check` | `./gradlew compileJava` (без jar) |

#### Dependencies (runtime)

```json
"dependencies": {
  "vue": "^3.5.13",          // UI-фреймворк (как Spring MVC)
  "vue-router": "^4.5.0",   // Маршрутизация (как @RequestMapping)
  "pinia": "^2.3.0",        // State management (как @Service + состояние)
  "axios": "^1.7.9"         // HTTP-клиент (как RestClient/WebClient)
}
```

`^3.5.13` — каретка (`^`) означает «совместимые версии»: допускаются minor и patch обновления (`3.6.0`, `3.5.14`), но не major (`4.0.0`). Это как `implementation("org.springframework.boot:spring-boot:3.4.+")`.

#### DevDependencies (только для разработки)

```json
"devDependencies": {
  "@vitejs/plugin-vue": "^5.2.1",  // Плагин Vite для обработки .vue файлов
  "autoprefixer": "^10.4.20",      // PostCSS: добавляет -webkit- и прочие префиксы
  "postcss": "^8.4.49",            // CSS-постпроцессор (базовая зависимость Tailwind)
  "tailwindcss": "^3.4.17",        // CSS-фреймворк (утилиты)
  "typescript": "~5.6.3",          // Компилятор TypeScript
  "vite": "^6.0.7",               // Сборщик/бандлер (как Gradle build)
  "vue-tsc": "^2.2.0"             // TypeScript-проверка для .vue файлов
}
```

**`~5.6.3`** — тильда означает «только patch-обновления»: допускается `5.6.4`, но не `5.7.0`. TypeScript фиксируется жёстче, потому что minor-обновления могут сломать проверку типов.

**devDependencies vs dependencies:** devDependencies нужны только при разработке/сборке. В production Docker-образе (nginx) их нет — `npm ci` устанавливает их на этапе build, но в финальный nginx-образ попадает только `dist/`.

### `vite.config.ts` — конфигурация сборщика

```typescript
import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import { fileURLToPath, URL } from 'node:url'

export default defineConfig({
  // Плагины
  plugins: [vue()],  // Обработка .vue файлов (SFC — Single File Components)

  // Алиасы для импортов
  resolve: {
    alias: {
      '@': fileURLToPath(new URL('./src', import.meta.url)),
      // Теперь: import Foo from '@/components/Foo.vue'
      // Вместо: import Foo from '../../components/Foo.vue'
    },
  },

  // Dev-сервер
  server: {
    port: 5173,
    proxy: {
      '/api': {
        target: 'http://localhost:8080',
        changeOrigin: true,
      },
    },
  },
})
```

**`plugins: [vue()]`:** Vite из коробки не знает, что делать с `.vue` файлами. Плагин `@vitejs/plugin-vue` учит Vite:
- Разбирать `.vue` файл на три части: `<script>`, `<template>`, `<style>`
- Компилировать `<template>` в JavaScript render-функцию
- Обрабатывать `<style scoped>` (изоляция стилей)
- Поддерживать HMR для компонентов

**`resolve.alias`:** Без алиаса глубоко вложенный файл должен писать `import X from '../../../stores/auth'`. С алиасом: `import X from '@/stores/auth'` — всегда от корня `src/`.

**Важно:** Алиас настроен и в `tsconfig.app.json` (`paths: { "@/*": ["./src/*"] }`) — для TypeScript/IDE. И в `vite.config.ts` — для сборщика. Оба нужны: TypeScript проверяет типы, Vite — разрешает пути при сборке.

### `tsconfig.json` — TypeScript-конфигурация

```json
{
  "files": [],             // Корневой конфиг не включает файлы напрямую
  "references": [
    { "path": "./tsconfig.app.json" },   // Для src/ (Vue-приложение)
    { "path": "./tsconfig.node.json" }    // Для vite.config.ts (Node.js)
  ]
}
```

**Зачем два подконфига:** `src/` (Vue-приложение) работает в **браузере**: ему нужен DOM, ES2020, JSX. `vite.config.ts` работает в **Node.js**: ему не нужен DOM, зато нужен доступ к файловой системе. Разные окружения — разные настройки TypeScript.

**`tsconfig.app.json` — ключевые настройки:**

```json
{
  "compilerOptions": {
    "target": "ES2020",              // Компилировать для ES2020 (поддержка optional chaining, nullish coalescing)
    "module": "ESNext",              // Использовать ES Modules (import/export)
    "lib": ["ES2020", "DOM", "DOM.Iterable"],  // Доступные API: ES2020 + Browser DOM
    "strict": true,                  // Строгий режим: noImplicitAny, strictNullChecks и т.д.
    "noUnusedLocals": true,          // Ошибка на неиспользуемые переменные
    "noUnusedParameters": true,      // Ошибка на неиспользуемые параметры
    "moduleResolution": "bundler",   // Разрешение модулей как в bundler (Vite/Webpack)
    "allowImportingTsExtensions": true,  // import './file.ts' (с расширением)
    "isolatedModules": true,         // Каждый файл — самостоятельный модуль (как Vite обрабатывает)
    "noEmit": true,                  // НЕ генерировать JS (Vite делает это сам)
    "paths": {
      "@/*": ["./src/*"]             // Алиас @ → src/ (для IDE)
    }
  },
  "include": ["src/**/*.ts", "src/**/*.tsx", "src/**/*.vue", "env.d.ts"]
}
```

**`noEmit: true`** — TypeScript используется **только для проверки типов**. Компиляцию TS → JS делает Vite (через esbuild, который в 20x быстрее tsc). Это как если бы `javac` только проверял ошибки, а сборку делал отдельный инструмент.

### `tailwind.config.js` — настройки CSS

```javascript
export default {
  // Какие файлы сканировать для поиска используемых утилит
  content: [
    './index.html',
    './src/**/*.{vue,js,ts,jsx,tsx}',
  ],

  // Тёмная тема через CSS-класс (не медиа-запрос ОС)
  darkMode: 'class',

  // Расширение стандартной палитры
  theme: {
    extend: {
      colors: {
        'dark-bg': '#0f172a',       // Фон приложения
        'dark-card': '#1e293b',     // Фон карточек
        'dark-border': '#334155',   // Цвет рамок
      },
    },
  },

  plugins: [],  // Нет дополнительных плагинов (forms, typography, etc.)
}
```

**`content`** — критически важное поле. Tailwind сканирует указанные файлы, находит все использованные утилиты (`bg-dark-card`, `text-white`, `flex`, ...) и генерирует CSS **только** для них. Если файл не указан в content — его утилиты не попадут в финальный CSS.

**`theme.extend`** — расширяет стандартную палитру, не заменяя её. Все стандартные цвета (`slate-*`, `blue-*`, `red-*`) остаются доступны. Если бы использовали `theme.colors` (без `extend`) — стандартные цвета были бы заменены нашими тремя.

### Dockerfile — multi-stage сборка

```dockerfile
# --- Stage 1: Сборка ---
FROM node:20-alpine AS build       # Легковесный Node.js образ (~130MB)
WORKDIR /app

# Кэширование слоёв: зависимости меняются реже, чем код
COPY package.json package-lock.json* ./
RUN npm ci                          # ci вместо install: точные версии из lock-файла

COPY . .
RUN npm run build                   # vue-tsc + vite build → dist/

# --- Stage 2: Nginx для раздачи статики ---
FROM nginx:1.27-alpine              # Легковесный Nginx (~40MB)

COPY --from=build /app/dist /usr/share/nginx/html
COPY nginx.conf /etc/nginx/conf.d/default.conf

EXPOSE 80
CMD ["nginx", "-g", "daemon off;"]
```

**Почему multi-stage:**
- Stage 1 (`node:20-alpine`): ~130MB + node_modules (~200MB) = ~330MB
- Stage 2 (`nginx:1.27-alpine`): ~40MB + dist (~200KB) = ~40MB

Финальный образ ~40MB вместо ~330MB. Node.js не нужен в runtime — Nginx раздаёт статические файлы.

**`npm ci` vs `npm install`:**
- `npm install` — может обновлять `package-lock.json`
- `npm ci` — строго по `package-lock.json`, если расхождение — ошибка. Для CI/CD и Docker — всегда `ci`.

**`package-lock.json*`:** Звёздочка (`*`) — если файл не существует, COPY не упадёт. На первой сборке lock-файла может не быть.

**Кэширование Docker-слоёв:** `COPY package.json` + `RUN npm ci` — отдельный шаг. Если `package.json` не менялся — Docker использует кэш и не переустанавливает зависимости. Без этой оптимизации `npm ci` выполнялся бы при каждом изменении исходного кода.

### nginx.conf — конфигурация для SPA

```nginx
server {
    listen 80;
    server_name localhost;

    root /usr/share/nginx/html;
    index index.html;

    # SPA: все маршруты → index.html
    location / {
        try_files $uri $uri/ /index.html;
    }

    # Кэширование статических ресурсов
    location ~* \.(js|css|png|jpg|jpeg|gif|ico|svg|woff2?)$ {
        expires 1y;
        add_header Cache-Control "public, immutable";
    }
}
```

**`try_files $uri $uri/ /index.html`** — ключевая директива для SPA:
1. Попробовать найти файл по URL (`$uri`) — для JS/CSS/картинок
2. Попробовать как директорию (`$uri/`)
3. Если ничего не нашлось — отдать `/index.html`

Зачем: когда пользователь заходит на `example.com/portfolio`, Nginx не найдёт файл `/portfolio` и вернёт `index.html`. Vue Router (работающий в JavaScript) увидит URL `/portfolio` и отрендерит `PortfolioView.vue`.

Без `try_files` — Nginx вернул бы 404 на `/portfolio`, потому что такого файла нет.

**Кэширование:** JS/CSS файлы имеют хеш в имени (`index-BxivDwwR.js`). При обновлении кода хеш меняется → браузер загрузит новый файл. Поэтому `expires 1y` безопасен — файл с конкретным хешем **никогда** не изменится. `immutable` говорит браузеру: «даже не проверяй, не обновился ли файл».

### `.env` файлы

В текущей реализации `.env` файлы **не используются**. Вся конфигурация захардкожена:
- API URL: `/api/v1` (относительный, работает через proxy/nginx)
- Порт dev-сервера: `5173` (в vite.config.ts)
- Proxy target: `http://localhost:8080` (в vite.config.ts)

Если понадобятся переменные окружения, Vite поддерживает:
```
# .env — общие переменные (коммитятся в git)
VITE_APP_TITLE=Finance App

# .env.local — локальные (НЕ коммитятся)
VITE_API_URL=http://localhost:8080

# .env.production — только для production build
VITE_API_URL=https://api.finance-app.com
```

Доступ в коде: `import.meta.env.VITE_APP_TITLE`. Префикс `VITE_` обязателен — переменные без него не попадают в клиентский код (защита от утечки серверных секретов).

---

## Словарь терминов

Для QA-инженера, впервые работающего с фронтендом:

| Термин | Описание | Аналогия из бэкенда/QA |
|--------|----------|------------------------|
| **SPA** | Single Page Application — одна HTML-страница, контент меняется через JS | В отличие от MVC, где каждый URL — новая страница от сервера |
| **Component** | Переиспользуемый блок UI (`.vue` файл) | Как Java-класс — инкапсулирует логику и представление |
| **View** | Компонент-страница, привязанный к маршруту | Как `@Controller` метод, обрабатывающий конкретный URL |
| **Store (Pinia)** | Глобальное хранилище состояния | Как `@Service` с `@SessionScope` |
| **Router** | Маппинг URL → компоненты | Как `@RequestMapping` в Spring MVC |
| **Navigation Guard** | Проверка перед переходом на маршрут | Как `SecurityFilterChain` в Spring Security |
| **Interceptor (Axios)** | Обработка запросов/ответов | Как `ClientHttpRequestInterceptor` в RestTemplate |
| **ref()** | Реактивная переменная | Как поле с setter, который автообновляет UI |
| **computed()** | Вычисляемое значение | Как `@Cacheable` метод — результат кэшируется, пересчитывается при изменении зависимостей |
| **Composition API** | Стиль написания Vue-компонентов через функции | Как Kotlin DSL vs Java — то же, но компактнее |
| **HMR** | Hot Module Replacement — обновление без перезагрузки | Как Spring DevTools live reload, но быстрее |
| **Tree-shaking** | Удаление неиспользуемого кода при сборке | Как ProGuard в Android — убирает «мёртвый» код |
| **Code splitting** | Разделение бандла на чанки (ленивая загрузка) | Как lazy initialization в Spring — загружается по требованию |
| **Proxy** | Перенаправление запросов dev-сервера на бэкенд | Как Nginx reverse proxy |
