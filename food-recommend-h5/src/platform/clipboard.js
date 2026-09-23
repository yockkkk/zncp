/**
 * 剪贴板：对应 wx.setClipboardData / wx.getClipboardData。
 * navigator.clipboard 需要安全上下文（https 或 localhost），失败时降级为 execCommand。
 */
import { showToast } from './overlay'

export async function setClipboardData(data) {
  const text = String(data == null ? '' : data)
  try {
    if (navigator.clipboard && window.isSecureContext) {
      await navigator.clipboard.writeText(text)
      return { errMsg: 'setClipboardData:ok' }
    }
  } catch (e) {
    console.warn('[clipboard] clipboard API 失败，降级 execCommand:', e)
  }
  return fallbackCopy(text)
}

function fallbackCopy(text) {
  try {
    const textarea = document.createElement('textarea')
    textarea.value = text
    textarea.setAttribute('readonly', '')
    textarea.style.position = 'fixed'
    textarea.style.top = '-9999px'
    document.body.appendChild(textarea)
    textarea.select()
    const ok = document.execCommand('copy')
    document.body.removeChild(textarea)
    if (!ok) throw new Error('execCommand copy 返回 false')
    return { errMsg: 'setClipboardData:ok' }
  } catch (e) {
    showToast({ title: '复制失败', icon: 'none' })
    throw e
  }
}
