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
        <div class="stat-label">待制作菜品</div>
        <div class="stat-value">{{ pendingDishCount }} <span class="stat-unit">份</span></div>
      </div>
      <div class="stat-card cooking-card">
        <div class="stat-label">正在烹饪</div>
        <div class="stat-value">{{ cookingDishCount }} <span class="stat-unit">份</span></div>
      </div>
      <div class="stat-card ready-card">
        <div class="stat-label">已出餐待传菜</div>
        <div class="stat-value">{{ readyDishCount }} <span class="stat-unit">份</span></div>
      </div>
      <div class="stat-card rush-card" :class="{ 'has-rush': rushedOrdersCount > 0 }">
        <div class="stat-label">加急催单桌台</div>
        <div class="stat-value">{{ rushedOrdersCount }} <span class="stat-unit">桌</span></div>
      </div>
    </div>

    <!-- 过滤筛选栏 -->
    <div class="filter-toolbar">
      <el-radio-group v-model="filterMode" size="large">
        <el-radio-button value="ACTIVE">制作中订单 ({{ activeOrders.length }})</el-radio-button>
        <el-radio-button value="RUSHED">
          🔥 仅看加急催单 ({{ rushedOrders.length }})
        </el-radio-button>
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
          'is-rushed': isRushed(order.id),
          'is-urgent': getWaitingMinutes(order.createTime) >= 20
        }"
      >
        <!-- 卡片头部：桌号与等待时间 -->
        <div class="card-top">
          <div class="table-area">
            <span class="table-num">{{ order.tableNumber || '#' + order.tableId }}</span>
            <span class="table-suffix">桌</span>
            <el-tag
              v-if="isRushed(order.id)"
              type="danger"
              effect="dark"
              size="small"
              class="rush-tag"
            >
              🔥 催单加急
            </el-tag>
          </div>
          <div class="time-area">
            <span
              class="wait-time"
              :class="{ 'wait-warning': getWaitingMinutes(order.createTime) >= 20 }"
            >
              已等待 {{ getWaitingMinutes(order.createTime) }} 分钟
            </span>
            <span class="order-clock">{{ formatTime(order.createTime) }}</span>
          </div>
        </div>

        <!-- 菜品列表 -->
        <div class="dish-list">
          <div
            v-for="item in order.items"
            :key="item.dishId"
            class="dish-item"
            :class="{
              'dish-done': item.dishStatus === 'SERVED' || item.dishStatus === 'RETURNED'
            }"
          >
            <div class="dish-info">
              <span class="dish-name">{{ item.name }}</span>
              <span class="dish-qty">× {{ item.quantity }}</span>
            </div>

            <div class="dish-ctrls">
              <!-- 菜品状态标签 -->
              <el-tag
                :type="getDishTagType(item.dishStatus)"
                effect="light"
                size="default"
                class="dish-status-tag"
              >
                {{ getDishStatusLabel(item.dishStatus) }}
              </el-tag>

              <!-- 状态流转快捷按钮 -->
              <div class="dish-btns">
                <el-button
                  v-if="!item.dishStatus || item.dishStatus === 'PENDING'"
                  type="primary"
                  size="small"
                  @click="handleDishStatusChange(order.id, item.dishId, 'COOKING')"
                >
                  🍳 开做
                </el-button>
                <el-button
                  v-else-if="item.dishStatus === 'COOKING'"
                  type="warning"
                  size="small"
                  @click="handleDishStatusChange(order.id, item.dishId, 'READY')"
                >
                  🔔 出餐
                </el-button>
                <el-button
                  v-else-if="item.dishStatus === 'READY'"
                  type="success"
                  size="small"
                  @click="handleDishStatusChange(order.id, item.dishId, 'SERVED')"
                >
                  ✅ 上桌
                </el-button>

                <el-button
                  v-if="item.dishStatus !== 'RETURNED' && item.dishStatus !== 'SERVED'"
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
          <div class="dish-summary">共 {{ order.items?.length || 0 }} 道菜品</div>
          <div class="bottom-actions">
            <el-button
              v-if="hasCookingDishes(order)"
              type="success"
              size="small"
              plain
              @click="handleQuickReadyAll(order)"
            >
              一键全部出餐
            </el-button>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, computed, onMounted, onUnmounted } from 'vue'
import { getWaiterOrders, updateDishStatus } from '../api'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useRealtimeOrders } from '../composables/useRealtimeOrders'

const loading = ref(false)
const orders = ref([])
const filterMode = ref('ACTIVE')
const soundEnabled = ref(true)
const isFullscreen = ref(false)

const { isConnected, isRushed, subscribe, connect } = useRealtimeOrders()
let unsubscribe = null

// 核心统计指标计算
const activeOrders = computed(() => {
  return orders.value.filter((o) => o.status === 'PENDING' || o.status === 'CONFIRMED')
})

const rushedOrders = computed(() => {
  return orders.value.filter((o) => isRushed(o.id))
})

const displayOrders = computed(() => {
  if (filterMode.value === 'ACTIVE') return activeOrders.value
  if (filterMode.value === 'RUSHED') return rushedOrders.value
  return orders.value
})

const pendingDishCount = computed(() => {
  let count = 0
  activeOrders.value.forEach((o) => {
    o.items?.forEach((i) => {
      if (!i.dishStatus || i.dishStatus === 'PENDING') {
        count += i.quantity || 1
      }
    })
  })
  return count
})

const cookingDishCount = computed(() => {
  let count = 0
  activeOrders.value.forEach((o) => {
    o.items?.forEach((i) => {
      if (i.dishStatus === 'COOKING') {
        count += i.quantity || 1
      }
    })
  })
  return count
})

const readyDishCount = computed(() => {
  let count = 0
  activeOrders.value.forEach((o) => {
    o.items?.forEach((i) => {
      if (i.dishStatus === 'READY') {
        count += i.quantity || 1
      }
    })
  })
  return count
})

const rushedOrdersCount = computed(() => {
  return activeOrders.value.filter((o) => isRushed(o.id)).length
})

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

const hasCookingDishes = (order) => {
  return order.items?.some(
    (i) => !i.dishStatus || i.dishStatus === 'PENDING' || i.dishStatus === 'COOKING'
  )
}

const handleQuickReadyAll = async (order) => {
  try {
    const promises = []
    order.items?.forEach((i) => {
      if (!i.dishStatus || i.dishStatus === 'PENDING' || i.dishStatus === 'COOKING') {
        promises.push(updateDishStatus(order.id, i.dishId, 'READY'))
      }
    })
    await Promise.all(promises)
    ElMessage.success('全部菜品已出餐完成')
    await fetchOrders()
  } catch (err) {
    ElMessage.error(err.message || '批量出餐失败')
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
