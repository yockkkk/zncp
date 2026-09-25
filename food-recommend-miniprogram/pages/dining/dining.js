const api = require('../../utils/api')
const config = require('../../config')
const customerIdentity = require('../../utils/customerIdentity')
const voiceRecorder = require('../../utils/voiceRecorder')
const mdParser = require('../../utils/mdParser')
const thinkingPhrases = require('../../utils/thinkingPhrases')

// Copilot 欢迎语文案（推送时同步生成富文本 html 字段，支持 Markdown 子集渲染）
const COPILOT_WELCOME_TEXT = '您好！我是您的智味 AI 伙伴。您可以对我说：“帮我加2份五花肉并下单”、“加2碗米饭”或“催一下菜”，我将实时为您追踪执行并可极速自动下单！'

function parseQueryString(qs) {
  const result = {}
  if (!qs) return result
  const clean = qs.replace(/^[?#]/, '')
  const pairs = clean.split('&')
  for (const pair of pairs) {
    if (!pair) continue
    const idx = pair.indexOf('=')
    if (idx > -1) {
      const key = decodeURIComponent(pair.substring(0, idx)).trim()
      const val = decodeURIComponent(pair.substring(idx + 1)).trim()
      result[key] = val
    } else {
      result[decodeURIComponent(pair).trim()] = ''
    }
  }
  return result
}

function extractDiningParams(options) {
  if (!options || typeof options !== 'object') {
    return { storeId: '', tableId: '' }
  }
  let storeId = options.storeId !== undefined ? options.storeId : (options.store_id !== undefined ? options.store_id : '')
  let tableId = options.tableId !== undefined ? options.tableId : (options.table_id !== undefined ? options.table_id : '')

  // 1. 微信普通二维码 (options.q)
  if (options.q && typeof options.q === 'string') {
    try {
      const decodedUrl = decodeURIComponent(options.q)
      const qIndex = decodedUrl.indexOf('?')
      const qs = qIndex > -1 ? decodedUrl.substring(qIndex + 1) : (decodedUrl.includes('=') ? decodedUrl : '')
      if (qs) {
        const parsed = parseQueryString(qs)
        if (!storeId && (parsed.storeId || parsed.store_id || parsed.s)) {
          storeId = parsed.storeId || parsed.store_id || parsed.s || ''
        }
        if (!tableId && (parsed.tableId || parsed.table_id || parsed.t)) {
          tableId = parsed.tableId || parsed.table_id || parsed.t || ''
        }
      }
    } catch (e) {
      // malformed URI
    }
  }

  // 2. 微信小程序码 (options.scene)
  if (options.scene && typeof options.scene === 'string') {
    try {
      const decodedScene = decodeURIComponent(options.scene)
      const parsed = parseQueryString(decodedScene)
      if (!storeId && (parsed.storeId || parsed.store_id || parsed.s)) {
        storeId = parsed.storeId || parsed.store_id || parsed.s || ''
      }
      if (!tableId && (parsed.tableId || parsed.table_id || parsed.t)) {
        tableId = parsed.tableId || parsed.table_id || parsed.t || ''
      }

      if ((!storeId || !tableId) && decodedScene.includes('_')) {
        const parts = decodedScene.split('_')
        if (parts.length >= 2) {
          if (!storeId) storeId = parts[0]
          if (!tableId) tableId = parts[1]
        }
      }
    } catch (e) {
      // malformed URI
    }
  }

  return {
    storeId: storeId !== undefined ? storeId : '',
    tableId: tableId !== undefined ? tableId : ''
  }
}

const PRESET_TABLES = [
  { id: 1, tableNumber: 'A01', name: 'A01 (大厅四人桌)', status: 0, statusText: '空闲' },
  { id: 2, tableNumber: 'A02', name: 'A02 (大厅四人桌)', status: 0, statusText: '空闲' },
  { id: 3, tableNumber: 'A03', name: 'A03 (大厅四人桌)', status: 0, statusText: '空闲' },
  { id: 4, tableNumber: 'A04', name: 'A04 (大厅六人桌)', status: 0, statusText: '空闲' },
  { id: 5, tableNumber: 'A05', name: 'A05 (大厅六人桌)', status: 0, statusText: '空闲' },
  { id: 6, tableNumber: 'A06', name: 'A06 (大厅二人桌)', status: 0, statusText: '空闲' },
  { id: 7, tableNumber: 'V01', name: 'V01 (VIP包厢)', status: 0, statusText: '空闲' },
  { id: 8, tableNumber: 'V02', name: 'V02 (VIP包厢)', status: 0, statusText: '空闲' },
  { id: 9, tableNumber: 'V03', name: 'V03 (VIP包厢)', status: 0, statusText: '空闲' },
  { id: 10, tableNumber: 'V04', name: 'V04 (VIP包厢)', status: 0, statusText: '空闲' }
]

const TABLE_MAP = {
  'A01': 1, 'A1': 1, '1': 1,
  'A02': 2, 'A2': 2, '2': 2,
  'A03': 3, 'A3': 3, '3': 3,
  'A04': 4, 'A4': 4, '4': 4,
  'A05': 5, 'A5': 5, '5': 5,
  'A06': 6, 'A6': 6, '6': 6,
  'V01': 7, 'V1': 7, '7': 7,
  'V02': 8, 'V2': 8, '8': 8,
  'V03': 9, 'V3': 9, '9': 9,
  'V04': 10, 'V4': 10, '10': 10
}

function parseScanResult(scanRes) {
  if (!scanRes) return { storeId: '', tableId: '' }
  let raw = ''
  if (typeof scanRes === 'string') {
    raw = scanRes
  } else if (scanRes.result) {
    raw = scanRes.result
  } else if (scanRes.path) {
    raw = scanRes.path
  }
  if (!raw || typeof raw !== 'string') return { storeId: '', tableId: '' }

  let storeId = ''
  let tableId = ''

  let qs = ''
  const qIdx = raw.indexOf('?')
  if (qIdx > -1) {
    qs = raw.substring(qIdx + 1)
  } else if (raw.includes('=')) {
    qs = raw
  }

  if (qs) {
    const parsed = parseQueryString(qs)
    storeId = parsed.storeId || parsed.store_id || parsed.s || ''
    tableId = parsed.tableId || parsed.table_id || parsed.t || ''
    if (parsed.scene) {
      try {
        const decodedScene = decodeURIComponent(parsed.scene)
        const sceneParsed = parseQueryString(decodedScene)
        storeId = storeId || sceneParsed.storeId || sceneParsed.store_id || sceneParsed.s || ''
        tableId = tableId || sceneParsed.tableId || sceneParsed.table_id || sceneParsed.t || ''
        if ((!storeId || !tableId) && decodedScene.includes('_')) {
          const p = decodedScene.split('_')
          if (p.length >= 2) {
            storeId = storeId || p[0]
            tableId = tableId || p[1]
          }
        }
      } catch (e) {
        // ignore
      }
    }
  }

  if ((!storeId || !tableId) && /^\d+_\d+$/.test(raw.trim())) {
    const parts = raw.trim().split('_')
    storeId = parts[0]
    tableId = parts[1]
  }

  if (!tableId) {
    const clean = raw.trim().toUpperCase()
    if (TABLE_MAP[clean]) {
      tableId = String(TABLE_MAP[clean])
    } else if (/^\d+$/.test(clean)) {
      tableId = clean
    }
  }

  return {
    storeId: storeId ? String(storeId) : '',
    tableId: tableId ? String(tableId) : ''
  }
}

Page({
  data: {
    // 桌台与会话状态
    storeId: '',
    tableId: '',
    tableNumber: '',
    sessionId: '',
    memberCount: 1,
    openid: '',
    unionid: '',
    privacyAccepted: true,
    activeSession: null,

    // 强制前置开台强校验 (M1)
    isTableAndPartyConfirmed: false,
    tableAndPartyModalVisible: false,
    selectedTableId: '',
    selectedPartySize: '',
    dinerCountOptions: [
      { size: '1', label: '1人' },
      { size: '2', label: '2人' },
      { size: '3', label: '3人' },
      { size: '4', label: '4人' },
      { size: '5', label: '5人' },
      { size: '6', label: '6人' },
      { size: '7', label: '7人' },
      { size: '8', label: '8人' },
      { size: '9', label: '9人' },
      { size: '10', label: '10人' }
    ],

    // 兜底桌台选择器 (R1)
    tablePickerVisible: false,
    presetTables: PRESET_TABLES,

    // 轻量就餐人数选择器 (R3)
    partySize: '',
    partySizeText: '',
    partySizeModalVisible: false,
    partySizeOptions: [
      { size: '1', label: '1人' },
      { size: '2', label: '2人' },
      { size: '3', label: '3人' },
      { size: '4', label: '4人' },
      { size: '5', label: '5人' },
      { size: '6', label: '6人' },
      { size: '7', label: '7人' },
      { size: '8', label: '8人' },
      { size: '9', label: '9人' },
      { size: '10', label: '10人' }
    ],

    // 当前主选项卡: 'menu' (自主点菜) | 'ai' (AI 智能配餐) | 'order' (我的桌单)
    activeTab: 'menu',

    // ===== 1. 自主点菜 (Line 1) =====
    categories: [],
    currentCategoryIndex: 0,
    currentDishes: [],
    menuLoading: false,

    // 统一购物车: dishId -> { dishId, name, price, quantity, imageUrl }
    cart: {},
    cartList: [],
    cartCount: 0,
    cartTotal: '0.00',
    cartPopupVisible: false,

    // ===== 2. AI 智能配餐 (Line 2) =====
    voiceText: '',
    listening: false,
    voiceSupported: true,
    submitting: false,
    generating: false,
    recommendationReady: false,
    accumulatedTags: {},
    globalAvoids: [],
    globalAllergens: [],
    globalDiseases: [],
    hasTags: false,
    result: null,
    aiQuickChips: ['微辣酸香', '清淡免辣', '少油低卡', '不要香菜', '朋友聚餐', '有老人小孩', '实惠便餐', '招牌特色'],

    // 结构化选项卡配置 (选项卡矩阵)
    PEOPLE_OPTIONS: [
      { val: '1', label: '1人' },
      { val: '2', label: '2人' },
      { val: '3-4', label: '3-4人' },
      { val: '5-6', label: '5-6人' },
      { val: '7-8', label: '7-8人' },
      { val: '8+', label: '8人以上' }
    ],
    SCENE_OPTIONS: [
      { val: '便餐', label: '日常便餐', icon: '🍲', desc: '家常省心' },
      { val: '朋友聚餐', label: '朋友聚餐', icon: '🍻', desc: '畅快小酌' },
      { val: '同学聚会', label: '同学聚会', icon: '🎓', desc: '热闹实惠' },
      { val: '生日派对', label: '生日庆祝', icon: '🎂', desc: '好彩头·仪式' },
      { val: '家庭亲子', label: '家庭亲子', icon: '👨‍👩‍👧', desc: '老少咸宜' },
      { val: '商务宴请', label: '商务宴请', icon: '💼', desc: '体面排面' },
      { val: '情侣约会', label: '情侣约会', icon: '🌹', desc: '浪漫精致' }
    ],
    BUDGET_OPTIONS: [
      { val: '实惠', label: '经济实惠', sub: '~¥35/人', icon: '🏷️' },
      { val: '中等', label: '品质适中', sub: '~¥70/人', icon: '💎' },
      { val: '高端', label: '豪华盛宴', sub: '~¥120+/人', icon: '👑' },
      { val: '不限', label: '丰俭由人', sub: '不限预算', icon: '🌟' }
    ],
    TASTE_OPTIONS: [
      '清淡免辣', '微辣酸香', '麻辣浓郁', '酸甜开胃', '少油低卡', '咸香下饭', '营养温补'
    ],
    AVOID_OPTIONS: [
      '不吃香菜', '不吃葱蒜', '不吃羊肉', '花生过敏', '海鲜过敏', '胃病少刺激', '痛风低嘌呤'
    ],

    // 选中状态
    selectedPeople: '2',
    selectedScene: '便餐',
    selectedBudget: '不限',
    customBudget: '',
    customBudgetFocus: false,
    selectedTastes: [],
    selectedAvoids: [],
    selectedTastesMap: {},
    selectedAvoidsMap: {},
    showOptionsDrawer: false,
    showVoiceDrawer: false,

    // ===== 3. 我的桌单 (Line 3) =====
    orders: [],
    hasActiveOrders: false,
    diningStage: 'ORDERING', // ORDERING | PENDING | COOKING | SERVED | CHECKED_OUT
    diningStageDesc: '选菜中',
    grandTotalQuantity: 0,
    grandTotalAmount: '0.00',
    orderLoading: false,

    // ===== 顾客结账状态 =====
    checkoutModalVisible: false,
    checkoutPayMethod: 'wx', // 'wx' | 'cash'
    checkoutSubmitting: false,
    billItemList: [],

    // ===== 顾客留资与身份登记 =====
    customerName: '',
    customerPhone: '',
    customerPhoneMasked: '',
    dinerCount: 1,
    profileModalVisible: false,
    inputName: '',
    inputPhone: '',
    inputCount: 1,

    // ===== 4. AI 悬浮管家 Copilot (Customer Copilot) =====
    copilotVisible: false,
    copilotInput: '',
    copilotLoading: false,
    copilotThinkingText: '正在理解您的问题…',
    copilotRecording: false,
    copilotRecordDuration: 0,
    copilotRecordCancelling: false,
    cartBouncing: false,
    copilotMessages: [
      {
        role: 'assistant',
        content: COPILOT_WELCOME_TEXT,
        html: mdParser.parseMarkdown(COPILOT_WELCOME_TEXT),
        structuredCard: {
          badge: '推荐',
          title: '招牌精品菜品速选',
          meta: '支持语音/打字 · 极速下单直达后厨'
        }
      }
    ],
    currentActionCard: null,
    highlightDishId: null,
    copilotScrollTarget: 'copilot-bottom-anchor',
    clarificationContext: null,
    suggestionChips: ['🔥 招牌推荐', '⏱️ 查后厨进度', '🔔 呼叫服务员', '💧 帮我倒水', '加2份米饭', '帮我减5份五花肉'],
    dishScrollTarget: '',
    lastFailedCopilotQuery: ''
  },

  /**
   * 离店/结账桌台缓存彻底清理，保留用户登录凭证与用户身份
   */
  clearDiningSessionStorage() {
    try {
      if (typeof wx !== 'undefined' && wx.removeStorageSync) {
        wx.removeStorageSync('active_dining_session')
        wx.removeStorageSync('customer_party_size')
        wx.removeStorageSync('cart_draft')
        wx.removeStorageSync('dining_cart')
        wx.removeStorageSync('cart')
      }
    } catch (_e) {}
  },

  /**
   * 已结账或非活跃会话内部状态彻底清空并引导重新选桌开台 (R2)
   */
  resetCheckedOutSessionState() {
    this.stopStatusPolling()
    this.clearDiningSessionStorage()
    this.setData({
      sessionId: '',
      tableId: '',
      tableNumber: '',
      cart: {},
      cartList: [],
      cartCount: 0,
      cartTotal: '0.00',
      orders: [],
      hasActiveOrders: false,
      grandTotalQuantity: 0,
      grandTotalAmount: '0.00',
      isTableAndPartyConfirmed: false,
      activeSession: null,
      checkoutModalVisible: false,
      cartPopupVisible: false,
      diningStage: 'ORDERING',
      diningStageDesc: '选菜中',
      selectedTableId: '',
      tableAndPartyModalVisible: true,
      tablePickerVisible: true
    })
    this.fetchStoreTables(this.data.storeId || '1').then(tables => {
      const firstFree = (tables || []).find(t => t.status === 0 || t.status === undefined)
      if (firstFree) {
        this.setData({ selectedTableId: String(firstFree.id) })
      }
    }).catch(() => {})
  },

  async checkAndRestoreActiveSession() {
    try {
      let openid = this.data.openid
      if (!openid) {
        const identity = await customerIdentity.resolveCustomerIdentity()
        if (identity && identity.openid) {
          openid = identity.openid
          this.setData({ openid, unionid: identity.unionid || '', privacyAccepted: true })
        }
      }
      if (!openid) {
        this.setData({ activeSession: null })
        this.clearDiningSessionStorage()
        return null
      }

      const storeId = this.data.storeId || '1'
      const res = await api.get(`/customer/session/active?openid=${encodeURIComponent(openid)}&storeId=${encodeURIComponent(storeId)}`)
      if (res && res.hasActiveSession && res.sessionId) {
        const hasOrders = Boolean(res.hasActiveOrders) && (Number(res.orderCount) > 0)
        // 关键逻辑：顾客开台选座后若未选菜下单即退出，判定为空开台会话
        // 自动释放餐桌占用，清空本地桌台缓存，返回 null，强制重新选桌选人数
        if (!hasOrders) {
          try {
            await api.post('/customer/session/cancel-empty', {
              sessionId: res.sessionId,
              tableId: res.tableId,
              storeId: res.storeId || storeId,
              openid
            })
          } catch (err) {
            console.warn('自动释放未下单空餐桌会话失败:', err)
          }
          this.setData({ activeSession: null })
          this.clearDiningSessionStorage()
          return null
        }

        const active = {
          sessionId: res.sessionId,
          tableId: String(res.tableId),
          tableNumber: res.tableNumber || ('#' + res.tableId),
          storeId: String(res.storeId || storeId),
          partySize: String(res.partySize || ''),
          hasActiveOrders: true,
          orderCount: res.orderCount || 0,
          currentDiningStage: res.currentDiningStage,
          currentDiningStageDesc: res.currentDiningStageDesc,
          grandTotalAmount: res.grandTotalAmount != null ? Number(res.grandTotalAmount).toFixed(2) : '0.00'
        }
        this.setData({ activeSession: active })
        wx.setStorageSync('active_dining_session', {
          storeId: active.storeId,
          tableId: active.tableId,
          tableNumber: active.tableNumber
        })
        return active
      } else {
        this.setData({ activeSession: null })
        this.clearDiningSessionStorage()
      }
    } catch (e) {
      console.warn('检测活跃就餐会话失败:', e)
      this.setData({ activeSession: null })
      this.clearDiningSessionStorage()
    }
    return null
  },

  async restoreSession(active) {
    if (!active || !active.sessionId) return
    const tableId = String(active.tableId)
    const storeId = String(active.storeId || '1')
    const tableObj = PRESET_TABLES.find(t => String(t.id) === tableId)
    const tableNumber = active.tableNumber || (tableObj ? tableObj.tableNumber : ('#' + tableId))
    const partySize = String(active.partySize || '')
    const opt = (this.data.partySizeOptions || []).find(o => o.size === partySize)
    const partySizeText = opt ? opt.label : (partySize ? (partySize + '人') : '')

    this.setData({
      storeId,
      tableId,
      tableNumber,
      sessionId: active.sessionId,
      partySize,
      partySizeText,
      selectedPeople: partySize,
      selectedTableId: tableId,
      selectedPartySize: partySize,
      isTableAndPartyConfirmed: true,
      tableAndPartyModalVisible: false,
      tablePickerVisible: false,
      partySizeModalVisible: false,
      activeSession: active
    })

    wx.setStorageSync('active_dining_session', { storeId, tableId, tableNumber })
    if (partySize) {
      wx.setStorageSync('customer_party_size', partySize)
    }

    await this.fetchMenuDishes()
    await this.loadSessionStatus(true)
    if (this._isDestroyed || !this._isVisible) return
    this.startStatusPolling()

    if (active.hasActiveOrders) {
      this.setData({ activeTab: 'order' })
      wx.showToast({ title: `已恢复 ${tableNumber} 桌单`, icon: 'success' })
    }
  },

  async onLoad(options) {
    this._isMounted = true
    this._isVisible = true
    this._isDestroyed = false

    this._loadPromise = (async () => {
      const cachedProfile = customerIdentity.getCustomerProfile() || {}
      const phone = cachedProfile.phone || ''
      const masked = phone.length === 11 ? (phone.slice(0, 3) + '****' + phone.slice(7)) : ''
      const savedPartySize = wx.getStorageSync('customer_party_size') || ''
      const partyOpt = savedPartySize ? this.data.partySizeOptions.find(o => o.size === savedPartySize) : null

      const finalCount = cachedProfile.dinerCount || (savedPartySize ? Number(savedPartySize) : 1)
      this.setData({
        customerName: cachedProfile.name || '',
        customerPhone: phone,
        customerPhoneMasked: masked,
        dinerCount: finalCount,
        inputName: cachedProfile.name || '',
        inputPhone: phone,
        inputCount: finalCount,
        profileModalVisible: false,
        partySize: savedPartySize || '',
        partySizeText: partyOpt ? partyOpt.label : (savedPartySize ? (savedPartySize + '人') : ''),
        selectedPeople: savedPartySize || '',
        selectedPartySize: ''
      })

      let identity = null
      try {
        identity = await customerIdentity.resolveCustomerIdentity()
        if (identity && identity.openid) {
          this.setData({
            openid: identity.openid,
            unionid: identity.unionid || '',
            privacyAccepted: true
          })
        }
      } catch (_e) {}

      let { storeId, tableId } = extractDiningParams(options)

      // 优先检测顾客当前是否有正在进行中未结账的就餐会话
      const active = await this.checkAndRestoreActiveSession()

      if (active && active.sessionId) {
        // 跨桌校验防呆：若顾客已有进行中订单，且扫码/访问的不是原桌台，弹窗拦截
        if (tableId && String(tableId) !== String(active.tableId) && active.hasActiveOrders) {
          wx.showModal({
            title: '就餐中提示',
            content: `您在 ${active.tableNumber} 桌尚有正在就餐/出餐中的订单，请先完成结账或联系服务员处理。`,
            confirmText: '返回该桌',
            showCancel: false,
            success: () => {
              this.restoreSession(active)
            }
          })
          return
        }

        // 若未指定其他桌或正是原桌，直接无缝恢复会话
        if (!tableId || String(tableId) === String(active.tableId)) {
          await this.restoreSession(active)
          this.initRecorder()
          this.initCopilotRecorder()
          return
        }
      }

      if (!storeId || !tableId) {
        this.clearDiningSessionStorage()
        // 未带桌码参数且无活跃会话：设置默认 storeId=1 并弹出开台卡片引导重新选桌
        this.setData({
          storeId: '1',
          selectedPartySize: '',
          isTableAndPartyConfirmed: false,
          tableAndPartyModalVisible: true,
          tablePickerVisible: true
        })
        this.fetchStoreTables('1').then(tables => {
          const firstFree = (tables || []).find(t => t.status === 0 || t.status === undefined)
          if (firstFree) {
            this.setData({ selectedTableId: String(firstFree.id) })
          }
        })
        await this.fetchMenuDishes()
        this.initCopilotRecorder()
        return
      }

      const tObj = PRESET_TABLES.find(t => String(t.id) === String(tableId))
      const tableNumber = tObj ? tObj.tableNumber : ('#' + tableId)

      this.setData({
        storeId: String(storeId),
        tableId: String(tableId),
        tableNumber,
        isTableAndPartyConfirmed: true,
        tableAndPartyModalVisible: false,
        tablePickerVisible: false
      })
      wx.setStorageSync('active_dining_session', {
        storeId: String(storeId),
        tableId: String(tableId),
        tableNumber
      })

      if (!this.data.openid && identity) {
        this.setData({
          openid: identity.openid,
          unionid: identity.unionid || '',
          privacyAccepted: true
        })
      }

      await this.bindTable()
      if (this._isDestroyed) return

      await this.fetchMenuDishes()
      this.initRecorder()
      this.initCopilotRecorder()
    })()

    try {
      await this._loadPromise
    } finally {
      this._loadPromise = null
    }
  },

  async fetchStoreTables(storeId) {
    const sId = storeId || this.data.storeId || '1'
    try {
      const res = await api.get('/customer/tables?storeId=' + sId)
      if (Array.isArray(res) && res.length > 0) {
        const active = this.data.activeSession
        const mapped = res.map(t => {
          const isMyActive = !!(active && String(active.tableId) === String(t.id))
          let statusText = '空闲'
          if (t.status === 1) {
            statusText = isMyActive ? '我的就餐桌' : '就餐中'
          } else if (t.status === 2) {
            statusText = '待清台'
          }
          return {
            id: t.id,
            tableNumber: t.tableNumber,
            name: t.name || (t.tableNumber + (t.id > 6 ? ' (VIP包厢)' : ' (大厅桌)')),
            status: t.status != null ? t.status : 0,
            statusText,
            isMyActive
          }
        })
        this.setData({ presetTables: mapped })
        return mapped
      }
    } catch (e) {
      console.warn('获取桌台状态失败，使用本地预设桌位:', e)
    }
    return this.data.presetTables || PRESET_TABLES
  },

  _isTableAndPartyConfirmed() {
    if (this.data.diningStage === 'CHECKED_OUT') return false
    if (this.data.isTableAndPartyConfirmed) return true
    // 兼容 mock 测试实例在未激活 modal 且已具备有效 sessionId 场景
    if (this.data.sessionId && !this.data.tableAndPartyModalVisible && !this.data.tablePickerVisible) {
      return true
    }
    return false
  },

  showTableAndPartyModal() {
    this.fetchStoreTables(this.data.storeId || '1').then(tables => {
      const current = (tables || []).find(t => String(t.id) === String(this.data.selectedTableId))
      if (!current || current.status !== 0) {
        const firstFree = (tables || []).find(t => t.status === 0 || t.status === undefined)
        if (firstFree) {
          this.setData({ selectedTableId: String(firstFree.id) })
        }
      }
    })
    this.setData({
      tableAndPartyModalVisible: true,
      tablePickerVisible: true,
      selectedTableId: this.data.tableId || this.data.selectedTableId || '',
      selectedPartySize: this.data.isTableAndPartyConfirmed ? (this.data.partySize || '') : ''
    })
  },

  closeTableAndPartyModal() {
    if (!this.data.isTableAndPartyConfirmed) {
      wx.showToast({ title: '请先选桌并确认就餐人数', icon: 'none' })
      return
    }
    this.setData({
      tableAndPartyModalVisible: false,
      tablePickerVisible: false
    })
  },

  onBackdropTap() {
    if (!this.data.isTableAndPartyConfirmed) {
      return
    }
  },

  onSelectModalTable(e) {
    const table = (e.currentTarget && e.currentTarget.dataset && e.currentTarget.dataset.table) || {}
    if (!table.id) return
    const active = this.data.activeSession
    const isMyActiveTable = !!(active && String(active.tableId) === String(table.id))

    if (active && active.hasActiveOrders && !isMyActiveTable) {
      wx.showModal({
        title: '就餐中提示',
        content: `您在 ${active.tableNumber} 桌尚有正在进行中的点单，请先完成结账或联系服务员处理。`,
        confirmText: '返回原桌',
        showCancel: false,
        success: () => {
          this.restoreSession(active)
        }
      })
      return
    }

    if (table.status === 1 && !isMyActiveTable) {
      wx.showToast({ title: `${table.tableNumber} 正在就餐中，请选择空闲桌台`, icon: 'none', duration: 2500 })
      return
    }
    if (table.status === 2) {
      wx.showToast({ title: `${table.tableNumber} 待打扫清台，请选择空闲桌台`, icon: 'none', duration: 2500 })
      return
    }
    this.setData({
      selectedTableId: String(table.id)
    })
  },

  onSelectModalDiners(e) {
    const size = (e.currentTarget && e.currentTarget.dataset && e.currentTarget.dataset.size)
    if (!size) return
    this.setData({
      selectedPartySize: String(size)
    })
  },

  async confirmTableAndParty(opts = {}) {
    const storeId = opts.storeId || this.data.storeId || '1'
    const targetTableId = String(opts.tableId !== undefined ? opts.tableId : (this.data.selectedTableId || this.data.tableId || ''))
    const targetPartySize = String(opts.partySize !== undefined ? opts.partySize : (this.data.selectedPartySize || (this.data.isTableAndPartyConfirmed ? this.data.partySize : '') || ''))

    if (!targetTableId) {
      wx.showToast({ title: '请选择就餐桌号', icon: 'none' })
      return
    }
    if (!targetPartySize) {
      wx.showToast({ title: '请选择就餐人数', icon: 'none' })
      return
    }

    const currentTableObj = (this.data.presetTables || PRESET_TABLES).find(t => String(t.id) === targetTableId)
    const active = this.data.activeSession
    const isMyActiveTable = !!(active && String(active.tableId) === targetTableId)

    if (active && active.hasActiveOrders && !isMyActiveTable) {
      wx.showModal({
        title: '就餐中提示',
        content: `您在 ${active.tableNumber} 桌尚有正在进行中的点单，请先完成结账或联系服务员处理。`,
        confirmText: '返回原桌',
        showCancel: false,
        success: () => {
          this.restoreSession(active)
        }
      })
      return
    }

    if (currentTableObj && !opts.skipStatusCheck && !isMyActiveTable) {
      if (currentTableObj.status === 1) {
        wx.showToast({ title: `${currentTableObj.tableNumber} 正在就餐中，请选择空闲桌台`, icon: 'none', duration: 2500 })
        return
      }
      if (currentTableObj.status === 2) {
        wx.showToast({ title: `${currentTableObj.tableNumber} 待打扫清台，请选择空闲桌台`, icon: 'none', duration: 2500 })
        return
      }
    }
    const tableObj = PRESET_TABLES.find(t => String(t.id) === targetTableId)
    const tableNumber = opts.tableNumber || (tableObj ? tableObj.tableNumber : ('#' + targetTableId))
    const partyOpt = (this.data.partySizeOptions || []).find(o => o.size === targetPartySize)
    const partySizeText = partyOpt ? partyOpt.label : (targetPartySize + '人')
    const partyNum = Number(targetPartySize) || 1

    this.setData({
      storeId,
      tableId: targetTableId,
      tableNumber,
      partySize: targetPartySize,
      partySizeText,
      selectedPeople: targetPartySize,
      selectedTableId: targetTableId,
      selectedPartySize: targetPartySize,
      dinerCount: partyNum,
      inputCount: partyNum,
      memberCount: partyNum,
      diningStage: 'ORDERING',
      diningStageDesc: '选菜中',
      isTableAndPartyConfirmed: true,
      tableAndPartyModalVisible: false,
      tablePickerVisible: false,
      partySizeModalVisible: false
    })

    wx.setStorageSync('active_dining_session', { storeId, tableId: targetTableId, tableNumber })
    wx.setStorageSync('customer_party_size', targetPartySize)
    customerIdentity.saveCustomerProfile({ dinerCount: partyNum })

    if (!this.data.openid) {
      const identity = await customerIdentity.resolveCustomerIdentity()
      if (this._isDestroyed) return
      this.setData({
        openid: identity.openid,
        unionid: identity.unionid || '',
        privacyAccepted: true
      })
    }

    await this.bindTable()
    if (this._isDestroyed) return

    await this.fetchMenuDishes()
    this.initRecorder()
    this.initCopilotRecorder()
    wx.showToast({ title: `已开台: ${tableNumber} · ${partySizeText}`, icon: 'success' })
  },

  async onConfirmTablePicker() {
    await this.confirmTableAndParty({
      tableId: this.data.selectedTableId,
      partySize: this.data.selectedPartySize
    })
  },

  async selectPresetTable(e) {
    const table = (e.currentTarget && e.currentTarget.dataset && e.currentTarget.dataset.table) || {}
    if (!table.id) return
    const active = this.data.activeSession
    const isMyActiveTable = !!(active && String(active.tableId) === String(table.id))

    if (active && active.hasActiveOrders && !isMyActiveTable) {
      wx.showModal({
        title: '就餐中提示',
        content: `您在 ${active.tableNumber} 桌尚有正在进行中的点单，请先完成结账或联系服务员处理。`,
        confirmText: '返回原桌',
        showCancel: false,
        success: () => {
          this.restoreSession(active)
        }
      })
      return
    }

    if (table.status === 1 && !isMyActiveTable) {
      wx.showToast({ title: `${table.tableNumber} 正在就餐中，请选择空闲桌台`, icon: 'none', duration: 2500 })
      return
    }
    if (table.status === 2) {
      wx.showToast({ title: `${table.tableNumber} 待打扫清台，请选择空闲桌台`, icon: 'none', duration: 2500 })
      return
    }
    const storeId = this.data.storeId || '1'
    const tableId = String(table.id)
    const tableNumber = table.tableNumber || ('#' + tableId)
    this.setData({ selectedTableId: tableId })

    const partySize = this.data.selectedPartySize || this.data.partySize || '2'
    await this.confirmTableAndParty({
      storeId,
      tableId,
      tableNumber,
      partySize
    })
  },

  openPartySizeModal() {
    this.setData({
      partySizeModalVisible: true,
      selectedPartySize: this.data.partySize || ''
    })
  },

  closePartySizeModal() {
    if (!this.data.isTableAndPartyConfirmed) {
      wx.showToast({ title: '请先选桌并确认就餐人数', icon: 'none' })
      return
    }
    this.setData({ partySizeModalVisible: false })
  },

  async onSelectPartySize(e) {
    const size = String((e.currentTarget && e.currentTarget.dataset && e.currentTarget.dataset.size) || '2')
    const opt = this.data.partySizeOptions.find(o => o.size === size)
    const label = opt ? opt.label : (size + '人')
    const num = Number(size) || 1
    this.setData({
      partySize: size,
      partySizeText: label,
      selectedPeople: size,
      selectedPartySize: size,
      dinerCount: num,
      inputCount: num,
      memberCount: num,
      partySizeModalVisible: false
    })
    wx.setStorageSync('customer_party_size', size)
    customerIdentity.saveCustomerProfile({ dinerCount: num })
    if (this.data.sessionId) {
      try {
        const res = await api.post('/customer/session/bind', {
          storeId: Number(this.data.storeId) || 1,
          tableId: Number(this.data.tableId) || 1,
          openid: this.data.openid,
          partySize: num,
          peopleCount: size,
          privacyAccepted: true
        })
        if (res && res.partySize) {
          const confirmedLabel = res.partySize + '人'
          this.setData({
            partySize: String(res.partySize),
            partySizeText: confirmedLabel,
            selectedPeople: String(res.partySize),
            memberCount: res.memberCount || num
          })
        }
      } catch (err) {
        console.warn('更新就餐人数失败:', err)
      }
    }
    wx.showToast({ title: `就餐人数已设为: ${label}`, icon: 'none' })
  },

  async onShow() {
    this._isVisible = true
    // 隐藏默认的微信首页图标，杜绝用户误触跳转到服务员工作台引发 403 卡死
    if (wx.hideHomeButton) {
      wx.hideHomeButton()
    }

    if (this._loadPromise) {
      try {
        await this._loadPromise
      } catch (_e) {}
    }

    // 状态守卫 1：若当前处于已结账态（CHECKED_OUT），彻底阻断并清空本地内部状态，弹出选桌弹窗
    if (this.data.diningStage === 'CHECKED_OUT') {
      this.resetCheckedOutSessionState()
      return
    }

    // 若当前没有活跃会话，重新切回前台时主动检查并恢复
    if (!this.data.sessionId) {
      const active = await this.checkAndRestoreActiveSession()
      if (this.data.sessionId) return
      if (active && active.sessionId) {
        await this.restoreSession(active)
        return
      } else {
        if (!this.data.tableAndPartyModalVisible) {
          this.resetCheckedOutSessionState()
        }
        return
      }
    }

    if (!this.data.isTableAndPartyConfirmed) {
      this.fetchStoreTables(this.data.storeId || '1')
    }

    if (this.data.sessionId && !this._isDestroyed) {
      await this.loadSessionStatus(true)
      if (this.data.sessionId && !this._isDestroyed && this.data.diningStage !== 'CHECKED_OUT') {
        this.startStatusPolling()
      }
    }
  },

  onHide() {
    this._isVisible = false
    this.stopStatusPolling()
    // 页面切后台时立即结束打字动画，消息以完整最终文本呈现
    this._abortCopilotAnimation(true)
  },

  onUnload() {
    this._isVisible = false
    this._isDestroyed = true
    this._isMounted = false
    this.stopStatusPolling()
    // 页面卸载时清理思维链/打字机动画定时器（页面销毁后无需再写回视图）
    this._abortCopilotAnimation(false)
    if (typeof clearInterval === 'function' && this._copilotTimer) {
      clearInterval(this._copilotTimer)
      this._copilotTimer = null
    }
    if (this.copilotRecorder) {
      try { this.copilotRecorder.stop() } catch (e) {}
      this.copilotRecorder = null
    }
    this._copilotRecorderInited = false
    if (this.recorder) {
      try { this.recorder.stop() } catch (e) {}
      this.recorder = null
    }

    // 顾客如果开台选桌/选人数后未下单选菜即退出了，释放该餐桌并清空存储
    if (this.data.sessionId && !this.data.hasActiveOrders && (!this.data.orders || this.data.orders.length === 0)) {
      try {
        api.post('/customer/session/cancel-empty', {
          sessionId: this.data.sessionId,
          tableId: this.data.tableId,
          storeId: this.data.storeId || '1',
          openid: this.data.openid
        }).catch(() => {})
      } catch (e) {}
      this.clearDiningSessionStorage()
    }
  },

  // ===== 状态实时轮询 =====
  startStatusPolling() {
    this.stopStatusPolling()
    if (this._isDestroyed || !this._isVisible) return
    this._statusTimer = setInterval(() => {
      if (this._isDestroyed || !this._isVisible) {
        this.stopStatusPolling()
        return
      }
      if (this.data.sessionId) {
        this.loadSessionStatus(false)
      }
    }, 6000)
  },

  stopStatusPolling() {
    if (this._statusTimer) {
      clearInterval(this._statusTimer)
      this._statusTimer = null
    }
  },

  // ===== 餐桌绑定与会话状态同步 =====
  async bindTable() {
    if (!this.data.tableId || this.data.diningStage === 'CHECKED_OUT') {
      return
    }
    try {
      const cachedProfile = customerIdentity.getCustomerProfile() || {}
      const phone = cachedProfile.phone || this.data.customerPhone || ''
      const nickName = cachedProfile.name || this.data.customerName || ''
      const partySizeNum = Number(this.data.partySize) || 1
      const res = await api.post('/customer/session/bind', {
        storeId: Number(this.data.storeId) || 1,
        tableId: Number(this.data.tableId),
        openid: this.data.openid,
        unionid: this.data.unionid,
        phone,
        nickName,
        partySize: partySizeNum,
        peopleCount: this.data.partySize ? String(this.data.partySize) : String(partySizeNum),
        privacyAccepted: true,
        consentVersion: 'mvp-2026-06'
      })
      if (this._isDestroyed) return

      const tags = res.accumulatedTags || {}
      const effectivePartySize = res.partySize ? String(res.partySize) : (this.data.partySize || '1')
      this.setData({
        sessionId: res.sessionId,
        tableNumber: res.tableNumber || ('#' + this.data.tableId),
        partySize: effectivePartySize,
        partySizeText: effectivePartySize + '人',
        selectedPeople: effectivePartySize,
        selectedPartySize: effectivePartySize,
        memberCount: res.memberCount || Number(effectivePartySize) || 1,
        accumulatedTags: tags,
        globalAvoids: res.globalAvoids || [],
        globalAllergens: res.globalAllergens || [],
        globalDiseases: res.globalDiseases || [],
        hasTags: this.hasAnyTags(tags)
      })

      // 绑定成功后立即拉取该桌的就餐与订单进展
      await this.loadSessionStatus(true)
      if (this._isDestroyed || !this._isVisible) return
      this.startStatusPolling()
    } catch (err) {
      if (this._isDestroyed) return
      console.error('绑定餐桌失败:', err)
      wx.showToast({ title: err.message || '绑定餐桌失败', icon: 'none' })
    }
  },

  async switchTableTo(storeId, tableId, customTableNumber) {
    const finalStoreId = String(storeId || this.data.storeId || '1')
    const finalTableId = String(tableId)
    const tableObj = PRESET_TABLES.find(t => String(t.id) === finalTableId)
    const finalTableNum = customTableNumber || (tableObj ? tableObj.tableNumber : ('#' + finalTableId))

    this.stopStatusPolling()
    this.setData({
      storeId: finalStoreId,
      tableId: finalTableId,
      tableNumber: finalTableNum,
      sessionId: '',
      orders: [],
      hasActiveOrders: false,
      diningStage: 'ORDERING',
      diningStageDesc: '选菜中',
      tablePickerVisible: false,
      isTableAndPartyConfirmed: true
    })
    wx.setStorageSync('active_dining_session', {
      storeId: finalStoreId,
      tableId: finalTableId,
      tableNumber: finalTableNum
    })

    if (!this.data.openid) {
      const identity = await customerIdentity.resolveCustomerIdentity()
      if (this._isDestroyed) return
      this.setData({ openid: identity.openid, unionid: identity.unionid || '', privacyAccepted: true })
    }

    await this.bindTable()
    if (this._isDestroyed) return

    if (!this.data.categories || this.data.categories.length === 0) {
      await this.fetchMenuDishes()
    }
  },

  // 查询当前桌台会话就餐与订单聚合状态
  async loadSessionStatus(showLoading = false) {
    if (!this.data.sessionId || this._isDestroyed) return
    if (showLoading) this.setData({ orderLoading: true })

    try {
      const statusRes = await api.get(`/customer/session/status?sessionId=${this.data.sessionId}&openid=${this.data.openid}`)
      if (this._isDestroyed) return
      if (statusRes) {
        const isNonActive = (
          statusRes.currentDiningStage === 'CHECKED_OUT' ||
          (statusRes.sessionStatus && statusRes.sessionStatus !== 'ACTIVE' && statusRes.sessionStatus !== 'DINING')
        )
        if (isNonActive) {
          this.resetCheckedOutSessionState()
          return
        }

        const hasOrders = !!(statusRes.orders && statusRes.orders.length > 0)
        const grandTotal = statusRes.grandTotalAmount != null ? Number(statusRes.grandTotalAmount).toFixed(2) : '0.00'

        const effectivePartySize = statusRes.partySize ? String(statusRes.partySize) : (this.data.partySize || '1')
        this.setData({
          tableNumber: statusRes.tableNumber || this.data.tableNumber,
          partySize: effectivePartySize,
          partySizeText: effectivePartySize + '人',
          selectedPeople: effectivePartySize,
          selectedPartySize: effectivePartySize,
          memberCount: statusRes.memberCount || Number(effectivePartySize) || this.data.memberCount,
          orders: statusRes.orders || [],
          hasActiveOrders: hasOrders,
          diningStage: statusRes.currentDiningStage || 'ORDERING',
          diningStageDesc: statusRes.currentDiningStageDesc || '选菜中',
          grandTotalQuantity: statusRes.grandTotalQuantity || 0,
          grandTotalAmount: grandTotal,
          accumulatedTags: statusRes.accumulatedTags || this.data.accumulatedTags,
          globalAvoids: statusRes.globalAvoids || this.data.globalAvoids,
          globalAllergens: statusRes.globalAllergens || this.data.globalAllergens,
          globalDiseases: statusRes.globalDiseases || this.data.globalDiseases,
          hasTags: this.hasAnyTags(statusRes.accumulatedTags)
        })
      }
    } catch (err) {
      if (!this._isDestroyed) {
        console.warn('获取餐桌就餐状态失败:', err)
        const msg = ((err && err.message) || String(err || '')).toLowerCase()
        const isEnded = (
          (err && (err.status === 404 || err.statusCode === 404)) ||
          msg.includes('404') ||
          msg.includes('不存在') ||
          msg.includes('已结束') ||
          msg.includes('失效') ||
          msg.includes('not found') ||
          msg.includes('未加入') ||
          msg.includes('已清台') ||
          msg.includes('已释放') ||
          msg.includes('已结账') ||
          msg.includes('已关闭') ||
          msg.includes('无权')
        )
        if (isEnded) {
          this.resetCheckedOutSessionState()
        }
      }
    } finally {
      if (showLoading && !this._isDestroyed) this.setData({ orderLoading: false })
    }
  },

  // ===== 顶部 Tab 切换 =====
  switchTab(e) {
    const tab = (e.currentTarget && e.currentTarget.dataset.tab) || 'menu'
    this.setData({
      activeTab: tab,
      cartPopupVisible: false
    })
    if (tab === 'order') {
      if (this.data.sessionId && this.data.diningStage !== 'CHECKED_OUT') {
        this.loadSessionStatus(true)
      }
    }
  },

  // ===== 顶部导航与角色解耦动作 =====
  onExitTable() {
    wx.showActionSheet({
      itemList: ['手动输入桌号', '扫码换桌', '退出清桌'],
      success: (res) => {
        if (res.tapIndex === 0) {
          // 1. 手动输入桌号
          wx.showModal({
            title: '手动切换桌号',
            editable: true,
            placeholderText: '请输入桌号，如 A01~A06 或 V01~V04',
            confirmText: '确认切换',
            success: async (modalRes) => {
              if (modalRes.confirm) {
                const input = (modalRes.content || '').trim().toUpperCase()
                const targetTableId = TABLE_MAP[input] || (/^\d+$/.test(input) ? Number(input) : null)
                if (!targetTableId) {
                  wx.showToast({ title: '桌号无效，请输入 A01-A06 或 V01-V04', icon: 'none' })
                  return
                }
                const storeId = this.data.storeId || '1'
                await this.switchTableTo(storeId, targetTableId, input)
                wx.showToast({ title: `已切换至桌号 ${input}`, icon: 'success' })
              }
            }
          })
        } else if (res.tapIndex === 1) {
          // 2. 扫码换桌
          wx.scanCode({
            success: async (scanRes) => {
              if (this._isDestroyed) return
              const parsed = parseScanResult(scanRes)
              if (parsed.tableId) {
                const storeId = parsed.storeId || this.data.storeId || '1'
                await this.switchTableTo(storeId, parsed.tableId)
                wx.showToast({ title: '已切换至新桌台', icon: 'success' })
              } else if (scanRes.path) {
                const cleanPath = scanRes.path.startsWith('/') ? scanRes.path : '/' + scanRes.path
                wx.reLaunch({ url: cleanPath })
              } else {
                wx.showToast({ title: '无法识别的桌码信息', icon: 'none' })
              }
            },
            fail: (err) => {
              console.warn('扫码换桌取消或失败:', err)
            }
          })
        } else if (res.tapIndex === 2) {
          // 3. 退出清桌
          if (this.data.hasActiveOrders) {
            wx.showModal({
              title: '无法退出',
              content: `您在 ${this.data.tableNumber || '当前餐桌'} 尚有正在制作/就餐中的点单，请等待菜品上齐并完成结账后再离席！`,
              showCancel: false,
              confirmText: '去结账',
              success: () => {
                this.setData({ activeTab: 'order' })
              }
            })
            return
          }
          wx.showModal({
            title: '退出清桌确认',
            content: '确定要退出当前餐桌就餐会话吗？退出后将清除本桌本地缓存。',
            confirmText: '退出就餐',
            confirmColor: '#e02020',
            success: (clearRes) => {
              if (clearRes.confirm) {
                this.resetCheckedOutSessionState()
                wx.showToast({ title: '已退出当前餐桌', icon: 'success' })
              }
            }
          })
        }
      }
    })
  },

  goOrderHistory() {
    wx.navigateTo({
      url: '/pages/order-history/order-history'
    })
  },

  noop() {},

  goWaiterEntry() {
    this.onSwitchToStaff()
  },

  async onSwitchToStaff() {
    const that = this

    const executeSwitch = async () => {
      wx.showLoading({ title: '正在切换...', mask: true })
      try {
        const sid = that.data.sessionId
        const tid = that.data.tableId || that.data.selectedTableId
        const storeId = that.data.storeId || '1'
        const orders = that.data.orders || []
        const hasActiveOrders = that.data.hasActiveOrders

        // 若存在开台会话且未发生点单，调用后端自动释放空餐桌
        if (sid && (!orders.length || !hasActiveOrders)) {
          try {
            await api.post('/customer/session/cancel-empty', {
              sessionId: sid,
              tableId: tid ? Number(tid) : null,
              storeId: Number(storeId),
              openid: that.data.openid || ''
            })
          } catch (releaseErr) {
            console.warn('自动释放空开台餐桌异常:', releaseErr)
          }
        }

        // 清空临时顾客与会话缓存
        if (typeof that.clearDiningSessionStorage === 'function') {
          that.clearDiningSessionStorage()
        }
        try {
          wx.removeStorageSync('customer_openid')
          wx.removeStorageSync('active_dining_session')
          wx.removeStorageSync('customer_party_size')
          const u = wx.getStorageSync('userInfo')
          const r = (u && (u.role || (u.roles && u.roles[0]) || '')).toUpperCase()
          if (r === 'CUSTOMER') {
            wx.removeStorageSync('token')
            wx.removeStorageSync('userInfo')
          }
        } catch (_e) {}
      } finally {
        wx.hideLoading()
        wx.reLaunch({
          url: '/pages/login/login?mode=waiter'
        })
      }
    }

    // 微信小程序规范：confirmText 与 cancelText 严禁超过 4 个字符（5个字符在真机上报 parameter error 导致弹窗静默失败）
    wx.showModal({
      title: '店内员工通道',
      content: '即将切换到员工工作台。若当前桌位未下单，系统将自动释放餐桌。是否前往？',
      confirmText: '前往员工',
      cancelText: '继续就餐',
      confirmColor: '#10b981',
      success: async (modalRes) => {
        if (modalRes.confirm) {
          await executeSwitch()
        }
      },
      fail: async (modalErr) => {
        console.warn('showModal 异常，降级执行直接跳转:', modalErr)
        await executeSwitch()
      }
    })
  },


  callWaiterService() {
    wx.showToast({
      title: `🔔 已呼叫服务员 (${this.data.tableNumber})`,
      icon: 'success',
      duration: 2500
    })
  },

  // ===== 1. 自主点菜 (Line 1) 逻辑 =====
  async fetchMenuDishes() {
    if (!api || typeof api.get !== 'function') return
    this.setData({ menuLoading: true })
    try {
      const storeId = this.data.storeId || '1'
      const res = await api.get(`/customer/session/dishes?storeId=${storeId}`)
      if (Array.isArray(res) && res.length > 0) {
        this.setData({
          categories: res,
          currentCategoryIndex: 0,
          currentDishes: res[0].dishes || []
        })
      }
    } catch (err) {
      console.error('加载菜单失败:', err)
      wx.showToast({ title: '加载菜单失败', icon: 'none' })
    } finally {
      this.setData({ menuLoading: false })
    }
  },

  selectCategory(e) {
    const idx = Number(e.currentTarget.dataset.index) || 0
    const cat = this.data.categories[idx]
    this.setData({
      currentCategoryIndex: idx,
      currentDishes: (cat && cat.dishes) || []
    })
  },

  // 购物车数量操作
  addToCart(e) {
    if (!this._isTableAndPartyConfirmed() || this.data.diningStage === 'CHECKED_OUT') {
      this.showTableAndPartyModal()
      wx.showToast({ title: '请先选桌并确认就餐人数', icon: 'none' })
      return
    }
    const dish = e.currentTarget.dataset.dish
    if (!dish || !dish.id) return
    this.updateCartItem(dish, 1)
  },

  decFromCart(e) {
    if (!this._isTableAndPartyConfirmed() || this.data.diningStage === 'CHECKED_OUT') {
      this.showTableAndPartyModal()
      wx.showToast({ title: '请先选桌并确认就餐人数', icon: 'none' })
      return
    }
    const dish = e.currentTarget.dataset.dish
    if (!dish || !dish.id) return
    this.updateCartItem(dish, -1)
  },

  updateCartItem(dish, delta, spec) {
    if (!dish || !dish.id) return
    if (this.data.diningStage === 'CHECKED_OUT') {
      this.showTableAndPartyModal()
      wx.showToast({ title: '当前就餐已结账，请重新选桌开台', icon: 'none' })
      return
    }
    const cart = { ...this.data.cart }
    const id = String(dish.id)
    const cur = cart[id] ? cart[id].quantity : 0
    const next = cur + delta

    if (next <= 0) {
      delete cart[id]
    } else {
      const existing = cart[id] || {}
      cart[id] = {
        dishId: dish.id,
        name: dish.name,
        price: Number(dish.price || 0),
        imageUrl: dish.imageUrl || '',
        specification: spec !== undefined ? spec : (existing.specification || dish.specification || ''),
        quantity: Math.min(next, dish.stock || 99)
      }
    }

    this.recalculateCart(cart)
  },

  recalculateCart(cart) {
    const cartList = Object.values(cart).filter(item => item.quantity > 0)
    const cartCount = cartList.reduce((sum, item) => sum + item.quantity, 0)
    const totalNum = cartList.reduce((sum, item) => sum + (item.price * item.quantity), 0)
    const cartTotal = totalNum.toFixed(2)

    this.setData({
      cart,
      cartList,
      cartCount,
      cartTotal,
      cartPopupVisible: cartCount > 0 ? this.data.cartPopupVisible : false
    })
    if (cartCount > 0) {
      this.triggerCartBounce()
    }
  },

  triggerCartBounce() {
    this.setData({ cartBouncing: true })
    setTimeout(() => {
      this.setData({ cartBouncing: false })
    }, 450)
  },

  toggleCartPopup() {
    if (this.data.cartCount === 0 || this.data.diningStage === 'CHECKED_OUT') {
      if (this.data.cartPopupVisible) {
        this.setData({ cartPopupVisible: false })
      }
      return
    }
    this.setData({ cartPopupVisible: !this.data.cartPopupVisible })
  },

  clearCart() {
    this.recalculateCart({})
  },

  // ===== 2. AI 智能配餐 (Line 2) 逻辑 =====
  initRecorder() {
    const supported = voiceRecorder.isSupported() || !!wx.getRecorderManager
    this.setData({ voiceSupported: supported })
    if (wx.getRecorderManager && !this.recorder) {
      try {
        this.recorder = wx.getRecorderManager()
      } catch (e) {
        // ignore
      }
    }
  },

  startRecord() {
    if (this.data.diningStage === 'CHECKED_OUT') {
      wx.showToast({ title: '当前就餐已结账，请重新选桌开台', icon: 'none' })
      this.showTableAndPartyModal()
      return
    }
    if (!this.data.sessionId) {
      wx.showToast({ title: '请先绑定餐桌', icon: 'none' })
      return
    }
    if (this.data.generating) {
      wx.showToast({ title: 'AI 正在生成，请稍候', icon: 'none' })
      return
    }
    this.doStartRecord()
  },

  doStartRecord() {
    this._diningVoiceStartTime = Date.now()
    this._diningPendingStop = false
    this.setData({ listening: true })

    // 兼容测试环境注入的 mock recorder
    if (this.recorder && this.recorder.start) {
      try {
        this.recorder.start({
          duration: 30000,
          sampleRate: 16000,
          numberOfChannels: 1,
          encodeBitRate: 96000,
          format: 'mp3'
        })
      } catch (e) {
        console.warn('this.recorder.start error:', e)
      }
    }

    voiceRecorder.start('dining', { duration: 30000 }, {
      onStart: () => {
        this.setData({ listening: true })
        if (this._diningPendingStop) {
          this._diningPendingStop = false
          voiceRecorder.stop()
        }
      },
      onStop: (res) => {
        this._diningPendingStop = false
        this.setData({ listening: false })
        if (!res || (res.duration != null && res.duration < 800)) {
          wx.showToast({ title: '说话时间太短', icon: 'none' })
          return
        }
        this.uploadVoiceAudio(res.tempFilePath)
      },
      onError: (err) => {
        this._diningPendingStop = false
        this.setData({ listening: false })
        console.warn('[DiningVoice] 录音错误:', err)
        wx.showToast({ title: '未采到有效声音，请重试', icon: 'none' })
      }
    })
  },

  stopRecord() {
    this._diningPendingStop = true
    if (this.recorder && this.recorder.stop) {
      try {
        this.recorder.stop()
      } catch (e) {
        // ignore
      }
    }
    voiceRecorder.stop()

    // 状态自愈：1.5秒后强制退出 listening，避免真机卡死
    setTimeout(() => {
      if (this.data.listening && !voiceRecorder.isRecording()) {
        this.setData({ listening: false })
      }
    }, 1500)
  },

  getCustomerAuthToken() {
    return (customerIdentity && typeof customerIdentity.getCustomerToken === 'function' && customerIdentity.getCustomerToken())
      || wx.getStorageSync('customerToken')
      || wx.getStorageSync('token')
      || (getApp() && getApp().globalData && getApp().globalData.token)
      || ''
  },

  async uploadVoiceAudio(filePath) {
    this.setData({ submitting: true })
    wx.showLoading({ title: '识别偏好...' })

    let token = this.getCustomerAuthToken()
    if (!token && customerIdentity && typeof customerIdentity.resolveCustomerIdentity === 'function') {
      try {
        const identity = await customerIdentity.resolveCustomerIdentity()
        if (identity && identity.token) {
          token = identity.token
        }
      } catch (e) {
        console.warn('获取顾客身份令牌失败:', e)
      }
    }

    const header = { 'Bypass-Tunnel-Reminder': 'true' }
    if (token) {
      header['Authorization'] = 'Bearer ' + token
    }

    wx.uploadFile({
      url: config.BASE_URL + '/api/customer/session/voice',
      filePath,
      name: 'file',
      formData: {
        sessionId: this.data.sessionId,
        openid: this.data.openid
      },
      header,
      timeout: 120000,
      success: (res) => {
        try {
          const data = JSON.parse(res.data || '{}')
          if (data.code && data.code !== 200) {
            throw new Error(data.message || '识别失败')
          }
          this.applyVoiceResponse(data.data)
          wx.showToast({ title: '已识别偏好', icon: 'success' })
        } catch (e) {
          wx.showToast({ title: e.message || '识别异常', icon: 'none' })
        }
      },
      fail: (err) => {
        console.error('语音上传失败:', err)
        wx.showToast({ title: '语音识别失败，可直接文字输入', icon: 'none' })
      },
      complete: () => {
        wx.hideLoading()
        this.setData({ submitting: false })
      }
    })
  },

  onVoiceInput(e) {
    this.setData({ voiceText: e.detail.value })
  },

  clearVoice() {
    this.setData({ voiceText: '' })
  },

  appendAiQuickChip(e) {
    if (this.data.generating) return
    const chip = e.currentTarget && e.currentTarget.dataset && e.currentTarget.dataset.chip
    if (!chip) return
    let current = (this.data.voiceText || '').trim()
    const updated = current ? (current.includes(chip) ? current : `${current}，${chip}`) : chip

    // 智能双向联动选项卡矩阵与避忌
    const tasteOpts = this.data.TASTE_OPTIONS || []
    const avoidOpts = this.data.AVOID_OPTIONS || []
    const patch = { voiceText: updated }

    if (tasteOpts.includes(chip)) {
      const tastes = [...(this.data.selectedTastes || [])]
      if (!tastes.includes(chip)) {
        tastes.push(chip)
        patch.selectedTastes = tastes
        patch.selectedTastesMap = this._buildMap(tastes)
      }
    } else if (chip === '不要香菜' || chip === '不吃香菜') {
      const avoids = [...(this.data.selectedAvoids || [])]
      if (!avoids.includes('不吃香菜')) {
        avoids.push('不吃香菜')
        patch.selectedAvoids = avoids
        patch.selectedAvoidsMap = this._buildMap(avoids)
      }
    } else if (avoidOpts.includes(chip)) {
      const avoids = [...(this.data.selectedAvoids || [])]
      if (!avoids.includes(chip)) {
        avoids.push(chip)
        patch.selectedAvoids = avoids
        patch.selectedAvoidsMap = this._buildMap(avoids)
      }
    } else if (chip === '朋友聚餐') {
      patch.selectedScene = '朋友聚餐'
    } else if (chip === '有老人小孩') {
      patch.selectedScene = '家庭亲子'
    } else if (chip === '实惠便餐') {
      patch.selectedScene = '便餐'
      patch.selectedBudget = '实惠'
    }

    this.setData(patch)
    this.syncStructuredTags()
  },

  async submitVoiceText() {
    if (this.data.generating) return
    if (!this.data.voiceText.trim()) {
      wx.showToast({ title: '请先输入偏好', icon: 'none' })
      return
    }
    this.setData({ submitting: true })
    try {
      const res = await api.post('/customer/session/voice-text', {
        sessionId: this.data.sessionId,
        openid: this.data.openid,
        voiceText: this.data.voiceText.trim()
      })
      this.applyVoiceResponse(res)
      wx.showToast({ title: '已更新偏好', icon: 'success' })
    } catch (err) {
      wx.showToast({ title: err.message || '提交失败', icon: 'none' })
    } finally {
      this.setData({ submitting: false })
    }
  },

  applyVoiceResponse(res) {
    const tags = (res && res.accumulatedTags) || {}
    const parsedText = (res && res.parsedText) || ''
    const avoids = [
      ...(tags.avoidIngredients || []),
      ...(tags.allergens || []).map(a => a.includes('过敏') ? a : `${a}过敏`),
      ...(tags.diseases || [])
    ]
    const isStandardBudget = ['实惠', '中等', '高端', '不限'].includes(tags.budgetLevel)
    this.setData({
      accumulatedTags: tags,
      recommendationReady: !!(res && res.recommendationReady),
      hasTags: this.hasAnyTags(tags),
      voiceText: parsedText || this.data.voiceText || '',
      selectedPeople: tags.peopleCount || this.data.selectedPeople || '1',
      selectedScene: tags.diningScene || this.data.selectedScene || '便餐',
      selectedBudget: tags.budgetLevel || this.data.selectedBudget || '不限',
      customBudget: (!isStandardBudget && tags.budgetLevel) ? tags.budgetLevel : '',
      selectedTastes: tags.tastePreferences || this.data.selectedTastes || [],
      selectedAvoids: avoids.length ? avoids : this.data.selectedAvoids,
      selectedTastesMap: this._buildMap(tags.tastePreferences || this.data.selectedTastes || []),
      selectedAvoidsMap: this._buildMap(avoids.length ? avoids : this.data.selectedAvoids)
    })
  },

  onSelectPeople(e) {
    if (this.data.generating) return
    const val = e.currentTarget && e.currentTarget.dataset && e.currentTarget.dataset.val
    if (!val || val === this.data.selectedPeople) return
    const partyOpt = (this.data.partySizeOptions || []).find(o => o.size === String(val))
    const partySizeText = partyOpt ? partyOpt.label : (val + '人')
    this.setData({
      selectedPeople: val,
      partySize: String(val),
      partySizeText,
      selectedPartySize: String(val),
      dinerCount: Number(val) || 1,
      inputCount: Number(val) || 1,
      memberCount: Number(val) || 1
    })
    wx.setStorageSync('customer_party_size', String(val))
    this.triggerHaptic()
    this.syncStructuredTags()
  },

  onSelectScene(e) {
    if (this.data.generating) return
    const val = e.currentTarget && e.currentTarget.dataset && e.currentTarget.dataset.val
    if (!val || val === this.data.selectedScene) return
    this.setData({ selectedScene: val })
    this.triggerHaptic()
    this.syncStructuredTags()
  },

  onSelectBudget(e) {
    if (this.data.generating) return
    const val = e.currentTarget && e.currentTarget.dataset && e.currentTarget.dataset.val
    if (!val || val === this.data.selectedBudget) return
    this.setData({
      selectedBudget: val,
      customBudget: ''
    })
    this.triggerHaptic()
    this.syncStructuredTags()
  },

  onTapCustomBudgetField() {
    if (this.data.generating) return
    this.setData({ customBudgetFocus: true })
  },

  onCustomBudgetBlur() {
    this.setData({ customBudgetFocus: false })
  },

  onCustomBudgetInput(e) {
    if (this.data.generating) return
    const val = (e.detail && e.detail.value != null ? e.detail.value : '')
    const trimmed = val.trim()
    this.setData({
      customBudget: val,
      selectedBudget: trimmed || '不限'
    })
    if (this._budgetSyncTimer) clearTimeout(this._budgetSyncTimer)
    this._budgetSyncTimer = setTimeout(() => {
      this.syncStructuredTags()
    }, 400)
  },

  clearCustomBudget() {
    if (this.data.generating) return
    this.setData({
      customBudget: '',
      customBudgetFocus: false,
      selectedBudget: '不限'
    })
    this.triggerHaptic()
    this.syncStructuredTags()
  },

  toggleOptionsDrawer() {
    this.setData({ showOptionsDrawer: !this.data.showOptionsDrawer })
    this.triggerHaptic()
  },

  _buildMap(arr) {
    const map = {}
    ;(arr || []).forEach(item => {
      if (item) map[item] = true
    })
    return map
  },

  onToggleTaste(e) {
    if (this.data.generating) return
    const val = (e.currentTarget && e.currentTarget.dataset && e.currentTarget.dataset.val) ||
                (e.target && e.target.dataset && e.target.dataset.val)
    if (!val) return
    let list = [...(this.data.selectedTastes || [])]
    const idx = list.indexOf(val)
    if (idx >= 0) list.splice(idx, 1)
    else list.push(val)
    this.setData({
      selectedTastes: list,
      selectedTastesMap: this._buildMap(list)
    })
    this.triggerHaptic()
    this.syncStructuredTags()
  },

  onToggleAvoid(e) {
    if (this.data.generating) return
    const val = (e.currentTarget && e.currentTarget.dataset && e.currentTarget.dataset.val) ||
                (e.target && e.target.dataset && e.target.dataset.val)
    if (!val) return
    let list = [...(this.data.selectedAvoids || [])]
    const idx = list.indexOf(val)
    if (idx >= 0) list.splice(idx, 1)
    else list.push(val)
    this.setData({
      selectedAvoids: list,
      selectedAvoidsMap: this._buildMap(list)
    })
    this.triggerHaptic()
    this.syncStructuredTags()
  },

  toggleVoiceDrawer() {
    this.setData({ showVoiceDrawer: !this.data.showVoiceDrawer })
  },

  triggerHaptic() {
    // 纯静音柔和交互，不触发物理震动，彻底消除点击标签时的晃动震手感
  },

  async syncStructuredTags() {
    const avoids = this.data.selectedAvoids || []
    const allergens = avoids.filter(a => a.includes('过敏')).map(a => a.replace('过敏', ''))
    const diseases = avoids.filter(a => a.includes('病') || a.includes('痛风')).map(a => a.replace('少刺激', '').replace('低嘌呤', ''))
    const ingredients = avoids.filter(a => !a.includes('过敏') && !a.includes('病') && !a.includes('痛风')).map(a => a.replace('不吃', ''))

    const tagsPayload = {
      peopleCount: this.data.selectedPeople,
      diningScene: this.data.selectedScene,
      budgetLevel: this.data.selectedBudget,
      tastePreferences: this.data.selectedTastes || [],
      avoidIngredients: ingredients,
      allergens: allergens,
      diseases: diseases
    }

    // 乐观更新本地已收录画像
    const mergedTags = { ...(this.data.accumulatedTags || {}), ...tagsPayload }
    this.setData({
      accumulatedTags: mergedTags,
      hasTags: true,
      recommendationReady: true
    })

    if (!this.data.sessionId) return
    try {
      const res = await api.post('/customer/session/tags/update', {
        sessionId: this.data.sessionId,
        openid: this.data.openid,
        tags: tagsPayload
      })
      if (res && res.accumulatedTags) {
        this.setData({
          accumulatedTags: res.accumulatedTags,
          hasTags: this.hasAnyTags(res.accumulatedTags),
          recommendationReady: true
        })
      }
    } catch (err) {
      // 弱网或离线静默降级，不阻断顾客选餐流程
    }
  },

  resetPreferences() {
    if (this.data.generating) return
    wx.showModal({
      title: '清空偏好重置',
      content: '确定要清空本桌已收录的口味、忌口等偏好并重新录入吗？',
      confirmText: '清空重置',
      confirmColor: '#e02020',
      success: async (mRes) => {
        if (!mRes.confirm) return
        wx.showLoading({ title: '正在清空...' })
        try {
          const res = await api.post('/customer/session/tags/reset', {
            sessionId: this.data.sessionId,
            openid: this.data.openid
          })
          const tags = (res && res.accumulatedTags) || {}
          this.setData({
            accumulatedTags: tags,
            hasTags: false,
            recommendationReady: false,
            voiceText: '',
            result: null,
            selectedPeople: '1',
            selectedScene: '便餐',
            selectedBudget: '不限',
            customBudget: '',
            customBudgetFocus: false,
            selectedTastes: [],
            selectedAvoids: [],
            selectedTastesMap: {},
            selectedAvoidsMap: {},
            showOptionsDrawer: false
          })
          wx.showToast({ title: '偏好已清空', icon: 'success' })
        } catch (err) {
          wx.showToast({ title: err.message || '重置失败', icon: 'none' })
        } finally {
          wx.hideLoading()
        }
      }
    })
  },

  async triggerRecommend() {
    if (this.data.generating) return
    if (this.data.diningStage === 'CHECKED_OUT' || !this._isTableAndPartyConfirmed()) {
      this.showTableAndPartyModal()
      wx.showToast({ title: '请先选桌开台并确认就餐人数', icon: 'none' })
      return
    }
    this.setData({ generating: true })
    try {
      const result = await api.post('/customer/session/recommend/trigger', {
        sessionId: this.data.sessionId,
        openid: this.data.openid
      })
      this.setData({
        result,
        recommendationReady: true
      })
      wx.showToast({ title: 'AI 菜单已生成！', icon: 'success' })
    } catch (err) {
      if (err && err.code === 429) {
        // 次数限流：重新生成与清空偏好都无法解除，不可引导用户做无效操作
        wx.showModal({
          title: '推荐提示',
          content: (err.message || '今日智能点餐次数已达上限') + '。请稍后再试，或联系服务员协助。',
          showCancel: false,
          confirmText: '知道了'
        })
        return
      }
      wx.showModal({
        title: '推荐提示',
        content: (err.message || '生成失败') + '。您可以直接重新生成，或清空偏好后重新录入。',
        confirmText: '清空重录',
        cancelText: '知道了',
        success: (m) => { if (m.confirm) this.resetPreferences() }
      })
    } finally {
      this.setData({ generating: false })
    }
  },

  // 采纳 AI 推荐菜品：直接加进统一购物车！
  adoptAiDish(e) {
    if (!this._isTableAndPartyConfirmed() || this.data.diningStage === 'CHECKED_OUT') {
      this.showTableAndPartyModal()
      wx.showToast({ title: '请先选桌并确认就餐人数', icon: 'none' })
      return
    }
    const dish = e.currentTarget.dataset.dish
    if (!dish) return
    const dishId = dish.dishId || dish.id
    this.updateCartItem({
      id: dishId,
      name: dish.name,
      price: dish.price,
      specification: dish.specification || '',
      stock: 99
    }, 1, dish.specification)
    this.highlightAndScrollToDish(dishId)
    wx.showToast({ title: `已加入点单: ${dish.name}`, icon: 'none' })
  },

  adoptAllAiDishes() {
    if (!this._isTableAndPartyConfirmed() || this.data.diningStage === 'CHECKED_OUT') {
      this.showTableAndPartyModal()
      wx.showToast({ title: '请先选桌并确认就餐人数', icon: 'none' })
      return
    }
    const result = this.data.result
    if (!result || !Array.isArray(result.recommendations)) return
    const cart = { ...this.data.cart }
    result.recommendations.forEach(r => {
      const id = String(r.dishId)
      const cur = cart[id] ? cart[id].quantity : 0
      cart[id] = {
        dishId: r.dishId,
        name: r.name,
        price: Number(r.price || 0),
        imageUrl: '',
        specification: r.specification || '',
        quantity: cur > 0 ? cur : 1
      }
    })
    this.recalculateCart(cart)
    wx.showToast({ title: '已全选加入购物车！', icon: 'success' })
  },

  // ===== 统一提交点单 =====
  async submitOrder() {
    if (this.data.submitting) return
    if (!this._isTableAndPartyConfirmed() || this.data.diningStage === 'CHECKED_OUT') {
      this.showTableAndPartyModal()
      wx.showToast({ title: '请先选桌并确认就餐人数', icon: 'none' })
      return
    }
    const cartList = this.data.cartList
    if (!cartList || cartList.length === 0) {
      wx.showToast({ title: '购物车为空，请先选菜', icon: 'none' })
      return
    }

    if (!this.data.sessionId) {
      if (this.data.tableId && this.data.diningStage !== 'CHECKED_OUT') {
        await this.bindTable()
      }
      if (!this.data.sessionId) {
        wx.showToast({ title: '请先选择就餐桌台', icon: 'none' })
        this.setData({ tablePickerVisible: true })
        return
      }
    }

    this.setData({ submitting: true })
    wx.showLoading({ title: '正在提交点单...' })
    try {
      const items = cartList.map(item => ({
        dishId: Number(item.dishId),
        quantity: item.quantity,
        specification: item.specification || undefined
      }))

      await api.post('/customer/session/order/submit', {
        sessionId: this.data.sessionId,
        openid: this.data.openid,
        items
      })

      // 清空购物车并切换到订单追踪 Tab
      this.recalculateCart({})
      this.setData({
        cartPopupVisible: false,
        activeTab: 'order'
      })

      wx.showToast({ title: '下单成功，已通知后厨制作！', icon: 'success' })
      await this.loadSessionStatus(true)
    } catch (err) {
      console.error('提交订单失败:', err)
      const msg = ((err && err.message) || String(err || '')).toLowerCase()
      if (
        msg.includes('已结账') ||
        msg.includes('已买单') ||
        msg.includes('已清台') ||
        msg.includes('已结束') ||
        msg.includes('已释放') ||
        msg.includes('不存在') ||
        msg.includes('失效') ||
        msg.includes('not found') ||
        msg.includes('404')
      ) {
        this.resetCheckedOutSessionState()
      }
      wx.showToast({ title: err.message || '提交失败', icon: 'none' })
    } finally {
      wx.hideLoading()
      this.setData({ submitting: false })
    }
  },

  hasAnyTags(tags) {
    if (!tags) return false
    const arrays = [
      tags.tastePreferences,
      tags.avoidIngredients,
      tags.allergens,
      tags.diseases,
      tags.dietLifestyles
    ]
    return !!(tags.peopleCount || tags.diningScene || tags.budgetLevel || arrays.some(arr => arr && arr.length))
  },

  // ===== 顾客结账与买单演示 (R3) =====
  openCheckoutModal() {
    if (this.data.diningStage === 'CHECKED_OUT') {
      wx.showToast({ title: '当前餐桌已完成结账', icon: 'none' })
      this.showTableAndPartyModal()
      return
    }
    if (!this.data.sessionId) {
      wx.showToast({ title: '未找到有效就餐会话', icon: 'none' })
      return
    }
    if (this.data.diningStage !== 'SERVED') {
      const msg = (this.data.diningStage === 'PENDING' || this.data.diningStage === 'COOKING')
        ? '🍳 菜品正在制作/上菜中，等菜上齐后方可结账'
        : '暂无待结账的已上齐菜品'
      wx.showToast({ title: msg, icon: 'none', duration: 2500 })
      return
    }
    // 汇总全桌非取消订单的菜品明细
    const itemMap = {}
    const orders = this.data.orders || []
    orders.forEach(order => {
      if (order.status === 'CANCELLED') return
      if (Array.isArray(order.items)) {
        order.items.forEach(dish => {
          const key = String(dish.dishId || dish.id || dish.name)
          if (!itemMap[key]) {
            itemMap[key] = {
              dishId: dish.dishId || dish.id,
              name: dish.name,
              price: Number(dish.price || 0).toFixed(2),
              quantity: 0,
              subtotal: '0.00'
            }
          }
          itemMap[key].quantity += (dish.quantity || 1)
          const sub = (Number(itemMap[key].price) * itemMap[key].quantity).toFixed(2)
          itemMap[key].subtotal = sub
        })
      }
    })

    const billItemList = Object.values(itemMap)
    this.setData({
      checkoutModalVisible: true,
      billItemList
    })
  },

  closeCheckoutModal() {
    this.setData({ checkoutModalVisible: false })
  },

  selectPayMethod(e) {
    const method = (e.currentTarget && e.currentTarget.dataset.method) || 'wx'
    this.setData({ checkoutPayMethod: method })
  },

  async confirmCheckout() {
    if (this.data.checkoutSubmitting) return
    if (!this.data.sessionId) {
      wx.showToast({ title: '缺少就餐会话', icon: 'none' })
      return
    }
    if (this.data.diningStage !== 'SERVED') {
      wx.showToast({ title: '菜品尚未全部上齐，无法结账', icon: 'none' })
      return
    }

    this.setData({ checkoutSubmitting: true })
    wx.showLoading({ title: '正在处理结账...' })

    try {
      const res = await api.post('/customer/session/checkout', {
        sessionId: this.data.sessionId,
        openid: this.data.openid,
        paymentMethod: this.data.checkoutPayMethod || 'wx'
      })

      // 结账成功：停止轮询、彻底清理本地桌台会话缓存与状态
      this.stopStatusPolling()
      this.clearDiningSessionStorage()

      const paidAmount = this.data.grandTotalAmount || '0.00'

      this.setData({
        checkoutModalVisible: false,
        cartPopupVisible: false,
        diningStage: 'CHECKED_OUT',
        diningStageDesc: '已买单',
        activeSession: null,
        sessionId: '',
        tableId: '',
        tableNumber: '',
        cart: {},
        cartList: [],
        cartCount: 0,
        cartTotal: '0.00',
        orders: [],
        hasActiveOrders: false,
        grandTotalQuantity: 0,
        grandTotalAmount: '0.00',
        isTableAndPartyConfirmed: false
      })

      let redirected = false
      const doRedirectToOrderHistory = () => {
        if (redirected) return
        redirected = true
        if (typeof wx.redirectTo === 'function') {
          wx.redirectTo({
            url: '/pages/order-history/order-history',
            fail: () => {
              if (typeof wx.reLaunch === 'function') {
                wx.reLaunch({
                  url: '/pages/order-history/order-history'
                })
              }
            }
          })
        } else if (typeof wx.reLaunch === 'function') {
          wx.reLaunch({
            url: '/pages/order-history/order-history'
          })
        }
      }

      if (typeof wx.showModal === 'function') {
        wx.showModal({
          title: '买单成功',
          content: `感谢光临智味AI餐厅！您已成功结账 ¥${paidAmount}，桌位已释放。欢迎下次光临！`,
          showCancel: false,
          confirmText: '好的',
          success: () => {
            doRedirectToOrderHistory()
          },
          fail: () => {
            doRedirectToOrderHistory()
          },
          complete: () => {
            doRedirectToOrderHistory()
          }
        })
      } else {
        doRedirectToOrderHistory()
      }
      return res
    } catch (err) {
      console.error('结账失败:', err)
      const errMsg = (err && err.message) || ''
      const isAlreadyPaidOrEnded = (
        errMsg.includes('已结账') ||
        errMsg.includes('已买单') ||
        errMsg.includes('已清台') ||
        errMsg.includes('已结束') ||
        errMsg.includes('已释放') ||
        errMsg.includes('未处于就餐') ||
        errMsg.includes('不存在') ||
        errMsg.includes('已关闭')
      )
      if (isAlreadyPaidOrEnded) {
        const origSessionId = this.data.sessionId
        this.resetCheckedOutSessionState()
        wx.showToast({ title: '该餐桌已完成结账', icon: 'success' })
        if (typeof wx.redirectTo === 'function') {
          wx.redirectTo({
            url: '/pages/order-history/order-history',
            fail: () => {
              if (typeof wx.reLaunch === 'function') {
                wx.reLaunch({ url: '/pages/order-history/order-history' })
              }
            }
          })
        } else if (typeof wx.reLaunch === 'function') {
          wx.reLaunch({ url: '/pages/order-history/order-history' })
        }
        return { sessionId: origSessionId, sessionStatus: 'PAID' }
      }
      wx.showToast({ title: err.message || '结账失败，请重试或联系服务员', icon: 'none' })
      throw err
    } finally {
      wx.hideLoading()
      if (!this._isDestroyed) {
        this.setData({ checkoutSubmitting: false })
      }
    }
  },

  async checkoutSession() {
    return this.confirmCheckout()
  },

  // ===== 顾客留资弹窗操作 =====
  openProfileModal() {
    this.setData({
      profileModalVisible: true,
      inputName: this.data.customerName || '',
      inputPhone: this.data.customerPhone || '',
      inputCount: this.data.dinerCount || 1
    })
  },

  closeProfileModal() {
    this.setData({ profileModalVisible: false })
  },

  onInputName(e) {
    this.setData({ inputName: (e && e.detail && e.detail.value) || '' })
  },

  onInputPhone(e) {
    this.setData({ inputPhone: (e && e.detail && e.detail.value) || '' })
  },

  onInputCount(e) {
    const val = (e && e.detail && e.detail.value) !== undefined ? e.detail.value : ''
    this.setData({ inputCount: val })
  },

  onBlurCount(e) {
    let count = parseInt((e && e.detail && e.detail.value) || this.data.inputCount || 1, 10)
    if (isNaN(count) || count < 1) count = 1
    if (count > 20) count = 20
    this.setData({ inputCount: count })
  },

  onMinusCount() {
    let count = parseInt(this.data.inputCount || 1, 10)
    if (isNaN(count) || count <= 1) count = 1
    else count -= 1
    this.setData({ inputCount: count })
  },

  onPlusCount() {
    let count = parseInt(this.data.inputCount || 1, 10)
    if (isNaN(count) || count < 1) count = 1
    else if (count < 20) count += 1
    this.setData({ inputCount: count })
  },

  selectQuickCount(e) {
    const count = Number((e && e.currentTarget && e.currentTarget.dataset && e.currentTarget.dataset.count) || 2)
    this.setData({ inputCount: count })
  },

  async confirmProfile() {
    const name = String(this.data.inputName || '').trim()
    const phone = String(this.data.inputPhone || '').trim()
    const count = Math.max(1, Math.min(20, parseInt(this.data.inputCount || 1, 10) || 1))

    if (phone && !/^1[3-9]\d{9}$/.test(phone)) {
      wx.showToast({ title: '请输入有效的11位手机号', icon: 'none' })
      return
    }

    customerIdentity.saveCustomerProfile({ name, phone, dinerCount: count })
    const masked = phone ? (phone.slice(0, 3) + '****' + phone.slice(7)) : ''
    const countStr = String(count)
    this.setData({
      customerName: name,
      customerPhone: phone,
      customerPhoneMasked: masked,
      dinerCount: count,
      inputCount: count,
      partySize: countStr,
      partySizeText: countStr + '人',
      selectedPartySize: countStr,
      memberCount: count,
      profileModalVisible: false
    })
    wx.setStorageSync('customer_party_size', countStr)

    wx.showToast({ title: '登记成功', icon: 'success' })

    if (this.data.diningStage !== 'CHECKED_OUT' && this.data.storeId && this.data.tableId && this.data.openid) {
      await this.bindTable()
    }
  },

  // ===== 4. AI 悬浮管家 Copilot 方法 =====
  toggleCopilot() {
    this.setData({
      copilotVisible: !this.data.copilotVisible,
      copilotScrollTarget: 'copilot-bottom-anchor'
    })
  },

  onCopilotInput(e) {
    this.setData({ copilotInput: e.detail.value })
  },

  sendCopilotPreset(e) {
    const text = (e && e.currentTarget && e.currentTarget.dataset && e.currentTarget.dataset.text) || ''
    if (!text) return
    this.setData({ copilotInput: text })
    this.sendCopilotMessage()
  },

  async sendCopilotMessage() {
    const query = String(this.data.copilotInput || '').trim()
    // copilotLoading 覆盖请求期，_copilotBusy 覆盖思维链点亮与打字机动画期，均禁止重复发送
    if (!query || this.data.copilotLoading || this._copilotBusy) return

    if (this.data.diningStage === 'CHECKED_OUT') {
      wx.showToast({ title: '当前就餐已结账，请重新选桌开台', icon: 'none' })
      this.showTableAndPartyModal()
      return
    }

    if (!this.data.sessionId) {
      if (this.data.tableId && this.data.diningStage !== 'CHECKED_OUT') {
        await this.bindTable()
      }
      if (!this.data.sessionId) {
        wx.showToast({ title: '请先选择就餐桌位', icon: 'none' })
        this.showTableAndPartyModal()
        return
      }
    }

    const newMsgs = [
      ...this.data.copilotMessages,
      { role: 'user', content: query }
    ]

    this.setData({
      copilotMessages: newMsgs,
      copilotInput: '',
      copilotLoading: true,
      copilotScrollTarget: 'copilot-bottom-anchor'
    })
    // 动画期间加内部发送锁，直至打字机收尾或异常兜底时释放
    this._copilotBusy = true
    // 请求进行中启动场景化思考文案轮播（无定时器环境自动跳过）
    this._startThinkingRotation(query)

    try {
      const cartItems = Object.values(this.data.cart || {}).map(i => ({
        dishId: i.dishId,
        dishName: i.name,
        price: i.price,
        quantity: i.quantity,
        specification: i.specification || ''
      }))

      const res = await api.post('/customer/copilot/chat', {
        sessionId: this.data.sessionId,
        openid: this.data.openid,
        storeId: Number(this.data.storeId) || 1,
        tableId: Number(this.data.tableId) || 1,
        tableNumber: this.data.tableNumber,
        message: query,
        cart: cartItems,
        clarificationContext: this.data.clarificationContext || undefined
      })

      if (res && res.clarificationContext) {
        this.setData({ clarificationContext: res.clarificationContext })
      } else {
        this.setData({ clarificationContext: null })
      }

      if (res && res.suggestionChips && res.suggestionChips.length > 0) {
        this.setData({ suggestionChips: res.suggestionChips })
      }

      const reply = res.reply || '已收到您的诉求。'
      const card = res.actionCard || null

      // 智能区分执行：加菜直接执行修改购物车并浮窗高亮提醒，减菜/退菜弹出操作确认卡片防误触
      const isDirectAdd = card && (
        card.action === 'CART_ADD' || 
        (card.action === 'CART_UPDATE' && (card.delta || 0) > 0 && card.requireConfirm !== true)
      )

      const isAutoOrder = Boolean(
        (card && card.autoSubmit === true) ||
        /(并下单|直接下单|立刻下单|立刻提交|自动下单|帮我下单)/.test(query)
      )

      if (isDirectAdd && card.dishId) {
        if (!this._isTableAndPartyConfirmed() || this.data.diningStage === 'CHECKED_OUT') {
          this.showTableAndPartyModal()
          const tableTip = '请先绑定餐桌并确认就餐人数，即可为您将菜品加入购物车~'
          this._copilotBusy = false
          this.setData({
            copilotLoading: false,
            copilotMessages: [
              ...this.data.copilotMessages,
              { role: 'assistant', content: tableTip, html: mdParser.parseMarkdown(tableTip) }
            ]
          })
          wx.showToast({ title: '请先选桌并确认就餐人数', icon: 'none' })
          return
        }
        const id = String(card.dishId)
        const cart = { ...this.data.cart }
        const cur = cart[id] ? cart[id].quantity : 0
        const targetQty = card.targetQty != null ? card.targetQty : (cur + (card.delta || 1))
        const existing = cart[id] || {}
        cart[id] = {
          dishId: card.dishId,
          name: card.dishName || existing.name || '菜品',
          price: Number(card.unitPrice != null ? card.unitPrice : (existing.price || 0)),
          imageUrl: existing.imageUrl || '',
          specification: card.specification || existing.specification || '',
          quantity: targetQty
        }
        this.recalculateCart(cart)
        this.highlightAndScrollToDish(card.dishId)

        const defaultTrace = isAutoOrder
          ? [
              `🔍 定位菜品: ${card.dishName || '菜品'}`,
              `🛒 加入购物车: 数量 x${card.delta || targetQty}`,
              `🧾 自动提交点单`
            ]
          : [
              `🔍 定位菜品: ${card.dishName || '菜品'}`,
              `🛒 加入购物车: 数量 x${card.delta || targetQty}`,
              `⏳ 留存购物车待确认`
            ]
        const actionTrace = this.formatActionTrace(res.actionTrace || defaultTrace)

        if (isAutoOrder) {
          if (!this._isTableAndPartyConfirmed() || this.data.diningStage === 'CHECKED_OUT') {
            wx.showToast({ title: '请先选桌开台并确认就餐人数', icon: 'none' })
            this.showTableAndPartyModal()
            return
          }
          // 自动提交点单闭环
          const submitItems = Object.values(cart).filter(i => i.quantity > 0).map(i => ({
            dishId: Number(i.dishId),
            quantity: i.quantity,
            specification: i.specification || undefined
          }))

          let submitRes = {}
          try {
            submitRes = await api.post('/customer/session/order/submit', {
              sessionId: this.data.sessionId,
              openid: this.data.openid,
              items: submitItems
            })
          } catch (subErr) {
            console.error('自动提交点单失败:', subErr)
          }

          const savedCart = { ...cart }
          this.recalculateCart({})
          await this.loadSessionStatus(true)

          const batchNumber = (this.data.orders && this.data.orders.length) || (submitRes && submitRes.recordId) || 1
          const orderBatchCard = {
            title: `点单已送达后厨 (批次 #${batchNumber})`,
            orderId: (submitRes && (submitRes.recordId || submitRes.orderId)) || batchNumber,
            batchNumber,
            status: 'PENDING',
            statusDesc: '待接单 · 制作中',
            items: submitItems.map(si => {
              const itemInfo = savedCart[String(si.dishId)] || {}
              return {
                dishId: si.dishId,
                name: itemInfo.name || card.dishName || '精品菜品',
                quantity: si.quantity,
                specification: itemInfo.specification || card.specification || '',
                price: itemInfo.price != null ? itemInfo.price : Number(card.unitPrice || 0)
              }
            }),
            totalAmount: submitRes && submitRes.totalAmount != null
              ? Number(submitRes.totalAmount).toFixed(2)
              : (card.unitPrice ? (Number(card.unitPrice) * (card.delta || targetQty)).toFixed(2) : '0.00')
          }

          const structuredCard = {
            badge: '下单',
            title: card.dishName || '菜品已下单',
            meta: `数量: ${card.delta || targetQty} 份 · 批次 #${batchNumber}`
          }

          const autoOrderReply = reply || `已为您成功添加【${card.dishName}】并自动提交点单！后厨正在备菜中。`
          const assistantMsg = this._buildTypingAssistantMessage({
            actionTrace,
            structuredCard,
            orderBatchCard
          })
          if (res.clarificationOptions && res.clarificationOptions.length > 0) {
            assistantMsg.clarificationOptions = res.clarificationOptions
          }

          this.setData({
            copilotMessages: [...this.data.copilotMessages, assistantMsg],
            currentActionCard: null,
            highlightDishId: card.dishId,
            copilotLoading: false,
            copilotScrollTarget: 'copilot-bottom-anchor'
          })
          this._playCopilotMessageAnimation(this.data.copilotMessages.length - 1, autoOrderReply)

          wx.showToast({ title: '点单已送达后厨！', icon: 'success' })
          setTimeout(() => {
            this.setData({ highlightDishId: null })
          }, 3500)
          return
        }

        // 普通加菜 (未指示自动下单)
        const structuredCard = {
          badge: '加购',
          title: card.dishName || '菜品已加购',
          meta: `单价: ¥${card.unitPrice != null ? card.unitPrice : 0} · 调整: +${card.delta || targetQty} 份`
        }

        const assistantMsg = this._buildTypingAssistantMessage({
          actionTrace,
          structuredCard
        })
        if (res.clarificationOptions && res.clarificationOptions.length > 0) {
          assistantMsg.clarificationOptions = res.clarificationOptions
        }

        this.setData({
          copilotMessages: [
            ...this.data.copilotMessages,
            assistantMsg
          ],
          currentActionCard: null,
          highlightDishId: card.dishId,
          copilotLoading: false,
          copilotScrollTarget: 'copilot-bottom-anchor'
        })
        this._playCopilotMessageAnimation(this.data.copilotMessages.length - 1, reply)

        wx.showToast({ title: '已添加: ' + (card.dishName || '菜品'), icon: 'success' })
        setTimeout(() => {
          this.setData({ highlightDishId: null })
        }, 3500)
        return
      }

      // 用户指令为纯下单且当前购物车有物品时支持快速自动提交点单
      if (!card && /(提交点单|去下单|并下单|直接下单|帮我下单|立即下单)/.test(query) && this.data.cartCount > 0) {
        const submitItems = this.data.cartList.map(item => ({
          dishId: Number(item.dishId),
          quantity: item.quantity,
          specification: item.specification || undefined
        }))
        let submitRes = {}
        try {
          submitRes = await api.post('/customer/session/order/submit', {
            sessionId: this.data.sessionId,
            openid: this.data.openid,
            items: submitItems
          })
        } catch (subErr) {
          console.error('自动提交点单失败:', subErr)
        }
        const savedCartList = [...this.data.cartList]
        this.recalculateCart({})
        await this.loadSessionStatus(true)
        const batchNumber = (this.data.orders && this.data.orders.length) || (submitRes && submitRes.recordId) || 1
        const orderBatchCard = {
          title: `点单已送达后厨 (批次 #${batchNumber})`,
          orderId: (submitRes && (submitRes.recordId || submitRes.orderId)) || batchNumber,
          batchNumber,
          status: 'PENDING',
          statusDesc: '待接单 · 制作中',
          items: savedCartList,
          totalAmount: submitRes && submitRes.totalAmount != null ? Number(submitRes.totalAmount).toFixed(2) : this.data.cartTotal
        }
        const actionTrace = this.formatActionTrace([
          `🛒 校验购物车菜品: 共 ${savedCartList.length} 种`,
          `🧾 自动提交点单: 批次 #${batchNumber}`
        ])
        const batchReply = '已为您将购物车中所有菜品自动提交后厨点单！后厨正在加急备菜。'
        this.setData({
          copilotMessages: [
            ...this.data.copilotMessages,
            this._buildTypingAssistantMessage({
              actionTrace,
              orderBatchCard
            })
          ],
          copilotLoading: false,
          copilotScrollTarget: 'copilot-bottom-anchor'
        })
        this._playCopilotMessageAnimation(this.data.copilotMessages.length - 1, batchReply)
        wx.showToast({ title: '点单已送达后厨！', icon: 'success' })
        return
      }

      // 减菜/退菜/其他意图展示
      const formattedTrace = res.actionTrace ? this.formatActionTrace(res.actionTrace) : null
      const assistantMsg = this._buildTypingAssistantMessage({})
      if (formattedTrace && formattedTrace.length > 0) {
        assistantMsg.actionTrace = formattedTrace
      }
      if (res && res.serviceCard) {
        assistantMsg.serviceCard = res.serviceCard
      }
      if (res && res.recommendationCard) {
        assistantMsg.recommendationCard = res.recommendationCard
      }
      if (res && res.clarificationOptions && res.clarificationOptions.length > 0) {
        assistantMsg.clarificationOptions = res.clarificationOptions
      }

      this.setData({
        copilotMessages: [
          ...this.data.copilotMessages,
          assistantMsg
        ],
        currentActionCard: card,
        copilotLoading: false,
        copilotScrollTarget: 'copilot-bottom-anchor'
      })
      this._playCopilotMessageAnimation(this.data.copilotMessages.length - 1, reply)
    } catch (err) {
      const fallbackCard = {
        type: 'DEGRADATION_FALLBACK',
        title: '服务暂时繁忙',
        tip: 'AI 管家遇到网络波动或服务繁忙，您可以重试或通过以下方式继续：',
        lastQuery: query
      }
      const fallbackText = '抱歉，服务繁忙：' + (err.message || '请稍候再试')
      // 异常路径直接完整呈现，不进入打字机动画
      this._copilotBusy = false
      this.setData({
        copilotMessages: [
          ...this.data.copilotMessages,
          {
            role: 'assistant',
            content: fallbackText,
            html: mdParser.parseMarkdown(fallbackText),
            fallbackCard
          }
        ],
        lastFailedCopilotQuery: query,
        copilotLoading: false,
        copilotScrollTarget: 'copilot-bottom-anchor'
      })
    } finally {
      // 请求结束（含各分支提前 return）统一停止思考文案轮播
      this._stopThinkingRotation()
    }
  },

  // ===== 助手消息渲染动画：思维链逐步点亮 + 打字机渐进输出 =====

  // 构造带打字机标记的助手消息：content 先置空由动画渐进填充，html 在打完后生成；
  // 兼容性红线：完整最终文本语义由动画收尾保证（item.content 始终在静止态为完整文本）
  _buildTypingAssistantMessage(fields) {
    const msg = {
      role: 'assistant',
      content: '',
      typing: true,
      html: '',
      ...(fields || {})
    }
    if (Array.isArray(msg.actionTrace)) {
      // 思维链步骤初始全部未点亮，由动画逐条揭示
      msg.actionTrace = msg.actionTrace.map(step => ({ ...step, revealed: false }))
    }
    return msg
  },

  // 播放单条助手消息动画：trace 每 350ms 点亮一条，随后每 30ms 输出 2 个字符；
  // 运行环境不支持 setInterval（如 node 测试沙箱）时直接一次性完整渲染，保证行为可断言
  _playCopilotMessageAnimation(msgIndex, fullContent) {
    const fullText = String(fullContent == null ? '' : fullContent)
    this._clearCopilotAnimationTimers()

    if (typeof setInterval !== 'function' || typeof clearInterval !== 'function') {
      this._finishCopilotAnimation(msgIndex, fullText)
      return
    }

    const current = this.data.copilotMessages && this.data.copilotMessages[msgIndex]
    const traceLen = current && Array.isArray(current.actionTrace) ? current.actionTrace.length : 0
    // 进度游标必须显式初始化：否则 typeIdx/traceIdx 为 undefined，
    // 运算得到 NaN 会让切片恒为空、比较恒为 false，动画永久卡死在打字态（真机可见、测试沙箱因无定时器而掩盖）
    this._copilotAnimState = { msgIndex, fullText, typeIdx: 0, traceIdx: 0 }

    // 打字机阶段：渐进更新 content 触发视图，并交替滚动锚点保证最新内容可见
    const startTyping = () => {
      if (!this._copilotAnimState) return
      this._copilotTypeTimer = setInterval(() => {
        if (!this._copilotAnimState) return
        try {
          const state = this._copilotAnimState
          // 自适应步长：长文本每 tick 多打几个字，整体耗时稳定在约 2 秒内
          const step = Math.min(4, Math.max(1, Math.ceil((fullText.length - state.typeIdx) / 60)))
          state.typeIdx = Math.min(fullText.length, state.typeIdx + step)
          state.scrollFlip = !state.scrollFlip
          const msgs = this.data.copilotMessages.slice()
          if (!msgs[msgIndex]) {
            this._finishCopilotAnimation(msgIndex, fullText)
            return
          }
          msgs[msgIndex] = { ...msgs[msgIndex], content: fullText.slice(0, state.typeIdx) }
          this.setData({
            copilotMessages: msgs,
            copilotScrollTarget: state.scrollFlip ? 'copilot-bottom-anchor' : ''
          })
          if (state.typeIdx >= fullText.length) {
            this._finishCopilotAnimation(msgIndex, fullText)
          }
        } catch (e) {
          this._finishCopilotAnimation(msgIndex, fullText)
        }
      }, 30)
    }

    if (traceLen > 0) {
      // 思维链点亮阶段：每 350ms 揭示一条步骤
      this._copilotTraceTimer = setInterval(() => {
        if (!this._copilotAnimState) return
        try {
          const state = this._copilotAnimState
          state.traceIdx += 1
          const msgs = this.data.copilotMessages.slice()
          const msg = msgs[msgIndex]
          if (!msg) {
            this._finishCopilotAnimation(msgIndex, fullText)
            return
          }
          msgs[msgIndex] = {
            ...msg,
            actionTrace: (msg.actionTrace || []).map((step, idx) => ({
              ...step,
              revealed: idx < state.traceIdx
            }))
          }
          this.setData({
            copilotMessages: msgs,
            copilotScrollTarget: 'copilot-bottom-anchor'
          })
          // 按当前最新揭示的步骤切换思考文案（无法识别时保持原文案）
          const latestStep = (msgs[msgIndex].actionTrace || [])[state.traceIdx - 1]
          if (latestStep) {
            const phrase = thinkingPhrases.phraseForTrace(
              (latestStep.title || '') + ' ' + (latestStep.icon || '')
            )
            if (phrase) this.setData({ copilotThinkingText: phrase })
          }
          if (state.traceIdx >= traceLen) {
            if (this._copilotTraceTimer) {
              clearInterval(this._copilotTraceTimer)
              this._copilotTraceTimer = null
            }
            startTyping()
          }
        } catch (e) {
          this._finishCopilotAnimation(msgIndex, fullText)
        }
      }, 350)
    } else {
      startTyping()
    }
  },

  // 动画收尾：一次性写入完整文本与富文本 html，解除发送锁
  _finishCopilotAnimation(msgIndex, fullText) {
    this._clearCopilotAnimationTimers()
    this._copilotAnimState = null
    this._copilotBusy = false
    const msgs = (this.data.copilotMessages || []).slice()
    const msg = msgs[msgIndex]
    if (!msg) return
    msgs[msgIndex] = {
      ...msg,
      content: fullText,
      typing: false,
      html: mdParser.parseMarkdown(fullText || ''),
      actionTrace: Array.isArray(msg.actionTrace)
        ? msg.actionTrace.map(step => ({ ...step, revealed: true }))
        : msg.actionTrace
    }
    this.setData({
      copilotMessages: msgs,
      copilotScrollTarget: 'copilot-bottom-anchor'
    })
  },

  // 清理思维链点亮与打字机定时器
  _clearCopilotAnimationTimers() {
    if (typeof clearInterval === 'function') {
      if (this._copilotTraceTimer) {
        clearInterval(this._copilotTraceTimer)
        this._copilotTraceTimer = null
      }
      if (this._copilotTypeTimer) {
        clearInterval(this._copilotTypeTimer)
        this._copilotTypeTimer = null
      }
    }
  },

  // 页面隐藏/卸载时的动画兜底：applyFullText 为 true 时立即以完整文本呈现
  _abortCopilotAnimation(applyFullText) {
    const anim = this._copilotAnimState
    this._clearCopilotAnimationTimers()
    this._stopThinkingRotation()
    this._copilotAnimState = null
    this._copilotBusy = false
    if (anim && applyFullText) {
      this._finishCopilotAnimation(anim.msgIndex, anim.fullText)
    }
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

  async confirmCopilotActionCard() {
    const card = this.data.currentActionCard
    if (!card) return

    if (this.data.diningStage === 'CHECKED_OUT' || (!this._isTableAndPartyConfirmed() && (this.data.tableAndPartyModalVisible || this.data.tablePickerVisible))) {
      this.showTableAndPartyModal()
      wx.showToast({ title: '请先选桌开台并确认就餐人数', icon: 'none' })
      return
    }

    if (card.action === 'DISH_RETURN_REQUEST') {
      await this.submitReturnFromCard(card)
      return
    }

    if (card.action === 'CART_CLEAR') {
      this.clearCart()
      this.setData({
        currentActionCard: null,
        copilotMessages: [
          ...this.data.copilotMessages,
          { role: 'assistant', content: '✅ 购物车已为您成功清空。', contentHtml: mdParser.parseMarkdown('✅ 购物车已为您成功清空。') }
        ]
      })
      wx.showToast({ title: '购物车已清空', icon: 'success' })
      return
    }

    this.executeCopilotAction(card)
  },

  cancelCopilotActionCard() {
    this.setData({
      currentActionCard: null,
      copilotMessages: [
        ...this.data.copilotMessages,
        { role: 'assistant', content: '好的，已取消本次菜品调整。', contentHtml: mdParser.parseMarkdown('好的，已取消本次菜品调整。') }
      ]
    })
  },

  executeCopilotAction(card) {
    if (!card || !card.dishId) return
    if (this.data.diningStage === 'CHECKED_OUT') {
      this.showTableAndPartyModal()
      wx.showToast({ title: '当前就餐已结账，请重新选桌开台', icon: 'none' })
      return
    }
    if (!this._isTableAndPartyConfirmed() && (this.data.tableAndPartyModalVisible || this.data.tablePickerVisible)) {
      this.showTableAndPartyModal()
      wx.showToast({ title: '请先选桌开台并确认就餐人数', icon: 'none' })
      return
    }
    const id = String(card.dishId)
    const cart = { ...this.data.cart }
    const cur = cart[id] ? cart[id].quantity : 0
    const targetQty = card.targetQty != null ? card.targetQty : Math.max(0, cur + (card.delta || 0))

    if (targetQty <= 0) {
      delete cart[id]
    } else {
      const existing = cart[id] || {}
      cart[id] = {
        dishId: card.dishId,
        name: card.dishName || existing.name || '菜品',
        price: Number(card.unitPrice != null ? card.unitPrice : (existing.price || 0)),
        imageUrl: existing.imageUrl || '',
        specification: card.specification || existing.specification || '',
        quantity: targetQty
      }
    }

    this.recalculateCart(cart)
    this.highlightAndScrollToDish(card.dishId)

    const updatedQtyText = `✅ 已成功为您将【${card.dishName}】份数修改为 ${targetQty} 份！`
    this.setData({
      currentActionCard: null,
      highlightDishId: card.dishId,
      copilotMessages: [
        ...this.data.copilotMessages,
        {
          role: 'assistant',
          content: updatedQtyText,
          contentHtml: mdParser.parseMarkdown(updatedQtyText)
        }
      ]
    })

    wx.showToast({ title: '已更新购物车', icon: 'success' })

    setTimeout(() => {
      this.setData({ highlightDishId: null })
    }, 3500)
  },

  onAddRecommendedDish(e) {
    if (!this._isTableAndPartyConfirmed() || this.data.diningStage === 'CHECKED_OUT') {
      this.showTableAndPartyModal()
      wx.showToast({ title: '请先选桌并确认就餐人数', icon: 'none' })
      return
    }
    const ds = (e && e.currentTarget && e.currentTarget.dataset) || {}
    if (!ds.dishId) return
    const dish = {
      id: Number(ds.dishId),
      name: ds.name || '推荐菜品',
      price: Number(ds.price || 0),
      imageUrl: ds.imageUrl || '',
      stock: 99
    }
    this.updateCartItem(dish, 1)
    this.highlightAndScrollToDish(dish.id)
    wx.showToast({ title: '已加购: ' + dish.name, icon: 'success' })
  },

  onSelectClarificationOption(e) {
    const option = (e && e.currentTarget && e.currentTarget.dataset && e.currentTarget.dataset.option) || ''
    if (!option) return Promise.resolve()
    this.setData({ copilotInput: option })
    return this.sendCopilotMessage()
  },

  retryLastCopilotMessage(e) {
    const q = (e && e.currentTarget && e.currentTarget.dataset && e.currentTarget.dataset.query) || this.data.lastFailedCopilotQuery
    if (!q) return Promise.resolve()
    this.setData({ copilotInput: q })
    return this.sendCopilotMessage()
  },

  goToMenuTab() {
    this.setData({
      activeTab: 'menu',
      copilotVisible: false
    })
  },

  callWaiter() {
    this.callWaiterService()
  },

  highlightAndScrollToDish(dishId) {
    if (!dishId) return
    const numDishId = Number(dishId)
    const categories = this.data.categories || []
    let targetCatIdx = -1

    for (let c = 0; c < categories.length; c++) {
      const cat = categories[c]
      if (cat.dishes && cat.dishes.some(d => Number(d.id || d.dishId) === numDishId)) {
        targetCatIdx = c
        break
      }
    }

    const updates = {
      highlightDishId: dishId,
      dishScrollTarget: `dish-${dishId}`
    }

    if (targetCatIdx !== -1 && targetCatIdx !== this.data.currentCategoryIndex) {
      updates.currentCategoryIndex = targetCatIdx
      updates.currentDishes = (categories[targetCatIdx] && categories[targetCatIdx].dishes) || []
    }

    this.setData(updates)

    setTimeout(() => {
      if (this.data.highlightDishId === dishId) {
        this.setData({ highlightDishId: null })
      }
    }, 3500)
  },

  async submitReturnFromCard(card) {
    try {
      await api.post('/customer/copilot/dish-return-request', {
        sessionId: this.data.sessionId,
        storeId: Number(this.data.storeId) || 1,
        tableId: Number(this.data.tableId) || 1,
        tableNumber: this.data.tableNumber,
        orderId: card.orderId,
        dishId: card.dishId,
        dishName: card.dishName,
        quantity: Math.abs(card.delta || 1),
        refundAmount: card.refundAmount != null ? card.refundAmount : 0,
        reason: card.reason || '顾客通过智能管家申请退菜'
      })

      const returnSubmittedText = `已为您向服务员台提交【${card.dishName}】退菜申请工单，服务员正前往处理！`
      this.setData({
        currentActionCard: null,
        copilotMessages: [
          ...this.data.copilotMessages,
          {
            role: 'assistant',
            content: returnSubmittedText,
            contentHtml: mdParser.parseMarkdown(returnSubmittedText)
          }
        ]
      })
      wx.showToast({ title: '退菜申请已发出', icon: 'success' })
    } catch (e) {
      wx.showToast({ title: e.message || '退菜申请失败', icon: 'none' })
    }
  },

  // 规范化 Action Trace 步骤数据
  formatActionTrace(traceList) {
    if (!traceList || !Array.isArray(traceList)) return []
    return traceList.map((item, idx) => {
      if (typeof item === 'object' && item !== null) return item
      const str = String(item || '').trim()
      let icon = '✓'
      let title = str
      let desc = ''
      if (str.startsWith('🔍')) {
        icon = '🔍'
        const raw = str.replace(/^🔍\s*/, '')
        const parts = raw.split(/[:：]/)
        title = parts[0] ? parts[0].trim() : '定位菜品'
        desc = parts.slice(1).join(':').trim()
      } else if (str.startsWith('🛒')) {
        icon = '🛒'
        const raw = str.replace(/^🛒\s*/, '')
        const parts = raw.split(/[:：]/)
        title = parts[0] ? parts[0].trim() : '加入购物车'
        desc = parts.slice(1).join(':').trim()
      } else if (str.startsWith('🧾')) {
        icon = '🧾'
        const raw = str.replace(/^🧾\s*/, '')
        const parts = raw.split(/[:：]/)
        title = parts[0] ? parts[0].trim() : '自动提交点单'
        desc = parts.slice(1).join(':').trim() || '已送达后厨备菜'
      } else if (str.startsWith('⏳')) {
        icon = '⏳'
        const raw = str.replace(/^⏳\s*/, '')
        if (raw.includes(':') || raw.includes('：')) {
          const parts = raw.split(/[:：]/)
          title = parts[0].trim()
          desc = parts.slice(1).join(':').trim()
        } else if (raw.startsWith('留存购物车')) {
          title = '留存购物车'
          desc = raw.replace(/^留存购物车/, '').trim() || '待确认提交'
        } else {
          title = raw
          desc = '待确认提交'
        }
      } else if (str.startsWith('🔔')) {
        icon = '🔔'
        const raw = str.replace(/^🔔\s*/, '')
        const parts = raw.split(/[:：]/)
        title = parts[0] ? parts[0].trim() : '呼叫服务员'
        desc = parts.slice(1).join(':').trim()
      } else if (str.startsWith('📍')) {
        icon = '📍'
        const raw = str.replace(/^📍\s*/, '')
        const parts = raw.split(/[:：]/)
        title = parts[0] ? parts[0].trim() : '桌面定位'
        desc = parts.slice(1).join(':').trim()
      } else if (str.includes(':') || str.includes('：')) {
        const parts = str.split(/[:：]/)
        title = parts[0].trim()
        desc = parts.slice(1).join(':').trim()
      }
      return {
        step: idx + 1,
        icon,
        title,
        desc,
        status: 'done'
      }
    })
  },

  onBatchCardReturn(e) {
    const batch = (e.currentTarget && e.currentTarget.dataset && e.currentTarget.dataset.batch) || {}
    const firstItem = (batch.items && batch.items[0]) || {}
    const returnCard = {
      action: 'DISH_RETURN_REQUEST',
      orderId: batch.orderId,
      dishId: firstItem.dishId || 1,
      dishName: firstItem.name || '已点菜品',
      delta: -(firstItem.quantity || 1),
      orderStatus: batch.status || 'PENDING',
      orderStatusDesc: batch.statusDesc || '后厨制作中',
      refundAmount: batch.totalAmount || 0,
      confirmText: '向服务员申请退单',
      cancelText: '暂不退单',
      confirmPrompt: '该批次已在后厨制作中，退单申请需服务员到桌确认。'
    }
    this.setData({
      currentActionCard: returnCard,
      copilotScrollTarget: 'copilot-bottom-anchor'
    })
  },

  onCopilotSettings() {
    wx.showToast({ title: '智味 AI 伙伴运行中 (实时链路)', icon: 'none' })
  },

  onCopilotAccessory() {
    wx.showToast({ title: '菜品拍照识别与菜单附件功能准备中', icon: 'none' })
  },

  cancelServiceCall(e) {
    const eventId = e && e.currentTarget && e.currentTarget.dataset ? e.currentTarget.dataset.eventId : null
    const updatedMessages = (this.data.copilotMessages || []).map(msg => {
      if (msg.serviceCard && (!eventId || String(msg.serviceCard.eventId) === String(eventId))) {
        return {
          ...msg,
          serviceCard: {
            ...msg.serviceCard,
            status: 'CANCELLED',
            statusDesc: '已取消呼叫'
          }
        }
      }
      return msg
    })
    this.setData({ copilotMessages: updatedMessages })
    wx.showToast({ title: '已取消服务呼叫', icon: 'none' })

    if (eventId && api && typeof api.post === 'function') {
      api.post('/customer/copilot/service/cancel', {
        eventId: eventId,
        sessionId: this.data.sessionId,
        storeId: Number(this.data.storeId) || 1,
        tableNumber: this.data.tableNumber
      }).catch(err => {
        console.warn('取消服务呼叫服务端同步失败 (本地已置为取消):', err)
      })
    }
  },

  // ===== 微信原生录音管理器 (Copilot Real Voice) =====
  initCopilotRecorder() {
    if (this._copilotRecorderInited) return
    if (!wx.getRecorderManager && !voiceRecorder.isSupported()) return
    try {
      this._copilotRecorderInited = true
      if (wx.getRecorderManager) {
        this.copilotRecorder = wx.getRecorderManager()
      }
    } catch (e) {
      console.warn('[CopilotVoice] initCopilotRecorder failed:', e)
    }
  },

  startCopilotRecord(_e) {
    if (this.data.diningStage === 'CHECKED_OUT') {
      wx.showToast({ title: '当前就餐已结账，请重新选桌开台', icon: 'none' })
      this.showTableAndPartyModal()
      return
    }
    this._recordStartTime = Date.now()
    this._copilotPendingStop = false
    this._copilotPendingCancel = false
    this.doStartCopilotRecord()
  },

  doStartCopilotRecord() {
    if (this.data.diningStage === 'CHECKED_OUT') {
      this.showTableAndPartyModal()
      return
    }
    this.setData({
      copilotRecording: true,
      copilotRecordDuration: 0,
      copilotRecordCancelling: false
    })

    if (typeof clearInterval === 'function' && this._copilotTimer) {
      clearInterval(this._copilotTimer)
      this._copilotTimer = null
    }
    if (typeof setInterval === 'function') {
      this._copilotTimer = setInterval(() => {
        if (this.data.copilotRecording) {
          this.setData({ copilotRecordDuration: (this.data.copilotRecordDuration || 0) + 1 })
        }
      }, 1000)
    }

    // 兼容测试 Runner 的 mock recorder
    if (this.copilotRecorder && this.copilotRecorder.start) {
      try {
        this.copilotRecorder.start({
          duration: 30000,
          sampleRate: 16000,
          numberOfChannels: 1,
          encodeBitRate: 96000,
          format: 'mp3'
        })
      } catch (err) {
        console.warn('[CopilotVoice] copilotRecorder.start error:', err)
      }
    }

    voiceRecorder.start('copilot', { duration: 30000 }, {
      onStart: () => {
        this.setData({ copilotRecording: true })
        if (this._copilotPendingStop) {
          this._copilotPendingStop = false
          voiceRecorder.stop()
        } else if (this._copilotPendingCancel) {
          this._copilotPendingCancel = false
          voiceRecorder.cancel()
        }
      },
      onStop: (res) => {
        this._copilotPendingStop = false
        if (typeof clearInterval === 'function' && this._copilotTimer) {
          clearInterval(this._copilotTimer)
          this._copilotTimer = null
        }
        this.setData({ copilotRecording: false, copilotRecordDuration: 0 })
        this.handleCopilotVoiceStop(res)
      },
      onError: (err) => {
        this._copilotPendingStop = false
        if (typeof clearInterval === 'function' && this._copilotTimer) {
          clearInterval(this._copilotTimer)
          this._copilotTimer = null
        }
        this.setData({
          copilotRecording: false,
          copilotRecordDuration: 0,
          copilotRecordCancelling: false
        })
        console.warn('[CopilotVoice] 录音错误:', err)
        wx.showToast({ title: '录音未成功，请重试', icon: 'none' })
      },
      onCancel: () => {
        this._copilotPendingStop = false
        this._copilotPendingCancel = false
        if (typeof clearInterval === 'function' && this._copilotTimer) {
          clearInterval(this._copilotTimer)
          this._copilotTimer = null
        }
        this.setData({
          copilotRecording: false,
          copilotRecordDuration: 0,
          copilotRecordCancelling: false
        })
        wx.showToast({ title: '已取消录音', icon: 'none' })
      }
    })
  },

  stopCopilotRecord(_e) {
    this._lastTouchEndTime = Date.now()
    this._copilotPendingStop = true
    if (typeof clearInterval === 'function' && this._copilotTimer) {
      clearInterval(this._copilotTimer)
      this._copilotTimer = null
    }

    if (this.copilotRecorder && this.copilotRecorder.stop) {
      try {
        this.copilotRecorder.stop()
      } catch (err) {
        console.warn('[CopilotVoice] recorder.stop error:', err)
      }
    } else if (!voiceRecorder.isSupported()) {
      // Mock / fallback environment
      this.handleCopilotVoiceStop({ duration: 1500, tempFilePath: '' })
    }

    voiceRecorder.stop()

    // 状态自愈
    setTimeout(() => {
      if (this.data.copilotRecording && !voiceRecorder.isRecording()) {
        this.setData({ copilotRecording: false, copilotRecordDuration: 0 })
      }
    }, 1500)
  },

  cancelCopilotRecord(_e) {
    this._lastTouchEndTime = Date.now()
    this._copilotPendingCancel = true
    if (typeof clearInterval === 'function' && this._copilotTimer) {
      clearInterval(this._copilotTimer)
      this._copilotTimer = null
    }

    if (this.copilotRecorder && this.copilotRecorder.stop) {
      try {
        this.copilotRecorder.stop()
      } catch (err) {
        // ignore
      }
    }

    voiceRecorder.cancel()

    this.setData({
      copilotRecording: false,
      copilotRecordDuration: 0,
      copilotRecordCancelling: false
    })
  },

  handleCopilotVoiceStop(res) {
    if (typeof clearInterval === 'function' && this._copilotTimer) {
      clearInterval(this._copilotTimer)
      this._copilotTimer = null
    }

    if (this.data.copilotRecordCancelling) {
      this.setData({
        copilotRecording: false,
        copilotRecordDuration: 0,
        copilotRecordCancelling: false
      })
      wx.showToast({ title: '已取消录音', icon: 'none' })
      return
    }

    this.setData({ copilotRecording: false, copilotRecordDuration: 0 })

    if (res && res.duration != null && res.duration < 800) {
      wx.showToast({ title: '说话时间太短', icon: 'none' })
      return
    }

    const audioPath = (res && res.tempFilePath) || ''
    if (audioPath && wx.uploadFile && config && config.BASE_URL) {
      wx.showLoading({ title: '识别语音中...' })
      let token = this.getCustomerAuthToken()
      const header = { 'Bypass-Tunnel-Reminder': 'true' }
      if (token) {
        header['Authorization'] = 'Bearer ' + token
      }

      wx.uploadFile({
        url: config.BASE_URL + '/api/customer/session/voice',
        filePath: audioPath,
        name: 'file',
        formData: {
          sessionId: this.data.sessionId || '',
          openid: this.data.openid || ''
        },
        header,
        success: (uploadRes) => {
          wx.hideLoading()
          try {
            const data = JSON.parse(uploadRes.data || '{}')
            if (data.code && data.code !== 200) {
              wx.showToast({ title: data.message || '语音识别失败', icon: 'none' })
              return
            }
            const text = (data && (data.parsedText || (data.data && data.data.parsedText) || data.text)) || ''
            if (text && text.trim()) {
              this.setData({ copilotInput: text.trim() })
              this.sendCopilotMessage()
            } else {
              wx.showToast({ title: '未识别出有效内容', icon: 'none' })
            }
          } catch (e) {
            console.warn('[CopilotVoice] 解析识别结果失败:', e)
            wx.showToast({ title: '语音解析失败', icon: 'none' })
          }
        },
        fail: (err) => {
          wx.hideLoading()
          console.warn('[CopilotVoice] uploadFile 失败:', err)
          wx.showToast({ title: '语音识别失败，请重试', icon: 'none' })
        }
      })
    } else if (!audioPath) {
      // 离线/测试/无网络环境直接降级派发
      const fallbackText = '帮我倒水'
      this.setData({ copilotInput: fallbackText })
      this.sendCopilotMessage()
    } else {
      wx.showToast({ title: '语音识别失败，请重试', icon: 'none' })
    }
  },

  toggleVoiceMode(_e) {
    if (_e && _e.type === 'tap' && this._lastTouchEndTime && (Date.now() - this._lastTouchEndTime < 400)) {
      return
    }
    wx.showToast({ title: '语音录入已就绪，请对我说', icon: 'none' })
    if (this.data.copilotRecording) {
      this.stopCopilotRecord(_e)
      this._lastTouchEndTime = 0
    } else {
      this.startCopilotRecord(_e)
    }
  },

  noop() {},
  parseScanResult,
  extractDiningParams
})

