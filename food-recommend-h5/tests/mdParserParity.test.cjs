/**
 * 忠实性差分回归：H5 侧 mdParser / thinkingPhrases 与小程序原实现**逐字节比对**。
 * 运行：node tests/mdParserParity.test.cjs
 *
 * 价值：这两个模块是从 `food-recommend-miniprogram/utils/` 逐字移植的纯函数，
 * 本测试持续保证"H5 与小程序行为字节级一致"，是转写忠实性最有力的证据。
 * 代价：若小程序侧这两个文件被**有意**修改，本测试会失败 —— 这正是我们想要的信号
 * （提示需要重新移植并复核 H5 侧行为）。**因此不要为了让本测试变绿而放宽比对条件。**
 *
 * 注意：若原文件不存在（例如只 checkout 了 `food-recommend-h5` 子目录），本测试会
 * **明确报错并以非零码退出**，绝不静默跳过 —— 静默跳过等于假绿。
 */
const assert = require('node:assert/strict')
const fs = require('node:fs')
const path = require('node:path')

const MINIPROGRAM_UTILS = path.join(__dirname, '..', '..', 'food-recommend-miniprogram', 'utils')

/** 加载小程序原始实现；缺失时明确报错退出（不静默跳过） */
function loadOriginal(name) {
  const file = path.join(MINIPROGRAM_UTILS, name)
  if (!fs.existsSync(file)) {
    console.error(
      `[mdParserParity.test] 无法比对：缺少小程序原始实现 ${file}\n` +
        '  本测试需要同仓库的 food-recommend-miniprogram/utils/ 原文件（相对 H5 工程上一级）。\n' +
        '  请完整 checkout 仓库后再运行；不要通过跳过本测试来规避。'
    )
    process.exit(1)
  }
  return require(file)
}

// mdParser 比对语料（37 组）：覆盖空值/非法类型、各语法子集、XSS 与协议白名单、边界降级
const MD_CORPUS = [
  '',
  '普通文本',
  '本店**招牌**限量',
  '对我说`帮我加菜`即可',
  '- a\n- b',
  '1. x\n2. y',
  '# H1\n## H2\n###### H6',
  '| a | b |\n| --- | --- |\n| 1 | 2 |',
  '| a | b |',
  '```\ncode\n```',
  '<script>alert(1)</script>',
  '![alt](https://a.com/b.png)',
  '![x](javascript:alert(1))',
  '[t](https://e.com/m)',
  '[t](javascript:alert(1))',
  '点击[t](https://e.com/m)详情',
  '---',
  '***',
  '> quote\n> line2',
  'a\nb\n\nc',
  '**b** and *i* and `c`',
  '![i](https://a/b.png) and [l](https://a/b)',
  '&<>"\'',
  '12345',
  'a|b',
  '| 菜品 | 价格 |\n| :---: | --- |\n| 五花肉 | 32 |\n',
  '#### h4',
  '##### h5',
  '___',
  'text with 中文 and emoji 🎉',
  '```\nunclosed code',
  '> q',
  '* star item',
  '- dash',
  'a\n\n- l1\n- l2\n\nend',
  '[bad](ftp://x)',
  '![bad](data:image/png;base64,AA)'
]

// thinkingPhrases 比对语料（14 组）：覆盖空值/非法类型与每个关键词分支
const THINKING_CORPUS = [
  '',
  null,
  undefined,
  123,
  '查看待清台桌位',
  '催一下3号桌所有未上菜品',
  '推荐个菜',
  '结账买单',
  '需要纸巾倒水',
  '过敏忌口',
  '无关问题',
  '加菜',
  '订单进度',
  '清台'
]

function safeCall(fn, input) {
  try {
    return { value: fn(input) }
  } catch (e) {
    return { value: `THREW:${e.message}` }
  }
}

async function main() {
  const originalMd = loadOriginal('mdParser.js')
  const originalThinking = loadOriginal('thinkingPhrases.js')
  const portedMd = await import('../src/utils/mdParser.js')
  const portedThinking = await import('../src/utils/thinkingPhrases.js')

  // 先确认两侧都真的导出了函数（避免把"模块加载成空对象"误判为一致）
  assert.equal(typeof originalMd.parseMarkdown, 'function', '原实现应导出 parseMarkdown')
  assert.equal(typeof portedMd.parseMarkdown, 'function', 'H5 实现应导出 parseMarkdown')
  assert.equal(
    typeof originalThinking.pickThinkingPhrases,
    'function',
    '原实现应导出 pickThinkingPhrases'
  )
  assert.equal(
    typeof portedThinking.pickThinkingPhrases,
    'function',
    'H5 实现应导出 pickThinkingPhrases'
  )

  const failures = []
  let compared = 0

  // ---- mdParser：逐字节比对 ----
  MD_CORPUS.forEach((input, index) => {
    compared += 1
    const expected = safeCall(originalMd.parseMarkdown, input).value
    const actual = safeCall(portedMd.parseMarkdown, input).value
    if (expected !== actual) {
      failures.push(`mdParser #${index} input=${JSON.stringify(input)}`)
    }
  })

  // ---- thinkingPhrases：两个导出各比对一次 ----
  THINKING_CORPUS.forEach((input, index) => {
    compared += 2

    const expectedPhrases = safeCall(originalThinking.pickThinkingPhrases, input).value
    const actualPhrases = safeCall(portedThinking.pickThinkingPhrases, input).value
    if (JSON.stringify(expectedPhrases) !== JSON.stringify(actualPhrases)) {
      failures.push(
        `thinkingPhrases.pickThinkingPhrases #${index} input=${JSON.stringify(input)} ` +
          `expected=${JSON.stringify(expectedPhrases)} actual=${JSON.stringify(actualPhrases)}`
      )
    }

    const expectedTrace = safeCall(originalThinking.phraseForTrace, input).value
    const actualTrace = safeCall(portedThinking.phraseForTrace, input).value
    if (expectedTrace !== actualTrace) {
      failures.push(
        `thinkingPhrases.phraseForTrace #${index} input=${JSON.stringify(input)} ` +
          `expected=${JSON.stringify(expectedTrace)} actual=${JSON.stringify(actualTrace)}`
      )
    }
  })

  if (failures.length > 0) {
    console.error(
      `[mdParserParity.test] 与小程序的实现出现 ${failures.length} 处分歧（共比对 ${compared} 组）：`
    )
    failures.slice(0, 20).forEach((line) => console.error('  - ' + line))
    if (failures.length > 20) console.error(`  ... 其余 ${failures.length - 20} 处省略`)
    process.exit(1)
  }

  console.log(
    `[mdParserParity.test] 与小程序原实现逐字节一致：mdParser ${MD_CORPUS.length} 组、` +
      `thinkingPhrases ${THINKING_CORPUS.length} 组×2 导出（共 ${compared} 组比对）全部通过`
  )
}

main().catch((err) => {
  console.error('[mdParserParity.test] 失败:', err)
  process.exit(1)
})
