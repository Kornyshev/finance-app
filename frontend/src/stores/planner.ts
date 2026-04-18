import { defineStore } from 'pinia'
import { ref } from 'vue'
import { plannerApi } from '@/api/planner'
import type { PlannerParamsRequest, YearlyDataPoint } from '@/types/planner'

export const usePlannerStore = defineStore('planner', () => {
  const params = ref<PlannerParamsRequest>({
    initialCapital: 1000000,
    monthlySavings: 50000,
    expectedReturn: 10,
    horizonYears: 10,
  })
  const dataPoints = ref<YearlyDataPoint[]>([])
  const isLoading = ref(false)
  const hasSavedParams = ref(false)

  async function loadParams(): Promise<void> {
    try {
      const saved = await plannerApi.getParams()
      params.value = {
        initialCapital: saved.initialCapital,
        monthlySavings: saved.monthlySavings,
        expectedReturn: saved.expectedReturn,
        horizonYears: saved.horizonYears,
      }
      hasSavedParams.value = true
      await calculate()
    } catch {
      // Параметры ещё не сохранены — используем значения по умолчанию
      await calculate()
    }
  }

  async function calculate(): Promise<void> {
    isLoading.value = true
    try {
      const result = await plannerApi.calculate(params.value)
      dataPoints.value = result.dataPoints
    } finally {
      isLoading.value = false
    }
  }

  async function saveParams(): Promise<void> {
    await plannerApi.saveParams(params.value)
    hasSavedParams.value = true
  }

  return { params, dataPoints, isLoading, hasSavedParams, loadParams, calculate, saveParams }
})
