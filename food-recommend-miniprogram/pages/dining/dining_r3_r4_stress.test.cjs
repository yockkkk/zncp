const assert = require('node:assert/strict')
const fs = require('node:fs')
const path = require('node:path')
const test = require('node:test')
const vm = require('node:vm')

/**
 * Empirical Adversarial Stress Harness for Challenger Milestone 1 (Instance 2)
 * Scope: R3 (WeChat Auth & Diners Flow) and R4 (AI Copilot & Coherence)
 */

function loadDiningPage(apiMock, wxOverrides = {}) {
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
    hideHomeButton() {},
    ...wxOverrides
  }

  const localRequire = (request) => {
    if (request === '../../utils/api') return apiMock
    if (request === '../../config') return { BASE_URL: 'http://127.0.0.1:8080' }
    if (request === '../../utils/customerIdentity') {
      return {
        resolveCustomerIdentity: async () => ({
          openid: 'emp_openid_001',
          unionid: 'emp_unionid_001'
        }),
        getCustomerProfile: () => ({}),
        saveCustomerProfile: (p) => p,
        isCustomerProfileComplete: () => false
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

// =========================================================================
// AREA 1: STRESS TEST ORDER SUBMISSION WITHOUT CUSTOMER PROFILE (R3)
// =========================================================================

test('Empirical Area 1.1: Order submission succeeds without customer profile and never opens profile modal', async () => {
  const apiCalls = []
  let toastMsg = ''
  const api = {
    async post(path, data) {
      apiCalls.push({ path, data })
      if (path === '/customer/session/order/submit') {
        return { orderId: 888, status: 'PENDING' }
      }
      return {}
    },
    async get() {
      return {
        tableNumber: 'A01',
        orders: [{ id: 888, status: 'PENDING' }],
        currentDiningStage: 'ORDERING',
        grandTotalQuantity: 3,
        grandTotalAmount: 75.00
      }
    }
  }

  const wxMock = {
    showToast(opts) { toastMsg = opts && opts.title }
  }

  const page = createPageInstance(loadDiningPage(api, wxMock), {
    sessionId: 'sess_frictionless_01',
    openid: 'openid_frictionless_01',
    tableNumber: 'A01',
    // Completely empty customer profile
    customerName: '',
    customerPhone: '',
    customerPhoneMasked: '',
    profileModalVisible: false,
    cart: {
      '1': { dishId: 1, name: '招牌红烧肉', price: 58, quantity: 1 },
      '2': { dishId: 2, name: '米饭', price: 3, quantity: 2 }
    },
    cartList: [
      { dishId: 1, name: '招牌红烧肉', price: 58, quantity: 1 },
      { dishId: 2, name: '米饭', price: 3, quantity: 2 }
    ],
    cartCount: 3,
    cartTotal: '64.00',
    activeTab: 'menu'
  })

  await page.submitOrder()

  // 1. Assert order submission API was called
  const submitCall = apiCalls.find(c => c.path === '/customer/session/order/submit')
  assert.ok(submitCall, 'Must call /customer/session/order/submit')
  assert.equal(submitCall.data.sessionId, 'sess_frictionless_01')
  assert.equal(submitCall.data.openid, 'openid_frictionless_01')
  assert.equal(submitCall.data.items.length, 2)
  assert.equal(submitCall.data.items[0].dishId, 1)
  assert.equal(submitCall.data.items[0].quantity, 1)
  assert.equal(submitCall.data.items[1].dishId, 2)
  assert.equal(submitCall.data.items[1].quantity, 2)

  // 2. Assert profile modal was NEVER opened
  assert.equal(page.data.profileModalVisible, false, 'profileModalVisible MUST remain false')

  // 3. Assert cart is cleared and tab switched to order tracking
  assert.equal(page.data.cartCount, 0, 'Cart count should be reset to 0')
  assert.equal(page.data.activeTab, 'order', 'Active tab should switch to order')
  assert.equal(page.data.submitting, false, 'submitting lock must be released')
  assert.equal(toastMsg, '下单成功，已通知后厨制作！')
})

test('Empirical Area 1.2: Adversarial profile inputs (null, whitespace, oversize) do not block order', async () => {
  const adversarialCases = [
    { name: null, phone: null },
    { name: '   ', phone: '' },
    { name: 'A'.repeat(500), phone: 'invalid_phone' },
    { name: undefined, phone: undefined }
  ]

  for (const { name, phone } of adversarialCases) {
    const apiCalls = []
    const api = {
      async post(path, data) {
        apiCalls.push({ path, data })
        return { orderId: 999, status: 'PENDING' }
      },
      async get() { return { orders: [] } }
    }

    const page = createPageInstance(loadDiningPage(api), {
      sessionId: 'sess_adv_profile',
      openid: 'openid_adv_profile',
      customerName: name,
      customerPhone: phone,
      profileModalVisible: false,
      cartList: [{ dishId: 10, quantity: 2 }]
    })

    await page.submitOrder()

    const submitCall = apiCalls.find(c => c.path === '/customer/session/order/submit')
    assert.ok(submitCall, `Adversarial input (${name}, ${phone}) must not block submitOrder`)
    assert.equal(page.data.profileModalVisible, false, 'Profile modal must not open')
  }
})

test('Empirical Area 1.3: Concurrency and rapid double-click stress on submitOrder', async () => {
  let callCount = 0
  let resolveFirstCall
  const firstCallPromise = new Promise(resolve => { resolveFirstCall = resolve })

  const api = {
    async post(path, data) {
      if (path === '/customer/session/order/submit') {
        callCount++
        await firstCallPromise
        return { orderId: 100, status: 'PENDING' }
      }
      return {}
    },
    async get() { return { orders: [] } }
  }

  const page = createPageInstance(loadDiningPage(api), {
    sessionId: 'sess_burst',
    openid: 'openid_burst',
    cartList: [{ dishId: 5, quantity: 1 }],
    submitting: false
  })

  // Fire 15 concurrent calls while the first is pending
  const burst = []
  for (let i = 0; i < 15; i++) {
    burst.push(page.submitOrder())
  }

  resolveFirstCall()
  await Promise.all(burst)

  assert.equal(callCount, 1, 'Re-entrancy guard must strictly limit execution to 1 API call')
  assert.equal(page.data.submitting, false, 'submitting lock must be freed after completion')
})

test('Empirical Area 1.4: Empty cart edge case rejects submit without opening profile modal', async () => {
  let toastMsg = ''
  let postCount = 0
  const api = {
    async post() { postCount++; return {} }
  }
  const wxMock = {
    showToast(opts) { toastMsg = opts && opts.title }
  }

  const page = createPageInstance(loadDiningPage(api, wxMock), {
    sessionId: 'sess_empty_cart',
    openid: 'openid_empty_cart',
    cartList: [],
    cart: {},
    profileModalVisible: false
  })

  await page.submitOrder()

  assert.equal(postCount, 0, 'No post call should be made when cart is empty')
  assert.equal(toastMsg, '购物车为空，请先选菜')
  assert.equal(page.data.profileModalVisible, false, 'Profile modal must not open on empty cart')
})

test('Empirical Area 1.5: Unassigned table during submitOrder prompts table selection, never submits', async () => {
  let toastMsg = ''
  let postCount = 0
  const api = {
    async post() { postCount++; return {} }
  }
  const wxMock = {
    showToast(opts) { toastMsg = opts && opts.title }
  }

  const page = createPageInstance(loadDiningPage(api, wxMock), {
    sessionId: '',
    tableId: '',
    cartList: [{ dishId: 1, quantity: 1 }],
    tablePickerVisible: false,
    profileModalVisible: false
  })

  await page.submitOrder()

  assert.equal(postCount, 0, 'Must not post order when table is unassigned')
  assert.equal(page.data.tablePickerVisible, true, 'Must prompt user with table picker')
  assert.equal(page.data.profileModalVisible, false, 'Must not open profile modal')
  assert.equal(toastMsg, '请先选择就餐桌台')
})

// =========================================================================
// AREA 2: STRESS TEST PARTY SIZE SELECTION ACROSS ALL VALUES & RAPID SWITCHING (R3)
// =========================================================================

test('Empirical Area 2.1: Party size selection across all values: "1", "2", "3-4", "5+"', async () => {
  const expectedMappings = [
    { size: '1', expectedLabel: '1人', desc: '单人餐' },
    { size: '2', expectedLabel: '2人', desc: '双人餐' },
    { size: '3-4', expectedLabel: '3-4人', desc: '小聚' },
    { size: '5+', expectedLabel: '5人以上', desc: '聚餐' }
  ]

  for (const item of expectedMappings) {
    const bindCalls = []
    const storage = {}
    const api = {
      async post(path, data) {
        if (path === '/customer/session/bind') {
          bindCalls.push(data)
          return { sessionId: 'sess_p_' + item.size }
        }
        return {}
      }
    }
    const wxMock = {
      setStorageSync(k, v) { storage[k] = v },
      getStorageSync(k) { return storage[k] || null },
      showToast() {}
    }

    const page = createPageInstance(loadDiningPage(api, wxMock), {
      sessionId: 'sess_party_check',
      storeId: '1',
      tableId: '3',
      openid: 'openid_party_test',
      partySize: '2',
      partySizeText: '2人',
      partySizeModalVisible: true
    })

    await page.onSelectPartySize({ currentTarget: { dataset: { size: item.size } } })

    assert.equal(page.data.partySize, item.size, `partySize must match ${item.size}`)
    assert.equal(page.data.partySizeText, item.expectedLabel, `partySizeText must match ${item.expectedLabel}`)
    assert.equal(page.data.partySizeModalVisible, false, 'Modal must close on selection')
    assert.equal(storage.customer_party_size, item.size, `Storage must persist ${item.size}`)

    assert.equal(bindCalls.length, 1, 'Must sync selection to backend bind session')
    assert.equal(bindCalls[0].peopleCount, item.size, `peopleCount in request must be ${item.size}`)
    assert.equal(bindCalls[0].storeId, 1)
    assert.equal(bindCalls[0].tableId, 3)
  }
})

test('Empirical Area 2.2: Rapid 50-cycle party size switching stress and final state convergence', async () => {
  const values = ['1', '2', '3-4', '5+']
  const storage = {}
  const bindHistory = []

  const api = {
    async post(path, data) {
      if (path === '/customer/session/bind') {
        bindHistory.push(data.peopleCount)
        return { sessionId: 'sess_rapid' }
      }
      return {}
    }
  }
  const wxMock = {
    setStorageSync(k, v) { storage[k] = v },
    getStorageSync(k) { return storage[k] || null },
    showToast() {}
  }

  const page = createPageInstance(loadDiningPage(api, wxMock), {
    sessionId: 'sess_rapid',
    storeId: '1',
    tableId: '5',
    openid: 'openid_rapid',
    partySize: '2',
    partySizeModalVisible: true
  })

  // Rapidly switch 50 times
  let expectedFinal = ''
  for (let i = 0; i < 50; i++) {
    const pick = values[i % values.length]
    expectedFinal = pick
    await page.onSelectPartySize({ currentTarget: { dataset: { size: pick } } })
  }

  assert.equal(page.data.partySize, expectedFinal)
  assert.equal(storage.customer_party_size, expectedFinal)
  assert.equal(bindHistory.length, 50)
  assert.equal(bindHistory[49], expectedFinal)
})

test('Empirical Area 2.3: Party size selection without active session updates state & storage, deferred to bindTable', async () => {
  const bindCalls = []
  const storage = {}
  const api = {
    async post(path, data) {
      if (path === '/customer/session/bind') {
        bindCalls.push(data)
        return { sessionId: 'sess_new_bound', tableNumber: 'A04', accumulatedTags: {} }
      }
      return {}
    },
    async get() { return { orders: [] } }
  }
  const wxMock = {
    setStorageSync(k, v) { storage[k] = v },
    getStorageSync(k) { return storage[k] || null },
    showToast() {}
  }

  const page = createPageInstance(loadDiningPage(api, wxMock), {
    sessionId: '', // Not yet bound!
    storeId: '1',
    tableId: '4',
    openid: 'openid_deferred',
    partySize: '2'
  })

  // User selects '5+' before table session is bound
  await page.onSelectPartySize({ currentTarget: { dataset: { size: '5+' } } })

  assert.equal(page.data.partySize, '5+')
  assert.equal(page.data.partySizeText, '5人以上')
  assert.equal(storage.customer_party_size, '5+')
  assert.equal(bindCalls.length, 0, 'Must NOT make network call if sessionId is empty')

  // Now table binding occurs
  await page.bindTable()

  assert.equal(bindCalls.length, 1, 'bindTable must execute and forward peopleCount')
  assert.equal(bindCalls[0].peopleCount, '5+', 'Forwarded peopleCount must match previously chosen 5+')
  assert.equal(page.data.sessionId, 'sess_new_bound')
})

test('Empirical Area 2.4: Party size persistence across cold page load', async () => {
  const storage = {
    customer_party_size: '3-4'
  }
  const wxMock = {
    getStorageSync(k) { return storage[k] || null },
    setStorageSync(k, v) { storage[k] = v }
  }

  const page = createPageInstance(loadDiningPage({}, wxMock), {})
  await page.onLoad({})

  assert.equal(page.data.partySize, '3-4', 'onLoad must restore partySize from storage')
  assert.equal(page.data.partySizeText, '3-4人', 'onLoad must compute partySizeText correctly')
})

// =========================================================================
// AREA 3: STRESS TEST COPILOT CHAT SESSIONID GUARD & COHERENCE (R4)
// =========================================================================

/**
 * Spring Boot @NotBlank Oracle Simulator
 * Mirrors exact backend constraint:
 *   @NotBlank(message = "sessionId 不能为空")
 *   private String sessionId;
 */
function springNotBlankOracle(request) {
  if (request.sessionId === undefined || request.sessionId === null) {
    throw new Error('ORACLE_VIOLATION: sessionId is null or undefined (violates @NotBlank)')
  }
  if (typeof request.sessionId !== 'string') {
    throw new Error('ORACLE_VIOLATION: sessionId is not a string')
  }
  if (request.sessionId.trim().length === 0) {
    throw new Error('ORACLE_VIOLATION: sessionId is empty or whitespace (violates @NotBlank)')
  }
  return true
}

test('Empirical Area 3.1: Copilot chat with unassigned table (sessionId="", tableId="") strictly guarded from backend', async () => {
  const interceptedChatRequests = []
  let toastMsg = ''

  const api = {
    async post(path, data) {
      if (path === '/customer/copilot/chat') {
        springNotBlankOracle(data)
        interceptedChatRequests.push(data)
        return { reply: 'ok' }
      }
      return {}
    }
  }
  const wxMock = {
    showToast(opts) { toastMsg = opts && opts.title }
  }

  const page = createPageInstance(loadDiningPage(api, wxMock), {
    sessionId: '',
    tableId: '',
    tablePickerVisible: false,
    copilotInput: '加2份米饭'
  })

  await page.sendCopilotMessage()

  // 1. Assert backend chat API was NOT called
  assert.equal(interceptedChatRequests.length, 0, 'Chat request MUST NOT be dispatched when unassigned')

  // 2. Assert friendly prompt and fallback picker opened
  assert.equal(toastMsg, '请先选择就餐桌位')
  assert.equal(page.data.tablePickerVisible, true, 'tablePickerVisible must be set to true')
  assert.equal(page.data.copilotLoading, false, 'copilotLoading must remain false')
})

test('Empirical Area 3.2: Copilot chat with tableId set but sessionId unbound auto-binds before chat', async () => {
  const interceptedChatRequests = []
  const bindCalls = []

  const api = {
    async post(path, data) {
      if (path === '/customer/session/bind') {
        bindCalls.push(data)
        return {
          sessionId: 'sess_auto_bound_99',
          tableNumber: 'A03',
          accumulatedTags: {}
        }
      }
      if (path === '/customer/copilot/chat') {
        // Run against backend Oracle
        springNotBlankOracle(data)
        interceptedChatRequests.push(data)
        return {
          reply: '好的，正在为您添加2份优质大米饭',
          actionCard: {
            action: 'CART_ADD',
            dishId: 205,
            dishName: '优质大米饭',
            delta: 2,
            unitPrice: 3.0,
            requireConfirm: false
          }
        }
      }
      return {}
    },
    async get() { return { orders: [] } }
  }

  const page = createPageInstance(loadDiningPage(api), {
    sessionId: '', // Unbound session
    tableId: '3',  // Table assigned
    storeId: '1',
    tableNumber: 'A03',
    openid: 'openid_autobind_test',
    cart: {},
    copilotInput: '来两碗米饭'
  })

  await page.sendCopilotMessage()

  // 1. Assert bindTable was triggered first
  assert.equal(bindCalls.length, 1, 'Must auto-bind table session')
  assert.equal(bindCalls[0].tableId, 3)

  // 2. Assert chat was dispatched with valid sessionId
  assert.equal(interceptedChatRequests.length, 1, 'Chat request must be sent once bound')
  assert.equal(interceptedChatRequests[0].sessionId, 'sess_auto_bound_99')
  assert.ok(interceptedChatRequests[0].sessionId.length > 0)
  assert.equal(interceptedChatRequests[0].message, '来两碗米饭')

  // 3. Assert cart is reactively updated
  assert.equal(page.data.cart['205'].quantity, 2)
  assert.equal(page.data.cartCount, 2)
})

test('Empirical Area 3.3: Copilot chat with failed auto-bind aborts chat and never sends empty sessionId', async () => {
  const interceptedChatRequests = []
  let toastMsg = ''

  const api = {
    async post(path, data) {
      if (path === '/customer/session/bind') {
        throw new Error('Network timeout')
      }
      if (path === '/customer/copilot/chat') {
        springNotBlankOracle(data)
        interceptedChatRequests.push(data)
        return {}
      }
      return {}
    }
  }
  const wxMock = {
    showToast(opts) { toastMsg = opts && opts.title }
  }

  const page = createPageInstance(loadDiningPage(api, wxMock), {
    sessionId: '',
    tableId: '2',
    copilotInput: '加菜'
  })

  await page.sendCopilotMessage()

  // Must not call chat when bind failed
  assert.equal(interceptedChatRequests.length, 0, 'Must abort chat if bind failed')
  assert.equal(page.data.tablePickerVisible, true)
  assert.equal(toastMsg, '请先选择就餐桌位')
})

test('Empirical Area 3.4: 100-turn stress test on bound Copilot chat against Spring @NotBlank Oracle', async () => {
  const oracleLog = []
  const queries = [
    '来一份清蒸鲈鱼',
    '加两份米饭',
    '不要香菜',
    '催一下菜',
    '减一份米饭',
    '清空购物车',
    '推荐点招牌菜',
    '微辣可以吗'
  ]

  const api = {
    async post(path, data) {
      if (path === '/customer/copilot/chat') {
        springNotBlankOracle(data)
        oracleLog.push({
          sessionId: data.sessionId,
          message: data.message,
          valid: true
        })
        return {
          reply: `已处理您的诉求: ${data.message}`,
          actionCard: null
        }
      }
      return {}
    }
  }

  const page = createPageInstance(loadDiningPage(api), {
    sessionId: 'sess_long_running_stress_001',
    tableId: '1',
    tableNumber: 'A01',
    storeId: '1',
    openid: 'openid_stress_001',
    cart: {}
  })

  for (let i = 0; i < 100; i++) {
    const q = queries[i % queries.length] + ` [seq:${i}]`
    page.setData({ copilotInput: q })
    await page.sendCopilotMessage()
  }

  assert.equal(oracleLog.length, 100, 'All 100 messages must be dispatched and pass Oracle')
  for (let i = 0; i < 100; i++) {
    assert.equal(oracleLog[i].sessionId, 'sess_long_running_stress_001')
    assert.ok(oracleLog[i].sessionId.trim().length > 0)
  }
})

test('Empirical Area 3.5: Table switch updates Copilot sessionId to new table session, preventing stale binding', async () => {
  const sentSessions = []
  const storage = {}

  const api = {
    async post(path, data) {
      if (path === '/customer/session/bind') {
        return {
          sessionId: 'sess_' + data.tableId,
          tableNumber: 'T0' + data.tableId,
          accumulatedTags: {}
        }
      }
      if (path === '/customer/copilot/chat') {
        springNotBlankOracle(data)
        sentSessions.push(data.sessionId)
        return { reply: 'ok', actionCard: null }
      }
      return {}
    },
    async get() { return { orders: [] } }
  }

  const wxMock = {
    setStorageSync(k, v) { storage[k] = v },
    getStorageSync(k) { return storage[k] || null },
    showToast() {}
  }

  const page = createPageInstance(loadDiningPage(api, wxMock), {
    sessionId: 'sess_1',
    tableId: '1',
    tableNumber: 'A01',
    storeId: '1',
    openid: 'openid_switch_copilot'
  })

  // Chat on Table 1
  page.setData({ copilotInput: '在1号桌点餐' })
  await page.sendCopilotMessage()
  assert.equal(sentSessions[0], 'sess_1')

  // Switch to Table 2 (tableId: 2)
  await page.switchTableTo('1', '2', 'A02')
  assert.equal(page.data.sessionId, 'sess_2')

  // Chat on Table 2
  page.setData({ copilotInput: '换到2号桌后加米饭' })
  await page.sendCopilotMessage()
  assert.equal(sentSessions[1], 'sess_2', 'Copilot must use new table session sess_2')

  // Switch to Table 7 (V01)
  await page.switchTableTo('1', '7', 'V01')
  assert.equal(page.data.sessionId, 'sess_7')

  // Chat on Table 7
  page.setData({ copilotInput: '包厢服务' })
  await page.sendCopilotMessage()
  assert.equal(sentSessions[2], 'sess_7', 'Copilot must use new table session sess_7')
})

test('Empirical Area 3.6: Rapid concurrent sendCopilotMessage calls are debounced by copilotLoading', async () => {
  let callCount = 0
  let finishFirstCall
  const hangPromise = new Promise(resolve => { finishFirstCall = resolve })

  const api = {
    async post(path, data) {
      if (path === '/customer/copilot/chat') {
        callCount++
        await hangPromise
        return { reply: 'done' }
      }
      return {}
    }
  }

  const page = createPageInstance(loadDiningPage(api), {
    sessionId: 'sess_debounce_test',
    tableId: '1',
    copilotInput: '催单',
    copilotLoading: false
  })

  // Fire 10 rapid calls
  const promises = []
  for (let i = 0; i < 10; i++) {
    promises.push(page.sendCopilotMessage())
  }

  finishFirstCall()
  await Promise.all(promises)

  assert.equal(callCount, 1, 'Only 1 chat request should be in-flight; subsequent rapid clicks discarded')
  assert.equal(page.data.copilotLoading, false)
})

test('Empirical Area 3.7: Empty, whitespace, or null copilotInput is completely ignored without network call', async () => {
  let callCount = 0
  const api = {
    async post() { callCount++; return {} }
  }

  const page = createPageInstance(loadDiningPage(api), {
    sessionId: 'sess_valid',
    tableId: '1'
  })

  const blanks = ['', '   ', '\t\n', null, undefined]
  for (const b of blanks) {
    page.setData({ copilotInput: b })
    await page.sendCopilotMessage()
  }

  assert.equal(callCount, 0, 'Blank inputs must never trigger network call')
})
