import { reactive } from 'vue'

/**
 * 全局覆盖层状态。
 *
 * 小程序用 `wx.showToast` / `wx.showModal` / `wx.showActionSheet` / `wx.showLoading`
 * 这四个命令式 API；Web 没有等价物，这里用一个响应式状态 + 命令式函数还原同样的调用手感，
 * 由 `AppOverlay.vue` 负责渲染。这样调用点可以从 `wx.showToast(...)` 近乎一对一迁移。
 */
export const overlay = reactive({
  toast: null, // { message, icon: 'success'|'none'|'error', duration }
  loading: { visible: false, title: '' },
  dialog: null, // { title, content, showCancel, confirmText, cancelText, resolve }
  actionSheet: null // { itemList, resolve }
})

let toastTimer = null

/** 对应 wx.showToast。icon 支持 'success' | 'none' | 'error' | 'loading' */
export function showToast({ title = '', icon = 'none', duration = 2000 } = {}) {
  if (toastTimer) {
    clearTimeout(toastTimer)
    toastTimer = null
  }
  overlay.toast = { message: title, icon, duration }
  toastTimer = setTimeout(() => {
    overlay.toast = null
    toastTimer = null
  }, duration)
}

export function hideToast() {
  if (toastTimer) {
    clearTimeout(toastTimer)
    toastTimer = null
  }
  overlay.toast = null
}

/** 对应 wx.showLoading。与小程序一致：需显式 hideLoading 关闭 */
export function showLoading({ title = '加载中...' } = {}) {
  overlay.loading = { visible: true, title }
}

export function hideLoading() {
  overlay.loading = { visible: false, title: '' }
}

/**
 * 对应 wx.showModal。
 * 返回 Promise<{ confirm: boolean, cancel: boolean }>，与小程序成功回调的 res 字段一致。
 *
 * 若上一个弹窗还没关又开了新的，先把旧的按"取消"落定 —— 否则第一次调用的 await
 * 会因为 resolve 随旧对象被丢弃而**永久挂起**，后续流程静默中断。
 */
export function showModal({
  title = '',
  content = '',
  showCancel = true,
  confirmText = '确定',
  cancelText = '取消'
} = {}) {
  if (overlay.dialog) {
    resolveDialog({ confirm: false, cancel: true })
  }
  return new Promise((resolve) => {
    overlay.dialog = {
      title,
      content,
      showCancel,
      confirmText,
      cancelText,
      resolve
    }
  })
}

/** 供 AppOverlay 内部回调用 */
export function resolveDialog(result) {
  const dialog = overlay.dialog
  overlay.dialog = null
  if (dialog && typeof dialog.resolve === 'function') {
    dialog.resolve(result)
  }
}

/**
 * 对应 wx.showActionSheet。
 * 返回 Promise<{ tapIndex: number }>，取消时 reject（与小程序一致）。
 * 上一个未关闭的 ActionSheet 同样先按"取消"落定，避免旧 await 永久挂起。
 */
export function showActionSheet({ itemList = [] } = {}) {
  if (overlay.actionSheet) {
    resolveActionSheet(-1)
  }
  return new Promise((resolve, reject) => {
    overlay.actionSheet = { itemList, resolve, reject }
  })
}

export function resolveActionSheet(tapIndex) {
  const sheet = overlay.actionSheet
  overlay.actionSheet = null
  if (!sheet) return
  if (tapIndex < 0) {
    const err = new Error('showActionSheet:fail cancel')
    err.errMsg = 'showActionSheet:fail cancel'
    sheet.reject(err)
  } else if (typeof sheet.resolve === 'function') {
    sheet.resolve({ tapIndex })
  }
}
