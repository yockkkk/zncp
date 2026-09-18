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
          openid: 'openid-copilot-test',
          unionid: ''
        }),
        getCustomerProfile: () => ({ name: '王先生', phone: '13812345678', dinerCount: 2 }),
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

test('formatActionTrace normalizes string traces into structured step objects with icon, title, desc, and done status', () => {
  const page = createPageInstance(loadDiningPage({}))
  assert.equal(typeof page.formatActionTrace, 'function')

  const inputTraces = [
    '🔍 定位菜品: 精品五花肉',
    '🛒 加入购物车: 数量 x2',
    '🧾 自动提交点单: 批次 #2 送达后厨',
    '⏳ 留存购物车待确认'
  ]

  const formatted = page.formatActionTrace(inputTraces)
  assert.equal(formatted.length, 4)

  assert.equal(formatted[0].step, 1)
  assert.equal(formatted[0].icon, '🔍')
  assert.equal(formatted[0].title, '定位菜品')
  assert.equal(formatted[0].desc, '精品五花肉')
  assert.equal(formatted[0].status, 'done')

  assert.equal(formatted[1].step, 2)
  assert.equal(formatted[1].icon, '🛒')
  assert.equal(formatted[1].title, '加入购物车')
  assert.equal(formatted[1].desc, '数量 x2')
  assert.equal(formatted[1].status, 'done')

  assert.equal(formatted[2].step, 3)
  assert.equal(formatted[2].icon, '🧾')
  assert.equal(formatted[2].title, '自动提交点单')
  assert.match(formatted[2].desc, /批次 #2/)
  assert.equal(formatted[2].status, 'done')

  assert.equal(formatted[3].step, 4)
  assert.equal(formatted[3].icon, '⏳')
  assert.equal(formatted[3].title, '留存购物车')
  assert.equal(formatted[3].status, 'done')
})

test('Customer Copilot dish addition renders dynamic Action Trace steps and triggers cart bounce and dish highlight', async () => {
  const api = {
    async post(path, data) {
      if (path === '/customer/copilot/chat') {
        return {
          intent: 'CART_MUTATION',
          reply: '已为您添加2份精品五花肉',
          actionTrace: [
            '🔍 定位菜品: 精品五花肉',
            '🛒 加入购物车: 数量 x2',
            '⏳ 留存购物车待确认'
          ],
          actionCard: {
            action: 'CART_ADD',
            dishId: 102,
            dishName: '精品五花肉',
            delta: 2,
            currentQty: 0,
            targetQty: 2,
            unitPrice: 32.0,
            requireConfirm: false
          }
        }
      }
      return {}
    }
  }

  const page = createPageInstance(loadDiningPage(api), {
    sessionId: 'sess_trace_01',
    openid: 'openid-trace-01',
    tableNumber: 'A01',
    cart: {},
    cartCount: 0,
    cartTotal: '0.00',
    copilotInput: '来两份五花肉'
  })

  await page.sendCopilotMessage()

  // 1. 购物车实时响应与数值更新
  assert.equal(page.data.cart['102'].quantity, 2)
  assert.equal(page.data.cartCount, 2)
  assert.equal(page.data.cartTotal, '64.00')
  assert.equal(page.data.highlightDishId, 102, '目标菜品应触发高亮脉冲')
  assert.equal(page.data.cartBouncing, true, '购物车应触发跳动弹性动画')

  // 2. Action Trace 与结构化卡片渲染在消息流中
  const msgs = page.data.copilotMessages
  const lastMsg = msgs[msgs.length - 1]
  assert.equal(lastMsg.role, 'assistant')
  assert.ok(Array.isArray(lastMsg.actionTrace), '必须包含 Action Trace 步骤')
  assert.equal(lastMsg.actionTrace.length, 3)
  assert.equal(lastMsg.actionTrace[0].icon, '🔍')
  assert.equal(lastMsg.actionTrace[1].icon, '🛒')
  assert.equal(lastMsg.actionTrace[2].icon, '⏳')

  // 3. 结构化内嵌卡片验证
  assert.ok(lastMsg.structuredCard, '应挂载结构化信息卡片')
  assert.equal(lastMsg.structuredCard.badge, '加购')
  assert.match(lastMsg.structuredCard.title, /精品五花肉/)
})

test('Customer Copilot auto-order loop: "加2份五花肉并下单" mutates cart, submits order to backend, and renders Order Batch Status Card', async () => {
  const submittedOrders = []
  const statusCalls = []

  const api = {
    async post(path, data) {
      if (path === '/customer/copilot/chat') {
        return {
          intent: 'CART_MUTATION',
          reply: '已为您添加2份精品五花肉并极速落单后厨！',
          actionTrace: [
            '🔍 定位菜品: 精品五花肉',
            '🛒 加入购物车: 数量 x2',
            '🧾 自动提交点单'
          ],
          actionCard: {
            action: 'CART_ADD',
            dishId: 102,
            dishName: '精品五花肉',
            delta: 2,
            currentQty: 0,
            targetQty: 2,
            unitPrice: 32.0,
            autoSubmit: true,
            requireConfirm: false
          }
        }
      }
      if (path === '/customer/session/order/submit') {
        submittedOrders.push(data)
        return {
          sessionId: data.sessionId,
          recordId: 88,
          itemCount: 1,
          totalQuantity: 2,
          totalAmount: 64.00,
          status: 'PENDING'
        }
      }
      return {}
    },
    async get(path) {
      if (path.includes('/customer/session/status')) {
        statusCalls.push(path)
        return {
          currentDiningStage: 'COOKING',
          currentDiningStageDesc: '制作中',
          grandTotalQuantity: 2,
          grandTotalAmount: '64.00',
          orders: [
            {
              id: 88,
              status: 'PENDING',
              totalAmount: '64.00',
              items: [{ dishId: 102, name: '精品五花肉', quantity: 2, price: 32.0 }]
            }
          ]
        }
      }
      return {}
    }
  }

  const page = createPageInstance(loadDiningPage(api), {
    sessionId: 'sess_auto_order_01',
    openid: 'openid-auto-01',
    tableNumber: 'A02',
    cart: {},
    cartCount: 0,
    cartTotal: '0.00',
    orders: [],
    copilotInput: '加2份五花肉并下单'
  })

  await page.sendCopilotMessage()

  // 1. 验证调用了点单提交接口
  assert.equal(submittedOrders.length, 1, '必须自动发起 /customer/session/order/submit')
  assert.equal(submittedOrders[0].sessionId, 'sess_auto_order_01')
  assert.equal(submittedOrders[0].items[0].dishId, 102)
  assert.equal(submittedOrders[0].items[0].quantity, 2)

  // 2. 验证本地购物车已被清空，并刷新了桌台就餐状态
  assert.equal(page.data.cartCount, 0, '自动下单成功后本地购物车应清空')
  assert.equal(page.data.cartTotal, '0.00')
  assert.ok(statusCalls.length > 0, '必须重新拉取最新 session 状态')
  assert.equal(page.data.diningStage, 'COOKING')

  // 3. 验证聊天流中生成了 Order Batch Status Card
  const msgs = page.data.copilotMessages
  const lastMsg = msgs[msgs.length - 1]
  assert.ok(lastMsg.orderBatchCard, '必须在 assistant 回复中挂载 Order Batch Status Card')
  assert.equal(lastMsg.orderBatchCard.orderId, 88)
  assert.equal(lastMsg.orderBatchCard.totalAmount, '64.00')
  assert.match(lastMsg.orderBatchCard.title, /批次/)
  assert.equal(lastMsg.orderBatchCard.items.length, 1)
  assert.equal(lastMsg.orderBatchCard.items[0].name, '精品五花肉')
  assert.equal(lastMsg.orderBatchCard.items[0].quantity, 2)

  // 4. 验证 Action Trace 步骤包含自动提交
  assert.equal(lastMsg.actionTrace.length, 3)
  assert.equal(lastMsg.actionTrace[2].icon, '🧾')
  assert.equal(lastMsg.actionTrace[2].title, '自动提交点单')
})

test('Order Batch Status Card interaction: onBatchCardReturn triggers DISH_RETURN_REQUEST card for waiter approval', () => {
  const page = createPageInstance(loadDiningPage({}))
  assert.equal(typeof page.onBatchCardReturn, 'function')

  const batchCardData = {
    orderId: 88,
    status: 'PENDING',
    statusDesc: '待接单 · 制作中',
    totalAmount: '64.00',
    items: [{ dishId: 102, name: '精品五花肉', quantity: 2, price: 32 }]
  }

  page.onBatchCardReturn({
    currentTarget: {
      dataset: {
        batch: batchCardData
      }
    }
  })

  assert.notEqual(page.data.currentActionCard, null)
  assert.equal(page.data.currentActionCard.action, 'DISH_RETURN_REQUEST')
  assert.equal(page.data.currentActionCard.orderId, 88)
  assert.equal(page.data.currentActionCard.dishName, '精品五花肉')
  assert.equal(page.data.currentActionCard.delta, -2)
  assert.match(page.data.currentActionCard.confirmPrompt, /服务员到桌/)
})

test('Modern drawer accessories and quick chip presets execute cleanly', async () => {
  let toastTitle = ''
  const wxOverrides = {
    showToast(opts) { toastTitle = opts && opts.title }
  }
  const api = {
    async post(path) {
      if (path === '/customer/copilot/chat') {
        return { reply: '为您推荐以下招牌菜' }
      }
      return {}
    }
  }
  const page = createPageInstance(loadDiningPage(api, wxOverrides), {
    sessionId: 'sess_preset_test',
    openid: 'openid-preset',
    copilotInput: ''
  })

  // 1. 顶部设置与附件按钮
  page.onCopilotSettings()
  assert.match(toastTitle, /AI 伙伴/)

  page.onCopilotAccessory()
  assert.match(toastTitle, /拍照识别/)

  page.toggleVoiceMode()
  assert.match(toastTitle, /语音录入/)

  // 2. 底部快捷芯片点击填入并发送
  page.sendCopilotPreset({
    currentTarget: {
      dataset: {
        text: '🔥 招牌推荐'
      }
    }
  })
  await page.sendCopilotMessage()
  assert.equal(page.data.copilotInput, '', '发送后重置为空')
})
