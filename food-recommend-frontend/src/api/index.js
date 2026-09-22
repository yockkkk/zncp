import axios from 'axios'
import { useAuthStore } from '../stores/auth'
import { ElMessage } from 'element-plus'

const api = axios.create({
  baseURL: import.meta.env.VITE_API_BASE || '/api',
  timeout: 180000,
  headers: { 'Content-Type': 'application/json' }
})

// 请求拦截器：自动附加 JWT Token
api.interceptors.request.use((config) => {
  try {
    const auth = useAuthStore()
    if (auth.token) {
      config.headers.Authorization = `Bearer ${auth.token}`
    }
  } catch (e) {
    /* Pinia not initialized yet */
  }
  return config
})

// 401 去重：并发请求同时过期时只提示一次、只跳转一次
let handlingUnauthorized = false

// 响应拦截器
api.interceptors.response.use(
  (res) => {
    if (res.data.code !== 200) {
      ElMessage.error(res.data.message || '请求失败')
      return Promise.reject(new Error(res.data.message || '请求失败'))
    }
    return res.data
  },
  (err) => {
    if (err.response?.status === 401) {
      if (!handlingUnauthorized) {
        handlingUnauthorized = true
        ElMessage.error('登录已过期，请重新登录')
        try {
          const auth = useAuthStore()
          auth.logout()
        } catch (e) {
          /* ignore */
        }
        // 已经在登录页就不再跳转，否则会自我循环
        const base = import.meta.env.BASE_URL || '/'
        const loginPath = base.endsWith('/') ? `${base}login` : `${base}/login`
        if (
          window.location.pathname !== loginPath &&
          !window.location.pathname.endsWith('/login')
        ) {
          const redirect = encodeURIComponent(window.location.pathname + window.location.search)
          window.location.href = `${loginPath}?redirect=${redirect}`
        } else {
          handlingUnauthorized = false
        }
      }
    } else if (err.response?.status === 403) {
      // 带上被拒接口路径，便于快速定位是哪一个接口的权限不足
      const rejectedUrl = err.config?.url || ''
      ElMessage.error(
        rejectedUrl ? `权限不足，无法访问该资源（${rejectedUrl}）` : '权限不足，无法访问该资源'
      )
      console.warn('[api] 403 Forbidden ->', rejectedUrl, err.response?.data)
    } else {
      const msg = err.response?.data?.message || err.message || '网络错误'
      ElMessage.error(msg)
    }
    return Promise.reject(err)
  }
)

export default api

export const getWaiterOrders = (params) => api.get('/waiter/orders', { params })
export const updateWaiterOrderStatus = (id, status) =>
  api.put(`/waiter/orders/${id}/status`, { status })
export const updateDishStatus = (orderId, dishId, status) =>
  api.put(`/waiter/orders/${orderId}/items/${dishId}/status`, null, { params: { status } })
export const updateDishStatusByTableAndDish = (tableNumber, dishName, status, storeId = 1) =>
  api.put(
    `/waiter/orders/tables/${encodeURIComponent(tableNumber)}/items/${encodeURIComponent(dishName)}/status`,
    null,
    { params: { status, storeId } }
  )

export const getTables = (params) => api.get('/owner/tables', { params })
export const getTable = (id) => api.get(`/owner/tables/${id}`)
export const createTable = (data) => api.post('/owner/tables', data)
export const updateTable = (id, data) => api.put(`/owner/tables/${id}`, data)
export const deleteTable = (id) => api.delete(`/owner/tables/${id}`)
export const resetTable = (id) => api.post(`/owner/tables/${id}/reset`)
export const cleanTable = (id) => api.post(`/owner/tables/${id}/clean`)
export const initDefaultTables = (params) =>
  api.post('/owner/tables/init-default', null, { params })
export const getStores = () => api.get('/owner/tables/stores')
export const getAbnormalClearLogs = (params) =>
  api.get('/owner/tables/abnormal-clear/logs', { params })
export const getAbnormalClearSummary = (params) =>
  api.get('/owner/tables/abnormal-clear/summary', { params })
export const abnormalClearTable = (id, data) => api.post(`/owner/tables/${id}/abnormal-clear`, data)
export const repayAbnormalClear = (id, data) =>
  api.post(`/owner/tables/abnormal-clear/${id}/repay`, data)

// 推荐记录相关接口
export const getOwnerRecommendations = (params) =>
  api.get('/owner/analytics/recommendations', { params })
export const getOwnerRecordDetail = (id) => api.get(`/owner/analytics/recommendations/${id}`)

// 菜品向量重建相关接口
export const batchRebuildDishVectors = () => api.post('/owner/dishes/vector/batch-rebuild')
export const rebuildDishVector = (id) => api.post(`/owner/dishes/${id}/vector/rebuild`)

// Copilot & 菜品动态演进与主厨建议接口
export const sendOwnerCopilotChat = (data) => api.post('/owner/copilot/chat', data)
export const sendWaiterCopilotCommand = (data) => api.post('/waiter/copilot/command', data)

/**
 * Copilot SSE 流式消费（借鉴 aichat 模板 api.stream）。
 * fetch + getReader 手写解析 event:/data: 帧，yield { type, content }；
 * 帧协议：thought（每轮工具调用）→ message（最终回答）→ done（完整载荷）→ error。
 * 非流式端点保留作为降级路径。
 */
export async function* streamCopilotSSE(url, body) {
  const headers = { 'Content-Type': 'application/json', Accept: 'text/event-stream' }
  try {
    const auth = useAuthStore()
    if (auth.token) {
      headers.Authorization = `Bearer ${auth.token}`
    }
  } catch (e) {
    /* Pinia not initialized yet */
  }

  const base = import.meta.env.VITE_API_BASE || '/api'
  const response = await fetch(`${base}${url}`, {
    method: 'POST',
    headers,
    body: JSON.stringify(body)
  })

  if (!response.ok) {
    let detail = `请求失败 (${response.status})`
    try {
      const errData = await response.json()
      detail = errData.message || detail
    } catch (e) {
      /* 非 JSON 响应体 */
    }
    throw new Error(detail)
  }

  const reader = response.body.getReader()
  const decoder = new TextDecoder()
  let buffer = ''
  let currentEvent = 'message'

  while (true) {
    const { done, value } = await reader.read()
    if (done) break

    buffer += decoder.decode(value, { stream: true })
    const lines = buffer.split('\n')
    buffer = lines.pop() || '' // 保留最后不完整的行

    for (const line of lines) {
      const trimmed = line.trim()
      if (!trimmed) continue

      if (trimmed.startsWith('event:')) {
        currentEvent = trimmed.slice(6).trim()
      } else if (trimmed.startsWith('data:')) {
        const dataStr = trimmed.slice(5).trim()
        if (dataStr === '[DONE]') return
        try {
          yield { type: currentEvent, content: JSON.parse(dataStr) }
        } catch (e) {
          yield { type: currentEvent, content: dataStr }
        }
        currentEvent = 'message'
      }
    }
  }
}

export const getDishEvolution = (dishId) => api.get(`/owner/dishes/${dishId}/evolution`)
export const getDishAnomalies = (params) => api.get('/owner/dishes/anomalies', { params })
export const resolveDishAnomaly = (id, data) =>
  api.put(`/owner/dishes/anomalies/${id}/resolve`, data)
