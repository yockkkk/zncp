<template>
  <div class="table-page">
    <el-tabs v-model="activeTab" class="table-main-tabs" @tab-change="handleTabChange">
      <!-- Tab 1: 桌台实时管理 -->
      <el-tab-pane label="桌台实时管理" name="realtime">
        <div class="page-header">
          <div class="header-info">
            <h2 class="page-title">桌台与桌码管理</h2>
            <span class="table-count">共 {{ tables.length }} 张桌台</span>
          </div>
          <div class="header-actions">
            <el-button :icon="Refresh" :loading="loading" @click="fetchTables(false)">
              刷新
            </el-button>
            <el-button type="primary" :icon="Plus" @click="openAdd"> 添加桌台 </el-button>
          </div>
        </div>

        <!-- 空状态 -->
        <el-empty
          v-if="!loading && tables.length === 0"
          description="暂无桌台数据，可直接添加或一键生成标准桌台"
        >
          <el-space>
            <el-button type="primary" :icon="Plus" @click="openAdd">添加桌台</el-button>
            <el-button type="success" plain @click="handleInitDefault"
              >一键生成标准桌位 (A01-V01)</el-button
            >
          </el-space>
        </el-empty>

        <!-- 桌台表格 -->
        <el-table v-else v-loading="loading" :data="tables" stripe row-key="id" style="width: 100%">
          <el-table-column prop="id" label="ID" width="80" align="center" />
          <el-table-column prop="tableNumber" label="桌号" min-width="120">
            <template #default="{ row }">
              <span class="table-number-text">{{ row.tableNumber }}</span>
            </template>
          </el-table-column>
          <el-table-column prop="storeName" label="所属门店" min-width="150" />
          <el-table-column prop="status" label="桌位状态" min-width="140" align="center">
            <template #default="{ row }">
              <el-tag v-if="row.status === 0" type="success" effect="dark" size="small">空闲</el-tag>
              <el-tag
                v-else-if="row.status === 1"
                :type="row.activeOrdersCount > 0 ? 'primary' : 'warning'"
                effect="dark"
                size="small"
              >
                {{ row.statusText || (row.activeOrdersCount > 0 ? `就餐中 (${row.activeOrdersCount}单)` : '选菜中 (0单)') }}
              </el-tag>
              <el-tag v-else-if="row.status === 2" type="warning" effect="dark" size="small">待清理</el-tag>
              <el-tag v-else type="info" size="small">未知</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="currentSessionId" label="当前就餐会话" min-width="170">
            <template #default="{ row }">
              <el-tooltip
                v-if="row.currentSessionId"
                :content="row.currentSessionId"
                placement="top"
              >
                <span class="session-id-tag">{{ row.currentSessionId.substring(0, 16) }}...</span>
              </el-tooltip>
              <span v-else class="text-muted">无就餐会话</span>
            </template>
          </el-table-column>
          <el-table-column prop="createTime" label="创建时间" min-width="170">
            <template #default="{ row }">
              {{ formatTime(row.createTime) }}
            </template>
          </el-table-column>
          <el-table-column label="操作" min-width="280" fixed="right">
            <template #default="{ row }">
              <el-button size="small" type="primary" :icon="FullScreen" @click="showQrModal(row)">
                生成桌码
              </el-button>

              <el-button
                v-if="row.status === 2"
                size="small"
                type="success"
                @click="doCleanTable(row)"
              >
                完成清台
              </el-button>

              <el-button
                size="small"
                type="warning"
                plain
                :disabled="row.status === 0 && !row.currentSessionId"
                @click="doResetTable(row)"
              >
                一键清台
              </el-button>

              <el-button size="small" text type="primary" @click="openEdit(row)"> 编辑 </el-button>

              <el-popconfirm title="确定删除该桌台？" @confirm="doDelete(row.id)">
                <template #reference>
                  <el-button size="small" text type="danger">删除</el-button>
                </template>
              </el-popconfirm>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>

      <!-- Tab 2: 异常清台复盘 -->
      <el-tab-pane label="异常清台复盘" name="abnormal">
        <div class="page-header">
          <div class="header-info">
            <h2 class="page-title">异常清台复盘监控</h2>
            <span class="table-count">审计与流失跑单分析</span>
          </div>
          <div class="header-actions">
            <el-select
              v-model="abnormalStoreId"
              placeholder="选择门店"
              clearable
              style="width: 160px"
              @change="fetchAbnormalData"
            >
              <el-option v-for="s in stores" :key="s.id" :label="s.name" :value="s.id" />
            </el-select>
            <el-button :icon="Refresh" :loading="abnormalLoading" @click="fetchAbnormalData">
              刷新
            </el-button>
          </div>
        </div>

        <!-- 复盘核心统计看板 -->
        <div class="summary-cards-row">
          <div class="summary-card">
            <div class="summary-label">异常清台总次数</div>
            <div class="summary-value count-val">
              {{ abnormalSummary.totalCount || 0 }} <span class="unit">次</span>
            </div>
          </div>
          <div class="summary-card">
            <div class="summary-label">待追回净损失总额</div>
            <div class="summary-value amount-val text-danger">
              ￥{{ formatAmount(abnormalSummary.totalUnpaidAmount) }}
            </div>
          </div>
          <div class="summary-card">
            <div class="summary-label">已补缴追回总额</div>
            <div class="summary-value amount-val" style="color: #10b981">
              ￥{{ formatAmount(abnormalSummary.totalRepaidAmount || 0) }}
              <span v-if="abnormalSummary.repaidCount" class="unit" style="font-size: 13px; color: #6b7280">
                ({{ abnormalSummary.repaidCount }}笔已回)
              </span>
            </div>
          </div>
          <div class="summary-card reason-dist-card">
            <div class="summary-label">异常原因分布统计</div>
            <div class="reason-tag-list">
              <span
                v-for="(count, rKey) in abnormalSummary.reasonDistribution || {}"
                :key="rKey"
                class="reason-tag-badge"
              >
                {{ rKey }}: <strong>{{ count }}</strong> 次
              </span>
              <span
                v-if="
                  !abnormalSummary.reasonDistribution ||
                  Object.keys(abnormalSummary.reasonDistribution).length === 0
                "
                class="text-muted"
              >
                暂无异常清台原因数据
              </span>
            </div>
          </div>
        </div>

        <!-- 异常清台日志流水明细表格 -->
        <el-table
          v-loading="abnormalLoading"
          :data="abnormalLogs"
          stripe
          row-key="id"
          style="width: 100%; margin-top: 16px"
        >
          <el-table-column prop="id" label="ID" width="70" align="center" />
          <el-table-column prop="tableNumber" label="桌号" width="100" align="center">
            <template #default="{ row }">
              <span class="table-number-text">{{ row.tableNumber }}</span>
            </template>
          </el-table-column>
          <el-table-column label="所属门店" min-width="130">
            <template #default="{ row }">
              <span>{{ stores.find((s) => s.id === row.storeId)?.name || '智味AI餐厅' }}</span>
            </template>
          </el-table-column>
          <el-table-column prop="reason" label="异常原因" min-width="150">
            <template #default="{ row }">
              <el-tag type="danger" effect="plain">{{ row.reason }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="unpaidAmount" label="挂账金额" width="120" align="right">
            <template #default="{ row }">
              <span :class="row.repayStatus === 'REPAID' ? 'text-muted' : 'text-danger font-bold'">
                ￥{{ formatAmount(row.unpaidAmount) }}
              </span>
            </template>
          </el-table-column>
          <el-table-column label="挂账补缴状态" width="130" align="center">
            <template #default="{ row }">
              <el-tag v-if="row.repayStatus === 'REPAID'" type="success" effect="dark" size="small">
                已补缴核销
              </el-tag>
              <el-tag v-else type="danger" effect="light" size="small">
                待补缴挂账
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="责任就餐人" min-width="170">
            <template #default="{ row }">
              <div v-if="row.customerName || row.customerPhone">
                <div style="font-weight: 600">{{ row.customerName || '就餐顾客' }}</div>
                <div class="text-muted" style="font-size: 12px">{{ row.customerPhone || '-' }}</div>
              </div>
              <span v-else class="text-muted">未留资</span>
            </template>
          </el-table-column>
          <el-table-column label="损失菜品清单" min-width="190" show-overflow-tooltip>
            <template #default="{ row }">
              <span v-if="row.orderSummary" style="font-size: 13px; color: #4b5563">{{
                row.orderSummary
              }}</span>
              <span v-else class="text-muted">无点单菜品</span>
            </template>
          </el-table-column>
          <el-table-column label="清台/核销操作人" width="140" align="center">
            <template #default="{ row }">
              <div style="font-size: 13px">{{ row.waiterName || '服务员' }}</div>
              <div v-if="row.repayOperator" style="font-size: 11px; color: #10b981">
                核销: {{ row.repayOperator }}
              </div>
            </template>
          </el-table-column>
          <el-table-column prop="remark" label="说明备注" min-width="160" show-overflow-tooltip>
            <template #default="{ row }">
              <span>{{ row.remark || '-' }}</span>
            </template>
          </el-table-column>
          <el-table-column label="时间记录" min-width="170">
            <template #default="{ row }">
              <div>清台: {{ formatTime(row.createdAt || row.clearTime) }}</div>
              <div v-if="row.repayTime" style="color: #10b981; font-size: 12px">
                补缴: {{ formatTime(row.repayTime) }}
              </div>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="120" fixed="right" align="center">
            <template #default="{ row }">
              <el-button
                v-if="row.repayStatus !== 'REPAID' && Number(row.unpaidAmount) > 0"
                size="small"
                type="success"
                plain
                @click="openRepayDialog(row)"
              >
                标记补收
              </el-button>
              <span v-else class="text-muted" style="font-size: 12px">已结清</span>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>
    </el-tabs>

    <!-- 桌码弹窗 -->
    <el-dialog
      v-model="qrDialogVisible"
      :title="`桌位二维码 - ${currentTable?.tableNumber || ''}`"
      width="460px"
      align-center
      destroy-on-close
    >
      <div v-if="currentTable" class="qr-dialog-content">
        <div class="qr-box">
          <canvas ref="qrCanvasRef" class="qr-canvas"></canvas>
          <div class="qr-caption">
            <strong>{{ currentTable.storeName }}</strong>
            <div class="qr-table-tag">{{ currentTable.tableNumber }} 号桌</div>
          </div>
        </div>

        <div class="qr-guide">
          <div class="guide-item">
            <span class="guide-label">页面路径：</span>
            <span class="guide-val">{{ currentTable.miniprogramPath }}</span>
            <el-button
              size="small"
              text
              type="primary"
              @click="copyText(currentTable.miniprogramPath, '页面路径')"
              >复制</el-button
            >
          </div>
        </div>
      </div>
      <template #footer>
        <div class="dialog-footer">
          <el-button @click="qrDialogVisible = false">关闭</el-button>
          <el-button type="success" :icon="Download" @click="downloadQrCode">
            保存二维码图片
          </el-button>
        </div>
      </template>
    </el-dialog>

    <!-- 添加/编辑桌台对话框 -->
    <el-dialog
      v-model="editDialogVisible"
      :title="isEditing ? '编辑桌台' : '添加桌台'"
      width="420px"
      destroy-on-close
    >
      <el-form ref="formRef" :model="form" :rules="formRules" label-width="80px">
        <el-form-item label="所属门店">
          <el-select v-model="form.storeId" placeholder="选择门店" style="width: 100%">
            <el-option v-for="s in stores" :key="s.id" :label="s.name" :value="s.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="桌号" prop="tableNumber">
          <el-input
            v-model="form.tableNumber"
            placeholder="例如: A01, B02, 8号桌"
            maxlength="20"
            show-word-limit
          />
        </el-form-item>
        <el-form-item v-if="isEditing" label="状态">
          <el-radio-group v-model="form.status">
            <el-radio :label="0">空闲</el-radio>
            <el-radio :label="1">就餐中</el-radio>
            <el-radio :label="2">待清理</el-radio>
          </el-radio-group>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="editDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="saveTable">确认</el-button>
      </template>
    </el-dialog>

    <!-- 异常清台挂账线下核销对话框 -->
    <el-dialog
      v-model="repayDialogVisible"
      title="标记补收 / 线下挂账核销"
      width="440px"
      destroy-on-close
    >
      <el-form :model="repayForm" label-width="90px">
        <el-form-item label="挂账桌号">
          <span style="font-weight: 700; font-size: 15px">{{ repayForm.tableNumber }}</span>
          <span class="text-muted" style="margin-left: 10px">(原损失: ¥{{ repayForm.unpaidAmount }})</span>
        </el-form-item>
        <el-form-item label="责任就餐人">
          <span>{{ repayForm.customerName || '未留姓名' }} ({{ repayForm.customerPhone || '-' }})</span>
        </el-form-item>
        <el-form-item label="实收金额" required>
          <el-input-number
            v-model="repayForm.amount"
            :precision="2"
            :step="1"
            :min="0.01"
            style="width: 100%"
          />
        </el-form-item>
        <el-form-item label="收款方式" required>
          <el-select v-model="repayForm.channel" style="width: 100%">
            <el-option label="微信转账/前台微信扫码" value="OFFLINE_WECHAT" />
            <el-option label="前台现金收款" value="OFFLINE_CASH" />
            <el-option label="POS机/银行卡刷卡" value="OFFLINE_POS" />
            <el-option label="其他补缴渠道" value="OFFLINE_OTHER" />
          </el-select>
        </el-form-item>
        <el-form-item label="核销备注">
          <el-input
            v-model="repayForm.remark"
            type="textarea"
            rows="2"
            placeholder="例如: 顾客离店后返回前台微信扫码补付"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="repayDialogVisible = false">取消</el-button>
        <el-button type="success" :loading="repayLoading" @click="submitRepay">确认已收齐并核销</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted, onUnmounted, onActivated, onDeactivated, nextTick } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, FullScreen, Download, Refresh } from '@element-plus/icons-vue'
import QRCode from 'qrcode'
import {
  getTables,
  createTable,
  updateTable,
  deleteTable,
  resetTable,
  cleanTable,
  initDefaultTables,
  getStores,
  getAbnormalClearLogs,
  getAbnormalClearSummary,
  repayAbnormalClear
} from '../api'

const loading = ref(false)
const saving = ref(false)
const tables = ref([])
const stores = ref([])

// 异常清台复盘状态
const activeTab = ref('realtime')
const abnormalStoreId = ref(null)
const abnormalLoading = ref(false)
const abnormalLogs = ref([])
const abnormalSummary = ref({
  totalCount: 0,
  totalUnpaidAmount: 0.0,
  reasonDistribution: {}
})

// 桌码弹窗
const qrDialogVisible = ref(false)
const currentTable = ref(null)
const qrCanvasRef = ref(null)

// 编辑/新增弹窗
const editDialogVisible = ref(false)
const isEditing = ref(false)
const editingId = ref(null)
const formRef = ref(null)
const form = reactive({
  storeId: 1,
  tableNumber: '',
  status: 0
})
const formRules = {
  tableNumber: [{ required: true, message: '请输入桌号', trigger: 'blur' }]
}

async function fetchTables(silent = false) {
  if (!silent) {
    loading.value = true
  }
  try {
    const res = await getTables({ storeId: form.storeId || 1 })
    tables.value = res.data || []
  } catch (e) {
    /* handled */
  } finally {
    if (!silent) {
      loading.value = false
    }
  }
}

async function fetchStores() {
  try {
    const res = await getStores()
    stores.value = res.data || []
    if (stores.value.length && !form.storeId) {
      form.storeId = stores.value[0].id
    }
  } catch (e) {
    /* handled */
  }
}

function openAdd() {
  isEditing.value = false
  editingId.value = null
  form.tableNumber = ''
  form.status = 0
  if (stores.value.length) {
    form.storeId = stores.value[0].id
  }
  editDialogVisible.value = true
}

function openEdit(row) {
  isEditing.value = true
  editingId.value = row.id
  form.storeId = row.storeId
  form.tableNumber = row.tableNumber
  form.status = row.status
  editDialogVisible.value = true
}

async function saveTable() {
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) return
  saving.value = true
  try {
    if (isEditing.value) {
      await updateTable(editingId.value, { ...form })
      ElMessage.success('桌台修改成功')
    } else {
      await createTable({ ...form })
      ElMessage.success('桌台创建成功')
    }
    editDialogVisible.value = false
    fetchTables()
  } catch (e) {
    /* handled */
  } finally {
    saving.value = false
  }
}

async function doDelete(id) {
  try {
    await deleteTable(id)
    ElMessage.success('桌台已删除')
    fetchTables()
  } catch (e) {
    /* handled */
  }
}

async function doCleanTable(row) {
  try {
    await ElMessageBox.confirm(
      `确定已完成「${row.tableNumber}」桌的清洁打扫并释放为空闲状态吗？相关订单将流转为已完成。`,
      '完成清台确认',
      {
        confirmButtonText: '确认清台',
        cancelButtonText: '取消',
        type: 'success'
      }
    )
    await cleanTable(row.id)
    ElMessage.success(`桌位 ${row.tableNumber} 已清台并恢复空闲`)
    fetchTables()
  } catch (e) {
    if (e !== 'cancel') {
      /* handled */
    }
  }
}

async function doResetTable(row) {
  try {
    await ElMessageBox.confirm(
      `确定将桌位「${row.tableNumber}」重置为空闲状态？当前若有关联就餐会话将被结束。`,
      '清台确认',
      {
        confirmButtonText: '确认清台',
        cancelButtonText: '取消',
        type: 'warning'
      }
    )
    await resetTable(row.id)
    ElMessage.success(`桌位 ${row.tableNumber} 已重置为空闲`)
    fetchTables()
  } catch (e) {
    if (e !== 'cancel') {
      /* handled */
    }
  }
}

async function handleInitDefault() {
  try {
    loading.value = true
    await initDefaultTables({ storeId: form.storeId || 1 })
    ElMessage.success('已成功生成 A01 - V01 标准桌位')
    fetchTables()
  } catch (e) {
    /* handled */
  } finally {
    loading.value = false
  }
}

async function showQrModal(row) {
  currentTable.value = row
  qrDialogVisible.value = true
  await nextTick()
  if (qrCanvasRef.value) {
    const qrData =
      row.miniprogramPath || `pages/dining/dining?storeId=${row.storeId}&tableId=${row.id}`
    QRCode.toCanvas(
      qrCanvasRef.value,
      qrData,
      {
        width: 200,
        margin: 2,
        color: {
          dark: '#1d1e2c',
          light: '#ffffff'
        }
      },
      (error) => {
        if (error) console.error('生成二维码失败:', error)
      }
    )
  }
}

function downloadQrCode() {
  if (!qrCanvasRef.value || !currentTable.value) return
  // 创建带桌号边框的大图
  const canvas = document.createElement('canvas')
  const ctx = canvas.getContext('2d')
  canvas.width = 300
  canvas.height = 360

  // 填充背景
  ctx.fillStyle = '#ffffff'
  ctx.fillRect(0, 0, 300, 360)

  // 绘制标题
  ctx.fillStyle = '#1d1e2c'
  ctx.font = 'bold 18px sans-serif'
  ctx.textAlign = 'center'
  ctx.fillText(currentTable.value.storeName || '智味AI餐厅', 150, 36)

  // 绘制桌号
  ctx.fillStyle = '#409eff'
  ctx.font = 'bold 22px sans-serif'
  ctx.fillText(`${currentTable.value.tableNumber} 号桌`, 150, 68)

  // 绘制二维码
  ctx.drawImage(qrCanvasRef.value, 50, 90, 200, 200)

  // 底部扫码提示
  ctx.fillStyle = '#909399'
  ctx.font = '13px sans-serif'
  ctx.fillText('微信扫码 · 智能点餐', 150, 325)

  // 导出下载
  const link = document.createElement('a')
  link.download = `桌码_${currentTable.value.tableNumber}.png`
  link.href = canvas.toDataURL('image/png')
  link.click()
  ElMessage.success('桌码图片已导出下载')
}

function copyText(text, label) {
  if (!navigator.clipboard) {
    const input = document.createElement('input')
    input.value = text
    document.body.appendChild(input)
    input.select()
    document.execCommand('copy')
    document.body.removeChild(input)
  } else {
    navigator.clipboard.writeText(text)
  }
  ElMessage.success(`已复制${label}: ${text}`)
}

function formatTime(val) {
  if (!val) return '-'
  return val.replace('T', ' ').substring(0, 19)
}

function formatAmount(val) {
  if (val === null || val === undefined) return '0.00'
  return Number(val).toFixed(2)
}

async function fetchAbnormalData() {
  abnormalLoading.value = true
  try {
    const params = {}
    if (abnormalStoreId.value) {
      params.storeId = abnormalStoreId.value
    }
    const [logsRes, summaryRes] = await Promise.all([
      getAbnormalClearLogs(params),
      getAbnormalClearSummary(params)
    ])
    abnormalLogs.value = logsRes.data || []
    abnormalSummary.value = summaryRes.data || {
      totalCount: 0,
      totalUnpaidAmount: 0.0,
      totalRepaidAmount: 0.0,
      repaidCount: 0,
      unpaidCount: 0,
      reasonDistribution: {}
    }
  } catch (e) {
    /* handled */
  } finally {
    abnormalLoading.value = false
  }
}

// 线下核销挂账弹窗
const repayDialogVisible = ref(false)
const repayLoading = ref(false)
const repayForm = reactive({
  logId: null,
  tableNumber: '',
  customerName: '',
  customerPhone: '',
  unpaidAmount: '0.00',
  amount: 0,
  channel: 'OFFLINE_WECHAT',
  remark: ''
})

function openRepayDialog(row) {
  repayForm.logId = row.id
  repayForm.tableNumber = row.tableNumber
  repayForm.customerName = row.customerName
  repayForm.customerPhone = row.customerPhone
  repayForm.unpaidAmount = Number(row.unpaidAmount || 0).toFixed(2)
  repayForm.amount = Number(row.unpaidAmount || 0)
  repayForm.channel = 'OFFLINE_WECHAT'
  repayForm.remark = '前台已收齐跑单补付款'
  repayDialogVisible.value = true
}

async function submitRepay() {
  if (!repayForm.logId) return
  repayLoading.value = true
  try {
    await repayAbnormalClear(repayForm.logId, {
      amount: repayForm.amount,
      channel: repayForm.channel,
      operator: '店长前台核销',
      remark: repayForm.remark
    })
    ElMessage.success(`桌号【${repayForm.tableNumber}】挂账补缴核销成功！`)
    repayDialogVisible.value = false
    await fetchAbnormalData()
    await fetchTables(true)
  } catch (e) {
    ElMessage.error(e?.response?.data?.message || e?.message || '核销失败')
  } finally {
    repayLoading.value = false
  }
}

function handleTabChange(tab) {
  if (tab === 'abnormal') {
    fetchAbnormalData()
  } else {
    fetchTables()
  }
}

let pollTimer = null

function startPolling() {
  if (!pollTimer) {
    pollTimer = setInterval(() => {
      if (document.visibilityState !== 'hidden') {
        if (activeTab.value === 'realtime') {
          fetchTables(true)
        } else if (activeTab.value === 'abnormal') {
          fetchAbnormalData()
        }
      }
    }, 10000)
  }
}

function stopPolling() {
  if (pollTimer) {
    clearInterval(pollTimer)
    pollTimer = null
  }
}

onMounted(async () => {
  await fetchStores()
  await fetchTables()
  startPolling()
})

onActivated(async () => {
  if (activeTab.value === 'realtime') {
    await fetchTables(true)
  } else if (activeTab.value === 'abnormal') {
    await fetchAbnormalData()
  }
  startPolling()
})

onDeactivated(stopPolling)
onUnmounted(stopPolling)
</script>

<style scoped>
.table-page {
  width: 100%;
}
.page-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 16px;
}
.header-info {
  display: flex;
  align-items: baseline;
  gap: 12px;
}
.page-title {
  font-size: 20px;
  margin: 0;
  font-weight: 600;
}
.table-count {
  font-size: 13px;
  color: #909399;
}
.header-actions {
  display: flex;
  gap: 12px;
}

.table-number-text {
  font-weight: 600;
  font-size: 15px;
  color: #303133;
}
.session-id-tag {
  color: #409eff;
  font-family: monospace;
  font-size: 13px;
}
.text-muted {
  color: #c0c4cc;
  font-size: 13px;
}

/* 桌码弹窗 */
.qr-dialog-content {
  display: flex;
  flex-direction: column;
  align-items: center;
}
.qr-box {
  display: flex;
  flex-direction: column;
  align-items: center;
  padding: 16px;
  background: #f8f9fa;
  border-radius: 12px;
  border: 1px solid #ebeef5;
}
.qr-canvas {
  width: 200px;
  height: 200px;
  border-radius: 8px;
  background: #fff;
}
.qr-caption {
  margin-top: 12px;
  text-align: center;
}
.qr-caption strong {
  font-size: 15px;
  color: #303133;
}
.qr-table-tag {
  margin-top: 4px;
  font-size: 16px;
  font-weight: 600;
  color: #409eff;
}

.qr-guide {
  width: 100%;
  margin-top: 20px;
  background: #fafafa;
  padding: 12px 16px;
  border-radius: 8px;
  box-sizing: border-box;
}
.guide-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 8px;
  font-size: 13px;
}
.guide-item:last-child {
  margin-bottom: 0;
}
.guide-label {
  color: #606266;
  font-weight: 500;
  white-space: nowrap;
}
.guide-val {
  color: #303133;
  font-family: monospace;
  background: #eee;
  padding: 2px 6px;
  border-radius: 4px;
  margin: 0 8px;
  flex: 1;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.dialog-footer {
  display: flex;
  justify-content: flex-end;
  gap: 12px;
}

/* 选项卡与异常清台复盘样式 */
.table-main-tabs :deep(.el-tabs__header) {
  margin-bottom: 20px;
}

.summary-cards-row {
  display: flex;
  gap: 16px;
  margin-bottom: 20px;
}

.summary-card {
  flex: 1;
  background: #ffffff;
  border-radius: 10px;
  padding: 16px 20px;
  border: 1px solid #ebeef5;
  box-shadow: 0 2px 12px 0 rgba(0, 0, 0, 0.04);
}

.summary-label {
  font-size: 13px;
  color: #909399;
  margin-bottom: 8px;
}

.summary-value {
  font-size: 26px;
  font-weight: bold;
}

.summary-value .unit {
  font-size: 14px;
  font-weight: normal;
  color: #909399;
}

.count-val {
  color: #303133;
}

.amount-val {
  color: #f56c6c;
}

.reason-dist-card {
  flex: 2;
}

.reason-tag-list {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
}

.reason-tag-badge {
  background: #fdf6ec;
  color: #e6a23c;
  border: 1px solid #faecd8;
  padding: 4px 10px;
  border-radius: 6px;
  font-size: 13px;
}

.text-danger {
  color: #f56c6c;
}

.font-bold {
  font-weight: 600;
}
</style>
