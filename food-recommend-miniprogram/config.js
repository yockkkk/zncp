// Global miniprogram API config.
// 双轨环境配置：本地开发测试 vs 线上正式部署自动识别与平滑切换

let localConfig = {}
try {
  localConfig = require('./config.local')
} catch (e) {
  localConfig = {}
}

const PORT = localConfig.PORT || 8080
const LAN_IP = localConfig.LAN_IP || '127.0.0.1'

const LOCAL_URL = localConfig.LOCAL_URL || `http://${LAN_IP}:${PORT}`
const PROD_URL = 'https://food.hynu.site'

/**
 * 确定当前运行环境
 * 1. 本地覆盖文件 config.local.js 中的 BASE_URL 优先级最高
 * 2. 本地缓存中的切换设定 (如开发者通过调试开关设定)
 * 3. 自动识别：
 *    - 开发者工具开发版 (develop): 默认使用本地环境 (http://127.0.0.1:8080)
 *    - 体验版 (trial) / 正式版 (release): 自动切换至正式线上生产服务器 (https://food.hynu.site)
 */
function resolveBaseUrl() {
  if (localConfig.BASE_URL) {
    return localConfig.BASE_URL
  }

  // 检查开发者本地缓存中的手动覆盖模式
  if (typeof wx !== 'undefined' && wx.getStorageSync) {
    try {
      const forcedEnv = wx.getStorageSync('__FOOD_ENV_OVERRIDE__')
      if (forcedEnv === 'local') return LOCAL_URL
      if (forcedEnv === 'prod') return PROD_URL
    } catch (e) {
      // ignore
    }
  }

  // 微信环境检测
  if (typeof wx !== 'undefined' && wx.getAccountInfoSync) {
    try {
      const accountInfo = wx.getAccountInfoSync()
      const envVersion = accountInfo && accountInfo.miniProgram && accountInfo.miniProgram.envVersion
      if (envVersion === 'develop') {
        return LOCAL_URL
      }
      if (envVersion === 'trial' || envVersion === 'release') {
        return PROD_URL
      }
    } catch (e) {
      // 容错降级
    }
  }

  // Node.js 测试环境或未能检测时默认本地
  return LOCAL_URL
}

const BASE_URL = resolveBaseUrl()

module.exports = {
  BASE_URL,
  LOCAL_URL,
  PROD_URL,
  LAN_IP,
  PORT,
  getBaseUrl: resolveBaseUrl,
  isLocalEnv: () => resolveBaseUrl() === LOCAL_URL,
  setEnvOverride: (mode) => {
    if (typeof wx !== 'undefined' && wx.setStorageSync) {
      if (mode === 'local' || mode === 'prod') {
        wx.setStorageSync('__FOOD_ENV_OVERRIDE__', mode)
      } else {
        wx.removeStorageSync('__FOOD_ENV_OVERRIDE__')
      }
    }
  }
}
