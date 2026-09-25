import { defineStore } from 'pinia'
import { reactive, toRefs, nextTick } from 'vue'
import * as customerApi from '../api/customer.js'
import { API_BASE } from '../api/client.js'
import { uploadFile } from '../platform/upload.js'
import { voiceRecorder } from '../platform/voice/recorder.js'
import { blobToWav16kMono, canTranscode } from '../platform/voice/wav.js'
import {
  showToast,
  showLoading,
  hideLoading,
  showModal,
  showActionSheet
} from '../platform/overlay.js'
import { navigateTo, redirectTo, reLaunch } from '../platform/nav.js'
import { readTableFromUrl } from '../platform/qr.js'
import { vibrateShort } from '../platform/vibrate.js'
import {
  getCustomerProfile,
  setCustomerProfile,
  getString,
  setString,
  setJSON,
  remove
} from '../platform/storage.js'
import { useAuthStore } from './auth.js'
import { parseMarkdown } from '../components/dining/mdParser.js'
import { pickThinkingPhrases, phraseForTrace } from '../components/dining/thinkingPhrases.js'
import { usePolling } from '../composables/usePolling.js'
import { useTypewriter } from '../composables/useTypewriter.js'

/** Copilot 欢迎语（与小程序 dining.js:9 一致，推送时同步生成富文本 html） */
const COPILOT_WELCOME_TEXT =
  '您好！我是您的智味 AI 伙伴。您可以对我说：“帮我加2份五花肉并下单”、“加2碗米饭”或“催一下菜”，我将实时为您追踪执行并可极速自动下单！'

/* ===== 模块级纯函数与常量（逐行对应小程序 dining.js）===== */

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

/** 从小程序 onLoad 的 options 中提取桌台参数（H5 下传入 vue-router 的 query） */
function extractDiningParams(options) {
  if (!options || typeof options !== 'object') {
    return { storeId: '', tableId: '' }
  }
  let storeId = options.storeId !== undefined ? options.storeId : options.store_id || ''
  let tableId = options.tableId !== undefined ? options.tableId : options.table_id || ''
  // H5 兜底：URL 里的 ?table= 参数（替代 wx.scanCode）
  if (!tableId && options.table) tableId = options.table
  if (!storeId && options.store) storeId = options.store

  if (options.q && typeof options.q === 'string') {
    try {
      const decodedUrl = decodeURIComponent(options.q)
      const qIndex = decodedUrl.indexOf('?')
      const qs =
        qIndex > -1 ? decodedUrl.substring(qIndex + 1) : decodedUrl.includes('=') ? decodedUrl : ''
      if (qs) {
        const parsed = parseQueryString(qs)
        if (!storeId && (parsed.storeId || parsed.store_id || parsed.s)) {
          storeId = parsed.storeId || parsed.store_id || parsed.s || ''
        }
        if (!tableId && (parsed.tableId || parsed.table_id || parsed.t)) {
          tableId = parsed.tableId || parsed.table_id || parsed.t || ''
        }
      }
    } catch {
      /* malformed URI */
    }
  }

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
    } catch {
      /* malformed URI */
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
  A01: 1,
  A1: 1,
  1: 1,
  A02: 2,
  A2: 2,
  2: 2,
  A03: 3,
  A3: 3,
  3: 3,
  A04: 4,
  A4: 4,
  4: 4,
  A05: 5,
  A5: 5,
  5: 5,
  A06: 6,
  A6: 6,
  6: 6,
  V01: 7,
  V1: 7,
  7: 7,
  V02: 8,
  V2: 8,
  8: 8,
  V03: 9,
  V3: 9,
  9: 9,
  V04: 10,
  V4: 10,
  10: 10
}

/** 解析扫码结果（H5 用于解析 readTableFromUrl 拿到的桌码文本） */
function parseScanResult(scanRes) {
  if (!scanRes) return { storeId: '', tableId: '' }
  let raw = ''
  if (typeof scanRes === 'string') raw = scanRes
  else if (scanRes.result) raw = scanRes.result
  else if (scanRes.path) raw = scanRes.path
  if (!raw || typeof raw !== 'string') return { storeId: '', tableId: '' }

  let storeId = ''
  let tableId = ''
  let qs = ''
  const qIdx = raw.indexOf('?')
  if (qIdx > -1) qs = raw.substring(qIdx + 1)
  else if (raw.includes('=')) qs = raw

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
      } catch {
        /* ignore */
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
    if (TABLE_MAP[clean]) tableId = String(TABLE_MAP[clean])
    else if (/^\d+$/.test(clean)) tableId = clean
  }

  return {
    storeId: storeId ? String(storeId) : '',
    tableId: tableId ? String(tableId) : ''
  }
}

/** 对应 dining.js `hasAnyTags` */
function hasAnyTags(tags) {
  if (!tags) return false
  const arrays = [
    tags.tastePreferences,
    tags.avoidIngredients,
    tags.allergens,
    tags.diseases,
    tags.dietLifestyles
  ]
  return !!(
    tags.peopleCount ||
    tags.diningScene ||
    tags.budgetLevel ||
    arrays.some((arr) => arr && arr.length)
  )
}

/** 规范化 Action Trace 步骤（对应 dining.js `formatActionTrace`） */
function formatActionTrace(traceList) {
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
    return { step: idx + 1, icon, title, desc, status: 'done' }
  })
}

function buildMap(arr) {
  const map = {}
  ;(arr || []).forEach((item) => {
    if (item) map[item] = true
  })
  return map
}

export const useDiningStore = defineStore('dining', () => {
  const auth = useAuthStore()

  const state = reactive({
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

    activeTab: 'menu',

    // ===== 1. 自主点菜 =====
    categories: [],
    currentCategoryIndex: 0,
    currentDishes: [],
    menuLoading: false,

    cart: {},
    cartList: [],
    cartCount: 0,
    cartTotal: '0.00',
    cartPopupVisible: false,

    // ===== 2. AI 智能配餐 =====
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
    aiQuickChips: [
      '微辣酸香',
      '清淡免辣',
      '少油低卡',
      '不要香菜',
      '朋友聚餐',
      '有老人小孩',
      '实惠便餐',
      '招牌特色'
    ],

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
      '清淡免辣',
      '微辣酸香',
      '麻辣浓郁',
      '酸甜开胃',
      '少油低卡',
      '咸香下饭',
      '营养温补'
    ],
    AVOID_OPTIONS: [
      '不吃香菜',
      '不吃葱蒜',
      '不吃羊肉',
      '花生过敏',
      '海鲜过敏',
      '胃病少刺激',
      '痛风低嘌呤'
    ],

    selectedPeople: '',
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

    // ===== 3. 我的桌单 =====
    orders: [],
    hasActiveOrders: false,
    diningStage: 'ORDERING', // ORDERING | PENDING | COOKING | SERVED | CHECKED_OUT
    diningStageDesc: '选菜中',
    grandTotalQuantity: 0,
    grandTotalAmount: '0.00',
    orderLoading: false,

    // ===== 顾客结账状态 =====
    checkoutModalVisible: false,
    checkoutPayMethod: 'wx',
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

    // ===== 4. AI 悬浮管家 Copilot =====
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
        html: parseMarkdown(COPILOT_WELCOME_TEXT),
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
    suggestionChips: [
      '🔥 招牌推荐',
      '⏱️ 查后厨进度',
      '🔔 呼叫服务员',
      '💧 帮我倒水',
      '加2份米饭',
      '帮我减5份五花肉'
    ],
    dishScrollTarget: '',
    lastFailedCopilotQuery: '',

    // H5 补充：替代 wx.showModal({editable:true}) 的手动桌号输入弹窗
    manualTableModalVisible: false,
    manualTableInput: ''
  })

  /* ===== 内部可变状态（对应小程序实例上的下划线字段）===== */
  let destroyed = false
  let visible = true
  let loadPromise = null
  let budgetSyncTimer = null
  let cartBounceTimer = null
  let highlightTimer = null
  let copilotTimer = null
  let copilotHealTimer = null
  let copilotBusy = false
  let diningPendingStop = false
  let copilotPendingStop = false
  let copilotPendingCancel = false
  let animState = null
  // 打字机滚动跟随用的翻转标志：target 值必须变化，scroll-into-view 的 watcher 才会重新触发
  let typewriterScrollFlip = false

  const typewriter = useTypewriter()

  const statusPolling = usePolling(() => {
    if (destroyed || !visible) {
      statusPolling.stop()
      return
    }
    if (state.sessionId) loadSessionStatus(false)
  }, 6000)

  /* ===== 基础工具 ===== */

  function customerTokenValue() {
    return auth.customerToken || ''
  }

  async function resolveIdentity() {
    await auth.ensureCustomerToken()
    return {
      openid: auth.customerOpenid || '',
      unionid: auth.customerUnionid || '',
      token: auth.customerToken || ''
    }
  }

  function saveProfile(partial) {
    const merged = { ...(getCustomerProfile() || {}), ...(partial || {}) }
    setCustomerProfile(merged)
    return merged
  }

  function buildWelcomeMessage() {
    return {
      role: 'assistant',
      content: COPILOT_WELCOME_TEXT,
      html: parseMarkdown(COPILOT_WELCOME_TEXT),
      structuredCard: {
        badge: '推荐',
        title: '招牌精品菜品速选',
        meta: '支持语音/打字 · 极速下单直达后厨'
      }
    }
  }

  /**
   * 模拟"页面实例重建"：Pinia store 是全局单例，跨路由复用；
   * 小程序每次 onLoad 都是全新 Page（data 为默认值），因此这里在进入页面时复位页面级状态，
   * 避免上一次结账后的 CHECKED_OUT 残留导致 handleShow 误清刚绑定的新会话。
   */
  function resetPageState() {
    Object.assign(state, {
      sessionId: '',
      tableId: '',
      tableNumber: '',
      storeId: '',
      activeSession: null,
      isTableAndPartyConfirmed: false,
      tableAndPartyModalVisible: false,
      tablePickerVisible: false,
      partySizeModalVisible: false,
      profileModalVisible: false,
      manualTableModalVisible: false,
      manualTableInput: '',
      cart: {},
      cartList: [],
      cartCount: 0,
      cartTotal: '0.00',
      cartPopupVisible: false,
      categories: [],
      currentDishes: [],
      currentCategoryIndex: 0,
      voiceText: '',
      listening: false,
      submitting: false,
      generating: false,
      recommendationReady: false,
      accumulatedTags: {},
      hasTags: false,
      result: null,
      selectedPeople: '2',
      selectedScene: '便餐',
      selectedBudget: '不限',
      customBudget: '',
      selectedTastes: [],
      selectedAvoids: [],
      showOptionsDrawer: false,
      orders: [],
      hasActiveOrders: false,
      diningStage: 'ORDERING',
      diningStageDesc: '选菜中',
      grandTotalQuantity: 0,
      grandTotalAmount: '0.00',
      orderLoading: false,
      checkoutModalVisible: false,
      checkoutPayMethod: 'wx',
      checkoutSubmitting: false,
      billItemList: [],
      copilotVisible: false,
      copilotInput: '',
      copilotLoading: false,
      copilotThinkingText: '正在理解您的问题…',
      copilotRecording: false,
      copilotRecordDuration: 0,
      copilotRecordCancelling: false,
      cartBouncing: false,
      copilotMessages: [buildWelcomeMessage()],
      currentActionCard: null,
      highlightDishId: null,
      copilotScrollTarget: 'copilot-bottom-anchor',
      clarificationContext: null,
      lastFailedCopilotQuery: ''
    })
  }

  function isTableAndPartyConfirmed() {
    if (state.diningStage === 'CHECKED_OUT') return false
    if (state.isTableAndPartyConfirmed) return true
    if (state.sessionId && !state.tableAndPartyModalVisible && !state.tablePickerVisible) {
      return true
    }
    return false
  }

  function maskPhone(phone) {
    return phone && phone.length === 11 ? phone.slice(0, 3) + '****' + phone.slice(7) : ''
  }

  /** 滚动锚点重新触发：先清空再于下一帧设回，绕过"同值不触发 watch" */
  function retriggerScroll(field, value) {
    state[field] = ''
    nextTick(() => {
      state[field] = value
    })
  }

  function scrollCopilotToBottom() {
    retriggerScroll('copilotScrollTarget', 'copilot-bottom-anchor')
  }

  /* ===== 存储清理 / 状态复位 ===== */

  function clearDiningSessionStorage() {
    remove('active_dining_session')
    remove('customer_party_size')
    remove('cart_draft')
    remove('dining_cart')
    remove('cart')
  }

  function resetCheckedOutSessionState() {
    stopStatusPolling()
    clearDiningSessionStorage()
    Object.assign(state, {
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
    fetchStoreTables(state.storeId || '1')
      .then((tables) => {
        const firstFree = (tables || []).find((t) => t.status === 0 || t.status === undefined)
        if (firstFree) state.selectedTableId = String(firstFree.id)
      })
      .catch(() => {})
  }

  /* ===== 桌台与会话 ===== */

  async function fetchStoreTables(storeId) {
    const sId = storeId || state.storeId || '1'
    try {
      const res = await customerApi.getStoreTables(sId)
      if (Array.isArray(res) && res.length > 0) {
        const active = state.activeSession
        const mapped = res.map((t) => {
          const isMyActive = !!(active && String(active.tableId) === String(t.id))
          let statusText = '空闲'
          if (t.status === 1) statusText = isMyActive ? '我的就餐桌' : '就餐中'
          else if (t.status === 2) statusText = '待清台'
          return {
            id: t.id,
            tableNumber: t.tableNumber,
            name: t.name || t.tableNumber + (t.id > 6 ? ' (VIP包厢)' : ' (大厅桌)'),
            status: t.status != null ? t.status : 0,
            statusText,
            isMyActive
          }
        })
        state.presetTables = mapped
        return mapped
      }
    } catch (err) {
      console.warn('获取桌台状态失败，使用本地预设桌位:', err)
    }
    return state.presetTables || PRESET_TABLES
  }

  async function checkAndRestoreActiveSession() {
    try {
      let openid = state.openid
      if (!openid) {
        const identity = await resolveIdentity()
        if (identity && identity.openid) {
          openid = identity.openid
          state.openid = openid
          state.unionid = identity.unionid || ''
          state.privacyAccepted = true
        }
      }
      if (!openid) {
        state.activeSession = null
        clearDiningSessionStorage()
        return null
      }

      const storeId = state.storeId || '1'
      const res = await customerApi.getActiveSession(openid, storeId)
      if (res && res.hasActiveSession && res.sessionId) {
        const hasOrders = Boolean(res.hasActiveOrders) && Number(res.orderCount) > 0
        // 关键逻辑：顾客开台选座后若未选菜下单即退出，判定为空开台会话
        // 自动释放餐桌占用，清空本地桌台缓存，返回 null，强制重新选桌选人数
        if (!hasOrders) {
          try {
            await customerApi.cancelEmptySession({
              sessionId: res.sessionId,
              tableId: res.tableId,
              storeId: res.storeId || storeId,
              openid
            })
          } catch (err) {
            console.warn('自动释放未下单空餐桌会话失败:', err)
          }
          state.activeSession = null
          clearDiningSessionStorage()
          return null
        }

        const active = {
          sessionId: res.sessionId,
          tableId: String(res.tableId),
          tableNumber: res.tableNumber || '#' + res.tableId,
          storeId: String(res.storeId || storeId),
          partySize: String(res.partySize || ''),
          hasActiveOrders: true,
          orderCount: res.orderCount || 0,
          currentDiningStage: res.currentDiningStage,
          currentDiningStageDesc: res.currentDiningStageDesc,
          grandTotalAmount:
            res.grandTotalAmount != null ? Number(res.grandTotalAmount).toFixed(2) : '0.00'
        }
        state.activeSession = active
        setJSON('active_dining_session', {
          storeId: active.storeId,
          tableId: active.tableId,
          tableNumber: active.tableNumber
        })
        return active
      }
      state.activeSession = null
      clearDiningSessionStorage()
    } catch (err) {
      console.warn('检测活跃就餐会话失败:', err)
      state.activeSession = null
      clearDiningSessionStorage()
    }
    return null
  }

  async function restoreSession(active) {
    if (!active || !active.sessionId) return
    const tableId = String(active.tableId)
    const storeId = String(active.storeId || '1')
    const tableObj = PRESET_TABLES.find((t) => String(t.id) === tableId)
    const tableNumber = active.tableNumber || (tableObj ? tableObj.tableNumber : '#' + tableId)
    const partySize = String(active.partySize || '')
    const opt = (state.partySizeOptions || []).find((o) => o.size === partySize)
    const partySizeText = opt ? opt.label : (partySize ? partySize + '人' : '')

    Object.assign(state, {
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

    setJSON('active_dining_session', { storeId, tableId, tableNumber })
    if (partySize) {
      setString('customer_party_size', partySize)
    }

    await fetchMenuDishes()
    await loadSessionStatus(true)
    if (destroyed || !visible) return
    startStatusPolling()

    if (active.hasActiveOrders) {
      state.activeTab = 'order'
      showToast({ title: `已恢复 ${tableNumber} 桌单`, icon: 'success' })
    }
  }

  /** onLoad：先解析身份，再检测/恢复活跃会话（时序必须与小程序一致） */
  async function initDining(options) {
    visible = true
    destroyed = false

    // 小程序里顾客从点餐页 navigateTo 去消费记录再返回时，页面实例仍在栈中，
    // 购物车与 AI 管家会话原样保留；H5 路由离开会卸载组件并 resetPageState。
    // 因此这里先快照，待会话恢复成功且为同一会话时再还原（见下方还原处）。
    const preservedSession = state.sessionId
      ? {
          sessionId: state.sessionId,
          cart: state.cart,
          cartList: state.cartList,
          cartCount: state.cartCount,
          cartTotal: state.cartTotal,
          copilotMessages: state.copilotMessages
        }
      : null

    resetPageState()
    initRecorder()

    loadPromise = (async () => {
      const cachedProfile = getCustomerProfile() || {}
      const phone = cachedProfile.phone || ''
      const savedPartySize = getString('customer_party_size', '') || ''
      const partyOpt = savedPartySize ? state.partySizeOptions.find((o) => o.size === savedPartySize) : null
      const finalCount = cachedProfile.dinerCount || (savedPartySize ? Number(savedPartySize) : 1)

      Object.assign(state, {
        customerName: cachedProfile.name || '',
        customerPhone: phone,
        customerPhoneMasked: maskPhone(phone),
        dinerCount: finalCount,
        inputName: cachedProfile.name || '',
        inputPhone: phone,
        inputCount: finalCount,
        profileModalVisible: false,
        partySize: savedPartySize || '',
        partySizeText: partyOpt ? partyOpt.label : (savedPartySize ? savedPartySize + '人' : ''),
        selectedPeople: savedPartySize || '',
        selectedPartySize: ''
      })

      let identity = null
      try {
        identity = await resolveIdentity()
        if (identity && identity.openid) {
          state.openid = identity.openid
          state.unionid = identity.unionid || ''
          state.privacyAccepted = true
        }
      } catch (err) {
        console.warn('解析顾客身份失败:', err)
      }

      const { storeId, tableId } = extractDiningParams(options)
      const active = await checkAndRestoreActiveSession()

      if (active && active.sessionId) {
        // 同一会话：还原离开前的购物车与 AI 管家会话（对齐小程序的页面实例保留语义）。
        // 会话变了（换桌/重新开台）则维持全新状态，不还原。
        if (preservedSession && String(preservedSession.sessionId) === String(active.sessionId)) {
          Object.assign(state, {
            cart: preservedSession.cart,
            cartList: preservedSession.cartList,
            cartCount: preservedSession.cartCount,
            cartTotal: preservedSession.cartTotal,
            copilotMessages: preservedSession.copilotMessages
          })
        }
        if (tableId && String(tableId) !== String(active.tableId) && active.hasActiveOrders) {
          await showModal({
            title: '就餐中提示',
            content: `您在 ${active.tableNumber} 桌尚有正在就餐/出餐中的订单，请先完成结账或联系服务员处理。`,
            confirmText: '返回该桌',
            showCancel: false
          })
          await restoreSession(active)
          return
        }
        if (!tableId || String(tableId) === String(active.tableId)) {
          await restoreSession(active)
          initRecorder()
          return
        }
      }

      if (!storeId || !tableId) {
        clearDiningSessionStorage()
        Object.assign(state, {
          storeId: '1',
          selectedPartySize: '',
          isTableAndPartyConfirmed: false,
          tableAndPartyModalVisible: true,
          tablePickerVisible: true
        })
        fetchStoreTables('1')
          .then((tables) => {
            const firstFree = (tables || []).find((t) => t.status === 0 || t.status === undefined)
            if (firstFree) state.selectedTableId = String(firstFree.id)
          })
          .catch(() => {})
        await fetchMenuDishes()
        return
      }

      const tObj = PRESET_TABLES.find((t) => String(t.id) === String(tableId))
      const tableNumber = tObj ? tObj.tableNumber : '#' + tableId

      Object.assign(state, {
        storeId: String(storeId),
        tableId: String(tableId),
        tableNumber,
        isTableAndPartyConfirmed: true,
        tableAndPartyModalVisible: false,
        tablePickerVisible: false
      })
      setJSON('active_dining_session', {
        storeId: String(storeId),
        tableId: String(tableId),
        tableNumber
      })

      if (!state.openid && identity) {
        state.openid = identity.openid
        state.unionid = identity.unionid || ''
        state.privacyAccepted = true
      }

      await bindTable()
      if (destroyed) return
      await fetchMenuDishes()
      initRecorder()
    })()

    try {
      await loadPromise
    } finally {
      loadPromise = null
    }
  }

  /** onShow：切回前台时的状态守卫（CHECKED_OUT 阻断 / 恢复会话 / 重启轮询） */
  async function handleShow() {
    visible = true
    if (loadPromise) {
      try {
        await loadPromise
      } catch {
        /* ignore */
      }
    }

    if (state.diningStage === 'CHECKED_OUT') {
      resetCheckedOutSessionState()
      return
    }

    if (!state.sessionId) {
      const active = await checkAndRestoreActiveSession()
      if (state.sessionId) return
      if (active && active.sessionId) {
        await restoreSession(active)
        return
      }
      if (!state.tableAndPartyModalVisible) resetCheckedOutSessionState()
      return
    }

    if (!state.isTableAndPartyConfirmed) {
      fetchStoreTables(state.storeId || '1')
    }

    if (state.sessionId && !destroyed) {
      await loadSessionStatus(true)
      if (state.sessionId && !destroyed && state.diningStage !== 'CHECKED_OUT') {
        startStatusPolling()
      }
    }
  }

  /** onHide：切后台停轮询并把动画收到完整文本，收敛活跃录音释放麦克风 */
  function handleHide() {
    visible = false
    stopStatusPolling()
    abortCopilotAnimation(true)
    if (voiceRecorder.isRecording()) {
      try {
        voiceRecorder.cancel()
      } catch {
        /* ignore */
      }
      state.listening = false
      state.copilotRecording = false
      state.copilotRecordDuration = 0
      state.copilotRecordCancelling = false
      clearCopilotTimer()
    }
  }

  /** onUnload：清理所有定时器 / 轮询 / 录音并在未下单时自动释放空餐桌 */
  function cleanup() {
    visible = false
    destroyed = true
    stopStatusPolling()
    clearTimersOnCleanup()
    abortCopilotAnimation(false)
    if (voiceRecorder.isRecording()) {
      try {
        voiceRecorder.cancel()
      } catch {
        /* ignore */
      }
    }

    // 顾客如果开台选桌/选人数后未下单选菜即退出了，释放该餐桌并清空存储
    if (state.sessionId && !state.hasActiveOrders && (!state.orders || state.orders.length === 0)) {
      try {
        customerApi.cancelEmptySession({
          sessionId: state.sessionId,
          tableId: state.tableId,
          storeId: state.storeId || '1',
          openid: state.openid
        }).catch(() => {})
      } catch (_e) {}
      clearDiningSessionStorage()
    }
  }

  function clearTimersOnCleanup() {
    if (budgetSyncTimer) {
      clearTimeout(budgetSyncTimer)
      budgetSyncTimer = null
    }
    if (cartBounceTimer) {
      clearTimeout(cartBounceTimer)
      cartBounceTimer = null
    }
    if (highlightTimer) {
      clearTimeout(highlightTimer)
      highlightTimer = null
    }
    if (copilotTimer) {
      clearInterval(copilotTimer)
      copilotTimer = null
    }
    if (copilotHealTimer) {
      clearTimeout(copilotHealTimer)
      copilotHealTimer = null
    }
  }

  /* ===== 状态轮询与状态同步 ===== */

  function startStatusPolling() {
    if (destroyed || !visible) return
    statusPolling.start()
  }

  function stopStatusPolling() {
    statusPolling.stop()
  }

  async function loadSessionStatus(showLoadingFlag = false) {
    if (!state.sessionId || destroyed) return
    if (showLoadingFlag) state.orderLoading = true

    try {
      const statusRes = await customerApi.getSessionStatus(state.sessionId, state.openid)
      if (destroyed) return
      if (statusRes) {
        const isNonActive =
          statusRes.currentDiningStage === 'CHECKED_OUT' ||
          (statusRes.sessionStatus &&
            statusRes.sessionStatus !== 'ACTIVE' &&
            statusRes.sessionStatus !== 'DINING')
        if (isNonActive) {
          resetCheckedOutSessionState()
          return
        }

        const hasOrders = !!(statusRes.orders && statusRes.orders.length > 0)
        const grandTotal =
          statusRes.grandTotalAmount != null
            ? Number(statusRes.grandTotalAmount).toFixed(2)
            : '0.00'
        const effectivePartySize = statusRes.partySize
          ? String(statusRes.partySize)
          : state.partySize || '1'

        Object.assign(state, {
          tableNumber: statusRes.tableNumber || state.tableNumber,
          partySize: effectivePartySize,
          partySizeText: effectivePartySize + '人',
          selectedPeople: effectivePartySize,
          selectedPartySize: effectivePartySize,
          memberCount: statusRes.memberCount || Number(effectivePartySize) || state.memberCount,
          orders: statusRes.orders || [],
          hasActiveOrders: hasOrders,
          diningStage: statusRes.currentDiningStage || 'ORDERING',
          diningStageDesc: statusRes.currentDiningStageDesc || '选菜中',
          grandTotalQuantity: statusRes.grandTotalQuantity || 0,
          grandTotalAmount: grandTotal,
          accumulatedTags: statusRes.accumulatedTags || state.accumulatedTags,
          globalAvoids: statusRes.globalAvoids || state.globalAvoids,
          globalAllergens: statusRes.globalAllergens || state.globalAllergens,
          globalDiseases: statusRes.globalDiseases || state.globalDiseases,
          hasTags: hasAnyTags(statusRes.accumulatedTags)
        })
      }
    } catch (err) {
      if (!destroyed) {
        console.warn('获取餐桌就餐状态失败:', err)
        // 脆弱契约：api/client 未保留 HTTP status，故沿用小程序对中文 message 文本的匹配
        // （原 dining.js:1162-1179）。后端若改为状态码需同步调整此处。
        const msg = ((err && err.message) || String(err || '')).toLowerCase()
        const isEnded =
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
        if (isEnded) resetCheckedOutSessionState()
      }
    } finally {
      if (showLoadingFlag && !destroyed) state.orderLoading = false
    }
  }

  async function bindTable() {
    if (!state.tableId || state.diningStage === 'CHECKED_OUT') return
    try {
      const cachedProfile = getCustomerProfile() || {}
      const phone = cachedProfile.phone || state.customerPhone || ''
      const nickName = cachedProfile.name || state.customerName || ''
      const partySizeNum = Number(state.partySize) || 1
      const res = await customerApi.bindTable({
        storeId: Number(state.storeId) || 1,
        tableId: Number(state.tableId),
        openid: state.openid,
        unionid: state.unionid,
        phone,
        nickName,
        partySize: partySizeNum,
        peopleCount: state.partySize || '2',
        privacyAccepted: true,
        consentVersion: 'mvp-2026-06'
      })
      if (destroyed) return

      const tags = res.accumulatedTags || {}
      const effectivePartySize = res.partySize ? String(res.partySize) : state.partySize || '1'
      Object.assign(state, {
        sessionId: res.sessionId,
        tableNumber: res.tableNumber || '#' + state.tableId,
        partySize: effectivePartySize,
        partySizeText: effectivePartySize + '人',
        selectedPeople: effectivePartySize,
        selectedPartySize: effectivePartySize,
        memberCount: res.memberCount || Number(effectivePartySize) || 1,
        accumulatedTags: tags,
        globalAvoids: res.globalAvoids || [],
        globalAllergens: res.globalAllergens || [],
        globalDiseases: res.globalDiseases || [],
        hasTags: hasAnyTags(tags)
      })

      await loadSessionStatus(true)
      if (destroyed || !visible) return
      startStatusPolling()
    } catch (err) {
      if (destroyed) return
      console.error('绑定餐桌失败:', err)
      showToast({ title: err.message || '绑定餐桌失败', icon: 'none' })
    }
  }

  async function switchTableTo(storeId, tableId, customTableNumber) {
    const finalStoreId = String(storeId || state.storeId || '1')
    const finalTableId = String(tableId)
    const tableObj = PRESET_TABLES.find((t) => String(t.id) === finalTableId)
    const finalTableNum =
      customTableNumber || (tableObj ? tableObj.tableNumber : '#' + finalTableId)

    stopStatusPolling()
    Object.assign(state, {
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
    setJSON('active_dining_session', {
      storeId: finalStoreId,
      tableId: finalTableId,
      tableNumber: finalTableNum
    })

    if (!state.openid) {
      const identity = await resolveIdentity()
      if (destroyed) return
      state.openid = identity.openid
      state.unionid = identity.unionid || ''
      state.privacyAccepted = true
    }

    await bindTable()
    if (destroyed) return

    if (!state.categories || state.categories.length === 0) {
      await fetchMenuDishes()
    }
  }

  /* ===== 开台弹窗与桌台选择 ===== */

  function showTableAndPartyModal() {
    fetchStoreTables(state.storeId || '1')
      .then((tables) => {
        const current = (tables || []).find((t) => String(t.id) === String(state.selectedTableId))
        if (!current || current.status !== 0) {
          const firstFree = (tables || []).find((t) => t.status === 0 || t.status === undefined)
          if (firstFree) state.selectedTableId = String(firstFree.id)
        }
      })
      .catch(() => {})
    Object.assign(state, {
      tableAndPartyModalVisible: true,
      tablePickerVisible: true,
      selectedTableId: state.tableId || state.selectedTableId || '',
      selectedPartySize: state.isTableAndPartyConfirmed ? (state.partySize || '') : ''
    })
  }

  function closeTableAndPartyModal() {
    if (!state.isTableAndPartyConfirmed) {
      showToast({ title: '请先选桌并确认就餐人数', icon: 'none' })
      return
    }
    state.tableAndPartyModalVisible = false
    state.tablePickerVisible = false
  }

  function onSelectModalTable(table) {
    if (!table || !table.id) return
    const active = state.activeSession
    const isMyActiveTable = !!(active && String(active.tableId) === String(table.id))

    if (active && active.hasActiveOrders && !isMyActiveTable) {
      showModal({
        title: '就餐中提示',
        content: `您在 ${active.tableNumber} 桌尚有正在进行中的点单，请先完成结账或联系服务员处理。`,
        confirmText: '返回原桌',
        showCancel: false
      }).then(() => restoreSession(active))
      return
    }
    if (table.status === 1 && !isMyActiveTable) {
      showToast({
        title: `${table.tableNumber} 正在就餐中，请选择空闲桌台`,
        icon: 'none',
        duration: 2500
      })
      return
    }
    if (table.status === 2) {
      showToast({
        title: `${table.tableNumber} 待打扫清台，请选择空闲桌台`,
        icon: 'none',
        duration: 2500
      })
      return
    }
    state.selectedTableId = String(table.id)
  }

  function onSelectModalDiners(size) {
    if (!size) return
    state.selectedPartySize = String(size)
  }

  async function confirmTableAndParty(opts = {}) {
    const storeId = opts.storeId || state.storeId || '1'
    const targetTableId = String(
      opts.tableId !== undefined ? opts.tableId : state.selectedTableId || state.tableId || ''
    )
    const targetPartySize = String(
      opts.partySize !== undefined
        ? opts.partySize
        : state.selectedPartySize || (state.isTableAndPartyConfirmed ? state.partySize : '') || ''
    )

    if (!targetTableId) {
      showToast({ title: '请选择就餐桌号', icon: 'none' })
      return
    }
    if (!targetPartySize) {
      showToast({ title: '请选择就餐人数', icon: 'none' })
      return
    }

    const currentTableObj = (state.presetTables || PRESET_TABLES).find(
      (t) => String(t.id) === targetTableId
    )
    const active = state.activeSession
    const isMyActiveTable = !!(active && String(active.tableId) === targetTableId)

    if (active && active.hasActiveOrders && !isMyActiveTable) {
      await showModal({
        title: '就餐中提示',
        content: `您在 ${active.tableNumber} 桌尚有正在进行中的点单，请先完成结账或联系服务员处理。`,
        confirmText: '返回原桌',
        showCancel: false
      })
      await restoreSession(active)
      return
    }

    if (currentTableObj && !opts.skipStatusCheck && !isMyActiveTable) {
      if (currentTableObj.status === 1) {
        showToast({
          title: `${currentTableObj.tableNumber} 正在就餐中，请选择空闲桌台`,
          icon: 'none',
          duration: 2500
        })
        return
      }
      if (currentTableObj.status === 2) {
        showToast({
          title: `${currentTableObj.tableNumber} 待打扫清台，请选择空闲桌台`,
          icon: 'none',
          duration: 2500
        })
        return
      }
    }
    const tableObj = PRESET_TABLES.find((t) => String(t.id) === targetTableId)
    const tableNumber = opts.tableNumber || (tableObj ? tableObj.tableNumber : '#' + targetTableId)
    const partyOpt = (state.partySizeOptions || []).find((o) => o.size === targetPartySize)
    const partySizeText = partyOpt ? partyOpt.label : targetPartySize + '人'
    const partyNum = Number(targetPartySize) || 1

    Object.assign(state, {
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

    setJSON('active_dining_session', { storeId, tableId: targetTableId, tableNumber })
    setString('customer_party_size', targetPartySize)
    saveProfile({ dinerCount: partyNum })

    if (!state.openid) {
      const identity = await resolveIdentity()
      if (destroyed) return
      state.openid = identity.openid
      state.unionid = identity.unionid || ''
      state.privacyAccepted = true
    }

    await bindTable()
    if (destroyed) return
    await fetchMenuDishes()
    initRecorder()
    showToast({ title: `已开台: ${tableNumber} · ${partySizeText}`, icon: 'success' })
  }

  async function onConfirmTablePicker() {
    await confirmTableAndParty({
      tableId: state.selectedTableId,
      partySize: state.selectedPartySize
    })
  }

  async function selectPresetTable(table) {
    if (!table || !table.id) return
    const active = state.activeSession
    const isMyActiveTable = !!(active && String(active.tableId) === String(table.id))

    if (active && active.hasActiveOrders && !isMyActiveTable) {
      await showModal({
        title: '就餐中提示',
        content: `您在 ${active.tableNumber} 桌尚有正在进行中的点单，请先完成结账或联系服务员处理。`,
        confirmText: '返回原桌',
        showCancel: false
      })
      await restoreSession(active)
      return
    }
    if (table.status === 1 && !isMyActiveTable) {
      showToast({
        title: `${table.tableNumber} 正在就餐中，请选择空闲桌台`,
        icon: 'none',
        duration: 2500
      })
      return
    }
    if (table.status === 2) {
      showToast({
        title: `${table.tableNumber} 待打扫清台，请选择空闲桌台`,
        icon: 'none',
        duration: 2500
      })
      return
    }
    const storeId = state.storeId || '1'
    const tableId = String(table.id)
    const tableNumber = table.tableNumber || '#' + tableId
    state.selectedTableId = tableId
    const partySize = state.selectedPartySize || state.partySize || '2'
    await confirmTableAndParty({
      storeId,
      tableId,
      tableNumber,
      partySize
    })
  }

  function openPartySizeModal() {
    state.partySizeModalVisible = true
    state.selectedPartySize = state.partySize || ''
  }

  function closePartySizeModal() {
    if (!state.isTableAndPartyConfirmed) {
      showToast({ title: '请先选桌并确认就餐人数', icon: 'none' })
      return
    }
    state.partySizeModalVisible = false
  }

  async function onSelectPartySize(size) {
    const sizeStr = String(size || '2')
    const opt = state.partySizeOptions.find((o) => o.size === sizeStr)
    const label = opt ? opt.label : sizeStr + '人'
    const num = Number(sizeStr) || 1
    Object.assign(state, {
      partySize: sizeStr,
      partySizeText: label,
      selectedPeople: sizeStr,
      selectedPartySize: sizeStr,
      dinerCount: num,
      inputCount: num,
      memberCount: num,
      partySizeModalVisible: false
    })
    setString('customer_party_size', sizeStr)
    saveProfile({ dinerCount: num })
    if (state.sessionId) {
      try {
        const res = await customerApi.bindTable({
          storeId: Number(state.storeId) || 1,
          tableId: Number(state.tableId) || 1,
          openid: state.openid,
          partySize: num,
          peopleCount: sizeStr,
          privacyAccepted: true
        })
        if (res && res.partySize) {
          state.partySize = String(res.partySize)
          state.partySizeText = res.partySize + '人'
          state.selectedPeople = String(res.partySize)
          state.memberCount = res.memberCount || num
        }
      } catch (err) {
        console.warn('更新就餐人数失败:', err)
      }
    }
    showToast({ title: `就餐人数已设为: ${label}`, icon: 'none' })
  }

  /* ===== 顶部导航与 Tab ===== */

  function switchTab(tab) {
    state.activeTab = tab || 'menu'
    state.cartPopupVisible = false
    if (tab === 'order') {
      if (state.sessionId && state.diningStage !== 'CHECKED_OUT') loadSessionStatus(true)
    }
  }

  async function onExitTable() {
    let res
    try {
      res = await showActionSheet({ itemList: ['手动输入桌号', '扫码换桌', '退出清桌'] })
    } catch {
      return
    }

    if (res.tapIndex === 0) {
      openManualTableModal()
      return
    }

    if (res.tapIndex === 1) {
      // H5 无 wx.scanCode：读取 URL ?table= 参数；无参数则引导手动选桌
      const raw = readTableFromUrl()
      const parsed = parseScanResult(raw)
      if (parsed.tableId) {
        const storeId = parsed.storeId || state.storeId || '1'
        await switchTableTo(storeId, parsed.tableId)
        showToast({ title: '已切换至新桌台', icon: 'success' })
      } else {
        showToast({ title: '未检测到桌码链接，请手动选择桌台', icon: 'none' })
        showTableAndPartyModal()
      }
      return
    }

    if (res.tapIndex === 2) {
      if (state.hasActiveOrders) {
        await showModal({
          title: '无法退出',
          content: `您在 ${state.tableNumber || '当前餐桌'} 尚有正在制作/就餐中的点单，请等待菜品上齐并完成结账后再离席！`,
          showCancel: false,
          confirmText: '去结账'
        })
        state.activeTab = 'order'
        return
      }
      const clearRes = await showModal({
        title: '退出清桌确认',
        content: '确定要退出当前餐桌就餐会话吗？退出后将清除本桌本地缓存。',
        confirmText: '退出就餐'
      })
      if (clearRes.confirm) {
        if (state.sessionId && !state.hasActiveOrders) {
          try {
            await customerApi.cancelEmptySession({
              sessionId: state.sessionId,
              tableId: state.tableId,
              storeId: state.storeId || '1',
              openid: state.openid
            })
          } catch (e) {
            console.warn('退出时自动释放未下单空餐桌失败:', e)
          }
        }
        resetCheckedOutSessionState()
        showToast({ title: '已退出当前餐桌', icon: 'success' })
      }
    }
  }

  function openManualTableModal() {
    state.manualTableModalVisible = true
    state.manualTableInput = ''
  }

  function closeManualTableModal() {
    state.manualTableModalVisible = false
  }

  function onManualTableInput(value) {
    state.manualTableInput = value
  }

  async function confirmManualTable() {
    const input = String(state.manualTableInput || '')
      .trim()
      .toUpperCase()
    const targetTableId = TABLE_MAP[input] || (/^\d+$/.test(input) ? Number(input) : null)
    if (!targetTableId) {
      showToast({ title: '桌号无效，请输入 A01-A06 或 V01-V04', icon: 'none' })
      return
    }
    state.manualTableModalVisible = false
    const storeId = state.storeId || '1'
    await switchTableTo(storeId, targetTableId, input)
    showToast({ title: `已切换至桌号 ${input}`, icon: 'success' })
  }

  function goOrderHistory() {
    navigateTo('/pages/order-history/order-history')
  }

  async function goWaiterEntry() {
    const executeSwitch = async () => {
      showLoading({ title: '正在切换...' })
      try {
        const sid = state.sessionId
        const tid = state.tableId || state.selectedTableId
        const storeId = state.storeId || '1'
        const orders = state.orders || []
        const hasActiveOrders = state.hasActiveOrders

        // 若存在开台会话且未发生点单，调用后端自动释放空餐桌
        if (sid && (!orders.length || !hasActiveOrders)) {
          try {
            await customerApi.cancelEmptySession({
              sessionId: sid,
              tableId: tid ? Number(tid) : null,
              storeId: Number(storeId),
              openid: state.openid || ''
            })
          } catch (releaseErr) {
            console.warn('自动释放空开台餐桌异常:', releaseErr)
          }
        }

        clearDiningSessionStorage()
        remove('customer_openid')
        remove('active_dining_session')
        remove('customer_party_size')
      } finally {
        hideLoading()
        navigateTo('/pages/login/login?mode=waiter&force=1')
      }
    }

    showModal({
      title: '店内员工通道',
      content: '即将切换到员工工作台。若当前桌位未下单，系统将自动释放餐桌。是否前往？',
      confirmText: '前往员工',
      cancelText: '继续就餐',
      confirmColor: '#10b981'
    }).then(async (modalRes) => {
      if (modalRes.confirm) {
        await executeSwitch()
      }
    }).catch(async (modalErr) => {
      console.warn('showModal 异常，降级执行直接跳转:', modalErr)
      await executeSwitch()
    })
  }

  function callWaiterService() {
    showToast({
      title: `🔔 已呼叫服务员 (${state.tableNumber})`,
      icon: 'success',
      duration: 2500
    })
  }

  /* ===== 1. 自主点菜 ===== */

  async function fetchMenuDishes() {
    state.menuLoading = true
    try {
      const storeId = state.storeId || '1'
      const res = await customerApi.getSessionDishes(storeId)
      if (Array.isArray(res) && res.length > 0) {
        state.categories = res
        state.currentCategoryIndex = 0
        state.currentDishes = res[0].dishes || []
      }
    } catch (err) {
      console.error('加载菜单失败:', err)
      showToast({ title: '加载菜单失败', icon: 'none' })
    } finally {
      state.menuLoading = false
    }
  }

  function selectCategory(index) {
    const idx = Number(index) || 0
    const cat = state.categories[idx]
    state.currentCategoryIndex = idx
    state.currentDishes = (cat && cat.dishes) || []
  }

  /**
   * 兼容两种入参：菜品对象（有 id）与购物车条目（只有 dishId，无 id）。
   *
   * 购物车弹层的步进器传的就是 cartList 条目（MP dining.wxml:561 与 H5 同源），
   * 而两端原实现的 `if (!dish || !dish.id) return` 会直接短路，使弹层 +/- 成为 no-op——
   * 这是两端共有的上游缺陷，比赛演示中评委会点到，故在此以 dishId 回退修掉。
   */
  function resolveDishId(dish) {
    if (!dish) return null
    if (dish.id != null) return dish.id
    if (dish.dishId != null) return dish.dishId
    return null
  }

  function addToCart(dish) {
    if (!isTableAndPartyConfirmed() || state.diningStage === 'CHECKED_OUT') {
      showTableAndPartyModal()
      showToast({ title: '请先选桌并确认就餐人数', icon: 'none' })
      return
    }
    if (!resolveDishId(dish)) return
    updateCartItem(dish, 1)
  }

  function decFromCart(dish) {
    if (!isTableAndPartyConfirmed() || state.diningStage === 'CHECKED_OUT') {
      showTableAndPartyModal()
      showToast({ title: '请先选桌并确认就餐人数', icon: 'none' })
      return
    }
    if (!resolveDishId(dish)) return
    updateCartItem(dish, -1)
  }

  function updateCartItem(dish, delta, spec) {
    const dishId = resolveDishId(dish)
    if (!dishId) return
    if (state.diningStage === 'CHECKED_OUT') {
      showTableAndPartyModal()
      showToast({ title: '当前就餐已结账，请重新选桌开台', icon: 'none' })
      return
    }
    const cart = { ...state.cart }
    const id = String(dishId)
    const cur = cart[id] ? cart[id].quantity : 0
    const next = cur + delta

    if (next <= 0) {
      delete cart[id]
    } else {
      const existing = cart[id] || {}
      cart[id] = {
        dishId,
        name: dish.name,
        price: Number(dish.price || 0),
        imageUrl: dish.imageUrl || '',
        specification:
          spec !== undefined ? spec : existing.specification || dish.specification || '',
        quantity: Math.min(next, dish.stock || 99)
      }
    }
    recalculateCart(cart)
  }

  function recalculateCart(cart) {
    const cartList = Object.values(cart).filter((item) => item.quantity > 0)
    const cartCount = cartList.reduce((sum, item) => sum + item.quantity, 0)
    const totalNum = cartList.reduce((sum, item) => sum + item.price * item.quantity, 0)
    const cartTotal = totalNum.toFixed(2)

    Object.assign(state, {
      cart,
      cartList,
      cartCount,
      cartTotal,
      cartPopupVisible: cartCount > 0 ? state.cartPopupVisible : false
    })
    if (cartCount > 0) triggerCartBounce()
  }

  function triggerCartBounce() {
    state.cartBouncing = true
    if (cartBounceTimer) clearTimeout(cartBounceTimer)
    cartBounceTimer = setTimeout(() => {
      state.cartBouncing = false
      cartBounceTimer = null
    }, 450)
  }

  function toggleCartPopup() {
    if (state.cartCount === 0 || state.diningStage === 'CHECKED_OUT') {
      if (state.cartPopupVisible) state.cartPopupVisible = false
      return
    }
    state.cartPopupVisible = !state.cartPopupVisible
  }

  function clearCart() {
    recalculateCart({})
  }

  /* ===== 2. AI 智能配餐 ===== */

  function initRecorder() {
    // Web 下同时需要 getUserMedia + WAV 转码能力，缺一则降级到文字输入
    state.voiceSupported = voiceRecorder.isSupported() && canTranscode()
    if (!state.voiceSupported) {
      // 语音条会被 v-if 隐藏（对齐小程序），若不留下线索，真机上只会表现为
      // "录音功能不见了"。这里把判定依据打出来，便于用 chrome://inspect 远程定位。
      console.warn('[DiningVoice] 语音不可用，判定依据：', {
        安全上下文: typeof window !== 'undefined' && window.isSecureContext,
        有mediaDevices: !!(typeof navigator !== 'undefined' && navigator.mediaDevices),
        有getUserMedia: !!(navigator.mediaDevices && navigator.mediaDevices.getUserMedia),
        有MediaRecorder: typeof MediaRecorder !== 'undefined',
        可转码: canTranscode()
      })
    }
  }

  function startRecord() {
    if (state.diningStage === 'CHECKED_OUT') {
      showToast({ title: '当前就餐已结账，请重新选桌开台', icon: 'none' })
      showTableAndPartyModal()
      return
    }
    if (!state.sessionId) {
      showToast({ title: '请先绑定餐桌', icon: 'none' })
      return
    }
    if (state.generating) {
      showToast({ title: 'AI 正在生成，请稍候', icon: 'none' })
      return
    }
    doStartRecord()
  }

  function doStartRecord() {
    diningPendingStop = false
    state.listening = true
    voiceRecorder.start(
      'dining',
      { duration: 30000 },
      {
        onStart: () => {
          state.listening = true
          if (diningPendingStop) {
            diningPendingStop = false
            voiceRecorder.stop()
          }
        },
        onStop: (res) => {
          diningPendingStop = false
          state.listening = false
          if (
            !res ||
            (res.duration != null && res.duration < 800) ||
            !res.blob ||
            res.blob.size === 0
          ) {
            showToast({ title: '说话时间太短，请长按录音（至少0.8秒）', icon: 'none' })
            return
          }
          uploadVoiceAudio(res.blob)
        },
        onCancel: () => {
          diningPendingStop = false
          state.listening = false
        },
        onError: (err) => {
          diningPendingStop = false
          state.listening = false
          console.warn('[DiningVoice] 录音错误:', err)
          // 对齐小程序（dining.js:1486-1491）：失败仅提示可重试，**不**永久禁用语音——
          // 一次网络抖动/权限问题就把入口撤掉，之后无法再试；文字输入始终可用作兜底
          //
          // 透出真实原因：recorder 已把失败归类成可读中文（"麦克风权限被拒绝…" /
          // "无法访问麦克风…" / "录音初始化失败"），若统一盖成一句话，
          // 真机上的"录音不成功"就再也分不清是权限、硬件还是转码问题。
          showToast({
            title: (err && err.message) || '录音失败，请重试或改用文字输入',
            icon: 'none'
          })
        }
      }
    )
  }

  function stopRecord() {
    diningPendingStop = true
    voiceRecorder.stop()
  }

  function cancelRecord() {
    diningPendingStop = false
    state.listening = false
    voiceRecorder.cancel()
  }

  async function uploadVoiceAudio(blob) {
    state.submitting = true
    showLoading({ title: '识别偏好...' })
    try {
      if (!blob || blob.size === 0) throw new Error('录音数据为空')
      const token = customerTokenValue()
      const wavBlob = await blobToWav16kMono(blob)
      const data = await uploadFile({
        base: API_BASE,
        path: '/customer/session/voice',
        file: wavBlob,
        name: 'file',
        // 文件名必须带 .wav：后端按后缀定扩展名且不做转码，直接交给 ASR
        filename: 'voice.wav',
        formData: { sessionId: state.sessionId, openid: state.openid },
        token
      })
      applyVoiceResponse(data)
      showToast({ title: '已识别偏好', icon: 'success' })
    } catch (err) {
      console.error('语音上传失败:', err)
      // 对齐小程序：上传/识别失败只提示，不禁用语音入口（下一次仍可重试）
      showToast({ title: err.message || '语音识别失败，可直接文字输入', icon: 'none' })
    } finally {
      hideLoading()
      state.submitting = false
    }
  }

  function onVoiceInput(value) {
    state.voiceText = value
  }

  function clearVoice() {
    state.voiceText = ''
  }

  function appendAiQuickChip(chip) {
    if (state.generating) return
    if (!chip) return
    const current = (state.voiceText || '').trim()
    const updated = current ? (current.includes(chip) ? current : `${current}，${chip}`) : chip
    state.voiceText = updated

    // 智能双向联动选项卡矩阵与避忌
    const tasteOpts = state.TASTE_OPTIONS || []
    const avoidOpts = state.AVOID_OPTIONS || []

    if (tasteOpts.includes(chip)) {
      const tastes = [...(state.selectedTastes || [])]
      if (!tastes.includes(chip)) {
        tastes.push(chip)
        state.selectedTastes = tastes
        state.selectedTastesMap = buildMap(tastes)
      }
    } else if (chip === '不要香菜' || chip === '不吃香菜') {
      const avoids = [...(state.selectedAvoids || [])]
      if (!avoids.includes('不吃香菜')) {
        avoids.push('不吃香菜')
        state.selectedAvoids = avoids
        state.selectedAvoidsMap = buildMap(avoids)
      }
    } else if (avoidOpts.includes(chip)) {
      const avoids = [...(state.selectedAvoids || [])]
      if (!avoids.includes(chip)) {
        avoids.push(chip)
        state.selectedAvoids = avoids
        state.selectedAvoidsMap = buildMap(avoids)
      }
    } else if (chip === '朋友聚餐') {
      state.selectedScene = '朋友聚餐'
    } else if (chip === '有老人小孩') {
      state.selectedScene = '家庭亲子'
    } else if (chip === '实惠便餐') {
      state.selectedScene = '便餐'
      state.selectedBudget = '实惠'
    }

    syncStructuredTags()
  }

  async function submitVoiceText() {
    if (state.generating) return
    if (!state.voiceText.trim()) {
      showToast({ title: '请先输入偏好', icon: 'none' })
      return
    }
    state.submitting = true
    try {
      const res = await customerApi.submitVoiceText({
        sessionId: state.sessionId,
        openid: state.openid,
        voiceText: state.voiceText.trim()
      })
      applyVoiceResponse(res)
      showToast({ title: '已更新偏好', icon: 'success' })
    } catch (err) {
      showToast({ title: err.message || '提交失败', icon: 'none' })
    } finally {
      state.submitting = false
    }
  }

  function applyVoiceResponse(res) {
    const tags = (res && res.accumulatedTags) || {}
    const parsedText = (res && res.parsedText) || ''
    const avoids = [
      ...(tags.avoidIngredients || []),
      ...(tags.allergens || []).map((a) => (a.includes('过敏') ? a : `${a}过敏`)),
      ...(tags.diseases || [])
    ]
    const isStandardBudget = ['实惠', '中等', '高端', '不限'].includes(tags.budgetLevel)
    const tastes = tags.tastePreferences || state.selectedTastes || []
    const avoidsList = avoids.length ? avoids : state.selectedAvoids
    Object.assign(state, {
      accumulatedTags: tags,
      recommendationReady: !!(res && res.recommendationReady),
      hasTags: hasAnyTags(tags),
      voiceText: parsedText || state.voiceText || '',
      selectedPeople: tags.peopleCount || state.selectedPeople || '1',
      selectedScene: tags.diningScene || state.selectedScene || '便餐',
      selectedBudget: tags.budgetLevel || state.selectedBudget || '不限',
      customBudget: !isStandardBudget && tags.budgetLevel ? tags.budgetLevel : '',
      selectedTastes: tastes,
      selectedAvoids: avoidsList,
      selectedTastesMap: buildMap(tastes),
      selectedAvoidsMap: buildMap(avoidsList)
    })
  }

  function onSelectPeople(val) {
    if (state.generating) return
    if (!val || val === state.selectedPeople) return
    const partyOpt = (state.partySizeOptions || []).find((o) => o.size === String(val))
    const partySizeText = partyOpt ? partyOpt.label : val + '人'
    Object.assign(state, {
      selectedPeople: val,
      partySize: String(val),
      partySizeText,
      selectedPartySize: String(val),
      dinerCount: Number(val) || 1,
      inputCount: Number(val) || 1,
      memberCount: Number(val) || 1
    })
    setString('customer_party_size', String(val))
    vibrateShort()
    syncStructuredTags()
  }

  function onSelectScene(val) {
    if (state.generating) return
    if (!val || val === state.selectedScene) return
    state.selectedScene = val
    vibrateShort()
    syncStructuredTags()
  }

  function onSelectBudget(val) {
    if (state.generating) return
    if (!val || val === state.selectedBudget) return
    state.selectedBudget = val
    state.customBudget = ''
    vibrateShort()
    syncStructuredTags()
  }

  function onTapCustomBudgetField() {
    if (state.generating) return
    state.customBudgetFocus = true
  }

  function onCustomBudgetBlur() {
    state.customBudgetFocus = false
  }

  function onCustomBudgetInput(value) {
    if (state.generating) return
    const val = value != null ? value : ''
    const trimmed = String(val).trim()
    state.customBudget = val
    state.selectedBudget = trimmed || '不限'
    if (budgetSyncTimer) clearTimeout(budgetSyncTimer)
    budgetSyncTimer = setTimeout(() => {
      budgetSyncTimer = null
      syncStructuredTags()
    }, 400)
  }

  function clearCustomBudget() {
    if (state.generating) return
    state.customBudget = ''
    state.customBudgetFocus = false
    state.selectedBudget = '不限'
    syncStructuredTags()
  }

  function toggleOptionsDrawer() {
    state.showOptionsDrawer = !state.showOptionsDrawer
    vibrateShort()
  }

  function onToggleTaste(val) {
    if (state.generating) return
    if (!val) return
    const list = [...(state.selectedTastes || [])]
    const idx = list.indexOf(val)
    if (idx >= 0) list.splice(idx, 1)
    else list.push(val)
    state.selectedTastes = list
    state.selectedTastesMap = buildMap(list)
    syncStructuredTags()
  }

  function onToggleAvoid(val) {
    if (state.generating) return
    if (!val) return
    const list = [...(state.selectedAvoids || [])]
    const idx = list.indexOf(val)
    if (idx >= 0) list.splice(idx, 1)
    else list.push(val)
    state.selectedAvoids = list
    state.selectedAvoidsMap = buildMap(list)
    syncStructuredTags()
  }

  function toggleVoiceDrawer() {
    state.showVoiceDrawer = !state.showVoiceDrawer
  }

  /** 结构化偏好拆成 allergens / diseases / ingredients 三类（对应 dining.js:1753-1794） */
  async function syncStructuredTags() {
    const avoids = state.selectedAvoids || []
    const allergens = avoids.filter((a) => a.includes('过敏')).map((a) => a.replace('过敏', ''))
    const diseases = avoids
      .filter((a) => a.includes('病') || a.includes('痛风'))
      .map((a) => a.replace('少刺激', '').replace('低嘌呤', ''))
    const ingredients = avoids
      .filter((a) => !a.includes('过敏') && !a.includes('病') && !a.includes('痛风'))
      .map((a) => a.replace('不吃', ''))

    const tagsPayload = {
      peopleCount: state.selectedPeople,
      diningScene: state.selectedScene,
      budgetLevel: state.selectedBudget,
      tastePreferences: state.selectedTastes || [],
      avoidIngredients: ingredients,
      allergens,
      diseases
    }

    const mergedTags = { ...(state.accumulatedTags || {}), ...tagsPayload }
    state.accumulatedTags = mergedTags
    state.hasTags = true
    state.recommendationReady = true

    if (!state.sessionId) return
    try {
      const res = await customerApi.updateTags({
        sessionId: state.sessionId,
        openid: state.openid,
        tags: tagsPayload
      })
      if (res && res.accumulatedTags) {
        state.accumulatedTags = res.accumulatedTags
        state.hasTags = hasAnyTags(res.accumulatedTags)
        state.recommendationReady = true
      }
    } catch {
      /* 弱网或离线静默降级，不阻断顾客选餐流程 */
    }
  }

  function resetPreferences() {
    if (state.generating) return
    showModal({
      title: '清空偏好重置',
      content: '确定要清空本桌已收录的口味、忌口等偏好并重新录入吗？',
      confirmText: '清空重置'
    }).then(async (mRes) => {
      if (!mRes.confirm) return
      showLoading({ title: '正在清空...' })
      try {
        const res = await customerApi.resetTags({
          sessionId: state.sessionId,
          openid: state.openid
        })
        const tags = (res && res.accumulatedTags) || {}
        Object.assign(state, {
          accumulatedTags: tags,
          hasTags: false,
          recommendationReady: false,
          voiceText: '',
          result: null,
          selectedPeople: '',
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
        showToast({ title: '偏好已清空', icon: 'success' })
      } catch (err) {
        showToast({ title: err.message || '重置失败', icon: 'none' })
      } finally {
        hideLoading()
      }
    })
  }

  async function triggerRecommend() {
    if (state.generating) return
    if (state.diningStage === 'CHECKED_OUT' || !isTableAndPartyConfirmed()) {
      showTableAndPartyModal()
      showToast({ title: '请先选桌开台并确认就餐人数', icon: 'none' })
      return
    }
    state.generating = true
    try {
      const result = await customerApi.triggerRecommend({
        sessionId: state.sessionId,
        openid: state.openid
      })
      state.result = result
      state.recommendationReady = true
      showToast({ title: 'AI 菜单已生成！', icon: 'success' })
    } catch (err) {
      if (err && err.code === 429) {
        showModal({
          title: '推荐提示',
          content: (err.message || '今日智能点餐次数已达上限') + '。请稍后再试，或联系服务员协助。',
          showCancel: false,
          confirmText: '知道了'
        })
        return
      }
      showModal({
        title: '推荐提示',
        content: (err.message || '生成失败') + '。您可以直接重新生成，或清空偏好后重新录入。',
        confirmText: '清空重录',
        cancelText: '知道了'
      }).then((m) => {
        if (m.confirm) resetPreferences()
      })
    } finally {
      state.generating = false
    }
  }

  function adoptAiDish(dish) {
    if (!isTableAndPartyConfirmed() || state.diningStage === 'CHECKED_OUT') {
      showTableAndPartyModal()
      showToast({ title: '请先选桌并确认就餐人数', icon: 'none' })
      return
    }
    if (!dish) return
    const dishId = dish.dishId || dish.id
    updateCartItem(
      {
        id: dishId,
        name: dish.name,
        price: dish.price,
        specification: dish.specification || '',
        stock: 99
      },
      1,
      dish.specification
    )
    highlightAndScrollToDish(dishId)
    showToast({ title: `已加入点单: ${dish.name}`, icon: 'none' })
  }

  function adoptAllAiDishes() {
    if (!isTableAndPartyConfirmed() || state.diningStage === 'CHECKED_OUT') {
      showTableAndPartyModal()
      showToast({ title: '请先选桌并确认就餐人数', icon: 'none' })
      return
    }
    const result = state.result
    if (!result || !Array.isArray(result.recommendations)) return
    const cart = { ...state.cart }
    result.recommendations.forEach((r) => {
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
    recalculateCart(cart)
    showToast({ title: '已全选加入购物车！', icon: 'success' })
  }

  /* ===== 统一提交点单 / 结账 ===== */

  async function submitOrder() {
    if (state.submitting) return
    if (!isTableAndPartyConfirmed() || state.diningStage === 'CHECKED_OUT') {
      showTableAndPartyModal()
      showToast({ title: '请先选桌并确认就餐人数', icon: 'none' })
      return
    }
    const cartList = state.cartList
    if (!cartList || cartList.length === 0) {
      showToast({ title: '购物车为空，请先选菜', icon: 'none' })
      return
    }
    if (!state.sessionId) {
      if (state.tableId && state.diningStage !== 'CHECKED_OUT') await bindTable()
      if (!state.sessionId) {
        showToast({ title: '请先选择就餐桌台', icon: 'none' })
        state.tablePickerVisible = true
        return
      }
    }

    state.submitting = true
    showLoading({ title: '正在提交点单...' })
    try {
      const items = cartList.map((item) => ({
        dishId: Number(item.dishId),
        quantity: item.quantity,
        specification: item.specification || undefined
      }))
      await customerApi.submitOrder({
        sessionId: state.sessionId,
        openid: state.openid,
        items
      })
      recalculateCart({})
      state.cartPopupVisible = false
      state.activeTab = 'order'
      showToast({ title: '下单成功，已通知后厨制作！', icon: 'success' })
      await loadSessionStatus(true)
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
        resetCheckedOutSessionState()
      }
      showToast({ title: err.message || '提交失败', icon: 'none' })
    } finally {
      hideLoading()
      state.submitting = false
    }
  }

  function openCheckoutModal() {
    if (state.diningStage === 'CHECKED_OUT') {
      showToast({ title: '当前餐桌已完成结账', icon: 'none' })
      showTableAndPartyModal()
      return
    }
    if (!state.sessionId) {
      showToast({ title: '未找到有效就餐会话', icon: 'none' })
      return
    }
    if (state.diningStage !== 'SERVED') {
      const msg =
        state.diningStage === 'PENDING' || state.diningStage === 'COOKING'
          ? '🍳 菜品正在制作/上菜中，等菜上齐后方可结账'
          : '暂无待结账的已上齐菜品'
      showToast({ title: msg, icon: 'none', duration: 2500 })
      return
    }
    const itemMap = {}
    const orders = state.orders || []
    orders.forEach((order) => {
      if (order.status === 'CANCELLED') return
      if (Array.isArray(order.items)) {
        order.items.forEach((dish) => {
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
          itemMap[key].quantity += dish.quantity || 1
          itemMap[key].subtotal = (Number(itemMap[key].price) * itemMap[key].quantity).toFixed(2)
        })
      }
    })
    state.billItemList = Object.values(itemMap)
    state.checkoutModalVisible = true
  }

  function closeCheckoutModal() {
    state.checkoutModalVisible = false
  }

  function selectPayMethod(method) {
    state.checkoutPayMethod = method || 'wx'
  }

  async function confirmCheckout() {
    if (state.checkoutSubmitting) return
    if (!state.sessionId) {
      showToast({ title: '缺少就餐会话', icon: 'none' })
      return
    }
    if (state.diningStage !== 'SERVED') {
      showToast({ title: '菜品尚未全部上齐，无法结账', icon: 'none' })
      return
    }

    state.checkoutSubmitting = true
    showLoading({ title: '正在处理结账...' })
    try {
      const res = await customerApi.checkout({
        sessionId: state.sessionId,
        openid: state.openid,
        paymentMethod: state.checkoutPayMethod || 'wx'
      })

      stopStatusPolling()
      clearDiningSessionStorage()
      const paidAmount = state.grandTotalAmount || '0.00'

      Object.assign(state, {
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

      showModal({
        title: '买单成功',
        content: `感谢光临智味AI餐厅！您已成功结账 ¥${paidAmount}，桌位已释放。欢迎下次光临！`,
        showCancel: false,
        confirmText: '好的'
      }).finally(() => {
        redirectToOrderHistory()
      })
      return res
    } catch (err) {
      console.error('结账失败:', err)
      const errMsg = (err && err.message) || ''
      const isAlreadyPaidOrEnded =
        errMsg.includes('已结账') ||
        errMsg.includes('已买单') ||
        errMsg.includes('已清台') ||
        errMsg.includes('已结束') ||
        errMsg.includes('已释放') ||
        errMsg.includes('未处于就餐') ||
        errMsg.includes('不存在') ||
        errMsg.includes('已关闭')
      if (isAlreadyPaidOrEnded) {
        const origSessionId = state.sessionId
        resetCheckedOutSessionState()
        showToast({ title: '该餐桌已完成结账', icon: 'success' })
        redirectToOrderHistory()
        return { sessionId: origSessionId, sessionStatus: 'PAID' }
      }
      showToast({ title: err.message || '结账失败，请重试或联系服务员', icon: 'none' })
      throw err
    } finally {
      hideLoading()
      if (!destroyed) state.checkoutSubmitting = false
    }
  }

  function redirectToOrderHistory() {
    try {
      redirectTo('/pages/order-history/order-history')
    } catch {
      reLaunch('/pages/order-history/order-history')
    }
  }

  async function checkoutSession() {
    return confirmCheckout()
  }

  /* ===== 顾客留资弹窗 ===== */

  function openProfileModal() {
    state.profileModalVisible = true
    state.inputName = state.customerName || ''
    state.inputPhone = state.customerPhone || ''
    state.inputCount = state.dinerCount || 1
  }

  function closeProfileModal() {
    state.profileModalVisible = false
  }

  function onInputName(value) {
    state.inputName = value || ''
  }

  function onInputPhone(value) {
    state.inputPhone = value || ''
  }

  function onInputCount(value) {
    state.inputCount = value !== undefined ? value : ''
  }

  function onBlurCount(value) {
    let count = parseInt(value || state.inputCount || 1, 10)
    if (isNaN(count) || count < 1) count = 1
    if (count > 20) count = 20
    state.inputCount = count
  }

  function onMinusCount() {
    let count = parseInt(state.inputCount || 1, 10)
    if (isNaN(count) || count <= 1) count = 1
    else count -= 1
    state.inputCount = count
  }

  function onPlusCount() {
    let count = parseInt(state.inputCount || 1, 10)
    if (isNaN(count) || count < 1) count = 1
    else if (count < 20) count += 1
    state.inputCount = count
  }

  function selectQuickCount(count) {
    state.inputCount = Number(count) || 2
  }

  async function confirmProfile() {
    const name = String(state.inputName || '').trim()
    const phone = String(state.inputPhone || '').trim()
    const count = Math.max(1, Math.min(20, parseInt(state.inputCount || 1, 10) || 1))

    if (phone && !/^1[3-9]\d{9}$/.test(phone)) {
      showToast({ title: '请输入有效的11位手机号', icon: 'none' })
      return
    }

    saveProfile({ name, phone, dinerCount: count })
    const countStr = String(count)
    Object.assign(state, {
      customerName: name,
      customerPhone: phone,
      customerPhoneMasked: maskPhone(phone),
      dinerCount: count,
      inputCount: count,
      partySize: countStr,
      partySizeText: countStr + '人',
      selectedPartySize: countStr,
      memberCount: count,
      profileModalVisible: false
    })
    setString('customer_party_size', countStr)

    showToast({ title: '登记成功', icon: 'success' })

    if (state.diningStage !== 'CHECKED_OUT' && state.storeId && state.tableId && state.openid) {
      await bindTable()
    }
  }

  /* ===== 4. AI 悬浮管家 Copilot ===== */

  function toggleCopilot() {
    state.copilotVisible = !state.copilotVisible
    scrollCopilotToBottom()
  }

  function onCopilotInput(value) {
    state.copilotInput = value
  }

  function sendCopilotPreset(text) {
    if (!text) return
    state.copilotInput = text
    sendCopilotMessage()
  }

  function buildTypingAssistantMessage(fields) {
    const msg = {
      role: 'assistant',
      content: '',
      typing: true,
      html: '',
      ...(fields || {})
    }
    if (Array.isArray(msg.actionTrace)) {
      msg.actionTrace = msg.actionTrace.map((step) => ({ ...step, revealed: false }))
    }
    return msg
  }

  function playCopilotMessageAnimation(msgIndex, fullContent) {
    const fullText = String(fullContent == null ? '' : fullContent)
    typewriter.clear()
    const current = state.copilotMessages[msgIndex]
    const traceLen = current && Array.isArray(current.actionTrace) ? current.actionTrace.length : 0
    animState = { msgIndex, fullText }

    typewriter.play({
      traceCount: traceLen,
      text: fullText,
      onTraceStep: (stepIndex) => {
        const msg = state.copilotMessages[msgIndex]
        if (!msg) {
          finishCopilotAnimation(msgIndex, fullText)
          return
        }
        if (Array.isArray(msg.actionTrace)) {
          msg.actionTrace = msg.actionTrace.map((step, idx) => ({
            ...step,
            revealed: idx <= stepIndex
          }))
          const latestStep = msg.actionTrace[stepIndex]
          if (latestStep) {
            const phrase = phraseForTrace((latestStep.title || '') + ' ' + (latestStep.icon || ''))
            if (phrase) state.copilotThinkingText = phrase
          }
        }
        onceScrollCopilot()
      },
      onType: (partial) => {
        const msg = state.copilotMessages[msgIndex]
        if (!msg) {
          finishCopilotAnimation(msgIndex, fullText)
          return
        }
        msg.content = partial
        // 打字过程中持续跟随滚动（对齐小程序 dining.js:2693-2701 的 scrollFlip 翻转）：
        // 翻转 target 值才能让 scroll-into-view 的 watcher 在值不变时也重新触发，
        // 否则长回复打字期间列表停在原位，打完才突然滚到底。
        typewriterScrollFlip = !typewriterScrollFlip
        state.copilotScrollTarget = typewriterScrollFlip ? 'copilot-bottom-anchor' : ''
      },
      onFinish: () => finishCopilotAnimation(msgIndex, fullText)
    })
  }

  function onceScrollCopilot() {
    scrollCopilotToBottom()
  }

  function finishCopilotAnimation(msgIndex, fullText) {
    typewriter.clear()
    animState = null
    copilotBusy = false
    const msg = state.copilotMessages[msgIndex]
    if (!msg) return
    msg.content = fullText
    msg.typing = false
    msg.html = parseMarkdown(fullText || '')
    if (Array.isArray(msg.actionTrace)) {
      msg.actionTrace = msg.actionTrace.map((step) => ({ ...step, revealed: true }))
    }
    scrollCopilotToBottom()
  }

  function abortCopilotAnimation(applyFullText) {
    const anim = animState
    typewriter.clear()
    animState = null
    copilotBusy = false
    if (anim && applyFullText) finishCopilotAnimation(anim.msgIndex, anim.fullText)
  }

  function startThinkingRotation(question) {
    const phrases = pickThinkingPhrases(question)
    typewriter.startRotation({
      phrases,
      interval: 1800,
      onPhrase: (phrase) => {
        state.copilotThinkingText = phrase
      }
    })
  }

  function stopThinkingRotation() {
    typewriter.stopRotation()
  }

  function pushAssistantPlain(text) {
    state.copilotMessages.push({
      role: 'assistant',
      content: text,
      html: parseMarkdown(text)
    })
  }

  async function sendCopilotMessage() {
    const query = String(state.copilotInput || '').trim()
    if (!query || state.copilotLoading || copilotBusy) return

    if (state.diningStage === 'CHECKED_OUT') {
      showToast({ title: '当前就餐已结账，请重新选桌开台', icon: 'none' })
      showTableAndPartyModal()
      return
    }

    if (!state.sessionId) {
      if (state.tableId && state.diningStage !== 'CHECKED_OUT') await bindTable()
      if (!state.sessionId) {
        showToast({ title: '请先选择就餐桌位', icon: 'none' })
        showTableAndPartyModal()
        return
      }
    }

    state.copilotMessages.push({ role: 'user', content: query })
    state.copilotInput = ''
    state.copilotLoading = true
    scrollCopilotToBottom()
    copilotBusy = true
    startThinkingRotation(query)

    try {
      const cartItems = Object.values(state.cart || {}).map((i) => ({
        dishId: i.dishId,
        dishName: i.name,
        price: i.price,
        quantity: i.quantity,
        specification: i.specification || ''
      }))

      const res = await customerApi.copilotChat({
        sessionId: state.sessionId,
        openid: state.openid,
        storeId: Number(state.storeId) || 1,
        tableId: Number(state.tableId) || 1,
        tableNumber: state.tableNumber,
        message: query,
        cart: cartItems,
        clarificationContext: state.clarificationContext || undefined
      })

      state.clarificationContext = res && res.clarificationContext ? res.clarificationContext : null
      if (res && res.suggestionChips && res.suggestionChips.length > 0) {
        state.suggestionChips = res.suggestionChips
      }

      const reply = res.reply || '已收到您的诉求。'
      const card = res.actionCard || null
      const isDirectAdd =
        card &&
        (card.action === 'CART_ADD' ||
          (card.action === 'CART_UPDATE' && (card.delta || 0) > 0 && card.requireConfirm !== true))
      const isAutoOrder = Boolean(
        (card && card.autoSubmit === true) ||
        /(并下单|直接下单|立刻下单|立刻提交|自动下单|帮我下单)/.test(query)
      )

      if (isDirectAdd && card.dishId) {
        if (!isTableAndPartyConfirmed() || state.diningStage === 'CHECKED_OUT') {
          showTableAndPartyModal()
          const tableTip = '请先绑定餐桌并确认就餐人数，即可为您将菜品加入购物车~'
          copilotBusy = false
          state.copilotLoading = false
          pushAssistantPlain(tableTip)
          showToast({ title: '请先选桌并确认就餐人数', icon: 'none' })
          return
        }
        const id = String(card.dishId)
        const cart = { ...state.cart }
        const cur = cart[id] ? cart[id].quantity : 0
        const targetQty = card.targetQty != null ? card.targetQty : cur + (card.delta || 1)
        const existing = cart[id] || {}
        cart[id] = {
          dishId: card.dishId,
          name: card.dishName || existing.name || '菜品',
          price: Number(card.unitPrice != null ? card.unitPrice : existing.price || 0),
          imageUrl: existing.imageUrl || '',
          specification: card.specification || existing.specification || '',
          quantity: targetQty
        }
        recalculateCart(cart)
        highlightAndScrollToDish(card.dishId)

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
        const actionTrace = formatActionTrace(res.actionTrace || defaultTrace)

        if (isAutoOrder) {
          if (!isTableAndPartyConfirmed() || state.diningStage === 'CHECKED_OUT') {
            showToast({ title: '请先选桌开台并确认就餐人数', icon: 'none' })
            showTableAndPartyModal()
            return
          }
          const submitItems = Object.values(cart)
            .filter((i) => i.quantity > 0)
            .map((i) => ({
              dishId: Number(i.dishId),
              quantity: i.quantity,
              specification: i.specification || undefined
            }))

          let submitRes = {}
          try {
            submitRes = await customerApi.submitOrder({
              sessionId: state.sessionId,
              openid: state.openid,
              items: submitItems
            })
          } catch (subErr) {
            console.error('自动提交点单失败:', subErr)
          }

          const savedCart = { ...cart }
          recalculateCart({})
          await loadSessionStatus(true)

          const batchNumber =
            (state.orders && state.orders.length) || (submitRes && submitRes.recordId) || 1
          const orderBatchCard = {
            title: `点单已送达后厨 (批次 #${batchNumber})`,
            orderId: (submitRes && (submitRes.recordId || submitRes.orderId)) || batchNumber,
            batchNumber,
            status: 'PENDING',
            statusDesc: '待接单 · 制作中',
            items: submitItems.map((si) => {
              const itemInfo = savedCart[String(si.dishId)] || {}
              return {
                dishId: si.dishId,
                name: itemInfo.name || card.dishName || '精品菜品',
                quantity: si.quantity,
                specification: itemInfo.specification || card.specification || '',
                price: itemInfo.price != null ? itemInfo.price : Number(card.unitPrice || 0)
              }
            }),
            totalAmount:
              submitRes && submitRes.totalAmount != null
                ? Number(submitRes.totalAmount).toFixed(2)
                : card.unitPrice
                  ? (Number(card.unitPrice) * (card.delta || targetQty)).toFixed(2)
                  : '0.00'
          }
          const structuredCard = {
            badge: '下单',
            title: card.dishName || '菜品已下单',
            meta: `数量: ${card.delta || targetQty} 份 · 批次 #${batchNumber}`
          }

          const autoOrderReply =
            reply || `已为您成功添加【${card.dishName}】并自动提交点单！后厨正在备菜中。`
          const assistantMsg = buildTypingAssistantMessage({
            actionTrace,
            structuredCard,
            orderBatchCard
          })
          if (res.clarificationOptions && res.clarificationOptions.length > 0) {
            assistantMsg.clarificationOptions = res.clarificationOptions
          }
          state.copilotMessages.push(assistantMsg)
          state.currentActionCard = null
          state.highlightDishId = card.dishId
          state.copilotLoading = false
          scrollCopilotToBottom()
          playCopilotMessageAnimation(state.copilotMessages.length - 1, autoOrderReply)

          showToast({ title: '点单已送达后厨！', icon: 'success' })
          scheduleHighlightClear(card.dishId)
          return
        }

        // 普通加菜（未指示自动下单）
        const structuredCard = {
          badge: '加购',
          title: card.dishName || '菜品已加购',
          meta: `单价: ¥${card.unitPrice != null ? card.unitPrice : 0} · 调整: +${card.delta || targetQty} 份`
        }
        const assistantMsg = buildTypingAssistantMessage({ actionTrace, structuredCard })
        if (res.clarificationOptions && res.clarificationOptions.length > 0) {
          assistantMsg.clarificationOptions = res.clarificationOptions
        }
        state.copilotMessages.push(assistantMsg)
        state.currentActionCard = null
        state.highlightDishId = card.dishId
        state.copilotLoading = false
        scrollCopilotToBottom()
        playCopilotMessageAnimation(state.copilotMessages.length - 1, reply)

        showToast({ title: '已添加: ' + (card.dishName || '菜品'), icon: 'success' })
        scheduleHighlightClear(card.dishId)
        return
      }

      if (
        !card &&
        /(提交点单|去下单|并下单|直接下单|帮我下单|立即下单)/.test(query) &&
        state.cartCount > 0
      ) {
        const submitItems = state.cartList.map((item) => ({
          dishId: Number(item.dishId),
          quantity: item.quantity,
          specification: item.specification || undefined
        }))
        let submitRes = {}
        try {
          submitRes = await customerApi.submitOrder({
            sessionId: state.sessionId,
            openid: state.openid,
            items: submitItems
          })
        } catch (subErr) {
          console.error('自动提交点单失败:', subErr)
        }
        const savedCartList = [...state.cartList]
        recalculateCart({})
        await loadSessionStatus(true)
        const batchNumber =
          (state.orders && state.orders.length) || (submitRes && submitRes.recordId) || 1
        const orderBatchCard = {
          title: `点单已送达后厨 (批次 #${batchNumber})`,
          orderId: (submitRes && (submitRes.recordId || submitRes.orderId)) || batchNumber,
          batchNumber,
          status: 'PENDING',
          statusDesc: '待接单 · 制作中',
          items: savedCartList,
          totalAmount:
            submitRes && submitRes.totalAmount != null
              ? Number(submitRes.totalAmount).toFixed(2)
              : state.cartTotal
        }
        const actionTrace = formatActionTrace([
          `🛒 校验购物车菜品: 共 ${savedCartList.length} 种`,
          `🧾 自动提交点单: 批次 #${batchNumber}`
        ])
        const batchReply = '已为您将购物车中所有菜品自动提交后厨点单！后厨正在加急备菜。'
        state.copilotMessages.push(buildTypingAssistantMessage({ actionTrace, orderBatchCard }))
        state.copilotLoading = false
        scrollCopilotToBottom()
        playCopilotMessageAnimation(state.copilotMessages.length - 1, batchReply)
        showToast({ title: '点单已送达后厨！', icon: 'success' })
        return
      }

      // 减菜 / 退菜 / 其他意图展示
      const formattedTrace = res.actionTrace ? formatActionTrace(res.actionTrace) : null
      const assistantMsg = buildTypingAssistantMessage({})
      if (formattedTrace && formattedTrace.length > 0) assistantMsg.actionTrace = formattedTrace
      if (res && res.serviceCard) assistantMsg.serviceCard = res.serviceCard
      if (res && res.recommendationCard) assistantMsg.recommendationCard = res.recommendationCard
      if (res && res.clarificationOptions && res.clarificationOptions.length > 0) {
        assistantMsg.clarificationOptions = res.clarificationOptions
      }
      state.copilotMessages.push(assistantMsg)
      state.currentActionCard = card
      state.copilotLoading = false
      scrollCopilotToBottom()
      playCopilotMessageAnimation(state.copilotMessages.length - 1, reply)
    } catch (err) {
      const fallbackCard = {
        type: 'DEGRADATION_FALLBACK',
        title: '服务暂时繁忙',
        tip: 'AI 管家遇到网络波动或服务繁忙，您可以重试或通过以下方式继续：',
        lastQuery: query
      }
      const fallbackText = '抱歉，服务繁忙：' + (err.message || '请稍候再试')
      copilotBusy = false
      state.copilotMessages.push({
        role: 'assistant',
        content: fallbackText,
        html: parseMarkdown(fallbackText),
        fallbackCard
      })
      state.lastFailedCopilotQuery = query
      state.copilotLoading = false
      scrollCopilotToBottom()
    } finally {
      stopThinkingRotation()
    }
  }

  function scheduleHighlightClear(dishId) {
    if (highlightTimer) clearTimeout(highlightTimer)
    highlightTimer = setTimeout(() => {
      highlightTimer = null
      if (state.highlightDishId === dishId) state.highlightDishId = null
    }, 3500)
  }

  async function confirmCopilotActionCard() {
    const card = state.currentActionCard
    if (!card) return
    if (
      state.diningStage === 'CHECKED_OUT' ||
      (!isTableAndPartyConfirmed() && (state.tableAndPartyModalVisible || state.tablePickerVisible))
    ) {
      showTableAndPartyModal()
      showToast({ title: '请先选桌开台并确认就餐人数', icon: 'none' })
      return
    }
    if (card.action === 'DISH_RETURN_REQUEST') {
      await submitReturnFromCard(card)
      return
    }
    if (card.action === 'CART_CLEAR') {
      clearCart()
      state.currentActionCard = null
      pushAssistantPlain('✅ 购物车已为您成功清空。')
      showToast({ title: '购物车已清空', icon: 'success' })
      return
    }
    executeCopilotAction(card)
  }

  function cancelCopilotActionCard() {
    state.currentActionCard = null
    pushAssistantPlain('好的，已取消本次菜品调整。')
  }

  function executeCopilotAction(card) {
    if (!card || !card.dishId) return
    if (state.diningStage === 'CHECKED_OUT') {
      showTableAndPartyModal()
      showToast({ title: '当前就餐已结账，请重新选桌开台', icon: 'none' })
      return
    }
    if (
      !isTableAndPartyConfirmed() &&
      (state.tableAndPartyModalVisible || state.tablePickerVisible)
    ) {
      showTableAndPartyModal()
      showToast({ title: '请先选桌开台并确认就餐人数', icon: 'none' })
      return
    }
    const id = String(card.dishId)
    const cart = { ...state.cart }
    const cur = cart[id] ? cart[id].quantity : 0
    const targetQty = card.targetQty != null ? card.targetQty : Math.max(0, cur + (card.delta || 0))

    if (targetQty <= 0) {
      delete cart[id]
    } else {
      const existing = cart[id] || {}
      cart[id] = {
        dishId: card.dishId,
        name: card.dishName || existing.name || '菜品',
        price: Number(card.unitPrice != null ? card.unitPrice : existing.price || 0),
        imageUrl: existing.imageUrl || '',
        specification: card.specification || existing.specification || '',
        quantity: targetQty
      }
    }
    recalculateCart(cart)
    highlightAndScrollToDish(card.dishId)

    const updatedQtyText = `✅ 已成功为您将【${card.dishName}】份数修改为 ${targetQty} 份！`
    state.currentActionCard = null
    state.highlightDishId = card.dishId
    pushAssistantPlain(updatedQtyText)
    showToast({ title: '已更新购物车', icon: 'success' })
    scheduleHighlightClear(card.dishId)
  }

  function onAddRecommendedDish(payload) {
    if (!isTableAndPartyConfirmed() || state.diningStage === 'CHECKED_OUT') {
      showTableAndPartyModal()
      showToast({ title: '请先选桌并确认就餐人数', icon: 'none' })
      return
    }
    const ds = payload || {}
    if (!ds.dishId) return
    const dish = {
      id: Number(ds.dishId),
      name: ds.name || '推荐菜品',
      price: Number(ds.price || 0),
      imageUrl: ds.imageUrl || '',
      stock: 99
    }
    updateCartItem(dish, 1)
    highlightAndScrollToDish(dish.id)
    showToast({ title: '已加购: ' + dish.name, icon: 'success' })
  }

  function onSelectClarificationOption(option) {
    if (!option) return Promise.resolve()
    state.copilotInput = option
    return sendCopilotMessage()
  }

  function retryLastCopilotMessage(query) {
    const q = query || state.lastFailedCopilotQuery
    if (!q) return Promise.resolve()
    state.copilotInput = q
    return sendCopilotMessage()
  }

  function goToMenuTab() {
    state.activeTab = 'menu'
    state.copilotVisible = false
  }

  function callWaiter() {
    callWaiterService()
  }

  function highlightAndScrollToDish(dishId) {
    if (!dishId) return
    const numDishId = Number(dishId)
    const categories = state.categories || []
    let targetCatIdx = -1
    for (let c = 0; c < categories.length; c += 1) {
      const cat = categories[c]
      if (cat.dishes && cat.dishes.some((d) => Number(d.id || d.dishId) === numDishId)) {
        targetCatIdx = c
        break
      }
    }
    state.highlightDishId = dishId
    if (targetCatIdx !== -1 && targetCatIdx !== state.currentCategoryIndex) {
      state.currentCategoryIndex = targetCatIdx
      state.currentDishes = (categories[targetCatIdx] && categories[targetCatIdx].dishes) || []
    }
    retriggerScroll('dishScrollTarget', `dish-${dishId}`)
    scheduleHighlightClear(dishId)
  }

  async function submitReturnFromCard(card) {
    try {
      await customerApi.requestDishReturn({
        sessionId: state.sessionId,
        storeId: Number(state.storeId) || 1,
        tableId: Number(state.tableId) || 1,
        tableNumber: state.tableNumber,
        orderId: card.orderId,
        dishId: card.dishId,
        dishName: card.dishName,
        quantity: Math.abs(card.delta || 1),
        refundAmount: card.refundAmount != null ? card.refundAmount : 0,
        reason: card.reason || '顾客通过智能管家申请退菜'
      })
      const text = `已为您向服务员台提交【${card.dishName}】退菜申请工单，服务员正前往处理！`
      state.currentActionCard = null
      pushAssistantPlain(text)
      showToast({ title: '退菜申请已发出', icon: 'success' })
    } catch (err) {
      showToast({ title: err.message || '退菜申请失败', icon: 'none' })
    }
  }

  function onBatchCardReturn(batch) {
    const firstItem = (batch.items && batch.items[0]) || {}
    state.currentActionCard = {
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
    scrollCopilotToBottom()
  }

  function onCopilotSettings() {
    showToast({ title: '智味 AI 伙伴运行中 (实时链路)', icon: 'none' })
  }

  function cancelServiceCall(eventId) {
    state.copilotMessages = (state.copilotMessages || []).map((msg) => {
      if (msg.serviceCard && (!eventId || String(msg.serviceCard.eventId) === String(eventId))) {
        return {
          ...msg,
          serviceCard: { ...msg.serviceCard, status: 'CANCELLED', statusDesc: '已取消呼叫' }
        }
      }
      return msg
    })
    showToast({ title: '已取消服务呼叫', icon: 'none' })
    if (eventId) {
      customerApi
        .cancelService({
          eventId,
          sessionId: state.sessionId,
          storeId: Number(state.storeId) || 1,
          tableNumber: state.tableNumber
        })
        .catch((err) => {
          console.warn('取消服务呼叫服务端同步失败 (本地已置为取消):', err)
        })
    }
  }

  /* ===== Copilot 语音（长按录音 → ASR → 自动发送）===== */

  function clearCopilotTimer() {
    if (copilotTimer) {
      clearInterval(copilotTimer)
      copilotTimer = null
    }
  }

  function startCopilotRecord() {
    if (state.diningStage === 'CHECKED_OUT') {
      showToast({ title: '当前就餐已结账，请重新选桌开台', icon: 'none' })
      showTableAndPartyModal()
      return
    }
    copilotPendingStop = false
    copilotPendingCancel = false
    doStartCopilotRecord()
  }

  function doStartCopilotRecord() {
    if (state.diningStage === 'CHECKED_OUT') {
      showTableAndPartyModal()
      return
    }
    state.copilotRecording = true
    state.copilotRecordDuration = 0
    state.copilotRecordCancelling = false
    clearCopilotTimer()
    copilotTimer = setInterval(() => {
      if (state.copilotRecording) state.copilotRecordDuration += 1
    }, 1000)

    if (!(voiceRecorder.isSupported() && canTranscode())) {
      clearCopilotTimer()
      state.copilotRecording = false
      showToast({ title: '当前设备不支持录音，请改用文字输入', icon: 'none' })
      return
    }

    voiceRecorder.start(
      'copilot',
      { duration: 30000 },
      {
        onStart: () => {
          state.copilotRecording = true
          if (copilotPendingStop) {
            copilotPendingStop = false
            voiceRecorder.stop()
          } else if (copilotPendingCancel) {
            copilotPendingCancel = false
            voiceRecorder.cancel()
          }
        },
        onStop: (res) => {
          copilotPendingStop = false
          clearCopilotTimer()
          state.copilotRecording = false
          state.copilotRecordDuration = 0
          handleCopilotVoiceStop(res)
        },
        onError: (err) => {
          copilotPendingStop = false
          clearCopilotTimer()
          state.copilotRecording = false
          state.copilotRecordDuration = 0
          state.copilotRecordCancelling = false
          console.warn('[CopilotVoice] 录音错误:', err)
          // 与「AI 配餐」页（:1773）保持一致：透出 recorder 给出的真实原因
          // （"麦克风权限被拒绝…" / "无法访问麦克风…" / "录音初始化失败"）。
          // 统一盖成一句话，真机上的失败就分不清是权限、硬件还是转码，永远修不好。
          showToast({ title: (err && err.message) || '录音未成功，请重试', icon: 'none' })
        },
        onCancel: () => {
          copilotPendingStop = false
          copilotPendingCancel = false
          clearCopilotTimer()
          state.copilotRecording = false
          state.copilotRecordDuration = 0
          state.copilotRecordCancelling = false
          showToast({ title: '已取消录音', icon: 'none' })
        }
      }
    )
  }

  function stopCopilotRecord() {
    copilotPendingStop = true
    clearCopilotTimer()
    voiceRecorder.stop()
    if (copilotHealTimer) clearTimeout(copilotHealTimer)
    copilotHealTimer = setTimeout(() => {
      copilotHealTimer = null
      if (state.copilotRecording && !voiceRecorder.isRecording()) {
        state.copilotRecording = false
        state.copilotRecordDuration = 0
      }
    }, 1500)
  }

  function cancelCopilotRecord() {
    copilotPendingCancel = true
    clearCopilotTimer()
    voiceRecorder.cancel()
    state.copilotRecording = false
    state.copilotRecordDuration = 0
    state.copilotRecordCancelling = false
  }

  async function handleCopilotVoiceStop(res) {
    clearCopilotTimer()
    if (state.copilotRecordCancelling) {
      state.copilotRecording = false
      state.copilotRecordDuration = 0
      state.copilotRecordCancelling = false
      showToast({ title: '已取消录音', icon: 'none' })
      return
    }
    state.copilotRecording = false
    state.copilotRecordDuration = 0

    if (!res || (res.duration != null && res.duration < 800) || !res.blob || res.blob.size === 0) {
      showToast({ title: '说话时间太短，请长按录音（至少0.8秒）', icon: 'none' })
      return
    }
    const blob = res && res.blob
    if (blob && blob.size > 0) {
      showLoading({ title: '识别语音中...' })
      try {
        const token = customerTokenValue()
        const wavBlob = await blobToWav16kMono(blob)
        const data = await uploadFile({
          base: API_BASE,
          path: '/customer/session/voice',
          file: wavBlob,
          name: 'file',
          filename: 'voice.wav',
          formData: { sessionId: state.sessionId || '', openid: state.openid || '' },
          token
        })
        const text = (data && (data.parsedText || data.text)) || ''
        if (text && String(text).trim()) {
          state.copilotInput = String(text).trim()
          sendCopilotMessage()
        } else {
          showToast({ title: '未识别出有效内容', icon: 'none' })
        }
      } catch (err) {
        console.warn('[CopilotVoice] 语音识别失败:', err)
        showToast({ title: '语音识别失败，请重试', icon: 'none' })
      } finally {
        hideLoading()
      }
    } else {
      // 无有效音频：按小程序离线兜底派发
      state.copilotInput = '帮我倒水'
      sendCopilotMessage()
    }
  }

  return {
    ...toRefs(state),
    // 生命周期
    initDining,
    handleShow,
    handleHide,
    cleanup,
    // 桌台会话
    fetchStoreTables,
    checkAndRestoreActiveSession,
    restoreSession,
    loadSessionStatus,
    bindTable,
    switchTableTo,
    resetCheckedOutSessionState,
    clearDiningSessionStorage,
    startStatusPolling,
    stopStatusPolling,
    isTableAndPartyConfirmed,
    // 开台/人数
    showTableAndPartyModal,
    closeTableAndPartyModal,
    onSelectModalTable,
    onSelectModalDiners,
    confirmTableAndParty,
    onConfirmTablePicker,
    selectPresetTable,
    openPartySizeModal,
    closePartySizeModal,
    onSelectPartySize,
    // 导航
    switchTab,
    onExitTable,
    goOrderHistory,
    goWaiterEntry,
    callWaiterService,
    openManualTableModal,
    closeManualTableModal,
    onManualTableInput,
    confirmManualTable,
    // 菜单购物车
    fetchMenuDishes,
    selectCategory,
    addToCart,
    decFromCart,
    updateCartItem,
    recalculateCart,
    toggleCartPopup,
    clearCart,
    // AI
    initRecorder,
    startRecord,
    stopRecord,
    cancelRecord,
    onVoiceInput,
    clearVoice,
    appendAiQuickChip,
    submitVoiceText,
    applyVoiceResponse,
    onSelectPeople,
    onSelectScene,
    onSelectBudget,
    onTapCustomBudgetField,
    onCustomBudgetBlur,
    onCustomBudgetInput,
    clearCustomBudget,
    toggleOptionsDrawer,
    onToggleTaste,
    onToggleAvoid,
    toggleVoiceDrawer,
    syncStructuredTags,
    resetPreferences,
    triggerRecommend,
    adoptAiDish,
    adoptAllAiDishes,
    // 下单/结账
    submitOrder,
    openCheckoutModal,
    closeCheckoutModal,
    selectPayMethod,
    confirmCheckout,
    checkoutSession,
    // 留资
    openProfileModal,
    closeProfileModal,
    onInputName,
    onInputPhone,
    onInputCount,
    onBlurCount,
    onMinusCount,
    onPlusCount,
    selectQuickCount,
    confirmProfile,
    // Copilot
    toggleCopilot,
    onCopilotInput,
    sendCopilotPreset,
    sendCopilotMessage,
    confirmCopilotActionCard,
    cancelCopilotActionCard,
    executeCopilotAction,
    onAddRecommendedDish,
    onSelectClarificationOption,
    retryLastCopilotMessage,
    goToMenuTab,
    callWaiter,
    highlightAndScrollToDish,
    onBatchCardReturn,
    onCopilotSettings,
    cancelServiceCall,
    startCopilotRecord,
    stopCopilotRecord,
    cancelCopilotRecord
  }
})
