const assert = require('node:assert/strict')
const fs = require('node:fs')
const path = require('node:path')
const test = require('node:test')
const vm = require('node:vm')

/**
 * Loads review.js in a clean Node VM sandbox with mock dependencies.
 */
function loadReviewPage(apiMock = {}, wxOverrides = {}, identityMock = {}) {
  const filename = path.join(__dirname, 'review.js')
  const code = fs.readFileSync(filename, 'utf8')
  let definition

  const defaultWxMock = {
    showToast() {},
    showLoading() {},
    hideLoading() {},
    getStorageSync(key) {
      if (key === 'current_store_id') return '1'
      if (key === 'storeId') return '1'
      if (key === 'customerOpenid') return 'wx_test_cust_rev_001'
      return null
    },
    setStorageSync() {},
    removeStorageSync() {},
    showModal({ success }) { if (success) success({ confirm: true }) },
    setNavigationBarTitle() {},
    navigateTo() {},
    navigateBack() {},
    redirectTo() {},
    reLaunch() {},
    ...wxOverrides
  }

  const defaultIdentityMock = {
    resolveCustomerIdentity: async () => ({ openid: 'wx_test_cust_rev_001', unionid: '' }),
    ...identityMock
  }

  const localRequire = (request) => {
    if (request === '../../utils/api') return apiMock
    if (request === '../../config') return { BASE_URL: 'http://127.0.0.1:8080' }
    if (request === '../../utils/customerIdentity') return defaultIdentityMock
    if (request === '../../utils/auth') {
      return {
        getToken: () => 'mock_jwt_customer_token',
        checkSession: () => ({ role: 'CUSTOMER', openid: 'wx_test_cust_rev_001' })
      }
    }
    return require(request)
  }

  vm.runInNewContext(code, {
    Page(config) { definition = config },
    require: localRequire,
    wx: defaultWxMock,
    console: { log() {}, warn() {}, error() {} },
    Date,
    Promise,
    Number,
    String,
    Math,
    Boolean,
    Array,
    Object,
    isNaN,
    decodeURIComponent,
    encodeURIComponent,
    setTimeout,
    clearTimeout
  }, { filename })

  return definition
}

/**
 * Loads order-history.js in a clean Node VM sandbox.
 */
function loadOrderHistoryPage(apiMock = {}, wxOverrides = {}, identityMock = {}) {
  const filename = path.join(__dirname, '..', 'order-history', 'order-history.js')
  const code = fs.readFileSync(filename, 'utf8')
  let definition

  const defaultWxMock = {
    showToast() {},
    showLoading() {},
    hideLoading() {},
    getStorageSync(key) {
      if (key === 'storeId') return '1'
      if (key === 'customerOpenid') return 'wx_test_cust_rev_001'
      return null
    },
    setStorageSync() {},
    navigateTo() {},
    navigateBack() {},
    redirectTo() {},
    reLaunch() {},
    stopPullDownRefresh() {},
    ...wxOverrides
  }

  const defaultIdentityMock = {
    resolveCustomerIdentity: async () => ({ openid: 'wx_test_cust_rev_001' }),
    ...identityMock
  }

  const localRequire = (request) => {
    if (request === '../../utils/api') return apiMock
    if (request === '../../utils/customerIdentity') return defaultIdentityMock
    return require(request)
  }

  vm.runInNewContext(code, {
    Page(config) { definition = config },
    require: localRequire,
    wx: defaultWxMock,
    console: { log() {}, warn() {}, error() {} },
    Date,
    Promise,
    Number,
    String,
    Math,
    Boolean,
    Array,
    Object,
    isNaN,
    decodeURIComponent,
    encodeURIComponent,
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
    setData(updates, callback) {
      Object.assign(this.data, updates)
      if (typeof callback === 'function') callback()
    }
  }
}

// Sample order fixture
const SAMPLE_ORDER = {
  orderId: 'ORD_2026_999',
  tableNumber: '#A02',
  partySize: 2,
  partySizeDesc: '2人就餐',
  createTime: '2026-09-19 20:00',
  totalAmount: '128.00',
  sessionId: 'dining_sess_20260919_999',
  items: [
    { dishId: 201, dishName: '秘制烤羊排', price: '78.00', quantity: 1, imageUrl: 'http://img/lamb.jpg' },
    { dishId: 202, dishName: '老北京炸酱面', price: '25.00', quantity: 2, imageUrl: 'http://img/noodle.jpg' }
  ]
}

// =============================================================================
// SUITE 1: Cold Start & Corrupted Storage Resilience
// =============================================================================

test('[ADV-REV-01] Cold start: corrupt non-JSON active_review_order in storage does not crash onLoad', async () => {
  const wxMock = {
    getStorageSync(key) {
      if (key === 'active_review_order') return '{{CORRUPTED_NON_JSON_BLOB@@'
      return null
    }
  }

  const page = createPageInstance(loadReviewPage({}, wxMock))
  await page.onLoad({ mode: 'review', orderId: 'ORD_2026_999' })

  assert.equal(page.data.loaded, true)
  assert.equal(page.data.items.length, 1)
  assert.equal(page.data.items[0].dishName, '精选菜品')
})

test('[ADV-REV-02] Cold start: active_review_order has empty items array -> falls back safely', async () => {
  const emptyOrder = {
    orderId: 'ORD_EMPTY_001',
    tableNumber: 'V01',
    items: []
  }
  const wxMock = {
    getStorageSync(key) {
      if (key === 'active_review_order') return JSON.stringify(emptyOrder)
      return null
    }
  }

  const page = createPageInstance(loadReviewPage({}, wxMock))
  await page.onLoad({ mode: 'review', orderId: 'ORD_EMPTY_001' })

  assert.equal(page.data.items.length, 1)
  assert.equal(page.data.items[0].dishName, '精选菜品')
  assert.equal(page.data.items[0].price, '0.00')
})

test('[ADV-REV-03] Cold start: dishes with null/undefined/missing fields format safely', async () => {
  const malformedOrder = {
    orderId: 'ORD_MALFORMED',
    items: [
      { dishId: null, dishName: undefined, price: null, quantity: undefined },
      { id: 99, name: '部分缺失菜品' }
    ]
  }
  const wxMock = {
    getStorageSync(key) {
      if (key === 'active_review_order') return JSON.stringify(malformedOrder)
      return null
    }
  }

  const page = createPageInstance(loadReviewPage({}, wxMock))
  await page.onLoad({ mode: 'review', orderId: 'ORD_MALFORMED' })

  assert.equal(page.data.items.length, 2)
  assert.equal(page.data.items[0].dishId, 1)
  assert.equal(page.data.items[0].dishName, '精选菜品')
  assert.equal(page.data.items[0].price, '0.00')
  assert.equal(page.data.items[0].quantity, 1)
  assert.equal(page.data.items[1].dishId, 99)
  assert.equal(page.data.items[1].dishName, '部分缺失菜品')
})

test('[ADV-REV-04] Cold start: backend network error falls back to default item and sets loaded=true', async () => {
  let toastMsg = ''
  const apiMock = {
    get: async () => {
      throw new Error('Connection refused: 502 Bad Gateway')
    }
  }
  const wxMock = {
    showToast({ title }) { toastMsg = title }
  }

  const page = createPageInstance(loadReviewPage(apiMock, wxMock))
  await page.onLoad({ mode: 'review', orderId: 'ORD_NETWORK_ERR' })

  assert.equal(page.data.loaded, true)
  assert.equal(page.data.loading, false)
  assert.equal(page.data.items.length, 1)
  assert.equal(page.data.items[0].dishName, '精选菜品')
  assert.equal(page.data.items[0].price, '0.00')
})

// =============================================================================
// SUITE 2: Boundary Rating Values & Validation Guards
// =============================================================================

test('[ADV-REV-05] Boundary validation: overallRating missing or < 1 blocks submission with toast', async () => {
  let toastMsg = ''
  let postCalled = false
  const apiMock = {
    post: async () => { postCalled = true; return {} }
  }
  const wxMock = {
    getStorageSync(key) {
      if (key === 'active_review_order') return JSON.stringify(SAMPLE_ORDER)
      return null
    },
    showToast({ title }) { toastMsg = title }
  }

  const page = createPageInstance(loadReviewPage(apiMock, wxMock))
  await page.onLoad({ mode: 'review', orderId: 'ORD_2026_999' })

  // Force overallRating to 0
  page.setData({ overallRating: 0 })
  await page.onSubmitReview()

  assert.equal(postCalled, false, 'API post must NOT be called when overallRating < 1')
  assert.ok(toastMsg.includes('总体体验打分'))
})

test('[ADV-REV-06] Boundary validation: serviceRating missing or < 1 blocks submission with toast', async () => {
  let toastMsg = ''
  let postCalled = false
  const apiMock = {
    post: async () => { postCalled = true; return {} }
  }
  const wxMock = {
    getStorageSync(key) {
      if (key === 'active_review_order') return JSON.stringify(SAMPLE_ORDER)
      return null
    },
    showToast({ title }) { toastMsg = title }
  }

  const page = createPageInstance(loadReviewPage(apiMock, wxMock))
  await page.onLoad({ mode: 'review', orderId: 'ORD_2026_999' })

  // Fill valid base ratings first, then force serviceRating to 0
  page.onOneClickFiveStars()
  page.setData({ serviceRating: 0 })
  await page.onSubmitReview()

  assert.equal(postCalled, false, 'API post must NOT be called when serviceRating < 1')
  assert.ok(toastMsg.includes('服务态度打分'))
})

test('[ADV-REV-07] Boundary validation: dish rating missing or < 1 blocks submission with toast', async () => {
  let toastMsg = ''
  let postCalled = false
  const apiMock = {
    post: async () => { postCalled = true; return {} }
  }
  const wxMock = {
    getStorageSync(key) {
      if (key === 'active_review_order') return JSON.stringify(SAMPLE_ORDER)
      return null
    },
    showToast({ title }) { toastMsg = title }
  }

  const page = createPageInstance(loadReviewPage(apiMock, wxMock))
  await page.onLoad({ mode: 'review', orderId: 'ORD_2026_999' })

  // Fill valid base ratings first, then set dish 1 rating to 0
  page.onOneClickFiveStars()
  const items = [...page.data.items]
  items[1].rating = 0
  page.setData({ items })

  await page.onSubmitReview()

  assert.equal(postCalled, false, 'API post must NOT be called when dish rating < 1')
  assert.ok(toastMsg.includes('打分'))
  assert.ok(toastMsg.includes('老北京炸酱面'))
})

test('[ADV-REV-08] Boundary stars: invalid ratings (string, negative, oversized) clamped to [1, 5]', async () => {
  const page = createPageInstance(loadReviewPage())
  await page.onLoad({ mode: 'review' })

  // Overall: oversized
  page.onSelectOverallRating({ currentTarget: { dataset: { rating: 999 } } })
  assert.equal(page.data.overallRating, 5)

  // Overall: negative
  page.onSelectOverallRating({ currentTarget: { dataset: { rating: -5 } } })
  assert.equal(page.data.overallRating, 1)

  // Service: string "NaN"
  page.onSelectServiceRating({ currentTarget: { dataset: { rating: 'not-a-number' } } })
  assert.equal(page.data.serviceRating, 5)

  // Dish: oversized
  page.onSelectDishRating({ currentTarget: { dataset: { dishIdx: 0, rating: 100 } } })
  assert.equal(page.data.items[0].rating, 5)

  // Dish: negative
  page.onSelectDishRating({ currentTarget: { dataset: { dishIdx: 0, rating: -10 } } })
  assert.equal(page.data.items[0].rating, 1)
})

// =============================================================================
// SUITE 3: Tag Chips Toggling & Limit Stress
// =============================================================================

test('[ADV-REV-09] Tag stress: 50 repeated toggles of the same tag leave correct final parity', async () => {
  const wxMock = {
    getStorageSync(key) {
      if (key === 'active_review_order') return JSON.stringify(SAMPLE_ORDER)
      return null
    }
  }
  const page = createPageInstance(loadReviewPage({}, wxMock))
  await page.onLoad({ mode: 'review', orderId: 'ORD_2026_999' })

  // Toggle 50 times (even -> should end unselected)
  for (let i = 0; i < 50; i++) {
    page.onToggleTag({ currentTarget: { dataset: { dishIdx: 0, tag: '鲜嫩多汁' } } })
  }
  assert.equal(page.data.items[0].selectedTags.includes('鲜嫩多汁'), false)
  assert.equal(page.data.items[0].selectedTagsMap['鲜嫩多汁'], undefined)

  // Toggle 51st time (odd -> should end selected)
  page.onToggleTag({ currentTarget: { dataset: { dishIdx: 0, tag: '鲜嫩多汁' } } })
  assert.equal(page.data.items[0].selectedTags.includes('鲜嫩多汁'), true)
  assert.equal(page.data.items[0].selectedTagsMap['鲜嫩多汁'], true)
})

test('[ADV-REV-10] Tag stress: selecting all 10 positive & negative tags for a single dish', async () => {
  const wxMock = {
    getStorageSync(key) {
      if (key === 'active_review_order') return JSON.stringify(SAMPLE_ORDER)
      return null
    }
  }
  const page = createPageInstance(loadReviewPage({}, wxMock))
  await page.onLoad({ mode: 'review', orderId: 'ORD_2026_999' })

  const allTags = [...page.data.items[0].positiveTags, ...page.data.items[0].negativeTags]
  for (const tag of allTags) {
    page.onToggleTag({ currentTarget: { dataset: { dishIdx: 0, tag } } })
  }

  assert.equal(page.data.items[0].selectedTags.length, allTags.length)
  allTags.forEach((t) => {
    assert.equal(page.data.items[0].selectedTagsMap[t], true)
  })
})

test('[ADV-REV-11] Tag safety: onToggleTag with missing tag or out-of-bound dishIdx is a safe no-op', async () => {
  const page = createPageInstance(loadReviewPage())
  await page.onLoad({ mode: 'review' })

  // Missing tag
  assert.doesNotThrow(() => {
    page.onToggleTag({ currentTarget: { dataset: { dishIdx: 0 } } })
  })

  // Out of bound dishIdx
  assert.doesNotThrow(() => {
    page.onToggleTag({ currentTarget: { dataset: { dishIdx: 999, tag: '鲜嫩多汁' } } })
  })
  assert.doesNotThrow(() => {
    page.onToggleTag({ currentTarget: { dataset: { dishIdx: -1, tag: '鲜嫩多汁' } } })
  })
})

// =============================================================================
// SUITE 4: Textarea & Content Assembly Stress
// =============================================================================

test('[ADV-REV-12] Textarea stress: long comment > 200 chars updates commentLength accurately', async () => {
  const page = createPageInstance(loadReviewPage())
  await page.onLoad({ mode: 'review' })

  const longComment = 'A'.repeat(250)
  page.onOverallCommentInput({ detail: { value: longComment } })

  assert.equal(page.data.overallComment, longComment)
  assert.equal(page.data.commentLength, 250)
})

test('[ADV-REV-13] Textarea stress: whitespace-only comment falls back to default satisficing text', async () => {
  const page = createPageInstance(loadReviewPage())
  await page.onLoad({ mode: 'review' })

  page.onOverallCommentInput({ detail: { value: '    \n\t  ' } })

  const item = { dishName: '烤羊排', selectedTags: [] }
  const formatted = page.formatDishContent(item)

  assert.ok(formatted.length >= 2, 'Must satisfy Bean Validation min=2')
  assert.ok(formatted.includes('烤羊排'))
  assert.ok(formatted.includes('满意'))
})

test('[ADV-REV-14] Textarea stress: emojis and special characters in comment format cleanly', async () => {
  const page = createPageInstance(loadReviewPage())
  await page.onLoad({ mode: 'review' })

  const specialText = '🔥🥩 超赞！<script>alert("xss")</script> "test\' OR 1=1 --'
  page.onOverallCommentInput({ detail: { value: specialText } })

  const item = { dishName: '特色菜', selectedTags: ['热气腾腾'] }
  const formatted = page.formatDishContent(item)

  assert.ok(formatted.includes(specialText))
  assert.ok(formatted.includes('【热气腾腾】'))
  assert.ok(formatted.length <= 500, 'Must satisfy Bean Validation max=500')
})

// =============================================================================
// SUITE 5: Concurrency & Post-Submit Double Tap Protection
// =============================================================================

test('[ADV-REV-15] Post-submit double-tap protection: tapping submit again after first submission succeeds', async () => {
  let callCount = 0
  const apiMock = {
    post: async () => {
      callCount++
      return { status: 'QUEUED', submittedAt: '2026-09-19T20:00:00Z' }
    }
  }
  const wxMock = {
    getStorageSync(key) {
      if (key === 'active_review_order') return JSON.stringify(SAMPLE_ORDER)
      return null
    }
  }

  const page = createPageInstance(loadReviewPage(apiMock, wxMock))
  await page.onLoad({ mode: 'review', orderId: 'ORD_2026_999' })

  // Fill valid base ratings first, then trigger first submission
  page.onOneClickFiveStars()
  await page.onSubmitReview()
  assert.equal(callCount, 1, 'First submission must succeed and dispatch API call')
  assert.equal(page.data.hasSubmitted, true)

  // Adversarial scenario: user clicks submit again during the 1500ms delay window
  await page.onSubmitReview()

  // Invariant: once hasSubmitted is true, double submission must be blocked!
  assert.equal(callCount, 1, 'Post-submit tap during 1500ms delay window must NOT trigger second API call (callCount was ' + callCount + ')')
})

// =============================================================================
// SUITE 6: Read-Only Mode (viewReview) Immutability & Fallbacks
// =============================================================================

test('[ADV-REV-16] Read-only mode: corrupt review_detail JSON in storage falls back gracefully', async () => {
  const wxMock = {
    getStorageSync(key) {
      if (key === 'active_review_order') return JSON.stringify(SAMPLE_ORDER)
      if (key === 'review_detail_ORD_2026_999') return 'NOT_A_VALID_JSON{['
      return null
    }
  }

  const page = createPageInstance(loadReviewPage({}, wxMock))
  await page.onLoad({ mode: 'viewReview', orderId: 'ORD_2026_999' })

  assert.equal(page.data.mode, 'viewReview')
  assert.equal(page.data.loaded, true)
  assert.equal(page.data.overallRating, 5) // Defaults safely
})

test('[ADV-REV-17] Read-only mode: remote API 500 does not crash viewReview initialization', async () => {
  const apiMock = {
    get: async () => {
      throw new Error('500 Server Crash')
    }
  }
  const wxMock = {
    getStorageSync(key) {
      if (key === 'active_review_order') return JSON.stringify(SAMPLE_ORDER)
      return null
    }
  }

  const page = createPageInstance(loadReviewPage(apiMock, wxMock))
  await page.onLoad({ mode: 'viewReview', orderId: 'ORD_2026_999' })

  assert.equal(page.data.mode, 'viewReview')
  assert.equal(page.data.loaded, true)
})

test('[ADV-REV-18] Read-only immutability: mutator functions are strictly no-ops in viewReview mode', async () => {
  const wxMock = {
    getStorageSync(key) {
      if (key === 'active_review_order') return JSON.stringify(SAMPLE_ORDER)
      return null
    }
  }
  let postCalled = false
  const apiMock = {
    post: async () => { postCalled = true; return {} }
  }

  const page = createPageInstance(loadReviewPage(apiMock, wxMock))
  await page.onLoad({ mode: 'viewReview', orderId: 'ORD_2026_999' })

  const initialOverall = page.data.overallRating
  const initialService = page.data.serviceRating
  const initialDishRating = page.data.items[0].rating

  // 1. Overall star click
  page.onSelectOverallRating({ currentTarget: { dataset: { rating: 1 } } })
  assert.equal(page.data.overallRating, initialOverall)

  // 2. Service star click
  page.onSelectServiceRating({ currentTarget: { dataset: { rating: 1 } } })
  assert.equal(page.data.serviceRating, initialService)

  // 3. Dish star click
  page.onSelectDishRating({ currentTarget: { dataset: { dishIdx: 0, rating: 1 } } })
  assert.equal(page.data.items[0].rating, initialDishRating)

  // 4. Tag toggle
  page.onToggleTag({ currentTarget: { dataset: { dishIdx: 0, tag: '偏咸' } } })
  assert.equal(page.data.items[0].selectedTags.length, 0)

  // 5. Comment input
  page.onOverallCommentInput({ detail: { value: '恶意篡改评价' } })
  assert.equal(page.data.overallComment, '')

  // 6. Submit review
  await page.onSubmitReview()
  assert.equal(postCalled, false, 'Submit in viewReview mode must never call API')
})

// =============================================================================
// SUITE 7: Order History Integration & Navigation Routing
// =============================================================================

test('[ADV-REV-19] Order history integration: onTapReview sets active_review_order and routes to /pages/review/review', () => {
  let navigatedUrl = ''
  const storageMap = {}
  const wxMock = {
    setStorageSync(k, v) { storageMap[k] = v },
    navigateTo({ url }) { navigatedUrl = url }
  }

  const page = createPageInstance(loadOrderHistoryPage({}, wxMock), {
    orders: [SAMPLE_ORDER]
  })

  page.onTapReview({
    currentTarget: {
      dataset: {
        orderId: 'ORD_2026_999',
        tableNumber: '#A02',
        sessionId: 'dining_sess_20260919_999'
      }
    }
  })

  assert.ok(storageMap['active_review_order'])
  const cached = JSON.parse(storageMap['active_review_order'])
  assert.equal(cached.orderId, 'ORD_2026_999')
  assert.ok(navigatedUrl.includes('/pages/review/review'))
  assert.ok(navigatedUrl.includes('mode=review'))
  assert.ok(navigatedUrl.includes('orderId=ORD_2026_999'))
  assert.ok(navigatedUrl.includes('tableNumber=%23A02'))
})

test('[ADV-REV-20] Order history integration: onTapViewReview routes to /pages/review/review with mode=viewReview', () => {
  let navigatedUrl = ''
  const storageMap = {}
  const wxMock = {
    setStorageSync(k, v) { storageMap[k] = v },
    navigateTo({ url }) { navigatedUrl = url }
  }

  const page = createPageInstance(loadOrderHistoryPage({}, wxMock), {
    orders: [SAMPLE_ORDER]
  })

  page.onTapViewReview({
    currentTarget: {
      dataset: {
        orderId: 'ORD_2026_999',
        tableNumber: '#A02',
        sessionId: 'dining_sess_20260919_999'
      }
    }
  })

  assert.ok(storageMap['active_review_order'])
  assert.ok(navigatedUrl.includes('/pages/review/review'))
  assert.ok(navigatedUrl.includes('mode=viewReview'))
  assert.ok(navigatedUrl.includes('orderId=ORD_2026_999'))
})
