const assert = require('node:assert/strict')
const fs = require('node:fs')
const path = require('node:path')
const test = require('node:test')
const vm = require('node:vm')

function loadDiningPage(apiMock, wxOverrides = {}) {
  const filename = path.join(__dirname, 'dining.js')
  const code = fs.readFileSync(filename, 'utf8')
  let definition

  const wxMock = {
    showToast() {},
    showLoading() {},
    hideLoading() {},
    getStorageSync() { return false },
    setStorageSync() {},
    getRecorderManager() { return null },
    ...wxOverrides
  }

  const localRequire = (request) => {
    if (request === '../../utils/api') return apiMock
    if (request === '../../config') return { BASE_URL: 'http://127.0.0.1:8080' }
    if (request === '../../utils/customerIdentity') {
      return {
        resolveCustomerIdentity: async () => ({
          openid: 'openid-1',
          unionid: ''
        })
      }
    }
    return require(request)
  }

  vm.runInNewContext(code, {
    Page(config) { definition = config },
    require: localRequire,
    wx: wxMock,
    console: { log() {}, warn() {}, error() {} },
    Promise,
    Number,
    setTimeout,
    clearTimeout
  }, { filename })

  return definition
}

function createPageInstance(definition, initialData) {
  return {
    ...definition,
    data: {
      ...definition.data,
      ...initialData
    },
    setData(updates) {
      Object.assign(this.data, updates)
    }
  }
}

test('checkoutSession posts current session and clears dining state', async () => {
  const calls = []
  const api = {
    async post(path, data) {
      calls.push({ path, data })
      return {
        sessionId: data.sessionId,
        sessionStatus: 'PAID',
        tableId: 12,
        tableStatus: 2
      }
    }
  }
  const page = createPageInstance(loadDiningPage(api), {
    sessionId: 'sess_1',
    openid: 'openid-1',
    result: { openingScript: 'ready' },
    recommendationReady: true,
    hasTags: true,
    accumulatedTags: { peopleCount: '2' }
  })

  await page.checkoutSession()

  assert.equal(calls.length, 1)
  assert.equal(calls[0].path, '/customer/session/checkout')
  assert.equal(calls[0].data.sessionId, 'sess_1')
  assert.equal(calls[0].data.openid, 'openid-1')
  assert.equal(page.data.sessionId, '')
  assert.equal(page.data.result, null)
  assert.equal(page.data.recommendationReady, false)
  assert.equal(page.data.hasTags, false)
  assert.equal(Object.keys(page.data.accumulatedTags).length, 0)
  assert.equal(page.data.checkedOut, true)
})
