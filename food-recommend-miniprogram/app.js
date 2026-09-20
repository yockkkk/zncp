// eslint-disable-next-line no-unused-vars
const api = require('./utils/api')
const auth = require('./utils/auth')
const config = require('./config')

App({
  onLaunch() {
    // 启动时网络自检：直接 ping 后端健康检查端点，不依赖 wx.login
    const baseUrl = typeof config.getBaseUrl === 'function' ? config.getBaseUrl() : config.BASE_URL
    const isLocal = typeof config.isLocalEnv === 'function' ? config.isLocalEnv() : false
    console.log(`[env] Active Environment: ${isLocal ? 'LOCAL (本地环境)' : 'PROD (线上正式)'} -> ${baseUrl}`)
    const probeUrl = baseUrl + '/actuator/health'
    console.log('[probe] -> GET', probeUrl)
    const t0 = Date.now()
    wx.request({
      url: probeUrl,
      method: 'GET',
      timeout: 8000,
      success(res) {
        console.log('[probe] OK statusCode=' + res.statusCode + ' in ' + (Date.now() - t0) + 'ms')
      },
      fail(err) {
        console.error('[probe] FAIL in ' + (Date.now() - t0) + 'ms err=', err)
        wx.showModal({
          title: '后端连接失败',
          content: probeUrl + '\n' + (err.errMsg || '未知错误'),
          showCancel: false
        })
      }
    })

    // 检查本地缓存登录态
    const user = auth.checkSession()
    if (user) {
      console.log('用户已从缓存恢复登录:', user.username)
    } else {
      console.log('用户未登录或登录已过期')
    }
  },

  globalData: {
    userInfo: null,
    isLoggedIn: false
  }
})
