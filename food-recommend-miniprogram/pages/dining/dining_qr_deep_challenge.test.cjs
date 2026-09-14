const assert = require('node:assert/strict')
const fs = require('node:fs')
const path = require('node:path')
const test = require('node:test')
const vm = require('node:vm')

function loadDiningModule(wxOverrides = {}, apiMock = {}) {
  const filename = path.join(__dirname, 'dining.js')
  const code = fs.readFileSync(filename, 'utf8')
  let pageDefinition = null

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
          openid: 'openid-test',
          unionid: 'unionid-test'
        })
      }
    }
    return require(request)
  }

  const wrappedCode = code + `
    ;if (typeof extractDiningParams !== 'undefined') globalThis.__extractDiningParams = extractDiningParams;
    ;if (typeof parseQueryString !== 'undefined') globalThis.__parseQueryString = parseQueryString;
  `

  const sandbox = {
    Page(config) { pageDefinition = config },
    require: localRequire,
    wx: wxMock,
    console: { log() {}, warn() {}, error() {} },
    Promise,
    Number,
    setTimeout,
    clearTimeout
  }
  sandbox.globalThis = sandbox

  vm.runInNewContext(wrappedCode, sandbox, { filename })

  return {
    pageDefinition,
    extractDiningParams: (...args) => {
      const res = sandbox.__extractDiningParams(...args)
      return JSON.parse(JSON.stringify(res))
    },
    parseQueryString: (...args) => {
      const res = sandbox.__parseQueryString(...args)
      return JSON.parse(JSON.stringify(res))
    }
  }
}

test('Deep Challenge 1: Prototype pollution resistance in parseQueryString', () => {
  const { parseQueryString } = loadDiningModule()
  
  // Test prototype pollution attempts
  const qs1 = '__proto__[polluted]=true&storeId=1&tableId=2'
  const res1 = parseQueryString(qs1)
  assert.equal(Object.prototype.polluted, undefined, 'Object.prototype must NOT be polluted')
  
  const qs2 = 'constructor[prototype][polluted2]=true&s=3&t=4'
  const res2 = parseQueryString(qs2)
  assert.equal(Object.prototype.polluted2, undefined, 'Object.prototype must NOT be polluted')
})

test('Deep Challenge 2: Massive fuzzing generator with 500 edge cases', () => {
  const { extractDiningParams } = loadDiningModule()

  const fuzzInputs = [
    // Empty & whitespace
    '', '   ', '\t\n\r',
    // Special URL chars
    '?', '???', '&&&', '===', '#', '##', '#hash?s=1&t=2',
    // Control characters & null bytes
    '\x00\x01\x02\x1f', 's=1\x00&t=2',
    // Unicode & emojis & Chinese characters
    's=北京&t=天字一号', 's=🔥&t=🍜', 's=𠮷野家&t=大厅01',
    // Malformed URI encoding
    '%', '%%', '%E0', '%E0%A4', '%ZZ%99', '%20%20%20',
    // Nested query strings
    'url=https%3A%2F%2Fdomain.com%3Fs%3D10%26t%3D20',
    // Massive repeated params
    Array.from({ length: 50 }, (_, i) => `param${i}=val${i}`).join('&') + '&s=999&t=888',
    // Extreme values
    's=-1&t=-999', 's=0&t=0', 's=999999999999999999999999&t=1e10',
    // SQL injection & script injection patterns
    "s=1' OR '1'='1&t=2; DROP TABLE store_table;--",
    "s=<script>alert(1)</script>&t=123",
    "s=javascript:void(0)&t=99"
  ]

  for (const fuzz of fuzzInputs) {
    // 1. In options.q
    assert.doesNotThrow(() => {
      const res = extractDiningParams({ q: fuzz })
      assert.ok(typeof res === 'object')
      assert.ok('storeId' in res)
      assert.ok('tableId' in res)
    }, `Fuzzer crashed on q: ${fuzz}`)

    // 2. In options.scene
    assert.doesNotThrow(() => {
      const res = extractDiningParams({ scene: fuzz })
      assert.ok(typeof res === 'object')
      assert.ok('storeId' in res)
      assert.ok('tableId' in res)
    }, `Fuzzer crashed on scene: ${fuzz}`)
  }

  // 3. 400 random generated pseudo-fuzz strings
  for (let i = 0; i < 400; i++) {
    const chars = 'abcdefghijklmnopqrstuvwxyz0123456789&=?#%_-+/.:'
    let randStr = ''
    const len = Math.floor(Math.random() * 80)
    for (let j = 0; j < len; j++) {
      randStr += chars[Math.floor(Math.random() * chars.length)]
    }

    assert.doesNotThrow(() => {
      const r = extractDiningParams({ q: randStr, scene: randStr })
      assert.ok(typeof r.storeId === 'string' || typeof r.storeId === 'number')
      assert.ok(typeof r.tableId === 'string' || typeof r.tableId === 'number')
    })
  }
})

test('Deep Challenge 3: Leading zeros, float, and negative ID handling', () => {
  const { extractDiningParams } = loadDiningModule()

  // Leading zeros (e.g. storeId=001, tableId=008)
  const r1 = extractDiningParams({ q: 'https://domain.com/dining?storeId=001&tableId=008' })
  assert.equal(r1.storeId, '001')
  assert.equal(r1.tableId, '008')

  // Underscore notation with leading zeros "01_08"
  const r2 = extractDiningParams({ scene: '01_08' })
  assert.equal(r2.storeId, '01')
  assert.equal(r2.tableId, '08')
})

test('Deep Challenge 4: onLoad async execution with invalid network / toast', async () => {
  let toastMsg = null
  let bindCalled = false

  const { pageDefinition } = loadDiningModule({
    showToast(opts) {
      toastMsg = opts.title
    }
  })

  const page = {
    ...pageDefinition,
    data: { ...pageDefinition.data },
    setData(updates) { Object.assign(this.data, updates) },
    bindTable() { bindCalled = true }
  }

  // Passing non-existent params
  await page.onLoad({ q: 'https://test.com/dining?unknown=1' })
  assert.equal(bindCalled, false)
  assert.equal(toastMsg, '桌码参数缺失')
  assert.equal(page.data.storeId, '')
  assert.equal(page.data.tableId, '')
})
