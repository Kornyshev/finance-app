import { defineStore } from 'pinia'
import { ref } from 'vue'
import { portfolioApi } from '@/api/portfolio'
import type {
  TradeRequest,
  PortfolioPositionResponse,
  PortfolioSummaryResponse,
  AllocationResponse,
  PnlResponse,
  ImportResultResponse,
} from '@/types/portfolio'

export const usePortfolioStore = defineStore('portfolio', () => {
  const positions = ref<PortfolioPositionResponse[]>([])
  const summary = ref<PortfolioSummaryResponse | null>(null)
  const allocation = ref<AllocationResponse | null>(null)
  const pnl = ref<PnlResponse | null>(null)
  const isLoading = ref(false)

  async function loadAll(): Promise<void> {
    isLoading.value = true
    try {
      const [pos, sum, alloc, pnlData] = await Promise.all([
        portfolioApi.getPositions(),
        portfolioApi.getSummary(),
        portfolioApi.getAllocation(),
        portfolioApi.getPnl(),
      ])
      positions.value = pos
      summary.value = sum
      allocation.value = alloc
      pnl.value = pnlData
    } finally {
      isLoading.value = false
    }
  }

  async function createTrade(data: TradeRequest): Promise<void> {
    await portfolioApi.createTrade(data)
    await loadAll()
  }

  async function deleteTrade(tradeId: number): Promise<void> {
    await portfolioApi.deleteTrade(tradeId)
    await loadAll()
  }

  async function importCsv(file: File): Promise<ImportResultResponse> {
    const result = await portfolioApi.importCsv(file)
    await loadAll()
    return result
  }

  return { positions, summary, allocation, pnl, isLoading, loadAll, createTrade, deleteTrade, importCsv }
})
