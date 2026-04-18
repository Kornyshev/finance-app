<script setup lang="ts">
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import type { RegisterRequest } from '@/types/auth'
import axios from 'axios'

const router = useRouter()
const authStore = useAuthStore()

const form = ref<RegisterRequest>({
  email: '',
  password: '',
  firstName: '',
  lastName: '',
})
const error = ref('')
const isSubmitting = ref(false)

async function handleSubmit(): Promise<void> {
  error.value = ''
  isSubmitting.value = true

  try {
    await authStore.register(form.value)
    router.push('/')
  } catch (err) {
    if (axios.isAxiosError(err) && err.response?.data?.message) {
      error.value = err.response.data.message
    } else {
      error.value = 'Ошибка при регистрации. Попробуйте ещё раз.'
    }
  } finally {
    isSubmitting.value = false
  }
}
</script>

<template>
  <div class="min-h-screen flex items-center justify-center px-4">
    <div class="w-full max-w-md">
      <h1 class="text-3xl font-bold text-white text-center mb-8">Finance App</h1>

      <div class="bg-dark-card rounded-xl border border-dark-border p-8">
        <h2 class="text-xl font-semibold text-white mb-6">Регистрация</h2>

        <div v-if="error" class="mb-4 p-3 bg-red-500/10 border border-red-500/30 rounded-lg text-red-400 text-sm">
          {{ error }}
        </div>

        <form @submit.prevent="handleSubmit" class="space-y-4">
          <div class="grid grid-cols-2 gap-4">
            <div>
              <label for="firstName" class="block text-sm font-medium text-slate-400 mb-1">Имя</label>
              <input
                id="firstName"
                v-model="form.firstName"
                type="text"
                autocomplete="given-name"
                class="w-full px-3 py-2 bg-dark-bg border border-dark-border rounded-lg text-white placeholder-slate-500 focus:outline-none focus:border-blue-500 focus:ring-1 focus:ring-blue-500"
                placeholder="Иван"
              />
            </div>
            <div>
              <label for="lastName" class="block text-sm font-medium text-slate-400 mb-1">Фамилия</label>
              <input
                id="lastName"
                v-model="form.lastName"
                type="text"
                autocomplete="family-name"
                class="w-full px-3 py-2 bg-dark-bg border border-dark-border rounded-lg text-white placeholder-slate-500 focus:outline-none focus:border-blue-500 focus:ring-1 focus:ring-blue-500"
                placeholder="Иванов"
              />
            </div>
          </div>

          <div>
            <label for="email" class="block text-sm font-medium text-slate-400 mb-1">Email</label>
            <input
              id="email"
              v-model="form.email"
              type="email"
              required
              autocomplete="email"
              class="w-full px-3 py-2 bg-dark-bg border border-dark-border rounded-lg text-white placeholder-slate-500 focus:outline-none focus:border-blue-500 focus:ring-1 focus:ring-blue-500"
              placeholder="user@example.com"
            />
          </div>

          <div>
            <label for="password" class="block text-sm font-medium text-slate-400 mb-1">Пароль</label>
            <input
              id="password"
              v-model="form.password"
              type="password"
              required
              minlength="6"
              autocomplete="new-password"
              class="w-full px-3 py-2 bg-dark-bg border border-dark-border rounded-lg text-white placeholder-slate-500 focus:outline-none focus:border-blue-500 focus:ring-1 focus:ring-blue-500"
              placeholder="Минимум 6 символов"
            />
          </div>

          <button
            type="submit"
            :disabled="isSubmitting"
            class="w-full py-2.5 bg-blue-600 hover:bg-blue-700 disabled:opacity-50 disabled:cursor-not-allowed text-white font-medium rounded-lg transition-colors"
          >
            {{ isSubmitting ? 'Регистрация...' : 'Зарегистрироваться' }}
          </button>
        </form>

        <p class="mt-6 text-center text-sm text-slate-400">
          Уже есть аккаунт?
          <RouterLink to="/login" class="text-blue-400 hover:text-blue-300">Войти</RouterLink>
        </p>
      </div>
    </div>
  </div>
</template>
