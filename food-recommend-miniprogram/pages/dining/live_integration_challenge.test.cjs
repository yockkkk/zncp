const assert = require('node:assert/strict')
const test = require('node:test')

const BASE_URL = 'http://127.0.0.1:8080'

async function request(path, options = {}) {
  const url = `${BASE_URL}${path}`
  const headers = {
    'Content-Type': 'application/json',
    'Accept': 'application/json',
    ...(options.headers || {})
  }
  if (options.token) {
    headers['Authorization'] = `Bearer ${options.token}`
  }

  const response = await fetch(url, {
    method: options.method || 'GET',
    headers,
    body: options.body ? JSON.stringify(options.body) : undefined
  })

  const text = await response.text()
  let data
  try {
    data = JSON.parse(text)
  } catch (e) {
    data = text
  }

  return { status: response.status, data }
}

test('Live Integration Challenge 1: Waiter login, token role verification and tables panorama', async () => {
  // 1. Waiter login
  const loginRes = await request('/api/auth/login', {
    method: 'POST',
    body: { username: 'waiter', password: 'admin123' }
  })
  assert.equal(loginRes.status, 200, 'Waiter login should return 200')
  assert.equal(loginRes.data.code, 200)
  assert.equal(loginRes.data.data.role, 'WAITER')
  const waiterToken = loginRes.data.data.token
  assert.ok(waiterToken, 'Token should be returned')

  // 2. Fetch tables panorama via waiter endpoint
  const tablesRes = await request('/api/waiter/tables', {
    method: 'GET',
    token: waiterToken
  })
  assert.equal(tablesRes.status, 200, 'GET /api/waiter/tables should return 200')
  assert.equal(tablesRes.data.code, 200)
  const tables = tablesRes.data.data
  assert.ok(Array.isArray(tables), 'Tables should be an array')
  assert.ok(tables.length >= 6, 'Store should have at least 6 tables')

  const tableA01 = tables.find(t => t.tableNumber === 'A01' || t.id === 1)
  assert.ok(tableA01, 'Table A01 should be present')
  assert.ok(typeof tableA01.status === 'number', 'Table status should be numeric (0, 1, or 2)')
})

test('Live Integration Challenge 2: Multi-batch monotonic ladder status flow & Customer self-checkout', async () => {
  // Pre-login owner to reset table
  const ownerLogin = await request('/api/auth/login', {
    method: 'POST',
    body: { username: 'admin', password: 'admin123' }
  })
  const ownerToken = ownerLogin.data.data.token
  const waiterLogin = await request('/api/auth/login', {
    method: 'POST',
    body: { username: 'waiter', password: 'admin123' }
  })
  const waiterToken = waiterLogin.data.data.token

  // Reset table 3 (A03)
  await request('/api/owner/tables/3/reset', { method: 'POST', token: ownerToken })

  // Customer binds table 3
  const openid = `cust_live_${Date.now()}`
  const bindRes = await request('/api/customer/session/bind', {
    method: 'POST',
    body: { storeId: 1, tableId: 3, openid, privacyAccepted: true }
  })
  assert.equal(bindRes.status, 200)
  const sessionId = bindRes.data.data.sessionId
  assert.ok(sessionId)

  // Status before ordering: ORDERING
  let statusRes = await request(`/api/customer/session/status?sessionId=${sessionId}&openid=${openid}`)
  assert.equal(statusRes.data.data.currentDiningStage, 'ORDERING')
  assert.equal(statusRes.data.data.grandTotalQuantity, 0)

  // Submit Batch 1: 1 dish (dishId 1)
  const order1Res = await request('/api/customer/session/order/submit', {
    method: 'POST',
    body: {
      sessionId,
      openid,
      items: [{ dishId: 1, quantity: 1 }]
    }
  })
  assert.equal(order1Res.status, 200)
  const order1Id = order1Res.data.data.id || (order1Res.data.data.order && order1Res.data.data.order.id)

  // Stage should now be Step 1: PENDING
  statusRes = await request(`/api/customer/session/status?sessionId=${sessionId}&openid=${openid}`)
  assert.equal(statusRes.data.data.currentDiningStage, 'PENDING', 'Stage must be PENDING when active orders are all PENDING')
  assert.equal(statusRes.data.data.grandTotalQuantity, 1)

  // Waiter confirms Batch 1 -> COOKING (Step 2)
  const confirmRes = await request(`/api/waiter/orders/${order1Id}/status`, {
    method: 'PUT',
    token: waiterToken,
    body: { status: 'CONFIRMED' }
  })
  assert.equal(confirmRes.status, 200)

  statusRes = await request(`/api/customer/session/status?sessionId=${sessionId}&openid=${openid}`)
  assert.equal(statusRes.data.data.currentDiningStage, 'COOKING', 'Stage must be COOKING after confirmation')

  // Customer adds Batch 2: 2 dishes (dishId 2) while Batch 1 is COOKING
  const order2Res = await request('/api/customer/session/order/submit', {
    method: 'POST',
    body: {
      sessionId,
      openid,
      items: [{ dishId: 2, quantity: 2 }]
    }
  })
  assert.equal(order2Res.status, 200)
  const order2Id = order2Res.data.data.id || (order2Res.data.data.order && order2Res.data.data.order.id)

  // CRITICAL MONOTONIC TEST: Batch 2 is PENDING, but Batch 1 is COOKING.
  // Stage MUST NOT regress to PENDING! It MUST remain COOKING!
  statusRes = await request(`/api/customer/session/status?sessionId=${sessionId}&openid=${openid}`)
  assert.equal(
    statusRes.data.data.currentDiningStage,
    'COOKING',
    'Stage MUST NOT regress to PENDING when adding a new batch while earlier batch is COOKING!'
  )
  assert.equal(statusRes.data.data.grandTotalQuantity, 3)

  // Waiter serves Batch 1 -> Batch 1 is SERVED, Batch 2 is still PENDING
  await request(`/api/waiter/orders/${order1Id}/status`, {
    method: 'PUT',
    token: waiterToken,
    body: { status: 'SERVED' }
  })

  // Stage MUST STILL be COOKING (not PENDING, not SERVED)
  statusRes = await request(`/api/customer/session/status?sessionId=${sessionId}&openid=${openid}`)
  assert.equal(
    statusRes.data.data.currentDiningStage,
    'COOKING',
    'Stage MUST remain COOKING when some dishes are served but new dishes are pending'
  )

  // Waiter confirms Batch 2
  await request(`/api/waiter/orders/${order2Id}/status`, {
    method: 'PUT',
    token: waiterToken,
    body: { status: 'CONFIRMED' }
  })
  // Waiter serves Batch 2 -> ALL active batches are now SERVED!
  await request(`/api/waiter/orders/${order2Id}/status`, {
    method: 'PUT',
    token: waiterToken,
    body: { status: 'SERVED' }
  })

  // Stage MUST now advance to Step 3: SERVED!
  statusRes = await request(`/api/customer/session/status?sessionId=${sessionId}&openid=${openid}`)
  assert.equal(
    statusRes.data.data.currentDiningStage,
    'SERVED',
    'Stage MUST be SERVED when all active batches are SERVED!'
  )

  // Customer Self-Checkout (R3)
  const checkoutRes = await request('/api/customer/session/checkout', {
    method: 'POST',
    body: { sessionId, openid }
  })
  assert.equal(checkoutRes.status, 200, 'Customer checkout should return 200')
  assert.equal(checkoutRes.data.data.sessionStatus, 'PAID')
  assert.equal(checkoutRes.data.data.tableStatus, 2, 'Table status should become 2 (待清理)')

  // Re-check table 3 status
  const tableCheck = await request('/api/owner/tables/3', { method: 'GET', token: ownerToken })
  assert.equal(tableCheck.data.data.status, 2, 'Table 3 status must be 2 (待清理)')
  assert.equal(tableCheck.data.data.currentSessionId, null, 'Table currentSessionId must be released (null)')
})

test('Live Integration Challenge 3: Waiter Abnormal Table Clear & Management Audit Log Pipeline', async () => {
  const ownerLogin = await request('/api/auth/login', {
    method: 'POST',
    body: { username: 'admin', password: 'admin123' }
  })
  const ownerToken = ownerLogin.data.data.token
  const waiterLogin = await request('/api/auth/login', {
    method: 'POST',
    body: { username: 'waiter', password: 'admin123' }
  })
  const waiterToken = waiterLogin.data.data.token

  // Reset table 4 (A04)
  await request('/api/owner/tables/4/reset', { method: 'POST', token: ownerToken })

  // Customer binds table 4
  const openid = `cust_escape_${Date.now()}`
  const bindRes = await request('/api/customer/session/bind', {
    method: 'POST',
    body: { storeId: 1, tableId: 4, openid, privacyAccepted: true }
  })
  const sessionId = bindRes.data.data.sessionId

  // Customer orders 2 items (dishId 1, price 38 each = 76 total)
  await request('/api/customer/session/order/submit', {
    method: 'POST',
    body: {
      sessionId,
      openid,
      items: [{ dishId: 1, quantity: 2 }]
    }
  })

  // Table status is 1 (就餐中)
  let tableRes = await request('/api/owner/tables/4', { method: 'GET', token: ownerToken })
  assert.equal(tableRes.data.data.status, 1, 'Table status should be 1 (就餐中)')

  // Waiter performs Abnormal Clear (e.g. customer ran away without paying)
  const abnormalRes = await request('/api/waiter/tables/4/abnormal-clear', {
    method: 'POST',
    token: waiterToken,
    body: {
      reason: '顾客跑单/漏买单',
      remark: 'Empirical Challenge Stress Run: 跑单审计记录',
      storeId: 1
    }
  })
  assert.equal(abnormalRes.status, 200, 'Abnormal clear should succeed with 200')
  assert.equal(abnormalRes.data.code, 200)
  assert.equal(abnormalRes.data.data.reason, '顾客跑单/漏买单')
  assert.ok(Number(abnormalRes.data.data.unpaidAmount) > 0, 'Unpaid amount should be captured')

  // Table 4 must now be released to status 0 (空闲)
  tableRes = await request('/api/owner/tables/4', { method: 'GET', token: ownerToken })
  assert.equal(tableRes.data.data.status, 0, 'Table 4 status must be reset to 0 (空闲)')
  assert.equal(tableRes.data.data.currentSessionId, null, 'currentSessionId must be cleared')

  // Owner audits logs via GET /api/owner/tables/abnormal-clear/logs
  const logsRes = await request('/api/owner/tables/abnormal-clear/logs?storeId=1', {
    method: 'GET',
    token: ownerToken
  })
  assert.equal(logsRes.status, 200)
  const logs = logsRes.data.data
  assert.ok(Array.isArray(logs), 'Logs must be an array')
  const latestLog = logs.find(l => l.remark === 'Empirical Challenge Stress Run: 跑单审计记录')
  assert.ok(latestLog, 'The generated abnormal clear log MUST be present in management audit logs')
  assert.equal(latestLog.reason, '顾客跑单/漏买单')
  assert.equal(latestLog.tableNumber, 'A04')

  // Owner checks summary via GET /api/owner/tables/abnormal-clear/summary
  const summaryRes = await request('/api/owner/tables/abnormal-clear/summary?storeId=1', {
    method: 'GET',
    token: ownerToken
  })
  assert.equal(summaryRes.status, 200)
  const summary = summaryRes.data.data
  assert.ok(summary.totalCount >= 1, 'Summary total count should be at least 1')
  assert.ok(summary.totalUnpaidAmount > 0, 'Total unpaid loss amount should be > 0')
  assert.ok(summary.reasonCounts && summary.reasonCounts['顾客跑单/漏买单'] >= 1)
})
