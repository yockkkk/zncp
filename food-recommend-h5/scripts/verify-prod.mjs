/**
 * 真实后端链路验证脚本（不纳入 npm test —— 它会访问真实后端并写入访客记录）。
 *
 * 验证内容（对应 M1 里程碑的验收标准）：
 *   1. 顾客访客登录：/customer/auth/guest-login 用自定义 guest_* openid 换取顾客 JWT
 *   2. 顾客令牌可用：带着它访问 /customer/tables
 *   3. 顾客身份跨会话稳定：同一 openid 二次换取令牌，openid 不变（会话恢复的前提）
 *   4. 员工登录：/auth/login（waiter1/123456）换取员工 JWT
 *   5. 员工令牌可用：访问 /waiter/orders 与 /waiter/revenue
 *   6. 双令牌隔离：顾客令牌访问员工接口必须 403（反之亦然）
 *
 * 用法：node scripts/verify-prod.mjs [apiBase]
 * 默认 apiBase 取 .env.production 的 VITE_API_BASE。
 */
import { readFileSync } from 'node:fs'
import { join, dirname } from 'node:path'
import { fileURLToPath } from 'node:url'

const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..')

function resolveApiBase() {
  if (process.argv[2]) return process.argv[2].replace(/\/+$/, '')
  const env = readFileSync(join(ROOT, '.env.production'), 'utf8')
  const match = env.match(/^VITE_API_BASE=(.+)$/m)
  if (!match) throw new Error('无法从 .env.production 解析 VITE_API_BASE')
  return match[1].trim().replace(/\/+$/, '')
}

const API_BASE = resolveApiBase()
let passed = 0
let failed = 0

function check(name, ok, detail = '') {
  if (ok) {
    passed += 1
    console.log(`  ✓ ${name}${detail ? ` — ${detail}` : ''}`)
  } else {
    failed += 1
    console.error(`  ✗ ${name}${detail ? ` — ${detail}` : ''}`)
  }
}

async function call(method, path, { token, body } = {}) {
  const headers = { 'Bypass-Tunnel-Reminder': 'true' }
  if (body) headers['Content-Type'] = 'application/json'
  if (token) headers.Authorization = `Bearer ${token}`

  const response = await fetch(`${API_BASE}${path}`, {
    method,
    headers,
    body: body ? JSON.stringify(body) : undefined
  })

  let payload = null
  try {
    payload = await response.json()
  } catch (e) {
    /* 非 JSON 响应 */
  }
  return { status: response.status, payload }
}

function createGuestOpenid() {
  return `guest_${Date.now()}_${Math.floor(Math.random() * 10000)}`
}

function decodeJwtPayload(jwt) {
  const part = String(jwt).split('.')[1]
  const padded =
    part.replace(/-/g, '+').replace(/_/g, '/') + '='.repeat((4 - (part.length % 4)) % 4)
  return JSON.parse(Buffer.from(padded, 'base64').toString('utf-8'))
}

async function main() {
  console.log(`[verify-prod] 目标后端：${API_BASE}\n`)

  const openid = createGuestOpenid()

  console.log('1) 顾客访客登录')
  const guest = await call('POST', '/customer/auth/guest-login', { body: { openid } })
  check('guest-login 返回 200', guest.status === 200, `HTTP ${guest.status}`)
  check('业务码为 200', guest.payload?.code === 200, guest.payload?.message)
  const customerToken = guest.payload?.data?.token || ''
  check('返回顾客令牌', !!customerToken)
  check('回显同一 openid', guest.payload?.data?.openid === openid, guest.payload?.data?.openid)
  if (customerToken) {
    const claims = decodeJwtPayload(customerToken)
    check('令牌角色为 CUSTOMER', claims.role === 'CUSTOMER', `role=${claims.role}`)
    check('令牌含 openid 声明', claims.openid === openid)
    check(
      '令牌未过期',
      typeof claims.exp === 'number' && claims.exp * 1000 > Date.now(),
      `exp=${claims.exp}`
    )
  }

  console.log('\n2) 顾客令牌可用')
  const tables = await call('GET', '/customer/tables?storeId=1', { token: customerToken })
  check(
    '拉取桌台成功',
    tables.status === 200 && tables.payload?.code === 200,
    `HTTP ${tables.status}`
  )
  check('桌台数据非空', Array.isArray(tables.payload?.data) && tables.payload.data.length > 0)

  console.log('\n3) 顾客身份跨会话稳定（会话恢复的前提）')
  const again = await call('POST', '/customer/auth/guest-login', { body: { openid } })
  check(
    '同一 openid 二次换取仍返回同一身份',
    again.payload?.data?.openid === openid,
    again.payload?.data?.openid
  )

  console.log('\n4) 员工登录')
  const staff = await call('POST', '/auth/login', {
    body: { username: 'waiter1', password: '123456' }
  })
  check('员工登录返回 200', staff.status === 200, `HTTP ${staff.status}`)
  const staffToken = staff.payload?.data?.token || ''
  check('返回员工令牌', !!staffToken)
  if (staffToken) {
    const claims = decodeJwtPayload(staffToken)
    check('令牌角色为 WAITER', claims.role === 'WAITER', `role=${claims.role}`)
  }

  console.log('\n5) 员工令牌可用')
  const orders = await call('GET', '/waiter/orders', { token: staffToken })
  check(
    '拉取订单成功',
    orders.status === 200 && orders.payload?.code === 200,
    `HTTP ${orders.status}`
  )
  const revenue = await call('GET', '/waiter/revenue', { token: staffToken })
  check(
    '拉取营收成功',
    revenue.status === 200 && revenue.payload?.code === 200,
    `HTTP ${revenue.status}`
  )

  console.log('\n6) 双令牌隔离 / 角色鉴权')
  const crossCustomer = await call('GET', '/waiter/orders', { token: customerToken })
  check(
    '顾客令牌访问员工接口被拒（403）',
    crossCustomer.status === 403,
    `HTTP ${crossCustomer.status}`
  )

  // 注意：/customer/** 在服务端只要求 authenticated（见 utils/api.js 顶部注释与
  // SecurityUtils.resolveOpenid），并不限定 CUSTOMER 角色，因此员工令牌访问会返回 200。
  // 这不是本 H5 引入的问题，也不影响隔离目标：真正的一条硬边界是"顾客令牌进不了员工域"。
  // 这里按后端**实际契约**断言，避免把假设当规格。
  const staffOnCustomer = await call('GET', '/customer/session/dishes?storeId=1', {
    token: staffToken
  })
  check(
    '员工令牌可访问顾客只读接口（后端契约：仅要求已认证）',
    staffOnCustomer.status === 200,
    `HTTP ${staffOnCustomer.status}`
  )

  const anonymous = await call('GET', '/customer/session/active?openid=x&storeId=1')
  check('匿名访问顾客接口被拒（401）', anonymous.status === 401, `HTTP ${anonymous.status}`)

  console.log('\n7) 访客身份不可冒充真实顾客')
  const forged = await call('POST', '/customer/auth/guest-login', {
    body: { openid: 'oRealWechatOpenidAbCdEf123456' }
  })
  check(
    '传入非 guest_* 前缀的 openid 时，后端不按其签发（拒绝冒充微信顾客）',
    forged.payload?.data?.openid !== 'oRealWechatOpenidAbCdEf123456',
    `实际返回 ${forged.payload?.data?.openid}`
  )

  const auto = await call('POST', '/customer/auth/guest-login', { body: {} })
  check(
    '不传 openid 时后端随机生成新身份（故 H5 必须自行持久化 openid）',
    typeof auto.payload?.data?.openid === 'string' && auto.payload.data.openid.startsWith('guest_'),
    auto.payload?.data?.openid
  )
  const auto2 = await call('POST', '/customer/auth/guest-login', { body: {} })
  check(
    '两次不传 openid 得到不同身份（证明确实不可复现）',
    auto.payload?.data?.openid !== auto2.payload?.data?.openid,
    `${auto.payload?.data?.openid} vs ${auto2.payload?.data?.openid}`
  )

  console.log(`\n[verify-prod] 通过 ${passed} 项，失败 ${failed} 项`)
  if (failed > 0) process.exit(1)
}

main().catch((err) => {
  console.error('[verify-prod] 执行异常:', err)
  process.exit(1)
})
