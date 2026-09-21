const assert = require('node:assert/strict')
const test = require('node:test')
const { parseMarkdown } = require('./mdParser')

test('parseMarkdown renders bold inline syntax into strong tag', () => {
  const html = parseMarkdown('本店**招牌精品五花肉**限量供应')
  assert.match(html, /<strong[^>]*>招牌精品五花肉<\/strong>/)
  assert.doesNotMatch(html, /\*\*/)
})

test('parseMarkdown renders inline code into code tag', () => {
  const html = parseMarkdown('对我说`帮我加菜`即可下单')
  assert.match(html, /<code[^>]*>帮我加菜<\/code>/)
  assert.match(html, /monospace/)
  assert.doesNotMatch(html, /`/)
})

test('parseMarkdown renders unordered and ordered lists', () => {
  const ul = parseMarkdown('- 五花肉\n- 烤鱼')
  assert.match(ul, /<ul[^>]*>/)
  assert.match(ul, /<li[^>]*>五花肉<\/li>/)
  assert.match(ul, /<li[^>]*>烤鱼<\/li>/)
  assert.match(ul, /<\/ul>/)

  const ol = parseMarkdown('1. 选菜\n2. 下单')
  assert.match(ol, /<ol[^>]*>/)
  assert.match(ol, /<li[^>]*>选菜<\/li>/)
  assert.match(ol, /<li[^>]*>下单<\/li>/)
  assert.match(ol, /<\/ol>/)
})

test('parseMarkdown renders tables with separator row and degrades without it', () => {
  const md = '| 菜品 | 价格 |\n| --- | --- |\n| 五花肉 | 32 |\n| 烤鱼 | 48 |'
  const html = parseMarkdown(md)
  assert.match(html, /<table[^>]*border-collapse:\s*collapse/)
  assert.match(html, /<th[^>]*>菜品<\/th>/)
  assert.match(html, /<td[^>]*>五花肉<\/td>/)

  // 缺少 |---| 分隔行时按普通文本段落降级，不渲染表格
  const plain = parseMarkdown('| 菜品 | 价格 |')
  assert.doesNotMatch(plain, /<table/)
  assert.match(plain, /\| 菜品 \| 价格 \|/)
})

test('parseMarkdown renders fenced code block with monospace style', () => {
  const html = parseMarkdown('```\nconst a = 1\nconst b = 2\n```')
  assert.match(html, /monospace/)
  assert.match(html, /background:#f6f8fa/)
  assert.match(html, /const a = 1/)
  assert.match(html, /const b = 2/)
})

test('parseMarkdown escapes html injection like script tags', () => {
  const html = parseMarkdown('<script>alert(1)</script>')
  assert.doesNotMatch(html, /<script/i)
  assert.match(html, /&lt;script&gt;/)
})

test('parseMarkdown renders headings as strong with inline font size', () => {
  const html = parseMarkdown('# 招牌推荐\n## 本周新品')
  assert.match(html, /<strong[^>]*font-size:\s*17px[^>]*>招牌推荐<\/strong>/)
  assert.match(html, /<strong[^>]*font-size:\s*16px[^>]*>本周新品<\/strong>/)
})

test('parseMarkdown renders images with safe http(s) url', () => {
  const html = parseMarkdown('![招牌五花肉](https://cdn.example.com/a.png)')
  assert.match(html, /<img[^>]*src="https:\/\/cdn\.example\.com\/a\.png"/)
  assert.match(html, /alt="招牌五花肉"/)
  assert.match(html, /max-width:100%/)
})

test('parseMarkdown renders links as colored span without anchor tag', () => {
  const html = parseMarkdown('点击[查看完整菜单](https://example.com/menu)了解详情')
  assert.match(html, /<span[^>]*color:#2563eb[^>]*>查看完整菜单<\/span>/)
  assert.doesNotMatch(html, /<a[\s>]/)
  assert.doesNotMatch(html, /\]\(https:\/\/example\.com\/menu\)/)
})

test('parseMarkdown rejects javascript: protocol and degrades to plain text', () => {
  const linkHtml = parseMarkdown('[点我](javascript:alert(1))')
  assert.doesNotMatch(linkHtml, /<span/)
  assert.doesNotMatch(linkHtml, /<a[\s>]/)
  assert.match(linkHtml, /javascript:alert\(1\)/)

  const imgHtml = parseMarkdown('![图](javascript:alert(1))')
  assert.doesNotMatch(imgHtml, /<img/)
  assert.match(imgHtml, /!\[图\]/)
})

test('parseMarkdown does not let link rule swallow image syntax', () => {
  const html = parseMarkdown('![图](https://a.com/b.png)')
  assert.match(html, /<img[^>]*src="https:\/\/a\.com\/b\.png"/)
  assert.doesNotMatch(html, /<span/)
  assert.doesNotMatch(html, /!\[图\]/)
})

test('parseMarkdown degrades gracefully for empty and invalid inputs', () => {
  assert.equal(typeof parseMarkdown(''), 'string')
  assert.doesNotThrow(() => parseMarkdown(''))
  assert.doesNotThrow(() => parseMarkdown(null))
  assert.doesNotThrow(() => parseMarkdown(undefined))
  assert.doesNotThrow(() => parseMarkdown(12345))
  assert.doesNotThrow(() => parseMarkdown({ evil: true }))
  assert.match(parseMarkdown('普通文本回复'), /<p[^>]*>普通文本回复<\/p>/)
})
