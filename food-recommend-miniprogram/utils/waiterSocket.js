const config = require('../config')

const NULL_CHAR = '\0'
const HEARTBEAT_INTERVAL_MS = 20000

function buildConnectFrame(token) {
  const headers = [
    'CONNECT',
    'accept-version:1.2',
    'heart-beat:20000,20000'
  ]
  if (token) {
    headers.push(`Authorization:Bearer ${token}`)
  }
  return `${headers.join('\n')}\n\n${NULL_CHAR}`
}

function buildSubscribeFrame(storeId, subscriptionId) {
  return [
    'SUBSCRIBE',
    `id:${subscriptionId || 'waiter-store-events'}`,
    `destination:/topic/store/${storeId}/waiters`,
    '',
    NULL_CHAR
  ].join('\n')
}

function parseMessageFrame(rawFrame) {
  if (!rawFrame || rawFrame === '\n') {
    return null
  }
  const frame = String(rawFrame).replace(/\0+$/g, '')
  if (!frame.startsWith('MESSAGE')) {
    return null
  }
  const bodyStart = frame.indexOf('\n\n')
  if (bodyStart < 0) {
    return null
  }
  const body = frame.slice(bodyStart + 2).trim()
  if (!body) {
    return null
  }
  try {
    return JSON.parse(body)
  } catch (e) {
    console.warn('WebSocket event parse failed:', e)
    return null
  }
}

function buildWsUrl() {
  return config.BASE_URL.replace(/^http/i, 'ws') + '/ws'
}

function createWaiterSocket(options) {
  const storeId = options && options.storeId
  const token = options && options.token
  const onEvent = options && options.onEvent
  const onStateChange = options && options.onStateChange
  const onReconnect = options && options.onReconnect
  let socketTask = null
  let heartbeatTimer = null
  let reconnectTimer = null
  let reconnectAttempts = 0
  let connected = false
  let stompReady = false
  let explicitlyClosed = false

  function setState(state) {
    if (typeof onStateChange === 'function') {
      onStateChange(state)
    }
  }

  function send(data) {
    if (socketTask && connected) {
      socketTask.send({ data })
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

  function scheduleReconnect() {
    if (explicitlyClosed || !storeId || reconnectTimer) {
      return
    }
    reconnectAttempts++
    // 指数退避重连：2s, 4s, 8s, 最大 15s
    const delay = Math.min(15000, Math.pow(2, Math.min(reconnectAttempts, 4)) * 1000)
    console.log(`[WebSocket] Scheduling reconnect attempt #${reconnectAttempts} in ${delay}ms`)
    setState('reconnecting')
    reconnectTimer = setTimeout(() => {
      reconnectTimer = null
      connect()
    }, delay)
  }

  function close() {
    explicitlyClosed = true
    stopReconnect()
    stopHeartbeat()
    connected = false
    stompReady = false
    if (socketTask) {
      socketTask.close()
      socketTask = null
    }
    setState('closed')
  }

  function connect() {
    if (!storeId || socketTask) {
      return
    }
    explicitlyClosed = false
    setState('connecting')
    socketTask = wx.connectSocket({
      url: buildWsUrl(),
      header: {
        'Bypass-Tunnel-Reminder': 'true'
      }
    })

    socketTask.onOpen(() => {
      connected = true
      setState('connected')
      send(buildConnectFrame(token))
    })

    socketTask.onMessage((message) => {
      if (!stompReady && String(message.data || '').startsWith('CONNECTED')) {
        stompReady = true
        setState('subscribed')
        send(buildSubscribeFrame(storeId))
        heartbeatTimer = setInterval(() => send('\n'), HEARTBEAT_INTERVAL_MS)
        if (reconnectAttempts > 0) {
          console.log('[WebSocket] Reconnected successfully. Triggering compensation callback.')
          reconnectAttempts = 0
          if (typeof onReconnect === 'function') {
            onReconnect()
          }
        }
        return
      }
      const event = parseMessageFrame(message.data)
      if (event && typeof onEvent === 'function') {
        onEvent(event)
      }
    })

    socketTask.onError((err) => {
      console.warn('Waiter WebSocket error:', err)
      setState('error')
    })

    socketTask.onClose(() => {
      stopHeartbeat()
      connected = false
      stompReady = false
      socketTask = null
      setState('closed')
      if (!explicitlyClosed) {
        scheduleReconnect()
      }
    })
  }

  // 监听网络状态自动恢复重连
  if (typeof wx !== 'undefined' && wx.onNetworkStatusChange) {
    try {
      wx.onNetworkStatusChange((res) => {
        if (res.isConnected && !connected && !explicitlyClosed) {
          console.log('[WebSocket] Network restored. Reconnecting immediately.')
          stopReconnect()
          connect()
        }
      })
    } catch (ignored) {}
  }

  return { connect, close }
}

module.exports = {
  buildConnectFrame,
  buildSubscribeFrame,
  parseMessageFrame,
  createWaiterSocket
}
