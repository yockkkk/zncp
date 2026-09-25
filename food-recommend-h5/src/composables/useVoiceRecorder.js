import { ref, computed, onUnmounted } from 'vue'
import { voiceRecorder } from '../platform/voice/recorder'
import { blobToWav16kMono, canTranscode } from '../platform/voice/wav'
import { uploadFile } from '../platform/upload'
import { API_BASE } from '../api/client'

/**
 * 录音 + 转写能力封装（供顾客点餐页与代客语音点餐页共用）。
 *
 * 为什么单独抽出来：小程序的 `wx.getRecorderManager` 是原生能力，参数与回调直接可用；
 * 浏览器侧则要串起三段——MediaRecorder 录音、重采样为 16kHz 单声道 WAV、multipart 上传，
 * 且**必须**能优雅降级到文字输入（比赛现场未必有麦克风权限）。
 *
 * 对外接口刻意做成 Promise 风格（而不是回调），因为两处页面的调用点都是"按下录音→松开取文本"，
 * 用 await 表达最直接；底层 `voiceRecorder` 仍保持小程序原有的状态机与回调契约。
 *
 * 用法：
 *   const voice = useVoiceRecorder({ caller: 'dining' })
 *   if (!voice.supported.value) {
 *     // 走文字输入降级
 *   }
 *   await voice.start()
 *   const text = await voice.finishAndTranscribe({ path, formData, token })
 */
export function useVoiceRecorder(options = {}) {
  const caller = options.caller || 'voice'
  const maxDuration = options.duration || 30000

  const isRecording = ref(false)
  const isTranscribing = ref(false)

  const supported = computed(() => voiceRecorder.isSupported() && canTranscode())

  /** 不支持时的原因文案，页面可直接提示用户 */
  const unsupportedReason = computed(() => {
    if (!voiceRecorder.isSupported()) {
      return '当前浏览器不支持录音（缺少麦克风或 MediaRecorder），请改用文字输入'
    }
    if (!canTranscode()) {
      return '当前浏览器不支持音频转码，请改用文字输入'
    }
    return ''
  })

  // 一次录音会话的 Promise 控制
  let startResolve = null
  let startReject = null
  let stopResolve = null
  let stopReject = null
  let phase = 'idle' // 'idle' | 'starting' | 'recording'
  let currentSessionId = 0

  function settleStartError(error) {
    if (startReject) {
      startReject(error)
      startResolve = null
      startReject = null
    }
  }

  function settleStopError(error) {
    if (stopReject) {
      stopReject(error)
      stopResolve = null
      stopReject = null
    }
  }

  /**
   * 开始录音。Promise 在**真正进入录音态**后 resolve（而非按下即 resolve），
   * 这样调用方可以据此切换 UI 文案，也避免"按住时间过短"的误判。
   */
  function start() {
    if (!supported.value) {
      return Promise.reject(new Error(unsupportedReason.value || '录音不可用'))
    }
    if (phase !== 'idle') {
      return Promise.reject(new Error('录音已在进行中'))
    }

    const sessionId = ++currentSessionId
    phase = 'starting'

    return new Promise((resolve, reject) => {
      startResolve = resolve
      startReject = reject

      voiceRecorder.start(
        caller,
        { duration: maxDuration },
        {
          onStart: () => {
            if (sessionId !== currentSessionId) return
            phase = 'recording'
            isRecording.value = true
            if (startResolve) {
              startResolve()
              startResolve = null
              startReject = null
            }
          },
          onStop: ({ blob, duration }) => {
            if (sessionId !== currentSessionId) return
            phase = 'idle'
            isRecording.value = false
            // 守卫：超短音频或空数据，跳过转码避免 decodeAudioData 抛出 EncodingError 导致误降级
            if (!blob || blob.size === 0 || (duration != null && duration < 800)) {
              if (stopResolve) {
                stopResolve({
                  wavBlob: null,
                  duration: duration || 0,
                  rawBlob: blob,
                  tooShort: true
                })
                stopResolve = null
                stopReject = null
              }
              return
            }
            // 转码放到这里（而不是页面里），保证两个页面行为一致
            blobToWav16kMono(blob, 16000)
              .then((wavBlob) => {
                if (sessionId !== currentSessionId) return
                if (stopResolve) {
                  stopResolve({ wavBlob, duration, rawBlob: blob, tooShort: false })
                  stopResolve = null
                  stopReject = null
                }
              })
              .catch((error) => {
                if (sessionId !== currentSessionId) return
                console.warn('[useVoiceRecorder] WAV 转码失败:', error)
                settleStopError(new Error('音频转码失败，请改用文字输入'))
              })
          },
          onCancel: () => {
            if (sessionId !== currentSessionId) return
            const wasStarting = phase === 'starting'
            phase = 'idle'
            isRecording.value = false
            if (wasStarting) {
              settleStartError(new Error('已取消录音'))
            }
            settleStopError(new Error('已取消录音'))
          },
          onError: (error) => {
            if (sessionId !== currentSessionId) return
            // 可能是启动阶段失败（onStart 未触发），也可能是录音中异常
            const wasStarting = phase === 'starting'
            phase = 'idle'
            isRecording.value = false
            if (wasStarting) {
              settleStartError(error instanceof Error ? error : new Error('录音启动失败'))
            } else {
              settleStopError(error instanceof Error ? error : new Error('录音失败'))
            }
          }
        }
      )
    })
  }

  /**
   * 结束录音并等待 WAV 就绪。
   * @returns {Promise<{wavBlob: Blob, duration: number, rawBlob: Blob, tooShort?: boolean}>}
   */
  function finish() {
    if (phase === 'idle') {
      return Promise.reject(new Error('当前没有进行中的录音'))
    }
    return new Promise((resolve, reject) => {
      stopResolve = resolve
      stopReject = reject
      voiceRecorder.stop()
    })
  }

  /** 取消录音，不产出音频 */
  function cancel() {
    if (phase === 'idle') return
    currentSessionId++
    const wasStarting = phase === 'starting'
    phase = 'idle'
    isRecording.value = false
    if (wasStarting) {
      settleStartError(new Error('已取消录音'))
    }
    settleStopError(new Error('已取消录音'))
    voiceRecorder.cancel()
  }

  /**
   * 上传 WAV 并取回转写文本。
   *
   * 注意 filename 必须带 `.wav`：后端 `OssServiceImpl.uploadFile` 按**文件名后缀**决定扩展名，
   * 且不做转码，直接把文件交给 DashScope paraformer-v2。
   *
   * @param {Blob} wavBlob
   * @param {object} params { path, name, token, formData, timeout }
   * @returns {Promise<any>} 后端 data（可能是纯文本字符串，也可能是对象）
   */
  async function transcribe(
    wavBlob,
    { path, name = 'file', token = '', formData = {}, timeout } = {}
  ) {
    if (!path) throw new Error('transcribe 需要指定接口路径')
    if (!wavBlob || wavBlob.size === 0) throw new Error('录音内容为空，请重新录制')

    isTranscribing.value = true
    try {
      return await uploadFile({
        base: API_BASE,
        path,
        file: wavBlob,
        name,
        filename: 'voice.wav',
        formData,
        token,
        timeout: timeout || 120000
      })
    } finally {
      isTranscribing.value = false
    }
  }

  /** 一步到位：结束录音 → 转码 → 上传转写。失败时抛错，由页面决定是否降级到文字输入。 */
  async function finishAndTranscribe(params) {
    const res = await finish()
    if (res && res.tooShort) {
      return res
    }
    return transcribe(res.wavBlob, params)
  }

  /** 组件卸载时必须收敛录音，避免麦克风持续占用 */
  onUnmounted(() => {
    if (phase !== 'idle') {
      currentSessionId++
      const wasStarting = phase === 'starting'
      phase = 'idle'
      isRecording.value = false
      if (wasStarting) {
        settleStartError(new Error('已取消录音'))
      }
      settleStopError(new Error('已取消录音'))
      voiceRecorder.cancel()
    }
  })

  return {
    supported,
    unsupportedReason,
    isRecording,
    isTranscribing,
    start,
    finish,
    cancel,
    transcribe,
    finishAndTranscribe
  }
}
