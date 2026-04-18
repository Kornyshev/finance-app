import axios from 'axios'
import type { AxiosRequestConfig } from 'axios'

// Токен хранится в closure — недоступен из DevTools / XSS
let accessToken: string | null = null

export function getAccessToken(): string | null {
  return accessToken
}

export function setAccessToken(token: string | null): void {
  accessToken = token
}

// Основной экземпляр Axios — с interceptors для JWT
const api = axios.create({
  baseURL: '/api/v1',
  headers: { 'Content-Type': 'application/json' },
})

// --- Request interceptor: добавляет Authorization header ---
api.interceptors.request.use((config) => {
  const token = getAccessToken()
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  return config
})

// --- Response interceptor: обработка 401 + refresh queue ---
let isRefreshing = false
let failedQueue: Array<{
  resolve: (token: string) => void
  reject: (error: unknown) => void
}> = []

function processQueue(error: unknown, token: string | null): void {
  failedQueue.forEach((promise) => {
    if (token) {
      promise.resolve(token)
    } else {
      promise.reject(error)
    }
  })
  failedQueue = []
}

api.interceptors.response.use(
  (response) => response,
  async (error) => {
    const originalRequest = error.config as AxiosRequestConfig & { _retry?: boolean }

    // Если не 401 или это уже повторный запрос — пробрасываем ошибку
    if (error.response?.status !== 401 || originalRequest._retry) {
      return Promise.reject(error)
    }

    // Если refresh уже идёт — ставим запрос в очередь
    if (isRefreshing) {
      return new Promise<string>((resolve, reject) => {
        failedQueue.push({ resolve, reject })
      }).then((token) => {
        originalRequest.headers = { ...originalRequest.headers, Authorization: `Bearer ${token}` }
        return api(originalRequest)
      })
    }

    originalRequest._retry = true
    isRefreshing = true

    const refreshToken = localStorage.getItem('refreshToken')
    if (!refreshToken) {
      isRefreshing = false
      processQueue(error, null)
      // Lazy import чтобы избежать циклических зависимостей
      const { useAuthStore } = await import('@/stores/auth')
      useAuthStore().logout()
      return Promise.reject(error)
    }

    try {
      // Используем отдельный axios (без interceptors) для refresh
      const { authApi } = await import('@/api/auth')
      const response = await authApi.refresh({ refreshToken })
      const newToken = response.accessToken

      setAccessToken(newToken)
      localStorage.setItem('refreshToken', response.refreshToken)

      processQueue(null, newToken)
      originalRequest.headers = { ...originalRequest.headers, Authorization: `Bearer ${newToken}` }
      return api(originalRequest)
    } catch (refreshError) {
      processQueue(refreshError, null)
      const { useAuthStore } = await import('@/stores/auth')
      useAuthStore().logout()
      return Promise.reject(refreshError)
    } finally {
      isRefreshing = false
    }
  },
)

export default api
