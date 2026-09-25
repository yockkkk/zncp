<script setup>
/**
 * 服务员点单中心（工作台）—— 对应小程序 pages/index/index.{wxml,js,wxss}。
 *
 * 转写对照（小节号与 index.wxml 一致）：
 *  1. 顶部栏（服务员信息 + 实时状态 + 切到顾客点餐）        index.wxml:1-21
 *  1.5 餐桌就餐全景监控（横向滚动 / 完成清台 / 异常清台）   index.wxml:23-67
 *  2. 最新点单浮层提醒                                      index.wxml:69-79
 *  3. 过滤 Tab（PENDING / CONFIRMED / ALL）                 index.wxml:81-95
 *  4. 订单卡片列表                                          index.wxml:97-181
 *  5. 异常清台处置弹窗                                      index.wxml:183-229
 *  6. Copilot 悬浮入口 + 抽屉                               index.wxml:231-336
 *
 * 平台差异（详见报告）：
 *  - `wx.reLaunch` / `wx.navigateTo` → `platform/nav`
 *  - `onPullDownRefresh` → `PullRefresh`（index.json 的 enablePullDownRefresh: true）
 *  - `scroll-view` → `AppScrollView`，`rich-text` → `AppRichText`
 *  - 实时推送：`useWaiterSocket`（原生 WebSocket + STOMP），事件转交 `useWaiterStore.handleRealtimeEvent`
 *  - 小程序 `onLoad` 里的"桌码参数 → 跳顾客点餐"分支依赖 `options.q/scene`（小程序码专有），
 *    H5 无对应入口，故未移植
 *
 * class 名约定：**一律逐字保留 index.wxml 的 class 名**。但 index.wxml 有一批 class 在
 * index.wxss（及转换后的 index.css）里根本没有定义（小程序自身即漏样式），为保证比赛展示
 * 不出现无样式弹窗，对这批元素**在原 class 之后并列追加** WXSS 中真正存在的等价 class
 * （只加不改；不修改 `src/styles/**` 生成产物）。追加清单：
 *   abnormal-modal-card→abnormal-modal、reason-tags→reason-options、
 *   reason-tag(.active)→reason-chip(.selected)、remark-textarea→remark-input、
 *   btn-confirm-danger→modal-btn-confirm、btn-cancel(弹窗内)→modal-btn-cancel、
 *   table-badge-num→table-item-number、table-status-tag→table-item-status、
 *   abnormal-modal-actions→abnormal-modal-footer。
 * 经核实**无等价类、保持原样**的：table-grid-empty、refresh-tables-link、
 * panorama-title-box、panorama-icon、refresh-tables-link、modal-title-box/modal-title/modal-sub、
 * reason-section/remark-section/section-label（`abnormal-modal-mask`/`-header` 本就已定义）。
 */
import { computed, onMounted, onUnmounted } from 'vue'
import AppScrollView from '../components/AppScrollView.vue'
import AppRichText from '../components/AppRichText.vue'
import PullRefresh from '../components/PullRefresh.vue'
import { useWaiterStore } from '../stores/waiter'
import { useAuthStore } from '../stores/auth'
import { showToast } from '../platform/overlay'
import { useWaiterSocket } from '../composables/useWaiterSocket'
import { reLaunch } from '../platform/nav'
import '../styles/pages/index/index.css'

const waiter = useWaiterStore()
const auth = useAuthStore()

/**
 * 实时连接状态：与 `index.wxml:12-13` 原文逐字一致 —— `connected || subscribed`
 * 即判定为在线（原实现如此；不要自行收紧为仅 `subscribed`）。
 */
const {
  state: realtimeState,
  connect: connectSocket,
  close: closeSocket
} = useWaiterSocket({
  // storeId 对齐 index.js:176：staffUser.storeId || staffUser.store_id || 1
  storeId: waiter.storeId,
  token: auth.staffToken,
  onEvent: (event) => waiter.handleRealtimeEvent(event),
  // 重连补偿：对齐 waiterSocket.js:149-155，重新拉取订单
  onReconnect: () => waiter.fetchOrders()
})

const isRealtimeOnline = computed(
  () => realtimeState.value === 'connected' || realtimeState.value === 'subscribed'
)

/* ===== 模板辅助 ===== */

function tableStatusText(status) {
  if (status === 0) return '空闲'
  if (status === 1) return '就餐中'
  if (status === 2) return '待清理'
  return '未知'
}

const abnormalStatusText = computed(() => {
  const table = waiter.targetClearTable
  if (!table) return '空闲'
  return tableStatusText(table.status)
})

/* ===== 交互（对应 index.js）===== */

async function switchToCustomerDining() {
  // 员工直登时没有顾客令牌：先签发顾客身份（复用同一持久化 openid）再跳转，
  // 否则 CUSTOMER 守卫会弹到 /login，再被"已登录访问 /login"弹回工作台，按钮看似无效
  try {
    await auth.ensureCustomerToken()
  } catch (err) {
    showToast({ title: err.message || '顾客身份签发失败，请稍后重试', icon: 'none' })
    return
  }
  reLaunch('/pages/dining/dining')
}

function onRemarkInput(e) {
  waiter.onRemarkInput(e.target.value)
}

function onCopilotInput(e) {
  waiter.onCopilotInput(e.target.value)
}

/** 对应 onPullDownRefresh：并行刷新订单与桌台 */
function onPullDownRefresh() {
  return Promise.all([waiter.fetchOrders(), waiter.fetchTables()])
}

/* ===== 生命周期（对应 onShow / onUnload）===== */

onMounted(() => {
  connectSocket()
  waiter.fetchOrders()
  waiter.fetchTables()
})

onUnmounted(() => {
  closeSocket()
  waiter.cleanupCopilotTimers()
})
</script>

<template>
  <div class="page-index app-page">
    <PullRefresh :handler="onPullDownRefresh">
      <div class="workbench-container">
        <!-- 1. 顶部状态与兜底操作栏 -->
        <div class="top-bar">
          <div v-if="waiter.userInfo" class="waiter-meta">
            <div class="avatar-circle">👤</div>
            <div class="waiter-details">
              <div class="name-row">
                <span class="waiter-name">{{
                  waiter.userInfo.realName || waiter.userInfo.username
                }}</span>
                <span class="waiter-role-tag">服务员</span>
              </div>
              <div class="status-indicator">
                <span class="dot" :class="isRealtimeOnline ? 'dot-online' : 'dot-offline'"></span>
                <span class="status-desc">{{
                  isRealtimeOnline ? '实时监听中' : '连接重试中'
                }}</span>
              </div>
            </div>
          </div>
          <div class="switch-customer-btn" @click="switchToCustomerDining">
            <span class="switch-icon">🍽️</span>
            <span class="switch-text">切到顾客点餐</span>
          </div>
        </div>

        <!-- 1.5. 餐桌就餐全景监控与异常清台入口 (R4.1 & R4.2) -->
        <div class="table-panorama-card">
          <div class="panorama-header">
            <div class="panorama-title-box">
              <span class="panorama-icon">🪑</span>
              <span class="panorama-title">餐桌就餐全景监控</span>
              <span v-if="waiter.tables.length > 0" class="panorama-count"
                >({{ waiter.tables.length }}桌)</span
              >
            </div>
            <div class="panorama-actions">
              <span
                v-if="waiter.highlightedTableStatus !== null"
                class="clear-filter-link"
                @click="waiter.clearTableHighlight"
                >✖ 取消高亮</span
              >
              <span class="refresh-tables-link" @click="waiter.fetchTables">🔄 刷新</span>
            </div>
          </div>
          <AppScrollView class="panorama-scroll" direction="x">
            <div
              v-for="item in waiter.tables"
              :key="item.id"
              class="table-grid-item"
              :class="[
                `status-${item.status}`,
                waiter.highlightedTableStatus !== null &&
                item.status === waiter.highlightedTableStatus
                  ? 'table-highlight-pulse'
                  : ''
              ]"
            >
              <div class="table-badge-num table-item-number">{{ item.tableNumber }}</div>
              <div class="table-status-tag table-item-status">
                {{ tableStatusText(item.status) }}
              </div>
              <div
                v-if="item.status === 2"
                class="clean-table-btn"
                @click.stop="waiter.onConfirmCleanTable(item)"
              >
                完成清台
              </div>
              <div
                v-if="item.status === 1 || item.status === 2"
                class="abnormal-clear-btn"
                @click.stop="waiter.openAbnormalClearModal(item)"
              >
                异常清台
              </div>
            </div>
            <div v-if="waiter.tables.length === 0" class="table-grid-empty">
              <span>加载餐桌状态中...</span>
            </div>
          </AppScrollView>
        </div>

        <!-- 2. 最新点单浮层提醒（收到 WebSocket 推送时显示） -->
        <div v-if="waiter.latestAlertOrder" class="alert-banner">
          <div class="alert-content">
            <span class="alert-icon">🛎️</span>
            <div class="alert-text">
              <span class="alert-title"
                >{{
                  waiter.latestAlertOrder.tableNumber || '#' + waiter.latestAlertOrder.tableId
                }}
                桌 顾客新提交点单！</span
              >
              <span class="alert-sub"
                >共
                {{ waiter.latestAlertOrder.items ? waiter.latestAlertOrder.items.length : 0 }}
                道菜品，请及时备菜</span
              >
            </div>
          </div>
          <div class="alert-close" @click="waiter.dismissAlert">×</div>
        </div>

        <!-- 3. 订单状态过滤 Tab 栏 -->
        <div class="filter-tabs">
          <div
            class="tab-btn"
            :class="{ active: waiter.currentTab === 'PENDING' }"
            @click="waiter.switchTab('PENDING')"
          >
            <span class="tab-label">待备菜</span>
            <span v-if="waiter.pendingCount > 0" class="tab-badge badge-pending">{{
              waiter.pendingCount
            }}</span>
          </div>
          <div
            class="tab-btn"
            :class="{ active: waiter.currentTab === 'CONFIRMED' }"
            @click="waiter.switchTab('CONFIRMED')"
          >
            <span class="tab-label">制作中</span>
            <span v-if="waiter.confirmedCount > 0" class="tab-badge badge-confirmed">{{
              waiter.confirmedCount
            }}</span>
          </div>
          <div
            class="tab-btn"
            :class="{ active: waiter.currentTab === 'ALL' }"
            @click="waiter.switchTab('ALL')"
          >
            <span class="tab-label">全部点单</span>
            <span v-if="waiter.allCount > 0" class="tab-badge">{{ waiter.allCount }}</span>
          </div>
        </div>

        <!-- 4. 订单卡片列表 -->
        <AppScrollView class="order-list" direction="y">
          <template v-if="waiter.filteredOrders && waiter.filteredOrders.length > 0">
            <div v-for="item in waiter.filteredOrders" :key="item.id" class="order-card">
              <!-- 卡片头部：桌号 + 下单时间 + 状态标签 -->
              <div class="card-header">
                <div class="table-info">
                  <span class="table-tag">{{ item.tableNumber || '#' + item.tableId }} 桌</span>
                  <span class="order-time">{{ item._time }}</span>
                </div>
                <div class="status-pill" :class="item._statusClass">
                  <span>{{ item._statusText }}</span>
                </div>
              </div>

              <!-- 菜品列表 -->
              <div class="dish-list">
                <div v-for="dish in item.items" :key="dish.dishId" class="dish-row">
                  <div class="dish-left">
                    <span class="dish-name">{{ dish.name }}</span>
                    <span v-if="dish.price" class="dish-unit-price">¥{{ dish.price }}</span>
                  </div>
                  <div class="dish-right">
                    <span class="dish-quantity">× {{ dish.quantity }}</span>
                    <span v-if="dish.price" class="dish-subtotal"
                      >¥{{ dish.price * dish.quantity }}</span
                    >
                  </div>
                </div>
              </div>

              <!-- 卡片汇总与操作栏 -->
              <div class="card-footer">
                <div class="order-stats">
                  <span v-if="item.recordId" class="record-ref"
                    >AI 推荐菜单 #{{ item.recordId }}</span
                  >
                  <div class="total-info">
                    <span class="qty-sum">共 {{ item.totalQuantity || 0 }} 份</span>
                    <span class="amount-sum"
                      >合计 <span class="price-val">¥{{ item.totalAmount || 0 }}</span></span
                    >
                  </div>
                </div>

                <div class="actions-row">
                  <button
                    v-if="item.status === 'PENDING'"
                    class="btn-action btn-confirm"
                    @click="waiter.confirmOrder(item.id)"
                  >
                    确认接单 / 备菜
                  </button>
                  <button
                    v-else-if="item.status === 'CONFIRMED'"
                    class="btn-action btn-serve"
                    @click="waiter.serveOrder(item.id)"
                  >
                    完成上菜
                  </button>
                  <div v-else-if="item.status === 'COMPLETED'" class="done-tag completed-tag">
                    <span>🎉 已完成 · 结账离店</span>
                  </div>
                  <div v-else-if="item.status === 'CANCELLED'" class="done-tag cancel-tag">
                    <span>🚫 订单已取消</span>
                  </div>
                  <div v-else class="done-tag">
                    <span>✅ 就餐中 · 菜品已上齐</span>
                  </div>
                  <button
                    v-if="item.status === 'PENDING' || item.status === 'CONFIRMED'"
                    class="btn-action btn-cancel"
                    @click="waiter.cancelOrder(item.id)"
                  >
                    取消订单
                  </button>
                </div>
              </div>
            </div>
          </template>

          <!-- 空状态 -->
          <div v-else-if="!waiter.loading" class="empty-box">
            <div class="empty-icon">🛎️</div>
            <div class="empty-title">当前暂无点单</div>
            <div class="empty-tip">顾客扫码推荐选菜并点击“通知服务员”后，将在此实时呈现并提醒</div>
          </div>
        </AppScrollView>
      </div>
    </PullRefresh>

    <!-- 异常清台处置弹窗 (R4.2) -->
    <div
      v-if="waiter.abnormalModalVisible"
      class="abnormal-modal-mask"
      @click="waiter.closeAbnormalClearModal"
    >
      <div class="abnormal-modal-card abnormal-modal" @click.stop>
        <div class="abnormal-modal-header">
          <div class="modal-title-box">
            <span class="modal-title"
              >异常清台处置 - {{ waiter.targetClearTable.tableNumber }} 桌</span
            >
            <span class="modal-sub">
              当前状态：{{ abnormalStatusText }}
              {{ waiter.targetClearTable.currentSessionId ? '· 关联活动会话' : '' }}
            </span>
          </div>
          <span class="modal-close" @click="waiter.closeAbnormalClearModal">✕</span>
        </div>

        <div class="reason-section">
          <span class="section-label">请选择异常原因（必选）：</span>
          <div class="reason-tags reason-options">
            <div
              v-for="item in waiter.quickReasons"
              :key="item"
              class="reason-tag reason-chip"
              :class="waiter.selectedReason === item ? 'active selected' : ''"
              @click="waiter.selectReason(item)"
            >
              {{ item }}
            </div>
          </div>
        </div>

        <div class="remark-section">
          <span class="section-label">补充说明备注（可选）：</span>
          <textarea
            class="remark-textarea remark-input"
            placeholder="请输入异常详细情况（如：顾客离座未结等）"
            :value="waiter.clearRemark"
            @input="onRemarkInput"
          ></textarea>
        </div>

        <div class="abnormal-modal-actions abnormal-modal-footer">
          <button class="btn-cancel modal-btn-cancel" @click="waiter.closeAbnormalClearModal">
            取消
          </button>
          <button
            class="btn-confirm-danger modal-btn-confirm"
            :disabled="waiter.clearSubmitting"
            @click="waiter.submitAbnormalClear"
          >
            确认异常清台
          </button>
        </div>
      </div>
    </div>

    <!-- 5. 服务员 Copilot 悬浮入口 -->
    <div class="copilot-fab" @click="waiter.toggleCopilot">
      <div class="copilot-avatar-circle">
        <span class="copilot-fab-icon">🤖</span>
        <div class="copilot-pulse-dot"></div>
      </div>
      <span class="copilot-fab-txt">AI副驾</span>
    </div>

    <!-- 6. 服务员 Copilot 抽屉弹窗 -->
    <div v-if="waiter.copilotVisible" class="copilot-modal-mask" @click="waiter.toggleCopilot">
      <div class="copilot-drawer" @click.stop>
        <div class="copilot-header">
          <div class="copilot-header-left">
            <span class="copilot-badge">🤖 服务员智能副驾</span>
            <span class="copilot-sub">支持全店查台、未上菜催单、换桌与异常清台</span>
          </div>
          <div class="copilot-close-btn" @click="waiter.toggleCopilot">✕</div>
        </div>

        <!-- 快捷指令标签 -->
        <div class="copilot-chips">
          <div class="copilot-chip" @click="waiter.sendCopilotPreset('查看待清台桌位')">
            🧹 待清台桌位
          </div>
          <div class="copilot-chip" @click="waiter.sendCopilotPreset('查看所有就餐中桌位')">
            🪑 就餐中桌位
          </div>
          <div class="copilot-chip" @click="waiter.sendCopilotPreset('催一下3号桌所有未上菜品')">
            🔔 催3号桌菜
          </div>
          <div class="copilot-chip" @click="waiter.sendCopilotPreset('把2号桌换到5号桌')">
            🔄 2换到5号桌
          </div>
        </div>

        <!-- 聊天消息流 -->
        <AppScrollView
          class="copilot-msg-list"
          direction="y"
          :into-view="waiter.copilotScrollTarget"
        >
          <div
            v-for="(item, index) in waiter.copilotMessages"
            :key="index"
            class="copilot-msg-item"
            :class="item.role"
          >
            <div v-if="item.role === 'assistant'" class="copilot-avatar">
              <span class="copilot-avatar-icon">🤖</span>
            </div>
            <div class="copilot-msg-bubble">
              <!-- 助手消息走富文本渲染（markdown 已由内联 mdParser 转为安全 HTML） -->
              <AppRichText
                v-if="item.role === 'assistant' && (item.html || item.contentHtml)"
                :html="item.html || item.contentHtml"
              />
              <span v-else>{{ item.content }}</span>
              <span v-if="item.typing" class="typing-cursor">▌</span>
            </div>
          </div>

          <!-- 思考中占位气泡：旋转圆环 + 跳动圆点 + 轮播文案 -->
          <div v-if="waiter.copilotLoading" class="copilot-msg-item assistant">
            <div class="copilot-avatar">
              <span class="copilot-avatar-icon">🤖</span>
            </div>
            <div class="copilot-msg-bubble thinking-bubble">
              <div class="thinking-ring"></div>
              <div class="thinking-dots">
                <div class="thinking-dot d1"></div>
                <div class="thinking-dot d2"></div>
                <div class="thinking-dot d3"></div>
              </div>
              <span class="thinking-text">{{ waiter.copilotThinkingText }}</span>
            </div>
          </div>

          <!-- 推荐后续快捷建议 -->
          <div
            v-if="waiter.copilotSuggestions && waiter.copilotSuggestions.length > 0"
            class="copilot-suggestions"
          >
            <span class="sug-title">💡 推荐指令：</span>
            <div class="sug-list">
              <div
                v-for="item in waiter.copilotSuggestions"
                :key="item"
                class="sug-chip"
                @click="waiter.sendCopilotPreset(item)"
              >
                {{ item }}
              </div>
            </div>
          </div>

          <div id="copilot-bottom-anchor"></div>
        </AppScrollView>

        <!-- 底部输入框 -->
        <div class="copilot-input-bar">
          <input
            class="copilot-text-input"
            placeholder="输入指令，如：查看待清台桌位、催A02菜品..."
            :value="waiter.copilotInput"
            @input="onCopilotInput"
            @keyup.enter="waiter.sendCopilotMessage"
          />
          <button
            class="copilot-send-btn"
            :disabled="!waiter.copilotInput || waiter.copilotLoading"
            @click="waiter.sendCopilotMessage"
          >
            发送
          </button>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
/**
 * 异常清台弹窗的取消按钮：弹窗 DOM 里它同时带了订单行用的 `.btn-cancel`
 * （小程序 index.wxss:481 定义：浅红底 + 浅红边框 + 左外边距），那套样式会泄漏进弹窗，
 * 与 `.modal-btn-cancel` 叠加后会出现"确认按钮 flex:1 撑满、取消按钮带左外边距与红边框"的
 * 不对称观感。这里刻意只覆盖泄漏的两项，保留弹窗自身外观（属有意的、已记录的偏离）。
 *
 * 若要与小程序像素级一致：删掉这段 scoped 样式与按钮上的 `modal-btn-cancel` 即可回到原状。
 */
.abnormal-modal-actions .btn-cancel {
  margin-left: 0;
  border: 0;
}

/* 同上：按下时 `.btn-cancel:active` 的浅红底也会透出来，一并收掉，
   否则"干净弹窗"只做了一半，按下瞬间仍会闪出订单行的红色状态。 */
.abnormal-modal-actions .btn-cancel:active {
  background: #ffffff;
}

/* 该页是 tabBar 页：底部为 50px TabBar 预留空间（与 WaiterHistoryView 的约定一致）。
   小程序的原生 tabBar 在 webview 视口之外、不会盖住内容，而这里的 AppTabBar 是
   position:fixed 的覆盖层 —— 不预留的话，订单列表滚到底时"确认接单/备菜""取消订单"
   按钮会被 TabBar 压住不可见也不可点。 */
.page-index .order-list {
  padding-bottom: 66px;
}
</style>
