// Markdown 渲染工具：供 AI 助手抽屉把 narrative 等文本渲染为安全的 HTML
import { marked, Renderer } from 'marked'
import DOMPurify from 'dompurify'

// 代码块定制渲染：外包 code-block-wrapper 容器 + 右上角语言角标（借鉴 aichat 模板 useMarkdown）
const renderer = new Renderer()

function escapeHtml(value) {
  return String(value ?? '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
}

renderer.code = function (tokenOrText, langArg) {
  const text = typeof tokenOrText === 'object' ? tokenOrText.text : tokenOrText
  const lang = typeof tokenOrText === 'object' ? tokenOrText.lang : langArg
  const langLabel = lang ? `<span class="code-lang">${escapeHtml(lang)}</span>` : ''
  const escaped = escapeHtml(text)
  return `<div class="code-block-wrapper">${langLabel}<pre><code>${escaped}</code></pre></div>`
}

renderer.codespan = function (tokenOrText) {
  const text = typeof tokenOrText === 'object' ? tokenOrText.text : tokenOrText
  return `<code>${escapeHtml(text)}</code>`
}

renderer.link = function (tokenOrHref, titleArg, textArg) {
  const href = typeof tokenOrHref === 'object' ? tokenOrHref.href : tokenOrHref
  const text = typeof tokenOrHref === 'object' ? tokenOrHref.text : textArg
  return `<a href="${escapeHtml(href).replace(/"/g, '&quot;')}" target="_blank" rel="noopener noreferrer">${text ?? ''}</a>`
}

// 全局配置：GitHub 风格 Markdown；breaks 让单个换行也生效（适配聊天短文本）
marked.setOptions({
  gfm: true,
  breaks: true,
  renderer
})

/**
 * 将 Markdown 文本渲染为经 DOMPurify 消毒的 HTML 字符串
 * @param {string} text 原始 Markdown 文本
 * @returns {string} 消毒后的 HTML；空文本统一返回空字符串
 */
export const renderMarkdown = (text) => {
  if (!text) return ''

  // marked v5+ 同步返回字符串（未开启 async 时）
  const rawHtml = marked.parse(String(text))
  // 消毒后再做表格外包，防止宽表格撑破聊天气泡
  const cleanHtml = DOMPurify.sanitize(rawHtml)

  // 给每个表格外包一层横向滚动容器（配合样式 .md-table-wrap 使用）
  return cleanHtml
    .replace(/<table>/g, '<div class="md-table-wrap"><table>')
    .replace(/<\/table>/g, '</table></div>')
}
