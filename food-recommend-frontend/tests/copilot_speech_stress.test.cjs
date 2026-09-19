/**
 * Empirical Stress Test: Web Speech Recognition Lifecycle, Invariants & Transitions
 * Challenger M3-Fix 2: Deep Stress Test Suite
 * Targets: OwnerCopilotDrawer.vue & WaiterCopilotDrawer.vue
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

/**
 * Strict W3C SpeechRecognition Mock with State Machine Invariants
 * Enforces:
 * 1. Single-use: once started and ended/stopped/aborted, start() throws InvalidStateError.
 * 2. Concurrent start: calling start() while already started throws InvalidStateError.
 * 3. Tracks instance lifecycle events and call counts.
 */
function createStrictMockSpeechRecognition() {
  const instancesCreated = []

  class StrictMockSpeechRecognition {
    constructor() {
      this.id = instancesCreated.length + 1
      this.lang = ''
      this.continuous = false
      this.interimResults = false
      this.maxAlternatives = 0
      this.onstart = null
      this.onresult = null
      this.onerror = null
      this.onend = null

      this.state = 'idle' // idle -> started -> listening -> ended
      this.startCount = 0
      this.stopCount = 0
      this.abortCount = 0

      instancesCreated.push(this)
      StrictMockSpeechRecognition.latestInstance = this
    }

    start() {
      this.startCount++
      if (this.startCount > 1 || this.state !== 'idle') {
        const domErr = new Error(
          "DOMException: Failed to execute 'start' on 'SpeechRecognition': recognition has already started."
        )
        domErr.name = 'InvalidStateError'
        throw domErr
      }
      this.state = 'started'
      if (typeof this.onstart === 'function') {
        this.state = 'listening'
        this.onstart()
      }
    }

    stop() {
      this.stopCount++
      this.state = 'ended'
      if (typeof this.onend === 'function') {
        this.onend()
      }
    }

    abort() {
      this.abortCount++
      this.state = 'ended'
      if (typeof this.onend === 'function') {
        this.onend()
      }
    }

    simulateResult(transcript) {
      if (typeof this.onresult === 'function') {
        this.onresult({
          results: [[{ transcript }]]
        })
      }
      if (typeof this.onend === 'function') {
        this.onend()
      }
    }

    simulateError(errorCode) {
      if (typeof this.onerror === 'function') {
        this.onerror({ error: errorCode })
      }
      if (typeof this.onend === 'function') {
        this.onend()
      }
    }
  }

  StrictMockSpeechRecognition.instancesCreated = instancesCreated
  StrictMockSpeechRecognition.latestInstance = null
  return StrictMockSpeechRecognition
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
          return { data: { reply: '服务指令已处理', executed: true } }
        },
        sendOwnerCopilotChat: async (params) => {
          apiCallsLog.push({ endpoint: 'sendOwnerCopilotChat', params })
          return { data: { narrative: '经营分析完成', thoughtSteps: [] } }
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

async function runStressTests() {
  console.log('=== EMPIRICAL STRESS TESTS: SPEECH RECOGNITION LIFECYCLE ===\n')

  const ownerCode = compileComponent(
    'src/components/copilot/OwnerCopilotDrawer.vue',
    'owner-stress'
  )
  const waiterCode = compileComponent(
    'src/components/copilot/WaiterCopilotDrawer.vue',
    'waiter-stress'
  )

  // =========================================================================
  // STRESS SUITE 1: Multiple Consecutive Utterance Sessions (Zero InvalidStateError)
  // =========================================================================
  console.log('[Stress Suite 1: Multiple Consecutive Utterance Sessions]')

  {
    const MockClass = createStrictMockSpeechRecognition()
    const mockWin = {
      webkitSpeechRecognition: MockClass,
      location: { protocol: 'http:', host: 'localhost' }
    }
    const { instance, apiCallsLog } = instantiateComponent(ownerCode, { window: mockWin })

    const SESSION_COUNT = 50
    let invalidStateErrors = 0
    let previousInstance = null

    for (let i = 1; i <= SESSION_COUNT; i++) {
      try {
        instance.toggleSpeechRecognition()
      } catch (err) {
        if (err.name === 'InvalidStateError' || err.message.includes('already started')) {
          invalidStateErrors++
        }
      }

      const currentInstance = MockClass.latestInstance
      assert(
        currentInstance !== previousInstance,
        `Session ${i}: Created fresh instance (id=${currentInstance.id}), not reusing dead instance`
      )
      assert(
        currentInstance.startCount === 1,
        `Session ${i}: start() called exactly once on instance id=${currentInstance.id}`
      )
      assert(instance.isListening.value === true, `Session ${i}: isListening is true while active`)

      // Simulate voice result and recognition termination
      currentInstance.simulateResult(`经营分析测试指令 #${i}`)

      // Await tick for async chat dispatch
      await new Promise((resolve) => setImmediate(resolve))

      assert(
        instance.isListening.value === false,
        `Session ${i}: isListening reset to false after session completion`
      )
      assert(
        apiCallsLog.length === i,
        `Session ${i}: API call #${i} dispatched with expected transcript`
      )

      // Test adversary: directly calling start() on the previous instance MUST throw InvalidStateError
      let deadInstanceThrew = false
      try {
        currentInstance.start()
      } catch (err) {
        if (err.name === 'InvalidStateError') {
          deadInstanceThrew = true
        }
      }
      assert(
        deadInstanceThrew,
        `Session ${i}: Oracle verified that dead instance id=${currentInstance.id} strictly forbids restart`
      )

      previousInstance = currentInstance
    }

    assert(
      invalidStateErrors === 0,
      `OwnerCopilot: Completed ${SESSION_COUNT} consecutive sessions with 0 InvalidStateError exceptions`
    )
    assert(
      MockClass.instancesCreated.length === SESSION_COUNT,
      `OwnerCopilot: Exactly ${SESSION_COUNT} distinct instances instantiated for ${SESSION_COUNT} sessions`
    )
  }

  // =========================================================================
  // STRESS SUITE 2: Lifecycle Transitions (Start -> Abort -> Start)
  // =========================================================================
  console.log('\n[Stress Suite 2: Lifecycle Transitions — Start -> Abort -> Start]')

  {
    const MockClass = createStrictMockSpeechRecognition()
    const mockWin = {
      SpeechRecognition: MockClass,
      location: { protocol: 'http:', host: 'localhost' }
    }
    const { instance } = instantiateComponent(ownerCode, { window: mockWin })

    // 2.1 Rapid toggle off (abort) followed by immediate restart
    const ABORT_CYCLES = 30
    for (let i = 1; i <= ABORT_CYCLES; i++) {
      // 1. Start
      instance.toggleSpeechRecognition()
      const rec = MockClass.latestInstance
      assert(instance.isListening.value === true, `Cycle ${i}: Started, isListening=true`)
      assert(rec.state === 'listening', `Cycle ${i}: Instance state is listening`)

      // 2. Stop/Abort via toggle off
      instance.toggleSpeechRecognition()
      assert(instance.isListening.value === false, `Cycle ${i}: Toggled off, isListening=false`)
      assert(rec.stopCount === 1, `Cycle ${i}: Instance stop() was invoked`)

      // 3. Immediately restart
      instance.toggleSpeechRecognition()
      const newRec = MockClass.latestInstance
      assert(newRec !== rec, `Cycle ${i}: Restart created fresh instance (id=${newRec.id})`)
      assert(instance.isListening.value === true, `Cycle ${i}: Restart succeeded, isListening=true`)

      // Finish cleanly
      instance.toggleSpeechRecognition()
    }

    // 2.2 Re-entrant start: startSpeechRecognition called while already running
    instance.toggleSpeechRecognition() // Active
    const initialInstance = MockClass.latestInstance
    assert(
      instance.isListening.value === true,
      'Re-entrant test: active session started successfully'
    )

    // Call start again directly without stopping first
    instance.startSpeechRecognition()
    const secondInstance = MockClass.latestInstance
    assert(
      secondInstance !== initialInstance,
      'Re-entrant test: new instance created for second activation'
    )
    assert(
      initialInstance.abortCount === 1,
      'Re-entrant test: previous instance was explicitly aborted'
    )
    assert(
      secondInstance.startCount === 1,
      'Re-entrant test: new instance started cleanly without error'
    )
    assert(
      instance.isListening.value === true,
      'Re-entrant test: isListening remains true for new session'
    )

    // Cleanup
    instance.stopSpeechRecognition()
    assert(instance.isListening.value === false, 'Re-entrant test: clean shutdown')
  }

  // =========================================================================
  // STRESS SUITE 3: Lifecycle Transitions (Start -> Error -> Start)
  // =========================================================================
  console.log('\n[Stress Suite 3: Lifecycle Transitions — Start -> Error -> Start]')

  {
    const MockClass = createStrictMockSpeechRecognition()
    const mockWin = {
      webkitSpeechRecognition: MockClass,
      location: { protocol: 'http:', host: 'localhost' }
    }
    const { instance, messagesLog } = instantiateComponent(ownerCode, { window: mockWin })

    const ERROR_TYPES = [
      'no-speech',
      'not-allowed',
      'service-not-allowed',
      'network',
      'audio-capture',
      'aborted',
      'bad-grammar',
      'language-not-supported'
    ]

    for (const errCode of ERROR_TYPES) {
      // 1. Start recognition
      instance.toggleSpeechRecognition()
      const failedRec = MockClass.latestInstance
      assert(instance.isListening.value === true, `Error '${errCode}': Started recognition session`)

      // 2. Inject error event
      failedRec.simulateError(errCode)
      assert(
        instance.isListening.value === false,
        `Error '${errCode}': onerror reset isListening to false`
      )

      // 3. Immediately start next session
      instance.toggleSpeechRecognition()
      const nextRec = MockClass.latestInstance
      assert(
        nextRec !== failedRec,
        `Error '${errCode}': Recovered with brand new instance (id=${nextRec.id})`
      )
      assert(
        instance.isListening.value === true,
        `Error '${errCode}': New session is listening normally`
      )

      // 4. Complete next session normally
      nextRec.simulateResult('恢复后正常语音指令')
      await new Promise((resolve) => setImmediate(resolve))
      assert(
        instance.isListening.value === false,
        `Error '${errCode}': Completed session after error recovery`
      )
    }

    assert(messagesLog.length > 0, 'Error messages and guidance displayed as expected')
  }

  // =========================================================================
  // STRESS SUITE 4: Drawer Open / Close / Teardown Lifecycle
  // =========================================================================
  console.log('\n[Stress Suite 4: Drawer Open / Close / Teardown Lifecycle]')

  {
    const MockClass = createStrictMockSpeechRecognition()
    const mockWin = {
      webkitSpeechRecognition: MockClass,
      location: { protocol: 'http:', host: 'localhost' }
    }
    const { instance, runUnmount } = instantiateComponent(ownerCode, { window: mockWin })

    // 4.1 Drawer closing while actively listening
    instance.drawerVisible.value = true
    await vue.nextTick()
    instance.toggleSpeechRecognition()
    const recBeforeClose = MockClass.latestInstance
    assert(
      instance.isListening.value === true,
      'Drawer lifecycle: Started listening with drawer open'
    )

    // Close drawer
    instance.drawerVisible.value = false
    await vue.nextTick()
    assert(
      instance.isListening.value === false,
      'Drawer lifecycle: Closing drawer immediately stopped recognition'
    )
    assert(
      recBeforeClose.stopCount === 1,
      'Drawer lifecycle: Active instance was cleanly stopped by watcher'
    )

    // 4.2 Rapid alternating drawer toggle (30 times) while toggling speech
    const DRAWER_CYCLES = 30
    for (let i = 1; i <= DRAWER_CYCLES; i++) {
      instance.drawerVisible.value = true
      await vue.nextTick()
      instance.toggleSpeechRecognition()
      assert(instance.isListening.value === true, `Drawer cycle ${i}: Listening while open`)

      instance.drawerVisible.value = false
      await vue.nextTick()
      assert(instance.isListening.value === false, `Drawer cycle ${i}: Not listening after close`)
    }

    // 4.3 Unmount while actively listening
    instance.drawerVisible.value = true
    await vue.nextTick()
    instance.toggleSpeechRecognition()
    const activeRecBeforeUnmount = MockClass.latestInstance
    assert(instance.isListening.value === true, 'Teardown: Active before unmount')
    assert(activeRecBeforeUnmount.abortCount === 0, 'Teardown: Not yet aborted')

    runUnmount()
    assert(
      activeRecBeforeUnmount.abortCount === 1,
      'Teardown: onUnmounted invoked abort() on active recognition instance'
    )
  }

  // =========================================================================
  // STRESS SUITE 5: Cross-Validation on WaiterCopilotDrawer
  // =========================================================================
  console.log('\n[Stress Suite 5: Cross-Validation on WaiterCopilotDrawer]')

  {
    const MockClass = createStrictMockSpeechRecognition()
    const mockWin = {
      SpeechRecognition: MockClass,
      location: { protocol: 'http:', host: 'localhost' }
    }
    const { instance, runUnmount } = instantiateComponent(waiterCode, { window: mockWin })

    // 5.1 Consecutive sessions on Waiter drawer
    const WAITER_SESSIONS = 30
    let waiterErrors = 0
    let prevRec = null

    for (let i = 1; i <= WAITER_SESSIONS; i++) {
      try {
        instance.toggleSpeechRecognition()
      } catch (err) {
        if (err.name === 'InvalidStateError') waiterErrors++
      }

      const curRec = MockClass.latestInstance
      assert(curRec !== prevRec, `Waiter session ${i}: Fresh instance id=${curRec.id} instantiated`)
      assert(instance.isListening.value === true, `Waiter session ${i}: isListening=true`)

      curRec.simulateResult('催一下3号桌所有未上菜品')
      await new Promise((resolve) => setImmediate(resolve))
      assert(
        instance.isListening.value === false,
        `Waiter session ${i}: isListening reset to false`
      )

      prevRec = curRec
    }

    assert(
      waiterErrors === 0,
      `WaiterCopilot: Completed ${WAITER_SESSIONS} consecutive sessions with 0 InvalidStateError exceptions`
    )

    // 5.2 Waiter unmount cleanup
    instance.toggleSpeechRecognition()
    const waiterActiveRec = MockClass.latestInstance
    runUnmount()
    assert(
      waiterActiveRec.abortCount === 1,
      'WaiterCopilot: onUnmounted cleans up and calls abort()'
    )
  }

  // =========================================================================
  // Summary & TAP Output
  // =========================================================================
  console.log('\n=== EMPIRICAL STRESS TEST SUMMARY ===')
  console.log(`1..${totalTests}`)
  console.log(`Total stress assertions executed: ${totalTests}`)
  console.log(`Assertions passed: ${passedTests}`)
  console.log(`Assertions failed: ${failures.length}`)

  if (failures.length > 0) {
    console.error('\nStress test failures:')
    failures.forEach((f, idx) => console.error(`  ${idx + 1}. ${f}`))
    process.exit(1)
  } else {
    console.log('\n🚀 ALL EMPIRICAL STRESS TESTS PASSED WITH 100% RELIABILITY!')
    process.exit(0)
  }
}

runStressTests().catch((err) => {
  console.error('Fatal stress test runner error:', err)
  process.exit(1)
})
