import { createRouter, createWebHistory } from 'vue-router'
import { useAuthStore } from '@/stores/auth'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    {
      path: '/login',
      name: 'login',
      component: () => import('@/views/LoginView.vue'),
      meta: { requiresAuth: false },
    },
    {
      path: '/register',
      name: 'register',
      component: () => import('@/views/RegisterView.vue'),
      meta: { requiresAuth: false },
    },
    {
      path: '/',
      component: () => import('@/components/layout/AppLayout.vue'),
      children: [
        {
          path: '',
          name: 'dashboard',
          component: () => import('@/views/DashboardView.vue'),
        },
        {
          path: 'portfolio',
          name: 'portfolio',
          component: () => import('@/views/PortfolioView.vue'),
        },
        {
          path: 'planner',
          name: 'planner',
          component: () => import('@/views/PlannerView.vue'),
        },
        {
          path: 'networth',
          name: 'networth',
          component: () => import('@/views/NetWorthView.vue'),
        },
      ],
    },
  ],
})

router.beforeEach(async (to) => {
  const authStore = useAuthStore()

  // Дожидаемся завершения первичной инициализации auth-state.
  // Если initialize() ещё в полёте (типичный случай при reload
  // страницы с валидным refresh-токеном) — гард честно ждёт.
  // Если initialize() уже завершён — await сразу резолвится.
  await authStore.initialize()

  // Публичные маршруты — пускаем всех
  if (to.meta.requiresAuth === false) {
    // Если уже авторизован — редиректим на главную
    if (authStore.isAuthenticated) {
      return { name: 'dashboard' }
    }
    return true
  }

  // Защищённые маршруты — проверяем авторизацию
  if (!authStore.isAuthenticated) {
    return { name: 'login' }
  }

  return true
})

export default router
