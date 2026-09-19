const auth = require('../../utils/auth')

Page({
  data: {
    loginType: 'customer', // 'customer' | 'waiter'
    agreed: false,
    username: '',
    password: '',
    loading: false
  },

  onLoad(options) {
    this.options = options || {}
    if (this.options.mode === 'waiter' || this.options.type === 'pwd') {
      const user = auth.getUser()
      const role = user ? (user.role || (user.roles && user.roles[0]) || '').toUpperCase() : ''
      if (user && role !== 'WAITER' && role !== 'ADMIN' && role !== 'STORE_MANAGER' && role !== 'OWNER') {
        auth.logout()
      }
      this.setData({
        loginType: 'waiter',
        agreed: true,
        username: this.data.username || 'waiter1'
      })
    }
  },

  onShow() {
    if (this.options && (this.options.mode === 'waiter' || this.options.role === 'waiter')) {
      return
    }
    // 若已登录为员工角色，自动跳转到点单台
    const user = auth.checkSession()
    if (user) {
      const role = (user.role || (user.roles && user.roles[0]) || '').toUpperCase()
      if (role === 'WAITER' || role === 'ADMIN' || role === 'STORE_MANAGER' || role === 'OWNER') {
        wx.switchTab({
          url: '/pages/index/index'
        })
      }
    }
  },

  switchLoginType(e) {
    const type = e.currentTarget.dataset.type
    // 兼容老版本的 'wx' / 'pwd'
    const mapped = (type === 'wx' ? 'customer' : (type === 'pwd' ? 'waiter' : type))
    this.setData({
      loginType: mapped,
      username: mapped === 'waiter' && !this.data.username ? 'waiter1' : this.data.username
    })
  },

  onUsernameInput(e) {
    this.setData({
      username: e.detail.value
    })
  },

  onPasswordInput(e) {
    this.setData({
      password: e.detail.value
    })
  },

  onAgreementChange(e) {
    this.setData({
      agreed: e.detail.value.includes('agreed')
    })
  },

  // 顾客微信一键登录 -> 直接进入就餐点餐页
  async handleCustomerWxLogin() {
    if (!this.data.agreed) {
      wx.showModal({
        title: '提示',
        content: '请先阅读并同意《用户服务协议》与《隐私保护指引》',
        showCancel: false
      })
      return
    }

    this.setData({ loading: true })
    wx.showLoading({ title: '就餐快捷登录中...' })

    try {
      const loginRes = await auth.wxLogin()

      // 1. 显式设定顾客角色，确保与服务员角色严格隔离
      const currentUser = auth.getUser() || loginRes || {}
      currentUser.role = 'CUSTOMER'
      currentUser.roles = ['CUSTOMER']
      wx.setStorageSync('user', JSON.stringify(currentUser))
      if (getApp() && getApp().globalData) {
        getApp().globalData.userInfo = currentUser
        getApp().globalData.isLoggedIn = true
      }

      wx.hideLoading()
      wx.showToast({
        title: '登录成功，正在进入...',
        icon: 'success',
        duration: 1200
      })
      // 2. 顾客端直接跳转至点餐就餐页面 (杜绝跳转至服务员工作台 /pages/index/index)
      setTimeout(() => {
        wx.reLaunch({
          url: '/pages/dining/dining'
        })
      }, 1200)
    } catch (err) {
      wx.hideLoading()
      wx.showModal({
        title: '登录失败',
        content: err.message || '网络连接异常，请稍后再试',
        showCancel: false
      })
    } finally {
      this.setData({ loading: false })
    }
  },

  // 兼容老调用
  handleWxLogin() {
    return this.handleCustomerWxLogin()
  },

  // 服务员账号密码登录 -> 进入服务员工作台
  async handleWaiterPwdLogin() {
    if (!this.data.agreed) {
      wx.showModal({
        title: '提示',
        content: '请先阅读并同意《用户服务协议》与《隐私保护指引》',
        showCancel: false
      })
      return
    }

    const username = this.data.username.trim()
    const password = this.data.password.trim()

    if (!username) {
      wx.showToast({ title: '请输入工号/账号', icon: 'none' })
      return
    }
    if (!password) {
      wx.showToast({ title: '请输入密码', icon: 'none' })
      return
    }

    this.setData({ loading: true })
    wx.showLoading({ title: '正在登录工作台...' })

    try {
      await auth.loginWithPassword(username, password)
      wx.hideLoading()
      wx.showToast({
        title: '服务员登录成功',
        icon: 'success',
        duration: 1200
      })
      
      setTimeout(() => {
        wx.switchTab({
          url: '/pages/index/index'
        })
      }, 1200)
    } catch (err) {
      wx.hideLoading()
      wx.showModal({
        title: '登录失败',
        content: err.message || '账号或密码不正确',
        showCancel: false
      })
    } finally {
      this.setData({ loading: false })
    }
  },

  // 兼容老调用
  handlePwdLogin() {
    return this.handleWaiterPwdLogin()
  }
})
