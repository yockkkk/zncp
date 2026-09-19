const assert = require('node:assert/strict')
const fs = require('node:fs')
const path = require('node:path')
const test = require('node:test')
const vm = require('node:vm')

// =========================================================================
// Loader Helpers for Dining Page & Index Page
// =========================================================================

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
    vibrateShort() {},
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
        getCustomerProfile: () => ({ name: '压力测试员', phone: '13811112222', dinerCount: 2 }),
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

function createDiningPageInstance(definition, initialData = {}) {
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

function loadIndexPage(apiMock, authMock, wxOverrides = {}) {
  const filename = path.join(__dirname, '..', 'index', 'index.js')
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

function createIndexPageInstance(definition, initialData = {}) {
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
// SECTION 1: Chat Response with serviceCard Simulation
// =========================================================================

test('[M2-2-SC-01] Simulate receiving chat response with full serviceCard and actionTrace', async () => {
  const api = {
    async post(path, data) {
      if (path === '/customer/copilot/chat') {
        return {
          intent: 'SERVICE_ASSISTANCE',
          reply: '好的，已为您呼叫服务员提供倒水服务，请稍候！',
          actionTrace: [
            '🔍 识别需求: 倒水服务',
            '🔔 呼叫服务员: 已向值班服务员广播待办',
            '📍 桌面定位: A01号桌（等待服务员前往）'
          ],
          serviceCard: {
            eventId: 1001,
            icon: '🚰',
            title: '桌面专属服务',
            status: 'PENDING',
            statusDesc: '服务员已接单前往',
            tableNumber: 'A01',
            tableId: 1,
            serviceType: '倒水服务',
            selfServiceTip: '茶水自助区位于调料台右侧，可免费自取',
            createTime: '2026-09-19T13:00:00'
          }
        }
      }
      return {}
    }
  }

  const page = createDiningPageInstance(loadDiningPage(api), {
    sessionId: 'sess_test_01',
    openid: 'openid-01',
    tableNumber: 'A01',
    storeId: 1,
    tableId: 1,
    copilotInput: '帮我倒水'
  })

  await page.sendCopilotMessage()

  const msgs = page.data.copilotMessages
  assert.ok(msgs.length >= 2, 'Must have at least user and assistant message')
  const lastMsg = msgs[msgs.length - 1]

  assert.equal(lastMsg.role, 'assistant')
  assert.match(lastMsg.content, /倒水服务/)
  assert.ok(lastMsg.serviceCard, 'assistantMsg must contain serviceCard')
  assert.equal(lastMsg.serviceCard.eventId, 1001)
  assert.equal(lastMsg.serviceCard.icon, '🚰')
  assert.equal(lastMsg.serviceCard.serviceType, '倒水服务')
  assert.equal(lastMsg.serviceCard.status, 'PENDING')
  assert.equal(lastMsg.serviceCard.statusDesc, '服务员已接单前往')
  assert.equal(lastMsg.serviceCard.selfServiceTip, '茶水自助区位于调料台右侧，可免费自取')

  // Action trace verification
  assert.ok(Array.isArray(lastMsg.actionTrace))
  assert.equal(lastMsg.actionTrace.length, 3)
  assert.equal(lastMsg.actionTrace[0].icon, '🔍')
  assert.equal(lastMsg.actionTrace[0].title, '识别需求')
  assert.equal(lastMsg.actionTrace[0].desc, '倒水服务')
  assert.equal(lastMsg.actionTrace[1].icon, '🔔')
  assert.equal(lastMsg.actionTrace[1].title, '呼叫服务员')
  assert.equal(lastMsg.actionTrace[2].icon, '📍')
  assert.equal(lastMsg.actionTrace[2].title, '桌面定位')
})

test('[M2-2-SC-02] Consecutive multi-turn serviceCard responses accumulate independently with distinct eventIds', async () => {
  let callCount = 0
  const services = [
    { type: '倒水服务', icon: '🚰', id: 2001 },
    { type: '纸巾服务', icon: '🧻', id: 2002 },
    { type: '餐具服务', icon: '🥢', id: 2003 }
  ]

  const api = {
    async post(path) {
      if (path === '/customer/copilot/chat') {
        const s = services[callCount++]
        return {
          intent: 'SERVICE_ASSISTANCE',
          reply: `已为您呼叫${s.type}`,
          serviceCard: {
            eventId: s.id,
            icon: s.icon,
            title: '桌面专属服务',
            status: 'PENDING',
            statusDesc: '服务员已接单前往',
            tableNumber: 'A02',
            serviceType: s.type
          }
        }
      }
      return {}
    }
  }

  const page = createDiningPageInstance(loadDiningPage(api), {
    sessionId: 'sess_multi_01',
    openid: 'openid-multi-01',
    tableNumber: 'A02',
    copilotMessages: []
  })

  // Turn 1: water
  page.setData({ copilotInput: '倒杯水' })
  await page.sendCopilotMessage()

  // Turn 2: tissue
  page.setData({ copilotInput: '拿包纸巾' })
  await page.sendCopilotMessage()

  // Turn 3: chopsticks
  page.setData({ copilotInput: '拿双筷子' })
  await page.sendCopilotMessage()

  const assistantCards = page.data.copilotMessages
    .filter(m => m.role === 'assistant' && m.serviceCard)
    .map(m => m.serviceCard)

  assert.equal(assistantCards.length, 3, 'Must have 3 distinct service cards')
  assert.equal(assistantCards[0].eventId, 2001)
  assert.equal(assistantCards[0].serviceType, '倒水服务')
  assert.equal(assistantCards[0].status, 'PENDING')

  assert.equal(assistantCards[1].eventId, 2002)
  assert.equal(assistantCards[1].serviceType, '纸巾服务')
  assert.equal(assistantCards[1].status, 'PENDING')

  assert.equal(assistantCards[2].eventId, 2003)
  assert.equal(assistantCards[2].serviceType, '餐具服务')
  assert.equal(assistantCards[2].status, 'PENDING')
})

test('[M2-2-SC-03] Tolerates edge cases in serviceCard: string eventId, missing optional fields, null serviceCard', async () => {
  const api = {
    async post(path, data) {
      if (path === '/customer/copilot/chat') {
        if (data.message === 'case1') {
          // String eventId with prefix
          return {
            reply: '呼叫服务员',
            serviceCard: {
              eventId: 'evt_call_9999',
              icon: '🔔',
              status: 'PENDING',
              statusDesc: '服务员前往中'
            }
          }
        }
        if (data.message === 'case2') {
          // Minimal serviceCard (no icon, no tip, no serviceType)
          return {
            reply: '服务',
            serviceCard: {
              eventId: 8888,
              status: 'PENDING'
            }
          }
        }
        if (data.message === 'case3') {
          // Normal conversational response without serviceCard
          return {
            reply: '本店招牌是红烧肉',
            serviceCard: null
          }
        }
      }
      return {}
    }
  }

  const page = createDiningPageInstance(loadDiningPage(api), {
    sessionId: 'sess_edge_01',
    openid: 'openid-edge-01',
    tableNumber: 'A03'
  })

  // Case 1
  page.setData({ copilotInput: 'case1' })
  await page.sendCopilotMessage()
  let last = page.data.copilotMessages[page.data.copilotMessages.length - 1]
  assert.equal(last.serviceCard.eventId, 'evt_call_9999')

  // Case 2
  page.setData({ copilotInput: 'case2' })
  await page.sendCopilotMessage()
  last = page.data.copilotMessages[page.data.copilotMessages.length - 1]
  assert.equal(last.serviceCard.eventId, 8888)

  // Case 3
  page.setData({ copilotInput: 'case3' })
  await page.sendCopilotMessage()
  last = page.data.copilotMessages[page.data.copilotMessages.length - 1]
  assert.equal(last.serviceCard, undefined, 'Normal reply must not attach serviceCard')
})

// =========================================================================
// SECTION 2: "取消呼叫" Concurrency, Network Delay & API Failure Stress
// =========================================================================

test('[M2-2-CANCEL-01] Normal single cancellation updates local card to CANCELLED and dispatches backend API', async () => {
  let cancelCalled = false
  let cancelPayload = null
  let toastMsg = ''

  const api = {
    async post(path, data) {
      if (path === '/customer/copilot/service/cancel') {
        cancelCalled = true
        cancelPayload = data
        return { success: true, eventId: data.eventId, status: 'CANCELLED' }
      }
      return {}
    }
  }

  const wxOverrides = {
    showToast(opts) { toastMsg = opts && opts.title }
  }

  const page = createDiningPageInstance(loadDiningPage(api, wxOverrides), {
    sessionId: 'sess_cancel_01',
    storeId: 1,
    tableNumber: 'A01',
    copilotMessages: [
      {
        role: 'assistant',
        content: '为您呼叫服务员',
        serviceCard: {
          eventId: 501,
          icon: '🚰',
          status: 'PENDING',
          statusDesc: '服务员已接单前往',
          serviceType: '倒水服务'
        }
      }
    ]
  })

  page.cancelServiceCall({
    currentTarget: {
      dataset: { eventId: 501 }
    }
  })

  // 1. Local state immediately updated
  const card = page.data.copilotMessages[0].serviceCard
  assert.equal(card.status, 'CANCELLED')
  assert.equal(card.statusDesc, '已取消呼叫')
  assert.equal(toastMsg, '已取消服务呼叫')

  // 2. Backend cancel called with exact params
  assert.equal(cancelCalled, true)
  assert.equal(cancelPayload.eventId, 501)
  assert.equal(cancelPayload.sessionId, 'sess_cancel_01')
  assert.equal(cancelPayload.storeId, 1)
  assert.equal(cancelPayload.tableNumber, 'A01')
})

test('[M2-2-CANCEL-02] Targeted cancellation with multiple cards: only the target card cancels, other cards stay PENDING', () => {
  const page = createDiningPageInstance(loadDiningPage({
    async post() { return {} }
  }), {
    copilotMessages: [
      {
        role: 'assistant',
        content: 'Card 1',
        serviceCard: { eventId: 'evt_A', status: 'PENDING', statusDesc: '接单中' }
      },
      {
        role: 'assistant',
        content: 'Card 2',
        serviceCard: { eventId: 'evt_B', status: 'PENDING', statusDesc: '接单中' }
      },
      {
        role: 'assistant',
        content: 'Card 3',
        serviceCard: { eventId: 'evt_C', status: 'PENDING', statusDesc: '接单中' }
      }
    ]
  })

  // Cancel Card B (evt_B)
  page.cancelServiceCall({
    currentTarget: {
      dataset: { eventId: 'evt_B' }
    }
  })

  assert.equal(page.data.copilotMessages[0].serviceCard.status, 'PENDING', 'Card A must remain PENDING')
  assert.equal(page.data.copilotMessages[1].serviceCard.status, 'CANCELLED', 'Card B must be CANCELLED')
  assert.equal(page.data.copilotMessages[1].serviceCard.statusDesc, '已取消呼叫')
  assert.equal(page.data.copilotMessages[2].serviceCard.status, 'PENDING', 'Card C must remain PENDING')
})

test('[M2-2-CANCEL-03] Rapid concurrent clicks on "取消呼叫" (burst of 10): UI state remains safe and consistent', async () => {
  let backendCallCount = 0
  const api = {
    async post(path) {
      if (path === '/customer/copilot/service/cancel') {
        backendCallCount++
        // Simulate slight network jitter (10ms)
        await new Promise(r => setTimeout(r, 10))
        return { status: 'CANCELLED' }
      }
      return {}
    }
  }

  const page = createDiningPageInstance(loadDiningPage(api), {
    sessionId: 'sess_concurrent_cancel',
    storeId: 1,
    tableNumber: 'A03',
    copilotMessages: [
      {
        role: 'assistant',
        serviceCard: {
          eventId: 777,
          status: 'PENDING',
          statusDesc: '服务员前往中'
        }
      }
    ]
  })

  // Simulate user violently spamming "取消呼叫" 10 times in rapid succession
  for (let i = 0; i < 10; i++) {
    page.cancelServiceCall({
      currentTarget: { dataset: { eventId: 777 } }
    })
  }

  // Wait for all microtasks to resolve
  await new Promise(r => setTimeout(r, 50))

  // UI state must remain clean CANCELLED without corruption
  const card = page.data.copilotMessages[0].serviceCard
  assert.equal(card.status, 'CANCELLED')
  assert.equal(card.statusDesc, '已取消呼叫')
  assert.equal(page.data.copilotMessages.length, 1)
})

test('[M2-2-CANCEL-04] High network delay during cancellation: UI remains optimistically CANCELLED, new messages are not lost', async () => {
  let resolveNetwork
  const networkPromise = new Promise(resolve => {
    resolveNetwork = resolve
  })

  const api = {
    async post(path, data) {
      if (path === '/customer/copilot/service/cancel') {
        await networkPromise // simulated 1000ms delay
        return { status: 'CANCELLED' }
      }
      if (path === '/customer/copilot/chat') {
        return { reply: '这是在等待取消请求返回时收到的一条新聊天回复' }
      }
      return {}
    }
  }

  const page = createDiningPageInstance(loadDiningPage(api), {
    sessionId: 'sess_delay_cancel',
    storeId: 1,
    tableNumber: 'A04',
    copilotMessages: [
      {
        role: 'assistant',
        serviceCard: { eventId: 888, status: 'PENDING', statusDesc: '服务员接单中' }
      }
    ]
  })

  // 1. User clicks cancel
  page.cancelServiceCall({
    currentTarget: { dataset: { eventId: 888 } }
  })

  // Verify immediate optimistic UI update
  assert.equal(page.data.copilotMessages[0].serviceCard.status, 'CANCELLED')
  assert.equal(page.data.copilotMessages[0].serviceCard.statusDesc, '已取消呼叫')

  // 2. While backend cancel is still in-flight, a new chat message arrives
  page.setData({ copilotInput: '新消息' })
  await page.sendCopilotMessage()

  assert.equal(page.data.copilotMessages.length, 3, 'Must have original card + user msg + new assistant reply')

  // 3. Now let the backend cancel response resolve
  resolveNetwork()
  await new Promise(r => setTimeout(r, 30))

  // Verify that the resolution did not wipe or overwrite the newly arrived messages!
  assert.equal(page.data.copilotMessages.length, 3, 'Messages array must not be clobbered by async cancel completion')
  assert.equal(page.data.copilotMessages[0].serviceCard.status, 'CANCELLED')
  assert.match(page.data.copilotMessages[2].content, /新聊天回复/)
})

test('[M2-2-CANCEL-05] Backend cancel API failure (500 error / network disconnect): page catches error, UI stays safely CANCELLED without throwing', async () => {
  let apiFailed = false
  const api = {
    async post(path) {
      if (path === '/customer/copilot/service/cancel') {
        apiFailed = true
        throw new Error('500 Internal Server Error: Database connection lost')
      }
      return {}
    }
  }

  const page = createDiningPageInstance(loadDiningPage(api), {
    sessionId: 'sess_fail_cancel',
    copilotMessages: [
      {
        role: 'assistant',
        serviceCard: { eventId: 999, status: 'PENDING', statusDesc: '服务员前往中' }
      }
    ]
  })

  // Must not throw uncaught error
  assert.doesNotThrow(() => {
    page.cancelServiceCall({
      currentTarget: { dataset: { eventId: 999 } }
    })
  })

  await new Promise(r => setTimeout(r, 30))

  assert.equal(apiFailed, true, 'Backend cancel was attempted')
  // Local card remains safely CANCELLED (optimistic offline-first UI)
  assert.equal(page.data.copilotMessages[0].serviceCard.status, 'CANCELLED')
  assert.equal(page.data.copilotMessages[0].serviceCard.statusDesc, '已取消呼叫')
})

test('[M2-2-CANCEL-06] Malformed, empty, and undefined event datasets handled safely', () => {
  const page = createDiningPageInstance(loadDiningPage({}))

  assert.doesNotThrow(() => page.cancelServiceCall(null))
  assert.doesNotThrow(() => page.cancelServiceCall(undefined))
  assert.doesNotThrow(() => page.cancelServiceCall({}))
  assert.doesNotThrow(() => page.cancelServiceCall({ currentTarget: null }))
  assert.doesNotThrow(() => page.cancelServiceCall({ currentTarget: { dataset: null } }))
  assert.doesNotThrow(() => page.cancelServiceCall({ currentTarget: { dataset: {} } }))
  assert.doesNotThrow(() => page.cancelServiceCall({ currentTarget: { dataset: { eventId: null } } }))

  // When copilotMessages is null or empty
  page.setData({ copilotMessages: null })
  assert.doesNotThrow(() => page.cancelServiceCall({ currentTarget: { dataset: { eventId: 1 } } }))
  page.setData({ copilotMessages: [] })
  assert.doesNotThrow(() => page.cancelServiceCall({ currentTarget: { dataset: { eventId: 1 } } }))
})

// =========================================================================
// SECTION 3: Waiter Workbench Realtime Events (WAITER_CALL & WAITER_CALL_CANCEL)
// =========================================================================

test('[M2-2-WAITER-01] WAITER_CALL triggers vibration, notification toast, and sets latestServiceCall', () => {
  let vibrated = false
  let toastMsg = ''

  const wxOverrides = {
    vibrateShort() { vibrated = true },
    showToast({ title }) { toastMsg = title }
  }

  const definition = loadIndexPage({}, {}, wxOverrides)
  const page = createIndexPageInstance(definition)

  const callEvent = {
    type: 'WAITER_CALL',
    orderId: 3001,
    tableNumber: 'A01',
    serviceType: '倒水服务',
    message: '【A01】顾客需要倒水服务'
  }

  page.handleWaiterRealtimeEvent(callEvent)

  assert.equal(vibrated, true, 'Must trigger wx.vibrateShort() on WAITER_CALL')
  assert.match(toastMsg, /A01.*顾客需要倒水服务/)
  assert.ok(page.data.latestServiceCall, 'latestServiceCall must be populated')
  assert.equal(page.data.latestServiceCall.orderId, 3001)
  assert.equal(page.data.latestServiceCall.serviceType, '倒水服务')
})

test('[M2-2-WAITER-02] WAITER_CALL_CANCEL dismisses latestServiceCall if orderId matches', () => {
  let cancelToast = ''
  const wxOverrides = {
    showToast({ title }) { cancelToast = title }
  }

  const definition = loadIndexPage({}, {}, wxOverrides)
  const page = createIndexPageInstance(definition, {
    latestServiceCall: {
      orderId: 3001,
      tableNumber: 'A01',
      serviceType: '倒水服务'
    }
  })

  // 1. Cancel with matching orderId
  page.handleWaiterRealtimeEvent({
    type: 'WAITER_CALL_CANCEL',
    orderId: 3001,
    tableNumber: 'A01'
  })

  assert.match(cancelToast, /A01.*已取消服务呼叫/)
  assert.equal(page.data.latestServiceCall, null, 'Matching cancel must clear latestServiceCall')
})

test('[M2-2-WAITER-03] WAITER_CALL_CANCEL does NOT clear latestServiceCall if orderId belongs to another call', () => {
  const definition = loadIndexPage({}, {})
  const page = createIndexPageInstance(definition, {
    latestServiceCall: {
      orderId: 3002, // Active call from table A02
      tableNumber: 'A02',
      serviceType: '纸巾服务'
    }
  })

  // A stale cancellation for earlier orderId 3001 arrives
  page.handleWaiterRealtimeEvent({
    type: 'WAITER_CALL_CANCEL',
    orderId: 3001, // Belongs to table A01
    tableNumber: 'A01'
  })

  assert.ok(page.data.latestServiceCall, 'Non-matching orderId cancel must NOT clear current call')
  assert.equal(page.data.latestServiceCall.orderId, 3002)
  assert.equal(page.data.latestServiceCall.tableNumber, 'A02')
})

test('[M2-2-WAITER-04] Rapid interleaving of WAITER_CALL and WAITER_CALL_CANCEL payloads', () => {
  const definition = loadIndexPage({}, {})
  const page = createIndexPageInstance(definition)

  // Rapid sequence of 10 events:
  // 1. Call table 1 (order 101)
  page.handleWaiterRealtimeEvent({ type: 'WAITER_CALL', orderId: 101, tableNumber: '1' })
  assert.equal(page.data.latestServiceCall.orderId, 101)

  // 2. Call table 2 (order 102) -> overrides latestServiceCall
  page.handleWaiterRealtimeEvent({ type: 'WAITER_CALL', orderId: 102, tableNumber: '2' })
  assert.equal(page.data.latestServiceCall.orderId, 102)

  // 3. Cancel table 1 (order 101) -> order 102 must NOT be cleared
  page.handleWaiterRealtimeEvent({ type: 'WAITER_CALL_CANCEL', orderId: 101, tableNumber: '1' })
  assert.equal(page.data.latestServiceCall.orderId, 102)

  // 4. Cancel table 2 (order 102) -> cleared!
  page.handleWaiterRealtimeEvent({ type: 'WAITER_CALL_CANCEL', orderId: 102, tableNumber: '2' })
  assert.equal(page.data.latestServiceCall, null)

  // 5. Call table 3 (order 103)
  page.handleWaiterRealtimeEvent({ type: 'WAITER_CALL', orderId: 103, tableNumber: '3' })
  assert.equal(page.data.latestServiceCall.orderId, 103)

  // 6. Manual dismiss via dismissServiceCall()
  page.dismissServiceCall()
  assert.equal(page.data.latestServiceCall, null)
})

test('[M2-2-WAITER-05] High-frequency stress burst: 100 alternating call & cancel events converge safely', () => {
  const definition = loadIndexPage({}, {})
  const page = createIndexPageInstance(definition)

  for (let i = 1; i <= 100; i++) {
    page.handleWaiterRealtimeEvent({
      type: 'WAITER_CALL',
      orderId: i,
      tableNumber: `T${i}`,
      serviceType: `服务${i}`
    })
    assert.equal(page.data.latestServiceCall.orderId, i)

    if (i % 2 === 0) {
      page.handleWaiterRealtimeEvent({
        type: 'WAITER_CALL_CANCEL',
        orderId: i,
        tableNumber: `T${i}`
      })
      assert.equal(page.data.latestServiceCall, null)
    }
  }

  // At the end (i=100 was even), latestServiceCall must be null
  assert.equal(page.data.latestServiceCall, null)
})

test('[M2-2-WAITER-06] Malformed, empty, and null event objects do not throw or corrupt state', () => {
  const definition = loadIndexPage({}, {})
  const page = createIndexPageInstance(definition)

  assert.doesNotThrow(() => page.handleWaiterRealtimeEvent(null))
  assert.doesNotThrow(() => page.handleWaiterRealtimeEvent(undefined))
  assert.doesNotThrow(() => page.handleWaiterRealtimeEvent({}))
  assert.doesNotThrow(() => page.handleWaiterRealtimeEvent({ type: 'UNKNOWN_EVENT' }))
  assert.doesNotThrow(() => page.handleWaiterRealtimeEvent({ type: 'WAITER_CALL' })) // missing orderId, table, etc.
  assert.doesNotThrow(() => page.handleWaiterRealtimeEvent({ type: 'WAITER_CALL_CANCEL' }))
  assert.doesNotThrow(() => page.dismissServiceCall())
})
