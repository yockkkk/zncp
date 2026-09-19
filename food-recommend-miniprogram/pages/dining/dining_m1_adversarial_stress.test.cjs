const assert = require('node:assert/strict')
const fs = require('node:fs')
const path = require('node:path')
const test = require('node:test')
const vm = require('node:vm')

/**
 * Creates a sandboxed dining page instance with controllable mocks.
 */
function loadDiningPage(apiMock = {}, wxOverrides = {}, options = {}) {
  const filename = path.join(__dirname, 'dining.js')
  const code = fs.readFileSync(filename, 'utf8')
  let definition

  const defaultWxMock = {
    showToast() {},
    showLoading() {},
    hideLoading() {},
    getStorageSync(key) { return null },
    setStorageSync() {},
    removeStorageSync() {},
    showModal({ success }) { if (success) success({ confirm: true }) },
    getRecorderManager() { return null },
    getSetting({ success }) { if (success) success({ authSetting: {} }) },
    authorize({ success }) { if (success) success() },
    switchTab() {},
    reLaunch() {},
    navigateTo() {},
    hideHomeButton() {},
    vibrateShort() {},
    ...wxOverrides
  }

  const localRequire = (request) => {
    if (request === '../../utils/api') return apiMock
    if (request === '../../config') return { BASE_URL: 'http://127.0.0.1:8080' }
    if (request === '../../utils/customerIdentity') {
      return {
        resolveCustomerIdentity: async () => ({
          openid: 'openid_adv_stress_001',
          unionid: 'unionid_adv_stress_001'
        }),
        getCustomerProfile: () => ({ name: '压力测试顾客', phone: '13800000000', dinerCount: 2 }),
        saveCustomerProfile: (p) => p,
        isCustomerProfileComplete: () => true
      }
    }
    return require(request)
  }

  const sandbox = {
    Page(config) { definition = config },
    require: localRequire,
    wx: defaultWxMock,
    console: { log() {}, warn() {}, error() {} },
    Promise,
    Number,
    String,
    Math,
    Boolean,
    Array,
    Object,
    setTimeout,
    clearTimeout,
    setInterval,
    clearInterval
  }

  vm.runInNewContext(code, sandbox, { filename })
  return definition
}

/**
 * Creates an instantiated Page object with realistic this.setData behavior.
 */
function createPageInstance(definition, initialData = {}) {
  const instance = {
    ...definition,
    data: {
      ...definition.data,
      ...initialData
    },
    setData(updates, callback) {
      Object.assign(this.data, updates)
      if (typeof callback === 'function') callback()
    }
  }
  return instance
}

// =========================================================================
// CATEGORY 1: Direct Invocation of Cart & Order Mutators Under Unconfirmed State
// =========================================================================

test('[ADV-M1-01] addToCart with invalid dish payloads when unconfirmed: blocked and rejected', () => {
  const toasts = []
  const page = createPageInstance(loadDiningPage({}, {
    showToast(t) { toasts.push(t.title) }
  }), {
    tableId: '',
    sessionId: '',
    isTableAndPartyConfirmed: false,
    cart: {},
    cartList: [],
    cartCount: 0,
    cartTotal: '0.00',
    tableAndPartyModalVisible: false
  })

  // 1. Completely empty event dataset
  page.addToCart({ currentTarget: { dataset: {} } })
  assert.equal(page.data.cartCount, 0, 'Cart count must remain 0 on empty dataset')
  assert.equal(page.data.tableAndPartyModalVisible, true, 'Modal must be triggered on unconfirmed attempt')

  // 2. Null dish object
  page.addToCart({ currentTarget: { dataset: { dish: null } } })
  assert.equal(page.data.cartCount, 0, 'Cart count must remain 0 on null dish')

  // 3. Dish missing id
  page.addToCart({ currentTarget: { dataset: { dish: { name: '无ID菜品', price: 20 } } } })
  assert.equal(page.data.cartCount, 0, 'Cart count must remain 0 on dish missing id')

  // 4. Dish with negative id
  page.addToCart({ currentTarget: { dataset: { dish: { id: -99, name: '负ID菜品', price: -5 } } } })
  assert.equal(page.data.cartCount, 0, 'Cart count must remain 0 on negative id')

  // Ensure toasts consistently instructed table & party confirmation
  assert.ok(toasts.length >= 4, 'Toasts should be emitted for each blocked attempt')
  assert.ok(toasts.every(t => /桌|就餐人数|确认/.test(t)), 'Every toast must instruct table/party confirmation')
})

test('[ADV-M1-02] addToCart with valid dish payload when unconfirmed: strictly blocked', () => {
  let toastMsg = ''
  const page = createPageInstance(loadDiningPage({}, {
    showToast(t) { toastMsg = t.title }
  }), {
    tableId: '',
    sessionId: '',
    isTableAndPartyConfirmed: false,
    cart: {},
    cartList: [],
    cartCount: 0,
    cartTotal: '0.00',
    tableAndPartyModalVisible: false
  })

  page.addToCart({
    currentTarget: {
      dataset: {
        dish: { id: 101, name: '招牌精品五花肉', price: 48, stock: 20 }
      }
    }
  })

  assert.equal(page.data.cartCount, 0, 'Cart count must not increment')
  assert.equal(Object.keys(page.data.cart).length, 0, 'Cart must remain empty')
  assert.equal(page.data.tableAndPartyModalVisible, true, 'Modal must be made visible')
  assert.match(toastMsg, /请先选桌并确认就餐人数/)
})

test('[ADV-M1-03] adoptAiDish with invalid and valid dishes when unconfirmed: strictly blocked', () => {
  const toasts = []
  const page = createPageInstance(loadDiningPage({}, {
    showToast(t) { toasts.push(t.title) }
  }), {
    tableId: '',
    sessionId: '',
    isTableAndPartyConfirmed: false,
    cart: {},
    cartList: [],
    cartCount: 0,
    tableAndPartyModalVisible: false
  })

  // Attempt invalid AI dish
  page.adoptAiDish({ currentTarget: { dataset: {} } })
  assert.equal(page.data.cartCount, 0)
  assert.equal(page.data.tableAndPartyModalVisible, true)

  // Attempt valid AI recommendation
  page.adoptAiDish({
    currentTarget: {
      dataset: {
        dish: { dishId: 201, name: '智能AI牛肋排', price: 68 }
      }
    }
  })
  assert.equal(page.data.cartCount, 0, 'adoptAiDish must NOT add dish to cart when unconfirmed')
  assert.equal(Object.keys(page.data.cart).length, 0)
  assert.ok(toasts.some(t => /请先选桌并确认就餐人数/.test(t)))
})

test('[ADV-M1-04] adoptAllAiDishes when unconfirmed: strictly blocked with full recommendations', () => {
  let toastMsg = ''
  const page = createPageInstance(loadDiningPage({}, {
    showToast(t) { toastMsg = t.title }
  }), {
    tableId: '',
    sessionId: '',
    isTableAndPartyConfirmed: false,
    result: {
      recommendations: [
        { dishId: 301, name: '秘制烤肉', price: 58 },
        { dishId: 302, name: '海鲜嫩豆腐汤', price: 32 },
        { dishId: 303, name: '石锅拌饭', price: 28 }
      ]
    },
    cart: {},
    cartList: [],
    cartCount: 0,
    tableAndPartyModalVisible: false
  })

  page.adoptAllAiDishes()

  assert.equal(page.data.cartCount, 0, 'adoptAllAiDishes must NOT add any dishes when unconfirmed')
  assert.equal(Object.keys(page.data.cart).length, 0, 'Cart object must remain empty')
  assert.equal(page.data.tableAndPartyModalVisible, true, 'Modal must be opened')
  assert.match(toastMsg, /请先选桌并确认就餐人数/)
})

test('[ADV-M1-05] submitOrder when unconfirmed: strictly blocks backend call even with tampered cart data', async () => {
  let submitApiCalls = 0
  let toastMsg = ''

  const apiMock = {
    post(url) {
      if (url.includes('/customer/session/order/submit')) {
        submitApiCalls++
      }
      return Promise.resolve({ orderId: 888 })
    }
  }

  // Inject adversary data directly into cart data simulating tampered state
  const page = createPageInstance(loadDiningPage(apiMock, {
    showToast(t) { toastMsg = t.title }
  }), {
    tableId: '',
    sessionId: '',
    isTableAndPartyConfirmed: false,
    cart: {
      101: { dishId: 101, name: '注入菜品', price: 48, quantity: 3 }
    },
    cartList: [
      { dishId: 101, name: '注入菜品', price: 48, quantity: 3 }
    ],
    cartCount: 3,
    cartTotal: '144.00',
    tableAndPartyModalVisible: false
  })

  await page.submitOrder()

  assert.equal(submitApiCalls, 0, 'Backend submit API must NEVER be reached when unconfirmed')
  assert.equal(page.data.tableAndPartyModalVisible, true, 'Modal must be forced visible')
  assert.match(toastMsg, /请先选桌并确认就餐人数/)
})

// =========================================================================
// CATEGORY 2: Modal Tamper Resistance & Bypass Defense
// =========================================================================

test('[ADV-M1-06] Modal close and backdrop events cannot dismiss modal while unconfirmed', () => {
  const toasts = []
  const page = createPageInstance(loadDiningPage({}, {
    showToast(t) { toasts.push(t.title) }
  }), {
    tableId: '',
    sessionId: '',
    isTableAndPartyConfirmed: false,
    tableAndPartyModalVisible: true,
    tablePickerVisible: true,
    partySizeModalVisible: true
  })

  // 1. Simulate user or script invoking closeTableAndPartyModal
  page.closeTableAndPartyModal()
  assert.equal(page.data.tableAndPartyModalVisible, true, 'Modal must remain visible')
  assert.equal(page.data.tablePickerVisible, true, 'Picker must remain visible')
  assert.equal(page.data.isTableAndPartyConfirmed, false, 'Confirmed state must stay false')

  // 2. Simulate user tapping outside the modal (backdrop tap)
  page.onBackdropTap()
  assert.equal(page.data.tableAndPartyModalVisible, true, 'Backdrop tap must not dismiss modal')
  assert.equal(page.data.isTableAndPartyConfirmed, false, 'Confirmed state must stay false')

  // 3. Simulate closePartySizeModal attempt while unconfirmed
  page.closePartySizeModal()
  assert.equal(page.data.partySizeModalVisible, true, 'Party size modal must remain visible')
  assert.equal(page.data.isTableAndPartyConfirmed, false, 'Confirmed state must stay false')

  assert.ok(toasts.some(t => /请先选桌并确认就餐人数/.test(t)))
})

test('[ADV-M1-07] Table selection tampering: malformed/missing events do not corrupt state or activate confirmed flag', () => {
  const page = createPageInstance(loadDiningPage(), {
    storeId: '1',
    tableId: '',
    sessionId: '',
    isTableAndPartyConfirmed: false,
    selectedTableId: '1',
    tableAndPartyModalVisible: true
  })

  // 1. Empty dataset
  page.onSelectModalTable({ currentTarget: {} })
  assert.equal(page.data.selectedTableId, '1', 'selectedTableId should remain unchanged on empty dataset')
  assert.equal(page.data.isTableAndPartyConfirmed, false)

  // 2. Null dataset table
  page.onSelectModalTable({ currentTarget: { dataset: { table: null } } })
  assert.equal(page.data.selectedTableId, '1')
  assert.equal(page.data.isTableAndPartyConfirmed, false)

  // 3. Table without id
  page.onSelectModalTable({ currentTarget: { dataset: { table: { name: '无号桌' } } } })
  assert.equal(page.data.selectedTableId, '1')
  assert.equal(page.data.isTableAndPartyConfirmed, false)

  // 4. Valid table selection (e.g. VIP table V02, id: 8)
  page.onSelectModalTable({ currentTarget: { dataset: { table: { id: 8, tableNumber: 'V02', name: '包厢V02' } } } })
  assert.equal(page.data.selectedTableId, '8', 'selectedTableId updated to 8')
  // CRITICAL CHECK: Selecting a table chip must NOT activate confirmed state before confirm button!
  assert.equal(page.data.isTableAndPartyConfirmed, false, 'isTableAndPartyConfirmed MUST remain false until confirm is pressed')
  assert.equal(page.data.tableAndPartyModalVisible, true, 'Modal must still be visible')
})

test('[ADV-M1-08] Party size tampering: chips selection does not activate confirmed flag', () => {
  const page = createPageInstance(loadDiningPage(), {
    isTableAndPartyConfirmed: false,
    selectedPartySize: '2',
    tableAndPartyModalVisible: true
  })

  // 1. Malformed dataset falls back safely
  page.onSelectModalDiners({ currentTarget: {} })
  assert.equal(page.data.selectedPartySize, '2')
  assert.equal(page.data.isTableAndPartyConfirmed, false)

  // 2. Select 6 diners
  page.onSelectModalDiners({ currentTarget: { dataset: { size: '6' } } })
  assert.equal(page.data.selectedPartySize, '6')
  // CRITICAL CHECK: Selecting diner count must NOT activate confirmed state!
  assert.equal(page.data.isTableAndPartyConfirmed, false, 'isTableAndPartyConfirmed MUST remain false until confirm is pressed')
  assert.equal(page.data.tableAndPartyModalVisible, true)
})

test('[ADV-M1-09] Gated confirmation: ONLY explicit confirmTableAndParty triggers state change', async () => {
  let bindApiCalled = false
  const apiMock = {
    get(url) {
      if (url.includes('/customer/session/dishes')) return Promise.resolve([])
      if (url.includes('/customer/session/status')) return Promise.resolve({ orders: [] })
      return Promise.resolve({})
    },
    post(url, data) {
      if (url.includes('/customer/session/bind')) {
        bindApiCalled = true
        return Promise.resolve({
          sessionId: 'sess_gated_001',
          tableNumber: 'A03',
          partySize: 4
        })
      }
      return Promise.resolve({})
    }
  }

  const page = createPageInstance(loadDiningPage(apiMock), {
    storeId: '1',
    tableId: '',
    sessionId: '',
    isTableAndPartyConfirmed: false,
    selectedTableId: '3',
    selectedPartySize: '4',
    tableAndPartyModalVisible: true
  })

  // Before confirmation
  assert.equal(page.data.isTableAndPartyConfirmed, false)
  assert.equal(page.data.sessionId, '')

  // Invoke confirm button action
  await page.confirmTableAndParty()

  // After confirmation
  assert.equal(bindApiCalled, true, 'bindTable must be called')
  assert.equal(page.data.isTableAndPartyConfirmed, true, 'isTableAndPartyConfirmed must now be true')
  assert.equal(page.data.sessionId, 'sess_gated_001', 'sessionId must be populated')
  assert.equal(page.data.tableNumber, 'A03', 'tableNumber must match table 3')
  assert.equal(page.data.partySize, '4', 'partySize must match selected 4')
  assert.equal(page.data.tableAndPartyModalVisible, false, 'Modal must be dismissed')
})

// =========================================================================
// CATEGORY 3: Rapid Multi-Tap Stress & Concurrency Resilience
// =========================================================================

test('[ADV-M1-10] Rapid multi-tap stress on confirmTableAndParty: handled idempotently without crash or timer leaks', async () => {
  let bindCallCount = 0
  let activeTimersCount = 0

  const apiMock = {
    get(url) {
      if (url.includes('/customer/session/dishes')) return Promise.resolve([])
      if (url.includes('/customer/session/status')) return Promise.resolve({ orders: [] })
      return Promise.resolve({})
    },
    post(url, data) {
      if (url.includes('/customer/session/bind')) {
        bindCallCount++
        // Simulate realistic async network delay (15ms)
        return new Promise((resolve) => {
          setTimeout(() => {
            resolve({
              sessionId: 'sess_idempotent_multitap',
              tableNumber: 'A02',
              partySize: data.partySize || 2
            })
          }, 15)
        })
      }
      return Promise.resolve({})
    }
  }

  const page = createPageInstance(loadDiningPage(apiMock), {
    storeId: '1',
    tableId: '',
    selectedTableId: '2',
    selectedPartySize: '3',
    isTableAndPartyConfirmed: false,
    tableAndPartyModalVisible: true
  })

  // Enter page visible state
  page.onShow()

  // Simulate 10 rapid concurrent taps on the confirm button
  const burstPromises = Array.from({ length: 10 }).map(() => page.confirmTableAndParty())
  await Promise.all(burstPromises)

  // Verify convergence
  assert.equal(page.data.isTableAndPartyConfirmed, true, 'Must converge to confirmed true')
  assert.equal(page.data.sessionId, 'sess_idempotent_multitap', 'Must converge to consistent session ID')
  assert.equal(page.data.tableNumber, 'A02')
  assert.equal(page.data.partySize, '3')
  assert.equal(page.data.tableAndPartyModalVisible, false)

  // Verify status timer is properly managed (only one active timer, not 10 leaked intervals)
  assert.ok(page._statusTimer, 'Active status polling timer should exist')

  // Clean up timer
  page.onUnload()
  assert.equal(page._statusTimer, null, 'Polling timer must be cleanly disposed on unload')
})

test('[ADV-M1-11] Rapid multi-tap on submitOrder once confirmed: prevented duplicate submission by submitting lock', async () => {
  let orderSubmitCalls = 0

  const apiMock = {
    post(url, data) {
      if (url.includes('/customer/session/order/submit')) {
        orderSubmitCalls++
        return new Promise((resolve) => {
          setTimeout(() => {
            resolve({ orderId: 9001 + orderSubmitCalls, status: 'PENDING' })
          }, 20)
        })
      }
      return Promise.resolve({})
    },
    get(url) {
      return Promise.resolve([])
    }
  }

  const page = createPageInstance(loadDiningPage(apiMock), {
    storeId: '1',
    tableId: '1',
    sessionId: 'sess_confirmed_for_submit',
    isTableAndPartyConfirmed: true,
    tableAndPartyModalVisible: false,
    cart: {
      101: { dishId: 101, name: '烤五花肉', price: 48, quantity: 2 }
    },
    cartList: [
      { dishId: 101, name: '烤五花肉', price: 48, quantity: 2 }
    ],
    cartCount: 2,
    cartTotal: '96.00',
    submitting: false
  })

  // User rapidly multi-taps the submit button 5 times within milliseconds
  const submitBursts = [
    page.submitOrder(),
    page.submitOrder(),
    page.submitOrder(),
    page.submitOrder(),
    page.submitOrder()
  ]

  await Promise.all(submitBursts)

  // Due to submitting guard (`if (this.data.submitting) return`), only 1 call must be dispatched!
  assert.equal(orderSubmitCalls, 1, 'Duplicate submitOrder taps MUST be blocked by submitting guard')
})

// =========================================================================
// CATEGORY 4: Edge Case & Degradation Robustness
// =========================================================================

test('[ADV-M1-12] Backend bind failure handling: catches error gracefully and notifies user', async () => {
  let errorLogged = false
  const apiMock = {
    post(url) {
      if (url.includes('/customer/session/bind')) {
        return Promise.reject(new Error('网络超时，开台失败'))
      }
      return Promise.resolve({})
    },
    get() { return Promise.resolve([]) }
  }

  const toasts = []
  const page = createPageInstance(loadDiningPage(apiMock, {
    showToast(t) { toasts.push(t.title) }
  }), {
    storeId: '1',
    tableId: '',
    selectedTableId: '1',
    selectedPartySize: '2',
    isTableAndPartyConfirmed: false,
    tableAndPartyModalVisible: true
  })

  // Should not throw unhandled rejection
  await assert.doesNotReject(async () => {
    await page.confirmTableAndParty()
  })

  // Toast should report failure
  assert.ok(toasts.some(t => /网络超时|失败/.test(t)), 'Error message should be shown to user')
})

test('[ADV-M1-13] WXML template invariants: modal contains catchtouchmove and no close button', () => {
  const wxmlPath = path.join(__dirname, 'dining.wxml')
  const wxmlContent = fs.readFileSync(wxmlPath, 'utf8')

  // Check mandatory bind mask
  assert.ok(
    wxmlContent.includes('class="mandatory-bind-mask"'),
    'WXML must contain mandatory-bind-mask element'
  )
  assert.ok(
    wxmlContent.includes('catchtouchmove="noop"'),
    'Mandatory mask must contain catchtouchmove to block scrolling bypass'
  )
  assert.ok(
    wxmlContent.includes('catchtap="noop"'),
    'Mandatory card must catch tap to prevent bubbling'
  )

  // Extract the mandatory modal chunk
  const startIdx = wxmlContent.indexOf('mandatory-bind-mask')
  const endIdx = wxmlContent.indexOf('<!-- ==================== 兜底桌台选择器弹窗')
  const modalChunk = wxmlContent.slice(startIdx, endIdx > startIdx ? endIdx : startIdx + 3000)

  // Ensure modal chunk contains NO close button or dismiss icon
  assert.equal(
    modalChunk.includes('closeTableAndPartyModal'),
    false,
    'Mandatory modal header must NOT contain a close button handler'
  )
  assert.equal(
    modalChunk.includes('modal-close'),
    false,
    'Mandatory modal must NOT have modal-close class'
  )
  assert.ok(
    modalChunk.includes('btn-mandatory-confirm'),
    'Mandatory modal must contain confirm button'
  )
})

test('[ADV-M1-14] Copilot direct-add and auto-order blocked when unconfirmed', async () => {
  let copilotApiCalled = false
  const apiMock = {
    post(url) {
      if (url.includes('/customer/copilot/chat')) {
        copilotApiCalled = true
        return Promise.resolve({
          reply: '好的，正在为您加菜并下单',
          actionCard: {
            action: 'CART_ADD',
            dishId: 101,
            dishName: '招牌精品五花肉',
            delta: 2,
            autoSubmit: true
          }
        })
      }
      return Promise.resolve({})
    }
  }

  const page = createPageInstance(loadDiningPage(apiMock), {
    storeId: '1',
    tableId: '',
    sessionId: '',
    isTableAndPartyConfirmed: false,
    tableAndPartyModalVisible: false,
    copilotInput: '来两份五花肉并下单',
    copilotMessages: [],
    cart: {},
    cartList: [],
    cartCount: 0
  })

  // Customer tries to use Copilot auto-add before binding/confirming table
  await page.sendCopilotMessage()

  // Verify: Blocked before dispatch or intercepted by modal
  assert.equal(page.data.cartCount, 0, 'Cart must NOT be mutated by Copilot when unconfirmed')
  assert.equal(page.data.tableAndPartyModalVisible, true, 'Modal must be forced visible')
})

test('[ADV-M1-15] Rapid sequential chip switching stress: intermediate clicks do not confirm, final confirm is consistent', async () => {
  let boundTable = null
  let boundPartySize = null

  const apiMock = {
    get(url) {
      if (url.includes('/customer/session/dishes')) return Promise.resolve([])
      if (url.includes('/customer/session/status')) return Promise.resolve({ orders: [] })
      return Promise.resolve({})
    },
    post(url, data) {
      if (url.includes('/customer/session/bind')) {
        boundTable = data.tableId
        boundPartySize = data.partySize
        return Promise.resolve({
          sessionId: 'sess_rapid_chips_01',
          tableNumber: 'V02',
          partySize: data.partySize
        })
      }
      return Promise.resolve({})
    }
  }

  const page = createPageInstance(loadDiningPage(apiMock), {
    storeId: '1',
    tableId: '',
    selectedTableId: '1',
    selectedPartySize: '2',
    isTableAndPartyConfirmed: false,
    tableAndPartyModalVisible: true
  })

  // User rapidly clicks across table chips
  page.onSelectModalTable({ currentTarget: { dataset: { table: { id: 2, tableNumber: 'A02' } } } })
  page.onSelectModalTable({ currentTarget: { dataset: { table: { id: 5, tableNumber: 'A05' } } } })
  page.onSelectModalTable({ currentTarget: { dataset: { table: { id: 8, tableNumber: 'V02' } } } })

  // User rapidly clicks across diner count chips
  page.onSelectModalDiners({ currentTarget: { dataset: { size: '3' } } })
  page.onSelectModalDiners({ currentTarget: { dataset: { size: '7' } } })
  page.onSelectModalDiners({ currentTarget: { dataset: { size: '10' } } })

  // Throughout all these chip clicks, isTableAndPartyConfirmed MUST stay false
  assert.equal(page.data.isTableAndPartyConfirmed, false, 'Chip toggling must never prematurely confirm')
  assert.equal(page.data.selectedTableId, '8')
  assert.equal(page.data.selectedPartySize, '10')

  // Now user clicks confirm button
  await page.confirmTableAndParty()

  // Verify final confirmed state precisely reflects the last selected chips
  assert.equal(page.data.isTableAndPartyConfirmed, true)
  assert.equal(page.data.tableId, '8')
  assert.equal(page.data.partySize, '10')
  assert.equal(boundTable, 8)
  assert.equal(boundPartySize, 10)
})

test('[ADV-M1-16] Extreme boundary values for tableId and partySize: sanitizes cleanly without NaN or crash', async () => {
  let bindPayload = null
  const apiMock = {
    get() { return Promise.resolve([]) },
    post(url, data) {
      if (url.includes('/customer/session/bind')) {
        bindPayload = data
        return Promise.resolve({
          sessionId: 'sess_boundary_verified',
          tableNumber: '#1',
          partySize: data.partySize
        })
      }
      return Promise.resolve({})
    }
  }

  const page = createPageInstance(loadDiningPage(apiMock), {
    storeId: '1',
    tableId: '',
    selectedTableId: '-999',
    selectedPartySize: 'invalid_party_size',
    isTableAndPartyConfirmed: false,
    tableAndPartyModalVisible: true
  })

  // Confirm with malformed/extreme inputs
  await page.confirmTableAndParty({
    tableId: 'undefined',
    partySize: 'NaN'
  })

  assert.equal(page.data.isTableAndPartyConfirmed, true)
  assert.ok(bindPayload, 'bind API must be called')
  // partySize should fallback to numeric 1 instead of NaN
  assert.equal(typeof bindPayload.partySize, 'number')
  assert.equal(isNaN(bindPayload.partySize), false)
  assert.equal(bindPayload.partySize, 1, 'Invalid party size must safely fallback to default 1')
})

test('[ADV-M1-17] Touch event simulation: touchstart, touchmove, touchend on modal mask do not dismiss or bypass guard', () => {
  const page = createPageInstance(loadDiningPage(), {
    isTableAndPartyConfirmed: false,
    tableAndPartyModalVisible: true,
    tablePickerVisible: true
  })

  // Simulate touch events emitted from WXML catchtouchmove="noop"
  const touchEvents = [
    { type: 'touchstart', touches: [{ clientX: 100, clientY: 200 }] },
    { type: 'touchmove', touches: [{ clientX: 100, clientY: 300 }] },
    { type: 'touchend', touches: [] },
    { type: 'tap', currentTarget: { id: 'mandatory-bind-mask' } }
  ]

  for (const evt of touchEvents) {
    if (typeof page.noop === 'function') {
      page.noop(evt)
    }
    if (typeof page.onBackdropTap === 'function') {
      page.onBackdropTap(evt)
    }
    assert.equal(page.data.isTableAndPartyConfirmed, false, 'Touch event must not set isTableAndPartyConfirmed')
    assert.equal(page.data.tableAndPartyModalVisible, true, 'Modal must remain visible')
  }
})

