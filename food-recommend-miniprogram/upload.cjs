/**
 * 上传微信小程序体验版（miniprogram-ci）
 *
 * 用法：
 *   npm run upload                  # 使用默认描述
 *   npm run upload -- "自定义描述"   # 自定义上传描述
 *
 * 配置来源：ci-shared.cjs（与 preview.cjs 共用密钥解析、ignores 与编译设置）
 */
const path = require('path')
const ci = require('miniprogram-ci')
const { projectPath, appid, version, ignores, setting, resolvePrivateKeyPath } = require('./ci-shared.cjs')

const privateKeyPath = resolvePrivateKeyPath()

if (!privateKeyPath) {
  console.error('❌ 未找到小程序上传密钥文件，已检索以下路径:')
  console.error(`  - 环境变量 MINIPROGRAM_PRIVATE_KEY_PATH`)
  console.error(`  - ${path.join(projectPath, `private.${appid}.key`)}`)
  console.error(`  - ${path.join(projectPath, 'private.key')}`)
  process.exit(1)
}

const desc = process.argv[2] || `v${version}: 智能配餐、具身动作轨迹步进与多端协同闭环升级`

const project = new ci.Project({
  appid,
  type: 'miniProgram',
  projectPath,
  privateKeyPath,
  ignores
})

async function run() {
  console.log('🚀 开始上传小程序代码...')
  console.log(`📌 AppID: ${appid}`)
  console.log(`📌 版本号: ${version}`)
  console.log(`📌 描述: ${desc}`)

  try {
    const uploadResult = await ci.upload({
      project,
      version,
      desc,
      setting,
      onProgressUpdate: (info) => {
        if (info && info._status) {
          console.log(`⏳ [${info._status}] ${info._msg || ''}`)
        }
      }
    })
    console.log('✅ 小程序上传成功！', uploadResult)
  } catch (err) {
    console.error('❌ 上传失败:', err)
    process.exit(1)
  }
}

run()
