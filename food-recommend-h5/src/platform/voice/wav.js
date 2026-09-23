/**
 * 语音转 WAV。
 *
 * 为什么必须转：后端 `OssServiceImpl.uploadFile` 用**文件名后缀**决定扩展名、且不做转码，
 * 直接把文件 URL 交给 DashScope `paraformer-v2`（见 `RecommendServiceImpl.transcribeAudio`）。
 * 浏览器 `MediaRecorder` 产出的是 webm/opus（Safari 为 mp4/aac），并非 ASR 最稳妥的输入，
 * 因此统一在前端重采样为 16kHz 单声道 PCM16 的 WAV 再上传。
 */

const WAV_HEADER_BYTES = 44
const BITS_PER_SAMPLE = 16
const NUM_CHANNELS = 1

/** Float32（[-1,1]）→ Int16 小端 */
export function float32ToInt16(samples) {
  const out = new Int16Array(samples.length)
  for (let i = 0; i < samples.length; i += 1) {
    const s = Math.max(-1, Math.min(1, samples[i]))
    // 负半轴与正半轴的非对称范围，分开处理避免削顶
    out[i] = s < 0 ? Math.round(s * 0x8000) : Math.round(s * 0x7fff)
  }
  return out
}

/**
 * 纯函数：把单声道 Float32 采样编码为 44 字节头 + PCM16LE 的 WAV。
 * 不依赖任何浏览器 API，可在 Node 中直接单测。
 *
 * @param {Float32Array} samples 单声道采样，取值 [-1, 1]
 * @param {number} sampleRate    采样率（本项目固定 16000）
 * @returns {ArrayBuffer}
 */
export function encodeWavPCM16(samples, sampleRate) {
  const pcm = float32ToInt16(samples)
  const dataSize = pcm.length * (BITS_PER_SAMPLE / 8)
  const buffer = new ArrayBuffer(WAV_HEADER_BYTES + dataSize)
  const view = new DataView(buffer)

  const byteRate = sampleRate * NUM_CHANNELS * (BITS_PER_SAMPLE / 8)
  const blockAlign = NUM_CHANNELS * (BITS_PER_SAMPLE / 8)

  function writeAscii(offset, text) {
    for (let i = 0; i < text.length; i += 1) {
      view.setUint8(offset + i, text.charCodeAt(i))
    }
  }

  writeAscii(0, 'RIFF')
  view.setUint32(4, 36 + dataSize, true)
  writeAscii(8, 'WAVE')

  writeAscii(12, 'fmt ')
  view.setUint32(16, 16, true) // fmt 子块大小
  view.setUint16(20, 1, true) // audioFormat = 1 (PCM)
  view.setUint16(22, NUM_CHANNELS, true)
  view.setUint32(24, sampleRate, true)
  view.setUint32(28, byteRate, true)
  view.setUint16(32, blockAlign, true)
  view.setUint16(34, BITS_PER_SAMPLE, true)

  writeAscii(36, 'data')
  view.setUint32(40, dataSize, true)

  // PCM 数据
  let offset = WAV_HEADER_BYTES
  for (let i = 0; i < pcm.length; i += 1) {
    view.setInt16(offset, pcm[i], true)
    offset += 2
  }

  return buffer
}

function getAudioContextCtor() {
  if (typeof window === 'undefined') return null
  return window.AudioContext || window.webkitAudioContext || null
}

function getOfflineCtor() {
  if (typeof window === 'undefined') return null
  return window.OfflineAudioContext || window.webkitOfflineAudioContext || null
}

/** 是否具备 WAV 转码能力（决定是否降级到文字输入） */
export function canTranscode() {
  return !!(getAudioContextCtor() && getOfflineCtor())
}

/**
 * 浏览器：录音 Blob → 16kHz 单声道 WAV Blob。
 * @param {Blob} blob MediaRecorder 产出的音频
 * @param {number} [targetRate=16000]
 * @returns {Promise<Blob>}
 */
export async function blobToWav16kMono(blob, targetRate = 16000) {
  const AudioCtor = getAudioContextCtor()
  const OfflineCtor = getOfflineCtor()
  if (!AudioCtor || !OfflineCtor) {
    throw new Error('当前浏览器不支持音频转码')
  }

  const arrayBuffer = await blob.arrayBuffer()
  const audioCtx = new AudioCtor()
  let decoded
  try {
    decoded = await audioCtx.decodeAudioData(arrayBuffer)
  } finally {
    if (typeof audioCtx.close === 'function') {
      audioCtx.close().catch(() => {})
    }
  }

  const frames = Math.max(1, Math.ceil(decoded.duration * targetRate))
  // 声道数固定 1：OfflineAudioContext 会自动下混
  const offline = new OfflineCtor(1, frames, targetRate)
  const source = offline.createBufferSource()
  source.buffer = decoded
  source.connect(offline.destination)
  source.start(0)

  const rendered = await offline.startRendering()
  const samples = rendered.getChannelData(0)
  return new Blob([encodeWavPCM16(samples, targetRate)], { type: 'audio/wav' })
}

export const WAV_CONSTANTS = { WAV_HEADER_BYTES, BITS_PER_SAMPLE, NUM_CHANNELS }
