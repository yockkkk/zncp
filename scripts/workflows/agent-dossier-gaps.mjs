/**
 * 动态工作流（补漏）：覆盖第一轮批判者指出的 8 条「与智能体强相关但无人看过」的代码路径。
 * 4 个维度并行深读 → 每维度独立复核 → 1 个汇总者（含对既有三稿结论的修订）。
 * 产出：docs/_notes/gap*.md、docs/_notes/synth-gap-merge.md
 */
export const meta = {
  name: 'agent-dossier-gaps',
  description: '补齐未被覆盖的智能体相关链路，并修订既有结论',
  phases: [
    { title: 'DeepDive', detail: '4 个维度并行深读未覆盖链路' },
    { title: 'Verify', detail: '每维度独立复核，校准行号与论断强度' },
    { title: 'Merge', detail: '汇总为一节，并显式修订既有三稿的结论' },
  ],
}

const NOTES_DIR = 'c:/Users/29602/Desktop/cany/docs/_notes'
const BACKEND = 'food-recommend-backend/src/main/java/com/example/foodrecommend'

const COMMON = [
  '你在为一个「多智能体餐饮系统」（智味AI）撰写实现级技术档案做**补漏**。',
  '第一轮已深读 13 个智能体的主体实现（笔记在 ' + NOTES_DIR + '/*.md），',
  '但完备性批判指出有一批**与智能体强相关却完全没人看过**的代码路径。你的任务就是补上它们。',
  '',
  '仓库根目录：c:/Users/29602/Desktop/cany',
  '后端代码：' + BACKEND + '/',
  '',
  '## 为什么这些路径重要（背景）',
  '这些不是边角料——它们决定了「智能体的输出如何真正抵达用户」以及「多实例部署时会不会越权/丢消息」。',
  '例如：服务员屏幕上的实时告警，唯一的送达通道是一条「事务性 Outbox + 定时轮询」；',
  '如果它只是 at-most-once 或重启丢积压，那所有 Agent 的实时能力都是纸面的。',
  '',
  '## 写作要求',
  '**① 详细笔记写入 ' + NOTES_DIR + '/{KEY}.md**，结构：',
  '   ## 1. 这段代码解决什么问题（一句话）',
  '   ## 2. 实现机制（逐步，标注 文件:行号）',
  '   ## 3. 关键契约（表结构/字段/超时值/线程模型）',
  '   ## 4. 具体难点与隐藏风险（现象 → 为什么难 → 现状 → 后果）',
  '   ## 5. 与智能体主体的耦合点（它服务于哪个 Agent 的什么能力）',
  '   ## 6. 可复用技术模式（删掉业务后是否还成立）',
  '   ## 7. 证据索引（file:line）',
  '   目标 120~300 行。',
  '',
  '**② 回传紧凑摘要**（schema 约束，每条 ≤80 字）。',
  '',
  '## 铁律',
  '- 必须真读代码，结论要带 文件:行号。读不到就写进 openQuestions，不要猜。',
  '- 区分「事实」与「推断」，推断要显式标注。',
  '- **特别注意甄别「看起来实现了其实没实现」**：注释写了机制、配置项没人读、异常被静默吞、',
  '  条件分支永不可达——这类"摆着"的东西是本文档最该提醒读者的。',
  '- 不要只描述代码做什么，要说清**做得对不对、边界在哪、什么情况下会失效**。',
].join('\n')

const DEEP_SCHEMA = {
  type: 'object',
  properties: {
    key: { type: 'string' },
    title: { type: 'string' },
    notesPath: { type: 'string' },
    notesLines: { type: 'number' },
    mechanisms: { type: 'array', items: { type: 'string' } },
    risks: { type: 'array', items: { type: 'string' } },
    coupling: { type: 'array', items: { type: 'string' } },
    reusable: { type: 'array', items: { type: 'string' } },
    openQuestions: { type: 'array', items: { type: 'string' } },
  },
  required: ['key', 'title', 'notesPath', 'notesLines', 'mechanisms', 'risks', 'coupling', 'reusable', 'openQuestions'],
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
    unsupportedClaims: { type: 'array', items: { type: 'string' } },
    notesQuality: { type: 'string', enum: ['solid', 'thin', 'wrong'] },
  },
  required: ['corrections', 'unsupportedClaims', 'notesQuality'],
}

const DIMENSIONS = [
  {
    key: 'gapA-event-egress',
    title: '事件出口：Outbox → 轮询 → STOMP 订阅隔离',
    prompt: [
      '## 你的维度：智能体输出如何抵达服务员屏幕',
      '',
      '- `' + BACKEND + '/service/impl/WaiterNotificationServiceImpl.java`（约 1000 行，重点 :62、:104-137、:230-245、:646-700、:674-700、:711-727、:871-877、:949-951）',
      '- `' + BACKEND + '/config/WebSocketAuthChannelInterceptor.java`（:26-88）',
      '- `' + BACKEND + '/config/WebSocketConfig.java`（:26-41）',
      '- `' + BACKEND + '/service/WaiterNotificationService.java` + 相关 entity（waiter_notification_event 表）',
      '',
      '必须回答：',
      '1. 事务性 Outbox 的**完整链路**：业务事务何时写事件表？谁轮询（间隔多少）？如何转成 STOMP 广播？广播到哪个 topic？',
      '2. **水位线（watermark）机制**：起始水位怎么定？重启后会怎样？会不会丢积压事件？（批判者怀疑「重启置为最大 id → 停机积压永久丢弃」）请核实。',
      '3. **多实例部署**会怎样？（重复广播？漏广播？）',
      '4. STOMP 鉴权：握手与 CONNECT 帧分别校验什么？**订阅隔离**是怎么做的？注释里说的「单门店模型」意味着多门店时会怎样越权？',
      '5. `@PostConstruct` 里执行 DDL 的那段（:104-137）：做了什么？异常如何处理？成功与失败能区分吗？',
      '6. 这段链路整体是 at-least-once / at-most-once / exactly-once 中的哪种？给出证据。',
    ].join('\n'),
  },
  {
    key: 'gapB-feedback-boost',
    title: '采纳反馈反哺召回子系统（独立向量集合 + 独立 DLQ）',
    prompt: [
      '## 你的维度：Agent 4 的采纳结果如何反哺 Agent 3 的召回',
      '',
      '- `' + BACKEND + '/service/impl/RecommendationHistoryServiceImpl.java`（:37-192）',
      '- `' + BACKEND + '/config/FeedbackBoostProperties.java`（:10-18）',
      '- `' + BACKEND + '/service/impl/DishMatchingServiceImpl.java`（:108-147 的 boost 分支）',
      '- 相关：搜 feedback boost / boost / indexAdoption / FeedbackBoost 的所有引用点；找它用的是哪个 Qdrant 集合名',
      '',
      '必须回答：',
      '1. 这套「反哺」的**闭环是什么**：谁写、写什么、谁读、读出来怎么影响召回排序？',
      '2. 为什么它用**独立的 Qdrant 集合**而不是复用菜品向量集合？独立 DLQ 表是谁？（批判者提到 `feedback_index_dlq`，核实是否同一个还是两套）',
      '3. boost 的**权重/衰减**规则是什么？配置项有哪些、默认值多少、**是否真的被读到**？',
      '4. `@Async` 与 `@Retryable` 叠加在同一方法上（:37-41、:80-89）：AOP 代理顺序如何？重试到底生效吗？@Recover 会不会被 @Async 包住？',
      '5. 这段链路的**失败模式**：Qdrant 不可用时怎么办？有没有静默吞异常？',
    ].join('\n'),
  },
  {
    key: 'gapC-budget-concurrency',
    title: '预算与并发治理：限流、会话锁、超时预算、traceId',
    prompt: [
      '## 你的维度：保护 LLM 预算与请求并发的治理层',
      '',
      '- `' + BACKEND + '/service/impl/CustomerDailyRateLimitService.java`（:26-86）',
      '- `' + BACKEND + '/service/impl/LocalCustomerSessionLockService.java`（:15-45）',
      '- `' + BACKEND + '/config/HttpClientConfig.java`（:34-88）',
      '- `' + BACKEND + '/agent/bi/fc/DeepSeekChatClient.java`（:48-60）',
      '- `' + BACKEND + '/config/AsyncConfig.java`（:23-63）',
      '- `' + BACKEND + '/config/MdcFilter.java`（:16-35）',
      '',
      '必须回答：',
      '1. **日限流**：按什么维度限（顾客/会话/IP）？阈值多少？计数存哪？**多实例部署时还准吗**？超限后用户看到什么？',
      '2. **会话串行锁**：为什么要串行？锁的实现（本地 Map/ReentrantLock？）？锁超时/异常时会不会死锁或永久占锁？多实例时保护还成立吗？',
      '3. **三层超时预算**：OkHttp 客户端超时、SSE 超时、单轮 LLM 超时各是多少？它们**互相牵制**在哪（例如 SSE 180s 而单轮 20s × 最大轮次 8 = 160s，是否逼近上限）？有没有人能改一处忘另一处？',
      '4. `@Async` 线程池配置：核心/最大线程、队列、拒绝策略（CallerRunsPolicy 的背压含义）、是否 daemon？',
      '5. **traceId 跨线程**：MdcFilter 是否设置了 TaskDecorator？异步 Agent 链路的日志里有 traceId 吗？没有的话排障会怎样？',
    ].join('\n'),
  },
  {
    key: 'gapD-schema-and-cleanup',
    title: '数据契约治理：多套 DDL、运行期建表、向量清理顺序、密文列',
    prompt: [
      '## 你的维度：数据契约与迁移治理（决定了系统在真实 MySQL 上能不能跑起来）',
      '',
      '- `' + BACKEND + '/resources/db/` 下的全部脚本（schema.sql、schema-mysql.sql、schema_update.sql、data-mysql.sql、README.md 等）——先列清单再比对',
      '- `' + BACKEND + '/service/impl/WaiterNotificationServiceImpl.java`（:104-137 运行期 @PostConstruct DDL）',
      '- `' + BACKEND + '/service/impl/DishServiceImpl.java`（:103-120 下架删向量的顺序与重试）',
      '- `' + BACKEND + '/agent/bi/fc/BiAgentOrchestrator.java`（:517-521 按服务员姓名过滤）',
      '- `' + BACKEND + '/service/impl/UserServiceImpl.java`（:187 姓名加密/解密）+ `' + BACKEND + '/service/PrivacyCryptoService*`',
      '',
      '必须回答：',
      '1. 有**几套** DDL 脚本？各自职责是什么？为什么会有多套？哪套是「真实部署路径」？',
      '2. 批判者怀疑 **Copilot 的三张表（ai_conversation_message 等）只在 schema.sql 里，schema-mysql.sql 里没有** → 用 MySQL 初始化后 Copilot 记忆与审批直接不可用。请核实并说明影响面。',
      '3. 运行期 `@PostConstruct` 建列：为什么要这么干？异常被吞掉后会发生什么？成功与失败日志能否区分？与 DDL 脚本是否重复管理同一列？',
      '4. **下架菜品的向量清理顺序**：先删向量还是先删本地行？中间失败会留下什么不一致？重试策略是什么（内联 sleep？几次？失败只 log？）',
      '5. **密文列 + LIKE**：服务员姓名是否加密存储？BI 里按姓名过滤若作用在密文列上，会得到什么结果？（批判者怀疑「恒不命中 → 静默返回全店聚合」，这可能是个真实的功能性缺陷）请给出结论与证据。',
    ].join('\n'),
  },
]

phase('DeepDive')

const dived = await pipeline(
  DIMENSIONS,
  (d) =>
    agent(
      COMMON +
        '\n\n' +
        d.prompt +
        '\n\n你的 KEY 是 ' +
        d.key +
        '，笔记写到 ' +
        NOTES_DIR +
        '/' +
        d.key +
        '.md',
      { label: 'gapdive:' + d.key, phase: 'DeepDive', schema: DEEP_SCHEMA }
    ),
  (res, d) => {
    if (!res) return null
    return agent(
      COMMON +
        '\n\n## 你的角色：独立复核者（不写笔记文件）\n' +
        '另一位工程师对「' +
        d.title +
        '」写了笔记：' +
        NOTES_DIR +
        '/' +
        d.key +
        '.md\n' +
        '**请亲自重读他引用的源码**，核对下面的关键论断（不要相信转述）：\n' +
        JSON.stringify({ mechanisms: res.mechanisms, risks: res.risks }, null, 1) +
        '\n\n核对要点：\n' +
        '1. 类名/方法名/字段名/表名/配置键是否真实存在（grep 确认）\n' +
        '2. 行号附近是否真是那段逻辑\n' +
        '3. **风险论断是否夸大或缩小**——尤其「会丢消息/会越权/会静默失败」这类，要判断是否真的可达\n' +
        '4. 有没有把「推断」说成「事实」\n' +
        '发现错误写进 corrections；无证据的写进 unsupportedClaims。整体扎实就返回空数组，不要凑数。',
      { label: 'gapverify:' + d.key, phase: 'Verify', schema: VERIFY_SCHEMA }
    ).then((v) => ({ dim: d, dive: res, verify: v }))
  }
)

const ok = dived.filter(Boolean)
log('补漏深读完成：' + ok.length + ' / ' + DIMENSIONS.length)

phase('Merge')

const digest = ok.map((x) => ({
  key: x.dim.key,
  title: x.dim.title,
  notes: x.dive.notesPath,
  mechanisms: x.dive.mechanisms,
  risks: x.dive.risks,
  coupling: x.dive.coupling,
  reusable: x.dive.reusable,
  openQuestions: x.dive.openQuestions,
  corrections: (x.verify && x.verify.corrections) || [],
  unsupported: (x.verify && x.verify.unsupportedClaims) || [],
  quality: (x.verify && x.verify.notesQuality) || 'unknown',
}))

const merged = await agent(
  COMMON +
    '\n\n## 你的角色：补漏汇总者 + 既有结论修订者\n' +
    '第一轮已产出 9 份维度笔记与三份提炼稿（难点 ' +
    NOTES_DIR +
    '/synth-hard-parts.md、精华 ' +
    NOTES_DIR +
    '/synth-core-design.md、复用模式 ' +
    NOTES_DIR +
    '/synth-reusable-patterns.md），批判者的意见在 ' +
    NOTES_DIR +
    '/synthesis-critic.md。\n' +
    '本轮补漏的 4 个维度摘要如下（**详细笔记请打开读全文**）：\n\n' +
    JSON.stringify(digest, null, 1) +
    '\n\n请写一份 ' +
    NOTES_DIR +
    '/synth-gap-merge.md，包含两部分：\n\n' +
    '### 第一部分：补漏章节素材\n' +
    '把这 4 个维度整理成可直接成文的一节，标题建议「智能体之外但决定成败的治理层」。要求：\n' +
    '- 每个链路写清：**它服务于哪个 Agent 的什么能力** → 实现机制 → **真实风险**（文件:行号）→ 判定等级（设计缺陷 / 实现缺陷 / 仅文档缺失）\n' +
    '- 单列一小节「**看起来实现了、实际不成立的地方**」，把 Q2 类问题集中列出，每条给出：现象、触发条件、后果严重度、证据\n' +
    '- 明确回答：这套系统**当前是否支持多实例部署**？逐条说明哪些机制会失效\n\n' +
    '### 第二部分：对既有三稿的修订\n' +
    '逐条核对第一轮三稿里被批判者质疑的结论（尤其：两阶段审批被列为"基石"是否过度归纳、安全层结论是否自相矛盾、诚实降级的可信度是否被夸大、桌号隐患的定性是否偏软），' +
    '给出**修订后的表述**，每条写清「原表述 → 问题 → 修订后表述」。\n' +
    '若你核实后认为原表述其实成立，也要明确说「维持原判」并给证据——**不要为了顺从批判者而改错**。\n\n' +
    '回传时每条 ≤80 字。',
  { label: 'gapmerge', phase: 'Merge', schema: {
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
  } }
)

return {
  dimensions: ok.map((x) => ({
    key: x.dim.key,
    title: x.dim.title,
    notes: x.dive.notesPath,
    notesLines: x.dive.notesLines,
    quality: (x.verify && x.verify.notesQuality) || 'unknown',
    corrections: (x.verify && x.verify.corrections) || [],
    unsupported: (x.verify && x.verify.unsupportedClaims) || [],
    openQuestions: x.dive.openQuestions,
  })),
  merged: (merged && merged.items) || [],
}
