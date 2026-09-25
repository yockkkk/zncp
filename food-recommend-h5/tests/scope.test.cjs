/**
 * 样式作用域一致性检查。
 * 运行：node tests/scope.test.cjs
 *
 * 为什么需要这个检查：转换后的页面 CSS 全部加了作用域前缀（`.page-<页面名>`），
 * 只有视图根元素带上该类，样式才会命中。一旦类名写错（或视图改名），
 * 整页样式会**静默失效**——不报错、不白屏，只是"变丑了"，很难在开发中立刻发现。
 * 另外校验：每个视图都引入了自己的页面 CSS、且不存在残留的未转换单位。
 */
const assert = require('node:assert')
const { readFileSync, existsSync, readdirSync } = require('node:fs')
const { join } = require('node:path')

const ROOT = join(__dirname, '..')

/** 页面名 → 视图文件 */
const PAGE_TO_VIEW = {
  login: 'LoginView.vue',
  dining: 'DiningView.vue',
  'order-history': 'OrderHistoryView.vue',
  review: 'ReviewView.vue',
  index: 'WaiterOrdersView.vue',
  'voice-recommend': 'WaiterVoiceRecommendView.vue',
  history: 'WaiterHistoryView.vue',
  profile: 'WaiterProfileView.vue'
}

function main() {
  const pageDir = join(ROOT, 'mini-styles', 'pages')
  const pages = readdirSync(pageDir)

  assert.strictEqual(
    pages.length,
    Object.keys(PAGE_TO_VIEW).length,
    `页面数量与视图映射不一致：CSS 有 ${pages.length} 个页面，映射表有 ${Object.keys(PAGE_TO_VIEW).length} 个`
  )

  const failures = []

  for (const page of pages) {
    const cssPath = join(ROOT, 'src', 'styles', 'pages', page, `${page}.css`)
    const viewName = PAGE_TO_VIEW[page]
    assert.ok(viewName, `页面 ${page} 缺少视图映射`)
    const viewPath = join(ROOT, 'src', 'views', viewName)

    assert.ok(existsSync(cssPath), `缺少转换产物：${cssPath}`)
    assert.ok(existsSync(viewPath), `缺少视图文件：${viewPath}`)

    const css = readFileSync(cssPath, 'utf8')
    const view = readFileSync(viewPath, 'utf8')
    const scope = `.page-${page}`

    // 1) CSS 里必须存在该作用域
    if (!css.includes(scope)) {
      failures.push(`${page}.css 未包含作用域 ${scope}`)
    }

    // 2) 视图必须引入自己的页面 CSS
    const importPath = `styles/pages/${page}/${page}.css`
    if (!view.includes(importPath)) {
      failures.push(`${viewName} 未引入 ${importPath}`)
    }

    // 3) 视图根元素必须带上作用域类
    const rootClassRe = new RegExp(`class="[^"]*\\bpage-${page}\\b[^"]*"`)
    if (!rootClassRe.test(view)) {
      failures.push(`${viewName} 的根元素未带 class="${scope}"`)
    }

    // 4) 视图根元素必须同时带 .app-page（转换后的 page{} 规则按复合选择器命中）
    const appPageRe = new RegExp(`class="[^"]*\\bapp-page\\b[^"]*"`)
    if (!appPageRe.test(view)) {
      failures.push(`${viewName} 的根元素未带 class="app-page"`)
    }

    // 5) CSS 不得残留未转换的 rpx / 100vh
    if (/\d(\.\d+)?rpx/.test(css)) {
      failures.push(`${page}.css 残留未转换的 rpx`)
    }
    if (/\b100vh\b/.test(css)) {
      failures.push(`${page}.css 残留未转换的 100vh（应为 100%）`)
    }
  }

  // 6) 关键帧不得跨页重名（转换脚本会按页重命名）
  const seen = new Map()
  for (const page of pages) {
    const css = readFileSync(join(ROOT, 'src', 'styles', 'pages', page, `${page}.css`), 'utf8')
    const names = css.match(/@keyframes\s+([A-Za-z_][\w-]*)/g) || []
    for (const raw of names) {
      const name = raw.replace(/@keyframes\s+/, '')
      if (seen.has(name)) {
        failures.push(`关键帧跨页重名：${name}（${seen.get(name)} 与 ${page}）`)
      }
      seen.set(name, page)
    }
  }

  // 7) 全局样式 app.css 必须存在且不加作用域
  const appCss = readFileSync(join(ROOT, 'src', 'styles', 'app.css'), 'utf8')
  assert.ok(appCss.includes('.app-page'), 'app.css 应包含全局 .app-page 规则')
  if (appCss.includes('.page-')) {
    failures.push('app.css 不应包含任何页面作用域前缀')
  }

  if (failures.length > 0) {
    throw new Error(`样式作用域校验失败：\n  - ${failures.join('\n  - ')}`)
  }

  console.log(
    `[scope.test] ${pages.length} 个页面：作用域前缀 / 视图根类 / CSS 引入 / 无残留单位 / 关键帧无重名 全部通过`
  )
}

try {
  main()
} catch (err) {
  console.error('[scope.test] 失败:', err.message)
  process.exit(1)
}
