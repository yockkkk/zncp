/**
 * 导航封装：把小程序的页面路径/跳转语义映射到 vue-router。
 *
 * 页面代码可继续使用小程序风格路径（`/pages/dining/dining?table=5`），
 * 由这里统一翻译成路由，避免在迁移时逐处改字符串。
 */

let router = null

/** 小程序页面路径 → vue-router 路由 */
const PAGE_ROUTE_MAP = {
  '/pages/login/login': '/login',
  '/pages/dining/dining': '/dining',
  '/pages/order-history/order-history': '/order-history',
  '/pages/review/review': '/review',
  '/pages/index/index': '/waiter/orders',
  '/pages/voice-recommend/voice-recommend': '/waiter/voice-recommend',
  '/pages/history/history': '/waiter/history',
  '/pages/profile/profile': '/waiter/profile'
}

export function initNavigation(instance) {
  router = instance
}

/** 把小程序风格路径翻译为路由；已是路由路径则原样返回 */
export function toRoute(url) {
  if (!url) return '/'
  const [path, query] = String(url).split('?')
  const mapped = PAGE_ROUTE_MAP[path] || path
  return query ? `${mapped}?${query}` : mapped
}

function requireRouter() {
  if (!router) {
    throw new Error('[nav] 导航未初始化：请在 main.js 调用 initNavigation(router)')
  }
  return router
}

/** 对应 wx.navigateTo：保留当前页，压栈 */
export function navigateTo(url) {
  return requireRouter().push(toRoute(url))
}

/** 对应 wx.redirectTo：替换当前页 */
export function redirectTo(url) {
  return requireRouter().replace(toRoute(url))
}

/** 对应 wx.reLaunch：关闭所有页面后打开 */
export function reLaunch(url) {
  return requireRouter().replace(toRoute(url))
}

/** 对应 wx.switchTab：本项目 tabBar 页即 /waiter/* 三个主页面 */
export function switchTab(url) {
  return requireRouter().push(toRoute(url))
}

/** 对应 wx.navigateBack */
export function navigateBack(delta = 1) {
  requireRouter().back(delta)
}

export function currentPath() {
  return requireRouter().currentRoute.value.fullPath
}
