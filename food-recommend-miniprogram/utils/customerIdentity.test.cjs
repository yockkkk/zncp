const assert = require('node:assert/strict')
const fs = require('node:fs')
const path = require('node:path')
const test = require('node:test')
const vm = require('node:vm')

function loadCustomerIdentity(wxMock) {
  const filename = path.join(__dirname, 'customerIdentity.js')
  const module = { exports: {} }
  const code = fs.readFileSync(filename, 'utf8')
  const localRequire = (request) => {
    if (request === '../config') {
      return { BASE_URL: 'http://127.0.0.1:8080' }
    }
    return require(request)
  }
  const quietConsole = {
    log() {},
    warn() {},
    error() {}
  }
  vm.runInNewContext(code, {
    module,
    exports: module.exports,
    require: localRequire,
    wx: wxMock,
    Date,
    Math,
    console: quietConsole,
    Promise,
    setTimeout,
    clearTimeout
  }, { filename })
  return module.exports
}

test('resolveCustomerIdentity returns cached customer identity when token still valid', async () => {
  const wxMock = {
    getStorageSync(key) {
      if (key === 'customerOpenid') return 'openid-cached'
      if (key === 'customerToken') return 'jwt-cached'
      return ''
    },
    login() {
      throw new Error('wx.login should not be called')
    }
  }
  const identity = loadCustomerIdentity(wxMock)

  const result = await identity.resolveCustomerIdentity()

  assert.equal(result.openid, 'openid-cached')
  assert.equal(result.token, 'jwt-cached')
  assert.equal(result.guest, false)
})

test('resolveCustomerIdentity refreshes token when cache holds openid but no token', async () => {
  const stored = { customerOpenid: 'openid-cached-no-token' }
  const requests = []
  const wxMock = {
    getStorageSync(key) {
      return stored[key]
    },
    setStorageSync(key, value) {
      stored[key] = value
    },
    login({ success }) {
      success({ code: 'wx-code-refresh' })
    },
    request(options) {
      requests.push(options)
      options.success({
        data: {
          code: 200,
          data: { openid: 'openid-cached-no-token', token: 'jwt-refreshed' }
        }
      })
    }
  }
  const identity = loadCustomerIdentity(wxMock)

  const result = await identity.resolveCustomerIdentity()

  assert.equal(requests[0].url, 'http://127.0.0.1:8080/api/customer/auth/wx-login')
  assert.equal(result.token, 'jwt-refreshed')
  assert.equal(stored.customerToken, 'jwt-refreshed')
  assert.equal(identity.getCustomerToken(), 'jwt-refreshed')
})

test('resolveCustomerIdentity exchanges wx code for customer openid', async () => {
  const stored = {}
  const requests = []
  const wxMock = {
    getStorageSync(key) {
      return stored[key]
    },
    setStorageSync(key, value) {
      stored[key] = value
    },
    login({ success }) {
      success({ code: 'wx-code-1' })
    },
    request(options) {
      requests.push(options)
      options.success({
        data: {
          code: 200,
          data: {
            openid: 'openid-real',
            unionid: 'union-real',
            token: 'jwt-real'
          }
        }
      })
    }
  }
  const identity = loadCustomerIdentity(wxMock)

  const result = await identity.resolveCustomerIdentity()

  assert.equal(requests[0].url, 'http://127.0.0.1:8080/api/customer/auth/wx-login')
  assert.equal(requests[0].data.code, 'wx-code-1')
  assert.equal(result.openid, 'openid-real')
  assert.equal(result.unionid, 'union-real')
  assert.equal(result.token, 'jwt-real')
  assert.equal(result.guest, false)
  assert.equal(stored.customerOpenid, 'openid-real')
  assert.equal(stored.customerUnionid, 'union-real')
  assert.equal(stored.customerToken, 'jwt-real')
})

test('resolveCustomerIdentity falls back to guest openid when wx login fails', async () => {
  const stored = {}
  const wxMock = {
    getStorageSync(key) {
      return stored[key]
    },
    setStorageSync(key, value) {
      stored[key] = value
    },
    login({ fail }) {
      fail(new Error('wx login unavailable'))
    }
  }
  const identity = loadCustomerIdentity(wxMock)

  const result = await identity.resolveCustomerIdentity()

  assert.equal(result.guest, true)
  assert.match(result.openid, /^guest_/)
  assert.equal(stored.customerOpenid, result.openid)
})

test('resolveCustomerIdentity issues guest token via guest-login when wx login fails', async () => {
  const stored = {}
  const requests = []
  const wxMock = {
    getStorageSync(key) {
      return stored[key]
    },
    setStorageSync(key, value) {
      stored[key] = value
    },
    login({ fail }) {
      fail(new Error('wx login unavailable'))
    },
    request(options) {
      requests.push(options)
      options.success({
        data: { code: 200, data: { openid: 'guest_server_issued', token: 'jwt-guest' } }
      })
    }
  }
  const identity = loadCustomerIdentity(wxMock)

  const result = await identity.resolveCustomerIdentity()

  assert.equal(requests[0].url, 'http://127.0.0.1:8080/api/customer/auth/guest-login')
  assert.match(requests[0].data.openid, /^guest_/)
  assert.equal(result.guest, true)
  assert.equal(result.token, 'jwt-guest')
  assert.equal(stored.customerToken, 'jwt-guest')
})

test('getCustomerProfile, saveCustomerProfile, and isCustomerProfileComplete work correctly', () => {
  const stored = {}
  const wxMock = {
    getStorageSync(key) {
      return stored[key]
    },
    setStorageSync(key, value) {
      stored[key] = value
    }
  }
  const identity = loadCustomerIdentity(wxMock)

  assert.equal(identity.getCustomerProfile(), null)
  assert.equal(identity.isCustomerProfileComplete(), false)

  identity.saveCustomerProfile({ name: '张先生', phone: '13800138000', dinerCount: 2 })
  const profile = identity.getCustomerProfile()
  assert.equal(profile.name, '张先生')
  assert.equal(profile.phone, '13800138000')
  assert.equal(profile.dinerCount, 2)
  assert.equal(identity.isCustomerProfileComplete(profile), true)
  assert.equal(identity.isCustomerProfileComplete(), true)

  // invalid phone
  identity.saveCustomerProfile({ phone: '12345' })
  assert.equal(identity.isCustomerProfileComplete(), false)
})

