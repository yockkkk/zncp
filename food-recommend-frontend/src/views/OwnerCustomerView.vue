<template>
  <div class="customer-page">
    <!-- 顶部标题与统计概览 -->
    <div class="page-header">
      <div class="header-info">
        <h2 class="page-title">顾客档案与消费溯源中心</h2>
        <span class="sub-desc"
          >支持按微信OpenID、手机号、餐桌号和订单号进行 100% 全链路异常溯源</span
        >
      </div>
      <div class="header-actions">
        <el-input
          v-model="keyword"
          placeholder="搜索顾客OpenID / 昵称 / 手机号"
          clearable
          style="width: 280px"
          @clear="fetchCustomers"
          @keyup.enter="fetchCustomers"
        >
          <template #prefix>
            <el-icon><Search /></el-icon>
          </template>
        </el-input>
        <el-button type="primary" :icon="Search" @click="fetchCustomers">查询</el-button>
        <el-button :icon="Refresh" @click="resetSearch">重置</el-button>
        <el-button type="warning" plain :icon="Aim" @click="openQuickTraceDialog"
          >异常订单精准溯源</el-button
        >
      </div>
    </div>

    <!-- 核心指标摘要卡片 -->
    <div class="metrics-grid">
      <el-card shadow="never" class="metric-card">
        <div class="metric-num">{{ customers.length }}</div>
        <div class="metric-label">档案顾客总数</div>
      </el-card>
      <el-card shadow="never" class="metric-card">
        <div class="metric-num blue">{{ totalOrderCount }}</div>
        <div class="metric-label">累计就餐点单批次</div>
      </el-card>
      <el-card shadow="never" class="metric-card">
        <div class="metric-num orange">¥{{ formatPrice(totalSpendAmount) }}</div>
        <div class="metric-label">顾客累计消费金额</div>
      </el-card>
    </div>

    <!-- 顾客列表表格 -->
    <el-card shadow="never" class="table-card">
      <el-table v-loading="loading" :data="customers" stripe row-key="openid" style="width: 100%">
        <el-table-column type="index" label="#" width="60" />
        <el-table-column label="微信OpenID / 标识" min-width="220">
          <template #default="{ row }">
            <span class="openid-code">{{ row.openid }}</span>
            <el-button
              type="primary"
              link
              size="small"
              style="margin-left: 8px"
              @click="copyOpenid(row.openid)"
            >
              复制
            </el-button>
          </template>
        </el-table-column>
        <el-table-column prop="nickname" label="昵称 / 姓名" min-width="120">
          <template #default="{ row }">
            <span class="customer-name">{{ row.nickname || '微信顾客' }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="phone" label="联系手机" min-width="130">
          <template #default="{ row }">{{ row.phone || '-' }}</template>
        </el-table-column>
        <el-table-column prop="orderCount" label="就餐批次" width="100" align="center">
          <template #default="{ row }">
            <el-tag :type="row.orderCount > 0 ? 'success' : 'info'" effect="plain">
              {{ row.orderCount }} 次
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="累计消费" min-width="120" align="right">
          <template #default="{ row }">
            <span class="spend-amount">¥{{ formatPrice(row.totalSpend) }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="lastTableNumber" label="最近就餐桌" width="110" align="center">
          <template #default="{ row }">
            <el-tag v-if="row.lastTableNumber" type="warning" effect="light">
              {{ row.lastTableNumber }}
            </el-tag>
            <span v-else class="text-muted">-</span>
          </template>
        </el-table-column>
        <el-table-column prop="lastVisitTime" label="最近到店时间" min-width="170">
          <template #default="{ row }">
            {{ row.lastVisitTime || row.createTime || '-' }}
          </template>
        </el-table-column>
        <el-table-column label="操作" width="180" fixed="right">
          <template #default="{ row }">
            <el-button size="small" type="primary" plain @click="openOrderDrawer(row)">
              📜 消费明细溯源
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <!-- 消费订单溯源详情抽屉 (Drawer) -->
    <el-drawer
      v-model="drawerVisible"
      :title="`顾客 [${activeCustomer.nickname || '微信顾客'}] 消费记录与异常溯源`"
      size="640px"
      destroy-on-close
    >
      <div v-loading="drawerLoading" class="drawer-content">
        <!-- 顾客概览身份条 -->
        <div class="customer-info-bar">
          <div class="info-row">
            <span class="info-label">微信标识:</span>
            <span class="info-val monospace">{{ activeCustomer.openid }}</span>
          </div>
          <div v-if="activeCustomer.phone" class="info-row">
            <span class="info-label">绑定手机:</span>
            <span class="info-val">{{ activeCustomer.phone }}</span>
          </div>
          <div class="info-stats">
            <span
              >累计就餐: <b>{{ customerOrders.length }}</b> 次</span
            >
            <span style="margin-left: 20px"
              >总消费: <b class="orange">¥{{ formatPrice(activeCustomer.totalSpend) }}</b></span
            >
          </div>
        </div>

        <el-empty v-if="customerOrders.length === 0" description="该顾客暂无有效点单记录" />

        <!-- 历史订单批次时间线 / 卡片列表 -->
        <div v-else class="order-trace-list">
          <div v-for="order in customerOrders" :key="order.orderId" class="order-trace-card">
            <div class="card-top">
              <div class="order-basic-left">
                <el-tag type="warning" effect="dark" size="small" style="font-weight: 700">
                  桌号 {{ order.tableNumber || '未定桌' }}
                </el-tag>
                <span class="party-badge">就餐人数: {{ order.partySize || 1 }}人</span>
                <span class="order-id">单号 #{{ order.orderId }}</span>
                <el-tag
                  v-if="order.sessionStatus === 'COMPLETED' || order.sessionStatus === 'PAID' || order.sessionStatus === 'CANCELLED'"
                  type="info"
                  effect="plain"
                  size="small"
                  style="margin-left: 6px"
                >
                  历史就餐会话
                </el-tag>
                <el-tag
                  v-else-if="order.sessionStatus === 'ACTIVE'"
                  type="primary"
                  effect="plain"
                  size="small"
                  style="margin-left: 6px"
                >
                  当前在桌会话
                </el-tag>
              </div>
              <div class="order-tags-right">
                <el-tag
                  v-if="order.paymentStatus === 'ABNORMAL_CLEARED' || order.hasAbnormalClear"
                  type="danger"
                  effect="dark"
                  size="small"
                >
                  ⚠️ 异常清台挂账
                </el-tag>
                <el-tag
                  v-else-if="order.paymentStatus === 'PAID'"
                  type="success"
                  effect="light"
                  size="small"
                >
                  🟢 已支付
                </el-tag>
                <el-tag
                  v-else-if="order.paymentStatus === 'CANCELLED' || order.status === 'CANCELLED'"
                  type="info"
                  effect="light"
                  size="small"
                >
                  ⚪ 已取消
                </el-tag>
                <el-tag v-else type="warning" effect="light" size="small"> 🟡 待付款 </el-tag>
                <el-tag :type="getStatusType(order.status)" size="small" style="margin-left: 6px">
                  {{ getStatusLabel(order.status) }}
                </el-tag>
              </div>
            </div>

            <div class="session-meta">
              <span class="meta-item"
                >会话ID: <code class="sess-code">{{ order.sessionId }}</code></span
              >
              <span class="meta-item">下单时间: {{ order.createTime }}</span>
            </div>

            <!-- 异常清台审计复盘卡片 -->
            <div
              v-if="order.hasAbnormalClear && order.abnormalClearInfo"
              class="abnormal-clear-box"
            >
              <div class="ac-header">
                <span class="ac-badge">🚨 异常清台复盘记录</span>
                <span class="ac-reason"
                  >原因: <b>{{ order.abnormalClearInfo.reason || '逃单/弃桌' }}</b></span
                >
                <span class="ac-unpaid"
                  >未结损失: ¥{{ formatPrice(order.abnormalClearInfo.unpaidAmount) }}</span
                >
              </div>
              <div class="ac-meta-row">
                <span
                  >责任服务员: <b>{{ order.abnormalClearInfo.waiterName || '系统' }}</b></span
                >
                <span>清台时间: {{ order.abnormalClearInfo.clearTime }}</span>
              </div>
              <div v-if="order.abnormalClearInfo.remark" class="ac-remark-row">
                <b>复盘备注:</b> {{ order.abnormalClearInfo.remark }}
              </div>
            </div>

            <!-- 所点菜品清单 -->
            <div class="dish-table-wrapper">
              <div class="dish-list-header">
                <span>消费菜品清单</span>
                <span class="amount-total"
                  >{{
                    order.paymentStatus === 'PAID'
                      ? '已付金额'
                      : order.paymentStatus === 'ABNORMAL_CLEARED'
                        ? '损失挂账'
                        : '待付金额'
                  }}: ¥{{ formatPrice(order.totalAmount) }}</span
                >
              </div>
              <div class="dish-items">
                <div v-for="(dish, idx) in order.items || []" :key="idx" class="dish-item-row">
                  <span class="item-name">{{ dish.dishName || dish.name }}</span>
                  <span class="item-qty">x{{ dish.quantity }}</span>
                  <span class="item-price">¥{{ formatPrice(dish.price) }}</span>
                  <span class="item-subtotal">¥{{ formatPrice(dish.subtotal) }}</span>
                </div>
              </div>
            </div>

            <!-- 评价与反馈溯源 -->
            <div class="review-trace-section">
              <div class="review-status-bar">
                <span class="review-title">🌟 就餐反馈与菜品评价:</span>
                <el-tag v-if="order.hasReviewed" type="success" size="small" effect="plain">
                  顾客已评价 ({{ order.overallRating || 5 }}星)
                </el-tag>
                <el-tag v-else type="info" size="small" effect="plain"> 未评价 </el-tag>
              </div>

              <div v-if="order.hasReviewed && order.reviewDetail" class="review-detail-box">
                <div class="ratings-line">
                  <span
                    >综合:
                    <b class="star-text">{{
                      '★'.repeat(order.reviewDetail.overallRating || 5)
                    }}</b></span
                  >
                  <span style="margin-left: 16px"
                    >服务:
                    <b class="star-text">{{
                      '★'.repeat(order.reviewDetail.serviceRating || 5)
                    }}</b></span
                  >
                </div>
                <!-- 菜品细粒度评分与口碑标签 -->
                <div
                  v-for="(dr, dIdx) in order.reviewDetail.dishReviews || []"
                  :key="dIdx"
                  class="dish-review-line"
                >
                  <div class="dr-header">
                    <span class="dr-dish-name">{{ dr.dishName }}:</span>
                    <span class="dr-stars">{{ '★'.repeat(dr.rating || 5) }}</span>
                  </div>
                  <div v-if="dr.tags && dr.tags.length > 0" class="dr-tags">
                    <el-tag
                      v-for="(tg, tIdx) in dr.tags"
                      :key="tIdx"
                      size="small"
                      :type="tg.polarity < 0 ? 'danger' : 'success'"
                      effect="light"
                      style="margin-right: 6px; margin-bottom: 4px"
                    >
                      {{ tg.tagName }}
                    </el-tag>
                  </div>
                  <div v-if="dr.content" class="dr-content">“{{ dr.content }}”</div>
                </div>
              </div>
            </div>
          </div>
        </div>
      </div>
    </el-drawer>

    <!-- 异常订单全字段精准溯源对话框 -->
    <el-dialog
      v-model="traceDialogVisible"
      title="异常订单全链路精准溯源追查"
      width="680px"
      destroy-on-close
    >
      <el-form label-width="100px">
        <el-row :gutter="16">
          <el-col :span="12">
            <el-form-item label="订单号">
              <el-input v-model="traceQuery.orderId" placeholder="例如: 1001" clearable />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="餐桌桌号">
              <el-input v-model="traceQuery.tableNumber" placeholder="例如: A01" clearable />
            </el-form-item>
          </el-col>
        </el-row>
        <el-row :gutter="16">
          <el-col :span="12">
            <el-form-item label="就餐会话ID">
              <el-input v-model="traceQuery.sessionId" placeholder="session_..." clearable />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="订单状态">
              <el-select
                v-model="traceQuery.status"
                placeholder="全部状态"
                clearable
                style="width: 100%"
              >
                <el-option label="全部" value="" />
                <el-option label="待接单 (PENDING)" value="PENDING" />
                <el-option label="制作中 (CONFIRMED)" value="CONFIRMED" />
                <el-option label="已上齐 (SERVED)" value="SERVED" />
                <el-option label="已结账 (PAID)" value="PAID" />
                <el-option label="已取消 (CANCELLED)" value="CANCELLED" />
              </el-select>
            </el-form-item>
          </el-col>
        </el-row>
        <div style="text-align: right; margin-bottom: 16px">
          <el-button type="primary" :icon="Search" :loading="traceSearching" @click="doTraceQuery">
            开始溯源排查
          </el-button>
        </div>
      </el-form>

      <div v-loading="traceSearching" class="trace-result-area">
        <el-empty v-if="!traceQueried" description="请输入溯源条件开始追查" />
        <el-empty v-else-if="traceResults.length === 0" description="未检索到匹配的订单" />
        <div v-else class="trace-cards-scroll">
          <div v-for="item in traceResults" :key="item.orderId" class="order-trace-card">
            <div class="card-top">
              <div class="order-basic-left">
                <span class="order-id">单号 #{{ item.orderId }}</span>
                <el-tag type="warning">桌号 {{ item.tableNumber }} ({{ item.partySize }}人)</el-tag>
              </div>
              <div class="order-tags-right">
                <el-tag
                  v-if="item.paymentStatus === 'ABNORMAL_CLEARED' || item.hasAbnormalClear"
                  type="danger"
                  effect="dark"
                  size="small"
                >
                  ⚠️ 异常清台
                </el-tag>
                <el-tag
                  v-else-if="item.paymentStatus === 'PAID'"
                  type="success"
                  effect="light"
                  size="small"
                >
                  🟢 已结账
                </el-tag>
                <el-tag v-else type="info" effect="light" size="small"> 🔵 就餐中 </el-tag>
                <el-tag :type="getStatusType(item.status)" size="small" style="margin-left: 6px">{{
                  getStatusLabel(item.status)
                }}</el-tag>
                <span class="orange" style="font-weight: 700; margin-left: 8px"
                  >¥{{ formatPrice(item.totalAmount) }}</span
                >
              </div>
            </div>
            <div class="session-meta">
              <span
                >会话: <code>{{ item.sessionId }}</code></span
              >
              <span style="margin-left: 12px"
                >OpenID: <code>{{ item.openid }}</code></span
              >
              <span style="margin-left: 12px">时间: {{ item.createTime }}</span>
            </div>

            <!-- 异常清台复盘追溯卡片 -->
            <div v-if="item.hasAbnormalClear && item.abnormalClearInfo" class="abnormal-clear-box">
              <div class="ac-header">
                <span class="ac-badge">🚨 异常清台复盘记录</span>
                <span class="ac-reason"
                  >原因: <b>{{ item.abnormalClearInfo.reason || '逃单/弃桌' }}</b></span
                >
                <span class="ac-unpaid"
                  >未结损失: ¥{{ formatPrice(item.abnormalClearInfo.unpaidAmount) }}</span
                >
              </div>
              <div class="ac-meta-row">
                <span
                  >责任服务员: <b>{{ item.abnormalClearInfo.waiterName || '系统' }}</b></span
                >
                <span>清台时间: {{ item.abnormalClearInfo.clearTime }}</span>
              </div>
              <div v-if="item.abnormalClearInfo.remark" class="ac-remark-row">
                <b>复盘备注:</b> {{ item.abnormalClearInfo.remark }}
              </div>
            </div>
            <div class="dish-items" style="margin-top: 8px">
              <div v-for="(d, di) in item.items || []" :key="di" class="dish-item-row">
                <span>{{ d.dishName }}</span>
                <span>x{{ d.quantity }}</span>
                <span>¥{{ formatPrice(d.subtotal) }}</span>
              </div>
            </div>
            <div v-if="item.hasReviewed" class="review-status-bar" style="margin-top: 8px">
              <el-tag type="success" size="small">顾客已评 {{ item.overallRating || 5 }}星</el-tag>
            </div>
          </div>
        </div>
      </div>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, computed, onMounted, onActivated } from 'vue'
import { ElMessage } from 'element-plus'
import { Search, Refresh, Aim } from '@element-plus/icons-vue'
import api from '../api'

const loading = ref(false)
const keyword = ref('')
const customers = ref([])

// 抽屉详情
const drawerVisible = ref(false)
const drawerLoading = ref(false)
const activeCustomer = ref({})
const customerOrders = ref([])

// 异常精准溯源弹窗
const traceDialogVisible = ref(false)
const traceSearching = ref(false)
const traceQueried = ref(false)
const traceQuery = ref({
  orderId: '',
  tableNumber: '',
  sessionId: '',
  status: ''
})
const traceResults = ref([])

// 计算属性
const totalOrderCount = computed(() => {
  return customers.value.reduce((sum, c) => sum + (c.orderCount || 0), 0)
})

const totalSpendAmount = computed(() => {
  return customers.value.reduce((sum, c) => sum + Number(c.totalSpend || 0), 0)
})

async function fetchCustomers() {
  loading.value = true
  try {
    const params = {}
    if (keyword.value.trim()) params.keyword = keyword.value.trim()
    const res = await api.get('/owner/customers', { params })
    customers.value = res.data || []
  } catch (err) {
    ElMessage.error('加载顾客列表失败')
  } finally {
    loading.value = false
  }
}

function resetSearch() {
  keyword.value = ''
  fetchCustomers()
}

async function openOrderDrawer(row) {
  activeCustomer.value = row
  drawerVisible.value = true
  drawerLoading.value = true
  try {
    const res = await api.get(`/owner/customers/${encodeURIComponent(row.openid)}/orders`)
    customerOrders.value = res.data || []
  } catch (err) {
    ElMessage.error('加载顾客订单历史失败')
  } finally {
    drawerLoading.value = false
  }
}

function openQuickTraceDialog() {
  traceDialogVisible.value = true
  traceQueried.value = false
  traceResults.value = []
}

async function doTraceQuery() {
  traceSearching.value = true
  traceQueried.value = true
  try {
    const params = {}
    if (traceQuery.value.orderId) params.orderId = traceQuery.value.orderId.trim()
    if (traceQuery.value.tableNumber) params.tableNumber = traceQuery.value.tableNumber.trim()
    if (traceQuery.value.sessionId) params.sessionId = traceQuery.value.sessionId.trim()
    if (traceQuery.value.status) params.status = traceQuery.value.status.trim()
    const res = await api.get('/owner/customers/orders/trace', { params })
    traceResults.value = res.data || []
  } catch (err) {
    ElMessage.error('订单溯源查询失败')
  } finally {
    traceSearching.value = false
  }
}

function copyOpenid(openid) {
  if (!openid) return
  if (navigator && navigator.clipboard) {
    navigator.clipboard.writeText(openid)
    ElMessage.success('已复制OpenID到剪贴板')
  } else {
    ElMessage.info(openid)
  }
}

function formatPrice(val) {
  if (val === undefined || val === null) return '0.00'
  return parseFloat(val).toFixed(2)
}

function getStatusType(status) {
  switch (status) {
    case 'PENDING':
      return 'warning'
    case 'CONFIRMED':
      return 'primary'
    case 'SERVED':
      return 'info'
    case 'PAID':
    case 'COMPLETED':
      return 'success'
    case 'CANCELLED':
      return 'danger'
    default:
      return 'info'
  }
}

function getStatusLabel(status) {
  switch (status) {
    case 'PENDING':
      return '待接单'
    case 'CONFIRMED':
      return '制作中'
    case 'SERVED':
      return '已上齐'
    case 'PAID':
      return '已结账'
    case 'COMPLETED':
      return '已完成'
    case 'CANCELLED':
      return '已取消'
    default:
      return status || '已下单'
  }
}

onMounted(fetchCustomers)
onActivated(fetchCustomers)
</script>

<style scoped>
.customer-page {
  width: 100%;
}
.page-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 20px;
  flex-wrap: wrap;
  gap: 16px;
}
.page-title {
  font-size: 20px;
  font-weight: 600;
  margin: 0;
  color: #1e293b;
}
.sub-desc {
  font-size: 13px;
  color: #64748b;
  margin-top: 4px;
  display: block;
}
.header-actions {
  display: flex;
  gap: 10px;
  align-items: center;
}
.metrics-grid {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 16px;
  margin-bottom: 20px;
}
.metric-card {
  text-align: center;
  border-radius: 8px;
  border: 1px solid #ebeef5;
}
.metric-num {
  font-size: 24px;
  font-weight: 700;
  color: #1e293b;
}
.metric-num.blue {
  color: #409eff;
}
.metric-num.orange {
  color: #e6a23c;
}
.metric-label {
  font-size: 13px;
  color: #909399;
  margin-top: 4px;
}
.openid-code {
  font-family: monospace;
  font-size: 12px;
  color: #475569;
  background: #f1f5f9;
  padding: 2px 6px;
  border-radius: 4px;
}
.customer-name {
  font-weight: 600;
  color: #334155;
}
.spend-amount {
  font-weight: 700;
  color: #e6a23c;
}
.text-muted {
  color: #94a3b8;
}

/* 抽屉样式 */
.drawer-content {
  padding: 0 8px;
}
.customer-info-bar {
  background: #f8fafc;
  padding: 14px;
  border-radius: 8px;
  margin-bottom: 16px;
  font-size: 13px;
}
.info-row {
  margin-bottom: 6px;
}
.info-label {
  color: #64748b;
  width: 70px;
  display: inline-block;
}
.info-val.monospace {
  font-family: monospace;
  font-size: 12px;
}
.info-stats {
  margin-top: 8px;
  border-top: 1px dashed #e2e8f0;
  padding-top: 8px;
}
.orange {
  color: #e6a23c;
}

/* 订单卡片 */
.order-trace-list {
  display: flex;
  flex-direction: column;
  gap: 16px;
}
.order-trace-card {
  border: 1px solid #e2e8f0;
  border-radius: 8px;
  padding: 14px;
  background: #ffffff;
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.03);
}
.card-top {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 8px;
}
.order-basic-left {
  display: flex;
  align-items: center;
  gap: 8px;
}
.party-badge {
  font-size: 12px;
  color: #475569;
  background: #f1f5f9;
  padding: 2px 8px;
  border-radius: 12px;
}
.order-id {
  font-size: 12px;
  color: #94a3b8;
}
.session-meta {
  font-size: 11px;
  color: #94a3b8;
  margin-bottom: 10px;
}
.sess-code {
  color: #64748b;
  background: #f8fafc;
  padding: 1px 4px;
}
.dish-table-wrapper {
  background: #f8fafc;
  border-radius: 6px;
  padding: 10px;
  margin-bottom: 10px;
}
.dish-list-header {
  display: flex;
  justify-content: space-between;
  font-size: 12px;
  font-weight: 600;
  color: #475569;
  margin-bottom: 8px;
  border-bottom: 1px solid #e2e8f0;
  padding-bottom: 4px;
}
.amount-total {
  color: #e6a23c;
}
.dish-item-row {
  display: flex;
  font-size: 12px;
  color: #334155;
  padding: 4px 0;
  justify-content: space-between;
}
.item-name {
  flex: 2;
}
.item-qty {
  flex: 1;
  text-align: center;
  color: #64748b;
}
.item-price {
  flex: 1;
  text-align: right;
  color: #94a3b8;
}
.item-subtotal {
  flex: 1;
  text-align: right;
  font-weight: 600;
}

.review-trace-section {
  border-top: 1px dashed #e2e8f0;
  padding-top: 8px;
  margin-top: 8px;
}
.review-status-bar {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12px;
  color: #475569;
}
.review-detail-box {
  background: #fffdf5;
  border: 1px solid #fef08a;
  border-radius: 6px;
  padding: 10px;
  margin-top: 8px;
  font-size: 12px;
}
.star-text {
  color: #f59e0b;
}
.dish-review-line {
  margin-top: 8px;
  border-top: 1px dotted #fef08a;
  padding-top: 6px;
}
.dr-header {
  display: flex;
  gap: 8px;
  font-weight: 600;
}
.dr-stars {
  color: #f59e0b;
}
.dr-content {
  font-style: italic;
  color: #64748b;
  margin-top: 4px;
}
.trace-cards-scroll {
  max-height: 480px;
  overflow-y: auto;
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.order-tags-right {
  display: flex;
  align-items: center;
  gap: 4px;
}
.abnormal-clear-box {
  background: #fef2f2;
  border: 1px solid #fecaca;
  border-radius: 6px;
  padding: 10px;
  margin-bottom: 10px;
  font-size: 12px;
}
.ac-header {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 6px;
}
.ac-badge {
  font-weight: 700;
  color: #dc2626;
}
.ac-reason {
  color: #7f1d1d;
}
.ac-unpaid {
  color: #ef4444;
  font-weight: 700;
  margin-left: auto;
}
.ac-meta-row {
  display: flex;
  gap: 16px;
  color: #991b1b;
  margin-bottom: 4px;
}
.ac-remark-row {
  color: #b91c1c;
  background: rgba(254, 226, 226, 0.6);
  padding: 4px 8px;
  border-radius: 4px;
  margin-top: 4px;
}
</style>
