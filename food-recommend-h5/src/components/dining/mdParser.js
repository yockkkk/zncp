/**
 * 轻量 Markdown -> HTML 解析器（对应小程序 utils/mdParser.js，逐行移植为 ESM）。
 *
 * 输出可直接交给 AppRichText（v-html）渲染的受信任 HTML 字符串：
 *  1. 解析前先整体 HTML 转义（& < > " '），杜绝脚本注入；
 *  2. 非法输入 / 内部异常一律降级为转义后的纯文本段落，绝不抛错；
 *  3. 图片与链接仅放行 http/https，其余协议（javascript: / data:）降级为原文。
 *
 * 之所以放在 src/components/dining/ 下：本里程碑只允许改动 dining 相关的 5 个文件
 * 与新建 src/components/dining/ 目录，故把随页面转写的辅助模块一并放在此处，
 * 避免与其它里程碑争抢 src/utils/。
 */

const BASE_FONT_SIZE = 13
const HEADING_FONT_SIZES = ['17px', '16px', '15px', '14px', '13px', '13px']

function escapeHtml(input) {
  return String(input)
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;')
}

function isSafeUrl(url) {
  return /^https?:\/\//i.test(String(url == null ? '' : url).trim())
}

// 行内解析：行内代码 -> 图片 -> 链接 -> 加粗 -> 斜体（入参必须已经过 escapeHtml 转义）
function renderInline(escapedText) {
  let out = escapedText
  out = out.replace(/`([^`]+)`/g, (match, code) => {
    return (
      '<code style="background:#f1f5f9;color:#0369a1;padding:1px 4px;border-radius:3px;' +
      'font-family:Menlo,Consolas,monospace;font-size:' +
      (BASE_FONT_SIZE - 1) +
      'px;">' +
      code +
      '</code>'
    )
  })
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
  out = out.replace(/\[([^\]]+)\]\(([^)]+)\)/g, (match, text, url) => {
    if (!isSafeUrl(url)) return match
    return '<span style="color:#2563eb;text-decoration:underline;">' + text + '</span>'
  })
  out = out.replace(/\*\*([^*]+)\*\*/g, (match, text) => {
    return '<strong style="font-weight:700;color:#0f172a;">' + text + '</strong>'
  })
  out = out.replace(/\*([^*]+)\*/g, (match, text) => {
    return '<em style="font-style:italic;">' + text + '</em>'
  })
  return out
}

function isTableSeparatorRow(line) {
  if (line.indexOf('|') === -1) return false
  const cells = line
    .split('|')
    .map((c) => c.trim())
    .filter((c) => c.length > 0)
  if (cells.length === 0) return false
  return cells.every((c) => /^:?-+:?$/.test(c))
}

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
        '<th style="border:1px solid #eee;padding:4px 8px;background:#f8fafc;' +
        'font-weight:600;text-align:left;color:#334155;">' +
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

    if (trimmed.indexOf('```') === 0) {
      flushPara()
      const codeLines = []
      i += 1
      while (i < lines.length && lines[i].trim().indexOf('```') !== 0) {
        codeLines.push(lines[i])
        i += 1
      }
      if (i < lines.length) i += 1
      out.push(
        '<div style="background:#f6f8fa;border:1px solid #e5e7eb;border-radius:6px;' +
          'padding:8px 10px;margin:6px 0;font-family:Menlo,Consolas,monospace;font-size:' +
          (BASE_FONT_SIZE - 1) +
          'px;color:#334155;white-space:pre-wrap;word-break:break-all;">' +
          (codeLines.length > 0 ? codeLines.join('<br/>') : '<br/>') +
          '</div>'
      )
      continue
    }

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

    if (/^(-{3,}|\*{3,}|_{3,})$/.test(trimmed)) {
      flushPara()
      out.push('<div style="height:1px;background:#e2e8f0;margin:8px 0;overflow:hidden;"></div>')
      i += 1
      continue
    }

    if (trimmed.indexOf('|') > -1 && i + 1 < lines.length && isTableSeparatorRow(lines[i + 1])) {
      flushPara()
      const headerCells = splitTableRow(trimmed)
      i += 2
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
        '<div style="border-left:3px solid #cbd5e1;background:#f8fafc;color:#475569;' +
          'padding:6px 10px;margin:6px 0;border-radius:0 4px 4px 0;">' +
          quoteLines.map(renderInline).join('<br/>') +
          '</div>'
      )
      continue
    }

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

    if (trimmed.length === 0) {
      flushPara()
      i += 1
      continue
    }

    paraBuffer.push(trimmed)
    i += 1
  }

  flushPara()
  return out.join('')
}

export function parseMarkdown(text) {
  try {
    if (text === null || text === undefined) return '<p></p>'
    const raw = String(text)
    if (raw.trim().length === 0) return '<p></p>'
    const html = parseBlocks(escapeHtml(raw))
    return html.length > 0 ? html : '<p>' + escapeHtml(raw) + '</p>'
  } catch {
    try {
      const fallback = text === null || text === undefined ? '' : String(text)
      return '<p>' + escapeHtml(fallback) + '</p>'
    } catch {
      return '<p></p>'
    }
  }
}
