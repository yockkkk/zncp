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
    removeStorageSync() {},
    showModal({ success }) { if (success) success({ confirm: true }) },
    getRecorderManager() { return null },
    ...wxOverrides
  }

  const localRequire = (request) => {
    if (request === '../../utils/api') return apiMock
    if (request === '../../config') return { BASE_URL: 'http://127.0.0.1:8080' }
    if (request === '../../utils/customerIdentity') {
      return {
        resolveCustomerIdentity: async () => ({
          openid: 'openid-m1-test',
          unionid: ''
        }),
        getCustomerProfile: () => ({ name: '测试顾客', phone: '13812345678', dinerCount: 2 }),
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
    Boolean,
    Array,
    Object,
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

// =========================================================================
// Feature 1: Multi-turn Spec Clarification
// =========================================================================

test('[M1-F1] Multi-turn Spec Clarification: clarificationContext is sent and options rendered', async () => {
  const capturedCalls = []
  const apiMock = {
    async post(url, payload) {
      capturedCalls.push({ url, payload })
      if (url === '/customer/copilot/chat') {
        if (!payload.clarificationContext) {
          return {
            reply: '请问这份烤鱼您需要什么辣度？',
            clarificationContext: {
              dishId: 101,
              dishName: '巫山烤鱼',
              unitPrice: 88,
              delta: 1,
              pendingField: 'spiciness'
            },
            clarificationOptions: ['微辣', '中辣', '特辣']
          }
        }
        return {
          reply: '已为您将微辣巫山烤鱼加入购物车！',
          clarificationContext: null,
          actionCard: {
            action: 'CART_ADD',
            dishId: 101,
            dishName: '巫山烤鱼',
            specification: '微辣',
            delta: 1,
            unitPrice: 88
          }
        }
      }
      return {}
    }
  }

  const page = createPageInstance(loadDiningPage(apiMock), {
    sessionId: 'sess_spec_clarify',
    openid: 'openid_user_1',
    storeId: '1',
    tableId: '1',
    tableNumber: 'A01',
    copilotInput: '来一份烤鱼',
    copilotMessages: []
  })

  // Turn 1: user asks for fish
  await page.sendCopilotMessage()

  assert.equal(capturedCalls.length, 1)
  assert.equal(capturedCalls[0].payload.clarificationContext, undefined)
  assert.equal(page.data.clarificationContext.dishName, '巫山烤鱼')
  assert.equal(page.data.clarificationContext.pendingField, 'spiciness')

  const msg1 = page.data.copilotMessages[page.data.copilotMessages.length - 1]
  assert.deepEqual(msg1.clarificationOptions, ['微辣', '中辣', '特辣'])

  // Turn 2: user taps a clarification pill
  page.onSelectClarificationOption({ currentTarget: { dataset: { option: '微辣' } } })
  await new Promise(r => setTimeout(r, 10))

  assert.equal(capturedCalls.length, 2)
  assert.equal(capturedCalls[1].payload.message, '微辣')
  assert.equal(capturedCalls[1].payload.clarificationContext.dishId, 101)
  assert.equal(page.data.clarificationContext, null)
  assert.equal(page.data.cart['101'].specification, '微辣')
  assert.equal(page.data.cart['101'].quantity, 1)
})

// =========================================================================
// Feature 2: Specification in Cart & Order
// =========================================================================

test('[M1-F2] Specification in Cart & Order: updateCartItem and submitOrder pass specification', async () => {
  let submittedPayload = null
  const apiMock = {
    async post(url, payload) {
      if (url === '/customer/session/order/submit') {
        submittedPayload = payload
        return { orderId: 501, recordId: 501, totalAmount: 76 }
      }
      return {}
    }
  }

  const page = createPageInstance(loadDiningPage(apiMock), {
    sessionId: 'sess_order_spec',
    openid: 'openid_user_2',
    storeId: '1',
    tableId: '2',
    cart: {},
    cartList: []
  })

  // Add item with custom specification
  page.updateCartItem({
    id: 102,
    name: '农家小炒肉',
    price: 38,
    stock: 20
  }, 2, '免葱微辣')

  assert.equal(page.data.cart['102'].specification, '免葱微辣')
  assert.equal(page.data.cartList[0].specification, '免葱微辣')

  // Submit order
  await page.submitOrder()

  assert.ok(submittedPayload, 'submitOrder must post to backend')
  assert.equal(submittedPayload.items.length, 1)
  assert.equal(submittedPayload.items[0].dishId, 102)
  assert.equal(submittedPayload.items[0].specification, '免葱微辣')
})

// =========================================================================
// Feature 3: Dynamic Suggestion Chips
// =========================================================================

test('[M1-F3] Dynamic Suggestion Chips: response updates suggestionChips in data', async () => {
  const apiMock = {
    async post(url) {
      if (url === '/customer/copilot/chat') {
        return {
          reply: '您已点单，后厨正在烹饪中！您可以随时查询进度或加菜。',
          suggestionChips: ['⏱️ 查看制作耗时', '🌶️ 加份剁椒鱼头', '🔔 呼叫服务员']
        }
      }
      return {}
    }
  }

  const page = createPageInstance(loadDiningPage(apiMock), {
    sessionId: 'sess_chips_dyn',
    openid: 'openid_user_3',
    copilotInput: '查后厨进度'
  })

  await page.sendCopilotMessage()

  assert.deepEqual(page.data.suggestionChips, ['⏱️ 查看制作耗时', '🌶️ 加份剁椒鱼头', '🔔 呼叫服务员'])
})

// =========================================================================
// Feature 4: Dish Highlight & Category Auto-Scroll
// =========================================================================

test('[M1-F4] Dish Highlight & Category Auto-Scroll: switches category and sets scroll target', () => {
  const page = createPageInstance(loadDiningPage({}), {
    categories: [
      { id: 1, category: '热销招牌', dishes: [{ id: 101, name: '招牌红烧肉' }] },
      { id: 2, category: '特色主食', dishes: [{ id: 201, name: '扬州炒饭' }, { id: 202, name: '五常米饭' }] }
    ],
    currentCategoryIndex: 0,
    currentDishes: [{ id: 101, name: '招牌红烧肉' }],
    highlightDishId: null,
    dishScrollTarget: ''
  })

  // Highlight dish in category 2
  page.highlightAndScrollToDish(202)

  assert.equal(page.data.currentCategoryIndex, 1, 'Should switch currentCategoryIndex to category 2')
  assert.equal(page.data.currentDishes.length, 2)
  assert.equal(page.data.highlightDishId, 202)
  assert.equal(page.data.dishScrollTarget, 'dish-202')
})

test('[M1-F4] adoptAiDish triggers highlightAndScrollToDish', () => {
  let highlightedId = null
  const page = createPageInstance(loadDiningPage({}), {
    isTableAndPartyConfirmed: true,
    categories: [
      { id: 1, category: '热炒', dishes: [{ id: 301, name: '宫保鸡丁' }] }
    ],
    currentCategoryIndex: 0,
    currentDishes: [{ id: 301, name: '宫保鸡丁' }]
  })

  page.highlightAndScrollToDish = (id) => {
    highlightedId = id
  }

  page.adoptAiDish({ currentTarget: { dataset: { dish: { dishId: 301, name: '宫保鸡丁', price: 32 } } } })

  assert.equal(highlightedId, 301)
  assert.equal(page.data.cart['301'].quantity, 1)
})

// =========================================================================
// Feature 7: Actionable Degradation Fallback Card
// =========================================================================

test('[M1-F7] Actionable Degradation Card: renders fallback card on error with retry and action bindings', async () => {
  let callFail = true
  const apiMock = {
    async post(url) {
      if (url === '/customer/copilot/chat') {
        if (callFail) {
          throw new Error('网络连接超时')
        }
        return { reply: '重试成功，已为您处理！' }
      }
      return {}
    }
  }

  let waiterCalled = false
  const wxOverrides = {
    showToast(opts) {
      if (opts && opts.title && opts.title.includes('已呼叫服务员')) {
        waiterCalled = true
      }
    }
  }

  const page = createPageInstance(loadDiningPage(apiMock, wxOverrides), {
    sessionId: 'sess_degrade_test',
    openid: 'openid_user_7',
    copilotInput: '加份米饭',
    copilotMessages: [],
    activeTab: 'order',
    copilotVisible: true
  })

  // 1. Initial attempt fails
  await page.sendCopilotMessage()

  const errAssistantMsg = page.data.copilotMessages[page.data.copilotMessages.length - 1]
  assert.equal(errAssistantMsg.role, 'assistant')
  assert.ok(errAssistantMsg.fallbackCard, 'Must contain fallbackCard on error')
  assert.equal(errAssistantMsg.fallbackCard.type, 'DEGRADATION_FALLBACK')
  assert.equal(errAssistantMsg.fallbackCard.lastQuery, '加份米饭')
  assert.equal(page.data.lastFailedCopilotQuery, '加份米饭')

  // 2. Call waiter action
  page.callWaiter()
  assert.equal(waiterCalled, true, 'callWaiter must trigger waiter toast')

  // 3. Go to menu action
  page.goToMenuTab()
  assert.equal(page.data.activeTab, 'menu')
  assert.equal(page.data.copilotVisible, false)

  // 4. Retry action
  callFail = false
  await page.retryLastCopilotMessage()
  const successMsg = page.data.copilotMessages[page.data.copilotMessages.length - 1]
  assert.equal(successMsg.content, '重试成功，已为您处理！')
})
