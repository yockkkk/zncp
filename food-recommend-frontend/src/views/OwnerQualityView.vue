<template>
  <div class="quality-page">
    <div class="page-header">
      <div class="header-info">
        <h2 class="page-title">菜品品质与自进化口碑看板</h2>
        <span class="sub-desc"
          >顾客真实就餐评价驱动菜品标签动态自进化，智能识别风味漂移与后厨品质告警</span
        >
      </div>
      <div class="header-actions">
        <el-button :icon="Refresh" @click="fetchQualityData">刷新看板</el-button>
      </div>
    </div>

    <!-- 顶层指标卡片 -->
    <div class="metrics-grid">
      <el-card shadow="never" class="metric-card">
        <div class="metric-num green">{{ (overview.positiveRate || 0).toFixed(1) }}%</div>
        <div class="metric-label">全店综合好评率</div>
        <div class="metric-sub">基于顾客评价星级统计</div>
      </el-card>
      <el-card shadow="never" class="metric-card">
        <div class="metric-num orange">{{ (overview.averageRating || 0).toFixed(1) }} ★</div>
        <div class="metric-label">菜品平均星级</div>
        <div class="metric-sub">5星制顾客打分</div>
      </el-card>
      <el-card shadow="never" class="metric-card">
        <div class="metric-num blue">{{ overview.totalReviews || 0 }}</div>
        <div class="metric-label">累计真实评价条数</div>
        <div class="metric-sub">真实落库参与标签演化</div>
      </el-card>
      <el-card shadow="never" class="metric-card">
        <div class="metric-num" :class="overview.unresolvedAnomalyCount > 0 ? 'red' : 'green'">
          {{ overview.unresolvedAnomalyCount || 0 }}
        </div>
        <div class="metric-label">待处理品质告警</div>
        <div class="metric-sub">负向飙升/评分骤降待办</div>
      </el-card>
    </div>

    <!-- 后厨品质异常预警与改良建议 (当存在告警时优先置顶呈现) -->
    <el-card
      v-if="overview.recentAnomalies && overview.recentAnomalies.length > 0"
      shadow="never"
      class="anomaly-alert-card"
    >
      <template #header>
        <div class="card-header-flex">
          <span class="header-title danger-text"
            >⚠️ 后厨菜品品质异常预警与改良建议 ({{ overview.recentAnomalies.length }})</span
          >
          <el-tag type="danger" effect="dark" size="small">需后厨与老板排查</el-tag>
        </div>
      </template>
      <div class="anomalies-list">
        <div v-for="alert in overview.recentAnomalies" :key="alert.id" class="anomaly-item">
          <div class="ai-header">
            <el-tag
              :type="
                alert.severity === 'CRITICAL' || alert.severity === 'HIGH' ? 'danger' : 'warning'
              "
              size="small"
            >
              {{ alert.severity }}
            </el-tag>
            <span class="anomaly-dish-name">{{ alert.dishName || '菜品#' + alert.dishId }}</span>
            <el-tag size="small" type="info">{{ getAnomalyTypeLabel(alert.anomalyType) }}</el-tag>
            <span class="anomaly-time">{{ alert.createTime }}</span>
          </div>
          <div class="ai-body">
            <div class="trigger-reason">
              <span class="reason-label">异常原因:</span>
              <span class="reason-text">{{ alert.triggerReason }}</span>
            </div>
            <div v-if="alert.chefRecommendation" class="chef-advice">
              <span class="advice-label">👨‍🍳 主厨改良建议:</span>
              <span class="advice-text">{{ alert.chefRecommendation }}</span>
            </div>
          </div>
          <div class="ai-actions">
            <el-button size="small" type="success" plain @click="resolveAnomaly(alert)">
              ✓ 标记已解决 (后厨已调优)
            </el-button>
            <el-button
              size="small"
              type="primary"
              link
              @click="openEvolutionDrawer(alert.dishId, alert.dishName)"
            >
              查看自进化画像 &rarr;
            </el-button>
          </div>
        </div>
      </div>
    </el-card>

    <!-- 菜品好评榜与差评预警榜单 -->
    <el-row :gutter="16" style="margin-top: 16px">
      <!-- 好评榜单 Top 10 -->
      <el-col :xs="24" :lg="12">
        <el-card shadow="never" class="table-card">
          <template #header>
            <div class="card-header-flex">
              <span class="header-title">🏆 招牌好评菜品 Top 10</span>
              <span class="header-sub">高评分与正向自进化标签</span>
            </div>
          </template>
          <el-table :data="overview.topDishes || []" stripe style="width: 100%">
            <el-table-column type="index" label="#" width="50" />
            <el-table-column prop="dishName" label="菜品名称" min-width="120">
              <template #default="{ row }">
                <span class="dish-name-cell" @click="openEvolutionDrawer(row.dishId, row.dishName)">
                  {{ row.dishName }}
                </span>
              </template>
            </el-table-column>
            <el-table-column prop="averageRating" label="评分" width="90">
              <template #default="{ row }">
                <span class="star-rating">{{ row.averageRating }} ★</span>
              </template>
            </el-table-column>
            <el-table-column prop="reviewCount" label="评价数" width="80" align="center" />
            <el-table-column label="热门自进化标签" min-width="160">
              <template #default="{ row }">
                <el-tag
                  v-for="(t, ti) in row.topTags || []"
                  :key="ti"
                  size="small"
                  type="success"
                  effect="light"
                  style="margin-right: 4px; margin-bottom: 2px"
                >
                  {{ t }}
                </el-tag>
              </template>
            </el-table-column>
          </el-table>
        </el-card>
      </el-col>

      <!-- 差评预警与待改良榜单 -->
      <el-col :xs="24" :lg="12">
        <el-card shadow="never" class="table-card">
          <template #header>
            <div class="card-header-flex">
              <span class="header-title warning-text">🚨 差评预警与口味改良榜</span>
              <span class="header-sub">评分偏低或收到口感负评</span>
            </div>
          </template>
          <el-empty
            v-if="!overview.warningDishes || overview.warningDishes.length === 0"
            description="全店暂无差评预警菜品，品质良好"
          />
          <el-table v-else :data="overview.warningDishes" stripe style="width: 100%">
            <el-table-column type="index" label="#" width="50" />
            <el-table-column prop="dishName" label="菜品名称" min-width="120">
              <template #default="{ row }">
                <span class="dish-name-cell" @click="openEvolutionDrawer(row.dishId, row.dishName)">
                  {{ row.dishName }}
                </span>
              </template>
            </el-table-column>
            <el-table-column prop="averageRating" label="评分" width="90">
              <template #default="{ row }">
                <span class="star-rating red">{{ row.averageRating }} ★</span>
              </template>
            </el-table-column>
            <el-table-column prop="reviewCount" label="评价数" width="80" align="center" />
            <el-table-column label="负评/待调优标签" min-width="160">
              <template #default="{ row }">
                <el-tag
                  v-for="(t, ti) in row.topTags || []"
                  :key="ti"
                  size="small"
                  type="danger"
                  effect="light"
                  style="margin-right: 4px; margin-bottom: 2px"
                >
                  {{ t }}
                </el-tag>
              </template>
            </el-table-column>
          </el-table>
        </el-card>
      </el-col>
    </el-row>

    <!-- 最新顾客就餐评价与口碑标签动态流 -->
    <el-card shadow="never" class="table-card" style="margin-top: 16px">
      <template #header>
        <div class="card-header-flex">
          <span class="header-title">💬 最新顾客就餐评价与风味标签流水</span>
          <span class="header-sub">每一条评价都在实时重塑菜品画像与 AI 推荐权重</span>
        </div>
      </template>
      <el-empty
        v-if="!overview.recentReviews || overview.recentReviews.length === 0"
        description="暂无顾客提交评价"
      />
      <div v-else class="reviews-stream">
        <div v-for="r in overview.recentReviews" :key="r.reviewId" class="review-stream-item">
          <div class="rsi-top">
            <span class="rsi-dish">{{ r.dishName }}</span>
            <span class="rsi-stars">{{ '★'.repeat(r.rating || 5) }}</span>
            <span class="rsi-time">{{ r.createTime }}</span>
          </div>
          <div v-if="r.tags && r.tags.length > 0" class="rsi-tags">
            <el-tag
              v-for="(tag, ti) in r.tags"
              :key="ti"
              size="small"
              type="info"
              effect="plain"
              style="margin-right: 6px"
            >
              {{ tag }}
            </el-tag>
          </div>
          <div v-if="r.content" class="rsi-content">“{{ r.content }}”</div>
        </div>
      </div>
    </el-card>

    <!-- 菜品动态风味画像抽屉 (Evolution Drawer) -->
    <el-drawer
      v-model="drawerVisible"
      :title="`[${activeDishName}] 动态风味自进化画像`"
      size="560px"
      destroy-on-close
    >
      <div v-loading="drawerLoading" class="evolution-drawer-content">
        <div v-if="evolutionData" class="evo-details">
          <!-- 基础状态卡片 -->
          <div class="evo-stat-row">
            <div class="evo-stat-item">
              <span class="esi-label">演化阶段:</span>
              <el-tag
                :type="
                  evolutionData.stage === 'ACTIVE' || evolutionData.status === 'ACTIVE'
                    ? 'success'
                    : 'warning'
                "
              >
                {{
                  evolutionData.stage === 'ACTIVE' || evolutionData.status === 'ACTIVE'
                    ? '自进化活跃 (已跨越冷启动)'
                    : '样本积累中 (冷启动保护)'
                }}
              </el-tag>
            </div>
            <div class="evo-stat-item">
              <span class="esi-label">累计评价数:</span>
              <b>{{ evolutionData.totalReviews || 0 }}</b> 篇
            </div>
            <div class="evo-stat-item">
              <span class="esi-label">当前标签数:</span>
              <b>{{ (evolutionData.evolvedTags || evolutionData.tags || []).length }}</b> 个
            </div>
          </div>

          <!-- 动态演化标签权重列表 -->
          <div class="evo-section-title">✨ 动态演化标签与时间衰减权重</div>
          <el-empty
            v-if="
              (!evolutionData.evolvedTags || evolutionData.evolvedTags.length === 0) &&
              (!evolutionData.tags || evolutionData.tags.length === 0)
            "
            description="该菜品暂未沉淀动态演化标签"
          />
          <div v-else class="evo-tags-list">
            <div
              v-for="(tag, idx) in evolutionData.evolvedTags || evolutionData.tags || []"
              :key="idx"
              class="evo-tag-row"
            >
              <div class="etr-left">
                <el-tag :type="tag.polarity < 0 ? 'danger' : 'success'" effect="light" size="small">
                  {{ tag.tagName }}
                </el-tag>
                <span class="etr-category">{{ tag.category }}</span>
              </div>
              <div class="etr-right">
                <div class="weight-bar-bg">
                  <div
                    class="weight-bar-fill"
                    :style="{
                      width:
                        Math.min(
                          100,
                          ((tag.weight != null ? tag.weight : tag.decayedWeight) || 0) * 50
                        ) + '%'
                    }"
                    :class="tag.polarity < 0 ? 'bg-danger' : 'bg-success'"
                  ></div>
                </div>
                <span class="weight-text"
                  >权重:
                  {{
                    Number((tag.weight != null ? tag.weight : tag.decayedWeight) || 0).toFixed(2)
                  }}</span
                >
              </div>
            </div>
          </div>
        </div>
      </div>
    </el-drawer>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Refresh } from '@element-plus/icons-vue'
import api from '../api'

const overview = ref({})
const drawerVisible = ref(false)
const drawerLoading = ref(false)
const activeDishName = ref('')
const evolutionData = ref(null)

async function fetchQualityData() {
  try {
    const res = await api.get('/owner/dishes/quality-overview')
    overview.value = res.data || {}
  } catch (err) {
    ElMessage.error('加载菜品品质看板数据失败')
  }
}

async function openEvolutionDrawer(dishId, dishName) {
  if (!dishId) return
  activeDishName.value = dishName || `菜品#${dishId}`
  drawerVisible.value = true
  drawerLoading.value = true
  evolutionData.value = null

  try {
    const res = await api.get(`/owner/dishes/${dishId}/evolution`)
    const data = res.data || {}
    data.stage = data.stage || data.status
    data.evolvedTags = (data.evolvedTags || data.tags || []).map((t) => ({
      ...t,
      weight: t.weight != null ? t.weight : t.decayedWeight != null ? t.decayedWeight : 0
    }))
    evolutionData.value = data
  } catch (err) {
    ElMessage.error('加载菜品自进化画像失败')
  } finally {
    drawerLoading.value = false
  }
}

async function resolveAnomaly(alert) {
  try {
    const { value: notes } = await ElMessageBox.prompt(
      `请输入针对【${alert.dishName}】的后厨改良记录（例如已调整盐量、改进火候）：`,
      '标记品质告警已解决',
      {
        confirmButtonText: '确认已优化',
        cancelButtonText: '取消',
        inputPlaceholder: '后厨改良说明（选填）'
      }
    )

    await api.put(`/owner/dishes/anomalies/${alert.id}/resolve`, { notes: notes || '后厨已调整' })
    ElMessage.success('品质告警已标记解决！')
    fetchQualityData()
  } catch (e) {
    // cancelled
  }
}

function getAnomalyTypeLabel(type) {
  switch (type) {
    case 'NEGATIVE_SURGE':
      return '负向评价飙升'
    case 'RATING_PLUNGE':
      return '评分骤降'
    case 'TASTE_DRIFT':
      return '口味偏离基准'
    default:
      return type || '品质异常'
  }
}

onMounted(fetchQualityData)
</script>

<style scoped>
.quality-page {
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
.metrics-grid {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 16px;
  margin-bottom: 20px;
}
@media (max-width: 1024px) {
  .metrics-grid {
    grid-template-columns: repeat(2, 1fr);
  }
}
@media (max-width: 640px) {
  .metrics-grid {
    grid-template-columns: 1fr;
  }
}
.metric-card {
  text-align: center;
  border-radius: 8px;
  border: 1px solid #ebeef5;
}
.metric-num {
  font-size: 26px;
  font-weight: 700;
}
.metric-num.green {
  color: #67c23a;
}
.metric-num.orange {
  color: #e6a23c;
}
.metric-num.blue {
  color: #409eff;
}
.metric-num.red {
  color: #f56c6c;
}
.metric-label {
  font-size: 13px;
  color: #334155;
  margin-top: 4px;
  font-weight: 600;
}
.metric-sub {
  font-size: 11px;
  color: #94a3b8;
  margin-top: 2px;
}

/* 异常告警卡片 */
.anomaly-alert-card {
  border-left: 4px solid #f56c6c;
  background: #fffafa;
  margin-bottom: 20px;
}
.danger-text {
  color: #dc2626;
  font-weight: 700;
}
.anomalies-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.anomaly-item {
  background: #ffffff;
  border: 1px solid #fee2e2;
  border-radius: 8px;
  padding: 12px 16px;
}
.ai-header {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 8px;
}
.anomaly-dish-name {
  font-weight: 700;
  color: #1e293b;
  font-size: 14px;
}
.anomaly-time {
  margin-left: auto;
  font-size: 12px;
  color: #94a3b8;
}
.ai-body {
  font-size: 13px;
  color: #475569;
  line-height: 1.6;
  margin-bottom: 10px;
}
.reason-label,
.advice-label {
  font-weight: 600;
  margin-right: 6px;
}
.advice-text {
  color: #d97706;
  font-weight: 500;
}
.ai-actions {
  display: flex;
  align-items: center;
  gap: 12px;
  border-top: 1px dashed #fee2e2;
  padding-top: 8px;
}

.card-header-flex {
  display: flex;
  justify-content: space-between;
  align-items: center;
}
.header-title {
  font-weight: 600;
  color: #1e293b;
}
.header-sub {
  font-size: 12px;
  color: #94a3b8;
}
.warning-text {
  color: #d97706;
}

.dish-name-cell {
  font-weight: 600;
  color: #409eff;
  cursor: pointer;
}
.dish-name-cell:hover {
  text-decoration: underline;
}
.star-rating {
  font-weight: 700;
  color: #f59e0b;
}
.star-rating.red {
  color: #ef4444;
}

/* 最新评价动态流 */
.reviews-stream {
  display: flex;
  flex-direction: column;
  gap: 12px;
  max-height: 380px;
  overflow-y: auto;
}
.review-stream-item {
  border-bottom: 1px dashed #e2e8f0;
  padding-bottom: 10px;
}
.rsi-top {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 6px;
}
.rsi-dish {
  font-weight: 600;
  color: #1e293b;
  font-size: 13px;
}
.rsi-stars {
  color: #f59e0b;
  font-size: 13px;
}
.rsi-time {
  margin-left: auto;
  font-size: 12px;
  color: #94a3b8;
}
.rsi-content {
  font-size: 12px;
  color: #64748b;
  font-style: italic;
  margin-top: 4px;
}

/* 自进化画像抽屉 */
.evolution-drawer-content {
  padding: 0 8px;
}
.evo-stat-row {
  display: flex;
  flex-direction: column;
  gap: 8px;
  background: #f8fafc;
  padding: 12px;
  border-radius: 8px;
  margin-bottom: 16px;
  font-size: 13px;
}
.evo-section-title {
  font-weight: 600;
  font-size: 14px;
  margin-bottom: 12px;
  color: #1e293b;
}
.evo-tags-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.evo-tag-row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 8px;
  background: #f8fafc;
  border-radius: 6px;
}
.etr-left {
  display: flex;
  align-items: center;
  gap: 8px;
}
.etr-category {
  font-size: 11px;
  color: #94a3b8;
}
.etr-right {
  display: flex;
  align-items: center;
  gap: 8px;
}
.weight-bar-bg {
  width: 80px;
  height: 6px;
  background: #e2e8f0;
  border-radius: 3px;
  overflow: hidden;
}
.weight-bar-fill {
  height: 100%;
}
.bg-success {
  background: #10b981;
}
.bg-danger {
  background: #ef4444;
}
.weight-text {
  font-size: 12px;
  color: #64748b;
  font-family: monospace;
}
</style>
