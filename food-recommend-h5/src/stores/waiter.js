import { defineStore } from 'pinia'
import { ref, computed } from 'vue'
import { useAuthStore } from './auth'
import {
  getWaiterOrders,
  updateOrderStatus,
  getWaiterTables,
  cleanTable,
  abnormalClearTable,
  waiterCopilotCommand
} from '../api/waiter'
import { showToast, showLoading, hideLoading, showModal } from '../platform/overlay'
import { vibrateShort } from '../platform/vibrate'
import { parseMarkdown } from '../utils/mdParser'
import { pickThinkingPhrases } from '../utils/thinkingPhrases'

/**
 * 服务员点单中心（工作台）状态仓 —— 对应小程序 `pages/index/index.js` 的 data + 方法。
 *
 * 之所以集中到 Pinia：M4 之后 `voice-recommend` / `history` / `profile` 也需要共享员工身份与
 * 门店信息，工作台又是唯一持有实时订单/桌台状态的页面，集中后 `useWaiterSocket` 的事件分发
 * 只需调用本仓动作，无需透过组件实例。
 *
 * 与小程序的等价关系：
 *  - `data.orders` / `filteredOrders` / 三个计数 → 本仓 state 与 computed（过滤结果由 `currentTab` 派生）
 *  - `fetchOrders` / `confirmOrder` / `serveOrder` / `cancelOrder` / `fetchTables` /
 *    `onConfirmCleanTable` / `submitAbnormalClear` / `sendWaiterCopilotCommand` → 同名 action
 *  - `handleWaiterRealtimeEvent` → `handleRealtimeEvent`（由页面转交 WebSocket 事件）
 *
 * Copilot 的 Markdown 渲染与思考文案分别来自共享纯函数模块
 * `utils/mdParser`（parseMarkdown）与 `utils/thinkingPhrases`（pickThinkingPhrases），
 * 与顾客端 Copilot 同源，避免重复实现。
 */

/* =====================================================================
 * 纯函数：订单状态文案 / 样式类（对应 index.js:347-379）
 * ===================================================================== */

const COPILOT_TYPE_INTERVAL_MS = 30
const DEFAULT_ABNORMAL_REASON = '顾客跑单/漏买单'

function formatStatusText(status) {
  switch (status) {
    case 'PENDING':
      return '待备菜'
    case 'CONFIRMED':
      return '制作中'
    case 'SERVED':
      return '就餐中 · 菜品已上齐'
    case 'COMPLETED':
      return '已完成 · 结账离店'
    case 'CANCELLED':
      return '已取消'
    default:
      return '处理中'
  }
}

function formatStatusClass(status) {
  switch (status) {
    case 'PENDING':
      return 'status-pending'
    case 'CONFIRMED':
      return 'status-confirmed'
    case 'SERVED':
      return 'status-served'
    case 'COMPLETED':
      return 'status-completed'
    case 'CANCELLED':
      return 'status-cancelled'
    default:
      return 'status-default'
  }
}

function formatClockTime(createTime) {
  if (!createTime) return ''
  try {
    const d = new Date(createTime)
    if (!isNaN(d.getTime())) {
      const pad = (n) => (n < 10 ? `0${n}` : n)
      return `${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}`
    }
    return String(createTime).substring(11, 19)
  } catch (e) {
    return String(createTime)
  }
}

export const useWaiterStore = defineStore('waiter', () => {
  const auth = useAuthStore()

  /* ===== 身份（对应 index.js data.userInfo）===== */
  const userInfo = computed(() => auth.staffUser)
  const storeId = computed(
    () => (userInfo.value && (userInfo.value.storeId || userInfo.value.store_id)) || 1
  )

  /* ===== 订单（对应 index.js:14-20, 328-337）===== */
  const currentTab = ref('PENDING') // 'PENDING' | 'CONFIRMED' | 'ALL'
  const orders = ref([])
  const loading = ref(false)
  const latestAlertOrder = ref(null)
  const latestServiceCall = ref(null)

  const pendingCount = computed(() => orders.value.filter((o) => o.status === 'PENDING').length)
  const confirmedCount = computed(() => orders.value.filter((o) => o.status === 'CONFIRMED').length)
  const allCount = computed(() => orders.value.length)

  const filteredOrders = computed(() => {
    if (currentTab.value === 'PENDING') return orders.value.filter((o) => o.status === 'PENDING')
    if (currentTab.value === 'CONFIRMED')
      return orders.value.filter((o) => o.status === 'CONFIRMED')
    return orders.value
  })

  /* ===== 餐桌全景（对应 index.js:24-26）===== */
  const tables = ref([])
  const tableLoading = ref(false)
  const highlightedTableStatus = ref(null)

  /* ===== 异常清台弹窗（对应 index.js:28-34）===== */
  const abnormalModalVisible = ref(false)
  const targetClearTable = ref(null)
  const quickReasons = ref([
    '顾客跑单/漏买单',
    '系统测试/误占用',
    '现场换桌未结',
    '顾客长时间离座未归',
    '其他异常'
  ])
  const selectedReason = ref(DEFAULT_ABNORMAL_REASON)
  const clearRemark = ref('')
  const clearSubmitting = ref(false)

  /* ===== Copilot（对应 index.js:36-50）===== */
  const copilotVisible = ref(false)
  const copilotInput = ref('')
  const copilotLoading = ref(false)
  const copilotThinkingText = ref('正在理解您的问题…')
  const copilotSuggestions = ref([
    '查看待清台桌位',
    '查看所有就餐中桌位',
    '催一下3号桌所有未上菜品'
  ])
  const copilotScrollTarget = ref('')
  const COPILOT_GREETING =
    '您好！我是服务台智能助理。您可以直接输入或点击快捷指令，支持：全店查台、未上菜催单、跨桌迁移及异常清台审批。'
  const COPILOT_GREETING_HTML = parseMarkdown(
    '您好！我是服务台智能助理。您可以直接输入或点击快捷指令，支持：**全店查台**、**未上菜催单**、跨桌迁移及**异常清台审批**。'
  )
  const copilotMessages = ref([
    { role: 'assistant', content: COPILOT_GREETING, html: COPILOT_GREETING_HTML }
  ])

  /* ===== Copilot 动画 / 思考轮播的内部定时器（对应 index.js:57, 679-763）===== */
  let copilotTimers = []
  let copilotPending = null
  let thinkingTimer = null
  let thinkingPhraseIndex = 0

  /* ===== 订单动作 ===== */

  async function fetchOrders() {
    loading.value = true
    try {
      const res = await getWaiterOrders()
      const list = Array.isArray(res) ? res : []
      orders.value = list.map((o) => ({
        ...o,
        _time: formatClockTime(o.createTime),
        _statusText: formatStatusText(o.status),
        _statusClass: formatStatusClass(o.status)
      }))
    } catch (e) {
      console.error('获取点单列表失败:', e)
      showToast({ title: e.message || '获取点单失败', icon: 'none' })
    } finally {
      loading.value = false
    }
  }

  function switchTab(tab) {
    if (!tab || tab === currentTab.value) return
    currentTab.value = tab
  }

  async function confirmOrder(id) {
    if (!id) return
    showLoading({ title: '确认接单...' })
    try {
      await updateOrderStatus(id, 'CONFIRMED')
      hideLoading()
      showToast({ title: '已确认接单', icon: 'success' })
      fetchOrders()
    } catch (err) {
      hideLoading()
      showToast({ title: err.message || '接单失败', icon: 'none' })
    }
  }

  async function serveOrder(id) {
    if (!id) return
    showLoading({ title: '更新中...' })
    try {
      await updateOrderStatus(id, 'SERVED')
      hideLoading()
      showToast({ title: '上菜完成', icon: 'success' })
      fetchOrders()
    } catch (err) {
      hideLoading()
      showToast({ title: err.message || '操作失败', icon: 'none' })
    }
  }

  async function cancelOrder(id) {
    if (!id) return
    const res = await showModal({
      title: '确认取消订单',
      content: '取消后将回补菜品库存并冲销该单营收，确定取消吗？',
      confirmText: '确定取消'
    })
    if (!res || !res.confirm) return
    showLoading({ title: '取消中...' })
    try {
      await updateOrderStatus(id, 'CANCELLED')
      hideLoading()
      showToast({ title: '订单已取消', icon: 'success' })
      fetchOrders()
    } catch (err) {
      hideLoading()
      showToast({ title: err.message || '取消失败', icon: 'none' })
    }
  }

  function dismissAlert() {
    latestAlertOrder.value = null
  }

  function dismissServiceCall() {
    latestServiceCall.value = null
  }

  /* ===== 餐桌全景与清台 ===== */

  async function fetchTables() {
    tableLoading.value = true
    try {
      const res = await getWaiterTables(storeId.value)
      tables.value = Array.isArray(res) ? res : []
    } catch (e) {
      console.warn('获取餐桌状态全景失败:', e)
    } finally {
      tableLoading.value = false
    }
  }

  async function onConfirmCleanTable(table) {
    if (!table || !table.id) return
    const res = await showModal({
      title: '确认完成清台',
      content: `确定已完成 ${table.tableNumber} 桌的清洁收拾并释放为空闲吗？相关订单将流转为已完成。`,
      confirmText: '确认清台'
    })
    if (!res || !res.confirm) return
    try {
      showLoading({ title: '正在清台...' })
      await cleanTable(table.id)
      hideLoading()
      showToast({ title: '清台完成，已恢复空闲', icon: 'success' })
      fetchTables()
      fetchOrders()
    } catch (err) {
      hideLoading()
      showToast({ title: (err && err.message) || '清台失败', icon: 'none' })
    }
  }

  function openAbnormalClearModal(table) {
    if (!table) return
    abnormalModalVisible.value = true
    targetClearTable.value = table
    selectedReason.value = DEFAULT_ABNORMAL_REASON
    clearRemark.value = ''
  }

  function closeAbnormalClearModal() {
    abnormalModalVisible.value = false
    targetClearTable.value = null
  }

  function selectReason(reason) {
    selectedReason.value = reason
  }

  function onRemarkInput(value) {
    clearRemark.value = value
  }

  async function submitAbnormalClear() {
    if (clearSubmitting.value) return
    const table = targetClearTable.value
    if (!table || !table.id) return

    clearSubmitting.value = true
    showLoading({ title: '正在异常清台...' })

    try {
      await abnormalClearTable(table.id, {
        storeId: table.storeId || 1,
        reason: selectedReason.value,
        remark: clearRemark.value,
        waiterId: userInfo.value ? userInfo.value.userId : null,
        waiterName: userInfo.value ? userInfo.value.realName || userInfo.value.username : null
      })

      hideLoading()
      showToast({ title: '已异常清台并上报', icon: 'success', duration: 2000 })

      abnormalModalVisible.value = false
      targetClearTable.value = null

      fetchTables()
      fetchOrders()
    } catch (err) {
      console.error('异常清台失败:', err)
      hideLoading()
      showToast({ title: err.message || '异常清台失败', icon: 'none' })
    } finally {
      clearSubmitting.value = false
    }
  }

  function clearTableHighlight() {
    highlightedTableStatus.value = null
  }

  /* ===== Copilot ===== */

  function toggleCopilot() {
    copilotVisible.value = !copilotVisible.value
  }

  function onCopilotInput(value) {
    copilotInput.value = value
  }

  function sendCopilotPreset(text) {
    if (text) sendWaiterCopilotCommand(text)
  }

  function sendCopilotMessage() {
    sendWaiterCopilotCommand(copilotInput.value)
  }

  function updateCopilotMessage(msgIndex, patch) {
    const msgs = [...copilotMessages.value]
    if (!msgs[msgIndex]) return
    msgs[msgIndex] = { ...msgs[msgIndex], ...patch }
    copilotMessages.value = msgs
    copilotScrollTarget.value = 'copilot-bottom-anchor'
  }

  function applyCopilotFullMessage(msgIndex, fullContent) {
    updateCopilotMessage(msgIndex, {
      content: fullContent,
      typing: false,
      html: parseMarkdown(fullContent || '')
    })
  }

  function playCopilotAnimation(msgIndex, fullContent) {
    if (typeof setInterval !== 'function' || typeof clearInterval !== 'function') {
      applyCopilotFullMessage(msgIndex, fullContent)
      return
    }
    copilotPending = { msgIndex, fullContent, shown: 0 }

    const timer = setInterval(() => {
      const pending = copilotPending
      if (!pending) {
        clearInterval(timer)
        return
      }
      // 自适应步长：长文本每 tick 多打几个字，整体耗时稳定在约 2 秒内
      const step = Math.min(4, Math.max(1, Math.ceil((fullContent.length - pending.shown) / 60)))
      pending.shown = Math.min(pending.shown + step, fullContent.length)
      const finished = pending.shown >= fullContent.length
      updateCopilotMessage(pending.msgIndex, {
        content: fullContent.slice(0, pending.shown),
        typing: !finished,
        html: finished ? parseMarkdown(fullContent) : ''
      })
      if (finished) {
        clearInterval(timer)
        copilotPending = null
      }
    }, COPILOT_TYPE_INTERVAL_MS)
    copilotTimers.push(timer)
  }

  function startThinkingRotation(question) {
    stopThinkingRotation()
    const phrases = pickThinkingPhrases(question)
    if (!phrases || phrases.length === 0) return
    copilotThinkingText.value = phrases[0]
    if (typeof setInterval !== 'function' || typeof clearInterval !== 'function') return
    thinkingPhraseIndex = 0
    thinkingTimer = setInterval(() => {
      thinkingPhraseIndex = (thinkingPhraseIndex + 1) % phrases.length
      copilotThinkingText.value = phrases[thinkingPhraseIndex]
    }, 1800)
  }

  function stopThinkingRotation() {
    if (typeof clearInterval === 'function' && thinkingTimer) {
      clearInterval(thinkingTimer)
    }
    thinkingTimer = null
    thinkingPhraseIndex = 0
  }

  /** 清理 Copilot 打字机与思考轮播定时器（页面卸载时调用） */
  function cleanupCopilotTimers() {
    if (Array.isArray(copilotTimers)) {
      copilotTimers.forEach((t) => {
        if (typeof clearInterval === 'function') clearInterval(t)
      })
    }
    copilotTimers = []
    copilotPending = null
    stopThinkingRotation()
  }

  async function sendWaiterCopilotCommand(text) {
    const query = (text || '').trim()
    if (!query || copilotLoading.value) return

    const messages = [...copilotMessages.value, { role: 'user', content: query }]
    copilotMessages.value = messages
    copilotInput.value = ''
    copilotLoading.value = true
    copilotScrollTarget.value = 'copilot-bottom-anchor'
    startThinkingRotation(query)

    try {
      const res = await waiterCopilotCommand({ storeId: storeId.value, commandText: query })

      const reply = res && res.reply ? res.reply : '指令已处理。'
      const typingMessages = [...messages, { role: 'assistant', content: '', typing: true }]
      const suggestions = (res && res.suggestions) || []

      // 联动操作执行（对应 index.js:638-647）
      if (res && res.actionType === 'FILTER_TABLES') {
        const targetStatus =
          res.actionData && typeof res.actionData.targetStatus === 'number'
            ? res.actionData.targetStatus
            : null
        highlightedTableStatus.value = targetStatus
        fetchTables()
      } else if (
        res &&
        (res.actionType === 'RUSH_ORDER' ||
          res.actionType === 'TABLE_TRANSFER' ||
          res.actionType === 'ABNORMAL_CLEAR')
      ) {
        fetchTables()
        fetchOrders()
      }

      copilotMessages.value = typingMessages
      copilotSuggestions.value = suggestions
      copilotLoading.value = false
      copilotScrollTarget.value = 'copilot-bottom-anchor'
      playCopilotAnimation(typingMessages.length - 1, reply)
    } catch (err) {
      const errMsg = (err && err.message) || '助理指令响应失败，请重试'
      const errText = `❌ ${errMsg}`
      copilotMessages.value = [
        ...messages,
        { role: 'assistant', content: errText, html: parseMarkdown(errText) }
      ]
      copilotLoading.value = false
      copilotScrollTarget.value = 'copilot-bottom-anchor'
    } finally {
      stopThinkingRotation()
    }
  }

  /* ===== 实时事件分发（对应 index.js:202-292）===== */

  function handleRealtimeEvent(event) {
    if (!event || !event.type) return

    if (event.type === 'CUSTOMER_ORDER') {
      vibrateShort()
      const tableText = event.tableNumber ? `${event.tableNumber} 桌` : '餐桌'
      const itemsCount = (event.items && event.items.length) || 0
      showToast({
        title: `🛎️ ${tableText} 顾客确认点单 (${itemsCount}道菜)`,
        icon: 'none',
        duration: 3500
      })
      latestAlertOrder.value = event
      fetchOrders()
      fetchTables()
      return
    }

    if (event.type === 'TABLE_DIRTY') {
      vibrateShort()
      const tableText = event.tableNumber ? `${event.tableNumber} 桌` : '餐桌'
      showToast({
        title: `🧹 ${tableText} 顾客已结账，请前往清桌！`,
        icon: 'none',
        duration: 4000
      })
      fetchTables()
      fetchOrders()
      return
    }

    if (event.type === 'ORDER_STATUS_UPDATE') {
      fetchOrders()
      return
    }

    if (event.type === 'RECOMMENDATION_READY') {
      const tableText = event.tableNumber ? `${event.tableNumber} 桌` : '新餐桌'
      showToast({ title: `📋 ${tableText} 推荐菜单已就绪`, icon: 'none' })
      return
    }

    if (event.type === 'WAITER_CALL') {
      vibrateShort()
      const tableText = event.tableNumber ? `${event.tableNumber} 桌` : '餐桌'
      const serviceName = event.serviceType || event.serviceName || event.message || '呼叫服务'
      showToast({
        title: `🔔 【${tableText}】顾客需要${serviceName}`,
        icon: 'none',
        duration: 4000
      })
      latestServiceCall.value = event
      return
    }

    if (event.type === 'WAITER_CALL_CANCEL') {
      const tableText = event.tableNumber ? `${event.tableNumber} 桌` : '餐桌'
      showToast({
        title: `【${tableText}】顾客已取消服务呼叫`,
        icon: 'none',
        duration: 3000
      })
      if (
        latestServiceCall.value &&
        (!event.orderId || String(latestServiceCall.value.orderId) === String(event.orderId))
      ) {
        latestServiceCall.value = null
      }
    }
  }

  return {
    // 身份
    userInfo,
    storeId,
    // 订单
    currentTab,
    orders,
    filteredOrders,
    pendingCount,
    confirmedCount,
    allCount,
    loading,
    latestAlertOrder,
    latestServiceCall,
    fetchOrders,
    switchTab,
    confirmOrder,
    serveOrder,
    cancelOrder,
    dismissAlert,
    dismissServiceCall,
    // 桌台
    tables,
    tableLoading,
    highlightedTableStatus,
    fetchTables,
    onConfirmCleanTable,
    clearTableHighlight,
    // 异常清台
    abnormalModalVisible,
    targetClearTable,
    quickReasons,
    selectedReason,
    clearRemark,
    clearSubmitting,
    openAbnormalClearModal,
    closeAbnormalClearModal,
    selectReason,
    onRemarkInput,
    submitAbnormalClear,
    // Copilot
    copilotVisible,
    copilotInput,
    copilotLoading,
    copilotThinkingText,
    copilotMessages,
    copilotSuggestions,
    copilotScrollTarget,
    toggleCopilot,
    onCopilotInput,
    sendCopilotPreset,
    sendCopilotMessage,
    sendWaiterCopilotCommand,
    cleanupCopilotTimers,
    // 实时
    handleRealtimeEvent
  }
})
