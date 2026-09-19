const assert = require('node:assert/strict')
const fs = require('node:fs')
const path = require('node:path')
const test = require('node:test')
const vm = require('node:vm')

// Timer tracking harness to empirically detect any leaked interval timers
let timerSeq = 1
const activeTimers = new Map()

function trackedSetInterval(fn, ms) {
  const id = timerSeq++
  const handle = setInterval(() => {
    fn()
  }, ms)
  activeTimers.set(id, { handle, ms, created: Date.now() })
  return id
}

function trackedClearInterval(id) {
  if (id && activeTimers.has(id)) {
    const entry = activeTimers.get(id)
    clearInterval(entry.handle)
    activeTimers.delete(id)
  } else if (id) {
    clearInterval(id)
  }
}

function getActiveTimerCount() {
  return activeTimers.size
}

function clearAllActiveTimers() {
  for (const [, entry] of activeTimers.entries()) {
    clearInterval(entry.handle)
  }
  activeTimers.clear()
}

function createMockRecorder() {
  let started = false
  let stopped = false
  let startOptions = null
  const stopCallbacks = []
  const errorCallbacks = []

  return {
    start(opts) {
      started = true
      stopped = false
      startOptions = opts
    },
    stop() {
      stopped = true
      started = false
    },
    onStop(cb) {
      stopCallbacks.push(cb)
    },
    onError(cb) {
      errorCallbacks.push(cb)
    },
    triggerStop(res) {
      for (const cb of stopCallbacks) cb(res)
    },
    triggerError(err) {
      for (const cb of errorCallbacks) cb(err)
    },
    isStarted() { return started },
    isStopped() { return stopped },
    getStartOptions() { return startOptions },
    getListenerCounts() {
      return { onStop: stopCallbacks.length, onError: errorCallbacks.length }
    }
  }
}

function loadDiningPageWithHarness(apiMock = {}, wxOverrides = {}) {
  const filename = path.join(__dirname, 'dining.js')
  const code = fs.readFileSync(filename, 'utf8')
  let definition

  const toasts = []
  const uploads = []
  const modals = []
  const loadings = []

  const wxMock = {
    toasts,
    uploads,
    modals,
    loadings,
    showToast(t) { toasts.push(t) },
    showLoading(l) { loadings.push({ action: 'show', ...l }) },
    hideLoading() { loadings.push({ action: 'hide' }) },
    getStorageSync() { return false },
    setStorageSync() {},
    removeStorageSync() {},
    showModal(m) { modals.push(m); if (m.success) m.success({ confirm: true }) },
    getRecorderManager() { return null },
    getSetting(s) {
      if (s && s.success) {
        s.success({ authSetting: { 'scope.record': true } })
      }
    },
    authorize(a) {
      if (a && a.success) a.success()
    },
    uploadFile(u) {
      uploads.push(u)
      if (u.success) {
        u.success({ data: JSON.stringify({ code: 200, parsedText: '加一份米饭' }) })
      }
    },
    ...wxOverrides
  }

  const localRequire = (request) => {
    if (request === '../../utils/api') return apiMock
    if (request === '../../config') return { BASE_URL: 'http://127.0.0.1:8080' }
    if (request === '../../utils/customerIdentity') {
      return {
        resolveCustomerIdentity: async () => ({ openid: 'openid-challenger-voice', unionid: '' }),
        getCustomerProfile: () => ({ name: '挑战者测试员', phone: '13800009999', dinerCount: 2 }),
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
    Date,
    JSON,
    setTimeout,
    clearTimeout,
    setInterval: trackedSetInterval,
    clearInterval: trackedClearInterval
  }, { filename })

  return { definition, wxMock, toasts, uploads, modals, loadings }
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
// CHALLENGE SUITE 1: Touch/Tap Collision Debounce & Synthetic Tap Rejection
// =========================================================================

test('[CHALLENGER-DEBOUNCE-01] Synthetic tap within 400ms following stopCopilotRecord is strictly suppressed (both fast and slow onStop)', async () => {
  clearAllActiveTimers()
  const mockRecorder = createMockRecorder()
  const { definition, toasts, uploads } = loadDiningPageWithHarness({}, {
    getRecorderManager() { return mockRecorder }
  })
  const page = createPageInstance(definition, {
    copilotVisible: true,
    sessionId: 'sess_debounce_1'
  })
  page.initCopilotRecorder()

  // --- Scenario A: Fast onStop (recorder stops before WeChat synthetic tap arrives) ---
  page.startCopilotRecord({ type: 'touchstart' })
  assert.equal(page.data.copilotRecording, true)

  toasts.length = 0
  uploads.length = 0
  page.stopCopilotRecord({ type: 'touchend' })
  assert.ok(page._lastTouchEndTime > 0, '_lastTouchEndTime recorded on touch release')

  // Native recorder completes audio processing ~10ms later
  mockRecorder.triggerStop({ duration: 1200, tempFilePath: 'tmp/audio_a.mp3' })
  assert.equal(page.data.copilotRecording, false, 'Recording stopped cleanly')
  assert.equal(uploads.length, 1, 'Valid audio uploaded')

  // Synthetic tap arrives ~20ms after touch release (<400ms)
  toasts.length = 0
  const syntheticTapEvent = { type: 'tap', timeStamp: Date.now() }
  page.toggleVoiceMode(syntheticTapEvent)

  // EMPIRICAL ASSERTION: Synthetic tap MUST be completely suppressed
  assert.equal(page.data.copilotRecording, false, 'Synthetic tap MUST NOT restart recording')
  assert.equal(toasts.length, 0, 'No toast should be emitted on suppressed synthetic tap')
  assert.equal(getActiveTimerCount(), 0, 'No timer should be started')

  // --- Scenario B: Slow onStop (WeChat synthetic tap arrives before native onStop) ---
  uploads.length = 0
  toasts.length = 0
  page.startCopilotRecord({ type: 'touchstart' })
  assert.equal(page.data.copilotRecording, true)

  page.stopCopilotRecord({ type: 'touchend' })

  // Synthetic tap arrives while recorder is still stopping in hardware
  page.toggleVoiceMode(syntheticTapEvent)
  assert.equal(toasts.length, 0, 'Debounce must suppress synthetic tap even if onStop pending')

  // Native recorder finally emits onStop
  mockRecorder.triggerStop({ duration: 1500, tempFilePath: 'tmp/audio_b.mp3' })
  assert.equal(page.data.copilotRecording, false, 'Recording completes and resets to false')
  assert.equal(uploads.length, 1, 'Audio uploaded')
  assert.equal(getActiveTimerCount(), 0)
})

test('[CHALLENGER-DEBOUNCE-02] Synthetic tap within 400ms following cancelCopilotRecord is strictly suppressed', async () => {
  clearAllActiveTimers()
  const mockRecorder = createMockRecorder()
  const { definition, toasts, uploads } = loadDiningPageWithHarness({}, {
    getRecorderManager() { return mockRecorder }
  })
  const page = createPageInstance(definition, {
    copilotVisible: true,
    sessionId: 'sess_debounce_2'
  })
  page.initCopilotRecorder()

  // Scenario A: Fast onStop after cancel gesture
  page.startCopilotRecord({ type: 'touchstart' })
  assert.equal(page.data.copilotRecording, true)

  page.cancelCopilotRecord({ type: 'touchcancel' })
  assert.equal(page.data.copilotRecordCancelling, true)
  assert.ok(page._lastTouchEndTime > 0, '_lastTouchEndTime recorded on cancelCopilotRecord')

  // Native recorder onStop completes cancellation
  mockRecorder.triggerStop({ duration: 1500, tempFilePath: 'tmp/cancelled_a.mp3' })
  assert.equal(page.data.copilotRecording, false)
  assert.equal(page.data.copilotRecordCancelling, false)
  assert.equal(uploads.length, 0, 'Cancelled audio discarded')

  // Synthetic tap arrives at T+30ms
  toasts.length = 0
  page.toggleVoiceMode({ type: 'tap' })

  // Synthetic tap MUST be suppressed
  assert.equal(page.data.copilotRecording, false, 'Synthetic tap MUST NOT restart recording after cancel')
  assert.equal(toasts.length, 0, 'No toast emitted on suppressed tap')
  assert.equal(getActiveTimerCount(), 0)

  // Scenario B: Synthetic tap arrives before native onStop after cancel gesture
  page.startCopilotRecord({ type: 'touchstart' })
  page.cancelCopilotRecord({ type: 'touchcancel' })
  page.toggleVoiceMode({ type: 'tap' }) // Suppressed
  assert.equal(toasts.length, 0)
  mockRecorder.triggerStop({ duration: 1800, tempFilePath: 'tmp/cancelled_b.mp3' })
  assert.equal(page.data.copilotRecording, false)
  assert.equal(page.data.copilotRecordCancelling, false)
  assert.equal(uploads.length, 0)
  assert.equal(getActiveTimerCount(), 0)
})

test('[CHALLENGER-DEBOUNCE-03] Intentional tap after debounce window (>400ms) smoothly toggles recording', async () => {
  clearAllActiveTimers()
  const mockRecorder = createMockRecorder()
  const { definition, toasts } = loadDiningPageWithHarness({}, {
    getRecorderManager() { return mockRecorder }
  })
  const page = createPageInstance(definition, {
    copilotVisible: true,
    sessionId: 'sess_debounce_3'
  })
  page.initCopilotRecorder()

  // Simulate previous touch ended 450ms ago
  page._lastTouchEndTime = Date.now() - 450
  toasts.length = 0

  page.toggleVoiceMode({ type: 'tap' })

  assert.equal(page.data.copilotRecording, true, 'Intentional tap after 450ms must start recording')
  assert.ok(toasts.some(t => t.title && t.title.includes('语音录入已就绪')), 'Toast should be emitted')
  assert.notEqual(page._copilotTimer, null, 'Timer started')

  // Stopping via toggleVoiceMode clears _lastTouchEndTime
  page.toggleVoiceMode({ type: 'tap' })
  assert.equal(page._lastTouchEndTime, 0, '_lastTouchEndTime reset to 0 when stopping via toggleVoiceMode')
  mockRecorder.triggerStop({ duration: 1000 })
  assert.equal(page.data.copilotRecording, false)
})

test('[CHALLENGER-DEBOUNCE-04] Programmatic calls (without _e or with non-tap type) are never blocked by debounce timestamp', () => {
  clearAllActiveTimers()
  const mockRecorder = createMockRecorder()
  const { definition } = loadDiningPageWithHarness({}, {
    getRecorderManager() { return mockRecorder }
  })
  const page = createPageInstance(definition, {
    copilotVisible: true,
    sessionId: 'sess_debounce_4'
  })
  page.initCopilotRecorder()

  // Simulate recent touch end
  page._lastTouchEndTime = Date.now() - 10

  // Programmatic call without event object
  page.toggleVoiceMode()
  assert.equal(page.data.copilotRecording, true, 'Programmatic toggleVoiceMode() without _e must NOT be blocked')

  // Programmatic stop without event object
  page.toggleVoiceMode()
  assert.equal(page._lastTouchEndTime, 0, '_lastTouchEndTime cleared to 0 on toggle stop')
  mockRecorder.triggerStop({ duration: 900 })
  assert.equal(page.data.copilotRecording, false)
})

// =========================================================================
// CHALLENGE SUITE 2: Idle Cancel Invariants & Lingering State Defenses
// =========================================================================

test('[CHALLENGER-IDLE-01] Calling cancelCopilotRecord when idle never sets copilotRecordCancelling or leaks native stop', () => {
  clearAllActiveTimers()
  const mockRecorder = createMockRecorder()
  const { definition } = loadDiningPageWithHarness({}, {
    getRecorderManager() { return mockRecorder }
  })
  const page = createPageInstance(definition, {
    copilotVisible: true,
    copilotRecording: false,
    copilotRecordCancelling: false
  })
  page.initCopilotRecorder()

  // Precondition: idle
  assert.equal(page.data.copilotRecording, false)

  // 10 consecutive idle cancel calls
  for (let i = 0; i < 10; i++) {
    page.cancelCopilotRecord()
    assert.equal(page.data.copilotRecordCancelling, false, `Call ${i}: cancelling flag must stay false`)
    assert.equal(mockRecorder.isStopped(), false, `Call ${i}: native stop must NOT be called while idle`)
  }

  assert.equal(getActiveTimerCount(), 0, 'Zero lingering timers')
})

test('[CHALLENGER-IDLE-02] cancelCopilotRecord when idle actively cleans up any dirty copilotRecordCancelling flag', () => {
  clearAllActiveTimers()
  const mockRecorder = createMockRecorder()
  const { definition } = loadDiningPageWithHarness({}, {
    getRecorderManager() { return mockRecorder }
  })
  const page = createPageInstance(definition, {
    copilotVisible: true,
    copilotRecording: false,
    copilotRecordCancelling: true // Simulating dirty state from external anomaly
  })
  page.initCopilotRecorder()

  page.cancelCopilotRecord()
  assert.equal(
    page.data.copilotRecordCancelling,
    false,
    'cancelCopilotRecord while idle must forcefully restore copilotRecordCancelling to false'
  )
})

test('[CHALLENGER-IDLE-03] Rapid cycle: Idle cancel -> Start -> Stop -> Idle cancel sequence', () => {
  clearAllActiveTimers()
  const mockRecorder = createMockRecorder()
  const { definition } = loadDiningPageWithHarness({}, {
    getRecorderManager() { return mockRecorder }
  })
  const page = createPageInstance(definition, {
    copilotVisible: true,
    sessionId: 'sess_rapid_cycle'
  })
  page.initCopilotRecorder()

  // 1. Idle cancel
  page.cancelCopilotRecord()
  assert.equal(page.data.copilotRecordCancelling, false)

  // 2. Normal recording start
  page.startCopilotRecord()
  assert.equal(page.data.copilotRecording, true)
  assert.equal(page.data.copilotRecordCancelling, false)

  // 3. Normal stop
  page.stopCopilotRecord()
  mockRecorder.triggerStop({ duration: 1200, tempFilePath: 'tmp/norm.mp3' })
  assert.equal(page.data.copilotRecording, false)
  assert.equal(page.data.copilotRecordCancelling, false)

  // 4. Another idle cancel
  page.cancelCopilotRecord()
  assert.equal(page.data.copilotRecording, false)
  assert.equal(page.data.copilotRecordCancelling, false)
  assert.equal(getActiveTimerCount(), 0)
})

// =========================================================================
// CHALLENGE SUITE 3: Idempotent Recorder Initialization & Teardown
// =========================================================================

test('[CHALLENGER-INIT-01] Repeated initCopilotRecorder calls (50x) do NOT accumulate duplicate listeners', () => {
  clearAllActiveTimers()
  const mockRecorder = createMockRecorder()
  const { definition } = loadDiningPageWithHarness({}, {
    getRecorderManager() { return mockRecorder }
  })
  const page = createPageInstance(definition, {
    copilotVisible: true
  })

  // Call initCopilotRecorder 50 times across simulated page re-entries
  for (let i = 0; i < 50; i++) {
    page.initCopilotRecorder()
  }

  const listenerCounts = mockRecorder.getListenerCounts()
  assert.equal(listenerCounts.onStop, 1, 'Exactly 1 onStop listener registered despite 50 calls')
  assert.equal(listenerCounts.onError, 1, 'Exactly 1 onError listener registered despite 50 calls')
  assert.equal(page._copilotRecorderInited, true, '_copilotRecorderInited flag is true')
})

test('[CHALLENGER-INIT-02] onUnload cleanly resets _copilotRecorderInited and allows re-initialization on next page lifecycle', () => {
  clearAllActiveTimers()
  const recorderA = createMockRecorder()
  const recorderB = createMockRecorder()
  let currentRecorder = recorderA

  const { definition } = loadDiningPageWithHarness({}, {
    getRecorderManager() { return currentRecorder }
  })
  const page = createPageInstance(definition, {
    copilotVisible: true
  })

  // Lifecycle 1: Initialize on first page load
  page.initCopilotRecorder()
  assert.equal(recorderA.getListenerCounts().onStop, 1)
  assert.equal(page._copilotRecorderInited, true)

  // Lifecycle 1: Start recording then unload
  page.startCopilotRecord()
  assert.equal(page.data.copilotRecording, true)
  assert.equal(getActiveTimerCount(), 1)

  page.onUnload()
  assert.equal(page._copilotRecorderInited, false, '_copilotRecorderInited must be reset to false')
  assert.equal(page.copilotRecorder, null, 'copilotRecorder must be nullified')
  assert.equal(page._copilotTimer, null, '_copilotTimer must be null')
  assert.equal(recorderA.isStopped(), true, 'Active recorder stopped on unload')
  assert.equal(getActiveTimerCount(), 0, 'Zero lingering timers after unload')

  // Lifecycle 2: User re-enters page with a new native recorder instance
  currentRecorder = recorderB
  page.initCopilotRecorder()
  assert.equal(recorderB.getListenerCounts().onStop, 1, 'New recorder successfully registered on re-entry')
  assert.equal(page._copilotRecorderInited, true)
})

test('[CHALLENGER-INIT-03] Robustness when wx.getRecorderManager returns null or throws', () => {
  clearAllActiveTimers()
  // Scenario A: getRecorderManager returns null
  const { definition: defNull } = loadDiningPageWithHarness({}, {
    getRecorderManager() { return null }
  })
  const pageNull = createPageInstance(defNull)
  pageNull.initCopilotRecorder()
  assert.equal(pageNull._copilotRecorderInited, undefined, 'Flag not set if recorder is null')
  assert.equal(pageNull.copilotRecorder, null)

  // Scenario B: getRecorderManager throws exception
  const { definition: defThrow } = loadDiningPageWithHarness({}, {
    getRecorderManager() { throw new Error('Native recorder unavailable') }
  })
  const pageThrow = createPageInstance(defThrow)
  pageThrow.initCopilotRecorder()
  assert.equal(pageThrow._copilotRecorderInited, undefined, 'Flag not set if initialization throws')
  assert.equal(pageThrow.copilotRecorder, undefined)
})

// =========================================================================
// CHALLENGE SUITE 4: Audio Upload Error Recovery & Malformed Responses
// =========================================================================

test('[CHALLENGER-UPLOAD-01] Network upload failure cleanly dismisses loading, toasts error, and dispatches 0 messages', async () => {
  clearAllActiveTimers()
  const mockRecorder = createMockRecorder()
  const apiCalls = []
  const mockApi = {
    post: async (path, data) => {
      apiCalls.push({ path, data })
      return { reply: 'ok' }
    }
  }

  const { definition, toasts, loadings, uploads } = loadDiningPageWithHarness(mockApi, {
    getRecorderManager() { return mockRecorder },
    uploadFile(u) {
      uploads.push(u)
      // Simulate network socket timeout
      if (u.fail) {
        u.fail(new Error('ETIMEDOUT: Connection timed out'))
      }
    }
  })
  const page = createPageInstance(definition, {
    copilotVisible: true,
    sessionId: 'sess_upload_fail'
  })
  page.initCopilotRecorder()

  page.startCopilotRecord()
  page.stopCopilotRecord()
  mockRecorder.triggerStop({ duration: 2000, tempFilePath: 'tmp/voice_fail.mp3' })

  await new Promise(r => setImmediate(r))

  // 1. Loading state must be closed
  const hideLoadingCalls = loadings.filter(l => l.action === 'hide')
  assert.ok(hideLoadingCalls.length > 0, 'wx.hideLoading must be invoked on upload failure')

  // 2. Error toast displayed
  assert.ok(
    toasts.some(t => t.title && t.title.includes('语音识别失败，请重试')),
    'Toast "语音识别失败，请重试" must be displayed'
  )

  // 3. ZERO unwanted messages dispatched
  assert.equal(apiCalls.length, 0, 'Zero API calls dispatched on upload failure')
  assert.equal(page.data.copilotInput, '', 'copilotInput must not be set to fallback text')
  assert.equal(
    page.data.copilotMessages && page.data.copilotMessages.some(m => m.content === '帮我倒水'),
    false,
    'Must NOT contain phantom "帮我倒水" message'
  )
})

test('[CHALLENGER-UPLOAD-02] Malformed server response (HTML 502 / non-JSON) handled gracefully without dispatching', async () => {
  clearAllActiveTimers()
  const mockRecorder = createMockRecorder()
  const apiCalls = []
  const mockApi = {
    post: async (path, data) => {
      apiCalls.push({ path, data })
      return { reply: 'ok' }
    }
  }

  const { definition, toasts, loadings } = loadDiningPageWithHarness(mockApi, {
    getRecorderManager() { return mockRecorder },
    uploadFile(u) {
      // Return 502 Bad Gateway HTML string
      if (u.success) {
        u.success({ data: '<html><body>502 Bad Gateway</body></html>', statusCode: 502 })
      }
    }
  })
  const page = createPageInstance(definition, {
    copilotVisible: true,
    sessionId: 'sess_upload_502'
  })
  page.initCopilotRecorder()

  page.startCopilotRecord()
  page.stopCopilotRecord()
  mockRecorder.triggerStop({ duration: 1800, tempFilePath: 'tmp/voice_502.mp3' })

  await new Promise(r => setImmediate(r))

  // Must handle JSON parse exception gracefully
  assert.ok(
    toasts.some(t => t.title && t.title.includes('语音解析失败')),
    'Toast "语音解析失败" must be displayed for invalid JSON'
  )
  assert.equal(apiCalls.length, 0, 'Zero chat calls dispatched for malformed response')
  assert.ok(loadings.some(l => l.action === 'hide'), 'Loading dismissed')
})

test('[CHALLENGER-UPLOAD-03] Empty or whitespace recognition result prompts user without dispatching', async () => {
  clearAllActiveTimers()
  const mockRecorder = createMockRecorder()
  const apiCalls = []
  const mockApi = {
    post: async (path, data) => {
      apiCalls.push({ path, data })
      return { reply: 'ok' }
    }
  }

  const { definition, toasts } = loadDiningPageWithHarness(mockApi, {
    getRecorderManager() { return mockRecorder },
    uploadFile(u) {
      // Return empty text in result payload
      if (u.success) {
        u.success({ data: JSON.stringify({ code: 200, data: { parsedText: '   ' } }) })
      }
    }
  })
  const page = createPageInstance(definition, {
    copilotVisible: true,
    sessionId: 'sess_upload_empty'
  })
  page.initCopilotRecorder()

  page.startCopilotRecord()
  page.stopCopilotRecord()
  mockRecorder.triggerStop({ duration: 1500, tempFilePath: 'tmp/voice_empty.mp3' })

  await new Promise(r => setImmediate(r))

  assert.ok(
    toasts.some(t => t.title && t.title.includes('未识别出有效内容')),
    'Toast "未识别出有效内容" must be displayed'
  )
  assert.equal(apiCalls.length, 0, 'No message dispatched for empty text')
})

test('[CHALLENGER-UPLOAD-04] Successful recognition correctly dispatches copilot message with transcribed text', async () => {
  clearAllActiveTimers()
  const mockRecorder = createMockRecorder()
  const apiCalls = []
  const mockApi = {
    post: async (path, data) => {
      apiCalls.push({ path, data })
      return { reply: '已为您添加一份米饭' }
    }
  }

  const { definition } = loadDiningPageWithHarness(mockApi, {
    getRecorderManager() { return mockRecorder },
    uploadFile(u) {
      if (u.success) {
        u.success({ data: JSON.stringify({ code: 200, parsedText: '加一份米饭' }) })
      }
    }
  })
  const page = createPageInstance(definition, {
    copilotVisible: true,
    sessionId: 'sess_upload_success',
    tableNumber: 'A01',
    storeId: 1
  })
  page.initCopilotRecorder()

  page.startCopilotRecord()
  page.stopCopilotRecord()
  mockRecorder.triggerStop({ duration: 1600, tempFilePath: 'tmp/voice_rice.mp3' })

  await new Promise(r => setImmediate(r))

  assert.equal(apiCalls.length, 1, 'Exactly one API call dispatched')
  assert.equal(apiCalls[0].path, '/customer/copilot/chat')
  assert.equal(apiCalls[0].data.message, '加一份米饭')
})

// =========================================================================
// CHALLENGE SUITE 5: Complex Adversarial Multi-Gesture Race Conditions
// =========================================================================

test('[CHALLENGER-RACE-01] Rapid interleave: start -> cancel -> synthetic tap -> recorder stop', async () => {
  clearAllActiveTimers()
  const mockRecorder = createMockRecorder()
  const uploads = []
  const { definition, toasts } = loadDiningPageWithHarness({}, {
    getRecorderManager() { return mockRecorder },
    uploadFile(u) { uploads.push(u) }
  })
  const page = createPageInstance(definition, {
    copilotVisible: true,
    sessionId: 'sess_race_1'
  })
  page.initCopilotRecorder()

  // 1. Touch start
  page.startCopilotRecord({ type: 'touchstart' })
  assert.equal(page.data.copilotRecording, true)

  // 2. Cancel gesture (slide away and release)
  page.cancelCopilotRecord({ type: 'touchcancel' })
  assert.equal(page.data.copilotRecordCancelling, true)
  assert.ok(page._lastTouchEndTime > 0)

  // 3. Synthetic tap arrives 10ms later
  toasts.length = 0
  page.toggleVoiceMode({ type: 'tap' })
  // Must be blocked by debounce
  assert.equal(toasts.length, 0, 'No toast emitted on debounced tap')

  // 4. Asynchronous recorder stop callback finally delivers audio
  mockRecorder.triggerStop({ duration: 2500, tempFilePath: 'tmp/race_audio.mp3' })

  // Audio MUST be discarded due to cancelling flag
  assert.equal(uploads.length, 0, 'Zero uploads allowed from cancelled race session')
  assert.equal(page.data.copilotRecording, false, 'Recording state reset to false')
  assert.equal(page.data.copilotRecordCancelling, false, 'Cancelling flag safely cleared')
  assert.equal(getActiveTimerCount(), 0, 'Zero lingering timers')
})

test('[CHALLENGER-RACE-02] Rapid 100-cycle randomized stress harness (start, cancel, stop, synthetic tap)', async () => {
  clearAllActiveTimers()
  const mockRecorder = createMockRecorder()
  let uploadsCount = 0
  const { definition } = loadDiningPageWithHarness({}, {
    getRecorderManager() { return mockRecorder },
    uploadFile(u) {
      uploadsCount++
      if (u.success) u.success({ data: JSON.stringify({ parsedText: '测试' }) })
    }
  })
  const page = createPageInstance(definition, {
    copilotVisible: true,
    sessionId: 'sess_race_100'
  })
  page.initCopilotRecorder()

  let expectedUploads = 0

  for (let cycle = 1; cycle <= 100; cycle++) {
    const r = cycle % 5
    if (r === 0) {
      // Normal valid session: start -> stop -> triggerStop -> synthetic tap rejected
      page.startCopilotRecord({ type: 'touchstart' })
      page.stopCopilotRecord({ type: 'touchend' })
      mockRecorder.triggerStop({ duration: 1500, tempFilePath: `tmp/c_${cycle}.mp3` })
      expectedUploads++

      // Synthetic tap immediately after touch release
      page.toggleVoiceMode({ type: 'tap' })
      assert.equal(page.data.copilotRecording, false, `Cycle ${cycle}: tap must not restart recording`)
    } else if (r === 1) {
      // Ultra-short tap: start -> stop -> triggerStop with 30ms -> synthetic tap rejected
      page.startCopilotRecord({ type: 'touchstart' })
      page.stopCopilotRecord({ type: 'touchend' })
      mockRecorder.triggerStop({ duration: 30, tempFilePath: `tmp/c_${cycle}.mp3` })
      page.toggleVoiceMode({ type: 'tap' })
      assert.equal(page.data.copilotRecording, false, `Cycle ${cycle}: tap must not restart recording`)
    } else if (r === 2) {
      // Cancelled session: start -> cancel -> synthetic tap -> triggerStop with 2000ms
      page.startCopilotRecord({ type: 'touchstart' })
      page.cancelCopilotRecord({ type: 'touchcancel' })
      page.toggleVoiceMode({ type: 'tap' })
      mockRecorder.triggerStop({ duration: 2000, tempFilePath: `tmp/c_${cycle}.mp3` })
      assert.equal(page.data.copilotRecording, false, `Cycle ${cycle}: cancel must end in false`)
    } else if (r === 3) {
      // Consecutive idle cancels
      page.cancelCopilotRecord()
      page.cancelCopilotRecord()
    } else {
      // Error recovery: start -> triggerError
      page.startCopilotRecord({ type: 'touchstart' })
      mockRecorder.triggerError({ errMsg: 'audio hardware glitch' })
    }

    // Invariant check at end of each cycle:
    assert.equal(page.data.copilotRecording, false, `Cycle ${cycle}: copilotRecording must be false`)
    assert.equal(page.data.copilotRecordCancelling, false, `Cycle ${cycle}: copilotRecordCancelling must be false`)
    assert.equal(page._copilotTimer, null, `Cycle ${cycle}: _copilotTimer must be null`)
  }

  await new Promise(r => setImmediate(r))

  assert.equal(uploadsCount, expectedUploads, `Uploads count must exactly equal expected count (${expectedUploads})`)
  assert.equal(getActiveTimerCount(), 0, 'Zero lingering timers across 100 randomized stress cycles')
  assert.equal(mockRecorder.getListenerCounts().onStop, 1, 'Listeners must not leak')
})
