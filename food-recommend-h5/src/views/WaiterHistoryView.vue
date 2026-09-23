<script setup>
/**
 * 服务员"我的记录" —— 对应小程序 pages/history/history.{js,wxml}。
 *
 * 转写要点：
 *  - GET /waiter/orders?limit=200[&waiterId=]，mine/all 双 Tab
 *  - 核心纠偏：仅 SERVED / COMPLETED 计入营收与上齐菜品份数（history.js:85-96）
 *  - 下拉刷新用 PullRefresh 的 handler
 *  - 该页是 tabBar 页，底部为 50px TabBar 预留空间
 */
import { ref, onMounted } from 'vue'
import AppNavBar from '../components/AppNavBar.vue'
import PullRefresh from '../components/PullRefresh.vue'
import { useAuthStore } from '../stores/auth'
import { getWaiterOrders } from '../api/waiter'
import { reLaunch } from '../platform/nav'
import '../styles/pages/history/history.css'

const auth = useAuthStore()
const pullRef = ref(null)

const orders = ref([])
const orderCount = ref(0)
const servedCount = ref(0)
const totalOrderRevenue = ref('0.00')
const totalDishesServed = ref(0)
const loading = ref(false)
const activeTab = ref('mine')

const pad = (n) => String(n).padStart(2, '0')

async function fetchOrders() {
  loading.value = true
  try {
    const params = { limit: 200 }
    const waiterId = auth.staffUser && (auth.staffUser.userId || auth.staffUser.id)
    if (activeTab.value === 'mine' && waiterId) {
      params.waiterId = waiterId
    }

    const res = await getWaiterOrders(params)
    const list = Array.isArray(res) ? res : []
    let totalRev = 0
    let totalDishes = 0
    let served = 0

    const enriched = list.map((o) => {
      let formattedTime = ''
      if (o.createTime) {
        const d = new Date(o.createTime)
        if (!isNaN(d.getTime())) {
          formattedTime = `${pad(d.getHours())}:${pad(d.getMinutes())}`
        }
      }

      let statusText = '待备菜'
      let statusClass = 'badge-warning'
      if (o.status === 'CONFIRMED') {
        statusText = '制作中'
        statusClass = 'badge-primary'
      } else if (o.status === 'SERVED') {
        statusText = '就餐中 · 菜品已上齐'
        statusClass = 'badge-success'
        served++
      } else if (o.status === 'COMPLETED') {
        statusText = '已完成 · 结账离店'
        statusClass = 'badge-completed'
        served++
      } else if (o.status === 'CANCELLED') {
        statusText = '已取消'
        statusClass = 'badge-muted'
      }

      const isServed = o.status === 'SERVED' || o.status === 'COMPLETED'
      const amt = parseFloat(o.totalAmount || 0)
      // 核心纠偏：只有已完成上菜（SERVED/COMPLETED）才计入累计营业额
      if (isServed && !isNaN(amt)) {
        totalRev += amt
      }

      const qty = parseInt(o.totalQuantity || (o.items ? o.items.length : 0), 10)
      // 只有已完成上菜（SERVED/COMPLETED）才计入服务菜品总份数
      if (isServed && !isNaN(qty)) {
        totalDishes += qty
      }

      return {
        ...o,
        _formattedTime: formattedTime,
        _statusText: statusText,
        _statusClass: statusClass
      }
    })

    orders.value = enriched
    orderCount.value = enriched.filter((x) => x.status !== 'CANCELLED').length
    servedCount.value = served
    totalDishesServed.value = totalDishes
    totalOrderRevenue.value = totalRev.toFixed(2)
  } catch (e) {
    console.error('加载堂食点单流水失败:', e)
  } finally {
    loading.value = false
  }
}

/** 切换 mine / all 双 Tab */
function switchTab(tab) {
  if (activeTab.value !== tab) {
    activeTab.value = tab
    fetchOrders()
  }
}

/** 下拉刷新：对应 onPullDownRefresh + wx.stopPullDownRefresh */
async function handleRefresh() {
  try {
    await fetchOrders()
  } finally {
    if (pullRef.value) pullRef.value.stopPullDownRefresh()
  }
}

onMounted(() => {
  if (!auth.isStaffLoggedIn) {
    // force=1：避免顾客-only 会话下被守卫把 /login 弹回，导致永远到不了登录页
    reLaunch('/pages/login/login?force=1')
    return
  }
  fetchOrders()
})
</script>

<template>
  <div class="page-history app-page">
    <AppNavBar title="我的记录" />
    <PullRefresh ref="pullRef" :handler="handleRefresh">
      <div class="container">
        <!-- 顶部分栏切换：我的服务 vs 本店全部 -->
        <div class="history-tabs">
          <div
            class="history-tab-item"
            :class="{ active: activeTab === 'mine' }"
            data-tab="mine"
            @click="switchTab('mine')"
          >
            👤 我的服务订单
          </div>
          <div
            class="history-tab-item"
            :class="{ active: activeTab === 'all' }"
            data-tab="all"
            @click="switchTab('all')"
          >
            🏪 本店全部订单
          </div>
        </div>

        <!-- 堂食服务业绩看板 -->
        <div v-if="orders.length > 0" class="performance-board flex-between">
          <div class="p-card">
            <span class="p-label">累计接单</span>
            <span class="p-val">{{ orderCount }}单</span>
          </div>
          <div class="p-card">
            <span class="p-label">已上齐桌次</span>
            <span class="p-val green">{{ servedCount }}桌</span>
          </div>
          <div class="p-card">
            <span class="p-label">已上齐菜品</span>
            <span class="p-val blue">{{ totalDishesServed }}份</span>
          </div>
          <div class="p-card revenue-card">
            <span class="p-label">已上菜营业额</span>
            <span class="p-val orange">¥{{ totalOrderRevenue }}</span>
          </div>
        </div>

        <div v-if="orders.length > 0" class="toolbar">
          <span class="hint">以实际完成出餐上菜计入营业额流水 · 下拉可刷新</span>
        </div>

        <!-- 空状态 -->
        <div v-if="!loading && orders.length === 0" class="empty-box">
          <span class="empty-icon">🛎️</span>
          <span class="empty-text">暂无堂食点单记录</span>
          <span class="text-muted">顾客扫码生成菜单并提交后，将在此实时呈现</span>
        </div>

        <!-- 订单卡片列表 -->
        <div v-for="(item, idx) in orders" :key="item.id || idx" class="order-card">
          <div class="order-header">
            <div class="flex-row">
              <span class="order-table">{{ item.tableNumber || '#' + item.tableId }} 桌</span>
              <span class="order-time">{{ item._formattedTime }}</span>
            </div>
            <span class="badge" :class="item._statusClass">{{ item._statusText }}</span>
          </div>

          <div v-if="item.items && item.items.length" class="order-dishes">
            <div
              v-for="(dish, dIdx) in item.items"
              :key="dish.dishId || dIdx"
              class="order-dish-row"
            >
              <span class="dish-name">{{ dish.name }}</span>
              <div class="dish-meta">
                <span class="dish-price">¥{{ dish.price }}</span>
                <span class="dish-qty">× {{ dish.quantity }}</span>
              </div>
            </div>
          </div>

          <div class="order-footer">
            <div class="flex-row">
              <span>共 {{ item.totalQuantity || item.itemCount }} 份菜品</span>
              <span
                v-if="item.status !== 'SERVED' && item.status !== 'COMPLETED'"
                class="unserved-tip"
              >
                制作中·上齐计入流水
              </span>
            </div>
            <span class="order-total-highlight">合计 ¥{{ item.totalAmount }}</span>
          </div>
        </div>

        <!-- 加载状态 -->
        <div v-if="loading" class="text-muted mt-16" style="text-align: center">加载中...</div>
      </div>
    </PullRefresh>
  </div>
</template>

<style scoped>
/* 页面根作为 flex 列容器：导航栏置顶，PullRefresh 占据剩余高度并作为唯一滚动容器。 */
.page-history.app-page {
  display: flex;
  flex-direction: column;
  overflow: hidden;
}

.page-history :deep(.pull-refresh) {
  flex: 1 1 auto;
  min-height: 0;
  height: auto;
}

/* 该页是 tabBar 页：底部为 50px TabBar 预留空间（0,3,0 覆盖 history.css 的 .container） */
.page-history .container {
  padding-bottom: 66px;
}
</style>
