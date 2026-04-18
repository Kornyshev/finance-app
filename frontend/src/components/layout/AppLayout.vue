<script setup lang="ts">
import TheSidebar from './TheSidebar.vue'
import TheHeader from './TheHeader.vue'
</script>

<template>
  <div class="flex h-screen">
    <TheSidebar />
    <div class="flex-1 flex flex-col overflow-hidden">
      <TheHeader />
      <main class="flex-1 overflow-auto p-6">
        <RouterView />
      </main>
    </div>
  </div>
</template>
