<script setup>
/**
 * 服务员·代客语音点餐 —— 对应小程序 pages/voice-recommend/voice-recommend.{wxml,js}。
 *
 * 转写对照（小节号与 voice-recommend.wxml 一致）：
 *  1. 顶部服务员状态栏（身份 + 实时在线 + 重置当前）           wxml:2-11
 *  1.5 实时事件卡片（推荐就绪 / 顾客自助点单）                  wxml:13-34
 *  2. 模式切换（常规推荐 / 多人配菜）                           wxml:36-40
 *  3. 配置输入区：语音识别 / 手机号长期记忆 / 现场拍照 /
 *     常规表单 / 多人配菜表单 / 提交重置                       wxml:42-330
 *  4. Agent Pipeline 加载态（6 步进度条）                       wxml:332-364
 *  5. 推荐结果（场景感知 / 顾客画像 / 开场话术 / 菜品列表与采纳） wxml:366-518
 *
 * 平台差异（详见报告）：
 *  - 长按录音：wx.getRecorderManager（touchstart/end）→ useVoiceRecorder + pointer 事件；
 *    浏览器不具备录音/转码能力、或权限被拒、或转写失败时**自动降级到文字输入**
 *  - 录音上传：wx.uploadFile → useVoiceRecorder.finishAndTranscribe（16k 单声道 WAV）
 *  - 拍照：wx.chooseImage → <input type="file" capture="environment"> + ObjectURL 预览
 *  - 多人模式 picker → overlay.showActionSheet
 *  - 实时推送：wx.connectSocket/waiterSocket → useWaiterSocket（事件在页内处理）
 *  - 小程序 onLoad 里"桌码参数 → 跳顾客点餐"依赖 options.q/scene（小程序码专有），
 *    H5 无对应入口，故未移植
 */
import { ref, computed, onMounted, onUnmounted, nextTick } from 'vue'
import AppNavBar from '../components/AppNavBar.vue'
import AppScrollView from '../components/AppScrollView.vue'
import { useAuthStore } from '../stores/auth'
import { useWaiterSocket } from '../composables/useWaiterSocket'
import { useVoiceRecorder } from '../composables/useVoiceRecorder'
import api, { API_BASE } from '../api/client'
import { uploadFile } from '../platform/upload'
import {
  getCustomerProfileByPhone,
  previewVoiceTags,
  submitWaiterFeedback,
  updateWaiterProfile
} from '../api/waiter'
import {
  showToast,
  showLoading,
  hideLoading,
  showModal,
  showActionSheet
} from '../platform/overlay'
import { setClipboardData } from '../platform/clipboard'
import { reLaunch, navigateBack } from '../platform/nav'
import { setStaffUser } from '../platform/storage'
import '../styles/pages/voice-recommend/voice-recommend.css'

const auth = useAuthStore()

/* ===== 静态配置项（对齐 voice-recommend.js:58-70）===== */
const PEOPLE_OPTIONS = ['1', '2', '3-4', '5+']
const SCENE_OPTIONS = ['便餐', '约会', '商务', '家庭', '朋友聚餐']
const TASTE_OPTIONS = ['辣', '清淡', '甜', '咸', '爱吃酸', '爱吃麻', '不爱甜', '喜欢嫩', '无偏好']
const BUDGET_OPTIONS = ['实惠', '中等', '高端', '不限']
const BUDGET_OPTIONS_NO_ALL = ['实惠', '中等', '高端']
const DIETARY_OPTIONS = ['无', '素食', '低脂', '高蛋白']
const MEAL_TIME_OPTIONS = ['早餐', '午餐', '晚餐', '夜宵']
const GUEST_AVOID_OPTIONS = ['辣', '香菜', '葱', '蒜', '牛肉', '羊肉']
const GUEST_ALLERGEN_OPTIONS = ['花生', '海鲜', '鸡蛋', '牛奶']
const GUEST_DISEASE_OPTIONS = ['痛风', '糖尿病', '高血压', '胃病', '术后']
const GUEST_LIFESTYLE_OPTIONS = ['清真', '素食', 'Keto', '减脂']
const GUEST_TASTE_OPTIONS = ['爱吃酸', '爱吃麻', '不爱甜', '喜欢嫩', '要下饭', '要清淡']
const AGENT_STEPS = ['语音理解', '场景感知', '用户画像', '菜品匹配', '高毛利重排', '推荐话术']

/** 对应 wxml:64 的 AI 提取按钮内联样式（rpx→px 按 1/2 折算） */
const PARSE_BTN_STYLE =
  'margin-top: 8px; background: linear-gradient(135deg, #409eff, #2f80ed); color: white; border: none; font-size: 12px; padding: 5px 12px; border-radius: 15px; line-height: 1.5; font-weight: 500;'

/* ===== 录音能力（浏览器不具备时 supported=false，触发文字输入降级）===== */
const voice = useVoiceRecorder({ caller: 'waiter-voice', duration: 30000 })
const voiceSupported = voice.supported
const unsupportedReason = voice.unsupportedReason
const isRecording = voice.isRecording
const isTranscribing = voice.isTranscribing

/* ===== 基础认证及状态（对应 data）===== */
const userInfo = computed(() => auth.staffUser || null)
const voiceText = ref('')
const processing = ref(false)
const loading = ref(false)
const currentStep = ref(0)
const result = ref(null)
const recordId = ref(null)
const latestTableEvent = ref(null)
const latestOrder = ref(null)
const orderTotalQty = ref(0)
const adoptedDishes = ref({})
const adoptQtys = ref({})

/** 麦克风降级标记：一旦置位，话筒区提示改用文字输入 */
const textFallback = ref(false)
const voiceTextareaRef = ref(null)

/* ===== 模式及现场照片 ===== */
const mode = ref('single')
const phone = ref('')
const historyProfile = ref(null)
const phoneLoading = ref(false)
const sceneImageFile = ref(null)
const sceneImagePath = ref('')
const sceneInputRef = ref(null)

/* ===== 常规模式表单状态 ===== */
const peopleCount = ref('')
const diningScene = ref('')
const mealTime = ref('')
const budgetLevel = ref('')
const dietaryRestriction = ref('')
const tastePreferences = ref([])
const avoidIngredients = ref([])
const allergens = ref([])
const diseases = ref([])
const tastePreferencesActive = ref({})
const avoidIngredientsActive = ref({})
const allergensActive = ref({})
const diseasesActive = ref({})

/* ===== 多人配菜状态 ===== */
const guests = ref([])
const activeGuestIndex = ref(0)
const EMPTY_GUEST = {
  name: '',
  _avoidActive: {},
  _allergenActive: {},
  _diseaseActive: {},
  _lifestyleActive: {},
  _tasteActive: {}
}
const activeGuest = computed(() => guests.value[activeGuestIndex.value] || EMPTY_GUEST)

/* ===== 个人信息绑定弹窗（对应 data.showProfileModal / editRealName / editPhone）===== */
const showProfileModal = ref(false)
const editRealName = ref('')
const editPhone = ref('')
const savingProfile = ref(false)

/* ===== 定时器 / 录音会话临时态 ===== */
let phoneQueryTimer = null
let stepTimer = null
let pressing = false
let pendingStop = false

/* ===== 实时通道（对应 connectWaiterRealtime / closeWaiterRealtime）===== */
const storeId = computed(
  () => (userInfo.value && (userInfo.value.storeId || userInfo.value.store_id)) || 1
)
const {
  state: realtimeState,
  connect: connectRealtime,
  close: closeRealtime
} = useWaiterSocket({
  storeId: storeId.value,
  token: auth.staffToken,
  onEvent: (event) => handleWaiterRealtimeEvent(event)
})
const isRealtimeOnline = computed(
  () => realtimeState.value === 'connected' || realtimeState.value === 'subscribed'
)

/* ===== 结果派生（避免模板空指针）===== */
const userProfile = computed(() => (result.value && result.value.userProfile) || {})
const hasPreferences = computed(() => {
  const list = userProfile.value.possiblePreferences
  return !!(list && list.length)
})
const historyHasTags = computed(() => {
  const p = historyProfile.value
  if (!p) return false
  return !!(
    (p.historyTastes || []).length ||
    (p.consolidatedAvoids || []).length ||
    (p.consolidatedAllergens || []).length ||
    (p.consolidatedDiseases || []).length ||
    (p.consolidatedDietLifestyles || []).length
  )
})
const micLabel = computed(() => {
  if (isTranscribing.value) return '语音识别中...'
  if (isRecording.value) return '正在聆听，请描述顾客偏好...'
  // 区分"硬性不支持"与"上一次失败"：后者仍可长按重试，文案不能误导为"无法录音"
  if (!voiceSupported.value) return '当前环境无法录音，请使用下方文字输入'
  if (textFallback.value) return '上次录音未成功，可长按重试或改用文字输入'
  return '长按说话，通过语音描述顾客要求'
})

function rankText(rank) {
  if (rank === 1) return '🥇'
  if (rank === 2) return '🥈'
  if (rank === 3) return '🥉'
  return '#' + rank
}

function dishScriptFor(dishId) {
  const scripts = (result.value && result.value.dishScripts) || []
  const hit = scripts.find((ds) => ds && ds.dishId === dishId)
  return hit ? hit.script : ''
}

/* ===================================================================
 * 实时事件（对应 handleWaiterRealtimeEvent，js:196-230）
 * =================================================================== */
function handleWaiterRealtimeEvent(event) {
  if (!event || !event.type) return
  if (event.type === 'CUSTOMER_ORDER') {
    const items = event.items || []
    const totalQty = items.reduce((sum, i) => sum + (i.quantity || 0), 0)
    const title = event.tableNumber
      ? `${event.tableNumber} 顾客已确认点单 ${items.length} 道`
      : '顾客已确认点单'
    showToast({ title, icon: 'none' })
    latestOrder.value = event
    orderTotalQty.value = totalQty
    loading.value = false
    return
  }
  if (event.type !== 'RECOMMENDATION_READY') return
  const title = event.tableNumber ? `${event.tableNumber} 菜单已就绪` : '顾客菜单已就绪'
  showToast({ title, icon: 'none' })
  latestTableEvent.value = event
  result.value = {
    recordId: event.recordId,
    openingScript: event.script,
    recommendations: event.dishes || []
  }
  recordId.value = event.recordId
  currentStep.value = 6
  loading.value = false
}

/* ===================================================================
 * 首次进入 / 个人信息绑定（对应 onShow / checkProfileBinding）
 * =================================================================== */
function openProfileModal() {
  const user = userInfo.value || {}
  editRealName.value = user.realName === '微信服务员' ? '' : user.realName || ''
  editPhone.value = user.phone || ''
  showProfileModal.value = true
}

function onEditRealNameInput(e) {
  editRealName.value = (e && e.target && e.target.value) || ''
}

function onEditPhoneInput(e) {
  const raw = (e && e.target && e.target.value) || ''
  editPhone.value = String(raw).replace(/\D/g, '').slice(0, 11)
}

/** 对应 saveProfile（js:1149-1187）：PUT /waiter/profile 并回写本地与 store */
async function saveProfile() {
  const realName = editRealName.value.trim()
  const phoneVal = editPhone.value.trim()
  if (!realName) {
    showToast({ title: '姓名不能为空', icon: 'none' })
    return
  }
  if (!phoneVal) {
    showToast({ title: '手机号不能为空', icon: 'none' })
    return
  }
  if (phoneVal.length !== 11) {
    showToast({ title: '手机号格式不正确', icon: 'none' })
    return
  }

  savingProfile.value = true
  showLoading({ title: '保存中...' })
  try {
    const updatedUser = await updateWaiterProfile({ realName, phone: phoneVal || null })
    const user = {
      ...(userInfo.value || {}),
      realName: updatedUser.realName,
      phone: updatedUser.phone || ''
    }
    setStaffUser(user)
    auth.staffUser = user
    showProfileModal.value = false
    showToast({ title: '保存成功', icon: 'success' })
  } catch (err) {
    showToast({ title: (err && err.message) || '保存失败', icon: 'none' })
  } finally {
    savingProfile.value = false
    hideLoading()
  }
}

async function checkProfileBinding(user) {
  if (!user) return
  const isUnbound = !user.phone || user.realName === '微信服务员' || !user.realName
  if (isUnbound) {
    openProfileModal()
    await showModal({
      title: '基本信息绑定',
      content: '为了正常使用推荐系统，请先绑定真实姓名与手机号',
      showCancel: false
    })
  }
}

/* ===================================================================
 * 模式切换（对应 switchMode，js:250-299）
 * =================================================================== */
function createGuest(index) {
  return {
    name: `顾客${String.fromCharCode(65 + index)}`,
    avoidIngredients: [],
    allergens: [],
    diseases: [],
    dietLifestyles: [],
    tastes: [],
    _avoidActive: {},
    _allergenActive: {},
    _diseaseActive: {},
    _lifestyleActive: {},
    _tasteActive: {}
  }
}

function switchMode(next) {
  if (next === mode.value) return

  if (next === 'multi') {
    let count = 2
    if (peopleCount.value === '1') count = 1
    else if (peopleCount.value === '2') count = 2
    else if (peopleCount.value === '3-4') count = 3
    else if (peopleCount.value === '5+') count = 5

    const nextGuests = []
    for (let i = 0; i < count; i += 1) nextGuests.push(createGuest(i))

    mode.value = next
    guests.value = nextGuests
    activeGuestIndex.value = 0
    phone.value = ''
    historyProfile.value = null
    return
  }

  const count = guests.value.length
  let nextPeopleCount = ''
  if (count === 1) nextPeopleCount = '1'
  else if (count === 2) nextPeopleCount = '2'
  else if (count >= 3 && count <= 4) nextPeopleCount = '3-4'
  else if (count >= 5) nextPeopleCount = '5+'

  mode.value = next
  peopleCount.value = nextPeopleCount
  guests.value = []
}

/* ===================================================================
 * 长期记忆 / 手机号查询（对应 onPhoneInput，js:302-340）
 * =================================================================== */
function onPhoneInput(e) {
  const raw = (e && e.target && e.target.value) || ''
  const val = String(raw).replace(/\D/g, '').slice(0, 11)
  phone.value = val

  if (val.length !== 11) {
    if (historyProfile.value) historyProfile.value = null
    return
  }

  if (phoneQueryTimer) clearTimeout(phoneQueryTimer)
  phoneQueryTimer = setTimeout(async () => {
    if (phone.value !== val) return
    phoneLoading.value = true
    try {
      const profile = await getCustomerProfileByPhone(val)
      if (phone.value === val) historyProfile.value = profile || null
    } catch (err) {
      console.error('获取顾客长期记忆失败:', err)
      if (phone.value === val) historyProfile.value = null
    } finally {
      phoneLoading.value = false
    }
  }, 350)
}

/** 套用历史画像偏好（对应 applyHistoryTastes，js:343-413） */
function applyHistoryTastes() {
  const profile = historyProfile.value
  if (!profile) return

  const nextTaste = [...tastePreferences.value]
  const nextTasteMap = { ...tastePreferencesActive.value }
  ;(profile.historyTastes || []).forEach((t) => {
    if (!nextTaste.includes(t)) {
      nextTaste.push(t)
      nextTasteMap[t] = true
    }
  })

  const nextAvoid = [...avoidIngredients.value]
  const nextAvoidMap = { ...avoidIngredientsActive.value }
  ;(profile.consolidatedAvoids || []).forEach((t) => {
    if (!nextAvoid.includes(t)) {
      nextAvoid.push(t)
      nextAvoidMap[t] = true
    }
  })

  const nextAllergens = [...allergens.value]
  const nextAllergensMap = { ...allergensActive.value }
  ;(profile.consolidatedAllergens || []).forEach((t) => {
    if (!nextAllergens.includes(t)) {
      nextAllergens.push(t)
      nextAllergensMap[t] = true
    }
  })

  const nextDiseases = [...diseases.value]
  const nextDiseasesMap = { ...diseasesActive.value }
  ;(profile.consolidatedDiseases || []).forEach((t) => {
    if (!nextDiseases.includes(t)) {
      nextDiseases.push(t)
      nextDiseasesMap[t] = true
    }
  })

  let nextDietary = dietaryRestriction.value
  ;(profile.consolidatedDietLifestyles || []).forEach((l) => {
    if (['素食', '低脂', '高蛋白'].includes(l)) nextDietary = l
  })

  tastePreferences.value = nextTaste
  tastePreferencesActive.value = nextTasteMap
  avoidIngredients.value = nextAvoid
  avoidIngredientsActive.value = nextAvoidMap
  allergens.value = nextAllergens
  allergensActive.value = nextAllergensMap
  diseases.value = nextDiseases
  diseasesActive.value = nextDiseasesMap
  dietaryRestriction.value = nextDietary

  showToast({ title: '已成功套用历史偏好', icon: 'success' })
}

/* ===================================================================
 * 现场拍照（对应 chooseSceneImage / clearSceneImage，js:416-429）
 * =================================================================== */
function chooseSceneImage() {
  const input = sceneInputRef.value
  if (input) input.click()
}

function onSceneFileChange(e) {
  const input = e && e.target
  const file = input && input.files && input.files[0]
  if (!file) return
  clearSceneImage()
  sceneImageFile.value = file
  sceneImagePath.value = URL.createObjectURL(file)
  if (input) input.value = ''
}

function clearSceneImage() {
  if (sceneImagePath.value) URL.revokeObjectURL(sceneImagePath.value)
  sceneImagePath.value = ''
  sceneImageFile.value = null
}

/* ===================================================================
 * 常规模式单选 / 多选（对应 js:432-500）
 * =================================================================== */
function selectPeople(val) {
  peopleCount.value = val
}
function selectMealTime(val) {
  mealTime.value = val
}
function selectScene(val) {
  diningScene.value = val
}
function selectBudget(val) {
  budgetLevel.value = val
}
function selectDietary(val) {
  dietaryRestriction.value = val
}

function toggleSingle(listRef, mapRef, val) {
  const arr = [...listRef.value]
  const map = { ...mapRef.value }
  const idx = arr.indexOf(val)
  if (idx >= 0) {
    arr.splice(idx, 1)
    map[val] = false
  } else {
    arr.push(val)
    map[val] = true
  }
  listRef.value = arr
  mapRef.value = map
}

function toggleTaste(val) {
  toggleSingle(tastePreferences, tastePreferencesActive, val)
}
function toggleAvoid(val) {
  toggleSingle(avoidIngredients, avoidIngredientsActive, val)
}
function toggleAllergen(val) {
  toggleSingle(allergens, allergensActive, val)
}
function toggleDisease(val) {
  toggleSingle(diseases, diseasesActive, val)
}

/* ===================================================================
 * 多人模式下拉（picker → showActionSheet）及顾客编辑（js:503-656）
 * =================================================================== */
async function openMultiPicker(kind) {
  const map = { scene: SCENE_OPTIONS, mealTime: MEAL_TIME_OPTIONS, budget: BUDGET_OPTIONS_NO_ALL }
  const options = map[kind] || []
  try {
    const { tapIndex } = await showActionSheet({ itemList: options })
    const value = options[tapIndex]
    if (kind === 'scene') diningScene.value = value
    else if (kind === 'mealTime') mealTime.value = value
    else budgetLevel.value = value
  } catch (err) {
    // 用户取消（对应 picker 未选择），无需处理
  }
}

function addGuest() {
  const nextGuests = [...guests.value, createGuest(guests.value.length)]
  guests.value = nextGuests
  activeGuestIndex.value = nextGuests.length - 1
}

function removeGuest(index) {
  const nextGuests = [...guests.value]
  nextGuests.splice(index, 1)
  nextGuests.forEach((g, i) => {
    if (/^顾客[A-Z]$/.test(g.name)) g.name = `顾客${String.fromCharCode(65 + i)}`
  })
  let nextActive = activeGuestIndex.value
  if (nextActive >= nextGuests.length) nextActive = Math.max(0, nextGuests.length - 1)
  guests.value = nextGuests
  activeGuestIndex.value = nextActive
}

function switchGuestTab(index) {
  activeGuestIndex.value = index
}

function onGuestNameInput(e) {
  const idx = activeGuestIndex.value
  const g = guests.value[idx]
  if (g) g.name = (e && e.target && e.target.value) || ''
}

function toggleGuestField(field, activeKey, val) {
  const g = guests.value[activeGuestIndex.value]
  if (!g) return
  const arr = [...(g[field] || [])]
  const map = { ...(g[activeKey] || {}) }
  const idx = arr.indexOf(val)
  if (idx >= 0) {
    arr.splice(idx, 1)
    map[val] = false
  } else {
    arr.push(val)
    map[val] = true
  }
  g[field] = arr
  g[activeKey] = map
}

function toggleGuestAvoid(val) {
  toggleGuestField('avoidIngredients', '_avoidActive', val)
}
function toggleGuestAllergen(val) {
  toggleGuestField('allergens', '_allergenActive', val)
}
function toggleGuestDisease(val) {
  toggleGuestField('diseases', '_diseaseActive', val)
}
function toggleGuestLifestyle(val) {
  toggleGuestField('dietLifestyles', '_lifestyleActive', val)
}
function toggleGuestTaste(val) {
  toggleGuestField('tastes', '_tasteActive', val)
}

/* ===================================================================
 * 语音录音（对应 startRecord / stopRecord / processRecording，js:659-762）
 *
 * 长按（pointerdown）→ useVoiceRecorder.start 进入录音态；
 * 松手（pointerup）→ finish（<1s 判为过短）→ transcribe 上传 /waiter/audio/transcribe；
 * 任何环节失败（不支持 / 权限被拒 / 超时 / 转写异常）都降级到文字输入。
 * =================================================================== */
function fallbackToText() {
  textFallback.value = true
  nextTick(() => {
    const el = voiceTextareaRef.value
    if (el && typeof el.focus === 'function') el.focus()
  })
}

function capturePointer(e) {
  try {
    if (e.currentTarget && e.currentTarget.setPointerCapture) {
      e.currentTarget.setPointerCapture(e.pointerId)
    }
  } catch (err) {
    // 部分浏览器不支持指针捕获，忽略即可
  }
}

function releasePointer(e) {
  try {
    if (e.currentTarget && e.currentTarget.releasePointerCapture) {
      e.currentTarget.releasePointerCapture(e.pointerId)
    }
  } catch (err) {
    // 同上
  }
}

async function startRecording() {
  try {
    await voice.start()
  } catch (err) {
    pressing = false
    pendingStop = false
    if (err && (err.message === '已取消录音' || err.message?.includes('取消'))) {
      return
    }
    showToast({ title: (err && err.message) || '录音启动失败', icon: 'none' })
    fallbackToText()
    return
  }
  if (pendingStop) {
    pendingStop = false
    pressing = false
    stopAndTranscribe()
  }
}

function onMicPointerDown(e) {
  if (!voiceSupported.value) {
    showToast({
      title: unsupportedReason.value || '当前环境不支持录音，请使用文字输入',
      icon: 'none'
    })
    fallbackToText()
    return
  }
  if (pressing || isRecording.value || isTranscribing.value) return
  capturePointer(e)
  pressing = true
  pendingStop = false
  startRecording()
}

function onMicPointerUp(e) {
  releasePointer(e)
  if (!pressing) return
  if (isRecording.value) {
    pressing = false
    stopAndTranscribe()
  } else {
    // 录音尚在启动中：等 onStart 后立即停止（对齐小程序 pendingStop 竞态保护）
    pendingStop = true
  }
}

function onMicPointerCancel(e) {
  releasePointer(e)
  pressing = false
  pendingStop = false
  // 关键修复：无条件调用 voice.cancel()，严禁守卫 isRecording.value（弹窗夺焦时 isRecording 仍为 false）
  voice.cancel()
}

async function stopAndTranscribe() {
  showLoading({ title: '语音识别中...' })
  try {
    const res = await voice.finish()
    const duration = res ? res.duration : 0
    if (res?.tooShort || duration < 800) {
      showToast({ title: '说话时间太短，请长按录音（至少0.8秒）', icon: 'none' })
      return
    }
    if (!res.wavBlob) {
      showToast({ title: '未识别到有效语音内容', icon: 'none' })
      return
    }
    // /waiter/audio/transcribe 返回纯文本字符串
    const text = await voice.transcribe(res.wavBlob, {
      path: '/waiter/audio/transcribe',
      name: 'file',
      token: auth.staffToken
    })
    const trimmed = String(text == null ? '' : text).trim()
    if (!trimmed) {
      showToast({ title: '未识别到有效语音内容', icon: 'none' })
      return
    }
    voiceText.value = trimmed
    showToast({ title: '识别成功', icon: 'success' })
    processVoice()
  } catch (err) {
    showToast({ title: (err && err.message) || '语音识别失败，请改用文字输入', icon: 'none' })
    fallbackToText()
  } finally {
    hideLoading()
  }
}

function onVoiceTextInput(e) {
  voiceText.value = (e && e.target && e.target.value) || ''
}

function clearVoice() {
  voiceText.value = ''
}

/* ===================================================================
 * Agent 0：语音标签预览回填（对应 processVoice，js:765-928）
 * =================================================================== */
function applyParsedTags(parsedTags) {
  const isMulti = parsedTags.mode === 'multi' || (parsedTags.guests && parsedTags.guests.length > 0)

  if (isMulti) {
    const parsedGuests = parsedTags.guests || []
    guests.value = parsedGuests.map((g, index) => {
      const avoidIngredients = g.avoidIngredients || []
      const allergens = g.allergens || []
      const diseases = g.diseases || []
      const dietLifestyles = g.dietLifestyles || []
      const tastes = g.tastes || []

      const _avoidActive = {}
      avoidIngredients.forEach((x) => (_avoidActive[x] = true))
      const _allergenActive = {}
      allergens.forEach((x) => (_allergenActive[x] = true))
      const _diseaseActive = {}
      diseases.forEach((x) => (_diseaseActive[x] = true))
      const _lifestyleActive = {}
      dietLifestyles.forEach((x) => (_lifestyleActive[x] = true))
      const _tasteActive = {}
      tastes.forEach((x) => (_tasteActive[x] = true))

      return {
        name: g.name || `顾客${String.fromCharCode(65 + index)}`,
        avoidIngredients,
        allergens,
        diseases,
        dietLifestyles,
        tastes,
        _avoidActive,
        _allergenActive,
        _diseaseActive,
        _lifestyleActive,
        _tasteActive
      }
    })
    mode.value = 'multi'
    activeGuestIndex.value = 0
    diningScene.value = parsedTags.diningScene || diningScene.value || '朋友聚餐'
    budgetLevel.value = parsedTags.budgetLevel || budgetLevel.value || '中等'
    mealTime.value = parsedTags.mealTime || mealTime.value
  } else {
    mode.value = 'single'
    peopleCount.value = parsedTags.peopleCount || peopleCount.value
    diningScene.value = parsedTags.diningScene || diningScene.value
    budgetLevel.value = parsedTags.budgetLevel || budgetLevel.value
    mealTime.value = parsedTags.mealTime || mealTime.value
    dietaryRestriction.value = parsedTags.dietaryRestriction || dietaryRestriction.value

    if (parsedTags.tastePreferences && parsedTags.tastePreferences.length) {
      const nextList = [...tastePreferences.value]
      const nextMap = { ...tastePreferencesActive.value }
      parsedTags.tastePreferences.forEach((t) => {
        if (!nextList.includes(t)) {
          nextList.push(t)
          nextMap[t] = true
        }
      })
      tastePreferences.value = nextList
      tastePreferencesActive.value = nextMap
    }

    if (parsedTags.avoidIngredients && parsedTags.avoidIngredients.length) {
      const nextList = [...avoidIngredients.value]
      const nextMap = { ...avoidIngredientsActive.value }
      parsedTags.avoidIngredients.forEach((t) => {
        if (!nextList.includes(t)) {
          nextList.push(t)
          nextMap[t] = true
        }
      })
      avoidIngredients.value = nextList
      avoidIngredientsActive.value = nextMap
    }

    if (parsedTags.allergens && parsedTags.allergens.length) {
      const nextList = [...allergens.value]
      const nextMap = { ...allergensActive.value }
      parsedTags.allergens.forEach((t) => {
        if (!nextList.includes(t)) {
          nextList.push(t)
          nextMap[t] = true
        }
      })
      allergens.value = nextList
      allergensActive.value = nextMap
    }

    if (parsedTags.diseases && parsedTags.diseases.length) {
      const nextList = [...diseases.value]
      const nextMap = { ...diseasesActive.value }
      parsedTags.diseases.forEach((t) => {
        if (!nextList.includes(t)) {
          nextList.push(t)
          nextMap[t] = true
        }
      })
      diseases.value = nextList
      diseasesActive.value = nextMap
    }
  }

  showToast({ title: 'AI 标签已回填至表单', icon: 'success' })
}

async function processVoice() {
  const text = voiceText.value
  if (!text || text.trim().length === 0) {
    showToast({ title: '请输入顾客偏好描述', icon: 'none' })
    return
  }
  if (text.trim().length < 3) {
    showToast({ title: '请输入至少3个字的描述', icon: 'none' })
    return
  }

  processing.value = true
  showLoading({ title: 'AI 分析提取中...' })
  try {
    const parsedTags = await previewVoiceTags(text)
    if (parsedTags) applyParsedTags(parsedTags)
  } catch (err) {
    console.warn('Agent 0 语音分析失败:', err.message)
    showToast({ title: '语音分析失败，请手动调整标签', icon: 'none' })
  } finally {
    processing.value = false
    hideLoading()
  }
}

/* ===================================================================
 * 生成推荐（对应 generateRecommend，js:937-1059）
 *   有照片 → multipart POST /waiter/recommend（field=sceneImage）
 *   无照片 → form-urlencoded 同路径（body=tagInputJson）
 * =================================================================== */
async function generateRecommend() {
  if (mode.value === 'single' && !peopleCount.value) {
    showToast({ title: '请选择用餐人数', icon: 'none' })
    return
  }
  if (!diningScene.value) {
    showToast({ title: '请选择用餐场景', icon: 'none' })
    return
  }
  if (!mealTime.value) {
    showToast({ title: '请选择用餐时段', icon: 'none' })
    return
  }

  const tags = {
    phone: phone.value || null,
    diningScene: diningScene.value,
    budgetLevel: budgetLevel.value || '不限',
    dietaryRestriction: dietaryRestriction.value || '无',
    mealTime: mealTime.value
  }

  if (mode.value === 'single') {
    tags.peopleCount = peopleCount.value
    tags.tastePreferences = tastePreferences.value
    tags.avoidIngredients = avoidIngredients.value
    tags.allergens = allergens.value
    tags.diseases = diseases.value
  } else {
    tags.peopleCount = String(guests.value.length)
    tags.guests = guests.value.map((g) => ({
      name: g.name,
      avoidIngredients: g.avoidIngredients,
      allergens: g.allergens,
      diseases: g.diseases,
      dietLifestyles: g.dietLifestyles,
      tastes: g.tastes
    }))
  }

  loading.value = true
  currentStep.value = 0
  result.value = null

  stepTimer = setInterval(() => {
    if (currentStep.value < 5) currentStep.value += 1
  }, 3500)

  try {
    const tagInputJson = JSON.stringify(tags)
    let resData
    if (sceneImageFile.value) {
      resData = await uploadFile({
        base: API_BASE,
        path: '/waiter/recommend',
        file: sceneImageFile.value,
        name: 'sceneImage',
        filename: sceneImageFile.value.name,
        formData: { tagInputJson },
        token: auth.staffToken
      })
    } else {
      resData = await api.post('/waiter/recommend', new URLSearchParams({ tagInputJson }), {
        headers: { 'Content-Type': 'application/x-www-form-urlencoded' }
      })
    }

    result.value = resData
    recordId.value = resData && resData.recordId
    adoptedDishes.value = {}
    adoptQtys.value = {}
    currentStep.value = 6
    showToast({ title: 'AI 推荐成功！', icon: 'success' })
  } catch (err) {
    console.error('智能推荐管线异常:', err)
    showToast({
      title: (err && err.message) || 'AI 推荐管线失败，请检查配置或大模型',
      icon: 'none'
    })
    result.value = null
  } finally {
    clearInterval(stepTimer)
    stepTimer = null
    loading.value = false
    currentStep.value = result.value ? 6 : 0
  }
}

/* ===================================================================
 * 份数调整 / 采纳反馈 / 复制话术（对应 js:1062-1119）
 * =================================================================== */
function increaseQty(dishId) {
  adoptQtys.value = { ...adoptQtys.value, [dishId]: (adoptQtys.value[dishId] || 1) + 1 }
}

function decreaseQty(dishId) {
  const current = adoptQtys.value[dishId] || 1
  if (current > 1) adoptQtys.value = { ...adoptQtys.value, [dishId]: current - 1 }
}

async function adoptDish(dishId) {
  if (!recordId.value) return
  const qty = adoptQtys.value[dishId] || 1
  showLoading({ title: '记录采纳中...' })
  try {
    await submitWaiterFeedback(recordId.value, {
      adopted: true,
      adoptedDishId: dishId,
      quantity: qty,
      rating: 5
    })
    adoptedDishes.value = { ...adoptedDishes.value, [dishId]: qty }
    showToast({ title: `已采纳 ${qty} 份，已扣减库存`, icon: 'success' })
  } catch (err) {
    showToast({ title: (err && err.message) || '采纳失败，可能库存不足', icon: 'none' })
  } finally {
    hideLoading()
  }
}

async function copyScript(text) {
  if (!text) return
  try {
    await setClipboardData(text)
    showToast({ title: '话术已复制', icon: 'success' })
  } catch (err) {
    // setClipboardData 内部已提示失败
  }
}

/* ===================================================================
 * 重置（对应 resetAll，js:1194-1226）
 * =================================================================== */
function resetAll() {
  clearSceneImage()
  voiceText.value = ''
  processing.value = false
  loading.value = false
  result.value = null
  recordId.value = null
  adoptedDishes.value = {}
  adoptQtys.value = {}
  currentStep.value = 0
  mode.value = 'single'
  phone.value = ''
  historyProfile.value = null
  peopleCount.value = ''
  diningScene.value = ''
  mealTime.value = ''
  budgetLevel.value = ''
  dietaryRestriction.value = ''
  tastePreferences.value = []
  avoidIngredients.value = []
  allergens.value = []
  diseases.value = []
  tastePreferencesActive.value = {}
  avoidIngredientsActive.value = {}
  allergensActive.value = {}
  diseasesActive.value = {}
  guests.value = []
  activeGuestIndex.value = 0
  // 重置时恢复录音入口：textFallback 只描述"上一次失败"，不应永久锁死麦克风
  textFallback.value = false
  showToast({ title: '配置已重置', icon: 'none' })
}

/* ===================================================================
 * 生命周期
 * =================================================================== */
function onBack() {
  navigateBack()
}

let handleVisibilityChange = null

onMounted(() => {
  if (!auth.isStaffLoggedIn) {
    // force=1：避免顾客-only 会话下被守卫把 /login 弹回 /dining，导致永远到不了登录页
    reLaunch('/pages/login/login?force=1')
    return
  }
  connectRealtime()
  checkProfileBinding(userInfo.value)

  // 对齐小程序 onHide（voice-recommend.js:104-110）：切后台时停止录音。
  // 浏览器切 Tab 后 pointerup 不保证送达，长按中的录音会挂到 30s 上限才自愈，
  // 期间 UI 卡在"正在聆听"，且录到的音频被静默丢弃。
  handleVisibilityChange = () => {
    if (document.visibilityState !== 'hidden') return
    if (isRecording.value) {
      pressing = false
      voice.cancel()
    }
  }
  document.addEventListener('visibilitychange', handleVisibilityChange)
})

onUnmounted(() => {
  if (handleVisibilityChange) {
    document.removeEventListener('visibilitychange', handleVisibilityChange)
    handleVisibilityChange = null
  }
  if (phoneQueryTimer) {
    clearTimeout(phoneQueryTimer)
    phoneQueryTimer = null
  }
  if (stepTimer) {
    clearInterval(stepTimer)
    stepTimer = null
  }
  closeRealtime()
  if (sceneImagePath.value) {
    URL.revokeObjectURL(sceneImagePath.value)
    sceneImagePath.value = ''
  }
})
</script>

<template>
  <div class="page-voice-recommend app-page">
    <AppNavBar title="代客语音点餐" show-back @back="onBack" />
    <div class="container">
      <!-- 1. 顶部服务员状态栏 -->
      <div v-if="userInfo" class="status-bar flex-between">
        <div class="waiter-info">
          <span class="waiter-avatar">👤</span>
          <span class="waiter-name">{{ userInfo.realName || userInfo.username }}</span>
          <span class="waiter-badge">服务员</span>
          <span class="realtime-dot" :class="{ on: isRealtimeOnline }">{{
            isRealtimeOnline ? '实时在线' : '连接中'
          }}</span>
        </div>
        <div class="logout-link" @click="resetAll">重置当前</div>
      </div>

      <!-- 1.5 实时事件卡片：推荐就绪 -->
      <div v-if="latestTableEvent" class="table-event-card">
        <div>
          <span class="event-title"
            >{{
              latestTableEvent.tableNumber || '#' + latestTableEvent.tableId
            }}
            顾客菜单已就绪</span
          >
          <span class="event-subtitle"
            >推荐记录 #{{ latestTableEvent.recordId }} 已同步到服务员端</span
          >
        </div>
        <span class="event-action">查看</span>
      </div>

      <!-- 1.5 实时事件卡片：顾客扫码自助点单确认 -->
      <div v-if="latestOrder" class="table-event-card order">
        <div class="order-head">
          <span class="event-title"
            >🛎️ {{ latestOrder.tableNumber || '#' + latestOrder.tableId }} 顾客已确认点单</span
          >
          <span class="order-badge">{{ orderTotalQty }} 份</span>
        </div>
        <div class="order-items">
          <div
            v-for="(item, idx) in latestOrder.items || []"
            :key="item.dishId || idx"
            class="order-item"
          >
            <span class="order-item-name">{{ item.name }}</span>
            <span class="order-item-qty">× {{ item.quantity }}</span>
          </div>
        </div>
        <span class="event-subtitle"
          >来自 AI 推荐菜单 #{{ latestOrder.recordId }} · 顾客已自助提交，请尽快备菜上菜</span
        >
      </div>

      <!-- 2. 模式切换 -->
      <div v-if="!result && !loading" class="mode-tabs">
        <div class="tab-item" :class="{ active: mode === 'single' }" @click="switchMode('single')">
          常规推荐
        </div>
        <div class="tab-item" :class="{ active: mode === 'multi' }" @click="switchMode('multi')">
          多人配菜
        </div>
      </div>

      <!-- 3. 配置输入区 -->
      <div v-if="!result && !loading" class="config-section">
        <!-- 语音输入区域 -->
        <div class="card glass-card">
          <div class="section-title">🎤 语音智能识别</div>
          <div class="mic-wrapper">
            <div class="mic-ring" :class="{ pulse: isRecording }">
              <div
                class="mic-btn"
                style="touch-action: none"
                @pointerdown="onMicPointerDown"
                @pointerup="onMicPointerUp"
                @pointercancel="onMicPointerCancel"
              >
                <span class="mic-icon">🎤</span>
              </div>
            </div>
            <span class="mic-label">{{ micLabel }}</span>
          </div>

          <!-- 语音文本展示 -->
          <div class="transcript-box">
            <div class="transcript-header flex-between">
              <span class="text-bold">🗣️ 语音/文本输入（支持直接编辑）：</span>
              <span v-if="voiceText" class="clear-btn" @click="clearVoice">清除</span>
            </div>
            <textarea
              ref="voiceTextareaRef"
              class="transcript-textarea"
              placeholder="长按上方话筒说话，或直接在此输入/编辑顾客偏好要求..."
              :value="voiceText"
              maxlength="500"
              @input="onVoiceTextInput"
            ></textarea>
            <button
              class="btn-mini btn-parse"
              :disabled="!voiceText"
              :style="PARSE_BTN_STYLE"
              @click="processVoice"
            >
              {{ processing ? 'AI 提取中...' : '⚡ AI 智能提取标签' }}
            </button>
          </div>
        </div>

        <!-- 长期记忆 / 手机号查询（仅限常规模式） -->
        <div v-if="mode === 'single'" class="card glass-card">
          <div class="section-title">📱 长期记忆 (手机号)</div>
          <div class="phone-input-row">
            <input
              class="phone-input"
              type="number"
              maxlength="11"
              placeholder="输入11位手机号查询长期记忆"
              :value="phone || ''"
              @input="onPhoneInput"
            />
            <div v-if="phoneLoading" class="loader-mini"></div>
          </div>

          <!-- 长期记忆结果提示 -->
          <div v-if="historyProfile" class="history-profile-box">
            <div class="h-box-header flex-between">
              <span class="h-box-title">🧠 熟客历史偏好轨迹</span>
              <button
                v-if="
                  historyProfile.historyDescription &&
                  historyProfile.historyDescription !== '无历史消费记录'
                "
                class="btn-mini"
                @click="applyHistoryTastes"
              >
                一键套用
              </button>
            </div>
            <div class="h-box-body">
              <span class="h-desc">{{ historyProfile.historyDescription }}</span>
              <div v-if="historyHasTags" class="flex-row flex-wrap mt-12">
                <span
                  v-for="item in historyProfile.historyTastes || []"
                  :key="item"
                  class="badge badge-success"
                  >{{ item }}</span
                >
                <span
                  v-for="item in historyProfile.consolidatedAvoids || []"
                  :key="'avoid-' + item"
                  class="badge badge-danger"
                  >忌口: {{ item }}</span
                >
                <span
                  v-for="item in historyProfile.consolidatedAllergens || []"
                  :key="'allergen-' + item"
                  class="badge badge-danger"
                  >过敏: {{ item }}</span
                >
                <span
                  v-for="item in historyProfile.consolidatedDiseases || []"
                  :key="'disease-' + item"
                  class="badge badge-warning"
                  >禁忌: {{ item }}</span
                >
                <span
                  v-for="item in historyProfile.consolidatedDietLifestyles || []"
                  :key="'diet-' + item"
                  class="badge badge-primary"
                  >{{ item }}</span
                >
              </div>
            </div>
          </div>
        </div>

        <!-- 现场餐桌拍照（可选） -->
        <div class="card glass-card">
          <div class="section-title">📷 现场环境拍照 (可选)</div>
          <div class="scene-uploader">
            <div v-if="!sceneImagePath" class="upload-placeholder" @click="chooseSceneImage">
              <span class="upload-icon">📸</span>
              <span class="upload-text">拍摄一张餐桌环境照片</span>
              <span class="upload-hint">帮助 AI 感知餐桌氛围、桌型与人数</span>
            </div>
            <div v-else class="preview-box">
              <img
                class="preview-img"
                style="object-fit: cover"
                :src="sceneImagePath"
                alt="现场环境"
              />
              <div class="delete-badge" @click="clearSceneImage">×</div>
            </div>
          </div>
          <input
            ref="sceneInputRef"
            type="file"
            accept="image/*"
            capture="environment"
            style="display: none"
            @change="onSceneFileChange"
          />
        </div>

        <!-- 常规推荐表单面板 -->
        <div v-if="mode === 'single'" class="single-form-panel">
          <div class="card glass-card">
            <div class="form-row">
              <span class="form-label">👥 用餐人数</span>
              <div class="tag-group">
                <div
                  v-for="item in PEOPLE_OPTIONS"
                  :key="item"
                  class="tag-item"
                  :class="{ active: peopleCount === item }"
                  @click="selectPeople(item)"
                >
                  {{ item }}人
                </div>
              </div>
            </div>
          </div>

          <div class="card glass-card">
            <div class="form-row">
              <span class="form-label">🕐 用餐时段</span>
              <div class="tag-group">
                <div
                  v-for="item in MEAL_TIME_OPTIONS"
                  :key="item"
                  class="tag-item"
                  :class="{ active: mealTime === item }"
                  @click="selectMealTime(item)"
                >
                  {{ item }}
                </div>
              </div>
            </div>
          </div>

          <div class="card glass-card">
            <div class="form-row">
              <span class="form-label">🍽️ 用餐场景</span>
              <div class="tag-group">
                <div
                  v-for="item in SCENE_OPTIONS"
                  :key="item"
                  class="tag-item"
                  :class="{ active: diningScene === item }"
                  @click="selectScene(item)"
                >
                  {{ item }}
                </div>
              </div>
            </div>
          </div>

          <div class="card glass-card">
            <div class="form-row">
              <span class="form-label">💰 预算等级</span>
              <div class="tag-group">
                <div
                  v-for="item in BUDGET_OPTIONS"
                  :key="item"
                  class="tag-item"
                  :class="{ active: budgetLevel === item }"
                  @click="selectBudget(item)"
                >
                  {{ item }}
                </div>
              </div>
            </div>
          </div>

          <div class="card glass-card">
            <div class="form-row">
              <span class="form-label">🥦 饮食限制</span>
              <div class="tag-group">
                <div
                  v-for="item in DIETARY_OPTIONS"
                  :key="item"
                  class="tag-item"
                  :class="{ active: dietaryRestriction === item }"
                  @click="selectDietary(item)"
                >
                  {{ item === '无' ? '无限制' : item }}
                </div>
              </div>
            </div>
          </div>

          <div class="card glass-card">
            <div class="form-row">
              <span class="form-label">🌶️ 口味偏好 (可多选)</span>
              <div class="tag-group">
                <div
                  v-for="item in TASTE_OPTIONS"
                  :key="item"
                  class="tag-item"
                  :class="{ active: tastePreferencesActive[item] }"
                  @click="toggleTaste(item)"
                >
                  {{ item }}
                </div>
              </div>
            </div>
          </div>

          <div class="card glass-card">
            <div class="form-row">
              <span class="form-label">🙅 忌口不吃 (可多选)</span>
              <div class="tag-group">
                <div
                  v-for="item in GUEST_AVOID_OPTIONS"
                  :key="item"
                  class="tag-item"
                  :class="{ active: avoidIngredientsActive[item] }"
                  @click="toggleAvoid(item)"
                >
                  {{ item }}
                </div>
              </div>
            </div>
          </div>

          <div class="card glass-card">
            <div class="form-row">
              <span class="form-label">🌾 过敏源 (可多选)</span>
              <div class="tag-group">
                <div
                  v-for="item in GUEST_ALLERGEN_OPTIONS"
                  :key="item"
                  class="tag-item"
                  :class="{ active: allergensActive[item] }"
                  @click="toggleAllergen(item)"
                >
                  {{ item }}
                </div>
              </div>
            </div>
          </div>

          <div class="card glass-card">
            <div class="form-row">
              <span class="form-label">🩹 疾病禁忌 (可多选)</span>
              <div class="tag-group">
                <div
                  v-for="item in GUEST_DISEASE_OPTIONS"
                  :key="item"
                  class="tag-item"
                  :class="{ active: diseasesActive[item] }"
                  @click="toggleDisease(item)"
                >
                  {{ item }}
                </div>
              </div>
            </div>
          </div>
        </div>

        <!-- 多人配菜表单面板 -->
        <div v-else class="multi-form-panel">
          <div class="card glass-card">
            <div class="picker-row">
              <div class="picker-item">
                <span class="picker-label">用餐场景</span>
                <div class="picker-val" @click="openMultiPicker('scene')">
                  {{ diningScene || '选择场景 ▾' }}
                </div>
              </div>
              <div class="picker-item">
                <span class="picker-label">用餐时段</span>
                <div class="picker-val" @click="openMultiPicker('mealTime')">
                  {{ mealTime || '选择时段 ▾' }}
                </div>
              </div>
              <div class="picker-item">
                <span class="picker-label">预算等级</span>
                <div class="picker-val" @click="openMultiPicker('budget')">
                  {{ budgetLevel || '选择预算 ▾' }}
                </div>
              </div>
            </div>
          </div>

          <div class="card glass-card">
            <div class="guests-header flex-between">
              <span class="section-title">👥 顾客要求配置 ({{ guests.length }}人)</span>
              <button class="btn-mini" @click="addGuest">添加顾客</button>
            </div>

            <AppScrollView class="guests-tab-bar" direction="x">
              <div
                v-for="(item, index) in guests"
                :key="index"
                class="guest-tab-item"
                :class="{ active: activeGuestIndex === index }"
                @click="switchGuestTab(index)"
              >
                {{ item.name }}
                <span class="guest-tab-remove" @click.stop="removeGuest(index)">×</span>
              </div>
            </AppScrollView>

            <div v-if="guests.length > 0" class="guest-edit-box">
              <div class="guest-name-input-row">
                <span class="form-label-small">称呼</span>
                <input
                  class="guest-name-input"
                  type="text"
                  :value="activeGuest.name"
                  @input="onGuestNameInput"
                />
              </div>

              <div class="guest-group-box">
                <span class="form-label-small">🙅 忌口不吃</span>
                <div class="tag-group-small">
                  <div
                    v-for="item in GUEST_AVOID_OPTIONS"
                    :key="item"
                    class="tag-item-small"
                    :class="{ active: activeGuest._avoidActive[item] }"
                    @click="toggleGuestAvoid(item)"
                  >
                    {{ item }}
                  </div>
                </div>
              </div>

              <div class="guest-group-box">
                <span class="form-label-small">🌾 过敏源</span>
                <div class="tag-group-small">
                  <div
                    v-for="item in GUEST_ALLERGEN_OPTIONS"
                    :key="item"
                    class="tag-item-small"
                    :class="{ active: activeGuest._allergenActive[item] }"
                    @click="toggleGuestAllergen(item)"
                  >
                    {{ item }}
                  </div>
                </div>
              </div>

              <div class="guest-group-box">
                <span class="form-label-small">🩹 疾病禁忌</span>
                <div class="tag-group-small">
                  <div
                    v-for="item in GUEST_DISEASE_OPTIONS"
                    :key="item"
                    class="tag-item-small"
                    :class="{ active: activeGuest._diseaseActive[item] }"
                    @click="toggleGuestDisease(item)"
                  >
                    {{ item }}
                  </div>
                </div>
              </div>

              <div class="guest-group-box">
                <span class="form-label-small">🥦 饮食习惯</span>
                <div class="tag-group-small">
                  <div
                    v-for="item in GUEST_LIFESTYLE_OPTIONS"
                    :key="item"
                    class="tag-item-small"
                    :class="{ active: activeGuest._lifestyleActive[item] }"
                    @click="toggleGuestLifestyle(item)"
                  >
                    {{ item }}
                  </div>
                </div>
              </div>

              <div class="guest-group-box">
                <span class="form-label-small">🌶️ 口味偏好</span>
                <div class="tag-group-small">
                  <div
                    v-for="item in GUEST_TASTE_OPTIONS"
                    :key="item"
                    class="tag-item-small"
                    :class="{ active: activeGuest._tasteActive[item] }"
                    @click="toggleGuestTaste(item)"
                  >
                    {{ item }}
                  </div>
                </div>
              </div>
            </div>
          </div>
        </div>

        <!-- 提交及重置按钮 -->
        <div class="btn-action-group">
          <button class="btn-primary" :disabled="loading" @click="generateRecommend">
            ✨ 智能生成配餐推荐
          </button>
          <button class="btn-secondary" @click="resetAll">重置配置</button>
        </div>
      </div>

      <!-- 4. Agent Pipeline 加载状态 -->
      <div v-if="loading" class="loading-section card glass-card">
        <div class="loader"></div>
        <span class="loading-title">🤖 智味 AI 推荐管线运行中...</span>
        <span class="loading-subtitle">多智能体协同配餐，预计需要 10-25 秒</span>

        <div class="agent-steps mt-16">
          <div
            v-for="(step, index) in AGENT_STEPS"
            :key="step"
            class="step"
            :class="{ active: currentStep >= index }"
          >
            <span class="step-icon">{{ currentStep > index ? '✓' : '●' }}</span>
            <span class="step-text">{{ step }}</span>
          </div>
        </div>
      </div>

      <!-- 5. 推荐结果展示 -->
      <div v-if="result && !loading" class="result-section">
        <!-- 场景感知详情 -->
        <div v-if="result.sceneContext" class="card glass-card">
          <div class="section-title">🏠 场景感知 (Agent 1)</div>
          <div class="scene-grid">
            <div v-if="result.sceneContext.tableType" class="scene-item">
              <span class="s-label">桌型</span>
              <span class="s-val">{{ result.sceneContext.tableType }}</span>
            </div>
            <div v-if="result.sceneContext.mealTime" class="scene-item">
              <span class="s-label">时段</span>
              <span class="s-val">{{ result.sceneContext.mealTime }}</span>
            </div>
            <div v-if="result.sceneContext.atmosphere" class="scene-item">
              <span class="s-label">氛围</span>
              <span class="s-val">{{ result.sceneContext.atmosphere }}</span>
            </div>
            <div v-if="result.sceneContext.estimatedPeopleCount" class="scene-item">
              <span class="s-label">人数估计</span>
              <span class="s-val">{{ result.sceneContext.estimatedPeopleCount }}人</span>
            </div>
          </div>
        </div>

        <!-- 顾客画像 -->
        <div class="card glass-card">
          <div class="section-title">👤 顾客画像 (Agent 2)</div>
          <div class="profile-grid">
            <div v-if="userProfile.peopleCount" class="profile-item">
              <span class="p-label">用餐人数</span>
              <span class="p-val">{{ userProfile.peopleCount }}人</span>
            </div>
            <div v-if="userProfile.diningScene" class="profile-item">
              <span class="p-label">用餐场景</span>
              <span class="p-val">{{ userProfile.diningScene }}</span>
            </div>
            <div v-if="userProfile.estimatedConsumptionLevel" class="profile-item">
              <span class="p-label">消费能力</span>
              <span class="p-val">{{ userProfile.estimatedConsumptionLevel }}</span>
            </div>
            <div v-if="userProfile.healthGoal" class="profile-item">
              <span class="p-label">健康目标</span>
              <span class="p-val">{{ userProfile.healthGoal }}</span>
            </div>
          </div>

          <div v-if="hasPreferences" class="preference-list mt-12">
            <span
              v-for="item in userProfile.possiblePreferences"
              :key="item"
              class="preference-tag"
              >{{ item }}</span
            >
          </div>

          <!-- 多人模式各顾客偏好明细 -->
          <div
            v-if="userProfile.guests && userProfile.guests.length > 0"
            class="guests-detail-section"
          >
            <div class="g-section-divider"></div>
            <div class="g-section-title">👥 各顾客要求明细</div>
            <div class="g-detail-list">
              <div
                v-for="(guest, gIndex) in userProfile.guests"
                :key="guest.name || gIndex"
                class="g-detail-item"
              >
                <div class="g-name-row">
                  <span class="g-name">👤 {{ guest.name }}</span>
                </div>
                <div class="g-tag-row">
                  <span v-if="guest.tastes && guest.tastes.length" class="badge badge-warning"
                    >喜欢: {{ guest.tastes }}</span
                  >
                  <span
                    v-if="guest.avoidIngredients && guest.avoidIngredients.length"
                    class="badge badge-danger"
                    >忌口: {{ guest.avoidIngredients }}</span
                  >
                  <span v-if="guest.allergens && guest.allergens.length" class="badge badge-danger"
                    >过敏: {{ guest.allergens }}</span
                  >
                  <span v-if="guest.diseases && guest.diseases.length" class="badge badge-warning"
                    >禁忌: {{ guest.diseases }}</span
                  >
                  <span
                    v-if="guest.dietLifestyles && guest.dietLifestyles.length"
                    class="badge badge-primary"
                    >习惯: {{ guest.dietLifestyles }}</span
                  >
                  <span
                    v-if="
                      !(guest.tastes && guest.tastes.length) &&
                      !(guest.avoidIngredients && guest.avoidIngredients.length) &&
                      !(guest.allergens && guest.allergens.length) &&
                      !(guest.diseases && guest.diseases.length) &&
                      !(guest.dietLifestyles && guest.dietLifestyles.length)
                    "
                    class="badge badge-muted"
                    >无特殊要求</span
                  >
                </div>
              </div>
            </div>
          </div>
        </div>

        <!-- 推荐话术 -->
        <div v-if="result.openingScript" class="card script-card glass-card">
          <div class="section-title flex-between">
            <span>💬 推荐开场话术 (Agent 5)</span>
            <span class="copy-link" @click="copyScript(result.openingScript)">复制</span>
          </div>
          <span class="script-text">{{ result.openingScript }}</span>
        </div>

        <!-- 推荐菜品 -->
        <div class="section-header-title">⭐ AI 智能排序菜品列表 (Agent 4)</div>

        <template v-if="result.recommendations && result.recommendations.length > 0">
          <div
            v-for="item in result.recommendations"
            :key="item.dishId"
            class="dish-card card glass-card"
          >
            <div class="flex-between">
              <div class="flex-row">
                <span class="rank-badge">{{ rankText(item.rank) }}</span>
                <div class="dish-title-box">
                  <span class="text-bold dish-name">{{ item.name }}</span>
                  <div class="flex-row mt-12 flex-wrap">
                    <span class="badge badge-warning">¥{{ item.price }}</span>
                    <span class="badge badge-muted">{{ item.calories }}kcal</span>
                    <span class="badge badge-success">蛋白质{{ item.protein }}g</span>
                    <span
                      v-if="item.suitableFor && item.suitableFor.length"
                      class="badge badge-danger"
                      >适合: {{ item.suitableFor }}</span
                    >
                  </div>
                </div>
              </div>
              <div class="score-box">
                <span class="score-num">{{ item.score }}</span>
                <span class="score-label">智能分</span>
              </div>
            </div>

            <div class="dish-reasons mt-12">
              <div class="reason-row">
                <span class="reason-emoji">📌</span>
                <span class="reason-txt"
                  ><span class="text-bold">推荐理由：</span>{{ item.reason }}</span
                >
              </div>
              <div class="reason-row">
                <span class="reason-emoji">🥗</span>
                <span class="reason-txt"
                  ><span class="text-bold">营养评价：</span>{{ item.nutritionComment }}</span
                >
              </div>
              <div class="reason-row">
                <span class="reason-emoji">💰</span>
                <span class="reason-txt"
                  ><span class="text-bold">性价比评价：</span
                  >{{ item.costPerformanceComment }}</span
                >
              </div>
            </div>

            <!-- 针对性推荐话术 -->
            <div v-if="dishScriptFor(item.dishId)" class="dish-script-box">
              <div class="dish-script-item">
                <span class="script-label-small">💬 推荐说辞：</span>
                <span class="script-text-small">{{ dishScriptFor(item.dishId) }}</span>
              </div>
            </div>

            <!-- 采纳反馈 -->
            <div class="dish-action-row mt-12 flex-between">
              <div v-if="!adoptedDishes[item.dishId]" class="stepper-wrap">
                <span class="stepper-label">份数</span>
                <div class="stepper">
                  <button class="stepper-btn" @click="decreaseQty(item.dishId)">-</button>
                  <span class="stepper-val">{{ adoptQtys[item.dishId] || 1 }}</span>
                  <button class="stepper-btn" @click="increaseQty(item.dishId)">+</button>
                </div>
              </div>
              <div v-else class="adopted-state">
                <span class="adopted-check">✓</span>
                <span class="adopted-text">已采纳 {{ adoptedDishes[item.dishId] }} 份</span>
              </div>

              <button
                v-if="!adoptedDishes[item.dishId]"
                class="btn-adopt"
                @click="adoptDish(item.dishId)"
              >
                顾客选了这道 ✓
              </button>
            </div>
          </div>
        </template>
        <div v-else class="empty-tip">未匹配到合适菜品，请尝试调整口味或场景</div>

        <!-- 结束新推荐 -->
        <div class="mt-16 mb-12 flex-center" style="text-align: center">
          <button class="btn-primary" style="width: 80%" @click="resetAll">开始新的配餐推荐</button>
        </div>
      </div>
    </div>

    <!-- 个人信息绑定（对应 data.showProfileModal，仅在未绑定时自动弹出） -->
    <div
      v-if="showProfileModal"
      style="
        position: fixed;
        inset: 0;
        z-index: 8000;
        display: flex;
        align-items: center;
        justify-content: center;
        padding: 24px;
        background: rgba(0, 0, 0, 0.55);
      "
    >
      <div class="card glass-card" style="width: 100%; margin-bottom: 0">
        <div class="section-title">基本信息绑定</div>
        <div class="guest-name-input-row">
          <span class="form-label-small">真实姓名</span>
          <input
            class="guest-name-input"
            type="text"
            placeholder="请输入真实姓名"
            :value="editRealName"
            @input="onEditRealNameInput"
          />
        </div>
        <div class="guest-name-input-row">
          <span class="form-label-small">手机号</span>
          <input
            class="guest-name-input"
            type="tel"
            maxlength="11"
            placeholder="请输入11位手机号"
            :value="editPhone"
            @input="onEditPhoneInput"
          />
        </div>
        <button class="btn-primary" :disabled="savingProfile" @click="saveProfile">保存绑定</button>
      </div>
    </div>
  </div>
</template>
