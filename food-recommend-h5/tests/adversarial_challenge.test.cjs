/**
 * 智味AI H5 录音链路与状态机对抗性压力测试 (Empirical Adversarial Stress Test Suite)
 *
 * 覆盖项目规范与挑战者验证项：
 * 1. 快速短按（<100ms, 400ms, 799ms, 0字节空数据）：
 *    - 确保跳过 decodeAudioData，避免 Web Audio EncodingError 崩溃
 *    - 确保返回 tooShort: true，UI 层不触发 fallbackToText 永久降级
 *    - 验证边界 800ms 触发正常转码
 * 2. STARTING 阶段取消（手指瞬间滑开 / pointercancel / 权限弹窗打断）：
 *    - 确保 start() Promise 立即被 reject(已取消录音)，绝不永久挂起
 *    - 确保迟到的 getUserMedia 流被立即关闭 (track.stop)，无硬件流泄漏
 *    - 确保状态机干净复位回 IDLE，后续录音可立即正常发起
 * 3. 快速连击 / 重入防御 (Rapid double clicks & re-entry)：
 *    - useVoiceRecorder 实例连续 start() 立即拒绝 '录音已在进行中'
 *    - voiceRecorder 在 STARTING 期间被抢占：旧会话被 cancel，迟到流被丢弃，新会话顺利进入
 * 4. 权限弹窗挂起模拟 (Simulated permission dialog hang)：
 *    - getUserMedia 挂起超过 15s，15s startingTimer 自愈复位回 IDLE 并触发错误提示
 * 5. 超长录音 (>30s) 自动停止：
 *    - 超过 duration + 500ms 后触发 auto-stop，状态机优雅由 RECORDING -> IDLE，交付音频
 * 6. WAV 16kHz 单声道 16-bit PCM 格式与头部字节校验：
 *    - 44 字节 RIFF WAVE 规范头（RIFF, WAVE, fmt , data, 采样率 16000, 1通道, 16位小端）
 *    - 极值截断、线性量化与不同采样帧长验证
 * 7. 挑战发现项：真实浏览器异步 MediaRecorder.onstop 与重入并发竞态漏洞检验
 *
 * 运行：node tests/adversarial_challenge.test.cjs
 */

const assert = require('node:assert')
const { register } = require('node:module')
const { pathToFileURL } = require('node:url')

// 注册 loader 以支持 Node 环境下解析拓展名及 mock client
register('./tests/test-loader.mjs', pathToFileURL('./'))

// ----------------- Mock Web APIs -----------------

class MockTrack {
  constructor(kind = 'audio') {
    this.kind = kind
    this.stopped = false
  }
  stop() {
    this.stopped = true
  }
}

class MockStream {
  constructor() {
    this.tracks = [new MockTrack()]
  }
  getTracks() {
    return this.tracks
  }
}

class MockMediaRecorder {
  constructor(stream, options = {}) {
    this.stream = stream
    this.options = options
    this.state = 'inactive'
    this.mimeType = options.mimeType || 'audio/webm;codecs=opus'
    this.ondataavailable = null
    this.onerror = null
    this.onstop = null
  }
  start() {
    this.state = 'recording'
  }
  stop() {
    this.state = 'inactive'
    setTimeout(() => {
      if (this.onstop) this.onstop()
    }, 5)
  }
  static isTypeSupported() {
    return true
  }
}

let decodeAudioDataCalled = false
let decodeAudioDataShouldFail = false

class MockAudioBuffer {
  constructor(duration = 1, sampleRate = 16000) {
    this.duration = duration
    this.sampleRate = sampleRate
    this.numberOfChannels = 1
    this._data = new Float32Array(Math.floor(duration * sampleRate))
  }
  getChannelData() {
    return this._data
  }
}

class MockAudioContext {
  async decodeAudioData(arrayBuffer) {
    decodeAudioDataCalled = true
    if (decodeAudioDataShouldFail || !arrayBuffer || arrayBuffer.byteLength === 0) {
      throw new DOMException('The buffer is corrupted or invalid', 'EncodingError')
    }
    return new MockAudioBuffer(1, 16000)
  }
  async close() {}
}

class MockOfflineAudioContext {
  constructor(channels, frames, sampleRate) {
    this.channels = channels
    this.frames = frames
    this.sampleRate = sampleRate
  }
  createBufferSource() {
    return {
      buffer: null,
      connect() {},
      start() {}
    }
  }
  get destination() {
    return {}
  }
  async startRendering() {
    return new MockAudioBuffer(this.frames / this.sampleRate, this.sampleRate)
  }
}

global.MediaRecorder = MockMediaRecorder
global.AudioContext = MockAudioContext
global.OfflineAudioContext = MockOfflineAudioContext
global.window = {
  AudioContext: MockAudioContext,
  OfflineAudioContext: MockOfflineAudioContext
}
global.navigator = {
  mediaDevices: {
    getUserMedia: async () => new MockStream()
  }
}

async function runTests() {
  console.log('====================================================')
  console.log('🔍 H5 录音链路对抗性压力测试 (Empirical Adversarial Tests)')
  console.log('====================================================\n')

  const { voiceRecorder, STATE } = await import('../src/platform/voice/recorder.js')
  const { encodeWavPCM16, float32ToInt16, WAV_CONSTANTS } =
    await import('../src/platform/voice/wav.js')
  const { useVoiceRecorder } = await import('../src/composables/useVoiceRecorder.js')

  // Helper to ensure recorder is idle
  async function resetRecorder() {
    voiceRecorder.cancel()
    voiceRecorder._releaseStream()
    voiceRecorder._resetIdle()
    decodeAudioDataCalled = false
    decodeAudioDataShouldFail = false
    await new Promise((r) => setTimeout(r, 15))
  }

  // -------------------------------------------------------------
  // Test Suite 1: 快速短按（<100ms, 400ms, 799ms 与空数据）
  // -------------------------------------------------------------
  console.log('▶ [Challenge 1] 快速短按防崩溃与防误降级 (<100ms, 400ms, 799ms, 0字节)')
  {
    await resetRecorder()
    decodeAudioDataShouldFail = true // 如果调用 decodeAudioData 则必然报错

    const testDurations = [0, 50, 100, 400, 799]

    for (const d of testDurations) {
      decodeAudioDataCalled = false
      const voice = useVoiceRecorder({ caller: `short-${d}` })

      let startResolved = false
      voice.start().then(() => {
        startResolved = true
      })

      await new Promise((r) => setTimeout(r, 10))
      assert.strictEqual(startResolved, true, `Duration ${d}ms: start() 必须正常 resolve`)

      // 模拟底层产出短音频
      voiceRecorder.recordStartTime = Date.now() - d

      // 结束录音
      const finishP = voice.finish()
      await new Promise((r) => setTimeout(r, 15))
      const res = await finishP

      assert.strictEqual(res.tooShort, true, `时长 ${d}ms 必须被标记为 tooShort: true`)
      assert.strictEqual(res.wavBlob, null, `时长 ${d}ms 必须不生成 wavBlob`)
      assert.strictEqual(
        decodeAudioDataCalled,
        false,
        `时长 ${d}ms 严禁调用 decodeAudioData (防止 EncodingError 抛出)`
      )

      // 模拟上层 View 层的处理：tooShort 仅弹窗，绝不触发 fallbackToText
      let fallbackTriggered = false
      function mockViewHandler(result) {
        if (result?.tooShort || (result.duration != null && result.duration < 800)) {
          // 只提示，不降级
          return 'showToast(说话时间太短)'
        }
        fallbackTriggered = true
        return 'transcribe()'
      }
      const action = mockViewHandler(res)
      assert.strictEqual(action, 'showToast(说话时间太短)')
      assert.strictEqual(fallbackTriggered, false, `时长 ${d}ms 绝不能触发 fallbackToText`)
    }

    // 验证空 Blob (size === 0)
    {
      decodeAudioDataCalled = false
      const voice = useVoiceRecorder({ caller: 'empty-blob' })
      await voice.start()
      await new Promise((r) => setTimeout(r, 10))

      voiceRecorder.chunks = [] // 0 字节
      voiceRecorder.recordStartTime = Date.now() - 2000 // 录制了 2 秒但没有数据

      const res = await voice.finish()
      assert.strictEqual(res.tooShort, true, '0 字节 Blob 必须被标记为 tooShort')
      assert.strictEqual(decodeAudioDataCalled, false, '0 字节 Blob 严禁调用 decodeAudioData')
    }

    // 验证 800ms 阈值临界点：800ms 必须放行并尝试转码
    {
      decodeAudioDataShouldFail = false
      decodeAudioDataCalled = false
      const voice = useVoiceRecorder({ caller: 'boundary-800' })
      await voice.start()
      await new Promise((r) => setTimeout(r, 10))

      voiceRecorder.chunks = [new Uint8Array(100)]
      voiceRecorder.recordStartTime = Date.now() - 850

      const res = await voice.finish()
      assert.strictEqual(res.tooShort, false, '>=800ms 录音不能标记为 tooShort')
      assert.strictEqual(decodeAudioDataCalled, true, '>=800ms 录音必须调用音频转码')
      assert.ok(res.wavBlob != null, '>=800ms 录音必须产出 wavBlob')
    }

    console.log('  ✔ 通过：短于 800ms 及空音频安全绕过 decodeAudioData，无崩溃，无永久降级\n')
  }

  // -------------------------------------------------------------
  // Test Suite 2: STARTING 阶段取消 (Cancellation during STARTING)
  // -------------------------------------------------------------
  console.log('▶ [Challenge 2] STARTING 阶段取消与 Promise 挂起排查')
  {
    await resetRecorder()

    let lateStreamResolve
    const streamP = new Promise((res) => {
      lateStreamResolve = res
    })
    const mockStream = new MockStream()
    navigator.mediaDevices.getUserMedia = () => streamP

    const voice = useVoiceRecorder({ caller: 'cancel-test' })

    let startRejected = false
    let startError = null

    voice.start().catch((err) => {
      startRejected = true
      startError = err
    })

    assert.strictEqual(voiceRecorder.state, STATE.STARTING, '底层必须进入 STARTING')

    // 立即取消（模拟用户刚按下即松手触发 pointercancel）
    voice.cancel()

    // 验证 Promise 必须立即 reject，严禁挂起
    await new Promise((r) => setTimeout(r, 10))
    assert.strictEqual(startRejected, true, 'start() Promise 必须在 cancel() 时立即 reject')
    assert.strictEqual(startError?.message, '已取消录音', '错误消息必须为 "已取消录音"')

    // 稍后底层 getUserMedia 返回
    lateStreamResolve(mockStream)
    await new Promise((r) => setTimeout(r, 20))

    // 验证流泄漏排查：迟到的流必须被立即 stop
    assert.strictEqual(
      mockStream.tracks[0].stopped,
      true,
      '迟到的 stream tracks 必须被 stop()，防流泄漏'
    )
    assert.strictEqual(voiceRecorder.state, STATE.IDLE, '底层状态机必须恢复为 IDLE')

    // 验证状态自愈：紧接着再次调用 start() 必须能正常工作
    navigator.mediaDevices.getUserMedia = async () => new MockStream()
    const voice2 = useVoiceRecorder({ caller: 'after-cancel' })
    let restarted = false
    await voice2.start().then(() => {
      restarted = true
    })
    assert.strictEqual(restarted, true, '取消后紧接着发起的新录音必须能正常 start()')
    await voice2.finish()

    console.log('  ✔ 通过：STARTING 取消 Promise 立即拒绝、流即时释放、状态干净复位回 IDLE\n')
  }

  // -------------------------------------------------------------
  // Test Suite 3: 快速双击与并发重入 (Rapid double clicks / re-entry)
  // -------------------------------------------------------------
  console.log('▶ [Challenge 3] 快速双击 / 重入流抢占与孤儿 MediaRecorder 排查')
  {
    await resetRecorder()

    // 场景 A: useVoiceRecorder 实例连续被快速点击两次
    {
      const voice = useVoiceRecorder({ caller: 'rapid-click' })
      let firstResolved = false
      voice.start().then(() => {
        firstResolved = true
      })

      // 第二次立即点击（未等待首次结束）
      let secondRejected = false
      let secondError = null
      await voice.start().catch((err) => {
        secondRejected = true
        secondError = err
      })

      assert.strictEqual(secondRejected, true, '对同一实例重复调用 start() 必须立即 reject')
      assert.strictEqual(secondError?.message, '录音已在进行中')

      await new Promise((r) => setTimeout(r, 10))
      assert.strictEqual(firstResolved, true, '首次录音不受重入影响正常 resolve')
      await voice.finish()
    }

    // 场景 B: voiceRecorder 底层在 STARTING 期间被第二个 caller 抢占
    {
      await resetRecorder()
      let streamResolve1
      const streamP1 = new Promise((res) => {
        streamResolve1 = res
      })
      const stream1 = new MockStream()
      navigator.mediaDevices.getUserMedia = () => streamP1

      let caller1Cancelled = false
      voiceRecorder.start(
        'caller-1',
        {},
        {
          onCancel: () => {
            caller1Cancelled = true
          }
        }
      )
      assert.strictEqual(voiceRecorder.state, STATE.STARTING)
      const token1 = voiceRecorder.sessionToken

      // 第二次 start() 抢占
      const stream2 = new MockStream()
      navigator.mediaDevices.getUserMedia = async () => stream2
      let caller2Started = false
      voiceRecorder.start(
        'caller-2',
        {},
        {
          onStart: () => {
            caller2Started = true
          }
        }
      )

      await new Promise((r) => setTimeout(r, 10))
      assert.strictEqual(caller1Cancelled, true, '旧会话必须被触发 onCancel')
      assert.strictEqual(voiceRecorder.sessionToken, token1 + 1, 'sessionToken 必须递增')

      // 让第 1 个流返回
      streamResolve1(stream1)
      await new Promise((r) => setTimeout(r, 15))

      assert.strictEqual(stream1.tracks[0].stopped, true, '陈旧流 1 必须被 stop()')
      assert.strictEqual(caller2Started, true, '新会话 2 顺利获得流并启动')
      assert.strictEqual(voiceRecorder.activeCaller, 'caller-2')
      assert.strictEqual(voiceRecorder.state, STATE.RECORDING)

      voiceRecorder.stop()
      await new Promise((r) => setTimeout(r, 15))
      assert.strictEqual(voiceRecorder.state, STATE.IDLE)
    }

    console.log('  ✔ 通过：快速重入干净抢占，旧流即时释放，无孤儿流或状态污染\n')
  }

  // -------------------------------------------------------------
  // Test Suite 4: 模拟权限弹窗挂起 (Simulated permission dialog hang)
  // -------------------------------------------------------------
  console.log('▶ [Challenge 4] 模拟权限对话框夺焦挂起 15s 自愈超时')
  {
    await resetRecorder()

    // 模拟 getUserMedia 永久无响应
    navigator.mediaDevices.getUserMedia = () => new Promise(() => {})

    let timeoutError = null
    voiceRecorder.start(
      'waiter',
      {},
      {
        onError: (err) => {
          timeoutError = err
        }
      }
    )

    assert.strictEqual(voiceRecorder.state, STATE.STARTING)
    assert.ok(voiceRecorder.startingTimer != null, '15s startingTimer 必须被建立')

    // 触发 15s 定时器
    voiceRecorder.startingTimer._onTimeout()

    assert.strictEqual(voiceRecorder.state, STATE.IDLE, '超时后状态机必须复位回 IDLE')
    assert.ok(timeoutError != null, '必须收到超时错误')
    assert.strictEqual(timeoutError.message, '麦克风启动超时，请重试')

    // 自愈后立即可以发起下一次正常录音
    navigator.mediaDevices.getUserMedia = async () => new MockStream()
    let recoverSuccess = false
    voiceRecorder.start(
      'waiter',
      {},
      {
        onStart: () => {
          recoverSuccess = true
        }
      }
    )
    await new Promise((r) => setTimeout(r, 10))
    assert.strictEqual(recoverSuccess, true, '自愈后再次启动录音必须成功')
    voiceRecorder.cancel()
    await new Promise((r) => setTimeout(r, 15))

    console.log('  ✔ 通过：权限弹窗挂起超时 15s 强制自愈复位回 IDLE，后续录音恢复正常\n')
  }

  // -------------------------------------------------------------
  // Test Suite 5: 长时间录音 (>30s) 自动停止
  // -------------------------------------------------------------
  console.log('▶ [Challenge 5] 长时间录音 (>30s) maxDurationTimer 优雅自动停止')
  {
    await resetRecorder()
    navigator.mediaDevices.getUserMedia = async () => new MockStream()

    let stoppedResult = null
    voiceRecorder.start(
      'dining',
      { duration: 30000 },
      {
        onStop: (res) => {
          stoppedResult = res
        }
      }
    )

    await new Promise((r) => setTimeout(r, 10))
    assert.strictEqual(voiceRecorder.state, STATE.RECORDING)
    assert.ok(voiceRecorder.maxDurationTimer != null, 'maxDurationTimer 必须存在')

    // 模拟 maxDurationTimer (30500ms) 到期触发
    voiceRecorder.maxDurationTimer._onTimeout()

    await new Promise((r) => setTimeout(r, 15))
    assert.strictEqual(voiceRecorder.state, STATE.IDLE, '超长录音停止后必须复位回 IDLE')
    assert.ok(stoppedResult != null, '自动停止必须交付录音结果')
    assert.ok(stoppedResult.blob != null, '交付的录音结果必须包含 blob')

    console.log('  ✔ 通过：长时间录音在到期后优雅 auto-stop 并交付录音结果\n')
  }

  // -------------------------------------------------------------
  // Test Suite 6: WAV 格式规范与字节级严格验证
  // -------------------------------------------------------------
  console.log('▶ [Challenge 6] WAV 16kHz 单声道 16-bit PCM 字节级标准格式校验')
  {
    const SAMPLE_RATE = 16000
    const { WAV_HEADER_BYTES, BITS_PER_SAMPLE, NUM_CHANNELS } = WAV_CONSTANTS

    assert.strictEqual(WAV_HEADER_BYTES, 44, '标准 WAV 头部长度必须恰好为 44 字节')
    assert.strictEqual(BITS_PER_SAMPLE, 16, '采样深度必须为 16-bit')
    assert.strictEqual(NUM_CHANNELS, 1, '通道数必须为 1 (单声道)')

    // 测试不同时长音频采样的生成
    const durations = [0.05, 0.8, 1.0, 3.5] // 秒

    for (const dur of durations) {
      const sampleCount = Math.floor(dur * SAMPLE_RATE)
      const samples = new Float32Array(sampleCount)
      // 填充正弦波测试信号
      for (let i = 0; i < sampleCount; i++) {
        samples[i] = Math.sin((2 * Math.PI * 440 * i) / SAMPLE_RATE)
      }

      const buffer = encodeWavPCM16(samples, SAMPLE_RATE)
      const view = new DataView(buffer)

      const expectedDataSize = sampleCount * 2
      const expectedTotalSize = 44 + expectedDataSize

      assert.strictEqual(
        buffer.byteLength,
        expectedTotalSize,
        `时长 ${dur}s 总字节数必须等于 44 + ${expectedDataSize}`
      )

      // 逐字节验证 RIFF 头部
      const readAscii = (offset, len) =>
        Array.from({ length: len }, (_, i) => String.fromCharCode(view.getUint8(offset + i))).join(
          ''
        )

      // 1. RIFF Chunk Descriptor
      assert.strictEqual(readAscii(0, 4), 'RIFF', '0..3 必须为 "RIFF"')
      assert.strictEqual(
        view.getUint32(4, true),
        36 + expectedDataSize,
        '4..7 ChunkSize 必须为 36 + dataSize'
      )
      assert.strictEqual(readAscii(8, 4), 'WAVE', '8..11 Format 必须为 "WAVE"')

      // 2. "fmt " Subchunk
      assert.strictEqual(readAscii(12, 4), 'fmt ', '12..15 Subchunk1ID 必须为 "fmt "')
      assert.strictEqual(view.getUint32(16, true), 16, '16..19 Subchunk1Size 必须为 16 (PCM)')
      assert.strictEqual(view.getUint16(20, true), 1, '20..21 AudioFormat 必须为 1 (PCM 无压缩)')
      assert.strictEqual(view.getUint16(22, true), 1, '22..23 NumChannels 必须为 1 (Mono)')
      assert.strictEqual(view.getUint32(24, true), 16000, '24..27 SampleRate 必须为 16000')
      assert.strictEqual(
        view.getUint32(28, true),
        32000,
        '28..31 ByteRate 必须为 32000 (16000 * 1 * 2)'
      )
      assert.strictEqual(view.getUint16(32, true), 2, '32..33 BlockAlign 必须为 2 (1 * 2)')
      assert.strictEqual(view.getUint16(34, true), 16, '34..35 BitsPerSample 必须为 16')

      // 3. "data" Subchunk
      assert.strictEqual(readAscii(36, 4), 'data', '36..39 Subchunk2ID 必须为 "data"')
      assert.strictEqual(
        view.getUint32(40, true),
        expectedDataSize,
        '40..43 Subchunk2Size 必须精确等于 PCM 字节数'
      )

      // 验证首尾及中间数据非 NaN、在 [-32768, 32767] 范围内
      if (sampleCount > 0) {
        const firstSample = view.getInt16(44, true)
        const lastSample = view.getInt16(44 + expectedDataSize - 2, true)
        assert.ok(!Number.isNaN(firstSample), '首样本不能为 NaN')
        assert.ok(!Number.isNaN(lastSample), '末样本不能为 NaN')
        assert.ok(firstSample >= -32768 && firstSample <= 32767)
        assert.ok(lastSample >= -32768 && lastSample <= 32767)
      }
    }

    // 极端量化削顶与非对称正负半轴验证
    const pcmTest = float32ToInt16(new Float32Array([-2.0, -1.0, -0.5, 0.0, 0.5, 1.0, 2.0]))
    assert.strictEqual(pcmTest[0], -32768, '下溢截断为 -32768')
    assert.strictEqual(pcmTest[1], -32768, '-1.0 对应 -32768')
    assert.strictEqual(pcmTest[2], -16384, '-0.5 对应 -16384')
    assert.strictEqual(pcmTest[3], 0, '0.0 对应 0')
    assert.strictEqual(pcmTest[4], Math.round(0.5 * 32767), '0.5 对应 16384')
    assert.strictEqual(pcmTest[5], 32767, '1.0 对应 32767')
    assert.strictEqual(pcmTest[6], 32767, '上溢截断为 32767')

    console.log(
      '  ✔ 通过：WAV 头结构 (44B RIFF/WAVE/fmt/data)、16000Hz 单声道 16bit 及量化全部合规\n'
    )
  }

  // -------------------------------------------------------------
  // Test Suite 7: 对抗发现——真实浏览器异步 onstop 竞态漏洞复现
  // -------------------------------------------------------------
  console.log('▶ [Challenge 7] 对抗性实测：录音中取消并立即再次发起录音的异步 onstop 污染漏洞')
  {
    await resetRecorder()
    navigator.mediaDevices.getUserMedia = async () => new MockStream()

    // 1. Session 1 启动并进入 RECORDING 状态
    voiceRecorder.start('session-1', {}, {})
    await new Promise((r) => setTimeout(r, 10))
    assert.strictEqual(voiceRecorder.state, STATE.RECORDING, 'Session 1 处于 RECORDING')

    // 2. 取消 Session 1（触发异步 mediaRecorder.stop()）
    voiceRecorder.cancel()
    assert.strictEqual(voiceRecorder.state, STATE.STOPPING, 'cancel() 进入 STOPPING 状态')

    // 3. 用户在 5ms 内再次快速按下录音键，发起 Session 2（模拟真实连按）
    let session2PrematurelyStopped = false
    voiceRecorder.start(
      'session-2',
      {},
      {
        onStart: () => {},
        onStop: () => {
          session2PrematurelyStopped = true
        }
      }
    )

    // 4. 等待 25ms 让 Session 1 的异步 onstop 回调触发
    await new Promise((r) => setTimeout(r, 25))

    console.log(
      '  [实测现象检测] Session 2 是否被 Session 1 的迟到 onstop 提前误杀:',
      session2PrematurelyStopped
    )
    console.log('  [实测状态检测] 当前 voiceRecorder.state:', voiceRecorder.state)

    if (session2PrematurelyStopped || voiceRecorder.state === STATE.IDLE) {
      console.log(
        '  ⚠️  [DEFECT DETECTED] 漏洞复现：旧 MediaRecorder 的异步 onstop 事件未解绑，污染并提前杀死了新会话！'
      )
      assert.fail('旧 MediaRecorder 异步 onstop 污染了新会话')
    } else {
      console.log('  ✔ 通过：旧 MediaRecorder 未干扰新会话')
    }

    assert.strictEqual(
      session2PrematurelyStopped,
      false,
      'Session 2 不能被 Session 1 的迟到 onstop 误杀'
    )
    assert.strictEqual(voiceRecorder.state, STATE.RECORDING, '当前状态必须保持 RECORDING')

    voiceRecorder.cancel()
    await resetRecorder()
  }

  console.log('====================================================')
  console.log('📊 对抗性压力测试验证完成！')
  console.log('====================================================\n')
}

runTests().catch((err) => {
  console.error('\n❌ 对抗测试失败:', err)
  process.exit(1)
})
