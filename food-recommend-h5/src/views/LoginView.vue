<script setup>
/**
 * 登录页 —— 对应小程序 pages/login/login.{js,wxml,wxss}
 *
 * 双 Tab：顾客就餐（一键登录）/ 员工服务员（工号密码）。
 * 与小程序的关键差异：
 *  - 顾客侧浏览器无 `wx.login`，改走后端访客通道签发顾客 JWT（见 stores/auth.ensureCustomerToken）
 *  - 跳转由 vue-router 承担：顾客 → /dining，员工 → /waiter/orders
 */
import { ref, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '../stores/auth'
import { showToast, showModal } from '../platform/overlay'
import '../styles/pages/login/login.css'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const loginType = ref('customer') // 'customer' | 'waiter'
const agreed = ref(false)
const username = ref('')
const password = ref('')
const loading = ref(false)

function switchLoginType(type) {
  loginType.value = type
  if (type === 'waiter' && !username.value) {
    username.value = 'waiter1'
  }
}

// 对齐小程序 login.js onLoad：支持 ?mode=waiter 直接落到员工登录 Tab
// （顾客端顶栏"店员通道"与守卫 force=1 配套使用）
onMounted(() => {
  const mode = route.query.mode || route.query.type
  if (mode === 'waiter') {
    switchLoginType('waiter')
  }
})

function ensureAgreed() {
  if (!agreed.value) {
    showModal({
      title: '提示',
      content: '请先阅读并同意《用户服务协议》与《隐私保护指引》',
      showCancel: false
    })
    return false
  }
  return true
}

/** 登录成功后的落地页：优先回跳来源，否则按角色 */
function resolveTarget(defaultPath) {
  const redirect = route.query.redirect
  if (typeof redirect === 'string' && redirect.startsWith('/')) {
    return redirect
  }
  return defaultPath
}

async function handleCustomerWxLogin() {
  if (!ensureAgreed()) return
  loading.value = true
  try {
    await auth.loginCustomer()
    showToast({ title: '登录成功，正在进入...', icon: 'success', duration: 1200 })
    setTimeout(() => {
      router.replace(resolveTarget('/dining'))
    }, 600)
  } catch (err) {
    showModal({
      title: '登录失败',
      content: err.message || '网络连接异常，请稍后再试',
      showCancel: false
    })
  } finally {
    loading.value = false
  }
}

async function handleWaiterPwdLogin() {
  if (!ensureAgreed()) return
  const account = username.value.trim()
  const pwd = password.value.trim()
  if (!account) {
    showToast({ title: '请输入工号/账号', icon: 'none' })
    return
  }
  if (!pwd) {
    showToast({ title: '请输入密码', icon: 'none' })
    return
  }

  loading.value = true
  try {
    await auth.loginStaff(account, pwd)
    showToast({ title: '服务员登录成功', icon: 'success', duration: 1200 })
    setTimeout(() => {
      router.replace(resolveTarget('/waiter/orders'))
    }, 600)
  } catch (err) {
    showModal({
      title: '登录失败',
      content: err.message || '账号或密码不正确',
      showCancel: false
    })
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <div class="page-login app-page">
    <div class="login-container">
      <div class="logo-area">
        <span class="logo-emoji">🍲</span>
        <div class="app-title">智味 AI 智能餐饮系统</div>
        <div class="app-subtitle">扫码点餐 · AI 智能配餐 · 极速出餐</div>
      </div>

      <div class="login-card glass-card">
        <div class="login-tabs">
          <div
            class="tab-item"
            :class="{ active: loginType === 'customer' }"
            @click="switchLoginType('customer')"
          >
            🍽️ 顾客就餐
          </div>
          <div
            class="tab-item"
            :class="{ active: loginType === 'waiter' }"
            @click="switchLoginType('waiter')"
          >
            👨‍🍳 员工/服务员
          </div>
        </div>

        <!-- 顾客快捷登录面板 -->
        <div v-if="loginType === 'customer'" class="form-panel">
          <div class="wx-tips">
            <span class="tips-icon">🟢</span>
            <span class="tips-text">
              一键快捷登录，立享 AI 智能个性化配餐与自助选菜点单服务。
            </span>
          </div>
          <button class="btn-wx-login" :disabled="loading" @click="handleCustomerWxLogin">
            {{ loading ? '登录中...' : '一键快捷就餐' }}
          </button>
        </div>

        <!-- 员工账号密码面板 -->
        <div v-else class="form-panel">
          <div class="input-group">
            <span class="input-label">服务员工号 / 账号</span>
            <input
              v-model="username"
              class="login-input"
              type="text"
              placeholder="请输入服务员账号 (如 waiter1)"
            />
          </div>
          <div class="input-group">
            <span class="input-label">登录密码</span>
            <input
              v-model="password"
              class="login-input"
              type="password"
              placeholder="请输入密码 (如 123456)"
            />
          </div>
          <button class="btn-pwd-login" :disabled="loading" @click="handleWaiterPwdLogin">
            {{ loading ? '登录中...' : '服务员登录进入工作台' }}
          </button>
        </div>
      </div>

      <div class="agreement-area">
        <label class="agreement-label">
          <input v-model="agreed" class="agreement-checkbox" type="checkbox" />
          <span class="agreement-text">
            我已阅读并同意
            <span class="agreement-link">《用户服务协议》</span>
            与
            <span class="agreement-link">《隐私保护指引》</span>
          </span>
        </label>
      </div>
    </div>
  </div>
</template>

<style scoped>
/**
 * 可用性修正（用户反馈：登录协议勾选不明显）：
 * 原 wxss 把 checkbox 缩放到 0.8 且文字为浅灰 24rpx(12px)，浏览器原生控件
 * 在深色背景下几乎看不见。这里放大到 20px 并用主题蓝 accent-color 提升对比，
 * 协议区整体加浅色描边容器。若要回到与小程序逐像素一致，删除本段即可。
 */
.page-login .agreement-checkbox {
  transform: none;
  appearance: auto;
  width: 20px;
  height: 20px;
  accent-color: #409eff;
  cursor: pointer;
  flex-shrink: 0;
}

.page-login .agreement-text {
  color: #e2e8f0;
  font-size: 13px;
  line-height: 1.6;
}

.page-login .agreement-link {
  color: #66b1ff;
  font-weight: 600;
}

.page-login .agreement-area {
  background: rgba(64, 158, 255, 0.08);
  border: 1px solid rgba(64, 158, 255, 0.35);
  border-radius: 12px;
  padding: 12px 14px;
}
</style>
