const config = require('../config')

function getCachedIdentity() {
  const openid = wx.getStorageSync('customerOpenid')
  if (!openid) return null
  return {
    openid,
    unionid: wx.getStorageSync('customerUnionid') || '',
    guest: openid.indexOf('guest_') === 0
  }
}

function createGuestOpenid() {
  return `guest_${Date.now()}_${Math.floor(Math.random() * 10000)}`
}

function saveIdentity(identity) {
  wx.setStorageSync('customerOpenid', identity.openid)
  if (identity.unionid) {
    wx.setStorageSync('customerUnionid', identity.unionid)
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
      url: config.BASE_URL + '/api/customer/auth/wx-login',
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
            guest: false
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

function resolveCustomerIdentity() {
  const cached = getCachedIdentity()
  if (cached && !cached.guest) {
    return Promise.resolve(cached)
  }
  if (!wx.login) {
    return Promise.resolve(cached || createGuestIdentity())
  }
  return new Promise((resolve) => {
    wx.login({
      success(res) {
        if (!res.code) {
          resolve(cached || createGuestIdentity())
          return
        }
        exchangeCode(res.code)
          .then((identity) => {
            saveIdentity(identity)
            resolve(identity)
          })
          .catch((err) => {
            console.warn('客户微信身份获取失败，使用访客身份:', err)
            resolve(cached || createGuestIdentity())
          })
      },
      fail(err) {
        console.warn('wx.login 失败，使用访客身份:', err)
        resolve(cached || createGuestIdentity())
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
  createGuestOpenid,
  getCustomerProfile,
  saveCustomerProfile,
  isCustomerProfileComplete
}
