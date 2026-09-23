const assert = require('node:assert/strict')
const fs = require('node:fs')
const path = require('node:path')
const test = require('node:test')
const vm = require('node:vm')

function loadDiningPage(apiMock = {}, wxOverrides = {}, identityMock = null) {
  const filename = path.join(__dirname, 'dining.js')
  const code = fs.readFileSync(filename, 'utf8')
  let definition

  const defaultWxMock = {
    showToast() {},
    showLoading() {},
    hideLoading() {},
    getStorageSync() { return false },
    setStorageSync() {},
    removeStorageSync() {},
    showModal({ success, complete }) {
      if (success) success({ confirm: true })
      if (complete) complete()
    },
    getRecorderManager() { return null },
    ...wxOverrides
  }

  const localRequire = (request) => {
    if (request === '../../utils/api') return apiMock
    if (request === '../../config') return { BASE_URL: 'http://127.0.0.1:8080' }
    if (request === '../../utils/customerIdentity') {
      return identityMock || {
        resolveCustomerIdentity: async () => ({
          openid: 'cust_openid_123',
          unionid: 'cust_unionid_456'
        }),
        getCustomerProfile: () => ({ name: '测试顾客', phone: '13900001111', dinerCount: 2 }),
        saveCustomerProfile: (p) => p,
        isCustomerProfileComplete: () => true
      }
    }
    return require(request)
  }

  vm.runInNewContext(code, {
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
  }, { filename })

  return definition
}

function loadIndexPage(apiMock = {}, authMock = {}, wxOverrides = {}) {
  const filename = path.join(__dirname, '..', 'index', 'index.js')
  const code = fs.readFileSync(filename, 'utf8')
  let definition

  const defaultWxMock = {
    showToast() {},
    showLoading() {},
    hideLoading() {},
    reLaunch() {},
    ...wxOverrides
  }

  const localRequire = (request) => {
    if (request === '../../utils/api') return apiMock
    if (request === '../../utils/auth') return authMock
    if (request === '../../utils/waiterSocket') {
      return { createWaiterSocket: () => ({ connect() {}, close() {} }) }
    }
    return require(request)
  }

  vm.runInNewContext(code, {
    Page(config) { definition = config },
    require: localRequire,
    wx: defaultWxMock,
    console: { log() {}, warn() {}, error() {} },
    Date,
    Array,
    String,
    isNaN,
    Promise,
    setTimeout,
    clearTimeout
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

// ----------------------------------------------------------------------------
// Test 1: Remote ABNORMAL_CLEARED session detected by loadSessionStatus
// ----------------------------------------------------------------------------
test('[REV-ADV-01] loadSessionStatus detects remote ABNORMAL_CLEARED and wipes state', async () => {
  const apiMock = {
    async get(path) {
      if (path.includes('/customer/session/status')) {
        return {
          sessionStatus: 'ABNORMAL_CLEARED',
          currentDiningStage: 'ORDERING',
          orders: []
        }
      }
      return {}
    }
  }

  const page = createPageInstance(loadDiningPage(apiMock), {
    sessionId: 'sess_abnormal_cleared',
    openid: 'cust_openid_123',
    tableId: '4',
    tableNumber: 'A04',
    cart: { '101': { dishId: 101, quantity: 2 } },
    orders: [{ orderId: 999 }],
    grandTotalQuantity: 2,
    grandTotalAmount: '88.00',
    isTableAndPartyConfirmed: true,
    diningStage: 'ORDERING'
  })

  await page.loadSessionStatus(true)

  assert.equal(page.data.sessionId, '', 'sessionId must be wiped on ABNORMAL_CLEARED')
  assert.equal(page.data.tableId, '', 'tableId must be wiped on ABNORMAL_CLEARED')
  assert.equal(Object.keys(page.data.cart).length, 0, 'cart must be wiped')
  assert.equal(page.data.orders.length, 0, 'orders must be wiped')
  assert.equal(page.data.isTableAndPartyConfirmed, false, 'table confirmation must be reset')
  assert.equal(Boolean(page.data.tableAndPartyModalVisible || page.data.tablePickerVisible), true, 'Table picker must open')
})

// ----------------------------------------------------------------------------
// Test 2: confirmCheckout handles already-checked-out error gracefully
// ----------------------------------------------------------------------------
test('[REV-ADV-02] confirmCheckout gracefully handles "该餐桌已结账" error and redirects', async () => {
  let redirectedUrl = ''
  const storage = {
    active_dining_session: { storeId: '1', tableId: '2', tableNumber: 'A02' },
    customer_party_size: '2',
    token: 'valid_token'
  }

  const wxMock = {
    getStorageSync(k) { return storage[k] || null },
    removeStorageSync(k) { delete storage[k] },
    showToast() {},
    redirectTo({ url }) {
      redirectedUrl = url
    }
  }

  const apiMock = {
    async post(path) {
      if (path === '/customer/session/checkout') {
        const err = new Error('该餐桌已结账')
        throw err
      }
      return {}
    }
  }

  const page = createPageInstance(loadDiningPage(apiMock, wxMock), {
    sessionId: 'sess_already_paid',
    openid: 'cust_openid_123',
    tableId: '2',
    tableNumber: 'A02',
    diningStage: 'SERVED',
    cart: { '1': { quantity: 1 } },
    orders: [{ orderId: 123 }],
    grandTotalAmount: '50.00',
    isTableAndPartyConfirmed: true,
    checkoutModalVisible: true
  })

  // Should NOT throw unhandled error, and should clean state and redirect to order history
  await page.confirmCheckout()

  assert.equal(storage.active_dining_session, undefined, 'Storage must be cleaned')
  assert.equal(page.data.sessionId, '', 'sessionId must be cleared')
  assert.equal(page.data.isTableAndPartyConfirmed, false, 'confirmation must be false')
  assert.equal(redirectedUrl, '/pages/order-history/order-history', 'Must redirect to order-history')
})

// ----------------------------------------------------------------------------
// Test 3: updateCartItem directly blocked when CHECKED_OUT
// ----------------------------------------------------------------------------
test('[REV-ADV-03] updateCartItem directly blocks any mutation in CHECKED_OUT state', () => {
  let toastCalled = false
  const wxMock = {
    showToast() { toastCalled = true }
  }

  const page = createPageInstance(loadDiningPage({}, wxMock), {
    diningStage: 'CHECKED_OUT',
    isTableAndPartyConfirmed: false,
    cart: {}
  })

  page.updateCartItem({ id: 99, name: '北京烤鸭', price: 98 }, 1)

  assert.deepEqual(page.data.cart, {}, 'Cart must not be mutated in CHECKED_OUT')
  assert.equal(toastCalled, true, 'Toast must be triggered')
})

// ----------------------------------------------------------------------------
// Test 4: resetCheckedOutSessionState closes checkoutModal and cartPopup
// ----------------------------------------------------------------------------
test('[REV-ADV-04] resetCheckedOutSessionState closes checkoutModalVisible and cartPopupVisible', () => {
  const page = createPageInstance(loadDiningPage({}), {
    checkoutModalVisible: true,
    cartPopupVisible: true,
    diningStage: 'ORDERING',
    isTableAndPartyConfirmed: true
  })

  page.resetCheckedOutSessionState()

  assert.equal(page.data.checkoutModalVisible, false, 'checkoutModalVisible must be reset to false')
  assert.equal(page.data.cartPopupVisible, false, 'cartPopupVisible must be reset to false')
})

// ----------------------------------------------------------------------------
// Test 5: pages/index/index.js customer redirect does not leak stale table params
// ----------------------------------------------------------------------------
test('[REV-ADV-05] index.js redirects customer to /pages/dining/dining without leaking stale table from storage', () => {
  let launchedUrl = ''
  const storage = {
    active_dining_session: { storeId: '1', tableId: '2', tableNumber: 'A02' }
  }
  const wxMock = {
    getStorageSync(k) { return storage[k] || null },
    reLaunch({ url }) {
      launchedUrl = url
    }
  }
  const authMock = {
    checkSession: () => ({ role: 'CUSTOMER', userId: 10 })
  }

  const def = loadIndexPage({}, authMock, wxMock)
  const page = createPageInstance(def)

  page.onShow()

  assert.equal(launchedUrl, '/pages/dining/dining', 'Customer should be reLaunched to /pages/dining/dining without query table params')
})

// ----------------------------------------------------------------------------
// Test 6: onShow properly awaits loadSessionStatus and does not start polling if session is wiped
// ----------------------------------------------------------------------------
test('[REV-ADV-06] onShow awaits loadSessionStatus and does not start polling if session is terminated', async () => {
  let pollingStarted = false
  const apiMock = {
    async get(path) {
      if (path.includes('/customer/session/status')) {
        return {
          sessionStatus: 'PAID',
          currentDiningStage: 'CHECKED_OUT',
          orders: []
        }
      }
      return {}
    }
  }

  const page = createPageInstance(loadDiningPage(apiMock), {
    sessionId: 'sess_terminated_while_away',
    openid: 'cust_openid_123',
    tableId: '5',
    tableNumber: 'A05',
    diningStage: 'ORDERING',
    isTableAndPartyConfirmed: true
  })

  page.startStatusPolling = function() {
    pollingStarted = true
  }

  await page.onShow()

  assert.equal(page.data.sessionId, '', 'sessionId must be empty')
  assert.equal(pollingStarted, false, 'startStatusPolling must NOT be called if session was terminated')
})

// ----------------------------------------------------------------------------
// Test 7: onLoad does NOT resurrect old table from storage when backend check fails
// ----------------------------------------------------------------------------
test('[REV-ADV-07] onLoad does not resurrect old table from storage when backend session is inactive or errors', async () => {
  const storage = {
    active_dining_session: { storeId: '1', tableId: '2', tableNumber: 'A02' },
    customerOpenid: 'cust_openid_123',
    token: 'jwt_valid'
  }

  const wxMock = {
    getStorageSync(k) { return storage[k] || null },
    setStorageSync(k, v) { storage[k] = v },
    removeStorageSync(k) { delete storage[k] }
  }

  const apiMock = {
    async get(path) {
      if (path.includes('/customer/session/active')) {
        throw new Error('Network timeout or 500 error')
      }
      if (path.includes('/customer/tables')) {
        return [
          { id: 1, tableNumber: 'A01', status: 0 },
          { id: 2, tableNumber: 'A02', status: 0 }
        ]
      }
      return []
    },
    async post() {
      return {}
    }
  }

  const page = createPageInstance(loadDiningPage(apiMock, wxMock))

  // Customer opens mini program without QR code parameters
  await page.onLoad({})

  assert.notEqual(page.data.tableNumber, 'A02', 'Must NOT prefill or auto-bind old table A02 from storage')
  assert.equal(page.data.sessionId, '', 'sessionId must remain empty')
  assert.equal(page.data.isTableAndPartyConfirmed, false, 'isTableAndPartyConfirmed must be false')
  assert.equal(Boolean(page.data.tableAndPartyModalVisible), true, 'tableAndPartyModalVisible must be true')
  assert.equal(storage.active_dining_session, undefined, 'Stale active_dining_session must be cleared from storage')
})

// ----------------------------------------------------------------------------
// Test 8: confirmCheckout navigation idempotency and duplicate call suppression
// ----------------------------------------------------------------------------
test('[REV-ADV-08] confirmCheckout navigation is idempotent even if wx.showModal fires success and complete', async () => {
  let redirectCount = 0
  let reLaunchCount = 0
  const storage = {
    active_dining_session: { storeId: '1', tableId: '3', tableNumber: 'A03' }
  }

  const wxMock = {
    getStorageSync(k) { return storage[k] || null },
    removeStorageSync(k) { delete storage[k] },
    redirectTo({ success, complete }) {
      redirectCount++
      if (success) success()
      if (complete) complete()
    },
    reLaunch() {
      reLaunchCount++
    },
    showModal({ success, fail, complete }) {
      // WeChat client triggers success first, then complete
      if (success) success({ confirm: true })
      if (complete) complete()
    }
  }

  const apiMock = {
    async post(path) {
      if (path === '/customer/session/checkout') {
        return { sessionId: 'sess_123', sessionStatus: 'PAID' }
      }
      return {}
    }
  }

  const page = createPageInstance(loadDiningPage(apiMock, wxMock), {
    sessionId: 'sess_123',
    openid: 'cust_openid_123',
    diningStage: 'SERVED',
    grandTotalAmount: '120.00'
  })

  await page.confirmCheckout()

  assert.equal(redirectCount, 1, 'wx.redirectTo must be called exactly once despite multiple modal callbacks')
  assert.equal(reLaunchCount, 0, 'wx.reLaunch should not be called if redirectTo succeeded')
})

// ----------------------------------------------------------------------------
// Test 9: executeCopilotAction directly blocked when diningStage is CHECKED_OUT
// ----------------------------------------------------------------------------
test('[REV-ADV-09] executeCopilotAction is strictly blocked from modifying cart when CHECKED_OUT', () => {
  let toastMsg = ''
  const wxMock = {
    showToast({ title }) { toastMsg = title }
  }

  const page = createPageInstance(loadDiningPage({}, wxMock), {
    diningStage: 'CHECKED_OUT',
    isTableAndPartyConfirmed: false,
    cart: {}
  })

  page.executeCopilotAction({ dishId: 202, dishName: '秘制烤全鱼', unitPrice: 88, delta: 1 })

  assert.deepEqual(page.data.cart, {}, 'Cart must not be modified')
  assert.match(toastMsg, /已结账|选桌/, 'Toast must alert about checked-out state')
  assert.equal(page.data.tableAndPartyModalVisible, true, 'Table picker modal must be shown')
})

// ----------------------------------------------------------------------------
// Test 10: startRecord blocked when diningStage is CHECKED_OUT
// ----------------------------------------------------------------------------
test('[REV-ADV-10] startRecord is strictly blocked when diningStage is CHECKED_OUT', () => {
  let toastMsg = ''
  const wxMock = {
    showToast({ title }) { toastMsg = title }
  }

  const page = createPageInstance(loadDiningPage({}, wxMock), {
    diningStage: 'CHECKED_OUT',
    isTableAndPartyConfirmed: false,
    sessionId: ''
  })

  page.startRecord()

  assert.match(toastMsg, /已结账|重新选桌/, 'Toast must prompt customer')
  assert.equal(page.data.tableAndPartyModalVisible, true, 'Table modal must open')
})

// ----------------------------------------------------------------------------
// Test 11: openCheckoutModal blocked when diningStage is CHECKED_OUT
// ----------------------------------------------------------------------------
test('[REV-ADV-11] openCheckoutModal is blocked when diningStage is CHECKED_OUT', () => {
  let toastMsg = ''
  const wxMock = {
    showToast({ title }) { toastMsg = title }
  }

  const page = createPageInstance(loadDiningPage({}, wxMock), {
    diningStage: 'CHECKED_OUT',
    isTableAndPartyConfirmed: false,
    checkoutModalVisible: false
  })

  page.openCheckoutModal()

  assert.match(toastMsg, /已完成结账|已结账/, 'Toast must inform table is already checked out')
  assert.equal(page.data.checkoutModalVisible, false, 'Checkout modal must remain closed')
})

// ----------------------------------------------------------------------------
// Test 12: index.js resolveDiningParams parses Mini Program QR scene and snake_case keys
// ----------------------------------------------------------------------------
test('[REV-ADV-12] index.js resolveDiningParams successfully parses scene and snake_case table params', () => {
  const def = loadIndexPage()
  const page = createPageInstance(def)

  // 1. scene with underscore: "1_3" (store 1, table 3)
  const res1 = page.resolveDiningParams({ scene: '1_3' })
  assert.ok(res1, 'res1 must exist')
  assert.equal(res1.storeId, '1')
  assert.equal(res1.tableId, '3')

  // 2. scene with URL encoded query: "storeId%3D2%26tableId%3D4"
  const res2 = page.resolveDiningParams({ scene: encodeURIComponent('storeId=2&tableId=4') })
  assert.ok(res2, 'res2 must exist')
  assert.equal(res2.storeId, '2')
  assert.equal(res2.tableId, '4')

  // 3. snake_case options
  const res3 = page.resolveDiningParams({ store_id: 1, table_id: 5 })
  assert.ok(res3, 'res3 must exist')
  assert.equal(res3.storeId, '1')
  assert.equal(res3.tableId, '5')
})

// ----------------------------------------------------------------------------
// Test 13: onExitTable option 2 (退出清桌) resets state and displays table picker modal
// ----------------------------------------------------------------------------
test('[REV-ADV-13] onExitTable 退出清桌 executes resetCheckedOutSessionState and shows table picker', () => {
  let sheetSuccess = null
  let modalSuccess = null
  const storage = {
    active_dining_session: { storeId: '1', tableId: '2', tableNumber: 'A02' },
    customer_party_size: '2'
  }

  const wxMock = {
    showActionSheet({ success }) { sheetSuccess = success },
    showModal({ success }) { modalSuccess = success },
    getStorageSync(k) { return storage[k] || null },
    removeStorageSync(k) { delete storage[k] },
    showToast() {}
  }

  const page = createPageInstance(loadDiningPage({}, wxMock), {
    sessionId: 'sess_to_exit',
    tableId: '2',
    tableNumber: 'A02',
    hasActiveOrders: false,
    isTableAndPartyConfirmed: true,
    cart: { '1': { quantity: 1 } }
  })

  page.onExitTable()
  assert.ok(sheetSuccess, 'Action sheet must be shown')
  sheetSuccess({ tapIndex: 2 }) // Tap '退出清桌'

  assert.ok(modalSuccess, 'Confirm modal must be shown')
  modalSuccess({ confirm: true })

  assert.equal(page.data.sessionId, '', 'sessionId must be wiped')
  assert.equal(page.data.tableId, '', 'tableId must be wiped')
  assert.equal(page.data.isTableAndPartyConfirmed, false, 'isTableAndPartyConfirmed must be false')
  assert.equal(page.data.tableAndPartyModalVisible, true, 'table picker modal must be visible')
  assert.equal(storage.active_dining_session, undefined, 'Storage must be cleaned')
})

// ----------------------------------------------------------------------------
// Test 14: submitOrder detects remote session invalidation and resets state
// ----------------------------------------------------------------------------
test('[REV-ADV-14] submitOrder catches remote session ended error and triggers resetCheckedOutSessionState', async () => {
  const apiMock = {
    async post(path) {
      if (path.includes('/customer/session/order/submit')) {
        throw new Error('会话不存在或餐桌已清台')
      }
      return {}
    }
  }

  const page = createPageInstance(loadDiningPage(apiMock), {
    sessionId: 'sess_invalid_on_server',
    isTableAndPartyConfirmed: true,
    cartList: [{ dishId: 101, quantity: 1 }]
  })

  await page.submitOrder()

  assert.equal(page.data.sessionId, '', 'sessionId must be reset')
  assert.equal(page.data.isTableAndPartyConfirmed, false, 'isTableAndPartyConfirmed must be false')
  assert.equal(Boolean(page.data.tableAndPartyModalVisible), true, 'Table picker modal must open')
})

// ----------------------------------------------------------------------------
// Test 15: Concurrent onLoad and onShow lifecycle does not wipe scanned QR table
// ----------------------------------------------------------------------------
test('[REV-ADV-15] Concurrent onLoad and onShow lifecycle preserves scanned QR table without premature wipe', async () => {
  const apiMock = {
    async get(url) {
      if (url.includes('/customer/session/active')) {
        await new Promise((r) => setTimeout(r, 15))
        return { hasActiveSession: false }
      }
      if (url.includes('/customer/session/dishes')) return []
      if (url.includes('/customer/tables')) return [{ id: 3, tableNumber: 'A03', status: 0 }]
      if (url.includes('/customer/session/status')) return { sessionStatus: 'ACTIVE', currentDiningStage: 'ORDERING', orders: [] }
      return {}
    },
    async post(url) {
      if (url.includes('/customer/session/bind')) {
        await new Promise((r) => setTimeout(r, 10))
        return { sessionId: 'sess_table3', tableId: 3, tableNumber: 'A03', diningStage: 'ORDERING' }
      }
      return {}
    }
  }

  const page = createPageInstance(loadDiningPage(apiMock))

  // Simulate WeChat lifecycle where onLoad and onShow are called in immediate succession
  const pLoad = page.onLoad({ storeId: '1', tableId: '3' })
  const pShow = page.onShow()
  await Promise.all([pLoad, pShow])

  assert.equal(page.data.sessionId, 'sess_table3', 'sessionId must be bound to sess_table3')
  assert.equal(page.data.tableId, '3', 'tableId must remain 3')
  assert.equal(page.data.tableNumber, 'A03', 'tableNumber must be A03')
  assert.equal(page.data.isTableAndPartyConfirmed, true, 'isTableAndPartyConfirmed must be true')
  assert.equal(page.data.tableAndPartyModalVisible, false, 'table picker modal must remain closed')
  page.onUnload()
})

// ----------------------------------------------------------------------------
// Test 16: startCopilotRecord and doStartCopilotRecord are blocked when CHECKED_OUT
// ----------------------------------------------------------------------------
test('[REV-ADV-16] startCopilotRecord and doStartCopilotRecord are strictly blocked in CHECKED_OUT state', () => {
  let toastMsg = ''
  let modalShown = false
  const wxMock = {
    showToast({ title }) { toastMsg = title }
  }

  const page = createPageInstance(loadDiningPage({}, wxMock), {
    diningStage: 'CHECKED_OUT',
    copilotRecording: false
  })
  page.showTableAndPartyModal = () => { modalShown = true }

  page.startCopilotRecord()

  assert.equal(page.data.copilotRecording, false, 'copilotRecording must remain false')
  assert.equal(modalShown, true, 'Table picker modal must be triggered')
  assert.match(toastMsg, /已结账|选桌/, 'Toast must inform about checked out state')

  modalShown = false
  page.doStartCopilotRecord()
  assert.equal(page.data.copilotRecording, false, 'doStartCopilotRecord must also be blocked')
  assert.equal(modalShown, true, 'Table picker modal must be triggered by doStartCopilotRecord')
})

// ----------------------------------------------------------------------------
// Test 17: confirmTableAndParty resets diningStage from CHECKED_OUT to ORDERING
// ----------------------------------------------------------------------------
test('[REV-ADV-17] confirmTableAndParty resets diningStage from CHECKED_OUT to ORDERING and binds new table', async () => {
  let boundTableId = null
  const apiMock = {
    async post(url, data) {
      if (url.includes('/customer/session/bind')) {
        boundTableId = data.tableId
        return { sessionId: 'sess_new_table_4', tableId: 4, tableNumber: 'A04', diningStage: 'ORDERING' }
      }
      return {}
    },
    async get() { return [] }
  }

  const page = createPageInstance(loadDiningPage(apiMock), {
    diningStage: 'CHECKED_OUT',
    diningStageDesc: '已买单',
    sessionId: '',
    tableId: '',
    isTableAndPartyConfirmed: false
  })

  await page.confirmTableAndParty({ tableId: '4', partySize: '2' })

  assert.equal(page.data.diningStage, 'ORDERING', 'diningStage must be reset to ORDERING')
  assert.equal(page.data.tableId, '4', 'tableId must be 4')
  assert.equal(page.data.isTableAndPartyConfirmed, true, 'isTableAndPartyConfirmed must be true')
  assert.equal(boundTableId, 4, 'bindTable must be called with new tableId 4')
})

// ----------------------------------------------------------------------------
// Test 18: confirmCheckout resets cartPopupVisible and toggleCartPopup respects CHECKED_OUT
// ----------------------------------------------------------------------------
test('[REV-ADV-18] confirmCheckout resets cartPopupVisible and toggleCartPopup respects CHECKED_OUT', async () => {
  const apiMock = {
    async post(url) {
      if (url.includes('/customer/session/checkout')) {
        return { success: true }
      }
      return {}
    }
  }

  const page = createPageInstance(loadDiningPage(apiMock), {
    sessionId: 'sess_to_pay',
    diningStage: 'SERVED',
    grandTotalAmount: '128.00',
    cartPopupVisible: true
  })

  await page.confirmCheckout()

  assert.equal(page.data.cartPopupVisible, false, 'cartPopupVisible must be false after checkout')

  // Attempt to toggle popup while CHECKED_OUT
  page.toggleCartPopup()
  assert.equal(page.data.cartPopupVisible, false, 'toggleCartPopup must keep popup closed in CHECKED_OUT')
})

// ----------------------------------------------------------------------------
// Test 19: bindTable aborts cleanly when tableId is empty
// ----------------------------------------------------------------------------
test('[REV-ADV-19] bindTable aborts cleanly without API call when tableId is empty', async () => {
  let apiCalled = false
  const apiMock = {
    async post() {
      apiCalled = true
      return {}
    }
  }

  const page = createPageInstance(loadDiningPage(apiMock), {
    tableId: '',
    sessionId: ''
  })

  await page.bindTable()
  assert.equal(apiCalled, false, 'bindTable must not make API call when tableId is empty')
})

// ----------------------------------------------------------------------------
// Test 20: checkAndRestoreActiveSession releases empty un-ordered session
// ----------------------------------------------------------------------------
test('[REV-ADV-20] checkAndRestoreActiveSession releases empty session via cancel-empty and returns null', async () => {
  let cancelCalled = false
  let cancelledPayload = null
  const storage = {
    active_dining_session: { storeId: '1', tableId: '3', tableNumber: 'A03' }
  }

  const wxMock = {
    getStorageSync(k) { return storage[k] || null },
    setStorageSync(k, v) { storage[k] = v },
    removeStorageSync(k) { delete storage[k] }
  }

  const apiMock = {
    async get(path) {
      if (path.includes('/customer/session/active')) {
        return {
          hasActiveSession: true,
          sessionId: 'sess_empty_no_orders',
          tableId: '3',
          tableNumber: 'A03',
          storeId: '1',
          partySize: '2',
          hasActiveOrders: false,
          orderCount: 0
        }
      }
      return {}
    },
    async post(path, data) {
      if (path.includes('/customer/session/cancel-empty')) {
        cancelCalled = true
        cancelledPayload = data
        return { released: true }
      }
      return {}
    }
  }

  const page = createPageInstance(loadDiningPage(apiMock, wxMock), {
    storeId: '1',
    openid: 'openid_unorder_cust'
  })

  const res = await page.checkAndRestoreActiveSession()
  assert.equal(res, null, 'Unordered empty session must NOT be restored')
  assert.equal(cancelCalled, true, 'cancel-empty endpoint must be invoked')
  assert.equal(cancelledPayload.sessionId, 'sess_empty_no_orders')
  assert.equal(cancelledPayload.tableId, '3')
  assert.equal(storage.active_dining_session, undefined, 'Stale session storage must be cleared')
  assert.equal(page.data.activeSession, null)
})

// ----------------------------------------------------------------------------
// Test 21: onUnload releases empty table session when exiting before placing order
// ----------------------------------------------------------------------------
test('[REV-ADV-21] onUnload releases empty session if customer exits without ordering', async () => {
  let cancelCalled = false
  const storage = {
    active_dining_session: { storeId: '1', tableId: '2', tableNumber: 'A02' }
  }

  const wxMock = {
    getStorageSync(k) { return storage[k] || null },
    setStorageSync(k, v) { storage[k] = v },
    removeStorageSync(k) { delete storage[k] }
  }

  const apiMock = {
    async post(path) {
      if (path.includes('/customer/session/cancel-empty')) {
        cancelCalled = true
        return { released: true }
      }
      return {}
    }
  }

  const page = createPageInstance(loadDiningPage(apiMock, wxMock), {
    sessionId: 'sess_pre_exit',
    tableId: '2',
    storeId: '1',
    openid: 'cust_exit_openid',
    hasActiveOrders: false,
    orders: []
  })

  page.onUnload()
  assert.equal(cancelCalled, true, 'onUnload must fire cancel-empty for unplaced orders')
  assert.equal(storage.active_dining_session, undefined, 'active_dining_session must be wiped')
})

// ----------------------------------------------------------------------------
// Test 22: confirmTableAndParty blocks when selectedPartySize is empty
// ----------------------------------------------------------------------------
test('[REV-ADV-22] confirmTableAndParty blocks and toasts when partySize is not selected', async () => {
  let toastMsg = ''
  const wxMock = {
    showToast(opt) { toastMsg = opt.title }
  }

  const page = createPageInstance(loadDiningPage(null, wxMock), {
    selectedTableId: '1',
    selectedPartySize: '',
    isTableAndPartyConfirmed: false
  })

  let bindCalled = false
  page.bindTable = () => { bindCalled = true }

  await page.confirmTableAndParty()
  assert.equal(toastMsg, '请选择就餐人数', 'Must prompt customer to select party size')
  assert.equal(bindCalled, false, 'Must not proceed to bind table')
  assert.equal(page.data.isTableAndPartyConfirmed, false)
})

// ----------------------------------------------------------------------------
// Test 23: appendAiQuickChip dual-links quick chips to options matrix
// ----------------------------------------------------------------------------
test('[REV-ADV-23] appendAiQuickChip dual-links taste and avoid chips to options matrix', () => {
  let vibrateCount = 0
  const wxMock = {
    vibrateShort() { vibrateCount++ }
  }

  const page = createPageInstance(loadDiningPage(null, wxMock), {
    voiceText: '',
    selectedTastes: [],
    selectedAvoids: [],
    TASTE_OPTIONS: ['微辣酸香', '清淡免辣'],
    AVOID_OPTIONS: ['不吃香菜', '不吃葱蒜']
  })

  // 1. Append 微辣酸香 -> both voiceText and selectedTastes are updated
  page.appendAiQuickChip({ currentTarget: { dataset: { chip: '微辣酸香' } } })
  assert.equal(page.data.voiceText, '微辣酸香')
  assert.equal(JSON.stringify(page.data.selectedTastes), JSON.stringify(['微辣酸香']), 'selectedTastes must synchronize')

  // 2. Append 不要香菜 -> mapped to 不吃香菜 in selectedAvoids
  page.appendAiQuickChip({ currentTarget: { dataset: { chip: '不要香菜' } } })
  assert.equal(page.data.voiceText, '微辣酸香，不要香菜')
  assert.equal(JSON.stringify(page.data.selectedAvoids), JSON.stringify(['不吃香菜']), 'selectedAvoids must synchronize')

  // 3. No hardware vibration on chip click (zero jitter)
  assert.equal(vibrateCount, 0, 'Must NOT trigger physical vibrateShort')
})




