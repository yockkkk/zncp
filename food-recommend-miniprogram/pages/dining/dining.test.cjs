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
          openid: 'openid-1',
          unionid: ''
        }),
        getCustomerProfile: () => ({ name: '张先生', phone: '13800138000', dinerCount: 2 }),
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

test('customer page exposes self-checkout capability (R3 结账买单与桌台释放)', () => {
  const page = loadDiningPage({})
  assert.equal(typeof page.checkoutSession, 'function')
  assert.equal(typeof page.openCheckoutModal, 'function')
  assert.equal(typeof page.confirmCheckout, 'function')
})

test('confirmCheckout blocks checkout when dishes are not all SERVED', async () => {
  const calls = []
  const api = {
    async post(path, data) {
      calls.push({ path, data })
      return { sessionId: data.sessionId }
    }
  }
  const page = createPageInstance(loadDiningPage(api), {
    sessionId: 'sess_checkout_test',
    openid: 'openid_checkout_test',
    diningStage: 'COOKING'
  })

  await page.confirmCheckout()
  assert.equal(calls.length, 0, '未上齐时必须拦截结账以防破坏账目对账')
})

test('confirmCheckout includes paymentMethod and session credentials when SERVED', async () => {
  const calls = []
  const api = {
    async post(path, data) {
      calls.push({ path, data })
      return { sessionId: data.sessionId, sessionStatus: 'PAID' }
    }
  }
  const page = createPageInstance(loadDiningPage(api), {
    sessionId: 'sess_checkout_test',
    openid: 'openid_checkout_test',
    checkoutPayMethod: 'cash',
    diningStage: 'SERVED'
  })

  await page.confirmCheckout()

  assert.equal(calls.length, 1)
  assert.equal(calls[0].path, '/customer/session/checkout')
  assert.equal(calls[0].data.sessionId, 'sess_checkout_test')
  assert.equal(calls[0].data.openid, 'openid_checkout_test')
  assert.equal(calls[0].data.paymentMethod, 'cash')
})

test('triggerRecommend posts to recommend/trigger and marks menu ready', async () => {
  const calls = []
  const api = {
    async post(path, data) {
      calls.push({ path, data })
      return {
        recordId: 9,
        openingScript: '欢迎光临，本店招牌推荐…',
        recommendations: [{ dishId: 1, name: '招牌菜', reason: '口味均衡', score: 92 }]
      }
    }
  }
  const page = createPageInstance(loadDiningPage(api), {
    sessionId: 'sess_1',
    openid: 'openid-1'
  })

  await page.triggerRecommend()

  assert.equal(calls.length, 1)
  assert.equal(calls[0].path, '/customer/session/recommend/trigger')
  assert.equal(calls[0].data.sessionId, 'sess_1')
  assert.equal(calls[0].data.openid, 'openid-1')
  assert.equal(page.data.recommendationReady, true)
  assert.equal(page.data.result.recommendations.length, 1)
  assert.equal(page.data.generating, false)
})

test('customer can adopt recommended dishes and submit order to notify waiter', async () => {
  const calls = []
  const api = {
    async post(path, data) {
      calls.push({ path, data })
      if (path === '/customer/session/recommend/trigger') {
        return {
          recordId: 9,
          openingScript: '欢迎光临…',
          recommendations: [
            { dishId: 11, name: '清蒸鲈鱼', price: 68 },
            { dishId: 22, name: '时蔬', price: 18 }
          ]
        }
      }
      return {
        sessionId: 'sess_1',
        recordId: 9,
        itemCount: 1,
        totalQuantity: 2,
        totalAmount: 136,
        items: [{ dishId: 11, name: '清蒸鲈鱼', price: 68, quantity: 2 }]
      }
    },
    async get() {
      return {
        tableNumber: 'A01',
        orders: [],
        currentDiningStage: 'ORDERING',
        grandTotalQuantity: 0,
        grandTotalAmount: 0
      }
    }
  }
  const page = createPageInstance(loadDiningPage(api), {
    sessionId: 'sess_1',
    openid: 'openid-1',
    customerName: '张先生',
    customerPhone: '13800138000'
  })

  await page.triggerRecommend()
  assert.equal(page.data.cartCount, 0)

  // 点选一道菜并加一份
  page.adoptAiDish({ currentTarget: { dataset: { dish: { dishId: 11, name: '清蒸鲈鱼', price: 68 } } } })
  assert.equal(page.data.cartCount, 1)
  page.addToCart({ currentTarget: { dataset: { dish: { id: 11, name: '清蒸鲈鱼', price: 68 } } } })
  assert.equal(page.data.cartCount, 2)

  await page.submitOrder()
  const submit = calls.find(c => c.path === '/customer/session/order/submit')
  assert.ok(submit, 'should POST /customer/session/order/submit')
  assert.equal(submit.data.sessionId, 'sess_1')
  // vm 沙箱对象的原型与宿主不同，直接 deepEqual 会因原型差异失败，改为比较 JSON
  assert.equal(JSON.stringify(submit.data.items), '[{"dishId":11,"quantity":2}]')
  assert.equal(page.data.activeTab, 'order')
})

test('submitOrder blocks when customer profile is incomplete', async () => {
  const calls = []
  const api = {
    async post(path, data) {
      calls.push({ path, data })
      return {}
    }
  }
  const page = createPageInstance(loadDiningPage(api), {
    sessionId: 'sess_1',
    openid: 'openid-1',
    customerName: '',
    customerPhone: '',
    cartList: [{ dishId: 1, quantity: 1 }]
  })

  await page.submitOrder()
  assert.equal(calls.length, 0, '未留资前禁止下单')
  assert.equal(page.data.profileModalVisible, true)
})

test('confirmProfile validates mobile number and updates state', async () => {
  const page = createPageInstance(loadDiningPage({}), {
    inputName: '李女士',
    inputPhone: '13912345678',
    inputCount: 3
  })

  await page.confirmProfile()
  assert.equal(page.data.customerName, '李女士')
  assert.equal(page.data.customerPhone, '13912345678')
  assert.equal(page.data.customerPhoneMasked, '139****5678')
  assert.equal(page.data.dinerCount, 3)
  assert.equal(page.data.profileModalVisible, false)
})

test('voice inputs are locked while menu is generating', async () => {
  const calls = []
  const api = {
    async post(path, data) {
      calls.push({ path, data })
      return { accumulatedTags: {}, recommendationReady: false }
    }
  }
  const page = createPageInstance(loadDiningPage(api), {
    sessionId: 'sess_1',
    openid: 'openid-1',
    voiceText: '三人不吃香菜',
    generating: true
  })

  await page.submitVoiceText()
  assert.equal(calls.length, 0, 'generating 期间不得提交偏好/语音')
})

test('Customer Copilot parses "减5份五花肉" and applies Action Preview Card to cart', async () => {
  const api = {
    async post(path, data) {
      if (path === '/customer/copilot/chat') {
        return {
          intent: 'CART_MUTATION',
          reply: '已为您找到【精品五花肉】，请确认减少5份：',
          actionCard: {
            action: 'CART_UPDATE',
            cardId: 'card-1',
            dishId: 102,
            dishName: '精品五花肉',
            delta: -5,
            currentQty: 8,
            targetQty: 3,
            priceDelta: -160.00,
            requireConfirm: true
          }
        }
      }
      return {}
    }
  }

  const initialCart = {
    '102': { dishId: 102, name: '精品五花肉', price: 32, quantity: 8 }
  }

  const page = createPageInstance(loadDiningPage(api), {
    sessionId: 'sess_test',
    openid: 'openid-1',
    cart: initialCart,
    cartCount: 8,
    cartTotal: '256.00',
    copilotInput: '帮我减5份五花肉'
  })

  // 1. 发送消息
  await page.sendCopilotMessage()
  assert.equal(page.data.copilotLoading, false)
  assert.notEqual(page.data.currentActionCard, null)
  assert.equal(page.data.currentActionCard.dishId, 102)
  assert.equal(page.data.currentActionCard.targetQty, 3)

  // 2. 确认 Action Card
  page.confirmCopilotActionCard()
  assert.equal(page.data.cart['102'].quantity, 3, '购物车五花肉份数必须准确更新为 3 份')
  assert.equal(page.data.cartCount, 3)
  assert.equal(page.data.cartTotal, '96.00')
  assert.equal(page.data.currentActionCard, null, '确认后卡片应关闭')
})

test('Customer Copilot rejects out-of-scope question without modifying cart', async () => {
  const api = {
    async post(path, data) {
      if (path === '/customer/copilot/chat') {
        return {
          intent: 'OUT_OF_BOUNDS',
          reply: '抱歉，我是餐厅助手，仅支持点餐相关服务。',
          actionCard: null
        }
      }
      return {}
    }
  }

  const initialCart = {
    '102': { dishId: 102, name: '精品五花肉', price: 32, quantity: 8 }
  }

  const page = createPageInstance(loadDiningPage(api), {
    sessionId: 'sess_test',
    openid: 'openid-1',
    cart: initialCart,
    copilotInput: '买一张火车票'
  })

  await page.sendCopilotMessage()
  assert.equal(page.data.currentActionCard, null)
  assert.equal(page.data.cart['102'].quantity, 8, '越界问题绝不擅自变动购物车')
  const lastMsg = page.data.copilotMessages[page.data.copilotMessages.length - 1]
  assert.match(lastMsg.content, /抱歉/)
})

test('Customer Copilot handles immediate reactive addition without blocking behind card', async () => {
  const api = {
    async post(path, data) {
      if (path === '/customer/copilot/chat') {
        return {
          intent: 'CART_MUTATION',
          reply: '已为您添加2份优质大米饭',
          actionCard: {
            action: 'CART_ADD',
            dishId: 205,
            dishName: '优质大米饭',
            delta: 2,
            currentQty: 0,
            targetQty: 2,
            unitPrice: 3.0,
            requireConfirm: false
          }
        }
      }
      return {}
    }
  }

  const initialCart = {
    '102': { dishId: 102, name: '精品五花肉', price: 32, quantity: 2 }
  }

  const page = createPageInstance(loadDiningPage(api), {
    sessionId: 'sess_test',
    openid: 'openid-1',
    cart: initialCart,
    cartCount: 2,
    cartTotal: '64.00',
    copilotInput: '加2份米饭'
  })

  await page.sendCopilotMessage()
  assert.equal(page.data.currentActionCard, null, '直接加菜无需停留在未确认卡片')
  assert.equal(page.data.cart['205'].quantity, 2, '米饭应已直接加入购物车')
  assert.equal(page.data.cartCount, 4, '总件数应更新为4')
  assert.equal(page.data.cartTotal, '70.00', '总金额应更新为70.00 (64+6)')
})

test('Customer Copilot renders DISH_RETURN_REQUEST card and dispatches waiter ticket upon confirm', async () => {
  const dispatchedTickets = []
  const api = {
    async post(path, data) {
      if (path === '/customer/copilot/chat') {
        return {
          intent: 'SUBMITTED_ORDER_GUARD',
          reply: '该菜品已在后厨制作中，已为您生成退菜申请卡片',
          actionCard: {
            action: 'DISH_RETURN_REQUEST',
            dishId: 102,
            dishName: '精品五花肉',
            delta: -1,
            orderId: 77,
            orderStatus: 'CONFIRMED',
            orderStatusDesc: '后厨制作中',
            refundAmount: 32.0,
            confirmText: '向服务员申请退菜',
            cancelText: '暂不退菜'
          }
        }
      }
      if (path === '/customer/copilot/dish-return-request') {
        dispatchedTickets.push(data)
        return { ticketId: 'ret_001', status: 'PENDING' }
      }
      return {}
    }
  }

  const page = createPageInstance(loadDiningPage(api), {
    sessionId: 'sess_live_01',
    openid: 'openid-1',
    tableNumber: 'A02',
    cart: {},
    copilotInput: '退一份五花肉'
  })

  await page.sendCopilotMessage()
  assert.notEqual(page.data.currentActionCard, null)
  assert.equal(page.data.currentActionCard.action, 'DISH_RETURN_REQUEST')
  assert.equal(page.data.currentActionCard.orderId, 77)

  // 确认退菜申请
  await page.confirmCopilotActionCard()
  assert.equal(page.data.currentActionCard, null)
  assert.equal(dispatchedTickets.length, 1, '必须向后端发出退菜工单请求')
  assert.equal(dispatchedTickets[0].dishId, 102)
  assert.equal(dispatchedTickets[0].orderId, 77)
})

test('Customer Copilot clears cart upon confirming CART_CLEAR card', async () => {
  const api = {
    async post(path, data) {
      if (path === '/customer/copilot/chat') {
        return {
          intent: 'CART_MUTATION',
          reply: '已准备清空购物车',
          actionCard: {
            action: 'CART_CLEAR',
            requireConfirm: true,
            confirmText: '确认清空购物车'
          }
        }
      }
      return {}
    }
  }

  const initialCart = {
    '102': { dishId: 102, name: '精品五花肉', price: 32, quantity: 2 }
  }

  const page = createPageInstance(loadDiningPage(api), {
    sessionId: 'sess_test',
    openid: 'openid-1',
    cart: initialCart,
    cartCount: 2,
    cartTotal: '64.00',
    copilotInput: '清空购物车'
  })

  await page.sendCopilotMessage()
  assert.notEqual(page.data.currentActionCard, null)
  assert.equal(page.data.currentActionCard.action, 'CART_CLEAR')

  // 确认清空
  page.confirmCopilotActionCard()
  assert.equal(page.data.currentActionCard, null)
  assert.equal(page.data.cartCount, 0, '购物车件数应归零')
  assert.equal(page.data.cartTotal, '0.00', '购物车总额应归零')
  assert.equal(Object.keys(page.data.cart).length, 0, '购物车对象应为空')
})


