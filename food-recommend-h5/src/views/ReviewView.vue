<script setup>
/**
 * 顾客就餐评价 —— 对应小程序 pages/review/review.{js,wxml}。
 *
 * 转写要点：
 *  - mode: 'review'（可交互评价）| 'viewReview'（只读查看我的评价）
 *  - 订单快照优先读 active_review_order；未命中回落 GET /customer/orders/history
 *  - 只读模式用 wx.setNavigationBarTitle → AppNavBar 的 title 响应式切换，导航栏深色（review.json #1e293b）
 *  - 提交 POST /customer/session/review，并落 reviewed_order_{id} / review_detail_{id}
 */
import { ref, computed, onMounted, onUnmounted } from 'vue'
import { useRoute } from 'vue-router'
import AppNavBar from '../components/AppNavBar.vue'
import { showToast } from '../platform/overlay'
import { getJSON, setJSON, getString } from '../platform/storage'
import { getOrderHistory, submitReview, getSessionReviews } from '../api/customer'
import { useAuthStore } from '../stores/auth'
import { navigateBack, redirectTo } from '../platform/nav'
import '../styles/pages/review/review.css'

const POSITIVE_TAG_PRESETS = ['鲜嫩多汁', '份量十足', '热气腾腾', '咸淡适中', '麻辣过瘾']
const NEGATIVE_TAG_PRESETS = ['偏咸', '偏油', '份量偏少', '温度不够/温吞', '肉质发柴']

const KNOWN_NEGATIVE_TAGS = [
  '偏咸', '偏油', '份量偏少', '温度不够/温吞', '肉质发柴', '调味欠佳', '口感柴老',
  '偏淡', '偏甜', '偏酸', '油腻发闷', '夹生不熟', '过辣难咽', '辣味不足',
  '菜品放凉', '火候过大', '欠火候', '食材不新鲜', '鱼肉发腥', '难吃', '味道怪'
]

const KNOWN_POSITIVE_TAGS = [
  '鲜嫩多汁', '份量十足', '热气腾腾', '咸淡适中', '麻辣过瘾', '香气浓郁',
  '酸甜适中', '肉质鲜嫩', '酥脆爽口', '清爽不腻', '软糯可口', '劲道有嚼劲',
  '辣度适中', '份量充足', '温热适口', '食材新鲜'
]

const RATING_TEXTS = {
  0: '待打分',
  1: '非常不满意',
  2: '不满意',
  3: '一般',
  4: '满意',
  5: '非常满意'
}

const route = useRoute()
const auth = useAuthStore()

const mode = ref('review')
const orderId = ref('')
const tableNumber = ref('')
const partySize = ref(1)
const partySizeDesc = ref('1人就餐')
const storeId = ref(getString('storeId') || '1')
const sessionId = ref('')
const openid = ref(auth.customerOpenid || '')
const createTime = ref('')
const totalAmount = ref('0.00')
const overallRating = ref(0)
const serviceRating = ref(0)
const userManuallyOverallRated = ref(false)
const userManuallyServiceRated = ref(false)
const items = ref([])
const overallComment = ref('')
const maxCommentLength = 200
const submitting = ref(false)
const loading = ref(false)
const loaded = ref(false)
const hasSubmitted = ref(false)
const stars = [1, 2, 3, 4, 5]

/** 提交成功后的延时返回定时器，onUnmounted 清理 */
let timer = null

const overallRatingText = computed(() => {
  if (overallRating.value === 0) return '点击星星或选择标签评分'
  return RATING_TEXTS[overallRating.value] || ''
})
const serviceRatingText = computed(() => {
  if (serviceRating.value === 0) return '点击星星评分'
  return RATING_TEXTS[serviceRating.value] || ''
})
const commentLength = computed(() => overallComment.value.length)
const navTitle = computed(() => (mode.value === 'viewReview' ? '我的就餐评价' : '就餐评价'))

function isNegativeTag(tag, item) {
  if (!tag) return false
  if (item && item.negativeTags && item.negativeTags.includes(tag)) return true
  if (NEGATIVE_TAG_PRESETS.includes(tag)) return true
  return KNOWN_NEGATIVE_TAGS.includes(tag)
}

function isPositiveTag(tag, item) {
  if (!tag) return false
  if (item && item.positiveTags && item.positiveTags.includes(tag)) return true
  if (POSITIVE_TAG_PRESETS.includes(tag)) return true
  return KNOWN_POSITIVE_TAGS.includes(tag)
}

/** 构造一条默认菜品评价项（对齐 review.js 的兜底/映射结构） */
function buildItem(dish) {
  const name = dish.dishName || dish.name || '精选菜品'
  return {
    dishId: dish.dishId || dish.id || 1,
    dishName: name,
    price: dish.price || '0.00',
    quantity: dish.quantity || 1,
    imageUrl: dish.imageUrl || '',
    rating: 0,
    ratingText: RATING_TEXTS[0],
    userManuallyRated: false,
    ratingAutoCalculated: false,
    positiveTags: [...POSITIVE_TAG_PRESETS],
    negativeTags: [...NEGATIVE_TAG_PRESETS],
    selectedTags: [],
    selectedTagsMap: {},
    comment: ''
  }
}

/** 将原始订单数据格式化为评价页面数据结构 */
function populateOrderData(order) {
  const rawItems = Array.isArray(order.items) ? order.items : []
  const mapped = rawItems.map(buildItem)

  const rawTable = order.tableNumber || tableNumber.value || '#A01'
  tableNumber.value = String(rawTable).startsWith('#') ? rawTable : `#${rawTable}`

  orderId.value = String(order.orderId || orderId.value || '')
  partySize.value = Number(order.partySize) || 1
  partySizeDesc.value = order.partySizeDesc || `${order.partySize || 1}人就餐`
  createTime.value = order.createTime || ''
  totalAmount.value = order.totalAmount || '0.00'
  sessionId.value = order.sessionId || `dining_sess_${order.orderId || Date.now()}`
  items.value = mapped.length > 0 ? mapped : [buildItem({})]
}

/** 后端拉取订单辅助函数 */
async function fetchOrderFromBackend(id) {
  try {
    if (!openid.value) return null
    const res = await getOrderHistory(openid.value, storeId.value || '1')
    const list = Array.isArray(res) ? res : []
    return list.find((o) => String(o.orderId || o.id) === String(id)) || null
  } catch (_e) {
    return null
  }
}

/** 初始化订单与菜品数据 */
async function initOrderData() {
  loading.value = true
  try {
    let order = null

    // 1. 尝试从本地持久化缓存读取前序传递的活动订单快照
    const cached = getString('active_review_order')
    if (cached) {
      try {
        const parsed = JSON.parse(cached)
        if (parsed && (String(parsed.orderId) === String(orderId.value) || !orderId.value)) {
          order = parsed
        }
      } catch (_e) {
        // ignore JSON parse error
      }
    }

    // 2. 本地缓存未命中时，调用后端历史消费账单接口回退拉取
    if (!order && orderId.value) {
      order = await fetchOrderFromBackend(orderId.value)
    }

    // 3. 装配页面数据模型
    if (order) {
      populateOrderData(order)
    } else {
      items.value = [buildItem({})]
    }

    // 4. 若为只读模式，尝试加载已提交的历史评价数据
    if (mode.value === 'viewReview') {
      await loadExistingReview(orderId.value)
    }
  } catch (err) {
    showToast({
      title: (err && err.message) || '加载订单信息失败',
      icon: 'none',
      duration: 2000
    })
  } finally {
    loading.value = false
    loaded.value = true
  }
}

/** 点击总体满意度星级 */
function onSelectOverallRating(e) {
  if (mode.value === 'viewReview') return
  const rating = Math.max(1, Math.min(5, Number(e.currentTarget.dataset.rating) || 5))
  overallRating.value = rating
  userManuallyOverallRated.value = true
}

/** 点击服务满意度星级 */
function onSelectServiceRating(e) {
  if (mode.value === 'viewReview') return
  const rating = Math.max(1, Math.min(5, Number(e.currentTarget.dataset.rating) || 5))
  serviceRating.value = rating
  userManuallyServiceRated.value = true
}

/** 一键全五星好评快捷通道 */
function onOneClickFiveStars() {
  if (mode.value === 'viewReview') return
  items.value.forEach((item) => {
    item.rating = 5
    item.ratingText = RATING_TEXTS[5]
    item.userManuallyRated = true
    item.ratingAutoCalculated = false
  })
  overallRating.value = 5
  serviceRating.value = 5
  userManuallyOverallRated.value = true
  userManuallyServiceRated.value = true
  showToast({
    title: '已填入全五星好评',
    icon: 'success',
    duration: 1500
  })
}

/** 点击单个菜品满意度星级 */
function onSelectDishRating(e) {
  if (mode.value === 'viewReview') return
  const dataset = (e && e.currentTarget && e.currentTarget.dataset) || {}
  const dishIdx = Number(dataset.dishIdx)
  const rating = Math.max(1, Math.min(5, Number(dataset.rating) || 5))
  const item = items.value[dishIdx]
  if (item) {
    item.rating = rating
    item.ratingText = RATING_TEXTS[rating] || ''
    item.userManuallyRated = true
    item.ratingAutoCalculated = false

    if (!userManuallyOverallRated.value) {
      const ratedDishes = items.value.filter((it) => it.rating > 0)
      if (ratedDishes.length > 0) {
        const sum = ratedDishes.reduce((acc, it) => acc + it.rating, 0)
        const avg = Math.max(1, Math.min(5, Math.round(sum / ratedDishes.length)))
        overallRating.value = avg
        if (!userManuallyServiceRated.value && serviceRating.value === 0) {
          serviceRating.value = avg
        }
      }
    }
  }
}

/** 切换菜品标签选中状态 (支持多选，并与菜品评分智能实时联动) */
function onToggleTag(e) {
  if (mode.value === 'viewReview') return
  const dataset = (e && e.currentTarget && e.currentTarget.dataset) || {}
  const dishIdx = Number(dataset.dishIdx)
  const tag = dataset.tag
  if (!tag) return

  const item = items.value[dishIdx]
  if (!item) return

  const selectedTags = Array.isArray(item.selectedTags) ? [...item.selectedTags] : []
  const tagIndex = selectedTags.indexOf(tag)
  const selectedTagsMap = { ...(item.selectedTagsMap || {}) }

  if (tagIndex > -1) {
    selectedTags.splice(tagIndex, 1)
    delete selectedTagsMap[tag]
  } else {
    selectedTags.push(tag)
    selectedTagsMap[tag] = true
  }

  item.selectedTags = selectedTags
  item.selectedTagsMap = selectedTagsMap

  // 智能标签与星级评分联动响应
  let negCount = 0
  let posCount = 0
  for (const t of selectedTags) {
    if (isNegativeTag(t, item)) {
      negCount++
    } else if (isPositiveTag(t, item)) {
      posCount++
    }
  }

  if (negCount > 0) {
    // 存在负向差评标签：评分绝不可为 4~5 星，根据负向标签数量敏锐降星
    let autoRating = 2
    if (negCount >= 2) {
      autoRating = 1 // 2个及以上差评标签 -> 1星 (非常不满意)
    } else if (posCount >= 1) {
      autoRating = 3 // 正负参半折中 -> 3星 (一般)
    } else {
      autoRating = 2 // 仅单个差评标签 -> 2星 (不满意)
    }
    item.rating = autoRating
    item.ratingText = RATING_TEXTS[autoRating]
    item.ratingAutoCalculated = true
  } else if (posCount > 0) {
    // 仅有正向好评标签：自动提升为 5 星
    if (!item.userManuallyRated || item.rating === 0 || item.ratingAutoCalculated || item.rating < 4) {
      item.rating = 5
      item.ratingText = RATING_TEXTS[5]
      item.ratingAutoCalculated = true
    }
  } else {
    // 取消了所有标签
    if (item.ratingAutoCalculated) {
      item.rating = 0
      item.ratingText = '待打分'
      item.ratingAutoCalculated = false
    }
  }

  // 若用户未手动设定总体评分，根据各菜品评分智能联动更新总体评分
  if (!userManuallyOverallRated.value) {
    const ratedDishes = items.value.filter((it) => it.rating > 0)
    if (ratedDishes.length > 0) {
      const sum = ratedDishes.reduce((acc, it) => acc + it.rating, 0)
      const avg = Math.max(1, Math.min(5, Math.round(sum / ratedDishes.length)))
      overallRating.value = avg
      if (!userManuallyServiceRated.value && serviceRating.value === 0) {
        serviceRating.value = avg
      }
    } else {
      overallRating.value = 0
    }
  }
}

/** 整体文字建议输入 */
function onOverallCommentInput(e) {
  if (mode.value === 'viewReview') return
  overallComment.value = (e && e.target && e.target.value) || ''
}

/** 格式化菜品评价内容字符串（满足后端 Bean Validation size 2-500 并嵌入标签） */
function formatDishContent(item) {
  const parts = []
  if (item.selectedTags && item.selectedTags.length > 0) {
    parts.push(`【${item.selectedTags.join(', ')}】`)
  }
  if (item.comment && item.comment.trim()) {
    parts.push(item.comment.trim())
  } else if (overallComment.value && overallComment.value.trim()) {
    parts.push(overallComment.value.trim())
  } else {
    parts.push(`${item.dishName}用餐体验满意，口味纯正！`)
  }
  return parts.join(' ').substring(0, 500)
}

/** 提交评价主逻辑 */
async function onSubmitReview() {
  if (mode.value === 'viewReview' || submitting.value || hasSubmitted.value) return

  // 1. 前置合法性校验与从标签推导打分
  for (const item of items.value) {
    if (!item.rating || item.rating < 1) {
      if (item.selectedTags && item.selectedTags.length > 0) {
        let negCount = 0
        let posCount = 0
        for (const t of item.selectedTags) {
          if (isNegativeTag(t, item)) negCount++
          else if (isPositiveTag(t, item)) posCount++
        }
        let inferred = 5
        if (negCount >= 2) inferred = 1
        else if (negCount === 1 && posCount >= 1) inferred = 3
        else if (negCount === 1) inferred = 2
        item.rating = inferred
        item.ratingText = RATING_TEXTS[inferred]
      } else {
        showToast({ title: `请为“${item.dishName}”打分`, icon: 'none' })
        return
      }
    }
  }
  if (!overallRating.value || overallRating.value < 1) {
    showToast({ title: '请为总体体验打分', icon: 'none' })
    return
  }
  if (!serviceRating.value || serviceRating.value < 1) {
    showToast({ title: '请为服务态度打分', icon: 'none' })
    return
  }

  submitting.value = true

  try {
    const oid = openid.value || 'wx_customer_guest'
    const sid = Number(storeId.value) || 1
    const rawTable = String(tableNumber.value || '1').replace(/\D/g, '')
    const tableId = Number(rawTable) || 1
    const sess = sessionId.value || `dining_sess_${orderId.value || Date.now()}`

    const parsedOrderId = Number(orderId.value)
    const orderIdVal =
      !isNaN(parsedOrderId) && parsedOrderId > 0
        ? parsedOrderId
        : orderId.value
          ? Number(String(orderId.value).replace(/\D/g, '')) || undefined
          : undefined

    // 组装契约请求负载
    const payload = {
      sessionId: sess,
      storeId: sid,
      tableId,
      tableNumber: tableNumber.value,
      openid: oid,
      orderId: orderIdVal,
      overallRating: overallRating.value,
      serviceRating: serviceRating.value,
      reviews: items.value.map((item) => ({
        dishId: Number(item.dishId) || 1,
        rating: Number(item.rating) || 5,
        content: formatDishContent(item),
        comment: item.comment || overallComment.value || '用餐体验满意！',
        tags: item.selectedTags || []
      }))
    }

    // 2. 调用后端提交接口 POST /api/customer/session/review
    const res = await submitReview(payload)

    // 3. 本地持久化乐观记录
    try {
      const detailSnapshot = {
        ...payload,
        overallComment: overallComment.value,
        submittedAt: (res && res.submittedAt) || new Date().toISOString(),
        status: (res && res.status) || 'QUEUED'
      }
      setJSON(`reviewed_order_${orderId.value}`, true)
      setJSON(`review_detail_${orderId.value}`, detailSnapshot)

      // 同步更新 active_review_order 状态
      const cachedActive = getString('active_review_order')
      if (cachedActive) {
        const activeObj = JSON.parse(cachedActive)
        if (activeObj && String(activeObj.orderId) === String(orderId.value)) {
          activeObj.hasReviewed = true
          setJSON('active_review_order', activeObj)
        }
      }
    } catch (_errStorage) {
      // ignore storage error
    }

    showToast({ title: '评价成功！风味画像自进化中', icon: 'success', duration: 2000 })
    submitting.value = false
    hasSubmitted.value = true

    // 4. 延时平滑返回订单历史列表
    timer = setTimeout(() => {
      navigateBackToOrderHistory()
    }, 1500)
  } catch (err) {
    submitting.value = false
    showToast({
      title: (err && err.message) || '评价提交失败，请稍后重试',
      icon: 'none',
      duration: 2500
    })
  }
}

/** 加载已提交的历史评价数据 (只读模式) */
async function loadExistingReview(id) {
  let detail = null

  // 1. 本地缓存直取
  const cached = getJSON(`review_detail_${id}`)
  if (cached) {
    detail = typeof cached === 'string' ? JSON.parse(cached) : cached
  }

  // 2. 远程接口查询回退
  if (!detail) {
    try {
      const remoteRes = await getSessionReviews(id, openid.value || '')
      if (remoteRes && typeof remoteRes === 'object') {
        detail = remoteRes
      }
    } catch (_remoteErr) {
      // ignore
    }
  }

  // 3. 回填展示
  if (detail) {
    overallRating.value = Math.max(1, Math.min(5, Number(detail.overallRating || 5)))
    serviceRating.value = Math.max(1, Math.min(5, Number(detail.serviceRating || 5)))
    userManuallyOverallRated.value = true
    userManuallyServiceRated.value = true
    overallComment.value =
      detail.overallComment ||
      (detail.reviews &&
        detail.reviews[0] &&
        (detail.reviews[0].comment || detail.reviews[0].content)) ||
      ''

    const revList = Array.isArray(detail.reviews)
      ? detail.reviews
      : Array.isArray(detail.dishReviews)
        ? detail.dishReviews
        : []

    revList.forEach((rev) => {
      const match = items.value.find((i) => Number(i.dishId) === Number(rev.dishId))
      if (match) {
        match.rating = Number(rev.rating) || 5
        match.ratingText = RATING_TEXTS[match.rating] || ''
        match.selectedTags = Array.isArray(rev.tags) ? rev.tags : []
        const map = {}
        match.selectedTags.forEach((t) => {
          map[t] = true
        })
        match.selectedTagsMap = map
        match.comment = rev.comment || rev.content || ''
      }
    })
  }
}

/** 安全返回历史账单列表，保障页面栈闭环 */
function navigateBackToOrderHistory() {
  const back =
    (typeof window !== 'undefined' && window.history.state && window.history.state.back) || ''
  if (back && back.includes('order-history')) {
    navigateBack()
  } else {
    redirectTo('/pages/order-history/order-history')
  }
}

/** 只读模式返回上一页 */
function onGoBack() {
  navigateBackToOrderHistory()
}

onMounted(async () => {
  const q = route.query || {}
  mode.value = (q.mode && String(q.mode)) || 'review'
  orderId.value = q.orderId ? String(q.orderId) : ''
  tableNumber.value = q.tableNumber ? String(q.tableNumber) : ''
  if (q.storeId) storeId.value = String(q.storeId)
  if (q.sessionId) sessionId.value = String(q.sessionId)
  if (q.openid) openid.value = String(q.openid)

  if (!openid.value) {
    try {
      await auth.ensureCustomerToken()
      if (auth.customerOpenid) openid.value = auth.customerOpenid
    } catch (_e) {
      // ignore identity resolution error
    }
  }

  await initOrderData()
})

onUnmounted(() => {
  if (timer) {
    clearTimeout(timer)
    timer = null
  }
})
</script>

<template>
  <div class="page-review app-page">
    <AppNavBar :title="navTitle" dark />
    <div class="review-page">
      <!-- 顶部就餐订单摘要卡片 -->
      <div class="order-summary-card">
        <div class="summary-header">
          <div class="header-left">
            <span class="table-badge">{{ tableNumber || '就餐桌台' }}</span>
            <span class="diners-pill">👥 {{ partySizeDesc || '1人就餐' }}</span>
          </div>
          <div class="header-right">
            <span
              class="mode-badge"
              :class="mode === 'viewReview' ? 'badge-readonly' : 'badge-active'"
            >
              {{ mode === 'viewReview' ? '✨ 我的就餐评价' : '⭐ 就餐评价反馈' }}
            </span>
          </div>
        </div>
        <div class="summary-meta">
          <span v-if="orderId" class="meta-item">单号: #{{ orderId }}</span>
          <span v-if="createTime" class="meta-item">时间: {{ createTime }}</span>
          <span v-if="totalAmount" class="meta-item">消费: ¥{{ totalAmount }}</span>
        </div>
      </div>

      <!-- 总体与服务评分区域 -->
      <div class="rating-section-card">
        <div class="section-title-box">
          <div class="section-title-left">
            <span class="section-icon">🌟</span>
            <span class="section-title">总体就餐满意度</span>
          </div>
          <div v-if="mode !== 'viewReview'" class="btn-quick-praise" @click="onOneClickFiveStars">
            <span class="quick-praise-icon">✨</span>一键全五星
          </div>
        </div>

        <!-- 总体星级打分 (1-5星) -->
        <div class="star-rating-row">
          <div class="star-label">综合就餐体验</div>
          <div class="star-group">
            <div
              v-for="star in stars"
              :key="star"
              class="star-item"
              :class="[
                overallRating > 0 && star <= overallRating ? 'star-active' : 'star-inactive',
                mode === 'viewReview' ? 'star-disabled' : ''
              ]"
              :data-rating="star"
              @click="onSelectOverallRating"
            >
              {{ overallRating > 0 && star <= overallRating ? '★' : '☆' }}
            </div>
          </div>
          <div
            class="star-score-text"
            :class="overallRating === 0 ? 'score-unrated' : 'score-' + overallRating"
          >
            {{ overallRatingText }}
          </div>
        </div>

        <!-- 服务星级打分 (1-5星) -->
        <div class="star-rating-row">
          <div class="star-label">服务态度与响应</div>
          <div class="star-group">
            <div
              v-for="star in stars"
              :key="star"
              class="star-item"
              :class="[
                serviceRating > 0 && star <= serviceRating ? 'star-active' : 'star-inactive',
                mode === 'viewReview' ? 'star-disabled' : ''
              ]"
              :data-rating="star"
              @click="onSelectServiceRating"
            >
              {{ serviceRating > 0 && star <= serviceRating ? '★' : '☆' }}
            </div>
          </div>
          <div
            class="star-score-text"
            :class="serviceRating === 0 ? 'score-unrated' : 'score-' + serviceRating"
          >
            {{ serviceRatingText }}
          </div>
        </div>
      </div>

      <!-- 菜品细粒度评分与口味/分量/温度标签区 -->
      <div class="dishes-section-card">
        <div class="section-title-box">
          <span class="section-icon">🍲</span>
          <span class="section-title">菜品口感与风味细评</span>
          <span class="section-subtitle">({{ items.length }} 道菜品)</span>
        </div>

        <div v-for="(item, dishIdx) in items" :key="item.dishId" class="dish-eval-card">
          <!-- 菜品信息头部 -->
          <div class="dish-card-header">
            <img v-if="item.imageUrl" class="dish-card-thumb" :src="item.imageUrl" alt="" />
            <div v-else class="dish-card-thumb-placeholder">🍽️</div>
            <div class="dish-card-info">
              <span class="dish-card-name">{{ item.dishName }}</span>
              <span class="dish-card-price">¥{{ item.price }} · {{ item.quantity }} 份</span>
            </div>
          </div>

          <!-- 菜品星级打分 (1-5星) -->
          <div class="dish-star-row">
            <span class="dish-star-label">菜品满意度:</span>
            <div class="dish-star-group">
              <div
                v-for="starVal in stars"
                :key="starVal"
                class="dish-star"
                :class="[
                  item.rating > 0 && starVal <= item.rating ? 'star-active' : 'star-inactive',
                  mode === 'viewReview' ? 'star-disabled' : ''
                ]"
                :data-dish-idx="dishIdx"
                :data-rating="starVal"
                @click="onSelectDishRating"
              >
                {{ item.rating > 0 && starVal <= item.rating ? '★' : '☆' }}
              </div>
            </div>
            <span
              class="dish-star-desc"
              :class="item.rating === 0 ? 'score-unrated' : 'score-' + item.rating"
            >
              {{ item.ratingText }}
            </span>
          </div>

          <!-- 口味/分量/温度标签选择区 -->
          <div class="tags-container">
            <div class="tags-group-label">风味与口感标签 (多选):</div>

            <!-- 正向标签 (+1) -->
            <div class="tag-chips-wrapper">
              <div
                v-for="tag in item.positiveTags"
                :key="tag"
                class="tag-chip chip-positive"
                :class="[
                  item.selectedTagsMap[tag] ? 'chip-positive-active' : '',
                  mode === 'viewReview' ? 'chip-disabled' : ''
                ]"
                :data-dish-idx="dishIdx"
                :data-tag="tag"
                data-polarity="1"
                @click="onToggleTag"
              >
                <span class="chip-symbol">{{ item.selectedTagsMap[tag] ? '✓' : '+' }}</span>
                <span class="chip-text">{{ tag }}</span>
              </div>
            </div>

            <!-- 负向标签 (-1) -->
            <div class="tag-chips-wrapper mt-8">
              <div
                v-for="tag in item.negativeTags"
                :key="tag"
                class="tag-chip chip-negative"
                :class="[
                  item.selectedTagsMap[tag] ? 'chip-negative-active' : '',
                  mode === 'viewReview' ? 'chip-disabled' : ''
                ]"
                :data-dish-idx="dishIdx"
                :data-tag="tag"
                data-polarity="-1"
                @click="onToggleTag"
              >
                <span class="chip-symbol">{{ item.selectedTagsMap[tag] ? '✕' : '-' }}</span>
                <span class="chip-text">{{ tag }}</span>
              </div>
            </div>
          </div>
        </div>
      </div>

      <!-- 文字评价与建议输入区 -->
      <div class="comment-section-card">
        <div class="section-title-box">
          <span class="section-icon">✍️</span>
          <span class="section-title">用餐体验与建议</span>
        </div>

        <template v-if="mode !== 'viewReview'">
          <div class="textarea-wrapper">
            <textarea
              class="comment-textarea"
              placeholder="写下您对菜品口感、分量或门店服务的宝贵建议，帮助后厨与AI算法为您做得更好~"
              :maxlength="maxCommentLength"
              :value="overallComment"
              @input="onOverallCommentInput"
            ></textarea>
            <div class="char-counter">
              <span :class="commentLength >= maxCommentLength ? 'counter-warn' : ''">
                {{ commentLength }}
              </span>
              / {{ maxCommentLength }}
            </div>
          </div>
        </template>
        <template v-else>
          <div class="readonly-comment-box">
            <span class="readonly-comment-text">{{
              overallComment || '该订单暂无文字反馈。'
            }}</span>
          </div>
        </template>
      </div>

      <!-- 智味AI算法进化联动提示卡片 -->
      <div class="evolution-hint-card">
        <div class="evolution-hint-header">
          <span class="evolution-icon">🤖</span>
          <span class="evolution-title">智味 AI 算法自进化联动</span>
        </div>
        <span class="evolution-desc">
          您的评分与所选标签将通过 Agent-A3
          动态风味引擎实时校准菜品口感画像，好评强化推荐权重，负评自动触发后厨工艺优化与改良工单。
        </span>
      </div>

      <!-- 底部操作按钮栏 -->
      <div class="bottom-bar">
        <template v-if="mode !== 'viewReview'">
          <button
            class="submit-btn"
            :class="submitting || hasSubmitted ? 'btn-submitting' : ''"
            :disabled="submitting || hasSubmitted"
            @click="onSubmitReview"
          >
            <span v-if="!submitting && !hasSubmitted">🚀 提交评价并触发算法自进化</span>
            <span v-else-if="submitting">正在同步提交评价...</span>
            <span v-else>评价已提交完成</span>
          </button>
        </template>
        <template v-else>
          <button class="back-btn" @click="onGoBack">返回历史消费账单</button>
        </template>
      </div>
    </div>
  </div>
</template>
