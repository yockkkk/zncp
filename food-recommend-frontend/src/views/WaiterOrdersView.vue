<template>
  <div class="waiter-orders-page">
    <div class="header-actions">
      <div class="title-group">
        <h2>🛎️ 点单中心</h2>
        <span class="sub-title">实时接收各桌顾客在手机端选择并通知的菜品点单</span>
      </div>
      <div class="action-buttons">
        <el-tag :type="isConnected ? 'success' : 'info'" effect="plain" class="ws-status">
          {{ isConnected ? '🟢 实时同步中' : '⚪ 连接中...' }}
        </el-tag>
        <el-button :loading="loading" icon="Refresh" @click="fetchOrders">刷新点单</el-button>
      </div>
    </div>

    <!-- 状态过滤 Tab -->
    <el-radio-group v-model="currentStatus" class="status-filters" size="large">
      <el-radio-button value="ALL">全部 ({{ orders.length }})</el-radio-button>
      <el-radio-button value="PENDING">待备菜 ({{ pendingCount }})</el-radio-button>
      <el-radio-button value="CONFIRMED">制作中 ({{ confirmedCount }})</el-radio-button>
      <el-radio-button value="SERVED">就餐中 ({{ servedCount }})</el-radio-button>
      <el-radio-button value="COMPLETED">已完成 ({{ completedCount }})</el-radio-button>
      <el-radio-button value="CANCELLED">已取消 ({{ cancelledCount }})</el-radio-button>
    </el-radio-group>

    <!-- 点单卡片列表 -->
    <div v-loading="loading" class="orders-grid">
      <el-empty v-if="filteredOrders.length === 0" description="暂无该状态下的点单记录" />

      <el-card
        v-for="order in filteredOrders"
        :key="order.id"
        class="order-card"
        :class="{
          'card-pending': order.status === 'PENDING',
          'card-rushed': isRushed(order.id)
        }"
        shadow="hover"
      >
        <template #header>
          <div class="card-header">
            <div class="table-info">
              <span class="table-badge">{{ order.tableNumber || '#' + order.tableId }} 桌</span>
              <el-tag
                v-if="isRushed(order.id)"
                type="danger"
                effect="dark"
                size="small"
                class="rush-badge"
              >
                🔥 加急催单
              </el-tag>
              <span class="order-time">{{ formatTime(order.createTime) }}</span>
            </div>
            <el-tag :type="getStatusType(order.status)" effect="dark" round>
              {{ getStatusText(order.status) }}
            </el-tag>
          </div>
        </template>

        <!-- 菜品列表 -->
        <div class="items-container">
          <div v-for="item in order.items" :key="item.dishId" class="item-row">
            <div class="item-main">
              <span class="item-name">{{ item.name }}</span>
              <span class="item-qty">× {{ item.quantity }}</span>
              <span v-if="item.price" class="item-subtotal"
                >¥{{ (item.price * item.quantity).toFixed(2) }}</span
              >
            </div>
            <div class="item-actions">
              <el-tag
                :type="getDishStatusType(item.dishStatus)"
                size="small"
                effect="plain"
                class="dish-tag"
              >
                {{ getDishStatusText(item.dishStatus) }}
              </el-tag>
              <div
                v-if="order.status !== 'CANCELLED' && order.status !== 'COMPLETED'"
                class="dish-ops"
              >
                <el-button
                  v-if="!item.dishStatus || item.dishStatus === 'PENDING'"
                  type="primary"
                  link
                  size="small"
                  @click="handleUpdateDish(order.id, item.dishId, 'COOKING')"
                >
                  开做
                </el-button>
                <el-button
                  v-else-if="item.dishStatus === 'COOKING'"
                  type="warning"
                  link
                  size="small"
                  @click="handleUpdateDish(order.id, item.dishId, 'READY')"
                >
                  出餐
                </el-button>
                <el-button
                  v-else-if="item.dishStatus === 'READY'"
                  type="success"
                  link
                  size="small"
                  @click="handleUpdateDish(order.id, item.dishId, 'SERVED')"
                >
                  上桌
                </el-button>
                <el-button
                  v-if="item.dishStatus !== 'RETURNED' && item.dishStatus !== 'SERVED'"
                  type="danger"
                  link
                  size="small"
                  @click="handleReturnDish(order, item)"
                >
                  退菜
                </el-button>
              </div>
            </div>
          </div>
        </div>

        <div class="card-footer">
          <div class="summary-line">
            <span v-if="order.recordId" class="record-id">关联推荐菜单 #{{ order.recordId }}</span>
            <span class="total-amount">
              共 {{ order.totalQuantity || 0 }} 份 · 合计
              <strong class="price">¥{{ order.totalAmount || 0 }}</strong>
            </span>
          </div>
          <div class="operations-line">
            <el-button
              v-if="order.status === 'PENDING'"
              type="primary"
              size="default"
              @click="handleUpdateStatus(order.id, 'CONFIRMED')"
            >
              确认接单 / 备菜
            </el-button>
            <el-button
              v-else-if="order.status === 'CONFIRMED'"
              type="success"
              size="default"
              @click="handleUpdateStatus(order.id, 'SERVED')"
            >
              完成上菜
            </el-button>
            <el-tag v-else-if="order.status === 'SERVED'" type="success" size="large"
              >就餐中 · 菜品已上齐</el-tag
            >
            <el-tag v-else-if="order.status === 'COMPLETED'" type="info" size="large"
              >已完成 · 结账离店</el-tag
            >
            <el-tag v-else-if="order.status === 'CANCELLED'" type="danger" size="large"
              >已取消</el-tag
            >
            <el-tag v-else type="info" size="large">{{ getStatusText(order.status) }}</el-tag>

            <el-button
              v-if="order.status === 'PENDING' || order.status === 'CONFIRMED'"
              type="danger"
              plain
              size="default"
              style="margin-left: 8px"
              @click="handleCancelOrder(order.id)"
            >
              取消订单
            </el-button>
          </div>
        </div>
      </el-card>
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
const currentStatus = ref('ALL')

const { isConnected, isRushed, subscribe, connect } = useRealtimeOrders()
let unsubscribe = null

const pendingCount = computed(() => orders.value.filter((o) => o.status === 'PENDING').length)
const confirmedCount = computed(() => orders.value.filter((o) => o.status === 'CONFIRMED').length)
const servedCount = computed(() => orders.value.filter((o) => o.status === 'SERVED').length)
const completedCount = computed(() => orders.value.filter((o) => o.status === 'COMPLETED').length)
const cancelledCount = computed(() => orders.value.filter((o) => o.status === 'CANCELLED').length)

const filteredOrders = computed(() => {
  if (currentStatus.value === 'ALL') return orders.value
  return orders.value.filter((o) => o.status === currentStatus.value)
})

const fetchOrders = async () => {
  loading.value = true
  try {
    const res = await getWaiterOrders()
    orders.value = res.data || []
  } catch (err) {
    ElMessage.error(err.message || '获取点单失败')
  } finally {
    loading.value = false
  }
}

const handleUpdateStatus = async (orderId, status) => {
  try {
    await updateWaiterOrderStatus(orderId, status)
    ElMessage.success('操作成功')
    fetchOrders()
  } catch (err) {
    ElMessage.error(err.message || '更新状态失败')
  }
}

const handleCancelOrder = async (orderId) => {
  try {
    await ElMessageBox.confirm(
      '取消后将释放菜品库存并冲销该单营收，确定要取消此订单吗？',
      '取消确认',
      {
        confirmButtonText: '确定取消',
        cancelButtonText: '暂不取消',
        type: 'warning'
      }
    )
    await updateWaiterOrderStatus(orderId, 'CANCELLED')
    ElMessage.success('订单已取消')
    fetchOrders()
  } catch (err) {
    if (err !== 'cancel') {
      ElMessage.error(err.message || '取消失败')
    }
  }
}

const getDishStatusType = (status) => {
  switch (status) {
    case 'COOKING':
      return 'primary'
    case 'READY':
      return 'warning'
    case 'SERVED':
      return 'success'
    case 'RETURNED':
      return 'danger'
    case 'PENDING':
    default:
      return 'info'
  }
}

const getDishStatusText = (status) => {
  switch (status) {
    case 'COOKING':
      return '制作中'
    case 'READY':
      return '待上菜'
    case 'SERVED':
      return '已上桌'
    case 'RETURNED':
      return '已退菜'
    case 'PENDING':
    default:
      return '待制作'
  }
}

const handleUpdateDish = async (orderId, dishId, status) => {
  try {
    await updateDishStatus(orderId, dishId, status)
    ElMessage.success('菜品状态已更新')
    fetchOrders()
  } catch (err) {
    ElMessage.error(err.message || '更新菜品状态失败')
  }
}

const handleReturnDish = async (order, item) => {
  try {
    await ElMessageBox.confirm(
      `确定要为【${order.tableNumber || '#' + order.tableId} 桌】退点菜品【${item.name} × ${item.quantity}】吗？退菜后将释放库存。`,
      '退菜二次确认',
      {
        confirmButtonText: '确定退菜',
        cancelButtonText: '暂不退菜',
        type: 'warning',
        confirmButtonClass: 'el-button--danger'
      }
    )
    await updateDishStatus(order.id, item.dishId, 'RETURNED')
    ElMessage.success(`菜品【${item.name}】已成功退菜`)
    fetchOrders()
  } catch (err) {
    if (err !== 'cancel') {
      ElMessage.error(err.message || '退菜操作失败')
    }
  }
}

const getStatusType = (status) => {
  switch (status) {
    case 'PENDING':
      return 'warning'
    case 'CONFIRMED':
      return 'primary'
    case 'SERVED':
      return 'success'
    case 'COMPLETED':
      return 'info'
    case 'CANCELLED':
      return 'danger'
    default:
      return 'info'
  }
}

const getStatusText = (status) => {
  switch (status) {
    case 'PENDING':
      return '待备菜'
    case 'CONFIRMED':
      return '制作中'
    case 'SERVED':
      return '就餐中 · 菜品已上齐'
    case 'COMPLETED':
      return '已完成 · 结账离店'
    case 'CANCELLED':
      return '已取消'
    default:
      return status || '处理中'
  }
}

const formatTime = (timeStr) => {
  if (!timeStr) return ''
  try {
    const d = new Date(timeStr)
    return d.toLocaleTimeString('zh-CN', { hour12: false })
  } catch (e) {
    return timeStr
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
.waiter-orders-page {
  padding: 24px;
}
.header-actions {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 20px;
}
.title-group h2 {
  margin: 0;
  font-size: 22px;
  color: #1f2d3d;
}
.sub-title {
  font-size: 13px;
  color: #8492a6;
  margin-top: 4px;
  display: block;
}
.action-buttons {
  display: flex;
  align-items: center;
  gap: 12px;
}
.ws-status {
  font-size: 12px;
}
.status-filters {
  margin-bottom: 20px;
}
.orders-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(380px, 1fr));
  gap: 20px;
}
.order-card {
  border-radius: 12px;
  transition: all 0.2s ease;
}
.order-card.card-pending {
  border-left: 4px solid #e6a23c;
}
.order-card.card-rushed {
  border: 2px solid #f56c6c;
  box-shadow: 0 0 12px rgba(245, 108, 108, 0.35);
  animation: pulse-border 2s infinite;
}
@keyframes pulse-border {
  0% {
    box-shadow: 0 0 0 0 rgba(245, 108, 108, 0.4);
  }
  70% {
    box-shadow: 0 0 0 10px rgba(245, 108, 108, 0);
  }
  100% {
    box-shadow: 0 0 0 0 rgba(245, 108, 108, 0);
  }
}
.card-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
}
.table-info {
  display: flex;
  align-items: center;
  gap: 8px;
}
.table-badge {
  font-size: 18px;
  font-weight: bold;
  color: #303133;
}
.rush-badge {
  animation: blink-rush 1.2s infinite;
}
@keyframes blink-rush {
  0%,
  100% {
    opacity: 1;
  }
  50% {
    opacity: 0.6;
  }
}
.order-time {
  font-size: 13px;
  color: #909399;
}
.items-container {
  padding: 8px 0;
  max-height: 280px;
  overflow-y: auto;
}
.item-row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 10px 0;
  border-bottom: 1px dashed #ebeef5;
  font-size: 14px;
}
.item-row:last-child {
  border-bottom: none;
}
.item-main {
  display: flex;
  align-items: center;
  gap: 8px;
  flex: 1;
}
.item-name {
  color: #303133;
  font-weight: 500;
}
.item-qty {
  font-weight: bold;
  color: #e6a23c;
}
.item-subtotal {
  font-size: 12px;
  color: #909399;
}
.item-actions {
  display: flex;
  align-items: center;
  gap: 6px;
}
.dish-tag {
  font-size: 11px;
}
.dish-ops {
  display: flex;
  align-items: center;
}
.card-footer {
  margin-top: 14px;
  padding-top: 14px;
  border-top: 1px solid #f2f6fc;
}
.summary-line {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 14px;
  font-size: 13px;
}
.record-id {
  color: #909399;
  background: #f4f4f5;
  padding: 2px 8px;
  border-radius: 4px;
}
.total-amount .price {
  font-size: 18px;
  color: #f56c6c;
}
.operations-line {
  display: flex;
  justify-content: flex-end;
}
</style>
