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

  let capturedExtractDiningParams = null
  let capturedParseQueryString = null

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

function createPageInstance(definition, initialData = {}) {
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

test('QR Stress Test 1: options is null or undefined or non-object', () => {
  const { extractDiningParams } = loadDiningModule()

  assert.doesNotThrow(() => {
    const r1 = extractDiningParams(undefined)
    assert.deepEqual(r1, { storeId: '', tableId: '' })
  })

  assert.doesNotThrow(() => {
    const r2 = extractDiningParams(null)
    assert.deepEqual(r2, { storeId: '', tableId: '' })
  })

  assert.doesNotThrow(() => {
    const r3 = extractDiningParams('string_instead_of_object')
    assert.deepEqual(r3, { storeId: '', tableId: '' })
  })

  assert.doesNotThrow(() => {
    const r4 = extractDiningParams(12345)
    assert.deepEqual(r4, { storeId: '', tableId: '' })
  })
})

test('QR Stress Test 2: Standard and edge options.q parameters', () => {
  const { extractDiningParams } = loadDiningModule()

  // Standard full URL with storeId & tableId
  assert.deepEqual(
    extractDiningParams({ q: 'https://zncp.local/dining?storeId=10&tableId=20' }),
    { storeId: '10', tableId: '20' }
  )

  // Standard full URL with short aliases s & t
  assert.deepEqual(
    extractDiningParams({ q: 'https://zncp.local/dining?s=5&t=8' }),
    { storeId: '5', tableId: '8' }
  )

  // Standard full URL with snake_case store_id & table_id
  assert.deepEqual(
    extractDiningParams({ q: 'https://zncp.local/dining?store_id=7&table_id=9' }),
    { storeId: '7', tableId: '9' }
  )

  // URL-encoded options.q (as passed by WeChat miniprogram runtime)
  const encodedQ = encodeURIComponent('https://zncp.local/dining?storeId=1&tableId=3')
  assert.deepEqual(
    extractDiningParams({ q: encodedQ }),
    { storeId: '1', tableId: '3' }
  )

  // options.q with multiple query parameters, irregular order
  assert.deepEqual(
    extractDiningParams({ q: 'https://zncp.local/dining?foo=bar&t=99&test=1&s=42' }),
    { storeId: '42', tableId: '99' }
  )

  // Edge case observation: if URL contains trailing hash fragment, dining.js does not strip it
  const withHash = extractDiningParams({ q: 'https://zncp.local/dining?foo=bar&t=99&s=42#some-hash' })
  assert.equal(withHash.tableId, '99')
  assert.equal(withHash.storeId, '42#some-hash')

  // options.q without domain or protocol (just query string)
  assert.deepEqual(
    extractDiningParams({ q: 's=11&t=22' }),
    { storeId: '11', tableId: '22' }
  )

  // options.q with empty query values
  assert.deepEqual(
    extractDiningParams({ q: 'https://zncp.local/dining?storeId=&tableId=' }),
    { storeId: '', tableId: '' }
  )

  // options.q missing tableId
  assert.deepEqual(
    extractDiningParams({ q: 'https://zncp.local/dining?storeId=10' }),
    { storeId: '10', tableId: '' }
  )

  // options.q missing storeId
  assert.deepEqual(
    extractDiningParams({ q: 'https://zncp.local/dining?tableId=20' }),
    { storeId: '', tableId: '20' }
  )
})

test('QR Stress Test 3: Malformed URLs and URI malformed characters in options.q', () => {
  const { extractDiningParams } = loadDiningModule()

  // Malformed percent encoding in options.q itself
  assert.doesNotThrow(() => {
    const res = extractDiningParams({ q: '%E0%A4%A' }) // Invalid UTF-8 percent sequence
    assert.deepEqual(res, { storeId: '', tableId: '' })
  })

  // Malformed percent encoding in query param values
  assert.doesNotThrow(() => {
    const res = extractDiningParams({ q: 'https://zncp.local/dining?storeId=%E0%A4%A&tableId=2' })
    assert.ok(typeof res === 'object')
  })

  // Weird characters and junk strings
  assert.doesNotThrow(() => {
    const res = extractDiningParams({ q: '???&&&=;;://!!!' })
    assert.deepEqual(res, { storeId: '', tableId: '' })
  })
})

test('QR Stress Test 4: options.scene formats (s=1&t=2, storeId=1&tableId=2, underscore 1_2, invalid formats)', () => {
  const { extractDiningParams } = loadDiningModule()

  // Format A: s=1&t=2
  assert.deepEqual(
    extractDiningParams({ scene: 's=1&t=2' }),
    { storeId: '1', tableId: '2' }
  )

  // Format B: storeId=1&tableId=2
  assert.deepEqual(
    extractDiningParams({ scene: 'storeId=3&tableId=4' }),
    { storeId: '3', tableId: '4' }
  )

  // Format C: URL-encoded scene (e.g. s%3D5%26t%3D6)
  assert.deepEqual(
    extractDiningParams({ scene: encodeURIComponent('s=5&t=6') }),
    { storeId: '5', tableId: '6' }
  )

  // Format D: Underscore fallback: "storeId_tableId" -> "7_8"
  assert.deepEqual(
    extractDiningParams({ scene: '7_8' }),
    { storeId: '7', tableId: '8' }
  )

  // Format E: Underscore with non-numeric strings
  assert.deepEqual(
    extractDiningParams({ scene: 'storeA_tableB' }),
    { storeId: 'storeA', tableId: 'tableB' }
  )

  // Format F: Single underscore boundary: "1_"
  assert.deepEqual(
    extractDiningParams({ scene: '1_' }),
    { storeId: '1', tableId: '' }
  )

  // Format G: Empty scene
  assert.deepEqual(
    extractDiningParams({ scene: '' }),
    { storeId: '', tableId: '' }
  )

  // Format H: Malformed URI encoding in scene
  assert.doesNotThrow(() => {
    const res = extractDiningParams({ scene: '%E0%A4%A' })
    assert.deepEqual(res, { storeId: '', tableId: '' })
  })

  // Format I: Invalid random string without separator
  assert.deepEqual(
    extractDiningParams({ scene: 'someRandomStringWithoutParams' }),
    { storeId: '', tableId: '' }
  )
})

test('QR Stress Test 5: Fallback precedence and direct options passing', () => {
  const { extractDiningParams } = loadDiningModule()

  // Direct options take precedence if both provided
  assert.deepEqual(
    extractDiningParams({ storeId: '1', tableId: '2', scene: 's=9&t=99' }),
    { storeId: '1', tableId: '2' }
  )

  // Snake_case direct options
  assert.deepEqual(
    extractDiningParams({ store_id: '15', table_id: '25' }),
    { storeId: '15', tableId: '25' }
  )

  // Number types converted / handled
  assert.deepEqual(
    extractDiningParams({ storeId: 101, tableId: 202 }),
    { storeId: 101, tableId: 202 }
  )
})

test('QR Stress Test 6: onLoad integration with missing vs valid params', async () => {
  const toastCalls = []
  let bindCalled = false

  const { pageDefinition } = loadDiningModule({
    showToast(opts) {
      toastCalls.push(opts)
    }
  })

  // Case 6A: Missing tableId -> should toast '桌码参数缺失' and abort bindTable
  const pageMissing = createPageInstance(pageDefinition)
  pageMissing.bindTable = () => { bindCalled = true }
  await pageMissing.onLoad({ storeId: '1' })
  assert.equal(toastCalls.length, 1)
  assert.equal(toastCalls[0].title, '桌码参数缺失')
  assert.equal(bindCalled, false)

  // Case 6B: Missing storeId -> should toast '桌码参数缺失' and abort
  toastCalls.length = 0
  const pageMissingStore = createPageInstance(pageDefinition)
  pageMissingStore.bindTable = () => { bindCalled = true }
  await pageMissingStore.onLoad({ tableId: '2' })
  assert.equal(toastCalls.length, 1)
  assert.equal(toastCalls[0].title, '桌码参数缺失')
  assert.equal(bindCalled, false)

  // Case 6C: Valid params from scene -> sets data and proceeds to bindTable
  toastCalls.length = 0
  bindCalled = false
  const pageValid = createPageInstance(pageDefinition)
  pageValid.bindTable = () => { bindCalled = true }
  pageValid.initRecorder = () => {}
  await pageValid.onLoad({ scene: 's=1&t=2' })
  assert.equal(toastCalls.length, 0)
  assert.equal(pageValid.data.storeId, '1')
  assert.equal(pageValid.data.tableId, '2')
  assert.equal(bindCalled, true)

  // Case 6D: Completely invalid/malformed options does NOT throw unhandled error
  toastCalls.length = 0
  bindCalled = false
  const pageMalformed = createPageInstance(pageDefinition)
  pageMalformed.bindTable = () => { bindCalled = true }
  await assert.doesNotReject(async () => {
    await pageMalformed.onLoad({ q: '%E0%A4%A' })
  })
  assert.equal(toastCalls.length, 1)
  assert.equal(toastCalls[0].title, '桌码参数缺失')
  assert.equal(bindCalled, false)
})
