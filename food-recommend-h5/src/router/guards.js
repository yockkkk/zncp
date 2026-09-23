import { useAuthStore } from '../stores/auth'

/**
 * 路由守卫。
 *
 * 与小程序不同的一点：小程序靠"返回上一页 / reLaunch"控制去向，Web 必须显式守卫。
 * 关键取舍：按 `meta.role` 校验**对应身份是否存在**，而不是比较一个"当前主角色"——
 * 因为员工与顾客双身份在 H5 上是并存可切换的，若比较主角色，演示顾客端时会被员工身份顶掉。
 */
export function setupRouterGuards(router) {
  router.beforeEach((to) => {
    const auth = useAuthStore()

    if (to.meta.public) {
      // 已登录时访问登录页：默认按现有身份直接落地，避免"登录页 → 首页 → 登录页"来回跳。
      // 但带 force=1 的显式入口（如顾客端顶栏的"店员通道"）必须放行——
      // 否则顾客想切到员工登录会被永远弹回点餐页，按钮看起来就是坏的。
      if (to.path === '/login' && auth.isLoggedIn && to.query.force !== '1') {
        return auth.getDefaultPath()
      }
      return true
    }

    if (to.path === '/') {
      return auth.isLoggedIn ? auth.getDefaultPath() : '/login'
    }

    const requiredRole = to.meta.role
    if (requiredRole === 'CUSTOMER') {
      return auth.isCustomerLoggedIn ? true : { path: '/login', query: { redirect: to.fullPath } }
    }
    if (requiredRole === 'WAITER') {
      return auth.isStaffLoggedIn ? true : { path: '/login', query: { redirect: to.fullPath } }
    }

    if (!auth.isLoggedIn) {
      return { path: '/login', query: { redirect: to.fullPath } }
    }
    return true
  })
}
