<script setup>
/**
 * 顾客消费记录 —— 对应小程序 pages/order-history/order-history.{js,wxml}。
 *
 * 转写要点：
 *  - GET /customer/orders/history?openid&storeId 拉取账单，逐条 formatOrder 装配展示字段
 *  - 下拉刷新用 PullRefresh 的 handler（返回 Promise），wx.stopPullDownRefresh → 暴露的 stopPullDownRefresh
 *  - reviewed_order_{id} / active_review_order / order_dishes_{id} 三个存储键原样保留
 *  - 还款走 api/customer.repayOrder（按有无 sessionId 严格二选一，不做跨维度兜底重试）
 */
import { ref, onMounted } from 'vue'
import { useRoute } from 'vue-router'
import AppNavBar from '../components/AppNavBar.vue'
import PullRefresh from '../components/PullRefresh.vue'
import { showToast, showModal, showLoading, hideLoading } from '../platform/overlay'
import { getJSON, setJSON, getString, setString } from '../platform/storage'
import { getOrderHistory, repayOrder } from '../api/customer'
import { useAuthStore } from '../stores/auth'
import { navigateTo, reLaunch, navigateBack } from '../platform/nav'
import '../styles/pages/order-history/order-history.css'

const route = useRoute()
const auth = useAuthStore()
const pullRef = ref(null)

const orders = ref([])
const loading = ref(false)
const loaded = ref(false)
const openid = ref(auth.customerOpenid || '')
const storeId = ref(getString('storeId') || getString('current_store_id') || '1')

const pad = (n) => String(n).padStart(2, '0')

/** 格式化单个订单结构与展示字段（对齐 order-history.js formatOrder） */
function formatOrder(order) {
  if (!order || typeof order !== 'object') {
    return {}
  }

  const orderId = order.orderId || order.id || ''
  const batchNumber = order.batchNumber || null

  // 1. 桌号格式化
  const rawTable = String(order.tableNumber || (order.tableId ? `${order.tableId}` : '未定桌'))
  const tableNumber = rawTable.startsWith('#') ? rawTable : `#${rawTable}`
  const cleanTable = rawTable.startsWith('#') ? rawTable.substring(1) : rawTable
  const tableText = `桌号: ${cleanTable}`

  // 2. 就餐人数
  const partySize = Number(order.partySize) || 1
  const partySizeDesc = `${partySize}人`
  const partySizeText = `${partySize}人就餐`

  // 3. 时间格式化
  let formattedTime = order.createTime || ''
  if (order.createTime) {
    const d = new Date(order.createTime)
    if (!isNaN(d.getTime())) {
      formattedTime = `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(
        d.getHours()
      )}:${pad(d.getMinutes())}`
    }
  }

  // 4. 总金额格式化
  const numAmount = Number(order.totalAmount || 0)
  const totalAmount = isNaN(numAmount) ? '0.00' : numAmount.toFixed(2)

  // 5. 状态映射与徽标属性
  const status = String(order.status || 'PENDING').toUpperCase()
  const paymentStatus = order.paymentStatus ? String(order.paymentStatus).toUpperCase() : ''
  let statusBadgeText = '制作中'
  let statusBadgeClass = 'badge-pending'
  let isCompleted = false
  let canReview = false
  let actionButtonText = ''

  if (paymentStatus === 'PAID' || status === 'PAID') {
    statusBadgeText = '已结账'
    statusBadgeClass = 'badge-completed'
    isCompleted = true
    canReview = true
  } else if (paymentStatus === 'ABNORMAL_CLEARED') {
    statusBadgeText = '异常清台挂账'
    statusBadgeClass = 'badge-danger'
  } else if (status === 'COMPLETED') {
    statusBadgeText = '已完成'
    statusBadgeClass = 'badge-success'
    isCompleted = true
    canReview = true
  } else if (status === 'SERVED') {
    statusBadgeText = '菜品已上齐'
    statusBadgeClass = 'badge-primary'
  } else if (status === 'CONFIRMED') {
    statusBadgeText = '制作中'
    statusBadgeClass = 'badge-info'
  } else if (status === 'PENDING') {
    statusBadgeText = '待接单'
    statusBadgeClass = 'badge-warning'
  } else if (status === 'CANCELLED') {
    statusBadgeText = '已取消'
    statusBadgeClass = 'badge-danger'
  }

  const localReviewed = Boolean(getJSON(`reviewed_order_${orderId}`))
  const hasReviewed = Boolean(order.hasReviewed) || localReviewed
  if (canReview || isCompleted) {
    actionButtonText = hasReviewed ? '查看我的评价' : '评价本次就餐'
  }

  // 6. 菜品列表格式化
  const rawItems = Array.isArray(order.items) ? order.items : []
  const items = rawItems.map((dish) => {
    const unitPrice = Number(dish.price || 0)
    const quantity = Number(dish.quantity || 1)
    const subtotal = (unitPrice * quantity).toFixed(2)
    const name = dish.dishName || dish.name || '精选菜品'
    return {
      dishId: dish.dishId || dish.id,
      dishName: name,
      name,
      quantity,
      price: isNaN(unitPrice) ? '0.00' : unitPrice.toFixed(2),
      subtotal,
      imageUrl: dish.imageUrl || ''
    }
  })

  const totalDishCount = items.reduce((sum, item) => sum + item.quantity, 0)

  return {
    orderId,
    batchNumber,
    tableNumber,
    tableText,
    cleanTable,
    partySize,
    partySizeDesc,
    partySizeText,
    createTime: formattedTime,
    totalAmount,
    status,
    statusBadgeText,
    statusBadgeClass,
    isCompleted,
    canReview,
    hasReviewed,
    actionButtonText,
    paymentStatus,
    payMethod: order.payMethod || 'WECHAT',
    sessionId: order.sessionId || '',
    tableId: order.tableId || '',
    items,
    totalDishCount
  }
}

/** 拉取顾客历史消费账单（isPullDown：下拉刷新触发时不显示整页 loading） */
async function fetchOrders(isPullDown = false) {
  if (!isPullDown) {
    loading.value = true
  }

  try {
    let oid = openid.value || auth.customerOpenid
    if (!oid) {
      try {
        await auth.ensureCustomerToken()
        oid = auth.customerOpenid
        if (oid) openid.value = oid
      } catch (_errIdentity) {
        // ignore identity resolution error
      }
    }

    if (!oid) {
      orders.value = []
      loading.value = false
      loaded.value = true
      return
    }

    const sid = storeId.value || '1'
    const res = await getOrderHistory(oid, sid)
    const rawList = Array.isArray(res) ? res : []
    orders.value = rawList.map(formatOrder)
    loading.value = false
    loaded.value = true
  } catch (err) {
    orders.value = []
    loading.value = false
    loaded.value = true
    showToast({
      title: (err && err.message) || '网络连接超时，请重试',
      icon: 'none',
      duration: 2000
    })
  }
}

/** 下拉刷新：对应 onPullDownRefresh + wx.stopPullDownRefresh */
async function handleRefresh() {
  try {
    await fetchOrders(true)
  } finally {
    if (pullRef.value) pullRef.value.stopPullDownRefresh()
  }
}

/** 缓存选中的订单快照，供评价页直接取用 */
function cacheReviewOrder(targetOrder, orderId) {
  if (!targetOrder) return
  try {
    setString('active_review_order', JSON.stringify(targetOrder))
    if (targetOrder.items) {
      setJSON(`order_dishes_${orderId}`, targetOrder.items)
    }
  } catch (_err) {
    // ignore storage error
  }
}

/** 点击【评价本次就餐】 */
function onTapReview(e) {
  const dataset = (e && e.currentTarget && e.currentTarget.dataset) || {}
  const orderId = dataset.orderId || ''
  const tableNumber = dataset.tableNumber || ''
  const sessionId = dataset.sessionId || ''

  const targetOrder = orders.value.find((o) => String(o.orderId) === String(orderId))
  cacheReviewOrder(targetOrder, orderId)

  const sid = storeId.value || '1'
  navigateTo(
    `/pages/review/review?mode=review&orderId=${encodeURIComponent(orderId)}` +
      `&tableNumber=${encodeURIComponent(tableNumber)}&sessionId=${encodeURIComponent(sessionId)}` +
      `&storeId=${encodeURIComponent(sid)}`
  )
  showToast({ title: `评价通道开启中 (${tableNumber || orderId})`, icon: 'none', duration: 2000 })
}

/** 点击【查看我的评价】 */
function onTapViewReview(e) {
  const dataset = (e && e.currentTarget && e.currentTarget.dataset) || {}
  const orderId = dataset.orderId || ''
  const tableNumber = dataset.tableNumber || ''
  const sessionId = dataset.sessionId || ''

  const targetOrder = orders.value.find((o) => String(o.orderId) === String(orderId))
  cacheReviewOrder(targetOrder, orderId)

  const sid = storeId.value || '1'
  navigateTo(
    `/pages/review/review?mode=viewReview&orderId=${encodeURIComponent(orderId)}` +
      `&tableNumber=${encodeURIComponent(tableNumber)}&sessionId=${encodeURIComponent(sessionId)}` +
      `&storeId=${encodeURIComponent(sid)}`
  )
  showToast({
    title: `查看已提交评价 (${tableNumber || orderId})`,
    icon: 'none',
    duration: 2000
  })
}

/** 异常清台挂账订单：顾客自主发起微信支付补缴结账 */
async function onTapRepay(e) {
  const dataset = (e && e.currentTarget && e.currentTarget.dataset) || {}
  const orderId = dataset.orderId || ''
  let sessionId = dataset.sessionId || ''
  const tableNumber = dataset.tableNumber || '餐桌'
  const amount = dataset.amount || '0.00'

  if (!sessionId && orderId) {
    const match = orders.value.find((o) => String(o.orderId) === String(orderId))
    if (match && match.sessionId) {
      sessionId = match.sessionId
    }
  }

  if (!sessionId && !orderId) {
    showToast({ title: '无法获取订单关联标识', icon: 'none' })
    return
  }

  const res = await showModal({
    title: '补缴就餐挂账',
    content: `餐桌【${tableNumber}】存在未结账单金额 ¥${amount}。是否确认通过微信支付完成补缴结账？`,
    confirmText: '微信支付'
  })
  if (!res.confirm) return

  showLoading({ title: '正在微信支付...' })
  try {
    await repayOrder(
      { sessionId, orderId },
      {
        amount: Number(amount) || null,
        channel: 'WECHAT_ONLINE',
        operator: '顾客微信自主补缴',
        remark: `顾客从历史账单线上补缴订单 #${orderId}`
      }
    )
    hideLoading()
    showToast({ title: '补缴成功！感谢您的诚信', icon: 'success', duration: 2500 })
    await fetchOrders()
  } catch (err) {
    hideLoading()
    showToast({
      title: (err && err.message) || '补缴支付失败，请重试',
      icon: 'none',
      duration: 2500
    })
  }
}

/** 点击进行中订单【返回点单/结账】 */
function onTapActiveOrderDining(e) {
  const dataset = (e && e.currentTarget && e.currentTarget.dataset) || {}
  const tableId = dataset.tableId || ''
  const sessionId = dataset.sessionId || ''
  const target = orders.value.find((o) => String(o.sessionId) === String(sessionId))
  if (target && target.paymentStatus === 'ABNORMAL_CLEARED') {
    showToast({
      title: '该餐桌已清台，请点击上方按钮完成补缴',
      icon: 'none',
      duration: 2500
    })
    return
  }
  const sid = storeId.value || '1'
  reLaunch(
    `/pages/dining/dining?storeId=${encodeURIComponent(sid)}` +
      (tableId ? `&tableId=${encodeURIComponent(tableId)}` : '')
  )
}

/** 空状态点击【前往点餐】（对应 navigateBack 失败回落 reLaunch） */
function goDining() {
  const back =
    (typeof window !== 'undefined' && window.history.state && window.history.state.back) || ''
  if (back) {
    navigateBack()
  } else {
    reLaunch('/pages/dining/dining')
  }
}

onMounted(async () => {
  const q = route.query || {}
  if (typeof q.storeId === 'string' && q.storeId) storeId.value = q.storeId
  if (typeof q.openid === 'string' && q.openid) openid.value = q.openid
  await fetchOrders()
})
</script>

<template>
  <div class="page-order-history app-page">
    <AppNavBar title="消费记录" />
    <PullRefresh ref="pullRef" :handler="handleRefresh">
      <div class="order-history-page">
        <!-- 顶部统计概览卡片 -->
        <div v-if="orders.length > 0" class="summary-banner">
          <div class="banner-content">
            <div class="banner-title-box">
              <span class="banner-icon">📜</span>
              <span class="banner-title">历史就餐账单</span>
            </div>
            <span class="banner-subtitle">共 {{ orders.length }} 笔消费记录 · 随时追溯与评价</span>
          </div>
        </div>

        <!-- 订单列表 -->
        <div v-if="orders.length > 0" class="order-list">
          <div
            v-for="item in orders"
            :key="item.orderId"
            class="order-card"
            :data-order-id="item.orderId"
          >
            <!-- 卡片头部：桌号、就餐人数、批次、状态徽标 -->
            <div class="card-header">
              <div class="header-left">
                <span class="table-tag">{{ item.tableNumber }}</span>
                <span class="diners-pill">👥 {{ item.partySizeDesc }}</span>
                <span v-if="item.batchNumber" class="batch-pill">批次 #{{ item.batchNumber }}</span>
              </div>
              <div class="header-right">
                <span class="status-badge" :class="item.statusBadgeClass">
                  {{ item.statusBadgeText }}
                </span>
              </div>
            </div>

            <!-- 时间与订单单号 -->
            <div class="card-meta">
              <span class="meta-time">🕒 {{ item.createTime }}</span>
              <span v-if="item.orderId" class="meta-order-id">单号 #{{ item.orderId }}</span>
            </div>

            <!-- 菜品明细清单 -->
            <div class="dish-list">
              <div v-for="(dish, dIdx) in item.items" :key="dish.dishId || dIdx" class="dish-item">
                <div class="dish-info-left">
                  <img v-if="dish.imageUrl" class="dish-thumb" :src="dish.imageUrl" alt="" />
                  <div v-else class="dish-thumb-placeholder">🍲</div>
                  <div class="dish-names">
                    <span class="dish-title">{{ dish.dishName }}</span>
                    <span class="dish-unit-price">¥{{ dish.price }} / 份</span>
                  </div>
                </div>
                <div class="dish-info-right">
                  <span class="dish-qty">x{{ dish.quantity }}</span>
                  <span class="dish-subtotal">¥{{ dish.subtotal }}</span>
                </div>
              </div>
            </div>

            <!-- 分隔横线 -->
            <div class="card-divider"></div>

            <!-- 底部合计与操作区 -->
            <div class="card-footer">
              <div class="footer-total">
                <span class="total-label">共 {{ item.totalDishCount }} 件菜品，合计</span>
                <span class="total-symbol">¥</span>
                <span class="total-amount">{{ item.totalAmount }}</span>
              </div>

              <!-- 操作按钮：已结账/已完成订单提供评价入口 -->
              <div class="footer-actions">
                <template v-if="item.isCompleted || item.canReview">
                  <!-- 未评价：评价本次就餐 -->
                  <button
                    v-if="!item.hasReviewed"
                    class="action-btn btn-review-primary"
                    :data-order-id="item.orderId"
                    :data-table-number="item.tableNumber"
                    :data-session-id="item.sessionId"
                    @click="onTapReview"
                  >
                    ⭐ 评价本次就餐
                  </button>

                  <!-- 已评价：查看我的评价 -->
                  <button
                    v-else
                    class="action-btn btn-review-secondary"
                    :data-order-id="item.orderId"
                    :data-table-number="item.tableNumber"
                    :data-session-id="item.sessionId"
                    @click="onTapViewReview"
                  >
                    ✨ 查看我的评价
                  </button>
                </template>

                <!-- 异常清台挂账：支持线上微信支付补缴结账 -->
                <template v-else-if="item.paymentStatus === 'ABNORMAL_CLEARED'">
                  <button
                    class="action-btn btn-repay-primary"
                    :data-order-id="item.orderId"
                    :data-session-id="item.sessionId"
                    :data-table-number="item.tableNumber"
                    :data-amount="item.totalAmount"
                    @click="onTapRepay"
                  >
                    💳 补缴挂账 (微信支付 ¥{{ item.totalAmount }})
                  </button>
                </template>

                <!-- 制作中/待备菜等进行中订单：支持一键返回当前桌单与结账 -->
                <template v-else-if="item.status !== 'CANCELLED'">
                  <button
                    class="action-btn btn-review-primary"
                    :data-table-number="item.tableNumber"
                    :data-table-id="item.tableId"
                    :data-session-id="item.sessionId"
                    @click="onTapActiveOrderDining"
                  >
                    🍽️ 返回桌单/结账
                  </button>
                </template>
              </div>
            </div>
          </div>
        </div>

        <!-- 空状态插画 -->
        <div v-if="loaded && orders.length === 0" class="empty-container">
          <div class="empty-illustration">
            <div class="empty-icon-circle">
              <span class="empty-icon">📜</span>
            </div>
          </div>
          <span class="empty-title">暂无消费记录</span>
          <span class="empty-subtitle">
            您当前还没有点单记录，扫码入座选菜后将在此处呈现完整的就餐清单与消费对账~
          </span>
          <button class="empty-cta-btn" @click="goDining">前往点餐选菜</button>
        </div>

        <!-- 加载状态指示器 -->
        <div v-if="loading && !loaded" class="page-loading">
          <div class="loading-spinner"></div>
          <span class="loading-label">正在同步历史账单...</span>
        </div>
      </div>
    </PullRefresh>
  </div>
</template>

<style scoped>
/* 页面根作为 flex 列容器：导航栏置于顶部，PullRefresh 占据剩余高度并作为唯一滚动容器。
   shell.css 给 .app-page 设了 overflow-y，这里用 0,3,0 权重覆盖（scoped 属性计入权重）。 */
.page-order-history.app-page {
  display: flex;
  flex-direction: column;
  overflow: hidden;
}

/* PullRefresh 自带 height:100%，需改为 flex 拉伸并允许收缩（0,3,0 覆盖其自身 0,2,0） */
.page-order-history :deep(.pull-refresh) {
  flex: 1 1 auto;
  min-height: 0;
  height: auto;
}
</style>
