// Global miniprogram API config.
// 机器特定配置放在 config.local.js（该文件不入版本库），用于覆盖 BASE_URL。
let localConfig = {}
try {
  localConfig = require('./config.local')
} catch (e) {
  localConfig = {}
}

const PORT = localConfig.PORT || 8080
const LAN_IP = localConfig.LAN_IP || '127.0.0.1'

const PROD_URL = 'https://food.hynu.site'

// 后端地址解析顺序：
// 1. config.local.js 显式指定的 BASE_URL（需要在开发者工具里连本机后端时，
//    在 config.local.js 中写 BASE_URL: 'http://127.0.0.1:8080'）
// 2. 线上生产环境 PROD_URL
// 注意：开发者工具与真机默认都指向线上，避免「本机未启动后端」时
// app.js 的启动自检必定失败并弹出「后端连接失败」。
const BASE_URL = localConfig.BASE_URL || PROD_URL

module.exports = {
  BASE_URL,
  LAN_IP,
  PORT
}
