<template>
  <div class="dashboard-page">
    <div class="dashboard-header">
      <div class="header-left">
        <h2 class="page-title">数据看板</h2>
        <span class="sub-desc">实时监控全店营业流水、在桌待付、跑单损耗及员工表现</span>
      </div>
      <div class="header-actions">
        <span v-if="lastRefreshTime" class="refresh-time-text">
          数据最后更新于: {{ lastRefreshTime }}
        </span>
        <el-button type="primary" :icon="Refresh" :loading="loading" @click="fetchData">
          刷新数据
        </el-button>
      </div>
    </div>

    <!-- 概览卡片 -->
    <div class="stat-cards">
      <el-card shadow="never" class="stat-card revenue-card">
        <div class="stat-num orange">¥{{ formatPrice(data.totalRevenue) }}</div>
        <div class="stat-label">总销售额 (全部订单流水)</div>
        <div class="stat-sub">含已结到账、在桌待结与异常损耗</div>
      </el-card>
      <el-card shadow="never" class="stat-card">
        <div class="stat-num green">
          ¥{{
            formatPrice(
              data.actualPaidRevenue !== undefined && data.actualPaidRevenue !== null
                ? data.actualPaidRevenue
                : data.totalRevenue - data.abnormalLossAmount
            )
          }}
        </div>
        <div class="stat-label">实收营业额 (已结到账)</div>
        <div class="stat-sub">顾客微信支付完成买单</div>
      </el-card>
      <el-card shadow="never" class="stat-card">
        <div class="stat-num blue">¥{{ formatPrice(data.unpaidActiveRevenue || 0) }}</div>
        <div class="stat-label">在桌待付 (就餐中待结)</div>
        <div class="stat-sub">已下单正在就餐中</div>
      </el-card>
      <el-card shadow="never" class="stat-card">
        <div class="stat-num">{{ data.totalRecommendations || 0 }}</div>
        <div class="stat-label">总推荐次数</div>
        <div class="stat-sub">AI智能配餐辅助</div>
      </el-card>
      <el-card shadow="never" class="stat-card">
        <div class="stat-num blue">{{ data.adoptionRate || 0 }}%</div>
        <div class="stat-label">采纳率</div>
        <div class="stat-sub">推荐菜品点选转化</div>
      </el-card>
      <el-card shadow="never" class="stat-card">
        <div class="stat-num">{{ data.totalDishes || 0 }}</div>
        <div class="stat-label">菜品总数</div>
        <div class="stat-sub">在售全量菜品库</div>
      </el-card>
      <el-card shadow="never" class="stat-card">
        <div class="stat-num blue">{{ data.activeWaiters || 0 }}</div>
        <div class="stat-label">在岗服务员</div>
        <div class="stat-sub">负责接单与上菜</div>
      </el-card>
    </div>

    <!-- 异常清台与跑单损失监控 -->
    <el-card shadow="never" class="section-card loss-monitor-card" style="margin-bottom: 20px">
      <template #header>
        <div class="card-header-flex">
          <span class="header-title">⚠️ 异常清台与跑单损耗监控</span>
          <el-button type="primary" link @click="$router.push('/owner/tables')">
            查看餐桌复盘明细 &rarr;
          </el-button>
        </div>
      </template>
      <div class="loss-grid">
        <div class="loss-item">
          <div class="loss-label">未付损失总额 (逃单/损耗)</div>
          <div class="loss-val danger">¥{{ formatPrice(data.abnormalLossAmount) }}</div>
        </div>
        <div class="loss-item">
          <div class="loss-label">实收营业额 (正常结账到账)</div>
          <div class="loss-val green">
            ¥{{
              formatPrice(
                data.actualPaidRevenue !== undefined && data.actualPaidRevenue !== null
                  ? data.actualPaidRevenue
                  : data.totalRevenue - data.abnormalLossAmount
              )
            }}
          </div>
        </div>
        <div class="loss-item">
          <div class="loss-label">在桌待付营业额 (就餐中)</div>
          <div class="loss-val blue">¥{{ formatPrice(data.unpaidActiveRevenue || 0) }}</div>
        </div>
        <div class="loss-item">
          <div class="loss-label">异常清台总频次</div>
          <div class="loss-val">{{ data.abnormalClearCount || 0 }} 次</div>
        </div>
        <div class="loss-item">
          <div class="loss-label">经营损耗率 (损失/总销售额)</div>
          <div class="loss-val warning">{{ (data.lossRate || 0).toFixed(2) }}%</div>
        </div>
        <div class="loss-item reason-item" style="grid-column: 1 / -1">
          <div class="loss-label">主要异常原因归因</div>
          <div class="reason-pills">
            <el-tag
              v-for="(cnt, reason) in data.abnormalReasonStats || {}"
              :key="reason"
              type="danger"
              effect="light"
              style="margin: 2px 6px 2px 0"
            >
              {{ reason }}: {{ cnt }}次
            </el-tag>
            <span
              v-if="!data.abnormalReasonStats || Object.keys(data.abnormalReasonStats).length === 0"
              class="text-muted"
            >
              暂无异常清台记录
            </span>
          </div>
        </div>
      </div>
    </el-card>

    <!-- 热门菜品 -->
    <el-card shadow="never" class="section-card">
      <template #header>🔥 热门菜品 Top 10</template>
      <el-table v-loading="loading" :data="data.topDishes || []" stripe>
        <el-table-column label="排名" width="60">
          <template #default="{ $index }">{{ $index + 1 }}</template>
        </el-table-column>
        <el-table-column prop="dishName" label="菜品" min-width="140" />
        <el-table-column prop="recommendCount" label="推荐次数" width="100" />
        <el-table-column prop="adoptedCount" label="被采纳" width="100" />
      </el-table>
    </el-card>

    <!-- 服务员表现 -->
    <el-card shadow="never" class="section-card" style="margin-top: 16px">
      <template #header>👥 服务员表现</template>
      <el-table v-loading="loading" :data="data.waiterStats || []" stripe>
        <el-table-column prop="waiterName" label="姓名" min-width="120" />
        <el-table-column prop="totalRecs" label="总推荐" width="100" />
        <el-table-column prop="adoptedCount" label="被采纳" width="100" />
        <el-table-column label="采纳率" width="100">
          <template #default="{ row }">{{ row.adoptionRate || 0 }}%</template>
        </el-table-column>
        <el-table-column label="累计营业额" width="150" align="right">
          <template #default="{ row }">
            <span class="revenue-cell">¥{{ formatPrice(row.revenue) }}</span>
          </template>
        </el-table-column>
      </el-table>
    </el-card>
  </div>
</template>

<script setup>
import { ref, onMounted, onActivated, onDeactivated, onUnmounted } from 'vue'
import { Refresh } from '@element-plus/icons-vue'
import api from '../api'

const loading = ref(false)
const data = ref({})
const lastRefreshTime = ref('')
let pollTimer = null

async function fetchData() {
  loading.value = true
  try {
    const res = await api.get('/owner/analytics/overview')
    data.value = res.data || {}
    const now = new Date()
    const hh = String(now.getHours()).padStart(2, '0')
    const mm = String(now.getMinutes()).padStart(2, '0')
    const ss = String(now.getSeconds()).padStart(2, '0')
    lastRefreshTime.value = `${hh}:${mm}:${ss}`
  } catch (e) {
    // handled by interceptor
  } finally {
    loading.value = false
  }
}

function startPolling() {
  if (!pollTimer) {
    pollTimer = setInterval(() => {
      if (document.visibilityState !== 'hidden') {
        fetchData()
      }
    }, 15000)
  }
}

function stopPolling() {
  if (pollTimer) {
    clearInterval(pollTimer)
    pollTimer = null
  }
}

function formatPrice(val) {
  if (val === undefined || val === null) return '0.00'
  return parseFloat(val).toFixed(2)
}

onMounted(() => {
  fetchData()
  startPolling()
})

onActivated(() => {
  fetchData()
  startPolling()
})

onDeactivated(stopPolling)
onUnmounted(stopPolling)
</script>

<style scoped>
.dashboard-page {
  width: 100%;
}
.dashboard-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 20px;
  flex-wrap: wrap;
  gap: 12px;
}
.header-left {
  display: flex;
  flex-direction: column;
}
.page-title {
  font-size: 20px;
  margin-bottom: 4px;
  font-weight: 600;
  color: #303133;
}
.sub-desc {
  font-size: 13px;
  color: #909399;
}
.header-actions {
  display: flex;
  align-items: center;
  gap: 12px;
}
.refresh-time-text {
  font-size: 13px;
  color: #909399;
}
.stat-cards {
  display: grid;
  grid-template-columns: repeat(6, 1fr);
  gap: 16px;
  margin-bottom: 24px;
}
@media (max-width: 1280px) {
  .stat-cards {
    grid-template-columns: repeat(3, 1fr);
  }
}
@media (max-width: 1024px) {
  .stat-cards {
    grid-template-columns: repeat(3, 1fr);
  }
}
@media (max-width: 768px) {
  .stat-cards {
    grid-template-columns: 1fr;
  }
}
.stat-card {
  text-align: center;
  border-radius: 10px;
  border: 1px solid #ebeef5;
}
.revenue-card {
  background: linear-gradient(135deg, #fffaf3 0%, #fff6e5 100%);
  border: 1px solid #ffe8cc !important;
}
.stat-num {
  font-size: 24px;
  font-weight: 700;
  color: #303133;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  line-height: 48px;
}
.stat-num.green {
  color: #67c23a;
}
.stat-num.blue {
  color: #409eff;
}
.stat-num.orange {
  color: #e6a23c;
}
.stat-label {
  font-size: 13px;
  color: #909399;
  margin-top: 4px;
}
.section-card {
  margin-bottom: 0;
  border-radius: 10px;
}
.revenue-cell {
  font-weight: 600;
  color: #e6a23c;
}
.loss-monitor-card {
  border: 1px solid #fde2e2 !important;
  background: #fffafa;
}
.card-header-flex {
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.header-title {
  font-weight: 600;
  color: #f56c6c;
}
.loss-grid {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 16px;
}
@media (max-width: 1024px) {
  .loss-grid {
    grid-template-columns: repeat(2, 1fr);
  }
}
@media (max-width: 640px) {
  .loss-grid {
    grid-template-columns: 1fr;
  }
}
.loss-item {
  background: #ffffff;
  padding: 14px 16px;
  border-radius: 8px;
  border: 1px solid #fcd3d3;
}
.loss-label {
  font-size: 13px;
  color: #909399;
  margin-bottom: 6px;
}
.loss-val {
  font-size: 22px;
  font-weight: 700;
  color: #303133;
}
.loss-val.danger {
  color: #f56c6c;
}
.loss-val.warning {
  color: #e6a23c;
}
.stat-sub {
  font-size: 11px;
  color: #909399;
  margin-top: 4px;
}
.stat-num.green {
  color: #67c23a;
}
.loss-val.green {
  color: #67c23a;
}
.reason-item {
  display: flex;
  flex-direction: column;
}
.reason-pills {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  min-height: 28px;
}
.text-muted {
  font-size: 12px;
  color: #c0c4cc;
}
</style>
