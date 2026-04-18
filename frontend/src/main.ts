import { createApp } from 'vue'
import { createPinia } from 'pinia'
import App from './App.vue'
import router from './router'
import { useAuthStore } from './stores/auth'
import './style.css'

const app = createApp(App)
const pinia = createPinia()

app.use(pinia)
app.use(router)

// Инициализация авторизации: пытаемся восстановить сессию из refresh token
const authStore = useAuthStore()
authStore.initialize().then(() => {
  app.mount('#app')
})
