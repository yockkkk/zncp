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
        resolveCustomerIdentity: async () => ({ openid: 'openid-health-test', unionid: '' }),
        getCustomerProfile: () => ({ name: '测试顾客', phone: '13812345678', dinerCount: 2 }),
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

function createPageInstance(definition, initialData) {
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

test('[HEALTH-01] Copilot chat receives recommendationCard and attaches it to message stream', async () => {
  const apiMock = {
    async post(url, payload) {
      if (url === '/customer/copilot/chat') {
        return {
          reply: '【🩺 肠胃呵护饮食建议】建议选择温和软烂的流质食物。',
          intent: 'HEALTH_DIETARY_ADVISORY',
          recommendationCard: {
            type: 'HEALTH_ADVISORY',
            title: '🩺 肠胃呵护·暖胃温和易消化',
            healthTip: '建议进食温和软烂少油少盐食物，多喝温开水。',
            avoidTip: '忌麻辣辛辣、油腻油炸、生冷冰饮。',
            items: [
              { dishId: 1, name: '番茄鸡蛋面', price: 18, tag: '软烂清淡', reason: '软烂好消化' },
              { dishId: 2, name: '清炒时蔬', price: 16, tag: '少油少盐', reason: '清淡少负担' }
            ]
          },
          suggestionChips: ['来一份番茄鸡蛋面', '来一份清炒时蔬', '倒一杯温水', '呼叫服务员']
        }
      }
      return {}
    }
  }

  const page = createPageInstance(loadDiningPage(apiMock), {
    sessionId: 'sess-health-1',
    openid: 'openid-health-test',
    tableId: '1',
    tableNumber: 'A01',
    isTableAndPartyConfirmed: true,
    copilotInput: '我肚子不舒服，怎么吃',
    copilotMessages: []
  })

  await page.sendCopilotMessage()

  assert.equal(page.data.copilotMessages.length, 2)
  const userMsg = page.data.copilotMessages[0]
  const botMsg = page.data.copilotMessages[1]

  assert.equal(userMsg.content, '我肚子不舒服，怎么吃')
  assert.equal(botMsg.role, 'assistant')
  assert.ok(botMsg.content.includes('肠胃呵护'))
  assert.ok(botMsg.recommendationCard)
  assert.equal(botMsg.recommendationCard.type, 'HEALTH_ADVISORY')
  assert.equal(botMsg.recommendationCard.items.length, 2)
  assert.equal(page.data.suggestionChips.length, 4)
  assert.equal(page.data.suggestionChips[0], '来一份番茄鸡蛋面')
})

test('[HEALTH-02] onAddRecommendedDish: clicking +加购 on recommendation card directly mutates cart', () => {
  let highlightedDishId = null
  const page = createPageInstance(loadDiningPage({}), {
    isTableAndPartyConfirmed: true,
    tableId: '1',
    cart: {},
    cartCount: 0,
    cartTotal: '0.00'
  })

  page.highlightAndScrollToDish = (id) => {
    highlightedDishId = id
  }

  page.onAddRecommendedDish({
    currentTarget: {
      dataset: {
        dishId: 1,
        name: '番茄鸡蛋面',
        price: 18
      }
    }
  })

  assert.equal(page.data.cart['1'].quantity, 1)
  assert.equal(page.data.cart['1'].name, '番茄鸡蛋面')
  assert.equal(page.data.cartCount, 1)
  assert.equal(page.data.cartTotal, '18.00')
  assert.equal(highlightedDishId, 1)

  // 再次点击同一推荐菜品，数量累加到 2 份
  page.onAddRecommendedDish({
    currentTarget: {
      dataset: {
        dishId: 1,
        name: '番茄鸡蛋面',
        price: 18
      }
    }
  })
  assert.equal(page.data.cart['1'].quantity, 2)
  assert.equal(page.data.cartCount, 2)
  assert.equal(page.data.cartTotal, '36.00')
})
