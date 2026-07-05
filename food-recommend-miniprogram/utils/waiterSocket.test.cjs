const assert = require('node:assert/strict')
const fs = require('node:fs')
const path = require('node:path')
const test = require('node:test')
const vm = require('node:vm')

function loadCommonJsModule(file) {
  const filename = path.join(__dirname, file)
  const module = { exports: {} }
  const code = fs.readFileSync(filename, 'utf8')
  const localRequire = (request) => {
    if (request === '../config') {
      return { BASE_URL: 'http://127.0.0.1:8080' }
    }
    return require(request)
  }
  vm.runInNewContext(code, {
    module,
    exports: module.exports,
    require: localRequire,
    console,
    setTimeout,
    clearTimeout
  }, { filename })
  return module.exports
}

const waiterSocket = loadCommonJsModule('waiterSocket.js')

test('buildSubscribeFrame targets waiter store topic', () => {
  const frame = waiterSocket.buildSubscribeFrame(3, 'sub-1')

  assert.equal(
    frame,
    'SUBSCRIBE\nid:sub-1\ndestination:/topic/store/3/waiters\n\n\0'
  )
})

test('parseMessageFrame returns recommendation event payload', () => {
  const payload = {
    type: 'RECOMMENDATION_READY',
    storeId: 3,
    tableNumber: 'A03',
    recordId: 105
  }
  const frame = `MESSAGE\ndestination:/topic/store/3/waiters\n\n${JSON.stringify(payload)}\0`

  const event = waiterSocket.parseMessageFrame(frame)
  assert.equal(event.type, payload.type)
  assert.equal(event.storeId, payload.storeId)
  assert.equal(event.tableNumber, payload.tableNumber)
  assert.equal(event.recordId, payload.recordId)
})

test('parseMessageFrame ignores non-message heartbeat frames', () => {
  assert.equal(waiterSocket.parseMessageFrame('\n'), null)
  assert.equal(waiterSocket.parseMessageFrame('CONNECTED\nversion:1.2\n\n\0'), null)
})
