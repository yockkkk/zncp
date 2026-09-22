<template>
  <div class="waiter-copilot-container">
    <!-- 悬浮触发圆形小图标 (服务员端琥珀金橙主题) -->
    <div class="copilot-floating-trigger" @click="toggleDrawer">
      <div class="trigger-avatar-wrapper">
        <el-icon :size="26" class="trigger-icon"><Bell /></el-icon>
        <span class="trigger-badge" />
      </div>
      <span class="trigger-label">服务助手</span>
    </div>

    <!-- 侧边抽屉面板 (现代圆角卡片抽屉，宽度随屏幕自适应) -->
    <el-drawer
      v-model="drawerVisible"
      :size="drawerSize"
      direction="rtl"
      :destroy-on-close="false"
      class="copilot-drawer waiter-drawer"
    >
      <template #header>
        <div class="drawer-header-custom">
          <!-- 顶部居中卡片拖动手柄 (参考视觉规范微信图样) -->
          <div class="drawer-drag-handle" />
          <div class="header-main-row">
            <div class="header-left">
              <div class="header-avatar">
                <el-icon :size="20"><Bell /></el-icon>
                <span class="avatar-glow-dot" />
              </div>
              <div class="header-text-group">
                <div class="header-title">服务员 AI 专属工作助手</div>
                <div class="header-subtitle">高效协同 · 实时巡检与后厨催单</div>
              </div>
            </div>
            <div class="header-right">
              <el-tag size="small" type="warning" effect="dark" round>就绪</el-tag>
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
                <el-icon :size="16"><Bell /></el-icon>
              </div>
              <div class="assistant-card">
                <!-- 顶部结构化卡片标识 (参考视觉规范微信图样) -->
                <div class="assistant-card-header">
                  <div class="card-badge-square">
                    <span>服务</span>
                  </div>
                  <div class="card-badge-info">
                    <div class="card-badge-title">服务工作台指令协同</div>
                    <div class="card-badge-meta">实时状态机同步 · 后厨工单联动</div>
                  </div>
                </div>

                <!-- 简版思维链：每轮工具调用真实完成即点亮一行徽标（流式 thought 帧驱动） -->
                <div v-if="msg.thoughtSteps && msg.thoughtSteps.length" class="thought-steps-area">
                  <div
                    v-for="(step, sIdx) in msg.thoughtSteps"
                    :key="sIdx"
                    class="thought-step-badge"
                    :class="{ failed: step.status === 'FAILED' }"
                  >
                    <span class="step-dot"></span>
                    <span class="step-title">{{ step.title }}</span>
                    <span v-if="step.toolName" class="step-tool">{{ step.toolName }}</span>
                  </div>
                </div>

                <!-- 自然语言回复文本 (Markdown 渲染 + 打字机流式输出，内容已经 DOMPurify 消毒) -->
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

                <!-- 动作联动反馈卡片 (若有结构化数据) -->
                <div v-if="msg.actionType && msg.actionType !== 'NONE'" class="action-card-box">
                  <div class="action-card-header">
                    <el-icon class="action-icon"><Clock /></el-icon>
                    <span class="action-tag">执行反馈: {{ msg.actionType }}</span>
                  </div>
                  <div v-if="msg.executed" class="action-status-badge success">
                    <span>✓ 业务指令已就绪/已执行</span>
                  </div>
                </div>

                <!-- 快捷建议引导芯片 (Suggestions) -->
                <div v-if="msg.suggestions && msg.suggestions.length" class="suggestions-area">
                  <div class="suggestions-title">您可以接着说：</div>
                  <div class="suggestions-flow">
                    <div
                      v-for="(sug, sIdx) in msg.suggestions"
                      :key="sIdx"
                      class="suggestion-chip"
                      @click="sendPresetPrompt(sug)"
                    >
                      <span>{{ sug }}</span>
                    </div>
                  </div>
                </div>

                <!-- 页面深链接快捷入口 -->
                <div v-if="msg.deepLinks && msg.deepLinks.length" class="deep-links-area">
                  <div class="links-title">快捷前往工作台页面：</div>
                  <div class="links-buttons">
                    <el-button
                      v-for="(link, lIdx) in msg.deepLinks"
                      :key="lIdx"
                      type="warning"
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

          <!-- 等待中占位：左侧助手头像 + 思考中组合动画（旋转圆环 + 跳动圆点 + 轮播文案） -->
          <div v-if="loading" class="assistant-row thinking-row">
            <div class="assistant-avatar-badge">
              <el-icon :size="16"><Bell /></el-icon>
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
          <!-- 服务员快捷操作胶囊条 (位于输入框上方) -->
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
                isListening
                  ? '正在聆听服务指令，请清晰说话...'
                  : '输入服务指令，如：催一下3号桌、查看待出餐...'
              "
              :disabled="loading"
              @keydown.enter.prevent="() => sendMessage(false)"
            />
            <!-- 语音输入话筒按钮 -->
            <button
              type="button"
              class="capsule-mic-btn"
              :class="{ listening: isListening }"
              :title="isListening ? '正在聆听中...点击停止' : '语音输入服务指令'"
              :disabled="loading"
              @click="toggleSpeechRecognition"
            >
              <el-icon :size="16"><Microphone /></el-icon>
            </button>
            <!-- 发送按钮 -->
            <button
              type="button"
              class="capsule-send-btn"
              :class="{ active: inputPrompt.trim().length > 0 && !loading }"
              :disabled="!inputPrompt.trim() || loading"
              @click="() => sendMessage(false)"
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
import {
  Bell,
  Clock,
  Position,
  Loading,
  ChatDotRound,
  Delete,
  Microphone
} from '@element-plus/icons-vue'
import { ElNotification, ElMessage } from 'element-plus'
import { useAuthStore } from '../../stores/auth'
import { sendWaiterCopilotCommand, streamCopilotSSE } from '../../api'
import { renderMarkdown } from '../../utils/markdown'
import { pickThinkingPhrases, phraseForTool } from '../../utils/thinkingPhrases'

const router = useRouter()
const auth = useAuthStore()

const drawerVisible = ref(false)
const loading = ref(false)
const isListening = ref(false)
let recognitionInstance = null
const inputPrompt = ref('')
const chatScrollRef = ref(null)

// 抽屉宽度自适应：小屏（<768px）用近全屏宽度，桌面端保持固定 520px
const windowWidth = ref(typeof window !== 'undefined' ? window.innerWidth : 1280)
const drawerSize = computed(() => (windowWidth.value < 768 ? '94%' : '520px'))
const handleWindowResize = () => {
  windowWidth.value = window.innerWidth
}

const presetPrompts = [
  {
    label: '查看待出餐',
    icon: '🔥',
    color: '#ef4444',
    prompt: '查看待出餐菜品'
  },
  {
    label: '催单广播',
    icon: '⏱️',
    color: '#f59e0b',
    prompt: '催一下3号桌所有未上菜品'
  },
  {
    label: '桌台巡检',
    icon: '🍽️',
    color: '#3b82f6',
    prompt: '检查所有桌台状态'
  },
  {
    label: '缺料预警',
    icon: '📋',
    color: '#8b5cf6',
    prompt: '查看估清和缺料情况'
  }
]

const messages = ref([
  {
    role: 'assistant',
    narrative:
      '您好！我是 **服务员 AI 专属工作助手**。\n\n已为您连接全店 **点单中心、桌台状态流转机与后厨制作队列**。您可以随时通过自然语言指令或上方快捷胶囊进行巡检与催单！',
    actionType: null,
    executed: false,
    suggestions: ['查看待出餐菜品', '催一下3号桌所有未上菜品', '查看待清台桌位'],
    deepLinks: [
      { label: '前往点单中心', path: '/waiter/orders' },
      { label: '查看我的记录', path: '/waiter/history' }
    ]
  }
])

// 多轮会话ID：同一抽屉会话内持续回传，驱动后端 DB 长期记忆
const conversationId = ref(null)

const toggleDrawer = () => {
  drawerVisible.value = !drawerVisible.value
}

const clearMessages = () => {
  // 清空对话时终止所有进行中的打字机动画
  clearAllMessageTimers()
  conversationId.value = null
  messages.value = [
    {
      role: 'assistant',
      narrative: '已清空对话记录。您可以点击上方快捷胶囊或直接输入服务员指令！',
      actionType: null,
      executed: false,
      suggestions: ['查看待出餐菜品', '查看待清台桌位'],
      deepLinks: [{ label: '前往点单中心', path: '/waiter/orders' }]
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

/* ================= 打字机流式输出（非流式降级路径用） ================= */
// 定时器统一存模块级 Map（不挂在消息对象上，避免被响应式系统 observe）
const typeTimerMap = new Map()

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
  typeTimerMap.forEach((timer, msg) => {
    clearInterval(timer)
    // 未完成的打字机直接补全为完整文本，避免停留在半截内容
    if (msg && typeof msg.narrative === 'string') {
      msg.typedText = msg.narrative
    }
  })
  typeTimerMap.clear()
}

const getSpeechRecognitionClass = () => {
  if (typeof window === 'undefined') return null
  return window.SpeechRecognition || window.webkitSpeechRecognition || null
}

const startSpeechRecognition = (SpeechRecognitionClass) => {
  try {
    if (recognitionInstance) {
      try {
        recognitionInstance.abort()
      } catch (_e) {}
      recognitionInstance = null
    }

    const recognition = new SpeechRecognitionClass()
    recognition.lang = 'zh-CN'
    recognition.continuous = false
    recognition.interimResults = false
    recognition.maxAlternatives = 1

    recognition.onstart = () => {
      isListening.value = true
    }

    recognition.onresult = (event) => {
      const results = event.results
      if (results && results.length > 0 && results[0].length > 0) {
        const transcript = results[0][0].transcript?.trim()
        if (transcript) {
          inputPrompt.value = transcript
          // 语音识别完成，自动提交服务指令 (voiceMode=true)
          sendMessage(true)
        }
      }
    }

    recognition.onerror = (event) => {
      isListening.value = false
      const err = event.error
      if (err === 'no-speech') {
        ElMessage.info('未检测到语音输入，请靠近麦克风重试')
      } else if (err === 'not-allowed' || err === 'service-not-allowed') {
        ElMessage.warning('麦克风权限未开启，请在浏览器地址栏允许使用麦克风')
      } else if (err === 'network') {
        ElMessage.error('语音识别服务连接异常，请重试')
      } else if (err === 'aborted') {
        // 用户主动停止，忽略
      } else {
        ElMessage.warning(`语音识别提示: ${err || '识别未成功'}`)
      }
    }

    recognition.onend = () => {
      isListening.value = false
    }

    recognitionInstance = recognition
    recognition.start()
  } catch (err) {
    isListening.value = false
    console.warn('[WaiterCopilot] Start recognition failed:', err)
    ElMessage.error('启动语音识别失败：' + (err.message || '系统错误'))
  }
}

const stopSpeechRecognition = () => {
  if (recognitionInstance) {
    try {
      recognitionInstance.stop()
    } catch (_e) {}
  }
  isListening.value = false
}

const toggleSpeechRecognition = () => {
  if (loading.value) return

  if (isListening.value) {
    stopSpeechRecognition()
    return
  }

  const SpeechRecognitionClass = getSpeechRecognitionClass()
  if (!SpeechRecognitionClass) {
    ElMessage.warning('当前浏览器暂不支持语音识别功能，建议使用 Chrome 或 Edge 浏览器')
    return
  }

  startSpeechRecognition(SpeechRecognitionClass)
}

const sendMessage = async (isVoice = false) => {
  const query = inputPrompt.value.trim()
  if (!query || loading.value) return

  if (isListening.value) {
    stopSpeechRecognition()
  }

  // 发新消息前终止上一条消息可能仍在进行的打字机动画
  clearAllMessageTimers()

  messages.value.push({
    role: 'user',
    content: query
  })
  inputPrompt.value = ''
  loading.value = true
  // 启动「思考中」轮播文案（按服务指令场景选择文案池）
  startThinkingRotation(pickThinkingPhrases(query))
  scrollToBottom()

  // 流式路径：先推入空助手消息占位，thought 帧即推即亮，message 帧驱动自适应打字机
  const assistantMsg = reactive({
    role: 'assistant',
    narrative: '',
    typedText: '',
    thoughtSteps: [],
    actionType: null,
    executed: false,
    suggestions: [],
    deepLinks: [
      { label: '前往点单中心', path: '/waiter/orders' },
      { label: '查看历史记录', path: '/waiter/history' }
    ],
    streaming: true
  })
  messages.value.push(assistantMsg)
  scrollToBottom()

  const streamBody = {
    storeId: auth.user?.storeId || 1,
    waiterId: auth.user?.id || 1,
    command: query,
    commandText: query,
    voiceMode: Boolean(isVoice),
    conversationId: conversationId.value || undefined
  }

  // 自适应打字机：message 帧到达后把回复喂进缓冲，按积压量动态调速
  const typewriter = createAdaptiveTypewriter()
  let typewriterStarted = false
  let targetText = '' // 本轮已收到的完整回复文本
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
    for await (const chunk of streamCopilotSSE('/waiter/copilot/command/stream', streamBody)) {
      if (chunk.type === 'thought') {
        // 每轮工具调用真实完成即推送：立即点亮简版思维链徽标
        const step = chunk.content
        if (step && typeof step === 'object') {
          assistantMsg.thoughtSteps.push(step)
          // 真实工具名命中映射时，立即把等待文案切为该工具语义
          const toolPhrase = phraseForTool(step.toolName)
          if (toolPhrase) {
            thinkingText.value = toolPhrase
          }
          scrollToBottom()
        }
      } else if (chunk.type === 'message') {
        // 最终回复帧：喂进打字机缓冲，由动画逐字播出
        const reply = typeof chunk.content === 'string' ? chunk.content : ''
        targetText = reply
        assistantMsg.narrative = reply
        if (reply) {
          startTypewriterIfNeeded()
          typewriter.add(reply)
        }
      } else if (chunk.type === 'done') {
        // 完整载荷落地（intent/actionType/executed/suggestions/conversationId）
        const data = typeof chunk.content === 'object' && chunk.content ? chunk.content : {}
        if (data.conversationId) {
          conversationId.value = data.conversationId
        }
        assistantMsg.actionType = data.actionType || null
        assistantMsg.executed = Boolean(data.executed)
        if (Array.isArray(data.suggestions) && data.suggestions.length) {
          assistantMsg.suggestions = data.suggestions
        }
      } else if (chunk.type === 'error') {
        throw new Error(typeof chunk.content === 'string' ? chunk.content : '服务员智能体异常')
      }
    }

    // 流已结束：不立即 flush，交给打字机自然播完（回调内检测到全部输出后收尾）
    streamEnded = true
    if (!targetText) {
      targetText = '指令已成功执行。'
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
    console.warn('[WaiterCopilot] 流式链路异常，降级非流式接口:', err.message)
    try {
      const res = await sendWaiterCopilotCommand(streamBody)
      const data = res.data || {}
      if (data.conversationId) {
        conversationId.value = data.conversationId
      }
      const idx = messages.value.indexOf(assistantMsg)
      if (idx >= 0) messages.value.splice(idx, 1)
      messages.value.push({
        role: 'assistant',
        narrative: data.reply || '指令已成功执行。',
        actionType: data.actionType || null,
        executed: Boolean(data.executed),
        suggestions: data.suggestions || [],
        deepLinks: [
          { label: '前往点单中心', path: '/waiter/orders' },
          { label: '查看历史记录', path: '/waiter/history' }
        ],
        typedText: ''
      })
      startTypewriter(messages.value[messages.value.length - 1])
    } catch (fallbackErr) {
      const idx = messages.value.indexOf(assistantMsg)
      if (idx >= 0) messages.value.splice(idx, 1)
      messages.value.push({
        role: 'assistant',
        narrative: '执行服务员指令时异常：' + (fallbackErr.message || '网络连接超时'),
        actionType: null,
        executed: false,
        suggestions: ['查看待出餐菜品', '查看所有就餐中桌位'],
        deepLinks: [{ label: '前往点单中心', path: '/waiter/orders' }],
        typedText: ''
      })
      startTypewriter(messages.value[messages.value.length - 1])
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
  router.push(link.path)
}

// Web Audio API 双频柔和提示音合成 (880Hz -> 1318.5Hz)
const playNotificationChime = () => {
  try {
    const AudioCtx = window.AudioContext || window.webkitAudioContext
    if (!AudioCtx) return
    const ctx = new AudioCtx()
    const now = ctx.currentTime
    const osc1 = ctx.createOscillator()
    const gain1 = ctx.createGain()
    osc1.type = 'sine'
    osc1.frequency.setValueAtTime(880, now)
    gain1.gain.setValueAtTime(0.3, now)
    gain1.gain.exponentialRampToValueAtTime(0.01, now + 0.15)
    osc1.connect(gain1)
    gain1.connect(ctx.destination)
    osc1.start(now)
    osc1.stop(now + 0.15)

    const osc2 = ctx.createOscillator()
    const gain2 = ctx.createGain()
    osc2.type = 'sine'
    osc2.frequency.setValueAtTime(1318.5, now + 0.12)
    gain2.gain.setValueAtTime(0.3, now + 0.12)
    gain2.gain.exponentialRampToValueAtTime(0.001, now + 0.45)
    osc2.connect(gain2)
    gain2.connect(ctx.destination)
    osc2.start(now + 0.12)
    osc2.stop(now + 0.45)
  } catch (e) {
    console.warn('[WaiterCopilot] Audio chime failed:', e)
  }
}

// 零依赖原生 STOMP WebSocket 监听服务员专属广播频道
let socket = null
let heartbeatTimer = null
let reconnectTimer = null

const getWsUrl = () => {
  if (typeof window === 'undefined') return ''
  const loc = window.location
  const protocol = loc.protocol === 'https:' ? 'wss:' : 'ws:'
  return `${protocol}//${loc.host}/ws`
}

const connectWebSocket = () => {
  if (typeof window === 'undefined' || !window.WebSocket || socket) return
  const storeId = auth.user?.storeId || 1
  const wsUrl = getWsUrl()

  try {
    socket = new WebSocket(wsUrl)
  } catch (err) {
    console.warn('[WaiterCopilot] WebSocket init failed:', err)
    return
  }

  socket.onopen = () => {
    const connectFrame = `CONNECT\naccept-version:1.2\nheart-beat:20000,20000\nAuthorization:Bearer ${auth.token || ''}\n\n\0`
    socket.send(connectFrame)

    heartbeatTimer = setInterval(() => {
      if (socket && socket.readyState === WebSocket.OPEN) {
        socket.send('\n')
      }
    }, 20000)
  }

  socket.onmessage = (e) => {
    const raw = e.data
    if (!raw || raw === '\n') return

    if (raw.startsWith('CONNECTED')) {
      const subFrame = `SUBSCRIBE\nid:waiter-copilot-sub\ndestination:/topic/store/${storeId}/waiters\n\n\0`
      socket.send(subFrame)
      return
    }

    if (raw.startsWith('MESSAGE')) {
      const bodyStart = raw.indexOf('\n\n')
      if (bodyStart < 0) return
      const body = raw
        .slice(bodyStart + 2)
        .replace(/\0+$/g, '')
        .trim()
      if (!body) return
      try {
        const event = JSON.parse(body)
        handleRealtimeEvent(event)
      } catch (parseErr) {
        console.warn('[WaiterCopilot] Event parse error:', parseErr)
      }
    }
  }

  socket.onclose = () => {
    cleanupSocket()
    reconnectTimer = setTimeout(() => {
      connectWebSocket()
    }, 5000)
  }

  socket.onerror = (err) => {
    console.warn('[WaiterCopilot] WebSocket error:', err)
    try {
      socket.close()
    } catch (e) {}
  }
}

const cleanupSocket = () => {
  if (heartbeatTimer) {
    clearInterval(heartbeatTimer)
    heartbeatTimer = null
  }
  if (reconnectTimer) {
    clearTimeout(reconnectTimer)
    reconnectTimer = null
  }
  if (socket) {
    socket.onopen = null
    socket.onmessage = null
    socket.onclose = null
    socket.onerror = null
    try {
      socket.close()
    } catch (e) {}
    socket = null
  }
}

const handleRealtimeEvent = (event) => {
  if (!event || !event.type) return

  if (event.type === 'WAITER_CALL') {
    playNotificationChime()
    const tableText = event.tableNumber ? `${event.tableNumber} 桌` : '餐桌'
    const serviceName = event.serviceType || event.message || '呼叫服务'

    ElNotification({
      title: '🔔 顾客呼叫服务',
      message: `【${tableText}】顾客需要${serviceName}`,
      type: 'warning',
      duration: 8000,
      position: 'top-right'
    })

    messages.value.push({
      role: 'assistant',
      narrative: `🔔 **【顾客呼叫服务提醒】**\n\n• **服务桌号**：${tableText}\n• **需求项目**：${serviceName}${event.selfServiceTip ? '\n• **自助说明**：' + event.selfServiceTip : ''}\n\n已向在岗服务员广播通知，请尽快前往协助！`,
      actionType: 'WAITER_CALL',
      executed: true,
      suggestions: ['查看待出餐菜品', '催一下3号桌所有未上菜品', '查看待清台桌位'],
      deepLinks: [{ label: '前往点单中心', path: '/waiter/orders' }]
    })
    scrollToBottom()
  } else if (event.type === 'WAITER_CALL_CANCEL') {
    const tableText = event.tableNumber ? `${event.tableNumber} 桌` : '餐桌'
    ElNotification({
      title: '顾客已取消呼叫',
      message: `【${tableText}】顾客已取消服务呼叫`,
      type: 'info',
      duration: 4000,
      position: 'top-right'
    })
  }
}

watch(drawerVisible, (visible) => {
  if (!visible && isListening.value) {
    stopSpeechRecognition()
  }
})

onMounted(() => {
  connectWebSocket()
  // 监听窗口尺寸变化，驱动抽屉宽度自适应
  window.addEventListener('resize', handleWindowResize)
})

onUnmounted(() => {
  window.removeEventListener('resize', handleWindowResize)
  // 组件卸载时清理所有轮播/打字机定时器
  stopThinkingRotation()
  clearAllMessageTimers()
  cleanupSocket()
  if (recognitionInstance) {
    try {
      recognitionInstance.abort()
    } catch (_e) {}
    recognitionInstance = null
  }
})
</script>

<style scoped>
.waiter-copilot-container {
  position: relative;
}

/* 悬浮圆形触发按钮 (服务员端琥珀暖色调) */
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
  background: linear-gradient(135deg, #f59e0b 0%, #d97706 100%);
  box-shadow: 0 8px 24px rgba(217, 119, 6, 0.35);
  cursor: pointer;
  transition: all 0.25s cubic-bezier(0.4, 0, 0.2, 1);
  color: #fff;
}

.copilot-floating-trigger:hover {
  transform: translateY(-3px) scale(1.06);
  box-shadow: 0 12px 28px rgba(217, 119, 6, 0.45);
}

.trigger-avatar-wrapper {
  position: relative;
  display: flex;
  align-items: center;
  justify-content: center;
}

.trigger-icon {
  animation: bell-ring 4s infinite ease-in-out;
}

@keyframes bell-ring {
  0%,
  100% {
    transform: rotate(0deg);
  }
  10%,
  30% {
    transform: rotate(14deg);
  }
  20%,
  40% {
    transform: rotate(-14deg);
  }
  50% {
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
  background: linear-gradient(135deg, #fef3c7 0%, #fde68a 100%);
  color: #d97706;
  display: flex;
  align-items: center;
  justify-content: center;
  box-shadow: 0 2px 8px rgba(217, 119, 6, 0.15);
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
  background: linear-gradient(135deg, #f59e0b 0%, #d97706 100%);
  color: #fff;
  padding: 10px 14px;
  border-radius: 14px 14px 2px 14px;
  font-size: 14px;
  line-height: 1.5;
  box-shadow: 0 4px 12px rgba(217, 119, 6, 0.2);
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
  background: linear-gradient(135deg, #f59e0b 0%, #d97706 100%);
  color: #ffffff;
  display: flex;
  align-items: center;
  justify-content: center;
  box-shadow: 0 2px 8px rgba(217, 119, 6, 0.25);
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
  background: linear-gradient(135deg, #f59e0b 0%, #d97706 100%);
  color: #ffffff;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 12px;
  font-weight: 700;
  letter-spacing: 0.5px;
  flex-shrink: 0;
  box-shadow: 0 2px 6px rgba(217, 119, 6, 0.25);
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

/* 简版思维链徽标：每轮工具调用真实完成即点亮一行（流式 thought 帧驱动） */
.thought-steps-area {
  display: flex;
  flex-direction: column;
  gap: 6px;
  margin-bottom: 10px;
}

.thought-step-badge {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 5px 10px;
  background: #fffbeb;
  border: 1px solid #fde68a;
  border-radius: 8px;
  font-size: 12px;
  color: #92400e;
  animation: thought-fade-in-up 0.3s ease;
}

.thought-step-badge.failed {
  background: #fef2f2;
  border-color: #fecaca;
  color: #b91c1c;
}

.step-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #f59e0b;
  flex-shrink: 0;
}

.thought-step-badge.failed .step-dot {
  background: #ef4444;
}

.step-title {
  font-weight: 600;
}

.step-tool {
  margin-left: auto;
  padding: 1px 8px;
  background: #fef3c7;
  border-radius: 6px;
  font-size: 11px;
  font-family: 'SFMono-Regular', Consolas, 'Liberation Mono', Menlo, monospace;
  color: #b45309;
}

@keyframes thought-fade-in-up {
  from {
    opacity: 0;
    transform: translateY(6px);
  }
  to {
    opacity: 1;
    transform: translateY(0);
  }
}

/* 自然语言叙述（Markdown 渲染，换行交给 markdown 处理） */
.narrative-content {
  font-size: 14px;
  color: #1e293b;
  line-height: 1.6;
  margin-bottom: 12px;
}

/* 动作反馈卡片 */
.action-card-box {
  background: #fffbeb;
  border: 1px solid #fef3c7;
  border-radius: 8px;
  padding: 10px 12px;
  margin-bottom: 12px;
}

.action-card-header {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  color: #92400e;
  font-weight: 600;
}

.action-status-badge.success {
  font-size: 12px;
  color: #059669;
  margin-top: 4px;
}

/* 建议引导芯片 */
.suggestions-area {
  margin-bottom: 12px;
}

.suggestions-title {
  font-size: 12px;
  color: #64748b;
  margin-bottom: 6px;
}

.suggestions-flow {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.suggestion-chip {
  display: inline-flex;
  align-items: center;
  padding: 4px 10px;
  border-radius: 999px;
  background: #f1f5f9;
  border: 1px solid #e2e8f0;
  font-size: 12px;
  color: #334155;
  cursor: pointer;
  transition: all 0.2s;
}

.suggestion-chip:hover {
  background: #fef3c7;
  border-color: #fde68a;
  color: #b45309;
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
  background: #fef3c7;
  border-color: #fde68a;
  color: #b45309;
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
  border-color: #f59e0b;
  background: #ffffff;
  box-shadow: 0 0 0 3px rgba(245, 158, 11, 0.15);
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
  background: linear-gradient(135deg, #f59e0b 0%, #d97706 100%);
  cursor: pointer;
  box-shadow: 0 2px 8px rgba(217, 119, 6, 0.35);
}

.capsule-send-btn.active:hover {
  transform: scale(1.05);
}

/* 语音话筒按钮与收音呼吸动效 */
.capsule-mic-btn {
  position: relative;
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
  background: #fef3c7;
  color: #d97706;
  transform: scale(1.05);
}

.capsule-mic-btn:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}

.capsule-mic-btn.listening {
  background: linear-gradient(135deg, #f59e0b 0%, #d97706 100%);
  color: #ffffff;
  box-shadow: 0 0 0 0 rgba(245, 158, 11, 0.7);
  animation: mic-pulse 1.4s infinite;
}

.floating-capsule-input.is-listening {
  border-color: #f59e0b;
  background: #fffbeb;
  box-shadow: 0 0 0 3px rgba(245, 158, 11, 0.15);
}

@keyframes mic-pulse {
  0% {
    box-shadow: 0 0 0 0 rgba(245, 158, 11, 0.7);
  }
  70% {
    box-shadow: 0 0 0 8px rgba(245, 158, 11, 0);
  }
  100% {
    box-shadow: 0 0 0 0 rgba(245, 158, 11, 0);
  }
}

/* 等待态「思考中」组合动画（旋转圆环 + 跳动圆点 + 轮播文案，琥珀主题） */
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
  border: 2px solid #fde68a;
  border-top-color: #d97706;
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
  background: #f59e0b;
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
  color: #b45309;
}

/* ================= Markdown 正文样式（v-html 内容需 :deep 穿透，琥珀主题） ================= */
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
  color: #78350f;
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
  color: #92400e;
}

.md-body :deep(a) {
  color: #d97706;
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
  border: 1px solid #fde68a;
  padding: 6px 10px;
  text-align: left;
  white-space: nowrap;
}

.md-body :deep(th) {
  background: #fef3c7;
  font-weight: 600;
  color: #92400e;
}

/* 行内代码 */
.md-body :deep(code) {
  font-family: 'SFMono-Regular', Consolas, 'Liberation Mono', Menlo, monospace;
  background: #fef3c7;
  border-radius: 4px;
  padding: 1px 5px;
  font-size: 12.5px;
  color: #92400e;
}

/* 代码块：外包容器 + 语言角标 + 深琥珀底 */
.md-body :deep(.code-block-wrapper) {
  position: relative;
  margin: 8px 0;
  border-radius: 8px;
  overflow: hidden;
  border: 1px solid #fde68a;
}

.md-body :deep(.code-lang) {
  position: absolute;
  top: 0;
  right: 0;
  padding: 2px 10px;
  font-size: 11px;
  font-family: 'SFMono-Regular', Consolas, 'Liberation Mono', Menlo, monospace;
  color: #fcd34d;
  background: rgba(69, 26, 3, 0.85);
  border-bottom-left-radius: 6px;
}

.md-body :deep(pre) {
  background: #451a03;
  padding: 10px 12px;
  overflow-x: auto;
  margin: 0;
  border-radius: 0;
}

.md-body :deep(pre code) {
  background: transparent;
  color: #fde68a;
  padding: 0;
  font-size: 12px;
}

/* 引用块：左边框 + 缩进 + 灰字 */
.md-body :deep(blockquote) {
  border-left: 3px solid #f59e0b;
  padding-left: 10px;
  margin: 8px 0;
  color: #64748b;
}

.md-body :deep(blockquote p) {
  margin: 0;
}

.md-body :deep(hr) {
  border: none;
  border-top: 1px solid #fde68a;
  margin: 10px 0;
}
</style>
