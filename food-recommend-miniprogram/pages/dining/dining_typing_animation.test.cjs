const assert = require('node:assert/strict')
const fs = require('node:fs')
const path = require('node:path')
const test = require('node:test')
const vm = require('node:vm')

/**
 * 受控假定时器：手动 tick 驱动 setInterval 回调。
 * 目的：现有测试沙箱不注入 setInterval，dining.js 的动画会走「一次性完整渲染」分支，
 * 导致打字机/思维链点亮路径（进度游标初始化等）在真机才暴露 bug 而测试全绿。
 * 本文件的沙箱注入假定时器，真正执行动画回调路径。
 */
function createFakeTimers() {
  const tasks = new Map()
  let nextId = 1
  return {
    setInterval(fn, ms) {
      const id = nextId++
      tasks.set(id, { fn, ms })
      return id
    },
    clearInterval(id) {
      tasks.delete(id)
    },
    tickAll() {
      for (const t of Array.from(tasks.values())) t.fn()
    },
    pendingCount() {
      return tasks.size
    }
  }
}

function loadDiningPage(apiMock, timers, wxOverrides = {}) {
  const filename = path.join(__dirname, 'dining.js')
  const code = fs.readFileSync(filename, 'utf8')
  let definition

  const wxMock = {
    showToast() {},
    showLoading() {},
    hideLoading() {},
    getStorageSync() { return false },
    setStorageSync() {},
    removeStorageSync() {},
    showModal({ success }) { if (success) success({ confirm: true }) },
    getRecorderManager() { return null },
    ...wxOverrides
  }

  const localRequire = (request) => {
    if (request === '../../utils/api') return apiMock
    if (request === '../../config') return { BASE_URL: 'http://127.0.0.1:8080' }
    if (request === '../../utils/customerIdentity') {
      return {
        resolveCustomerIdentity: async () => ({ openid: 'openid-typing-test', unionid: '' }),
        getCustomerProfile: () => ({ name: '王先生', phone: '13812345678', dinerCount: 2 }),
        saveCustomerProfile: (p) => p,
        isCustomerProfileComplete: (p) => Boolean(p && p.name && p.phone)
      }
    }
    return require(request)
  }

  vm.runInNewContext(code, {
    Page(config) { definition = config },
    require: localRequire,
    wx: wxMock,
    console: { log() {}, warn() {}, error() {} },
    Promise,
    Number,
    String,
    Math,
    Boolean,
    Array,
    Object,
    setTimeout,
    clearTimeout,
    setInterval: timers.setInterval,
    clearInterval: timers.clearInterval
  }, { filename })

  return definition
}

function createPageInstance(definition, initialData = {}) {
  return {
    ...definition,
    data: {
      ...definition.data,
      ...initialData
    },
    setData(updates) {
      Object.assign(this.data, updates)
    }
  }
}

const FULL_TEXT = '已为您把精品五花肉加入购物车，数量 2 份，稍后为您提交后厨。'

test('打字机动画：content 随 tick 递增，最终呈现完整文本（防止进度游标未初始化导致恒为空/永不结束）', () => {
  const timers = createFakeTimers()
  const page = createPageInstance(loadDiningPage({}, timers), {
    copilotMessages: [{ role: 'assistant', content: '', typing: true, html: '' }]
  })

  page._playCopilotMessageAnimation(0, FULL_TEXT)

  // 首次 tick 后必须已有可见字符（bug 场景下 slice(0, NaN) 恒为空串）
  timers.tickAll()
  const afterFirst = page.data.copilotMessages[0].content
  assert.ok(afterFirst.length > 0, '首次 tick 后内容不应为空')

  // 持续 tick 直至动画收尾，内容单调递增且最终等于完整文本
  let guard = 0
  while (page.data.copilotMessages[0].typing && guard < 500) {
    timers.tickAll()
    guard += 1
  }

  const finalMsg = page.data.copilotMessages[0]
  assert.equal(guard < 500, true, '动画应在有限 tick 内结束，不应卡死')
  assert.equal(finalMsg.content, FULL_TEXT)
  assert.equal(finalMsg.typing, false)
  assert.ok(finalMsg.html && finalMsg.html.length > 0, '收尾必须生成富文本 html')
  assert.equal(timers.pendingCount(), 0, '收尾后不应残留定时器')
})

test('思维链点亮：步骤按 tick 逐条揭示后才进入打字阶段', () => {
  const timers = createFakeTimers()
  const trace = [
    { step: 1, icon: '🔍', title: '定位菜品', desc: '精品五花肉' },
    { step: 2, icon: '🛒', title: '加入购物车', desc: 'x2' }
  ]
  const page = createPageInstance(loadDiningPage({}, timers), {
    copilotMessages: [{ role: 'assistant', content: '', typing: true, html: '', actionTrace: trace }]
  })

  page._playCopilotMessageAnimation(0, FULL_TEXT)

  // 第一 tick：仅第 1 条步骤被揭示，且尚未开始打字
  timers.tickAll()
  let msg = page.data.copilotMessages[0]
  const revealedAfter1 = msg.actionTrace.filter((s) => s.revealed).length
  assert.equal(revealedAfter1, 1, '首 tick 应只点亮第一条步骤')
  assert.equal(msg.content, '', '思维链点亮阶段不应提前输出正文')

  // 第二 tick：两条步骤全部揭示，随后进入打字
  timers.tickAll()
  msg = page.data.copilotMessages[0]
  assert.equal(msg.actionTrace.filter((s) => s.revealed).length, 2)

  let guard = 0
  while (page.data.copilotMessages[0].typing && guard < 500) {
    timers.tickAll()
    guard += 1
  }
  const finalMsg = page.data.copilotMessages[0]
  assert.equal(finalMsg.content, FULL_TEXT)
  assert.equal(finalMsg.actionTrace.every((s) => s.revealed), true, '收尾时全部步骤应为已揭示')
  assert.equal(timers.pendingCount(), 0)
})

test('动画中止兜底：_abortCopilotAnimation(true) 立即补全完整文本并清理定时器', () => {
  const timers = createFakeTimers()
  const page = createPageInstance(loadDiningPage({}, timers), {
    copilotMessages: [{ role: 'assistant', content: '', typing: true, html: '' }]
  })

  page._playCopilotMessageAnimation(0, FULL_TEXT)
  timers.tickAll()
  page._abortCopilotAnimation(true)

  const msg = page.data.copilotMessages[0]
  assert.equal(msg.content, FULL_TEXT)
  assert.equal(msg.typing, false)
  assert.equal(timers.pendingCount(), 0)
})