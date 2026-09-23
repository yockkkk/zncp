/**
 * mdParser 回归测试。
 * 运行：node tests/mdParser.test.cjs
 *
 * 移植自 `food-recommend-miniprogram/utils/mdParser.test.cjs`（用例一一对应）。
 * 与小程序版唯一差异：这里用动态 `await import()` 读取 ESM 模块
 * （本工程 src 为 ESM，测试为 .cjs；写法对齐本工程既有 stomp/wav 测试）。
 *
 * 覆盖重点：
 *  1. 安全：HTML 注入（<script>）必须被转义；`javascript:` 协议必须被拒
 *  2. 语法子集：加粗 / 行内代码 / 标题 / 有序无序列表 / 表格 / 代码块 / 图片 / 链接
 *  3. 降级：空串、null、undefined、数字、对象等非法输入不抛错且输出字符串
 */
const assert = require('node:assert/strict')

async function main() {
  const { parseMarkdown } = await import('../src/utils/mdParser.js')

  // ---- 1. 加粗 ----
  const bold = parseMarkdown('本店**招牌精品五花肉**限量供应')
  assert.match(bold, /<strong[^>]*>招牌精品五花肉<\/strong>/, '加粗渲染为 strong')
  assert.doesNotMatch(bold, /\*\*/, '加粗标记被消费')

  // ---- 2. 行内代码 ----
  const code = parseMarkdown('对我说`帮我加菜`即可下单')
  assert.match(code, /<code[^>]*>帮我加菜<\/code>/, '行内代码渲染为 code')
  assert.match(code, /monospace/, '行内代码使用等宽字体')
  assert.doesNotMatch(code, /`/, '反引号被消费')

  // ---- 3. 无序 / 有序列表 ----
  const ul = parseMarkdown('- 五花肉\n- 烤鱼')
  assert.match(ul, /<ul[^>]*>/, '无序列表容器')
  assert.match(ul, /<li[^>]*>五花肉<\/li>/, '无序列表项 1')
  assert.match(ul, /<li[^>]*>烤鱼<\/li>/, '无序列表项 2')
  assert.match(ul, /<\/ul>/, '无序列表闭合')

  const ol = parseMarkdown('1. 选菜\n2. 下单')
  assert.match(ol, /<ol[^>]*>/, '有序列表容器')
  assert.match(ol, /<li[^>]*>选菜<\/li>/, '有序列表项 1')
  assert.match(ol, /<li[^>]*>下单<\/li>/, '有序列表项 2')
  assert.match(ol, /<\/ol>/, '有序列表闭合')

  // ---- 4. 表格：有分隔行渲染为 table，缺分隔行降级为段落 ----
  const table = parseMarkdown('| 菜品 | 价格 |\n| --- | --- |\n| 五花肉 | 32 |\n| 烤鱼 | 48 |')
  assert.match(table, /<table[^>]*border-collapse:\s*collapse/, '表格渲染')
  assert.match(table, /<th[^>]*>菜品<\/th>/, '表头渲染')
  assert.match(table, /<td[^>]*>五花肉<\/td>/, '表格单元格渲染')

  const plainTable = parseMarkdown('| 菜品 | 价格 |')
  assert.doesNotMatch(plainTable, /<table/, '缺分隔行不渲染表格')
  assert.match(plainTable, /\| 菜品 \| 价格 \|/, '缺分隔行按纯文本保留原文')

  // ---- 5. 围栏代码块 ----
  const fenced = parseMarkdown('```\nconst a = 1\nconst b = 2\n```')
  assert.match(fenced, /monospace/, '代码块等宽字体')
  assert.match(fenced, /background:#f6f8fa/, '代码块浅灰底')
  assert.match(fenced, /const a = 1/, '代码块内容 1')
  assert.match(fenced, /const b = 2/, '代码块内容 2')

  // ---- 6. XSS：<script> 必须被转义 ----
  const injected = parseMarkdown('<script>alert(1)</script>')
  assert.doesNotMatch(injected, /<script/i, 'script 标签不得出现')
  assert.match(injected, /&lt;script&gt;/, 'script 标签被 HTML 转义')

  // ---- 7. 标题按级别递减字号 ----
  const headings = parseMarkdown('# 招牌推荐\n## 本周新品')
  assert.match(headings, /<strong[^>]*font-size:\s*17px[^>]*>招牌推荐<\/strong>/, 'H1 → 17px')
  assert.match(headings, /<strong[^>]*font-size:\s*16px[^>]*>本周新品<\/strong>/, 'H2 → 16px')

  // ---- 8. 图片：http(s) 白名单 ----
  const img = parseMarkdown('![招牌五花肉](https://cdn.example.com/a.png)')
  assert.match(img, /<img[^>]*src="https:\/\/cdn\.example\.com\/a\.png"/, '图片渲染 src')
  assert.match(img, /alt="招牌五花肉"/, '图片 alt 保留')
  assert.match(img, /max-width:100%/, '图片限宽')

  // ---- 9. 链接：渲染为带色 span，不产生 a 标签 ----
  const link = parseMarkdown('点击[查看完整菜单](https://example.com/menu)了解详情')
  assert.match(link, /<span[^>]*color:#2563eb[^>]*>查看完整菜单<\/span>/, '链接渲染为带色 span')
  assert.doesNotMatch(link, /<a[\s>]/, '不产生 a 标签')
  assert.doesNotMatch(link, /\]\(https:\/\/example\.com\/menu\)/, '链接标记被消费')

  // ---- 10. javascript: 协议必须被拒并降级为纯文本 ----
  const linkJs = parseMarkdown('[点我](javascript:alert(1))')
  assert.doesNotMatch(linkJs, /<span/, 'javascript: 链接不渲染为 span')
  assert.doesNotMatch(linkJs, /<a[\s>]/, 'javascript: 链接不产生 a 标签')
  assert.match(linkJs, /javascript:alert\(1\)/, 'javascript: 原文保留')

  const imgJs = parseMarkdown('![图](javascript:alert(1))')
  assert.doesNotMatch(imgJs, /<img/, 'javascript: 图片不渲染为 img')
  assert.match(imgJs, /!\[图\]/, 'javascript: 图片原文保留')

  // ---- 11. 图片规则不被链接规则误吞（![x](y) 优先）----
  const imgFirst = parseMarkdown('![图](https://a.com/b.png)')
  assert.match(imgFirst, /<img[^>]*src="https:\/\/a\.com\/b\.png"/, '图片优先于链接')
  assert.doesNotMatch(imgFirst, /<span/, '图片不被链接规则吞掉')
  assert.doesNotMatch(imgFirst, /!\[图\]/, '图片标记被消费')

  // ---- 12. 空值 / 非法输入不抛错 ----
  assert.equal(typeof parseMarkdown(''), 'string', '空串返回字符串')
  assert.doesNotThrow(() => parseMarkdown(''), '空串不抛错')
  assert.doesNotThrow(() => parseMarkdown(null), 'null 不抛错')
  assert.doesNotThrow(() => parseMarkdown(undefined), 'undefined 不抛错')
  assert.doesNotThrow(() => parseMarkdown(12345), '数字不抛错')
  assert.doesNotThrow(() => parseMarkdown({ evil: true }), '对象不抛错')
  assert.match(parseMarkdown('普通文本回复'), /<p[^>]*>普通文本回复<\/p>/, '普通文本降级为段落')

  console.log(
    '[mdParser.test] XSS 转义 / 协议白名单 / 加粗/代码/标题/列表/表格/代码块/图片/链接 / 非法输入降级 全部通过'
  )
}

main().catch((err) => {
  console.error('[mdParser.test] 失败:', err)
  process.exit(1)
})
