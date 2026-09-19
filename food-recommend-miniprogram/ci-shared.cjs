/**
 * miniprogram-ci 共享配置（upload.cjs 与 preview.cjs 的唯一真实来源）
 *
 * 说明：
 * - 密钥文件不进入版本库，按多路径优先级解析，便于在 CI 与本机之间复用同一份脚本。
 * - ignores 必须与 project.config.json 的 packOptions.ignore 保持同一份排除语义，
 *   否则会出现「CI 上传正常、开发者工具预览白屏/包体异常」的双链路不一致问题。
 */
const path = require('path')
const fs = require('fs')

const projectPath = __dirname
const projectConfig = require(path.join(projectPath, 'project.config.json'))
const packageJson = require(path.join(projectPath, 'package.json'))

const appid = projectConfig.appid

/**
 * 密钥文件候选路径，按优先级解析：
 * 1. 环境变量 MINIPROGRAM_PRIVATE_KEY_PATH（CI 场景）
 * 2. <项目根>/private.<appid>.key（本机默认）
 * 3. <项目根>/private.key（通用命名）
 * @returns {string|null}
 */
function resolvePrivateKeyPath() {
  const candidates = [
    process.env.MINIPROGRAM_PRIVATE_KEY_PATH,
    path.join(projectPath, `private.${appid}.key`),
    path.join(projectPath, 'private.key')
  ].filter(Boolean)

  return candidates.find((p) => fs.existsSync(p)) || null
}

/** 与 project.config.json 的 packOptions.ignore 对齐的排除清单 */
const ignores = [
  'node_modules/**/*',
  'miniprogram_npm/**/*',
  '**/*.test.cjs',
  '**/*.key',
  'private.*.key',
  'upload.cjs',
  'preview.cjs',
  'ci-shared.cjs',
  '.eslintrc.js',
  'eslint.config.js',
  'eslint.config.mjs',
  'README.md',
  'config.local.js',
  'project.private.config.json',
  'package-lock.json'
]

/** 与 project.config.json 的 setting（es6/es7/minify）对齐的编译设置 */
const setting = {
  es6: true,
  es7: true,
  minify: true,
  codeProtect: true,
  autoPrefixWXSS: true
}

module.exports = {
  projectPath,
  projectConfig,
  appid,
  version: packageJson.version || '1.1.0',
  ignores,
  setting,
  resolvePrivateKeyPath
}
