const assert = require('node:assert/strict')
const fs = require('node:fs')
const path = require('node:path')
const test = require('node:test')
const vm = require('node:vm')

function loadDiningPage(apiMock = {}, wxOverrides = {}) {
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
        resolveCustomerIdentity: async () => ({ openid: 'openid-challenger-m1-1', unionid: '' }),
        getCustomerProfile: () => ({ name: '测试顾客', phone: '13800001111', dinerCount: 2 }),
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

/**
 * Simple CSS rule block parser for extracting property-value declarations
 */
function parseCssRules(cssText) {
  const rules = {}
  // Remove comments
  const cleanCss = cssText.replace(/\/\*[\s\S]*?\*\//g, '')
  // Match selector { body }
  const regex = /([^{]+)\{([^}]+)\}/g
  let match
  while ((match = regex.exec(cleanCss)) !== null) {
    const selectors = match[1].split(',').map(s => s.trim()).filter(Boolean)
    const body = match[2].trim()
    const declarations = {}
    body.split(';').forEach(decl => {
      const idx = decl.indexOf(':')
      if (idx > 0) {
        const prop = decl.slice(0, idx).trim().toLowerCase()
        const val = decl.slice(idx + 1).trim()
        declarations[prop] = val
      }
    })
    selectors.forEach(sel => {
      rules[sel] = Object.assign(rules[sel] || {}, declarations)
    })
  }
  return rules
}

// =========================================================================
// SUITE 1: Camera Icon 📷 Strict Absence & Input Bar Layout
// =========================================================================

test('[Empirical M1-1] WXML: Camera icon 📷 is strictly absent across entire dining.wxml', () => {
  const wxmlPath = path.join(__dirname, 'dining.wxml')
  const wxml = fs.readFileSync(wxmlPath, 'utf8')

  // Direct character inspection
  assert.equal(wxml.includes('📷'), false, 'dining.wxml must NOT contain camera emoji 📷')
  assert.equal(wxml.includes('\uD83D\uDCF7'), false, 'dining.wxml must NOT contain UTF-16 camera surrogate pair')
  
  // Tag / class inspection
  assert.equal(wxml.includes('copilot-accessory-btn'), false, 'dining.wxml must NOT contain copilot-accessory-btn class')
  
  // Verify input bar structure: contains text input, voice button, and send button only
  const inputBarStart = wxml.indexOf('<view class="copilot-input-bar">')
  assert.ok(inputBarStart > -1, 'dining.wxml must contain copilot-input-bar container')
  // Match the closing </view> of copilot-input-bar (after copilot-send-btn)
  const sendBtnIdx = wxml.indexOf('class="copilot-send-btn"', inputBarStart)
  assert.ok(sendBtnIdx > -1, 'copilot-input-bar must contain copilot-send-btn')
  const inputBarEnd = wxml.indexOf('</view>', sendBtnIdx)
  const inputBarSnippet = wxml.slice(inputBarStart, inputBarEnd + 7)
  
  assert.equal(inputBarSnippet.includes('📷'), false, 'Input bar snippet must NOT contain camera icon')
  assert.equal(inputBarSnippet.includes('copilot-accessory-btn'), false, 'Input bar must NOT contain copilot-accessory-btn')
  assert.ok(inputBarSnippet.includes('copilot-text-input'), 'Input bar must contain copilot-text-input')
  assert.ok(inputBarSnippet.includes('copilot-voice-btn'), 'Input bar must contain copilot-voice-btn')
  assert.ok(inputBarSnippet.includes('copilot-send-btn'), 'Input bar must contain copilot-send-btn')
})

test('[Empirical M1-1] WXML: Service Action Card (.copilot-service-card) template is properly mounted', () => {
  const wxmlPath = path.join(__dirname, 'dining.wxml')
  const wxml = fs.readFileSync(wxmlPath, 'utf8')

  assert.ok(wxml.includes('copilot-service-card'), 'WXML must define .copilot-service-card')
  assert.ok(wxml.includes('service-card-header'), 'WXML must define service-card-header')
  assert.ok(wxml.includes('service-card-title'), 'WXML must define service-card-title')
  assert.ok(wxml.includes('service-card-status'), 'WXML must define service-card-status')
  assert.ok(wxml.includes('service-detail-row'), 'WXML must define service-detail-row')
  assert.ok(wxml.includes('service-tip-box'), 'WXML must define service-tip-box')
  assert.ok(wxml.includes('service-cancel-btn'), 'WXML must define service-cancel-btn')
  assert.ok(wxml.includes('bindtap="cancelServiceCall"'), 'WXML must bind cancelServiceCall')
})

// =========================================================================
// SUITE 2: onCopilotAccessory() Runtime & Contract Safety
// =========================================================================

test('[Empirical M1-1] JS: onCopilotAccessory() remains callable on Page without error', () => {
  let toastMsg = ''
  let toastIcon = ''
  const wxOverrides = {
    showToast(opts) {
      toastMsg = opts?.title || ''
      toastIcon = opts?.icon || ''
    }
  }
  const pageDef = loadDiningPage({}, wxOverrides)
  assert.equal(typeof pageDef.onCopilotAccessory, 'function', 'onCopilotAccessory must be defined as a function on Page')

  const page = createPageInstance(pageDef, { copilotVisible: true })

  // 1. Standard execution without args
  assert.doesNotThrow(() => {
    page.onCopilotAccessory()
  }, 'onCopilotAccessory() invocation must not throw exceptions')
  assert.match(toastMsg, /拍照识别/, 'Toast title must mention feature status')
  assert.equal(toastIcon, 'none', 'Toast icon should be none')

  // 2. Stress / boundary execution with edge arguments
  assert.doesNotThrow(() => page.onCopilotAccessory(null), 'Calling with null must not throw')
  assert.doesNotThrow(() => page.onCopilotAccessory(undefined), 'Calling with undefined must not throw')
  assert.doesNotThrow(() => page.onCopilotAccessory({}), 'Calling with empty object must not throw')
  assert.doesNotThrow(() => page.onCopilotAccessory({ currentTarget: {} }), 'Calling with mock event must not throw')
  assert.doesNotThrow(() => page.onCopilotAccessory(42), 'Calling with numeric arg must not throw')

  // 3. Re-execution loop
  for (let i = 0; i < 50; i++) {
    page.onCopilotAccessory()
  }
  assert.equal(page.data.copilotVisible, true, 'Page state must remain uncorrupted after repeated calls')
})

test('[Empirical M1-1] JS: cancelServiceCall() handles cancellations and edge cases safely', () => {
  let toastMsg = ''
  const wxOverrides = {
    showToast(opts) { toastMsg = opts?.title || '' }
  }
  const pageDef = loadDiningPage({}, wxOverrides)
  assert.equal(typeof pageDef.cancelServiceCall, 'function', 'cancelServiceCall must be defined on Page')

  const page = createPageInstance(pageDef, {
    copilotMessages: [
      {
        role: 'assistant',
        content: '好的，已为您呼叫服务员提供倒水服务',
        serviceCard: {
          eventId: 'evt_water_001',
          status: 'PENDING',
          statusDesc: '服务员已接单前往'
        }
      },
      {
        role: 'assistant',
        content: '另一条普通消息'
      }
    ]
  })

  // 1. Cancel target event
  page.cancelServiceCall({ currentTarget: { dataset: { eventId: 'evt_water_001' } } })
  assert.equal(toastMsg, '已取消服务呼叫')
  assert.equal(page.data.copilotMessages[0].serviceCard.status, 'CANCELLED')
  assert.equal(page.data.copilotMessages[0].serviceCard.statusDesc, '已取消呼叫')

  // 2. Non-matching event ID leaves cards unchanged
  page.cancelServiceCall({ currentTarget: { dataset: { eventId: 'non_existent_evt' } } })
  assert.equal(page.data.copilotMessages[0].serviceCard.status, 'CANCELLED')

  // 3. Null / undefined event argument handled gracefully
  assert.doesNotThrow(() => page.cancelServiceCall(null))
  assert.doesNotThrow(() => page.cancelServiceCall(undefined))
  assert.doesNotThrow(() => page.cancelServiceCall({}))

  // 4. Empty copilotMessages handled gracefully
  const emptyPage = createPageInstance(pageDef, { copilotMessages: [] })
  assert.doesNotThrow(() => emptyPage.cancelServiceCall({ currentTarget: { dataset: { eventId: 'e1' } } }))
})

// =========================================================================
// SUITE 3: Dark Theme Elimination (#0f172a background & neon cyan borders)
// =========================================================================

test('[Empirical M1-1] WXSS: Dark theme tokens are eliminated from .copilot-drawer and bubbles', () => {
  const wxssPath = path.join(__dirname, 'dining.wxss')
  const wxss = fs.readFileSync(wxssPath, 'utf8')
  const rules = parseCssRules(wxss)

  // 1. .copilot-drawer background must NOT be #0f172a
  assert.ok(rules['.copilot-drawer'], '.copilot-drawer rule must exist')
  const drawerBg = rules['.copilot-drawer']['background']
  assert.notEqual(drawerBg, '#0f172a', '.copilot-drawer background must NOT be dark #0f172a')
  assert.equal(drawerBg, '#f8fafc', '.copilot-drawer background must be light gray #f8fafc')

  // 2. .copilot-drawer border must NOT have neon cyan (#38bdf8 or rgba(56, 189, 248))
  const drawerBorder = rules['.copilot-drawer']['border-top'] || ''
  assert.equal(drawerBorder.includes('#38bdf8'), false, '.copilot-drawer border-top must NOT contain neon cyan #38bdf8')
  assert.equal(drawerBorder.includes('56, 189, 248'), false, '.copilot-drawer border-top must NOT contain neon cyan rgba(56, 189, 248)')

  // 3. .copilot-msg-bubble (assistant) background must NOT be #1e293b or #0f172a
  const assistantBubbleRule = rules['.copilot-msg-item.assistant .copilot-msg-bubble']
  assert.ok(assistantBubbleRule, 'assistant bubble rule must exist')
  const bubbleBg = assistantBubbleRule['background']
  assert.notEqual(bubbleBg, '#1e293b', 'Assistant bubble background must NOT be #1e293b')
  assert.notEqual(bubbleBg, '#0f172a', 'Assistant bubble background must NOT be #0f172a')
  assert.equal(bubbleBg, '#ffffff', 'Assistant bubble background must be pure white #ffffff')

  // 4. .copilot-structured-card must NOT be #1e293b
  assert.ok(rules['.copilot-structured-card'], '.copilot-structured-card must exist')
  assert.notEqual(rules['.copilot-structured-card']['background'], '#1e293b')
  assert.equal(rules['.copilot-structured-card']['background'], '#f8fafc')

  // 5. .copilot-action-trace must NOT be dark rgba(15, 23, 42, ...)
  assert.ok(rules['.copilot-action-trace'], '.copilot-action-trace must exist')
  assert.equal((rules['.copilot-action-trace']['background'] || '').includes('15, 23, 42'), false)
  assert.equal(rules['.copilot-action-trace']['background'], '#ffffff')

  // 6. .copilot-action-card must NOT be dark #1e293b with neon cyan border
  assert.ok(rules['.copilot-action-card'], '.copilot-action-card must exist')
  assert.notEqual(rules['.copilot-action-card']['background'], '#1e293b')
  assert.equal(rules['.copilot-action-card']['background'], '#ffffff')
  assert.equal((rules['.copilot-action-card']['border'] || '').includes('#38bdf8'), false)

  // 7. .copilot-chip-capsule must NOT be dark rgba(30, 41, 59) with neon cyan text/border
  assert.ok(rules['.copilot-chip-capsule'], '.copilot-chip-capsule must exist')
  assert.equal((rules['.copilot-chip-capsule']['background'] || '').includes('30, 41, 59'), false)
  assert.equal(rules['.copilot-chip-capsule']['background'], '#ffffff')
  assert.equal((rules['.copilot-chip-capsule']['border'] || '').includes('56, 189, 248'), false)

  // 8. .copilot-input-bar must NOT be dark #1e293b
  assert.ok(rules['.copilot-input-bar'], '.copilot-input-bar must exist')
  assert.notEqual(rules['.copilot-input-bar']['background'], '#1e293b')
  assert.equal(rules['.copilot-input-bar']['background'], '#ffffff')

  // 9. .copilot-modal-mask must be soft translucent (0.45) rather than heavy 0.65
  assert.ok(rules['.copilot-modal-mask'], '.copilot-modal-mask must exist')
  assert.equal(rules['.copilot-modal-mask']['background'], 'rgba(0, 0, 0, 0.45)')
})

// =========================================================================
// SUITE 4: Light Theme Tokens Presence & Proper Configuration
// =========================================================================

test('[Empirical M1-1] WXSS: Light theme tokens (#ffffff, #f8fafc, #d1d5db, #10b981) are present and properly configured', () => {
  const wxssPath = path.join(__dirname, 'dining.wxss')
  const wxss = fs.readFileSync(wxssPath, 'utf8')
  const rules = parseCssRules(wxss)

  // Token 1: #ffffff (Pure White Card Backgrounds)
  assert.equal(rules['.copilot-msg-item.assistant .copilot-msg-bubble']['background'], '#ffffff', 'Assistant bubble must be #ffffff')
  assert.equal(rules['.copilot-action-trace']['background'], '#ffffff', 'Action trace card must be #ffffff')
  assert.equal(rules['.copilot-order-batch-card']['background'], '#ffffff', 'Order batch card must be #ffffff')
  assert.equal(rules['.copilot-service-card']['background'], '#ffffff', 'Service action card must be #ffffff')
  assert.equal(rules['.copilot-action-card']['background'], '#ffffff', 'Action card must be #ffffff')
  assert.equal(rules['.copilot-chip-capsule']['background'], '#ffffff', 'Quick chip capsule must be #ffffff')
  assert.equal(rules['.copilot-input-bar']['background'], '#ffffff', 'Input bar pill must be #ffffff')

  // Token 2: #f8fafc (Light Slate/Gray Backgrounds)
  assert.equal(rules['.copilot-drawer']['background'], '#f8fafc', 'Drawer container background must be #f8fafc')
  assert.equal(rules['.copilot-structured-card']['background'], '#f8fafc', 'Structured card background must be #f8fafc')
  assert.equal(rules['.service-tip-box']['background'], '#f8fafc', 'Service tip box background must be #f8fafc')
  assert.equal(rules['.service-cancel-btn']['background'], '#f8fafc', 'Service cancel button background must be #f8fafc')

  // Token 3: #d1d5db (Minimalist Drag Handle)
  assert.ok(rules['.copilot-drag-handle'], '.copilot-drag-handle must exist')
  assert.equal(rules['.copilot-drag-handle']['background'], '#d1d5db', 'Drag handle background must be #d1d5db')
  assert.equal(rules['.copilot-drag-handle']['width'], '80rpx', 'Drag handle width should be 80rpx')
  assert.equal(rules['.copilot-drag-handle']['height'], '8rpx', 'Drag handle height should be 8rpx')
  assert.equal(rules['.copilot-drag-handle']['border-radius'], '999rpx', 'Drag handle border-radius should be 999rpx')

  // Token 4: #10b981 (Emerald Accent & Status)
  assert.ok(rules['.copilot-status-dot'], '.copilot-status-dot must exist')
  assert.equal(rules['.copilot-status-dot']['background'], '#10b981', 'Status dot must be #10b981')

  assert.ok(rules['.copilot-voice-btn'], '.copilot-voice-btn must exist')
  assert.equal(rules['.copilot-voice-btn']['color'], '#10b981', 'Voice button color must be #10b981')

  assert.ok(rules['.copilot-send-btn'], '.copilot-send-btn must exist')
  assert.ok(rules['.copilot-send-btn']['background'].includes('#10b981'), 'Send button gradient must include #10b981')

  const userBubbleRule = rules['.copilot-msg-item.user .copilot-msg-bubble']
  assert.ok(userBubbleRule, 'User bubble rule must exist')
  assert.ok(userBubbleRule['background'].includes('#10b981'), 'User bubble gradient must include #10b981')

  assert.ok(rules['.copilot-order-batch-card'], '.copilot-order-batch-card must exist')
  assert.ok(rules['.copilot-order-batch-card']['border-top'].includes('#10b981'), 'Order batch card top accent must be #10b981')
})

// =========================================================================
// SUITE 5: Adversarial Deep Scan for Color Leaks & Deprecated Dark Tokens
// =========================================================================

test('[Empirical M1-1] Adversarial: Zero dark background (#0f172a / #1e293b) or neon cyan border leaks in drawer section', () => {
  const wxssPath = path.join(__dirname, 'dining.wxss')
  const wxss = fs.readFileSync(wxssPath, 'utf8')

  const sectionStart = wxss.indexOf('智味 AI 专属管家 现代纯白/浅灰卡片抽屉视觉规范')
  assert.ok(sectionStart > -1, 'Copilot visual specification section header must exist')
  const sectionEnd = wxss.indexOf('购物车角标弹性跳动动画', sectionStart)
  assert.ok(sectionEnd > -1, 'Section end boundary must exist')
  const sectionText = wxss.slice(sectionStart, sectionEnd)

  // 1. Ensure #0f172a is never used as a background
  const darkBgMatches = sectionText.match(/background(?:-color)?:\s*#0f172a/gi) || []
  assert.equal(darkBgMatches.length, 0, `No background:#0f172a allowed in drawer section (found: ${darkBgMatches.length})`)

  // 2. Ensure #1e293b is never used as a background
  const slateBgMatches = sectionText.match(/background(?:-color)?:\s*#1e293b/gi) || []
  assert.equal(slateBgMatches.length, 0, `No background:#1e293b allowed in drawer section (found: ${slateBgMatches.length})`)

  // 3. Ensure neon cyan #38bdf8 is never used as a border
  const cyanBorderMatches = sectionText.match(/border(?:-[a-z]+)?:\s*[^;]*#38bdf8/gi) || []
  assert.equal(cyanBorderMatches.length, 0, `No border containing #38bdf8 allowed in drawer section (found: ${cyanBorderMatches.length})`)

  // 4. Ensure neon cyan rgba(56, 189, 248, ...) is never used as a border
  const cyanRgbaBorderMatches = sectionText.match(/border(?:-[a-z]+)?:\s*[^;]*56,\s*189,\s*248/gi) || []
  assert.equal(cyanRgbaBorderMatches.length, 0, `No border containing rgba(56, 189, 248) allowed in drawer section (found: ${cyanRgbaBorderMatches.length})`)

  // 5. Positive assertion: #0f172a is ONLY permitted for dark text color (headings/titles for contrast)
  const textColorMatches = sectionText.match(/color:\s*#0f172a/gi) || []
  assert.ok(textColorMatches.length >= 3, 'High-contrast text typography must use #0f172a for header/titles')
})

test('[Empirical M1-1] Adversarial: dining.wxml template purity and zero unbonded accessory references', () => {
  const wxmlPath = path.join(__dirname, 'dining.wxml')
  const wxml = fs.readFileSync(wxmlPath, 'utf8')

  // Verify camera emoji is absent across entire 700+ line template
  assert.equal(wxml.includes('📷'), false)
  // Verify copilot-accessory-btn is absent
  assert.equal(wxml.includes('copilot-accessory-btn'), false)
  // Verify onCopilotAccessory is NOT bound to any UI element in dining.wxml (since button was removed)
  assert.equal(wxml.includes('bindtap="onCopilotAccessory"'), false, 'dining.wxml must NOT have bindtap="onCopilotAccessory"')
})
