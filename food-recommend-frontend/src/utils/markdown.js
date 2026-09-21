// Markdown 渲染工具：供 AI 助手抽屉把 narrative 等文本渲染为安全的 HTML
import { marked } from 'marked'
import DOMPurify from 'dompurify'

// 全局配置：GitHub 风格 Markdown；breaks 让单个换行也生效（适配聊天短文本）
marked.setOptions({
  gfm: true,
  breaks: true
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
