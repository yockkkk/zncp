/**
 * 访客顾客身份。
 *
 * 小程序顾客走 `wx.login` → `/api/customer/auth/wx-login {code}` 换取绑定 openid 的令牌；
 * 浏览器没有 `wx.login`，也没有 code，因此走后端已提供的访客通道
 * `POST /api/customer/auth/guest-login {openid}`（`CustomerAuthServiceImpl.guestLogin`）。
 *
 * 关键约束：**openid 必须本地持久化并复用**。
 * 后端正则 `^guest_[A-Za-z0-9_]{1,57}$`（`CustomerAuthServiceImpl:85`）允许传入自定义
 * guest openid；若传空值，后端会随机生成一个新 openid —— 那样每次刷新都会换一个身份，
 * `/customer/session/active?openid=` 的会话恢复会失效。因此这里生成的 openid 会落 localStorage。
 */

import { getString, setString } from './storage.js'

/** 与后端 `GUEST_OPENID_PATTERN` 完全一致 */
export const GUEST_OPENID_RE = /^guest_[A-Za-z0-9_]{1,57}$/

/** 生成访客 openid，格式与小程序 customerIdentity.createGuestOpenid 一致并持久化 */
export function createGuestOpenid() {
  try {
    const existing = getString('persistent_guest_id')
    if (existing && existing.indexOf('guest_') === 0) {
      return existing
    }
  } catch (_e) {}
  const newId = `guest_${Date.now()}_${Math.floor(Math.random() * 10000)}`
  try {
    setString('persistent_guest_id', newId)
  } catch (_e) {}
  return newId
}

export function isValidGuestOpenid(openid) {
  return typeof openid === 'string' && GUEST_OPENID_RE.test(openid.trim())
}
