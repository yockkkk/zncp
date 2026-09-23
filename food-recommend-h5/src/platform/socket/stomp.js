/**
 * STOMP 1.2 帧编解码（纯函数，无 WebSocket 依赖，便于单测）。
 *
 * 移植自小程序 `utils/waiterSocket.js` 的帧处理，并补上原实现缺失的部分：
 *  - 原实现只解析 MESSAGE 帧（`waiterSocket.js:28-50`），这里统一解析任意命令，
 *    使 ERROR / RECEIPT 能被识别而不是静默丢弃
 *  - 原实现按整条消息当单帧处理，这里按 NUL 分隔切帧，兼容粘包
 *  - 原 `buildWsUrl()` 在模块加载时固化了 BASE_URL（`waiterSocket.js:53`），
 *    Web 端改为调用时传入，避免运行时切换环境不生效
 */

const NULL_CHAR = '\0'
const HEARTBEAT_INTERVAL_MS = 20000

/** 构造 CONNECT 帧（带可选 Bearer 令牌） */
export function buildConnectFrame(token) {
  const headers = [
    'CONNECT',
    'accept-version:1.2',
    `heart-beat:${HEARTBEAT_INTERVAL_MS},${HEARTBEAT_INTERVAL_MS}`
  ]
  if (token) {
    headers.push(`Authorization:Bearer ${token}`)
  }
  return `${headers.join('\n')}\n\n${NULL_CHAR}`
}

/** 构造 SUBSCRIBE 帧（订阅门店服务员事件主题） */
export function buildSubscribeFrame(storeId, subscriptionId) {
  return [
    'SUBSCRIBE',
    `id:${subscriptionId || 'waiter-store-events'}`,
    `destination:/topic/store/${storeId}/waiters`,
    '',
    NULL_CHAR
  ].join('\n')
}

/** 客户端心跳帧 */
export const HEARTBEAT_FRAME = '\n'

/**
 * 把一段原始文本切成若干 STOMP 帧。
 * @returns {Array<{command: string, headers: Record<string,string>, body: string}>}
 */
export function parseFrames(rawFrame) {
  if (!rawFrame) return []
  const text = String(rawFrame)
  if (!text.trim()) return []

  const frames = []
  for (const chunk of text.split(NULL_CHAR)) {
    const frame = chunk.replace(/^\n+/, '')
    if (!frame.trim()) continue

    const bodyStart = frame.indexOf('\n\n')
    const headerPart = bodyStart < 0 ? frame : frame.slice(0, bodyStart)
    const body = bodyStart < 0 ? '' : frame.slice(bodyStart + 2)

    const lines = headerPart.split('\n').filter((line) => line.length > 0)
    if (lines.length === 0) continue

    const command = lines[0].trim()
    const headers = {}
    for (let i = 1; i < lines.length; i += 1) {
      const sep = lines[i].indexOf(':')
      if (sep > 0) {
        headers[lines[i].slice(0, sep).trim()] = lines[i].slice(sep + 1).trim()
      }
    }
    frames.push({ command, headers, body: body.trim() })
  }
  return frames
}

/**
 * 解析 MESSAGE 帧负载为业务事件对象。
 * 原实现的 `parseMessageFrame` 语义等价，仅改为可传入已解析的帧。
 */
export function parseMessageFrame(rawFrame) {
  const frames = parseFrames(rawFrame)
  const message = frames.find((f) => f.command === 'MESSAGE')
  if (!message || !message.body) return null
  try {
    return JSON.parse(message.body)
  } catch (e) {
    console.warn('[stomp] 事件负载解析失败:', e)
    return null
  }
}

/** 判断帧是否为 CONNECTED（握手完成） */
export function isConnectedFrame(rawFrame) {
  return parseFrames(rawFrame).some((f) => f.command === 'CONNECTED')
}

/** 提取 ERROR 帧描述，供上层记日志/提示 */
export function extractError(rawFrame) {
  const frame = parseFrames(rawFrame).find((f) => f.command === 'ERROR')
  if (!frame) return null
  return { message: frame.headers.message || '', body: frame.body }
}

/** 由 HTTP(S) 基址推导 WebSocket 地址 */
export function toWsUrl(base) {
  const clean = String(base || '').replace(/\/+$/, '')
  return `${clean.replace(/^http/i, 'ws')}/ws`
}

export const STOMP_CONSTANTS = { NULL_CHAR, HEARTBEAT_INTERVAL_MS }
