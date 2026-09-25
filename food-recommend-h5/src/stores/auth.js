import { defineStore } from 'pinia'
import { ref, computed } from 'vue'
import { staffLogin, customerGuestLogin } from '../api/auth'
import { isTokenExpired } from '../platform/jwt'
import { createGuestOpenid, isValidGuestOpenid } from '../platform/guest'
import { ROLES, normalizeRole, getDefaultRoute } from '../utils/roles'
import {
  getStaffToken,
  setStaffToken,
  getStaffUser,
  setStaffUser,
  getCustomerToken,
  setCustomerToken,
  getCustomerOpenid,
  setCustomerOpenid,
  getCustomerUnionid,
  setCustomerUnionid,
  getCustomerUser,
  setCustomerUser
} from '../platform/storage'

/**
 * 鉴权状态：员工与顾客**双身份并存、互不覆盖**。
 *
 * 小程序把员工令牌存 `token`、顾客令牌存 `customerToken`，二者分离（见 utils/api.js:24-31）。
 * H5 保留这一隔离，因为同一浏览器可能要一边演示顾客点餐、一边演示服务员工作台。
 * 持久化由 platform/storage 独占，store 只维护响应式镜像。
 */
export const useAuthStore = defineStore('auth', () => {
  const staffToken = ref(getStaffToken())
  const staffUser = ref(getStaffUser())
  const customerToken = ref(getCustomerToken())
  const customerOpenid = ref(getCustomerOpenid())
  const customerUnionid = ref(getCustomerUnionid())
  const customerUser = ref(getCustomerUser())

  const isStaffLoggedIn = computed(() => !!staffToken.value && !isTokenExpired(staffToken.value))
  const isCustomerLoggedIn = computed(
    () => !!customerToken.value && !isTokenExpired(customerToken.value)
  )
  const isLoggedIn = computed(() => isStaffLoggedIn.value || isCustomerLoggedIn.value)

  const staffRole = computed(() => normalizeRole(staffUser.value && staffUser.value.role))

  /** 用于 `/` 默认落地的"主身份"：员工优先（演示时通常先看工作台） */
  const role = computed(() => {
    if (isStaffLoggedIn.value) return ROLES.WAITER
    if (isCustomerLoggedIn.value) return ROLES.CUSTOMER
    return ''
  })

  const staffName = computed(
    () => (staffUser.value && (staffUser.value.realName || staffUser.value.username)) || ''
  )
  const customerName = computed(() => (customerUser.value && customerUser.value.name) || '访客顾客')

  /* ===== 员工 ===== */

  async function loginStaff(username, password) {
    const data = await staffLogin(username, password)
    if (!data || !data.token) {
      throw new Error('登录失败：未返回令牌')
    }
    setStaffToken(data.token)
    setStaffUser(data)
    staffToken.value = data.token
    staffUser.value = data
    if (!normalizeRole(data.role)) {
      // 非员工角色不允许进工作台
      logoutStaff()
      throw new Error('该账号不是员工账号，无法进入工作台')
    }
    return data
  }

  function logoutStaff() {
    setStaffToken('')
    setStaffUser(null)
    staffToken.value = ''
    staffUser.value = null
  }

  /* ===== 顾客 ===== */

  let customerLoginInFlight = null

  /**
   * 确保顾客令牌可用。
   * openid 必须是本地持久化的 guest_*：后端正则允许自定义 openid，
   * 复用同一 openid 才能让 /customer/session/active 的会话恢复跨刷新生效。
   */
  async function ensureCustomerToken({ force = false } = {}) {
    if (!force && customerToken.value && !isTokenExpired(customerToken.value)) {
      return customerToken.value
    }
    if (customerLoginInFlight) return customerLoginInFlight

    customerLoginInFlight = (async () => {
      let openid = customerOpenid.value
      if (!isValidGuestOpenid(openid)) {
        openid = createGuestOpenid()
        setCustomerOpenid(openid)
        customerOpenid.value = openid
      }

      const data = await customerGuestLogin(openid)
      const issuedOpenid = (data && data.openid) || openid
      const token = (data && data.token) || ''
      if (!token) {
        throw new Error('顾客身份签发失败：未返回令牌')
      }

      if (issuedOpenid !== customerOpenid.value) {
        setCustomerOpenid(issuedOpenid)
        customerOpenid.value = issuedOpenid
      }
      if (data && data.unionid) {
        setCustomerUnionid(data.unionid)
        customerUnionid.value = data.unionid
      }
      setCustomerToken(token)
      customerToken.value = token
      return token
    })()

    try {
      return await customerLoginInFlight
    } finally {
      customerLoginInFlight = null
    }
  }

  /** 顾客侧登录（一键就餐）：签发令牌并写入顾客档案 */
  async function loginCustomer() {
    const token = await ensureCustomerToken({ force: true })
    const profile = { openid: customerOpenid.value, role: ROLES.CUSTOMER, name: '访客顾客' }
    setCustomerUser(profile)
    customerUser.value = profile
    return { token, openid: customerOpenid.value }
  }

  function logoutCustomer() {
    setCustomerToken('')
    setCustomerUser(null)
    customerToken.value = ''
    customerUser.value = null
    // 保留 customerOpenid：下次登录沿用同一身份，会话恢复才有意义
  }

  /* ===== 响应式同步（401 时由 api/client 回调）===== */

  function handleUnauthorized(scope) {
    if (scope === 'customer') {
      customerToken.value = ''
      customerUser.value = null
    } else {
      staffToken.value = ''
      staffUser.value = null
    }
  }

  function getDefaultPath() {
    return getDefaultRoute(role.value)
  }

  return {
    staffToken,
    staffUser,
    customerToken,
    customerOpenid,
    customerUser,
    isStaffLoggedIn,
    isCustomerLoggedIn,
    isLoggedIn,
    staffRole,
    role,
    staffName,
    customerName,
    loginStaff,
    logoutStaff,
    loginCustomer,
    logoutCustomer,
    ensureCustomerToken,
    handleUnauthorized,
    getDefaultPath
  }
})
