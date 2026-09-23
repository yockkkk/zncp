/**
 * 令牌与访客身份单测。
 * 运行：node tests/token.test.cjs
 */
const assert = require('node:assert')

/** 构造一个签名无关紧要的测试 JWT（只关心 payload 可解析） */
function makeJwt(payload) {
  const encode = (obj) =>
    Buffer.from(JSON.stringify(obj), 'utf-8')
      .toString('base64')
      .replace(/\+/g, '-')
      .replace(/\//g, '_')
      .replace(/=+$/, '')
  return `${encode({ alg: 'HS256', typ: 'JWT' })}.${encode(payload)}.signature`
}

async function main() {
  const { parseJwtExp, parseJwtPayload, isTokenExpired } = await import('../src/platform/jwt.js')
  const { createGuestOpenid, isValidGuestOpenid, GUEST_OPENID_RE } =
    await import('../src/platform/guest.js')
  const { isCustomerPath, pickToken, tokenScopeFor } = await import('../src/platform/token.js')

  // ---- 1. JWT exp 解析 ----
  const nowSec = Math.floor(Date.now() / 1000)
  const validJwt = makeJwt({ sub: 'waiter1', exp: nowSec + 3600 })
  const expiredJwt = makeJwt({ sub: 'waiter1', exp: nowSec - 3600 })

  assert.strictEqual(parseJwtExp(validJwt), nowSec + 3600, '解析 exp')
  assert.strictEqual(isTokenExpired(validJwt), false, '未过期')
  assert.strictEqual(isTokenExpired(expiredJwt), true, '已过期')

  // ---- 2. 解析失败不本地拒绝（交给后端 401 兜底）----
  assert.strictEqual(parseJwtExp('not-a-jwt'), null, '非法令牌 exp 为 null')
  assert.strictEqual(parseJwtExp(''), null, '空令牌 exp 为 null')
  assert.strictEqual(parseJwtExp(null), null, 'null 令牌 exp 为 null')
  assert.strictEqual(isTokenExpired(''), true, '空令牌视为过期（未登录）')
  assert.strictEqual(
    isTokenExpired('aaa.bbb.ccc'),
    false,
    '无法解析 payload 时不本地拒绝，交由后端裁决'
  )
  assert.strictEqual(parseJwtExp(makeJwt({ sub: 'x' })), null, '无 exp 声明返回 null')

  // ---- 3. 中文负载解析（UTF-8 还原）----
  const cnJwt = makeJwt({ realName: '张三', exp: nowSec + 60 })
  const cnPayload = parseJwtPayload(cnJwt)
  assert.strictEqual(cnPayload.realName, '张三', 'base64url + UTF-8 中文可正确还原')
  assert.strictEqual(cnPayload.exp, nowSec + 60, '同帧读取 exp')

  // ---- 4. 访客 openid 符合后端正则 ----
  const openid = createGuestOpenid()
  assert.ok(
    isValidGuestOpenid(openid),
    `生成的 openid 必须匹配后端 GUEST_OPENID_PATTERN: ${openid}`
  )
  assert.ok(GUEST_OPENID_RE.test(openid), '正则常量与后端一致')
  assert.ok(openid.startsWith('guest_'), '前缀为 guest_')
  assert.ok(openid.length <= 58, '满足 {1,57} 长度约束')

  // 两次生成应不同（保证不复用旧身份造成串号）
  assert.notStrictEqual(createGuestOpenid(), createGuestOpenid(), '两次生成应不同')

  // 拒绝非法值
  assert.strictEqual(isValidGuestOpenid(''), false, '空串非法')
  assert.strictEqual(isValidGuestOpenid('guest_'), false, '仅有前缀非法')
  assert.strictEqual(isValidGuestOpenid('wx_abc'), false, '非 guest 前缀非法')
  assert.strictEqual(isValidGuestOpenid('guest_含中文'), false, '非 ASCII 非法')
  assert.strictEqual(isValidGuestOpenid(`guest_${'a'.repeat(60)}`), false, '超长非法')

  // ---- 5. 双令牌隔离 ----
  assert.strictEqual(isCustomerPath('/customer/session/active'), true, '顾客域路径')
  assert.strictEqual(isCustomerPath('/waiter/orders'), false, '员工域路径')
  assert.strictEqual(isCustomerPath('/customer'), false, '无尾斜杠不算顾客域（避免误判）')

  const tokens = { staffToken: 'STAFF', customerToken: 'CUSTOMER' }
  assert.strictEqual(
    pickToken('/customer/session/active', tokens),
    'CUSTOMER',
    '顾客接口用顾客令牌'
  )
  assert.strictEqual(pickToken('/waiter/orders', tokens), 'STAFF', '员工接口用员工令牌')
  assert.strictEqual(pickToken('/owner/tables', tokens), 'STAFF', '管理员接口用员工令牌')

  // 关键：两种令牌同时存在时互不覆盖、各取所需
  assert.strictEqual(
    pickToken('/customer/session/dishes', { staffToken: 'STAFF', customerToken: '' }),
    '',
    '顾客令牌缺失时不回退到员工令牌（避免越权）'
  )
  assert.strictEqual(
    pickToken('/waiter/revenue', { staffToken: '', customerToken: 'CUSTOMER' }),
    '',
    '员工令牌缺失时不回退到顾客令牌'
  )

  // ---- 6. 401 清理范围 ----
  assert.strictEqual(tokenScopeFor('/customer/session/active'), 'customer', '顾客接口清顾客令牌')
  assert.strictEqual(tokenScopeFor('/waiter/orders'), 'staff', '员工接口清员工令牌')

  console.log(
    '[token.test] JWT exp / 中文负载 / 访客 openid 正则 / 双令牌隔离 / 401 清理范围 全部通过'
  )
}

main().catch((err) => {
  console.error('[token.test] 失败:', err)
  process.exit(1)
})
