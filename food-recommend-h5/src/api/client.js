import axios from 'axios'
import {
  getStaffToken,
  getCustomerToken,
  setStaffToken,
  setCustomerToken,
  setStaffUser,
  setCustomerUser
} from '../platform/storage'
import { pickToken, tokenScopeFor } from '../platform/token'

/**
 * API 客户端。
 *
 * 与小程序 `utils/api.js` 保持同一套约定：
 *  - 响应包裹 `{ code, message, data }`，`code === 200` 才成功
 *  - `/customer/**` 用顾客令牌（customerToken），其余用员工令牌（token），二者互不覆盖
 *  - 401：清对应令牌并回登录页；403：提示权限不足（带上被拒路径便于定位）
 *
 * 令牌的持久化由 platform/storage 独占（单一事实来源），Pinia store 只是它的响应式镜像；
 * 401 清理后通过注册的回调通知 store 同步内存状态，从而避免 client ↔ store 的循环依赖。
 */

export const API_BASE = (import.meta.env.VITE_API_BASE || '/api').replace(/\/+$/, '')

/** WebSocket 基址：显式配置优先，否则按当前页面推导（同域部署即为同源） */
export function getWsBase() {
  const configured = import.meta.env.VITE_WS_BASE
  if (configured) return configured.replace(/\/+$/, '')
  if (typeof window === 'undefined') return ''
  const protocol = window.location.protocol === 'https:' ? 'wss:' : 'ws:'
  return `${protocol}//${window.location.host}`
}

let unauthorizedHandler = null

/** 注册 401 后的内存态同步回调，参数为 'staff' | 'customer' */
export function setUnauthorizedHandler(handler) {
  unauthorizedHandler = handler
}

function clearSession(scope) {
  if (scope === 'customer') {
    setCustomerToken('')
    setCustomerUser(null)
  } else {
    setStaffToken('')
    setStaffUser(null)
  }
  if (typeof unauthorizedHandler === 'function') {
    unauthorizedHandler(scope)
  }
}

const api = axios.create({
  baseURL: API_BASE,
  timeout: 180000,
  headers: { 'Content-Type': 'application/json' }
})

// 请求拦截：按路径自动附加对应身份的令牌
api.interceptors.request.use((config) => {
  const path = config.url || ''
  const token = pickToken(path, {
    staffToken: getStaffToken(),
    customerToken: getCustomerToken()
  })
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  return config
})

// 401 去重：并发请求同时过期时只处理一次
let handlingUnauthorized = false

api.interceptors.response.use(
  (res) => {
    if (res.data && res.data.code === 200) {
      return res.data.data
    }
    const err = new Error((res.data && res.data.message) || '请求失败')
    if (res.data && res.data.code) {
      err.code = res.data.code
    }
    return Promise.reject(err)
  },
  (error) => {
    const status = error.response && error.response.status
    const path = (error.config && error.config.url) || ''
    const scope = tokenScopeFor(path)

    if (status === 401) {
      clearSession(scope)

      // 顾客域 401：对齐小程序（utils/api.js:70-78）——只清令牌、不踢页。
      // 下一次顾客请求会经 stores/auth.ensureCustomerToken 用**同一个持久化 openid**
      // 自动重签令牌，就餐流程无感恢复（这正是访客身份可重签的设计目的）。
      // 若这里跳 /login，演示中后端一重启顾客就会被整页踢出，还得手点一次"顾客演示"。
      if (scope === 'customer') {
        return Promise.reject(new Error('登录状态已刷新，请重试'))
      }

      // 员工域 401：清令牌并回登录页（与小程序 utils/api.js:80-84 的 redirectTo 一致）
      if (!handlingUnauthorized) {
        handlingUnauthorized = true
        // 已在登录页则不再跳转，避免自我循环
        if (typeof window !== 'undefined' && !window.location.pathname.endsWith('/login')) {
          const redirect = encodeURIComponent(window.location.pathname + window.location.search)
          window.location.href = `/login?redirect=${redirect}`
        }
        setTimeout(() => {
          handlingUnauthorized = false
        }, 1500)
      }
      return Promise.reject(new Error('登录已过期，请重新登录'))
    }

    if (status === 403) {
      console.warn('[api] 403 Forbidden ->', path, error.response && error.response.data)
      return Promise.reject(
        new Error(path ? `权限不足，无法访问该资源（${path}）` : '权限不足，无法访问该资源')
      )
    }

    const message =
      (error.response && error.response.data && error.response.data.message) ||
      error.message ||
      '网络错误'
    const err = new Error(message)
    if (error.response && error.response.status) {
      err.code = error.response.status
    }
    if (error.response && error.response.data && error.response.data.code) {
      err.code = error.response.data.code
    }
    return Promise.reject(err)
  }
)

export default api
