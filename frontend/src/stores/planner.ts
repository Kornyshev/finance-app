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
  const yearlyData = ref<YearlyDataPoint[]>([])
  const isLoading = ref(false)
  const hasSavedParams = ref(false)

  async function loadParams(): Promise<void> {
    try {
      const saved = await plannerApi.getParams()
      // Если у пользователя нет сохранённых параметров (id == null),
      // бэкенд возвращает дефолтные нули. Не перезаписываем разумные
      // стартовые значения формы (1M / 50K / 10% / 10y) этими нулями —
      // иначе пользователь увидит пустой калькулятор. Просто фиксируем,
      // что параметры ещё не сохранены, и считаем прогноз по дефолтам.
      if (saved.id == null) {
        hasSavedParams.value = false
        await calculate()
        return
      }
      params.value = {
        initialCapital: saved.initialCapital,
        monthlySavings: saved.monthlySavings,
        expectedReturn: saved.expectedReturn,
        horizonYears: saved.horizonYears,
      }
      hasSavedParams.value = true
      await calculate()
    } catch {
      // Сетевая ошибка / сервис недоступен — рассчитываем по текущим дефолтам
      await calculate()
    }
  }

  async function calculate(): Promise<void> {
    isLoading.value = true
    try {
      const result = await plannerApi.calculate(params.value)
      yearlyData.value = result.yearlyData
    } finally {
      isLoading.value = false
    }
  }

  async function saveParams(): Promise<void> {
    await plannerApi.saveParams(params.value)
    hasSavedParams.value = true
  }

  return { params, yearlyData, isLoading, hasSavedParams, loadParams, calculate, saveParams }
})
