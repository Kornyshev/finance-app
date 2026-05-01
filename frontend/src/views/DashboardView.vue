<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useAuthStore } from '@/stores/auth'
import { portfolioApi } from '@/api/portfolio'
import { networthApi } from '@/api/networth'
import { plannerApi } from '@/api/planner'
import type { PortfolioSummaryResponse } from '@/types/portfolio'
import type { NetWorthSummaryResponse } from '@/types/networth'
import type { PlannerParamsResponse, YearlyDataPoint } from '@/types/planner'

const authStore = useAuthStore()

const portfolioSummary = ref<PortfolioSummaryResponse | null>(null)
const networthSummary = ref<NetWorthSummaryResponse | null>(null)
const forecast = ref<YearlyDataPoint | null>(null)
const plannerParams = ref<PlannerParamsResponse | null>(null)
const isLoading = ref(true)

function fmt(n: number | null | undefined): string {
  if (n == null) return '—'
  return n.toLocaleString('ru-RU', { maximumFractionDigits: 0 })
}

// Заголовок виджета прогноза зависит от сохранённого горизонта,
// чтобы не рассинхронизироваться с реальными параметрами пользователя.
const forecastTitle = computed(() => {
  if (!plannerParams.value) return 'Прогноз'
  return `Прогноз (${plannerParams.value.horizonYears} лет)`
})

// Загружаем сохранённые параметры пользователя и считаем по ним прогноз.
// Если параметры ещё не сохранены (404) — оставляем forecast = null,
// чтобы виджет показал подсказку «настройте параметры в Планировщике».
async function loadForecast(): Promise<void> {
  try {
    const params = await plannerApi.getParams()
    plannerParams.value = params
    const projection = await plannerApi.getProjection()
    const points = projection.yearlyData
    if (points?.length) forecast.value = points[points.length - 1]
  } catch {
    plannerParams.value = null
    forecast.value = null
  }
}

onMounted(async () => {
  try {
    // Загружаем данные параллельно — если сервис недоступен или параметры
    // не сохранены, виджет покажет "нет данных" вместо ошибки
    const results = await Promise.allSettled([
      portfolioApi.getSummary(),
      networthApi.getSummary(),
      loadForecast(),
    ])
    if (results[0].status === 'fulfilled') portfolioSummary.value = results[0].value
    if (results[1].status === 'fulfilled') networthSummary.value = results[1].value
  } finally {
    isLoading.value = false
  }
})
</script>

<template>
  <div>
    <h1 class="text-2xl font-bold text-white mb-6">Dashboard</h1>
    <p class="text-slate-400 mb-6">
      Добро пожаловать, <span class="text-white font-medium">{{ authStore.displayName }}</span>!
    </p>

    <div v-if="isLoading" class="text-slate-500 text-center py-12">Загрузка...</div>

    <!-- Виджеты -->
    <div v-else class="grid grid-cols-3 gap-6 mb-8">
      <!-- Net Worth -->
      <div class="bg-dark-card rounded-xl border border-dark-border p-6">
        <p class="text-xs text-slate-500 uppercase tracking-wider mb-2">Net Worth</p>
        <p class="text-3xl font-bold" :class="networthSummary && networthSummary.netWorth >= 0 ? 'text-green-400' : 'text-red-400'">
          {{ networthSummary ? fmt(networthSummary.netWorth) + ' ₽' : '—' }}
        </p>
        <div v-if="networthSummary" class="mt-2 text-xs text-slate-500">
          Активы: {{ fmt(networthSummary.totalAssets) }} &#8381;
          &middot; Обязательства: {{ fmt(networthSummary.totalLiabilities) }} &#8381;
        </div>
      </div>

      <!-- Портфель -->
      <div class="bg-dark-card rounded-xl border border-dark-border p-6">
        <p class="text-xs text-slate-500 uppercase tracking-wider mb-2">Портфель</p>
        <p class="text-3xl font-bold text-white">
          {{ portfolioSummary?.totalValue != null ? fmt(portfolioSummary.totalValue) + ' ₽' : (portfolioSummary ? fmt(portfolioSummary.totalInvested) + ' ₽' : '—') }}
        </p>
        <div v-if="portfolioSummary" class="mt-2 text-xs">
          <span class="text-slate-500">Позиций: {{ portfolioSummary.numberOfPositions }}</span>
          <span v-if="portfolioSummary.unrealizedPnl != null" class="ml-2"
            :class="portfolioSummary.unrealizedPnl >= 0 ? 'text-green-400' : 'text-red-400'">
            {{ portfolioSummary.unrealizedPnl > 0 ? '+' : '' }}{{ fmt(portfolioSummary.unrealizedPnl) }} &#8381;
          </span>
        </div>
      </div>

      <!-- Прогноз -->
      <div class="bg-dark-card rounded-xl border border-dark-border p-6">
        <p class="text-xs text-slate-500 uppercase tracking-wider mb-2">{{ forecastTitle }}</p>
        <template v-if="forecast && plannerParams">
          <p class="text-3xl font-bold text-blue-400">
            ~{{ fmt(forecast.capitalEnd) }} &#8381;
          </p>
          <p class="mt-2 text-xs text-slate-500">
            При начальном капитале {{ fmt(plannerParams.initialCapital) }} &#8381;
            + {{ fmt(plannerParams.monthlySavings) }} &#8381;/мес,
            {{ plannerParams.expectedReturn }}% годовых
          </p>
        </template>
        <template v-else>
          <p class="text-3xl font-bold text-slate-500">&#8212;</p>
          <p class="mt-2 text-xs text-slate-500">
            <RouterLink to="/planner" class="text-blue-400 hover:underline">
              Настройте параметры в Планировщике
            </RouterLink>
          </p>
        </template>
      </div>
    </div>

    <!-- Навигационные карточки -->
    <h2 class="text-lg font-semibold text-white mb-4">Модули</h2>
    <div class="grid grid-cols-4 gap-4">
      <RouterLink to="/portfolio" class="bg-dark-card rounded-xl border border-dark-border p-5 hover:border-blue-500/50 transition-colors group">
        <p class="text-lg mb-1 group-hover:text-blue-400 transition-colors">&#128188;</p>
        <p class="text-white font-medium">Портфель</p>
        <p class="text-xs text-slate-500 mt-1">Сделки, позиции, P&amp;L</p>
      </RouterLink>
      <RouterLink to="/planner" class="bg-dark-card rounded-xl border border-dark-border p-5 hover:border-blue-500/50 transition-colors group">
        <p class="text-lg mb-1 group-hover:text-blue-400 transition-colors">&#128200;</p>
        <p class="text-white font-medium">Планировщик</p>
        <p class="text-xs text-slate-500 mt-1">Прогноз роста капитала</p>
      </RouterLink>
      <RouterLink to="/networth" class="bg-dark-card rounded-xl border border-dark-border p-5 hover:border-blue-500/50 transition-colors group">
        <p class="text-lg mb-1 group-hover:text-blue-400 transition-colors">&#127974;</p>
        <p class="text-white font-medium">Net Worth</p>
        <p class="text-xs text-slate-500 mt-1">Активы и обязательства</p>
      </RouterLink>
      <div class="bg-dark-card rounded-xl border border-dark-border p-5 opacity-50">
        <p class="text-lg mb-1">&#128202;</p>
        <p class="text-white font-medium">Рыночные данные</p>
        <p class="text-xs text-slate-500 mt-1">MOEX котировки, курсы</p>
      </div>
    </div>
  </div>
</template>
