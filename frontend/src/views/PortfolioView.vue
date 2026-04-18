<script setup lang="ts">
import { ref, onMounted, computed } from 'vue'
import { usePortfolioStore } from '@/stores/portfolio'
import type { TradeRequest, PortfolioPositionResponse } from '@/types/portfolio'
import { Chart as ChartJS, ArcElement, Tooltip, Legend, CategoryScale, LinearScale, BarElement } from 'chart.js'
import { Pie, Bar } from 'vue-chartjs'
import axios from 'axios'

ChartJS.register(ArcElement, Tooltip, Legend, CategoryScale, LinearScale, BarElement)

const store = usePortfolioStore()

// --- Состояние ---
const showTradeModal = ref(false)
const showImportModal = ref(false)
const importFile = ref<File | null>(null)
const importResult = ref<{ imported: number; skipped: number; errors: string[] | null } | null>(null)
const importError = ref('')
const tradeError = ref('')
const sortField = ref<keyof PortfolioPositionResponse>('ticker')
const sortAsc = ref(true)

const tradeForm = ref<TradeRequest>({
  ticker: '',
  instrumentType: 'STOCK',
  tradeType: 'BUY',
  quantity: 0,
  price: 0,
  commission: 0,
  currency: 'RUB',
  tradeDate: new Date().toISOString().slice(0, 10),
  notes: '',
})

// --- Сортировка ---
const sortedPositions = computed(() => {
  const list = [...store.positions]
  list.sort((a, b) => {
    const aVal = a[sortField.value]
    const bVal = b[sortField.value]
    if (aVal == null && bVal == null) return 0
    if (aVal == null) return 1
    if (bVal == null) return -1
    if (typeof aVal === 'string') return sortAsc.value ? aVal.localeCompare(bVal as string) : (bVal as string).localeCompare(aVal)
    return sortAsc.value ? Number(aVal) - Number(bVal) : Number(bVal) - Number(aVal)
  })
  return list
})

function toggleSort(field: keyof PortfolioPositionResponse) {
  if (sortField.value === field) {
    sortAsc.value = !sortAsc.value
  } else {
    sortField.value = field
    sortAsc.value = true
  }
}

function sortIcon(field: string): string {
  if (sortField.value !== field) return ''
  return sortAsc.value ? ' \u2191' : ' \u2193'
}

// --- Форматирование ---
function fmt(n: number | null | undefined, decimals = 2): string {
  if (n == null) return '\u2014'
  return n.toLocaleString('ru-RU', { minimumFractionDigits: decimals, maximumFractionDigits: decimals })
}

function pnlClass(n: number | null | undefined): string {
  if (n == null) return 'text-slate-400'
  if (n > 0) return 'text-green-400'
  if (n < 0) return 'text-red-400'
  return 'text-slate-400'
}

// --- Итоги ---
const totalInvested = computed(() =>
  store.positions.reduce((s, p) => s + p.totalInvested, 0))
const totalPnl = computed(() => store.summary?.unrealizedPnl ?? null)
const totalPnlPercent = computed(() => store.summary?.unrealizedPnlPercent ?? null)

// --- Диаграммы ---
const pieColors = ['#3b82f6', '#f59e0b', '#10b981', '#ef4444', '#8b5cf6', '#ec4899']

const pieData = computed(() => {
  if (!store.allocation?.items?.length) return null
  return {
    labels: store.allocation.items.map(i => i.instrumentType),
    datasets: [{
      data: store.allocation.items.map(i => i.value),
      backgroundColor: pieColors.slice(0, store.allocation.items.length),
    }],
  }
})

const barData = computed(() => {
  if (!store.pnl?.items?.length) return null
  const items = store.pnl.items.filter(i => i.unrealizedPnl != null)
  if (!items.length) return null
  return {
    labels: items.map(i => i.ticker),
    datasets: [{
      label: 'P&L (\u20bd)',
      data: items.map(i => i.unrealizedPnl!),
      backgroundColor: items.map(i => (i.unrealizedPnl ?? 0) >= 0 ? '#10b981' : '#ef4444'),
    }],
  }
})

const chartOptions = { responsive: true, maintainAspectRatio: false, plugins: { legend: { labels: { color: '#94a3b8' } } } }
const barOptions = { responsive: true, maintainAspectRatio: false, plugins: { legend: { display: false } }, scales: { x: { ticks: { color: '#94a3b8' } }, y: { ticks: { color: '#94a3b8' } } } }

// --- Действия ---
async function submitTrade(): Promise<void> {
  tradeError.value = ''
  try {
    await store.createTrade(tradeForm.value)
    showTradeModal.value = false
    resetTradeForm()
  } catch (err) {
    if (axios.isAxiosError(err)) tradeError.value = err.response?.data?.message ?? 'Ошибка при создании сделки'
    else tradeError.value = 'Ошибка при создании сделки'
  }
}

async function submitImport(): Promise<void> {
  importError.value = ''
  importResult.value = null
  if (!importFile.value) return
  try {
    importResult.value = await store.importCsv(importFile.value)
  } catch (err) {
    if (axios.isAxiosError(err)) importError.value = err.response?.data?.message ?? 'Ошибка импорта'
    else importError.value = 'Ошибка импорта'
  }
}

function resetTradeForm() {
  tradeForm.value = {
    ticker: '', instrumentType: 'STOCK', tradeType: 'BUY',
    quantity: 0, price: 0, commission: 0, currency: 'RUB',
    tradeDate: new Date().toISOString().slice(0, 10), notes: '',
  }
}

function handleFileChange(e: Event) {
  const target = e.target as HTMLInputElement
  importFile.value = target.files?.[0] ?? null
}

onMounted(() => { store.loadAll() })
</script>

<template>
  <div>
    <div class="flex items-center justify-between mb-6">
      <h1 class="text-2xl font-bold text-white">Portfolio</h1>
      <div class="flex gap-3">
        <button @click="showImportModal = true" class="px-4 py-2 bg-slate-700 hover:bg-slate-600 text-white rounded-lg text-sm transition-colors">
          Импорт CSV
        </button>
        <button @click="showTradeModal = true" class="px-4 py-2 bg-blue-600 hover:bg-blue-700 text-white rounded-lg text-sm transition-colors">
          + Сделка
        </button>
      </div>
    </div>

    <!-- Сводка -->
    <div v-if="store.summary" class="grid grid-cols-4 gap-4 mb-6">
      <div class="bg-dark-card rounded-xl border border-dark-border p-4">
        <p class="text-xs text-slate-500 mb-1">Позиций</p>
        <p class="text-xl font-bold text-white">{{ store.summary.numberOfPositions }}</p>
      </div>
      <div class="bg-dark-card rounded-xl border border-dark-border p-4">
        <p class="text-xs text-slate-500 mb-1">Вложено</p>
        <p class="text-xl font-bold text-white">{{ fmt(totalInvested) }} &#8381;</p>
      </div>
      <div class="bg-dark-card rounded-xl border border-dark-border p-4">
        <p class="text-xs text-slate-500 mb-1">Стоимость</p>
        <p class="text-xl font-bold text-white">{{ fmt(store.summary.totalValue) }} &#8381;</p>
      </div>
      <div class="bg-dark-card rounded-xl border border-dark-border p-4">
        <p class="text-xs text-slate-500 mb-1">P&amp;L</p>
        <p class="text-xl font-bold" :class="pnlClass(totalPnl)">
          {{ totalPnl != null ? (totalPnl > 0 ? '+' : '') + fmt(totalPnl) : '\u2014' }} &#8381;
          <span v-if="totalPnlPercent != null" class="text-sm">({{ totalPnlPercent > 0 ? '+' : '' }}{{ fmt(totalPnlPercent) }}%)</span>
        </p>
      </div>
    </div>

    <!-- Таблица позиций -->
    <div class="bg-dark-card rounded-xl border border-dark-border overflow-hidden mb-6">
      <div v-if="store.isLoading" class="p-8 text-center text-slate-500">Загрузка...</div>
      <table v-else class="w-full text-sm">
        <thead>
          <tr class="border-b border-dark-border text-slate-400 text-left">
            <th class="px-4 py-3 cursor-pointer hover:text-white" @click="toggleSort('ticker')">Тикер{{ sortIcon('ticker') }}</th>
            <th class="px-4 py-3">Название</th>
            <th class="px-4 py-3 cursor-pointer hover:text-white" @click="toggleSort('instrumentType')">Тип{{ sortIcon('instrumentType') }}</th>
            <th class="px-4 py-3 text-right cursor-pointer hover:text-white" @click="toggleSort('totalQuantity')">Кол-во{{ sortIcon('totalQuantity') }}</th>
            <th class="px-4 py-3 text-right cursor-pointer hover:text-white" @click="toggleSort('averagePrice')">Ср. цена{{ sortIcon('averagePrice') }}</th>
            <th class="px-4 py-3 text-right cursor-pointer hover:text-white" @click="toggleSort('currentPrice')">Текущая{{ sortIcon('currentPrice') }}</th>
            <th class="px-4 py-3 text-right cursor-pointer hover:text-white" @click="toggleSort('currentValue')">Стоимость{{ sortIcon('currentValue') }}</th>
            <th class="px-4 py-3 text-right cursor-pointer hover:text-white" @click="toggleSort('unrealizedPnl')">P&amp;L &#8381;{{ sortIcon('unrealizedPnl') }}</th>
            <th class="px-4 py-3 text-right cursor-pointer hover:text-white" @click="toggleSort('unrealizedPnlPercent')">P&amp;L %{{ sortIcon('unrealizedPnlPercent') }}</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="pos in sortedPositions" :key="pos.ticker" class="border-b border-dark-border/50 hover:bg-slate-800/30">
            <td class="px-4 py-3 font-medium text-white">{{ pos.ticker }}</td>
            <td class="px-4 py-3 text-slate-400">{{ pos.instrumentName ?? '\u2014' }}</td>
            <td class="px-4 py-3 text-slate-400">{{ pos.instrumentType }}</td>
            <td class="px-4 py-3 text-right text-white">{{ pos.totalQuantity }}</td>
            <td class="px-4 py-3 text-right text-white">{{ fmt(pos.averagePrice) }}</td>
            <td class="px-4 py-3 text-right text-white">{{ fmt(pos.currentPrice) }}</td>
            <td class="px-4 py-3 text-right text-white">{{ fmt(pos.currentValue ?? pos.totalInvested) }}</td>
            <td class="px-4 py-3 text-right" :class="pnlClass(pos.unrealizedPnl)">
              {{ pos.unrealizedPnl != null ? (pos.unrealizedPnl > 0 ? '+' : '') + fmt(pos.unrealizedPnl) : '\u2014' }}
            </td>
            <td class="px-4 py-3 text-right" :class="pnlClass(pos.unrealizedPnlPercent)">
              {{ pos.unrealizedPnlPercent != null ? (pos.unrealizedPnlPercent > 0 ? '+' : '') + fmt(pos.unrealizedPnlPercent) + '%' : '\u2014' }}
            </td>
          </tr>
          <tr v-if="!sortedPositions.length">
            <td colspan="9" class="px-4 py-8 text-center text-slate-500">Нет позиций. Добавьте сделку или импортируйте CSV.</td>
          </tr>
        </tbody>
      </table>
    </div>

    <!-- Диаграммы -->
    <div class="grid grid-cols-2 gap-6 mb-6">
      <div class="bg-dark-card rounded-xl border border-dark-border p-4">
        <h3 class="text-sm font-medium text-slate-400 mb-3">Распределение по типу</h3>
        <div class="h-64" v-if="pieData"><Pie :data="pieData" :options="chartOptions" /></div>
        <p v-else class="text-slate-500 text-sm text-center py-12">Нет данных</p>
      </div>
      <div class="bg-dark-card rounded-xl border border-dark-border p-4">
        <h3 class="text-sm font-medium text-slate-400 mb-3">P&amp;L по позициям</h3>
        <div class="h-64" v-if="barData"><Bar :data="barData" :options="barOptions" /></div>
        <p v-else class="text-slate-500 text-sm text-center py-12">Нет данных о ценах</p>
      </div>
    </div>

    <!-- Модалка — добавить сделку -->
    <div v-if="showTradeModal" class="fixed inset-0 bg-black/60 flex items-center justify-center z-50" @click.self="showTradeModal = false">
      <div class="bg-dark-card rounded-xl border border-dark-border p-6 w-full max-w-md">
        <h2 class="text-lg font-semibold text-white mb-4">Новая сделка</h2>
        <div v-if="tradeError" class="mb-3 p-2 bg-red-500/10 border border-red-500/30 rounded text-red-400 text-sm">{{ tradeError }}</div>
        <form @submit.prevent="submitTrade" class="space-y-3">
          <div class="grid grid-cols-2 gap-3">
            <div>
              <label class="block text-xs text-slate-400 mb-1">Тикер</label>
              <input v-model="tradeForm.ticker" required class="w-full px-3 py-2 bg-dark-bg border border-dark-border rounded-lg text-white text-sm focus:border-blue-500 focus:outline-none" placeholder="SBER" />
            </div>
            <div>
              <label class="block text-xs text-slate-400 mb-1">Тип сделки</label>
              <select v-model="tradeForm.tradeType" class="w-full px-3 py-2 bg-dark-bg border border-dark-border rounded-lg text-white text-sm focus:border-blue-500 focus:outline-none">
                <option value="BUY">Покупка</option>
                <option value="SELL">Продажа</option>
              </select>
            </div>
          </div>
          <div class="grid grid-cols-2 gap-3">
            <div>
              <label class="block text-xs text-slate-400 mb-1">Кол-во</label>
              <input v-model.number="tradeForm.quantity" type="number" min="1" required class="w-full px-3 py-2 bg-dark-bg border border-dark-border rounded-lg text-white text-sm focus:border-blue-500 focus:outline-none" />
            </div>
            <div>
              <label class="block text-xs text-slate-400 mb-1">Цена</label>
              <input v-model.number="tradeForm.price" type="number" step="0.01" min="0.01" required class="w-full px-3 py-2 bg-dark-bg border border-dark-border rounded-lg text-white text-sm focus:border-blue-500 focus:outline-none" />
            </div>
          </div>
          <div class="grid grid-cols-2 gap-3">
            <div>
              <label class="block text-xs text-slate-400 mb-1">Тип инструмента</label>
              <select v-model="tradeForm.instrumentType" class="w-full px-3 py-2 bg-dark-bg border border-dark-border rounded-lg text-white text-sm focus:border-blue-500 focus:outline-none">
                <option value="STOCK">Акция</option>
                <option value="BOND">Облигация</option>
                <option value="ETF">Фонд</option>
              </select>
            </div>
            <div>
              <label class="block text-xs text-slate-400 mb-1">Дата</label>
              <input v-model="tradeForm.tradeDate" type="date" required class="w-full px-3 py-2 bg-dark-bg border border-dark-border rounded-lg text-white text-sm focus:border-blue-500 focus:outline-none" />
            </div>
          </div>
          <div>
            <label class="block text-xs text-slate-400 mb-1">Комиссия</label>
            <input v-model.number="tradeForm.commission" type="number" step="0.01" min="0" class="w-full px-3 py-2 bg-dark-bg border border-dark-border rounded-lg text-white text-sm focus:border-blue-500 focus:outline-none" />
          </div>
          <div class="flex justify-end gap-3 pt-2">
            <button type="button" @click="showTradeModal = false" class="px-4 py-2 text-slate-400 hover:text-white text-sm">Отмена</button>
            <button type="submit" class="px-4 py-2 bg-blue-600 hover:bg-blue-700 text-white rounded-lg text-sm">Добавить</button>
          </div>
        </form>
      </div>
    </div>

    <!-- Модалка — импорт CSV -->
    <div v-if="showImportModal" class="fixed inset-0 bg-black/60 flex items-center justify-center z-50" @click.self="showImportModal = false">
      <div class="bg-dark-card rounded-xl border border-dark-border p-6 w-full max-w-md">
        <h2 class="text-lg font-semibold text-white mb-4">Импорт CSV</h2>
        <div v-if="importError" class="mb-3 p-2 bg-red-500/10 border border-red-500/30 rounded text-red-400 text-sm">{{ importError }}</div>
        <div v-if="importResult" class="mb-3 p-3 bg-green-500/10 border border-green-500/30 rounded text-green-400 text-sm">
          <p>Импортировано: {{ importResult.imported }}, пропущено: {{ importResult.skipped }}</p>
          <div v-if="importResult.errors?.length" class="mt-2 text-red-400">
            <p v-for="(e, i) in importResult.errors" :key="i">{{ e }}</p>
          </div>
        </div>
        <div class="space-y-3">
          <div>
            <label class="block text-xs text-slate-400 mb-1">Файл CSV</label>
            <input type="file" accept=".csv" @change="handleFileChange" class="w-full text-sm text-slate-400 file:mr-3 file:py-2 file:px-4 file:rounded-lg file:border-0 file:bg-slate-700 file:text-white file:text-sm hover:file:bg-slate-600" />
          </div>
          <p class="text-xs text-slate-500">Формат: date;ticker;type;quantity;price (разделитель ; или ,)</p>
          <div class="flex justify-end gap-3 pt-2">
            <button @click="showImportModal = false" class="px-4 py-2 text-slate-400 hover:text-white text-sm">Закрыть</button>
            <button @click="submitImport" :disabled="!importFile" class="px-4 py-2 bg-blue-600 hover:bg-blue-700 disabled:opacity-50 text-white rounded-lg text-sm">Импортировать</button>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>
