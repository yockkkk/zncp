const assert = require('node:assert/strict')
const fs = require('node:fs')
const path = require('node:path')
const test = require('node:test')
const vm = require('node:vm')

/**
 * Loads dining.js in a clean Node VM sandbox with mock dependencies.
 */
function loadDiningPage(apiMock = {}, wxOverrides = {}) {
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
    ...wxOverrides
  }

  const localRequire = (request) => {
    if (request === '../../utils/api') return apiMock
    if (request === '../../config') return { BASE_URL: 'http://127.0.0.1:8080' }
    if (request === '../../utils/customerIdentity') {
      return {
        resolveCustomerIdentity: async () => ({ openid: 'openid_m1_guard_cust', unionid: '' }),
        getCustomerProfile: () => ({ name: '微信顾客', phone: '', dinerCount: 2 }),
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
    clearTimeout
  }, { filename })

  return definition
}

/**
 * Creates an instantiated Page object with realistic this.setData behavior.
 */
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

// =========================================================================
// TEST 1: Unclosable Table Modal Appears When Table/Party Size Unconfigured
// =========================================================================
test('[M1-TG-01] Unclosable table modal appears when no valid table/party size is configured', async () => {
  const page = createPageInstance(loadDiningPage({
    get(url) {
      if (url.includes('/customer/session/dishes')) return Promise.resolve([])
      return Promise.resolve({})
    }
  }, {
    getStorageSync(key) {
      // Simulate clean state without cached table session
      if (key === 'active_dining_session') return null
      return null
    }
  }), {
    tableId: '',
    sessionId: '',
    isTableAndPartyConfirmed: false
  })

  // Customer enters dining page without QR options
  await page.onLoad({})

  // Modal must be visible and confirmed state must be false
  const modalVisible = Boolean(page.data.tableAndPartyModalVisible || page.data.tablePickerVisible)
  assert.equal(modalVisible, true, 'Table and party size modal must be triggered on load when unassigned')
  assert.equal(Boolean(page.data.isTableAndPartyConfirmed), false, 'Table and party size must be unconfirmed initially')

  // Adversarial check: attempt to invoke dismiss/close handlers if present
  if (typeof page.closeTableAndPartyModal === 'function') {
    page.closeTableAndPartyModal()
    assert.equal(Boolean(page.data.tableAndPartyModalVisible || page.data.tablePickerVisible), true,
      'Table modal must be UNCLOSABLE while table/party size is unconfirmed')
  }
  if (typeof page.onBackdropTap === 'function') {
    page.onBackdropTap()
    assert.equal(Boolean(page.data.tableAndPartyModalVisible || page.data.tablePickerVisible), true,
      'Backdrop tap must NOT dismiss modal while unconfirmed')
  }
})

// =========================================================================
// TEST 2: addToCart Is Blocked and Modal Is Triggered If Unconfirmed
// =========================================================================
test('[M1-TG-02] addToCart is blocked and modal is triggered if unconfirmed', () => {
  let toastMessage = ''
  const wxMock = {
    showToast({ title }) {
      toastMessage = title
    }
  }

  const page = createPageInstance(loadDiningPage({}, wxMock), {
    tableId: '',
    sessionId: '',
    isTableAndPartyConfirmed: false,
    cart: {},
    cartList: [],
    cartCount: 0,
    cartTotal: '0.00',
    tableAndPartyModalVisible: false,
    tablePickerVisible: false
  })

  // Customer attempts to add dish 101 to cart before confirming table/diners
  page.addToCart({
    currentTarget: {
      dataset: {
        dish: { id: 101, name: '招牌精品五花肉', price: 48, stock: 10 }
      }
    }
  })

  // Verify cart remains completely empty
  assert.equal(page.data.cartCount, 0, 'Cart count must stay 0 when table/party size is unconfirmed')
  assert.equal(Object.keys(page.data.cart).length, 0, 'Cart object must stay empty')

  // Verify modal is triggered or kept visible
  const modalVisible = Boolean(page.data.tableAndPartyModalVisible || page.data.tablePickerVisible)
  assert.equal(modalVisible, true, 'Table modal must be triggered when addToCart is attempted while unconfirmed')

  // Verify toast warns the customer
  assert.match(toastMessage, /桌|就餐人数|确认/, 'Warning toast must instruct user to confirm table and diners')
})

// =========================================================================
// TEST 3: submitOrder Is Blocked If Unconfirmed
// =========================================================================
test('[M1-TG-03] submitOrder is blocked if unconfirmed', async () => {
  let orderSubmitted = false
  let toastMessage = ''

  const apiMock = {
    post(url, data) {
      if (url.includes('/customer/session/order/submit')) {
        orderSubmitted = true
      }
      return Promise.resolve({ orderId: 999 })
    }
  }

  const wxMock = {
    showToast({ title }) {
      toastMessage = title
    }
  }

  const page = createPageInstance(loadDiningPage(apiMock, wxMock), {
    tableId: '',
    sessionId: '',
    isTableAndPartyConfirmed: false,
    // Simulate pre-existing cart items (adversarial bypass test)
    cart: {
      101: { dishId: 101, name: '招牌精品五花肉', price: 48, quantity: 2 }
    },
    cartList: [
      { dishId: 101, name: '招牌精品五花肉', price: 48, quantity: 2 }
    ],
    cartCount: 2,
    cartTotal: '96.00',
    tableAndPartyModalVisible: false,
    tablePickerVisible: false
  })

  // Customer attempts to submit order while table/party size is unconfirmed
  await page.submitOrder()

  // Verify submission API was NEVER called
  assert.equal(orderSubmitted, false, 'Backend order submission API must NEVER be called while unconfirmed')

  // Verify modal is forced open
  const modalVisible = Boolean(page.data.tableAndPartyModalVisible || page.data.tablePickerVisible)
  assert.equal(modalVisible, true, 'Table modal must be displayed when submitOrder is attempted while unconfirmed')
})

// =========================================================================
// TEST 4: Confirming Table (A01) and Party Size (3) Unblocks Operations
// =========================================================================
test('[M1-TG-04] Confirming table (A01) and party size (3) unblocks addToCart and submitOrder', async () => {
  let bindApiPayload = null
  let submitApiPayload = null

  const apiMock = {
    get(url) {
      if (url.includes('/customer/session/dishes')) {
        return Promise.resolve([
          { id: 1, name: '招牌热炒', dishes: [{ id: 101, name: '招牌精品五花肉', price: 48, stock: 10 }] }
        ])
      }
      if (url.includes('/customer/session/status')) {
        return Promise.resolve({ orders: [], currentDiningStage: 'ORDERING' })
      }
      return Promise.resolve({})
    },
    post(url, data) {
      if (url.includes('/customer/session/bind')) {
        bindApiPayload = data
        return Promise.resolve({
          sessionId: 'sess_m1_guard_verified',
          tableId: data.tableId,
          tableNumber: 'A01',
          partySize: data.partySize,
          accumulatedTags: {}
        })
      }
      if (url.includes('/customer/session/order/submit')) {
        submitApiPayload = data
        return Promise.resolve({
          orderId: 1001,
          status: 'PENDING'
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
    tableAndPartyModalVisible: true,
    tablePickerVisible: true,
    cart: {},
    cartList: [],
    cartCount: 0,
    cartTotal: '0.00'
  })

  // 1. Customer selects table A01 (tableId: 1) and party size 3, then confirms
  if (typeof page.confirmTableAndParty === 'function') {
    await page.confirmTableAndParty({ tableId: 1, tableNumber: 'A01', partySize: 3 })
  } else if (typeof page.onConfirmTablePicker === 'function') {
    page.setData({ selectedTableId: 1, selectedPartySize: 3 })
    await page.onConfirmTablePicker()
  } else {
    // Fallback invocation using switchTableTo + partySize assignment
    page.setData({ partySize: 3, isTableAndPartyConfirmed: true })
    await page.switchTableTo('1', 1, 'A01')
  }

  // Verify confirmed state and session assignment
  assert.equal(Boolean(page.data.isTableAndPartyConfirmed), true, 'isTableAndPartyConfirmed must be true after confirmation')
  assert.equal(page.data.tableNumber, 'A01', 'Table number must be set to A01')
  assert.equal(Number(page.data.partySize), 3, 'Party size must be set to 3')
  assert.equal(page.data.sessionId, 'sess_m1_guard_verified', 'Session ID must be populated from backend response')

  // Modal must now be dismissed
  const modalVisible = Boolean(page.data.tableAndPartyModalVisible || page.data.tablePickerVisible)
  assert.equal(modalVisible, false, 'Table modal must be dismissed after confirmation')

  // 2. Customer adds dish 101 to cart (now unblocked!)
  page.addToCart({
    currentTarget: {
      dataset: {
        dish: { id: 101, name: '招牌精品五花肉', price: 48, stock: 10 }
      }
    }
  })

  assert.equal(page.data.cartCount, 1, 'Cart count must increase to 1 after confirmation')
  assert.equal(page.data.cart['101'].quantity, 1, 'Dish 101 must be present in cart with quantity 1')

  // 3. Customer submits order (now unblocked!)
  await page.submitOrder()

  assert.ok(submitApiPayload, 'Submit API must be invoked successfully')
  assert.equal(submitApiPayload.sessionId, 'sess_m1_guard_verified', 'Submit payload must contain confirmed sessionId')
  assert.equal(submitApiPayload.items.length, 1, 'Submit payload must contain ordered items')
  assert.equal(submitApiPayload.items[0].dishId, 101)

  // Verify cart cleared and tab switched
  assert.equal(page.data.cartCount, 0, 'Cart must be cleared after successful order submission')
  assert.equal(page.data.activeTab, 'order', 'Page tab must switch to order status view')
})
