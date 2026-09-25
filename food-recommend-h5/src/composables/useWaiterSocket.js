import { ref, getCurrentScope, onScopeDispose } from 'vue'
import { getWsBase } from '../api/client'
import { onNetworkStatusChange } from '../platform/network'
import {
  buildConnectFrame,
  buildSubscribeFrame,
  parseFrames,
  toWsUrl,
  HEARTBEAT_FRAME,
  STOMP_CONSTANTS
} from '../platform/socket/stomp'

/**
 * 服务员端 STOMP over WebSocket 实时通道。
 *
 * 逐段对标小程序 `utils/waiterSocket.js`（`createWaiterSocket`）：
 *  - 连接：原生 `WebSocket` → `${ws(s)}://{host}/ws`（地址由 `toWsUrl(getWsBase())` 推导）
 *  - 握手：`onopen` 发 `CONNECT`（带 `Authorization: Bearer <token>`），收到 `CONNECTED` 后
 *    发 `SUBSCRIBE /topic/store/{storeId}/waiters` 并启动 20s 心跳（发 `'\n'`）
 *  - 重连：指数退避 2s / 4s / 8s / 15s（上限 15s），对齐 `waiterSocket.js:96-109`
 *  - 补偿：重连成功（`reconnectAttempts > 0`）回调 `onReconnect` 供页面补拉订单（`:149-155`）
 *  - 网络：`onNetworkStatusChange` 恢复联网时立即重连（`:175-186`）
 *  - 清理：组件卸载 / effect scope 销毁时 `close()`，清心跳、重连定时器与网络监听
 *
 * 相对原实现修掉的两处缺陷（在 `platform/socket/stomp.js` 内实现）：
 *  - `buildWsUrl()` 改为运行时读取（原 `waiterSocket.js:53` 固化了模块加载时的 BASE_URL）
 *  - 补 `ERROR` / `RECEIPT` 帧处理（原只处理 `MESSAGE`，`:28-50`）
 *
 * 浏览器限制：`WebSocket` 构造函数无法自定义请求头，原小程序 `wx.connectSocket` 携带的
 * `Bypass-Tunnel-Reminder` 头无对应能力（该头仅本地隧道调试用，可忽略）。鉴权改由 STOMP
 * `CONNECT` 帧内的 `Authorization` 完成 —— 与后端 `WebSocketAuthChannelInterceptor` 的约定一致。
 *
 * @param {object} options
 * @param {string|number} options.storeId 门店 id（订阅主题用）
 * @param {string} [options.token] 员工 JWT
 * @param {(event: object) => void} [options.onEvent] 业务事件回调
 * @param {() => void} [options.onReconnect] 重连成功后的补偿回调
 * @returns {{ state: import('vue').Ref<string>, connect: () => void, close: () => void }}
 */
export function useWaiterSocket(options = {}) {
  const storeId = options.storeId
  const token = options.token
  const onEvent = options.onEvent
  const onReconnect = options.onReconnect

  /** 'idle' | 'connecting' | 'connected' | 'subscribed' | 'reconnecting' | 'error' | 'closed' */
  const state = ref('idle')

  let socket = null
  let heartbeatTimer = null
  let reconnectTimer = null
  let reconnectAttempts = 0
  let connected = false
  let stompReady = false
  let explicitlyClosed = false
  let unsubscribeNetwork = null

  function setState(next) {
    state.value = next
  }

  function send(data) {
    if (socket && socket.readyState === WebSocket.OPEN) {
      socket.send(data)
    }
  }

  function stopHeartbeat() {
    if (heartbeatTimer) {
      clearInterval(heartbeatTimer)
      heartbeatTimer = null
    }
  }

  function stopReconnect() {
    if (reconnectTimer) {
      clearTimeout(reconnectTimer)
      reconnectTimer = null
    }
  }

  /** 摘掉所有回调后关闭，避免 close() 触发 onclose 里的重连调度 */
  function teardownSocket() {
    if (!socket) return
    socket.onopen = null
    socket.onmessage = null
    socket.onerror = null
    socket.onclose = null
    try {
      socket.close()
    } catch (e) {
      console.warn('[waiter-socket] 关闭连接失败:', e)
    }
    socket = null
  }

  function scheduleReconnect() {
    if (explicitlyClosed || !storeId || reconnectTimer) {
      return
    }
    reconnectAttempts += 1
    // 指数退避重连：2s, 4s, 8s，最大 15s（对齐 waiterSocket.js:102）
    const delay = Math.min(15000, Math.pow(2, Math.min(reconnectAttempts, 4)) * 1000)
    console.log(`[waiter-socket] 第 ${reconnectAttempts} 次重连将在 ${delay}ms 后发起`)
    setState('reconnecting')
    reconnectTimer = setTimeout(() => {
      reconnectTimer = null
      connect()
    }, delay)
  }

  function startHeartbeat() {
    stopHeartbeat()
    heartbeatTimer = setInterval(() => send(HEARTBEAT_FRAME), STOMP_CONSTANTS.HEARTBEAT_INTERVAL_MS)
  }

  function connect() {
    if (!storeId || socket) {
      return
    }
    if (typeof WebSocket === 'undefined') {
      console.warn('[waiter-socket] 当前环境不支持 WebSocket')
      setState('error')
      return
    }

    explicitlyClosed = false
    setState('connecting')

    try {
      socket = new WebSocket(toWsUrl(getWsBase()))
    } catch (e) {
      console.warn('[waiter-socket] 建立连接失败:', e)
      socket = null
      setState('error')
      scheduleReconnect()
      return
    }

    socket.onopen = () => {
      connected = true
      setState('connected')
      send(buildConnectFrame(token))
    }

    socket.onmessage = (message) => {
      const raw = message && message.data

      // 一个数据块可能包含多个 STOMP 帧（服务端连续推送被 TCP 合包），
      // 必须逐帧处理：否则 CONNECTED+MESSAGE、尤其是 MESSAGE+MESSAGE 粘包时，
      // 后一个事件会被静默丢弃（例如新单提醒与状态更新同时到达）。
      const frames = parseFrames(raw)

      if (!stompReady && frames.some((frame) => frame.command === 'CONNECTED')) {
        stompReady = true
        setState('subscribed')
        send(buildSubscribeFrame(storeId))
        startHeartbeat()
        if (reconnectAttempts > 0) {
          console.log('[waiter-socket] 重连成功，触发补偿刷新')
          reconnectAttempts = 0
          if (typeof onReconnect === 'function') onReconnect()
        }
        // 同一数据块可能已含 MESSAGE 帧，继续向下逐帧解析，不提前 return
      }

      for (const frame of frames) {
        if (frame.command === 'ERROR') {
          console.warn('[waiter-socket] 收到 STOMP ERROR 帧:', frame.headers.message || frame.body)
          continue
        }
        if (frame.command !== 'MESSAGE') continue

        let event = null
        try {
          event = frame.body ? JSON.parse(frame.body) : null
        } catch (e) {
          console.warn('[waiter-socket] 事件负载解析失败:', e)
          continue
        }
        if (event && typeof onEvent === 'function') {
          onEvent(event)
        }
      }
    }

    socket.onerror = () => {
      console.warn('[waiter-socket] 连接发生错误')
      setState('error')
    }

    socket.onclose = () => {
      stopHeartbeat()
      connected = false
      stompReady = false
      socket = null
      setState('closed')
      if (!explicitlyClosed) {
        scheduleReconnect()
      }
    }
  }

  /** 建立连接并注册网络恢复监听（重复调用安全） */
  function start() {
    if (!unsubscribeNetwork) {
      unsubscribeNetwork = onNetworkStatusChange((res) => {
        if (res.isConnected && !connected && !explicitlyClosed) {
          console.log('[waiter-socket] 网络恢复，立即重连')
          stopReconnect()
          connect()
        }
      })
    }
    connect()
  }

  /** 关闭连接并清理全部定时器 / 监听（幂等） */
  function close() {
    explicitlyClosed = true
    stopReconnect()
    stopHeartbeat()
    connected = false
    stompReady = false
    if (unsubscribeNetwork) {
      unsubscribeNetwork()
      unsubscribeNetwork = null
    }
    teardownSocket()
    setState('closed')
  }

  // 组件卸载 / 调用方 effect scope 销毁时自动清理，避免遗留连接与定时器
  if (getCurrentScope()) {
    onScopeDispose(close)
  }

  return { state, connect: start, close }
}
