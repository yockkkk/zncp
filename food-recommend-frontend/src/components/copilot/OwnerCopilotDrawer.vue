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

    <!-- 侧边抽屉面板 (现代圆角卡片抽屉) -->
    <el-drawer
      v-model="drawerVisible"
      size="520px"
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
                      <div
                        v-for="step in msg.thoughtSteps"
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

                <!-- 自然语言深度分析结论 -->
                <div class="narrative-content">{{ msg.narrative }}</div>

                <!-- 生成式 UI 挂件 (Generative UI Widgets) -->
                <div v-if="msg.widgets && msg.widgets.length" class="widgets-area">
                  <div v-for="widget in msg.widgets" :key="widget.id" class="widget-card">
                    <div class="widget-title">
                      <el-icon><TrendCharts /></el-icon>
                      <span>{{ widget.title }}</span>
                    </div>

                    <!-- 柱状图/榜单挂件 -->
                    <div v-if="widget.type === 'BAR_CHART'" class="widget-bar-chart">
                      <div v-for="(item, i) in widget.data" :key="i" class="bar-chart-row">
                        <div class="bar-label">
                          <span class="rank-num">{{ i + 1 }}</span>
                          <span class="dish-name">{{ item.name }}</span>
                        </div>
                        <div class="bar-track">
                          <div
                            class="bar-fill"
                            :style="{ width: getPercentWidth(item.share, widget.data) + '%' }"
                          />
                        </div>
                        <div class="bar-value">
                          <span class="qty">{{ item.sales }} 份</span>
                          <span class="amount">¥{{ item.amount }}</span>
                        </div>
                      </div>
                    </div>

                    <!-- 标签演化词云/列表 -->
                    <div v-else-if="widget.type === 'TAG_CLOUD'" class="widget-tag-cloud">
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
                      {{ link.label }}
                    </el-button>
                  </div>
                </div>
              </div>
            </div>
          </div>

          <!-- 加载中占位 -->
          <div v-if="loading" class="loading-bubble">
            <el-icon class="is-loading"><Loading /></el-icon>
            <span>多智能体正在检索多源数据并协同计算中...</span>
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
import { ref, watch, nextTick, onUnmounted } from 'vue'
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
  Microphone
} from '@element-plus/icons-vue'
import { sendOwnerCopilotChat } from '../../api'

const router = useRouter()
const drawerVisible = ref(false)
const loading = ref(false)
const isListening = ref(false)
let recognition = null

const getSpeechRecognitionClass = () => {
  if (typeof window === 'undefined') return null
  return window.SpeechRecognition || window.webkitSpeechRecognition || null
}

const speechSupported = ref(Boolean(getSpeechRecognitionClass()))
const inputPrompt = ref('')
const chatScrollRef = ref(null)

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

const getPercentWidth = (share, list) => {
  if (!share) {
    const max = Math.max(...list.map((d) => d.sales || 1))
    return Math.min(100, Math.round((share / max) * 100))
  }
  return Math.min(100, Math.max(15, Number(share) * 2.5))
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

const sendMessage = async () => {
  const query = inputPrompt.value.trim()
  if (!query || loading.value) return

  if (isListening.value) {
    stopSpeechRecognition()
  }

  messages.value.push({
    role: 'user',
    content: query
  })
  inputPrompt.value = ''
  loading.value = true
  scrollToBottom()

  try {
    const res = await sendOwnerCopilotChat({
      message: query,
      storeId: 1
    })

    const data = res.data || {}
    messages.value.push({
      role: 'assistant',
      narrative: data.narrative || '分析完成。',
      thoughtSteps: data.thoughtSteps || [],
      widgets: data.generativeWidgets || [],
      deepLinks: data.deepLinks || [],
      showThoughts: true
    })
  } catch (err) {
    messages.value.push({
      role: 'assistant',
      narrative: '抱歉，调度多智能体工具时发生异常：' + (err.message || '网络通讯超时'),
      thoughtSteps: [],
      widgets: [],
      deepLinks: [],
      showThoughts: false
    })
  } finally {
    loading.value = false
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

onUnmounted(() => {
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

/* 自然语言叙述 */
.narrative-content {
  font-size: 14px;
  color: #1e293b;
  line-height: 1.6;
  margin-bottom: 12px;
  white-space: pre-line;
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

/* 麦克风按钮样式 */
.capsule-mic-btn {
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

.capsule-mic-btn:hover:not(:disabled) {
  background: #e2e8f0;
  color: #1e293b;
  transform: scale(1.05);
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

.loading-bubble {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12px;
  color: #3b82f6;
  padding: 8px 12px;
  background: #eff6ff;
  border-radius: 8px;
}
</style>
