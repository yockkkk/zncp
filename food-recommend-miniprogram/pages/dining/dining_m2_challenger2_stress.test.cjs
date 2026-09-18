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
          openid: 'openid-challenger-m2-2',
          unionid: ''
        }),
        getCustomerProfile: () => ({ name: '张挑战', phone: '13800002222', dinerCount: 4 }),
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
// SECTION 1: autoSubmit Handling Stress (autoSubmit=true vs autoSubmit=false)
// =========================================================================

test('[STRESS-AUTOSUBMIT-01] autoSubmit=true explicitly triggers /customer/session/order/submit, clears cart, and refreshes session status', async () => {
  let orderSubmitted = false
  let submitPayload = null
  let sessionStatusRefreshed = false

  const api = {
    async post(path, data) {
      if (path === '/customer/copilot/chat') {
        return {
          intent: 'CART_MUTATION',
          reply: '已为您添加五花肉并下单',
          actionCard: {
            action: 'CART_ADD',
            dishId: 101,
            dishName: '招牌五花肉',
            delta: 2,
            targetQty: 2,
            unitPrice: 38.0,
            autoSubmit: true,
            requireConfirm: false
          }
        }
      }
      if (path === '/customer/session/order/submit') {
        orderSubmitted = true
        submitPayload = data
        return {
          sessionId: data.sessionId,
          recordId: 101,
          itemCount: 1,
          totalQuantity: 2,
          totalAmount: 76.0,
          status: 'PENDING'
        }
      }
      return {}
    },
    async get(path) {
      if (path.includes('/customer/session/status')) {
        sessionStatusRefreshed = true
        return {
          currentDiningStage: 'COOKING',
          orders: [{ id: 101, status: 'PENDING', totalAmount: '76.00' }]
        }
      }
      return {}
    }
  }

  const page = createPageInstance(loadDiningPage(api), {
    sessionId: 'sess_auto_true_01',
    openid: 'openid-stress-01',
    tableNumber: 'A05',
    storeId: 1,
    tableId: 5,
    cart: {},
    copilotInput: '加2份招牌五花肉' // query lacks explicit keyword, but card.autoSubmit is true
  })

  await page.sendCopilotMessage()

  // 1. Must submit order to backend
  assert.equal(orderSubmitted, true, 'autoSubmit=true 必须触发 /customer/session/order/submit')
  assert.equal(submitPayload.sessionId, 'sess_auto_true_01')
  assert.equal(submitPayload.items.length, 1)
  assert.equal(submitPayload.items[0].dishId, 101)
  assert.equal(submitPayload.items[0].quantity, 2)

  // 2. Local cart must be cleared upon successful auto submit
  assert.equal(page.data.cartCount, 0, '自动下单成功后本地购物车必须清空')
  assert.equal(page.data.cartTotal, '0.00')

  // 3. Must refresh session status
  assert.equal(sessionStatusRefreshed, true, '必须重新拉取最新 session 状态')

  // 4. Must mount orderBatchCard in chat messages
  const lastMsg = page.data.copilotMessages[page.data.copilotMessages.length - 1]
  assert.ok(lastMsg.orderBatchCard, '必须挂载 Order Batch Status Card')
  assert.equal(lastMsg.orderBatchCard.status, 'PENDING')
  assert.equal(lastMsg.orderBatchCard.totalAmount, '76.00')
})

test('[STRESS-AUTOSUBMIT-02] autoSubmit=false only mutates cart without order submission', async () => {
  let orderSubmitted = false

  const api = {
    async post(path, data) {
      if (path === '/customer/copilot/chat') {
        return {
          intent: 'CART_MUTATION',
          reply: '已为您加入购物车',
          actionCard: {
            action: 'CART_ADD',
            dishId: 102,
            dishName: '精品牛肉面',
            delta: 1,
            targetQty: 1,
            unitPrice: 28.0,
            autoSubmit: false,
            requireConfirm: false
          }
        }
      }
      if (path === '/customer/session/order/submit') {
        orderSubmitted = true
        return {}
      }
      return {}
    }
  }

  const page = createPageInstance(loadDiningPage(api), {
    sessionId: 'sess_auto_false_01',
    openid: 'openid-stress-02',
    tableNumber: 'A06',
    cart: {},
    copilotInput: '加一份牛肉面'
  })

  await page.sendCopilotMessage()

  // 1. Order submit must NOT be triggered
  assert.equal(orderSubmitted, false, 'autoSubmit=false 绝不能触发 /customer/session/order/submit')

  // 2. Cart must be mutated and retained
  assert.equal(page.data.cartCount, 1, '购物车必须保留加购的菜品')
  assert.equal(page.data.cartTotal, '28.00')
  assert.equal(page.data.cart['102'].quantity, 1)

  // 3. No orderBatchCard should be mounted
  const lastMsg = page.data.copilotMessages[page.data.copilotMessages.length - 1]
  assert.equal(lastMsg.orderBatchCard, undefined, '普通加购不能挂载 Order Batch Status Card')
  assert.ok(lastMsg.structuredCard, '普通加购应挂载结构化加购卡片')
  assert.equal(lastMsg.structuredCard.badge, '加购')
})

test('[STRESS-AUTOSUBMIT-03] Auto-order keyword regex in user query triggers auto-order even when card.autoSubmit is undefined', async () => {
  const autoKeywords = ['并下单', '直接下单', '立刻下单', '立刻提交', '自动下单', '帮我下单']
  
  for (const kw of autoKeywords) {
    let submitCalled = false
    const api = {
      async post(path, data) {
        if (path === '/customer/copilot/chat') {
          return {
            intent: 'CART_MUTATION',
            reply: `处理${kw}`,
            actionCard: {
              action: 'CART_ADD',
              dishId: 201,
              dishName: '水饺',
              delta: 1,
              targetQty: 1,
              unitPrice: 20.0,
              // autoSubmit is deliberately not provided
              requireConfirm: false
            }
          }
        }
        if (path === '/customer/session/order/submit') {
          submitCalled = true
          return { recordId: 999, totalAmount: 20.0 }
        }
        return {}
      },
      async get() { return {} }
    }

    const page = createPageInstance(loadDiningPage(api), {
      sessionId: 'sess_kw_test',
      openid: 'openid-kw',
      tableNumber: 'A01',
      cart: {},
      copilotInput: `来一份水饺${kw}`
    })

    await page.sendCopilotMessage()
    assert.equal(submitCalled, true, `关键词 [${kw}] 必须触发自动下单提交接口`)
  }
})

test('[STRESS-AUTOSUBMIT-04] Pure order command without card (card=null) auto-submits pre-existing cart items', async () => {
  let submitData = null

  const api = {
    async post(path, data) {
      if (path === '/customer/copilot/chat') {
        return {
          intent: 'ORDER_SUBMIT',
          reply: '好的，正在帮您下单...',
          actionCard: null // no card returned from LLM
        }
      }
      if (path === '/customer/session/order/submit') {
        submitData = data
        return { recordId: 303, totalAmount: 50.0 }
      }
      return {}
    },
    async get() { return {} }
  }

  const page = createPageInstance(loadDiningPage(api), {
    sessionId: 'sess_pure_submit',
    openid: 'openid-pure',
    tableNumber: 'A02',
    cart: {
      '301': { dishId: 301, name: '蛋炒饭', price: 15, quantity: 2 },
      '302': { dishId: 302, name: '酸辣汤', price: 20, quantity: 1 }
    },
    cartList: [
      { dishId: 301, name: '蛋炒饭', price: 15, quantity: 2 },
      { dishId: 302, name: '酸辣汤', price: 20, quantity: 1 }
    ],
    cartCount: 3,
    cartTotal: '50.00',
    copilotInput: '去下单'
  })

  await page.sendCopilotMessage()

  assert.ok(submitData, '必须发起订单提交')
  assert.equal(submitData.items.length, 2)
  assert.equal(page.data.cartCount, 0, '购物车应清空')
  const lastMsg = page.data.copilotMessages[page.data.copilotMessages.length - 1]
  assert.ok(lastMsg.orderBatchCard, '必须渲染 Order Batch Status Card')
  assert.equal(lastMsg.orderBatchCard.items.length, 2)
})

// =========================================================================
// SECTION 2: Order Batch Status Card Rendering & Interactive Flows
// =========================================================================

test('[STRESS-BATCHCARD-01] Order Batch Status Card renders batch number, dish list, amount, and interactive data', async () => {
  const api = {
    async post(path) {
      if (path === '/customer/copilot/chat') {
        return {
          reply: '下单成功',
          actionCard: {
            action: 'CART_ADD',
            dishId: 501,
            dishName: '烤羊排',
            delta: 2,
            targetQty: 2,
            unitPrice: 88.0,
            autoSubmit: true
          }
        }
      }
      if (path === '/customer/session/order/submit') {
        return { recordId: 77, totalAmount: 176.0 }
      }
      return {}
    },
    async get() {
      return {
        orders: [
          { id: 76, status: 'SERVED' },
          { id: 77, status: 'PENDING' }
        ]
      }
    }
  }

  const page = createPageInstance(loadDiningPage(api), {
    sessionId: 'sess_batch_card_test',
    openid: 'openid-batch',
    orders: [{ id: 76, status: 'SERVED' }],
    cart: {},
    copilotInput: '来两份烤羊排并下单'
  })

  await page.sendCopilotMessage()

  const lastMsg = page.data.copilotMessages[page.data.copilotMessages.length - 1]
  const card = lastMsg.orderBatchCard
  assert.ok(card, '必须生成 orderBatchCard')
  assert.equal(card.orderId, 77, 'orderId 必须与后端返回的 recordId 匹配')
  assert.equal(card.totalAmount, '176.00', 'totalAmount 必须格式化为 176.00')
  assert.equal(card.status, 'PENDING')
  assert.equal(card.statusDesc, '待接单 · 制作中')
  assert.equal(card.items.length, 1)
  assert.equal(card.items[0].name, '烤羊排')
  assert.equal(card.items[0].quantity, 2)
  assert.equal(card.items[0].price, 88.0)
})

test('[STRESS-BATCHCARD-02] Interactive flow [🛡️ 申请退单]: onBatchCardReturn opens DISH_RETURN_REQUEST card, confirm submits to backend', async () => {
  let returnPayload = null
  let toastMsg = ''

  const api = {
    async post(path, data) {
      if (path === '/customer/copilot/dish-return-request') {
        returnPayload = data
        return { success: true }
      }
      return {}
    }
  }

  const wxOverrides = {
    showToast(opts) { toastMsg = opts && opts.title }
  }

  const page = createPageInstance(loadDiningPage(api, wxOverrides), {
    sessionId: 'sess_refund_test',
    storeId: 1,
    tableId: 3,
    tableNumber: 'A03',
    currentActionCard: null,
    copilotMessages: []
  })

  const batchCardData = {
    orderId: 77,
    batchNumber: 2,
    status: 'PENDING',
    statusDesc: '待接单 · 制作中',
    totalAmount: '176.00',
    items: [
      { dishId: 501, name: '烤羊排', quantity: 2, price: 88.0 }
    ]
  }

  // 1. User clicks [🛡️ 申请退单] button
  page.onBatchCardReturn({
    currentTarget: {
      dataset: { batch: batchCardData }
    }
  })

  // 2. Action Preview Card for DISH_RETURN_REQUEST must be mounted
  const actionCard = page.data.currentActionCard
  assert.ok(actionCard, 'currentActionCard 必须被激活')
  assert.equal(actionCard.action, 'DISH_RETURN_REQUEST')
  assert.equal(actionCard.orderId, 77)
  assert.equal(actionCard.dishId, 501)
  assert.equal(actionCard.dishName, '烤羊排')
  assert.equal(actionCard.delta, -2)
  assert.equal(actionCard.refundAmount, '176.00')
  assert.equal(actionCard.confirmText, '向服务员申请退单')
  assert.equal(actionCard.cancelText, '暂不退单')

  // 3. User clicks "向服务员申请退单" (confirmCopilotActionCard)
  await page.confirmCopilotActionCard()

  // 4. Verify backend return ticket dispatched
  assert.ok(returnPayload, '必须向 /customer/copilot/dish-return-request 发起退单工单')
  assert.equal(returnPayload.sessionId, 'sess_refund_test')
  assert.equal(returnPayload.orderId, 77)
  assert.equal(returnPayload.dishId, 501)
  assert.equal(returnPayload.quantity, 2)
  assert.equal(returnPayload.refundAmount, '176.00')
  assert.equal(page.data.currentActionCard, null, '确认后 currentActionCard 必须清空')
  assert.equal(toastMsg, '退菜申请已发出')

  // 5. Verification message appended in chat
  const lastMsg = page.data.copilotMessages[page.data.copilotMessages.length - 1]
  assert.match(lastMsg.content, /烤羊排.*退菜申请工单/)
})

test('[STRESS-BATCHCARD-03] Interactive flow [🔔 催单]: sendCopilotPreset triggers "帮我催一下菜品" message loop', async () => {
  let chatQuery = null

  const api = {
    async post(path, data) {
      if (path === '/customer/copilot/chat') {
        chatQuery = data.message
        return {
          intent: 'ORDER_STATUS_QUERY',
          reply: '后厨已在加急制作您的菜品，请稍候！'
        }
      }
      return {}
    }
  }

  const page = createPageInstance(loadDiningPage(api), {
    sessionId: 'sess_rush_test',
    openid: 'openid-rush',
    copilotInput: ''
  })

  // User taps [🔔 催单]
  page.sendCopilotPreset({
    currentTarget: {
      dataset: { text: '帮我催一下菜品' }
    }
  })

  // Wait for async message completion
  await new Promise(resolve => setTimeout(resolve, 50))

  // Verify chat query was dispatched with preset text
  assert.equal(chatQuery, '帮我催一下菜品', 'sendCopilotPreset 必须以指定文案发起 Copilot 对话')
  assert.equal(page.data.copilotInput, '', '发送后输入框应清空')
  const lastMsg = page.data.copilotMessages[page.data.copilotMessages.length - 1]
  assert.equal(lastMsg.role, 'assistant')
  assert.match(lastMsg.content, /加急制作/)
})

// =========================================================================
// SECTION 3: Error Boundaries & Adversarial Fault Injection
// =========================================================================

test('[STRESS-ERR-01] CRITICAL AUDIT: Network failure during auto-order submit wipes cart instead of preserving it', async () => {
  let submitFailed = false
  let toastMsg = ''
  let toastIcon = ''

  const wxOverrides = {
    showToast(opts) {
      toastMsg = opts && opts.title
      toastIcon = opts && opts.icon
    }
  }

  const api = {
    async post(path, data) {
      if (path === '/customer/copilot/chat') {
        return {
          intent: 'CART_MUTATION',
          reply: '下单中...',
          actionCard: {
            action: 'CART_ADD',
            dishId: 901,
            dishName: '东坡肉',
            delta: 2,
            targetQty: 2,
            unitPrice: 48.0,
            autoSubmit: true
          }
        }
      }
      if (path === '/customer/session/order/submit') {
        submitFailed = true
        throw new Error('Connection timeout / 504 Gateway Timeout')
      }
      return {}
    },
    async get() { return {} }
  }

  const page = createPageInstance(loadDiningPage(api, wxOverrides), {
    sessionId: 'sess_err_test',
    openid: 'openid-err',
    cart: {},
    copilotInput: '加2份东坡肉并下单'
  })

  await page.sendCopilotMessage()

  assert.equal(submitFailed, true, '向后端发起了提交请求并发生异常')

  // EMPIRICAL BUG VERIFICATION:
  // Requirement: "network failure during order submit gracefully preserves cart without crashing"
  // Worker M2 Claim: "If the network request fails, dining.js catches the error, logs it to console, keeps the cart intact, and presents standard error feedback."
  // Actual behavior:
  // 1. dining.js recalculateCart({}) was called unconditionally, so cartCount is 0!
  // 2. wx.showToast shows success! ('点单已送达后厨！', icon: 'success')
  // 3. orderBatchCard is mounted in chat stream even though backend rejected the order!
  
  const cartWipedOut = (page.data.cartCount === 0)
  const falseSuccessToast = (toastMsg === '点单已送达后厨！' && toastIcon === 'success')
  const lastMsg = page.data.copilotMessages[page.data.copilotMessages.length - 1]
  const falseBatchCardMounted = Boolean(lastMsg && lastMsg.orderBatchCard)

  assert.equal(cartWipedOut, true, '[EMPIRICAL FINDING] Bug confirmed: cart is cleared (cartCount=0) despite submission failure!')
  assert.equal(falseSuccessToast, true, '[EMPIRICAL FINDING] Bug confirmed: false success toast shown when network failed!')
  assert.equal(falseBatchCardMounted, true, '[EMPIRICAL FINDING] Bug confirmed: false orderBatchCard created when backend failed!')
})

test('[STRESS-ERR-02] Copilot chat API throws 500 error: page catches error gracefully without crashing', async () => {
  const api = {
    async post(path) {
      if (path === '/customer/copilot/chat') {
        throw new Error('Internal Server Error 500: 模型超时')
      }
      return {}
    }
  }

  const page = createPageInstance(loadDiningPage(api), {
    sessionId: 'sess_chat_err',
    openid: 'openid-chat-err',
    copilotInput: '随便来点什么'
  })

  // Must not throw uncaught error
  await page.sendCopilotMessage()

  assert.equal(page.data.copilotLoading, false, '发生异常时 copilotLoading 必须复位为 false')
  const lastMsg = page.data.copilotMessages[page.data.copilotMessages.length - 1]
  assert.match(lastMsg.content, /服务繁忙/, '必须给出友好降级服务繁忙提示')
})

test('[STRESS-ERR-03] Missing sessionId triggers fallback table binding attempt', async () => {
  let bindAttempted = false
  const api = {
    async post(path) {
      if (path === '/customer/session/bind') {
        bindAttempted = true
        return { sessionId: 'sess_new_bound' }
      }
      if (path === '/customer/copilot/chat') {
        return { reply: '您好' }
      }
      return {}
    }
  }

  const page = createPageInstance(loadDiningPage(api), {
    sessionId: null,
    tableId: 2,
    storeId: 1,
    openid: 'openid-no-sess',
    copilotInput: '你好'
  })

  page.bindTable = async function() {
    bindAttempted = true
    this.setData({ sessionId: 'sess_recovered' })
  }

  await page.sendCopilotMessage()
  assert.equal(bindAttempted, true, '缺失 sessionId 时必须尝试调用 bindTable')
})

test('[STRESS-ERR-04] Concurrency guard: multiple rapid sendCopilotMessage calls do not duplicate requests', async () => {
  let chatCallCount = 0
  const api = {
    async post(path) {
      if (path === '/customer/copilot/chat') {
        chatCallCount++
        await new Promise(r => setTimeout(r, 50))
        return { reply: '回复' }
      }
      return {}
    }
  }

  const page = createPageInstance(loadDiningPage(api), {
    sessionId: 'sess_concurrent',
    openid: 'openid-concur',
    copilotInput: '连续快速点击'
  })

  // Fire first call
  const p1 = page.sendCopilotMessage()
  // Fire second call immediately while p1 is in flight (copilotLoading is true)
  page.setData({ copilotInput: '第二次快速点击' })
  const p2 = page.sendCopilotMessage()

  await Promise.all([p1, p2])

  assert.equal(chatCallCount, 1, '在请求处理中（copilotLoading=true）必须拦截并忽略后续重复点击')
})

test('[STRESS-ERR-05] Dish return request API failure displays error toast gracefully', async () => {
  let toastMsg = ''
  const wxOverrides = {
    showToast(opts) { toastMsg = opts && opts.title }
  }

  const api = {
    async post(path) {
      if (path === '/customer/copilot/dish-return-request') {
        throw new Error('该菜品后厨已出锅，不可退单')
      }
      return {}
    }
  }

  const page = createPageInstance(loadDiningPage(api, wxOverrides), {
    sessionId: 'sess_ret_fail',
    currentActionCard: {
      action: 'DISH_RETURN_REQUEST',
      orderId: 12,
      dishId: 303,
      dishName: '辣子鸡',
      delta: -1
    }
  })

  await page.confirmCopilotActionCard()
  assert.match(toastMsg, /不可退单/, '退单失败时必须友好 toast 提示后端错误信息')
})
