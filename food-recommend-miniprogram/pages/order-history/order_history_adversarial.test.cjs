const assert = require('node:assert/strict')
const fs = require('node:fs')
const path = require('node:path')
const test = require('node:test')
const vm = require('node:vm')

/**
 * Loads order-history.js in a clean Node VM sandbox with mock dependencies.
 */
function loadOrderHistoryPage(apiMock = {}, wxOverrides = {}, identityMock = {}) {
  const filename = path.join(__dirname, 'order-history.js')
  const code = fs.readFileSync(filename, 'utf8')
  let definition

  const defaultWxMock = {
    showToast() {},
    showLoading() {},
    hideLoading() {},
    getStorageSync(key) {
      if (key === 'current_store_id') return '1'
      if (key === 'storeId') return '1'
      if (key === 'customerOpenid') return 'wx_test_cust_001'
      return null
    },
    setStorageSync() {},
    removeStorageSync() {},
    showModal({ success }) { if (success) success({ confirm: true }) },
    stopPullDownRefresh() {},
    navigateTo() {},
    navigateBack() {},
    switchTab() {},
    reLaunch() {},
    ...wxOverrides
  }

  const defaultIdentityMock = {
    resolveCustomerIdentity: async () => ({ openid: 'wx_test_cust_001', unionid: '' }),
    getCustomerProfile: () => ({ name: '微信顾客', phone: '', dinerCount: 2 }),
    ...identityMock
  }

  const localRequire = (request) => {
    if (request === '../../utils/api') return apiMock
    if (request === '../../config') return { BASE_URL: 'http://127.0.0.1:8080' }
    if (request === '../../utils/customerIdentity') return defaultIdentityMock
    if (request === '../../utils/auth') {
      return {
        getToken: () => 'mock_jwt_customer_token',
        checkSession: () => ({ role: 'CUSTOMER', openid: 'wx_test_cust_001' })
      }
    }
    return require(request)
  }

  vm.runInNewContext(code, {
    Page(config) { definition = config },
    require: localRequire,
    wx: defaultWxMock,
    console: { log() {}, warn() {}, error() {} },
    Date,
    Promise,
    Number,
    String,
    Math,
    Boolean,
    Array,
    Object,
    isNaN,
    encodeURIComponent,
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
    setData(updates, callback) {
      Object.assign(this.data, updates)
      if (typeof callback === 'function') callback()
    }
  }
}

// =============================================================================
// CATEGORY 1: Rapid Pull-Down Refresh Spamming & Idempotency
// =============================================================================

test('[ADV-OH-01] Rapid pull-down refresh spamming: 20 concurrent triggers maintain idempotency and state safety', async () => {
  let stopCount = 0
  let fetchCount = 0

  const wxMock = {
    stopPullDownRefresh: () => { stopCount++ }
  }

  const apiMock = {
    get: async () => {
      fetchCount++
      // simulate realistic 10ms network delay
      await new Promise(r => setTimeout(r, 10))
      return [
        {
          orderId: 101,
          tableNumber: 'A01',
          partySize: 2,
          totalAmount: 50.00,
          status: 'CONFIRMED',
          items: [{ dishId: 1, name: '招牌菜', quantity: 1, price: 50.00 }]
        }
      ]
    }
  }

  const page = createPageInstance(loadOrderHistoryPage(apiMock, wxMock))
  await page.onLoad()

  // Burst of 20 rapid pull-down refreshes executed concurrently
  const burst = Array.from({ length: 20 }).map(() => page.onPullDownRefresh())
  await Promise.all(burst)

  assert.equal(stopCount, 20, 'wx.stopPullDownRefresh 必须对每一次下拉刷新调用一次 (共20次)')
  assert.equal(page.data.loading, false, '下拉刷新并发结束后 loading 必须为 false')
  assert.equal(page.data.loaded, true, 'loaded 状态必须为 true')
  assert.equal(page.data.orders.length, 1, '订单列表必须保持正确解析结果')
  assert.equal(page.data.isEmpty, false, '非空状态判断正确')
})

test('[ADV-OH-02] Pull-down refresh interleaved with standard fetchOrders: no race corruption', async () => {
  let seq = 0
  const wxMock = {
    stopPullDownRefresh: () => {}
  }

  const apiMock = {
    get: async () => {
      seq++
      const currentSeq = seq
      await new Promise(r => setTimeout(r, currentSeq === 1 ? 25 : 5))
      return [
        {
          orderId: 200 + currentSeq,
          tableNumber: 'B02',
          partySize: 3,
          totalAmount: 100 + currentSeq,
          status: 'COMPLETED',
          items: []
        }
      ]
    }
  }

  const page = createPageInstance(loadOrderHistoryPage(apiMock, wxMock))

  // Trigger slow pull down refresh followed immediately by normal fetch
  const p1 = page.onPullDownRefresh()
  const p2 = page.fetchOrders(false)

  await Promise.all([p1, p2])

  assert.equal(page.data.loading, false, '并发交错请求后 loading 必须复位为 false')
  assert.equal(page.data.loaded, true)
  assert.ok(page.data.orders.length > 0, '数据不可被置空或损坏')
})

test('[ADV-OH-03] Pull-down refresh under network failure: always calls stopPullDownRefresh in finally', async () => {
  let stopCalled = false
  const wxMock = {
    stopPullDownRefresh: () => { stopCalled = true },
    showToast: () => {}
  }

  const apiMock = {
    get: async () => {
      throw new Error('Connection timeout 504')
    }
  }

  const page = createPageInstance(loadOrderHistoryPage(apiMock, wxMock))
  await page.onPullDownRefresh()

  assert.equal(stopCalled, true, '即便后端抛出 504 异常，stopPullDownRefresh 必须在 finally 中被严格执行')
  assert.equal(page.data.loading, false, '异常后 loading 必须为 false')
  assert.equal(page.data.isEmpty, true, '异常后 isEmpty 必须为 true')
  assert.equal(page.data.errorMsg, 'Connection timeout 504')
})

// =============================================================================
// CATEGORY 2: Corrupted Order History Payloads & Edge Data Formats
// =============================================================================

test('[ADV-OH-04] Corrupted payload - missing items / items null / items undefined / items not an array', () => {
  const page = createPageInstance(loadOrderHistoryPage())

  const testCases = [
    { orderId: 1, items: undefined },
    { orderId: 2, items: null },
    { orderId: 3, items: 'corrupted string' },
    { orderId: 4, items: 12345 },
    { orderId: 5, items: {} }
  ]

  for (const tc of testCases) {
    const formatted = page.formatOrder(tc)
    assert.ok(Array.isArray(formatted.items), `items 必须总是返回数组，即使输入为 ${typeof tc.items}`)
    assert.equal(formatted.items.length, 0, '异常 items 输入必须安全兜底为空数组')
    assert.equal(formatted.totalDishCount, 0, '菜品总数必须为 0')
  }
})

test('[ADV-OH-05] Corrupted payload - null / undefined / empty dish items in array', () => {
  const page = createPageInstance(loadOrderHistoryPage())

  // Empty object dish
  const orderWithEmptyDish = {
    orderId: 501,
    items: [{}]
  }
  const formatted = page.formatOrder(orderWithEmptyDish)
  assert.equal(formatted.items.length, 1)
  assert.equal(formatted.items[0].dishName, '精选菜品', '缺失菜品名称时应兜底为“精选菜品”')
  assert.equal(formatted.items[0].price, '0.00', '缺失价格时应兜底为 0.00')
  assert.equal(formatted.items[0].quantity, 1, '缺失数量时应兜底为 1')
  assert.equal(formatted.items[0].subtotal, '0.00')
})

test('[ADV-OH-06] Corrupted payload - null totalAmount, string, negative, and NaN totalAmount', () => {
  const page = createPageInstance(loadOrderHistoryPage())

  const testCases = [
    { input: null, expected: '0.00' },
    { input: undefined, expected: '0.00' },
    { input: 'NaN', expected: '0.00' },
    { input: 'invalid_number', expected: '0.00' },
    { input: 0, expected: '0.00' },
    { input: '88.5', expected: '88.50' },
    { input: -45.67, expected: '-45.67' }
  ]

  for (const tc of testCases) {
    const formatted = page.formatOrder({ orderId: 601, totalAmount: tc.input })
    assert.equal(
      formatted.totalAmount,
      tc.expected,
      `totalAmount=${tc.input} 格式化结果应为 ${tc.expected}，实际为 ${formatted.totalAmount}`
    )
  }
})

test('[ADV-OH-07] Corrupted payload - missing tableNumber, null, numeric, or pre-hashed tableNumber', () => {
  const page = createPageInstance(loadOrderHistoryPage())

  // Case 1: Null tableNumber and null tableId -> '未定桌'
  const f1 = page.formatOrder({ orderId: 701, tableNumber: null, tableId: null })
  assert.equal(f1.tableNumber, '#未定桌')
  assert.equal(f1.tableText, '桌号: 未定桌')

  // Case 2: Missing tableNumber but valid tableId=8 -> '#8'
  const f2 = page.formatOrder({ orderId: 702, tableId: 8 })
  assert.equal(f2.tableNumber, '#8')
  assert.equal(f2.tableText, '桌号: 8')

  // Case 3: Pre-hashed '#A06' -> '#A06' (not '##A06')
  const f3 = page.formatOrder({ orderId: 703, tableNumber: '#A06' })
  assert.equal(f3.tableNumber, '#A06', '不可重复添加 # 前缀')
  assert.equal(f3.cleanTable, 'A06')
  assert.equal(f3.tableText, '桌号: A06')

  // Case 4: Numeric tableNumber = 12
  const f4 = page.formatOrder({ orderId: 704, tableNumber: 12 })
  assert.equal(f4.tableNumber, '#12')
  assert.equal(f4.cleanTable, '12')
})

test('[ADV-OH-08] Corrupted payload - unknown or exotic order status strings', () => {
  const page = createPageInstance(loadOrderHistoryPage())

  const exoticStatuses = ['REFUNDED', 'EXPIRED', 'DISPUTED', 'UNKNOWN', '', null, undefined]

  for (const st of exoticStatuses) {
    const formatted = page.formatOrder({ orderId: 801, status: st })
    // Should not crash and should safely assign fallback badge
    assert.ok(typeof formatted.statusBadgeText === 'string')
    assert.ok(typeof formatted.statusBadgeClass === 'string')
    // Unknown / non-completed statuses must NOT enable review actions
    if (st !== 'COMPLETED' && st !== 'PAID') {
      assert.equal(formatted.canReview, false, `状态 ${st} 不允许评价`)
      assert.equal(formatted.actionButtonText, '', `状态 ${st} 按钮文案应为空`)
    }
  }
})

test('[ADV-OH-09] Negative dish prices and negative quantities', () => {
  const page = createPageInstance(loadOrderHistoryPage())

  const order = {
    orderId: 901,
    totalAmount: -60.00,
    items: [
      { dishId: 1, name: '折扣/冲销项目', price: -30.00, quantity: 2 }
    ]
  }

  const formatted = page.formatOrder(order)
  assert.equal(formatted.totalAmount, '-60.00')
  assert.equal(formatted.items[0].price, '-30.00')
  assert.equal(formatted.items[0].subtotal, '-60.00')
  assert.equal(formatted.totalDishCount, 2)
})

test('[ADV-OH-10] Malformed non-object order items passed to formatOrder', () => {
  const page = createPageInstance(loadOrderHistoryPage())

  assert.equal(JSON.stringify(page.formatOrder(null)), '{}')
  assert.equal(JSON.stringify(page.formatOrder(undefined)), '{}')
  assert.equal(JSON.stringify(page.formatOrder('primitive string')), '{}')
  assert.equal(JSON.stringify(page.formatOrder(999)), '{}')
  assert.equal(JSON.stringify(page.formatOrder(true)), '{}')
})

// =============================================================================
// CATEGORY 3: Review Button State Integrity & Navigation Targets
// =============================================================================

test('[ADV-OH-11] Review button state integrity: toggle hasReviewed between true/false', () => {
  const page = createPageInstance(loadOrderHistoryPage())

  // Unreviewed completed order
  const unreviewedOrder = page.formatOrder({
    orderId: 1001,
    status: 'COMPLETED',
    hasReviewed: false
  })
  assert.equal(unreviewedOrder.canReview, true)
  assert.equal(unreviewedOrder.isCompleted, true)
  assert.equal(unreviewedOrder.hasReviewed, false)
  assert.equal(unreviewedOrder.actionButtonText, '评价本次就餐')

  // Reviewed completed order
  const reviewedOrder = page.formatOrder({
    orderId: 1002,
    status: 'COMPLETED',
    hasReviewed: true
  })
  assert.equal(reviewedOrder.canReview, true)
  assert.equal(reviewedOrder.isCompleted, true)
  assert.equal(reviewedOrder.hasReviewed, true)
  assert.equal(reviewedOrder.actionButtonText, '查看我的评价')

  // Unreviewed paid order
  const paidOrder = page.formatOrder({
    orderId: 1003,
    status: 'PAID',
    hasReviewed: false
  })
  assert.equal(paidOrder.canReview, true)
  assert.equal(paidOrder.hasReviewed, false)
  assert.equal(paidOrder.actionButtonText, '评价本次就餐')

  // Reviewed paid order
  const paidReviewedOrder = page.formatOrder({
    orderId: 1004,
    status: 'PAID',
    hasReviewed: true
  })
  assert.equal(paidReviewedOrder.canReview, true)
  assert.equal(paidReviewedOrder.hasReviewed, true)
  assert.equal(paidReviewedOrder.actionButtonText, '查看我的评价')
})

test('[ADV-OH-12] Review navigation: onTapReview vs onTapViewReview targets and parameter encoding', () => {
  let navigatedUrl = ''
  let toastMsg = ''

  const wxMock = {
    navigateTo: ({ url }) => { navigatedUrl = url },
    showToast: ({ title }) => { toastMsg = title }
  }

  const page = createPageInstance(loadOrderHistoryPage({}, wxMock))

  // 1. Test onTapReview
  page.onTapReview({
    currentTarget: {
      dataset: {
        orderId: 'ORD_2026_#01',
        tableNumber: '#A01'
      }
    }
  })
  assert.ok(navigatedUrl.includes('mode=review'), 'onTapReview 必须携带 mode=review')
  assert.ok(navigatedUrl.includes('orderId=ORD_2026_%2301'), 'orderId 必须被 URL 安全编码')
  assert.ok(navigatedUrl.includes('tableNumber=%23A01'), 'tableNumber 必须被 URL 安全编码')
  assert.ok(toastMsg.includes('#A01') || toastMsg.includes('ORD_2026_#01'), 'Toast 必须包含桌号或单号')

  // 2. Test onTapViewReview
  navigatedUrl = ''
  page.onTapViewReview({
    currentTarget: {
      dataset: {
        orderId: 'ORD_2026_#01',
        tableNumber: '#A01'
      }
    }
  })
  assert.ok(navigatedUrl.includes('mode=viewReview'), 'onTapViewReview 必须携带 mode=viewReview')
  assert.ok(navigatedUrl.includes('orderId=ORD_2026_%2301'))

  // 3. Test onGoReview and onViewReview aliases
  navigatedUrl = ''
  page.onGoReview({
    currentTarget: { dataset: { orderId: 777, tableNumber: 'B01' } }
  })
  assert.ok(navigatedUrl.includes('mode=review&orderId=777'))

  navigatedUrl = ''
  page.onViewReview({
    currentTarget: { dataset: { orderId: 888 } }
  })
  assert.ok(navigatedUrl.includes('mode=viewReview&orderId=888'))
})

// =============================================================================
// CATEGORY 4: Empty State Rendering and Network Failure Error Recovery
// =============================================================================

test('[ADV-OH-13] Empty state rendering when no orders returned', async () => {
  const page = createPageInstance(loadOrderHistoryPage({ get: async () => [] }))
  await page.onLoad()

  assert.equal(page.data.loading, false)
  assert.equal(page.data.loaded, true)
  assert.equal(page.data.isEmpty, true)
  assert.equal(page.data.orders.length, 0)
  assert.equal(page.data.errorMsg, '')
})

test('[ADV-OH-14] Empty state when openid is completely missing and unresolvable', async () => {
  const wxMock = {
    getStorageSync: () => null
  }
  const identityMock = {
    resolveCustomerIdentity: async () => null
  }

  const page = createPageInstance(loadOrderHistoryPage({}, wxMock, identityMock), { openid: '' })
  await page.fetchOrders(false)

  assert.equal(page.data.loading, false)
  assert.equal(page.data.loaded, true)
  assert.equal(page.data.isEmpty, true)
  assert.equal(page.data.errorMsg, '未获取到顾客身份标识')
})

test('[ADV-OH-15] Empty state CTA action goDining navigates back with reLaunch fallback', () => {
  let backCalled = false
  let reLaunchUrl = ''

  const wxMock = {
    navigateBack: ({ fail }) => {
      backCalled = true
      if (typeof fail === 'function') fail()
    },
    reLaunch: ({ url }) => {
      reLaunchUrl = url
    }
  }

  const page = createPageInstance(loadOrderHistoryPage({}, wxMock))
  page.goDining()

  assert.equal(backCalled, true, 'goDining 必须先尝试 navigateBack')
  assert.equal(reLaunchUrl, '/pages/dining/dining', '若 navigateBack 失败则兜底 reLaunch 到点餐页')
})

test('[ADV-OH-16] Network failure error recovery flow', async () => {
  let failFirst = true
  let toastMsg = ''

  const wxMock = {
    showToast: ({ title }) => { toastMsg = title }
  }

  const apiMock = {
    get: async () => {
      if (failFirst) {
        throw new Error('网络断开，请重试')
      }
      return [
        {
          orderId: 9999,
          tableNumber: 'A01',
          partySize: 2,
          totalAmount: 128.00,
          status: 'COMPLETED',
          items: [{ dishId: 1, name: '牛肉火锅', quantity: 1, price: 128.00 }]
        }
      ]
    }
  }

  const page = createPageInstance(loadOrderHistoryPage(apiMock, wxMock))

  // First fetch fails
  await page.fetchOrders(false)
  assert.equal(page.data.loading, false)
  assert.equal(page.data.isEmpty, true)
  assert.equal(page.data.orders.length, 0)
  assert.equal(page.data.errorMsg, '网络断开，请重试')
  assert.ok(toastMsg.includes('网络断开'))

  // Network recovers, user retries
  failFirst = false
  await page.fetchOrders(false)

  assert.equal(page.data.loading, false)
  assert.equal(page.data.loaded, true)
  assert.equal(page.data.isEmpty, false)
  assert.equal(page.data.orders.length, 1)
  assert.equal(page.data.orders[0].orderId, 9999)
  assert.equal(page.data.errorMsg, '', '网络恢复后错误信息必须被重置清空')
})

// =============================================================================
// CATEGORY 5: High Volume Stress Test (500 Orders with Multiple Dishes)
// =============================================================================

test('[ADV-OH-17] High volume stress test: 500 order history items parsed safely under 200ms', () => {
  const page = createPageInstance(loadOrderHistoryPage())

  const largeOrderList = Array.from({ length: 500 }).map((_, idx) => ({
    orderId: 10000 + idx,
    batchNumber: (idx % 3) + 1,
    tableNumber: `Table_${idx % 20}`,
    partySize: (idx % 6) + 1,
    createTime: '2026-09-19T20:00:00Z',
    totalAmount: ((idx + 1) * 15.5).toFixed(2),
    status: idx % 2 === 0 ? 'COMPLETED' : 'SERVED',
    hasReviewed: idx % 4 === 0,
    items: Array.from({ length: 5 }).map((__, dIdx) => ({
      dishId: dIdx + 1,
      name: `菜品_${dIdx}`,
      quantity: dIdx + 1,
      price: (10 + dIdx).toFixed(2)
    }))
  }))

  const startTime = Date.now()
  const formatted = largeOrderList.map(order => page.formatOrder(order))
  const duration = Date.now() - startTime

  assert.equal(formatted.length, 500)
  assert.equal(formatted[0].items.length, 5)
  assert.equal(formatted[0].totalDishCount, 15) // 1+2+3+4+5
  assert.ok(duration < 200, `500 单数据格式化耗时 ${duration}ms，应在 200ms 内高效完成`)
})

// =============================================================================
// CATEGORY 6: Advanced Edge Cases & Boundary Conditions
// =============================================================================

test('[ADV-OH-18] Corrupted payload - array containing null dish item is safely caught by fetchOrders error boundary', async () => {
  let toastMsg = ''
  const wxMock = {
    showToast: ({ title }) => { toastMsg = title }
  }

  const apiMock = {
    get: async () => [
      {
        orderId: 1801,
        tableNumber: 'A01',
        status: 'CONFIRMED',
        items: [null] // corrupted element
      }
    ]
  }

  const page = createPageInstance(loadOrderHistoryPage(apiMock, wxMock))

  // Calling formatOrder directly demonstrates the TypeError
  assert.throws(
    () => page.formatOrder({ orderId: 1801, items: [null] }),
    /Cannot read properties of null/
  )

  // But calling fetchOrders safely catches it in the outer try/catch error boundary
  await page.fetchOrders(false)

  assert.equal(page.data.loading, false, '发生格式化异常时 loading 必须复位')
  assert.equal(page.data.loaded, true)
  assert.equal(page.data.isEmpty, true)
  assert.ok(page.data.errorMsg.includes('null') || page.data.errorMsg.includes('失败'))
  assert.ok(toastMsg.length > 0, '向用户展示错误提示 Toast')
})

test('[ADV-OH-19] Corrupted totalAmount with currency symbols and alphanumeric characters defaults to 0.00', () => {
  const page = createPageInstance(loadOrderHistoryPage())

  const corruptedAmounts = ['$99.99', '¥120', '100元', 'undefined', 'null', '{}', 'FREE']

  for (const amt of corruptedAmounts) {
    const formatted = page.formatOrder({ orderId: 1901, totalAmount: amt })
    assert.equal(
      formatted.totalAmount,
      '0.00',
      `非纯数字金额 "${amt}" 必须安全兜底为 0.00，实际为 ${formatted.totalAmount}`
    )
  }
})

test('[ADV-OH-20] Pull-down refresh when openid is unresolvable completes and stops refresh cleanly', async () => {
  let stopCalled = false
  const wxMock = {
    stopPullDownRefresh: () => { stopCalled = true },
    getStorageSync: () => null
  }
  const identityMock = {
    resolveCustomerIdentity: async () => null
  }

  const page = createPageInstance(loadOrderHistoryPage({}, wxMock, identityMock), { openid: '' })
  await page.onPullDownRefresh()

  assert.equal(stopCalled, true, '无身份标识时下拉刷新也必须调用 stopPullDownRefresh')
  assert.equal(page.data.loading, false)
  assert.equal(page.data.loaded, true)
  assert.equal(page.data.isEmpty, true)
  assert.equal(page.data.errorMsg, '未获取到顾客身份标识')
})

