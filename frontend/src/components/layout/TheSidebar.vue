<script setup lang="ts">
import { useRoute } from 'vue-router'

const route = useRoute()

const navItems = [
  { name: 'dashboard', label: 'Dashboard', icon: '📊', path: '/' },
  { name: 'portfolio', label: 'Portfolio', icon: '💼', path: '/portfolio' },
  { name: 'planner', label: 'Planner', icon: '📈', path: '/planner' },
  { name: 'networth', label: 'Net Worth', icon: '🏦', path: '/networth' },
]

function isActive(item: { name: string; path: string }): boolean {
  if (item.path === '/') {
    return route.path === '/'
  }
  return route.path.startsWith(item.path)
}
</script>

<template>
  <aside class="w-64 bg-dark-card border-r border-dark-border flex flex-col">
    <!-- Логотип -->
    <div class="h-16 flex items-center px-6 border-b border-dark-border">
      <span class="text-xl font-bold text-white">Finance App</span>
    </div>

    <!-- Навигация -->
    <nav class="flex-1 py-4 px-3">
      <RouterLink
        v-for="item in navItems"
        :key="item.name"
        :to="item.path"
        class="flex items-center gap-3 px-3 py-2.5 rounded-lg mb-1 transition-colors"
        :class="
          isActive(item)
            ? 'bg-blue-600/20 text-blue-400'
            : 'text-slate-400 hover:bg-slate-700/50 hover:text-slate-200'
        "
      >
        <span class="text-lg">{{ item.icon }}</span>
        <span class="font-medium">{{ item.label }}</span>
      </RouterLink>
    </nav>
  </aside>
</template>
