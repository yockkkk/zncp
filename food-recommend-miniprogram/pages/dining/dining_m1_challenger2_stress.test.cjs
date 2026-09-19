const assert = require('node:assert/strict')
const fs = require('node:fs')
const path = require('node:path')
const test = require('node:test')
const vm = require('node:vm')

function loadDiningPage(apiMock, wxOverrides = {}) {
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
        resolveCustomerIdentity: async () => ({
          openid: 'openid-challenger-m1-2',
          unionid: ''
        }),
        getCustomerProfile: () => ({ name: '周挑战', phone: '13900008888', dinerCount: 3 }),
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
    clearTimeout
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

// =========================================================================
// SUITE 1: RAPID DRAWER LIFECYCLE & STATE INVARIANT STRESS TEST
// =========================================================================

test('[STRESS-DRAWER-01] Rapid 100x consecutive toggleCopilot executions correctly alternate copilotVisible and maintain bottom anchor', () => {
  const page = createPageInstance(loadDiningPage({}), { copilotVisible: false })

  for (let i = 0; i < 100; i++) {
    const expectedBefore = page.data.copilotVisible
    page.toggleCopilot()
    assert.equal(page.data.copilotVisible, !expectedBefore, `Iteration ${i}: copilotVisible must invert`)
    assert.equal(page.data.copilotScrollTarget, 'copilot-bottom-anchor', `Iteration ${i}: anchor must remain bottom anchor`)
  }

  assert.equal(page.data.copilotVisible, false, '100 toggles starting from false must end in false')
})

test('[STRESS-DRAWER-02] toggleCopilot handles uninitialized/null copilotVisible cleanly', () => {
  const page = createPageInstance(loadDiningPage({}), { copilotVisible: undefined })
  page.toggleCopilot()
  assert.equal(page.data.copilotVisible, true, 'Undefined copilotVisible should toggle to true')

  page.data.copilotVisible = null
  page.toggleCopilot()
  assert.equal(page.data.copilotVisible, true, 'Null copilotVisible should toggle to true')
})

test('[STRESS-DRAWER-03] Rapid drawer open/close during active loading state does not corrupt copilotLoading or copilotMessages', () => {
  const page = createPageInstance(loadDiningPage({}), {
    copilotVisible: false,
    copilotLoading: true,
    copilotMessages: [{ role: 'assistant', content: '处理中...' }]
  })

  for (let i = 0; i < 20; i++) {
    page.toggleCopilot()
    assert.equal(page.data.copilotLoading, true, 'Drawer toggle must not reset ongoing loading flag')
    assert.equal(page.data.copilotMessages.length, 1, 'Messages must remain intact during drawer toggles')
  }
})

// =========================================================================
// SUITE 2: ASSISTANT MESSAGES & SERVICE CARD LIFECYCLE STRESS TEST
// =========================================================================

test('[STRESS-MSG-01] High-volume mixed message stream (100+ items) with structured cards, order batches, and service cards', () => {
  const messages = []
  for (let i = 0; i < 120; i++) {
    const type = i % 4
    if (type === 0) {
      messages.push({
        role: 'user',
        content: `用户诉求 #${i}`
      })
    } else if (type === 1) {
      messages.push({
        role: 'assistant',
        content: `普通助手文本回复 #${i}`
      })
    } else if (type === 2) {
      messages.push({
        role: 'assistant',
        content: `加菜卡片回复 #${i}`,
        structuredCard: {
          badge: '加购',
          title: `菜品 #${i}`,
          meta: '单价: ¥28 · 调整: +1 份'
        }
      })
    } else {
      messages.push({
        role: 'assistant',
        content: `服务呼叫回复 #${i}`,
        serviceCard: {
          eventId: `evt_stress_${i}`,
          icon: '🚰',
          title: '桌面专属服务',
          status: 'PENDING',
          statusDesc: '服务员已接单前往',
          serviceType: i % 2 === 0 ? '倒水服务' : '呼叫服务员',
          selfServiceTip: '茶水自助区位于调料台右侧'
        }
      })
    }
  }

  const page = createPageInstance(loadDiningPage({}), {
    copilotMessages: messages
  })

  assert.equal(page.data.copilotMessages.length, 120)
  const serviceCards = page.data.copilotMessages.filter(m => Boolean(m.serviceCard))
  assert.equal(serviceCards.length, 30, 'Should have exactly 30 service cards in mixed stream')

  // Cancel one specific service card
  page.cancelServiceCall({ currentTarget: { dataset: { eventId: 'evt_stress_3' } } })
  const target = page.data.copilotMessages.find(m => m.serviceCard && m.serviceCard.eventId === 'evt_stress_3')
  assert.equal(target.serviceCard.status, 'CANCELLED')
  assert.equal(target.serviceCard.statusDesc, '已取消呼叫')

  // Remaining 29 service cards must still be PENDING
  const activeCards = page.data.copilotMessages.filter(m => m.serviceCard && m.serviceCard.status === 'PENDING')
  assert.equal(activeCards.length, 29)
})

test('[STRESS-MSG-02] Service cards with sparse, missing, or extreme fields render without crashing', () => {
  const sparseMessages = [
    {
      role: 'assistant',
      content: '无任何可选字段的服务卡片',
      serviceCard: {
        eventId: 'evt_sparse_001'
        // missing icon, title, status, statusDesc, serviceType, selfServiceTip
      }
    },
    {
      role: 'assistant',
      content: '空字符串字段服务卡片',
      serviceCard: {
        eventId: 'evt_empty_002',
        icon: '',
        title: '',
        status: '',
        statusDesc: '',
        serviceType: '',
        selfServiceTip: ''
      }
    },
    {
      role: 'assistant',
      content: '超长文本服务卡片',
      serviceCard: {
        eventId: 'evt_long_003',
        icon: '🔔',
        title: '超长标题'.repeat(20),
        status: 'PENDING',
        statusDesc: '处理中',
        serviceType: '特急催菜'.repeat(10),
        selfServiceTip: '特别提醒说明'.repeat(30)
      }
    }
  ]

  const page = createPageInstance(loadDiningPage({}), {
    copilotMessages: sparseMessages
  })

  // Cancel sparse card
  page.cancelServiceCall({ currentTarget: { dataset: { eventId: 'evt_sparse_001' } } })
  assert.equal(page.data.copilotMessages[0].serviceCard.status, 'CANCELLED')
  assert.equal(page.data.copilotMessages[0].serviceCard.statusDesc, '已取消呼叫')

  // Cancel long card
  page.cancelServiceCall({ currentTarget: { dataset: { eventId: 'evt_long_003' } } })
  assert.equal(page.data.copilotMessages[2].serviceCard.status, 'CANCELLED')
})

test('[STRESS-MSG-03] Static template validation: dining.wxml contains resilient conditional bindings for .copilot-service-card', () => {
  const wxml = fs.readFileSync(path.join(__dirname, 'dining.wxml'), 'utf8')

  assert.ok(wxml.includes('class="copilot-service-card"'), 'Must contain copilot-service-card container')
  assert.ok(wxml.includes('wx:if="{{item.serviceCard}}"'), 'Must be conditionally bound to item.serviceCard')
  assert.ok(wxml.includes('bindtap="cancelServiceCall"'), 'Must bind cancelServiceCall event')
  assert.ok(wxml.includes('data-event-id="{{item.serviceCard.eventId}}"'), 'Must pass eventId in dataset')
  assert.ok(wxml.includes('wx:if="{{item.serviceCard.status !== \'CANCELLED\'}}"'), 'Cancel button must be hidden when status is CANCELLED')
  assert.ok(wxml.includes('item.serviceCard.status === \'CANCELLED\' ? \'cancelled\' : \'active\''), 'Must toggle status pill CSS class')
})

test('[STRESS-MSG-04] Static style validation: dining.wxss contains pure white modern card styles and clean contrasts', () => {
  const wxss = fs.readFileSync(path.join(__dirname, 'dining.wxss'), 'utf8')

  assert.ok(wxss.includes('.copilot-service-card'), 'WXSS must contain .copilot-service-card definition')
  assert.ok(wxss.includes('background: #ffffff;'), 'Service card container must be pure white #ffffff')
  assert.ok(wxss.includes('.service-cancel-btn'), 'WXSS must contain .service-cancel-btn')
  assert.ok(wxss.includes('.service-card-status.active'), 'WXSS must define active status styling')
  assert.ok(wxss.includes('.service-card-status.cancelled'), 'WXSS must define cancelled status styling')
  // Ensure no camera icon references in wxss
  assert.ok(!wxss.includes('.copilot-accessory-btn'), 'WXSS should not style removed camera accessory button')
})

// =========================================================================
// SUITE 3: cancelServiceCall STRESS TESTING (MISSING VS VALID EVENT ID)
// =========================================================================

test('[STRESS-CANCEL-01] Valid eventId selectively cancels only the designated service card in a multi-card conversation', () => {
  let toastMsg = ''
  const page = createPageInstance(loadDiningPage({}, { showToast(opts) { toastMsg = opts && opts.title } }), {
    copilotMessages: [
      {
        role: 'assistant',
        content: '倒水呼叫',
        serviceCard: { eventId: 'evt_A', status: 'PENDING', statusDesc: '已呼叫' }
      },
      {
        role: 'assistant',
        content: '加筷子呼叫',
        serviceCard: { eventId: 'evt_B', status: 'PENDING', statusDesc: '已呼叫' }
      },
      {
        role: 'assistant',
        content: '拿纸巾呼叫',
        serviceCard: { eventId: 'evt_C', status: 'PENDING', statusDesc: '已呼叫' }
      }
    ]
  })

  // Cancel B
  page.cancelServiceCall({ currentTarget: { dataset: { eventId: 'evt_B' } } })
  assert.equal(toastMsg, '已取消服务呼叫')
  assert.equal(page.data.copilotMessages[0].serviceCard.status, 'PENDING')
  assert.equal(page.data.copilotMessages[1].serviceCard.status, 'CANCELLED')
  assert.equal(page.data.copilotMessages[1].serviceCard.statusDesc, '已取消呼叫')
  assert.equal(page.data.copilotMessages[2].serviceCard.status, 'PENDING')

  // Cancel A
  page.cancelServiceCall({ currentTarget: { dataset: { eventId: 'evt_A' } } })
  assert.equal(page.data.copilotMessages[0].serviceCard.status, 'CANCELLED')
  assert.equal(page.data.copilotMessages[1].serviceCard.status, 'CANCELLED')
  assert.equal(page.data.copilotMessages[2].serviceCard.status, 'PENDING')
})

test('[STRESS-CANCEL-02] Missing eventId (empty dataset or null) cancels all active service cards as safety fallback', () => {
  let toastCount = 0
  const page = createPageInstance(loadDiningPage({}, { showToast() { toastCount++ } }), {
    copilotMessages: [
      { role: 'assistant', content: '倒水', serviceCard: { eventId: 'evt_1', status: 'PENDING' } },
      { role: 'assistant', content: '加汤', serviceCard: { eventId: 'evt_2', status: 'PENDING' } },
      { role: 'assistant', content: '普通回复' }
    ]
  })

  // Trigger cancelServiceCall with empty dataset (no eventId)
  page.cancelServiceCall({ currentTarget: { dataset: {} } })
  assert.equal(toastCount, 1)
  assert.equal(page.data.copilotMessages[0].serviceCard.status, 'CANCELLED')
  assert.equal(page.data.copilotMessages[1].serviceCard.status, 'CANCELLED')
  assert.equal(page.data.copilotMessages[2].serviceCard, undefined)
})

test('[STRESS-CANCEL-03] Null or undefined invocation arguments do not throw null pointer errors', () => {
  const page = createPageInstance(loadDiningPage({}), {
    copilotMessages: [
      { role: 'assistant', content: '倒水', serviceCard: { eventId: 'evt_x', status: 'PENDING' } }
    ]
  })

  // Null argument
  assert.doesNotThrow(() => {
    page.cancelServiceCall(null)
  }, 'cancelServiceCall(null) must not throw')

  // Undefined argument
  assert.doesNotThrow(() => {
    page.cancelServiceCall(undefined)
  }, 'cancelServiceCall(undefined) must not throw')

  // Empty object argument
  assert.doesNotThrow(() => {
    page.cancelServiceCall({})
  }, 'cancelServiceCall({}) must not throw')

  // currentTarget is null
  assert.doesNotThrow(() => {
    page.cancelServiceCall({ currentTarget: null })
  }, 'cancelServiceCall({ currentTarget: null }) must not throw')

  // currentTarget has null dataset
  assert.doesNotThrow(() => {
    page.cancelServiceCall({ currentTarget: { dataset: null } })
  }, 'cancelServiceCall({ currentTarget: { dataset: null } }) must not throw')
})

test('[STRESS-CANCEL-04] Non-matching eventId does not affect existing cards and does not crash', () => {
  const page = createPageInstance(loadDiningPage({}), {
    copilotMessages: [
      { role: 'assistant', content: '倒水', serviceCard: { eventId: 'evt_target_01', status: 'PENDING', statusDesc: '已呼叫' } }
    ]
  })

  page.cancelServiceCall({ currentTarget: { dataset: { eventId: 'evt_different_99' } } })
  assert.equal(page.data.copilotMessages[0].serviceCard.status, 'PENDING')
  assert.equal(page.data.copilotMessages[0].serviceCard.statusDesc, '已呼叫')
})

test('[STRESS-CANCEL-05] Idempotency: repeated rapid cancellations on already cancelled card do not cause state corruption', () => {
  const page = createPageInstance(loadDiningPage({}), {
    copilotMessages: [
      { role: 'assistant', content: '倒水', serviceCard: { eventId: 'evt_repeat_01', status: 'PENDING' } }
    ]
  })

  for (let i = 0; i < 50; i++) {
    page.cancelServiceCall({ currentTarget: { dataset: { eventId: 'evt_repeat_01' } } })
    assert.equal(page.data.copilotMessages[0].serviceCard.status, 'CANCELLED')
    assert.equal(page.data.copilotMessages[0].serviceCard.statusDesc, '已取消呼叫')
  }
})

test('[STRESS-CANCEL-06] High-load cancellation: 50 successive cancellations across 200 messages complete within strict timing constraint (<100ms)', () => {
  const largeMessages = []
  for (let i = 0; i < 200; i++) {
    largeMessages.push({
      role: 'assistant',
      content: `Message ${i}`,
      serviceCard: i % 5 === 0 ? { eventId: `evt_${i}`, status: 'PENDING' } : null
    })
  }

  const page = createPageInstance(loadDiningPage({}), {
    copilotMessages: largeMessages
  })

  const start = Date.now()
  for (let i = 0; i < 50; i++) {
    page.cancelServiceCall({ currentTarget: { dataset: { eventId: `evt_${i * 5}` } } })
  }
  const duration = Date.now() - start
  assert.ok(duration < 100, `High-load cancellations took ${duration}ms, expected <100ms`)

  // Verify that target cards are CANCELLED
  assert.equal(page.data.copilotMessages[0].serviceCard.status, 'CANCELLED')
  assert.equal(page.data.copilotMessages[25].serviceCard.status, 'CANCELLED')
})

// =========================================================================
// SUITE 4: PAGE METHODS NULL-SAFETY & STRESS INVOCATIONS
// =========================================================================

test('[STRESS-METHODS-01] onCopilotInput handles empty, whitespace, huge payloads, and special characters', () => {
  const page = createPageInstance(loadDiningPage({}))

  // Empty string
  page.onCopilotInput({ detail: { value: '' } })
  assert.equal(page.data.copilotInput, '')

  // Whitespace
  page.onCopilotInput({ detail: { value: '   \n\t  ' } })
  assert.equal(page.data.copilotInput, '   \n\t  ')

  // Huge 10k character payload
  const hugeText = '加一份牛肉'.repeat(2000)
  page.onCopilotInput({ detail: { value: hugeText } })
  assert.equal(page.data.copilotInput.length, hugeText.length)

  // Emojis and unicode
  page.onCopilotInput({ detail: { value: '🍲 🍚 🥢 🚰 帮我倒水！' } })
  assert.equal(page.data.copilotInput, '🍲 🍚 🥢 🚰 帮我倒水！')
})

test('[STRESS-METHODS-02] sendCopilotMessage loading guard rejects duplicate concurrent dispatches', async () => {
  let apiCalls = 0
  const api = {
    async post() {
      apiCalls++
      return { reply: '收到' }
    }
  }

  const page = createPageInstance(loadDiningPage(api), {
    sessionId: 'sess_guard_test',
    openid: 'openid_guard_test',
    copilotInput: '帮我倒水',
    copilotLoading: true // already loading
  })

  await page.sendCopilotMessage()
  assert.equal(apiCalls, 0, 'Must early return when copilotLoading is true')
  assert.equal(page.data.copilotInput, '帮我倒水', 'Input must not be cleared when blocked by loading guard')
})

test('[STRESS-METHODS-03] sendCopilotMessage table-binding guard prompts table selection when tableId/sessionId missing', async () => {
  let toastMsg = ''
  const page = createPageInstance(loadDiningPage({}, { showToast(opts) { toastMsg = opts && opts.title } }), {
    sessionId: null,
    tableId: null,
    copilotInput: '帮我倒水',
    copilotLoading: false
  })

  await page.sendCopilotMessage()
  assert.equal(toastMsg, '请先选择就餐桌位')
  assert.equal(page.data.tablePickerVisible, true, 'tablePickerVisible must be opened')
})

test('[STRESS-METHODS-04] sendCopilotMessage API failure safely recovers loading flag and shows error message', async () => {
  const api = {
    async post() {
      throw new Error('网络超时连接中断')
    }
  }

  const page = createPageInstance(loadDiningPage(api), {
    sessionId: 'sess_err_test',
    openid: 'openid_err_test',
    copilotInput: '帮我倒水',
    copilotMessages: []
  })

  await page.sendCopilotMessage()
  assert.equal(page.data.copilotLoading, false, 'copilotLoading must be reset to false after error')
  const lastMsg = page.data.copilotMessages[page.data.copilotMessages.length - 1]
  assert.equal(lastMsg.role, 'assistant')
  assert.match(lastMsg.content, /抱歉，服务繁忙：网络超时连接中断/)
})

test('[STRESS-METHODS-05] toggleVoiceMode, onCopilotAccessory, and onCopilotSettings endure 50 rapid calls without exception', () => {
  let toastCount = 0
  const page = createPageInstance(loadDiningPage({}, { showToast() { toastCount++ } }))

  for (let i = 0; i < 50; i++) {
    assert.doesNotThrow(() => page.toggleVoiceMode())
    assert.doesNotThrow(() => page.onCopilotAccessory())
    assert.doesNotThrow(() => page.onCopilotSettings())
  }

  assert.ok(toastCount >= 150, 'All toast invocations must trigger safely')
})

test('[STRESS-METHODS-06] sendCopilotPreset handles missing, empty, or malformed dataset gracefully', () => {
  const page = createPageInstance(loadDiningPage({}))

  assert.doesNotThrow(() => page.sendCopilotPreset(null))
  assert.doesNotThrow(() => page.sendCopilotPreset(undefined))
  assert.doesNotThrow(() => page.sendCopilotPreset({}))
  assert.doesNotThrow(() => page.sendCopilotPreset({ currentTarget: null }))
  assert.doesNotThrow(() => page.sendCopilotPreset({ currentTarget: { dataset: {} } }))
  assert.doesNotThrow(() => page.sendCopilotPreset({ currentTarget: { dataset: { text: '' } } }))
})

test('[STRESS-METHODS-07] confirmCopilotActionCard and cancelCopilotActionCard handle null or malformed currentActionCard', async () => {
  const page = createPageInstance(loadDiningPage({}), { currentActionCard: null })

  await assert.doesNotReject(async () => {
    await page.confirmCopilotActionCard()
  })

  assert.doesNotThrow(() => {
    page.cancelCopilotActionCard()
  })
})

test('[STRESS-METHODS-08] cancelServiceCall handles null or undefined copilotMessages array safely', () => {
  const page = createPageInstance(loadDiningPage({}), { copilotMessages: null })

  assert.doesNotThrow(() => {
    page.cancelServiceCall({ currentTarget: { dataset: { eventId: 'evt_any' } } })
  })
  assert.equal(page.data.copilotMessages.length, 0)

  page.data.copilotMessages = undefined
  assert.doesNotThrow(() => {
    page.cancelServiceCall({ currentTarget: { dataset: { eventId: 'evt_any' } } })
  })
  assert.equal(page.data.copilotMessages.length, 0)
})

