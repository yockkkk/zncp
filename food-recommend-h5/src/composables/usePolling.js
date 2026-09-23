import { ref } from 'vue'

/**
 * 轮询封装（对应小程序 dining.js 的 `startStatusPolling` / `stopStatusPolling`）。
 *
 * 契约：`start()` 先停掉旧定时器再启动（幂等，重复调用不会叠加）；`stop()` 清理。
 * 内部每次 tick 前检查 `isRunning`，避免 stop 后排队中的回调再执行。
 *
 * 注意：本 composable **不注册生命周期钩子**，因为调用方是 Pinia store 而非组件 setup；
 * 由 store 在其 `cleanup()` 中显式 `stop()`，视图 `onUnmounted` 再调用 store 的清理方法，
 * 从而满足"路由离开 / 组件卸载必须停轮询"。
 *
 * @param {() => void | Promise<void>} task 每次 tick 执行的任务
 * @param {number} interval 间隔毫秒，dining 状态轮询为 6000
 */
export function usePolling(task, interval = 6000) {
  let timer = null
  const isRunning = ref(false)

  function stop() {
    if (timer) {
      clearInterval(timer)
      timer = null
    }
    isRunning.value = false
  }

  function start() {
    stop()
    isRunning.value = true
    timer = setInterval(() => {
      if (!isRunning.value) return
      task()
    }, interval)
  }

  return { start, stop, isRunning }
}
