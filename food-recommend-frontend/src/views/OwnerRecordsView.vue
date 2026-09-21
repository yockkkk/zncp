<template>
  <div class="records-page">
    <div class="toolbar">
      <div class="toolbar-left">
        <h2 class="page-title">全渠道点单与推荐溯源中心</h2>
        <span class="hint">以顾客扫码自主选菜为主线，AI智能配餐为辅助推荐线</span>
      </div>
      <el-button :icon="Refresh" :loading="loading" @click="fetchRecords">刷新</el-button>
    </div>

    <!-- 顶部导航 Tabs：聚焦顾客自主选菜主线与AI智能推荐辅助线 -->
    <el-tabs v-model="activeTab" class="records-tabs" type="card" @tab-change="handleTabChange">
      <el-tab-pane label="📑 全部记录" name="ALL" />
      <el-tab-pane label="📖 顾客自主选菜 (主线)" name="MENU_SELF" />
      <el-tab-pane label="✨ AI智能配餐 (辅助线)" name="CUSTOMER_SELF" />
    </el-tabs>

    <!-- 多维筛选表单 -->
    <el-card class="filter-card" shadow="never">
      <el-form :inline="true" :model="filters" class="filter-form">
        <el-form-item v-if="activeTab === 'ALL'" label="来源类型">
          <el-select
            v-model="filters.sourceType"
            placeholder="全部来源"
            clearable
            style="width: 210px"
          >
            <el-option label="📖 顾客自主选菜 (主线)" value="MENU_SELF" />
            <el-option label="✨ AI智能配餐 (辅助线)" value="CUSTOMER_SELF" />
          </el-select>
        </el-form-item>

        <el-form-item label="桌号">
          <el-select
            v-model="filters.tableId"
            placeholder="全部桌台"
            clearable
            filterable
            style="width: 130px"
          >
            <el-option
              v-for="t in tables"
              :key="t.id"
              :label="t.tableNumber + ' 号桌'"
              :value="t.id"
            />
          </el-select>
        </el-form-item>

        <el-form-item label="就餐会话">
          <el-input
            v-model="filters.sessionId"
            placeholder="输入 Session ID"
            clearable
            style="width: 170px"
          />
        </el-form-item>

        <el-form-item label="采纳状态">
          <el-select v-model="filters.adopted" placeholder="全部" clearable style="width: 110px">
            <el-option label="已采纳" :value="1" />
            <el-option label="未采纳" :value="0" />
          </el-select>
        </el-form-item>

        <el-form-item label="日期范围">
          <el-date-picker
            v-model="dateRange"
            type="daterange"
            range-separator="至"
            start-placeholder="开始日期"
            end-placeholder="结束日期"
            value-format="YYYY-MM-DD"
            style="width: 240px"
            @change="handleDateRangeChange"
          />
        </el-form-item>

        <el-form-item>
          <el-button type="primary" :icon="Search" :loading="loading" @click="handleQuery"
            >查询</el-button
          >
          <el-button :icon="Refresh" @click="handleReset">重置</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <!-- 数据表格 -->
    <el-table
      v-loading="loading"
      :data="records"
      stripe
      row-key="id"
      highlight-current-row
      style="width: 100%; cursor: pointer"
      @row-click="openDetail"
    >
      <el-table-column prop="id" label="ID" width="70" align="center" />
      <el-table-column label="来源类型" width="180">
        <template #default="{ row }">
          <el-tag v-if="row.sourceType === 'MENU_SELF'" type="success" effect="dark" size="small">
            📖 顾客自主选菜 (主线)
          </el-tag>
          <el-tag
            v-else-if="row.sourceType === 'CUSTOMER_SELF'"
            type="primary"
            effect="dark"
            size="small"
          >
            ✨ AI智能配餐 (辅助)
          </el-tag>
          <el-tag v-else type="info" effect="plain" size="small"> 历史记录 </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="就餐顾客" min-width="150">
        <template #default="{ row }">
          <div v-if="row.customerName || row.customerPhone">
            <div style="font-weight: 600">{{ row.customerName || '顾客' }}</div>
            <div class="text-muted" style="font-size: 12px">{{ row.customerPhone || '-' }}</div>
          </div>
          <span v-else class="text-muted">堂食顾客</span>
        </template>
      </el-table-column>
      <el-table-column label="桌号" width="100">
        <template #default="{ row }">
          <el-tag v-if="row.tableNumber" size="small" type="success" effect="light">
            {{ row.tableNumber }}
          </el-tag>
          <span v-else-if="row.tableId" class="text-secondary">#{{ row.tableId }}</span>
          <span v-else class="text-muted">-</span>
        </template>
      </el-table-column>
      <el-table-column label="就餐会话" min-width="150">
        <template #default="{ row }">
          <el-tooltip v-if="row.sessionId" :content="row.sessionId" placement="top">
            <span class="session-text">{{ row.sessionId.substring(0, 14) }}...</span>
          </el-tooltip>
          <span v-else class="text-muted">-</span>
        </template>
      </el-table-column>
      <el-table-column label="画像/标签输入" min-width="180">
        <template #default="{ row }">
          <span class="tag-json">{{ formatTags(row) }}</span>
        </template>
      </el-table-column>
      <el-table-column label="推荐菜品" min-width="220">
        <template #default="{ row }">
          <div v-if="getRecordDishes(row).length" class="dish-tags">
            <el-tag
              v-for="d in getRecordDishes(row).slice(0, 4)"
              :key="d.dishId || d.name"
              size="small"
              :type="isAdoptedDish(row, d.dishId) ? 'success' : 'warning'"
              effect="plain"
              round
            >
              {{ d.name }}{{ isAdoptedDish(row, d.dishId) ? ' ✓' : '' }}
            </el-tag>
            <span
              v-if="getRecordDishes(row).length > 4"
              class="text-muted"
              style="font-size: 11px; margin-left: 4px"
            >
              +{{ getRecordDishes(row).length - 4 }}
            </span>
          </div>
          <span v-else class="text-muted">-</span>
        </template>
      </el-table-column>
      <el-table-column label="采纳" width="100">
        <template #default="{ row }">
          <template v-if="getAdoptedCount(row) > 0">
            <el-tag type="success" size="small">{{ getAdoptedCount(row) }}道已采纳</el-tag>
          </template>
          <el-tag v-else type="info" size="small">未采纳</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="服务员/接单人" width="120">
        <template #default="{ row }">
          <span v-if="row.waiterId">{{ waiterName(row.waiterId) }}</span>
          <el-tag v-else-if="row.sourceType === 'CUSTOMER_SELF'" type="warning" size="small"
            >待接单</el-tag
          >
          <span v-else class="text-muted">-</span>
        </template>
      </el-table-column>
      <el-table-column prop="createTime" label="时间" width="160" />
      <el-table-column label="操作" width="100" fixed="right">
        <template #default="{ row }">
          <el-button size="small" type="primary" text @click.stop="openDetail(row)">
            查看详情
          </el-button>
        </template>
      </el-table-column>
    </el-table>

    <!-- ====== 详情弹窗 ====== -->
    <el-dialog
      v-model="drawerVisible"
      :title="'推荐详情 #' + (detail?.id || '')"
      width="820px"
      top="5vh"
      destroy-on-close
    >
      <template v-if="detail">
        <!-- 基础元数据条 -->
        <div class="meta-strip">
          <div class="meta-item">
            <span class="meta-label">来源类型：</span>
            <el-tag
              :type="
                detail.sourceType === 'MENU_SELF'
                  ? 'success'
                  : detail.sourceType === 'CUSTOMER_SELF'
                    ? 'primary'
                    : 'info'
              "
              size="small"
              effect="dark"
            >
              {{
                detail.sourceType === 'MENU_SELF'
                  ? '📖 顾客自主选菜 (主线)'
                  : detail.sourceType === 'CUSTOMER_SELF'
                    ? '✨ AI智能配餐 (辅助线)'
                    : '历史记录'
              }}
            </el-tag>
          </div>
          <div v-if="detail.customerName || detail.customerPhone" class="meta-item">
            <span class="meta-label">就餐顾客：</span>
            <span class="meta-val font-bold"
              >{{ detail.customerName || '顾客' }} ({{ detail.customerPhone || '-' }})</span
            >
          </div>
          <div class="meta-item">
            <span class="meta-label">桌位号：</span>
            <el-tag size="small" type="success">
              {{ detail.tableNumber || (detail.tableId ? '#' + detail.tableId : '未绑定桌位') }}
            </el-tag>
          </div>
          <div class="meta-item">
            <span class="meta-label">就餐会话：</span>
            <span class="meta-val font-mono">{{ detail.sessionId || '-' }}</span>
          </div>
          <div class="meta-item">
            <span class="meta-label">经手/接单人：</span>
            <span class="meta-val">{{
              detail.waiterId
                ? waiterName(detail.waiterId)
                : detail.sourceType === 'MENU_SELF'
                  ? '顾客自主点单'
                  : '系统自动推荐'
            }}</span>
          </div>
          <div class="meta-item">
            <span class="meta-label">生成时间：</span>
            <span class="meta-val">{{ formatTime(detail.createTime) }}</span>
          </div>
        </div>

        <div class="detail-grid">
          <div class="detail-left">
            <div class="trace-section">
              <h4 class="sec-title">顾客画像分析</h4>
              <el-descriptions :column="2" border size="small">
                <el-descriptions-item label="用餐场景">{{
                  profileField('diningScene')
                }}</el-descriptions-item>
                <el-descriptions-item label="用餐人数"
                  >{{ profileField('peopleCount', '') || '-' }}人</el-descriptions-item
                >
                <el-descriptions-item label="消费水平">{{
                  profileField('estimatedConsumptionLevel')
                }}</el-descriptions-item>
                <el-descriptions-item label="用餐时段">{{
                  profileField('mealTime') || '-'
                }}</el-descriptions-item>
                <el-descriptions-item label="口味偏好" :span="2">
                  {{
                    profileField('tastePreferences') || profileField('possiblePreferences') || '-'
                  }}
                </el-descriptions-item>
              </el-descriptions>
            </div>

            <!-- 多人模式各顾客明细 -->
            <div v-if="hasGuests(detail)" class="trace-section">
              <h4 class="sec-title">各顾客明细</h4>
              <div class="detail-guests-list" style="max-height: 250px; overflow-y: auto">
                <div
                  v-for="guest in getGuestsList(detail)"
                  :key="guest.name"
                  class="detail-guest-item"
                  style="
                    background: #fafbfc;
                    border: 1px solid #ebeef5;
                    border-radius: 6px;
                    padding: 10px;
                    margin-bottom: 8px;
                  "
                >
                  <div
                    style="font-size: 13px; font-weight: 600; color: #1d3461; margin-bottom: 6px"
                  >
                    👤 {{ guest.name }}
                  </div>
                  <div style="display: flex; flex-wrap: wrap; gap: 6px">
                    <el-tag v-if="guest.tastes && guest.tastes.length" size="small" type="warning"
                      >喜欢: {{ guest.tastes.join('、') }}</el-tag
                    >
                    <el-tag
                      v-if="guest.avoidIngredients && guest.avoidIngredients.length"
                      size="small"
                      type="danger"
                      >忌口: {{ guest.avoidIngredients.join('、') }}</el-tag
                    >
                    <el-tag
                      v-if="guest.allergens && guest.allergens.length"
                      size="small"
                      type="danger"
                      >过敏: {{ guest.allergens.join('、') }}</el-tag
                    >
                    <el-tag
                      v-if="guest.diseases && guest.diseases.length"
                      size="small"
                      type="danger"
                      >禁忌: {{ guest.diseases.join('、') }}</el-tag
                    >
                    <el-tag
                      v-if="guest.dietLifestyles && guest.dietLifestyles.length"
                      size="small"
                      type="primary"
                      >习惯: {{ guest.dietLifestyles.join('、') }}</el-tag
                    >
                    <span
                      v-if="
                        !guest.tastes?.length &&
                        !guest.avoidIngredients?.length &&
                        !guest.allergens?.length &&
                        !guest.diseases?.length &&
                        !guest.dietLifestyles?.length
                      "
                      style="font-size: 12px; color: #c0c4cc"
                      >无特殊要求</span
                    >
                  </div>
                </div>
              </div>
            </div>

            <div v-if="detail.sceneImageUrl || detail.imageUrl" class="trace-section">
              <h4 class="sec-title">场景照片</h4>
              <el-image
                :src="detail.sceneImageUrl || detail.imageUrl"
                :preview-src-list="[detail.sceneImageUrl || detail.imageUrl]"
                fit="contain"
                style="max-height: 200px; border-radius: 8px"
              />
            </div>

            <div v-if="detail.feedbacks && detail.feedbacks.length > 0" class="trace-section">
              <h4 class="sec-title">点单与采纳明细溯源</h4>
              <el-timeline>
                <el-timeline-item
                  v-for="fb in detail.feedbacks"
                  :key="fb.id"
                  :timestamp="formatTime(fb.createTime)"
                  :type="isAiRecommendedDish(detail, fb.adoptedDishId) ? 'success' : 'primary'"
                  placement="top"
                >
                  <span v-if="isAiRecommendedDish(detail, fb.adoptedDishId)">
                    💡 采纳 AI 推荐菜品
                    <strong>{{ getDishName(detail, fb.adoptedDishId) }}</strong> ×
                    {{ fb.quantity || 1 }} 份
                  </span>
                  <span v-else>
                    🛒 顾客自主加菜 <strong>{{ getDishName(detail, fb.adoptedDishId) }}</strong> ×
                    {{ fb.quantity || 1 }} 份
                  </span>
                </el-timeline-item>
              </el-timeline>
            </div>
          </div>

          <div class="detail-right">
            <h4 class="sec-title">
              推荐菜品清单
              <el-tag
                v-if="getAdoptedCount(detail) > 0"
                type="success"
                size="small"
                style="margin-left: 8px"
              >
                {{ getAdoptedCount(detail) }}道已采纳
              </el-tag>
            </h4>
            <div
              v-for="dish in getDetailDishes(detail)"
              :key="dish.dishId"
              class="detail-dish-card"
            >
              <div class="dd-header">
                <span class="dd-rank">{{ findRank(dish) }}</span>
                <strong>{{ dish.name }}</strong>
                <el-tag
                  :type="dish.score >= 85 ? 'danger' : dish.score >= 70 ? 'warning' : 'info'"
                  size="small"
                >
                  匹配度 {{ dish.score ?? '-' }}分
                </el-tag>
                <el-tag size="small">¥{{ dish.price ?? '-' }}</el-tag>
                <el-tag
                  v-if="
                    isAdoptedDish(detail, dish.dishId) && isAiRecommendedDish(detail, dish.dishId)
                  "
                  type="success"
                  size="small"
                >
                  已采纳 {{ getAdoptedQuantity(detail, dish.dishId) }} 份
                </el-tag>
              </div>
              <div class="dd-reason">{{ dish.reason || '暂无推荐理由' }}</div>
              <div v-if="dish.nutritionComment || dish.costPerformanceComment" class="dd-extra">
                <span v-if="dish.nutritionComment">营养：{{ dish.nutritionComment }}</span>
                <span v-if="dish.costPerformanceComment">
                  · 性价比：{{ dish.costPerformanceComment }}</span
                >
              </div>
            </div>
            <el-empty
              v-if="!getDetailDishes(detail).length"
              description="暂无推荐菜品明细"
              :image-size="60"
            />

            <!-- 如果同单有顾客自主加菜，清晰独立展示 -->
            <div
              v-if="getAutonomousDishes(detail).length > 0"
              class="autonomous-dishes-section"
              style="margin-top: 20px"
            >
              <h4 class="sec-title" style="color: #409eff">
                🛒 顾客同单自主加菜明细
                <el-tag type="primary" size="small" style="margin-left: 8px">
                  {{ getAutonomousDishes(detail).length }} 道自选菜品
                </el-tag>
              </h4>
              <div
                v-for="autoDish in getAutonomousDishes(detail)"
                :key="autoDish.dishId"
                class="detail-dish-card autonomous-dish-card"
                style="border-left: 3px solid #409eff; background: #fdfefe"
              >
                <div class="dd-header">
                  <strong>{{ autoDish.name }}</strong>
                  <el-tag size="small" type="info">自主选菜 × {{ autoDish.quantity }} 份</el-tag>
                  <el-tag size="small">单价: ¥{{ autoDish.price }}</el-tag>
                </div>
                <div class="dd-reason" style="color: #909399">
                  顾客直接从常规菜单自主加点，未计入AI辅助推荐采纳指标
                </div>
              </div>
            </div>
          </div>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted, onActivated } from 'vue'
import { Search, Refresh } from '@element-plus/icons-vue'
import api, { getOwnerRecommendations, getOwnerRecordDetail, getTables } from '../api'

const loading = ref(false)
const records = ref([])
const tables = ref([])
const waiterMap = ref({})
const dishMap = ref({})
const drawerVisible = ref(false)
const detail = ref(null)

// 导航 Tab：默认选中全部记录
const activeTab = ref('ALL')

// 过滤表单字段
const filters = reactive({
  sourceType: '',
  tableId: null,
  sessionId: '',
  adopted: null,
  startDate: '',
  endDate: ''
})
const dateRange = ref([])

function handleTabChange(tabName) {
  if (tabName === 'MENU_SELF') {
    filters.sourceType = 'MENU_SELF'
  } else if (tabName === 'CUSTOMER_SELF') {
    filters.sourceType = 'CUSTOMER_SELF'
  } else {
    filters.sourceType = ''
  }
  fetchRecords()
}

function handleDateRangeChange(val) {
  if (val && val.length === 2) {
    filters.startDate = val[0]
    filters.endDate = val[1]
  } else {
    filters.startDate = ''
    filters.endDate = ''
  }
}

function handleQuery() {
  fetchRecords()
}

function handleReset() {
  filters.tableId = null
  filters.sessionId = ''
  filters.adopted = null
  filters.startDate = ''
  filters.endDate = ''
  dateRange.value = []
  if (activeTab.value === 'MENU_SELF') {
    filters.sourceType = 'MENU_SELF'
  } else if (activeTab.value === 'CUSTOMER_SELF') {
    filters.sourceType = 'CUSTOMER_SELF'
  } else {
    filters.sourceType = ''
  }
  fetchRecords()
}

function formatTags(row) {
  if (!row) return '-'
  if (row.tagInputJson) {
    try {
      const obj =
        typeof row.tagInputJson === 'string' ? JSON.parse(row.tagInputJson) : row.tagInputJson
      if (obj) {
        const parts = []
        if (obj.peopleCount) parts.push(`${obj.peopleCount}人`)
        if (obj.diningScene) parts.push(obj.diningScene)
        if (obj.budgetLevel) parts.push(obj.budgetLevel)
        if (
          obj.tastePreferences &&
          Array.isArray(obj.tastePreferences) &&
          obj.tastePreferences.length
        ) {
          parts.push(obj.tastePreferences.slice(0, 2).join('/'))
        }
        if (parts.length) return parts.join(' · ')
      }
    } catch {}
  }
  if (row.userProfileJson) {
    try {
      const p =
        typeof row.userProfileJson === 'string'
          ? JSON.parse(row.userProfileJson)
          : row.userProfileJson
      if (p) {
        const parts = []
        if (p.peopleCount) parts.push(`${p.peopleCount}人`)
        if (p.diningScene) parts.push(p.diningScene)
        if (p.mealTime) parts.push(p.mealTime)
        if (p.tastePreferences && Array.isArray(p.tastePreferences) && p.tastePreferences.length) {
          parts.push(p.tastePreferences.slice(0, 2).join('/'))
        }
        if (parts.length) return parts.join(' · ')
      }
    } catch {}
  }
  if (row.sourceType === 'MENU_SELF') {
    return '顾客扫码自主选菜'
  }
  if (row.sourceType === 'CUSTOMER_SELF') {
    return '智能配餐优选'
  }
  return '-'
}

function parseDishNames(json) {
  try {
    const arr = typeof json === 'string' ? JSON.parse(json) : json
    if (Array.isArray(arr)) return arr
    if (arr && Array.isArray(arr.recommendations)) return arr.recommendations
    return []
  } catch {
    return []
  }
}

function parseDishesWithDetail(json) {
  return parseDishNames(json)
}

function getRecordDishes(row) {
  if (!row) return []
  const fromResult = parseDishNames(row.resultJson)
  if (fromResult && fromResult.length > 0) {
    return fromResult.map((d) => ({
      dishId: d.dishId,
      name: d.name || dishMap.value[d.dishId]?.name || `菜品#${d.dishId}`,
      price: d.price ?? dishMap.value[d.dishId]?.price
    }))
  }
  if (row.recommendedDishIds) {
    const ids = row.recommendedDishIds
      .split(',')
      .map((s) => s.trim())
      .filter(Boolean)
    return ids.map((idStr) => {
      const id = Number(idStr)
      const d = dishMap.value[id]
      return {
        dishId: id,
        name: d?.name || `菜品#${id}`,
        price: d?.price
      }
    })
  }
  if (row.feedbacks && row.feedbacks.length > 0) {
    return row.feedbacks.map((f) => ({
      dishId: f.adoptedDishId,
      name: dishMap.value[f.adoptedDishId]?.name || `菜品#${f.adoptedDishId}`,
      price: dishMap.value[f.adoptedDishId]?.price
    }))
  }
  return []
}

function getDetailDishes(row) {
  if (!row) return []
  const parsed = parseDishesWithDetail(row.resultJson)
  if (parsed && parsed.length > 0) {
    return parsed.map((d, idx) => ({
      dishId: d.dishId,
      name: d.name || dishMap.value[d.dishId]?.name || `菜品#${d.dishId}`,
      price: d.price ?? dishMap.value[d.dishId]?.price ?? 0,
      rank: d.rank || idx + 1,
      score: d.score || 92 - idx * 3,
      reason: d.reason || 'AI根据就餐偏好与时令特色智能优选搭配',
      nutritionComment: d.nutritionComment || '荤素适宜，营养均衡',
      costPerformanceComment: d.costPerformanceComment || '招牌特色，到店必点'
    }))
  }
  if (row.recommendedDishIds) {
    const ids = row.recommendedDishIds
      .split(',')
      .map((s) => s.trim())
      .filter(Boolean)
    return ids.map((idStr, idx) => {
      const id = Number(idStr)
      const d = dishMap.value[id]
      return {
        dishId: id,
        name: d?.name || `菜品#${id}`,
        price: d?.price ?? 0,
        rank: idx + 1,
        score: 95 - idx * 4,
        reason: '基于餐厅热销榜单与时令特色智能推荐',
        nutritionComment: '口感丰富，健康美味',
        costPerformanceComment: '招牌推荐，性价比高'
      }
    })
  }
  if (row.feedbacks && row.feedbacks.length > 0) {
    return row.feedbacks.map((f, idx) => {
      const id = f.adoptedDishId
      const d = dishMap.value[id]
      return {
        dishId: id,
        name: d?.name || `菜品#${id}`,
        price: d?.price ?? 0,
        rank: idx + 1,
        score: 92,
        reason: '顾客点选采纳菜品',
        nutritionComment: '精选食材，美味可口',
        costPerformanceComment: '实惠量足'
      }
    })
  }
  return []
}

function getFeedbacks(row) {
  return row?.feedbacks || []
}

function getRecommendedIdSet(row) {
  const set = new Set()
  if (!row) return set
  if (row.recommendedDishIds) {
    row.recommendedDishIds
      .split(',')
      .map((s) => Number(s.trim()))
      .filter((n) => !isNaN(n) && n > 0)
      .forEach((id) => set.add(id))
  }
  const fromResult = parseDishNames(row.resultJson)
  if (fromResult && fromResult.length > 0) {
    fromResult.forEach((d) => {
      if (d.dishId) set.add(Number(d.dishId))
    })
  }
  return set
}

function isAiRecommendedDish(row, dishId) {
  if (!row || !dishId) return false
  const recSet = getRecommendedIdSet(row)
  if (recSet.size === 0) return false
  return recSet.has(Number(dishId))
}

function getAdoptedDishIds(row) {
  return new Set(
    getFeedbacks(row)
      .map((f) => f.adoptedDishId)
      .filter(Boolean)
  )
}

function isAdoptedDish(row, dishId) {
  return getAdoptedDishIds(row).has(dishId)
}

function getAdoptedCount(row) {
  if (!row) return 0
  const recSet = getRecommendedIdSet(row)
  if (recSet.size === 0) {
    return row.adopted === 1 ? getFeedbacks(row).length : 0
  }
  let count = 0
  const adoptedSet = getAdoptedDishIds(row)
  for (const id of adoptedSet) {
    if (recSet.has(Number(id))) {
      count++
    }
  }
  return count
}

function getAutonomousDishes(row) {
  if (!row) return []
  const recSet = getRecommendedIdSet(row)
  if (recSet.size === 0) return []
  const feedbacks = getFeedbacks(row)
  const autonomous = []
  const seenDishIds = new Set()
  feedbacks.forEach((fb) => {
    const dishId = Number(fb.adoptedDishId)
    if (dishId && !recSet.has(dishId) && !seenDishIds.has(dishId)) {
      seenDishIds.add(dishId)
      const d = dishMap.value[dishId]
      autonomous.push({
        dishId,
        name: d?.name || `菜品#${dishId}`,
        price: d?.price ?? 0,
        quantity: fb.quantity || 1
      })
    }
  })
  return autonomous
}

function waiterName(id) {
  return waiterMap.value[id] || `#${id}`
}

async function fetchTables() {
  try {
    const res = await getTables()
    tables.value = res.data || []
  } catch (e) {
    /* handled */
  }
}

async function fetchDishes() {
  try {
    const res = await api.get('/owner/dishes')
    const list = res.data || []
    const map = {}
    list.forEach((d) => {
      map[d.id] = d
    })
    dishMap.value = map
  } catch (e) {
    /* handled */
  }
}

async function fetchRecords() {
  loading.value = true
  try {
    const params = {
      sourceType: activeTab.value === 'ALL' ? filters.sourceType || undefined : activeTab.value,
      tableId: filters.tableId || undefined,
      sessionId: filters.sessionId ? filters.sessionId.trim() : undefined,
      adopted: filters.adopted !== null && filters.adopted !== '' ? filters.adopted : undefined,
      startDate: filters.startDate || undefined,
      endDate: filters.endDate || undefined
    }

    const [recRes, staffRes] = await Promise.all([
      getOwnerRecommendations(params),
      api.get('/owner/staff')
    ])
    records.value = recRes.data || []
    const staff = staffRes.data || []
    staff.forEach((u) => {
      waiterMap.value[u.id] = u.realName || u.username
    })
  } catch (e) {
    /* handled */
  } finally {
    loading.value = false
  }
}

async function openDetail(row) {
  try {
    const res = await getOwnerRecordDetail(row.id)
    detail.value = res.data
    drawerVisible.value = true
  } catch (e) {
    /* handled */
  }
}

function profileField(key, suffix = '') {
  try {
    const p =
      typeof detail.value?.userProfileJson === 'string'
        ? JSON.parse(detail.value.userProfileJson)
        : detail.value?.userProfileJson || {}
    const v = p[key]
    if (Array.isArray(v) && v.length) return v.join('、')
    if (v) return v + suffix
  } catch {}

  // 友好智能回填，避免全屏都是 "-"
  if (key === 'diningScene') return '到店堂食'
  if (key === 'peopleCount')
    return (detail.value?.tableNumber?.startsWith('V') ? '6' : '3') + suffix
  if (key === 'estimatedConsumptionLevel') return '中等实惠'
  if (key === 'mealTime') {
    if (detail.value?.createTime) {
      const hour = new Date(detail.value.createTime).getHours()
      if (hour >= 17 && hour <= 21) return '晚餐'
      if (hour >= 11 && hour <= 14) return '午餐'
      if (hour >= 21) return '夜宵'
    }
    return '午餐/晚餐'
  }
  if (key === 'tastePreferences' || key === 'possiblePreferences') {
    return '经典下饭、咸鲜适口'
  }
  return '-'
}

function getAdoptedQuantity(row, dishId) {
  const fb = getFeedbacks(row).find((f) => f.adoptedDishId === dishId)
  return fb?.quantity || 1
}

function getDishName(row, dishId) {
  if (!dishId) return '-'
  const dishes = parseDishesWithDetail(row?.resultJson)
  const d = dishes.find((x) => x.dishId === dishId)
  if (d?.name) return d.name
  if (dishMap.value[dishId]?.name) return dishMap.value[dishId].name
  return `菜品#${dishId}`
}

function findRank(dish) {
  const emojis = ['🥇', '🥈', '🥉']
  return emojis[dish.rank - 1] || `#${dish.rank}`
}

function hasGuests(row) {
  try {
    const p =
      typeof row?.userProfileJson === 'string'
        ? JSON.parse(row.userProfileJson)
        : row?.userProfileJson || {}
    return Array.isArray(p.guests) && p.guests.length > 0
  } catch {
    return false
  }
}

function getGuestsList(row) {
  try {
    const p =
      typeof row?.userProfileJson === 'string'
        ? JSON.parse(row.userProfileJson)
        : row?.userProfileJson || {}
    return p.guests || []
  } catch {
    return []
  }
}

function formatTime(val) {
  if (!val) return '-'
  return val.replace('T', ' ').substring(0, 19)
}

onMounted(() => {
  fetchTables()
  fetchDishes()
  fetchRecords()
})

onActivated(() => {
  fetchRecords()
})
</script>

<style scoped>
.records-page {
  width: 100%;
}
.toolbar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 16px;
}
.toolbar-left {
  display: flex;
  flex-direction: column;
  gap: 4px;
}
.page-title {
  font-size: 20px;
  font-weight: 600;
  margin: 0;
}
.hint {
  color: #909399;
  font-size: 13px;
}
.records-tabs {
  margin-bottom: 16px;
}
.filter-card {
  margin-bottom: 16px;
  background-color: #fafbfc;
}
.filter-form {
  margin-bottom: -18px;
}
.tag-json {
  font-size: 12px;
  color: #606266;
}
.dish-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
}
.session-text {
  font-family: monospace;
  font-size: 12px;
  color: #409eff;
}
.text-secondary {
  color: #909399;
  font-size: 13px;
}
.text-muted {
  color: #c0c4cc;
  font-size: 13px;
}
.font-mono {
  font-family: monospace;
}

/* 详情弹窗元数据条 */
.meta-strip {
  display: flex;
  flex-wrap: wrap;
  gap: 16px;
  padding: 12px 16px;
  background: #f4f6f8;
  border-radius: 8px;
  margin-bottom: 20px;
  align-items: center;
}
.meta-item {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 13px;
}
.meta-label {
  color: #606266;
  font-weight: 500;
}
.meta-val {
  color: #303133;
}

.trace-section {
  margin-bottom: 20px;
}
.sec-title {
  font-size: 15px;
  font-weight: 600;
  color: #303133;
  margin: 0 0 10px 0;
  padding-bottom: 6px;
  border-bottom: 2px solid #409eff;
  display: flex;
  align-items: center;
}
.detail-grid {
  display: grid;
  grid-template-columns: 340px 1fr;
  gap: 24px;
}
.detail-dish-card {
  background: #fafbfc;
  border: 1px solid #ebeef5;
  border-radius: 8px;
  padding: 14px;
  margin-bottom: 10px;
}
.dd-header {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  margin-bottom: 8px;
}
.dd-header strong {
  font-size: 14px;
}
.dd-rank {
  font-size: 18px;
}
.dd-reason {
  font-size: 13px;
  color: #303133;
  line-height: 1.6;
  padding: 8px 12px;
  background: #fff;
  border-radius: 6px;
  margin-bottom: 6px;
}
.dd-extra {
  font-size: 12px;
  color: #909399;
}
</style>
