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