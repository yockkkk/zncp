<template>
  <div class="copilot-container">
    <!-- 悬浮触发圆形小图标 (参考腾讯云智能助手风格) -->
    <div class="copilot-floating-trigger" @click="toggleDrawer">
      <div class="trigger-avatar-wrapper">
        <el-icon :size="26" class="trigger-icon"><MagicStick /></el-icon>
        <span class="trigger-badge" />
      </div>
      <span class="trigger-label">AI 助手</span>
    </div>

    <!-- 侧边抽屉面板 -->
    <el-drawer
      v-model="drawerVisible"
      title="智味经营 AI 专属顾问"
      size="500px"
      direction="rtl"
      :destroy-on-close="false"
      class="copilot-drawer"
    >
      <template #header>
        <div class="drawer-header-custom">
          <div class="header-left">
            <div class="header-avatar">
              <el-icon :size="20"><Cpu /></el-icon>
            </div>
            <div>
              <div class="header-title">智味经营 AI 专属顾问</div>
              <div class="header-subtitle">多智能体实时协同 · 深度商业决策分析</div>
            </div>
          </div>
          <el-tag size="small" type="success" effect="dark" round>运行中</el-tag>
        </div>
      </template>

      <div class="drawer-body">
        <!-- 快捷场景推荐标签 -->
        <div class="quick-prompts">
          <div class="prompt-tip">快捷询问场景：</div>
          <div class="chips-row">
            <el-tag
              v-for="(chip, idx) in presetPrompts"
              :key="idx"
              class="prompt-chip"
              effect="plain"
              @click="sendPresetPrompt(chip)"
            >
              {{ chip }}
            </el-tag>
          </div>
        </div>

        <!-- 对话流水 -->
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
            <div v-else class="assistant-card">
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
                    <div v-for="(dishItem, dIdx) in widget.data" :key="dIdx" class="dish-tag-group">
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

          <!-- 加载中占位 -->
          <div v-if="loading" class="loading-bubble">
            <el-icon class="is-loading"><Loading /></el-icon>
            <span>多智能体正在检索多源数据并协同计算中...</span>
          </div>
        </div>

        <!-- 底部输入栏 -->
        <div class="drawer-footer">
          <el-input
            v-model="inputPrompt"
            placeholder="问问 AI，例如：帮我统计这两天的销量高菜品和哪些菜品新增了哪些评论..."
            :rows="2"
            type="textarea"
            resize="none"
            @keydown.enter.prevent="sendMessage"
          />
          <div class="footer-actions">
            <span class="hint-text">按 Enter 键发送</span>
            <el-button
              type="primary"
              :loading="loading"
              :disabled="!inputPrompt.trim()"
              @click="sendMessage"
            >
              发送诉求
            </el-button>
          </div>
        </div>
      </div>
    </el-drawer>
  </div>
</template>

<script setup>
import { ref, nextTick } from 'vue'
import { useRouter } from 'vue-router'
import {
  MagicStick,
  Cpu,
  Search,
  TrendCharts,
  Position,
  ArrowDown,
  ArrowUp,
  Loading
} from '@element-plus/icons-vue'
import { sendOwnerCopilotChat } from '../../api'

const router = useRouter()
const drawerVisible = ref(false)
const loading = ref(false)
const inputPrompt = ref('')
const chatScrollRef = ref(null)

const presetPrompts = [
  '帮我统计这两天的销量高菜品和哪些菜品新增了哪些评论',
  '查看今日异常损耗与跑单对账',
  '分析当前各桌台就餐状态',
  '生成主厨菜品改良建议'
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
</script>

<style scoped>
.copilot-container {
  position: relative;
}

/* 类似腾讯云助手 Kiki 的悬浮按钮 */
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
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background-color: #10b981;
  border: 2px solid #fff;
}

.trigger-label {
  font-size: 10px;
  font-weight: 500;
  margin-top: 1px;
  letter-spacing: 0.5px;
}

/* 抽屉样式定制 */
.drawer-header-custom {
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
  width: 38px;
  height: 38px;
  border-radius: 8px;
  background: linear-gradient(135deg, #eff6ff 0%, #dbeafe 100%);
  color: #2563eb;
  display: flex;
  align-items: center;
  justify-content: center;
}

.header-title {
  font-size: 16px;
  font-weight: 600;
  color: #1e293b;
}

.header-subtitle {
  font-size: 12px;
  color: #64748b;
  margin-top: 2px;
}

.drawer-body {
  display: flex;
  flex-direction: column;
  height: calc(100vh - 120px);
}

/* 快捷推荐提示 */
.quick-prompts {
  padding: 12px 16px;
  background-color: #f8fafc;
  border-bottom: 1px solid #e2e8f0;
}

.prompt-tip {
  font-size: 12px;
  color: #64748b;
  margin-bottom: 8px;
}

.chips-row {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.prompt-chip {
  cursor: pointer;
  transition: all 0.2s;
  background-color: #ffffff;
}

.prompt-chip:hover {
  color: #2563eb;
  border-color: #bfdbfe;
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
  background: #2563eb;
  color: #fff;
  padding: 10px 14px;
  border-radius: 12px 12px 2px 12px;
  font-size: 14px;
  line-height: 1.5;
  box-shadow: 0 2px 8px rgba(37, 99, 235, 0.15);
}

.message-wrapper.assistant {
  align-self: flex-start;
  width: 100%;
}

.assistant-card {
  background: #ffffff;
  border: 1px solid #e2e8f0;
  border-radius: 12px;
  padding: 14px;
  box-shadow: 0 2px 10px rgba(0, 0, 0, 0.04);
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
  margin-bottom: 14px;
}

/* 挂件区域 */
.widgets-area {
  display: flex;
  flex-direction: column;
  gap: 12px;
  margin-bottom: 14px;
}

.widget-card {
  background: #f8fafc;
  border: 1px solid #e2e8f0;
  border-radius: 8px;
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

/* 底部输入框 */
.drawer-footer {
  padding: 12px 16px;
  border-top: 1px solid #e2e8f0;
  background: #ffffff;
}

.footer-actions {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-top: 8px;
}

.hint-text {
  font-size: 11px;
  color: #94a3b8;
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
