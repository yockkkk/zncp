const ci = require('miniprogram-ci')
const path = require('path')
const fs = require('fs')

const projectPath = __dirname
const packageJson = require(path.join(projectPath, 'package.json'))
const projectConfig = require(path.join(projectPath, 'project.config.json'))

const appid = projectConfig.appid || 'wxccfa9c28c40e97e7'

const candidateKeyPaths = [
  process.env.MINIPROGRAM_PRIVATE_KEY_PATH,
  path.join(projectPath, `private.${appid}.key`),
  path.join(projectPath, 'private.key'),
  'C:\\Users\\lenovo\\Documents\\xwechat_files\\wxid_n8yehsohemsb22_9603\\msg\\file\\2026-09\\private.wxccfa9c28c40e97e7.key'
].filter(Boolean)

const privateKeyPath = candidateKeyPaths.find((p) => fs.existsSync(p))

if (!privateKeyPath) {
  console.error(`❌ 未找到密钥文件，已检索以下路径:`)
  candidateKeyPaths.forEach((p) => console.error(`  - ${p}`))
  process.exit(1)
}

const version = packageJson.version || '1.1.0'
const desc = process.argv[2] || `v${version}: 智能配餐、具身动作轨迹步进与多端协同闭环升级`

const project = new ci.Project({
  appid,
  type: 'miniProgram',
  projectPath,
  privateKeyPath,
  ignores: [
    'node_modules/**/*',
    '**/*.test.cjs',
    '**/*.key',
    'upload.cjs',
    '.eslintrc.js',
    'eslint.config.js',
    'eslint.config.mjs',
    'README.md'
  ]
})

async function run() {
  console.log(`🚀 开始上传小程序代码...`)
  console.log(`📌 AppID: ${appid}`)
  console.log(`📌 版本号: ${version}`)
  console.log(`📌 描述: ${desc}`)

  try {
    const uploadResult = await ci.upload({
      project,
      version,
      desc,
      setting: {
        es6: true,
        es7: true,
        minify: true,
        codeProtect: true,
        autoPrefixWXSS: true
      },
      onProgressUpdate: (info) => {
        if (info && info._status) {
          console.log(`⏳ [${info._status}] ${info._msg || ''}`)
        }
      }
    })
    console.log(`✅ 小程序上传成功！`, uploadResult)
  } catch (err) {
    console.error(`❌ 上传失败:`, err)
    process.exit(1)
  }
}

run()
