import api from './client'

/** 员工（服务员/管理员）账号密码登录。对应小程序 auth.loginWithPassword */
export const staffLogin = (username, password) => api.post('/auth/login', { username, password })

/**
 * 顾客访客登录。对应小程序 customerIdentity 的 guest-login 兜底通道。
 * 必须传入本地持久化的 openid：后端会为它签发顾客 JWT，从而让会话跨刷新可恢复。
 */
export const customerGuestLogin = (openid) => api.post('/customer/auth/guest-login', { openid })
