const assert = require('node:assert/strict')
const fs = require('node:fs')
const path = require('node:path')
const test = require('node:test')
const vm = require('node:vm')

const TABLE_NUM_MAP = {
  1: 'A01', 2: 'A02', 3: 'A03', 4: 'A04', 5: 'A05', 6: 'A06',
  7: 'V01', 8: 'V02', 9: 'V03', 10: 'V04'
}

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
    removeStorageSync() {},
    showModal({ success }) { if (success) success({ confirm: true }) },
    showActionSheet({ success }) { if (success) success({ tapIndex: 0 }) },
    scanCode({ success }) { if (success) success({ result: 'V02' }) },
    reLaunch() {},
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
        }),
        getCustomerProfile: () => ({ name: '测试顾客', phone: '13800138000', dinerCount: 2 }),
        saveCustomerProfile: (p) => p,
        isCustomerProfileComplete: (p) => Boolean(p && p.name && p.phone)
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
    String,
    Math,
    setTimeout,
    clearTimeout,
    setInterval() { return 1 },
    clearInterval() {}
  }, { filename })

  return definition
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

function createDefaultApi(apiCalls = []) {
  return {
    async post(path, data) {
      apiCalls.push({ method: 'POST', path, data })
      if (path === '/customer/session/bind') {
        const tableNum = TABLE_NUM_MAP[data.tableId] || ('#' + data.tableId)
        return {
          sessionId: 'sess_table_' + data.tableId,
          tableNumber: tableNum,
          memberCount: 1,
          accumulatedTags: {}
        }
      }
      return {}
    },
    async get(path) {
      apiCalls.push({ method: 'GET', path })
      if (path.includes('/customer/session/dishes')) {
        return [
          { category: '全部', count: 154, dishes: Array.from({ length: 154 }, (_, i) => ({ id: i + 1, name: '菜品' + (i + 1), price: 20 })) }
        ]
      }
      if (path.includes('/customer/session/status')) {
        return {
          orders: [],
          currentDiningStage: 'ORDERING',
          currentDiningStageDesc: '选菜中',
          grandTotalQuantity: 0,
          grandTotalAmount: 0
        }
      }
      return null
    }
  }
}

// =========================================================================
// 1. ADV-R1: Parameterless Entry Under Extreme & Edge Conditions
// =========================================================================

test('[ADV-R1-01] onLoad with undefined, null, and empty object options triggers fallback table picker without crash', async () => {
  const edgeOptions = [undefined, null, {}, { storeId: '', tableId: '' }]

  for (const opt of edgeOptions) {
    let toastCalled = false
    let toastTitle = ''
    const storage = {}
    const wxOverrides = {
      showToast(opts) {
        toastCalled = true
        toastTitle = opts?.title
      },
      getStorageSync(k) { return storage[k] || false },
      setStorageSync(k, v) { storage[k] = v }
    }
    const apiCalls = []
    const api = createDefaultApi(apiCalls)
    const page = createPageInstance(loadDiningPage(api, wxOverrides))

    await page.onLoad(opt)

    assert.equal(page.data.tablePickerVisible, true, `opt=${JSON.stringify(opt)} should make tablePickerVisible true`)
    assert.equal(page.data.storeId, '1', `opt=${JSON.stringify(opt)} should default storeId to '1'`)
    assert.equal(page.data.presetTables.length, 10, 'presetTables must have exactly 10 tables')
    assert.equal(toastCalled, false, `No error toast should be shown for opt=${JSON.stringify(opt)}, but got: ${toastTitle}`)
    assert.ok(page.data.categories.length > 0, 'Menu dishes should be preloaded for preview')
  }
})

test('[ADV-R1-02] onLoad with corrupted options (string, number, array, undefined fields)', async () => {
  const malformedOptions = [
    'invalid_string_option',
    12345,
    ['array', 'option'],
    { storeId: undefined, tableId: undefined },
    { storeId: null, tableId: null },
    { store_id: '', table_id: '' }
  ]

  for (const opt of malformedOptions) {
    const apiCalls = []
    const api = createDefaultApi(apiCalls)
    const page = createPageInstance(loadDiningPage(api))

    // Must not throw or crash
    await page.onLoad(opt)
    assert.equal(page.data.tablePickerVisible, true, `Malformed opt=${JSON.stringify(opt)} should open fallback table picker`)
    assert.equal(page.data.storeId, '1')
  }
})

test('[ADV-R1-03] Conflicting session storage vs URL query parameter precedence', async () => {
  // Scenario A: Storage has valid cached session { storeId: '1', tableId: '7', tableNumber: 'V01' }, query options is empty {}
  {
    const storage = {
      active_dining_session: { storeId: '1', tableId: '7', tableNumber: 'V01' }
    }
    const wxOverrides = {
      getStorageSync(k) { return storage[k] || false },
      setStorageSync(k, v) { storage[k] = v }
    }
    const apiCalls = []
    const api = createDefaultApi(apiCalls)
    const page = createPageInstance(loadDiningPage(api, wxOverrides))

    await page.onLoad({})
    assert.equal(page.data.tablePickerVisible, false, 'Valid cached session should NOT open table picker')
    assert.equal(page.data.storeId, '1')
    assert.equal(page.data.tableId, '7')
    assert.equal(page.data.tableNumber, 'V01')
    assert.equal(page.data.sessionId, 'sess_table_7')
  }

  // Scenario B: Storage has corrupted/incomplete cached session { storeId: '', tableId: null }, query options is empty {}
  {
    const storage = {
      active_dining_session: { storeId: '', tableId: null }
    }
    const wxOverrides = {
      getStorageSync(k) { return storage[k] || false },
      setStorageSync(k, v) { storage[k] = v }
    }
    const api = createDefaultApi([])
    const page = createPageInstance(loadDiningPage(api, wxOverrides))

    await page.onLoad({})
    assert.equal(page.data.tablePickerVisible, true, 'Corrupted cache should trigger fallback table picker')
    assert.equal(page.data.storeId, '1')
  }

  // Scenario C: Storage has cached table 1 (A01), but URL query explicitly provides table 8 (V02)
  {
    const storage = {
      active_dining_session: { storeId: '1', tableId: '1', tableNumber: 'A01' }
    }
    const wxOverrides = {
      getStorageSync(k) { return storage[k] || false },
      setStorageSync(k, v) { storage[k] = v }
    }
    const apiCalls = []
    const api = createDefaultApi(apiCalls)
    const page = createPageInstance(loadDiningPage(api, wxOverrides))

    await page.onLoad({ storeId: '1', tableId: '8' })
    assert.equal(page.data.tablePickerVisible, false)
    assert.equal(page.data.tableId, '8', 'Explicit query options must override conflicting cached session')
    assert.equal(page.data.tableNumber, 'V02')
    assert.equal(storage.active_dining_session.tableId, '8', 'Storage must be updated with new table')
  }
})

test('[ADV-R1-04] selectPresetTable handles boundary tables and malformed event targets', async () => {
  const boundaryPresetTables = [
    { id: 1, tableNumber: 'A01', name: 'A01 (大厅四人桌)' },
    { id: 6, tableNumber: 'A06', name: 'A06 (大厅二人桌)' },
    { id: 7, tableNumber: 'V01', name: 'V01 (VIP包厢)' },
    { id: 8, tableNumber: 'V02', name: 'V02 (VIP包厢)' },
    { id: 9, tableNumber: 'V03', name: 'V03 (VIP包厢)' },
    { id: 10, tableNumber: 'V04', name: 'V04 (VIP包厢)' }
  ]

  for (const tbl of boundaryPresetTables) {
    const storage = {}
    const wxOverrides = {
      getStorageSync(k) { return storage[k] || false },
      setStorageSync(k, v) { storage[k] = v }
    }
    const apiCalls = []
    const api = createDefaultApi(apiCalls)
    const page = createPageInstance(loadDiningPage(api, wxOverrides), {
      storeId: '1',
      tablePickerVisible: true
    })

    await page.selectPresetTable({ currentTarget: { dataset: { table: tbl } } })

    assert.equal(page.data.tablePickerVisible, false, 'Picker must close on selection')
    assert.equal(page.data.tableId, String(tbl.id))
    assert.equal(page.data.tableNumber, tbl.tableNumber)
    assert.equal(page.data.storeId, '1')
    assert.equal(storage.active_dining_session.tableId, String(tbl.id))
    assert.equal(storage.active_dining_session.tableNumber, tbl.tableNumber)

    const bindCall = apiCalls.find(c => c.path === '/customer/session/bind')
    assert.ok(bindCall, 'bindTable must be called')
    assert.equal(bindCall.data.tableId, tbl.id)
    assert.equal(bindCall.data.storeId, 1)
  }

  // Malformed event payloads should gracefully no-op without throwing
  const malformedEvents = [
    {},
    { currentTarget: {} },
    { currentTarget: { dataset: {} } },
    { currentTarget: { dataset: { table: null } } },
    { currentTarget: { dataset: { table: {} } } }
  ]

  for (const badEvt of malformedEvents) {
    const api = createDefaultApi([])
    const page = createPageInstance(loadDiningPage(api), {
      tablePickerVisible: true
    })
    await page.selectPresetTable(badEvt)
    assert.equal(page.data.tablePickerVisible, true, 'Malformed selection event must no-op and keep picker open')
  }
})

test('[ADV-R1-05] Occupied (status=1) and dirty (status=2) tables are blocked from selection', async () => {
  const toasts = []
  const wxOverrides = {
    showToast(opts) { toasts.push(opts.title) }
  }
  const api = createDefaultApi([])
  const page = createPageInstance(loadDiningPage(api, wxOverrides), {
    tablePickerVisible: true,
    selectedTableId: '1',
    presetTables: [
      { id: 1, tableNumber: 'A01', status: 1, name: 'A01 (大厅四人桌)' },
      { id: 2, tableNumber: 'A02', status: 2, name: 'A02 (大厅四人桌)' },
      { id: 3, tableNumber: 'A03', status: 0, name: 'A03 (大厅四人桌)' }
    ]
  })

  // 1. Trying to select occupied table A01 via modal
  page.onSelectModalTable({ currentTarget: { dataset: { table: { id: 1, tableNumber: 'A01', status: 1 } } } })
  assert.ok(toasts.some(t => t.includes('正在就餐中')), 'Must toast occupied table warning')

  // 2. Trying to select dirty table A02 via modal
  page.onSelectModalTable({ currentTarget: { dataset: { table: { id: 2, tableNumber: 'A02', status: 2 } } } })
  assert.ok(toasts.some(t => t.includes('待打扫清台')), 'Must toast dirty table warning')

  // 3. Selecting free table A03 via modal
  page.onSelectModalTable({ currentTarget: { dataset: { table: { id: 3, tableNumber: 'A03', status: 0 } } } })
  assert.equal(page.data.selectedTableId, '3', 'Free table must be selected')

  // 4. selectPresetTable with occupied table
  await page.selectPresetTable({ currentTarget: { dataset: { table: { id: 1, tableNumber: 'A01', status: 1 } } } })
  assert.equal(page.data.tablePickerVisible, true, 'Picker must remain open when occupied table clicked')

  // 5. selectPresetTable with dirty table
  await page.selectPresetTable({ currentTarget: { dataset: { table: { id: 2, tableNumber: 'A02', status: 2 } } } })
  assert.equal(page.data.tablePickerVisible, true, 'Picker must remain open when dirty table clicked')
})

// =========================================================================
// 2. ADV-R2: ScanCode Switch Robustness
// =========================================================================

test('[ADV-R2-01] parseScanResult with diverse standard and complex URL patterns', () => {
  const page = loadDiningPage({})
  const parser = page.parseScanResult

  // 1. Extra query parameters and jumbled order
  const u1 = parser({ result: 'https://food.hynu.site/pages/dining/dining?extra=foo&storeId=1&debug=true&tableId=8&token=xyz' })
  assert.equal(u1.storeId, '1')
  assert.equal(u1.tableId, '8')

  // 2. Port and custom domain
  const u2 = parser({ result: 'http://localhost:8080/scan?store_id=1&table_id=7' })
  assert.equal(u2.storeId, '1')
  assert.equal(u2.tableId, '7')

  // 3. Short aliases s and t
  const u3 = parser({ result: 'https://food.hynu.site/q?s=1&t=9' })
  assert.equal(u3.storeId, '1')
  assert.equal(u3.tableId, '9')

  // 4. Query string inside URL with other data params
  const u4 = parser({ result: 'https://food.hynu.site/entry?data=ignored&storeId=1&tableId=2' })
  assert.equal(u4.storeId, '1')
  assert.equal(u4.tableId, '2')
})

test('[ADV-R2-02] parseScanResult with malformed paths, redundant leading slashes, and path-based inputs', () => {
  const page = loadDiningPage({})
  const parser = page.parseScanResult

  // 1. Path without leading slash
  const p1 = parser({ path: 'pages/dining/dining?storeId=1&tableId=3' })
  assert.equal(p1.storeId, '1')
  assert.equal(p1.tableId, '3')

  // 2. Path with single leading slash
  const p2 = parser({ path: '/pages/dining/dining?storeId=1&tableId=4' })
  assert.equal(p2.storeId, '1')
  assert.equal(p2.tableId, '4')

  // 3. Path with multiple leading slashes
  const p3 = parser({ path: '////pages/dining/dining?storeId=1&tableId=6' })
  assert.equal(p3.storeId, '1')
  assert.equal(p3.tableId, '6')

  // 4. Pure relative query
  const p4 = parser({ path: '?storeId=1&tableId=8' })
  assert.equal(p4.storeId, '1')
  assert.equal(p4.tableId, '8')
})

test('[ADV-R2-03] parseScanResult with scene parameter variations and encoded strings', () => {
  const page = loadDiningPage({})
  const parser = page.parseScanResult

  // 1. Encoded query string in scene: ?scene=storeId%3D1%26tableId%3D10
  const s1 = parser({ result: '?scene=storeId%3D1%26tableId%3D10' })
  assert.equal(s1.storeId, '1')
  assert.equal(s1.tableId, '10')

  // 2. Encoded alias query in scene: ?scene=s%3D1%26t%3D8
  const s2 = parser({ result: '?scene=s%3D1%26t%3D8' })
  assert.equal(s2.storeId, '1')
  assert.equal(s2.tableId, '8')

  // 3. Underscore compact format in scene: ?scene=1_9
  const s3 = parser({ result: '?scene=1_9' })
  assert.equal(s3.storeId, '1')
  assert.equal(s3.tableId, '9')

  // 4. Raw string underscore format: "1_7"
  const s4 = parser('1_7')
  assert.equal(s4.storeId, '1')
  assert.equal(s4.tableId, '7')
})

test('[ADV-R2-04] parseScanResult with empty, null, and unrecognized results', () => {
  const page = loadDiningPage({})
  const parser = page.parseScanResult

  const empties = [
    null,
    undefined,
    '',
    {},
    { result: '' },
    { path: '' },
    { result: '   ' },
    { result: 'some_random_text_without_table' },
    { result: 12345 },
    { path: null }
  ]

  for (const item of empties) {
    const res = parser(item)
    assert.equal(res.tableId, '', `item=${JSON.stringify(item)} should yield empty tableId`)
  }
})

test('[ADV-R2-05] onExitTable scanCode switch action sheet integration', async () => {
  // Case A: scanCode succeeds with URL containing V04 (tableId 10)
  {
    const storage = {}
    let toastTitle = ''
    const wxOverrides = {
      showActionSheet({ success }) {
        // tapIndex 1 is '扫码换桌'
        success({ tapIndex: 1 })
      },
      scanCode({ success }) {
        success({ result: 'https://food.hynu.site/dining?storeId=1&tableId=10' })
      },
      showToast(opts) { toastTitle = opts?.title },
      getStorageSync(k) { return storage[k] || false },
      setStorageSync(k, v) { storage[k] = v }
    }
    const apiCalls = []
    const api = createDefaultApi(apiCalls)
    const page = createPageInstance(loadDiningPage(api, wxOverrides), {
      storeId: '1',
      tableId: '1',
      tableNumber: 'A01',
      sessionId: 'sess_old'
    })

    page.onExitTable()
    await new Promise(r => setTimeout(r, 10))

    assert.equal(page.data.tableId, '10')
    assert.equal(page.data.tableNumber, 'V04')
    assert.equal(page.data.sessionId, 'sess_table_10')
    assert.equal(toastTitle, '已切换至新桌台')
    assert.equal(storage.active_dining_session.tableId, '10')
  }

  // Case B: scanCode succeeds with relative path lacking tableId -> triggers wx.reLaunch
  {
    let launchedUrl = ''
    const wxOverrides = {
      showActionSheet({ success }) { success({ tapIndex: 1 }) },
      scanCode({ success }) {
        success({ path: 'pages/index/index' })
      },
      reLaunch(opts) { launchedUrl = opts?.url }
    }
    const api = createDefaultApi([])
    const page = createPageInstance(loadDiningPage(api, wxOverrides))

    page.onExitTable()
    await new Promise(r => setTimeout(r, 10))

    assert.equal(launchedUrl, '/pages/index/index', 'Should reLaunch with normalized leading slash')
  }

  // Case C: scanCode returns unidentifiable code
  {
    let toastTitle = ''
    const wxOverrides = {
      showActionSheet({ success }) { success({ tapIndex: 1 }) },
      scanCode({ success }) {
        success({ result: 'unrelated_barcode_content' })
      },
      showToast(opts) { toastTitle = opts?.title }
    }
    const api = createDefaultApi([])
    const page = createPageInstance(loadDiningPage(api, wxOverrides), {
      tableId: '1',
      tableNumber: 'A01'
    })

    page.onExitTable()
    await new Promise(r => setTimeout(r, 10))

    assert.equal(toastTitle, '无法识别的桌码信息')
    assert.equal(page.data.tableId, '1', 'Table ID must not change on invalid scan')
  }
})

// =========================================================================
// 3. ADV-R2: Manual Switch, Case-Insensitivity, Boundaries & Invariant
// =========================================================================

test('[ADV-R2-06] Manual switch case-insensitivity: v01~v04, a01~a06, mixed case, shorthand', async () => {
  const caseVariations = [
    { input: 'v01', expectedId: '7', expectedNum: 'V01' },
    { input: 'v02', expectedId: '8', expectedNum: 'V02' },
    { input: 'v03', expectedId: '9', expectedNum: 'V03' },
    { input: 'v04', expectedId: '10', expectedNum: 'V04' },
    { input: 'V02', expectedId: '8', expectedNum: 'V02' },
    { input: 'v2', expectedId: '8', expectedNum: 'V2' },
    { input: 'V4', expectedId: '10', expectedNum: 'V4' },
    { input: 'a01', expectedId: '1', expectedNum: 'A01' },
    { input: 'a06', expectedId: '6', expectedNum: 'A06' },
    { input: 'A6', expectedId: '6', expectedNum: 'A6' },
    { input: '  v03  ', expectedId: '9', expectedNum: 'V03' },
    { input: '8', expectedId: '8', expectedNum: '8' },
    { input: '10', expectedId: '10', expectedNum: '10' }
  ]

  for (const item of caseVariations) {
    let promptContent = item.input
    let toastTitle = ''
    const storage = {}
    const wxOverrides = {
      showActionSheet({ success }) { success({ tapIndex: 0 }) }, // 手动输入桌号
      showModal(opts) {
        if (opts.editable) {
          opts.success({ confirm: true, content: promptContent })
        }
      },
      showToast(opts) { toastTitle = opts?.title },
      getStorageSync(k) { return storage[k] || false },
      setStorageSync(k, v) { storage[k] = v }
    }
    const apiCalls = []
    const api = createDefaultApi(apiCalls)
    const page = createPageInstance(loadDiningPage(api, wxOverrides), {
      storeId: '1',
      tableId: '1',
      tableNumber: 'A01',
      sessionId: 'sess_initial'
    })

    page.onExitTable()
    await new Promise(r => setTimeout(r, 10))

    assert.equal(page.data.tableId, item.expectedId, `input '${item.input}' should resolve to tableId ${item.expectedId}`)
    assert.equal(page.data.storeId, '1', `storeId must remain '1' when switching to '${item.input}'`)
    assert.equal(page.data.sessionId, 'sess_table_' + item.expectedId, 'New session must be bound')
    assert.equal(storage.active_dining_session.tableId, item.expectedId)
    assert.ok(toastTitle.includes('已切换至桌号'), `Toast should confirm switch, got: ${toastTitle}`)
  }
})

test('[ADV-R2-07] Manual switch blocks out-of-boundary and invalid tables', async () => {
  const invalidInputs = [
    'v05', 'V05', 'v5',
    'a07', 'A07', 'A00', 'V00',
    'x99', 'X99', 'B01', 'C03',
    '0',
    '', '   ',
    '!@#$',
    'A01 extra text'
  ]

  for (const badInput of invalidInputs) {
    let toastTitle = ''
    const wxOverrides = {
      showActionSheet({ success }) { success({ tapIndex: 0 }) },
      showModal(opts) {
        if (opts.editable) {
          opts.success({ confirm: true, content: badInput })
        }
      },
      showToast(opts) { toastTitle = opts?.title }
    }
    const apiCalls = []
    const api = createDefaultApi(apiCalls)
    const page = createPageInstance(loadDiningPage(api, wxOverrides), {
      storeId: '1',
      tableId: '1',
      tableNumber: 'A01',
      sessionId: 'sess_initial'
    })

    page.onExitTable()
    await new Promise(r => setTimeout(r, 10))

    assert.equal(toastTitle, '桌号无效，请输入 A01-A06 或 V01-V04', `badInput '${badInput}' must trigger invalid table toast`)
    assert.equal(page.data.tableId, '1', `badInput '${badInput}' must NOT alter existing tableId`)
    assert.equal(page.data.sessionId, 'sess_initial', `badInput '${badInput}' must NOT alter existing sessionId`)
    const bindCalls = apiCalls.filter(c => c.path === '/customer/session/bind')
    assert.equal(bindCalls.length, 0, `No bindTable API call should occur for invalid input '${badInput}'`)
  }
})

test('[ADV-R2-08] StoreId Invariant: storeId is never 0, empty, or undefined across standard switches', async () => {
  const switchScenarios = [
    { storeIdArg: null, tableIdArg: '8', customNum: 'V02' },
    { storeIdArg: undefined, tableIdArg: '9', customNum: 'V03' },
    { storeIdArg: '', tableIdArg: '10', customNum: 'V04' },
    { storeIdArg: 0, tableIdArg: '7', customNum: 'V01' },
    { storeIdArg: '1', tableIdArg: '3', customNum: 'A03' }
  ]

  const storage = {}
  const wxOverrides = {
    getStorageSync(k) { return storage[k] || false },
    setStorageSync(k, v) { storage[k] = v }
  }
  const apiCalls = []
  const api = createDefaultApi(apiCalls)
  const page = createPageInstance(loadDiningPage(api, wxOverrides), {
    storeId: '1',
    tableId: '1',
    tableNumber: 'A01',
    sessionId: 'sess_start',
    orders: [{ id: 99, name: '旧订单' }],
    hasActiveOrders: true
  })

  for (const scen of switchScenarios) {
    const preCount = apiCalls.length
    await page.switchTableTo(scen.storeIdArg, scen.tableIdArg, scen.customNum)

    // Verify page state invariant
    assert.ok(page.data.storeId, 'storeId in data must be truthy')
    assert.notEqual(page.data.storeId, '0', 'storeId in data must never be string "0"')
    assert.notEqual(page.data.storeId, 0, 'storeId in data must never be number 0')
    assert.equal(page.data.storeId, '1', 'storeId must be reliably preserved as "1"')

    // Verify storage invariant
    assert.equal(storage.active_dining_session.storeId, '1', 'storage.active_dining_session.storeId must be "1"')
    assert.equal(storage.active_dining_session.tableId, scen.tableIdArg)

    // Verify old session and orders are cleared
    assert.equal(page.data.orders.length, 0, 'Old orders must be purged on switch')
    assert.equal(page.data.hasActiveOrders, false)
    assert.equal(page.data.diningStage, 'ORDERING')

    // Verify network payload invariant
    const newCalls = apiCalls.slice(preCount)
    const bindCall = newCalls.find(c => c.path === '/customer/session/bind')
    assert.ok(bindCall, 'A bind call must have happened')
    assert.equal(typeof bindCall.data.storeId, 'number', 'storeId in payload must be number')
    assert.equal(bindCall.data.storeId, 1, 'storeId sent to backend must be 1')
    assert.notEqual(bindCall.data.storeId, 0, 'storeId sent to backend must NEVER be 0')
  }
})

// =========================================================================
// 4. Adversarial Edge Case Discovery & Stress Probes (Deep Verification)
// =========================================================================

test('[ADV-PROBE-01] Empirical probe: String "0" as storeIdArg in switchTableTo vs backend payload protection', async () => {
  const apiCalls = []
  const api = createDefaultApi(apiCalls)
  const page = createPageInstance(loadDiningPage(api), {
    storeId: '1',
    tableId: '1'
  })

  await page.switchTableTo('0', '2', 'A02')

  // Empirical Observation:
  // In JavaScript, string '0' is truthy, so `finalStoreId = String(storeId || this.data.storeId || '1')`
  // evaluates '0' || ... as '0'.
  // Thus page.data.storeId becomes '0'
  assert.equal(page.data.storeId, '0', 'Observation: string "0" is truthy in JS short-circuit, so page.data.storeId becomes "0"')

  // HOWEVER, bindTable() protects the backend request payload:
  // `storeId: Number(this.data.storeId) || 1`
  // Number('0') is 0 (falsy), so 0 || 1 evaluates to 1!
  const bindCall = apiCalls.find(c => c.path === '/customer/session/bind')
  assert.ok(bindCall)
  assert.equal(bindCall.data.storeId, 1, 'Backend payload is safely coerced to 1 by Number(storeId) || 1')
})

test('[ADV-PROBE-02] Empirical probe: Malformed percent-encoding in parseScanResult triggers unhandled URIError', () => {
  const page = loadDiningPage({})
  const parser = page.parseScanResult

  // Adversarial input: % followed by invalid hex or broken sequence
  let caughtError = null
  try {
    parser({ result: 'https://food.hynu.site/dining?storeId=1&tableId=%E0%A4%A' })
  } catch (err) {
    caughtError = err
  }

  // Empirical Observation:
  // parseQueryString() does decodeURIComponent() on key and value without try/catch,
  // throwing a URIError: URI malformed when encountering invalid percent sequences.
  assert.ok(caughtError, 'Expected URIError on malformed percent sequence')
  assert.equal(caughtError.name, 'URIError')
})

test('[ADV-PROBE-03] Empirical probe: Trailing URL hash fragment attaches to the last query parameter', () => {
  const page = loadDiningPage({})
  const parser = page.parseScanResult

  // Adversarial input: URL where hash comes after query string
  const res = parser({ result: 'https://food.hynu.site/dining?storeId=1&tableId=10#view-anchor' })

  // Empirical Observation:
  // qs.replace(/^[?#]/, '') only removes leading ? or #.
  // Because qs is split by '&', the last token is 'tableId=10#view-anchor'.
  // decodeURIComponent('10#view-anchor') produces '10#view-anchor'.
  // Since '10#view-anchor' is neither in TABLE_MAP nor matches /^\d+$/, tableId evaluates to empty string ''.
  assert.equal(res.tableId, '10#view-anchor', 'Observation: trailing #hash fragment attaches to tableId')
})
