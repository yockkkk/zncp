const assert = require('node:assert/strict')
const fs = require('node:fs')
const path = require('node:path')
const test = require('node:test')
const vm = require('node:vm')

function loadDiningPage(apiMock = {}, wxOverrides = {}, options = {}) {
  const filename = path.join(__dirname, 'dining.js')
  const code = fs.readFileSync(filename, 'utf8')
  let definition

  const defaultWx = {
    showToast() {},
    showLoading() {},
    hideLoading() {},
    showModal({ success }) { if (success) success({ confirm: true }) },
    showActionSheet({ success }) { if (success) success({ tapIndex: 0 }) },
    scanCode({ success }) {},
    reLaunch() {},
    navigateTo() {},
    switchTab() {},
    getStorageSync(key) { return false },
    setStorageSync(key, val) {},
    removeStorageSync(key) {},
    getRecorderManager() { return null },
    ...wxOverrides
  }

  const localRequire = (request) => {
    if (request === '../../utils/api') return apiMock
    if (request === '../../config') return { BASE_URL: 'http://127.0.0.1:8080' }
    if (request === '../../utils/customerIdentity') {
      return {
        resolveCustomerIdentity: async () => ({
          openid: 'openid-challenger',
          unionid: 'unionid-challenger'
        })
      }
    }
    return require(request)
  }

  const sandbox = {
    Page(config) { definition = config },
    require: localRequire,
    wx: defaultWx,
    console: { log() {}, warn() {}, error() {} },
    Promise,
    Number,
    setTimeout,
    clearTimeout,
    setInterval,
    clearInterval
  }

  vm.runInNewContext(code, sandbox, { filename })
  return definition
}

function createPageInstance(definition, initialData = {}) {
  const instance = {
    ...definition,
    data: {
      ...definition.data,
      ...initialData
    },
    setData(updates) {
      if (this._isDestroyed) {
        // In real WeChat DevTools, calling setData on a destroyed page throws:
        // TypeError: Cannot read property '__subPageFrameEndTime__' of null
        throw new TypeError("Cannot read property '__subPageFrameEndTime__' of null")
      }
      Object.assign(this.data, updates)
    }
  }
  return instance
}

// Helper to evaluate the exact WXML condition for the floating cart bar
function isCartBarRendered(pageData) {
  // WXML: wx:if="{{ (activeTab === 'menu' || activeTab === 'ai') && cartCount > 0 }}"
  return (pageData.activeTab === 'menu' || pageData.activeTab === 'ai') && pageData.cartCount > 0
}

// ============================================================================
// MISSION ITEM 1: Cart Component Isolation
// ============================================================================
test('Cart Isolation Test 1: Floating cart bar is NEVER rendered on Tab 3 (我的桌单) under any cart count', () => {
  const definition = loadDiningPage({})
  const page = createPageInstance(definition)

  const cartCountsToTest = [0, 1, 2, 5, 10, 99, 999]
  const tabs = ['menu', 'ai', 'order']

  for (const tab of tabs) {
    for (const count of cartCountsToTest) {
      page.data.activeTab = tab
      page.data.cartCount = count

      const rendered = isCartBarRendered(page.data)
      if (tab === 'order') {
        assert.equal(rendered, false, `Cart bar must NOT be rendered on Tab 3 ('order') with cartCount=${count}`)
      } else {
        assert.equal(rendered, count > 0, `On ${tab}, cart bar should be rendered iff cartCount > 0`)
      }
    }
  }
})

test('Cart Isolation Test 2: Multi-step tab transitions and cart item operations maintain isolation', () => {
  const definition = loadDiningPage({})
  const page = createPageInstance(definition)

  // Initial state: menu tab, cart empty
  assert.equal(page.data.activeTab, 'menu')
  assert.equal(page.data.cartCount, 0)
  assert.equal(isCartBarRendered(page.data), false)

  // Step 1: Add item to cart on menu tab -> cart bar visible
  page.addToCart({ currentTarget: { dataset: { dish: { id: 101, name: '宫保鸡丁', price: 38 } } } })
  assert.equal(page.data.cartCount, 1)
  assert.equal(isCartBarRendered(page.data), true)

  // Step 2: Switch to AI tab -> cart bar remains visible
  page.switchTab({ currentTarget: { dataset: { tab: 'ai' } } })
  assert.equal(page.data.activeTab, 'ai')
  assert.equal(isCartBarRendered(page.data), true)

  // Step 3: Switch to Order tab (Tab 3) -> cart bar MUST be hidden
  page.switchTab({ currentTarget: { dataset: { tab: 'order' } } })
  assert.equal(page.data.activeTab, 'order')
  assert.equal(isCartBarRendered(page.data), false)

  // Step 4: Add more items via AI recommendation while technically activeTab was order (edge case)
  page.adoptAiDish({ currentTarget: { dataset: { dish: { dishId: 202, name: '麻婆豆腐', price: 22 } } } })
  assert.equal(page.data.cartCount, 2)
  assert.equal(isCartBarRendered(page.data), false, 'Still hidden on Tab 3 even if cartCount increases')

  // Step 5: Switch back to menu -> cart bar reappears
  page.switchTab({ currentTarget: { dataset: { tab: 'menu' } } })
  assert.equal(page.data.activeTab, 'menu')
  assert.equal(isCartBarRendered(page.data), true)

  // Step 6: Empty cart -> cart bar hides on menu tab too
  page.clearCart()
  assert.equal(page.data.cartCount, 0)
  assert.equal(isCartBarRendered(page.data), false)

  // Step 7: Switch back to order -> still hidden
  page.switchTab({ currentTarget: { dataset: { tab: 'order' } } })
  assert.equal(page.data.activeTab, 'order')
  assert.equal(isCartBarRendered(page.data), false)
})

test('Cart Isolation Test 3: Cart popup modal resets to hidden when switching to Tab 3', () => {
  const definition = loadDiningPage({})
  const page = createPageInstance(definition)

  // Add item and open popup
  page.addToCart({ currentTarget: { dataset: { dish: { id: 1, name: '米饭', price: 2 } } } })
  page.toggleCartPopup()
  assert.equal(page.data.cartPopupVisible, true, 'Popup should be visible after toggle')

  // Switch to Tab 3 (order)
  page.switchTab({ currentTarget: { dataset: { tab: 'order' } } })
  assert.equal(page.data.cartPopupVisible, false, 'Popup MUST be closed when switching to Tab 3')
  assert.equal(isCartBarRendered(page.data), false)

  // Toggle cart popup when cartCount is 0 should be no-op
  page.clearCart()
  page.toggleCartPopup()
  assert.equal(page.data.cartPopupVisible, false, 'Popup cannot open when cart is empty')
})


// ============================================================================
// MISSION ITEM 2: Polling Lifecycle & __subPageFrameEndTime__ Protection
// ============================================================================
test('Polling Lifecycle Test 1: Rapid onShow/onHide/onUnload cycles clean up timers cleanly', () => {
  const definition = loadDiningPage({})
  const page = createPageInstance(definition, { sessionId: 'sess-stress-1' })

  // Cycle 50 times rapidly
  for (let i = 0; i < 50; i++) {
    page.onShow()
    assert.ok(page._statusTimer, `_statusTimer must be active onShow (iter ${i})`)

    page.onHide()
    assert.equal(page._statusTimer, null, `_statusTimer must be null onHide (iter ${i})`)
  }

  // Final unmount
  page.onShow()
  assert.ok(page._statusTimer)
  page.onUnload()
  assert.equal(page._statusTimer, null, '_statusTimer must be null onUnload')
  assert.equal(page._isDestroyed, true)
  assert.equal(page._isVisible, false)
})

test('Polling Lifecycle Test 2: In-flight loadSessionStatus API response arriving AFTER onUnload does NOT throw __subPageFrameEndTime__', async () => {
  let resolveGet
  const slowApi = {
    get(url) {
      return new Promise((resolve) => {
        resolveGet = resolve
      })
    }
  }

  const definition = loadDiningPage(slowApi)
  const page = createPageInstance(definition, {
    sessionId: 'sess_slow',
    openid: 'openid_slow'
  })

  // Start polling / load session status
  const loadPromise = page.loadSessionStatus(true)
  assert.equal(page.data.orderLoading, true)

  // User leaves page before network returns!
  page.onUnload()
  assert.equal(page._isDestroyed, true)

  // Network finally returns with data
  resolveGet({
    tableNumber: 'A01',
    orders: [{ id: 1, status: 'COOKING', items: [] }],
    currentDiningStage: 'COOKING'
  })

  // Await the completion of the call.
  // Because page is destroyed, any call to page.setData() would throw
  // "Cannot read property '__subPageFrameEndTime__' of null".
  // The test passes IF it does NOT throw!
  await assert.doesNotReject(async () => {
    await loadPromise
  }, 'Should not throw __subPageFrameEndTime__ when unmounted')
})

test('Polling Lifecycle Test 3: In-flight bindTable() resolving after onUnload does not throw or start timer', async () => {
  let resolveBind
  const slowApi = {
    post(url, data) {
      return new Promise((resolve) => {
        resolveBind = resolve
      })
    }
  }

  const definition = loadDiningPage(slowApi)
  const page = createPageInstance(definition, {
    storeId: '1',
    tableId: '1',
    openid: 'openid-1'
  })

  const bindPromise = page.bindTable()

  // User navigates away immediately
  page.onUnload()
  assert.equal(page._isDestroyed, true)

  // Network returns
  resolveBind({
    sessionId: 'sess_late',
    tableNumber: 'A01',
    memberCount: 2
  })

  await assert.doesNotReject(async () => {
    await bindPromise
  })

  // Timer must NOT have been started for destroyed page
  assert.ok(!page._statusTimer, 'Timer must not be set on destroyed page')
  assert.equal(page.data.sessionId, '', 'Session ID should not be set on destroyed page')
})

test('Polling Lifecycle Test 4: Timer interval callback self-terminates if fired on hidden/destroyed instance', () => {
  const definition = loadDiningPage({})
  const page = createPageInstance(definition, { sessionId: 'sess-1' })

  page.onShow()
  assert.ok(page._statusTimer)

  // Simulate hidden state without calling onHide directly (e.g. edge race)
  page._isVisible = false

  // Force invoke startStatusPolling which should guard against !this._isVisible
  page.startStatusPolling()
  assert.equal(page._statusTimer, null, 'startStatusPolling should abort when not visible')
})


// ============================================================================
// MISSION ITEM 3: Table Switching Manual Input Validation & Modal Flow
// ============================================================================
test('Table Switching Test 1: Manual table input validation correctly accepts valid tables (A01-A06, V01, numeric aliases)', () => {
  const validInputs = [
    { input: 'A01', expectedId: '1' },
    { input: 'a01', expectedId: '1' },
    { input: 'A1',  expectedId: '1' },
    { input: '1',   expectedId: '1' },
    { input: 'A02', expectedId: '2' },
    { input: 'a2',  expectedId: '2' },
    { input: 'A03', expectedId: '3' },
    { input: 'A04', expectedId: '4' },
    { input: 'A05', expectedId: '5' },
    { input: 'A06', expectedId: '6' },
    { input: 'V01', expectedId: '7' },
    { input: 'v01', expectedId: '7' },
    { input: 'V1',  expectedId: '7' },
    { input: '7',   expectedId: '7' },
    { input: '  A05  ', expectedId: '5' } // Whitespace trimming
  ]

  for (const { input, expectedId } of validInputs) {
    let boundTableId = null
    const storageWritten = {}

    const wxMock = {
      showActionSheet({ success }) { success({ tapIndex: 0 }) },
      showModal({ success }) { success({ confirm: true, content: input }) },
      showToast() {},
      setStorageSync(key, val) { storageWritten[key] = val }
    }

    const definition = loadDiningPage({}, wxMock)
    const page = createPageInstance(definition, { storeId: '1', tableId: 'old' })
    page.bindTable = () => { boundTableId = page.data.tableId }

    page.onExitTable()

    assert.equal(page.data.tableId, expectedId, `Input '${input}' should resolve to tableId '${expectedId}'`)
    assert.equal(storageWritten['active_dining_session']?.tableId, expectedId)
    assert.equal(boundTableId, expectedId, `bindTable should be called with tableId '${expectedId}'`)
    assert.equal(page.data.sessionId, '')
  }
})

test('Table Switching Test 2: Manual table input validation strictly REJECTS invalid table codes', () => {
  const invalidInputs = [
    '',              // empty
    '   ',           // whitespace only
    'B01',           // non-existent zone B
    'B99',           // invalid table
    'A07',           // store only has A01-A06
    'A99',           // out of bounds
    'V02',           // only V01 exists
    'VIP',           // non-numeric random string
    'TABLE-1',       // invalid format
    '0',             // 0 is invalid table id
    '-5',            // negative
    'A01#special'    // special characters
  ]

  for (const input of invalidInputs) {
    let toastMessage = ''
    let bindCalled = false

    const wxMock = {
      showActionSheet({ success }) { success({ tapIndex: 0 }) },
      showModal({ success }) { success({ confirm: true, content: input }) },
      showToast(opts) { toastMessage = opts.title }
    }

    const definition = loadDiningPage({}, wxMock)
    const page = createPageInstance(definition, { storeId: '1', tableId: '1' })
    page.bindTable = () => { bindCalled = true }

    page.onExitTable()

    assert.equal(bindCalled, false, `Input '${input}' should NOT trigger bindTable`)
    assert.equal(page.data.tableId, '1', `Input '${input}' should keep original tableId`)
    assert.ok(toastMessage.includes('桌号无效'), `Input '${input}' should toast '桌号无效', got: '${toastMessage}'`)
  }
})

test('Table Switching Test 3: Modal cancelled (confirm: false) preserves current session intact', () => {
  let bindCalled = false
  const wxMock = {
    showActionSheet({ success }) { success({ tapIndex: 0 }) },
    showModal({ success }) { success({ confirm: false }) },
    showToast() {}
  }

  const definition = loadDiningPage({}, wxMock)
  const page = createPageInstance(definition, { storeId: '1', tableId: '1', sessionId: 'sess-active' })
  page.bindTable = () => { bindCalled = true }

  page.onExitTable()

  assert.equal(bindCalled, false)
  assert.equal(page.data.sessionId, 'sess-active')
  assert.equal(page.data.tableId, '1')
})

test('Table Switching Test 4: Exit and clear table (tapIndex 2) clears local session and resets state', () => {
  let removedStorageKey = null
  let toastTitle = ''

  const wxMock = {
    showActionSheet({ success }) { success({ tapIndex: 2 }) },
    showModal({ success }) { success({ confirm: true }) },
    removeStorageSync(key) { removedStorageKey = key },
    showToast(opts) { toastTitle = opts.title }
  }

  const definition = loadDiningPage({}, wxMock)
  const page = createPageInstance(definition, {
    storeId: '1',
    tableId: '1',
    tableNumber: 'A01',
    sessionId: 'sess-active',
    hasActiveOrders: true,
    diningStage: 'COOKING'
  })

  page.onExitTable()

  assert.equal(removedStorageKey, 'active_dining_session')
  assert.equal(page.data.sessionId, '')
  assert.equal(page.data.tableId, '')
  assert.equal(page.data.tableNumber, '')
  assert.equal(page.data.hasActiveOrders, false)
  assert.equal(page.data.diningStage, 'ORDERING')
  assert.equal(toastTitle, '已退出当前餐桌')
})
