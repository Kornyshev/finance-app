<script setup lang="ts">
import { useAuthStore } from '@/stores/auth'

const authStore = useAuthStore()
</script>

<template>
  <header class="h-16 bg-dark-card border-b border-dark-border flex items-center justify-end px-6">
    <div class="flex items-center gap-4">
      <span class="text-sm text-slate-400">{{ authStore.displayName }}</span>
      <button
        class="text-sm text-slate-400 hover:text-white transition-colors px-3 py-1.5 rounded-lg hover:bg-slate-700/50"
        @click="authStore.logout()"
      >
        Logout
      </button>
    </div>
  </header>
</template>
