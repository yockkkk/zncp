/**
 * 角色常量与默认落地页。
 * 与服务端一致：员工域包含 WAITER / ADMIN / STORE_MANAGER / OWNER（小程序 login.js:11-22 的判定），
 * 顾客域为 CUSTOMER。H5 只区分"员工"与"顾客"两种界面，故对外暴露 WAITER / CUSTOMER。
 */
export const ROLES = {
  WAITER: 'WAITER',
  CUSTOMER: 'CUSTOMER'
}

/** 服务端可能返回的员工角色集合 */
export const STAFF_ROLE_NAMES = ['WAITER', 'ADMIN', 'STORE_MANAGER', 'OWNER']

export function isStaffRole(role) {
  return STAFF_ROLE_NAMES.includes(String(role || '').toUpperCase())
}

export function normalizeRole(role) {
  return isStaffRole(role) ? ROLES.WAITER : ''
}

/** 角色默认落地页 */
export function getDefaultRoute(role) {
  return role === ROLES.CUSTOMER ? '/dining' : '/waiter/orders'
}
