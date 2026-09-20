<template>
  <div class="kitchen-kds-page" :class="{ 'fullscreen-mode': isFullscreen }">
    <!-- 顶部状态栏与操作栏 -->
    <div class="kds-header">
      <div class="title-group">
        <div class="main-title">
          <h2>🍳 后厨实时 KDS 看板</h2>
          <el-tag
            :type="isConnected ? 'success' : 'info'"
            effect="dark"
            size="small"
            class="status-tag"
          >
            {{ isConnected ? '🟢 实时同步已就绪' : '⚪ 正在建立连接...' }}
          </el-tag>
        </div>
        <span class="sub-title"> 后厨菜品生产与出餐大屏 · 实时动态更新与加急催单调度 </span>
      </div>

      <div class="header-actions">
        <el-button
          :type="soundEnabled ? 'primary' : 'default'"
          plain
          size="default"
          @click="toggleSound"
        >
          {{ soundEnabled ? '🔔 提示音已开启' : '🔕 提示音已静音' }}
        </el-button>
        <el-button type="info" plain size="default" @click="toggleFullscreen">
          {{ isFullscreen ? '退出全屏' : '🖥️ 全屏看板' }}
        </el-button>
        <el-button
          type="primary"
          :loading="loading"
          icon="Refresh"
          size="default"
          @click="fetchOrders"
        >
          刷新
        </el-button>
      </div>
    </div>

    <!-- 顶部核心指标看板 -->
    <div class="kds-stats-bar">
      <div class="stat-card pending-card">
        <div class="stat-label">待制作/制作中</div>
        <div class="stat-value">{{ activeOrders.length }} <span class="stat-unit">单</span></div>
      </div>
      <div class="stat-card cooking-card">
        <div class="stat-label">在制菜品总量</div>
        <div class="stat-value">{{ activeDishCount }} <span class="stat-unit">份</span></div>
      </div>
      <div class="stat-card ready-card">
        <div class="stat-label">今日已完成出餐</div>
        <div class="stat-value">{{ completedOrders.length }} <span class="stat-unit">单</span></div>
      </div>
    </div>

    <!-- 过滤筛选栏：严格精简为进行中订单与已完成订单两类 -->
    <div class="filter-toolbar">
      <el-radio-group v-model="filterMode" size="large">
        <el-radio-button value="ACTIVE">制作中订单 ({{ activeOrders.length }})</el-radio-button>
        <el-radio-button value="COMPLETED">已完成订单 ({{ completedOrders.length }})</el-radio-button>
        <el-radio-button value="ALL">全部订单 ({{ orders.length }})</el-radio-button>
      </el-radio-group>
    </div>

    <!-- 厨房点单卡片流 -->
    <div v-loading="loading" class="kds-cards-grid">
      <el-empty v-if="displayOrders.length === 0" description="暂无待制作的点单，厨房轻松一下~" />

      <div
        v-for="order in displayOrders"
        :key="order.id"
        class="kds-card"
        :class="{
          'is-urgent': order.status !== 'SERVED' && order.status !== 'COMPLETED' && getWaitingMinutes(order.createTime) >= 20
        }"
      >
        <!-- 卡片头部：桌号与等待时间（已完成订单停止等待计时） -->
        <div class="card-top">
          <div class="table-area">
            <span class="table-num">{{ order.tableNumber || '#' + order.tableId }}</span>
            <span class="table-suffix">桌</span>
            <el-tag
              :type="order.status === 'SERVED' || order.status === 'COMPLETED' ? 'success' : order.status === 'CONFIRMED' ? 'warning' : 'info'"
              effect="light"
              size="small"
              style="margin-left: 8px; font-weight: 600"
            >
              {{ order.status === 'SERVED' || order.status === 'COMPLETED' ? '已上齐' : order.status === 'CONFIRMED' ? '烹饪中' : '待接单' }}
            </el-tag>
          </div>
          <div class="time-area">
            <span
              v-if="order.status === 'SERVED' || order.status === 'COMPLETED' || order.status === 'PAID'"
              class="wait-time"
              style="color: #67c23a; font-weight: 600"
            >
              ✅ 已出餐完成
            </span>
            <span
              v-else
              class="wait-time"
              :class="{ 'wait-warning': getWaitingMinutes(order.createTime) >= 20 }"
            >
              已等待 {{ getWaitingMinutes(order.createTime) }} 分钟
            </span>
            <span class="order-clock">{{ formatTime(order.createTime) }}</span>
          </div>
        </div>

        <!-- 菜品列表：无单菜状态，批次统一管控，仅保留二次确认退菜 -->
        <div class="dish-list">
          <div
            v-for="item in order.items"
            :key="item.dishId"
            class="dish-item"
            :class="{
              'dish-done': item.dishStatus === 'RETURNED'
            }"
          >
            <div class="dish-info">
              <span class="dish-name">{{ item.name }}</span>
              <span class="dish-qty">× {{ item.quantity }}</span>
            </div>

            <div class="dish-ctrls">
              <!-- 退菜标签（仅在退菜时展示） -->
              <el-tag
                v-if="item.dishStatus === 'RETURNED'"
                type="danger"
                effect="dark"
                size="small"
              >
                已退菜
              </el-tag>

              <!-- 退菜按钮（符合批次流转规范：单菜只允许退菜，不允许单独流转出餐/上菜） -->
              <div class="dish-btns">
                <el-button
                  v-if="order.status !== 'SERVED' && order.status !== 'COMPLETED' && order.status !== 'CANCELLED' && item.dishStatus !== 'RETURNED'"
                  type="danger"
                  link
                  size="small"
                  class="return-btn"
                  @click="handleReturnDish(order, item)"
                >
                  退菜
                </el-button>
              </div>
            </div>
          </div>
        </div>

        <!-- 卡片底部一键批量操作 -->
        <div class="card-bottom">
          <div class="dish-summary">
            共 {{ order.totalQuantity || order.items?.length || 0 }} 份 · 合计 ¥{{ formatPrice(order.totalAmount) }}
          </div>
          <div class="bottom-actions">
            <el-button
              v-if="order.status === 'PENDING'"
              type="primary"
              size="small"
              @click="handleBatchStatus(order.id, 'CONFIRMED')"
            >
              🍳 开始备菜/烹饪
            </el-button>
            <el-button
              v-else-if="order.status === 'CONFIRMED'"
              type="success"
              size="small"
              @click="handleBatchStatus(order.id, 'SERVED')"
            >
              ✅ 批次一键完成出餐上菜
            </el-button>
            <el-tag
              v-else-if="order.status === 'SERVED' || order.status === 'COMPLETED'"
              type="success"
              effect="plain"
              size="default"
            >
              🎉 本批次菜品已全部上齐
            </el-tag>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, computed, onMounted, onUnmounted } from 'vue'
import { getWaiterOrders, updateWaiterOrderStatus, updateDishStatus } from '../api'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useRealtimeOrders } from '../composables/useRealtimeOrders'

const loading = ref(false)
const orders = ref([])
const filterMode = ref('ACTIVE')
const soundEnabled = ref(true)
const isFullscreen = ref(false)

const { isConnected, isRushed, subscribe, connect } = useRealtimeOrders()
let unsubscribe = null

// 核心统计指标计算：严格聚焦于在制与完成
const activeOrders = computed(() => {
  return orders.value.filter((o) => o.status === 'PENDING' || o.status === 'CONFIRMED')
})

const completedOrders = computed(() => {
  return orders.value.filter((o) => o.status === 'SERVED' || o.status === 'COMPLETED' || o.status === 'PAID')
})

const displayOrders = computed(() => {
  if (filterMode.value === 'ACTIVE') return activeOrders.value
  if (filterMode.value === 'COMPLETED') return completedOrders.value
  return orders.value
})

const activeDishCount = computed(() => {
  let count = 0
  activeOrders.value.forEach((o) => {
    o.items?.forEach((i) => {
      if (i.dishStatus !== 'RETURNED') {
        count += i.quantity || 1
      }
    })
  })
  return count
})

const formatPrice = (val) => {
  if (val === undefined || val === null) return '0.00'
  return parseFloat(val).toFixed(2)
}

const fetchOrders = async () => {
  loading.value = true
  try {
    const res = await getWaiterOrders()
    orders.value = res.data || []
  } catch (err) {
    ElMessage.error(err.message || '获取后厨点单数据失败')
  } finally {
    loading.value = false
  }
}

const getDishTagType = (status) => {
  switch (status) {
    case 'COOKING':
      return 'warning'
    case 'READY':
      return 'success'
    case 'SERVED':
      return 'info'
    case 'RETURNED':
      return 'danger'
    case 'PENDING':
    default:
      return 'primary'
  }
}

const getDishStatusLabel = (status) => {
  switch (status) {
    case 'COOKING':
      return '烹饪制作中'
    case 'READY':
      return '出餐完成 (待传菜)'
    case 'SERVED':
      return '已上桌'
    case 'RETURNED':
      return '已退菜'
    case 'PENDING':
    default:
      return '待开始'
  }
}

const handleDishStatusChange = async (orderId, dishId, status) => {
  try {
    await updateDishStatus(orderId, dishId, status)
    ElMessage.success('操作成功')
    await fetchOrders()
  } catch (err) {
    ElMessage.error(err.message || '更新菜品状态失败')
  }
}

// Feature 13: 二次确认保护
const handleReturnDish = async (order, item) => {
  try {
    await ElMessageBox.confirm(
      `后厨退菜二次确认：确定要退掉【${order.tableNumber || '#' + order.tableId} 桌】的【${item.name} × ${item.quantity}】吗？退菜后将释放库存并扣除计费。`,
      '退菜操作确认',
      {
        confirmButtonText: '确定退菜',
        cancelButtonText: '取消',
        type: 'warning',
        confirmButtonClass: 'el-button--danger'
      }
    )
    await updateDishStatus(order.id, item.dishId, 'RETURNED')
    ElMessage.success(`菜品【${item.name}】已退菜并恢复库存`)
    await fetchOrders()
  } catch (err) {
    if (err !== 'cancel') {
      ElMessage.error(err.message || '退菜失败')
    }
  }
}

const handleBatchStatus = async (orderId, newStatus) => {
  try {
    await updateWaiterOrderStatus(orderId, newStatus)
    ElMessage.success(newStatus === 'CONFIRMED' ? '已开始备菜烹饪' : '本批次已完成出餐上菜')
    await fetchOrders()
  } catch (err) {
    ElMessage.error(err.message || '批次流转失败')
  }
}

const getWaitingMinutes = (timeStr) => {
  if (!timeStr) return 0
  const created = new Date(timeStr).getTime()
  const diff = Date.now() - created
  return Math.max(0, Math.floor(diff / 60000))
}

const formatTime = (timeStr) => {
  if (!timeStr) return ''
  try {
    const d = new Date(timeStr)
    return d.toLocaleTimeString('zh-CN', { hour12: false })
  } catch (_e) {
    return timeStr
  }
}

const toggleSound = () => {
  soundEnabled.value = !soundEnabled.value
  ElMessage.info(soundEnabled.value ? '已开启提示音' : '已静音提示音')
}

const toggleFullscreen = () => {
  isFullscreen.value = !isFullscreen.value
  if (isFullscreen.value) {
    if (document.documentElement.requestFullscreen) {
      document.documentElement.requestFullscreen()
    }
  } else {
    if (document.exitFullscreen) {
      document.exitFullscreen()
    }
  }
}

onMounted(() => {
  fetchOrders()
  connect()
  unsubscribe = subscribe((_event, eventType) => {
    if (
      ['CUSTOMER_ORDER', 'DISH_RUSH', 'DISH_STATUS_CHANGED', 'ORDER_STATUS_UPDATE'].includes(
        eventType
      )
    ) {
      fetchOrders()
    }
  })
})

onUnmounted(() => {
  if (unsubscribe) {
    unsubscribe()
  }
})
</script>

<style scoped>
.kitchen-kds-page {
  padding: 24px;
  background-color: #f0f2f5;
  min-height: calc(100vh - 60px);
}
.kitchen-kds-page.fullscreen-mode {
  position: fixed;
  top: 0;
  left: 0;
  width: 100vw;
  height: 100vh;
  z-index: 9999;
  overflow-y: auto;
  padding: 30px;
}
.kds-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 20px;
}
.main-title {
  display: flex;
  align-items: center;
  gap: 12px;
}
.main-title h2 {
  margin: 0;
  font-size: 24px;
  color: #1f2d3d;
  font-weight: 700;
}
.sub-title {
  font-size: 13px;
  color: #8492a6;
  margin-top: 4px;
  display: block;
}
.header-actions {
  display: flex;
  gap: 12px;
}
.kds-stats-bar {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 16px;
  margin-bottom: 20px;
}
.stat-card {
  background: #fff;
  border-radius: 12px;
  padding: 16px 20px;
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.04);
  border-left: 5px solid #dcdfe6;
}
.pending-card {
  border-left-color: #409eff;
}
.cooking-card {
  border-left-color: #e6a23c;
}
.ready-card {
  border-left-color: #67c23a;
}
.rush-card {
  border-left-color: #f56c6c;
}
.rush-card.has-rush {
  background: #fef0f0;
  animation: pulse-card 1.5s infinite;
}
@keyframes pulse-card {
  0%,
  100% {
    transform: scale(1);
  }
  50% {
    transform: scale(1.02);
  }
}
.stat-label {
  font-size: 13px;
  color: #909399;
  font-weight: 500;
}
.stat-value {
  font-size: 28px;
  font-weight: bold;
  color: #303133;
  margin-top: 6px;
}
.stat-unit {
  font-size: 14px;
  font-weight: normal;
  color: #909399;
}
.filter-toolbar {
  margin-bottom: 20px;
}
.kds-cards-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(360px, 1fr));
  gap: 20px;
}
.kds-card {
  background: #fff;
  border-radius: 12px;
  box-shadow: 0 4px 12px rgba(0, 0, 0, 0.05);
  border: 1px solid #ebeef5;
  display: flex;
  flex-direction: column;
  transition: all 0.2s ease;
}
.kds-card.is-rushed {
  border: 2px solid #f56c6c;
  box-shadow: 0 0 16px rgba(245, 108, 108, 0.35);
  animation: rush-glow 1.5s infinite alternate;
}
@keyframes rush-glow {
  from {
    box-shadow: 0 0 6px rgba(245, 108, 108, 0.2);
  }
  to {
    box-shadow: 0 0 18px rgba(245, 108, 108, 0.6);
  }
}
.kds-card.is-urgent {
  border-top: 4px solid #e6a23c;
}
.card-top {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 16px;
  border-bottom: 2px solid #f2f6fc;
  background-color: #fafafa;
  border-top-left-radius: 12px;
  border-top-right-radius: 12px;
}
.table-area {
  display: flex;
  align-items: baseline;
  gap: 6px;
}
.table-num {
  font-size: 26px;
  font-weight: 800;
  color: #1f2d3d;
}
.table-suffix {
  font-size: 16px;
  font-weight: 600;
  color: #606266;
}
.rush-tag {
  animation: blink 1s infinite alternate;
}
@keyframes blink {
  from {
    opacity: 1;
  }
  to {
    opacity: 0.5;
  }
}
.time-area {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
}
.wait-time {
  font-size: 13px;
  font-weight: 600;
  color: #409eff;
}
.wait-time.wait-warning {
  color: #f56c6c;
}
.order-clock {
  font-size: 12px;
  color: #909399;
}
.dish-list {
  padding: 12px 16px;
  flex: 1;
}
.dish-item {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 12px 0;
  border-bottom: 1px dashed #ebeef5;
}
.dish-item:last-child {
  border-bottom: none;
}
.dish-item.dish-done {
  opacity: 0.6;
}
.dish-info {
  display: flex;
  align-items: baseline;
  gap: 8px;
  flex: 1;
}
.dish-name {
  font-size: 16px;
  font-weight: 600;
  color: #303133;
}
.dish-qty {
  font-size: 18px;
  font-weight: 700;
  color: #e6a23c;
}
.dish-ctrls {
  display: flex;
  align-items: center;
  gap: 8px;
}
.dish-status-tag {
  font-size: 12px;
}
.dish-btns {
  display: flex;
  align-items: center;
  gap: 4px;
}
.return-btn {
  font-size: 12px;
  margin-left: 4px;
}
.card-bottom {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 12px 16px;
  background: #fcfcfc;
  border-top: 1px solid #ebeef5;
  border-bottom-left-radius: 12px;
  border-bottom-right-radius: 12px;
}
.dish-summary {
  font-size: 13px;
  color: #909399;
}
</style>
