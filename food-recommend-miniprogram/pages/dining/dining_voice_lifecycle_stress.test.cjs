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
  for (const [id, entry] of activeTimers.entries()) {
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

  const recorder = {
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
  return recorder
}

function loadDiningPageWithHarness(apiMock = {}, wxOverrides = {}) {
  const filename = path.join(__dirname, 'dining.js')
  const code = fs.readFileSync(filename, 'utf8')
  let definition

  const toasts = []
  const uploads = []
  const modals = []

  const wxMock = {
    toasts,
    uploads,
    modals,
    showToast(t) { toasts.push(t) },
    showLoading() {},
    hideLoading() {},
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
        u.success({ data: JSON.stringify({ code: 200, parsedText: '帮我倒水' }) })
      }
    },
    ...wxOverrides
  }

  const localRequire = (request) => {
    if (request === '../../utils/api') return apiMock
    if (request === '../../config') return { BASE_URL: 'http://127.0.0.1:8080' }
    if (request === '../../utils/customerIdentity') {
      return {
        resolveCustomerIdentity: async () => ({ openid: 'openid-stress-voice', unionid: '' }),
        getCustomerProfile: () => ({ name: '压力测试员', phone: '13900008888', dinerCount: 2 }),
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

  return { definition, wxMock, toasts, uploads, modals }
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
// SUITE 1: Ultra-short clicks (<50ms) and Duration Guard Adversarial Testing
// =========================================================================

test('[STRESS-VOICE-01] Ultra-short clicks (<50ms): duration guard blocks empty submissions', async () => {
  clearAllActiveTimers()
  const mockRecorder = createMockRecorder()
  const apiCalls = []
  const mockApi = {
    post: async (path, data) => {
      apiCalls.push({ path, data })
      return { reply: '收到' }
    }
  }

  const { definition, toasts, uploads } = loadDiningPageWithHarness(mockApi, {
    getRecorderManager() { return mockRecorder }
  })
  const page = createPageInstance(definition, {
    copilotVisible: true,
    sessionId: 'sess_ultra_short',
    tableNumber: 'A01',
    storeId: 1
  })

  // Initialize recorder
  page.initCopilotRecorder()
  assert.equal(mockRecorder.getListenerCounts().onStop, 1, 'onStop registered')

  // Case A: Ultra-short tap with duration = 30ms (<50ms)
  toasts.length = 0
  uploads.length = 0
  apiCalls.length = 0

  page.startCopilotRecord()
  assert.equal(page.data.copilotRecording, true, 'recording starts')
  assert.equal(mockRecorder.isStarted(), true, 'recorder.start called')

  // touchend arrives 30ms later
  page.stopCopilotRecord()
  mockRecorder.triggerStop({ duration: 30, tempFilePath: 'tmp/ultra_short_30ms.mp3' })

  // Assertions: duration guard must intercept
  const shortToast = toasts.find(t => t.title && t.title.includes('说话时间太短'))
  assert.ok(shortToast, 'Must display "说话时间太短" toast for 30ms duration')
  assert.equal(uploads.length, 0, 'Must NOT upload audio file for <50ms tap')
  assert.equal(apiCalls.length, 0, 'Must NOT dispatch copilot chat message')
  assert.equal(page.data.copilotRecording, false, 'copilotRecording resets to false')
  assert.equal(page.data.copilotRecordDuration, 0, 'copilotRecordDuration resets to 0')
  assert.equal(page._copilotTimer, null, 'Interval timer must be cleared')

  // Case B: Boundary durations [0ms, 15ms, 49ms, 50ms, 200ms, 799ms] vs [800ms, 1500ms]
  const blockedDurations = [0, 15, 49, 50, 100, 350, 799]
  for (const dur of blockedDurations) {
    toasts.length = 0
    uploads.length = 0
    apiCalls.length = 0

    page.startCopilotRecord()
    page.stopCopilotRecord()
    mockRecorder.triggerStop({ duration: dur, tempFilePath: `tmp/test_${dur}ms.mp3` })

    assert.ok(
      toasts.some(t => t.title && t.title.includes('说话时间太短')),
      `Duration ${dur}ms must be blocked by duration guard`
    )
    assert.equal(uploads.length, 0, `Duration ${dur}ms must not trigger upload`)
    assert.equal(apiCalls.length, 0, `Duration ${dur}ms must not trigger API call`)
    assert.equal(page.data.copilotRecording, false)
  }

  // Case C: Legitimate duration >= 800ms passes duration guard
  toasts.length = 0
  uploads.length = 0
  apiCalls.length = 0

  page.startCopilotRecord()
  page.stopCopilotRecord()
  mockRecorder.triggerStop({ duration: 850, tempFilePath: 'tmp/valid_850ms.mp3' })

  assert.equal(uploads.length, 1, 'Valid duration (850ms) triggers uploadFile')
  assert.equal(uploads[0].filePath, 'tmp/valid_850ms.mp3')
  await new Promise(r => setImmediate(r))
  assert.ok(apiCalls.some(c => c.path === '/customer/copilot/chat'), 'Chat message dispatched')
})

test('[STRESS-VOICE-02] Burst tapping (<50ms x 20 rapid clicks) does not crash or leave dirty state', async () => {
  clearAllActiveTimers()
  const mockRecorder = createMockRecorder()
  const { definition, toasts, uploads } = loadDiningPageWithHarness({}, {
    getRecorderManager() { return mockRecorder }
  })
  const page = createPageInstance(definition, {
    copilotVisible: true,
    sessionId: 'sess_burst'
  })
  page.initCopilotRecorder()

  // Simulate 20 rapid taps (<50ms intervals)
  for (let i = 0; i < 20; i++) {
    page.startCopilotRecord()
    assert.equal(page.data.copilotRecording, true)
    page.stopCopilotRecord()
    mockRecorder.triggerStop({ duration: 25, tempFilePath: `tmp/burst_${i}.mp3` })
  }

  assert.equal(page.data.copilotRecording, false, 'Final state must not be recording')
  assert.equal(page.data.copilotRecordDuration, 0, 'Final duration must be 0')
  assert.equal(page._copilotTimer, null, 'Timer must be null')
  assert.equal(uploads.length, 0, 'Zero uploads from burst of 20 ultra-short taps')
  assert.equal(getActiveTimerCount(), 0, 'Zero active lingering timers')
})

// =========================================================================
// SUITE 2: Cancel Recording Lifecycle (touchcancel / cancelCopilotRecord)
// =========================================================================

test('[STRESS-VOICE-03] Cancel recording: audio discarded, copilotRecording resets to false', async () => {
  clearAllActiveTimers()
  const mockRecorder = createMockRecorder()
  const apiCalls = []
  const mockApi = {
    post: async (path, data) => {
      apiCalls.push({ path, data })
      return { reply: '收到' }
    }
  }

  const { definition, toasts, uploads } = loadDiningPageWithHarness(mockApi, {
    getRecorderManager() { return mockRecorder }
  })
  const page = createPageInstance(definition, {
    copilotVisible: true,
    sessionId: 'sess_cancel_test'
  })
  page.initCopilotRecorder()

  // Normal cancellation mid-recording
  toasts.length = 0
  uploads.length = 0
  apiCalls.length = 0

  page.startCopilotRecord()
  assert.equal(page.data.copilotRecording, true)
  assert.equal(page.data.copilotRecordCancelling, false)

  // Trigger touchcancel during active recording
  page.cancelCopilotRecord()
  assert.equal(page.data.copilotRecordCancelling, true, 'Cancelling flag set to true')

  // When recorder stops asynchronously with valid duration audio
  mockRecorder.triggerStop({ duration: 3200, tempFilePath: 'tmp/cancelled_audio.mp3' })

  // Audio MUST be discarded
  assert.equal(uploads.length, 0, 'Cancelled audio must NOT be uploaded')
  assert.equal(apiCalls.length, 0, 'Cancelled audio must NOT dispatch copilot message')
  assert.equal(page.data.copilotRecording, false, 'copilotRecording reset to false')
  assert.equal(page.data.copilotRecordCancelling, false, 'copilotRecordCancelling reset to false')
  assert.equal(page.data.copilotRecordDuration, 0, 'copilotRecordDuration reset to 0')
  assert.equal(page._copilotTimer, null, 'Timer cleaned up')
  assert.ok(toasts.some(t => t.title === '已取消录音'), 'Displays "已取消录音" toast')
  assert.equal(getActiveTimerCount(), 0, 'Zero lingering timers')
})

test('[ADVERSARIAL-FINDING-01] Idle cancel vulnerability: calling cancelCopilotRecord when not recording leaves copilotRecordCancelling: true', () => {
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

  // Challenge: Call cancelCopilotRecord when idle
  assert.equal(page.data.copilotRecording, false, 'Precondition: idle')
  page.cancelCopilotRecord()

  // In dining.js, cancelCopilotRecord checks if (!this.data.copilotRecording) return.
  // It no longer leaves copilotRecordCancelling: true when idle.
  assert.equal(
    page.data.copilotRecordCancelling,
    false,
    'Vulnerability resolved: copilotRecordCancelling remains false when idle cancel is called'
  )

  // Recovery verification:
  // Fortunately, when a user subsequently starts a recording, doStartCopilotRecord heals the flag:
  page.startCopilotRecord()
  assert.equal(page.data.copilotRecordCancelling, false, 'doStartCopilotRecord resets the lingering flag to false')
  page.stopCopilotRecord()
  mockRecorder.triggerStop({ duration: 40 })
  assert.equal(getActiveTimerCount(), 0)
})

test('[STRESS-VOICE-04] Recorder onError event triggers clean teardown and error toast', async () => {
  clearAllActiveTimers()
  const mockRecorder = createMockRecorder()
  const { definition, toasts } = loadDiningPageWithHarness({}, {
    getRecorderManager() { return mockRecorder }
  })
  const page = createPageInstance(definition, { copilotVisible: true })
  page.initCopilotRecorder()

  page.startCopilotRecord()
  assert.equal(page.data.copilotRecording, true)

  // Trigger hardware error
  mockRecorder.triggerError({ errMsg: 'recorder:fail system error' })

  assert.equal(page.data.copilotRecording, false, 'Recording reset after error')
  assert.equal(page.data.copilotRecordDuration, 0)
  assert.equal(page._copilotTimer, null)
  assert.ok(toasts.some(t => t.title && t.title.includes('录音未成功')), 'Displays error toast')
  assert.equal(getActiveTimerCount(), 0, 'Zero lingering timers')
})

// =========================================================================
// SUITE 3: 100 Consecutive Recording Sessions (Memory Leaks & Lingering Timers)
// =========================================================================

test('[STRESS-VOICE-05] 100 consecutive recording sessions without memory leaks or lingering timers', async () => {
  clearAllActiveTimers()
  const mockRecorder = createMockRecorder()
  const apiCalls = []
  const mockApi = {
    post: async (path, data) => {
      apiCalls.push({ path, data })
      return { reply: '回复' }
    }
  }

  const { definition, toasts, uploads } = loadDiningPageWithHarness(mockApi, {
    getRecorderManager() { return mockRecorder }
  })
  const page = createPageInstance(definition, {
    copilotVisible: true,
    sessionId: 'sess_100_stress',
    tableNumber: 'A02',
    storeId: 1
  })

  // Start with fresh recorder
  page.initCopilotRecorder()
  const initialListeners = mockRecorder.getListenerCounts()
  assert.equal(initialListeners.onStop, 1, 'Initially exactly 1 onStop listener')
  assert.equal(initialListeners.onError, 1, 'Initially exactly 1 onError listener')

  let normalCount = 0
  let shortCount = 0
  let cancelCount = 0
  let errorCount = 0

  // Execute 100 mixed sessions
  for (let session = 1; session <= 100; session++) {
    const cycleType = session % 4

    switch (cycleType) {
      case 0: {
        // Normal recording (>800ms)
        page.startCopilotRecord()
        assert.equal(page.data.copilotRecording, true, `Session ${session} should start recording`)
        page.stopCopilotRecord()
        mockRecorder.triggerStop({ duration: 1500, tempFilePath: `tmp/sess_${session}.mp3` })
        normalCount++
        break
      }
      case 1: {
        // Ultra-short click (<50ms)
        page.startCopilotRecord()
        assert.equal(page.data.copilotRecording, true, `Session ${session} should start recording`)
        page.stopCopilotRecord()
        mockRecorder.triggerStop({ duration: 40, tempFilePath: `tmp/short_${session}.mp3` })
        shortCount++
        break
      }
      case 2: {
        // Cancelled recording
        page.startCopilotRecord()
        assert.equal(page.data.copilotRecording, true, `Session ${session} should start recording`)
        page.cancelCopilotRecord()
        mockRecorder.triggerStop({ duration: 2000, tempFilePath: `tmp/cancel_${session}.mp3` })
        cancelCount++
        break
      }
      case 3: {
        // Hardware error interruption
        page.startCopilotRecord()
        assert.equal(page.data.copilotRecording, true, `Session ${session} should start recording`)
        mockRecorder.triggerError({ errMsg: 'hardware timeout' })
        errorCount++
        break
      }
    }

    // Invariant check after each session:
    assert.equal(page.data.copilotRecording, false, `Session ${session}: recording must reset to false`)
    assert.equal(page.data.copilotRecordCancelling, false, `Session ${session}: cancelling flag must be false`)
    assert.equal(page.data.copilotRecordDuration, 0, `Session ${session}: duration must be 0`)
    assert.equal(page._copilotTimer, null, `Session ${session}: _copilotTimer must be null`)
  }

  // Allow async tasks to settle
  await new Promise(r => setImmediate(r))

  // Verification 1: Session counts
  assert.equal(normalCount, 25, '25 normal sessions completed')
  assert.equal(shortCount, 25, '25 ultra-short sessions completed')
  assert.equal(cancelCount, 25, '25 cancelled sessions completed')
  assert.equal(errorCount, 25, '25 error sessions completed')

  // Verification 2: Upload counts must match EXACTLY normalCount (25)
  // Ultra-short, cancel, and error must NEVER upload!
  assert.equal(uploads.length, 25, 'Exactly 25 audio uploads out of 100 sessions')

  // Verification 3: Leaked timers check
  assert.equal(getActiveTimerCount(), 0, 'CRITICAL: zero lingering interval timers in tracking map')
  assert.equal(page._copilotTimer, null, 'CRITICAL: page._copilotTimer is null')

  // Verification 4: Listener leak check
  // startCopilotRecord() must NOT accumulate duplicate listeners on mockRecorder
  const finalListeners = mockRecorder.getListenerCounts()
  assert.equal(finalListeners.onStop, 1, 'onStop listeners must not leak across 100 sessions')
  assert.equal(finalListeners.onError, 1, 'onError listeners must not leak across 100 sessions')
})

// =========================================================================
// SUITE 4: toggleVoiceMode() Backward Compatibility & Concurrency
// =========================================================================

test('[STRESS-VOICE-06] toggleVoiceMode() backward compatibility with legacy test assertions', () => {
  clearAllActiveTimers()
  const mockRecorder = createMockRecorder()
  const { definition, toasts } = loadDiningPageWithHarness({}, {
    getRecorderManager() { return mockRecorder }
  })
  const page = createPageInstance(definition, {
    copilotVisible: true,
    copilotRecording: false
  })
  page.initCopilotRecorder()

  // Test 1: Tap when idle
  toasts.length = 0
  page.toggleVoiceMode()

  // Must show toast containing /语音录入/
  assert.ok(toasts.length > 0, 'Toast emitted')
  const lastToast = toasts[toasts.length - 1]
  assert.match(lastToast.title, /语音录入/, 'toggleVoiceMode toast matches /语音录入/')
  assert.equal(lastToast.title, '语音录入已就绪，请对我说', 'Exact legacy toast text')
  assert.equal(page.data.copilotRecording, true, 'Transitions from idle to recording')

  // Test 2: Tap when recording
  toasts.length = 0
  page.toggleVoiceMode()
  assert.match(toasts[toasts.length - 1].title, /语音录入/, 'Toast emitted on stop')
  // Recorder stop is triggered
  mockRecorder.triggerStop({ duration: 1200, tempFilePath: 'tmp/toggle.mp3' })
  assert.equal(page.data.copilotRecording, false, 'Transitions from recording to idle')
  assert.equal(page._copilotTimer, null, 'Timer cleaned up')
})

test('[STRESS-VOICE-07] toggleVoiceMode() 50 rapid alternating invocations stress test', () => {
  clearAllActiveTimers()
  const mockRecorder = createMockRecorder()
  const { definition } = loadDiningPageWithHarness({}, {
    getRecorderManager() { return mockRecorder }
  })
  const page = createPageInstance(definition, {
    copilotVisible: true,
    copilotRecording: false
  })
  page.initCopilotRecorder()

  for (let i = 1; i <= 50; i++) {
    page.toggleVoiceMode()
    if (i % 2 === 1) {
      assert.equal(page.data.copilotRecording, true, `Step ${i}: odd toggle should start recording`)
    } else {
      mockRecorder.triggerStop({ duration: 900, tempFilePath: 'tmp/rapid.mp3' })
      assert.equal(page.data.copilotRecording, false, `Step ${i}: even toggle should stop recording`)
    }
  }

  assert.equal(page.data.copilotRecording, false, 'Final state after 50 toggles must be idle')
  assert.equal(page._copilotTimer, null, 'Timer must be null')
  assert.equal(getActiveTimerCount(), 0, 'Zero lingering timers')
})

test('[STRESS-VOICE-08] onUnload cleans up active recording, stops recorder and clears timer', () => {
  clearAllActiveTimers()
  const mockRecorder = createMockRecorder()
  const { definition } = loadDiningPageWithHarness({}, {
    getRecorderManager() { return mockRecorder }
  })
  const page = createPageInstance(definition, {
    copilotVisible: true,
    sessionId: 'sess_unload'
  })
  page.initCopilotRecorder()

  // Start recording
  page.startCopilotRecord()
  assert.equal(page.data.copilotRecording, true)
  assert.notEqual(page._copilotTimer, null)
  assert.equal(getActiveTimerCount(), 1)

  // Unload page mid-recording
  page.onUnload()

  assert.equal(page._copilotTimer, null, 'onUnload clears _copilotTimer')
  assert.equal(page.copilotRecorder, null, 'onUnload dereferences copilotRecorder')
  assert.equal(mockRecorder.isStopped(), true, 'copilotRecorder.stop called on unload')
  assert.equal(getActiveTimerCount(), 0, 'onUnload leaves 0 lingering timers')
})

test('[STRESS-VOICE-09] Audio upload error triggers toast without dispatching unsolicited command', async () => {
  clearAllActiveTimers()
  const mockRecorder = createMockRecorder()
  const apiCalls = []
  const mockApi = {
    post: async (path, data) => {
      apiCalls.push({ path, data })
      return { reply: '正在为您呼叫倒水服务' }
    }
  }

  const { definition, toasts, uploads } = loadDiningPageWithHarness(mockApi, {
    getRecorderManager() { return mockRecorder },
    uploadFile(u) {
      uploads.push(u)
      // Simulate network disconnection or server 500
      if (u.fail) {
        u.fail(new Error('Connection reset by peer'))
      }
    }
  })
  const page = createPageInstance(definition, {
    copilotVisible: true,
    sessionId: 'sess_fallback_voice'
  })
  page.initCopilotRecorder()

  page.startCopilotRecord()
  page.stopCopilotRecord()
  mockRecorder.triggerStop({ duration: 2500, tempFilePath: 'tmp/net_err.mp3' })

  await new Promise(r => setImmediate(r))

  assert.ok(
    toasts.some(t => t.title && t.title.includes('语音识别失败')),
    'Upload error must trigger "语音识别失败，请重试" toast'
  )
  assert.equal(
    apiCalls.length,
    0,
    'Must NOT dispatch unsolicited copilot chat message when upload fails'
  )
  assert.equal(
    page.data.copilotMessages && page.data.copilotMessages.some(m => m.content === '帮我倒水'),
    false,
    'Must NOT append "帮我倒水" to copilotMessages'
  )
  assert.equal(page.data.copilotInput, '', 'copilotInput cleared after dispatch')
  assert.equal(page.data.copilotRecording, false, 'Recording state idle')
  assert.equal(getActiveTimerCount(), 0, 'Zero lingering timers')
})
