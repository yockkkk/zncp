/**
 * WAV 编码器单测（纯函数，Node 直接跑）。
 * 运行：node tests/wav.test.cjs
 */
const assert = require('node:assert')

async function main() {
  const { encodeWavPCM16, float32ToInt16, WAV_CONSTANTS } =
    await import('../src/platform/voice/wav.js')

  const SAMPLE_RATE = 16000
  const { WAV_HEADER_BYTES, BITS_PER_SAMPLE, NUM_CHANNELS } = WAV_CONSTANTS

  // ---- 1. 头部结构与长度 ----
  const samples = new Float32Array([0, 0.5, -0.5, 1, -1])
  const buffer = encodeWavPCM16(samples, SAMPLE_RATE)
  const view = new DataView(buffer)

  assert.strictEqual(WAV_HEADER_BYTES, 44, 'WAV 头必须是 44 字节')
  assert.strictEqual(BITS_PER_SAMPLE, 16, '位深必须是 16')
  assert.strictEqual(NUM_CHANNELS, 1, '必须是单声道')

  const ascii = (offset, len) =>
    Array.from({ length: len }, (_, i) => String.fromCharCode(view.getUint8(offset + i))).join('')

  assert.strictEqual(ascii(0, 4), 'RIFF', 'RIFF 标识')
  assert.strictEqual(ascii(8, 4), 'WAVE', 'WAVE 标识')
  assert.strictEqual(ascii(12, 4), 'fmt ', 'fmt 子块')
  assert.strictEqual(ascii(36, 4), 'data', 'data 子块')

  const dataSize = samples.length * (BITS_PER_SAMPLE / 8)
  assert.strictEqual(view.getUint32(16, true), 16, 'fmt 子块大小=16')
  assert.strictEqual(view.getUint16(20, true), 1, 'audioFormat=1 (PCM)')
  assert.strictEqual(view.getUint16(22, true), NUM_CHANNELS, '声道数=1')
  assert.strictEqual(view.getUint32(24, true), SAMPLE_RATE, '采样率=16000')
  assert.strictEqual(view.getUint32(28, true), SAMPLE_RATE * NUM_CHANNELS * 2, 'byteRate')
  assert.strictEqual(view.getUint16(32, true), NUM_CHANNELS * 2, 'blockAlign')
  assert.strictEqual(view.getUint16(34, true), BITS_PER_SAMPLE, 'bitsPerSample=16')
  assert.strictEqual(view.getUint32(40, true), dataSize, 'data 大小')
  assert.strictEqual(view.getUint32(4, true), 36 + dataSize, 'RIFF chunkSize=36+dataSize')
  assert.strictEqual(buffer.byteLength, WAV_HEADER_BYTES + dataSize, '总长度=44+dataSize')

  // ---- 2. 采样量化与削顶 ----
  const pcm = float32ToInt16(Float32Array.from([0, 1, -1, 2, -2, 0.5]))
  assert.strictEqual(pcm[0], 0, '0 → 0')
  assert.strictEqual(pcm[1], 32767, '1 → 32767')
  assert.strictEqual(pcm[2], -32768, '-1 → -32768')
  assert.strictEqual(pcm[3], 32767, '越界正值削顶到 32767')
  assert.strictEqual(pcm[4], -32768, '越界负值削顶到 -32768')
  assert.strictEqual(pcm[5], Math.round(0.5 * 0x7fff), '0.5 正半轴线性映射')

  // ---- 3. 写回数据区的字节序（PCM16 小端）----
  const one = encodeWavPCM16(Float32Array.from([1]), SAMPLE_RATE)
  const oneView = new DataView(one)
  assert.strictEqual(oneView.getInt16(44, true), 32767, '首样本按小端写入')

  // ---- 4. 空输入不应抛错 ----
  const empty = encodeWavPCM16(new Float32Array(0), SAMPLE_RATE)
  assert.strictEqual(empty.byteLength, WAV_HEADER_BYTES, '空采样仅产出头部')

  console.log('[wav.test] WAV 编码器：头部结构 / 长度 / 量化削顶 / 小端字节序 / 空输入 全部通过')
}

main().catch((err) => {
  console.error('[wav.test] 失败:', err)
  process.exit(1)
})
