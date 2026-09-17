const assert = require('node:assert/strict')
const fs = require('node:fs')
const path = require('node:path')
const test = require('node:test')
const vm = require('node:vm')

function loadIndexPage(apiMock, authMock, wxOverrides = {}) {
  const filename = path.join(__dirname, 'index.js')
  const code = fs.readFileSync(filename, 'utf8')
  let definition

  const wxMock = {
    showToast() {},
    showLoading() {},
    hideLoading() {},
    vibrateShort() {},
    reLaunch() {},
    navigateTo() {},
    stopPullDownRefresh() {},
    ...wxOverrides
  }

  const localRequire = (request) => {
    if (request === '../../utils/api') return apiMock
    if (request === '../../utils/auth') return authMock
    if (request === '../../utils/waiterSocket') {
      return {
        createWaiterSocket: () => ({
          connect() {},
          close() {}
        })
      }
    }
    return require(request)
  }

  vm.runInNewContext(code, {
    Page(config) { definition = config },
    require: localRequire,
    wx: wxMock,
    console: { log() {}, warn() {}, error() {} },
    Date,
    Array,
    String,
    isNaN,
    Promise,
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

test('fetchOrders populates orders, calculates counts, and filters by tab', async () => {
  const mockOrders = [
    {
      id: 1,
      tableNumber: 'A01',
      status: 'PENDING',
      createTime: '2026-09-10T14:43:21',
      items: [{ dishId: 35, name: '清炒时蔬', price: 16, quantity: 2 }]
    },
    {
      id: 2,
      tableNumber: 'B02',
      status: 'CONFIRMED',
      createTime: '2026-09-10T14:40:00',
      items: [{ dishId: 95, name: '鲜鲍捞饭', price: 108, quantity: 1 }]
    }
  ]

  const apiMock = {
    get: async (url) => {
      if (url === '/waiter/orders') return mockOrders
      throw new Error('unexpected url: ' + url)
    }
  }
  const authMock = {
    checkSession: () => ({ userId: 2, username: 'waiter', realName: '服务员阿强' }),
    getToken: () => 'fake-token'
  }

  const definition = loadIndexPage(apiMock, authMock)
  const page = createPageInstance(definition)

  await page.fetchOrders()

  assert.equal(page.data.orders.length, 2)
  assert.equal(page.data.pendingCount, 1)
  assert.equal(page.data.confirmedCount, 1)
  assert.equal(page.data.allCount, 2)
  assert.equal(page.data.filteredOrders.length, 1) // default currentTab is PENDING
  assert.equal(page.data.filteredOrders[0].tableNumber, 'A01')

  // Switch tab to ALL
  page.switchTab({ currentTarget: { dataset: { tab: 'ALL' } } })
  assert.equal(page.data.currentTab, 'ALL')
  assert.equal(page.data.filteredOrders.length, 2)
})

test('confirmOrder calls PUT /waiter/orders/{id}/status with CONFIRMED', async () => {
  let putCalled = false
  let putUrl = ''
  let putBody = null

  const apiMock = {
    get: async () => [],
    put: async (url, body) => {
      putCalled = true
      putUrl = url
      putBody = body
      return { id: 1, status: 'CONFIRMED' }
    }
  }
  const authMock = {
    checkSession: () => ({ userId: 2, username: 'waiter' }),
    getToken: () => 'fake-token'
  }

  const definition = loadIndexPage(apiMock, authMock)
  const page = createPageInstance(definition)

  await page.confirmOrder({ currentTarget: { dataset: { id: 1 } } })

  assert.equal(putCalled, true)
  assert.equal(putUrl, '/waiter/orders/1/status')
  assert.equal(putBody.status, 'CONFIRMED')
})

test('handleWaiterRealtimeEvent handles CUSTOMER_ORDER and alerts waiter', async () => {
  let toastTitle = ''
  const wxOverrides = {
    showToast({ title }) {
      toastTitle = title
    }
  }
  let getOrdersCalled = false
  const apiMock = {
    get: async () => {
      getOrdersCalled = true
      return []
    }
  }
  const authMock = {
    checkSession: () => ({ userId: 2 }),
    getToken: () => 'fake-token'
  }

  const definition = loadIndexPage(apiMock, authMock, wxOverrides)
  const page = createPageInstance(definition)

  page.handleWaiterRealtimeEvent({
    type: 'CUSTOMER_ORDER',
    tableNumber: 'A01',
    items: [{ dishId: 1, name: '菜品1' }]
  })

  assert.match(toastTitle, /A01 桌 顾客确认点单/)
  assert.ok(page.data.latestAlertOrder)
  assert.equal(getOrdersCalled, true)
})

test('toggleCopilot toggles drawer visibility and clearTableHighlight resets highlight', () => {
  const definition = loadIndexPage({}, { checkSession: () => ({ userId: 2 }) })
  const page = createPageInstance(definition)

  assert.equal(page.data.copilotVisible, false)
  page.toggleCopilot()
  assert.equal(page.data.copilotVisible, true)
  page.toggleCopilot()
  assert.equal(page.data.copilotVisible, false)

  page.setData({ highlightedTableStatus: 2 })
  assert.equal(page.data.highlightedTableStatus, 2)
  page.clearTableHighlight()
  assert.equal(page.data.highlightedTableStatus, null)
})

test('sendWaiterCopilotCommand handles FILTER_TABLES and highlights dirty tables', async () => {
  let postCalled = false
  let postUrl = ''
  let postBody = null

  const apiMock = {
    get: async (url) => {
      if (url.startsWith('/waiter/tables')) {
        return [
          { id: 1, tableNumber: 'A01', status: 1 },
          { id: 2, tableNumber: 'A02', status: 2 }
        ]
      }
      return []
    },
    post: async (url, body) => {
      postCalled = true
      postUrl = url
      postBody = body
      return {
        intent: 'FILTER_DIRTY_TABLES',
        executed: true,
        actionType: 'FILTER_TABLES',
        actionData: {
          targetStatus: 2,
          tables: [{ id: 2, tableNumber: 'A02', status: 2 }]
        },
        reply: '当前共有 1 张桌位待清理（A02），已在上方全景视图为您高亮标出！',
        suggestions: ['查看所有就餐中桌位', '催一下3号桌所有未上菜品']
      }
    }
  }

  const authMock = {
    checkSession: () => ({ userId: 2, storeId: 1 }),
    getToken: () => 'fake-token'
  }

  const definition = loadIndexPage(apiMock, authMock)
  const page = createPageInstance(definition)

  await page.sendWaiterCopilotCommand('查看待清台桌位')

  assert.equal(postCalled, true)
  assert.equal(postUrl, '/waiter/copilot/command')
  assert.equal(postBody.commandText, '查看待清台桌位')
  assert.equal(page.data.highlightedTableStatus, 2)
  assert.equal(page.data.copilotMessages.length, 3) // initial greeting + user msg + assistant reply
  assert.match(page.data.copilotMessages[2].content, /高亮标出/)
  assert.equal(page.data.copilotSuggestions.length, 2)
})

test('sendWaiterCopilotCommand handles RUSH_TABLE_ORDERS and refreshes orders/tables', async () => {
  let fetchTablesCalled = false
  let fetchOrdersCalled = false

  const apiMock = {
    get: async (url) => {
      if (url.startsWith('/waiter/tables')) {
        fetchTablesCalled = true
        return []
      }
      if (url.startsWith('/waiter/orders')) {
        fetchOrdersCalled = true
        return []
      }
      return []
    },
    post: async (url) => {
      if (url === '/waiter/copilot/command') {
        return {
          intent: 'RUSH_TABLE_ORDERS',
          executed: true,
          actionType: 'RUSH_ORDER',
          actionData: { tableNumber: '3', rushedDishesCount: 2, message: '已成功为 3 号桌催单 2 道菜品！' },
          reply: '已成功为 3 号桌催单 2 道菜品！后厨已优先加急制作。',
          suggestions: ['查看3号桌订单详情', '查看所有待清台桌位']
        }
      }
      return {}
    }
  }

  const authMock = {
    checkSession: () => ({ userId: 2, storeId: 1 }),
    getToken: () => 'fake-token'
  }

  const definition = loadIndexPage(apiMock, authMock)
  const page = createPageInstance(definition)

  await page.sendWaiterCopilotCommand('催一下3号桌所有未上菜品')

  assert.equal(fetchTablesCalled, true)
  assert.equal(fetchOrdersCalled, true)
  assert.match(page.data.copilotMessages[2].content, /优先加急制作/)
})