const api = require('../../utils/api')
const auth = require('../../utils/auth')
const waiterSocket = require('../../utils/waiterSocket')
const mdParser = require('../../utils/mdParser')
const thinkingPhrases = require('../../utils/thinkingPhrases')

// 服务员 Copilot 回复打字机：间隔 ms（每 tick 字符数按剩余长度自适应，见 _playWaiterCopilotAnimation）
const COPILOT_TYPE_INTERVAL_MS = 30

Page({
  data: {
    userInfo: null,
    realtimeState: 'connecting',
    currentTab: 'PENDING', // 'PENDING' | 'CONFIRMED' | 'ALL'
    orders: [],
    filteredOrders: [],
    pendingCount: 0,
    confirmedCount: 0,
    allCount: 0,
    loading: false,
    latestAlertOrder: null,
    latestServiceCall: null,

    // 餐桌就餐全景状态 (R4.1)
    tables: [],
    tableLoading: false,

    // 异常清台弹窗状态 (R4.2)
    abnormalModalVisible: false,
    targetClearTable: null,
    quickReasons: ['顾客跑单/漏买单', '系统测试/误占用', '现场换桌未结', '顾客长时间离座未归', '其他异常'],
    selectedReason: '顾客跑单/漏买单',
    clearRemark: '',
    clearSubmitting: false,

    // 服务员智能副驾 (Waiter Copilot)
    copilotVisible: false,
    copilotInput: '',
    copilotLoading: false,
    copilotThinkingText: '正在理解您的问题…',
    copilotMessages: [
      {
        role: 'assistant',
        content: '您好！我是服务台智能助理。您可以直接输入或点击快捷指令，支持：全店查台、未上菜催单、跨桌迁移及异常清台审批。',
        html: mdParser.parseMarkdown('您好！我是服务台智能助理。您可以直接输入或点击快捷指令，支持：**全店查台**、**未上菜催单**、跨桌迁移及**异常清台审批**。')
      }
    ],
    copilotSuggestions: ['查看待清台桌位', '查看所有就餐中桌位', '催一下3号桌所有未上菜品'],
    copilotScrollTarget: '',
    highlightedTableStatus: null
  },

  onLoad(options) {
    this._isMounted = true
    this._isVisible = true
    this._isDestroyed = false
    this._copilotTimers = []
    this._copilotPending = null

    const diningParams = this.resolveDiningParams(options || {})
    if (diningParams) {
      this._customerDiningRedirect = true
      wx.reLaunch({
        url: `/pages/dining/dining?storeId=${diningParams.storeId}&tableId=${diningParams.tableId}`
      })
      return
    }
  },

  resolveDiningParams(options) {
    if (!options || typeof options !== 'object') {
      return null
    }
    let storeId = options.storeId !== undefined ? options.storeId : (options.store_id !== undefined ? options.store_id : '')
    let tableId = options.tableId !== undefined ? options.tableId : (options.table_id !== undefined ? options.table_id : '')

    // 1. 普通二维码 (options.q)
    if (options.q && typeof options.q === 'string') {
      try {
        const decoded = decodeURIComponent(options.q)
        const query = decoded.indexOf('?') >= 0 ? decoded.split('?')[1] : decoded
        query.split('&').forEach((pair) => {
          const parts = pair.split('=')
          const k = decodeURIComponent(parts[0] || '').trim()
          const v = decodeURIComponent(parts[1] || '').trim()
          if (!storeId && (k === 'storeId' || k === 'store_id' || k === 's')) storeId = v
          if (!tableId && (k === 'tableId' || k === 'table_id' || k === 't')) tableId = v
        })
      } catch (e) {
        console.warn('桌码参数解析失败:', e)
      }
    }

    // 2. 小程序码 (options.scene)
    if (options.scene && typeof options.scene === 'string') {
      try {
        const decodedScene = decodeURIComponent(options.scene)
        if (decodedScene.includes('=')) {
          decodedScene.split('&').forEach((pair) => {
            const parts = pair.split('=')
            const k = decodeURIComponent(parts[0] || '').trim()
            const v = decodeURIComponent(parts[1] || '').trim()
            if (!storeId && (k === 'storeId' || k === 'store_id' || k === 's')) storeId = v
            if (!tableId && (k === 'tableId' || k === 'table_id' || k === 't')) tableId = v
          })
        } else if (decodedScene.includes('_')) {
          const parts = decodedScene.split('_')
          if (parts.length >= 2) {
            if (!storeId) storeId = parts[0]
            if (!tableId) tableId = parts[1]
          }
        }
      } catch (e) {
        console.warn('小程序码scene解析失败:', e)
      }
    }

    if (storeId && tableId) {
      return { storeId: String(storeId), tableId: String(tableId) }
    }
    return null
  },

  onShow() {
    this._isVisible = true
    if (this._customerDiningRedirect) {
      return
    }
    const user = auth.checkSession()
    if (!user) {
      wx.reLaunch({
        url: '/pages/login/login'
      })
      return
    }
    const role = (user.role || (user.roles && user.roles[0]) || '').toUpperCase()
    if (role && role !== 'WAITER' && role !== 'ADMIN' && role !== 'STORE_MANAGER' && role !== 'OWNER') {
      wx.reLaunch({
        url: '/pages/dining/dining'
      })
      return
    }
    this.setData({
      userInfo: user
    })
    this.connectWaiterRealtime(user)
    this.fetchOrders()
    this.fetchTables()
  },

  onHide() {
    this._isVisible = false
    this.closeWaiterRealtime()
    // 退后台时立即以完整文本收尾打字机动画，避免半截输出残留
    this._finishCopilotAnimationInstantly()
  },

  onPullDownRefresh() {
    Promise.all([this.fetchOrders(), this.fetchTables()]).then(() => {
      wx.stopPullDownRefresh()
    }).catch(() => {
      wx.stopPullDownRefresh()
    })
  },

  onUnload() {
    this._isVisible = false
    this._isDestroyed = true
    this._isMounted = false
    this.closeWaiterRealtime()
    this._clearCopilotAnimationTimers()
    this._stopThinkingRotation()
  },

  connectWaiterRealtime(user) {
    const storeId = user.storeId || user.store_id || 1
    if (!storeId || this.waiterSocket) {
      return
    }
    this.waiterSocket = waiterSocket.createWaiterSocket({
      storeId,
      token: auth.getToken(),
      onStateChange: (state) => {
        this.setData({ realtimeState: state })
      },
      onReconnect: () => {
        console.log('[WaiterWorkbench] WebSocket reconnected. Performing compensation fetchOrders.')
        this.fetchOrders()
      },
      onEvent: (event) => this.handleWaiterRealtimeEvent(event)
    })
    this.waiterSocket.connect()
  },

  closeWaiterRealtime() {
    if (this.waiterSocket) {
      this.waiterSocket.close()
      this.waiterSocket = null
    }
  },

  handleWaiterRealtimeEvent(event) {
    if (!event || !event.type) return

    if (event.type === 'CUSTOMER_ORDER') {
      try {
        if (wx.vibrateShort) wx.vibrateShort()
      } catch (e) {}

      const tableText = event.tableNumber ? `${event.tableNumber} 桌` : '餐桌'
      const itemsCount = (event.items && event.items.length) || 0
      wx.showToast({
        title: `🛎️ ${tableText} 顾客确认点单 (${itemsCount}道菜)`,
        icon: 'none',
        duration: 3500
      })

      this.setData({
        latestAlertOrder: event
      })

      this.fetchOrders()
      this.fetchTables()
      return
    }

    if (event.type === 'TABLE_DIRTY') {
      try {
        if (wx.vibrateShort) wx.vibrateShort()
      } catch (e) {}

      const tableText = event.tableNumber ? `${event.tableNumber} 桌` : '餐桌'
      wx.showToast({
        title: `🧹 ${tableText} 顾客已结账，请前往清桌！`,
        icon: 'none',
        duration: 4000
      })

      this.fetchTables()
      this.fetchOrders()
      return
    }

    if (event.type === 'ORDER_STATUS_UPDATE') {
      this.fetchOrders()
      return
    }

    if (event.type === 'RECOMMENDATION_READY') {
      const tableText = event.tableNumber ? `${event.tableNumber} 桌` : '新餐桌'
      wx.showToast({
        title: `📋 ${tableText} 推荐菜单已就绪`,
        icon: 'none'
      })
      return
    }

    if (event.type === 'WAITER_CALL') {
      try {
        if (wx.vibrateShort) wx.vibrateShort()
      } catch (e) {}

      const tableText = event.tableNumber ? `${event.tableNumber} 桌` : '餐桌'
      const serviceName = event.serviceType || event.serviceName || event.message || '呼叫服务'
      wx.showToast({
        title: `🔔 【${tableText}】顾客需要${serviceName}`,
        icon: 'none',
        duration: 4000
      })

      this.setData({
        latestServiceCall: event
      })
      return
    }

    if (event.type === 'WAITER_CALL_CANCEL') {
      const tableText = event.tableNumber ? `${event.tableNumber} 桌` : '餐桌'
      wx.showToast({
        title: `【${tableText}】顾客已取消服务呼叫`,
        icon: 'none',
        duration: 3000
      })

      if (this.data.latestServiceCall && (!event.orderId || String(this.data.latestServiceCall.orderId) === String(event.orderId))) {
        this.setData({
          latestServiceCall: null
        })
      }
      return
    }
  },

  dismissServiceCall() {
    this.setData({
      latestServiceCall: null
    })
  },

  async fetchOrders() {
    this.setData({ loading: true })
    try {
      const res = await api.get('/waiter/orders')
      const orders = Array.isArray(res) ? res : []
      const enriched = orders.map((o) => {
        let formattedTime = ''
        if (o.createTime) {
          try {
            const d = new Date(o.createTime)
            if (!isNaN(d.getTime())) {
              const pad = (n) => (n < 10 ? '0' + n : n)
              formattedTime = `${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}`
            } else {
              formattedTime = String(o.createTime).substring(11, 19)
            }
          } catch (e) {
            formattedTime = String(o.createTime)
          }
        }
        return {
          ...o,
          _time: formattedTime,
          _statusText: this.formatStatusText(o.status),
          _statusClass: this.formatStatusClass(o.status)
        }
      })

      const pendingCount = enriched.filter((o) => o.status === 'PENDING').length
      const confirmedCount = enriched.filter((o) => o.status === 'CONFIRMED').length
      const allCount = enriched.length

      this.setData({
        orders: enriched,
        pendingCount,
        confirmedCount,
        allCount
      })
      this.filterOrdersByTab(this.data.currentTab)
    } catch (e) {
      console.error('获取点单列表失败:', e)
      wx.showToast({ title: e.message || '获取点单失败', icon: 'none' })
    } finally {
      this.setData({ loading: false })
    }
  },

  formatStatusText(status) {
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
  },

  formatStatusClass(status) {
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
  },

  switchTab(e) {
    const tab = e.currentTarget.dataset.tab
    if (tab === this.data.currentTab) return
    this.setData({ currentTab: tab })
    this.filterOrdersByTab(tab)
  },

  filterOrdersByTab(tab) {
    const orders = this.data.orders || []
    let filtered = []
    if (tab === 'PENDING') {
      filtered = orders.filter((o) => o.status === 'PENDING')
    } else if (tab === 'CONFIRMED') {
      filtered = orders.filter((o) => o.status === 'CONFIRMED')
    } else {
      filtered = orders
    }
    this.setData({ filteredOrders: filtered })
  },

  async confirmOrder(e) {
    const id = e.currentTarget.dataset.id
    if (!id) return
    wx.showLoading({ title: '确认接单...' })
    try {
      await api.put(`/waiter/orders/${id}/status`, { status: 'CONFIRMED' })
      wx.showToast({ title: '已确认接单', icon: 'success' })
      this.fetchOrders()
    } catch (err) {
      wx.showToast({ title: err.message || '接单失败', icon: 'none' })
    }
  },

  async serveOrder(e) {
    const id = e.currentTarget.dataset.id
    if (!id) return
    wx.showLoading({ title: '更新中...' })
    try {
      await api.put(`/waiter/orders/${id}/status`, { status: 'SERVED' })
      wx.showToast({ title: '上菜完成', icon: 'success' })
      this.fetchOrders()
    } catch (err) {
      wx.showToast({ title: err.message || '操作失败', icon: 'none' })
    }
  },

  async cancelOrder(e) {
    const id = e.currentTarget.dataset.id
    if (!id) return
    wx.showModal({
      title: '确认取消订单',
      content: '取消后将回补菜品库存并冲销该单营收，确定取消吗？',
      confirmText: '确定取消',
      confirmColor: '#e53935',
      success: async (res) => {
        if (res.confirm) {
          wx.showLoading({ title: '取消中...' })
          try {
            await api.put(`/waiter/orders/${id}/status`, { status: 'CANCELLED' })
            wx.showToast({ title: '订单已取消', icon: 'success' })
            this.fetchOrders()
          } catch (err) {
            wx.showToast({ title: err.message || '取消失败', icon: 'none' })
          }
        }
      }
    })
  },

  dismissAlert() {
    this.setData({ latestAlertOrder: null })
  },

  goToVoiceRecommend() {
    wx.navigateTo({
      url: '/pages/voice-recommend/voice-recommend'
    })
  },

  // ===== 餐桌就餐状态全景监控 (R4.1) =====
  async fetchTables() {
    if (this._isDestroyed) return
    const storeId = (this.data.userInfo && (this.data.userInfo.storeId || this.data.userInfo.store_id)) || 1
    this.setData({ tableLoading: true })
    try {
      const res = await api.get(`/waiter/tables?storeId=${storeId}`)
      if (this._isDestroyed) return
      this.setData({ tables: Array.isArray(res) ? res : [] })
    } catch (e) {
      // 容错：若 /api/waiter/tables 返回异常，尝试 /api/owner/tables
      try {
        const fallbackRes = await api.get(`/owner/tables?storeId=${storeId}`)
        if (!this._isDestroyed) {
          this.setData({ tables: Array.isArray(fallbackRes) ? fallbackRes : [] })
        }
      } catch (err) {
        console.warn('获取餐桌状态全景失败:', err)
      }
    } finally {
      if (!this._isDestroyed) {
        this.setData({ tableLoading: false })
      }
    }
  },

  // ===== 正常完成清台交互 =====
  onConfirmCleanTable(e) {
    const table = e.currentTarget.dataset.table
    if (!table || !table.id) return
    wx.showModal({
      title: '确认完成清台',
      content: `确定已完成 ${table.tableNumber} 桌的清洁收拾并释放为空闲吗？相关订单将流转为已完成。`,
      confirmText: '确认清台',
      success: async (res) => {
        if (res.confirm) {
          try {
            wx.showLoading({ title: '正在清台...' })
            await api.post(`/waiter/tables/${table.id}/clean`)
            wx.hideLoading()
            wx.showToast({ title: '清台完成，已恢复空闲', icon: 'success' })
            this.fetchTables()
            this.fetchOrders()
          } catch (err) {
            wx.hideLoading()
            wx.showToast({ title: (err && err.message) || '清台失败', icon: 'none' })
          }
        }
      }
    })
  },

  // ===== 异常清台交互 (R4.2) =====
  openAbnormalClearModal(e) {
    const table = e.currentTarget.dataset.table
    if (!table) return
    this.setData({
      abnormalModalVisible: true,
      targetClearTable: table,
      selectedReason: '顾客跑单/漏买单',
      clearRemark: ''
    })
  },

  closeAbnormalClearModal() {
    this.setData({
      abnormalModalVisible: false,
      targetClearTable: null
    })
  },

  selectReason(e) {
    const reason = e.currentTarget.dataset.reason
    this.setData({ selectedReason: reason })
  },

  onRemarkInput(e) {
    this.setData({ clearRemark: e.detail.value })
  },

  async submitAbnormalClear() {
    if (this.data.clearSubmitting) return
    const table = this.data.targetClearTable
    if (!table || !table.id) return

    this.setData({ clearSubmitting: true })
    wx.showLoading({ title: '正在异常清台...' })

    try {
      await api.post(`/waiter/tables/${table.id}/abnormal-clear`, {
        storeId: table.storeId || 1,
        reason: this.data.selectedReason,
        remark: this.data.clearRemark,
        waiterId: this.data.userInfo ? this.data.userInfo.userId : null,
        waiterName: this.data.userInfo ? (this.data.userInfo.realName || this.data.userInfo.username) : null
      })

      wx.showToast({
        title: '已异常清台并上报',
        icon: 'success',
        duration: 2000
      })

      this.setData({
        abnormalModalVisible: false,
        targetClearTable: null
      })

      // 刷新餐桌和订单列表
      this.fetchTables()
      this.fetchOrders()
    } catch (err) {
      console.error('异常清台失败:', err)
      wx.showToast({
        title: err.message || '异常清台失败',
        icon: 'none'
      })
    } finally {
      wx.hideLoading()
      if (!this._isDestroyed) {
        this.setData({ clearSubmitting: false })
      }
    }
  },

  // ===== 服务员智能副驾 (Waiter Copilot) 交互 =====
  toggleCopilot() {
    this.setData({
      copilotVisible: !this.data.copilotVisible
    })
  },

  onCopilotInput(e) {
    this.setData({ copilotInput: e.detail.value })
  },

  clearTableHighlight() {
    this.setData({ highlightedTableStatus: null })
  },

  sendCopilotPreset(e) {
    const text = e.currentTarget.dataset.text
    if (text) {
      this.sendWaiterCopilotCommand(text)
    }
  },

  sendCopilotMessage() {
    this.sendWaiterCopilotCommand(this.data.copilotInput)
  },

  async sendWaiterCopilotCommand(text) {
    const query = (text || '').trim()
    if (!query || this.data.copilotLoading) return

    const messages = [...(this.data.copilotMessages || []), { role: 'user', content: query }]
    this.setData({
      copilotMessages: messages,
      copilotInput: '',
      copilotLoading: true,
      copilotScrollTarget: 'copilot-bottom-anchor'
    })
    // 请求进行中启动场景化思考文案轮播（无定时器环境自动跳过）
    this._startThinkingRotation(query)

    const storeId = (this.data.userInfo && (this.data.userInfo.storeId || this.data.userInfo.store_id)) || 1
    try {
      const res = await api.post('/waiter/copilot/command', {
        storeId,
        commandText: query
      })

      const reply = res && res.reply ? res.reply : '指令已处理。'
      // 先推入打字中占位消息，动画结束后补全 content/html
      const typingMessages = [...messages, { role: 'assistant', content: '', typing: true }]
      const suggestions = (res && res.suggestions) || []

      // 联动操作执行
      if (res && res.actionType === 'FILTER_TABLES') {
        const targetStatus = res.actionData && typeof res.actionData.targetStatus === 'number'
          ? res.actionData.targetStatus
          : null
        this.setData({ highlightedTableStatus: targetStatus })
        this.fetchTables()
      } else if (res && (res.actionType === 'RUSH_ORDER' || res.actionType === 'TABLE_TRANSFER' || res.actionType === 'ABNORMAL_CLEAR')) {
        this.fetchTables()
        this.fetchOrders()
      }

      this.setData({
        copilotMessages: typingMessages,
        copilotSuggestions: suggestions,
        copilotLoading: false,
        copilotScrollTarget: 'copilot-bottom-anchor'
      })
      this._playWaiterCopilotAnimation(typingMessages.length - 1, reply)
    } catch (err) {
      const errMsg = (err && err.message) || '助理指令响应失败，请重试'
      const errText = `❌ ${errMsg}`
      const updatedMessages = [...messages, { role: 'assistant', content: errText, html: mdParser.parseMarkdown(errText) }]
      this.setData({
        copilotMessages: updatedMessages,
        copilotLoading: false,
        copilotScrollTarget: 'copilot-bottom-anchor'
      })
    } finally {
      // 请求结束统一停止思考文案轮播
      this._stopThinkingRotation()
    }
  },

  // ===== 服务员 Copilot 打字机动画（无 setInterval 的环境自动降级为一次性完整渲染） =====
  // 注意：更新消息统一用「整组数组替换」而非 setData 路径键，
  // 以兼容测试沙箱中 Object.assign 版 setData mock（其不解析路径键）。
  _playWaiterCopilotAnimation(msgIndex, fullContent) {
    if (typeof setInterval !== 'function' || typeof clearInterval !== 'function') {
      this._applyCopilotFullMessage(msgIndex, fullContent)
      return
    }
    if (!this._copilotTimers) this._copilotTimers = []
    this._copilotPending = { msgIndex, fullContent, shown: 0 }

    const timer = setInterval(() => {
      const pending = this._copilotPending
      if (!pending) {
        clearInterval(timer)
        return
      }
      // 自适应步长：长文本每 tick 多打几个字，整体耗时稳定在约 2 秒内
      const step = Math.min(4, Math.max(1, Math.ceil((fullContent.length - pending.shown) / 60)))
      pending.shown = Math.min(pending.shown + step, fullContent.length)
      const finished = pending.shown >= fullContent.length
      this._updateCopilotMessage(pending.msgIndex, {
        content: fullContent.slice(0, pending.shown),
        typing: !finished,
        html: finished ? mdParser.parseMarkdown(fullContent) : ''
      })
      if (finished) {
        clearInterval(timer)
        this._copilotPending = null
      }
    }, COPILOT_TYPE_INTERVAL_MS)
    this._copilotTimers.push(timer)
  },

  _updateCopilotMessage(msgIndex, patch) {
    const msgs = [...(this.data.copilotMessages || [])]
    if (!msgs[msgIndex]) return
    msgs[msgIndex] = { ...msgs[msgIndex], ...patch }
    this.setData({
      copilotMessages: msgs,
      copilotScrollTarget: 'copilot-bottom-anchor'
    })
  },

  _applyCopilotFullMessage(msgIndex, fullContent) {
    this._updateCopilotMessage(msgIndex, {
      content: fullContent,
      typing: false,
      html: mdParser.parseMarkdown(fullContent || '')
    })
  },

  _finishCopilotAnimationInstantly() {
    const pending = this._copilotPending
    if (pending) {
      this._applyCopilotFullMessage(pending.msgIndex, pending.fullContent)
      this._copilotPending = null
    }
    this._clearCopilotAnimationTimers()
  },

  _clearCopilotAnimationTimers() {
    if (Array.isArray(this._copilotTimers)) {
      this._copilotTimers.forEach((t) => {
        if (typeof clearInterval === 'function') clearInterval(t)
      })
    }
    this._copilotTimers = []
    this._copilotPending = null
  },

  // ===== 场景化思考文案轮播：请求进行中每 1.8s 切换一条文案 =====

  // 无定时器环境（如 node 测试沙箱）直接跳过轮播，仅保留静态文案，保证行为可断言
  _startThinkingRotation(question) {
    this._stopThinkingRotation()
    const phrases = thinkingPhrases.pickThinkingPhrases(question)
    if (!phrases || phrases.length === 0) return
    this.setData({ copilotThinkingText: phrases[0] })
    if (typeof setInterval !== 'function' || typeof clearInterval !== 'function') return
    this._thinkingPhraseIndex = 0
    this._thinkingTimer = setInterval(() => {
      this._thinkingPhraseIndex = (this._thinkingPhraseIndex + 1) % phrases.length
      this.setData({ copilotThinkingText: phrases[this._thinkingPhraseIndex] })
    }, 1800)
  },

  _stopThinkingRotation() {
    if (typeof clearInterval === 'function' && this._thinkingTimer) {
      clearInterval(this._thinkingTimer)
    }
    this._thinkingTimer = null
    this._thinkingPhraseIndex = 0
  },

  switchToCustomerDining() {
    wx.reLaunch({
      url: '/pages/dining/dining'
    })
  },

  noop() {}
})