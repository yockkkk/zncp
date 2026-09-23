const assert = require('node:assert')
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
    showModal({ success }) { if (success) success({ confirm: true }) },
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

function loadReviewPage(apiMock = {}, wxOverrides = {}, pagesMock = null) {
  const filename = path.join(__dirname, '..', 'review', 'review.js')
  const code = fs.readFileSync(filename, 'utf8')
  let definition

  const defaultWxMock = {
    showToast() {},
    showLoading() {},
    hideLoading() {},
    getStorageSync() { return null },
    setStorageSync() {},
    removeStorageSync() {},
    navigateBack() {},
    redirectTo() {},
    ...wxOverrides
  }

  const localRequire = (request) => {
    if (request === '../../utils/api') return apiMock
    if (request === '../../config') return { BASE_URL: 'http://127.0.0.1:8080' }
    return require(request)
  }

  const context = {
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
    clearTimeout
  }
  if (pagesMock) {
    context.getCurrentPages = pagesMock
  }

  vm.runInNewContext(code, context, { filename })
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

// ============================================================================
// Requirement R1: 结账后页面栈安全置换与旧桌单页面栈销毁
// ============================================================================

test('[R1-CHECKOUT-NAV] confirmCheckout uses wx.redirectTo (NOT wx.navigateTo) to enter order-history and destroy old dining stack', async () => {
  let navigatedUrl = ''
  let redirectedUrl = ''
  let navigateCalled = false
  let redirectCalled = false

  const wxMock = {
    showModal({ success }) {
      if (success) success({ confirm: true })
    },
    navigateTo({ url }) {
      navigateCalled = true
      navigatedUrl = url
    },
    redirectTo({ url }) {
      redirectCalled = true
      redirectedUrl = url
    }
  }

  const apiMock = {
    async post(path, data) {
      if (path === '/customer/session/checkout') {
        return { sessionId: data.sessionId, sessionStatus: 'PAID' }
      }
      return {}
    }
  }

  const page = createPageInstance(loadDiningPage(apiMock, wxMock), {
    sessionId: 'sess_checkout_nav_test',
    openid: 'cust_openid_123',
    diningStage: 'SERVED',
    grandTotalAmount: '128.50'
  })

  await page.confirmCheckout()

  assert.equal(navigateCalled, false, 'wx.navigateTo must NOT be used upon checkout')
  assert.equal(redirectCalled, true, 'wx.redirectTo must be used upon checkout')
  assert.equal(redirectedUrl, '/pages/order-history/order-history', 'Target page must be /pages/order-history/order-history')
})

test('[R1-REVIEW-NAV] Review onGoBack returns uniquely to order-history without resurrecting old dining page', () => {
  let redirectedUrl = ''
  let navigateBackCalled = false

  // Case A: Page stack has only review page (e.g. redirected or deep entry) -> redirects to order-history
  {
    const wxMock = {
      navigateBack() {
        navigateBackCalled = true
      },
      redirectTo({ url }) {
        redirectedUrl = url
      }
    }
    const page = createPageInstance(loadReviewPage({}, wxMock, () => [{ route: 'pages/review/review' }]))
    page.onGoBack()

    assert.equal(redirectedUrl, '/pages/order-history/order-history')
  }

  // Case B: Page stack has previous page which is NOT order-history (e.g. dining page) -> redirected to order-history
  {
    redirectedUrl = ''
    const wxMock = {
      navigateBack() {
        navigateBackCalled = true
      },
      redirectTo({ url }) {
        redirectedUrl = url
      }
    }
    const pagesMock = () => [
      { route: 'pages/dining/dining' },
      { route: 'pages/review/review' }
    ]
    const page = createPageInstance(loadReviewPage({}, wxMock, pagesMock))
    page.onGoBack()

    assert.equal(redirectedUrl, '/pages/order-history/order-history', 'Non-history prevPage must be redirected to order-history')
  }

  // Case C: Normal navigation stack: previous page is order-history -> safely calls navigateBack
  {
    navigateBackCalled = false
    redirectedUrl = ''
    const wxMock = {
      navigateBack() {
        navigateBackCalled = true
      },
      redirectTo({ url }) {
        redirectedUrl = url
      }
    }
    const pagesMock = () => [
      { route: 'pages/order-history/order-history' },
      { route: 'pages/review/review' }
    ]
    const page = createPageInstance(loadReviewPage({}, wxMock, pagesMock))
    page.onGoBack()

    assert.equal(navigateBackCalled, true, 'Normal stack returns safely to order-history via navigateBack')
  }
})

// ============================================================================
// Requirement R2: 就餐页面生命周期防呆与已结账状态强阻断
// ============================================================================

test('[R2-STATE-RESET] onShow in CHECKED_OUT state thoroughly wipes local internal state and stops status polling', async () => {
  let timerStopped = false
  const page = createPageInstance(loadDiningPage({}), {
    sessionId: 'sess_stale_paid_001',
    tableId: '2',
    tableNumber: 'A02',
    cart: { '101': { dishId: 101, name: '水煮牛肉', price: 58, quantity: 2 } },
    cartList: [{ dishId: 101, name: '水煮牛肉', price: 58, quantity: 2 }],
    cartCount: 2,
    cartTotal: '116.00',
    orders: [{ orderId: 501, status: 'SERVED' }],
    grandTotalQuantity: 2,
    grandTotalAmount: '116.00',
    isTableAndPartyConfirmed: true,
    diningStage: 'CHECKED_OUT',
    diningStageDesc: '已买单'
  })

  page._statusTimer = 9999
  page.stopStatusPolling = function() {
    this._statusTimer = null
    timerStopped = true
  }

  await page.onShow()

  // Verify all 8 fields required by R2 are thoroughly wiped
  assert.equal(page.data.sessionId, '', 'sessionId must be empty')
  assert.equal(page.data.tableId, '', 'tableId must be empty')
  assert.equal(page.data.tableNumber, '', 'tableNumber must be empty')
  assert.deepEqual(page.data.cart, {}, 'cart must be empty object')
  assert.deepEqual(page.data.orders, [], 'orders must be empty array')
  assert.equal(page.data.grandTotalQuantity, 0, 'grandTotalQuantity must be 0')
  assert.equal(page.data.grandTotalAmount, '0.00', 'grandTotalAmount must be 0.00')
  assert.equal(page.data.isTableAndPartyConfirmed, false, 'isTableAndPartyConfirmed must be false')

  // Verify polling was stopped and modal opened
  assert.equal(timerStopped, true, 'Polling must be stopped')
  assert.equal(Boolean(page.data.tableAndPartyModalVisible || page.data.tablePickerVisible), true, 'Table picker modal must pop open')
})

test('[R2-REMOTE-CHECKED-OUT] Background loadSessionStatus detects remote PAID/CHECKED_OUT and triggers state wipe', async () => {
  const apiMock = {
    async get(path) {
      if (path.includes('/customer/session/status')) {
        return {
          sessionStatus: 'PAID',
          currentDiningStage: 'CHECKED_OUT',
          currentDiningStageDesc: '已买单',
          orders: []
        }
      }
      return {}
    }
  }

  const page = createPageInstance(loadDiningPage(apiMock), {
    sessionId: 'sess_remote_checked_out',
    openid: 'cust_openid_123',
    tableId: '3',
    tableNumber: 'A03',
    cart: { '102': { dishId: 102, quantity: 1 } },
    orders: [{ orderId: 888 }],
    grandTotalQuantity: 1,
    grandTotalAmount: '38.00',
    isTableAndPartyConfirmed: true,
    diningStage: 'COOKING'
  })

  await page.loadSessionStatus(true)

  assert.equal(page.data.sessionId, '')
  assert.equal(page.data.tableId, '')
  assert.equal(page.data.tableNumber, '')
  assert.deepEqual(page.data.cart, {})
  assert.deepEqual(page.data.orders, [])
  assert.equal(page.data.grandTotalAmount, '0.00')
  assert.equal(page.data.isTableAndPartyConfirmed, false)
  assert.equal(Boolean(page.data.tableAndPartyModalVisible || page.data.tablePickerVisible), true)
})

test('[R2-INTERACTION-BLOCK] In CHECKED_OUT state, addToCart, submitOrder, and Copilot messages are strictly blocked', async () => {
  let toastMsg = ''
  const wxMock = {
    showToast({ title }) {
      toastMsg = title
    }
  }

  const page = createPageInstance(loadDiningPage({}, wxMock), {
    sessionId: 'sess_paid_attempt',
    diningStage: 'CHECKED_OUT',
    isTableAndPartyConfirmed: false,
    cart: {},
    cartList: [{ dishId: 101, quantity: 1 }]
  })

  // 1. addToCart blocked
  page.addToCart({ currentTarget: { dataset: { dish: { id: 101, name: '招牌红烧肉' } } } })
  assert.deepEqual(page.data.cart, {}, 'addToCart must be blocked in CHECKED_OUT')
  assert.match(toastMsg, /选桌|就餐人数/, 'Toast must prompt to select table')

  // 2. submitOrder blocked
  toastMsg = ''
  await page.submitOrder()
  assert.match(toastMsg, /选桌|就餐人数/, 'submitOrder must be blocked in CHECKED_OUT')

  // 3. sendCopilotMessage blocked
  toastMsg = ''
  page.setData({ copilotInput: '帮我加一份米饭并下单' })
  await page.sendCopilotMessage()
  assert.match(toastMsg, /结账|重新选桌|选择就餐桌位/, 'sendCopilotMessage must be blocked in CHECKED_OUT')
})

// ============================================================================
// Requirement R3: 离店桌台缓存彻底清理与用户登录凭证完好保留
// ============================================================================

test('[R3-STORAGE-ISOLATION] confirmCheckout clears active_dining_session and customer_party_size while keeping auth credentials intact', async () => {
  const storage = {
    token: 'jwt_token_abc123',
    customerToken: 'customer_jwt_token_xyz',
    user: '{"id":1,"name":"测试用户"}',
    customerOpenid: 'cust_openid_123',
    customerUnionid: 'cust_unionid_456',
    active_dining_session: { storeId: '1', tableId: '2', tableNumber: 'A02' },
    customer_party_size: '4',
    cart_draft: '{"101": 2}'
  }

  const wxMock = {
    getStorageSync(k) { return storage[k] || null },
    setStorageSync(k, v) { storage[k] = v },
    removeStorageSync(k) { delete storage[k] },
    showModal({ success }) { if (success) success({ confirm: true }) }
  }

  const apiMock = {
    async post(path, data) {
      if (path === '/customer/session/checkout') {
        return { sessionId: data.sessionId, sessionStatus: 'PAID' }
      }
      return {}
    }
  }

  const page = createPageInstance(loadDiningPage(apiMock, wxMock), {
    sessionId: 'sess_r3_test',
    openid: 'cust_openid_123',
    diningStage: 'SERVED',
    grandTotalAmount: '200.00'
  })

  await page.confirmCheckout()

  // 1. Dining and table session cache strictly cleared
  assert.equal(storage.active_dining_session, undefined, 'active_dining_session must be cleared from storage')
  assert.equal(storage.customer_party_size, undefined, 'customer_party_size must be cleared from storage')
  assert.equal(storage.cart_draft, undefined, 'cart_draft must be cleared from storage')

  // 2. Auth and identity credentials strictly intact
  assert.equal(storage.token, 'jwt_token_abc123', 'token must remain intact')
  assert.equal(storage.customerToken, 'customer_jwt_token_xyz', 'customerToken must remain intact')
  assert.equal(storage.user, '{"id":1,"name":"测试用户"}', 'user info must remain intact')
  assert.equal(storage.customerOpenid, 'cust_openid_123', 'customerOpenid must remain intact')
  assert.equal(storage.customerUnionid, 'cust_unionid_456', 'customerUnionid must remain intact')
})

test('[R3-NO-OLD-TABLE-PREFILL] Subsequent app entry after checkout does NOT prefill old table A02', async () => {
  const storage = {
    token: 'jwt_valid',
    customerOpenid: 'cust_openid_123'
    // active_dining_session is missing because user checked out previously
  }

  const wxMock = {
    getStorageSync(k) { return storage[k] || null },
    setStorageSync(k, v) { storage[k] = v },
    removeStorageSync(k) { delete storage[k] }
  }

  const apiMock = {
    async get(path) {
      if (path.includes('/customer/session/active')) {
        return { hasActiveSession: false }
      }
      if (path.includes('/customer/tables')) {
        return [
          { id: 1, tableNumber: 'A01', status: 0 },
          { id: 2, tableNumber: 'A02', status: 0 }
        ]
      }
      if (path.includes('/customer/session/dishes')) {
        return []
      }
      return {}
    }
  }

  const page = createPageInstance(loadDiningPage(apiMock, wxMock))

  // Customer re-enters dining page with empty options {} (no QR code scan)
  await page.onLoad({})

  // Must not lock or bind old table A02
  assert.notEqual(page.data.tableNumber, 'A02', 'Must not prefill old table A02')
  assert.equal(page.data.sessionId, '', 'Must not have active session')
  assert.equal(page.data.isTableAndPartyConfirmed, false, 'Must be unconfirmed')
  assert.equal(page.data.tableAndPartyModalVisible, true, 'Must display table picker modal to select a new table')
})

test('[R3-TABLE-RELEASE-REBIND] Freed table (status 0) can be re-bound smoothly by a customer', async () => {
  let bindPayload = null
  const apiMock = {
    async get(path) {
      if (path.includes('/customer/session/dishes')) return []
      if (path.includes('/customer/session/status')) return { orders: [], currentDiningStage: 'ORDERING' }
      return {}
    },
    async post(path, data) {
      if (path.includes('/customer/session/bind')) {
        bindPayload = data
        return {
          sessionId: 'sess_new_rebound_table',
          tableId: data.tableId,
          tableNumber: 'A02',
          partySize: data.partySize,
          accumulatedTags: {}
        }
      }
      return {}
    }
  }

  const page = createPageInstance(loadDiningPage(apiMock), {
    storeId: '1',
    tableId: '',
    sessionId: '',
    isTableAndPartyConfirmed: false,
    presetTables: [
      { id: 2, tableNumber: 'A02', status: 0 } // Waiter has cleared table to 0 (Free)
    ]
  })

  // Customer confirms table A02 with 2 diners
  await page.confirmTableAndParty({ tableId: '2', tableNumber: 'A02', partySize: '2' })

  assert.ok(bindPayload, 'bindTable must be called')
  assert.equal(bindPayload.tableId, 2)
  assert.equal(page.data.sessionId, 'sess_new_rebound_table')
  assert.equal(page.data.tableNumber, 'A02')
  assert.equal(page.data.isTableAndPartyConfirmed, true)
  assert.equal(page.data.tableAndPartyModalVisible, false)
})

// ============================================================================
// Requirement R4: 仅对“进行中未结账订单”保留智能续桌（唯一特例）
// ============================================================================

test('[R4-ACTIVE-SESSION-RESTORE] checkAndRestoreActiveSession restores table when customer has an active unbilled dining session', async () => {
  const apiMock = {
    async get(path) {
      if (path.includes('/customer/session/active')) {
        return {
          hasActiveSession: true,
          sessionId: 'sess_active_dining_456',
          tableId: '5',
          tableNumber: 'A05',
          storeId: '1',
          partySize: '3',
          hasActiveOrders: true,
          orderCount: 2,
          currentDiningStage: 'COOKING',
          currentDiningStageDesc: '制作中',
          grandTotalAmount: '158.00'
        }
      }
      if (path.includes('/customer/session/dishes')) return []
      if (path.includes('/customer/session/status')) {
        return {
          orders: [{ orderId: 101, status: 'COOKING' }],
          currentDiningStage: 'COOKING',
          grandTotalAmount: 158.00
        }
      }
      return {}
    }
  }

  const page = createPageInstance(loadDiningPage(apiMock), {
    storeId: '1',
    tableId: '',
    sessionId: ''
  })

  await page.onLoad({})

  assert.equal(page.data.sessionId, 'sess_active_dining_456', 'Active session must be restored')
  assert.equal(page.data.tableId, '5')
  assert.equal(page.data.tableNumber, 'A05')
  assert.equal(page.data.isTableAndPartyConfirmed, true)
  assert.equal(page.data.activeTab, 'order', 'Active order should switch tab to order view')

  page.stopStatusPolling()
})

test('[R4-INACTIVE-SESSION-REJECT] checkAndRestoreActiveSession clears stale storage when backend returns hasActiveSession = false', async () => {
  const storage = {
    active_dining_session: { storeId: '1', tableId: '8', tableNumber: 'V02' },
    customer_party_size: '6'
  }

  const wxMock = {
    getStorageSync(k) { return storage[k] || null },
    setStorageSync(k, v) { storage[k] = v },
    removeStorageSync(k) { delete storage[k] }
  }

  const apiMock = {
    async get(path) {
      if (path.includes('/customer/session/active')) {
        return { hasActiveSession: false }
      }
      if (path.includes('/customer/tables')) {
        return [{ id: 1, tableNumber: 'A01', status: 0 }]
      }
      if (path.includes('/customer/session/dishes')) return []
      return {}
    }
  }

  const page = createPageInstance(loadDiningPage(apiMock, wxMock), {
    storeId: '1',
    openid: 'cust_openid_123'
  })

  const active = await page.checkAndRestoreActiveSession()

  assert.equal(active, null, 'Active session must be null')
  assert.equal(storage.active_dining_session, undefined, 'Stale active_dining_session must be cleared from storage')
  assert.equal(storage.customer_party_size, undefined, 'Stale customer_party_size must be cleared from storage')
  assert.equal(page.data.activeSession, null)
})
