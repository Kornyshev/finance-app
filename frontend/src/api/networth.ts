import api from '@/api/axios'
import type {
  AssetRequest,
  AssetResponse,
  LiabilityRequest,
  LiabilityResponse,
  NetWorthSummaryResponse,
  NetWorthSnapshotResponse,
} from '@/types/networth'

export const networthApi = {
  // --- Активы ---
  async getAssets(): Promise<AssetResponse[]> {
    const response = await api.get<AssetResponse[]>('/networth/assets')
    return response.data
  },

  async createAsset(data: AssetRequest): Promise<AssetResponse> {
    const response = await api.post<AssetResponse>('/networth/assets', data)
    return response.data
  },

  async updateAsset(id: number, data: AssetRequest): Promise<AssetResponse> {
    const response = await api.put<AssetResponse>(`/networth/assets/${id}`, data)
    return response.data
  },

  async deleteAsset(id: number): Promise<void> {
    await api.delete(`/networth/assets/${id}`)
  },

  // --- Обязательства ---
  async getLiabilities(): Promise<LiabilityResponse[]> {
    const response = await api.get<LiabilityResponse[]>('/networth/liabilities')
    return response.data
  },

  async createLiability(data: LiabilityRequest): Promise<LiabilityResponse> {
    const response = await api.post<LiabilityResponse>('/networth/liabilities', data)
    return response.data
  },

  async updateLiability(id: number, data: LiabilityRequest): Promise<LiabilityResponse> {
    const response = await api.put<LiabilityResponse>(`/networth/liabilities/${id}`, data)
    return response.data
  },

  async deleteLiability(id: number): Promise<void> {
    await api.delete(`/networth/liabilities/${id}`)
  },

  // --- Сводка и история ---
  async getSummary(): Promise<NetWorthSummaryResponse> {
    const response = await api.get<NetWorthSummaryResponse>('/networth/summary')
    return response.data
  },

  async createSnapshot(): Promise<NetWorthSnapshotResponse> {
    const response = await api.post<NetWorthSnapshotResponse>('/networth/snapshots')
    return response.data
  },

  async getHistory(): Promise<NetWorthSnapshotResponse[]> {
    const response = await api.get<NetWorthSnapshotResponse[]>('/networth/history')
    return response.data
  },
}
