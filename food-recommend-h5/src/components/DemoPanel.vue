<script setup>
/**
 * 说明面板：桌面展示时放在手机壳右侧，用于现场讲解与角色切换。
 * 窄屏（<900px）由 shell.css 的媒体查询自动隐藏，不影响真机体验。
 */
import { computed, ref } from 'vue'
import { useRouter } from 'vue-router'
import { useAuthStore } from '../stores/auth'
import { API_BASE, getWsBase } from '../api/client'
import { showToast, showModal } from '../platform/overlay'

const router = useRouter()
const auth = useAuthStore()

const busy = ref(false)

const DEMO_STEPS = [
  '顾客一键登录 → 扫码/手输桌号开台（人数强校验 1-10）',
  'AI 智能配餐：语音或文字录入偏好，六 Agent 协同生成菜单',
  '勾选加菜 → 提交订单（购物车实时联动）',
  '服务员工作台接单 CONFIRMED → 出餐 SERVED（WebSocket 秒推）',
  '后厨 KDS 看板与桌台全景监控联动',
  '顾客在线买单结账 → 桌台转待清理',
  '服务员完成清台 → 餐桌释放，账单归档',
  '顾客提交就餐评价 → 生成消费记录'
]

const currentRole = computed(() => {
  if (auth.isStaffLoggedIn && auth.isCustomerLoggedIn) return '顾客 + 服务员（双身份）'
  if (auth.isStaffLoggedIn) return '服务员'
  if (auth.isCustomerLoggedIn) return '顾客'
  return '未登录'
})

const identityText = computed(() => {
  const parts = []
  if (auth.isStaffLoggedIn) parts.push(`工号 ${auth.staffName || '-'}`)
  if (auth.isCustomerLoggedIn) parts.push(`openid ${auth.customerOpenid || '-'}`)
  return parts.length ? parts.join(' / ') : '-'
})

function envLabel() {
  if (API_BASE.startsWith('http://localhost') || API_BASE.startsWith('http://127.')) {
    return '本地开发'
  }
  return API_BASE.startsWith('http') ? '远程直连' : '同域代理'
}

async function demoAsCustomer() {
  busy.value = true
  try {
    await auth.loginCustomer()
    showToast({ title: '已切换为顾客身份', icon: 'success' })
    router.replace('/dining')
  } catch (err) {
    showModal({
      title: '切换失败',
      content: err.message || '请检查后端是否可用',
      showCancel: false
    })
  } finally {
    busy.value = false
  }
}

async function demoAsWaiter() {
  busy.value = true
  try {
    // 展示用固定账号：与小程序登录页默认值 waiter1 / 123456 一致
    await auth.loginStaff('waiter1', '123456')
    showToast({ title: '已切换为服务员身份', icon: 'success' })
    router.replace('/waiter/orders')
  } catch (err) {
    showModal({
      title: '切换失败',
      content: err.message || '请检查后端是否可用',
      showCancel: false
    })
  } finally {
    busy.value = false
  }
}

function logoutAll() {
  auth.logoutStaff()
  auth.logoutCustomer()
  showToast({ title: '已退出全部身份', icon: 'none' })
  router.replace('/login')
}
</script>

<template>
  <h2 class="demo-panel__title">智味 AI · 现场演示台</h2>
  <p class="demo-panel__muted">
    本页为小程序（顾客端 + 服务员端）的 H5 原样复刻，连接同一套真实后端服务。
  </p>

  <hr class="demo-panel__divider" />

  <section>
    <h3 class="demo-panel__section-title">一键切换角色</h3>
    <div class="demo-panel__roles">
      <button
        class="demo-panel__role-btn"
        :class="{ 'demo-panel__role-btn--active': auth.isCustomerLoggedIn }"
        :disabled="busy"
        @click="demoAsCustomer"
      >
        🍽️ 顾客演示
      </button>
      <button
        class="demo-panel__role-btn"
        :class="{ 'demo-panel__role-btn--active': auth.isStaffLoggedIn }"
        :disabled="busy"
        @click="demoAsWaiter"
      >
        👨‍🍳 服务员演示
      </button>
    </div>
    <button class="demo-panel__role-btn" style="margin-top: 8px; width: 100%" @click="logoutAll">
      退出全部身份
    </button>
  </section>

  <hr class="demo-panel__divider" />

  <section>
    <h3 class="demo-panel__section-title">演示动线</h3>
    <ol class="demo-panel__steps">
      <li v-for="(step, index) in DEMO_STEPS" :key="index">{{ step }}</li>
    </ol>
  </section>

  <hr class="demo-panel__divider" />

  <section>
    <h3 class="demo-panel__section-title">当前状态</h3>
    <div class="demo-panel__kv">
      <span class="demo-panel__kv-key">身份</span>
      <span class="demo-panel__kv-val">{{ currentRole }}</span>
    </div>
    <div class="demo-panel__kv">
      <span class="demo-panel__kv-key">标识</span>
      <span class="demo-panel__kv-val">{{ identityText }}</span>
    </div>
    <div class="demo-panel__kv">
      <span class="demo-panel__kv-key">环境</span>
      <span class="demo-panel__kv-val">{{ envLabel() }}</span>
    </div>
    <div class="demo-panel__kv">
      <span class="demo-panel__kv-key">接口</span>
      <span class="demo-panel__kv-val">{{ API_BASE }}</span>
    </div>
    <div class="demo-panel__kv">
      <span class="demo-panel__kv-key">实时</span>
      <span class="demo-panel__kv-val">{{ getWsBase() }}/ws</span>
    </div>
  </section>

  <hr class="demo-panel__divider" />
  <p class="demo-panel__muted">
    提示：语音输入需浏览器麦克风授权；未授权时将自动降级为文字输入，不影响演示。
  </p>
</template>
