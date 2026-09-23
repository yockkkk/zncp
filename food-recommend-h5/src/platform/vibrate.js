/**
 * 震动：对应 wx.vibrateShort / wx.vibrateLong。
 * navigator.vibrate 在桌面浏览器与 iOS Safari 上不可用，属可降级能力，失败静默。
 */

export function vibrateShort() {
  try {
    if (typeof navigator !== 'undefined' && typeof navigator.vibrate === 'function') {
      navigator.vibrate(15)
    }
  } catch (e) {
    /* 不支持则忽略，不影响业务 */
  }
}

export function vibrateLong() {
  try {
    if (typeof navigator !== 'undefined' && typeof navigator.vibrate === 'function') {
      navigator.vibrate(400)
    }
  } catch (e) {
    /* 同上 */
  }
}
