/**
 * 动态工作流：评估「把 food-recommend-h5 打包成 WebView APK」的可行性与工作量。
 * 只读评估，不改仓库代码。产出 docs/_notes/wv-*.md 素材 + 结论。
 */
export const meta = {
  name: 'webview-apk-feasibility',
  description: '核实 Android WebView 能力边界、打包工具链兼容性与两条资源加载路线的真实影响',
  phases: [
    { title: 'Probe', detail: '3 个维度并行：WebView 能力边界 / 工具链兼容 / 加载路线影响' },
    { title: 'Verify', detail: '独立复核：版本号、API 名称、配置项是否准确' },
    { title: 'Synthesize', detail: '合成可执行结论与推荐路线' },
  ],
}

const NOTES = 'c:/Users/29602/Desktop/cany/docs/_notes'

const COMMON = [
  '你在评估一个具体问题：**能否把仓库里的 H5 前端打包成 Android WebView APK，以及有多复杂**。',
  '',
  '仓库：c:/Users/29602/Desktop/cany',
  '- H5 工程：food-recommend-h5/（Vue3 + Vite，已上线 https://h5.hynu.site，构建产物仅 603K）',
  '- 后端：food-recommend-backend/（Spring Boot，生产 https://food.hynu.site）',
  '',
  '## 已核实的事实（不要再花时间验证这些，直接用）',
  '1. **本机无 Android 工具链**：无 Android SDK、无 gradle、无 adb、无 Android Studio；有 **JDK 24**（`JAVA_HOME=C:\\IDEA\\jdk`）',
  '2. **后端 CORS 白名单**（`WebConfig.java:29-33`）：`http://localhost:*`、`https://localhost:*`、`https://food.hynu.site`、`https://*.hynu.site`',
  '3. **WebSocket 的 Origin 白名单**（`WebSocketConfig.java:23`）：默认 `http://localhost:5173,http://127.0.0.1:5173`；生产由 nginx **剥离 Origin** 解决（`food-recommend-h5/nginx.conf`）',
  '4. **H5 已把 API 基址做成相对路径** `/api`（同源构建模式 `npm run build:same-origin`），另有绝对基址模式',
  '5. **H5 依赖的浏览器能力**（已 grep 确认）：`getUserMedia`/`MediaRecorder`（录音）、`AudioContext`/`OfflineAudioContext`（转 16kHz WAV）、`<input type="file" accept="image/*" capture="environment">`（拍照）、原生 `WebSocket`（STOMP）、`navigator.clipboard`（剪贴板）、`navigator.vibrate`（振动）、`localStorage`',
  '6. **H5 小屏适配已就绪**：`shell.css:185` 有 `@media (max-width: 900px)` 收起演示面板；`index.html` viewport 已设 `viewport-fit=cover` + 禁缩放',
  '7. **H5 无 PWA 配置**：无 `public/` 目录、无 manifest、无 Service Worker',
  '',
  '## 铁律',
  '- 涉及**版本号、API 名称、Gradle 配置项、Manifest 权限名**的判断，必须准确到可直接照做；不确定就标注【不确定】并说明依据来源与置信度。',
  '- 优先用 WebSearch/WebFetch 核实**官方文档或权威来源**（Android Developers、Capacitor 官方文档、Gradle/AGP 兼容性表），不要凭记忆断言版本兼容性。',
  '- 区分「确定」（有官方/代码证据）与「推断」。',
  '- 明确区分「需要写原生代码」与「Web 侧就能解决」——这是评估工作量的关键。',
  '- 本任务**只读**：不要修改仓库任何文件，只写你自己的笔记到 ' + NOTES + '/{KEY}.md。',
  '',
  '## 输出',
  '**① 详细笔记写到 ' + NOTES + '/{KEY}.md**（120~300 行）：结论先行，每条带依据。',
  '**② 回传紧凑摘要**（schema，每条 ≤80 字）。',
].join('\n')

const SCHEMA = {
  type: 'object',
  properties: {
    key: { type: 'string' },
    title: { type: 'string' },
    notesPath: { type: 'string' },
    notesLines: { type: 'number' },
    facts: { type: 'array', items: { type: 'string' } },
    needsNativeCode: { type: 'array', items: { type: 'string' } },
    blockers: { type: 'array', items: { type: 'string' } },
    uncertainty: { type: 'array', items: { type: 'string' } },
  },
  required: ['key', 'title', 'notesPath', 'notesLines', 'facts', 'needsNativeCode', 'blockers', 'uncertainty'],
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
    key: 'wvA-capability',
    title: 'Android WebView 能力边界：哪些必须写原生代码',
    prompt: [
      '## 你的维度：逐项判定 H5 的每个能力在 Android WebView 里的实际可用性',
      '',
      '必须逐项回答「**是否需要写 Android 原生代码 / 需要哪些 Manifest 权限 / 不做会怎样**」：',
      '1. **麦克风录音**（`getUserMedia` + `MediaRecorder`）：WebView 里能否用？需要 `WebChromeClient.onPermissionRequest` 吗？需要哪些 Manifest 权限？需要运行时申请吗？不处理会是什么现象（静默失败还是弹窗）？',
      '2. **WAV 转码**（`AudioContext` / `OfflineAudioContext`）：WebView 是否支持？有无已知限制？',
      '3. **拍照/选图**（`<input type="file" accept="image/*" capture="environment">`）：⚠️ 重点核实——WebView 默认是否**点击无反应**？必须重写 `WebChromeClient.onShowFileChooser` 吗？需要 `CAMERA` 权限吗（还是走系统文件选择器就不需要）？',
      '4. **WebSocket（wss）**：WebView 是否正常？**Origin 头在 WebView 里是什么**？是否会因 Origin 白名单被后端拒绝？',
      '5. **剪贴板** `navigator.clipboard`：WebView 是安全上下文吗？需要额外授权吗？`execCommand` 兜底可用吗？',
      '6. **振动** `navigator.vibrate`：⚠️ 重点核实——**Android WebView 是否支持 `navigator.vibrate`**？若不支持，需要写原生桥接（`Vibrator` + `VIBRATE` 权限）吗？',
      '7. **localStorage**：需要 `setDomStorageEnabled(true)` 吗？App 卸载/清数据后会丢吗？**WebView 升级或重建会导致数据丢失吗？**',
      '8. **本地存储/登录态长期保持**：若用户长期不打开 App，localStorage 里的 JWT 与 guest openid 是否会失效或被系统清理？',
      '',
      '另外回答：**Android System WebView 的版本碎片化**会不会成为风险（老设备上的 WebView 版本过低导致某些 API 不可用）？给出可接受的最低 WebView 版本建议（Chrome 版本号）。',
      '',
      '可用 WebSearch 核对官方文档（Android Developers 的 WebView 与 WebChromeClient 文档）。',
    ].join('\n'),
  },
  {
    key: 'wvB-toolchain',
    title: '打包工具链：路线选择与版本兼容（含本机 JDK 24 问题）',
    prompt: [
      '## 你的维度：给出「照做就能出 APK」的工具链方案',
      '',
      '必须回答：',
      '1. **PDK/JDK 兼容性**：⚠️ 本机是 **JDK 24**。当前 Android Gradle Plugin（AGP）支持到哪个 JDK？**JDK 24 能否直接用**？如果不能，正确做法是「装 JDK 17 并用 Gradle toolchain 指定」还是别的？给出**具体版本号**（AGP 版本 ↔ Gradle 版本 ↔ JDK 版本 ↔ compileSdk 的对应关系表）。',
      '2. **三条路线的对比**（含各自需要装什么、大概多大）',
      '   - **A. 纯手写 Android 工程**（WebView + Gradle，不用任何打包框架）：最小工程需要哪些文件？能否完全不装 Android Studio、只用命令行 SDK + Gradle 构建出 APK？（`sdkmanager` / `gradlew assembleDebug`）',
      '   - **B. Capacitor**：`npm i @capacitor/core @capacitor/cli @capacitor/android` 之后做什么？它相比手写 WebView 多解决/多引入了什么？它对本地资源的加载方式与 Origin 是什么？仍然需要 Android SDK 吗？',
      '   - **C. Cordova / 其它**：是否还值得考虑？',
      '3. **本机能否打包**：基于「有 JDK 24、无 SDK/gradle/adb/Studio」的现状，给出**最短可行路径**（要下载什么、总量多大、大概几步）。若可行，给出可复制的命令行。',
      '4. **APK 签名与分发**：debug APK 能否直接装到手机？release 需要什么（keystore、`keytool`、`apksigner`）？比赛演示只用 debug 是否足够？',
      '5. **构建产物体积预期**：一个只有 WebView 壳、无第三方 SDK 的 APK 大概多大？',
      '',
      '可用 WebSearch 核实 AGP/Gradle/JDK 官方兼容性表与 Capacitor 官方文档。**版本号必须准确。**',
    ].join('\n'),
  },
  {
    key: 'wvC-loading-routes',
    title: '两条资源加载路线的端到端影响（结合本仓真实配置）',
    prompt: [
      '## 你的维度：对比「加载远程 URL」vs「内置本地资源」，用本仓真实配置算出后果',
      '',
      '背景事实（已核实）：后端 CORS 白名单 = `http://localhost:*`、`https://localhost:*`、`https://food.hynu.site`、`https://*.hynu.site`；WebSocket 的 Origin 在生产由 nginx **剥离**（`food-recommend-h5/nginx.conf` 的 `/ws` 段）；H5 有「同源相对 `/api`」与「绝对基址」两种构建模式。',
      '',
      '必须回答：',
      '1. **路线一：WebView 直接加载 `https://h5.hynu.site/`**',
      '   - 页面 Origin 是什么？对 `/api` 是同源吗（还需要 CORS 吗）？对 `/ws` 握手，Origin 会被 nginx 剥离吗？',
      '   - **是否需要改任何后端配置**？',
      '   - 登录态（localStorage 里的双令牌 + guest openid）能否在 App 重启后保持？',
      '   - 缺点是什么（断网可用性、首屏依赖网络、更新方式）？',
      '2. **路线二：把 `dist/` 内置进 APK 本地加载**',
      '   - 用 `file:///android_asset/` 加载时 **Origin 是什么**（`null`？）→ 对 `/api` 的 CORS 会怎样？→ **必须改后端 CORS 白名单吗**？',
      '   - 用 `WebViewAssetLoader`（`https://appassets.androidplatform.net/`）加载时 Origin 是什么？→ 是否在白名单内？→ 是否仍需改后端？',
      '   - 本地加载时 WebSocket 的 Origin 是什么？nginx 剥离 Origin 是否仍然兜住？',
      '   - 本地构建时 API 基址该用哪个模式（相对 `/api` 会指向 appassets 域，必然失败吧？）→ 必须用绝对基址吗？',
      '   - 优点（离线可用、首屏快、无需联网）与代价（要重新构建 + 可能改后端 + 更新需发版）',
      '3. **混合路线**：本地加载壳 + 远程 API，是否是最佳折中？有无已知坑？',
      '4. **给出明确推荐**：针对「**比赛现场演示**」这个场景（重点：稳定、不出错、观感像原生 App），推荐哪条路线？为什么？',
      '5. **现场风险清单**：手机没网、后端挂掉、麦克风权限被拒、演示机是 iOS（要给 iOS 方案吗）——逐条给应对。',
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
        '**请独立核实下面的关键论断**（可用 WebSearch 查官方文档；也可以读仓库代码核实与仓库相关的部分）：\n' +
        JSON.stringify({ facts: res.facts, needsNativeCode: res.needsNativeCode, blockers: res.blockers }, null, 1) +
        '\n\n核对要点（**这个任务的核心风险就是版本号与 API 名记错**）：\n' +
        '1. **版本号**（AGP / Gradle / JDK / compileSdk / Capacitor / Android System WebView 版本）是否与官方来源一致？\n' +
        '2. **API 与配置项名称**是否准确（`onPermissionRequest` / `onShowFileChooser` / `setDomStorageEnabled` / `WebViewAssetLoader` / Manifest 权限名等）？\n' +
        '3. 「必须写原生代码」的判定是否正确——有没有其实 Web 侧就能解决的？反之有没有漏掉的？\n' +
        '4. 与仓库相关的论断（CORS 白名单、nginx 剥离 Origin、构建模式）是否与本仓真实配置一致？\n' +
        '5. 有没有把「推断」说成「官方事实」？\n' +
        '发现错误写进 corrections；整体可靠就返回空数组（不要凑数）。confidence 给出你对修正后结论的整体置信度。',
      { label: 'verify:' + d.key, phase: 'Verify', schema: VERIFY_SCHEMA }
    ).then((v) => ({ dim: d, probe: res, verify: v }))
  }
)

const ok = probed.filter(Boolean)
log('评估完成：' + ok.length + ' / ' + DIMS.length)

phase('Synthesize')

const synth = await agent(
  COMMON +
    '\n\n## 你的角色：结论合成者\n' +
    '3 个维度的笔记与复核结果如下（**请打开 notes 文件读全文**）：\n\n' +
    JSON.stringify(
      ok.map((x) => ({
        title: x.dim.title,
        notes: x.probe.notesPath,
        facts: x.probe.facts,
        needsNativeCode: x.probe.needsNativeCode,
        blockers: x.probe.blockers,
        uncertainty: x.probe.uncertainty,
        corrections: (x.verify && x.verify.corrections) || [],
        confidence: (x.verify && x.verify.confidence) || 'unknown',
      })),
      null,
      1
    ) +
    '\n\n请写一份 ' +
    NOTES +
    '/wv-synthesis.md，**面向「要不要做、怎么做、多难」三个问题**，包含：\n' +
    '1. **一句话结论**：能不能打包？现在复不复杂？\n' +
    '2. **能力边界表**：H5 的每一项能力（录音/转码/拍照/WebSocket/剪贴板/振动/存储）→ 在 Android WebView 里是否需要原生代码 + 权限 + 不做会怎样。\n' +
    '3. **两条加载路线对比表**：是否需要改后端 / 是否离线可用 / 登录态 / 更新方式 / 现场风险。\n' +
    '4. **三条工具链路线的对比**：需要装什么、总下载量、最少步骤数、是否需要 Android Studio、产物大小。\n' +
    '5. **本机现状的自查结论**：为什么现在不能直接在本机出 APK；补齐需要什么；**JDK 24 这个坑怎么绕**。\n' +
    '6. **推荐路线**（针对比赛现场演示）与其**风险清单**（含 iOS 场景）。\n' +
    '7. **如果要做，最小实施步骤**（编号列表，含命令行级别的细节；标出哪些是我可以在仓库里生成的、哪些必须由用户在 Android 环境里执行）。\n' +
    '8. **不确定项**（哪些结论还需实测/官方确认）。\n\n' +
    '每条论断标注置信度；凡版本号必须写清来源。回传时每条 ≤80 字。',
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
    uncertainty: x.probe.uncertainty,
  })),
  synthesis: (synth && synth.items) || [],
}
