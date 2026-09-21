<template>
  <div class="copilot-container">
    <!-- 悬浮触发圆形小图标 (参考视觉规范与腾讯云助手风格) -->
    <div class="copilot-floating-trigger" @click="toggleDrawer">
      <div class="trigger-avatar-wrapper">
        <el-icon :size="26" class="trigger-icon"><MagicStick /></el-icon>
        <span class="trigger-badge" />
      </div>
      <span class="trigger-label">AI 顾问</span>
    </div>

    <!-- 侧边抽屉面板 (现代圆角卡片抽屉，宽度随屏幕自适应) -->
    <el-drawer
      v-model="drawerVisible"
      :size="drawerSize"
      direction="rtl"
      :destroy-on-close="false"
      class="copilot-drawer"
    >
      <template #header>
        <div class="drawer-header-custom">
          <!-- 顶部居中卡片拖动手柄 (参考视觉图样) -->
          <div class="drawer-drag-handle" />
          <div class="header-main-row">
            <div class="header-left">
              <div class="header-avatar">
                <el-icon :size="20"><Cpu /></el-icon>
                <span class="avatar-glow-dot" />
              </div>
              <div class="header-text-group">
                <div class="header-title">智味经营 AI 专属顾问</div>
                <div class="header-subtitle">多智能体实时协同 · 深度商业决策分析</div>
              </div>
            </div>
            <div class="header-right">
              <el-tag size="small" type="success" effect="dark" round>运行中</el-tag>
              <el-button
                class="header-clear-btn"
                text
                circle
                size="small"
                title="清空对话记录"
                @click="clearMessages"
              >
                <el-icon><Delete /></el-icon>
              </el-button>
            </div>
          </div>
        </div>
      </template>

      <div class="drawer-body">
        <!-- 对话流水区 -->
        <div ref="chatScrollRef" class="chat-messages">
          <div
            v-for="(msg, index) in messages"
            :key="index"
            class="message-wrapper"
            :class="msg.role"
          >
            <!-- 用户消息 -->
            <div v-if="msg.role === 'user'" class="user-bubble">
              <div class="bubble-content">{{ msg.content }}</div>
            </div>

            <!-- AI 助手消息 -->
            <div v-else class="assistant-row">
              <div class="assistant-avatar-badge">
                <el-icon :size="16"><Cpu /></el-icon>
              </div>
              <div class="assistant-card">
                <!-- 顶部结构化卡片标识 (参考视觉规范微信图样作业/考试卡片) -->
                <div class="assistant-card-header">
                  <div class="card-badge-square">
                    <span>经营</span>
                  </div>
                  <div class="card-badge-info">
                    <div class="card-badge-title">智味经营决策分析</div>
                    <div class="card-badge-meta">多智能体实时协同 · 跨业务数据检索</div>
                  </div>
                </div>

                <!-- 思维链卡片 (Thought Chain) -->
                <div v-if="msg.thoughtSteps && msg.thoughtSteps.length" class="thought-chain">
                  <div class="thought-header" @click="msg.showThoughts = !msg.showThoughts">
                    <div class="thought-header-left">
                      <el-icon class="search-icon"><Search /></el-icon>
                      <span>多智能体思考与工具调用链 ({{ msg.thoughtSteps.length }} 步)</span>
                    </div>
                    <el-icon><ArrowDown v-if="!msg.showThoughts" /><ArrowUp v-else /></el-icon>
                  </div>

                  <el-collapse-transition>
                    <div v-show="msg.showThoughts" class="thought-steps-content">
                      <!-- 响应到达后逐步点亮：只渲染 revealedSteps 之前的步骤，新步骤淡入 -->
                      <div
                        v-for="step in visibleSteps(msg)"
                        :key="step.step"
                        class="thought-step-item"
                      >
                        <div class="step-badge">步骤 {{ step.step }}</div>
                        <div class="step-info">
                          <div class="step-title">
                            {{ step.title }}
                            <span v-if="step.executionDurationMs" class="step-cost"
                              >{{ step.executionDurationMs }}ms</span
                            >
                          </div>
                          <div class="step-desc">{{ step.description }}</div>
                          <div v-if="step.toolName" class="step-tool">
                            <code>Tool: {{ step.toolName }}</code>
                          </div>
                        </div>
                      </div>
                    </div>
                  </el-collapse-transition>
                </div>

                <!-- 自然语言深度分析结论 (Markdown 渲染 + 打字机流式输出，内容已经 DOMPurify 消毒) -->
                <!-- eslint-disable vue/no-v-html -->
                <div
                  class="narrative-content md-body"
                  v-html="
                    renderMarkdown(
                      safeMarkdownPrefix(msg.typedText != null ? msg.typedText : msg.narrative)
                    )
                  "
                />
                <!-- eslint-enable vue/no-v-html -->

                <!-- 生成式 UI 挂件 (Generative UI Widgets) -->
                <div v-if="msg.widgets && msg.widgets.length" class="widgets-area">
                  <div v-for="widget in msg.widgets" :key="widget.id" class="widget-card">
                    <div class="widget-title">
                      <el-icon><TrendCharts /></el-icon>
                      <span>{{ widget.title }}</span>
                    </div>

                    <!-- ECharts 交互可视化图表组件 (柱状/折线/饼图/面积/环形/玫瑰/雷达/双轴等) -->
                    <GenerativeChartWidget v-if="isChartWidget(widget.type)" :widget="widget" />

                    <!-- 标签演化词云/列表 -->
                    <div
                      v-else-if="widget.type === 'TAG_CLOUD' || widget.type === 'TAG_PILLS'"
                      class="widget-tag-cloud"
                    >
                      <div
                        v-for="(dishItem, dIdx) in widget.data"
                        :key="dIdx"
                        class="dish-tag-group"
                      >
                        <div class="dish-group-title">{{ dishItem.dishName }}：</div>
                        <div class="dish-tags-flow">
                          <el-tag
                            v-for="(tag, tIdx) in dishItem.tags"
                            :key="tIdx"
                            size="small"
                            :type="tag.polarity === 1 ? 'success' : 'danger'"
                            effect="light"
                            class="evolution-tag-badge"
                          >
                            {{ tag.name }}
                            <span class="tag-weight"
                              >({{ tag.polarity === 1 ? '+' : ''
                              }}{{ Number(tag.weight).toFixed(2) }})</span
                            >
                          </el-tag>
                        </div>
                      </div>
                    </div>

                    <!-- 指标聚合看板挂件 -->
                    <div v-else-if="widget.type === 'METRIC_CARDS'" class="widget-metrics-grid">
                      <div v-for="(metric, mIdx) in widget.data" :key="mIdx" class="metric-box">
                        <div class="metric-label">{{ metric.label }}</div>
                        <div class="metric-val" :class="metric.type">{{ metric.value }}</div>
                      </div>
                    </div>
                  </div>
                </div>

                <!-- 跨模块深链接导航 (Deep Link Navigation) -->
                <div v-if="msg.deepLinks && msg.deepLinks.length" class="deep-links-area">
                  <div class="links-title">快捷跳转与操作联动：</div>
                  <div class="links-buttons">
                    <el-button
                      v-for="(link, lIdx) in msg.deepLinks"
                      :key="lIdx"
                      type="primary"
                      plain
                      size="small"
                      :icon="Position"
                      @click="handleDeepLink(link)"
                    >
                      {{ link.title || link.label }}
                    </el-button>
                  </div>
                </div>

                <!-- Excel 批量导入预览（本地构造的助手消息，不走后端 chat 链路） -->
                <div v-if="msg.importPreview" class="import-preview-area">
                  <div class="import-preview-head">
                    <el-icon><Document /></el-icon>
                    <span>Excel 批量导入预览</span>
                    <span v-if="msg.importPreview.fileName" class="import-file-name">
                      {{ msg.importPreview.fileName }}
                    </span>
                  </div>

                  <div class="import-summary-line">
                    共 {{ msg.importPreview.totalRows || 0 }} 行 · 可导入
                    {{ msg.importPreview.validCount || 0 }} 行 · 错误
                    {{ msg.importPreview.errorCount || 0 }} 行
                    <span v-if="msg.importPreview.truncated" class="import-truncated-tip">
                      （已按前 500 行处理）
                    </span>
                  </div>

                  <!-- 表头校验未通过：展示错误且禁止确认 -->
                  <el-alert
                    v-if="msg.importPreview.headerErrors && msg.importPreview.headerErrors.length"
                    type="error"
                    :closable="false"
                    show-icon
                    class="import-header-alert"
                    title="表头校验未通过，请修正表格后重新上传"
                  >
                    <ul class="import-header-error-list">
                      <li v-for="(errText, errIdx) in msg.importPreview.headerErrors" :key="errIdx">
                        {{ errText }}
                      </li>
                    </ul>
                  </el-alert>

                  <template
                    v-if="msg.importPreview.validPreview && msg.importPreview.validPreview.length"
                  >
                    <div class="import-table-title">
                      可导入明细（展示前 {{ msg.importPreview.validPreview.length }} 行）
                    </div>
                    <el-table
                      :data="msg.importPreview.validPreview"
                      size="small"
                      max-height="220"
                      class="import-table"
                    >
                      <el-table-column prop="rowNum" label="行号" width="62" />
                      <el-table-column
                        prop="name"
                        label="名称"
                        min-width="96"
                        show-overflow-tooltip
                      />
                      <el-table-column
                        prop="category"
                        label="分类"
                        width="76"
                        show-overflow-tooltip
                      />
                      <el-table-column label="价格" width="72">
                        <template #default="{ row }">{{ formatPrice(row.price) }}</template>
                      </el-table-column>
                    </el-table>
                  </template>

                  <template
                    v-if="msg.importPreview.errorRows && msg.importPreview.errorRows.length"
                  >
                    <div class="import-table-title is-error">
                      错误行（{{ msg.importPreview.errorRows.length }}）
                    </div>
                    <el-table
                      :data="msg.importPreview.errorRows"
                      size="small"
                      max-height="180"
                      class="import-table"
                      :row-class-name="importErrorRowClassName"
                    >
                      <el-table-column prop="rowNum" label="行号" width="62" />
                      <el-table-column
                        prop="rawName"
                        label="名称"
                        min-width="86"
                        show-overflow-tooltip
                      />
                      <el-table-column
                        prop="reason"
                        label="原因"
                        min-width="110"
                        show-overflow-tooltip
                      />
                    </el-table>
                  </template>

                  <!-- 执行/取消结果 -->
                  <div
                    v-if="msg.importPreview.resolved"
                    class="import-result-line"
                    :class="importResultClass(msg.importPreview)"
                  >
                    <el-icon v-if="msg.importPreview.cancelled"><CircleClose /></el-icon>
                    <el-icon v-else-if="importResultFailed(msg.importPreview)"><Warning /></el-icon>
                    <el-icon v-else><CircleCheck /></el-icon>
                    <span>{{ importResultText(msg.importPreview) }}</span>
                  </div>

                  <div class="import-action-buttons">
                    <el-button
                      type="primary"
                      size="small"
                      :loading="msg.importPreview.confirming"
                      :disabled="importConfirmDisabled(msg.importPreview)"
                      @click="confirmImport(msg)"
                    >
                      确认导入
                    </el-button>
                    <el-button
                      size="small"
                      :disabled="msg.importPreview.confirming || msg.importPreview.resolved"
                      @click="cancelImport(msg)"
                    >
                      取消
                    </el-button>
                  </div>
                </div>

                <!-- 高危操作二次确认卡片（后端 pendingActions 下发） -->
                <div
                  v-if="msg.pendingActions && msg.pendingActions.length"
                  class="pending-actions-area"
                >
                  <div
                    v-for="(action, actionIdx) in msg.pendingActions"
                    :key="action.actionId || actionIdx"
                    class="pending-action-card"
                    :class="{ 'is-high': action.riskLevel === 'HIGH' }"
                  >
                    <div class="pending-action-head">
                      <el-icon class="pending-action-icon"><Warning /></el-icon>
                      <div class="pending-action-summary">{{ action.summary }}</div>
                      <el-tag
                        size="small"
                        effect="dark"
                        round
                        :type="action.riskLevel === 'HIGH' ? 'danger' : 'warning'"
                      >
                        {{ action.riskLevel === 'HIGH' ? '高危操作' : '需确认' }}
                      </el-tag>
                    </div>

                    <div class="pending-action-meta">
                      <span v-if="action.actionType">类型：{{ action.actionType }}</span>
                      <span v-if="action.expireAt"
                        >有效期至 {{ formatExpireAt(action.expireAt) }}</span
                      >
                    </div>

                    <!-- 执行完成后卡片置为已完成，按钮不可再点 -->
                    <div
                      v-if="action.confirmResult || action.cancelled"
                      class="pending-action-result"
                      :class="
                        action.cancelled
                          ? 'is-cancelled'
                          : action.confirmResult.success
                            ? 'is-success'
                            : 'is-fail'
                      "
                    >
                      <el-icon>
                        <CircleClose v-if="action.cancelled" />
                        <CircleCheck v-else-if="action.confirmResult.success" />
                        <Warning v-else />
                      </el-icon>
                      <span v-if="action.cancelled">已取消该操作</span>
                      <span v-else>
                        {{ action.confirmResult.message }}
                        <template v-if="action.confirmResult.affectedCount">
                          （影响 {{ action.confirmResult.affectedCount }} 项）
                        </template>
                      </span>
                    </div>

                    <div class="pending-action-buttons">
                      <el-button
                        type="primary"
                        size="small"
                        :loading="action.busy"
                        :disabled="isActionResolved(action)"
                        @click="confirmPendingAction(msg, action)"
                      >
                        确认执行
                      </el-button>
                      <el-button
                        size="small"
                        :disabled="isActionResolved(action)"
                        @click="cancelPendingAction(msg, action)"
                      >
                        取消
                      </el-button>
                    </div>
                  </div>
                </div>
              </div>
            </div>
          </div>

          <!-- 等待中占位：左侧助手头像 + 思考中组合动画（旋转圆环 + 跳动圆点 + 轮播文案） -->
          <div v-if="loading" class="assistant-row thinking-row">
            <div class="assistant-avatar-badge">
              <el-icon :size="16"><Cpu /></el-icon>
            </div>
            <div class="assistant-card thinking-card">
              <div class="thinking-inner">
                <span class="thinking-ring" />
                <span class="thinking-dots">
                  <span class="thinking-dot" />
                  <span class="thinking-dot" />
                  <span class="thinking-dot" />
                </span>
                <span class="thinking-text">{{ thinkingText }}</span>
              </div>
            </div>
          </div>
        </div>

        <!-- 底部快捷胶囊芯片与浮动输入栏 (参考视觉规范图样) -->
        <div class="drawer-footer-wrapper">
          <!-- 快捷操作胶囊条 (位于输入框上方) -->
          <div class="quick-capsules-bar">
            <div
              v-for="(chip, idx) in presetPrompts"
              :key="idx"
              class="capsule-chip"
              @click="sendPresetPrompt(chip.prompt)"
            >
              <span class="capsule-icon" :style="{ color: chip.color }">{{ chip.icon }}</span>
              <span class="capsule-label">{{ chip.label }}</span>
            </div>
          </div>

          <!-- 语音倾听波形指示器 (仅在语音倾听中展示) -->
          <div v-if="isListening" class="voice-listening-banner">
            <div class="voice-wave-bars">
              <span class="wave-bar bar-1" />
              <span class="wave-bar bar-2" />
              <span class="wave-bar bar-3" />
              <span class="wave-bar bar-4" />
              <span class="wave-bar bar-5" />
            </div>
            <span class="voice-listening-text">正在倾听经营决策诉求... 请说话</span>
            <el-button
              type="danger"
              link
              size="small"
              class="cancel-voice-btn"
              @click="stopSpeechRecognition"
            >
              取消
            </el-button>
          </div>

          <!-- 悬浮胶囊输入栏 -->
          <div class="floating-capsule-input" :class="{ 'is-listening': isListening }">
            <div class="input-prefix-icon">
              <el-icon :size="18"><ChatDotRound /></el-icon>
            </div>
            <input
              v-model="inputPrompt"
              type="text"
              class="capsule-native-input"
              :placeholder="
                isListening ? '正在倾听中，请说话...' : '打字向 AI 提问，或点击话筒语音输入...'
              "
              :disabled="loading"
              @keydown.enter.prevent="sendMessage"
            />
            <!-- 浏览器原生语音识别麦克风按钮 -->
            <button
              type="button"
              class="capsule-mic-btn"
              :class="{ 'is-listening': isListening }"
              :disabled="loading"
              :title="
                isListening
                  ? '点击停止语音输入'
                  : speechSupported
                    ? '语音输入经营决策指令'
                    : '当前环境暂不支持语音识别'
              "
              @click="toggleSpeechRecognition"
            >
              <el-icon :size="16"><Microphone /></el-icon>
            </button>
            <!-- Excel 批量导入菜品入口 -->
            <button
              type="button"
              class="capsule-upload-btn"
              :disabled="loading || importing"
              :title="importing ? '正在解析 Excel...' : '上传 .xlsx 批量导入菜品'"
              @click="triggerImportFilePicker"
            >
              <el-icon v-if="!importing" :size="16"><Upload /></el-icon>
              <el-icon v-else :size="16" class="is-loading"><Loading /></el-icon>
            </button>
            <input
              ref="fileInputRef"
              type="file"
              accept=".xlsx"
              class="capsule-file-input"
              @change="onFileSelected"
            />
            <button
              class="capsule-send-btn"
              :class="{ active: inputPrompt.trim().length > 0 && !loading }"
              :disabled="!inputPrompt.trim() || loading"
              @click="sendMessage"
            >
              <el-icon v-if="!loading" :size="16"><Position /></el-icon>
              <el-icon v-else :size="16" class="is-loading"><Loading /></el-icon>
            </button>
          </div>
        </div>
      </div>
    </el-drawer>
  </div>
</template>

<script setup>
import { ref, reactive, computed, watch, nextTick, onMounted, onUnmounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElNotification } from 'element-plus'
import {
  MagicStick,
  Cpu,
  Search,
  TrendCharts,
  Position,
  ArrowDown,
  ArrowUp,
  Loading,
  ChatDotRound,
  Delete,
  Microphone,
  Upload,
  Document,
  Warning,
  CircleCheck,
  CircleClose
} from '@element-plus/icons-vue'
import api, { sendOwnerCopilotChat, streamCopilotSSE } from '../../api'
import { renderMarkdown } from '../../utils/markdown'
import { pickThinkingPhrases, phraseForTool } from '../../utils/thinkingPhrases'
import GenerativeChartWidget from './GenerativeChartWidget.vue'

const router = useRouter()
const drawerVisible = ref(false)
const loading = ref(false)
const isListening = ref(false)
let recognition = null

// 抽屉宽度自适应：小屏（<768px）用近全屏宽度，桌面端保持固定 520px
const windowWidth = ref(typeof window !== 'undefined' ? window.innerWidth : 1280)
const drawerSize = computed(() => (windowWidth.value < 768 ? '94%' : '520px'))
const handleWindowResize = () => {
  windowWidth.value = window.innerWidth
}

const getSpeechRecognitionClass = () => {
  if (typeof window === 'undefined') return null
  return window.SpeechRecognition || window.webkitSpeechRecognition || null
}

const speechSupported = ref(Boolean(getSpeechRecognitionClass()))
const inputPrompt = ref('')
const chatScrollRef = ref(null)

// 多轮会话ID：同一抽屉会话内持续回传，驱动后端 DB 长期记忆
const conversationId = ref(null)

const presetPrompts = [
  {
    label: '菜品销量排行',
    icon: '🔥',
    color: '#ef4444',
    prompt: '帮我统计这两天的销量高菜品和哪些菜品新增了哪些评论'
  },
  {
    label: '跑单损耗对账',
    icon: '⚠️',
    color: '#f59e0b',
    prompt: '查看今日异常损耗与跑单对账'
  },
  {
    label: '桌台状态全景',
    icon: '🍽️',
    color: '#3b82f6',
    prompt: '分析当前各桌台就餐状态'
  },
  {
    label: '主厨改良建议',
    icon: '👨‍🍳',
    color: '#10b981',
    prompt: '生成主厨菜品改良建议'
  }
]

const messages = ref([
  {
    role: 'assistant',
    narrative:
      '您好！我是您的 **智味经营 AI 专属顾问**。\n\n我已连通全店 **点单系统、后厨工单、评价时效演化中心与桌台状态机**。您可以直接用自然语言向我提问，我将自动调度多智能体完成跨业务查询并生成可视化分析看板！',
    thoughtSteps: [],
    widgets: [],
    deepLinks: [
      { label: '查看菜品管理', path: '/owner/dishes' },
      { label: '查看桌台全景', path: '/owner/tables' }
    ],
    showThoughts: false
  }
])

const toggleDrawer = () => {
  drawerVisible.value = !drawerVisible.value
}

const clearMessages = () => {
  // 清空对话时终止所有进行中的点亮/打字机动画
  clearAllMessageTimers()
  conversationId.value = null
  messages.value = [
    {
      role: 'assistant',
      narrative: '已清空对话。您可以直接在下方快捷胶囊中点击常用指令，或输入经营分析诉求！',
      thoughtSteps: [],
      widgets: [],
      deepLinks: [
        { label: '查看菜品管理', path: '/owner/dishes' },
        { label: '查看桌台全景', path: '/owner/tables' }
      ],
      showThoughts: false
    }
  ]
}

const sendPresetPrompt = (text) => {
  inputPrompt.value = text
  sendMessage()
}

const scrollToBottom = () => {
  nextTick(() => {
    if (chatScrollRef.value) {
      chatScrollRef.value.scrollTop = chatScrollRef.value.scrollHeight
    }
  })
}

/* ================= 等待态「思考中」轮播文案（场景化文案池） ================= */
// 当前轮播文案池，由 startThinkingRotation(phrases) 按提问场景注入
const thinkingTexts = ref(pickThinkingPhrases(''))
const thinkingText = ref(thinkingTexts.value[0])
let thinkingTimer = null

const startThinkingRotation = (phrases) => {
  stopThinkingRotation()
  thinkingTexts.value = Array.isArray(phrases) && phrases.length ? phrases : pickThinkingPhrases('')
  thinkingText.value = thinkingTexts.value[0]
  let idx = 0
  // 每 1.8s 轮播一条等待文案，响应返回或组件卸载时清除
  thinkingTimer = setInterval(() => {
    idx = (idx + 1) % thinkingTexts.value.length
    thinkingText.value = thinkingTexts.value[idx]
  }, 1800)
}

const stopThinkingRotation = () => {
  if (thinkingTimer) {
    clearInterval(thinkingTimer)
    thinkingTimer = null
  }
}

/* ============ 打字机中间态保护 ============ */
// 打字机前缀可能停在 ** 未闭合处，此时 marked 会把定界符当字面量渲染出星号。
// 渲染前移除悬挂的 ** 标记（只删 2 个符号、保留文字），闭合后再整体加粗，避免闪星号。
const safeMarkdownPrefix = (text) => {
  if (!text) return text
  const count = (text.match(/\*\*/g) || []).length
  if (count % 2 === 0) return text
  const idx = text.lastIndexOf('**')
  return text.slice(0, idx) + text.slice(idx + 2)
}

/* ============ 自适应打字机（借鉴 aichat 模板 createTypewriter） ============ */
// 16ms tick（~60fps），按缓冲积压量动态调速：积压越多每 tick 吐字越多，但永不一次性全吐
const createAdaptiveTypewriter = () => {
  let buffer = ''
  let timer = null
  let callback = null
  const TICK_INTERVAL = 16
  // 缓冲积压每 80 字提升 1 字/tick，每 tick 上限 4 字（约 250 字/秒，600 字约 2.4 秒打完）
  const SPEED_DIVISOR = 80
  const MAX_CHARS_PER_TICK = 4

  function start(cb) {
    callback = cb
    timer = setInterval(() => {
      if (buffer.length > 0 && callback) {
        const count = Math.min(
          MAX_CHARS_PER_TICK,
          Math.max(1, Math.ceil(buffer.length / SPEED_DIVISOR))
        )
        const text = buffer.slice(0, count)
        buffer = buffer.slice(count)
        callback(text)
      }
    }, TICK_INTERVAL)
  }

  function add(text) {
    buffer += text
  }

  function stop() {
    if (timer) {
      clearInterval(timer)
      timer = null
    }
  }

  function flush() {
    const remaining = buffer
    buffer = ''
    return remaining
  }

  return { start, add, stop, flush }
}

/* ============ 思维链逐步点亮 + 打字机流式输出（非流式降级路径用） ============ */
// 定时器统一存模块级 Map（不挂在消息对象上，避免被响应式系统 observe）
const stepTimerMap = new Map()
const typeTimerMap = new Map()

// 渲染思维链时只展示已点亮的前 revealedSteps 步
const visibleSteps = (msg) => {
  if (!msg.thoughtSteps || !msg.thoughtSteps.length) return []
  const count = typeof msg.revealedSteps === 'number' ? msg.revealedSteps : msg.thoughtSteps.length
  return msg.thoughtSteps.slice(0, count)
}

// 挂件分发：凡是以 _CHART 结尾的类型（BAR/LINE/PIE/AREA/HBAR/DONUT/ROSE/RADAR/DUAL_AXIS）
// 统一交给 GenerativeChartWidget 渲染，避免新增图表类型被漏掉
const isChartWidget = (type) => typeof type === 'string' && type.endsWith('_CHART')

// 思维链逐步点亮：每 350ms 点亮一步，全部点亮后开始打字机输出
const startStepReveal = (msg) => {
  const steps = msg.thoughtSteps || []
  if (!steps.length) {
    // 无思维链时直接进入打字机
    startTypewriter(msg)
    return
  }
  msg.revealedSteps = 0
  const timer = setInterval(() => {
    if (msg.revealedSteps < steps.length) {
      msg.revealedSteps += 1
      scrollToBottom()
    }
    if (msg.revealedSteps >= steps.length) {
      clearInterval(timer)
      stepTimerMap.delete(msg)
      startTypewriter(msg)
    }
  }, 350)
  stepTimerMap.set(msg, timer)
}

// 打字机：每 24ms 追加 2~3 个字符，当前子串经 renderMarkdown 渲染
const startTypewriter = (msg) => {
  const full = typeof msg.narrative === 'string' ? msg.narrative : ''
  if (!full) {
    // narrative 为空则跳过打字，直接显示
    msg.typedText = ''
    return
  }
  msg.typedText = ''
  let pos = 0
  const timer = setInterval(() => {
    pos = Math.min(full.length, pos + 2 + Math.floor(Math.random() * 2))
    msg.typedText = full.slice(0, pos)
    // 打字期间保持滚动到底部
    scrollToBottom()
    if (pos >= full.length) {
      clearInterval(timer)
      typeTimerMap.delete(msg)
      msg.typedText = full
    }
  }, 24)
  typeTimerMap.set(msg, timer)
}

// 清空所有消息相关定时器（发新消息 / 清空对话 / 组件卸载时调用）
const clearAllMessageTimers = () => {
  stepTimerMap.forEach((timer) => clearInterval(timer))
  stepTimerMap.clear()
  typeTimerMap.forEach((timer, msg) => {
    clearInterval(timer)
    // 未完成的打字机直接补全为完整文本，避免停留在半截内容
    if (msg && typeof msg.narrative === 'string') {
      msg.typedText = msg.narrative
    }
  })
  typeTimerMap.clear()
}

const initSpeechRecognition = () => {
  const SpeechRecognitionClass = getSpeechRecognitionClass()
  if (!SpeechRecognitionClass) return null

  const rec = new SpeechRecognitionClass()
  rec.lang = 'zh-CN'
  rec.continuous = false
  rec.interimResults = false
  rec.maxAlternatives = 1

  rec.onstart = () => {
    isListening.value = true
    ElNotification({
      title: '语音输入已启动',
      message: '正在倾听，请说出经营决策指令（如：统计近两日高销量菜品）...',
      type: 'info',
      duration: 2500,
      position: 'bottom-right'
    })
  }

  rec.onresult = (event) => {
    isListening.value = false
    const results = event.results
    if (results && results.length > 0 && results[0].length > 0) {
      const transcript = results[0][0].transcript?.trim() || ''
      if (transcript) {
        inputPrompt.value = transcript
        sendMessage()
      }
    }
  }

  rec.onerror = (event) => {
    isListening.value = false
    recognition = null
    console.warn('[OwnerCopilot] Speech recognition error:', event.error)
    if (event.error === 'no-speech') {
      ElMessage.warning('未检测到语音输入，请靠近麦克风后重试。')
    } else if (event.error === 'not-allowed' || event.error === 'service-not-allowed') {
      ElMessage.error('麦克风权限被拒绝，请在浏览器地址栏允许麦克风访问权限。')
    } else if (event.error === 'network') {
      ElMessage.warning('语音识别网络连接超时，请直接打字提问。')
    } else if (event.error === 'audio-capture') {
      ElMessage.error('未找到可用麦克风硬件设备，请检查连接。')
    } else if (event.error !== 'aborted') {
      ElMessage.warning(`语音识别异常 (${event.error})，请重试或打字输入。`)
    }
  }

  rec.onend = () => {
    isListening.value = false
    recognition = null
  }

  return rec
}

const startSpeechRecognition = () => {
  if (loading.value) return

  try {
    if (recognition) {
      try {
        recognition.abort()
      } catch (_e) {}
      recognition = null
    }

    recognition = initSpeechRecognition()
    if (recognition) {
      recognition.start()
    } else {
      ElMessage.warning('无法初始化语音识别模块，请刷新后重试。')
    }
  } catch (err) {
    console.error('[OwnerCopilot] Failed to start speech recognition:', err)
    isListening.value = false
    ElMessage.warning('启动语音识别失败，请检查浏览器权限。')
  }
}

const stopSpeechRecognition = () => {
  if (recognition) {
    try {
      recognition.stop()
    } catch (_e) {}
    recognition = null
  }
  isListening.value = false
}

const toggleSpeechRecognition = () => {
  if (loading.value) return

  if (!speechSupported.value) {
    ElMessage.warning(
      '当前浏览器暂不支持 Web Speech API 语音识别，建议使用 Chrome 或 Edge 浏览器访问。'
    )
    return
  }

  if (isListening.value) {
    stopSpeechRecognition()
    return
  }

  startSpeechRecognition()
}

/* ============ 店主端：Excel 批量导入菜品 + 高危操作二次确认 ============ */
// 后端统一用 storeId 定位门店，店主端默认门店 1（与 chat 链路保持一致）
const OWNER_STORE_ID = 1
const fileInputRef = ref(null)
const importing = ref(false)

// 打开发送 Excel 选择器（原生 input，不引入额外依赖）
const triggerImportFilePicker = () => {
  if (importing.value) return
  if (fileInputRef.value) fileInputRef.value.click()
}

// 导入预览以本地构造的助手消息插入会话（不走后端 chat 链路）
const pushImportPreviewMessage = (preview, fileName) => {
  messages.value.push({
    role: 'assistant',
    narrative: '',
    typedText: '',
    thoughtSteps: [],
    widgets: [],
    deepLinks: [],
    showThoughts: false,
    pendingActions: [],
    importPreview: {
      ...preview,
      fileName: fileName || '',
      confirming: false,
      resolved: false,
      cancelled: false,
      result: null
    }
  })
  scrollToBottom()
}

// 选择 Excel 文件 → 调导入预览接口 → 渲染成助手消息
const onFileSelected = async (event) => {
  const input = event && event.target ? event.target : null
  const file = input && input.files && input.files[0] ? input.files[0] : null
  // 立即重置 input 值，保证再次选择同一文件也能触发 change 事件
  if (input) input.value = ''
  if (!file) return

  if (!file.name || !file.name.toLowerCase().endsWith('.xlsx')) {
    ElMessage.error('仅支持 .xlsx 格式的 Excel 文件，请另存为 xlsx 后重试')
    return
  }

  importing.value = true
  try {
    const formData = new FormData()
    formData.append('file', file)
    formData.append('storeId', String(OWNER_STORE_ID))
    // api 已配置 baseURL + JWT 拦截器；multipart 的 boundary 由浏览器自动补齐
    const res = await api.post('/owner/copilot/import', formData, {
      headers: { 'Content-Type': 'multipart/form-data' }
    })
    const preview = (res && res.data) || {}
    pushImportPreviewMessage(preview, file.name)
    if (!preview.actionId) {
      ElMessage.warning('导入预览已生成，但后端未返回 actionId，无法执行导入')
    } else if (!preview.validCount) {
      ElMessage.warning('未解析到可导入的菜品行，请检查表头与数据格式')
    }
  } catch (err) {
    ElMessage.error('Excel 解析失败：' + ((err && err.message) || '网络异常'))
  } finally {
    importing.value = false
  }
}

// 确认 / 取消共用同一动作端点，仅 operation 不同
const callCopilotAction = (actionId, operation) =>
  api.post(`/owner/copilot/action/${operation}`, {
    actionId,
    storeId: OWNER_STORE_ID
  })

/* ---------- 导入预览：交互态辅助 ---------- */
const importConfirmDisabled = (preview) => {
  if (!preview) return true
  if (preview.confirming || preview.resolved) return true
  if (Array.isArray(preview.headerErrors) && preview.headerErrors.length) return true
  return !preview.actionId || !(preview.validCount > 0)
}

const importResultClass = (preview) => {
  if (!preview || !preview.resolved) return ''
  if (preview.cancelled) return 'is-cancelled'
  const result = preview.result || {}
  return result.success === false ? 'is-fail' : 'is-success'
}

const importResultFailed = (preview) => {
  if (!preview || !preview.resolved || preview.cancelled) return false
  return Boolean(preview.result && preview.result.success === false)
}

const importResultText = (preview) => {
  if (!preview) return ''
  if (preview.cancelled) return '已取消本次导入'
  const result = preview.result || {}
  const affected =
    typeof result.affectedCount === 'number' ? result.affectedCount : preview.validCount || 0
  const title = result.message || (result.success === false ? '导入失败' : '导入完成')
  return `${title}（影响 ${affected} 道菜）`
}

const handleImportAction = async (msg, operation) => {
  const preview = msg && msg.importPreview
  if (!preview || preview.confirming || preview.resolved) return
  if (
    operation === 'confirm' &&
    Array.isArray(preview.headerErrors) &&
    preview.headerErrors.length
  ) {
    ElMessage.warning('表头校验未通过，请修正表格后重新上传')
    return
  }
  if (!preview.actionId) {
    ElMessage.error('缺少待确认动作 ID，请重新上传 Excel')
    return
  }

  preview.confirming = true
  try {
    const res = await callCopilotAction(preview.actionId, operation)
    if (operation === 'confirm') {
      const result = (res && res.data) || {}
      const affected =
        typeof result.affectedCount === 'number' ? result.affectedCount : preview.validCount || 0
      const success = result.success !== false
      preview.result = {
        success,
        message: result.message || (success ? '导入完成' : '导入失败'),
        affectedCount: affected
      }
      preview.resolved = true
      msg.actionResolved = {
        actionId: preview.actionId,
        success,
        message: preview.result.message,
        affectedCount: affected
      }
      if (success) {
        ElMessage.success(preview.result.message)
      } else {
        ElMessage.error(preview.result.message)
      }
    } else {
      preview.resolved = true
      preview.cancelled = true
      ElMessage.info('已取消本次导入')
    }
  } catch (err) {
    ElMessage.error(
      (operation === 'confirm' ? '确认导入失败：' : '取消导入失败：') +
        ((err && err.message) || '网络异常')
    )
  } finally {
    preview.confirming = false
  }
}

const confirmImport = (msg) => handleImportAction(msg, 'confirm')
const cancelImport = (msg) => handleImportAction(msg, 'cancel')

/* ---------- 聊天响应中的高危操作待确认卡片 ---------- */
const pickPendingActions = (data) => {
  if (!data) return []
  if (Array.isArray(data.pendingActions)) return data.pendingActions
  if (data.pendingActions && typeof data.pendingActions === 'object') return [data.pendingActions]
  if (data.pendingAction && typeof data.pendingAction === 'object') return [data.pendingAction]
  return []
}

// 补齐本地交互态字段（busy / confirmResult / cancelled），避免模板直接依赖后端字段
const normalizePendingActions = (list) => {
  if (!Array.isArray(list)) return []
  return list
    .filter((item) => item && typeof item === 'object')
    .map((item) => ({
      actionId: item.actionId,
      actionType: item.actionType || '',
      summary: item.summary || '待确认的高危操作',
      riskLevel: item.riskLevel === 'HIGH' ? 'HIGH' : 'NORMAL',
      expireAt: item.expireAt || '',
      busy: false,
      confirmResult: null,
      cancelled: false
    }))
}

// 仅在响应确实携带待确认动作时覆盖，避免 done 帧无该字段时清空已渲染卡片
const applyPendingActions = (msg, data) => {
  if (!msg) return
  const normalized = normalizePendingActions(pickPendingActions(data))
  if (normalized.length) msg.pendingActions = normalized
}

const isActionResolved = (action) => Boolean(action && (action.confirmResult || action.cancelled))

const handlePendingAction = async (msg, action, operation) => {
  if (!action || action.busy || isActionResolved(action)) return
  if (!action.actionId) {
    ElMessage.error('缺少待确认动作 ID，无法执行该操作')
    return
  }

  action.busy = true
  try {
    const res = await callCopilotAction(action.actionId, operation)
    if (operation === 'confirm') {
      const result = (res && res.data) || {}
      const success = result.success !== false
      action.confirmResult = {
        success,
        message: result.message || (success ? '执行成功' : '执行失败'),
        affectedCount: typeof result.affectedCount === 'number' ? result.affectedCount : 0
      }
      if (msg) {
        msg.actionResolved = {
          actionId: action.actionId,
          success,
          message: action.confirmResult.message,
          affectedCount: action.confirmResult.affectedCount
        }
      }
      if (success) {
        ElMessage.success(action.confirmResult.message)
      } else {
        ElMessage.error(action.confirmResult.message)
      }
    } else {
      action.cancelled = true
      if (msg) {
        msg.actionResolved = {
          actionId: action.actionId,
          success: false,
          message: '已取消该操作',
          affectedCount: 0
        }
      }
      ElMessage.info('已取消该操作')
    }
  } catch (err) {
    ElMessage.error(
      (operation === 'confirm' ? '确认执行失败：' : '取消失败：') +
        ((err && err.message) || '网络异常')
    )
  } finally {
    action.busy = false
  }
}

const confirmPendingAction = (msg, action) => handlePendingAction(msg, action, 'confirm')
const cancelPendingAction = (msg, action) => handlePendingAction(msg, action, 'cancel')

/* ---------- 展示格式化 ---------- */
const formatExpireAt = (value) => {
  if (!value) return ''
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return String(value)
  const pad = (n) => String(n).padStart(2, '0')
  return `${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(
    date.getMinutes()
  )}`
}

const formatPrice = (value) => {
  const num = Number(value)
  if (Number.isFinite(num)) return num.toFixed(2)
  return value === null || value === undefined || value === '' ? '-' : String(value)
}

// 错误行整行浅红底高亮
const importErrorRowClassName = () => 'import-error-row'

const sendMessage = async () => {
  const query = inputPrompt.value.trim()
  if (!query || loading.value) return

  if (isListening.value) {
    stopSpeechRecognition()
  }

  // 发新消息前终止上一条消息可能仍在进行的思维链点亮与打字机动画
  clearAllMessageTimers()

  messages.value.push({
    role: 'user',
    content: query
  })
  inputPrompt.value = ''
  loading.value = true
  // 启动「思考中」轮播文案（按提问场景选择文案池）
  startThinkingRotation(pickThinkingPhrases(query))
  scrollToBottom()

  // 流式路径：先推入空助手消息占位，thought 帧即推即亮，message 帧驱动自适应打字机
  const assistantMsg = reactive({
    role: 'assistant',
    narrative: '',
    typedText: '',
    thoughtSteps: [],
    widgets: [],
    deepLinks: [],
    pendingActions: [],
    showThoughts: true,
    revealedSteps: 0,
    streaming: true
  })
  messages.value.push(assistantMsg)
  scrollToBottom()

  // 自适应打字机：message 帧到达后把 narrative 喂进缓冲，按积压量动态调速
  const typewriter = createAdaptiveTypewriter()
  let typewriterStarted = false
  let targetText = '' // 本轮已收到的完整回答文本
  let streamEnded = false // 流是否已结束（收到 done 或异常）
  let typingFinalized = false

  // 自然收尾：等打字机把已收到的全部文本输出完毕再调用（关键：不能在流结束时就 flush，
  // 否则 message 帧与 done 帧同批到达会让动画刚启动就被掐断，表现为「整段瞬间全出」）
  const finalizeTyping = () => {
    if (typingFinalized) return
    typingFinalized = true
    typewriter.stop()
    assistantMsg.typedText = targetText
    assistantMsg.narrative = targetText
    assistantMsg.streaming = false
  }

  // 立即收尾（异常/降级路径）：不等待动画，直接补全完整文本
  const finishTypewriter = () => {
    if (typingFinalized) return
    typingFinalized = true
    const remaining = typewriter.flush()
    if (remaining) {
      assistantMsg.typedText += remaining
    }
    typewriter.stop()
    if (targetText) {
      assistantMsg.typedText = targetText
      assistantMsg.narrative = targetText
    }
    assistantMsg.streaming = false
  }

  const startTypewriterIfNeeded = () => {
    if (typewriterStarted) return
    typewriterStarted = true
    typewriter.start((text) => {
      assistantMsg.typedText += text
      scrollToBottom()
      // 流已结束且缓冲已空、已输出全部文本 → 自然收尾
      if (streamEnded && assistantMsg.typedText.length >= targetText.length) {
        finalizeTyping()
      }
    })
  }

  try {
    for await (const chunk of streamCopilotSSE('/owner/copilot/chat/stream', {
      message: query,
      storeId: 1,
      conversationId: conversationId.value || undefined
    })) {
      if (chunk.type === 'thought') {
        // 每轮工具调用真实完成即推送：立即点亮（真实实时，非演示节奏）
        const step = chunk.content
        if (step && typeof step === 'object') {
          assistantMsg.thoughtSteps.push(step)
          assistantMsg.revealedSteps = assistantMsg.thoughtSteps.length
          // 真实工具名命中映射时，立即把等待文案切为该工具语义
          const toolPhrase = phraseForTool(step.toolName)
          if (toolPhrase) {
            thinkingText.value = toolPhrase
          }
          scrollToBottom()
        }
      } else if (chunk.type === 'message') {
        // 最终回答帧（整帧 narrative 字符串）：喂进打字机缓冲，由动画逐字播出
        const narrative = typeof chunk.content === 'string' ? chunk.content : ''
        targetText = narrative
        assistantMsg.narrative = narrative
        if (narrative) {
          startTypewriterIfNeeded()
          typewriter.add(narrative)
        }
      } else if (chunk.type === 'done') {
        // 完整载荷落地（widgets/deepLinks/lineage 等）
        const data = typeof chunk.content === 'object' && chunk.content ? chunk.content : {}
        if (data.conversationId) {
          conversationId.value = data.conversationId
        }
        if (Array.isArray(data.generativeWidgets)) {
          assistantMsg.widgets = data.generativeWidgets
        }
        if (Array.isArray(data.deepLinks)) {
          assistantMsg.deepLinks = data.deepLinks
        }
        // 高危操作待确认卡片（可能为多张）
        applyPendingActions(assistantMsg, data)
      } else if (chunk.type === 'error') {
        throw new Error(typeof chunk.content === 'string' ? chunk.content : '智能体服务异常')
      }
    }

    // 流已结束：不立即 flush，交给打字机自然播完（回调内检测到全部输出后收尾）
    streamEnded = true
    if (!targetText) {
      targetText = '分析完成。'
      assistantMsg.narrative = targetText
      assistantMsg.typedText = targetText
      finalizeTyping()
    } else if (!typewriterStarted || assistantMsg.typedText.length >= targetText.length) {
      // 打字机未启动或已输出完毕 → 立即收尾
      finalizeTyping()
    }
  } catch (err) {
    // 流式异常降级：回退旧非流式接口重试一次
    finishTypewriter()
    assistantMsg.streaming = false
    console.warn('[OwnerCopilot] 流式链路异常，降级非流式接口:', err.message)
    try {
      const res = await sendOwnerCopilotChat({
        message: query,
        storeId: 1,
        conversationId: conversationId.value || undefined
      })
      const data = res.data || {}
      if (data.conversationId) {
        conversationId.value = data.conversationId
      }
      // 移除流式占位消息，走既有一次性渲染+动画路径
      const idx = messages.value.indexOf(assistantMsg)
      if (idx >= 0) messages.value.splice(idx, 1)
      messages.value.push({
        role: 'assistant',
        narrative: data.narrative || '分析完成。',
        thoughtSteps: data.thoughtSteps || [],
        widgets: data.generativeWidgets || [],
        deepLinks: data.deepLinks || [],
        pendingActions: normalizePendingActions(pickPendingActions(data)),
        showThoughts: true,
        revealedSteps: 0,
        typedText: ''
      })
      startStepReveal(messages.value[messages.value.length - 1])
    } catch (fallbackErr) {
      const idx = messages.value.indexOf(assistantMsg)
      if (idx >= 0) messages.value.splice(idx, 1)
      messages.value.push({
        role: 'assistant',
        narrative: '抱歉，调度多智能体工具时发生异常：' + (fallbackErr.message || '网络通讯超时'),
        thoughtSteps: [],
        widgets: [],
        deepLinks: [],
        showThoughts: false,
        revealedSteps: 0,
        typedText: ''
      })
      startStepReveal(messages.value[messages.value.length - 1])
    }
  } finally {
    loading.value = false
    // 响应返回，停止轮播文案
    stopThinkingRotation()
    scrollToBottom()
  }
}

const handleDeepLink = (link) => {
  if (!link || !link.path) return
  drawerVisible.value = false
  router.push({
    path: link.path,
    query: link.query || {}
  })
}

watch(drawerVisible, (visible) => {
  if (!visible && isListening.value) {
    stopSpeechRecognition()
  }
})

onMounted(() => {
  // 监听窗口尺寸变化，驱动抽屉宽度自适应
  window.addEventListener('resize', handleWindowResize)
})

onUnmounted(() => {
  window.removeEventListener('resize', handleWindowResize)
  // 组件卸载时清理所有轮播/点亮/打字机定时器
  stopThinkingRotation()
  clearAllMessageTimers()
  if (recognition) {
    try {
      recognition.abort()
    } catch (_e) {}
    recognition = null
  }
})
</script>

<style scoped>
.copilot-container {
  position: relative;
}

/* 悬浮圆形触发按钮 (参考腾讯云智能助手风格) */
.copilot-floating-trigger {
  position: fixed;
  right: 28px;
  bottom: 36px;
  z-index: 2100;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  width: 62px;
  height: 62px;
  border-radius: 50%;
  background: linear-gradient(135deg, #3b82f6 0%, #1d4ed8 100%);
  box-shadow: 0 8px 24px rgba(37, 99, 235, 0.35);
  cursor: pointer;
  transition: all 0.25s cubic-bezier(0.4, 0, 0.2, 1);
  color: #fff;
}

.copilot-floating-trigger:hover {
  transform: translateY(-3px) scale(1.06);
  box-shadow: 0 12px 28px rgba(37, 99, 235, 0.45);
}

.trigger-avatar-wrapper {
  position: relative;
  display: flex;
  align-items: center;
  justify-content: center;
}

.trigger-icon {
  animation: pulse-rotate 4s infinite linear;
}

@keyframes pulse-rotate {
  0% {
    transform: rotate(0deg);
  }
  50% {
    transform: rotate(10deg);
  }
  100% {
    transform: rotate(0deg);
  }
}

.trigger-badge {
  position: absolute;
  top: -2px;
  right: -2px;
  width: 9px;
  height: 9px;
  border-radius: 50%;
  background-color: #10b981;
  border: 2px solid #fff;
  box-shadow: 0 0 6px #10b981;
}

.trigger-label {
  font-size: 10px;
  font-weight: 500;
  margin-top: 2px;
  letter-spacing: 0.5px;
}

/* 抽屉容器圆角与阴影规范 (参考微信图样现代卡片抽屉) */
:deep(.el-drawer) {
  border-top-left-radius: 20px !important;
  border-bottom-left-radius: 20px !important;
  overflow: hidden !important;
  box-shadow: -8px 0 32px rgba(15, 23, 42, 0.12) !important;
}

:deep(.el-drawer__header) {
  margin-bottom: 0 !important;
  padding: 10px 20px 12px 20px !important;
  border-bottom: 1px solid #f1f5f9;
  background: #ffffff;
}

:deep(.el-drawer__body) {
  padding: 0 !important;
  display: flex;
  flex-direction: column;
  overflow: hidden;
  background-color: #f8fafc;
}

/* 抽屉头部 */
.drawer-header-custom {
  display: flex;
  flex-direction: column;
  width: 100%;
}

.drawer-drag-handle {
  width: 38px;
  height: 4px;
  border-radius: 999px;
  background: #cbd5e1;
  margin: 0 auto 10px auto;
}

.header-main-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  width: 100%;
}

.header-left {
  display: flex;
  align-items: center;
  gap: 12px;
}

.header-avatar {
  position: relative;
  width: 38px;
  height: 38px;
  border-radius: 10px;
  background: linear-gradient(135deg, #eff6ff 0%, #dbeafe 100%);
  color: #2563eb;
  display: flex;
  align-items: center;
  justify-content: center;
  box-shadow: 0 2px 8px rgba(37, 99, 235, 0.15);
}

.avatar-glow-dot {
  position: absolute;
  bottom: -1px;
  right: -1px;
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: #10b981;
  border: 1.5px solid #ffffff;
  box-shadow: 0 0 6px rgba(16, 185, 129, 0.8);
}

.header-text-group {
  display: flex;
  flex-direction: column;
}

.header-title {
  font-size: 15px;
  font-weight: 600;
  color: #1e293b;
}

.header-subtitle {
  font-size: 11px;
  color: #64748b;
  margin-top: 2px;
}

.header-right {
  display: flex;
  align-items: center;
  gap: 8px;
}

.header-clear-btn {
  color: #94a3b8;
  transition: color 0.2s;
}

.header-clear-btn:hover {
  color: #ef4444;
}

/* 抽屉主体 */
.drawer-body {
  display: flex;
  flex-direction: column;
  height: 100%;
  overflow: hidden;
}

/* 对话消息区 */
.chat-messages {
  flex: 1;
  overflow-y: auto;
  padding: 16px;
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.message-wrapper.user {
  align-self: flex-end;
  max-width: 85%;
}

.user-bubble {
  background: linear-gradient(135deg, #2563eb 0%, #1d4ed8 100%);
  color: #fff;
  padding: 10px 14px;
  border-radius: 14px 14px 2px 14px;
  font-size: 14px;
  line-height: 1.5;
  box-shadow: 0 4px 12px rgba(37, 99, 235, 0.2);
  word-break: break-word;
}

.message-wrapper.assistant {
  align-self: flex-start;
  width: 100%;
}

.assistant-row {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  width: 100%;
}

.assistant-avatar-badge {
  width: 32px;
  height: 32px;
  border-radius: 50%;
  background: linear-gradient(135deg, #10b981 0%, #059669 100%);
  color: #ffffff;
  display: flex;
  align-items: center;
  justify-content: center;
  box-shadow: 0 2px 8px rgba(16, 185, 129, 0.25);
  flex-shrink: 0;
  margin-top: 2px;
}

.assistant-card {
  flex: 1;
  background: #ffffff;
  border: 1px solid #e2e8f0;
  border-radius: 14px;
  padding: 14px;
  box-shadow: 0 4px 16px rgba(0, 0, 0, 0.04);
  transition: box-shadow 0.2s;
}

/* 结构化卡片标题区域 (参考微信视觉参考图) */
.assistant-card-header {
  display: flex;
  align-items: center;
  gap: 10px;
  padding-bottom: 10px;
  margin-bottom: 10px;
  border-bottom: 1px solid #f1f5f9;
}

.card-badge-square {
  width: 36px;
  height: 36px;
  border-radius: 8px;
  background: linear-gradient(135deg, #0284c7 0%, #0369a1 100%);
  color: #ffffff;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 12px;
  font-weight: 700;
  letter-spacing: 0.5px;
  flex-shrink: 0;
  box-shadow: 0 2px 6px rgba(2, 132, 199, 0.25);
}

.card-badge-info {
  display: flex;
  flex-direction: column;
}

.card-badge-title {
  font-size: 13px;
  font-weight: 600;
  color: #0f172a;
}

.card-badge-meta {
  font-size: 11px;
  color: #64748b;
  margin-top: 1px;
}

/* 思维链 */
.thought-chain {
  background: #f8fafc;
  border: 1px solid #e2e8f0;
  border-radius: 8px;
  margin-bottom: 12px;
  overflow: hidden;
}

.thought-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 8px 12px;
  background: #f1f5f9;
  cursor: pointer;
  font-size: 12px;
  color: #475569;
  font-weight: 500;
}

.thought-header-left {
  display: flex;
  align-items: center;
  gap: 6px;
}

.thought-steps-content {
  padding: 8px 12px;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.thought-step-item {
  display: flex;
  gap: 8px;
  align-items: flex-start;
  font-size: 12px;
  border-left: 2px solid #3b82f6;
  padding-left: 8px;
  /* 思维链逐步点亮时新步骤淡入动画 */
  animation: fade-in-up 0.3s ease both;
}

.step-badge {
  background: #e0f2fe;
  color: #0369a1;
  padding: 1px 4px;
  border-radius: 4px;
  font-size: 11px;
}

.step-title {
  font-weight: 600;
  color: #1e293b;
}

.step-cost {
  color: #94a3b8;
  font-size: 10px;
  margin-left: 4px;
}

.step-desc {
  color: #64748b;
  margin-top: 2px;
}

.step-tool code {
  background: #f1f5f9;
  padding: 2px 4px;
  border-radius: 4px;
  color: #0f172a;
}

/* 自然语言叙述（Markdown 渲染，换行交给 markdown 处理） */
.narrative-content {
  font-size: 14px;
  color: #1e293b;
  line-height: 1.6;
  margin-bottom: 12px;
}

/* 挂件区域 */
.widgets-area {
  display: flex;
  flex-direction: column;
  gap: 12px;
  margin-bottom: 12px;
}

.widget-card {
  background: #f8fafc;
  border: 1px solid #e2e8f0;
  border-radius: 10px;
  padding: 12px;
}

.widget-title {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 13px;
  font-weight: 600;
  color: #334155;
  margin-bottom: 10px;
}

.bar-chart-row {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 8px;
  font-size: 12px;
}

.bar-label {
  width: 100px;
  display: flex;
  align-items: center;
  gap: 4px;
}

.rank-num {
  width: 16px;
  height: 16px;
  border-radius: 50%;
  background: #cbd5e1;
  color: #fff;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 10px;
}

.dish-name {
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.bar-track {
  flex: 1;
  height: 8px;
  background: #e2e8f0;
  border-radius: 4px;
  overflow: hidden;
}

.bar-fill {
  height: 100%;
  background: linear-gradient(90deg, #3b82f6 0%, #2563eb 100%);
  border-radius: 4px;
}

.bar-value {
  width: 110px;
  display: flex;
  justify-content: space-between;
  color: #64748b;
}

.bar-value .amount {
  font-weight: 600;
  color: #0f172a;
}

.dish-tag-group {
  margin-bottom: 8px;
}

.dish-group-title {
  font-size: 12px;
  font-weight: 600;
  color: #334155;
  margin-bottom: 4px;
}

.dish-tags-flow {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.evolution-tag-badge {
  font-size: 11px;
}

.tag-weight {
  opacity: 0.8;
  font-size: 10px;
  margin-left: 2px;
}

.widget-metrics-grid {
  display: grid;
  grid-template-columns: repeat(2, 1fr);
  gap: 8px;
}

.metric-box {
  background: #ffffff;
  border: 1px solid #e2e8f0;
  border-radius: 8px;
  padding: 10px;
}

.metric-label {
  font-size: 11px;
  color: #64748b;
}

.metric-val {
  font-size: 16px;
  font-weight: 700;
  color: #0f172a;
  margin-top: 4px;
}

/* 深链接按钮 */
.deep-links-area {
  border-top: 1px dashed #e2e8f0;
  padding-top: 10px;
}

.links-title {
  font-size: 12px;
  color: #64748b;
  margin-bottom: 6px;
}

.links-buttons {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

/* 底部快捷胶囊芯片与悬浮胶囊输入栏 */
.drawer-footer-wrapper {
  background: #ffffff;
  border-top: 1px solid #f1f5f9;
  padding: 10px 16px 16px 16px;
  display: flex;
  flex-direction: column;
  gap: 10px;
  box-shadow: 0 -4px 16px rgba(0, 0, 0, 0.02);
}

.quick-capsules-bar {
  display: flex;
  gap: 8px;
  overflow-x: auto;
  padding-bottom: 2px;
  scrollbar-width: none;
}

.quick-capsules-bar::-webkit-scrollbar {
  display: none;
}

.capsule-chip {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  border-radius: 999px;
  background: #f1f5f9;
  border: 1px solid #e2e8f0;
  padding: 5px 12px;
  font-size: 12px;
  color: #334155;
  cursor: pointer;
  white-space: nowrap;
  transition: all 0.2s cubic-bezier(0.4, 0, 0.2, 1);
  user-select: none;
}

.capsule-chip:hover {
  background: #e2e8f0;
  border-color: #cbd5e1;
  transform: translateY(-1px);
}

.capsule-chip:active {
  transform: translateY(0);
}

.capsule-icon {
  font-size: 13px;
  line-height: 1;
}

.capsule-label {
  font-weight: 500;
}

/* 悬浮胶囊输入栏 */
.floating-capsule-input {
  display: flex;
  align-items: center;
  gap: 8px;
  background: #f8fafc;
  border: 1.5px solid #e2e8f0;
  border-radius: 24px;
  padding: 5px 6px 5px 14px;
  transition: all 0.2s ease;
}

.floating-capsule-input:focus-within {
  border-color: #3b82f6;
  background: #ffffff;
  box-shadow: 0 0 0 3px rgba(59, 130, 246, 0.12);
}

.input-prefix-icon {
  color: #94a3b8;
  display: flex;
  align-items: center;
}

.capsule-native-input {
  flex: 1;
  border: none;
  outline: none;
  background: transparent;
  font-size: 13px;
  color: #1e293b;
  padding: 4px 0;
}

.capsule-native-input::placeholder {
  color: #94a3b8;
  font-size: 12px;
}

.capsule-send-btn {
  width: 32px;
  height: 32px;
  border-radius: 50%;
  border: none;
  display: flex;
  align-items: center;
  justify-content: center;
  background: #cbd5e1;
  color: #ffffff;
  cursor: not-allowed;
  transition: all 0.2s ease;
  flex-shrink: 0;
}

.capsule-send-btn.active {
  background: linear-gradient(135deg, #3b82f6 0%, #1d4ed8 100%);
  cursor: pointer;
  box-shadow: 0 2px 8px rgba(37, 99, 235, 0.35);
}

.capsule-send-btn.active:hover {
  transform: scale(1.05);
}

/* 语音波形与倾听横幅 */
.voice-listening-banner {
  display: flex;
  align-items: center;
  justify-content: space-between;
  background: linear-gradient(135deg, #eff6ff 0%, #f0fdf4 100%);
  border: 1px solid #bfdbfe;
  border-radius: 12px;
  padding: 8px 14px;
  margin-bottom: 2px;
  animation: banner-fade-in 0.25s ease;
}

@keyframes banner-fade-in {
  from {
    opacity: 0;
    transform: translateY(4px);
  }
  to {
    opacity: 1;
    transform: translateY(0);
  }
}

.voice-wave-bars {
  display: flex;
  align-items: center;
  gap: 3px;
  height: 16px;
}

.wave-bar {
  width: 3px;
  background: #3b82f6;
  border-radius: 2px;
  animation: wave-pulse 1.2s ease-in-out infinite;
}

.bar-1 {
  height: 6px;
  animation-delay: 0.1s;
}
.bar-2 {
  height: 12px;
  animation-delay: 0.25s;
}
.bar-3 {
  height: 16px;
  animation-delay: 0.4s;
}
.bar-4 {
  height: 10px;
  animation-delay: 0.15s;
}
.bar-5 {
  height: 8px;
  animation-delay: 0.3s;
}

@keyframes wave-pulse {
  0%,
  100% {
    transform: scaleY(0.4);
  }
  50% {
    transform: scaleY(1);
  }
}

.voice-listening-text {
  font-size: 12px;
  font-weight: 500;
  color: #1e40af;
  flex: 1;
  margin: 0 10px;
}

.cancel-voice-btn {
  font-size: 12px;
  padding: 0;
}

/* 麦克风 / Excel 导入按钮样式 */
.capsule-mic-btn,
.capsule-upload-btn {
  width: 32px;
  height: 32px;
  border-radius: 50%;
  border: none;
  display: flex;
  align-items: center;
  justify-content: center;
  background: #f1f5f9;
  color: #64748b;
  cursor: pointer;
  transition: all 0.2s cubic-bezier(0.4, 0, 0.2, 1);
  flex-shrink: 0;
}

.capsule-mic-btn:hover:not(:disabled),
.capsule-upload-btn:hover:not(:disabled) {
  background: #e2e8f0;
  color: #1e293b;
  transform: scale(1.05);
}

.capsule-upload-btn:disabled {
  opacity: 0.55;
  cursor: not-allowed;
}

.capsule-mic-btn.is-listening {
  background: linear-gradient(135deg, #ef4444 0%, #dc2626 100%);
  color: #ffffff;
  animation: mic-pulsing 1.5s infinite;
}

@keyframes mic-pulsing {
  0% {
    box-shadow: 0 0 0 0 rgba(239, 68, 68, 0.5);
  }
  70% {
    box-shadow: 0 0 0 8px rgba(239, 68, 68, 0);
  }
  100% {
    box-shadow: 0 0 0 0 rgba(239, 68, 68, 0);
  }
}

.floating-capsule-input.is-listening {
  border-color: #ef4444;
  background: #fff5f5;
  box-shadow: 0 0 0 3px rgba(239, 68, 68, 0.12);
}

/* 等待态「思考中」组合动画（旋转圆环 + 跳动圆点 + 轮播文案） */
.thinking-row {
  align-self: flex-start;
  width: 100%;
}

.thinking-card {
  padding: 12px 14px;
}

.thinking-inner {
  display: flex;
  align-items: center;
  gap: 10px;
}

/* 旋转圆环：border 双色 + 0.8s 线性无限旋转 */
.thinking-ring {
  width: 16px;
  height: 16px;
  border-radius: 50%;
  border: 2px solid #dbeafe;
  border-top-color: #2563eb;
  animation: thinking-rotate 0.8s linear infinite;
  flex-shrink: 0;
}

@keyframes thinking-rotate {
  to {
    transform: rotate(360deg);
  }
}

/* 三个跳动圆点，错开 delay 形成波浪 */
.thinking-dots {
  display: inline-flex;
  align-items: center;
  gap: 3px;
}

.thinking-dot {
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background: #3b82f6;
  animation: thinking-dot-bounce 1.2s ease-in-out infinite;
}

.thinking-dot:nth-child(2) {
  animation-delay: 0.15s;
}

.thinking-dot:nth-child(3) {
  animation-delay: 0.3s;
}

@keyframes thinking-dot-bounce {
  0%,
  80%,
  100% {
    transform: translateY(0);
    opacity: 0.4;
  }
  40% {
    transform: translateY(-4px);
    opacity: 1;
  }
}

.thinking-text {
  font-size: 12px;
  color: #2563eb;
}

/* 思维链步骤淡入动画 */
@keyframes fade-in-up {
  from {
    opacity: 0;
    transform: translateY(6px);
  }
  to {
    opacity: 1;
    transform: translateY(0);
  }
}

/* ================= Markdown 正文样式（v-html 内容需 :deep 穿透） ================= */
.md-body {
  word-break: break-word;
}

.md-body :deep(p) {
  margin: 0 0 8px;
  line-height: 1.6;
}

.md-body :deep(p:last-child) {
  margin-bottom: 0;
}

.md-body :deep(h1),
.md-body :deep(h2),
.md-body :deep(h3),
.md-body :deep(h4) {
  font-weight: 700;
  line-height: 1.4;
  margin: 10px 0 6px;
  color: #0f172a;
}

.md-body :deep(h1) {
  font-size: 17px;
}

.md-body :deep(h2) {
  font-size: 16px;
}

.md-body :deep(h3) {
  font-size: 15px;
}

.md-body :deep(h4) {
  font-size: 14px;
}

.md-body :deep(ul),
.md-body :deep(ol) {
  padding-left: 20px;
  margin: 6px 0;
}

.md-body :deep(li) {
  margin: 2px 0;
  line-height: 1.6;
}

.md-body :deep(strong) {
  font-weight: 700;
  color: #0f172a;
}

.md-body :deep(a) {
  color: #2563eb;
  text-decoration: none;
}

.md-body :deep(a:hover) {
  text-decoration: underline;
}

/* 表格：横向滚动容器防撑破气泡 */
.md-body :deep(.md-table-wrap) {
  overflow-x: auto;
  margin: 8px 0;
}

.md-body :deep(table) {
  border-collapse: collapse;
  width: 100%;
  font-size: 12px;
}

.md-body :deep(th),
.md-body :deep(td) {
  border: 1px solid #e2e8f0;
  padding: 6px 10px;
  text-align: left;
  white-space: nowrap;
}

.md-body :deep(th) {
  background: #f1f5f9;
  font-weight: 600;
  color: #334155;
}

/* 行内代码 */
.md-body :deep(code) {
  font-family: 'SFMono-Regular', Consolas, 'Liberation Mono', Menlo, monospace;
  background: #f1f5f9;
  border-radius: 4px;
  padding: 1px 5px;
  font-size: 12.5px;
  color: #0f172a;
}

/* 代码块：外包容器 + 语言角标 + 深色底 + 横向滚动 */
.md-body :deep(.code-block-wrapper) {
  position: relative;
  margin: 8px 0;
  border-radius: 8px;
  overflow: hidden;
  border: 1px solid #e2e8f0;
}

.md-body :deep(.code-lang) {
  position: absolute;
  top: 0;
  right: 0;
  padding: 2px 10px;
  font-size: 11px;
  font-family: 'SFMono-Regular', Consolas, 'Liberation Mono', Menlo, monospace;
  color: #94a3b8;
  background: rgba(226, 232, 240, 0.9);
  border-bottom-left-radius: 6px;
}

.md-body :deep(pre) {
  background: #0f172a;
  padding: 10px 12px;
  overflow-x: auto;
  margin: 0;
  border-radius: 0;
}

.md-body :deep(pre code) {
  background: transparent;
  color: #e2e8f0;
  padding: 0;
  font-size: 12px;
}

/* 引用块：左边框 + 缩进 + 灰字 */
.md-body :deep(blockquote) {
  border-left: 3px solid #3b82f6;
  padding-left: 10px;
  margin: 8px 0;
  color: #64748b;
}

.md-body :deep(blockquote p) {
  margin: 0;
}

.md-body :deep(hr) {
  border: none;
  border-top: 1px solid #e2e8f0;
  margin: 10px 0;
}

/* ================= Excel 批量导入：隐藏的原生文件选择器 ================= */
.capsule-file-input {
  display: none;
}

/* Excel 导入预览区（限高滚动，避免撑破抽屉布局） */
.import-preview-area {
  margin-top: 10px;
  padding: 10px;
  background: #f8fafc;
  border: 1px solid #e2e8f0;
  border-radius: 10px;
}

.import-preview-head {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 13px;
  font-weight: 600;
  color: #334155;
  margin-bottom: 8px;
}

.import-file-name {
  max-width: 170px;
  font-size: 11px;
  font-weight: 400;
  color: #94a3b8;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.import-summary-line {
  font-size: 12px;
  color: #475569;
  line-height: 1.6;
  margin-bottom: 8px;
}

.import-truncated-tip {
  color: #d97706;
}

.import-header-alert {
  margin-bottom: 10px;
}

.import-header-error-list {
  margin: 0;
  padding-left: 16px;
  font-size: 12px;
  line-height: 1.6;
}

.import-table-title {
  font-size: 12px;
  font-weight: 600;
  color: #334155;
  margin: 6px 0 4px;
}

.import-table-title.is-error {
  color: #dc2626;
}

.import-table {
  width: 100%;
  margin-bottom: 6px;
}

/* 错误行浅红底高亮（配合 :row-class-name="importErrorRowClassName"） */
.import-table :deep(.import-error-row td.el-table__cell) {
  background: #fef2f2;
  color: #b91c1c;
}

.import-result-line {
  display: flex;
  align-items: flex-start;
  gap: 6px;
  font-size: 12px;
  line-height: 1.5;
  padding: 6px 8px;
  border-radius: 8px;
  margin: 8px 0;
}

.import-result-line.is-success {
  background: #ecfdf5;
  color: #047857;
}

.import-result-line.is-fail {
  background: #fef2f2;
  color: #b91c1c;
}

.import-result-line.is-cancelled {
  background: #f1f5f9;
  color: #64748b;
}

.import-action-buttons {
  display: flex;
  gap: 8px;
  margin-top: 4px;
}

/* ================= 高危操作二次确认卡片 ================= */
.pending-actions-area {
  display: flex;
  flex-direction: column;
  gap: 10px;
  margin-top: 10px;
}

.pending-action-card {
  background: #fffbeb;
  border: 1px solid #fde68a;
  border-radius: 10px;
  padding: 10px 12px;
}

.pending-action-card.is-high {
  background: #fef2f2;
  border-color: #fecaca;
}

.pending-action-head {
  display: flex;
  align-items: flex-start;
  gap: 6px;
}

.pending-action-icon {
  color: #d97706;
  margin-top: 2px;
}

.pending-action-card.is-high .pending-action-icon {
  color: #dc2626;
}

.pending-action-summary {
  flex: 1;
  font-size: 13px;
  font-weight: 600;
  color: #1e293b;
  line-height: 1.5;
  word-break: break-word;
}

.pending-action-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  font-size: 11px;
  color: #64748b;
  margin: 6px 0 8px;
}

.pending-action-result {
  display: flex;
  align-items: flex-start;
  gap: 6px;
  font-size: 12px;
  line-height: 1.5;
  padding: 6px 8px;
  border-radius: 8px;
  margin-bottom: 8px;
}

.pending-action-result.is-success {
  background: #ecfdf5;
  color: #047857;
}

.pending-action-result.is-fail {
  background: #fef2f2;
  color: #b91c1c;
}

.pending-action-result.is-cancelled {
  background: #f1f5f9;
  color: #64748b;
}

.pending-action-buttons {
  display: flex;
  gap: 8px;
}
</style>
