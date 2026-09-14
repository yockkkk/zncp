import { defineStore } from 'pinia'
import { ref, computed } from 'vue'
import { ROLES, getDefaultRoute } from '../utils/roles'

/**
 * 认证状态管理
 *
 * 解析 JWT 的 exp（秒）。解析失败返回 null（视为"无法判断过期"，交给后端 401 兜底）。
 */
function parseExp(jwt) {
  try {
    const payload = jwt.split('.')[1]
    if (!payload) return null
    const base64 = payload.replace(/-/g, '+').replace(/_/g, '/')
    const json = decodeURIComponent(
      atob(base64)
        .split('')
        .map((c) => '%' + ('00' + c.charCodeAt(0).toString(16)).slice(-2))
        .join('')
    )
    const exp = JSON.parse(json).exp
    return typeof exp === 'number' ? exp : null
  } catch (e) {
    return null
  }
}

function isTokenExpired(jwt) {
  if (!jwt) return true
  const exp = parseExp(jwt)
  if (exp === null) return false // 无法解析，不本地拒绝
  return Date.now() >= exp * 1000
}

/**
 * 读取本地 token；已过期则直接清理，避免路由守卫放行后页面半渲染再被 401 弹走。
 */
function loadToken() {
  const t = localStorage.getItem('token') || ''
  if (t && isTokenExpired(t)) {
    localStorage.removeItem('token')
    localStorage.removeItem('user')
    return ''
  }
  return t
}

export const useAuthStore = defineStore('auth', () => {
  const token = ref(loadToken())
  const user = ref(
    token.value ? JSON.parse(localStorage.getItem('user') || 'null') : null
  )

  // 仅 !!token 不够：token 可能已过期，守卫必须按 exp 判断
  const isLoggedIn = computed(() => !!token.value && !isTokenExpired(token.value))
  const isWaiter = computed(() => user.value?.role === ROLES.WAITER)
  const isOwner = computed(() => user.value?.role === ROLES.OWNER)
  const userId = computed(() => user.value?.userId)
  const realName = computed(() => user.value?.realName || user.value?.username)
  const role = computed(() => user.value?.role)

  function setAuth(newToken, userInfo) {
    token.value = newToken
    user.value = userInfo
    localStorage.setItem('token', newToken)
    localStorage.setItem('user', JSON.stringify(userInfo))
  }

  function logout() {
    token.value = ''
    user.value = null
    localStorage.removeItem('token')
    localStorage.removeItem('user')
  }

  function getDefaultPath() {
    return getDefaultRoute(user.value?.role)
  }

  return {
    token,
    user,
    isLoggedIn,
    isWaiter,
    isOwner,
    userId,
    realName,
    role,
    setAuth,
    logout,
    getDefaultPath
  }
})
