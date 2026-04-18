import axios from 'axios'
import type { AuthResponse, LoginRequest, RegisterRequest, UserResponse } from '@/types/auth'
import { getAccessToken } from '@/api/axios'

// Отдельный экземпляр Axios БЕЗ interceptors —
// чтобы refresh-запрос не попал в цикл 401 → refresh → 401
const plainAxios = axios.create({
  baseURL: '/api/v1',
  headers: { 'Content-Type': 'application/json' },
})

export const authApi = {
  async register(data: RegisterRequest): Promise<AuthResponse> {
    const response = await plainAxios.post<AuthResponse>('/auth/register', data)
    return response.data
  },

  async login(data: LoginRequest): Promise<AuthResponse> {
    const response = await plainAxios.post<AuthResponse>('/auth/login', data)
    return response.data
  },

  async refresh(data: { refreshToken: string }): Promise<AuthResponse> {
    const response = await plainAxios.post<AuthResponse>('/auth/refresh', data)
    return response.data
  },

  async getMe(): Promise<UserResponse> {
    const response = await plainAxios.get<UserResponse>('/auth/me', {
      headers: { Authorization: `Bearer ${getAccessToken()}` },
    })
    return response.data
  },
}
