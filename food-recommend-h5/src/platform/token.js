/**
 * 令牌选路（纯函数）。
 *
 * 小程序把顾客令牌存 `customerToken`、员工令牌存 `token`，两者分开、互不覆盖
 * （见 `utils/api.js:24-31`：`/customer/**` 走顾客令牌，其余走员工令牌）。
 * Web 端同一浏览器可能同时存在两种身份（例如演示面板切换角色），必须保持同样的隔离。
 */

/** 该接口是否属于顾客域（决定用哪个令牌） */
export function isCustomerPath(path) {
  const clean = String(path || '')
  return clean.indexOf('/customer/') === 0
}

/**
 * 按接口路径选择令牌。
 * @param {string} path             接口路径，如 '/customer/session/active'
 * @param {object} tokens           { staffToken, customerToken }
 * @returns {string} 选中的令牌（可能为空串）
 */
export function pickToken(path, { staffToken = '', customerToken = '' } = {}) {
  if (isCustomerPath(path)) {
    return customerToken || ''
  }
  return staffToken || ''
}

/** 401 时该清哪个令牌 */
export function tokenScopeFor(path) {
  return isCustomerPath(path) ? 'customer' : 'staff'
}
