/**
 * JWT 解析工具（纯函数，便于单测）。
 *
 * 只做一件小事：本地解析 `exp` 判断令牌是否过期，用于路由守卫前置拦截，
 * 避免"守卫放行 → 页面半渲染 → 被 401 弹走"的观感问题。
 * 解析失败时返回"无法判断"，交由后端 401 兜底（与小程序 auth.js 的取舍一致）。
 */

function base64UrlDecode(input) {
  const normalized = String(input).replace(/-/g, '+').replace(/_/g, '/')
  const padded = normalized + '='.repeat((4 - (normalized.length % 4)) % 4)
  const binary = atob(padded)
  // atob 得到的是 Latin-1 字节串，需按 UTF-8 还原中文等字符
  const bytes = new Uint8Array(binary.length)
  for (let i = 0; i < binary.length; i += 1) {
    bytes[i] = binary.charCodeAt(i)
  }
  return new TextDecoder('utf-8').decode(bytes)
}

/**
 * 解析 JWT 的 exp（秒）。无法解析返回 null。
 * @returns {number|null}
 */
export function parseJwtExp(jwt) {
  if (!jwt || typeof jwt !== 'string') return null
  const parts = jwt.split('.')
  if (parts.length < 2) return null
  try {
    const payload = JSON.parse(base64UrlDecode(parts[1]))
    return typeof payload.exp === 'number' ? payload.exp : null
  } catch (e) {
    return null
  }
}

/** 解析 JWT 负载（用于读取 openid / role 等声明），失败返回 null */
export function parseJwtPayload(jwt) {
  if (!jwt || typeof jwt !== 'string') return null
  const parts = jwt.split('.')
  if (parts.length < 2) return null
  try {
    return JSON.parse(base64UrlDecode(parts[1]))
  } catch (e) {
    return null
  }
}

/** 是否已过期。无法解析时返回 false（不本地拒绝） */
export function isTokenExpired(jwt) {
  if (!jwt) return true
  const exp = parseJwtExp(jwt)
  if (exp === null) return false
  return Date.now() >= exp * 1000
}
