<template>
  <div class="waiter-orders-page">
    <div class="header-actions">
      <div class="title-group">
        <h2>🛎️ 点单中心</h2>
        <span class="sub-title">实时接收各桌顾客在手机端选择并通知的菜品点单</span>
      </div>
      <div class="action-buttons">
        <el-button :loading="loading" icon="Refresh" @click="fetchOrders">刷新点单</el-button>
      </div>
    </div>

    <!-- 状态过滤 Tab -->
    <el-radio-group
      v-model="currentStatus"
      class="status-filters"
      size="large"
      @change="filterOrders"
    >
      <el-radio-button label="ALL">全部 ({{ orders.length }})</el-radio-button>
      <el-radio-button label="PENDING">待备菜 ({{ pendingCount }})</el-radio-button>
      <el-radio-button label="CONFIRMED">制作中 ({{ confirmedCount }})</el-radio-button>
      <el-radio-button label="SERVED">就餐中 ({{ servedCount }})</el-radio-button>
      <el-radio-button label="COMPLETED">已完成 ({{ completedCount }})</el-radio-button>
      <el-radio-button label="CANCELLED">已取消 ({{ cancelledCount }})</el-radio-button>
    </el-radio-group>

    <!-- 点单卡片列表 -->
    <div v-loading="loading" class="orders-grid">
      <el-empty v-if="filteredOrders.length === 0" description="暂无该状态下的点单记录" />

      <el-card
        v-for="order in filteredOrders"
        :key="order.id"
        class="order-card"
        :class="{ 'card-pending': order.status === 'PENDING' }"
        shadow="hover"
      >
        <template #header>
          <div class="card-header">
            <div class="table-info">
              <span class="table-badge">{{ order.tableNumber || '#' + order.tableId }} 桌</span>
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
            <span class="item-name">{{ item.name }}</span>
            <span class="item-meta">
              <span v-if="item.price" class="item-price">¥{{ item.price }}</span>
              <span class="item-qty">× {{ item.quantity }}</span>
              <span v-if="item.price" class="item-subtotal"
                >¥{{ (item.price * item.quantity).toFixed(2) }}</span
              >
            </span>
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
import { ref, computed, onMounted } from 'vue'
import { getWaiterOrders, updateWaiterOrderStatus } from '../api'
import { ElMessage, ElMessageBox } from 'element-plus'

const loading = ref(false)
const orders = ref([])
const currentStatus = ref('ALL')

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
.status-filters {
  margin-bottom: 20px;
}
.orders-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(360px, 1fr));
  gap: 20px;
}
.order-card {
  border-radius: 12px;
  transition: all 0.2s ease;
}
.order-card.card-pending {
  border-left: 4px solid #e6a23c;
}
.card-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
}
.table-badge {
  font-size: 18px;
  font-weight: bold;
  color: #303133;
  margin-right: 12px;
}
.order-time {
  font-size: 13px;
  color: #909399;
}
.items-container {
  padding: 10px 0;
  max-height: 240px;
  overflow-y: auto;
}
.item-row {
  display: flex;
  justify-content: space-between;
  padding: 8px 0;
  border-bottom: 1px dashed #ebeef5;
  font-size: 14px;
}
.item-row:last-child {
  border-bottom: none;
}
.item-name {
  color: #303133;
  font-weight: 500;
}
.item-meta {
  display: flex;
  gap: 12px;
  color: #606266;
}
.item-qty {
  font-weight: bold;
  color: #e6a23c;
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
