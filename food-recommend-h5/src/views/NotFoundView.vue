<script setup>
/**
 * 404 页 —— 对应小程序 `app.json` 之外的空路由兜底（小程序无此页，Web 需要）。
 * 与守卫配合：未匹配路由不再静默白屏，而是明确提示并给出返回入口。
 */
import { useRouter } from 'vue-router'
import { useAuthStore } from '../stores/auth'

const router = useRouter()
const auth = useAuthStore()

function goHome() {
  if (auth.isLoggedIn) {
    router.replace(auth.getDefaultPath())
  } else {
    router.replace('/login')
  }
}
</script>

<template>
  <div class="app-page not-found-page">
    <div class="not-found-emoji">🍽️</div>
    <div class="not-found-title">页面不存在</div>
    <div class="not-found-desc">您访问的页面已被移除或链接有误</div>
    <button class="not-found-btn" @click="goHome">返回首页</button>
  </div>
</template>

<style scoped>
.not-found-page {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 10px;
  background: #0f172a;
  color: #e2e8f0;
}

.not-found-emoji {
  font-size: 56px;
}

.not-found-title {
  font-size: 18px;
  font-weight: 600;
}

.not-found-desc {
  color: #94a3b8;
  font-size: 13px;
}

.not-found-btn {
  margin-top: 12px;
  padding: 10px 28px;
  border-radius: 22px;
  background: #38bdf8;
  color: #041325;
  font-size: 14px;
  font-weight: 600;
}
</style>
