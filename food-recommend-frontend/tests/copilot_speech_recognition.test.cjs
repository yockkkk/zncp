/**
 * Empirical Challenger Test: Web Speech Recognition Fallback & Lifecycle Tester
 * Tests WaiterCopilotDrawer.vue & OwnerCopilotDrawer.vue
 */

const fs = require('fs')
const path = require('path')
const vm = require('vm')
const sfc = require('@vue/compiler-sfc')
const esbuild = require('esbuild')
const vue = require('vue')

let totalTests = 0
let passedTests = 0
const failures = []

function assert(condition, message) {
  totalTests++
  if (condition) {
    passedTests++
    console.log(`  ✓ ${message}`)
  } else {
    failures.push(message)
    console.error(`  ✗ FAIL: ${message}`)
  }
}

function compileComponent(relPath, id) {
  const fullPath = path.resolve(__dirname, '..', relPath)
  const source = fs.readFileSync(fullPath, 'utf8')
  const parsed = sfc.parse(source)
  const compiled = sfc.compileScript(parsed.descriptor, { id })
  const transformed = esbuild.transformSync(compiled.content, { format: 'cjs' })
  return transformed.code
}

function createMockSpeechRecognition() {
  return class MockSpeechRecognition {
    constructor() {
      this.lang = ''
      this.continuous = false
      this.interimResults = false
      this.maxAlternatives = 0
      this.onstart = null
      this.onresult = null
      this.onerror = null
      this.onend = null
      this.started = false
      this.stopped = false
      this.aborted = false
      MockSpeechRecognition.latestInstance = this
    }

    start() {
      if (this.started) {
        throw new Error(
          "DOMException: Failed to execute 'start' on 'SpeechRecognition': recognition has already started."
        )
      }
      this.started = true
      if (typeof this.onstart === 'function') {
        this.onstart()
      }
    }

    stop() {
      this.stopped = true
      if (typeof this.onend === 'function') {
        this.onend()
      }
    }

    abort() {
      this.aborted = true
    }
  }
}

function instantiateComponent(code, options = {}) {
  const messagesLog = []
  const notificationsLog = []
  const apiCallsLog = []
  const unmountHooks = []

  const customVue = {
    ...vue,
    onMounted: (fn) => {
      if (typeof fn === 'function') fn()
    },
    onUnmounted: (fn) => {
      if (typeof fn === 'function') unmountHooks.push(fn)
    }
  }

  const customRequire = (reqId) => {
    if (reqId === 'vue') return customVue
    if (reqId === 'vue-router') {
      return {
        useRouter: () => ({
          push: () => {}
        })
      }
    }
    if (reqId === 'element-plus') {
      return {
        ElMessage: {
          warning: (msg) => messagesLog.push({ type: 'warning', msg }),
          info: (msg) => messagesLog.push({ type: 'info', msg }),
          error: (msg) => messagesLog.push({ type: 'error', msg }),
          success: (msg) => messagesLog.push({ type: 'success', msg })
        },
        ElNotification: (opts) => notificationsLog.push(opts)
      }
    }
    if (reqId === '@element-plus/icons-vue') {
      return {}
    }
    if (reqId.endsWith('auth')) {
      return {
        useAuthStore: () => ({
          user: { id: 1, storeId: 1 },
          token: 'mock-token'
        })
      }
    }
    if (reqId.endsWith('api')) {
      return {
        sendWaiterCopilotCommand: async (params) => {
          apiCallsLog.push({ endpoint: 'sendWaiterCopilotCommand', params })
          return { data: { reply: '指令已执行', executed: true } }
        },
        sendOwnerCopilotChat: async (params) => {
          apiCallsLog.push({ endpoint: 'sendOwnerCopilotChat', params })
          return { data: { narrative: '分析已完成' } }
        }
      }
    }
    return require(reqId)
  }

  const sandbox = {
    require: customRequire,
    console: {
      log: () => {},
      warn: () => {},
      error: () => {}
    },
    module: { exports: {} },
    exports: {},
    window: options.window,
    setInterval: () => 1,
    clearInterval: () => {},
    setTimeout: () => 1,
    clearTimeout: () => {}
  }

  const ctx = vm.createContext(sandbox)
  vm.runInContext(code, ctx)
  const comp = ctx.module.exports.default || ctx.exports.default
  const instance = comp.setup({}, { expose: () => {} })

  return {
    instance,
    messagesLog,
    notificationsLog,
    apiCallsLog,
    unmountHooks,
    runUnmount: () => {
      unmountHooks.forEach((fn) => fn())
    }
  }
}

async function runTests() {
  console.log('--- STARTING EMPIRICAL SPEECH RECOGNITION CHALLENGER TESTS ---')

  const waiterCode = compileComponent(
    'src/components/copilot/WaiterCopilotDrawer.vue',
    'waiter-test'
  )
  const ownerCode = compileComponent('src/components/copilot/OwnerCopilotDrawer.vue', 'owner-test')

  // =========================================================================
  // SUITE 1: Speech Recognition Availability Detection (getSpeechRecognitionClass)
  // =========================================================================
  console.log('\n[Suite 1: Availability Detection]')

  // 1.1 SSR Environment (window undefined)
  {
    const { instance: waiterInst } = instantiateComponent(waiterCode, {
      window: undefined
    })
    const { instance: ownerInst } = instantiateComponent(ownerCode, {
      window: undefined
    })

    assert(
      waiterInst.getSpeechRecognitionClass() === null,
      'Waiter: getSpeechRecognitionClass() returns null when window is undefined'
    )
    assert(
      ownerInst.getSpeechRecognitionClass() === null,
      'Owner: getSpeechRecognitionClass() returns null when window is undefined'
    )
  }

  // 1.2 Window exists without SpeechRecognition (unsupported browser, e.g. Firefox)
  {
    const mockWin = { location: { protocol: 'http:', host: 'localhost' } }
    const { instance: waiterInst } = instantiateComponent(waiterCode, {
      window: mockWin
    })
    const { instance: ownerInst } = instantiateComponent(ownerCode, {
      window: mockWin
    })

    assert(
      waiterInst.getSpeechRecognitionClass() === null,
      'Waiter: getSpeechRecognitionClass() returns null when SpeechRecognition undefined'
    )
    assert(
      ownerInst.getSpeechRecognitionClass() === null,
      'Owner: getSpeechRecognitionClass() returns null when SpeechRecognition undefined'
    )
    assert(
      ownerInst.speechSupported.value === false,
      'Owner: speechSupported ref is false when SpeechRecognition undefined'
    )
  }

  // 1.3 Standard window.SpeechRecognition exists
  {
    const MockClass = createMockSpeechRecognition()
    const mockWin = {
      SpeechRecognition: MockClass,
      location: { protocol: 'http:', host: 'localhost' }
    }
    const { instance: waiterInst } = instantiateComponent(waiterCode, {
      window: mockWin
    })
    const { instance: ownerInst } = instantiateComponent(ownerCode, {
      window: mockWin
    })

    assert(
      waiterInst.getSpeechRecognitionClass() === MockClass,
      'Waiter: getSpeechRecognitionClass() detects standard window.SpeechRecognition'
    )
    assert(
      ownerInst.getSpeechRecognitionClass() === MockClass,
      'Owner: getSpeechRecognitionClass() detects standard window.SpeechRecognition'
    )
    assert(
      ownerInst.speechSupported.value === true,
      'Owner: speechSupported ref is true when standard SpeechRecognition detected'
    )
  }

  // 1.4 WebKit prefixed window.webkitSpeechRecognition exists
  {
    const MockClass = createMockSpeechRecognition()
    const mockWin = {
      webkitSpeechRecognition: MockClass,
      location: { protocol: 'http:', host: 'localhost' }
    }
    const { instance: waiterInst } = instantiateComponent(waiterCode, {
      window: mockWin
    })
    const { instance: ownerInst } = instantiateComponent(ownerCode, {
      window: mockWin
    })

    assert(
      waiterInst.getSpeechRecognitionClass() === MockClass,
      'Waiter: getSpeechRecognitionClass() detects prefixed window.webkitSpeechRecognition'
    )
    assert(
      ownerInst.getSpeechRecognitionClass() === MockClass,
      'Owner: getSpeechRecognitionClass() detects prefixed window.webkitSpeechRecognition'
    )
    assert(
      ownerInst.speechSupported.value === true,
      'Owner: speechSupported ref is true when webkitSpeechRecognition detected'
    )
  }

  // =========================================================================
  // SUITE 2: Fallback Handling When SpeechRecognition is Undefined
  // =========================================================================
  console.log('\n[Suite 2: Fallback Handling when SpeechRecognition Undefined]')

  // 2.1 WaiterCopilotDrawer fallback
  {
    const mockWin = { location: { protocol: 'http:', host: 'localhost' } }
    const { instance, messagesLog } = instantiateComponent(waiterCode, {
      window: mockWin
    })

    let crashed = false
    try {
      instance.toggleSpeechRecognition()
    } catch (_err) {
      crashed = true
    }

    assert(!crashed, 'Waiter: toggleSpeechRecognition does not crash when unsupported')
    assert(
      instance.isListening.value === false,
      'Waiter: isListening remains false when unsupported'
    )
    const warning = messagesLog.find((m) => m.type === 'warning')
    assert(
      warning &&
        warning.msg.includes('当前浏览器暂不支持语音识别功能') &&
        warning.msg.includes('Chrome') &&
        warning.msg.includes('Edge'),
      `Waiter: ElMessage.warning triggered with browser recommendation (${warning?.msg})`
    )
  }

  // 2.2 OwnerCopilotDrawer fallback
  {
    const mockWin = { location: { protocol: 'http:', host: 'localhost' } }
    const { instance, messagesLog } = instantiateComponent(ownerCode, {
      window: mockWin
    })

    let crashed = false
    try {
      instance.toggleSpeechRecognition()
    } catch (_err) {
      crashed = true
    }

    assert(!crashed, 'Owner: toggleSpeechRecognition does not crash when unsupported')
    assert(
      instance.isListening.value === false,
      'Owner: isListening remains false when unsupported'
    )
    const warning = messagesLog.find((m) => m.type === 'warning')
    assert(
      warning &&
        warning.msg.includes('当前浏览器暂不支持 Web Speech API 语音识别') &&
        warning.msg.includes('Chrome') &&
        warning.msg.includes('Edge'),
      `Owner: ElMessage.warning triggered with browser recommendation (${warning?.msg})`
    )
  }

  // 2.3 Exception safety during recognition.start()
  {
    class ThrowingSpeechRecognition {
      start() {
        throw new Error('NotAllowedError: Permission denied')
      }
    }
    const mockWin = {
      SpeechRecognition: ThrowingSpeechRecognition,
      location: { protocol: 'http:', host: 'localhost' }
    }
    const { instance: waiterInst, messagesLog: waiterLogs } = instantiateComponent(waiterCode, {
      window: mockWin
    })
    const { instance: ownerInst, messagesLog: ownerLogs } = instantiateComponent(ownerCode, {
      window: mockWin
    })

    let waiterCrashed = false
    try {
      waiterInst.toggleSpeechRecognition()
    } catch (_err) {
      waiterCrashed = true
    }
    assert(
      !waiterCrashed && waiterInst.isListening.value === false,
      'Waiter: Catches constructor/start exception gracefully and resets isListening to false'
    )
    assert(
      waiterLogs.some((m) => m.type === 'error' && m.msg.includes('启动语音识别失败')),
      'Waiter: Emits error message toast when recognition.start() throws'
    )

    let ownerCrashed = false
    try {
      ownerInst.toggleSpeechRecognition()
    } catch (_err) {
      ownerCrashed = true
    }
    assert(
      !ownerCrashed && ownerInst.isListening.value === false,
      'Owner: Catches constructor/start exception gracefully and resets isListening to false'
    )
    assert(
      ownerLogs.some((m) => m.type === 'warning' && m.msg.includes('启动语音识别失败')),
      'Owner: Emits warning toast when recognition.start() throws'
    )
  }

  // =========================================================================
  // SUITE 3: Recognition Lifecycle — WaiterCopilotDrawer
  // =========================================================================
  console.log('\n[Suite 3: Recognition Lifecycle — WaiterCopilotDrawer]')

  {
    const MockClass = createMockSpeechRecognition()
    const mockWin = {
      SpeechRecognition: MockClass,
      location: { protocol: 'http:', host: 'localhost' }
    }
    const { instance, messagesLog, apiCallsLog, runUnmount } = instantiateComponent(waiterCode, {
      window: mockWin
    })

    // 3.1 Start and configuration
    instance.toggleSpeechRecognition()
    const rec = MockClass.latestInstance
    assert(rec !== null, 'Waiter: Instantiates SpeechRecognition instance')
    assert(rec.lang === 'zh-CN', 'Waiter: SpeechRecognition lang configured to zh-CN')
    assert(rec.continuous === false, 'Waiter: continuous configured to false')
    assert(rec.interimResults === false, 'Waiter: interimResults configured to false')
    assert(rec.maxAlternatives === 1, 'Waiter: maxAlternatives configured to 1')
    assert(instance.isListening.value === true, 'Waiter: onstart sets isListening to true')

    // 3.2 onresult valid voice transcript
    rec.onresult({
      results: [[{ transcript: '催一下3号桌所有未上菜品' }]]
    })
    assert(
      apiCallsLog.some(
        (call) =>
          call.endpoint === 'sendWaiterCopilotCommand' &&
          call.params.command === '催一下3号桌所有未上菜品' &&
          call.params.voiceMode === true
      ),
      'Waiter: onresult extracts transcript and auto-dispatches sendWaiterCopilotCommand with voiceMode=true'
    )

    // Concurrency guard test: while API is pending, loading is true, toggle is guarded
    assert(
      instance.loading.value === true,
      'Waiter: loading is true immediately after voice command dispatch'
    )
    instance.toggleSpeechRecognition()
    assert(
      instance.isListening.value === false,
      'Waiter: toggleSpeechRecognition safely ignored while loading is true'
    )

    // Await async API completion
    await new Promise((resolve) => setImmediate(resolve))
    assert(instance.loading.value === false, 'Waiter: loading reset to false after API completes')

    // 3.3 onresult boundary handling (empty array, whitespace transcript)
    const initialCallCount = apiCallsLog.length
    rec.onresult({ results: [] })
    rec.onresult({ results: [[]] })
    rec.onresult({ results: [[{ transcript: '   ' }]] })
    assert(
      apiCallsLog.length === initialCallCount,
      'Waiter: onresult gracefully ignores empty or whitespace results without dispatching empty commands'
    )

    // 3.4 onerror: no-speech
    rec.onerror({ error: 'no-speech' })
    assert(
      instance.isListening.value === false,
      'Waiter: onerror(no-speech) resets isListening to false'
    )
    assert(
      messagesLog.some((m) => m.type === 'info' && m.msg.includes('未检测到语音输入')),
      'Waiter: onerror(no-speech) shows friendly info message'
    )

    // 3.5 onerror: not-allowed
    instance.toggleSpeechRecognition()
    rec.onerror({ error: 'not-allowed' })
    assert(
      instance.isListening.value === false,
      'Waiter: onerror(not-allowed) resets isListening to false'
    )
    assert(
      messagesLog.some((m) => m.type === 'warning' && m.msg.includes('麦克风权限未开启')),
      'Waiter: onerror(not-allowed) prompts user to grant microphone permissions'
    )

    // 3.6 onerror: network
    instance.toggleSpeechRecognition()
    rec.onerror({ error: 'network' })
    assert(
      instance.isListening.value === false,
      'Waiter: onerror(network) resets isListening to false'
    )
    assert(
      messagesLog.some(
        (m) => m.type === 'error' && (m.msg.includes('连接异常') || m.msg.includes('语音识别服务'))
      ),
      'Waiter: onerror(network) reports connection error'
    )

    // 3.7 onerror: aborted (user cancel, should not show annoying toast)
    instance.toggleSpeechRecognition()
    const logLenBeforeAborted = messagesLog.length
    rec.onerror({ error: 'aborted' })
    assert(
      instance.isListening.value === false,
      'Waiter: onerror(aborted) resets isListening to false'
    )
    assert(
      messagesLog.length === logLenBeforeAborted,
      'Waiter: onerror(aborted) suppresses error toast on user-initiated abort'
    )

    // 3.8 onend
    instance.toggleSpeechRecognition()
    assert(instance.isListening.value === true, 'Waiter: isListening re-engaged')
    rec.onend()
    assert(instance.isListening.value === false, 'Waiter: onend resets isListening to false')

    // 3.9 Toggle while listening stops recognition
    instance.toggleSpeechRecognition()
    assert(instance.isListening.value === true, 'Waiter: listening started for toggle test')
    instance.toggleSpeechRecognition()
    assert(
      instance.isListening.value === false,
      'Waiter: toggleSpeechRecognition while listening stops recognition'
    )

    // 3.10 Drawer close watch triggers stop
    instance.drawerVisible.value = true
    await vue.nextTick()
    instance.toggleSpeechRecognition()
    assert(instance.isListening.value === true, 'Waiter: listening started for drawer watch')
    instance.drawerVisible.value = false
    await vue.nextTick()
    assert(
      instance.isListening.value === false,
      'Waiter: closing drawer (drawerVisible=false) automatically stops speech recognition'
    )

    // 3.11 Unmount cleanup
    instance.toggleSpeechRecognition()
    const activeRec = MockClass.latestInstance
    assert(activeRec.aborted === false, 'Waiter: recognition not yet aborted')
    runUnmount()
    assert(
      activeRec.aborted === true,
      'Waiter: onUnmounted cleans up and calls recognitionInstance.abort()'
    )
  }

  // =========================================================================
  // SUITE 4: Recognition Lifecycle — OwnerCopilotDrawer
  // =========================================================================
  console.log('\n[Suite 4: Recognition Lifecycle — OwnerCopilotDrawer]')

  {
    const MockClass = createMockSpeechRecognition()
    const mockWin = {
      webkitSpeechRecognition: MockClass,
      location: { protocol: 'http:', host: 'localhost' }
    }
    const { instance, messagesLog, notificationsLog, apiCallsLog, runUnmount } =
      instantiateComponent(ownerCode, { window: mockWin })

    // 4.1 Start and configuration
    instance.toggleSpeechRecognition()
    const rec = MockClass.latestInstance
    assert(rec !== null, 'Owner: Instantiates SpeechRecognition instance')
    assert(rec.lang === 'zh-CN', 'Owner: SpeechRecognition lang configured to zh-CN')
    assert(rec.continuous === false, 'Owner: continuous configured to false')
    assert(rec.interimResults === false, 'Owner: interimResults configured to false')
    assert(rec.maxAlternatives === 1, 'Owner: maxAlternatives configured to 1')
    assert(instance.isListening.value === true, 'Owner: onstart sets isListening to true')
    assert(
      notificationsLog.some((n) => n.title && n.title.includes('语音输入已启动')),
      'Owner: onstart shows notification informing user voice capture is active'
    )

    // 4.2 onresult valid voice transcript
    rec.onresult({
      results: [[{ transcript: '帮我统计这两天的销量高菜品' }]]
    })
    assert(instance.isListening.value === false, 'Owner: onresult resets isListening to false')
    assert(
      apiCallsLog.some(
        (call) =>
          call.endpoint === 'sendOwnerCopilotChat' &&
          call.params.message === '帮我统计这两天的销量高菜品' &&
          call.params.storeId === 1
      ),
      'Owner: onresult extracts transcript and auto-submits sendOwnerCopilotChat'
    )

    // Concurrency guard test: while API is pending, loading is true, toggle is guarded
    assert(
      instance.loading.value === true,
      'Owner: loading is true immediately after chat dispatch'
    )
    instance.toggleSpeechRecognition()
    assert(
      instance.isListening.value === false,
      'Owner: toggleSpeechRecognition safely ignored while loading is true'
    )

    // Await async API completion
    await new Promise((resolve) => setImmediate(resolve))
    assert(instance.loading.value === false, 'Owner: loading reset to false after API completes')

    // 4.3 onresult boundary handling
    const initialCallCount = apiCallsLog.length
    rec.onresult({ results: [] })
    rec.onresult({ results: [[]] })
    rec.onresult({ results: [[{ transcript: '   ' }]] })
    assert(
      apiCallsLog.length === initialCallCount,
      'Owner: onresult gracefully ignores empty or whitespace results'
    )

    // 4.4 onerror: no-speech
    instance.toggleSpeechRecognition()
    rec.onerror({ error: 'no-speech' })
    assert(
      instance.isListening.value === false,
      'Owner: onerror(no-speech) resets isListening to false'
    )
    assert(
      messagesLog.some((m) => m.type === 'warning' && m.msg.includes('未检测到语音输入')),
      'Owner: onerror(no-speech) shows friendly warning message'
    )

    // 4.5 onerror: not-allowed
    instance.toggleSpeechRecognition()
    rec.onerror({ error: 'not-allowed' })
    assert(
      instance.isListening.value === false,
      'Owner: onerror(not-allowed) resets isListening to false'
    )
    assert(
      messagesLog.some((m) => m.type === 'error' && m.msg.includes('麦克风权限被拒绝')),
      'Owner: onerror(not-allowed) displays error toast to guide user'
    )

    // 4.6 onerror: audio-capture
    instance.toggleSpeechRecognition()
    rec.onerror({ error: 'audio-capture' })
    assert(
      instance.isListening.value === false,
      'Owner: onerror(audio-capture) resets isListening to false'
    )
    assert(
      messagesLog.some((m) => m.type === 'error' && m.msg.includes('未找到可用麦克风硬件设备')),
      'Owner: onerror(audio-capture) reports missing hardware device'
    )

    // 4.7 onerror: aborted
    instance.toggleSpeechRecognition()
    const logLenBeforeAborted = messagesLog.length
    rec.onerror({ error: 'aborted' })
    assert(
      instance.isListening.value === false,
      'Owner: onerror(aborted) resets isListening to false'
    )
    assert(
      messagesLog.length === logLenBeforeAborted,
      'Owner: onerror(aborted) suppresses error toast on deliberate abort'
    )

    // 4.8 onend
    instance.toggleSpeechRecognition()
    assert(instance.isListening.value === true, 'Owner: isListening re-engaged')
    rec.onend()
    assert(instance.isListening.value === false, 'Owner: onend resets isListening to false')

    // 4.9 Toggle while listening
    instance.toggleSpeechRecognition()
    assert(instance.isListening.value === true, 'Owner: listening for toggle test')
    instance.toggleSpeechRecognition()
    assert(
      instance.isListening.value === false,
      'Owner: toggleSpeechRecognition while listening stops recognition'
    )

    // 4.10 Drawer close watch triggers stop
    instance.drawerVisible.value = true
    await vue.nextTick()
    instance.toggleSpeechRecognition()
    assert(instance.isListening.value === true, 'Owner: listening for drawer watch')
    instance.drawerVisible.value = false
    await vue.nextTick()
    assert(
      instance.isListening.value === false,
      'Owner: closing drawer (drawerVisible=false) automatically stops speech recognition'
    )

    // 4.11 Unmount cleanup
    instance.toggleSpeechRecognition()
    const activeRec = MockClass.latestInstance
    assert(activeRec.aborted === false, 'Owner: recognition not yet aborted')
    runUnmount()
    assert(activeRec.aborted === true, 'Owner: onUnmounted cleans up and calls recognition.abort()')
  }

  // =========================================================================
  // Summary & TAP Output
  // =========================================================================
  console.log('\n--- TEST SUMMARY ---')
  console.log(`1..${totalTests}`)
  console.log(`Total tests executed: ${totalTests}`)
  console.log(`Tests passed: ${passedTests}`)
  console.log(`Tests failed: ${failures.length}`)

  if (failures.length > 0) {
    console.error('\nFailures summary:')
    failures.forEach((f, idx) => console.error(`  ${idx + 1}. ${f}`))
    process.exit(1)
  } else {
    console.log('\n🎉 ALL EMPIRICAL CHALLENGER TESTS PASSED SUCCESSFULLY!')
    process.exit(0)
  }
}

runTests().catch((err) => {
  console.error('Fatal test runner error:', err)
  process.exit(1)
})
