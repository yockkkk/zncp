/**
 * 网络请求封装
 *
 * SEC-1：/api/customer/** 在服务端已要求 authenticated，顾客身份以绑定 openid 的 JWT 为准。
 * 因此顾客接口使用独立的顾客令牌（customerToken），员工接口继续使用员工令牌（token），
 * 二者分开存储，互不覆盖。
 */
const auth = require('./auth')
const customerIdentity = require('./customerIdentity')

const config = require('../config')

function getBase() {
  const root = typeof config.getBaseUrl === 'function' ? config.getBaseUrl() : config.BASE_URL
  return root.replace(/\/+$/, '') + '/api'
}

function normalizePath(path) {
  return path.startsWith('/') ? path : ('/' + path)
}

function isCustomerPath(cleanPath) {
  return cleanPath.indexOf('/customer/') === 0
}

/**
 * 给错误对象附加业务码（如 429 限流），供调用方按错误类型分支处理。
 * 仅新增附加属性，不改变既有 err.message 用法，向后兼容。
 */
function withCode(err, code) {
  if (code !== undefined && code !== null) {
    err.code = code
  }
  return err
}

function getCustomerToken() {
  return typeof customerIdentity.getCustomerToken === 'function'
    ? (customerIdentity.getCustomerToken() || '')
    : ''
}

/**
 * 顾客接口访问前确保本地已有顾客令牌；缺失时先完成一次身份解析（含访客兜底）。
 */
function ensureCustomerToken() {
  if (getCustomerToken()) {
    return Promise.resolve(null)
  }
  if (typeof customerIdentity.resolveCustomerIdentity !== 'function') {
    return Promise.resolve(null)
  }
  return Promise.resolve(customerIdentity.resolveCustomerIdentity()).catch(() => null)
}

function send(method, cleanPath, data) {
  return new Promise((resolve, reject) => {
    const header = {
      'Content-Type': 'application/json',
      'Bypass-Tunnel-Reminder': 'true'
    }

    let token = auth.getToken()
    if (isCustomerPath(cleanPath)) {
      const customerToken = getCustomerToken()
      if (customerToken) {
        token = customerToken
      }
    }
    if (token) {
      header['Authorization'] = 'Bearer ' + token
    }

    wx.request({
      url: getBase() + cleanPath,
      method,
      data,
      header,
      timeout: 180000, // 3 分钟，适配 LLM 调用
      success(res) {
        if (res.statusCode === 401) {
          if (isCustomerPath(cleanPath)) {
            wx.removeStorageSync('customerToken')
          } else {
            wx.removeStorageSync('token')
            wx.redirectTo({ url: '/pages/index/index' })
          }
          reject(new Error('登录已过期'))
          return
        }
        if (res.statusCode === 403) {
          reject(withCode(new Error('权限不足'), 403))
          return
        }
        if (res.data.code === 200) {
          resolve(res.data.data)
        } else {
          // 透传后端业务码（如 429 限流），调用方据此区分错误类型
          reject(withCode(new Error(res.data.message || '请求失败'), res.data.code))
        }
      },
      fail(err) {
        reject(new Error('网络错误: ' + (err.errMsg || '未知')))
      }
    })
  })
}

// eslint-disable-next-line no-unused-vars
function request(method, path, data, options = {}) {
  const cleanPath = normalizePath(path)
  const prepare = isCustomerPath(cleanPath) ? ensureCustomerToken() : Promise.resolve(null)
  return prepare.then(() => send(method, cleanPath, data))
}

module.exports = {
  get BASE() {
    return getBase()
  },
  getBase,
  get: (path) => request('GET', path),
  post: (path, data, options) => request('POST', path, data, options),
  put: (path, data) => request('PUT', path, data),
  delete: (path) => request('DELETE', path)
}
