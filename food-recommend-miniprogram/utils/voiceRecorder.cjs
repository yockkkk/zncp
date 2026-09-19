/**
 * 智味餐饮系统 - 全局统一录音状态机控制器 (Robust Voice Recorder Manager)
 * 彻底解决微信小程序原生 RecorderManager 单例冲突、异步竞态卡死、audio is recording 重入报错
 */

const STATE = {
  IDLE: 'IDLE',
  STARTING: 'STARTING',
  RECORDING: 'RECORDING',
  STOPPING: 'STOPPING'
}

class VoiceRecorderManager {
  constructor() {
    this.state = STATE.IDLE
    this.activeCaller = null // 'dining' | 'copilot'
    this.pendingStop = false
    this.pendingCancel = false
    this.recordStartTime = 0
    this.callbacks = null
    this.recorder = null
    this.maxDurationTimer = null
    this.safetyHealTimer = null
    this.hasAuth = false

    this._initNativeRecorder()
  }

  _initNativeRecorder() {
    if (typeof wx === 'undefined' || !wx.getRecorderManager) {
      return
    }
    try {
      this.recorder = wx.getRecorderManager()
      if (!this.recorder) return

      this.recorder.onStart(() => {
        this.state = STATE.RECORDING
        this.recordStartTime = Date.now()

        if (this.callbacks && typeof this.callbacks.onStart === 'function') {
          this.callbacks.onStart()
        }

        // 核心竞态保护：如果用户在底层启动完成前就已松手，立即触发停止
        if (this.pendingStop || this.pendingCancel) {
          const isCancel = this.pendingCancel
          this.pendingStop = false
          this.pendingCancel = false
          this._executeStop(isCancel)
        }
      })

      this.recorder.onStop((res) => {
        this._clearTimers()
        const wasCancelled = this.pendingCancel
        const caller = this.activeCaller
        const cb = this.callbacks

        this.state = STATE.IDLE
        this.activeCaller = null
        this.pendingStop = false
        this.pendingCancel = false
        this.callbacks = null

        if (wasCancelled) {
          if (cb && typeof cb.onCancel === 'function') cb.onCancel()
          return
        }

        if (cb && typeof cb.onStop === 'function') {
          cb.onStop(res, caller)
        }
      })

      this.recorder.onError((err) => {
        console.warn('[VoiceRecorderManager] 录音原生异常:', err)
        this._clearTimers()
        const cb = this.callbacks

        // 自愈复位：若提示已有录音在进行，主动尝试 stop 一次恢复单例
        if (err && err.errMsg && err.errMsg.includes('audio is recording')) {
          try {
            this.recorder.stop()
          } catch (e) {
            // ignore
          }
        }

        this.state = STATE.IDLE
        this.activeCaller = null
        this.pendingStop = false
        this.pendingCancel = false
        this.callbacks = null

        if (cb && typeof cb.onError === 'function') {
          cb.onError(err)
        }
      })

      this.recorder.onPause && this.recorder.onPause(() => {
        if (this.callbacks && typeof this.callbacks.onPause === 'function') {
          this.callbacks.onPause()
        }
      })

      this.recorder.onResume && this.recorder.onResume(() => {
        if (this.callbacks && typeof this.callbacks.onResume === 'function') {
          this.callbacks.onResume()
        }
      })
    } catch (e) {
      console.warn('[VoiceRecorderManager] 初始化失败:', e)
    }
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

  isSupported() {
    return !!(typeof wx !== 'undefined' && wx.getRecorderManager)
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

  /**
   * 启动录音
   * @param {string} caller - 'dining' | 'copilot'
   * @param {object} options - 录音参数
   * @param {object} callbacks - { onStart, onStop, onError, onCancel }
   */
  start(caller, options = {}, callbacks = {}) {
    if (!this.recorder) {
      this._initNativeRecorder()
    }
    if (!this.recorder) {
      this.state = STATE.RECORDING
      if (callbacks.onStart) callbacks.onStart()
      return
    }

    // 强防重入：若当前已在录音，先安全复位
    if (this.state !== STATE.IDLE) {
      console.warn('[VoiceRecorderManager] 状态非空闲，先强制复位当前录音:', this.state)
      try {
        this.recorder.stop()
      } catch (e) {
        // ignore
      }
      this.state = STATE.IDLE
    }

    this.activeCaller = caller
    this.callbacks = callbacks
    this.pendingStop = false
    this.pendingCancel = false
    this.state = STATE.STARTING

    const recordOptions = {
      duration: options.duration || 30000,
      sampleRate: options.sampleRate || 16000,
      numberOfChannels: options.numberOfChannels || 1,
      encodeBitRate: options.encodeBitRate || 96000,
      format: options.format || 'mp3'
    }

    // 30秒最大保护定时器
    this._clearTimers()
    this.maxDurationTimer = setTimeout(() => {
      console.info('[VoiceRecorderManager] 达到最大录音时长，自动停止')
      this.stop()
    }, recordOptions.duration + 500)

    try {
      this.recorder.start(recordOptions)
    } catch (err) {
      console.warn('[VoiceRecorderManager] recorder.start 同步抛错:', err)
      this.state = STATE.IDLE
      this.activeCaller = null
      if (callbacks.onError) callbacks.onError(err)
    }
  }

  /**
   * 正常停止录音并发送
   */
  stop() {
    this._executeStop(false)
  }

  /**
   * 取消录音（不发送）
   */
  cancel() {
    this._executeStop(true)
  }

  _executeStop(isCancel) {
    if (this.state === STATE.IDLE) {
      return
    }

    if (this.state === STATE.STARTING) {
      // 启动中用户已松开手：打上待停止标记，等待 onStart 触发后立即停止
      if (isCancel) {
        this.pendingCancel = true
      } else {
        this.pendingStop = true
      }
      return
    }

    if (this.state === STATE.RECORDING) {
      this.state = STATE.STOPPING
      if (isCancel) {
        this.pendingCancel = true
      }

      // 3秒安全自愈定时器：防止原生无任何 onStop 回调导致 UI 永久死锁
      this.safetyHealTimer = setTimeout(() => {
        if (this.state !== STATE.IDLE) {
          console.warn('[VoiceRecorderManager] 安全自愈触发：原生 onStop 超时未响应，强制复位')
          const cb = this.callbacks
          this.state = STATE.IDLE
          this.activeCaller = null
          this.pendingStop = false
          this.pendingCancel = false
          this.callbacks = null
          if (cb && cb.onError) cb.onError(new Error('录音停止超时'))
        }
      }, 3000)

      if (this.recorder && typeof this.recorder.stop === 'function') {
        try {
          this.recorder.stop()
        } catch (err) {
          console.warn('[VoiceRecorderManager] recorder.stop 异常:', err)
          this.state = STATE.IDLE
          this.activeCaller = null
          if (this.callbacks && this.callbacks.onError) {
            this.callbacks.onError(err)
          }
        }
      } else {
        this.state = STATE.IDLE
        this.activeCaller = null
      }
    }
  }
}

// 导出全局单例
const voiceRecorder = new VoiceRecorderManager()
module.exports = voiceRecorder
