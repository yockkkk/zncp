/**
 * 动态工作流：定位四类问题
 *   1) 录音完全不成功
 *   2) 字体偏大一号
 *   3) 顾客就餐页与小程序的结构/内容差异
 *   4) ICP 备案 / APP 备案 合规
 * 只读诊断 + 给出可执行改法，不直接改仓库。
 */
export const meta = {
  name: 'zhiwei-h5-four-issues',
  description: '定位录音失败、字体偏大、dining 页差异、备案合规四个问题',
  phases: [
    { title: 'Probe', detail: '4 个维度并行排查' },
    { title: 'Verify', detail: '独立复核关键论断' },
    { title: 'Synthesize', detail: '合成可执行改法' },
  ],
}

const NOTES = 'c:/Users/29602/Desktop/cany/docs/_notes'

const COMMON = [
  '你在诊断「智味AI」H5 应用（含 Android WebView 壳）的四类问题之一。',
  '',
  '仓库：c:/Users/29602/Desktop/cany',
  '- H5（被诊断主体）：food-recommend-h5/（Vue3+Vite，8 页，线上 https://h5.hynu.site）',
  '- Android 壳（新做的）：food-recommend-h5/android/（WebView 加载上面的 URL，包名 site.hynu.zhiwei，已于服务器构建并发布）',
  '- 小程序（**权威参照**）：food-recommend-miniprogram/（被复刻的原版，H5 要求"忠实复刻"它）',
  '- 后端：food-recommend-backend/',
  '',
  '## 已知事实（不要重复验证）',
  '1. H5 是**忠实复刻**小程序做的：WXSS→CSS 由 `scripts/convert-wxss.mjs` 转换（rpx→0.5px、100vh→100%、page{}→.app-page、按页加 .page-<名> 作用域前缀）',
  '2. H5 画布固定 375×812，由 JS 算 `--app-scale = min(vw/375, dvh/812)` 等比缩放；<900px 时收起演示面板全屏铺满',
  '3. `src/styles/base.css:26` 已有 `-webkit-text-size-adjust: 100%`',
  '4. Android 壳的 WebView 配置在 `android/src/site/hynu/zhiwei/MainActivity.java` 的 `configureWebView()`，**未设置 `setTextZoom(...)`**',
  '5. H5 用 `guest_*` 访客身份（浏览器拿不到微信授权），小程序用真实微信 openid/昵称/手机号',
  '',
  '## 铁律',
  '- 结论必须带 `文件:行号` 证据；不确定就标注【不确定】并给置信度。',
  '- 明确区分「已证实的根因」与「候选原因（需真机验证）」。',
  '- **只读**：不要改仓库任何文件，只写笔记到 ' + NOTES + '/{KEY}.md。',
  '- 涉及外部规范（Android/浏览器行为/中国备案法规）优先用 WebSearch 核实官方来源。',
  '',
  '## 输出',
  '**① 笔记写到 ' + NOTES + '/{KEY}.md**（结论先行，带证据，120~300 行）',
  '**② 回传紧凑摘要**（schema，每条 ≤80 字）',
].join('\n')

const SCHEMA = {
  type: 'object',
  properties: {
    key: { type: 'string' },
    title: { type: 'string' },
    notesPath: { type: 'string' },
    notesLines: { type: 'number' },
    rootCauses: { type: 'array', items: { type: 'string' } },
    candidates: { type: 'array', items: { type: 'string' } },
    fixes: { type: 'array', items: { type: 'string' } },
    needsDeviceCheck: { type: 'array', items: { type: 'string' } },
  },
  required: ['key', 'title', 'notesPath', 'notesLines', 'rootCauses', 'candidates', 'fixes', 'needsDeviceCheck'],
}

const VERIFY_SCHEMA = {
  type: 'object',
  properties: {
    corrections: {
      type: 'array',
      items: {
        type: 'object',
        properties: {
          claim: { type: 'string' },
          problem: { type: 'string' },
          correction: { type: 'string' },
          evidence: { type: 'string' },
        },
        required: ['claim', 'problem', 'correction', 'evidence'],
      },
    },
    confidence: { type: 'string', enum: ['high', 'medium', 'low'] },
  },
  required: ['corrections', 'confidence'],
}

const DIMS = [
  {
    key: 'fixA-recording',
    title: '录音完全不成功 —— 根因定位',
    prompt: [
      '## 你的维度：为什么录音完全不成功',
      '',
      '⚠️ 用户原话：「录音完全不成功」。**没说是在哪失败**（手机浏览器？Android 壳？），所以两条运行环境都要分析，并给出「如何一分钟判定是哪条」。',
      '',
      '### H5 侧（先读这些，重点找**实现 bug**而不是猜配置）',
      '- `src/composables/useVoiceRecorder.js`（录音+转码+上传的编排）',
      '- `src/platform/voice/recorder.js`（MediaRecorder 状态机：isSupported/start/stop/cancel/onError、30s 上限、3s 自愈）',
      '- `src/platform/voice/wav.js`（decodeAudioData → OfflineAudioContext 重采样 → 16k 单声道 PCM16）',
      '- `src/stores/dining.js` 里录音相关：`startRecord`/`stopRecord`/`voiceSupported`/`onError` 处理、以及**失败后是否会永久禁用语音**',
      '- `src/views/DiningView.vue` 里长按录音的 pointer 事件绑定（`@pointerdown`/`@pointerup`/`@pointercancel`）',
      '- `src/views/WaiterVoiceRecommendView.vue` 同理（服务员代客语音点餐）',
      '',
      '**必须逐一核查这些高频坑**（每条给出代码证据，判断"是否成立"）：',
      '1. `getUserMedia({audio:true})` 的 Promise 是否被正确处理？有没有 `.catch` 缺失导致静默挂起？',
      '2. `voiceRecorder.start()` 是否有**永不 resolve** 的路径（例如 STARTING 阶段出错只走 onError 而不 reject）？',
      '3. `stop()` 的竞态：按下后立刻松开、或在 STARTING 期间松手，是否走通？',
      '4. **pointer 事件是否真的绑定在可交互元素上**？长按的 `pointerdown` 是否被父容器的 `touch-action`/`pointer-events` 或 `PullRefresh` 的指针捕获吃掉？',
      '5. `voiceSupported` 的计算依赖 `canTranscode()`（AudioContext/OfflineAudioContext 存在性）与 `MediaRecorder` 存在性 —— 在**部分 Android WebView** 上这两者是否都成立？（注意：WebView 是 Chromium，通常都有）',
      '6. 一旦失败，是否**永久禁用**了语音入口（`voiceSupported=false`）导致"再也不成功"？',
      '7. 上传环节：`filename` 是否确实带 `.wav`、field 名是否是 `file`、`formData` 是否含 `sessionId`+`openid`（后端按后缀判格式，不带 `.wav` 会被拒）',
      '8. 图片/表格里 `dining.js` 的录音分支是否与 `voice-recommend` 分支共用一个单例 recorder 而发生冲突',
      '',
      '### Android 壳侧（可能是权限没给到）',
      '读 `android/src/site/hynu/zhiwei/MainActivity.java`，重点核查：',
      '9. `onCreate` 里**启动时立刻申请 RECORD_AUDIO** —— 如果用户在系统弹窗里点了拒绝（或忽略），后续 `onPermissionRequest` 里 `hasPermission` 恒为 false，会一直 `request.deny()`，**表现为"录音完全不成功且不再弹窗"**。这个设计是否成立为根因？',
      '10. `onPermissionRequest` 里「先 requestPermissions 再立刻 request.deny()」的顺序对不对？H5 收到 deny 后 prompt 已 reject，用户授权后 H5 是否会自动重试？（去 H5 代码里找它失败后是否会重试，还是需要用户再长按一次）',
      '11. 是否还需要 `MODIFY_AUDIO_SETTINGS`？是否漏了 `onPermissionRequestCanceled` 的正确处理？',
      '12. 是否有 **HTTPS 安全上下文**问题？（h5.hynu.site 是 HTTPS，应无问题，但确认一下）',
      '13. **WebView 的 `setTextZoom` 无关**，但 `setMediaPlaybackRequiresUserGesture(false)` 是否真的设了？',
      '',
      '### 输出要求',
      '- 把候选原因**按可能性排序**，每条给：现象、代码证据、为什么会导致"完全不成功"、**如何在 1 分钟内验证是它**（例如看 `chrome://inspect` 的 console 报错文案、看 Android 应用权限页）。',
      '- 给出**最小修复方案**（H5 侧改什么、壳侧改什么），要具体到文件与行为。',
      '- 明确区分「H5 代码 bug」与「壳权限问题」——这两类的修法完全不同。',
    ].join('\n'),
  },
  {
    key: 'fixB-font-size',
    title: '字体偏大一号 —— 根因与精确改法',
    prompt: [
      '## 你的维度：为什么 H5 字体比小程序大，怎么精确缩小一号',
      '',
      '用户原话：「字体需要缩小一号」。需要先查清**是系统性偏差还是设计偏好**，再给改法。',
      '',
      '### 必须排查的方向（每条给出证据）',
      '1. **Android WebView 的系统字体缩放**：`WebSettings.setTextZoom()` 默认值是多少？**Android 的「显示大小/字体大小」无障碍设置会不会被 WebView 自动应用**？如果会，那用户手机上字体偏大就与他的系统设置有关，而小程序（WeChat 自绘）不受影响 —— 这能解释「小程序正常、H5 偏大」。**用 WebSearch 核实官方文档**，并在壳代码里确认没设 `setTextZoom`。给出修法与副作用（设 100 会不会让使用大字体的用户觉得小）。',
      '2. **`-webkit-text-size-adjust`**：`src/styles/base.css:26` 已设 100%，但它作用在哪个选择器上？够不够？Android WebView 的 font boosting（文字自动放大）触发条件是什么？我们的页面有 `<meta name="viewport" content="width=device-width,initial-scale=1">`，会不会已经抑制了 boosting？',
      '3. **rpx→px 换算基准**：读 `scripts/convert-wxss.mjs`，确认 rpx→0.5px 的换算。再算一遍：小程序里 750rpx = 屏幕宽度，H5 里画布固定 375px 再按 `vw/375` 缩放。**理论上两者字体应完全一致**——请验证这个推导，如果一致，那"偏大"就不是换算问题而是渲染环境问题；如果不一致，找出差多少。',
      '4. **canvas 缩放与 letterbox**：`--app-scale = min(vw/375, dvh/812)`。在 390/412/430 宽的机型上 scale 分别是多少？内容被放大多少百分比？这个放大**小程序也会有**吗（rpx 同样按屏宽缩放）？',
      '5. **对比具体元素**：挑 3~5 个代表性元素（如菜品名、价格、底部购物车栏、分类侧栏），把小程序 WXSS 的 `font-size` 与转换后 CSS 的 `font-size` 并排列出来，确认转换无损（rpx 值 × 0.5 = px 值）。若有偏差，错在转换脚本。',
      '',
      '### 输出要求',
      '- 明确结论：**是环境问题（WebView 放大）还是设计问题（就该调小）**，给证据。',
      '- 若确认要缩小一号，给出**最精确的改法**：改哪个文件的哪一行、是全局缩放（如 base.css 加一个根字号缩放因子）还是逐处调整。⚠️ 必须说明：H5 要求「忠实复刻小程序」，**全局改字号会破坏这个性质**——所以要么只在壳里做（WebView 层），要么明确告诉用户这是有意偏离。给出两种方案的取舍。',
    ].join('\n'),
  },
  {
    key: 'fixC-dining-parity',
    title: '顾客就餐页与小程序的结构/内容差异（重点：姓名/电话）',
    prompt: [
      '## 你的维度：顾客就餐页到底差在哪',
      '',
      '用户原话：「顾客就餐页面要模仿小程序啊，小程序排版，姓名电话啥都有，咋你这不行呢」。',
      '',
      '⚠️ 已核实：H5 的 `DiningView.vue:1036-1052` **确实有**「就餐人姓名 / 称呼」「联系电话（手机号）」表单，`:71-72` 也确实读 `customerName + customerPhoneMasked`；小程序对应在 `dining.wxml:781-797` 与 `:12`。**所以问题很可能不是"没做"，而是"取不到值"或"没显示出来"。请查清到底是哪种。**',
      '',
      '### 必须查清',
      '1. **顶栏 `pill-name`**（`dining.wxml:12` / `DiningView.vue:71-72`）：`customerName` 与 `customerPhoneMasked` 在 H5 里从哪来？存在哪个 store/字段？**在什么条件下会是空**？为空时回退显示什么（小程序回退 `partySizeText/partySize`，H5 呢）？',
      '   - 关键：小程序能在开台时从微信身份拿到昵称/手机号，**H5 用 `guest_*` 访客身份，天然没有姓名与手机号**。请确认这条链路在 H5 里的真实行为：是永远为空，还是顾客填了留资表单后就有了？',
      '2. **留资表单**（`:1036-1052`）：在 H5 里它是**弹窗/抽屉**还是**页面内联**？触发入口是什么（什么时候弹）？小程序里呢？两者的**触发时机与入口位置**是否一致？',
      '3. **整体排版差异**：把 `dining.wxml`（1176 行）与 `DiningView.vue`（约 1500 行）**按结构分区逐块对照**（顶部栏 / 分类侧栏+菜品列表 / AI Tab / 桌单 Tab / 购物车悬浮栏 / Copilot 抽屉 / 开台弹窗 / 留资弹窗），列出**遗漏的元素、顺序不同、显隐条件不同**的清单。用户说"排版"，所以要具体到"哪个区块缺了什么/位置不同"。',
      '4. **数据是否存在但没渲染**：检查 H5 是否已经拿到了这些数据（如 `d.customerName`、会话里的顾客档案）只是模板条件写错导致不显示。**这是最容易修也最可能的情况**。',
      '',
      '### 输出要求',
      '- 给一张**差异表**：区块 → 小程序有什么 → H5 有什么 → 差异类型（缺失/取不到值/条件不同/顺序不同）。',
      '- 对「姓名/电话」给出**明确的因果链**：数据从哪来 → 为什么空 → 怎么修（是否需要在 H5 加一个"首次进店填一次"的留资入口）。',
      '- 分优先级：哪些是"看起来不像小程序"的主因（用户一眼能看出的），哪些是细节。',
    ].join('\n'),
  },
  {
    key: 'fixD-icp',
    title: 'ICP 备案 / APP 备案 —— 合规现状与对策',
    prompt: [
      '## 你的维度：备案怎么办',
      '',
      '用户原话：「ICP备案咋办，我hynu有备案能解决吗」。',
      '',
      '已知：域名 `hynu.site` **已完成 ICP 备案**；线上服务 `https://h5.hynu.site`（H5）与 `https://food.hynu.site`（后端+管理端）；新做了一个 Android APK（`site.hynu.zhiwei`）发布在 `https://h5.hynu.site/zhiwei.apk`。**用途：比赛现场演示 + 可能给评委/观众下载。**',
      '',
      '### 必须查清（**要用 WebSearch 核实中国现行规定，不要凭记忆**）',
      '1. **ICP 备案是否覆盖子域名**：`hynu.site` 备案后，`h5.hynu.site` / `food.hynu.site` 这类子域名是否需要单独备案？同一主体同一接入商下呢？',
      '2. **APP 备案（移动互联网应用程序备案）**：自 2023 年工信部要求以来，现状（2026 年）是怎样的？**谁需要办**（自己分发 APK 算不算？只在网站上放个 APK 下载链接算不算？）？不办的后果是什么（下架/断网/罚款）？办理前提（是否要求先有 ICP 备案、是否需要软著）？',
      '3. **「网站提供的 APP 下载」是否触发额外要求**：把 APK 放在自己的网站上供下载，这属于什么性质？需要 APP 备案吗？需要应用商店上架吗？',
      '4. **比赛演示场景的边界**：如果**只在比赛现场用几台自己的设备演示**、不公开发布、不对外提供下载——是否完全不需要备案？（这一点用户最关心，要说清"做到什么程度才需要办"。）',
      '5. **风险清单**：如果继续把 APK 挂在 h5.hynu.site 上公开可下载，最坏情况是什么？有没有更低风险的替代（例如：只在现场用数据线安装、把 APK 放局域网、把下载页加访问限制）。',
      '6. **hynu.site 的备案能解决什么、不能解决什么**：明确边界——ICP 备案解决「网站/域名可接入」，不解决「APP 需要 APP 备案」「应用商店上架需软著」。',
      '',
      '### 输出要求',
      '- 给一个**决策表**：场景（仅现场演示数据线安装 / 现场扫码下载 / 公开挂网站 / 上架应用商店）→ 需要什么备案 → 风险等级。',
      '- 明确回答「hynu 的备案能不能解决」：能解决哪部分、不能解决哪部分。',
      '- **每条结论标注来源与时间**（法规会变，必须给出来源链接与发布日期）。',
      '- 若某些细节无法确证，明确写「不确定」并说明该向谁确认（如接入商/管局）。',
    ].join('\n'),
  },
]

phase('Probe')

const probed = await pipeline(
  DIMS,
  (d) =>
    agent(COMMON + '\n\n' + d.prompt + '\n\n你的 KEY 是 ' + d.key + '，笔记写到 ' + NOTES + '/' + d.key + '.md', {
      label: 'probe:' + d.key,
      phase: 'Probe',
      schema: SCHEMA,
    }),
  (res, d) => {
    if (!res) return null
    return agent(
      COMMON +
        '\n\n## 你的角色：独立复核者（只核对，不写笔记）\n' +
        '另一位工程师对「' +
        d.title +
        '」写了笔记：' +
        NOTES +
        '/' +
        d.key +
        '.md\n' +
        '**请亲自回源核实下面的论断**（读代码 / 用 WebSearch 查官方来源，不要相信转述）：\n' +
        JSON.stringify({ rootCauses: res.rootCauses, candidates: res.candidates, fixes: res.fixes }, null, 1) +
        '\n\n核对要点：\n' +
        '1. 「已证实的根因」是否真的被代码/官方文档证实？还是只是"看起来像"？\n' +
        '2. 引用的 `文件:行号` 附近是否真是那段逻辑？说的类/方法/字段是否真实存在？\n' +
        '3. 修复方案是否会**破坏「忠实复刻小程序」这个既有约束**？（本项目对忠实性有硬要求）\n' +
        '4. 涉及法规的结论，来源是否官方、是否现行（2026 年）？有没有把旧规定当现行？\n' +
        '5. 有没有把「推断」写成「事实」？\n' +
        '发现错误写进 corrections；整体可靠就返回空数组（不要凑数）。',
      { label: 'verify:' + d.key, phase: 'Verify', schema: VERIFY_SCHEMA }
    ).then((v) => ({ dim: d, probe: res, verify: v }))
  }
)

const ok = probed.filter(Boolean)
log('诊断完成：' + ok.length + ' / ' + DIMS.length)

phase('Synthesize')

const synth = await agent(
  COMMON +
    '\n\n## 你的角色：诊断总结合成者\n' +
    '四个维度的笔记与复核结果如下（**请打开 notes 文件读全文**）：\n\n' +
    JSON.stringify(
      ok.map((x) => ({
        title: x.dim.title,
        notes: x.probe.notesPath,
        rootCauses: x.probe.rootCauses,
        candidates: x.probe.candidates,
        fixes: x.probe.fixes,
        needsDeviceCheck: x.probe.needsDeviceCheck,
        corrections: (x.verify && x.verify.corrections) || [],
        confidence: (x.verify && x.verify.confidence) || 'unknown',
      })),
      null,
      1
    ) +
    '\n\n写一份 ' + NOTES + '/four-issues-synthesis.md，要求：\n' +
    '1. **每个问题一段**，格式：现象 → **已证实的根因**（或"尚未证实，最可能的候选"）→ 改法（具体到文件与行为）→ 需要真机验证什么。\n' +
    '2. **按「我能改的」与「只能用户做的」分开**：哪些是我立即能改代码解决的，哪些必须用户在手机上操作/确认的。\n' +
    '3. **风险提示**：任何会破坏「忠实复刻小程序」性质的改动，必须显式标注并给出替代方案。\n' +
    '4. **不确定项**单列，写清"需要什么信息才能确定"（例如：录音失败是在浏览器还是壳里？失败时页面提示什么文案？）。\n' +
    '5. 若四个维度之间存在关联（例如字体问题在浏览器与壳里成因不同），要点出来。\n\n' +
    '回传时每条 ≤80 字。',
  {
    label: 'synthesize',
    phase: 'Synthesize',
    schema: {
      type: 'object',
      properties: {
        items: {
          type: 'array',
          items: {
            type: 'object',
            properties: {
              label: { type: 'string' },
              detail: { type: 'string' },
              evidence: { type: 'string' },
            },
            required: ['label', 'detail', 'evidence'],
          },
        },
      },
      required: ['items'],
    },
  }
)

return {
  dims: ok.map((x) => ({
    key: x.dim.key,
    title: x.dim.title,
    notes: x.probe.notesPath,
    notesLines: x.probe.notesLines,
    confidence: (x.verify && x.verify.confidence) || 'unknown',
    corrections: (x.verify && x.verify.corrections) || [],
    needsDeviceCheck: x.probe.needsDeviceCheck,
  })),
  synthesis: (synth && synth.items) || [],
}
