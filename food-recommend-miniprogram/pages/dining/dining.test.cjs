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
    Array,
    Object,
    JSON,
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

test('submitOrder allows ordering without customer profile (R3 frictionless order)', async () => {
  const calls = []
  const api = {
    async post(path, data) {
      calls.push({ path, data })
      return { orderId: 101, status: 'PENDING' }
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
    customerName: '',
    customerPhone: '',
    cartList: [{ dishId: 1, quantity: 1 }]
  })

  await page.submitOrder()
  const submit = calls.find(c => c.path === '/customer/session/order/submit')
  assert.ok(submit, '无需强制登记姓名手机号，顾客应可顺畅提交点单')
  assert.equal(submit.data.sessionId, 'sess_1')
  assert.equal(JSON.stringify(submit.data.items), '[{"dishId":1,"quantity":1}]')
  assert.equal(page.data.activeTab, 'order')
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

test('appendAiQuickChip appends quick preference chips to voiceText and avoids duplicates', () => {
  const page = createPageInstance(loadDiningPage({}), {
    voiceText: '微辣',
    generating: false
  })
  page.appendAiQuickChip({ currentTarget: { dataset: { chip: '少油低卡' } } })
  assert.equal(page.data.voiceText, '微辣，少油低卡')

  // Duplicates are ignored
  page.appendAiQuickChip({ currentTarget: { dataset: { chip: '少油低卡' } } })
  assert.equal(page.data.voiceText, '微辣，少油低卡')

  // Blocked while generating
  page.setData({ generating: true })
  page.appendAiQuickChip({ currentTarget: { dataset: { chip: '不要香菜' } } })
  assert.equal(page.data.voiceText, '微辣，少油低卡')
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

test('unparameterized entry opens fallback table picker without error toast (R1)', async () => {
  let toastMessage = ''
  const wxOverrides = {
    showToast(opts) {
      toastMessage = opts && opts.title
    },
    getStorageSync() {
      return null
    }
  }
  const api = {
    async get(path) {
      if (path.includes('/customer/session/dishes')) {
        return [
          { category: '全部', count: 154, dishes: Array.from({ length: 154 }, (_, i) => ({ id: i + 1, name: '菜品' + (i + 1), price: 20 })) }
        ]
      }
      return null
    }
  }
  const page = createPageInstance(loadDiningPage(api, wxOverrides), {})

  await page.onLoad({})
  assert.equal(page.data.tablePickerVisible, true, '未带桌码参数应打开兜底桌台选择器')
  assert.notEqual(toastMessage, '桌码参数缺失', '不得以“桌码参数缺失”toast打断用户')
  assert.equal(page.data.storeId, '1', '默认门店storeId应为1')
  assert.equal(page.data.presetTables.length, 10, '预设桌台应为10张 (A01~A06, V01~V04)')
  assert.equal(page.data.categories.length, 1, '应预加载菜品供顾客浏览')
})

test('selecting preset table binds table and loads menu dishes (R1)', async () => {
  const calls = []
  const storage = {}
  const wxOverrides = {
    setStorageSync(k, v) { storage[k] = v },
    getStorageSync(k) { return storage[k] || null }
  }
  const api = {
    async post(path, data) {
      calls.push({ path, data })
      if (path === '/customer/session/bind') {
        return {
          sessionId: 'sess_preset_01',
          tableNumber: 'A01',
          memberCount: 1,
          accumulatedTags: {}
        }
      }
      return {}
    },
    async get(path) {
      calls.push({ path })
      if (path.includes('/customer/session/dishes')) {
        return [
          { category: '全部', count: 154, dishes: Array.from({ length: 154 }, (_, i) => ({ id: i + 1, name: '菜品' + (i + 1), price: 25 })) }
        ]
      }
      return null
    }
  }

  const page = createPageInstance(loadDiningPage(api, wxOverrides), {
    storeId: '1',
    tablePickerVisible: true
  })

  await page.selectPresetTable({ currentTarget: { dataset: { table: { id: 1, tableNumber: 'A01', name: 'A01 (大厅四人桌)' } } } })

  assert.equal(page.data.tablePickerVisible, false, '选择桌位后弹窗应关闭')
  assert.equal(page.data.tableId, '1')
  assert.equal(page.data.tableNumber, 'A01')
  assert.equal(page.data.sessionId, 'sess_preset_01')
  assert.equal(page.data.categories[0].count, 154)
  assert.equal(page.data.currentDishes.length, 154)

  const bindCall = calls.find(c => c.path === '/customer/session/bind')
  assert.ok(bindCall, '必须调用 /customer/session/bind')
  assert.equal(bindCall.data.storeId, 1)
  assert.equal(bindCall.data.tableId, 1)
  assert.equal(storage.active_dining_session.tableNumber, 'A01')
})

test('scanCode parsing handles scanRes.result with URL, query string, and scene (R2)', () => {
  const page = loadDiningPage({})
  const parser = page.parseScanResult

  // 1. 标准 URL 字符串
  const r1 = parser({ result: 'https://food.hynu.site/pages/dining/dining?storeId=1&tableId=5' })
  assert.equal(r1.storeId, '1')
  assert.equal(r1.tableId, '5')

  // 2. 纯 query string
  const r2 = parser({ result: 'storeId=1&tableId=8' })
  assert.equal(r2.storeId, '1')
  assert.equal(r2.tableId, '8')

  // 3. 下划线简写 1_10
  const r3 = parser({ result: '1_10' })
  assert.equal(r3.storeId, '1')
  assert.equal(r3.tableId, '10')

  // 4. 小程序码 scene 编码
  const r4 = parser({ result: '?scene=storeId%3D1%26tableId%3D9' })
  assert.equal(r4.storeId, '1')
  assert.equal(r4.tableId, '9')

  // 5. 单独桌号 V03
  const r5 = parser({ result: 'V03' })
  assert.equal(r5.tableId, '9')

  // 6. scanRes.path 格式
  const r6 = parser({ path: 'pages/dining/dining?storeId=1&tableId=7' })
  assert.equal(r6.storeId, '1')
  assert.equal(r6.tableId, '7')
})

test('manual table switch supports V02~V04 and retains storeId (R2)', async () => {
  const calls = []
  const storage = {}
  const wxOverrides = {
    setStorageSync(k, v) { storage[k] = v },
    getStorageSync(k) { return storage[k] || null }
  }
  const api = {
    async post(path, data) {
      calls.push({ path, data })
      if (path === '/customer/session/bind') {
        const tableNum = String(data.tableId) === '10' ? 'V04' : (String(data.tableId) === '8' ? 'V02' : 'A01')
        return {
          sessionId: 'sess_' + tableNum.toLowerCase(),
          tableNumber: tableNum,
          memberCount: 1,
          accumulatedTags: {}
        }
      }
      return {}
    },
    async get() { return null }
  }

  const page = createPageInstance(loadDiningPage(api, wxOverrides), {
    storeId: '1',
    tableId: '1',
    tableNumber: 'A01',
    sessionId: 'old_sess',
    orders: [{ id: 1 }],
    hasActiveOrders: true
  })

  // 切换至 V02 (tableId: 8)
  await page.switchTableTo('1', '8', 'V02')

  assert.equal(page.data.storeId, '1', 'storeId 必须保持为 1')
  assert.equal(page.data.tableId, '8', 'V02 对应的 tableId 为 8')
  assert.equal(page.data.tableNumber, 'V02')
  assert.equal(page.data.sessionId, 'sess_v02', '必须重新生成新桌会话')
  assert.equal(page.data.orders.length, 0, '旧订单应被清空')
  assert.equal(page.data.hasActiveOrders, false)
  assert.equal(storage.active_dining_session.tableId, '8')
  assert.equal(storage.active_dining_session.storeId, '1')

  // 切换至 V04 (tableId: 10)
  await page.switchTableTo(null, '10', 'V04')
  assert.equal(page.data.storeId, '1', '未传 storeId 时应继承原 storeId')
  assert.equal(page.data.tableId, '10')
  assert.equal(page.data.tableNumber, 'V04')
})

test('party size selection updates partySize and storage (R3)', async () => {
  const calls = []
  const storage = {}
  const wxOverrides = {
    setStorageSync(k, v) { storage[k] = v },
    getStorageSync(k) { return storage[k] || null }
  }
  const api = {
    async post(path, data) {
      calls.push({ path, data })
      return {}
    }
  }

  const page = createPageInstance(loadDiningPage(api, wxOverrides), {
    sessionId: 'sess_party_test',
    storeId: '1',
    tableId: '2',
    openid: 'openid-1',
    partySize: '2',
    partySizeText: '2人',
    partySizeModalVisible: true
  })

  // 选定 3-4人
  await page.onSelectPartySize({ currentTarget: { dataset: { size: '3-4' } } })

  assert.equal(page.data.partySize, '3-4')
  assert.equal(page.data.partySizeText, '3-4人')
  assert.equal(page.data.partySizeModalVisible, false, '选定人数后弹窗自动关闭')
  assert.equal(storage.customer_party_size, '3-4', '就餐人数偏好应持久化到本地存储')

  const bindCall = calls.find(c => c.path === '/customer/session/bind')
  assert.ok(bindCall, '应同步就餐人数至后端')
  assert.equal(bindCall.data.peopleCount, '3-4')
})

test('Copilot message has valid sessionId and prompts table selection if missing (R4)', async () => {
  const calls = []
  let toastMsg = ''
  const wxOverrides = {
    showToast(opts) { toastMsg = opts && opts.title }
  }
  const api = {
    async post(path, data) {
      calls.push({ path, data })
      if (path === '/customer/session/bind') {
        return { sessionId: 'sess_auto_bound', tableNumber: 'A01' }
      }
      if (path === '/customer/copilot/chat') {
        return { reply: '您好，为您提供点餐服务！', actionCard: null }
      }
      return {}
    }
  }

  // 1. 无 tableId 也无 sessionId 时，提示选桌并弹出桌台选择器
  const page1 = createPageInstance(loadDiningPage(api, wxOverrides), {
    sessionId: '',
    tableId: '',
    copilotInput: '你好'
  })
  await page1.sendCopilotMessage()
  assert.equal(page1.data.tablePickerVisible, true, '无桌台时打开桌台选择器')
  assert.equal(toastMsg, '请先选择就餐桌位')
  assert.equal(calls.filter(c => c.path === '/customer/copilot/chat').length, 0, '未绑定桌台不发起 chat 请求')

  // 2. 有 tableId 但未 bindTable 时，自动补绑并获得有效 sessionId 再发起对话
  const page2 = createPageInstance(loadDiningPage(api, wxOverrides), {
    sessionId: '',
    storeId: '1',
    tableId: '1',
    openid: 'openid-1',
    copilotInput: '你好'
  })
  await page2.sendCopilotMessage()
  const chatCall = calls.find(c => c.path === '/customer/copilot/chat')
  assert.ok(chatCall, '自动获取 sessionId 后成功发送 chat')
  assert.ok(chatCall.data.sessionId, 'sessionId 绝不能为空')
  assert.equal(chatCall.data.sessionId, 'sess_auto_bound')
})

test('M1: Customer Copilot modern drawer backward compatibility, camera removal and service card interaction', async () => {
  let toastMsg = ''
  const wxOverrides = {
    showToast(opts) { toastMsg = opts && opts.title }
  }
  const api = { async post() { return {} } }
  const page = createPageInstance(loadDiningPage(api, wxOverrides), {
    copilotVisible: true,
    copilotMessages: [
      {
        role: 'assistant',
        content: '好的，已为您呼叫服务员提供倒水服务',
        serviceCard: {
          eventId: 'evt_water_001',
          icon: '🚰',
          title: '桌面专属服务',
          status: 'PENDING',
          statusDesc: '服务员已接单前往',
          serviceType: '倒水服务',
          selfServiceTip: '茶水自助区位于调料台右侧，可免费自取'
        }
      }
    ]
  })

  // 1. Backward-compatibility: onCopilotAccessory callable and doesn't crash
  page.onCopilotAccessory()
  assert.match(toastMsg, /拍照识别/, 'onCopilotAccessory maintains backward compatibility toast')

  // 2. Service card cancel interaction: cancelServiceCall sets serviceCard to CANCELLED
  page.cancelServiceCall({ currentTarget: { dataset: { eventId: 'evt_water_001' } } })
  assert.equal(toastMsg, '已取消服务呼叫')
  assert.equal(page.data.copilotMessages[0].serviceCard.status, 'CANCELLED')
  assert.equal(page.data.copilotMessages[0].serviceCard.statusDesc, '已取消呼叫')

  // 3. toggleVoiceMode maintains voice prompt
  page.toggleVoiceMode()
  assert.match(toastMsg, /语音录入/, 'toggleVoiceMode shows voice ready toast')

  // 4. Static verification: dining.wxml has removed fake camera icon and added service card template
  const wxmlContent = fs.readFileSync(path.join(__dirname, 'dining.wxml'), 'utf8')
  assert.equal(wxmlContent.includes('copilot-accessory-btn'), false, 'WXML must NOT contain copilot-accessory-btn')
  assert.equal(wxmlContent.includes('📷'), false, 'WXML must NOT contain camera emoji')
  assert.equal(wxmlContent.includes('copilot-service-card'), true, 'WXML must contain copilot-service-card template')

  // 5. Static verification: dining.wxss uses light theme modern card specs
  const wxssContent = fs.readFileSync(path.join(__dirname, 'dining.wxss'), 'utf8')
  assert.equal(wxssContent.includes('background: #f8fafc;'), true, 'WXSS drawer body must be #f8fafc')
  assert.equal(wxssContent.includes('.copilot-service-card'), true, 'WXSS must contain .copilot-service-card')
  assert.equal(wxssContent.includes('border-top-left-radius: 40rpx;'), true, 'WXSS drawer must have 40rpx rounded top corners')
})

test('formatActionTrace supports 🔔 and 📍 step icons and parses correctly', () => {
  const page = loadDiningPage({})
  const traces = [
    '🔍 识别需求: 倒水服务',
    '🔔 呼叫服务员: 已向值班服务员广播待办',
    '📍 桌面定位: A01号桌（等待服务员前往）'
  ]
  const formatted = page.formatActionTrace(traces)
  assert.equal(formatted.length, 3)
  assert.equal(formatted[0].icon, '🔍')
  assert.equal(formatted[0].title, '识别需求')
  assert.equal(formatted[0].desc, '倒水服务')

  assert.equal(formatted[1].icon, '🔔')
  assert.equal(formatted[1].title, '呼叫服务员')
  assert.equal(formatted[1].desc, '已向值班服务员广播待办')

  assert.equal(formatted[2].icon, '📍')
  assert.equal(formatted[2].title, '桌面定位')
  assert.equal(formatted[2].desc, 'A01号桌（等待服务员前往）')
})

test('sendMessageToCopilot attaches res.serviceCard and cancelServiceCall invokes backend cancel API', async () => {
  const apiCalls = []
  const api = {
    async post(path, data) {
      apiCalls.push({ path, data })
      if (path === '/customer/copilot/chat') {
        return {
          reply: '收到！已通知值班服务员为您斟水~',
          intent: 'SERVICE_ASSISTANCE',
          actionTrace: [
            '🔍 识别需求: 倒水服务',
            '🔔 呼叫服务员: 已向值班服务员广播待办',
            '📍 桌面定位: A01号桌（等待服务员前往）'
          ],
          serviceCard: {
            eventId: 102,
            icon: '🚰',
            title: '桌面专属服务',
            status: 'PENDING',
            statusDesc: '服务员已接单前往',
            serviceType: '倒水服务',
            tableNumber: 'A01',
            selfServiceTip: '茶水自助区位于调料台右侧，可免费自取'
          }
        }
      }
      if (path === '/customer/copilot/service/cancel') {
        return {
          eventId: data.eventId,
          status: 'CANCELLED'
        }
      }
      return {}
    }
  }

  const page = createPageInstance(loadDiningPage(api), {
    copilotVisible: true,
    copilotInput: '帮我倒水',
    sessionId: 'sess_cancel_test',
    tableNumber: 'A01',
    storeId: 1,
    copilotMessages: []
  })

  // 发送消息
  await page.sendCopilotMessage()

  // 验证 copilotMessages 包含 serviceCard
  assert.equal(page.data.copilotMessages.length, 2)
  const assistantMsg = page.data.copilotMessages[1]
  assert.ok(assistantMsg.serviceCard, 'assistant message should contain serviceCard')
  assert.equal(assistantMsg.serviceCard.eventId, 102)
  assert.equal(assistantMsg.serviceCard.serviceType, '倒水服务')
  assert.equal(assistantMsg.serviceCard.status, 'PENDING')
  assert.equal(assistantMsg.actionTrace.length, 3)
  assert.equal(assistantMsg.actionTrace[1].icon, '🔔')
  assert.equal(assistantMsg.actionTrace[2].icon, '📍')

  // 取消呼叫 (传递数字转字符串 eventId 兼容)
  page.cancelServiceCall({ currentTarget: { dataset: { eventId: '102' } } })

  // 验证乐观更新状态为 CANCELLED
  assert.equal(page.data.copilotMessages[1].serviceCard.status, 'CANCELLED')
  assert.equal(page.data.copilotMessages[1].serviceCard.statusDesc, '已取消呼叫')

  // 验证调用了后端 /customer/copilot/service/cancel
  const cancelCall = apiCalls.find(c => c.path === '/customer/copilot/service/cancel')
  assert.ok(cancelCall, 'should have called /customer/copilot/service/cancel API')
  assert.equal(cancelCall.data.eventId, '102')
  assert.equal(cancelCall.data.sessionId, 'sess_cancel_test')
})

test('Customer Copilot real voice recording lifecycle, cancel, and auto-dispatch', async () => {
  let recorderStarted = false
  let recorderStopped = false
  let recorderCallbacks = {}
  let lastToast = ''

  const mockRecorder = {
    start(opts) { recorderStarted = true },
    stop() {
      recorderStopped = true
      if (recorderCallbacks.onStop) {
        recorderCallbacks.onStop({ duration: 2500, tempFilePath: 'tmp/audio123.mp3' })
      }
    },
    onStop(cb) { recorderCallbacks.onStop = cb },
    onError(cb) { recorderCallbacks.onError = cb }
  }

  const apiCalls = []
  const mockApi = {
    post: async (path, data) => {
      apiCalls.push({ path, data })
      return { reply: '收到语音指令：已为您倒水' }
    }
  }

  const page = createPageInstance(loadDiningPage(mockApi), {
    copilotVisible: true,
    sessionId: 'sess_voice_test',
    tableNumber: 'A01',
    storeId: 1,
    copilotMessages: []
  })

  // 1. 初始化自定义 Recorder
  page.copilotRecorder = mockRecorder
  mockRecorder.onStop((res) => page.handleCopilotVoiceStop(res))

  // 2. 启动录音
  page.startCopilotRecord()
  assert.equal(page.data.copilotRecording, true, 'copilotRecording should be true')
  assert.equal(page.data.copilotRecordDuration, 0, 'copilotRecordDuration initializes to 0')
  assert.equal(recorderStarted, true, 'recorder.start should be invoked')

  // 3. 取消录音测试
  page.cancelCopilotRecord()
  assert.equal(page.data.copilotRecording, false, 'copilotRecording should reset to false after cancel')
  assert.equal(page.data.copilotRecordCancelling, false, 'copilotRecordCancelling should reset to false after cancel')

  // 4. 说话时间过短测试
  page.setData({ copilotRecording: true })
  page.handleCopilotVoiceStop({ duration: 500, tempFilePath: 'tmp/short.mp3' })
  assert.equal(page.data.copilotRecording, false, 'recording should reset')

  // 5. 语音识别完成并自动触发 sendCopilotMessage
  page.setData({ copilotRecording: true, sessionId: 'sess_voice_test' })
  page.handleCopilotVoiceStop({ duration: 2000, tempFilePath: '' })
  // 等待异步 sendCopilotMessage
  await new Promise(r => setImmediate(r))
  assert.equal(page.data.copilotRecording, false, 'recording should be false')
  const voicePost = apiCalls.find(c => c.path === '/customer/copilot/chat')
  assert.ok(voicePost, 'should automatically dispatch copilot chat message')

  // 6. toggleVoiceMode 切换测试
  page.setData({ copilotRecording: false })
  page.toggleVoiceMode()
  assert.equal(page.data.copilotRecording, true, 'toggleVoiceMode when idle starts recording')
  page.toggleVoiceMode()
  assert.equal(page.data.copilotRecording, false, 'toggleVoiceMode when recording stops recording')

  // 7. WXML 静态检查：包含 .copilot-voice-hud 与 touch 事件
  const wxml = fs.readFileSync(path.join(__dirname, 'dining.wxml'), 'utf8')
  assert.ok(wxml.includes('copilot-voice-hud'), 'dining.wxml must contain copilot-voice-hud')
  assert.ok(wxml.includes('catchtouchstart="startCopilotRecord"'), 'dining.wxml must bind catchtouchstart')
  assert.ok(wxml.includes('catchtouchend="stopCopilotRecord"'), 'dining.wxml must bind catchtouchend')

  // 8. WXSS 静态检查：包含 .copilot-voice-hud 与 soundWave 动画
  const wxss = fs.readFileSync(path.join(__dirname, 'dining.wxss'), 'utf8')
  assert.ok(wxss.includes('.copilot-voice-hud'), 'dining.wxss must contain .copilot-voice-hud')
  assert.ok(wxss.includes('soundWave'), 'dining.wxss must contain soundWave animation')
  assert.ok(wxss.includes('.copilot-voice-btn.recording'), 'dining.wxss must contain .copilot-voice-btn.recording')
})

test('AI smart meal planning structured option tabs (人数/场景/预算/口味/避忌) interaction and direct sync', async () => {
  const apiCalls = []
  const mockApi = {
    post: async (path, data) => {
      apiCalls.push({ path, data })
      if (path === '/customer/session/tags/update') {
        return {
          sessionId: data.sessionId,
          accumulatedTags: data.tags
        }
      }
      return {}
    }
  }

  const page = createPageInstance(loadDiningPage(mockApi), {
    sessionId: 'sess_options_test',
    openid: 'openid_options_user',
    activeTab: 'ai'
  })

  // 1. 就餐人数选项卡点击切换 (默认与顶部就餐人数 2 人保持严格一致)
  assert.equal(page.data.selectedPeople, '2')
  await page.onSelectPeople({ currentTarget: { dataset: { val: '3-4' } } })
  assert.equal(page.data.selectedPeople, '3-4')
  assert.equal(apiCalls.length, 1)
  assert.equal(apiCalls[0].path, '/customer/session/tags/update')
  assert.equal(apiCalls[0].data.tags.peopleCount, '3-4')

  // 2. 场景网格选项卡点击切换 (生日庆祝)
  await page.onSelectScene({ currentTarget: { dataset: { val: '生日派对' } } })
  assert.equal(page.data.selectedScene, '生日派对')
  assert.equal(apiCalls.length, 2)
  assert.equal(apiCalls[1].data.tags.diningScene, '生日派对')

  // 3. 预算胶囊选项卡点击切换 (品质适中)
  await page.onSelectBudget({ currentTarget: { dataset: { val: '中等' } } })
  assert.equal(page.data.selectedBudget, '中等')
  assert.equal(apiCalls.length, 3)
  assert.equal(apiCalls[2].data.tags.budgetLevel, '中等')

  // 4. 口味偏好多选切换
  await page.onToggleTaste({ currentTarget: { dataset: { val: '微辣酸香' } } })
  await page.onToggleTaste({ currentTarget: { dataset: { val: '少油低卡' } } })
  assert.deepEqual(Array.from(page.data.selectedTastes), ['微辣酸香', '少油低卡'])
  // 再次点击反选
  await page.onToggleTaste({ currentTarget: { dataset: { val: '微辣酸香' } } })
  assert.deepEqual(Array.from(page.data.selectedTastes), ['少油低卡'])

  // 5. 忌口红线多选切换 (过敏、疾病、忌口成分分流)
  await page.onToggleAvoid({ currentTarget: { dataset: { val: '花生过敏' } } })
  await page.onToggleAvoid({ currentTarget: { dataset: { val: '不吃香菜' } } })
  await page.onToggleAvoid({ currentTarget: { dataset: { val: '痛风低嘌呤' } } })
  assert.deepEqual(Array.from(page.data.selectedAvoids), ['花生过敏', '不吃香菜', '痛风低嘌呤'])

  const lastCall = apiCalls[apiCalls.length - 1]
  assert.ok(lastCall.data.tags.allergens.includes('花生'))
  assert.ok(lastCall.data.tags.avoidIngredients.includes('香菜'))
  assert.ok(lastCall.data.tags.diseases.includes('痛风'))

  // 6. 折叠语音/输入抽屉切换
  assert.equal(page.data.showVoiceDrawer, false)
  page.toggleVoiceDrawer()
  assert.equal(page.data.showVoiceDrawer, true)

  // 7. WXML 静态断言：包含结构化选项卡矩阵与各分段组件
  const wxml = fs.readFileSync(path.join(__dirname, 'dining.wxml'), 'utf8')
  assert.ok(wxml.includes('people-segmented-bar'), 'dining.wxml must include people-segmented-bar')
  assert.ok(wxml.includes('scene-card-grid'), 'dining.wxml must include scene-card-grid')
  assert.ok(wxml.includes('budget-capsule-grid'), 'dining.wxml must include budget-capsule-grid')
  assert.ok(wxml.includes('custom-note-drawer'), 'dining.wxml must include custom-note-drawer')
  assert.ok(wxml.includes('bindtap="onSelectPeople"'), 'dining.wxml must bind onSelectPeople')
  assert.ok(wxml.includes('bindtap="onSelectScene"'), 'dining.wxml must bind onSelectScene')
  assert.ok(wxml.includes('bindtap="onSelectBudget"'), 'dining.wxml must bind onSelectBudget')

  // 8. WXSS 静态断言：包含选项卡矩阵及激活状态动效样式
  const wxss = fs.readFileSync(path.join(__dirname, 'dining.wxss'), 'utf8')
  assert.ok(wxss.includes('.matrix-card'), 'dining.wxss must define .matrix-card')
  assert.ok(wxss.includes('.scene-grid-item.active'), 'dining.wxss must define active scene style')
  assert.ok(wxss.includes('.budget-capsule-item.active'), 'dining.wxss must define active budget style')
})

test('AI smart meal planning top chat input, collapsible options drawer, and custom budget input', async () => {
  const apiCalls = []
  const mockApi = {
    post: async (path, data) => {
      apiCalls.push({ path, data })
      if (path === '/customer/session/tags/update') {
        return {
          sessionId: data.sessionId,
          accumulatedTags: data.tags
        }
      }
      return {}
    }
  }

  const page = createPageInstance(loadDiningPage(mockApi), {
    sessionId: 'sess_custom_budget_test',
    openid: 'openid_budget_user',
    activeTab: 'ai'
  })

  // 1. 抽屉式选项卡卡片折叠/展开测试
  assert.equal(page.data.showOptionsDrawer, false, 'options drawer defaults to shrunken/collapsed state')
  page.toggleOptionsDrawer()
  assert.equal(page.data.showOptionsDrawer, true, 'options drawer toggles to open')
  page.toggleOptionsDrawer()
  assert.equal(page.data.showOptionsDrawer, false, 'options drawer toggles to closed')

  // 2. 自定义预算输入测试
  assert.equal(page.data.customBudget, '')
  page.onCustomBudgetInput({ detail: { value: '人均60' } })
  assert.equal(page.data.customBudget, '人均60')
  assert.equal(page.data.selectedBudget, '人均60')

  // 等待防抖同步定时器触发
  await new Promise(resolve => setTimeout(resolve, 450))
  const lastCall = apiCalls[apiCalls.length - 1]
  assert.ok(lastCall, 'should have called tags update API')
  assert.equal(lastCall.data.tags.budgetLevel, '人均60')

  // 3. 点击预设预算会清除自定义预算
  await page.onSelectBudget({ currentTarget: { dataset: { val: '高端' } } })
  assert.equal(page.data.selectedBudget, '高端')
  assert.equal(page.data.customBudget, '', 'preset budget selection clears customBudget')

  // 4. 清除自定义预算恢复为不限
  page.onCustomBudgetInput({ detail: { value: '300元' } })
  assert.equal(page.data.customBudget, '300元')
  page.clearCustomBudget()
  assert.equal(page.data.customBudget, '')
  assert.equal(page.data.selectedBudget, '不限')

  // 5. WXML 静态检查：顶置对话舱、抽屉式结构与自定义输入框
  const wxml = fs.readFileSync(path.join(__dirname, 'dining.wxml'), 'utf8')
  assert.ok(wxml.includes('hero-chat-card'), 'dining.wxml must place hero chat card at top')
  assert.ok(wxml.includes('collapsible-header-bar'), 'dining.wxml must include collapsible-header-bar')
  assert.ok(wxml.includes('mini-summary-pill-row'), 'dining.wxml must render mini-summary-pill-row for compact state')
  assert.ok(wxml.includes('custom-budget-input'), 'dining.wxml must support custom budget input')
  assert.ok(wxml.includes('bindinput="onCustomBudgetInput"'), 'dining.wxml must bind onCustomBudgetInput')
  assert.ok(wxml.includes('bindtap="toggleOptionsDrawer"'), 'dining.wxml must bind toggleOptionsDrawer')

  // 6. WXSS 静态检查：顶置输入舱与抽屉折叠样式
  const wxss = fs.readFileSync(path.join(__dirname, 'dining.wxss'), 'utf8')
  assert.ok(wxss.includes('.hero-chat-card'), 'dining.wxss must define .hero-chat-card')
  assert.ok(wxss.includes('.collapsible-header-bar'), 'dining.wxss must define .collapsible-header-bar')
  assert.ok(wxss.includes('.custom-budget-field'), 'dining.wxss must define .custom-budget-field')
  assert.ok(wxss.includes('.drawer-collapse-bar'), 'dining.wxss must define .drawer-collapse-bar')
})

test('onSwitchToStaff releases empty table session, clears customer auth, and routes to waiter login', async () => {
  const calls = []
  let reLaunchUrl = ''
  const storage = {
    active_dining_session: { storeId: '1', tableId: '3', tableNumber: 'A03' },
    customer_party_size: '2',
    customer_openid: 'wx_openid_123',
    token: 'customer_token_123',
    userInfo: { role: 'CUSTOMER', username: '微信顾客' }
  }

  let modalOpts = null
  const wxOverrides = {
    showModal(opts) {
      modalOpts = opts
      if (opts && opts.success) opts.success({ confirm: true })
    },
    showLoading() {},
    hideLoading() {},
    getStorageSync(k) { return storage[k] || null },
    setStorageSync(k, v) { storage[k] = v },
    removeStorageSync(k) { delete storage[k] },
    reLaunch(opts) { reLaunchUrl = opts && opts.url }
  }

  const api = {
    async post(path, data) {
      calls.push({ path, data })
      if (path === '/customer/session/cancel-empty') {
        return { released: true, tableId: 3 }
      }
      return {}
    }
  }

  const page = createPageInstance(loadDiningPage(api, wxOverrides), {
    sessionId: 'sess_empty_3',
    tableId: '3',
    storeId: '1',
    orders: [],
    hasActiveOrders: false
  })

  await page.onSwitchToStaff()

  // 1. 验证调用了后端 /customer/session/cancel-empty 释放桌台
  const cancelCall = calls.find(c => c.path === '/customer/session/cancel-empty')
  assert.ok(cancelCall, '必须调用 /customer/session/cancel-empty 释放空开台桌台')
  assert.equal(cancelCall.data.sessionId, 'sess_empty_3')
  assert.equal(cancelCall.data.tableId, 3)

  // 2. 验证 wx.showModal 字符数符合微信真机硬性规范（<= 4 字符）
  assert.ok(modalOpts, '必须调用 wx.showModal 弹窗')
  assert.ok(modalOpts.confirmText && modalOpts.confirmText.length <= 4, '微信规范要求 confirmText 不得超过 4 个字符')
  assert.ok(modalOpts.cancelText && modalOpts.cancelText.length <= 4, '微信规范要求 cancelText 不得超过 4 个字符')

  // 3. 验证顾客身份与餐桌缓存被彻底清空
  assert.equal(storage.active_dining_session, undefined, 'active_dining_session 应被清除')
  assert.equal(storage.customer_party_size, undefined, 'customer_party_size 应被清除')
  assert.equal(storage.token, undefined, '顾客身份 token 应被清除以避免路由死循环')
  assert.equal(storage.userInfo, undefined, '顾客 userInfo 应被清除')

  // 4. 验证跳转员工登录页
  assert.equal(reLaunchUrl, '/pages/login/login?mode=waiter', '应重定向到员工工作台登录入口')

  // 5. 静态检查：WXML 与 WXSS
  const wxml = fs.readFileSync(path.join(__dirname, 'dining.wxml'), 'utf8')
  assert.ok(wxml.includes('mandatory-staff-tag'), 'dining.wxml 必须包含员工入口通道')
  assert.ok(wxml.includes('mandatory-staff-escape'), 'dining.wxml 必须包含员工免选桌通道')
  assert.ok(wxml.includes('catchtap="onSwitchToStaff"'), 'dining.wxml 必须使用 catchtap 绑定 onSwitchToStaff')
  assert.ok(wxml.includes('catchtap="goWaiterEntry"'), 'dining.wxml 必须使用 catchtap 绑定 goWaiterEntry')

  const wxss = fs.readFileSync(path.join(__dirname, 'dining.wxss'), 'utf8')
  assert.ok(wxss.includes('.mandatory-staff-tag'), 'dining.wxss 必须包含 .mandatory-staff-tag 样式')
  assert.ok(wxss.includes('.mandatory-staff-escape'), 'dining.wxss 必须包含 .mandatory-staff-escape 样式')

  const indexWxss = fs.readFileSync(path.join(__dirname, '../index/index.wxss'), 'utf8')
  assert.ok(indexWxss.includes('.abnormal-modal-card'), 'index.wxss 必须包含 .abnormal-modal-card')
  assert.ok(indexWxss.includes('.reason-tag.active'), 'index.wxss 必须包含 .reason-tag.active')
  assert.ok(indexWxss.includes('.btn-confirm-danger'), 'index.wxss 必须包含 .btn-confirm-danger')
})

test('onSwitchToStaff gracefully executes switch even if wx.showModal triggers fail callback', async () => {
  let reLaunchUrl = null
  const wxOverrides = {
    showModal(opts) {
      if (opts && opts.fail) opts.fail(new Error('showModal failed'))
    },
    showLoading() {},
    hideLoading() {},
    getStorageSync() { return null },
    setStorageSync() {},
    removeStorageSync() {},
    reLaunch(opts) { reLaunchUrl = opts && opts.url }
  }
  const page = createPageInstance(loadDiningPage({}, wxOverrides), {})
  await page.onSwitchToStaff()
  assert.equal(reLaunchUrl, '/pages/login/login?mode=waiter', 'showModal 异常时降级跳转员工登录页')
})

test('Multi-select preference matrix and custom budget interactions with WXS and state map', async () => {
  const page = createPageInstance(loadDiningPage({}, {}), {
    selectedTastes: [],
    selectedAvoids: [],
    selectedTastesMap: {},
    selectedAvoidsMap: {},
    customBudget: '',
    customBudgetFocus: false
  })

  // 1. Custom budget field focus and blur
  page.onTapCustomBudgetField()
  assert.equal(page.data.customBudgetFocus, true, 'Tapping custom budget container focuses input')
  page.onCustomBudgetBlur()
  assert.equal(page.data.customBudgetFocus, false, 'Blurring custom budget container clears focus')

  // 2. onToggleTaste updates both selectedTastes array and selectedTastesMap
  await page.onToggleTaste({ currentTarget: { dataset: { val: '清淡免辣' } } })
  assert.deepEqual(Array.from(page.data.selectedTastes), ['清淡免辣'])
  assert.equal(page.data.selectedTastesMap['清淡免辣'], true)

  await page.onToggleTaste({ currentTarget: { dataset: { val: '酸甜开胃' } } })
  assert.deepEqual(Array.from(page.data.selectedTastes), ['清淡免辣', '酸甜开胃'])
  assert.equal(page.data.selectedTastesMap['清淡免辣'], true)
  assert.equal(page.data.selectedTastesMap['酸甜开胃'], true)

  // Toggle off
  await page.onToggleTaste({ currentTarget: { dataset: { val: '清淡免辣' } } })
  assert.deepEqual(Array.from(page.data.selectedTastes), ['酸甜开胃'])
  assert.equal(page.data.selectedTastesMap['清淡免辣'], undefined)
  assert.equal(page.data.selectedTastesMap['酸甜开胃'], true)

  // 3. onToggleAvoid updates both selectedAvoids array and selectedAvoidsMap
  await page.onToggleAvoid({ currentTarget: { dataset: { val: '不吃香菜' } } })
  assert.deepEqual(Array.from(page.data.selectedAvoids), ['不吃香菜'])
  assert.equal(page.data.selectedAvoidsMap['不吃香菜'], true)

  await page.onToggleAvoid({ currentTarget: { dataset: { val: '海鲜过敏' } } })
  assert.deepEqual(Array.from(page.data.selectedAvoids), ['不吃香菜', '海鲜过敏'])
  assert.equal(page.data.selectedAvoidsMap['海鲜过敏'], true)

  // Toggle off
  await page.onToggleAvoid({ currentTarget: { dataset: { val: '不吃香菜' } } })
  assert.deepEqual(Array.from(page.data.selectedAvoids), ['海鲜过敏'])
  assert.equal(page.data.selectedAvoidsMap['不吃香菜'], undefined)
  assert.equal(page.data.selectedAvoidsMap['海鲜过敏'], true)

  // 4. Static WXML verification: WXS fn.hasItem module and zero .includes( in WXML
  const wxml = fs.readFileSync(path.join(__dirname, 'dining.wxml'), 'utf8')
  assert.ok(wxml.includes('<wxs module="fn">'), 'dining.wxml must include WXS fn module')
  assert.ok(wxml.includes('fn.hasItem(selectedTastes, item)'), 'dining.wxml must use fn.hasItem for tastes')
  assert.ok(wxml.includes('fn.hasItem(selectedAvoids, item)'), 'dining.wxml must use fn.hasItem for avoids')
  assert.equal(wxml.includes('.includes('), false, 'dining.wxml must NOT contain unsupported .includes(')

  // 5. Static WXSS verification
  const wxss = fs.readFileSync(path.join(__dirname, 'dining.wxss'), 'utf8')
  assert.ok(wxss.includes('.filter-chip-item:active'), 'dining.wxss must have active scale feedback')
  assert.ok(wxss.includes('.filter-chip-item.active'), 'dining.wxss must have active state styling')
  assert.ok(wxss.includes('.filter-chip-item.avoid-chip.active'), 'dining.wxss must have avoid active styling')
})









