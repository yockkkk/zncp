/**
 * 录音底层状态机与防重入、会话版本、超时自愈单测。
 * 覆盖：
 * 1. sessionToken 会话令牌递增
 * 2. STARTING 状态并发重入与复位
 * 3. 陈旧 getUserMedia 流防抢占（track 立即 stop()，不覆盖新录音）
 * 4. 15s STARTING 超时兜底自愈与状态重置回 IDLE
 * 5. STARTING 期间调用 cancel() 正确打标并在流就绪后丢弃且回调 onCancel
 * 6. RECORDING 期间 normal stop 与 onStop 回调
 * 7. STARTING 状态下快速取消并重入，useVoiceRecorder Promise 不被误杀
 * 8. RECORDING 录音态中重入 start()，旧 onstop 异步触发防污染
 *
 * 运行：node tests/voiceRecorder.test.cjs
 */
const assert = require('node:assert')
const { register } = require('node:module')
const { pathToFileURL } = require('node:url')

// 注册 loader 以支持 Node 环境下解析拓展名及 mock client
register('./tests/test-loader.mjs', pathToFileURL('./'))

class MockTrack {
  constructor() {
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
  constructor(stream) {
    this.stream = stream
    this.state = 'inactive'
    this.mimeType = 'audio/webm;codecs=opus'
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
  async decodeAudioData() {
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

async function main() {
  const { voiceRecorder, STATE } = await import('../src/platform/voice/recorder.js')
  const { useVoiceRecorder } = await import('../src/composables/useVoiceRecorder.js')

  console.log('[voiceRecorder.test] 开始执行底层状态机测试用例...')

  // ---- 1. 会话令牌 sessionToken 递增与防陈旧流抢占 ----
  {
    assert.strictEqual(voiceRecorder.state, STATE.IDLE, '初始状态应为 IDLE')
    const initialToken = voiceRecorder.sessionToken

    let streamResolve1
    const p1 = new Promise((res) => {
      streamResolve1 = res
    })
    const stream1 = new MockStream()

    navigator.mediaDevices.getUserMedia = () => p1

    let cancelCalled1 = false
    voiceRecorder.start(
      'waiter',
      {},
      {
        onCancel: () => {
          cancelCalled1 = true
        }
      }
    )

    assert.strictEqual(voiceRecorder.sessionToken, initialToken + 1, 'start() 应递增 sessionToken')
    assert.strictEqual(voiceRecorder.state, STATE.STARTING, '状态机进入 STARTING')

    // 模拟重入：在第一个 start 尚未返回流时，再次发起 start()
    const stream2 = new MockStream()
    navigator.mediaDevices.getUserMedia = async () => stream2

    let startCalled2 = false
    voiceRecorder.start(
      'waiter',
      {},
      {
        onStart: () => {
          startCalled2 = true
        }
      }
    )

    assert.strictEqual(
      voiceRecorder.sessionToken,
      initialToken + 2,
      '第2次 start() 应再次递增 sessionToken'
    )
    await new Promise((r) => setTimeout(r, 10))
    assert.strictEqual(cancelCalled1, true, '旧调用的 onCancel 应在重入时被触发')

    // 让第 1 个陈旧流现在才 resolve
    streamResolve1(stream1)
    await new Promise((r) => setTimeout(r, 10))

    // 验证陈旧流被直接关闭抛弃，不会替换当前 stream
    assert.strictEqual(stream1.tracks[0].stopped, true, '陈旧流的 track 应被立即 stop()')
    assert.strictEqual(voiceRecorder.state, STATE.RECORDING, '当前录音态由第2次调用驱动')
    assert.strictEqual(startCalled2, true, '第2次调用成功进入 onStart')

    voiceRecorder.cancel()
    await new Promise((r) => setTimeout(r, 15))
    assert.strictEqual(voiceRecorder.state, STATE.IDLE, 'cancel() 后复位回 IDLE')
    console.log('✓ 用例 1：sessionToken 递增、重入复位与陈旧流防抢占通过')
  }

  // ---- 2. 15s STARTING 超时兜底自愈 ----
  {
    // 模拟 getUserMedia 永久挂起（如系统权限对话框卡死）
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

    assert.strictEqual(voiceRecorder.state, STATE.STARTING, '状态为 STARTING')
    assert.ok(voiceRecorder.startingTimer != null, 'startingTimer 应已启动')

    // 验证超时回调触发（手动触发定时器函数）
    voiceRecorder.startingTimer._onTimeout()

    assert.strictEqual(voiceRecorder.state, STATE.IDLE, '超时后自愈复位回 IDLE')
    assert.ok(timeoutError, '应收到错误回调')
    assert.strictEqual(timeoutError.message, '麦克风启动超时，请重试')
    console.log('✓ 用例 2：STARTING 超时兜底自愈通过')
  }

  // ---- 3. STARTING 阶段 cancel() 竞态处理 ----
  {
    let streamResolve3
    const p3 = new Promise((res) => {
      streamResolve3 = res
    })
    const stream3 = new MockStream()
    navigator.mediaDevices.getUserMedia = () => p3

    let cancelCalled3 = false
    voiceRecorder.start(
      'waiter',
      {},
      {
        onCancel: () => {
          cancelCalled3 = true
        }
      }
    )
    assert.strictEqual(voiceRecorder.state, STATE.STARTING)

    // 用户在流返回前取消
    voiceRecorder.cancel()
    assert.strictEqual(voiceRecorder.pendingCancel, true, '应标记 pendingCancel')

    // 流返回
    streamResolve3(stream3)
    await new Promise((r) => setTimeout(r, 10))

    assert.strictEqual(stream3.tracks[0].stopped, true, '流就绪后应立即释放 track')
    assert.strictEqual(cancelCalled3, true, '应触发 onCancel 回调')
    assert.strictEqual(voiceRecorder.state, STATE.IDLE, '最终恢复为 IDLE')
    console.log('✓ 用例 3：STARTING 阶段 cancel() 竞态与流释放通过')
  }

  // ---- 4. 正常录音流程与 onStop 交付 ----
  {
    navigator.mediaDevices.getUserMedia = async () => new MockStream()
    let stopResult = null
    voiceRecorder.start(
      'dining',
      {},
      {
        onStop: (res) => {
          stopResult = res
        }
      }
    )
    await new Promise((r) => setTimeout(r, 10))
    assert.strictEqual(voiceRecorder.state, STATE.RECORDING, '应处于 RECORDING 状态')

    voiceRecorder.stop()
    await new Promise((r) => setTimeout(r, 15))
    assert.strictEqual(voiceRecorder.state, STATE.IDLE, 'stop 后应恢复 IDLE')
    assert.ok(stopResult != null, '应收到 stop 回调结果')
    console.log('✓ 用例 4：正常录音流程与 onStop 交付通过')
  }

  // ---- 5. STARTING 状态快速取消并立即再次发起录音（防止新会话被误 reject） ----
  {
    const voice = useVoiceRecorder({ caller: 'rapid-reenter' })

    let lateResolve
    const p5 = new Promise((res) => {
      lateResolve = res
    })
    navigator.mediaDevices.getUserMedia = () => p5

    let session1Error = null
    voice.start().catch((err) => {
      session1Error = err
    })
    assert.strictEqual(voiceRecorder.state, STATE.STARTING)

    // 用户在 20ms 内手滑取消
    voice.cancel()
    await Promise.resolve()
    assert.strictEqual(session1Error?.message, '已取消录音')

    // 紧接着立即发起第 2 次录音
    navigator.mediaDevices.getUserMedia = async () => new MockStream()
    let session2Started = false
    let session2Rejected = false
    voice
      .start()
      .then(() => {
        session2Started = true
      })
      .catch(() => {
        session2Rejected = true
      })

    // 稍后迟到的第 1 个流返回
    lateResolve(new MockStream())
    await new Promise((r) => setTimeout(r, 20))

    assert.strictEqual(session2Rejected, false, '第 2 次录音决不能被第 1 次会话的取消污染而 reject')
    assert.strictEqual(session2Started, true, '第 2 次录音正常成功启动')
    assert.strictEqual(voiceRecorder.state, STATE.RECORDING, '状态机处于 RECORDING')

    voice.cancel()
    await new Promise((r) => setTimeout(r, 15))
    console.log('✓ 用例 5：STARTING 状态快速取消并立即再次录音通过（无跨会话污染）')
  }

  // ---- 6. RECORDING 录音态中重入 start()，旧 onstop 异步触发防污染 ----
  {
    navigator.mediaDevices.getUserMedia = async () => new MockStream()
    let session1Cancelled = false
    voiceRecorder.start(
      'session-rec-1',
      {},
      {
        onCancel: () => {
          session1Cancelled = true
        }
      }
    )
    await new Promise((r) => setTimeout(r, 10))
    assert.strictEqual(voiceRecorder.state, STATE.RECORDING)

    let session2PrematurelyStopped = false
    let session2Started = false
    voiceRecorder.start(
      'session-rec-2',
      {},
      {
        onStart: () => {
          session2Started = true
        },
        onStop: () => {
          session2PrematurelyStopped = true
        }
      }
    )

    // 等待 25ms 让旧 mediaRecorder.stop() 的 onstop 异步回调触发
    await new Promise((r) => setTimeout(r, 25))

    assert.strictEqual(session1Cancelled, true, '旧录音会话被异步派发 onCancel')
    assert.strictEqual(session2Started, true, '新录音会话正常启动')
    assert.strictEqual(
      session2PrematurelyStopped,
      false,
      '新录音会话绝不能被旧 onstop 提前触发 onStop'
    )
    assert.strictEqual(voiceRecorder.state, STATE.RECORDING, '状态机维持新会话的 RECORDING 态')

    voiceRecorder.cancel()
    await new Promise((r) => setTimeout(r, 15))
    console.log('✓ 用例 6：RECORDING 态重入 start() 旧 onstop 异步防污染通过')
  }

  console.log('[voiceRecorder.test] voiceRecorder 底层状态机全部用例通过！')
}

main().catch((err) => {
  console.error('[voiceRecorder.test] 失败:', err)
  process.exit(1)
})
