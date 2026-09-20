<template>
  <div class="dish-page">
    <div class="toolbar">
      <div class="toolbar-left">
        <el-input
          v-model="search"
          placeholder="搜索菜品..."
          clearable
          style="width: 240px"
          :prefix-icon="Search"
        />
        <el-select v-model="filterCategory" placeholder="分类筛选" clearable style="width: 140px">
          <el-option v-for="c in categories" :key="c" :label="c" :value="c" />
        </el-select>
      </div>
      <div class="toolbar-right">
        <el-button type="primary" :icon="Plus" @click="openAdd">新增菜品</el-button>
        <el-popconfirm
          title="确定为所有菜品批量生成/重建推荐向量？"
          confirm-button-text="开始生成"
          cancel-button-text="取消"
          width="260px"
          @confirm="handleBatchRebuildVectors"
        >
          <template #reference>
            <el-button type="success" :icon="Cpu" :loading="batchVectorLoading"
              >批量生成向量</el-button
            >
          </template>
        </el-popconfirm>
        <el-button :icon="RefreshRight" @click="fetchDishes">刷新</el-button>
      </div>
    </div>

    <!-- 菜品负向突变与主厨改良建议告警条 -->
    <el-alert
      v-if="anomalies && anomalies.length"
      type="warning"
      show-icon
      :closable="false"
      class="anomaly-alert-banner"
      style="margin-bottom: 16px"
    >
      <template #title>
        <strong>后厨工艺改良预警 ({{ anomalies.length }} 项异常)：</strong>
        <span v-for="a in anomalies" :key="a.id" style="margin-left: 8px">
          【{{ a.dishName }}】{{ a.description }}
        </span>
      </template>
    </el-alert>

    <el-table
      v-loading="loadingTable"
      :data="filteredDishes"
      stripe
      style="width: 100%"
      row-key="id"
      :row-class-name="tableRowClassName"
    >
      <el-table-column prop="id" label="ID" width="60" />
      <el-table-column prop="name" label="菜品名称" width="130" />
      <el-table-column prop="category" label="分类" width="90" />
      <el-table-column prop="price" label="价格" width="80">
        <template #default="{ row }">¥{{ row.price }}</template>
      </el-table-column>
      <el-table-column label="AI 动态标签" min-width="160">
        <template #default="{ row }">
          <div v-if="row.tags" class="dish-dynamic-tags">
            <el-tag
              v-for="t in row.tags.split(',')"
              :key="t"
              size="small"
              effect="light"
              style="margin: 2px"
            >
              {{ t.trim() }}
            </el-tag>
          </div>
          <span v-else style="color: #94a3b8; font-size: 12px">评价沉淀中</span>
        </template>
      </el-table-column>
      <el-table-column prop="sales" label="销量" width="70" />
      <el-table-column prop="stock" label="库存" width="70" />
      <el-table-column label="向量" width="80" align="center">
        <template #default="{ row }">
          <el-tag :type="row.vectorStatus === 1 ? 'success' : 'info'" size="small">
            {{ row.vectorStatus === 1 ? '已同步' : '未生成' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="上架状态" width="90">
        <template #default="{ row }">
          <el-switch
            v-model="row.status"
            :active-value="1"
            :inactive-value="0"
            @change="(val) => handleStatusChange(row, val)"
          />
        </template>
      </el-table-column>
      <el-table-column label="操作" width="310" fixed="right">
        <template #default="{ row }">
          <el-button size="small" text type="primary" @click="openEdit(row)">编辑</el-button>
          <el-button size="small" text type="success" @click="viewEvolution(row)"
            >画像演化</el-button
          >
          <el-button
            size="small"
            text
            type="warning"
            :loading="Boolean(rowVectorLoading[row.id])"
            @click="handleRebuildVector(row)"
          >
            {{ row.vectorStatus === 1 ? '重建向量' : '生成向量' }}
          </el-button>
          <el-popconfirm title="确定删除该菜品？" @confirm="doDelete(row.id)">
            <template #reference>
              <el-button size="small" text type="danger">删除</el-button>
            </template>
          </el-popconfirm>
        </template>
      </el-table-column>
    </el-table>

    <!-- 新增/编辑弹窗 -->
    <el-dialog
      v-model="dialogVisible"
      :title="editingId ? '编辑菜品' : '新增菜品'"
      width="720px"
      destroy-on-close
    >
      <el-form :model="form" label-width="80px" label-position="left">
        <el-row :gutter="20">
          <el-col :span="12">
            <el-form-item label="名称"
              ><el-input v-model="form.name" placeholder="如：鸡胸肉沙拉"
            /></el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="分类"
              ><el-input v-model="form.category" placeholder="如：减脂餐"
            /></el-form-item>
          </el-col>
        </el-row>
        <el-row :gutter="20">
          <el-col :span="12">
            <el-form-item label="价格(元)">
              <el-input-number
                v-model="form.price"
                :precision="2"
                :min="0"
                controls-position="right"
                style="width: 100%"
              />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="库存(份)">
              <el-input-number
                v-model="form.stock"
                :min="0"
                controls-position="right"
                style="width: 100%"
              />
            </el-form-item>
          </el-col>
        </el-row>
        <el-row :gutter="16">
          <el-col :span="8">
            <el-form-item label="热量" label-width="60px">
              <el-input-number
                v-model="form.calories"
                :min="0"
                controls-position="right"
                placeholder="kcal"
                style="width: 100%"
              />
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="蛋白质" label-width="60px">
              <el-input-number
                v-model="form.protein"
                :precision="1"
                :min="0"
                controls-position="right"
                placeholder="g"
                style="width: 100%"
              />
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="脂肪" label-width="60px">
              <el-input-number
                v-model="form.fat"
                :precision="1"
                :min="0"
                controls-position="right"
                placeholder="g"
                style="width: 100%"
              />
            </el-form-item>
          </el-col>
        </el-row>
        <el-row :gutter="16">
          <el-col :span="8">
            <el-form-item label="碳水" label-width="60px">
              <el-input-number
                v-model="form.carbohydrate"
                :precision="1"
                :min="0"
                controls-position="right"
                placeholder="g"
                style="width: 100%"
              />
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="销量" label-width="60px">
              <el-input-number
                v-model="form.sales"
                :min="0"
                controls-position="right"
                style="width: 100%"
              />
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="上架" label-width="60px">
              <el-switch
                v-model="form.status"
                :active-value="1"
                :inactive-value="0"
                active-text="上架"
                inactive-text="下架"
                inline-prompt
              />
            </el-form-item>
          </el-col>
        </el-row>
        <el-form-item label="口味"><el-input v-model="form.taste" /></el-form-item>
        <el-form-item label="适合人群"
          ><el-input v-model="form.suitablePeople" placeholder="逗号分隔"
        /></el-form-item>
        <el-form-item label="推荐场景"
          ><el-input v-model="form.scene" placeholder="逗号分隔"
        /></el-form-item>
        <el-form-item label="标签"
          ><el-input v-model="form.tags" placeholder="逗号分隔"
        /></el-form-item>
        <el-form-item label="描述"
          ><el-input v-model="form.description" type="textarea" :rows="2"
        /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="doSave">
          {{ editingId ? '保存修改' : '确认新增' }}
        </el-button>
      </template>
    </el-dialog>
    <!-- AI 动态画像演化明细弹窗 -->
    <el-dialog
      v-model="evolutionDialogVisible"
      :title="'「' + (currentEvolution?.dishName || '菜品') + '」AI 动态标签时效演化明细'"
      width="640px"
    >
      <div v-loading="evolutionLoading" class="evolution-dialog-body">
        <div class="evolution-stat-grid">
          <div class="stat-card">
            <div class="stat-num">{{ currentEvolution?.totalReviews || 0 }}</div>
            <div class="stat-lbl">累计真实评价</div>
          </div>
          <div class="stat-card">
            <div class="stat-num">
              <el-tag :type="currentEvolution?.accumulating ? 'info' : 'success'">
                {{ currentEvolution?.accumulating ? '冷启动沉淀中' : '动态演进活跃' }}
              </el-tag>
            </div>
            <div class="stat-lbl">画像状态 (少于 3 条保留沉淀)</div>
          </div>
          <div class="stat-card">
            <div class="stat-num">14 天</div>
            <div class="stat-lbl">时间半衰期衰减周期</div>
          </div>
        </div>

        <el-divider content-position="left">多维本体规范标签与时效衰减权重</el-divider>

        <el-table :data="currentEvolution?.tags || []" size="small" stripe style="width: 100%">
          <el-table-column prop="tagName" label="标签名称" width="120">
            <template #default="{ row }">
              <el-tag :type="row.polarity === 1 ? 'success' : 'danger'" size="small">
                {{ row.tagName }} ({{ row.polarity === 1 ? '正向' : '负向' }})
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="category" label="本体维度" width="90" />
          <el-table-column prop="rawCount" label="历史总频次" width="90" align="center" />
          <el-table-column prop="recent7dCount" label="近7天新增" width="90" align="center" />
          <el-table-column prop="decayedWeight" label="半衰期衰减权重" min-width="120">
            <template #default="{ row }">
              <strong>{{ Number(row.decayedWeight || 0).toFixed(3) }}</strong>
            </template>
          </el-table-column>
        </el-table>
      </div>
      <template #footer>
        <el-button @click="evolutionDialogVisible = false">关闭</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Search, Plus, RefreshRight, Cpu } from '@element-plus/icons-vue'
import api, {
  batchRebuildDishVectors,
  rebuildDishVector,
  getDishEvolution,
  getDishAnomalies
} from '../api'

const route = useRoute()
const dishes = ref([])
const anomalies = ref([])
const loadingTable = ref(false)
const saving = ref(false)
const batchVectorLoading = ref(false)
const rowVectorLoading = reactive({})
const search = ref('')
const filterCategory = ref('')
const dialogVisible = ref(false)
const editingId = ref(null)

const evolutionDialogVisible = ref(false)
const evolutionLoading = ref(false)
const currentEvolution = ref(null)

const form = ref({})

const categories = computed(() => [...new Set(dishes.value.map((d) => d.category).filter(Boolean))])
const filteredDishes = computed(() => {
  let list = dishes.value
  if (search.value)
    list = list.filter(
      (d) => d.name?.includes(search.value) || d.description?.includes(search.value)
    )
  if (filterCategory.value) list = list.filter((d) => d.category === filterCategory.value)
  return list
})

function tableRowClassName({ row }) {
  if (route.query.highlightDishId && String(row.id) === String(route.query.highlightDishId)) {
    return 'highlight-dish-row'
  }
  return ''
}

async function fetchDishes() {
  loadingTable.value = true
  try {
    const res = await api.get('/admin/dish')
    dishes.value = res.data || []
  } catch (e) {
    ElMessage.error('加载菜品失败')
  } finally {
    loadingTable.value = false
  }
}

async function fetchAnomalies() {
  try {
    const res = await getDishAnomalies()
    anomalies.value = res.data || []
  } catch (e) {
    /* ignore */
  }
}

async function viewEvolution(row) {
  evolutionDialogVisible.value = true
  evolutionLoading.value = true
  try {
    const res = await getDishEvolution(row.id)
    currentEvolution.value = res.data || {}
  } catch (e) {
    ElMessage.error('加载画像演化数据失败')
  } finally {
    evolutionLoading.value = false
  }
}

function openAdd() {
  editingId.value = null
  form.value = {
    price: 0,
    calories: 0,
    protein: 0,
    fat: 0,
    carbohydrate: 0,
    sales: 0,
    stock: 99,
    status: 1
  }
  dialogVisible.value = true
}

function openEdit(row) {
  editingId.value = row.id
  form.value = { ...row }
  dialogVisible.value = true
}

async function doSave() {
  saving.value = true
  try {
    if (editingId.value) {
      await api.put('/admin/dish/' + editingId.value, form.value)
      ElMessage.success('修改成功')
    } else {
      await api.post('/admin/dish', form.value)
      ElMessage.success('新增成功')
    }
    dialogVisible.value = false
    fetchDishes()
  } catch (e) {
    ElMessage.error(e.message || '保存失败')
  } finally {
    saving.value = false
  }
}

async function handleStatusChange(row, val) {
  try {
    await api.put('/admin/dish/' + row.id, { status: val })
    ElMessage.success(val === 1 ? '上架成功' : '已下架')
  } catch (e) {
    ElMessage.error(e.message || '操作失败')
    row.status = val === 1 ? 0 : 1
  }
}

async function doDelete(id) {
  try {
    await api.delete('/admin/dish/' + id)
    ElMessage.success('已删除')
    fetchDishes()
  } catch (e) {
    ElMessage.error('删除失败')
  }
}

async function handleBatchRebuildVectors() {
  batchVectorLoading.value = true
  try {
    await batchRebuildDishVectors()
    ElMessage.success('批量生成菜品特征向量完成')
    await fetchDishes()
  } catch (e) {
    ElMessage.error(e.message || '批量生成向量失败')
  } finally {
    batchVectorLoading.value = false
  }
}

async function handleRebuildVector(row) {
  rowVectorLoading[row.id] = true
  try {
    await rebuildDishVector(row.id)
    ElMessage.success(`菜品「${row.name}」特征向量生成成功`)
    await fetchDishes()
  } catch (e) {
    ElMessage.error(e.message || '生成向量失败')
  } finally {
    rowVectorLoading[row.id] = false
  }
}

onMounted(() => {
  fetchDishes()
  fetchAnomalies()
  if (route.query.search) {
    search.value = String(route.query.search)
  }
})
</script>

<style scoped>
.dish-page {
  width: 100%;
}
.toolbar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 16px;
  gap: 12px;
}
.toolbar-left {
  display: flex;
  gap: 12px;
}
.toolbar-right {
  display: flex;
  gap: 8px;
}
.dish-dynamic-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
}
.evolution-stat-grid {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 12px;
  margin-bottom: 16px;
}
.stat-card {
  background: #f8fafc;
  border: 1px solid #e2e8f0;
  border-radius: 8px;
  padding: 12px;
  text-align: center;
}
.stat-num {
  font-size: 18px;
  font-weight: 700;
  color: #1e293b;
  margin-bottom: 4px;
}
.stat-lbl {
  font-size: 11px;
  color: #64748b;
}
:deep(.highlight-dish-row) {
  background-color: #fef9c3 !important;
  transition: background-color 0.5s ease;
}
</style>
