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
 * Creates an instantiated Page object with realistic this.setData behavior.
 */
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

function assertJsonEqual(actual, expected, message) {
  assert.equal(JSON.stringify(actual), JSON.stringify(expected), message)
}

// Sample mock order
const SAMPLE_ORDER = {
  orderId: 'ORD_2026_901',
  tableNumber: '#A06',
  partySize: 3,
  partySizeDesc: '3人就餐',
  createTime: '2026-09-19 19:30',
  totalAmount: '188.50',
  sessionId: 'dining_sess_20260919_901',
  items: [
    { dishId: 101, dishName: '特选鲜嫩雪花牛', price: '88.00', quantity: 1, imageUrl: 'http://img/beef.jpg' },
    { dishId: 102, dishName: '秘制麻辣香锅', price: '68.00', quantity: 1, imageUrl: 'http://img/spicy.jpg' }
  ]
}

// =============================================================================
// SUITE 1: Initialization & Data Loading
// =============================================================================

test('[M3-REV-01] Review page initializes with active order snapshot from storage', async () => {
  const wxMock = {
    getStorageSync(key) {
      if (key === 'active_review_order') return JSON.stringify(SAMPLE_ORDER)
      if (key === 'customerOpenid') return 'wx_test_cust_rev_001'
      return null
    }
  }

  const page = createPageInstance(loadReviewPage({}, wxMock))
  await page.onLoad({ mode: 'review', orderId: 'ORD_2026_901', tableNumber: '%23A06' })

  assert.equal(page.data.orderId, 'ORD_2026_901')
  assert.equal(page.data.tableNumber, '#A06')
  assert.equal(page.data.partySizeDesc, '3人就餐')
  assert.equal(page.data.items.length, 2)
  assert.equal(page.data.items[0].dishName, '特选鲜嫩雪花牛')
  assert.equal(page.data.items[0].rating, 0)
  assert.equal(page.data.overallRating, 0)
  assert.equal(page.data.serviceRating, 0)
})

test('[M3-REV-02] Review page gracefully falls back to backend history query when storage is empty', async () => {
  let queriedPath = ''
  const apiMock = {
    get: async (path) => {
      queriedPath = path
      return [SAMPLE_ORDER]
    }
  }

  const page = createPageInstance(loadReviewPage(apiMock))
  await page.onLoad({ mode: 'review', orderId: 'ORD_2026_901' })

  assert.ok(queriedPath.includes('/customer/orders/history'))
  assert.equal(page.data.items.length, 2)
  assert.equal(page.data.orderId, 'ORD_2026_901')
})

test('[M3-REV-03] Review page applies safe defensive defaults when order data is completely missing', async () => {
  const page = createPageInstance(loadReviewPage())
  await page.onLoad({})

  assert.equal(page.data.items.length, 1)
  assert.equal(page.data.items[0].dishName, '精选菜品')
  assert.equal(page.data.overallRating, 0)
})

// =============================================================================
// SUITE 2: Star Rating & Interactive Controls
// =============================================================================

test('[M3-REV-04] Overall and service star ratings update state and rating text cleanly', async () => {
  const page = createPageInstance(loadReviewPage())
  await page.onLoad({ mode: 'review' })

  // 1. Overall rating to 4 stars
  page.onSelectOverallRating({ currentTarget: { dataset: { rating: 4 } } })
  assert.equal(page.data.overallRating, 4)
  assert.equal(page.data.overallRatingText, '满意')

  // 2. Service rating to 3 stars
  page.onSelectServiceRating({ currentTarget: { dataset: { rating: 3 } } })
  assert.equal(page.data.serviceRating, 3)
  assert.equal(page.data.serviceRatingText, '一般')

  // 3. Boundary clamping (cannot exceed 5 or drop below 1)
  page.onSelectOverallRating({ currentTarget: { dataset: { rating: 10 } } })
  assert.equal(page.data.overallRating, 5)
  page.onSelectServiceRating({ currentTarget: { dataset: { rating: -2 } } })
  assert.equal(page.data.serviceRating, 1)
})

test('[M3-REV-05] Per-dish star ratings update independently for each dish in the order', async () => {
  const wxMock = {
    getStorageSync(key) {
      if (key === 'active_review_order') return JSON.stringify(SAMPLE_ORDER)
      return null
    }
  }
  const page = createPageInstance(loadReviewPage({}, wxMock))
  await page.onLoad({ mode: 'review', orderId: 'ORD_2026_901' })

  // Dish 0 -> 5 stars, Dish 1 -> 2 stars
  page.onSelectDishRating({ currentTarget: { dataset: { dishIdx: 0, rating: 5 } } })
  page.onSelectDishRating({ currentTarget: { dataset: { dishIdx: 1, rating: 2 } } })

  assert.equal(page.data.items[0].rating, 5)
  assert.equal(page.data.items[0].ratingText, '非常满意')
  assert.equal(page.data.items[1].rating, 2)
  assert.equal(page.data.items[1].ratingText, '不满意')
})

// =============================================================================
// SUITE 3: Tag Chips Multi-Selection (+1 Positive vs -1 Negative)
// =============================================================================

test('[M3-REV-06] Tag chips multi-selection toggles positive and negative chips accurately', async () => {
  const wxMock = {
    getStorageSync(key) {
      if (key === 'active_review_order') return JSON.stringify(SAMPLE_ORDER)
      return null
    }
  }
  const page = createPageInstance(loadReviewPage({}, wxMock))
  await page.onLoad({ mode: 'review', orderId: 'ORD_2026_901' })

  // 1. Select positive tag "鲜嫩多汁" on dish 0
  page.onToggleTag({ currentTarget: { dataset: { dishIdx: 0, tag: '鲜嫩多汁' } } })
  assertJsonEqual(page.data.items[0].selectedTags, ['鲜嫩多汁'])
  assert.equal(page.data.items[0].selectedTagsMap['鲜嫩多汁'], true)

  // 2. Select positive tag "份量十足" on dish 0 (multi-selection)
  page.onToggleTag({ currentTarget: { dataset: { dishIdx: 0, tag: '份量十足' } } })
  assertJsonEqual(page.data.items[0].selectedTags, ['鲜嫩多汁', '份量十足'])

  // 3. Select negative tag "偏咸" on dish 1
  page.onToggleTag({ currentTarget: { dataset: { dishIdx: 1, tag: '偏咸' } } })
  assertJsonEqual(page.data.items[1].selectedTags, ['偏咸'])
  assert.equal(page.data.items[1].selectedTagsMap['偏咸'], true)

  // 4. Toggle off "鲜嫩多汁" on dish 0
  page.onToggleTag({ currentTarget: { dataset: { dishIdx: 0, tag: '鲜嫩多汁' } } })
  assertJsonEqual(page.data.items[0].selectedTags, ['份量十足'])
  assert.equal(page.data.items[0].selectedTagsMap['鲜嫩多汁'], undefined)
})

// =============================================================================
// SUITE 4: Comment Text Input & Content Assembly
// =============================================================================

test('[M3-REV-07] Overall text comment input updates commentLength and formats dish content', async () => {
  const page = createPageInstance(loadReviewPage())
  await page.onLoad({ mode: 'review' })

  const commentText = '牛肉鲜嫩多汁，上菜速度很快！'
  page.onOverallCommentInput({ detail: { value: commentText } })

  assert.equal(page.data.overallComment, commentText)
  assert.equal(page.data.commentLength, commentText.length)

  // Format content with tags and comment
  const item = {
    dishName: '雪花牛',
    selectedTags: ['鲜嫩多汁', '份量十足']
  }
  const formatted = page.formatDishContent(item)
  assert.ok(formatted.includes('【鲜嫩多汁, 份量十足】'))
  assert.ok(formatted.includes(commentText))
  assert.ok(formatted.length >= 2, 'Content must satisfy Bean Validation min=2')
})

// =============================================================================
// SUITE 5: Submission Workflow, Payload Validation & Persistence
// =============================================================================

test('[M3-REV-08] Review submission posts to /customer/session/review and persists review status', async () => {
  let submittedPath = ''
  let submittedPayload = null
  let toastMsg = ''
  const storageWrites = {}

  const apiMock = {
    post: async (path, payload) => {
      submittedPath = path
      submittedPayload = payload
      return {
        status: 'QUEUED',
        batchId: 'batch_test_001',
        reviewCount: 2,
        submittedAt: '2026-09-19T19:35:00Z',
        message: '评价已收到，AI风味画像正在计算更新中'
      }
    }
  }

  const wxMock = {
    getStorageSync(key) {
      if (key === 'active_review_order') return JSON.stringify(SAMPLE_ORDER)
      if (key === 'customerOpenid') return 'wx_test_cust_rev_001'
      return null
    },
    setStorageSync(key, val) {
      storageWrites[key] = val
    },
    showToast({ title }) {
      toastMsg = title
    },
    navigateBack() {}
  }

  const page = createPageInstance(loadReviewPage(apiMock, wxMock))
  await page.onLoad({ mode: 'review', orderId: 'ORD_2026_901', tableNumber: '%23A06' })

  // Select tags and enter comment
  page.onToggleTag({ currentTarget: { dataset: { dishIdx: 0, tag: '鲜嫩多汁' } } })
  page.onSelectDishRating({ currentTarget: { dataset: { dishIdx: 1, rating: 5 } } })
  page.onOverallCommentInput({ detail: { value: '用餐体验极佳！' } })

  // Submit review
  await page.onSubmitReview()

  // Assert API call
  assert.equal(submittedPath, '/customer/session/review')
  assert.equal(submittedPayload.storeId, 1)
  assert.equal(submittedPayload.overallRating, 5)
  assert.equal(submittedPayload.serviceRating, 5)
  assert.equal(submittedPayload.reviews.length, 2)
  assert.equal(submittedPayload.reviews[0].dishId, 101)
  assertJsonEqual(submittedPayload.reviews[0].tags, ['鲜嫩多汁'])

  // Assert storage writes & optimistic status
  assert.equal(storageWrites['reviewed_order_ORD_2026_901'], true)
  assert.ok(storageWrites['review_detail_ORD_2026_901'])
  assert.ok(toastMsg.includes('评价成功'))
  assert.equal(page.data.submitting, false)
  assert.equal(page.data.hasSubmitted, true)
})

test('[M3-REV-09] Review submission handles network rejection gracefully without corrupting state', async () => {
  let toastMsg = ''
  const apiMock = {
    post: async () => {
      throw new Error('500 Internal Server Error: Model Timeout')
    }
  }
  const wxMock = {
    getStorageSync(key) {
      if (key === 'active_review_order') return JSON.stringify(SAMPLE_ORDER)
      return null
    },
    showToast({ title }) {
      toastMsg = title
    }
  }

  const page = createPageInstance(loadReviewPage(apiMock, wxMock))
  await page.onLoad({ mode: 'review', orderId: 'ORD_2026_901' })

  page.onOneClickFiveStars()
  await page.onSubmitReview()

  assert.equal(page.data.submitting, false)
  assert.ok(toastMsg.includes('500') || toastMsg.includes('失败'))
})

test('[M3-REV-10] Rapid duplicate submit clicks are debounced while submitting is true', async () => {
  let callCount = 0
  const apiMock = {
    post: async () => {
      callCount++
      await new Promise((r) => setTimeout(r, 50))
      return { status: 'QUEUED' }
    }
  }
  const wxMock = {
    getStorageSync(key) {
      if (key === 'active_review_order') return JSON.stringify(SAMPLE_ORDER)
      return null
    }
  }

  const page = createPageInstance(loadReviewPage(apiMock, wxMock))
  await page.onLoad({ mode: 'review', orderId: 'ORD_2026_901' })

  page.onOneClickFiveStars()
  // Trigger 3 rapid concurrent submits
  const p1 = page.onSubmitReview()
  const p2 = page.onSubmitReview()
  const p3 = page.onSubmitReview()
  await Promise.all([p1, p2, p3])

  assert.equal(callCount, 1, 'Debounce must ensure only 1 network POST is dispatched')
})

// =============================================================================
// SUITE 6: Read-Only View Review Mode (viewReview)
// =============================================================================

test('[M3-REV-11] Read-only viewReview mode displays submitted stars and tags and blocks edits', async () => {
  const existingReview = {
    overallRating: 4,
    serviceRating: 5,
    overallComment: '服务很好，菜品分量足',
    reviews: [
      { dishId: 101, rating: 4, tags: ['鲜嫩多汁', '份量十足'], comment: '肉质鲜嫩' },
      { dishId: 102, rating: 5, tags: ['麻辣过瘾'], comment: '非常地道' }
    ]
  }

  let titleSet = ''
  const wxMock = {
    getStorageSync(key) {
      if (key === 'active_review_order') return JSON.stringify(SAMPLE_ORDER)
      if (key === 'review_detail_ORD_2026_901') return JSON.stringify(existingReview)
      return null
    },
    setNavigationBarTitle({ title }) {
      titleSet = title
    }
  }

  const page = createPageInstance(loadReviewPage({}, wxMock))
  await page.onLoad({ mode: 'viewReview', orderId: 'ORD_2026_901' })

  assert.equal(page.data.mode, 'viewReview')
  assert.equal(titleSet, '我的就餐评价')
  assert.equal(page.data.overallRating, 4)
  assert.equal(page.data.serviceRating, 5)
  assert.equal(page.data.overallComment, '服务很好，菜品分量足')
  assertJsonEqual(page.data.items[0].selectedTags, ['鲜嫩多汁', '份量十足'])

  // Attempting to change ratings in read-only mode should be no-ops
  page.onSelectOverallRating({ currentTarget: { dataset: { rating: 1 } } })
  assert.equal(page.data.overallRating, 4, 'Rating change in viewReview mode must be blocked')

  page.onToggleTag({ currentTarget: { dataset: { dishIdx: 0, tag: '偏咸' } } })
  assertJsonEqual(page.data.items[0].selectedTags, ['鲜嫩多汁', '份量十足'], 'Tag change in viewReview mode must be blocked')

  page.onOverallCommentInput({ detail: { value: '恶意篡改评价' } })
  assert.equal(page.data.overallComment, '服务很好，菜品分量足', 'Comment change in viewReview mode must be blocked')
})

test('[M3-REV-12] onGoBack navigates back safely with fallback to redirectTo', () => {
  let backCalled = false
  let redirectUrl = ''

  const wxMock = {
    navigateBack({ fail }) {
      backCalled = true
      if (fail) fail()
    },
    redirectTo({ url }) {
      redirectUrl = url
    }
  }

  const page = createPageInstance(loadReviewPage({}, wxMock))
  page.onGoBack()

  assert.equal(backCalled, true)
  assert.equal(redirectUrl, '/pages/order-history/order-history')
})

test('[M3-REV-13] Selecting a negative tag automatically lowers dish rating to 2 stars (不满意)', async () => {
  const wxMock = {
    getStorageSync(key) {
      if (key === 'active_review_order') return JSON.stringify(SAMPLE_ORDER)
      return null
    }
  }
  const page = createPageInstance(loadReviewPage({}, wxMock))
  await page.onLoad({ mode: 'review', orderId: 'ORD_2026_901' })

  // 初始为 0 待评分
  assert.equal(page.data.items[0].rating, 0)
  assert.equal(page.data.items[0].ratingText, '待打分')

  // 勾选单个负向标签 '偏咸'
  page.onToggleTag({ currentTarget: { dataset: { dishIdx: 0, tag: '偏咸', polarity: '-1' } } })

  assert.equal(page.data.items[0].rating, 2, '单一差评标签必须自动降为 2 星')
  assert.equal(page.data.items[0].ratingText, '不满意')
  assert.equal(page.data.overallRating, 2, '总体评分应随菜品差评自动联动')
})

test('[M3-REV-14] Selecting multiple negative tags automatically lowers dish rating to 1 star (非常不满意)', async () => {
  const wxMock = {
    getStorageSync(key) {
      if (key === 'active_review_order') return JSON.stringify(SAMPLE_ORDER)
      return null
    }
  }
  const page = createPageInstance(loadReviewPage({}, wxMock))
  await page.onLoad({ mode: 'review', orderId: 'ORD_2026_901' })

  // 勾选两个负向标签 '偏咸' 与 '偏油'
  page.onToggleTag({ currentTarget: { dataset: { dishIdx: 0, tag: '偏咸', polarity: '-1' } } })
  page.onToggleTag({ currentTarget: { dataset: { dishIdx: 0, tag: '偏油', polarity: '-1' } } })

  assert.equal(page.data.items[0].rating, 1, '2个差评标签必须自动降为 1 星')
  assert.equal(page.data.items[0].ratingText, '非常不满意')
  assert.equal(page.data.overallRating, 1)
})

test('[M3-REV-15] Selecting a positive tag automatically sets dish rating to 5 stars (非常满意)', async () => {
  const wxMock = {
    getStorageSync(key) {
      if (key === 'active_review_order') return JSON.stringify(SAMPLE_ORDER)
      return null
    }
  }
  const page = createPageInstance(loadReviewPage({}, wxMock))
  await page.onLoad({ mode: 'review', orderId: 'ORD_2026_901' })

  // 勾选好评标签 '鲜嫩多汁'
  page.onToggleTag({ currentTarget: { dataset: { dishIdx: 0, tag: '鲜嫩多汁', polarity: '1' } } })

  assert.equal(page.data.items[0].rating, 5, '好评标签自动点亮为 5 星')
  assert.equal(page.data.items[0].ratingText, '非常满意')
  assert.equal(page.data.overallRating, 5)
})

test('[M3-REV-16] Mixed positive and negative tags automatically balance to 3 stars (一般)', async () => {
  const wxMock = {
    getStorageSync(key) {
      if (key === 'active_review_order') return JSON.stringify(SAMPLE_ORDER)
      return null
    }
  }
  const page = createPageInstance(loadReviewPage({}, wxMock))
  await page.onLoad({ mode: 'review', orderId: 'ORD_2026_901' })

  // 勾选 1 个好评标签 + 1 个差评标签
  page.onToggleTag({ currentTarget: { dataset: { dishIdx: 0, tag: '鲜嫩多汁', polarity: '1' } } })
  page.onToggleTag({ currentTarget: { dataset: { dishIdx: 0, tag: '偏咸', polarity: '-1' } } })

  assert.equal(page.data.items[0].rating, 3, '褒贬结合标签自动折中为 3 星')
  assert.equal(page.data.items[0].ratingText, '一般')
  assert.equal(page.data.overallRating, 3)
})

test('[M3-REV-17] onOneClickFiveStars immediately sets all dishes and overall ratings to 5 stars', async () => {
  let toastMsg = ''
  const wxMock = {
    getStorageSync(key) {
      if (key === 'active_review_order') return JSON.stringify(SAMPLE_ORDER)
      return null
    },
    showToast({ title }) {
      toastMsg = title
    }
  }
  const page = createPageInstance(loadReviewPage({}, wxMock))
  await page.onLoad({ mode: 'review', orderId: 'ORD_2026_901' })

  assert.equal(page.data.overallRating, 0)
  assert.equal(page.data.items[0].rating, 0)
  assert.equal(page.data.items[1].rating, 0)

  // 点击一键五星好评
  page.onOneClickFiveStars()

  assert.equal(page.data.overallRating, 5)
  assert.equal(page.data.overallRatingText, '非常满意')
  assert.equal(page.data.serviceRating, 5)
  assert.equal(page.data.items[0].rating, 5)
  assert.equal(page.data.items[1].rating, 5)
  assert.ok(toastMsg.includes('全五星好评'))
})

