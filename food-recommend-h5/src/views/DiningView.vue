<script setup>
/**
 * 顾客点餐页 —— 对应小程序 pages/dining/dining.{js,wxml,wxss}（3429 / 1176 / 4445 行）。
 *
 * 视图只负责模板与事件接线；全部状态机 / 守卫 / 轮询 / 动画 / 语音逻辑落在 stores/dining.js，
 * 以保持与小程序 Page 的一对一映射（data → store state，method → store action）。
 * 关键约定见实施计划 §3（WXML→Vue 映射）与 §6/§7（鉴权、语音）。
 */
import { onMounted, onUnmounted } from 'vue'
import { useRoute } from 'vue-router'
import { useDiningStore } from '../stores/dining'
import AppScrollView from '../components/AppScrollView.vue'
import AppRichText from '../components/AppRichText.vue'
import { showToast } from '../platform/overlay'
import '../styles/pages/dining/dining.css'

const route = useRoute()
const d = useDiningStore()

/** AI 配餐麦克风指针事件包装：支持指针捕获与取消 */
function onAiVoicePointerDown(e) {
  try {
    e.currentTarget?.setPointerCapture?.(e.pointerId)
  } catch (_) {}
  d.startRecord()
}

function onAiVoicePointerUp(e) {
  try {
    e.currentTarget?.releasePointerCapture?.(e.pointerId)
  } catch (_) {}
  d.stopRecord()
}

function onAiVoicePointerCancel(e) {
  try {
    e.currentTarget?.releasePointerCapture?.(e.pointerId)
  } catch (_) {}
  d.cancelRecord()
}

/** Copilot 麦克风：快速点按（<400ms）不产生有效录音，给明确提示避免按钮"像坏的"
 *  （对齐小程序 toggleVoiceMode dining.js:3412 的兜底意图） */
let copilotMicDownAt = 0
function onCopilotMicDown(e) {
  try {
    e.currentTarget?.setPointerCapture?.(e.pointerId)
  } catch (_) {}
  copilotMicDownAt = Date.now()
  d.startCopilotRecord()
}
function onCopilotMicUp(e) {
  try {
    e.currentTarget?.releasePointerCapture?.(e.pointerId)
  } catch (_) {}
  const quickTap = Date.now() - copilotMicDownAt < 400
  d.stopCopilotRecord()
  if (quickTap) {
    showToast({ title: '请按住麦克风说话，松手后自动识别', icon: 'none' })
  }
}
function onCopilotMicCancel(e) {
  try {
    e.currentTarget?.releasePointerCapture?.(e.pointerId)
  } catch (_) {}
  d.cancelCopilotRecord()
}

/** 对应小程序 onHide/onShow：切后台停轮询并收尾动画，切回前台做状态守卫 */
function onVisibilityChange() {
  if (document.hidden) d.handleHide()
  else d.handleShow()
}

onMounted(async () => {
  // 与小程序一致：先 onLoad（解析身份 → 检测/恢复会话），再 onShow（状态守卫）
  await d.initDining({ ...route.query })
  await d.handleShow()
  document.addEventListener('visibilitychange', onVisibilityChange)
})

onUnmounted(() => {
  document.removeEventListener('visibilitychange', onVisibilityChange)
  d.cleanup()
})
</script>

<template>
  <div class="page-dining app-page">
    <div class="dining-page">
      <!-- 顶部导航与桌台信息条 -->
      <div class="top-nav-bar">
        <div class="nav-action" @click="d.onExitTable()">
          <span class="nav-icon">🔄</span>
          <span class="nav-text">换桌/重扫</span>
        </div>
        <div class="nav-center">
          <div class="nav-title-row">
            <span class="nav-table-title" @click="d.showTableAndPartyModal()">
              {{ d.tableNumber || (d.tableId ? '#' + d.tableId : '未选桌') }}
            </span>
            <!--
              顶栏身份入口（修法 A：恢复小程序 ≤1.2.0 的交互）。
              背景：小程序在 85596f8（2026-09-20）把这里的 bindtap 从 openProfileModal
              改成了 openPartySizeModal，兜底文案也从 '👤 登记信息' 改成 partySizeText；
              但「姓名/电话」只有留资弹窗能写入，入口删掉后顶栏就永远只剩"2人"——
              小程序因为能拿到微信昵称所以不受影响，H5 是访客身份、必须靠这个入口手填。
              故此处恢复为打开留资弹窗；人数入口仍保留在下方 nav-table-sub 与开台弹窗。
              ⚠️ 这是对当前小程序的一次**有意偏离**（等于回到它的旧版交互），
                 若要两端一致，小程序 dining.wxml:11/12 需做同样的两行改动并重新发布。
            -->
            <div class="customer-pill" @click="d.openProfileModal()">
              <span class="pill-name">
                {{
                  d.customerName
                    ? d.customerName + ' ' + (d.customerPhoneMasked || '')
                    : '👤 登记信息'
                }}
              </span>
              <span class="pill-edit">✏️</span>
            </div>
          </div>
          <span class="nav-table-sub" @click="d.openPartySizeModal()">
            {{
              d.sessionId
                ? (d.partySizeText || d.partySize + '人') + '就餐 · 堂食中 ✏️'
                : d.tablePickerVisible
                  ? '请点选桌台 👆'
                  : '正在绑定桌台...'
            }}
          </span>
        </div>
        <div class="nav-right-actions">
          <div
            id="btn-order-history"
            class="nav-action nav-action-history"
            @click="d.goOrderHistory()"
          >
            <span class="nav-icon">📜</span>
            <span class="nav-text">消费记录</span>
          </div>
          <div class="nav-action" @click="d.goWaiterEntry()">
            <span class="nav-icon">👨‍🍳</span>
            <span class="nav-text">店员通道</span>
          </div>
        </div>
      </div>

      <!-- 三 Tab 分段选项卡 -->
      <div class="tab-segments">
        <div
          class="tab-item"
          :class="{ active: d.activeTab === 'menu' }"
          @click="d.switchTab('menu')"
        >
          <span class="tab-title">📖 自主选菜</span>
          <div v-if="d.activeTab === 'menu'" class="tab-indicator"></div>
        </div>
        <div class="tab-item" :class="{ active: d.activeTab === 'ai' }" @click="d.switchTab('ai')">
          <span class="tab-title">✨ AI智能配餐</span>
          <div v-if="d.activeTab === 'ai'" class="tab-indicator"></div>
        </div>
        <div
          class="tab-item"
          :class="{ active: d.activeTab === 'order' }"
          @click="d.switchTab('order')"
        >
          <span class="tab-title">🧾 我的桌单</span>
          <span v-if="d.hasActiveOrders" class="tab-badge">{{ d.grandTotalQuantity }}</span>
          <div v-if="d.activeTab === 'order'" class="tab-indicator"></div>
        </div>
      </div>

      <!-- ==================== Tab 1: 自主选菜 ==================== -->
      <div v-if="d.activeTab === 'menu'" class="tab-content menu-view">
        <div class="menu-layout">
          <!-- 左侧分类侧边栏 -->
          <AppScrollView direction="y" class="category-sidebar">
            <div
              v-for="(cat, index) in d.categories"
              :key="cat.category"
              class="cat-item"
              :class="{ active: d.currentCategoryIndex === index }"
              @click="d.selectCategory(index)"
            >
              <span class="cat-name">{{ cat.category }}</span>
              <span class="cat-count">({{ cat.count }})</span>
            </div>
          </AppScrollView>

          <!-- 右侧菜品列表 -->
          <AppScrollView direction="y" class="dish-scroll-area" :into-view="d.dishScrollTarget">
            <div class="dish-list">
              <div
                v-for="dish in d.currentDishes"
                :id="'dish-' + dish.id"
                :key="dish.id"
                class="dish-card"
                :class="{ 'highlight-pulse': d.highlightDishId == dish.id }"
              >
                <div class="dish-cover-box">
                  <img v-if="dish.imageUrl" class="dish-cover" :src="dish.imageUrl" alt="" />
                  <div v-else class="dish-placeholder">🍲</div>
                </div>
                <div class="dish-info">
                  <span class="dish-title">{{ dish.name }}</span>
                  <span v-if="dish.description" class="dish-desc">{{ dish.description }}</span>
                  <div class="dish-tags-row">
                    <span v-if="dish.taste" class="tag-pill">{{ dish.taste }}</span>
                    <span v-if="dish.sales" class="tag-pill sales">月售 {{ dish.sales }}</span>
                  </div>
                  <div class="dish-bottom-row">
                    <div class="dish-price-box">
                      <span class="currency">¥</span>
                      <span class="price-val">{{ dish.price }}</span>
                    </div>
                    <div class="stepper-box">
                      <div
                        v-if="d.cart[dish.id] && d.cart[dish.id].quantity > 0"
                        class="step-btn minus"
                        @click="d.decFromCart(dish)"
                      >
                        -
                      </div>
                      <span v-if="d.cart[dish.id] && d.cart[dish.id].quantity > 0" class="step-num">
                        {{ d.cart[dish.id].quantity }}
                      </span>
                      <div class="step-btn plus" @click="d.addToCart(dish)">+</div>
                    </div>
                  </div>
                </div>
              </div>
              <!-- 底部垫高防止被购物车挡住 -->
              <div class="bottom-padding"></div>
            </div>
          </AppScrollView>
        </div>
      </div>

      <!-- ==================== Tab 2: AI 智能配餐 ==================== -->
      <div v-if="d.activeTab === 'ai'" class="tab-content ai-view">
        <!-- 生成中动效卡片 -->
        <div v-if="d.generating" class="ai-generating-card">
          <div class="gen-pulse-halo">
            <span class="gen-halo-icon">✨</span>
          </div>
          <div class="gen-info-box">
            <span class="gen-title">AI 正在综合搭配本桌菜单…</span>
            <span class="gen-desc">深度权衡全员口味、安全红线禁忌与预算方案，请稍候几秒钟。</span>
          </div>
        </div>

        <!-- 1. 顶置对话与就餐需求录入舱 -->
        <div v-if="!d.generating" class="hero-chat-card custom-note-drawer">
          <div class="hero-chat-header">
            <div class="hero-chat-title-wrap">
              <div class="hero-ai-badge">🤖</div>
              <div class="hero-chat-titles">
                <span class="hero-chat-title">AI 智能配餐助手</span>
                <span class="hero-chat-sub">直接说出或输入就餐需求，AI 自动理解并智能配置</span>
              </div>
            </div>
          </div>

          <!-- 语音录制交互条（Web 下用 pointer 长按，替代 bindtouchstart/end） -->
          <div v-if="d.voiceSupported" class="ai-voice-section">
            <button
              class="ai-voice-btn"
              :class="{ 'is-listening': d.listening }"
              :disabled="d.submitting || !d.sessionId"
              @pointerdown.prevent="onAiVoicePointerDown($event)"
              @pointerup.prevent="onAiVoicePointerUp($event)"
              @pointercancel.prevent="onAiVoicePointerCancel($event)"
            >
              <span class="ai-mic-icon">{{ d.listening ? '🔴' : '🎙️' }}</span>
              <span class="ai-voice-label">
                {{ d.listening ? '正在倾听需求... 松开发送' : '按住说话 录入就餐需求与偏好' }}
              </span>
              <div v-if="d.listening" class="ai-soundwave">
                <div class="wave-col w1"></div>
                <div class="wave-col w2"></div>
                <div class="wave-col w3"></div>
                <div class="wave-col w4"></div>
              </div>
            </button>
          </div>

          <!-- 文本输入框 -->
          <div class="ai-input-wrapper">
            <textarea
              class="ai-textarea"
              maxlength="500"
              placeholder="例如：“4个人同学聚餐，想吃点川菜微辣，不要香菜，人均60元左右”..."
              :value="d.voiceText"
              @input="d.onVoiceInput($event.target.value)"
            ></textarea>
            <div v-if="d.voiceText.length > 0" class="ai-char-count">
              {{ d.voiceText.length }}/500
            </div>
          </div>

          <!-- 灵感快捷意图气泡 -->
          <div class="ai-quick-chips-wrapper">
            <div class="quick-chips-label">💡 快捷灵感：</div>
            <AppScrollView direction="x" class="ai-chips-scroll">
              <div
                v-for="chip in d.aiQuickChips"
                :key="chip"
                class="ai-quick-chip"
                @click="d.appendAiQuickChip(chip)"
              >
                + {{ chip }}
              </div>
            </AppScrollView>
          </div>

          <!-- 操作按钮条 -->
          <div class="ai-action-bar">
            <button
              class="ai-ghost-btn"
              :disabled="d.submitting || !d.voiceText"
              @click="d.clearVoice()"
            >
              <span class="btn-icon">🗑️</span>
              <span>清空</span>
            </button>
            <button
              class="ai-submit-btn"
              :class="{ 'btn-disabled': !d.sessionId || !d.voiceText }"
              :disabled="!d.sessionId || !d.voiceText"
              @click="d.submitVoiceText()"
            >
              <span class="btn-icon">⚡</span>
              <span>识别并融合</span>
            </button>
          </div>
        </div>

        <!-- 2. 抽屉式精细偏好定制卡片 -->
        <div v-if="!d.generating" class="matrix-card collapsible-matrix-card">
          <div class="collapsible-header-bar" @click="d.toggleOptionsDrawer()">
            <div class="collapsible-header-main">
              <div class="collapsible-title-line">
                <span class="collapsible-title">⚙️ 场景·预算·偏好选项卡</span>
                <span class="drawer-toggle-badge" :class="{ 'is-open': d.showOptionsDrawer }">
                  {{ d.showOptionsDrawer ? '收起选项 ▴' : '展开精细定制 ▾' }}
                </span>
              </div>
              <div class="mini-summary-pill-row">
                <span class="mini-pill">👥 {{ d.selectedPeople }}人</span>
                <span class="mini-pill scene">🎉 {{ d.selectedScene }}</span>
                <span class="mini-pill budget">
                  💰 {{ d.customBudget ? '¥' + d.customBudget : d.selectedBudget }}
                </span>
                <span v-if="d.selectedTastes.length" class="mini-pill">
                  🌶️ {{ d.selectedTastes[0]
                  }}{{ d.selectedTastes.length > 1 ? '+' + (d.selectedTastes.length - 1) : '' }}
                </span>
                <span v-if="d.selectedAvoids.length" class="mini-pill danger">
                  🛡️ {{ d.selectedAvoids[0]
                  }}{{ d.selectedAvoids.length > 1 ? '+' + (d.selectedAvoids.length - 1) : '' }}
                </span>
              </div>
            </div>
            <div class="matrix-reset-btn" @click.stop="d.resetPreferences()">
              <span class="reset-icon">🔄</span>
              <span class="reset-txt">重置</span>
            </div>
          </div>

          <div v-if="d.showOptionsDrawer" class="matrix-drawer-body">
            <!-- 1. 就餐人数 -->
            <div class="matrix-section">
              <div class="section-title-row">
                <span class="section-badge">1</span>
                <span class="section-name">就餐人数</span>
                <span class="section-current">已选：{{ d.selectedPeople }} 人</span>
              </div>
              <div class="people-segmented-bar">
                <div
                  v-for="opt in d.PEOPLE_OPTIONS"
                  :key="opt.val"
                  class="people-segment-item"
                  :class="{ active: d.selectedPeople === opt.val }"
                  @click="d.onSelectPeople(opt.val)"
                >
                  <span class="segment-label">{{ opt.label }}</span>
                </div>
              </div>
            </div>

            <!-- 2. 就餐场景 -->
            <div class="matrix-section">
              <div class="section-title-row">
                <span class="section-badge">2</span>
                <span class="section-name">就餐场景</span>
                <span class="section-current">已选：{{ d.selectedScene }}</span>
              </div>
              <div class="scene-card-grid">
                <div
                  v-for="scene in d.SCENE_OPTIONS"
                  :key="scene.val"
                  class="scene-grid-item"
                  :class="{ active: d.selectedScene === scene.val }"
                  @click="d.onSelectScene(scene.val)"
                >
                  <span class="scene-item-icon">{{ scene.icon }}</span>
                  <div class="scene-item-text">
                    <span class="scene-name">{{ scene.label }}</span>
                    <span class="scene-desc">{{ scene.desc }}</span>
                  </div>
                  <span v-if="d.selectedScene === scene.val" class="scene-check">✓</span>
                </div>
              </div>
            </div>

            <!-- 3. 预算定位 -->
            <div class="matrix-section">
              <div class="section-title-row">
                <span class="section-badge">3</span>
                <span class="section-name">预算定位</span>
                <span class="section-current">
                  已选：{{ d.customBudget ? '自定义 ¥' + d.customBudget : d.selectedBudget }}
                </span>
              </div>
              <div class="budget-capsule-grid">
                <div
                  v-for="budget in d.BUDGET_OPTIONS"
                  :key="budget.val"
                  class="budget-capsule-item"
                  :class="{ active: !d.customBudget && d.selectedBudget === budget.val }"
                  @click="d.onSelectBudget(budget.val)"
                >
                  <span class="budget-icon">{{ budget.icon }}</span>
                  <div class="budget-meta">
                    <span class="budget-title">{{ budget.label }}</span>
                    <span class="budget-sub">{{ budget.sub }}</span>
                  </div>
                </div>
              </div>
              <div class="custom-budget-row">
                <span class="custom-budget-hint">或输入具体预算：</span>
                <div
                  class="custom-budget-field"
                  :class="{ 'has-val': d.customBudget, 'is-focused': d.customBudgetFocus }"
                >
                  <span class="budget-currency-prefix">¥</span>
                  <input
                    class="custom-budget-input"
                    type="text"
                    placeholder="如: 人均50 或 整桌300"
                    :value="d.customBudget"
                    @focus="d.onTapCustomBudgetField"
                    @blur="d.onCustomBudgetBlur"
                    @input="d.onCustomBudgetInput($event.target.value)"
                  />
                  <span
                    v-if="d.customBudget"
                    class="budget-clear-btn"
                    @click.stop="d.clearCustomBudget()"
                  >
                    ✕
                  </span>
                </div>
              </div>
            </div>

            <!-- 4. 口味偏好 -->
            <div class="matrix-section">
              <div class="section-title-row">
                <span class="section-badge">4</span>
                <span class="section-name">口味倾向 (可多选)</span>
              </div>
              <div class="multi-chip-row">
                <div
                  v-for="taste in d.TASTE_OPTIONS"
                  :key="taste"
                  class="filter-chip-item"
                  :class="{
                    active:
                      (d.selectedTastesMap && d.selectedTastesMap[taste]) ||
                      d.selectedTastes.includes(taste)
                  }"
                  @click="d.onToggleTaste(taste)"
                >
                  <span
                    v-if="
                      (d.selectedTastesMap && d.selectedTastesMap[taste]) ||
                      d.selectedTastes.includes(taste)
                    "
                    class="chip-check"
                  >
                    ✓
                  </span>
                  <span class="chip-name">{{ taste }}</span>
                </div>
              </div>
            </div>

            <!-- 5. 安全红线与忌口 -->
            <div class="matrix-section">
              <div class="section-title-row">
                <span class="section-badge danger">5</span>
                <span class="section-name">避忌与安全红线 (可多选)</span>
              </div>
              <div class="multi-chip-row">
                <div
                  v-for="avoid in d.AVOID_OPTIONS"
                  :key="avoid"
                  class="filter-chip-item avoid-chip"
                  :class="{
                    active:
                      (d.selectedAvoidsMap && d.selectedAvoidsMap[avoid]) ||
                      d.selectedAvoids.includes(avoid)
                  }"
                  @click="d.onToggleAvoid(avoid)"
                >
                  <span
                    v-if="
                      (d.selectedAvoidsMap && d.selectedAvoidsMap[avoid]) ||
                      d.selectedAvoids.includes(avoid)
                    "
                    class="chip-check"
                  >
                    🛡️
                  </span>
                  <span class="chip-name">{{ avoid }}</span>
                </div>
              </div>
            </div>

            <div class="drawer-collapse-bar" @click="d.toggleOptionsDrawer()">
              <span class="drawer-collapse-btn">▲ 收起选项卡</span>
            </div>
          </div>
        </div>

        <!-- 3. 核心决策区：生成专属菜单呼出卡 -->
        <div v-if="d.sessionId && !d.generating" class="ai-cta-card">
          <div class="cta-summary-pill-row">
            <span class="cta-pill">{{ d.selectedPeople }} 人就餐</span>
            <span class="cta-pill highlight">场景: {{ d.selectedScene }}</span>
            <span class="cta-pill">
              预算: {{ d.customBudget ? '¥' + d.customBudget : d.selectedBudget }}
            </span>
            <span v-if="d.selectedTastes.length" class="cta-pill taste">
              {{ d.selectedTastes[0]
              }}{{ d.selectedTastes.length > 1 ? ' +' + (d.selectedTastes.length - 1) : '' }}
            </span>
          </div>
          <div class="cta-info">
            <span class="cta-title">✨ 配餐矩阵已配置，随时生成菜单</span>
            <span class="cta-subtitle">
              AI 将融合本桌 {{ d.selectedPeople }} 人画像、{{ d.selectedScene }}
              场景与安全红线深度配菜
            </span>
          </div>
          <button class="cta-primary-btn" @click="d.triggerRecommend()">
            <span class="cta-btn-icon">⚡</span>
            <span class="cta-btn-txt">生成专属菜单</span>
          </button>
        </div>

        <!-- 推荐结果展示区 -->
        <div v-if="d.result" class="ai-result-section">
          <div class="result-header-bar">
            <div class="result-title-wrap">
              <span class="result-section-title">👨‍🍳 AI 精选推荐方案</span>
              <span
                v-if="d.result.recommendations && d.result.recommendations.length > 0"
                class="result-count-tag"
              >
                共 {{ d.result.recommendations.length }} 道搭配
              </span>
            </div>
            <button class="result-adopt-all-btn" @click="d.adoptAllAiDishes()">
              <span class="btn-icon">🛒</span>
              <span>一键加入点单</span>
            </button>
          </div>

          <div v-if="d.result.openingScript" class="sommelier-quote-card">
            <span class="quote-mark left">“</span>
            <span class="quote-content">{{ d.result.openingScript }}</span>
            <span class="quote-mark right">”</span>
          </div>

          <div class="ai-dish-list">
            <div v-for="rec in d.result.recommendations" :key="rec.dishId" class="ai-dish-card">
              <div class="dish-main-info">
                <div class="dish-name-price-row">
                  <span class="dish-name">{{ rec.name }}</span>
                  <div class="dish-price-tag">
                    <span class="currency">¥</span>
                    <span class="price-val">{{ rec.price }}</span>
                  </div>
                </div>
                <div v-if="rec.reason" class="dish-reason-row">
                  <span class="reason-icon">💡</span>
                  <span class="dish-reason-txt">{{ rec.reason }}</span>
                </div>
                <div class="dish-meta-row">
                  <span v-if="rec.score" class="dish-score-badge">🎯 推荐度 {{ rec.score }}分</span>
                  <span v-if="rec.calories" class="dish-cal-badge">🔥 {{ rec.calories }} kcal</span>
                </div>
              </div>
              <div class="dish-action-col">
                <button
                  class="dish-adopt-btn"
                  :class="{
                    'is-in-cart':
                      d.cart[rec.dishId || rec.id] && d.cart[rec.dishId || rec.id].quantity > 0
                  }"
                  @click="d.adoptAiDish(rec)"
                >
                  <span
                    v-if="d.cart[rec.dishId || rec.id] && d.cart[rec.dishId || rec.id].quantity > 0"
                  >
                    已选 {{ d.cart[rec.dishId || rec.id].quantity }}
                  </span>
                  <span v-else>+ 选入</span>
                </button>
              </div>
            </div>
          </div>
        </div>
        <div class="ai-bottom-spacer"></div>
      </div>

      <!-- ==================== Tab 3: 我的桌单 ==================== -->
      <div v-if="d.activeTab === 'order'" class="tab-content order-view">
        <div v-if="!d.hasActiveOrders" class="empty-order-panel">
          <span class="empty-icon">🍽️</span>
          <span class="empty-title">本桌暂无提交的订单</span>
          <span class="empty-desc">
            您可以前往【自主选菜】或【AI智能配餐】挑选心仪美味并提交后厨。
          </span>
          <button class="primary-btn compact" @click="d.switchTab('menu')">去自主选菜</button>
        </div>

        <template v-else>
          <div class="stage-timeline-card">
            <div class="timeline-header">
              <span class="stage-badge" :class="'stage-' + d.diningStage">{{
                d.diningStageDesc
              }}</span>
              <span class="refresh-link" @click="d.loadSessionStatus(true)">🔄 刷新状态</span>
            </div>
            <div class="stepper-track">
              <div
                class="stepper-step"
                :class="{
                  'step-done': ['PENDING', 'COOKING', 'SERVED', 'CHECKED_OUT'].includes(
                    d.diningStage
                  )
                }"
              >
                <div class="step-circle">1</div>
                <span class="step-label">已下单</span>
              </div>
              <div
                class="stepper-line"
                :class="{
                  'line-done': ['COOKING', 'SERVED', 'CHECKED_OUT'].includes(d.diningStage)
                }"
              ></div>
              <div
                class="stepper-step"
                :class="{
                  'step-done': ['COOKING', 'SERVED', 'CHECKED_OUT'].includes(d.diningStage)
                }"
              >
                <div class="step-circle">2</div>
                <span class="step-label">制作中</span>
              </div>
              <div
                class="stepper-line"
                :class="{ 'line-done': ['SERVED', 'CHECKED_OUT'].includes(d.diningStage) }"
              ></div>
              <div
                class="stepper-step"
                :class="{ 'step-done': ['SERVED', 'CHECKED_OUT'].includes(d.diningStage) }"
              >
                <div class="step-circle">3</div>
                <span class="step-label">已上齐</span>
              </div>
            </div>
          </div>

          <div class="order-quick-actions">
            <button class="action-card-btn add-btn" @click="d.switchTab('menu')">
              <span class="btn-icon">➕</span>
              <span class="btn-text">继续加菜</span>
            </button>
            <button class="action-card-btn call-btn" @click="d.callWaiterService()">
              <span class="btn-icon">🔔</span>
              <span class="btn-text">呼叫服务员</span>
            </button>
          </div>

          <div v-for="(order, oIdx) in d.orders" :key="order.id || oIdx" class="order-card">
            <div class="order-card-header">
              <span class="order-batch-title">点单批次 #{{ oIdx + 1 }}</span>
              <span class="order-status-pill" :class="'status-' + order.status">
                {{
                  order.status === 'PENDING'
                    ? '待接单'
                    : order.status === 'CONFIRMED'
                      ? '制作中'
                      : order.status === 'SERVED'
                        ? '已上菜'
                        : order.status === 'COMPLETED'
                          ? '已完成'
                          : order.status === 'CANCELLED'
                            ? '已取消'
                            : order.status
                }}
              </span>
            </div>
            <div class="order-item-table">
              <div
                v-for="(dishItem, diIdx) in order.items"
                :key="dishItem.dishId || diIdx"
                class="order-item-row"
              >
                <div class="order-dish-info">
                  <span class="order-dish-name">{{ dishItem.name }}</span>
                  <span v-if="dishItem.specification" class="item-spec-badge">
                    {{ dishItem.specification }}
                  </span>
                </div>
                <span class="order-dish-qty">× {{ dishItem.quantity }}</span>
                <span class="order-dish-price">¥{{ dishItem.price }}</span>
              </div>
            </div>
            <div class="order-card-footer">
              <span class="order-time">{{ order.createTime || '' }}</span>
              <span class="order-batch-total">本单小计：¥{{ order.totalAmount }}</span>
            </div>
          </div>

          <div class="grand-total-card">
            <div class="grand-total-row">
              <span class="grand-label">本桌累计点单：</span>
              <span class="grand-qty">{{ d.grandTotalQuantity }} 份</span>
            </div>
            <div class="grand-total-row">
              <span class="grand-label">消费总计：</span>
              <span class="grand-amount">¥{{ d.grandTotalAmount }}</span>
            </div>
            <button
              class="checkout-btn"
              :class="
                d.diningStage === 'SERVED'
                  ? 'checkout-btn-highlight'
                  : d.diningStage === 'CHECKED_OUT'
                    ? 'checkout-btn-paid'
                    : 'checkout-btn-disabled'
              "
              :disabled="d.diningStage !== 'SERVED'"
              @click="d.openCheckoutModal()"
            >
              <span class="checkout-btn-icon">
                {{
                  d.diningStage === 'SERVED' ? '💳' : d.diningStage === 'CHECKED_OUT' ? '✅' : '🍳'
                }}
              </span>
              <span class="checkout-btn-text">
                {{
                  d.diningStage === 'CHECKED_OUT'
                    ? '已结账完成'
                    : d.diningStage === 'SERVED'
                      ? '菜品已上齐 · 立即结账'
                      : '菜品制作中 · 上齐后结账'
                }}
              </span>
            </button>
          </div>
        </template>
        <div class="bottom-padding"></div>
      </div>

      <!-- ==================== 统一悬浮购物车底栏 ==================== -->
      <div
        v-if="(d.activeTab === 'menu' || d.activeTab === 'ai') && d.cartCount > 0"
        class="floating-cart-bar"
      >
        <div class="cart-summary" @click="d.toggleCartPopup()">
          <div class="cart-icon-wrapper" :class="{ 'cart-bounce': d.cartBouncing }">
            <span class="cart-icon">🛒</span>
            <span class="cart-count-badge" :class="{ 'cart-bounce': d.cartBouncing }">
              {{ d.cartCount }}
            </span>
          </div>
          <div class="cart-amount-box">
            <span class="cart-currency">¥</span>
            <span class="cart-total-price">{{ d.cartTotal }}</span>
            <span class="cart-detail-tip">（点击明细）</span>
          </div>
        </div>
        <button class="cart-submit-btn" @click="d.submitOrder()">去下单 ({{ d.cartCount }})</button>
      </div>

      <!-- ==================== 购物车弹窗详情 ==================== -->
      <div v-if="d.cartPopupVisible" class="cart-popup-mask" @click="d.toggleCartPopup()">
        <div class="cart-popup-content" @click.stop>
          <div class="cart-popup-header">
            <span class="popup-title">已选菜品清单</span>
            <span class="clear-cart-btn" @click="d.clearCart()">清空购物车</span>
          </div>
          <AppScrollView direction="y" class="cart-popup-list">
            <div v-for="item in d.cartList" :key="item.dishId" class="cart-popup-item">
              <div class="popup-item-info">
                <span class="popup-item-name">{{ item.name }}</span>
                <span v-if="item.specification" class="item-spec-badge">{{
                  item.specification
                }}</span>
              </div>
              <span class="popup-item-price">¥{{ item.price }}</span>
              <div class="stepper-box">
                <div class="step-btn minus" @click="d.decFromCart(item)">-</div>
                <span class="step-num">{{ item.quantity }}</span>
                <div class="step-btn plus" @click="d.addToCart(item)">+</div>
              </div>
            </div>
          </AppScrollView>
          <div class="cart-popup-footer">
            <div class="popup-total-box">
              <span>合计：</span>
              <span class="popup-price">¥{{ d.cartTotal }}</span>
            </div>
            <button class="popup-submit-btn" @click="d.submitOrder()">确认下单</button>
          </div>
        </div>
      </div>

      <!-- ==================== 结账核对与模拟支付浮层 ==================== -->
      <div
        v-if="d.checkoutModalVisible"
        class="checkout-modal-mask"
        @click="d.closeCheckoutModal()"
      >
        <div class="checkout-modal-card" @click.stop>
          <div class="checkout-modal-header">
            <div class="modal-title-box">
              <span class="modal-title">账单核对与买单</span>
              <span class="modal-subtitle">{{ d.tableNumber || '#' + d.tableId }} · 堂食就餐</span>
            </div>
            <span class="modal-close-btn" @click="d.closeCheckoutModal()">✕</span>
          </div>

          <AppScrollView direction="y" class="bill-item-scroll">
            <div class="bill-item-row header">
              <span class="col-name">菜品名称</span>
              <span class="col-qty">份数</span>
              <span class="col-price">单价</span>
              <span class="col-subtotal">小计</span>
            </div>
            <div
              v-for="bill in d.billItemList"
              :key="bill.dishId || bill.name"
              class="bill-item-row"
            >
              <span class="col-name">{{ bill.name }}</span>
              <span class="col-qty">×{{ bill.quantity }}</span>
              <span class="col-price">¥{{ bill.price }}</span>
              <span class="col-subtotal">¥{{ bill.subtotal }}</span>
            </div>
            <div v-if="d.billItemList.length === 0" class="bill-item-empty">
              <span>暂无有效消费明细</span>
            </div>
          </AppScrollView>

          <div class="bill-summary-bar">
            <span class="summary-label">共 {{ d.grandTotalQuantity }} 份菜品，实付总计：</span>
            <span class="summary-amount">¥{{ d.grandTotalAmount }}</span>
          </div>

          <div class="pay-method-section">
            <span class="pay-section-title">支付通道（点击确认买单即可模拟付款到账）</span>
            <div class="pay-options">
              <div class="pay-option-item selected" @click="d.selectPayMethod('wx')">
                <span class="pay-icon">🟢</span>
                <div class="pay-meta">
                  <span class="pay-name">微信支付</span>
                  <span class="pay-desc">极速模拟扣款 · 到账并流转为已结</span>
                </div>
                <span class="pay-check">✓</span>
              </div>
            </div>
          </div>

          <div class="checkout-modal-actions">
            <button class="btn-cancel-checkout" @click="d.closeCheckoutModal()">再看看</button>
            <button
              class="btn-confirm-checkout"
              :disabled="d.checkoutSubmitting"
              @click="d.confirmCheckout()"
            >
              确认买单 (¥{{ d.grandTotalAmount }})
            </button>
          </div>
        </div>
      </div>

      <!-- ==================== 强制开台模态卡片 ==================== -->
      <div
        v-if="d.tableAndPartyModalVisible || (d.tablePickerVisible && !d.isTableAndPartyConfirmed)"
        class="mandatory-bind-mask touch-lock"
      >
        <div class="mandatory-bind-card" @click.stop>
          <div class="mandatory-bind-header">
            <div class="mandatory-badge-row">
              <span class="mandatory-badge-tag">智能开台 · 点餐前置确认</span>
            </div>
            <span class="mandatory-modal-title">绑定餐桌并确认就餐人数</span>
            <span class="mandatory-modal-sub">
              请先选定您的就餐桌位与用餐人数，开启智能美味之旅
            </span>
          </div>

          <AppScrollView direction="y" class="mandatory-bind-body">
            <div class="mandatory-section">
              <div class="mandatory-section-header">
                <span class="mandatory-section-title">1. 选择就餐桌位</span>
                <span class="mandatory-section-tip">大厅 A01~A06 · VIP 包厢 V01~V04</span>
              </div>
              <div class="mandatory-tables-grid">
                <div
                  v-for="table in d.presetTables"
                  :key="table.id"
                  class="mandatory-table-chip"
                  :class="[
                    { active: String(d.selectedTableId) === String(table.id) },
                    table.status === 1 ? 'occupied' : table.status === 2 ? 'dirty' : ''
                  ]"
                  @click="d.onSelectModalTable(table)"
                >
                  <div class="mandatory-chip-header">
                    <span class="mandatory-chip-code">{{ table.tableNumber }}</span>
                    <span class="mandatory-chip-type">{{ table.id > 6 ? 'VIP' : '堂食' }}</span>
                  </div>
                  <span class="mandatory-chip-name">{{ table.name }}</span>
                  <div
                    class="table-status-pill"
                    :class="
                      table.isMyActive
                        ? 'pill-my-active'
                        : table.status === 1
                          ? 'pill-occupied'
                          : table.status === 2
                            ? 'pill-dirty'
                            : 'pill-free'
                    "
                  >
                    {{
                      table.isMyActive
                        ? '🔵 我的就餐桌'
                        : table.status === 1
                          ? '🔴 就餐中'
                          : table.status === 2
                            ? '🟡 待清台'
                            : '🟢 空闲'
                    }}
                  </div>
                </div>
              </div>
            </div>

            <div class="mandatory-section">
              <div class="mandatory-section-header">
                <span class="mandatory-section-title">2. 确认就餐人数</span>
                <span class="mandatory-section-tip">根据用餐人数智能搭配分量</span>
              </div>
              <div class="mandatory-diners-grid">
                <div
                  v-for="opt in d.dinerCountOptions"
                  :key="opt.size"
                  class="mandatory-diner-chip"
                  :class="{ active: d.selectedPartySize === opt.size }"
                  @click="d.onSelectModalDiners(opt.size)"
                >
                  <span class="mandatory-diner-label">{{ opt.label }}</span>
                </div>
              </div>
            </div>
          </AppScrollView>

          <div class="mandatory-bind-footer">
            <button class="btn-mandatory-confirm" @click="d.confirmTableAndParty()">
              确认桌号与人数，开始点餐
            </button>
          </div>
        </div>
      </div>

      <!-- ==================== 兜底桌台选择器弹窗 ==================== -->
      <div
        v-if="d.tablePickerVisible && d.isTableAndPartyConfirmed"
        class="table-picker-mask touch-lock"
      >
        <div class="table-picker-card" @click.stop>
          <div class="table-picker-header">
            <div class="picker-badge-row">
              <span class="picker-badge-tag">入座点餐 · 快速选桌</span>
            </div>
            <span class="picker-modal-title">请选择您的就餐桌台</span>
            <span class="picker-modal-sub">未检测到扫码桌号，请在下方预设桌位中点击入座</span>
          </div>
          <AppScrollView direction="y" class="preset-tables-scroll">
            <div class="preset-tables-grid">
              <div
                v-for="table in d.presetTables"
                :key="table.id"
                class="preset-table-chip"
                :class="[
                  { active: String(d.tableId) === String(table.id) },
                  table.status === 1 ? 'occupied' : table.status === 2 ? 'dirty' : ''
                ]"
                @click="d.selectPresetTable(table)"
              >
                <div class="table-chip-top">
                  <span class="table-chip-code">{{ table.tableNumber }}</span>
                  <span class="table-chip-type">{{ table.id > 6 ? 'VIP' : '堂食' }}</span>
                </div>
                <span class="table-chip-name">{{ table.name }}</span>
                <div
                  class="table-status-pill"
                  :class="
                    table.isMyActive
                      ? 'pill-my-active'
                      : table.status === 1
                        ? 'pill-occupied'
                        : table.status === 2
                          ? 'pill-dirty'
                          : 'pill-free'
                  "
                >
                  {{
                    table.isMyActive
                      ? '🔵 我的就餐桌'
                      : table.status === 1
                        ? '🔴 就餐中'
                        : table.status === 2
                          ? '🟡 待清台'
                          : '🟢 空闲'
                  }}
                </div>
              </div>
            </div>
          </AppScrollView>
          <div class="table-picker-footer">
            <span class="table-picker-hint">
              💡 点击桌号后自动绑定，即可浏览全部菜品及使用 AI 智能配餐
            </span>
          </div>
        </div>
      </div>

      <!-- ==================== 轻量就餐人数选择弹窗 ==================== -->
      <div v-if="d.partySizeModalVisible" class="party-size-mask touch-lock">
        <div class="party-size-card" @click.stop>
          <div class="party-size-header">
            <div class="party-size-badge-row">
              <span class="party-size-badge">智能配餐 · 人数设定</span>
            </div>
            <span class="party-size-title">请选择当前用餐人数</span>
            <span class="party-size-sub">我们将根据就餐人数为您智能匹配菜品分量与搭配建议</span>
            <div
              v-if="d.isTableAndPartyConfirmed"
              class="party-size-close"
              @click="d.closePartySizeModal()"
            >
              ✕
            </div>
          </div>
          <div class="party-size-options">
            <div
              v-for="opt in d.partySizeOptions"
              :key="opt.size"
              class="party-size-btn"
              :class="{ active: d.partySize === opt.size }"
              @click="d.onSelectPartySize(opt.size)"
            >
              <span class="party-size-label">{{ opt.label }}</span>
            </div>
          </div>
        </div>
      </div>

      <!-- ==================== 顾客扫码就餐身份登记弹窗 ==================== -->
      <div
        v-if="d.profileModalVisible"
        class="profile-modal-mask touch-lock"
        @click="d.closeProfileModal()"
      >
        <div class="profile-modal-card" @click.stop>
          <div class="profile-modal-header">
            <div class="profile-modal-close" @click="d.closeProfileModal()">✕</div>
            <div class="profile-badge-row">
              <span class="profile-badge-tag">扫码就餐 · 身份登记</span>
            </div>
            <span class="profile-modal-title">就餐联系信息（选填）</span>
            <span class="profile-modal-sub">用于餐桌绑定、后厨出餐确认及账单消费保障</span>
          </div>

          <div class="profile-form">
            <div class="profile-form-group">
              <span class="profile-form-label">就餐人姓名 / 称呼</span>
              <input
                class="profile-form-input"
                type="text"
                placeholder="例如：张先生 / 李女士（选填）"
                :value="d.inputName"
                @input="d.onInputName($event.target.value)"
              />
            </div>

            <div class="profile-form-group">
              <span class="profile-form-label">联系电话（手机号）</span>
              <input
                class="profile-form-input"
                type="number"
                maxlength="11"
                placeholder="请输入您的手机号（选填）"
                :value="d.inputPhone"
                @input="d.onInputPhone($event.target.value)"
              />
            </div>

            <div class="profile-form-group">
              <span class="profile-form-label">就餐人数</span>
              <div class="quick-count-tags">
                <div
                  v-for="n in [1, 2, 3, 4, 5, 6, 8]"
                  :key="n"
                  class="quick-count-chip"
                  :class="{ active: Number(d.inputCount) === n }"
                  @click="d.selectQuickCount(n)"
                >
                  {{ n }}人
                </div>
              </div>
              <div class="counter-input-row">
                <div class="stepper-btn minus" @click="d.onMinusCount()">-</div>
                <input
                  class="profile-form-input count-input"
                  type="number"
                  :value="d.inputCount"
                  @input="d.onInputCount($event.target.value)"
                  @blur="d.onBlurCount($event.target.value)"
                />
                <div class="stepper-btn plus" @click="d.onPlusCount()">+</div>
                <span class="count-input-unit">人同行</span>
              </div>
            </div>
          </div>

          <div class="profile-modal-actions">
            <button class="cancel-profile-btn" @click="d.closeProfileModal()">暂不登记</button>
            <button class="confirm-profile-btn" @click="d.confirmProfile()">保存信息</button>
          </div>
        </div>
      </div>

      <!-- ==================== H5 补充：手动输入桌号弹窗 ====================
           小程序用 wx.showModal({editable:true})；Web 的 overlay.showModal 无输入能力，
           故在此自建轻量输入弹窗（结构与其它弹窗一致，仅用内联样式，不改动已转换的 WXSS）。 -->
      <div
        v-if="d.manualTableModalVisible"
        class="table-picker-mask touch-lock"
        @click="d.closeManualTableModal()"
      >
        <div class="table-picker-card" @click.stop>
          <div class="table-picker-header">
            <div class="picker-badge-row">
              <span class="picker-badge-tag">手动切换桌号</span>
            </div>
            <span class="picker-modal-title">请输入桌号</span>
            <span class="picker-modal-sub">支持 A01~A06 或 V01~V04，也可直接输入桌位编号</span>
          </div>
          <div style="padding: 4px 16px 12px">
            <input
              style="
                width: 100%;
                padding: 10px 12px;
                border-radius: 10px;
                background: rgba(15, 23, 42, 0.85);
                border: 1px solid rgba(148, 163, 184, 0.35);
                color: #e2e8f0;
                font-size: 14px;
              "
              type="text"
              placeholder="如 A01 / V02"
              :value="d.manualTableInput"
              @input="d.onManualTableInput($event.target.value)"
            />
          </div>
          <div class="table-picker-footer">
            <button class="btn-mandatory-confirm" @click="d.confirmManualTable()">确认切换</button>
          </div>
        </div>
      </div>

      <!-- ==================== 4. AI 专属管家悬浮球与交互抽屉 ==================== -->
      <div class="copilot-fab" @click="d.toggleCopilot()">
        <div class="copilot-avatar-circle">
          <span class="copilot-fab-icon">🤖</span>
          <div class="copilot-pulse-dot"></div>
        </div>
        <span class="copilot-fab-txt">AI管家</span>
      </div>

      <div v-if="d.copilotVisible" class="copilot-modal-mask" @click="d.toggleCopilot()">
        <div class="copilot-drawer" @click.stop>
          <div class="copilot-drag-handle"></div>

          <div class="copilot-header">
            <div class="copilot-header-left">
              <div class="copilot-title-row">
                <span class="copilot-badge">智味 AI 伙伴</span>
                <div class="copilot-status-dot"></div>
              </div>
              <span class="copilot-sub">支持加减菜、执行追踪、极速自动落单</span>
            </div>
            <div class="copilot-header-right">
              <span class="copilot-gear-btn" @click="d.onCopilotSettings()">⚙</span>
              <span class="copilot-close-btn" @click="d.toggleCopilot()">✕</span>
            </div>
          </div>

          <AppScrollView direction="y" class="copilot-msg-list" :into-view="d.copilotScrollTarget">
            <div
              v-for="(msg, mIdx) in d.copilotMessages"
              :key="mIdx"
              class="copilot-msg-item"
              :class="msg.role"
            >
              <div v-if="msg.role === 'assistant'" class="copilot-msg-avatar">
                <div class="copilot-orb-inner"></div>
              </div>
              <div class="copilot-msg-content-wrap">
                <div class="copilot-msg-bubble" :class="msg.role">
                  <AppRichText
                    v-if="msg.role === 'assistant' && (msg.html || msg.contentHtml)"
                    class="copilot-rich-bubble"
                    :html="msg.html || msg.contentHtml"
                  />
                  <span v-else>{{ msg.content }}</span>
                  <span v-if="msg.typing" class="copilot-type-cursor"></span>
                </div>

                <div
                  v-if="msg.clarificationOptions && msg.clarificationOptions.length > 0"
                  class="copilot-clarification-chips"
                >
                  <div
                    v-for="(option, oIdx) in msg.clarificationOptions"
                    :key="oIdx"
                    class="clarification-chip"
                    @click="d.onSelectClarificationOption(option)"
                  >
                    {{ option }}
                  </div>
                </div>

                <div v-if="msg.fallbackCard" class="copilot-fallback-card">
                  <div class="fallback-card-header">
                    <span class="fallback-card-icon">⚠️</span>
                    <span class="fallback-card-title">
                      {{ msg.fallbackCard.title || '服务暂时繁忙' }}
                    </span>
                  </div>
                  <span class="fallback-card-tip">{{ msg.fallbackCard.tip }}</span>
                  <div class="fallback-card-actions">
                    <button
                      class="fallback-action-btn retry-btn"
                      @click="d.retryLastCopilotMessage(msg.fallbackCard.lastQuery)"
                    >
                      🔄 重试
                    </button>
                    <button class="fallback-action-btn menu-btn" @click="d.goToMenuTab()">
                      📋 自主选菜
                    </button>
                    <button class="fallback-action-btn waiter-btn" @click="d.callWaiter()">
                      🔔 呼叫服务员
                    </button>
                  </div>
                </div>

                <div v-if="msg.recommendationCard" class="copilot-recommendation-card">
                  <div class="rec-card-header">
                    <span class="rec-card-badge">
                      {{
                        msg.recommendationCard.type === 'HEALTH_ADVISORY' ? '健康专选' : '主厨精选'
                      }}
                    </span>
                    <span class="rec-card-title">{{ msg.recommendationCard.title }}</span>
                  </div>
                  <div class="rec-card-tips">
                    <div v-if="msg.recommendationCard.healthTip" class="rec-tip-row health">
                      <span class="tip-icon">💡</span>
                      <span class="tip-text">{{ msg.recommendationCard.healthTip }}</span>
                    </div>
                    <div v-if="msg.recommendationCard.avoidTip" class="rec-tip-row avoid">
                      <span class="tip-icon">🚫</span>
                      <span class="tip-text">{{ msg.recommendationCard.avoidTip }}</span>
                    </div>
                  </div>
                  <div
                    v-if="msg.recommendationCard.items && msg.recommendationCard.items.length > 0"
                    class="rec-dishes-list"
                  >
                    <div
                      v-for="(dItem, rIdx) in msg.recommendationCard.items"
                      :key="dItem.dishId || rIdx"
                      class="rec-dish-item"
                    >
                      <div class="rec-dish-info">
                        <div class="rec-dish-name-row">
                          <span class="rec-dish-name">{{ dItem.name }}</span>
                          <span v-if="dItem.tag" class="rec-dish-tag">{{ dItem.tag }}</span>
                        </div>
                        <span v-if="dItem.reason" class="rec-dish-reason">{{ dItem.reason }}</span>
                        <span class="rec-dish-price">¥{{ dItem.price }}</span>
                      </div>
                      <button
                        class="rec-dish-add-btn"
                        @click="
                          d.onAddRecommendedDish({
                            dishId: dItem.dishId,
                            name: dItem.name,
                            price: dItem.price,
                            imageUrl: dItem.imageUrl
                          })
                        "
                      >
                        + 加购
                      </button>
                    </div>
                  </div>
                </div>

                <div v-if="msg.structuredCard" class="copilot-structured-card">
                  <div class="structured-card-badge">{{ msg.structuredCard.badge || '菜品' }}</div>
                  <div class="structured-card-main">
                    <span class="structured-card-title">{{ msg.structuredCard.title }}</span>
                    <span class="structured-card-meta">{{ msg.structuredCard.meta }}</span>
                  </div>
                </div>

                <div
                  v-if="msg.actionTrace && msg.actionTrace.length > 0"
                  class="copilot-action-trace"
                >
                  <div class="trace-header">
                    <span class="trace-header-tag">⚡ 具身执行跟踪 (Action Trace)</span>
                  </div>
                  <template v-for="(step, sIdx) in msg.actionTrace" :key="sIdx">
                    <div
                      v-if="step.revealed !== false"
                      class="trace-step trace-step-enter"
                      :class="step.status || 'done'"
                    >
                      <div class="step-icon-wrap">
                        <span class="step-icon">{{ step.icon || '✓' }}</span>
                      </div>
                      <div class="step-body">
                        <div class="step-title-row">
                          <span class="step-title">{{ step.title }}</span>
                          <span class="step-status-tag">
                            {{ step.status === 'pending' ? '⏳ 执行中' : '✓ 完成' }}
                          </span>
                        </div>
                        <span v-if="step.desc" class="step-desc">{{ step.desc }}</span>
                      </div>
                    </div>
                  </template>
                </div>

                <div v-if="msg.orderBatchCard" class="copilot-order-batch-card">
                  <div class="batch-card-header">
                    <div class="batch-card-title-row">
                      <span class="batch-card-icon">🧾</span>
                      <span class="batch-card-title">
                        {{ msg.orderBatchCard.title || '点单已送达后厨' }}
                      </span>
                    </div>
                    <span class="batch-card-tag">
                      {{ msg.orderBatchCard.statusDesc || '待接单 · 制作中' }}
                    </span>
                  </div>
                  <div class="batch-card-body">
                    <div
                      v-for="(bItem, bIdx) in msg.orderBatchCard.items"
                      :key="bIdx"
                      class="batch-item-row"
                    >
                      <div class="batch-item-info">
                        <span class="batch-item-name">{{ bItem.name || bItem.dishName }}</span>
                        <span v-if="bItem.specification" class="item-spec-badge">
                          {{ bItem.specification }}
                        </span>
                      </div>
                      <span class="batch-item-qty">x{{ bItem.quantity }}</span>
                      <span class="batch-item-price">¥{{ bItem.price }}</span>
                    </div>
                    <div class="batch-total-row">
                      <span class="batch-total-label">本单总计：</span>
                      <span class="batch-total-price">¥{{ msg.orderBatchCard.totalAmount }}</span>
                    </div>
                  </div>
                  <div class="batch-card-actions">
                    <button
                      class="batch-action-btn return-btn"
                      @click="d.onBatchCardReturn(msg.orderBatchCard)"
                    >
                      🛡️ 申请退单
                    </button>
                  </div>
                </div>

                <div v-if="msg.serviceCard" class="copilot-service-card">
                  <div class="service-card-header">
                    <div class="service-card-title-row">
                      <span class="service-card-icon">{{ msg.serviceCard.icon || '🚰' }}</span>
                      <span class="service-card-title">
                        {{ msg.serviceCard.title || '桌面专属服务' }}
                      </span>
                    </div>
                    <span
                      class="service-card-status"
                      :class="msg.serviceCard.status === 'CANCELLED' ? 'cancelled' : 'active'"
                    >
                      {{ msg.serviceCard.statusDesc || '服务员已接单前往' }}
                    </span>
                  </div>
                  <div class="service-card-body">
                    <div class="service-detail-row">
                      <span class="service-label">服务桌号：</span>
                      <span class="service-val"
                        >#{{ msg.serviceCard.tableNumber || d.tableNumber }}</span
                      >
                    </div>
                    <div class="service-detail-row">
                      <span class="service-label">需求项目：</span>
                      <span class="service-val highlight">
                        {{ msg.serviceCard.serviceType || '倒水服务' }}
                      </span>
                    </div>
                    <div v-if="msg.serviceCard.selfServiceTip" class="service-tip-box">
                      <span class="service-tip-icon">💡</span>
                      <span class="service-tip-text">{{ msg.serviceCard.selfServiceTip }}</span>
                    </div>
                  </div>
                  <div v-if="msg.serviceCard.status !== 'CANCELLED'" class="service-card-actions">
                    <button
                      class="service-cancel-btn"
                      @click="d.cancelServiceCall(msg.serviceCard.eventId)"
                    >
                      取消呼叫
                    </button>
                  </div>
                </div>
              </div>
            </div>

            <div v-if="d.currentActionCard" class="copilot-action-card">
              <div class="action-card-header">
                <span class="card-tag">
                  {{
                    d.currentActionCard.action === 'DISH_RETURN_REQUEST'
                      ? '🛡️ 退菜审批卡片'
                      : d.currentActionCard.action === 'CART_CLEAR'
                        ? '🗑️ 清空确认卡片'
                        : '⚡ 操作确认卡片'
                  }}
                </span>
                <span class="card-dish-title">{{ d.currentActionCard.dishName || '购物车' }}</span>
              </div>
              <div class="action-card-body">
                <div v-if="d.currentActionCard.orderStatusDesc" class="action-detail-row">
                  <span class="detail-label">订单批次：</span>
                  <span class="detail-val">
                    #{{ d.currentActionCard.orderId }} ({{ d.currentActionCard.orderStatusDesc }})
                  </span>
                </div>
                <div
                  v-if="
                    d.currentActionCard.delta != null && d.currentActionCard.action !== 'CART_CLEAR'
                  "
                  class="action-detail-row"
                >
                  <span class="detail-label">调整方式：</span>
                  <span class="detail-val delta">
                    {{ d.currentActionCard.delta > 0 ? '+' : '' }}{{ d.currentActionCard.delta }} 份
                  </span>
                </div>
                <div
                  v-if="
                    d.currentActionCard.currentQty != null && d.currentActionCard.targetQty != null
                  "
                  class="action-detail-row"
                >
                  <span class="detail-label">份数变更：</span>
                  <span class="detail-val">
                    {{ d.currentActionCard.currentQty }} 份 ➔ {{ d.currentActionCard.targetQty }} 份
                  </span>
                </div>
                <div v-if="d.currentActionCard.priceDelta" class="action-detail-row">
                  <span class="detail-label">金额变动：</span>
                  <span class="detail-val price">
                    {{ d.currentActionCard.priceDelta > 0 ? '+' : '' }}¥{{
                      d.currentActionCard.priceDelta
                    }}
                  </span>
                </div>
                <div v-if="d.currentActionCard.refundAmount" class="action-detail-row">
                  <span class="detail-label">预计退款：</span>
                  <span class="detail-val price">¥{{ d.currentActionCard.refundAmount }}</span>
                </div>
                <div v-if="d.currentActionCard.confirmPrompt" class="action-detail-row">
                  <span class="detail-prompt-tip">{{ d.currentActionCard.confirmPrompt }}</span>
                </div>
              </div>
              <div class="action-card-footer">
                <button class="action-cancel-btn" @click="d.cancelCopilotActionCard()">
                  {{ d.currentActionCard.cancelText || '取消' }}
                </button>
                <button class="action-confirm-btn" @click="d.confirmCopilotActionCard()">
                  {{ d.currentActionCard.confirmText || '确认修改' }}
                </button>
              </div>
            </div>

            <div v-if="d.copilotLoading" class="copilot-thinking-row">
              <div class="copilot-msg-avatar">
                <div class="copilot-orb-inner"></div>
              </div>
              <div class="copilot-msg-bubble assistant copilot-thinking-bubble">
                <div class="copilot-thinking-spinner"></div>
                <div class="copilot-thinking-dots">
                  <div class="copilot-thinking-dot dot-1"></div>
                  <div class="copilot-thinking-dot dot-2"></div>
                  <div class="copilot-thinking-dot dot-3"></div>
                </div>
                <span class="copilot-thinking-text">{{ d.copilotThinkingText }}</span>
              </div>
            </div>

            <div id="copilot-bottom-anchor"></div>
          </AppScrollView>

          <!-- 语音录制动效 HUD -->
          <div v-if="d.copilotRecording" class="copilot-voice-hud">
            <div class="voice-hud-content">
              <div class="voice-hud-status">
                <span class="voice-hud-dot"></span>
                <span class="voice-hud-title">
                  {{ d.copilotRecordCancelling ? '松开手指，取消录音' : '正在聆听中...' }}
                </span>
                <span class="voice-hud-timer">{{ d.copilotRecordDuration }}s</span>
              </div>
              <div class="voice-waveform" :class="{ cancelling: d.copilotRecordCancelling }">
                <div class="wave-bar bar-1"></div>
                <div class="wave-bar bar-2"></div>
                <div class="wave-bar bar-3"></div>
                <div class="wave-bar bar-4"></div>
                <div class="wave-bar bar-5"></div>
              </div>
              <div class="voice-hud-tip">
                <span v-if="!d.copilotRecordCancelling">对我说“帮我倒水”、“加2份米饭并下单”</span>
                <span v-else class="cancel-text">松开立即取消</span>
              </div>
            </div>
          </div>

          <AppScrollView direction="x" class="copilot-chips-bar">
            <div
              v-for="chip in d.suggestionChips"
              :key="chip"
              class="copilot-chip-capsule"
              @click="d.sendCopilotPreset(chip)"
            >
              <span>{{ chip }}</span>
            </div>
          </AppScrollView>

          <div class="copilot-input-bar">
            <input
              class="copilot-text-input"
              placeholder="打字或按住说“帮我倒水”、“加2份米饭”..."
              :value="d.copilotInput"
              @input="d.onCopilotInput($event.target.value)"
              @keydown.enter.prevent="d.sendCopilotMessage()"
            />
            <div
              class="copilot-voice-btn"
              :class="{ recording: d.copilotRecording }"
              @pointerdown.prevent="onCopilotMicDown($event)"
              @pointerup.prevent="onCopilotMicUp($event)"
              @pointercancel.prevent="onCopilotMicCancel($event)"
            >
              🎙️
            </div>
            <button
              class="copilot-send-btn"
              :disabled="!d.copilotInput || d.copilotLoading"
              @click="d.sendCopilotMessage()"
            >
              发送
            </button>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
/**
 * 高度链修正：原 wxss 里菜单区高度是 calc(100vh - 270rpx)——小程序的视口高是恒定的，
 * 转换脚本把 100vh 统一改为 100% 后，此处父链（.dining-page / .tab-content）高度都是
 * auto，百分比退化失效，菜单区被 overflow:hidden 裁切且菜谱无法滚动。
 *
 * 本工程画布高度固定为 812px（.phone-screen），即原 100vh 的等价值，
 * 故这里用确定值还原设计意图；侧栏的 height:100% 也随之生效。
 * 全工程仅此一处存在内层 100vh 用法（其余 10 处均为页面根 min-height，转换正确）。
 */
.page-dining .menu-layout {
  height: calc(812px - 135px);
}

/**
 * 长按录音的触摸行为修正（真机上的"录音完全不成功"主因之一）。
 *
 * 麦克风元素只绑了 pointerdown/pointerup/pointercancel，而触摸屏上「按住」时
 * 只要手指有轻微位移，浏览器就会把这次触摸判成滚动手势并派发 pointercancel ——
 * 本页把 pointercancel 绑到了 stopRecord()，于是「一按就停」，录音永远抓不到有效音频
 * （松手时 duration < 800ms，还会提示"说话时间太短"）。
 *
 * touch-action:none 让该元素上的触摸手势完全交给 JS，浏览器不再抢去做滚动；
 * user-select/-webkit-touch-callout 顺带避免长按触发文字选择与放大镜。
 *
 * ⚠️ 桌面鼠标不触发此路径（无滚动手势竞争），所以只有真机拖动才会复现——
 * 这也是它一直没在自动化测试里暴露的原因。
 */
.page-dining .ai-voice-btn,
.page-dining .copilot-voice-btn {
  touch-action: none;
  -webkit-user-select: none;
  user-select: none;
  -webkit-touch-callout: none;
}
</style>
