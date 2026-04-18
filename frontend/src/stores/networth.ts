import { defineStore } from 'pinia'
import { ref } from 'vue'
import { networthApi } from '@/api/networth'
import type {
  AssetRequest,
  AssetResponse,
  LiabilityRequest,
  LiabilityResponse,
  NetWorthSummaryResponse,
  NetWorthSnapshotResponse,
} from '@/types/networth'

export const useNetworthStore = defineStore('networth', () => {
  const assets = ref<AssetResponse[]>([])
  const liabilities = ref<LiabilityResponse[]>([])
  const summary = ref<NetWorthSummaryResponse | null>(null)
  const history = ref<NetWorthSnapshotResponse[]>([])
  const isLoading = ref(false)

  async function loadAll(): Promise<void> {
    isLoading.value = true
    try {
      const [a, l, s, h] = await Promise.all([
        networthApi.getAssets(),
        networthApi.getLiabilities(),
        networthApi.getSummary(),
        networthApi.getHistory(),
      ])
      assets.value = a
      liabilities.value = l
      summary.value = s
      history.value = h
    } finally {
      isLoading.value = false
    }
  }

  async function createAsset(data: AssetRequest): Promise<void> {
    await networthApi.createAsset(data)
    await loadAll()
  }

  async function deleteAsset(id: number): Promise<void> {
    await networthApi.deleteAsset(id)
    await loadAll()
  }

  async function createLiability(data: LiabilityRequest): Promise<void> {
    await networthApi.createLiability(data)
    await loadAll()
  }

  async function deleteLiability(id: number): Promise<void> {
    await networthApi.deleteLiability(id)
    await loadAll()
  }

  async function createSnapshot(): Promise<void> {
    await networthApi.createSnapshot()
    await loadAll()
  }

  return {
    assets, liabilities, summary, history, isLoading,
    loadAll, createAsset, deleteAsset, createLiability, deleteLiability, createSnapshot,
  }
})
