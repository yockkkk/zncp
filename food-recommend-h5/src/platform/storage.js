/**
 * 存储封装。
 *
 * 键名与小程序完全一致（便于与小程序状态对齐、便于排查），但提供按类型区分的显式访问器：
 * 小程序 `wx.setStorageSync` 能直接存对象，而 localStorage 只能存字符串，
 * 若统一"存时 JSON 序列化、读时尝试解析"，遇到历史上被显式 `JSON.stringify` 过的
 * `user` 键就会二次解析出错。因此这里对每个已知键给出明确的读写语义。
 */

const PREFIX = 'h5:'

function fullKey(key) {
  return PREFIX + key
}

/** 通用 JSON 读写（用于页面级键，如 reviewed_order_{id}） */
export function getJSON(key, fallback = null) {
  if (typeof localStorage === 'undefined') return fallback
  const raw = localStorage.getItem(fullKey(key))
  if (raw === null) return fallback
  try {
    return JSON.parse(raw)
  } catch (e) {
    console.warn('[storage] JSON 解析失败:', key, e)
    return fallback
  }
}

export function setJSON(key, value) {
  if (typeof localStorage === 'undefined') return
  try {
    localStorage.setItem(fullKey(key), JSON.stringify(value))
  } catch (e) {
    console.warn('[storage] 写入失败:', key, e)
  }
}

export function getString(key, fallback = '') {
  if (typeof localStorage === 'undefined') return fallback
  const raw = localStorage.getItem(fullKey(key))
  return raw === null ? fallback : raw
}

export function setString(key, value) {
  if (typeof localStorage === 'undefined') return
  try {
    localStorage.setItem(fullKey(key), String(value == null ? '' : value))
  } catch (e) {
    console.warn('[storage] 写入失败:', key, e)
  }
}

export function remove(key) {
  if (typeof localStorage === 'undefined') return
  localStorage.removeItem(fullKey(key))
}

export function clearAll() {
  const keys = []
  for (let i = 0; i < localStorage.length; i += 1) {
    const k = localStorage.key(i)
    if (k && k.startsWith(PREFIX)) keys.push(k)
  }
  keys.forEach((k) => localStorage.removeItem(k))
}

/* ===== 员工令牌（对应小程序 'token' / 'user'）===== */

export const getStaffToken = () => getString('token')
export const setStaffToken = (v) => setString('token', v)
export const getStaffUser = () => getJSON('user')
export const setStaffUser = (v) => setJSON('user', v)

/* ===== 顾客身份（对应小程序 'customerToken' / 'customerOpenid' / 'customerUnionid'）===== */

export const getCustomerToken = () => getString('customerToken')
export const setCustomerToken = (v) => setString('customerToken', v)
export const getCustomerOpenid = () => getString('customerOpenid')
export const setCustomerOpenid = (v) => {
  setString('customerOpenid', v)
  if (v && typeof v === 'string' && v.startsWith('guest_')) {
    try {
      setString('persistent_guest_id', v)
    } catch (_e) {}
  }
}
export const getCustomerUnionid = () => getString('customerUnionid')
export const setCustomerUnionid = (v) => setString('customerUnionid', v)
export const getCustomerUser = () => getJSON('customerUser')
export const setCustomerUser = (v) => setJSON('customerUser', v)

/* ===== 顾客留资（对应小程序 'customer_profile'）===== */

export const getCustomerProfile = () => getJSON('customer_profile')
export const setCustomerProfile = (v) => setJSON('customer_profile', v)
