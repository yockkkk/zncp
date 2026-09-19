/**
 * 生成小程序预览二维码（miniprogram-ci）
 *
 * 用途：在没有微信开发者工具 GUI 的情况下，从命令行拿到确定性的「编译是否通过」
 * 信号与可扫码的真机预览二维码，用于回归验证。
 *
 * 用法：
 *   npm run preview                       # 二维码输出到系统临时目录
 *   npm run preview -- ./preview-qr.png   # 指定二维码输出路径
 *
 * 配置来源：ci-shared.cjs（与 upload.cjs 共用密钥解析、ignores 与编译设置）
 */
const os = require('os')
const path = require('path')
const ci = require('miniprogram-ci')
const { projectPath, appid, version, ignores, setting, resolvePrivateKeyPath } = require('./ci-shared.cjs')

const privateKeyPath = resolvePrivateKeyPath()

if (!privateKeyPath) {
  console.error('❌ 未找到小程序上传密钥文件，已检索以下路径:')
  console.error('  - 环境变量 MINIPROGRAM_PRIVATE_KEY_PATH')
  console.error(`  - ${path.join(projectPath, `private.${appid}.key`)}`)
  console.error(`  - ${path.join(projectPath, 'private.key')}`)
  process.exit(1)
}

const qrOutput = path.resolve(
  process.argv[2] || path.join(os.tmpdir(), `zncp-preview-${Date.now()}.png`)
)

// 预览复用上传的编译设置，但关闭代码保护：本地/真机联调时保留可读堆栈便于定位问题
const previewSetting = Object.assign({}, setting, { codeProtect: false })

const project = new ci.Project({
  appid,
  type: 'miniProgram',
  projectPath,
  privateKeyPath,
  ignores
})

async function run() {
  console.log('🔍 开始编译校验并生成预览二维码...')
  console.log(`📌 AppID: ${appid}`)
  console.log(`📌 版本号: ${version}`)

  try {
    await ci.preview({
      project,
      desc: `v${version} 编译校验预览`,
      setting: previewSetting,
      qrcodeFormat: 'image',
      qrcodeOutputDest: qrOutput,
      onProgressUpdate: (info) => {
        if (info && info._status) {
          console.log(`⏳ [${info._status}] ${info._msg || ''}`)
        }
      }
    })
    console.log('✅ 编译通过，预览二维码已生成')
    console.log(`📱 二维码路径: ${qrOutput}`)
  } catch (err) {
    console.error('❌ 编译或预览失败:', err)
    process.exit(1)
  }
}

run()
