const api = require('../../utils/api')
const config = require('../../config')
const customerIdentity = require('../../utils/customerIdentity')

Page({
  data: {
    storeId: '',
    tableId: '',
    tableNumber: '',
    sessionId: '',
    memberCount: 0,
    openid: '',
    unionid: '',
    privacyAccepted: false,
    voiceText: '',
    listening: false,
    voiceSupported: true,
    submitting: false,
    generating: false,
    checkingOut: false,
    checkedOut: false,
    recommendationReady: false,
    accumulatedTags: {},
    globalAvoids: [],
    globalAllergens: [],
    globalDiseases: [],
    hasTags: false,
    result: null
  },

  async onLoad(options) {
    const storeId = options.storeId || ''
    const tableId = options.tableId || ''
    this.setData({ storeId, tableId })
    if (!storeId || !tableId) {
      wx.showToast({ title: '桌码参数缺失', icon: 'none' })
      return
    }
    const identity = await customerIdentity.resolveCustomerIdentity()
    this.setData({
      openid: identity.openid,
      unionid: identity.unionid || ''
    })
    if (wx.getStorageSync('customerPrivacyAccepted') === true) {
      this.setData({ privacyAccepted: true })
      this.bindTable()
    }
    this.initRecorder()
  },

  onUnload() {
    if (this.recorder) {
      try { this.recorder.stop() } catch (e) {}
      this.recorder = null
    }
  },

  initRecorder() {
    if (!wx.getRecorderManager) {
      this.setData({ voiceSupported: false })
      return
    }
    this.recorder = wx.getRecorderManager()
    this.recorder.onStop((res) => {
      this.setData({ listening: false })
      if (!res || res.duration < 1000) {
        wx.showToast({ title: '说话时间太短', icon: 'none' })
        return
      }
      this.uploadVoiceAudio(res.tempFilePath)
    })
    this.recorder.onError((err) => {
      console.error('顾客录音失败:', err)
      this.setData({ listening: false })
      wx.showToast({ title: '录音失败', icon: 'none' })
    })
  },

  acceptPrivacy() {
    wx.setStorageSync('customerPrivacyAccepted', true)
    this.setData({ privacyAccepted: true })
    this.bindTable()
  },

  async bindTable() {
    try {
      wx.showLoading({ title: '绑定餐桌...' })
      const res = await api.post('/customer/session/bind', {
        storeId: Number(this.data.storeId),
        tableId: Number(this.data.tableId),
        openid: this.data.openid,
        unionid: this.data.unionid,
        privacyAccepted: true,
        consentVersion: 'mvp-2026-06'
      })
      const tags = res.accumulatedTags || {}
      this.setData({
        sessionId: res.sessionId,
        tableNumber: res.tableNumber,
        memberCount: res.memberCount || 1,
        accumulatedTags: tags,
        globalAvoids: res.globalAvoids || [],
        globalAllergens: res.globalAllergens || [],
        globalDiseases: res.globalDiseases || [],
        hasTags: this.hasAnyTags(tags),
        checkedOut: false
      })
    } catch (err) {
      wx.showToast({ title: err.message || '绑定失败', icon: 'none' })
    } finally {
      wx.hideLoading()
    }
  },

  onVoiceInput(e) {
    this.setData({ voiceText: e.detail.value })
  },

  clearVoice() {
    this.setData({ voiceText: '' })
  },

  startRecord() {
    if (!this.recorder || !this.data.sessionId) {
      wx.showToast({ title: '请先绑定餐桌', icon: 'none' })
      return
    }
    wx.getSetting({
      success: (res) => {
        if (res.authSetting['scope.record'] === false) {
          wx.showModal({
            title: '需要录音权限',
            content: '请在设置中开启录音权限后继续使用。',
            confirmText: '去设置',
            success: (r) => {
              if (r.confirm) wx.openSetting()
            }
          })
          return
        }
        if (res.authSetting['scope.record'] === true) {
          this.doStartRecord()
          return
        }
        wx.authorize({
          scope: 'scope.record',
          success: () => this.doStartRecord(),
          fail: () => wx.showToast({ title: '需要录音权限', icon: 'none' })
        })
      }
    })
  },

  doStartRecord() {
    this.setData({ listening: true })
    this.recorder.start({
      duration: 30000,
      sampleRate: 16000,
      numberOfChannels: 1,
      encodeBitRate: 96000,
      format: 'mp3'
    })
  },

  stopRecord() {
    if (this.recorder && this.data.listening) {
      this.recorder.stop()
    }
  },

  uploadVoiceAudio(filePath) {
    this.setData({ submitting: true })
    wx.showLoading({ title: '识别偏好...' })
    wx.uploadFile({
      url: config.BASE_URL + '/api/customer/session/voice',
      filePath,
      name: 'file',
      formData: {
        sessionId: this.data.sessionId,
        openid: this.data.openid
      },
      header: {
        'Bypass-Tunnel-Reminder': 'true'
      },
      timeout: 120000,
      success: (res) => {
        try {
          const data = JSON.parse(res.data)
          if (data.code !== 200) {
            throw new Error(data.message || '识别失败')
          }
          this.applyVoiceResponse(data.data)
          wx.showToast({ title: '已识别偏好', icon: 'success' })
        } catch (e) {
          wx.showToast({ title: e.message || '识别结果异常', icon: 'none' })
        }
      },
      fail: (err) => {
        console.error('顾客语音上传失败:', err)
        wx.showToast({ title: '语音上传失败，可改用文字输入', icon: 'none' })
      },
      complete: () => {
        wx.hideLoading()
        this.setData({ submitting: false })
      }
    })
  },

  async submitVoiceText() {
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
    this.setData({
      accumulatedTags: tags,
      recommendationReady: !!(res && res.recommendationReady),
      hasTags: this.hasAnyTags(tags),
      voiceText: ''
    })
  },

  async triggerRecommend() {
    this.setData({ generating: true })
    try {
      const result = await api.post('/customer/session/recommend/trigger', {
        sessionId: this.data.sessionId,
        openid: this.data.openid
      })
      this.setData({ result })
      wx.showToast({ title: '菜单已生成', icon: 'success' })
    } catch (err) {
      wx.showToast({ title: err.message || '生成失败', icon: 'none' })
    } finally {
      this.setData({ generating: false })
    }
  },

  async checkoutSession() {
    if (!this.data.sessionId) {
      wx.showToast({ title: '当前没有进行中的用餐', icon: 'none' })
      return
    }
    this.setData({ checkingOut: true })
    try {
      await api.post('/customer/session/checkout', {
        sessionId: this.data.sessionId,
        openid: this.data.openid
      })
      this.setData({
        sessionId: '',
        memberCount: 0,
        voiceText: '',
        recommendationReady: false,
        accumulatedTags: {},
        globalAvoids: [],
        globalAllergens: [],
        globalDiseases: [],
        hasTags: false,
        result: null,
        checkedOut: true
      })
      wx.showToast({ title: '已结账', icon: 'success' })
    } catch (err) {
      wx.showToast({ title: err.message || '结账失败', icon: 'none' })
    } finally {
      this.setData({ checkingOut: false })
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
  }
})
