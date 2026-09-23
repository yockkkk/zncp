/**
 * 打字机 / 思维链揭示 / 思考文案轮播动画（对应小程序 dining.js 的
 * `_playCopilotMessageAnimation` / `_buildTypingAssistantMessage` / `_startThinkingRotation`）。
 *
 * 与原实现的差异（用户明确要求"行为等价，但不要每帧重建整个数组"）：
 *  - 原实现每帧 `setData({ copilotMessages: msgs.slice() })` 整体替换数组；
 *  - 这里只通过回调把「增量文本 / 揭示到第几条」交回 store，由 store **原地修改**那条消息对象
 *    （`copilotMessages[i].content = partial`），Vue 的深层响应式即可精准触发更新，
 *    数组本身稳定不变。时序与步长完全对齐原实现：
 *      · 思维链：每 350ms 揭示一条；
 *      · 正文：每 30ms 输出 step 个字符，step = clamp(ceil(剩余/60), 1, 4)（约 2s 打完）。
 *
 * 所有定时器在 `clear()` 中统一清理，供 store 在隐藏 / 卸载 / 新动画开始前调用。
 */
export function useTypewriter() {
  let traceTimer = null
  let typeTimer = null
  let rotateTimer = null

  function clearTimers() {
    if (traceTimer) {
      clearInterval(traceTimer)
      traceTimer = null
    }
    if (typeTimer) {
      clearInterval(typeTimer)
      typeTimer = null
    }
  }

  function stopRotation() {
    if (rotateTimer) {
      clearInterval(rotateTimer)
      rotateTimer = null
    }
  }

  function clear() {
    clearTimers()
    stopRotation()
  }

  /**
   * 播放一条助手消息动画。
   * @param {object} opts
   * @param {number} [opts.traceCount=0] 思维链步骤数，>0 时先逐条揭示
   * @param {string} [opts.text='']      正文全文
   * @param {(index:number)=>void} [opts.onTraceStep] 揭示第 index 条（0 基）步骤
   * @param {(partial:string)=>void} opts.onType       正文增量回调
   * @param {()=>void} opts.onFinish                   动画收尾回调
   */
  function play({ traceCount = 0, text = '', onTraceStep, onType, onFinish }) {
    clearTimers()
    const fullText = String(text == null ? '' : text)
    let typeIdx = 0

    const startTyping = () => {
      typeTimer = setInterval(() => {
        const step = Math.min(4, Math.max(1, Math.ceil((fullText.length - typeIdx) / 60)))
        typeIdx = Math.min(fullText.length, typeIdx + step)
        if (onType) onType(fullText.slice(0, typeIdx))
        if (typeIdx >= fullText.length) {
          clearTimers()
          if (onFinish) onFinish()
        }
      }, 30)
    }

    if (traceCount > 0) {
      let traceIdx = 0
      traceTimer = setInterval(() => {
        traceIdx += 1
        if (onTraceStep) onTraceStep(traceIdx - 1)
        if (traceIdx >= traceCount) {
          clearInterval(traceTimer)
          traceTimer = null
          startTyping()
        }
      }, 350)
    } else {
      startTyping()
    }
  }

  /**
   * 思考文案轮播：立即展示第一条，随后每 interval 毫秒切换一条。
   * @param {object} opts
   * @param {string[]} opts.phrases
   * @param {number} [opts.interval=1800]
   * @param {(phrase:string)=>void} opts.onPhrase
   */
  function startRotation({ phrases, interval = 1800, onPhrase }) {
    stopRotation()
    if (!phrases || phrases.length === 0) return
    onPhrase(phrases[0])
    let index = 0
    rotateTimer = setInterval(() => {
      index = (index + 1) % phrases.length
      onPhrase(phrases[index])
    }, interval)
  }

  return { play, startRotation, stopRotation, clear }
}
