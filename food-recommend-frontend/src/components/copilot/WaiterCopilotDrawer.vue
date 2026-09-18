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

    <!-- 侧边抽屉面板 (现代圆角卡片抽屉) -->
    <el-drawer
      v-model="drawerVisible"
      size="520px"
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

                <!-- 自然语言回复文本 -->
                <div class="narrative-content">{{ msg.narrative }}</div>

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

          <!-- 加载中占位 -->
          <div v-if="loading" class="loading-bubble">
            <el-icon class="is-loading"><Loading /></el-icon>
            <span>AI 助手正在同步后厨工单与桌台状态...</span>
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
          <div class="floating-capsule-input">
            <div class="input-prefix-icon">
              <el-icon :size="18"><ChatDotRound /></el-icon>
            </div>
            <input
              v-model="inputPrompt"
              type="text"
              class="capsule-native-input"
              placeholder="输入服务指令，如：催一下3号桌、查看待出餐..."
              :disabled="loading"
              @keydown.enter.prevent="sendMessage"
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
import { ref, nextTick } from 'vue'
import { useRouter } from 'vue-router'
import { Bell, Clock, Position, Loading, ChatDotRound, Delete } from '@element-plus/icons-vue'
import { useAuthStore } from '../../stores/auth'
import { sendWaiterCopilotCommand } from '../../api'

const router = useRouter()
const auth = useAuthStore()

const drawerVisible = ref(false)
const loading = ref(false)
const inputPrompt = ref('')
const chatScrollRef = ref(null)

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

const toggleDrawer = () => {
  drawerVisible.value = !drawerVisible.value
}

const clearMessages = () => {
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

const sendMessage = async () => {
  const query = inputPrompt.value.trim()
  if (!query || loading.value) return

  messages.value.push({
    role: 'user',
    content: query
  })
  inputPrompt.value = ''
  loading.value = true
  scrollToBottom()

  try {
    const res = await sendWaiterCopilotCommand({
      storeId: auth.user?.storeId || 1,
      waiterId: auth.user?.id || 1,
      command: query,
      commandText: query,
      voiceMode: false
    })

    const data = res.data || {}
    const newMsg = {
      role: 'assistant',
      narrative: data.reply || '指令已成功执行。',
      actionType: data.actionType || null,
      executed: Boolean(data.executed),
      suggestions: data.suggestions || [],
      deepLinks: [
        { label: '前往点单中心', path: '/waiter/orders' },
        { label: '查看历史记录', path: '/waiter/history' }
      ]
    }
    messages.value.push(newMsg)
  } catch (err) {
    messages.value.push({
      role: 'assistant',
      narrative: '执行服务员指令时异常：' + (err.message || '网络连接超时'),
      actionType: null,
      executed: false,
      suggestions: ['查看待出餐菜品', '查看所有就餐中桌位'],
      deepLinks: [{ label: '前往点单中心', path: '/waiter/orders' }]
    })
  } finally {
    loading.value = false
    scrollToBottom()
  }
}

const handleDeepLink = (link) => {
  if (!link || !link.path) return
  drawerVisible.value = false
  router.push(link.path)
}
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

/* 自然语言叙述 */
.narrative-content {
  font-size: 14px;
  color: #1e293b;
  line-height: 1.6;
  margin-bottom: 12px;
  white-space: pre-line;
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

.loading-bubble {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12px;
  color: #d97706;
  padding: 8px 12px;
  background: #fffbeb;
  border-radius: 8px;
}
</style>
