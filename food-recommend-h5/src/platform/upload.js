/**
 * 文件上传封装：对应 wx.uploadFile。
 *
 * 保留小程序的两个关键约定：
 *  1. 字段名沿用 `file` / `sceneImage`（后端按字段名做兜底扩展名推断）
 *  2. 文件名必须带真实后缀 —— 后端 `OssServiceImpl.uploadFile` 用**文件名后缀**决定扩展名，
 *     且不做任何转码，直接交给 DashScope ASR。语音必须传 `.wav`（见 `voice/wav.js`）。
 */

/** 把 API 基址拼成绝对 URL（后端地址与前端可能不同源） */
function joinUrl(base, path) {
  const cleanBase = String(base || '').replace(/\/+$/, '')
  const cleanPath = path.startsWith('/') ? path : `/${path}`
  return cleanBase + cleanPath
}

/**
 * @param {object} options
 * @param {string} options.base      API 基址（如 http://localhost:8080/api）
 * @param {string} options.path      接口路径（如 /customer/session/voice）
 * @param {Blob}   options.file      要上传的二进制
 * @param {string} [options.name]    表单字段名，默认 'file'
 * @param {string} [options.filename]带后缀的文件名，默认由 name 推导
 * @param {object} [options.formData]附加表单字段
 * @param {string} [options.token]   Bearer 令牌（由调用方按顾客/员工选路传入）
 * @param {number} [options.timeout]超时毫秒，默认 120000（对齐 ASR）
 * @returns {Promise<any>} 解包后的 data（响应包裹为 {code,message,data}）
 */
export async function uploadFile({
  base,
  path,
  file,
  name = 'file',
  filename,
  formData = {},
  token = '',
  timeout = 120000
} = {}) {
  const form = new FormData()
  const fileName = filename || `${name}.bin`
  form.append(name, file, fileName)
  Object.keys(formData).forEach((key) => {
    const value = formData[key]
    if (value !== undefined && value !== null) {
      form.append(key, value)
    }
  })

  const headers = { 'Bypass-Tunnel-Reminder': 'true' }
  if (token) {
    headers.Authorization = `Bearer ${token}`
  }

  const controller = new AbortController()
  const timer = setTimeout(() => controller.abort(), timeout)

  let response
  try {
    response = await fetch(joinUrl(base, path), {
      method: 'POST',
      headers,
      body: form,
      signal: controller.signal
    })
  } catch (e) {
    if (e && e.name === 'AbortError') {
      throw new Error('上传超时，请检查网络后重试')
    }
    throw new Error(`网络错误: ${(e && e.message) || '未知'}`)
  } finally {
    clearTimeout(timer)
  }

  if (response.status === 401) {
    const err = new Error('登录已过期')
    err.status = 401
    throw err
  }
  if (response.status === 403) {
    const err = new Error('权限不足')
    err.status = 403
    throw err
  }

  let body = null
  try {
    body = await response.json()
  } catch (e) {
    throw new Error(`上传响应解析失败 (${response.status})`)
  }

  if (!body || body.code !== 200) {
    throw new Error((body && body.message) || `上传失败 (${response.status})`)
  }
  return body.data
}
