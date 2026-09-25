import api from './client'

/**
 * 顾客端接口契约（统一在此定义，页面只调用函数，不散写路径）。
 * 路径与小程序 `pages/dining`、`order-history`、`review` 中的调用一一对应。
 * 响应已由 client.js 解包为 data，故这里直接返回业务数据。
 */

/* ===== 会话与桌台 ===== */

export const getActiveSession = (openid, storeId) =>
  api.get('/customer/session/active', { params: { openid, storeId } })

export const getStoreTables = (storeId) => api.get('/customer/tables', { params: { storeId } })

export const bindTable = (payload) => api.post('/customer/session/bind', payload)

export const cancelEmptySession = (payload) =>
  api.post('/customer/session/cancel-empty', payload)

export const getSessionStatus = (sessionId, openid) =>
  api.get('/customer/session/status', { params: { sessionId, openid } })

/* ===== 菜单与偏好 ===== */

export const getSessionDishes = (storeId) =>
  api.get('/customer/session/dishes', { params: { storeId } })

export const submitVoiceText = (payload) => api.post('/customer/session/voice-text', payload)

export const updateTags = (payload) => api.post('/customer/session/tags/update', payload)

export const resetTags = (payload) => api.post('/customer/session/tags/reset', payload)

/* ===== 推荐与下单 ===== */

export const triggerRecommend = (payload) =>
  api.post('/customer/session/recommend/trigger', payload)

export const submitOrder = (payload) => api.post('/customer/session/order/submit', payload)

export const checkout = (payload) => api.post('/customer/session/checkout', payload)

/* ===== Copilot ===== */

export const copilotChat = (payload) => api.post('/customer/copilot/chat', payload)

export const requestDishReturn = (payload) =>
  api.post('/customer/copilot/dish-return-request', payload)

export const cancelService = (payload) => api.post('/customer/copilot/service/cancel', payload)

/* ===== 消费记录与评价 ===== */

export const getOrderHistory = (openid, storeId) =>
  api.get('/customer/orders/history', { params: { openid, storeId } })

export const submitReview = (payload) => api.post('/customer/session/review', payload)

export const getSessionReviews = (orderId, openid) =>
  api.get('/customer/session/reviews', { params: { orderId, openid } })

/**
 * 历史订单还款。
 *
 * 小程序按"有无 sessionId"**严格二选一**（order-history.js:308-312）：
 * 有会话 ID → 会话维度 /customer/session/{sessionId}/repay；否则 → 订单维度 /customer/order/{orderId}/repay。
 *
 * 不能拿另一个维度的 ID 兜底重试：会话表与订单表各自自增，把订单 ID 打到 session 维度接口
 * 撞号时，可能把一个无关会话置为已结账（资金相关写操作）。因此这里不做降级重试。
 */
export async function repayOrder({ sessionId, orderId }, payload) {
  if (sessionId) {
    return api.post(`/customer/session/${encodeURIComponent(sessionId)}/repay`, payload)
  }
  return api.post(`/customer/order/${encodeURIComponent(orderId)}/repay`, payload)
}
