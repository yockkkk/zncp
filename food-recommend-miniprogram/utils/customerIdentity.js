const config = require('../config')

// 顾客 JWT 与员工登录令牌（'token'）分开存储，避免同一台设备上顾客与服务员登录互相覆盖。
// /api/customer/** 已要求 authenticated（SEC-1），请求须携带该令牌。
const CUSTOMER_TOKEN_KEY = 'customerToken'

function getApiUrl(path) {
  const base = typeof config.getBaseUrl === 'function' ? config.getBaseUrl() : config.BASE_URL
  return (base || '').replace(/\/+$/, '') + path
}

function getCachedIdentity() {
  const openid = wx.getStorageSync('customerOpenid')
  if (!openid) return null
  return {
    openid,
    unionid: wx.getStorageSync('customerUnionid') || '',
    token: wx.getStorageSync(CUSTOMER_TOKEN_KEY) || '',
    guest: openid.indexOf('guest_') === 0
  }
}

function getCustomerToken() {
  return wx.getStorageSync(CUSTOMER_TOKEN_KEY) || ''
}

function createGuestOpenid() {
  try {
    const existing = wx.getStorageSync('persistent_guest_id')
    if (existing && existing.indexOf('guest_') === 0) {
      return existing
    }
  } catch (e) {}
  const newId = `guest_${Date.now()}_${Math.floor(Math.random() * 10000)}`
  try {
    wx.setStorageSync('persistent_guest_id', newId)
  } catch (e) {}
  return newId
}

function saveIdentity(identity) {
  wx.setStorageSync('customerOpenid', identity.openid)
  if (identity.openid && identity.openid.indexOf('guest_') === 0) {
    try {
      wx.setStorageSync('persistent_guest_id', identity.openid)
    } catch (e) {}
  }
  if (identity.unionid) {
    wx.setStorageSync('customerUnionid', identity.unionid)
  }
  if (identity.token) {
    wx.setStorageSync(CUSTOMER_TOKEN_KEY, identity.token)
  }
}

function createGuestIdentity() {
  const identity = {
    openid: createGuestOpenid(),
    unionid: '',
    guest: true
  }
  saveIdentity(identity)
  return identity
}

function exchangeCode(code) {
  return new Promise((resolve, reject) => {
    wx.request({
      url: getApiUrl('/api/customer/auth/wx-login'),
      method: 'POST',
      data: { code },
      header: {
        'Content-Type': 'application/json',
        'Bypass-Tunnel-Reminder': 'true'
      },
      timeout: 15000,
      success(res) {
        if (res.data && res.data.code === 200 && res.data.data && res.data.data.openid) {
          resolve({
            openid: res.data.data.openid,
            unionid: res.data.data.unionid || '',
            guest: false,
            token: res.data.data.token || ''
          })
          return
        }
        reject(new Error((res.data && res.data.message) || '客户微信登录失败'))
      },
      fail(err) {
        reject(new Error((err && err.errMsg) || '客户微信登录请求失败'))
      }
    })
  })
}

/**
 * 向服务端申领访客顾客令牌（SEC-1 兜底）。请求能力不可用或失败时静默降级为纯本地身份。
 */
function fetchGuestToken(openid) {
  return new Promise((resolve) => {
    if (typeof wx.request !== 'function') {
      resolve(null)
      return
    }
    wx.request({
      url: getApiUrl('/api/customer/auth/guest-login'),
      method: 'POST',
      data: { openid: openid || '' },
      header: {
        'Content-Type': 'application/json',
        'Bypass-Tunnel-Reminder': 'true'
      },
      timeout: 15000,
      success(res) {
        const data = res && res.data && res.data.code === 200 ? res.data.data : null
        if (data && data.openid) {
          resolve({ openid: data.openid, unionid: '', guest: true, token: data.token || '' })
        } else {
          resolve(null)
        }
      },
      fail() {
        resolve(null)
      }
    })
  })
}

function resolveGuestIdentity(cached) {
  const base = cached && cached.guest ? cached : createGuestIdentity()
  return fetchGuestToken(base.openid).then((issued) => {
    if (!issued) {
      return base
    }
    saveIdentity(issued)
    return issued
  })
}

function resolveCustomerIdentity() {
  const cached = getCachedIdentity()
  if (cached && !cached.guest && cached.token) {
    return Promise.resolve(cached)
  }
  if (cached && !cached.guest && !cached.token && !wx.login) {
    // 无 wx.login 能力且无法刷新令牌时保留既有真实身份，避免误降级为访客
    return Promise.resolve(cached)
  }
  if (!wx.login) {
    return resolveGuestIdentity(cached)
  }
  return new Promise((resolve) => {
    wx.login({
      success(res) {
        if (!res.code) {
          resolveGuestIdentity(cached).then(resolve)
          return
        }
        exchangeCode(res.code)
          .then((identity) => {
            saveIdentity(identity)
            resolve(identity)
          })
          .catch((err) => {
            console.warn('客户微信身份获取失败，使用访客身份:', err)
            resolveGuestIdentity(cached).then(resolve)
          })
      },
      fail(err) {
        console.warn('wx.login 失败，使用访客身份:', err)
        resolveGuestIdentity(cached).then(resolve)
      }
    })
  })
}

const CUSTOMER_PROFILE_KEY = 'customer_profile'

function getCustomerProfile() {
  try {
    const profile = wx.getStorageSync(CUSTOMER_PROFILE_KEY)
    if (profile && typeof profile === 'object') {
      return profile
    }
  } catch (e) {
    console.warn('获取顾客留资信息失败:', e)
  }
  return null
}

function saveCustomerProfile(profile) {
  if (!profile) return null
  try {
    const current = getCustomerProfile() || {}
    const merged = { ...current, ...profile }
    wx.setStorageSync(CUSTOMER_PROFILE_KEY, merged)
    return merged
  } catch (e) {
    console.warn('保存顾客留资信息失败:', e)
    return profile
  }
}

function isCustomerProfileComplete(profile) {
  const p = profile || getCustomerProfile()
  if (!p) return false
  const hasName = typeof p.name === 'string' && p.name.trim().length > 0
  const hasPhone = typeof p.phone === 'string' && /^1[3-9]\d{9}$/.test(p.phone.trim())
  return Boolean(hasName && hasPhone)
}

module.exports = {
  resolveCustomerIdentity,
  getCustomerToken,
  createGuestOpenid,
  getCustomerProfile,
  saveCustomerProfile,
  isCustomerProfileComplete
}
