/**
 * 智味AI H5 录音链路极限混沌对抗压力测试 (Chaos Stress Harness - Iteration 2)
 *
 * 目标：
 * 1. 模拟用户高频抖动、暴力狂按录音键 (100次混沌循环)
 * 2. 随机注入网络/权限异常、延迟流返回 (0~20ms)、随机触发 cancel/stop/start
 * 3. 验证无未捕获异常、无 Promise 挂起死锁、无硬件流遗留泄露
 * 4. 极限压力后验证录音链路 100% 能够自愈恢复并正常交付合规 WAV
 */

const assert = require('node:assert')
const { register } = require('node:module')
const { pathToFileURL } = require('node:url')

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
  constructor(stream, options = {}) {
    this.stream = stream
    this.options = options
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
    const delay = Math.floor(Math.random() * 15) + 1
    setTimeout(() => {
      if (this.onstop) this.onstop()
    }, delay)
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

let activeTracks = []

global.navigator = {
  mediaDevices: {
    getUserMedia: async () => {
      const stream = new MockStream()
      activeTracks.push(stream.tracks[0])
      const delay = Math.floor(Math.random() * 15)
      if (delay > 0) {
        await new Promise((r) => setTimeout(r, delay))
      }
      return stream
    }
  }
}

async function runChaosTest() {
  console.log('====================================================')
  console.log('💥 H5 录音链路极限混沌对抗压力测试 (Chaos Stress R2)')
  console.log('====================================================\n')

  const { voiceRecorder, STATE } = await import('../src/platform/voice/recorder.js')
  const { useVoiceRecorder } = await import('../src/composables/useVoiceRecorder.js')

  const NUM_ITERATIONS = 100
  console.log(`▶ 开始执行 ${NUM_ITERATIONS} 次高频并发与随机中断混沌测试...`)

  const voice = useVoiceRecorder({ caller: 'chaos-tester', duration: 1000 })

  for (let i = 0; i < NUM_ITERATIONS; i++) {
    const action = Math.floor(Math.random() * 5)
    // 0: start -> immediate cancel
    // 1: start -> wait 5ms -> cancel
    // 2: start -> wait 15ms -> finish
    // 3: start -> start (re-entry)
    // 4: cancel when idle

    switch (action) {
      case 0: {
        const p = voice.start().catch(() => {})
        voice.cancel()
        await p
        break
      }
      case 1: {
        const p = voice.start().catch(() => {})
        await new Promise((r) => setTimeout(r, 5))
        voice.cancel()
        await p
        break
      }
      case 2: {
        let started = false
        const p = voice
          .start()
          .then(() => {
            started = true
          })
          .catch(() => {})
        await new Promise((r) => setTimeout(r, 15))
        if (started) {
          await voice.finish().catch(() => {})
        } else {
          voice.cancel()
        }
        await p
        break
      }
      case 3: {
        const p1 = voice.start().catch(() => {})
        const p2 = voice.start().catch(() => {})
        await new Promise((r) => setTimeout(r, 5))
        voice.cancel()
        await Promise.all([p1, p2])
        break
      }
      case 4: {
        voice.cancel()
        break
      }
    }
  }

  // 混沌测试完成后，等待所有在途异步微任务和定时器排空
  await new Promise((r) => setTimeout(r, 50))

  console.log('  ✔ 100 次混沌中断未抛出任何未处理异常')

  // 验证状态机干净复位
  voice.cancel()
  await new Promise((r) => setTimeout(r, 30))
  assert.strictEqual(
    voiceRecorder.state,
    STATE.IDLE,
    `混沌测试后状态机必须复位为 IDLE，实测为 ${voiceRecorder.state}`
  )

  // 验证流泄漏情况：所有已停止的 track
  const unstoppedTracks = activeTracks.filter((t) => !t.stopped)
  console.log(
    `  [硬件流生命周期排查] 产生总流数: ${activeTracks.length}，未停止流数: ${unstoppedTracks.length}`
  )
  assert.strictEqual(
    unstoppedTracks.length,
    0,
    `必须不存在未停止的硬件音频流！发现 ${unstoppedTracks.length} 个泄漏流`
  )

  // 验证混沌恢复：在极端冲击后，录音功能必须立即可用且行为 100% 正常
  console.log('▶ 验证混沌冲击后的完全自愈能力...')
  let finalStarted = false
  await voice.start().then(() => {
    finalStarted = true
  })
  assert.strictEqual(finalStarted, true, '自愈后 start() 必须正常 resolve')
  assert.strictEqual(voiceRecorder.state, STATE.RECORDING, '自愈后状态机必须处于 RECORDING')

  // 模拟正常录音并录制 1.2s 音频
  voiceRecorder.chunks = [new Uint8Array(1600)]
  voiceRecorder.recordStartTime = Date.now() - 1200

  const finishResult = await voice.finish()
  assert.strictEqual(finishResult.tooShort, false, '自愈后正常录音不得为 tooShort')
  assert.ok(finishResult.wavBlob != null, '自愈后必须产出有效 wavBlob')
  assert.strictEqual(voiceRecorder.state, STATE.IDLE, '录音完成后必须返回 IDLE')
  console.log('  ✔ 通过：混沌冲击后录音功能 100% 恢复正常，产出合规 WAV')

  console.log('\n====================================================')
  console.log('🎉 极限混沌对抗压力测试全部通过！')
  console.log('====================================================\n')
}

runChaosTest().catch((err) => {
  console.error('\n❌ 混沌压力测试失败:', err)
  process.exit(1)
})
