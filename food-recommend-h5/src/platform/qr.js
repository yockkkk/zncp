/**
 * 扫码开台：小程序用 `wx.scanCode` 扫描桌码（原 dining.js:1228）。
 *
 * Web 无等价 API —— 浏览器没有统一的扫码能力，接入摄像头 QR 解码库会引入额外依赖与
 * 现场权限风险（比赛现场需授权摄像头）。因此这里明确"不支持"，由调用方降级为：
 *   1. URL 参数 `?table=<桌号>`（把桌码做成链接/二维码，扫码即打开带参链接）
 *   2. 手动选桌（原页面已有兜底选桌弹窗）
 */

/** 是否支持扫码。固定为 false，调用方据此走降级分支。 */
export function isScanSupported() {
  return false
}

/** 从当前 URL 读取桌号（替代扫码结果） */
export function readTableFromUrl() {
  try {
    const params = new URLSearchParams(window.location.search)
    const table = params.get('table') || params.get('tableId') || ''
    return table.trim()
  } catch (e) {
    return ''
  }
}

/**
 * 对应 wx.scanCode。Web 不支持，直接 reject，调用方需捕获并降级。
 * 保留此函数是为了让迁移后的调用点与小程序结构一致，便于对照。
 */
export function scanTableCode() {
  return Promise.reject(new Error('当前环境不支持扫码，请手动选择桌台'))
}
