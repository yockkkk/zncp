/**
 * STOMP 帧编解码单测。
 * 运行：node tests/stomp.test.cjs
 *
 * 回归重点（原小程序实现的两个缺陷）：
 *  1. 只解析 MESSAGE 帧 → 现在 ERROR/RECEIPT 也能识别
 *  2. 整条消息当单帧 → 现在按 NUL 切帧，兼容粘包
 */
const assert = require('node:assert')

async function main() {
  const {
    buildConnectFrame,
    buildSubscribeFrame,
    parseFrames,
    parseMessageFrame,
    isConnectedFrame,
    extractError,
    toWsUrl,
    HEARTBEAT_FRAME,
    STOMP_CONSTANTS
  } = await import('../src/platform/socket/stomp.js')

  const NUL = '\0'
  assert.strictEqual(STOMP_CONSTANTS.NULL_CHAR, NUL, 'NUL 终止符')
  assert.strictEqual(HEARTBEAT_FRAME, '\n', '心跳帧是换行符')

  // ---- 1. CONNECT 帧（带令牌）----
  const connect = buildConnectFrame('abc.def.ghi')
  assert.ok(connect.startsWith('CONNECT\n'), 'CONNECT 命令在首行')
  assert.ok(connect.includes('accept-version:1.2'), 'STOMP 版本')
  assert.ok(connect.includes('heart-beat:20000,20000'), '心跳声明')
  assert.ok(connect.includes('Authorization:Bearer abc.def.ghi'), '携带 Bearer 令牌')
  assert.ok(connect.endsWith(`\n\n${NUL}`), '以空行 + NUL 结尾')

  // 无令牌时不带 Authorization 头
  assert.ok(!buildConnectFrame('').includes('Authorization'), '无令牌不带 Authorization')

  // ---- 2. SUBSCRIBE 帧（主题与订阅 id）----
  const sub = buildSubscribeFrame(7)
  assert.ok(sub.startsWith('SUBSCRIBE\n'), 'SUBSCRIBE 命令')
  assert.ok(sub.includes('id:waiter-store-events'), '默认订阅 id')
  assert.ok(sub.includes('destination:/topic/store/7/waiters'), '门店主题路径')
  assert.ok(buildSubscribeFrame(7, 'custom').includes('id:custom'), '可自定义订阅 id')

  // ---- 3. 解析 MESSAGE 帧 ----
  const event = { type: 'CUSTOMER_ORDER', orderId: 42, tableNumber: 'A3' }
  const messageFrame =
    `MESSAGE\nsubscription:waiter-store-events\nmessage-id:1\n` +
    `destination:/topic/store/1/waiters\n\n${JSON.stringify(event)}${NUL}`

  assert.strictEqual(isConnectedFrame(messageFrame), false, 'MESSAGE 不是 CONNECTED')
  const parsed = parseMessageFrame(messageFrame)
  assert.deepStrictEqual(parsed, event, 'MESSAGE 负载解析为业务事件')

  const frames = parseFrames(messageFrame)
  assert.strictEqual(frames.length, 1, '单帧解析为 1 帧')
  assert.strictEqual(frames[0].command, 'MESSAGE', '命令识别')
  assert.strictEqual(frames[0].headers.destination, '/topic/store/1/waiters', '头部解析')
  assert.strictEqual(frames[0].body, JSON.stringify(event), '负载保留原文')

  // ---- 4. 粘包：一个数据块里含多帧 ----
  const glued = `${connect}${messageFrame}`
  const gluedFrames = parseFrames(glued)
  assert.strictEqual(gluedFrames.length, 2, '按 NUL 切分出 2 帧（修复原实现只处理单帧）')
  assert.strictEqual(gluedFrames[0].command, 'CONNECT', '第 1 帧为 CONNECT')
  assert.strictEqual(gluedFrames[1].command, 'MESSAGE', '第 2 帧为 MESSAGE')

  // ---- 5. CONNECTED 握手帧 ----
  const connected = `CONNECTED\nversion:1.2\nheart-beat:20000,20000\n\n${NUL}`
  assert.strictEqual(isConnectedFrame(connected), true, '识别 CONNECTED')
  assert.strictEqual(parseMessageFrame(connected), null, 'CONNECTED 不产出业务事件')

  // ---- 6. ERROR 帧（原实现静默丢弃）----
  const errorFrame = `ERROR\nmessage:权限不足\n\n订阅被拒${NUL}`
  const err = extractError(errorFrame)
  assert.ok(err, '识别 ERROR 帧')
  assert.strictEqual(err.message, '权限不足', 'ERROR 头部 message')
  assert.strictEqual(err.body, '订阅被拒', 'ERROR 负载')
  assert.strictEqual(extractError(messageFrame), null, 'MESSAGE 不误判为 ERROR')

  // ---- 7. 心跳与空输入不应产生帧 ----
  assert.deepStrictEqual(parseFrames('\n'), [], '心跳不产生帧')
  assert.deepStrictEqual(parseFrames(''), [], '空输入不产生帧')
  assert.deepStrictEqual(parseFrames(null), [], 'null 不产生帧')

  // ---- 8. WebSocket 地址推导 ----
  assert.strictEqual(toWsUrl('http://localhost:8080'), 'ws://localhost:8080/ws', 'http → ws')
  assert.strictEqual(toWsUrl('https://food.hynu.site'), 'wss://food.hynu.site/ws', 'https → wss')
  assert.strictEqual(toWsUrl('http://localhost:8080/'), 'ws://localhost:8080/ws', '尾斜杠容错')

  console.log(
    '[stomp.test] STOMP 帧：CONNECT/SUBSCRIBE/粘包/MESSAGE/CONNECTED/ERROR/心跳/地址推导 全部通过'
  )
}

main().catch((err) => {
  console.error('[stomp.test] 失败:', err)
  process.exit(1)
})
