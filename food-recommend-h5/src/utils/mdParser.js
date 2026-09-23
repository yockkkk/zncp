/**
 * 轻量 Markdown -> rich-text HTML 解析器（微信小程序 rich-text 组件专用）
 *
 * 设计要点：
 * 1. 输出为可直接赋给 <rich-text nodes="{{...}}"> 的受信任 HTML 字符串；
 * 2. 解析前先整体做 HTML 转义（& < > " '），杜绝脚本注入等 XSS 风险；
 * 3. 任何非法输入或内部异常均降级为转义后的纯文本段落（<p> 包裹），绝不抛错。
 *
 * 支持的语法子集：
 * - 标题：# ~ ######（渲染为加粗 <strong>，按级别递减字号，inline style 控制）
 * - 加粗：**文本**；斜体：*文本*；行内代码：`文本`
 * - 图片：![alt](url)，仅允许 http/https（渲染为 <img>，非法协议降级为原文）
 * - 链接：[text](url)，仅允许 http/https（渲染为带色下划线 <span>，不做真实跳转）
 * - 围栏代码块：以 ``` 独占一行开始/结束（浅灰底、等宽字体，换行保留）
 * - 无序列表：行首 - 或 * 加空格（连续行合并为一个 <ul>）
 * - 有序列表：行首 数字. 加空格（连续行合并为一个 <ol>）
 * - 表格：首行为 | 单元格 | 单元格 | 形式，且第二行为 |---|---| 分隔行；
 *   缺少分隔行时整段按普通文本段落处理
 * - 引用：行首 >（转义后为 &gt;，渲染为左侧竖线浅底块）
 * - 分隔线：单独一行 --- / *** / ___（渲染为 1px 浅灰分割条）
 * - 段落与换行：空行分段；段内单个换行渲染为 <br/>
 *
 * 样式说明：rich-text 内部节点 class 样式作用不可靠，统一使用 inline style；
 * 字号基准约 13px（对应 26rpx 可读性），表格/代码块等块级元素自带边框与底色。
 *
 * 移植说明：逐字移植自 `food-recommend-miniprogram/utils/mdParser.js`
 * （纯函数、无 wx 依赖；仅把 CommonJS 导出改为 ESM，逻辑零改动）。
 * H5 侧经 `components/AppRichText.vue`（v-html）渲染；服务员 Copilot 与顾客 Copilot 共用。
 */

const BASE_FONT_SIZE = 13
const HEADING_FONT_SIZES = ['17px', '16px', '15px', '14px', '13px', '13px']

// HTML 转义：先替换 &，其余实体不会被二次转义
function escapeHtml(input) {
  return String(input)
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;')
}

// URL 白名单：仅允许 http/https 协议，其余（如 javascript:、data:）一律拒绝
function isSafeUrl(url) {
  return /^https?:\/\//i.test(String(url == null ? '' : url).trim())
}

// 行内解析：行内代码 -> 图片 -> 链接 -> 加粗 -> 斜体（入参必须已经过 escapeHtml 转义）
function renderInline(escapedText) {
  let out = escapedText
  // 行内代码：浅灰底等宽
  out = out.replace(/`([^`]+)`/g, (match, code) => {
    return (
      '<code style="background:#f1f5f9;color:#0369a1;padding:1px 4px;border-radius:3px;font-family:Menlo,Consolas,monospace;font-size:' +
      (BASE_FONT_SIZE - 1) +
      'px;">' +
      code +
      '</code>'
    )
  })
  // 图片：![alt](url)。必须先于链接规则匹配，避免 ![x](y) 被链接规则误吞；
  // URL 非 http/https 时降级为转义后的原文，防 javascript: 注入
  out = out.replace(/!\[([^\]]*)\]\(([^)]+)\)/g, (match, alt, url) => {
    if (!isSafeUrl(url)) return match
    return (
      '<img src="' +
      url +
      '" alt="' +
      alt +
      '" style="max-width:100%;border-radius:6px;margin:4px 0;" />'
    )
  })
  // 链接：[text](url)。小程序 rich-text 内 a 标签不可靠，渲染为带色下划线 span，不做真实跳转；
  // URL 非 http/https 时整段降级为原文
  out = out.replace(/\[([^\]]+)\]\(([^)]+)\)/g, (match, text, url) => {
    if (!isSafeUrl(url)) return match
    return '<span style="color:#2563eb;text-decoration:underline;">' + text + '</span>'
  })
  // 加粗
  out = out.replace(/\*\*([^*]+)\*\*/g, (match, text) => {
    return '<strong style="font-weight:700;color:#0f172a;">' + text + '</strong>'
  })
  // 斜体
  out = out.replace(/\*([^*]+)\*/g, (match, text) => {
    return '<em style="font-style:italic;">' + text + '</em>'
  })
  return out
}

// 表格分隔行判定：形如 | --- | :---: |，至少一列且每列仅由 - : 组成
function isTableSeparatorRow(line) {
  if (line.indexOf('|') === -1) return false
  const cells = line
    .split('|')
    .map((c) => c.trim())
    .filter((c) => c.length > 0)
  if (cells.length === 0) return false
  return cells.every((c) => /^:?-+:?$/.test(c))
}

// 拆分表格行：去掉首尾竖线后按 | 切分（保留空单元格以维持列对齐）
function splitTableRow(line) {
  let t = line.trim()
  if (t.charAt(0) === '|') t = t.slice(1)
  if (t.charAt(t.length - 1) === '|') t = t.slice(0, -1)
  return t.split('|').map((c) => c.trim())
}

function renderTable(headerCells, bodyRows) {
  const headHtml = headerCells
    .map((c) => {
      return (
        '<th style="border:1px solid #eee;padding:4px 8px;background:#f8fafc;font-weight:600;text-align:left;color:#334155;">' +
        renderInline(c) +
        '</th>'
      )
    })
    .join('')
  const bodyHtml = bodyRows
    .map((row) => {
      const cells = row
        .map(
          (c) =>
            '<td style="border:1px solid #eee;padding:4px 8px;color:#475569;">' +
            renderInline(c) +
            '</td>'
        )
        .join('')
      return '<tr>' + cells + '</tr>'
    })
    .join('')
  return (
    '<table style="border-collapse:collapse;width:100%;margin:6px 0;font-size:' +
    BASE_FONT_SIZE +
    'px;">' +
    '<thead><tr>' +
    headHtml +
    '</tr></thead>' +
    (bodyHtml ? '<tbody>' + bodyHtml + '</tbody>' : '') +
    '</table>'
  )
}

// 块级解析主流程：逐行状态机（入参为整体转义后的文本）
function parseBlocks(escapedText) {
  const lines = escapedText.split(/\r?\n/)
  const out = []
  let paraBuffer = []
  let i = 0

  const flushPara = () => {
    if (paraBuffer.length === 0) return
    out.push('<p style="margin:2px 0;">' + paraBuffer.map(renderInline).join('<br/>') + '</p>')
    paraBuffer = []
  }

  while (i < lines.length) {
    const line = lines[i]
    const trimmed = line.trim()

    // 围栏代码块：``` 开头，收集至结束围栏（内容不再做行内解析）
    if (trimmed.indexOf('```') === 0) {
      flushPara()
      const codeLines = []
      i += 1
      while (i < lines.length && lines[i].trim().indexOf('```') !== 0) {
        codeLines.push(lines[i])
        i += 1
      }
      if (i < lines.length) i += 1 // 跳过结束围栏
      out.push(
        '<div style="background:#f6f8fa;border:1px solid #e5e7eb;border-radius:6px;padding:8px 10px;margin:6px 0;font-family:Menlo,Consolas,monospace;font-size:' +
          (BASE_FONT_SIZE - 1) +
          'px;color:#334155;white-space:pre-wrap;word-break:break-all;">' +
          (codeLines.length > 0 ? codeLines.join('<br/>') : '<br/>') +
          '</div>'
      )
      continue
    }

    // 标题：# ~ ######
    const headingMatch = trimmed.match(/^(#{1,6})\s+(.*)$/)
    if (headingMatch) {
      flushPara()
      const size = HEADING_FONT_SIZES[headingMatch[1].length - 1]
      out.push(
        '<p style="margin:6px 0 2px;"><strong style="font-size:' +
          size +
          ';font-weight:700;color:#0f172a;">' +
          renderInline(headingMatch[2]) +
          '</strong></p>'
      )
      i += 1
      continue
    }

    // 分隔线：--- / *** / ___
    if (/^(-{3,}|\*{3,}|_{3,})$/.test(trimmed)) {
      flushPara()
      out.push('<div style="height:1px;background:#e2e8f0;margin:8px 0;overflow:hidden;"></div>')
      i += 1
      continue
    }

    // 表格：当前行含 | 且下一行为 |---|---| 分隔行；缺分隔行则按普通文本处理
    if (trimmed.indexOf('|') > -1 && i + 1 < lines.length && isTableSeparatorRow(lines[i + 1])) {
      flushPara()
      const headerCells = splitTableRow(trimmed)
      i += 2 // 跳过表头行与分隔行
      const bodyRows = []
      while (i < lines.length) {
        const rowLine = lines[i].trim()
        if (rowLine.length === 0 || rowLine.indexOf('|') === -1) break
        bodyRows.push(splitTableRow(rowLine))
        i += 1
      }
      out.push(renderTable(headerCells, bodyRows))
      continue
    }

    // 引用：行首 >（转义后为 &gt;）
    const quoteMatch = trimmed.match(/^&gt;\s?(.*)$/)
    if (quoteMatch) {
      flushPara()
      const quoteLines = [quoteMatch[1]]
      i += 1
      while (i < lines.length) {
        const m = lines[i].trim().match(/^&gt;\s?(.*)$/)
        if (!m) break
        quoteLines.push(m[1])
        i += 1
      }
      out.push(
        '<div style="border-left:3px solid #cbd5e1;background:#f8fafc;color:#475569;padding:6px 10px;margin:6px 0;border-radius:0 4px 4px 0;">' +
          quoteLines.map(renderInline).join('<br/>') +
          '</div>'
      )
      continue
    }

    // 无序列表：- 或 * 加空格（连续行合并）
    const ulMatch = trimmed.match(/^[-*]\s+(.+)$/)
    if (ulMatch) {
      flushPara()
      const items = [ulMatch[1]]
      i += 1
      while (i < lines.length) {
        const m = lines[i].trim().match(/^[-*]\s+(.+)$/)
        if (!m) break
        items.push(m[1])
        i += 1
      }
      out.push(
        '<ul style="margin:4px 0;padding-left:18px;">' +
          items.map((t) => '<li style="margin:2px 0;">' + renderInline(t) + '</li>').join('') +
          '</ul>'
      )
      continue
    }

    // 有序列表：数字. 加空格（连续行合并）
    const olMatch = trimmed.match(/^\d+\.\s+(.+)$/)
    if (olMatch) {
      flushPara()
      const items = [olMatch[1]]
      i += 1
      while (i < lines.length) {
        const m = lines[i].trim().match(/^\d+\.\s+(.+)$/)
        if (!m) break
        items.push(m[1])
        i += 1
      }
      out.push(
        '<ol style="margin:4px 0;padding-left:20px;">' +
          items.map((t) => '<li style="margin:2px 0;">' + renderInline(t) + '</li>').join('') +
          '</ol>'
      )
      continue
    }

    // 空行：分段
    if (trimmed.length === 0) {
      flushPara()
      i += 1
      continue
    }

    // 普通文本：进入段落缓冲（段内换行以 <br/> 呈现）
    paraBuffer.push(trimmed)
    i += 1
  }

  flushPara()
  return out.join('')
}

/**
 * 解析 Markdown 文本为 rich-text 可用的 HTML 字符串。
 * 空串 / null / undefined 返回空段落占位；任何异常降级为转义后的纯文本，绝不抛错。
 */
function parseMarkdown(text) {
  try {
    if (text === null || text === undefined) return '<p></p>'
    const raw = String(text)
    if (raw.trim().length === 0) return '<p></p>'
    const html = parseBlocks(escapeHtml(raw))
    return html.length > 0 ? html : '<p>' + escapeHtml(raw) + '</p>'
  } catch (e) {
    try {
      const fallback = text === null || text === undefined ? '' : String(text)
      return '<p>' + escapeHtml(fallback) + '</p>'
    } catch (e2) {
      return '<p></p>'
    }
  }
}

export { parseMarkdown }
