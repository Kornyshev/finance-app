<script setup lang="ts">
import { onMounted, watch } from 'vue'
import { usePlannerStore } from '@/stores/planner'
import { Chart as ChartJS, CategoryScale, LinearScale, PointElement, LineElement, Tooltip, Filler } from 'chart.js'
import { Line } from 'vue-chartjs'

ChartJS.register(CategoryScale, LinearScale, PointElement, LineElement, Tooltip, Filler)

const store = usePlannerStore()

let debounceTimer: ReturnType<typeof setTimeout> | null = null

// Пересчитываем при изменении любого параметра (с debounce 300ms)
watch(() => [store.params.initialCapital, store.params.monthlySavings, store.params.expectedReturn, store.params.horizonYears], () => {
  if (debounceTimer) clearTimeout(debounceTimer)
  debounceTimer = setTimeout(() => { store.calculate() }, 300)
}, { deep: true })

function fmt(n: number): string {
  return n.toLocaleString('ru-RU', { maximumFractionDigits: 0 })
}

function chartData() {
  if (!store.yearlyData?.length) return null
  return {
    labels: store.yearlyData.map(d => `${d.year} год`),
    datasets: [{
      label: 'Капитал (₽)',
      data: store.yearlyData.map(d => d.capitalEnd),
      borderColor: '#3b82f6',
      backgroundColor: 'rgba(59, 130, 246, 0.1)',
      fill: true,
      tension: 0.3,
      pointRadius: 4,
      pointBackgroundColor: '#3b82f6',
    }],
  }
}

const chartOptions = {
  responsive: true,
  maintainAspectRatio: false,
  plugins: { legend: { display: false } },
  scales: {
    x: { ticks: { color: '#94a3b8' }, grid: { color: '#1e293b' } },
    y: {
      ticks: {
        color: '#94a3b8',
        callback: (v: unknown) => typeof v === 'number' ? (v / 1000000).toFixed(1) + ' млн' : v,
      },
      grid: { color: '#1e293b' },
    },
  },
}

onMounted(() => { store.loadParams() })
</script>

<template>
  <div>
    <div class="flex items-center justify-between mb-6">
      <h1 class="text-2xl font-bold text-white">Planner</h1>
      <button @click="store.saveParams()" class="px-4 py-2 bg-blue-600 hover:bg-blue-700 text-white rounded-lg text-sm transition-colors">
        {{ store.hasSavedParams ? 'Обновить параметры' : 'Сохранить параметры' }}
      </button>
    </div>

    <!-- Параметры -->
    <div class="bg-dark-card rounded-xl border border-dark-border p-6 mb-6">
      <div class="grid grid-cols-2 gap-6">
        <div>
          <label class="block text-sm text-slate-400 mb-2">Начальный капитал: <span class="text-white font-medium">{{ fmt(store.params.initialCapital) }} &#8381;</span></label>
          <input v-model.number="store.params.initialCapital" type="range" min="0" max="10000000" step="100000"
            class="w-full h-2 bg-slate-700 rounded-lg appearance-none cursor-pointer accent-blue-500" />
          <div class="flex justify-between text-xs text-slate-500 mt-1"><span>0</span><span>10 млн</span></div>
        </div>
        <div>
          <label class="block text-sm text-slate-400 mb-2">Ежемесячные сбережения: <span class="text-white font-medium">{{ fmt(store.params.monthlySavings) }} &#8381;</span></label>
          <input v-model.number="store.params.monthlySavings" type="range" min="0" max="500000" step="5000"
            class="w-full h-2 bg-slate-700 rounded-lg appearance-none cursor-pointer accent-blue-500" />
          <div class="flex justify-between text-xs text-slate-500 mt-1"><span>0</span><span>500 тыс.</span></div>
        </div>
        <div>
          <label class="block text-sm text-slate-400 mb-2">Ожидаемая доходность: <span class="text-white font-medium">{{ store.params.expectedReturn }}%</span></label>
          <input v-model.number="store.params.expectedReturn" type="range" min="1" max="30" step="0.5"
            class="w-full h-2 bg-slate-700 rounded-lg appearance-none cursor-pointer accent-blue-500" />
          <div class="flex justify-between text-xs text-slate-500 mt-1"><span>1%</span><span>30%</span></div>
        </div>
        <div>
          <label class="block text-sm text-slate-400 mb-2">Горизонт: <span class="text-white font-medium">{{ store.params.horizonYears }} лет</span></label>
          <input v-model.number="store.params.horizonYears" type="range" min="1" max="30" step="1"
            class="w-full h-2 bg-slate-700 rounded-lg appearance-none cursor-pointer accent-blue-500" />
          <div class="flex justify-between text-xs text-slate-500 mt-1"><span>1</span><span>30</span></div>
        </div>
      </div>
    </div>

    <!-- Итоговый капитал -->
    <div v-if="store.yearlyData.length" class="bg-dark-card rounded-xl border border-dark-border p-4 mb-6 text-center">
      <p class="text-sm text-slate-400">Через {{ store.params.horizonYears }} лет</p>
      <p class="text-3xl font-bold text-blue-400 mt-1">{{ fmt(store.yearlyData[store.yearlyData.length - 1].capitalEnd) }} &#8381;</p>
    </div>

    <!-- График -->
    <div class="bg-dark-card rounded-xl border border-dark-border p-4 mb-6">
      <h3 class="text-sm font-medium text-slate-400 mb-3">Прогноз роста капитала</h3>
      <div class="h-72" v-if="chartData()">
        <Line :data="chartData()!" :options="chartOptions" />
      </div>
      <p v-else class="text-slate-500 text-sm text-center py-12">Нет данных</p>
    </div>

    <!-- Таблица по годам -->
    <div class="bg-dark-card rounded-xl border border-dark-border overflow-hidden">
      <table class="w-full text-sm">
        <thead>
          <tr class="border-b border-dark-border text-slate-400 text-left">
            <th class="px-4 py-3">Год</th>
            <th class="px-4 py-3 text-right">Капитал (начало)</th>
            <th class="px-4 py-3 text-right">Взносы</th>
            <th class="px-4 py-3 text-right">Доход от инвестиций</th>
            <th class="px-4 py-3 text-right">Капитал (конец)</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="dp in store.yearlyData" :key="dp.year" class="border-b border-dark-border/50 hover:bg-slate-800/30">
            <td class="px-4 py-2 text-white">{{ dp.year }}</td>
            <td class="px-4 py-2 text-right text-slate-300">{{ fmt(dp.capitalStart) }} &#8381;</td>
            <td class="px-4 py-2 text-right text-slate-300">{{ fmt(dp.contributions) }} &#8381;</td>
            <td class="px-4 py-2 text-right text-green-400">+{{ fmt(dp.investmentReturn) }} &#8381;</td>
            <td class="px-4 py-2 text-right text-white font-medium">{{ fmt(dp.capitalEnd) }} &#8381;</td>
          </tr>
        </tbody>
      </table>
    </div>
  </div>
</template>
