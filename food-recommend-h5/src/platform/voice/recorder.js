/**
 * 录音状态机（MediaRecorder 版）。
 *
 * 对应小程序的 `utils/voiceRecorder.js`：保留其对外契约 —— 状态机
 * IDLE → STARTING → RECORDING → STOPPING、`start(caller, options, callbacks)` /
 * `stop()` / `cancel()`、以及 `onStart / onStop / onCancel / onError` 回调语义，
 * 并把"启动未完成即松手"的竞态保护（pendingStop / pendingCancel）一并保留。
 *
 * 与小程序实现的差异（Web 无对应能力，故删除或改写）：
 *  - 微信原生录音单例冲突、"audio is recording" 自愈逻辑：Web 不存在，改为 getUserMedia 直接失败
 *  - 微信 `onStop(res)` 的 `res.tempFilePath`：Web 改为 `res.blob`（再由 wav.js 转 16k 单声道 WAV）
 *  - 权限：浏览器首次会弹授权框，被拒后需用户在浏览器设置里恢复，因此失败即 onError
 */

export const STATE = {
  IDLE: 'IDLE',
  STARTING: 'STARTING',
  RECORDING: 'RECORDING',
  STOPPING: 'STOPPING'
}

/** 依浏览器支持情况挑选可用的录音容器格式 */
function pickMimeType() {
  if (typeof MediaRecorder === 'undefined') return ''
  const candidates = ['audio/webm;codecs=opus', 'audio/webm', 'audio/mp4', 'audio/ogg;codecs=opus']
  for (const type of candidates) {
    try {
      if (MediaRecorder.isTypeSupported(type)) return type
    } catch (e) {
      /* 忽略，继续尝试下一个 */
    }
  }
  return ''
}

class VoiceRecorderManager {
  constructor() {
    this.state = STATE.IDLE
    this.activeCaller = null
    this.pendingStop = false
    this.pendingCancel = false
    this.recordStartTime = 0
    this.callbacks = null
    this.mediaRecorder = null
    this.stream = null
    this.chunks = []
    this.maxDurationTimer = null
    this.safetyHealTimer = null
  }

  /** 浏览器能力检测：决定是否降级到文字输入 */
  isSupported() {
    if (typeof navigator === 'undefined' || !navigator.mediaDevices) return false
    if (typeof navigator.mediaDevices.getUserMedia !== 'function') return false
    return typeof MediaRecorder !== 'undefined'
  }

  isRecording() {
    return this.state === STATE.RECORDING || this.state === STATE.STARTING
  }

  getCurrentState() {
    return this.state
  }

  getActiveCaller() {
    return this.activeCaller
  }

  _clearTimers() {
    if (this.maxDurationTimer) {
      clearTimeout(this.maxDurationTimer)
      this.maxDurationTimer = null
    }
    if (this.safetyHealTimer) {
      clearTimeout(this.safetyHealTimer)
      this.safetyHealTimer = null
    }
  }

  _releaseStream() {
    if (this.stream) {
      try {
        this.stream.getTracks().forEach((track) => track.stop())
      } catch (e) {
        /* ignore */
      }
      this.stream = null
    }
    this.mediaRecorder = null
    this.chunks = []
  }

  _resetIdle() {
    this._clearTimers()
    this.state = STATE.IDLE
    this.activeCaller = null
    this.pendingStop = false
    this.pendingCancel = false
    this.callbacks = null
  }

  /**
   * 启动录音
   * @param {'dining'|'copilot'|'waiter'} caller 调用方标识
   * @param {object} options { duration }
   * @param {object} callbacks { onStart, onStop, onCancel, onError }
   */
  start(caller, options = {}, callbacks = {}) {
    if (!this.isSupported()) {
      if (callbacks.onError) {
        callbacks.onError(new Error('当前浏览器不支持录音，请使用文字输入'))
      }
      return
    }

    // 强防重入：若当前非空闲，先安全复位（对齐小程序实现）
    if (this.state !== STATE.IDLE) {
      this.cancel()
    }

    this.activeCaller = caller
    this.callbacks = callbacks
    this.pendingStop = false
    this.pendingCancel = false
    this.state = STATE.STARTING
    this.chunks = []

    const maxDuration = options.duration || 30000

    this._clearTimers()
    this.maxDurationTimer = setTimeout(() => {
      this.stop()
    }, maxDuration + 500)

    navigator.mediaDevices
      // 只传 {audio:true}：16kHz/单声道的重采样由 wav.js 在前端完成，
      // 这里若带上 sampleRate/channelCount 等约束，在部分 Android WebView/机型上会抛
      // OverconstrainedError 而直接失败（同机另一个已成功的壳项目用的就是裸 audio:true）。
      .getUserMedia({ audio: true })
      .then((stream) => {
        // 启动途中用户已取消：丢弃流并回报取消
        if (this.pendingCancel) {
          try {
            stream.getTracks().forEach((track) => track.stop())
          } catch (e) {
            /* ignore */
          }
          this._resetIdle()
          if (callbacks.onCancel) callbacks.onCancel()
          return
        }
        // 启动途中被另一次 start() 抢占（activeCaller 变了 / 已不在 STARTING）：丢弃这条流。
        // ⚠️ 必须回报，不能只 return —— 否则本次调用的 Promise 永不 settle，
        // 上层 UI 会永久卡在"启动中"（长按后既不录音也无法再触发）。
        // 用这个调用**自己的** callbacks（不是 this.callbacks，后者可能已被新调用覆盖）。
        if (this.activeCaller !== caller || this.state !== STATE.STARTING) {
          try {
            stream.getTracks().forEach((track) => track.stop())
          } catch (e) {
            /* ignore */
          }
          if (callbacks.onCancel) callbacks.onCancel()
          return
        }

        this.stream = stream
        const mimeType = pickMimeType()
        try {
          this.mediaRecorder = mimeType
            ? new MediaRecorder(stream, { mimeType })
            : new MediaRecorder(stream)
        } catch (e) {
          this._releaseStream()
          this._resetIdle()
          if (callbacks.onError) callbacks.onError(new Error('录音初始化失败'))
          return
        }

        this.mediaRecorder.ondataavailable = (event) => {
          if (event.data && event.data.size > 0) this.chunks.push(event.data)
        }

        this.mediaRecorder.onerror = (event) => {
          const err = (event && event.error) || new Error('录音异常')
          this._releaseStream()
          const cb = this.callbacks
          this._resetIdle()
          if (cb && cb.onError) cb.onError(err)
        }

        this.mediaRecorder.onstop = () => {
          const wasCancelled = this.pendingCancel
          const recordCaller = this.activeCaller
          const cb = this.callbacks
          const duration = this.recordStartTime ? Date.now() - this.recordStartTime : 0
          const blob = new Blob(this.chunks, { type: this.mediaRecorder?.mimeType || 'audio/webm' })

          this._releaseStream()
          this._resetIdle()

          if (wasCancelled) {
            if (cb && cb.onCancel) cb.onCancel()
            return
          }
          if (cb && cb.onStop) {
            cb.onStop({ blob, duration, fileSize: blob.size }, recordCaller)
          }
        }

        try {
          this.mediaRecorder.start()
        } catch (e) {
          this._releaseStream()
          const cb = this.callbacks
          this._resetIdle()
          if (cb && cb.onError) cb.onError(new Error('录音启动失败'))
          return
        }

        this.state = STATE.RECORDING
        this.recordStartTime = Date.now()
        if (callbacks.onStart) callbacks.onStart()

        // 竞态保护：用户在启动完成前就已松手，立即停止
        if (this.pendingStop || this.pendingCancel) {
          const isCancel = this.pendingCancel
          this.pendingStop = false
          this.pendingCancel = false
          if (isCancel) this.cancel()
          else this.stop()
        }
      })
      .catch((err) => {
        const cb = this.callbacks
        this._resetIdle()
        if (cb && cb.onError) {
          const message =
            err && err.name === 'NotAllowedError'
              ? '麦克风权限被拒绝，请改用文字输入'
              : '无法访问麦克风，请改用文字输入'
          cb.onError(new Error(message))
        }
      })
  }

  /** 正常停止并交付录音 */
  stop() {
    this._executeStop(false)
  }

  /** 取消录音（不交付） */
  cancel() {
    this._executeStop(true)
  }

  _executeStop(isCancel) {
    if (this.state === STATE.IDLE) return

    if (this.state === STATE.STARTING) {
      // 原生尚未就绪：打标记，等 getUserMedia 回来后处理
      if (isCancel) this.pendingCancel = true
      else this.pendingStop = true
      return
    }

    if (this.state === STATE.RECORDING) {
      this.state = STATE.STOPPING
      if (isCancel) this.pendingCancel = true

      // 安全自愈：原生 onstop 超时未响应时强制复位，避免 UI 死锁（对齐小程序 3s 自愈）
      this.safetyHealTimer = setTimeout(() => {
        if (this.state !== STATE.IDLE) {
          const cb = this.callbacks
          this._releaseStream()
          this._resetIdle()
          if (cb && cb.onError) cb.onError(new Error('录音停止超时'))
        }
      }, 3000)

      try {
        if (this.mediaRecorder && this.mediaRecorder.state !== 'inactive') {
          this.mediaRecorder.stop()
        } else {
          const cb = this.callbacks
          this._releaseStream()
          this._resetIdle()
          if (cb && cb.onError) cb.onError(new Error('录音已结束'))
        }
      } catch (e) {
        const cb = this.callbacks
        this._releaseStream()
        this._resetIdle()
        if (cb && cb.onError) cb.onError(new Error('录音停止失败'))
      }
    }
  }
}

/** 全局单例，与小程序一致 */
export const voiceRecorder = new VoiceRecorderManager()
