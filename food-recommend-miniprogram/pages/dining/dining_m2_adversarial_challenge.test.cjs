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
          openid: 'openid-challenger-m2',
          unionid: ''
        }),
        getCustomerProfile: () => ({ name: '李测试', phone: '13900001111', dinerCount: 2 }),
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
// Area 1: Action Trace Normalization Stress & Adversarial Formats
// =========================================================================

test('[ADV-TRACE-01] formatActionTrace with corrupted, non-array inputs returns empty array', () => {
  const page = createPageInstance(loadDiningPage({}))
  const checkEmpty = (val) => {
    const res = page.formatActionTrace(val)
    assert.ok(Array.isArray(res))
    assert.equal(res.length, 0)
  }
  checkEmpty(null)
  checkEmpty(undefined)
  checkEmpty('string input')
  checkEmpty(12345)
  checkEmpty({ key: 'value' })
  checkEmpty(true)
  checkEmpty([])
})

test('[ADV-TRACE-02] formatActionTrace parses diverse prefix strings (🔍, 🛒, 🧾, ⏳) with colons (ASCII & CJK)', () => {
  const page = createPageInstance(loadDiningPage({}))
  const inputs = [
    '🔍 定位菜品: 精品五花肉',
    '🔍定位菜品：精品五花肉（微辣）',
    '🔍',
    '🛒 加入购物车: 数量 x3',
    '🛒特惠加购：2 份',
    '🛒',
    '🧾 自动提交点单: 批次 #10 送达后厨',
    '🧾 自动提交点单',
    '🧾',
    '⏳ 留存购物车待确认',
    '⏳ 留存购物车',
    '⏳ 留存购物车: 用户手动确认',
    '⏳ 留存购物车待付款结算',
    '⏳ 自定义等待步骤',
    '⏳',
    '💡 智能搭配建议: 搭配冰镇酸梅汤',
    '简单步骤无冒号',
    '带:多个:冒号:文本'
  ]

  const formatted = page.formatActionTrace(inputs)
  assert.equal(formatted.length, inputs.length)

  // 1. 🔍 variations
  assert.equal(formatted[0].icon, '🔍')
  assert.equal(formatted[0].title, '定位菜品')
  assert.equal(formatted[0].desc, '精品五花肉')
  assert.equal(formatted[0].step, 1)

  assert.equal(formatted[1].icon, '🔍')
  assert.equal(formatted[1].title, '定位菜品')
  assert.equal(formatted[1].desc, '精品五花肉（微辣）')

  assert.equal(formatted[2].icon, '🔍')
  assert.equal(formatted[2].title, '定位菜品')
  assert.equal(formatted[2].desc, '')

  // 2. 🛒 variations
  assert.equal(formatted[3].icon, '🛒')
  assert.equal(formatted[3].title, '加入购物车')
  assert.equal(formatted[3].desc, '数量 x3')

  assert.equal(formatted[4].icon, '🛒')
  assert.equal(formatted[4].title, '特惠加购')
  assert.equal(formatted[4].desc, '2 份')

  assert.equal(formatted[5].icon, '🛒')
  assert.equal(formatted[5].title, '加入购物车')
  assert.equal(formatted[5].desc, '')

  // 3. 🧾 variations
  assert.equal(formatted[6].icon, '🧾')
  assert.equal(formatted[6].title, '自动提交点单')
  assert.equal(formatted[6].desc, '批次 #10 送达后厨')

  assert.equal(formatted[7].icon, '🧾')
  assert.equal(formatted[7].title, '自动提交点单')
  assert.equal(formatted[7].desc, '已送达后厨备菜')

  assert.equal(formatted[8].icon, '🧾')
  assert.equal(formatted[8].title, '自动提交点单')
  assert.equal(formatted[8].desc, '已送达后厨备菜')

  // 4. ⏳ variations
  assert.equal(formatted[9].icon, '⏳')
  assert.equal(formatted[9].title, '留存购物车')
  assert.equal(formatted[9].desc, '待确认')

  assert.equal(formatted[10].icon, '⏳')
  assert.equal(formatted[10].title, '留存购物车')
  assert.equal(formatted[10].desc, '待确认提交')

  assert.equal(formatted[11].icon, '⏳')
  assert.equal(formatted[11].title, '留存购物车')
  assert.equal(formatted[11].desc, '用户手动确认')

  assert.equal(formatted[12].icon, '⏳')
  assert.equal(formatted[12].title, '留存购物车')
  assert.equal(formatted[12].desc, '待付款结算')

  assert.equal(formatted[13].icon, '⏳')
  assert.equal(formatted[13].title, '自定义等待步骤')
  assert.equal(formatted[13].desc, '待确认提交')

  assert.equal(formatted[14].icon, '⏳')
  assert.equal(formatted[14].title, '')
  assert.equal(formatted[14].desc, '待确认提交')

  // 5. Unrecognized / general prefixes
  assert.equal(formatted[15].icon, '✓')
  assert.equal(formatted[15].title, '💡 智能搭配建议')
  assert.equal(formatted[15].desc, '搭配冰镇酸梅汤')

  assert.equal(formatted[16].icon, '✓')
  assert.equal(formatted[16].title, '简单步骤无冒号')
  assert.equal(formatted[16].desc, '')

  assert.equal(formatted[17].icon, '✓')
  assert.equal(formatted[17].title, '带')
  assert.equal(formatted[17].desc, '多个:冒号:文本')
})

test('[ADV-TRACE-03] formatActionTrace preserves structured objects and handles empty/null elements', () => {
  const page = createPageInstance(loadDiningPage({}))
  const structuredItem = {
    step: 1,
    icon: '🔥',
    title: '特级主厨备菜',
    desc: '低温慢煮进行中',
    status: 'pending'
  }
  const inputs = [
    structuredItem,
    null,
    undefined,
    '',
    '   ',
    { customField: 42 }
  ]

  const formatted = page.formatActionTrace(inputs)
  assert.equal(formatted.length, 6)

  // Object preserved verbatim
  assert.equal(formatted[0], structuredItem)
  assert.equal(formatted[0].status, 'pending')

  // null & undefined handled gracefully without crash
  assert.equal(formatted[1].step, 2)
  assert.equal(formatted[1].icon, '✓')
  assert.equal(formatted[1].title, '')

  assert.equal(formatted[2].step, 3)
  assert.equal(formatted[2].icon, '✓')

  assert.equal(formatted[3].step, 4)
  assert.equal(formatted[3].title, '')

  // Non-null object preserved
  assert.equal(formatted[5].customField, 42)
})

// =========================================================================
// Area 2: Cart Badge Bounce Animation Lifecycle & Stress
// =========================================================================

test('[ADV-BOUNCE-01] Cart badge bounce triggers when cartCount > 0 and resets cartBouncing to false after 450ms', async () => {
  const page = createPageInstance(loadDiningPage({}))

  assert.equal(page.data.cartBouncing, false)

  // 1. Recalculate with positive count triggers bounce
  page.recalculateCart({
    '101': { dishId: 101, name: '宫保鸡丁', price: 28, quantity: 1 }
  })
  assert.equal(page.data.cartCount, 1)
  assert.equal(page.data.cartBouncing, true, 'cartCount > 0 必须触发 cartBouncing')

  // 2. Wait for 500ms timeout to clear
  await new Promise(resolve => setTimeout(resolve, 500))
  assert.equal(page.data.cartBouncing, false, '450ms 后 cartBouncing 必须自动恢复为 false')

  // 3. Recalculate with empty cart does NOT trigger bounce
  page.recalculateCart({})
  assert.equal(page.data.cartCount, 0)
  assert.equal(page.data.cartBouncing, false, '空购物车不应触发跳动')
})

test('[ADV-BOUNCE-02] Rapid 50-cycle recalculateCart calls converge safely to cartBouncing = false', async () => {
  const page = createPageInstance(loadDiningPage({}))

  for (let i = 1; i <= 50; i++) {
    page.recalculateCart({
      '101': { dishId: 101, name: '米饭', price: 2, quantity: i }
    })
  }
  assert.equal(page.data.cartCount, 50)
  assert.equal(page.data.cartTotal, '100.00')
  assert.equal(page.data.cartBouncing, true)

  // Wait for timer settlement
  await new Promise(resolve => setTimeout(resolve, 550))
  assert.equal(page.data.cartBouncing, false, '高频触发后 cartBouncing 最终必须稳定收敛为 false')
})

// =========================================================================
// Area 3: Reactive Cart Recalculations & Numerical Precision
// =========================================================================

test('[ADV-CALC-01] Floating-point currency precision under fractional prices (0.10, 19.99, 33.33)', () => {
  const page = createPageInstance(loadDiningPage({}))

  const cart = {
    '1': { dishId: 1, name: '纸巾', price: 0.10, quantity: 3 },       // 0.30
    '2': { dishId: 2, name: '特价饮料', price: 19.99, quantity: 3 },   // 59.97
    '3': { dishId: 3, name: '招牌牛腩', price: 33.33, quantity: 2 },   // 66.66
    '4': { dishId: 4, name: '高档海鲜', price: 88.88, quantity: 1 }    // 88.88
    // Total sum: 0.30 + 59.97 + 66.66 + 88.88 = 215.81
  }

  page.recalculateCart(cart)

  assert.equal(page.data.cartCount, 9)
  assert.equal(page.data.cartTotal, '215.81', '浮点累加必须精确保留 2 位小数，无精度溢出')
  assert.equal(page.data.cartList.length, 4)
})

test('[ADV-CALC-02] Zero-price complimentary dishes and zero/negative quantity filtering', () => {
  const page = createPageInstance(loadDiningPage({}))

  const cart = {
    '101': { dishId: 101, name: '免费大麦茶', price: 0, quantity: 4 },
    '102': { dishId: 102, name: '已删除菜品', price: 50, quantity: 0 },
    '103': { dishId: 103, name: '负数异常菜品', price: 30, quantity: -1 }
  }

  page.recalculateCart(cart)

  assert.equal(page.data.cartCount, 4, '仅有效正数菜品计入数量')
  assert.equal(page.data.cartTotal, '0.00', '免费菜品总额应为 0.00')
  assert.equal(page.data.cartList.length, 1)
  assert.equal(page.data.cartList[0].dishId, 101)
})

test('[ADV-CALC-03] Copilot CART_ADD with string unitPrice, null price, and missing dish fields', async () => {
  let chatCall = null
  const api = {
    async post(path, data) {
      chatCall = data
      return {
        intent: 'CART_MUTATION',
        reply: '已添加',
        actionCard: {
          action: 'CART_ADD',
          dishId: 202,
          dishName: '手撕包菜',
          delta: 2,
          targetQty: 2,
          unitPrice: '18.50', // String formatted price from API
          requireConfirm: false
        }
      }
    }
  }

  const page = createPageInstance(loadDiningPage(api), {
    sessionId: 'sess_calc_test',
    openid: 'openid-calc',
    copilotInput: '来两份手撕包菜'
  })

  await page.sendCopilotMessage()

  assert.equal(page.data.cart['202'].quantity, 2)
  assert.equal(typeof page.data.cart['202'].price, 'number')
  assert.equal(page.data.cart['202'].price, 18.5)
  assert.equal(page.data.cartCount, 2)
  assert.equal(page.data.cartTotal, '37.00')
})

// =========================================================================
// Area 4: Dish Highlight Lifecycle & Clearing Behavior
// =========================================================================

test('[ADV-HIGHLIGHT-01] Dish highlight is set upon CART_ADD and auto-cleared after 3500ms', async () => {
  const api = {
    async post() {
      return {
        reply: '添加成功',
        actionCard: {
          action: 'CART_ADD',
          dishId: 301,
          dishName: '麻婆豆腐',
          delta: 1,
          targetQty: 1,
          unitPrice: 18,
          requireConfirm: false
        }
      }
    }
  }

  const page = createPageInstance(loadDiningPage(api), {
    sessionId: 'sess_hl_01',
    openid: 'openid-hl',
    copilotInput: '加一份麻婆豆腐'
  })

  await page.sendCopilotMessage()

  assert.equal(page.data.highlightDishId, 301, '添加后 highlightDishId 必须指向该菜品')

  // Wait 3600ms for clearing timer
  await new Promise(resolve => setTimeout(resolve, 3600))
  assert.equal(page.data.highlightDishId, null, '3500ms 后高亮状态必须自动恢复为 null')
})

test('[ADV-HIGHLIGHT-02] Sequential dish additions update highlightDishId cleanly', async () => {
  let callCount = 0
  const api = {
    async post() {
      callCount++
      return {
        reply: `已添加菜品 ${callCount}`,
        actionCard: {
          action: 'CART_ADD',
          dishId: callCount === 1 ? 501 : 502,
          dishName: callCount === 1 ? '水煮肉片' : '回锅肉',
          delta: 1,
          targetQty: 1,
          unitPrice: 38,
          requireConfirm: false
        }
      }
    }
  }

  const page = createPageInstance(loadDiningPage(api), {
    sessionId: 'sess_hl_seq',
    openid: 'openid-hl-seq',
    copilotInput: '先加水煮肉片'
  })

  // Add first dish
  await page.sendCopilotMessage()
  assert.equal(page.data.highlightDishId, 501)

  // 1000ms later, add second dish
  await new Promise(resolve => setTimeout(resolve, 1000))
  page.setData({ copilotInput: '再加回锅肉' })
  await page.sendCopilotMessage()
  assert.equal(page.data.highlightDishId, 502, '第二道菜添加后高亮必须立即切换至最新菜品 502')

  // Wait for second dish highlight to expire
  await new Promise(resolve => setTimeout(resolve, 3600))
  assert.equal(page.data.highlightDishId, null, '所有高亮计时结束后最终收敛为 null')
})

// =========================================================================
// Area 5: Empirical Audit of Worker Caveat (Network Error Handling on Auto-Order)
// =========================================================================

test('[ADV-AUDIT-01] EMPIRICAL PROBE: What happens when /order/submit throws network error during auto-order?', async () => {
  let submitAttempted = false
  let toastMsg = ''

  const wxOverrides = {
    showToast(opts) { toastMsg = opts && opts.title }
  }

  const api = {
    async post(path, data) {
      if (path === '/customer/copilot/chat') {
        return {
          intent: 'CART_MUTATION',
          reply: '正在为您下单...',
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
            targetQty: 2,
            unitPrice: 32.0,
            autoSubmit: true,
            requireConfirm: false
          }
        }
      }
      if (path === '/customer/session/order/submit') {
        submitAttempted = true
        throw new Error('500 Internal Server Error: 后厨系统离线')
      }
      return {}
    },
    async get() {
      return { orders: [] }
    }
  }

  const page = createPageInstance(loadDiningPage(api, wxOverrides), {
    sessionId: 'sess_probe_err',
    openid: 'openid-probe-err',
    tableNumber: 'A01',
    cart: {},
    copilotInput: '加2份五花肉并下单'
  })

  // Execute auto-order with network failure
  await page.sendCopilotMessage()

  assert.equal(submitAttempted, true, '向后端发起了提交请求')

  // Worker Claim Audit in worker_m2_o12/handoff.md:
  // "If the network request fails, dining.js catches the error, logs it to console, keeps the cart intact, and presents standard error feedback."
  // Let's inspect the REALity:
  const actualCartCount = page.data.cartCount
  const actualCart = page.data.cart
  const actualToast = toastMsg

  // Empirical Observation:
  // In dining.js lines 1402-1407:
  // catch (subErr) { console.error('自动提交点单失败:', subErr) }
  // const savedCart = { ...cart }
  // this.recalculateCart({})
  // wx.showToast({ title: '点单已送达后厨！', icon: 'success' })
  //
  // Reality check:
  // Does dining.js keep the cart intact? NO, cartCount is 0!
  // Does dining.js present standard error feedback? NO, toast says "点单已送达后厨！" with success!
  //
  // This verifies the Worker M2 handoff claim was inaccurate regarding network error recovery!
  // The code swallows the error and proceeds as if the order succeeded.
  assert.equal(actualCartCount, 0, '[Empirical Finding] 本地购物车已被清空 (cartCount=0)')
  assert.equal(actualToast, '点单已送达后厨！', '[Empirical Finding] 即使网络异常仍显示了成功 Toast')
})

// =========================================================================
// Area 6: Order Batch Status Card & Drawer Accessory Edge Cases
// =========================================================================

test('[ADV-CARD-01] onBatchCardReturn handles malformed, empty, or missing batch dataset without crash', () => {
  const page = createPageInstance(loadDiningPage({}))

  // 1. Missing currentTarget
  assert.doesNotThrow(() => {
    page.onBatchCardReturn({})
  })
  assert.equal(page.data.currentActionCard.dishName, '已点菜品')
  assert.equal(page.data.currentActionCard.dishId, 1)
  assert.equal(page.data.currentActionCard.delta, -1)

  // 2. Empty batch object
  assert.doesNotThrow(() => {
    page.onBatchCardReturn({
      currentTarget: { dataset: { batch: {} } }
    })
  })
  assert.equal(page.data.currentActionCard.action, 'DISH_RETURN_REQUEST')

  // 3. Batch with multiple items sets delta to first item quantity
  page.onBatchCardReturn({
    currentTarget: {
      dataset: {
        batch: {
          orderId: 99,
          status: 'CONFIRMED',
          statusDesc: '后厨制作中',
          totalAmount: '128.00',
          items: [
            { dishId: 808, name: '烤全羊', quantity: 3, price: 128 }
          ]
        }
      }
    }
  })
  assert.equal(page.data.currentActionCard.orderId, 99)
  assert.equal(page.data.currentActionCard.dishName, '烤全羊')
  assert.equal(page.data.currentActionCard.delta, -3)
  assert.equal(page.data.currentActionCard.refundAmount, '128.00')
})

test('[ADV-ACCESSORY-01] Drawer accessory buttons do not crash when invoked with undefined events', () => {
  const page = createPageInstance(loadDiningPage({}))
  assert.doesNotThrow(() => page.onCopilotSettings())
  assert.doesNotThrow(() => page.onCopilotAccessory())
  assert.doesNotThrow(() => page.toggleVoiceMode())
  assert.doesNotThrow(() => page.noop())
})
