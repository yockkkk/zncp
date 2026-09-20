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
          openid: 'openid-stress-challenger',
          unionid: ''
        }),
        getCustomerProfile: () => ({ name: '压力测试员', phone: '13900001111', dinerCount: 4 }),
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
// STRESS TEST 1: Clarification Context Round-Trips & State Transitions
// =========================================================================

test('[STRESS-MP-01] Multi-turn clarification chaining: 2-stage clarification persists context across turns', async () => {
  const capturedPayloads = []
  let turn = 0
  const apiMock = {
    async post(url, payload) {
      capturedPayloads.push({ url, payload })
      if (url === '/customer/copilot/chat') {
        turn++
        if (turn === 1) {
          // Turn 1: user asks for hotpot -> backend asks for base soup
          return {
            reply: '请问锅底需要什么口味？',
            clarificationContext: {
              dishId: 501,
              dishName: '鸳鸯火锅',
              pendingField: 'soupBase',
              stage: 1
            },
            clarificationOptions: ['番茄牛油', '清汤麻辣', '菌汤海鲜']
          }
        } else if (turn === 2) {
          // Turn 2: user selected soup base -> backend asks for spiciness
          assert.equal(payload.clarificationContext.stage, 1)
          assert.equal(payload.message, '番茄牛油')
          return {
            reply: '已选番茄牛油锅底，请问牛油锅需要什么辣度？',
            clarificationContext: {
              dishId: 501,
              dishName: '鸳鸯火锅',
              soupBase: '番茄牛油',
              pendingField: 'spiciness',
              stage: 2
            },
            clarificationOptions: ['微辣', '中辣', '重辣']
          }
        } else if (turn === 3) {
          // Turn 3: user selected spiciness -> complete and add to cart
          assert.equal(payload.clarificationContext.stage, 2)
          assert.equal(payload.clarificationContext.soupBase, '番茄牛油')
          assert.equal(payload.message, '微辣')
          return {
            reply: '已为您将番茄牛油鸳鸯锅(微辣)加入购物车！',
            clarificationContext: null,
            actionCard: {
              action: 'CART_ADD',
              dishId: 501,
              dishName: '鸳鸯火锅',
              specification: '番茄牛油, 微辣',
              delta: 1,
              unitPrice: 128
            }
          }
        }
      }
      return {}
    }
  }

  const page = createPageInstance(loadDiningPage(apiMock), {
    sessionId: 'sess_clarify_stress',
    openid: 'openid_challenger_1',
    copilotInput: '来个火锅',
    copilotMessages: []
  })

  // Turn 1:
  await page.sendCopilotMessage()
  assert.equal(page.data.clarificationContext.stage, 1)
  assert.equal(page.data.clarificationContext.dishName, '鸳鸯火锅')

  // Turn 2:
  page.onSelectClarificationOption({ currentTarget: { dataset: { option: '番茄牛油' } } })
  await new Promise(r => setTimeout(r, 10))
  assert.equal(page.data.clarificationContext.stage, 2)
  assert.equal(page.data.clarificationContext.soupBase, '番茄牛油')

  // Turn 3:
  page.onSelectClarificationOption({ currentTarget: { dataset: { option: '微辣' } } })
  await new Promise(r => setTimeout(r, 10))
  assert.equal(page.data.clarificationContext, null, 'Clarification context must be cleared upon completion')
  assert.equal(page.data.cart['501'].specification, '番茄牛油, 微辣')
  assert.equal(page.data.cart['501'].quantity, 1)
})

test('[STRESS-MP-02] Clarification context reset on topic shift: User breaks clarification flow with unrelated query', async () => {
  const apiMock = {
    async post(url, payload) {
      if (url === '/customer/copilot/chat') {
        if (payload.message === '烤鱼') {
          return {
            reply: '请问烤鱼要什么口味？',
            clarificationContext: { dishId: 601, dishName: '万州烤鱼' },
            clarificationOptions: ['香辣', '蒜香']
          }
        }
        if (payload.message === '不要了，来碗米饭') {
          // Backend detects topic shift and clears clarificationContext
          return {
            reply: '好的，为您添加米饭。',
            clarificationContext: null,
            actionCard: { action: 'CART_ADD', dishId: 101, dishName: '米饭', delta: 1, unitPrice: 2 }
          }
        }
      }
      return {}
    }
  }

  const page = createPageInstance(loadDiningPage(apiMock), {
    sessionId: 'sess_topic_shift',
    openid: 'openid_challenger_2',
    copilotInput: '烤鱼',
    copilotMessages: []
  })

  await page.sendCopilotMessage()
  assert.ok(page.data.clarificationContext, 'Context initialized')

  page.setData({ copilotInput: '不要了，来碗米饭' })
  await page.sendCopilotMessage()
  assert.equal(page.data.clarificationContext, null, 'Context must be cleared on topic shift')
  assert.equal(page.data.cart['101'].quantity, 1)
})

test('[STRESS-MP-03] Clarification robustness: Empty, whitespace, or null clarification options do not corrupt message history', async () => {
  const apiMock = {
    async post() {
      return {
        reply: '请问有特殊要求吗？',
        clarificationContext: { dishId: 999 },
        clarificationOptions: [] // empty array
      }
    }
  }

  const page = createPageInstance(loadDiningPage(apiMock), {
    sessionId: 'sess_empty_options',
    openid: 'openid_challenger_3',
    copilotInput: '特殊定制',
    copilotMessages: []
  })

  await page.sendCopilotMessage()
  const lastMsg = page.data.copilotMessages[page.data.copilotMessages.length - 1]
  assert.equal(lastMsg.clarificationOptions, undefined, 'Empty clarificationOptions array should not be attached')

  // Calling onSelectClarificationOption with invalid event object should not throw
  await page.onSelectClarificationOption(null)
  await page.onSelectClarificationOption({})
  await page.onSelectClarificationOption({ currentTarget: {} })
  await page.onSelectClarificationOption({ currentTarget: { dataset: { option: '' } } })
})

// =========================================================================
// STRESS TEST 2: Specification Cart Mutations & Auto-Order Linkage
// =========================================================================

test('[STRESS-MP-04] Specification mutation in cart: updateCartItem preserves custom specification and prevents stock overrun', () => {
  const page = createPageInstance(loadDiningPage({}), {
    cart: {},
    cartList: [],
    cartCount: 0,
    cartTotal: '0.00'
  })

  // 1. Add item with stock limit 5
  page.updateCartItem({ id: 201, name: '秘制烤羊排', price: 68, stock: 5 }, 3, '孜然微辣')
  assert.equal(page.data.cart['201'].quantity, 3)
  assert.equal(page.data.cart['201'].specification, '孜然微辣')
  assert.equal(page.data.cartTotal, '204.00')

  // 2. Incremental addition beyond stock limit
  page.updateCartItem({ id: 201, name: '秘制烤羊排', price: 68, stock: 5 }, 10, '孜然微辣')
  assert.equal(page.data.cart['201'].quantity, 5, 'Should be clamped to max stock 5')
  assert.equal(page.data.cartTotal, '340.00')

  // 3. Decrement to 0 removes from cart
  page.updateCartItem({ id: 201, name: '秘制烤羊排', price: 68, stock: 5 }, -5)
  assert.equal(page.data.cart['201'], undefined, 'Quantity 0 must delete item from cart')
  assert.equal(page.data.cartCount, 0)
  assert.equal(page.data.cartTotal, '0.00')
})

test('[STRESS-MP-05] Auto-order with specification: "加2份水煮牛肉微辣并下单" sends specification to /order/submit', async () => {
  let submitPayload = null
  const apiMock = {
    async post(url, payload) {
      if (url === '/customer/copilot/chat') {
        return {
          reply: '好的，为您添加水煮牛肉(微辣)并提交点单！',
          actionCard: {
            action: 'CART_ADD',
            dishId: 301,
            dishName: '水煮牛肉',
            specification: '微辣',
            delta: 2,
            unitPrice: 58,
            autoSubmit: true
          }
        }
      }
      if (url === '/customer/session/order/submit') {
        submitPayload = payload
        return { orderId: 888, recordId: 888, totalAmount: 116 }
      }
      return {}
    }
  }

  const page = createPageInstance(loadDiningPage(apiMock), {
    sessionId: 'sess_auto_spec',
    openid: 'openid_auto_user',
    copilotInput: '加2份水煮牛肉微辣并下单',
    copilotMessages: [],
    cart: {}
  })

  await page.sendCopilotMessage()

  assert.ok(submitPayload, 'submitOrder must be invoked')
  assert.equal(submitPayload.items.length, 1)
  assert.equal(submitPayload.items[0].dishId, 301)
  assert.equal(submitPayload.items[0].quantity, 2)
  assert.equal(submitPayload.items[0].specification, '微辣')

  // Check orderBatchCard generated
  const lastMsg = page.data.copilotMessages[page.data.copilotMessages.length - 1]
  assert.ok(lastMsg.orderBatchCard)
  assert.equal(lastMsg.orderBatchCard.items[0].specification, '微辣')
  assert.equal(page.data.cartCount, 0, 'Cart should be cleared after auto order')
})

test('[STRESS-MP-06] Action preview card confirmation preserves specification when confirmed', async () => {
  const page = createPageInstance(loadDiningPage({}), {
    cart: {},
    currentActionCard: {
      action: 'CART_UPDATE',
      dishId: 401,
      dishName: '清蒸鲈鱼',
      unitPrice: 78,
      specification: '去姜葱蒸',
      delta: 1,
      requireConfirm: true
    },
    copilotMessages: []
  })

  await page.confirmCopilotActionCard()

  assert.equal(page.data.currentActionCard, null)
  assert.equal(page.data.cart['401'].specification, '去姜葱蒸')
  assert.equal(page.data.cart['401'].quantity, 1)
})

// =========================================================================
// STRESS TEST 3: Actionable Degradation Fallback Card Stress
// =========================================================================

test('[STRESS-MP-07] Degradation Fallback Card: Cascading failures and retry recovery cycle', async () => {
  let attempt = 0
  const apiMock = {
    async post(url) {
      if (url === '/customer/copilot/chat') {
        attempt++
        if (attempt === 1) {
          throw new Error('503 Service Unavailable')
        } else if (attempt === 2) {
          throw new Error('504 Gateway Timeout')
        } else {
          return { reply: '第3次重试成功！已为您处理。' }
        }
      }
      return {}
    }
  }

  const page = createPageInstance(loadDiningPage(apiMock), {
    sessionId: 'sess_cascade_fail',
    openid: 'openid_cascade',
    copilotInput: '加一份排骨',
    copilotMessages: []
  })

  // Attempt 1: First failure
  await page.sendCopilotMessage()
  assert.equal(page.data.copilotMessages.length, 2) // [userMsg, assistantMsg]
  assert.ok(page.data.copilotMessages[1].fallbackCard)
  assert.equal(page.data.lastFailedCopilotQuery, '加一份排骨')

  // Attempt 2: Retry fails again
  await page.retryLastCopilotMessage()
  assert.equal(page.data.copilotMessages.length, 4) // 2 rounds of [userMsg, assistantMsg]
  assert.ok(page.data.copilotMessages[3].fallbackCard)
  assert.equal(page.data.lastFailedCopilotQuery, '加一份排骨')

  // Attempt 3: Retry succeeds
  await page.retryLastCopilotMessage()
  assert.equal(page.data.copilotMessages.length, 6)
  const finalMsg = page.data.copilotMessages[5]
  assert.equal(finalMsg.content, '第3次重试成功！已为您处理。')
  assert.equal(finalMsg.fallbackCard, undefined)
})

test('[STRESS-MP-08] Degradation Action Buttons: goToMenuTab and callWaiter state verification', () => {
  let toastMessage = ''
  const wxOverrides = {
    showToast(opts) {
      if (opts && opts.title) toastMessage = opts.title
    }
  }

  const page = createPageInstance(loadDiningPage({}, wxOverrides), {
    activeTab: 'copilot',
    copilotVisible: true
  })

  // 1. goToMenuTab switches tab to menu and closes copilot drawer
  page.goToMenuTab()
  assert.equal(page.data.activeTab, 'menu')
  assert.equal(page.data.copilotVisible, false)

  // 2. callWaiter triggers immediate waiter toast
  page.callWaiter()
  assert.ok(toastMessage.includes('已呼叫服务员'), 'Toast must indicate waiter called')

  // 3. retry with empty query safely handles without throwing
  page.setData({ lastFailedCopilotQuery: '' })
  assert.doesNotThrow(() => {
    page.retryLastCopilotMessage()
    page.retryLastCopilotMessage({ currentTarget: { dataset: {} } })
  })
})
