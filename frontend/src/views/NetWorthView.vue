<script setup lang="ts">
import { ref, onMounted, computed } from 'vue'
import { useNetworthStore } from '@/stores/networth'
import type { AssetRequest, AssetCategory, LiabilityRequest, LiabilityCategory } from '@/types/networth'
import { Chart as ChartJS, CategoryScale, LinearScale, PointElement, LineElement, Tooltip, Filler } from 'chart.js'
import { Line } from 'vue-chartjs'
import axios from 'axios'

ChartJS.register(CategoryScale, LinearScale, PointElement, LineElement, Tooltip, Filler)

const store = useNetworthStore()

const showAssetForm = ref(false)
const showLiabilityForm = ref(false)
const formError = ref('')

const assetForm = ref<AssetRequest>({ name: '', category: 'CASH', value: 0, currency: 'RUB' })
const liabilityForm = ref<LiabilityRequest>({ name: '', category: 'LOAN', value: 0, currency: 'RUB' })

const assetCategories: { value: AssetCategory; label: string }[] = [
  { value: 'DEPOSIT', label: 'Вклад' }, { value: 'CASH', label: 'Наличные' },
  { value: 'REAL_ESTATE', label: 'Недвижимость' }, { value: 'VEHICLE', label: 'Авто' },
  { value: 'OTHER', label: 'Другое' },
]

const liabilityCategories: { value: LiabilityCategory; label: string }[] = [
  { value: 'MORTGAGE', label: 'Ипотека' }, { value: 'LOAN', label: 'Кредит' },
  { value: 'DEBT', label: 'Долг' }, { value: 'OTHER', label: 'Другое' },
]

function fmt(n: number | null | undefined): string {
  if (n == null) return '\u2014'
  return n.toLocaleString('ru-RU', { maximumFractionDigits: 0 })
}

const totalAssets = computed(() => store.assets.reduce((s, a) => s + a.value, 0))
const totalLiabilities = computed(() => store.liabilities.reduce((s, l) => s + l.value, 0))

const historyChart = computed(() => {
  if (!store.history.length) return null
  return {
    labels: store.history.map(s => s.snapshotDate),
    datasets: [{
      label: 'Net Worth (₽)',
      data: store.history.map(s => s.netWorth),
      borderColor: '#10b981',
      backgroundColor: 'rgba(16, 185, 129, 0.1)',
      fill: true, tension: 0.3, pointRadius: 4, pointBackgroundColor: '#10b981',
    }],
  }
})

const chartOptions = {
  responsive: true, maintainAspectRatio: false,
  plugins: { legend: { display: false } },
  scales: {
    x: { ticks: { color: '#94a3b8' }, grid: { color: '#1e293b' } },
    y: { ticks: { color: '#94a3b8' }, grid: { color: '#1e293b' } },
  },
}

async function submitAsset(): Promise<void> {
  formError.value = ''
  try {
    await store.createAsset(assetForm.value)
    showAssetForm.value = false
    assetForm.value = { name: '', category: 'CASH', value: 0, currency: 'RUB' }
  } catch (err) {
    if (axios.isAxiosError(err)) formError.value = err.response?.data?.message ?? 'Ошибка'
    else formError.value = 'Ошибка'
  }
}

async function submitLiability(): Promise<void> {
  formError.value = ''
  try {
    await store.createLiability(liabilityForm.value)
    showLiabilityForm.value = false
    liabilityForm.value = { name: '', category: 'LOAN', value: 0, currency: 'RUB' }
  } catch (err) {
    if (axios.isAxiosError(err)) formError.value = err.response?.data?.message ?? 'Ошибка'
    else formError.value = 'Ошибка'
  }
}

onMounted(() => { store.loadAll() })
</script>

<template>
  <div>
    <div class="flex items-center justify-between mb-6">
      <h1 class="text-2xl font-bold text-white">Net Worth</h1>
      <button @click="store.createSnapshot()" class="px-4 py-2 bg-slate-700 hover:bg-slate-600 text-white rounded-lg text-sm transition-colors">
        Сохранить снэпшот
      </button>
    </div>

    <!-- Главное число -->
    <div v-if="store.summary" class="bg-dark-card rounded-xl border border-dark-border p-6 mb-6 text-center">
      <p class="text-sm text-slate-400 mb-1">Чистая стоимость</p>
      <p class="text-4xl font-bold" :class="store.summary.netWorth >= 0 ? 'text-green-400' : 'text-red-400'">
        {{ fmt(store.summary.netWorth) }} &#8381;
      </p>
      <div class="flex justify-center gap-8 mt-3 text-sm">
        <span class="text-slate-400">Активы: <span class="text-white">{{ fmt(store.summary.totalAssets) }} &#8381;</span></span>
        <span class="text-slate-400">Обязательства: <span class="text-white">{{ fmt(store.summary.totalLiabilities) }} &#8381;</span></span>
        <span class="text-slate-400">Портфель: <span class="text-white">{{ fmt(store.summary.portfolioValue) }} &#8381;</span></span>
      </div>
    </div>

    <div class="grid grid-cols-2 gap-6 mb-6">
      <!-- Активы -->
      <div class="bg-dark-card rounded-xl border border-dark-border p-4">
        <div class="flex items-center justify-between mb-3">
          <h3 class="text-sm font-medium text-slate-400">Активы</h3>
          <button @click="showAssetForm = !showAssetForm" class="text-blue-400 hover:text-blue-300 text-sm">+ Добавить</button>
        </div>
        <!-- Форма добавления -->
        <form v-if="showAssetForm" @submit.prevent="submitAsset" class="mb-3 p-3 bg-dark-bg rounded-lg space-y-2">
          <input v-model="assetForm.name" required placeholder="Название" class="w-full px-3 py-1.5 bg-dark-card border border-dark-border rounded text-white text-sm focus:border-blue-500 focus:outline-none" />
          <div class="grid grid-cols-2 gap-2">
            <select v-model="assetForm.category" class="px-2 py-1.5 bg-dark-card border border-dark-border rounded text-white text-sm focus:outline-none">
              <option v-for="c in assetCategories" :key="c.value" :value="c.value">{{ c.label }}</option>
            </select>
            <input v-model.number="assetForm.value" type="number" min="0" step="1000" required placeholder="Сумма" class="px-3 py-1.5 bg-dark-card border border-dark-border rounded text-white text-sm focus:outline-none" />
          </div>
          <button type="submit" class="w-full py-1.5 bg-blue-600 hover:bg-blue-700 text-white text-sm rounded">Добавить</button>
        </form>
        <!-- Список -->
        <div v-for="a in store.assets" :key="a.id" class="flex items-center justify-between py-2 border-b border-dark-border/50">
          <div>
            <p class="text-white text-sm">{{ a.name }}</p>
            <p class="text-xs text-slate-500">{{ assetCategories.find(c => c.value === a.category)?.label }}</p>
          </div>
          <div class="flex items-center gap-3">
            <span class="text-white text-sm">{{ fmt(a.value) }} &#8381;</span>
            <button @click="store.deleteAsset(a.id)" class="text-red-400 hover:text-red-300 text-xs">&#10005;</button>
          </div>
        </div>
        <p v-if="!store.assets.length" class="text-slate-500 text-sm py-3 text-center">Нет активов</p>
        <p class="text-right text-sm text-slate-400 mt-2 pt-2 border-t border-dark-border">Итого: <span class="text-white font-medium">{{ fmt(totalAssets) }} &#8381;</span></p>
      </div>

      <!-- Обязательства -->
      <div class="bg-dark-card rounded-xl border border-dark-border p-4">
        <div class="flex items-center justify-between mb-3">
          <h3 class="text-sm font-medium text-slate-400">Обязательства</h3>
          <button @click="showLiabilityForm = !showLiabilityForm" class="text-blue-400 hover:text-blue-300 text-sm">+ Добавить</button>
        </div>
        <form v-if="showLiabilityForm" @submit.prevent="submitLiability" class="mb-3 p-3 bg-dark-bg rounded-lg space-y-2">
          <input v-model="liabilityForm.name" required placeholder="Название" class="w-full px-3 py-1.5 bg-dark-card border border-dark-border rounded text-white text-sm focus:border-blue-500 focus:outline-none" />
          <div class="grid grid-cols-2 gap-2">
            <select v-model="liabilityForm.category" class="px-2 py-1.5 bg-dark-card border border-dark-border rounded text-white text-sm focus:outline-none">
              <option v-for="c in liabilityCategories" :key="c.value" :value="c.value">{{ c.label }}</option>
            </select>
            <input v-model.number="liabilityForm.value" type="number" min="0" step="1000" required placeholder="Сумма" class="px-3 py-1.5 bg-dark-card border border-dark-border rounded text-white text-sm focus:outline-none" />
          </div>
          <button type="submit" class="w-full py-1.5 bg-blue-600 hover:bg-blue-700 text-white text-sm rounded">Добавить</button>
        </form>
        <div v-for="l in store.liabilities" :key="l.id" class="flex items-center justify-between py-2 border-b border-dark-border/50">
          <div>
            <p class="text-white text-sm">{{ l.name }}</p>
            <p class="text-xs text-slate-500">{{ liabilityCategories.find(c => c.value === l.category)?.label }}</p>
          </div>
          <div class="flex items-center gap-3">
            <span class="text-red-400 text-sm">{{ fmt(l.value) }} &#8381;</span>
            <button @click="store.deleteLiability(l.id)" class="text-red-400 hover:text-red-300 text-xs">&#10005;</button>
          </div>
        </div>
        <p v-if="!store.liabilities.length" class="text-slate-500 text-sm py-3 text-center">Нет обязательств</p>
        <p class="text-right text-sm text-slate-400 mt-2 pt-2 border-t border-dark-border">Итого: <span class="text-red-400 font-medium">{{ fmt(totalLiabilities) }} &#8381;</span></p>
      </div>
    </div>

    <!-- График динамики -->
    <div class="bg-dark-card rounded-xl border border-dark-border p-4">
      <h3 class="text-sm font-medium text-slate-400 mb-3">Динамика Net Worth</h3>
      <div class="h-64" v-if="historyChart"><Line :data="historyChart" :options="chartOptions" /></div>
      <p v-else class="text-slate-500 text-sm text-center py-12">Нет истории. Сохраните снэпшот для начала отслеживания.</p>
    </div>
  </div>
</template>
