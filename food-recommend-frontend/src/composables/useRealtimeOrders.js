import { ref, reactive } from 'vue'
import { useAuthStore } from '../stores/auth'
import { ElNotification } from 'element-plus'

// 全局单例连接与状态
let socket = null
let heartbeatTimer = null
let reconnectTimer = null
const isConnected = ref(false)
const lastEvent = ref(null)
const rushedOrderIds = reactive(new Set())
const listeners = new Set()

const getWsUrl = () => {
  if (typeof window === 'undefined') return ''
  const loc = window.location
  const protocol = loc.protocol === 'https:' ? 'wss:' : 'ws:'
  return `${protocol}//${loc.host}/ws`
}

const playChime = (type = 'default') => {
  try {
    const AudioContext = window.AudioContext || window.webkitAudioContext
    if (!AudioContext) return
    const ctx = new AudioContext()
    const osc = ctx.createOscillator()
    const gain = ctx.createGain()

    osc.type = 'sine'
    if (type === 'rush') {
      // 催单警示音：双音脉冲
      osc.frequency.setValueAtTime(880, ctx.currentTime)
      osc.frequency.setValueAtTime(1174.66, ctx.currentTime + 0.1)
    } else {
      // 悦耳清脆提示音
      osc.frequency.setValueAtTime(587.33, ctx.currentTime) // D5
      osc.frequency.setValueAtTime(880, ctx.currentTime + 0.12) // A5
    }

    gain.gain.setValueAtTime(0.2, ctx.currentTime)
    gain.gain.exponentialRampToValueAtTime(0.001, ctx.currentTime + 0.35)

    osc.connect(gain)
    gain.connect(ctx.destination)
    osc.start()
    osc.stop(ctx.currentTime + 0.36)
  } catch (_err) {
    // 忽略未交互前的 AudioContext 限制
  }
}

export const connectRealtimeBus = () => {
  if (typeof window === 'undefined' || !window.WebSocket || socket) return
  const auth = useAuthStore()
  const storeId = auth.user?.storeId || 1
  const wsUrl = getWsUrl()

  try {
    socket = new WebSocket(wsUrl)
  } catch (err) {
    console.warn('[RealtimeBus] WebSocket initialization failed:', err)
    return
  }

  socket.onopen = () => {
    const connectFrame = `CONNECT\naccept-version:1.2\nheart-beat:20000,20000\nAuthorization:Bearer ${auth.token || ''}\n\n\0`
    socket.send(connectFrame)

    if (heartbeatTimer) clearInterval(heartbeatTimer)
    heartbeatTimer = setInterval(() => {
      if (socket && socket.readyState === WebSocket.OPEN) {
        socket.send('\n')
      }
    }, 20000)
  }

  socket.onmessage = (e) => {
    const raw = e.data
    if (!raw || raw === '\n') return

    if (raw.startsWith('CONNECTED')) {
      isConnected.value = true
      const subFrame = `SUBSCRIBE\nid:realtime-orders-sub\ndestination:/topic/store/${storeId}/waiters\n\n\0`
      socket.send(subFrame)
      return
    }

    if (raw.startsWith('MESSAGE')) {
      const bodyStart = raw.indexOf('\n\n')
      if (bodyStart < 0) return
      const body = raw
        .slice(bodyStart + 2)
        .replace(/\0+$/g, '')
        .trim()
      if (!body) return
      try {
        const event = JSON.parse(body)
        handleEvent(event)
      } catch (parseErr) {
        console.warn('[RealtimeBus] Event parse error:', parseErr)
      }
    }
  }

  socket.onclose = () => {
    isConnected.value = false
    cleanupSocket()
    reconnectTimer = setTimeout(() => {
      connectRealtimeBus()
    }, 5000)
  }

  socket.onerror = (err) => {
    console.warn('[RealtimeBus] WebSocket error:', err)
    try {
      socket.close()
    } catch (_e) {}
  }
}

const cleanupSocket = () => {
  if (heartbeatTimer) {
    clearInterval(heartbeatTimer)
    heartbeatTimer = null
  }
  if (reconnectTimer) {
    clearTimeout(reconnectTimer)
    reconnectTimer = null
  }
  if (socket) {
    socket.onopen = null
    socket.onmessage = null
    socket.onclose = null
    socket.onerror = null
    try {
      socket.close()
    } catch (_e) {}
    socket = null
  }
}

const handleEvent = (event) => {
  if (!event) return
  const eventType = event.eventType || event.type
  lastEvent.value = { ...event, eventType, _time: Date.now() }

  // 1. 顾客下单通知
  if (eventType === 'CUSTOMER_ORDER') {
    playChime('order')
    const table = event.tableNumber ? `${event.tableNumber} 桌` : '餐桌'
    const qty = event.totalQuantity ? `（共 ${event.totalQuantity} 份菜品）` : ''
    ElNotification({
      title: '🛎️ 收到新点单',
      message: `${table} 刚刚提交了新点单 ${qty}，已同步至点单中心与后厨！`,
      type: 'success',
      duration: 4000
    })
  }

  // 2. 加急催单通知
  if (eventType === 'DISH_RUSH') {
    playChime('rush')
    const table = event.tableNumber ? `${event.tableNumber} 桌` : '餐桌'
    if (event.orderIds && Array.isArray(event.orderIds)) {
      event.orderIds.forEach((id) => rushedOrderIds.add(id))
    }
    ElNotification({
      title: '🔥 加急催单提醒',
      message: `${table} 发起了加急催菜提醒！请后厨优先制作并传菜！`,
      type: 'warning',
      duration: 6000
    })
  }

  // 3. 菜品状态流转通知
  if (eventType === 'DISH_STATUS_CHANGED') {
    const table = event.tableNumber ? `${event.tableNumber} 桌` : ''
    const dish = event.dishName || '菜品'

    if (event.newStatus === 'READY') {
      playChime('ready')
      ElNotification({
        title: '🍳 后厨出餐完成',
        message: `${table} 的【${dish}】已出餐完成，请服务员及时传菜！`,
        type: 'info',
        duration: 4000
      })
    }
  }

  // 4. 广播给所有已注册监听器
  listeners.forEach((callback) => {
    try {
      callback(event, eventType)
    } catch (err) {
      console.error('[RealtimeBus] Listener callback error:', err)
    }
  })
}

export function useRealtimeOrders() {
  const subscribe = (callback) => {
    listeners.add(callback)
    return () => listeners.delete(callback)
  }

  const isRushed = (orderId) => rushedOrderIds.has(orderId)

  const clearRush = (orderId) => rushedOrderIds.delete(orderId)

  return {
    isConnected,
    lastEvent,
    rushedOrderIds,
    isRushed,
    clearRush,
    subscribe,
    connect: connectRealtimeBus,
    disconnect: cleanupSocket
  }
}
