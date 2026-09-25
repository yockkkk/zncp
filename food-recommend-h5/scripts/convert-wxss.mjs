/**
 * WXSS → CSS 转换脚本
 *
 * 背景：本项目把微信小程序忠实转写为移动端 H5，复用其手写 WXSS 以获得"原样"视觉。
 * 适配方案是 375×812 固定逻辑画布 + transform 缩放，因此 750rpx 设计稿宽 = 375px，
 * 换算比例恒为 1rpx = 0.5px（与视口无关，这正是选固定画布的原因）。
 *
 * 转换规则：
 *  1. N rpx → N × 0.5 px（覆盖声明、calc()、transform、@keyframes 内部）
 *  2. 100vh → 100%（画布高度确定；100vh 是浏览器视口高，在画布内是错的）
 *  3. page { } → .app-page { }（小程序的页面根选择器在 Web 不存在）
 *  4. backdrop-filter → 补 -webkit- 前缀；-webkit-line-clamp → 补标准 line-clamp
 *  5. 页面 CSS 加作用域前缀（关键）：小程序里每个页面的 WXSS 只在自身页面生效，
 *     而 Web 的 CSS 是全局的，若原样引入，多页之间的同名类（.header / .card ...）会互相覆盖。
 *     因此把每个页面的选择器都前缀为 `.page-<页面名> `（后代），
 *     视图根元素带上该 scope 类即可还原"每页隔离"的语义。
 *     `.app-page`（由 page{} 而来）用复合写法 `.page-x.app-page`，因为它就是视图根自身。
 *  6. 页面 CSS 的关键帧按页重命名（如 spin → spin__order-history），并同步改写 animation 引用。
 *     实测跨页重名关键帧有 1 个（spin，order-history 与 voice-recommend 各有一份定义）。
 *
 * 用法：node scripts/convert-wxss.mjs
 * 幂等：输出完全由输入决定，重复执行产出 diff 为空。
 */
import { readFileSync, writeFileSync, mkdirSync, readdirSync, statSync } from 'node:fs'
import { join, relative, basename, dirname, sep } from 'node:path'
import { fileURLToPath } from 'node:url'

const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..')
const SRC_DIR = join(ROOT, 'mini-styles')
const OUT_DIR = join(ROOT, 'src', 'styles')

/** 750rpx = 375px，故 1rpx = 0.5px */
const RPX_TO_PX = 0.5

/** 浮点安全：22 * 0.5 = 11，270 * 0.5 = 135，0.5 * 0.5 = 0.25，33 * 0.5 = 16.5 */
function formatPx(n) {
  const v = Number((n * RPX_TO_PX).toFixed(4))
  return `${v}px`
}

/** 递归收集全部 .wxss */
function collect(dir) {
  const out = []
  for (const name of readdirSync(dir)) {
    const full = join(dir, name)
    if (statSync(full).isDirectory()) out.push(...collect(full))
    else if (name.endsWith('.wxss')) out.push(full)
  }
  return out
}

/* ===== 基础替换 ===== */

function applyBasicRules(code, stats) {
  let out = code

  out = out.replace(/(\d+(?:\.\d+)?)rpx/g, (_m, num) => {
    stats.rpx += 1
    return formatPx(parseFloat(num))
  })

  out = out.replace(/\b100vh\b/g, () => {
    stats.vh += 1
    return '100%'
  })

  // 避免误伤 .page / -page / #page 等
  out = out.replace(/(?<![-.\w#])page(?=\s*[{,])/g, () => {
    stats.pageSelector += 1
    return '.app-page'
  })

  out = out.replace(/^(\s*)(-webkit-)?backdrop-filter:([^;]+);$/gm, (m, indent, wk, value) => {
    if (wk) return m
    stats.backdrop += 1
    return `${indent}-webkit-backdrop-filter:${value};\n${indent}backdrop-filter:${value};`
  })

  out = out.replace(/^(\s*)-webkit-line-clamp:([^;]+);$/gm, (m, indent, value) => {
    stats.lineClamp += 1
    return `${indent}-webkit-line-clamp:${value};\n${indent}line-clamp:${value};`
  })

  return out
}

/* ===== 关键帧按页重命名 ===== */

function collectKeyframeNames(code) {
  const re = /@(?:-webkit-)?keyframes\s+([A-Za-z_][\w-]*)/g
  const names = new Set()
  let m
  while ((m = re.exec(code)) !== null) {
    names.add(m[1])
  }
  return [...names]
}

function renameKeyframes(code, suffix) {
  let out = code
  const names = collectKeyframeNames(code)
  if (names.length === 0) return { code: out, count: 0 }

  for (const name of names) {
    const renamed = `${name}__${suffix}`
    // 1) 定义处
    out = out.replace(new RegExp(`(@(?:-webkit-)?keyframes\\s+)${name}\\b`, 'g'), `$1${renamed}`)
    // 2) animation / animation-name 引用处（仅在这些声明内做整词替换，避免误伤其他属性值）
    out = out.replace(
      /^(\s*)(animation|animation-name)(-webkit-)?(\s*:\s*)([^;]+);$/gm,
      (m, indent, prop, wk, colon, value) => {
        const next = value.replace(new RegExp(`\\b${name}\\b`, 'g'), renamed)
        return `${indent}${prop}${wk || ''}${colon}${next};`
      }
    )
  }
  return { code: out, count: names.length }
}

/* ===== 选择器作用域化（CSS 感知的分词器） ===== */

/** 按顶层逗号切分选择器列表（忽略 :not(...) 等括号内的逗号） */
function splitSelectorList(selectorText) {
  const parts = []
  let depth = 0
  let current = ''
  for (const ch of selectorText) {
    if (ch === '(') depth += 1
    if (ch === ')') depth -= 1
    if (ch === ',' && depth === 0) {
      parts.push(current)
      current = ''
      continue
    }
    current += ch
  }
  parts.push(current)
  return parts.map((s) => s.trim()).filter(Boolean)
}

/**
 * 给选择器列表加作用域前缀。
 * `.app-page` 是视图根自身（由 page{} 转换而来），用复合写法；其余用后代写法。
 */
function scopeSelectorList(selectorText, scope) {
  const scoped = splitSelectorList(selectorText).map((sel) => {
    if (sel.startsWith('.app-page')) {
      return `${scope}${sel}`
    }
    return `${scope} ${sel}`
  })
  return scoped.join(', ')
}

const COMMENT_RE = /\/\*[\s\S]*?\*\//g

/**
 * 把 prelude 里的注释与选择器分离。
 * 必须分离：`.app-page` 的复合判断与 @keyframes 识别都依赖 prelude 的首个 token，
 * 若注释黏在前面（如 `/* c *​/ @keyframes x`），会被判成普通选择器而被错误加上作用域。
 */
function splitComments(preludeText) {
  const comments = []
  const selector = preludeText
    .replace(COMMENT_RE, (m) => {
      comments.push(m)
      return ' '
    })
    .trim()
  return { comments, selector }
}

/**
 * 遍历 CSS，对"规则选择器"（而非 @ 规则与关键帧内的 0%/from/to）加作用域前缀。
 * 逐字符扫描以正确处理多行选择器列表、@media 嵌套与 @keyframes 例外。
 */
function scopeCss(code, scope) {
  let out = ''
  let prelude = ''
  let depth = 0
  let keyframesDepth = -1
  let i = 0

  while (i < code.length) {
    // 注释整体透传，避免其中的花括号干扰结构判断
    if (code[i] === '/' && code[i + 1] === '*') {
      const end = code.indexOf('*/', i + 2)
      const stop = end === -1 ? code.length : end + 2
      prelude += code.slice(i, stop)
      i = stop
      continue
    }

    const ch = code[i]

    if (ch === '{') {
      const { comments, selector } = splitComments(prelude)
      const isAtRule = selector.startsWith('@')
      const isKeyframes = /^@(?:-webkit-)?keyframes\b/.test(selector)

      let emitSelector = selector
      if (isKeyframes) {
        keyframesDepth = depth + 1
      } else if (!isAtRule && keyframesDepth === -1) {
        emitSelector = scopeSelectorList(selector, scope)
      }

      const commentBlock = comments.length ? `${comments.join('\n')}\n` : ''
      out += `\n${commentBlock}${emitSelector} {`
      prelude = ''
      depth += 1
      i += 1
      continue
    }

    if (ch === '}') {
      // 先把累积的声明体原样吐出（这里是之前漏掉的一步），再闭合
      out += `${prelude}\n}`
      prelude = ''
      if (keyframesDepth !== -1 && depth === keyframesDepth) keyframesDepth = -1
      depth -= 1
      i += 1
      continue
    }

    prelude += ch
    i += 1
  }

  // 收尾：理论上不应有残留（输入是合法 CSS），有则原样透出
  if (prelude.trim()) out += prelude
  return out
}

/* ===== 主流程 ===== */

function convert(source, { scope, keyframeSuffix }, stats) {
  let code = applyBasicRules(source, stats)
  if (keyframeSuffix) {
    const renamed = renameKeyframes(code, keyframeSuffix)
    code = renamed.code
    stats.keyframes += renamed.count
  }
  if (scope) {
    code = scopeCss(code, scope)
    stats.scopedFiles += 1
  }
  return code
}

function main() {
  const files = collect(SRC_DIR)
  const stats = {
    rpx: 0,
    vh: 0,
    pageSelector: 0,
    backdrop: 0,
    lineClamp: 0,
    keyframes: 0,
    scopedFiles: 0
  }

  for (const file of files) {
    const rel = relative(SRC_DIR, file)
    const outPath = join(OUT_DIR, rel.replace(/\.wxss$/, '.css'))
    const source = readFileSync(file, 'utf8')

    // app.wxss 是全局基础样式，不加作用域；页面 CSS 一律加作用域
    const isAppGlobal = rel === 'app.wxss'
    const pageName = basename(file, '.wxss')
    const options = isAppGlobal
      ? { scope: '', keyframeSuffix: '' }
      : { scope: `.page-${pageName}`, keyframeSuffix: pageName }

    const converted = convert(source, options, stats)
    const header =
      `/* 由 mini-styles/${rel.split(sep).join('/')} 自动转换生成，请勿手改。\n` +
      `   重跑：node scripts/convert-wxss.mjs\n` +
      (isAppGlobal
        ? '   全局基础样式（未加作用域） */\n'
        : `   作用域：${options.scope}（视图根元素需带上该类） */\n`)

    mkdirSync(dirname(outPath), { recursive: true })
    writeFileSync(outPath, header + converted, 'utf8')
  }

  console.log(`[convert-wxss] 转换 ${files.length} 个文件 → src/styles/`)
  console.log(
    `  rpx→px ${stats.rpx} 处 | 100vh→100% ${stats.vh} 处 | page→.app-page ${stats.pageSelector} 处`
  )
  console.log(
    `  backdrop-filter 前缀 ${stats.backdrop} 处 | line-clamp ${stats.lineClamp} 处 | 关键帧重命名 ${stats.keyframes} 个 | 作用域文件 ${stats.scopedFiles} 个`
  )
}

main()
