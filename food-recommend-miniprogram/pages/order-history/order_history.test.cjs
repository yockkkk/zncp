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
// SUITE 1: Page Loading and Historical Order List Parsing
// =============================================================================
test('[M2-OH-01] Order History page loads and parses order list cleanly with all batch details', async () => {
  const mockOrdersResponse = [
    {
      orderId: 101,
      batchNumber: 2,
      tableNumber: 'A01',
      partySize: 4,
      createTime: '2026-09-19T18:30:00',
      totalAmount: 102.00,
      status: 'COMPLETED',
      hasReviewed: false,
      items: [
        { dishId: 14, name: '水煮鱼', quantity: 2, price: 48.00 },
        { dishId: 154, name: '米饭', quantity: 3, price: 2.00 }
      ]
    },
    {
      orderId: 100,
      batchNumber: 1,
      tableNumber: 'A01',
      partySize: 4,
      createTime: '2026-09-19T18:00:00',
      totalAmount: 38.00,
      status: 'COMPLETED',
      hasReviewed: true,
      items: [
        { dishId: 153, name: '精品五花肉', quantity: 1, price: 38.00 }
      ]
    }
  ]

  let requestedUrl = ''
  const apiMock = {
    get: async (url) => {
      requestedUrl = url
      return mockOrdersResponse
    }
  }

  const page = createPageInstance(loadOrderHistoryPage(apiMock))
  await page.onLoad()

  assert.ok(requestedUrl.includes('/customer/orders/history'), '必须请求 /customer/orders/history 接口')
  assert.ok(requestedUrl.includes('openid=wx_test_cust_001'), '请求必须包含顾客 openid')

  assert.equal(page.data.loading, false, '数据加载完成后 loading 必须为 false')
  assert.equal(page.data.orders.length, 2, '必须解析出 2 笔历史订单')
  assert.equal(page.data.isEmpty, false, '非空历史记录时 isEmpty 必须为 false')

  // Check calculated aggregates
  assert.equal(page.data.orders[0].orderId, 101)
  assert.equal(page.data.orders[0].items.length, 2)
  assert.equal(page.data.orders[0].totalAmount, '102.00')
})

test('[M2-OH-02] Order History gracefully handles empty historical orders', async () => {
  const apiMock = {
    get: async () => []
  }

  const page = createPageInstance(loadOrderHistoryPage(apiMock))
  await page.onLoad()

  assert.equal(page.data.loading, false)
  assert.equal(page.data.orders.length, 0)
  assert.equal(page.data.isEmpty, true, '无订单时 isEmpty 标记为 true')
})

test('[M2-OH-03] Pull-down refresh re-fetches orders and invokes stopPullDownRefresh', async () => {
  let pullDownStopped = false
  let fetchCount = 0

  const wxMock = {
    stopPullDownRefresh: () => { pullDownStopped = true }
  }

  const apiMock = {
    get: async () => {
      fetchCount++
      return []
    }
  }

  const page = createPageInstance(loadOrderHistoryPage(apiMock, wxMock))
  await page.onPullDownRefresh()

  assert.equal(fetchCount, 1, '下拉刷新必须触发请求')
  assert.equal(pullDownStopped, true, '下拉刷新结束后必须调用 wx.stopPullDownRefresh')
})

// =============================================================================
// SUITE 2: Rendering of Table, Party Size, Dishes List, and Status Badges
// =============================================================================
test('[M2-OH-04] Rendering verification: Table, party size, dishes list, and status badges', async () => {
  const mockOrders = [
    {
      orderId: 201,
      batchNumber: 1,
      tableNumber: 'V02',
      partySize: 6,
      createTime: '2026-09-19T19:00:00',
      totalAmount: 180.00,
      status: 'PENDING',
      hasReviewed: false,
      items: [{ dishId: 1, name: '招牌红烧肉', quantity: 2, price: 90.00 }]
    },
    {
      orderId: 202,
      batchNumber: 2,
      tableNumber: 'A03',
      partySize: 2,
      createTime: '2026-09-19T19:15:00',
      totalAmount: 48.00,
      status: 'CONFIRMED',
      hasReviewed: false,
      items: [{ dishId: 2, name: '水煮鱼', quantity: 1, price: 48.00 }]
    },
    {
      orderId: 203,
      batchNumber: 1,
      tableNumber: 'A05',
      partySize: 4,
      createTime: '2026-09-19T19:30:00',
      totalAmount: 68.00,
      status: 'SERVED',
      hasReviewed: false,
      items: [{ dishId: 3, name: '宫保鸡丁', quantity: 2, price: 34.00 }]
    },
    {
      orderId: 204,
      batchNumber: 1,
      tableNumber: 'A01',
      partySize: 3,
      createTime: '2026-09-19T17:00:00',
      totalAmount: 120.00,
      status: 'COMPLETED',
      hasReviewed: false,
      items: [{ dishId: 4, name: '特色烤鸭', quantity: 1, price: 120.00 }]
    },
    {
      orderId: 205,
      batchNumber: 1,
      tableNumber: 'A02',
      partySize: 2,
      createTime: '2026-09-19T16:00:00',
      totalAmount: 50.00,
      status: 'CANCELLED',
      hasReviewed: false,
      items: [{ dishId: 5, name: '小炒肉', quantity: 1, price: 50.00 }]
    }
  ]

  const page = createPageInstance(loadOrderHistoryPage({ get: async () => mockOrders }))
  await page.onLoad()

  const rendered = page.data.orders

  // Check Table and Party Size
  assert.equal(rendered[0].tableText, '桌号: V02')
  assert.equal(rendered[0].partySizeText, '6人就餐')

  assert.equal(rendered[1].tableText, '桌号: A03')
  assert.equal(rendered[1].partySizeText, '2人就餐')

  // Check Status Badges & Descriptions
  assert.equal(rendered[0].statusBadgeText, '待接单')
  assert.equal(rendered[0].statusBadgeClass, 'badge-warning')

  assert.equal(rendered[1].statusBadgeText, '制作中')
  assert.equal(rendered[1].statusBadgeClass, 'badge-info')

  assert.equal(rendered[2].statusBadgeText, '菜品已上齐')
  assert.equal(rendered[2].statusBadgeClass, 'badge-primary')

  assert.equal(rendered[3].statusBadgeText, '已完成')
  assert.equal(rendered[3].statusBadgeClass, 'badge-success')

  assert.equal(rendered[4].statusBadgeText, '已取消')
  assert.equal(rendered[4].statusBadgeClass, 'badge-danger')
})

// =============================================================================
// SUITE 3: Action Button Logic (【评价本次就餐】 vs 【查看我的评价】)
// =============================================================================
test('[M2-OH-05] Action button renders 【评价本次就餐】 for completed unreviewed orders', async () => {
  const mockOrders = [
    {
      orderId: 301,
      tableNumber: 'A01',
      partySize: 2,
      totalAmount: 88.00,
      status: 'COMPLETED',
      hasReviewed: false,
      items: [{ dishId: 1, name: '水煮鱼', quantity: 1, price: 88.00 }]
    }
  ]

  let navigatedUrl = ''
  const wxMock = {
    navigateTo: ({ url }) => { navigatedUrl = url }
  }

  const page = createPageInstance(loadOrderHistoryPage({ get: async () => mockOrders }, wxMock))
  await page.onLoad()

  const order = page.data.orders[0]
  assert.equal(order.canReview, true, '已完成订单可发起评价')
  assert.equal(order.hasReviewed, false, '未评价状态')
  assert.equal(order.actionButtonText, '评价本次就餐')

  // Tap Review Button
  page.onTapReview({ currentTarget: { dataset: { orderId: 301, tableNumber: 'A01' } } })
  assert.ok(navigatedUrl.includes('orderId=301'), '点击评价必须跳转至评价界面并携带 orderId')
})

test('[M2-OH-06] Action button renders 【查看我的评价】 when order is already reviewed', async () => {
  const mockOrders = [
    {
      orderId: 302,
      tableNumber: 'A02',
      partySize: 4,
      totalAmount: 156.00,
      status: 'COMPLETED',
      hasReviewed: true, // Already reviewed!
      items: [{ dishId: 2, name: '精品牛肉', quantity: 2, price: 78.00 }]
    }
  ]

  let navigatedUrl = ''
  const wxMock = {
    navigateTo: ({ url }) => { navigatedUrl = url }
  }

  const page = createPageInstance(loadOrderHistoryPage({ get: async () => mockOrders }, wxMock))
  await page.onLoad()

  const order = page.data.orders[0]
  assert.equal(order.canReview, true)
  assert.equal(order.hasReviewed, true, '已评价状态')
  assert.equal(order.actionButtonText, '查看我的评价')

  // Tap View Review Button
  page.onTapViewReview({ currentTarget: { dataset: { orderId: 302 } } })
  assert.ok(navigatedUrl.includes('orderId=302'), '点击查看评价必须跳转或打开评价详情')
})

test('[M2-OH-07] Active or Cancelled orders do NOT display evaluation action buttons', async () => {
  const mockOrders = [
    {
      orderId: 303,
      status: 'CONFIRMED',
      hasReviewed: false,
      items: []
    },
    {
      orderId: 304,
      status: 'CANCELLED',
      hasReviewed: false,
      items: []
    }
  ]

  const page = createPageInstance(loadOrderHistoryPage({ get: async () => mockOrders }))
  await page.onLoad()

  assert.equal(page.data.orders[0].canReview, false, '制作中订单不允许评价')
  assert.equal(page.data.orders[0].actionButtonText, '', '制作中订单按钮文案为空或无评价按钮')

  assert.equal(page.data.orders[1].canReview, false, '取消订单不允许评价')
  assert.equal(page.data.orders[1].actionButtonText, '', '取消订单按钮文案为空')
})

// =============================================================================
// SUITE 4: Adversarial Network Error Resilience and Robustness
// =============================================================================
test('[M2-OH-08] Adversarial: Network failure during order history fetch handles safely without crash', async () => {
  let toastMsg = ''
  const wxMock = {
    showToast: ({ title }) => { toastMsg = title }
  }

  const apiMock = {
    get: async () => {
      throw new Error('网络连接超时，请重试')
    }
  }

  const page = createPageInstance(loadOrderHistoryPage(apiMock, wxMock))
  await page.onLoad()

  assert.equal(page.data.loading, false, '发生异常时 loading 必须复位为 false')
  assert.equal(page.data.orders.length, 0, '发生异常时 orders 必须保持为空数组')
  assert.ok(toastMsg.includes('网络连接超时') || toastMsg.includes('重试'), '向用户展示友好错误 Toast')
})

// =============================================================================
// SUITE 5: Abnormal Table Clear Repayment & Guard Loop
// =============================================================================
test('[M2-OH-09] ABNORMAL_CLEARED order format and onTapRepay completes payment loop', async () => {
  let postUrl = ''
  let postBody = null
  let toastMsg = ''

  const mockOrders = [
    {
      orderId: 501,
      sessionId: 'sess_run_003',
      tableNumber: '3号桌',
      status: 'COMPLETED',
      paymentStatus: 'ABNORMAL_CLEARED',
      totalAmount: 128.5,
      items: [{ name: '招牌烤鱼', price: 128.5, quantity: 1 }]
    }
  ]

  const apiMock = {
    get: async () => mockOrders,
    post: async (url, body) => {
      postUrl = url
      postBody = body
      // After repayment, backend updates order paymentStatus to PAID
      mockOrders[0].paymentStatus = 'PAID'
      return { success: true }
    }
  }

  const wxMock = {
    showModal: ({ confirmText, success }) => {
      assert.equal(confirmText, '微信支付')
      if (success) success({ confirm: true })
    },
    showLoading: () => {},
    hideLoading: () => {},
    showToast: ({ title }) => { toastMsg = title }
  }

  const page = createPageInstance(loadOrderHistoryPage(apiMock, wxMock))
  await page.onLoad()

  assert.equal(page.data.orders[0].paymentStatus, 'ABNORMAL_CLEARED')
  assert.equal(page.data.orders[0].statusBadgeText, '异常清台挂账')

  // Execute onTapRepay
  await page.onTapRepay({
    currentTarget: {
      dataset: {
        orderId: 501,
        sessionId: 'sess_run_003',
        tableNumber: '3号桌',
        amount: '128.50'
      }
    }
  })

  assert.ok(postUrl.includes('/customer/session/sess_run_003/repay'), '必须调用顾客补缴接口')
  assert.equal(postBody.amount, 128.5)
  assert.equal(postBody.channel, 'WECHAT_ONLINE')
  assert.ok(toastMsg.includes('补缴成功'), '必须提示用户补缴成功')
  assert.equal(page.data.orders[0].paymentStatus, 'PAID', '补缴完成后刷新订单列表且状态为 PAID')
  assert.equal(page.data.orders[0].statusBadgeText, '已结账')
  assert.equal(page.data.orders[0].canReview, true, '补缴完成后开放评价')
})

test('[M2-OH-10] onTapActiveOrderDining guards against abnormal cleared orders and informs customer', async () => {
  let toastMsg = ''
  let relaunchedUrl = ''

  const mockOrders = [
    {
      orderId: 502,
      sessionId: 'sess_run_004',
      tableNumber: '4号桌',
      status: 'COMPLETED',
      paymentStatus: 'ABNORMAL_CLEARED',
      totalAmount: 88.0,
      items: []
    }
  ]

  const apiMock = {
    get: async () => mockOrders
  }

  const wxMock = {
    showToast: ({ title }) => { toastMsg = title },
    reLaunch: ({ url }) => { relaunchedUrl = url }
  }

  const page = createPageInstance(loadOrderHistoryPage(apiMock, wxMock))
  await page.onLoad()

  // Attempt to navigate to dining page for an abnormal cleared order
  page.onTapActiveOrderDining({
    currentTarget: {
      dataset: {
        sessionId: 'sess_run_004',
        tableId: '4'
      }
    }
  })

  assert.equal(relaunchedUrl, '', '异常清台订单绝不允许返回空点餐页')
  assert.ok(toastMsg.includes('已清台') && toastMsg.includes('补缴'), '必须提示顾客已清台并引导补缴')
})

