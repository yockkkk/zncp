import api from './client'

/**
 * 服务员端接口契约（统一在此定义）。
 * 对应小程序 `pages/index`、`voice-recommend`、`history`、`profile` 的调用。
 * 语音上传相关（multipart）也在此，页面拿到 Blob 后调用。
 */

/* ===== 订单 ===== */

export const getWaiterOrders = (params) => api.get('/waiter/orders', { params })

export const updateOrderStatus = (orderId, status) =>
  api.put(`/waiter/orders/${orderId}/status`, { status })

/* ===== 桌台 ===== */

/** 服务员视角桌台；小程序在失败时回落到管理员接口（index.js:472） */
export async function getWaiterTables(storeId) {
  try {
    return await api.get('/waiter/tables', { params: { storeId } })
  } catch (error) {
    return api.get('/owner/tables', { params: { storeId } })
  }
}

export const cleanTable = (tableId) => api.post(`/waiter/tables/${tableId}/clean`)

export const abnormalClearTable = (tableId, payload) =>
  api.post(`/waiter/tables/${tableId}/abnormal-clear`, payload)

/* ===== Copilot ===== */

export const waiterCopilotCommand = (payload) => api.post('/waiter/copilot/command', payload)

/* ===== 个人中心 ===== */

export const getWaiterRevenue = () => api.get('/waiter/revenue')

export const updateWaiterProfile = (payload) => api.put('/waiter/profile', payload)

export const getCustomerProfileByPhone = (phone) =>
  api.get('/waiter/customer/profile', { params: { phone } })

/* ===== 代客语音点餐 ===== */

export const previewVoiceTags = (voiceText) =>
  api.post('/waiter/recommend/voice/preview', { voiceText })

export const submitWaiterFeedback = (recordId, payload) =>
  api.post(`/waiter/feedback/${recordId}`, payload)
