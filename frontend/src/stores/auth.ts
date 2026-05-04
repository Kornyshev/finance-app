import { defineStore } from 'pinia'
import { ref, computed } from 'vue'
import { authApi } from '@/api/auth'
import { setAccessToken } from '@/api/axios'
import type { LoginRequest, RegisterRequest, UserResponse } from '@/types/auth'
import router from '@/router'

export const useAuthStore = defineStore('auth', () => {
  // Состояние
  const user = ref<UserResponse | null>(null)
  const isLoading = ref(false)

  // Промис первичной инициализации мемоизируется: все, кто вызовет
  // initialize() параллельно (например, router guard и main.ts),
  // будут ждать одну и ту же in-flight операцию вместо дубликата
  // /refresh + /me. После завершения промис остаётся резолвнутым,
  // и повторные вызовы превращаются в no-op.
  let initializePromise: Promise<void> | null = null

  // Геттеры
  const isAuthenticated = computed(() => user.value !== null)
  const displayName = computed(() => {
    if (!user.value) return ''
    if (user.value.firstName) {
      return user.value.lastName
        ? `${user.value.firstName} ${user.value.lastName}`
        : user.value.firstName
    }
    return user.value.email
  })

  async function initialize(): Promise<void> {
    if (initializePromise) return initializePromise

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
        // Refresh token невалиден — очищаем
        localStorage.removeItem('refreshToken')
        setAccessToken(null)
      } finally {
        isLoading.value = false
      }
    })()

    return initializePromise
  }

  async function login(data: LoginRequest): Promise<void> {
    const response = await authApi.login(data)
    setAccessToken(response.accessToken)
    localStorage.setItem('refreshToken', response.refreshToken)
    user.value = await authApi.getMe()
  }

  async function register(data: RegisterRequest): Promise<void> {
    const response = await authApi.register(data)
    setAccessToken(response.accessToken)
    localStorage.setItem('refreshToken', response.refreshToken)
    user.value = await authApi.getMe()
  }

  function logout(): void {
    user.value = null
    setAccessToken(null)
    localStorage.removeItem('refreshToken')
    router.push('/login')
  }

  return {
    user,
    isLoading,
    isAuthenticated,
    displayName,
    initialize,
    login,
    register,
    logout,
  }
})
