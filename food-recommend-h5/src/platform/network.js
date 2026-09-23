/**
 * 网络状态：对应 wx.onNetworkStatusChange / wx.getNetworkType。
 * 用于服务员 WebSocket 在网络恢复时立即重连（原 waiterSocket.js:175-186）。
 */

/** 订阅网络状态变化，返回取消订阅函数 */
export function onNetworkStatusChange(callback) {
  if (typeof window === 'undefined') return () => {}

  const handleOnline = () => callback({ isConnected: true, networkType: 'wifi' })
  const handleOffline = () => callback({ isConnected: false, networkType: 'none' })

  window.addEventListener('online', handleOnline)
  window.addEventListener('offline', handleOffline)

  return () => {
    window.removeEventListener('online', handleOnline)
    window.removeEventListener('offline', handleOffline)
  }
}

export function isConnected() {
  if (typeof navigator === 'undefined' || typeof navigator.onLine !== 'boolean') return true
  return navigator.onLine
}
