import api from '@/api/axios'
import type {
  TradeRequest,
  TradeResponse,
  PortfolioPositionResponse,
  PortfolioSummaryResponse,
  AllocationResponse,
  PnlResponse,
  ImportResultResponse,
  PageResponse,
} from '@/types/portfolio'

export const portfolioApi = {
  // --- Сделки ---
  async createTrade(data: TradeRequest): Promise<TradeResponse> {
    const response = await api.post<TradeResponse>('/portfolio/trades', data)
    return response.data
  },

  async getTrades(page = 0, size = 20): Promise<PageResponse<TradeResponse>> {
    const response = await api.get<PageResponse<TradeResponse>>('/portfolio/trades', {
      params: { page, size },
    })
    return response.data
  },

  async deleteTrade(tradeId: number): Promise<void> {
    await api.delete(`/portfolio/trades/${tradeId}`)
  },

  async importCsv(file: File): Promise<ImportResultResponse> {
    const formData = new FormData()
    formData.append('file', file)
    const response = await api.post<ImportResultResponse>('/portfolio/trades/import', formData, {
      headers: { 'Content-Type': 'multipart/form-data' },
    })
    return response.data
  },

  // --- Позиции и аналитика ---
  async getPositions(): Promise<PortfolioPositionResponse[]> {
    const response = await api.get<PortfolioPositionResponse[]>('/portfolio/positions')
    return response.data
  },

  async getSummary(): Promise<PortfolioSummaryResponse> {
    const response = await api.get<PortfolioSummaryResponse>('/portfolio/summary')
    return response.data
  },

  async getAllocation(): Promise<AllocationResponse> {
    const response = await api.get<AllocationResponse>('/portfolio/allocation')
    return response.data
  },

  async getPnl(): Promise<PnlResponse> {
    const response = await api.get<PnlResponse>('/portfolio/pnl')
    return response.data
  },
}
