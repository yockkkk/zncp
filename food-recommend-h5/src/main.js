import { createApp } from 'vue'
import { createPinia } from 'pinia'
import App from './App.vue'
import router from './router'
import { setupRouterGuards } from './router/guards'
import { initNavigation } from './platform/nav'
import { setUnauthorizedHandler } from './api/client'
import { useAuthStore } from './stores/auth'

// 全局样式：手写的 Web 基础样式 + 展示壳，以及由 WXSS 转换而来的全局样式
import './styles/base.css'
import './styles/shell.css'
import './styles/app.css'

const app = createApp(App)
const pinia = createPinia()

app.use(pinia)

// 平台层需要 router 实例才能做跳转（对应小程序的 reLaunch/redirectTo/navigateTo）
initNavigation(router)

app.use(router)

// 401 后同步 Pinia 内的令牌镜像（api/client 只负责清持久化，避免循环依赖）
setUnauthorizedHandler((scope) => {
  useAuthStore().handleUnauthorized(scope)
})

setupRouterGuards(router)

app.mount('#app')
