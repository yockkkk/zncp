/**
 * 动态工作流：多智能体实现级档案的素材采集
 *
 * 9 个维度并行深读源码（详细笔记落盘）→ 每个维度独立复核 → 三路提炼（难点/精华/复用模式）→ 完备性批判
 * 产出：docs/_notes/*.md（素材），供最终文档成文使用；成文后该目录应删除。
 */
export const meta = {
  name: 'multi-agent-implementation-dossier',
  description: '深读 13 个智能体的实现，产出难点/设计精华/可复用技术的证据材料',
  phases: [
    { title: 'DeepDive', detail: '9 个维度并行深读源码，详细笔记落盘' },
    { title: 'Verify', detail: '每个维度的关键事实由独立复核者重读源码比对' },
    { title: 'Synthesize', detail: '难点 / 设计精华 / 可复用模式，三路并行提炼' },
    { title: 'Critic', detail: '完备性批判：还没覆盖到什么、哪些结论站不住' },
  ],
}

const NOTES_DIR = 'c:/Users/29602/Desktop/cany/docs/_notes'

const COMMON = [
  '你要为一个「多智能体餐饮系统」撰写实现级技术档案的**素材**。最终文档的读者是想**复用技术经验**的工程师，不是产品用户。',
  '',
  '仓库根目录：c:/Users/29602/Desktop/cany',
  '- 后端（Spring Boot / Java，智能体的真正实现）：food-recommend-backend/src/main/java/com/example/foodrecommend/',
  '- 微信小程序：food-recommend-miniprogram/',
  '- 移动端 H5（小程序忠实复刻）：food-recommend-h5/src/',
  '',
  '## 13 个智能体 ↔ 代码实体对照（已初步核对，你要在代码里确认并纠正）',
  '- Agent B1 顾客专属管家 → engine/AgentB1CustomerCopilotEngine.java + service/impl/CustomerCopilotServiceImpl.java + controller/CustomerCopilotController.java',
  '- Agent B2 服务员作业助手 → agent/waiter/fc/WaiterAgentOrchestrator.java + WaiterToolCatalog.java + engine/WaiterCommandParser.java + service/impl/WaiterCopilotServiceImpl.java',
  '- Agent B3 店主决策大脑 → agent/bi/fc/BiAgentOrchestrator.java + BiToolCatalog.java + BiAgentContext.java + DeepSeekChatClient.java + service/OwnerBiToolRegistry.java + service/impl/OwnerBiServiceImpl.java',
  '- Agent 0 语音理解智能体 → service/impl/VoiceUnderstandingServiceImpl.java',
  '- Agent 1 视觉场景感知 → service/impl/ScenePerceptionServiceImpl.java + VisionModelServiceImpl.java',
  '- Agent 2 画像动态合成 → service/impl/UserProfileServiceImpl.java',
  '- Agent 3 向量召回与安全 → service/impl/DishMatchingServiceImpl.java / RecommendServiceImpl.java',
  '- Agent 4 收益权衡智能重排 → service/impl/RecommendationRankingServiceImpl.java + AiRerankServiceImpl.java',
  '- Agent 5 场景化话术生成 → service/impl/ScriptGenerationServiceImpl.java',
  '- Agent A1 评论语义降噪 → engine/AgentA1ReviewFilter.java',
  '- Agent A2 规范本体抽取 → engine/AgentA2TagNormalizer.java',
  '- Agent A3 动态画像时序演化 → engine/AgentA3DynamicEvolution.java',
  '- Agent A4 菜品质量异常审计 → engine/AgentA4MerchantAdvisory.java',
  '',
  '## 已有文档（**读它们，但不要重复它们**）',
  '- docs/multi-agent-system.md（91 行，架构级概述）',
  '- docs/copilot-system.md（454 行，Copilot 功能级说明）',
  '- docs/whitepaper.md、docs/architecture.md',
  '本任务的价值在于**它们没写的**：真实实现细节、具体难在哪、怎么解、为什么这么设计、能复用什么。',
  '',
  '## 输出要求（两条，都要做）',
  '**① 把详细笔记写入文件**（这是主要产出，要写扎实）：',
  '   {NOTES_DIR}/{KEY}.md',
  '   建议结构：',
  '   # 标题',
  '   ## 1. 代码实体与职责',
  '   ## 2. 实现机制（逐步拆解，标注 文件:行号）',
  '   ## 3. 关键数据结构与契约（DTO/表/字段、状态取值）',
  '   ## 4. 具体难点（每个：现象 → 为什么难 → 本项目怎么解 → 通用教训）',
  '   ## 5. 设计取舍（有哪些替代方案、为何选这个）',
  '   ## 6. 可复用技术模式（脱离本项目仍成立）',
  '   ## 7. 证据索引（file:line 列表）',
  '   目标 150~350 行，宁可**具体**也不要空泛。引代码只引关键几行，不要大段粘贴。',
  '',
  '**② 回传紧凑摘要**（按 schema，每条 ≤80 字，不要把笔记内容复制过来）。',
  '',
  '## 铁律',
  '- **必须真的读代码**再下结论。凡涉及「怎么实现的」判断，都要给出 文件:行号。',
  '- 读不到/读不懂的，写进 openQuestions，**不要猜**。不要编造类名、方法名、字段名。',
  '- 区分「事实」（代码如此）与「推断」（我认为设计意图是）——推断要显式标注「推断」。',
  '- 找出**真实的技术难点**，不要写「跨域」「性能」这种放到任何系统都成立的空话；难点要具体到某段逻辑为什么容易写错。',
].join('\n')

const DEEP_SCHEMA = {
  type: 'object',
  properties: {
    key: { type: 'string' },
    title: { type: 'string' },
    notesPath: { type: 'string' },
    notesLines: { type: 'number' },
    agentsCovered: { type: 'array', items: { type: 'string' } },
    keyMechanisms: { type: 'array', items: { type: 'string' } },
    difficulties: { type: 'array', items: { type: 'string' } },
    essence: { type: 'array', items: { type: 'string' } },
    reusable: { type: 'array', items: { type: 'string' } },
    openQuestions: { type: 'array', items: { type: 'string' } },
  },
  required: ['key', 'title', 'notesPath', 'notesLines', 'keyMechanisms', 'difficulties', 'essence', 'reusable', 'openQuestions'],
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

/** 提炼阶段用的统一容器 schema */
function findingsSchema() {
  return {
    type: 'object',
    properties: {
      items: {
        type: 'array',
        items: {
          type: 'object',
          properties: {
            label: { type: 'string' },
            detail: { type: 'string' },
            agents: { type: 'array', items: { type: 'string' } },
            evidence: { type: 'string' },
            generalizable: { type: 'boolean' },
          },
          required: ['label', 'detail', 'evidence'],
        },
      },
    },
    required: ['items'],
  }
}

const DIMENSIONS = [
  {
    key: 'b1-customer-copilot',
    title: 'Agent B1 顾客专属管家',
    prompt: [
      '## 你的维度',
      '**Agent B1 · 顾客专属管家**（购物车突变 · 两阶段防误触）',
      '',
      '主攻文件（注意 AgentB1CustomerCopilotEngine.java 有 1912 行，是最大的单文件）：',
      '- engine/AgentB1CustomerCopilotEngine.java',
      '- service/impl/CustomerCopilotServiceImpl.java（401 行）',
      '- service/CustomerCopilotService.java',
      '- controller/CustomerCopilotController.java',
      '- dto/copilot/CustomerCopilotChatRequest.java、CustomerCopilotChatResponse.java、CustomerCopilotIntent.java',
      '另需一带：service/impl/CopilotMemoryServiceImpl.java（对话记忆，可能被 B1 复用）',
      '',
      '必须回答：',
      '1. B1 的**意图识别**是怎么做的？规则/关键词/正则/LLM/混合？意图枚举有哪些取值？识别失败怎么办？',
      '2. **对话记忆**如何组织？存哪里（表/内存/Redis）？上下文窗口怎么截断？',
      '3. 它如何驱动**购物车变更**，与真实下单链路如何衔接？',
      '4. 与 CopilotActionService（两阶段 Action Card）的边界在哪里——B1 自己会不会直接改数据？',
      '5. 这个 1912 行的文件里，**最复杂/最容易写错**的是哪几段？为什么？',
    ].join('\n'),
  },
  {
    key: 'b2-waiter-copilot',
    title: 'Agent B2 服务员作业助手',
    prompt: [
      '## 你的维度',
      '**Agent B2 · 服务员作业助手**（跨桌迁移 · 跑单清台 · 催单）',
      '',
      '主攻文件：',
      '- agent/waiter/fc/WaiterAgentOrchestrator.java（452 行）',
      '- agent/waiter/fc/WaiterToolCatalog.java、WaiterAgentContext.java',
      '- engine/WaiterCommandParser.java（366 行）',
      '- service/impl/WaiterCopilotServiceImpl.java（448 行）',
      '- controller/WaiterCopilotController.java、dto/copilot/WaiterCopilotCommandRequest/Response.java',
      '',
      '必须回答：',
      '1. WaiterCommandParser 的**指令解析**是怎么实现的？覆盖哪些指令？如何消歧（例如口语里同时出现两张桌号）？',
      '2. **工具（Tool）注册与调用**机制：ToolCatalog 里有哪些工具？参数如何校验？错误如何回灌给模型？',
      '3. **跟 Agent 0 语音理解的衔接**：语音转文字后如何进入这里？',
      '4. 跨桌迁移/清台这类**高敏操作**如何走确认协议，而不是直接执行？',
      '5. 该维度里最难的 2~3 个点是什么？',
    ].join('\n'),
  },
  {
    key: 'b3-owner-bi',
    title: 'Agent B3 店主决策大脑',
    prompt: [
      '## 你的维度',
      '**Agent B3 · 店主决策大脑**（自然语言 BI · 生成式图表）',
      '',
      '主攻文件：',
      '- agent/bi/fc/BiAgentOrchestrator.java（1211 行，本维度核心）',
      '- agent/bi/fc/BiToolCatalog.java、BiAgentContext.java、BiAgentUnavailableException.java、DeepSeekChatClient.java',
      '- service/OwnerBiToolRegistry.java（729 行）',
      '- service/impl/OwnerBiServiceImpl.java',
      '- controller/OwnerCopilotController.java',
      '',
      '必须回答：',
      '1. 自然语言 → 数据查询的**编译链路**是什么？是否走 function calling / tool use？模型返回的调用如何被解析与执行？',
      '2. OwnerBiToolRegistry 注册了哪些**语义受限接口**？为什么强调「语义受限」而非让模型写 SQL？',
      '3. **多轮工具调用**（一次问句触发多个工具）如何编排？超时/失败/幻觉工具名如何处理？',
      '4. **生成式图表**的数据契约是什么？',
      '5. BiAgentUnavailableException 说明有**降级路径**——降级到什么？为什么要降级？',
      '6. 1211 行编排器里最难的逻辑是哪几段？',
    ].join('\n'),
  },
  {
    key: 'perception-a0-a1-a2',
    title: 'Agent 0 语音理解 / Agent 1 视觉场景 / Agent 2 画像合成',
    prompt: [
      '## 你的维度',
      '**感知与画像三件套**（这三者常被一起调用，合并深读）',
      '- **Agent 0 语音理解**：service/impl/VoiceUnderstandingServiceImpl.java + service/VoiceUnderstandingService.java；一并看音频上传链路（搜 OssService / upload / audio/transcribe 相关）与 dto 里的 TagInputDTO',
      '- **Agent 1 视觉场景感知**：service/impl/ScenePerceptionServiceImpl.java + VisionModelServiceImpl.java + dto/SceneContextDTO.java',
      '- **Agent 2 画像动态合成**：service/impl/UserProfileServiceImpl.java + service/UserProfileService.java',
      '',
      '必须回答：',
      '1. 语音：ASR 用的是哪家？**为什么后端要求上传文件名后缀**？（看 OssServiceImpl 对扩展名/白名单的处理）转写结果如何结构化？',
      '2. 语音转出的口语如何变成结构化标签？**降级策略**是什么（没听清/无语音/超时）？',
      '3. 视觉：图像如何送模型？返回什么结构？**包厢氛围与聚餐类型**是怎么被识别的？失败怎么办？',
      '4. 画像：多人口味如何**融合**？熟客记忆存哪、以什么为键？有无权重/衰减？',
      '5. 这三者之间的**调用顺序与依赖**是什么？谁先谁后、可否并行？最难的 2~3 点是什么？',
    ].join('\n'),
  },
  {
    key: 'pipeline-a3-a4-a5',
    title: 'Agent 3 向量召回 / Agent 4 收益重排 / Agent 5 话术生成',
    prompt: [
      '## 你的维度',
      '**实时配餐管线**（Tier 2 的后半段，一条数据流贯穿三个 Agent。注意这里的 3/4/5 是配餐层的编号，别与演化层的 A3/A4 混淆）',
      '- **Agent 3 向量召回与安全**：service/impl/DishMatchingServiceImpl.java、service/impl/RecommendServiceImpl.java、与 Qdrant 的交互代码；关注「1024 维 · O(1) 硬隔离」的**安全**含义（硬隔离指什么？隔离谁和谁？）',
      '- **Agent 4 收益权衡智能重排**：service/impl/RecommendationRankingServiceImpl.java、service/impl/AiRerankServiceImpl.java、dto/RerankResultDTO.java；关注「毛利加权隐形提权」——**毛利如何进公式**、如何「隐形」（不让用户感知为广告）',
      '- **Agent 5 场景化话术生成**：service/impl/ScriptGenerationServiceImpl.java、dto/DishScriptDTO.java、ScriptResultDTO.java',
      '',
      '必须回答：',
      '1. 召回→重排→话术的**数据流契约**：每一步输入输出是什么（DTO/字段）？',
      '2. 向量召回中「**硬隔离**」的实现手段是什么（filter/payload/独立 collection）？为什么必须硬隔离？',
      '3. 毛利加权：公式是什么？**权重多少**？如何保证不会变成纯广告排序（有没有上限/约束）？',
      '4. 话术生成：**一次生成几个菜**？如何控制 token 与延迟？失败降级是什么？',
      '5. 整条管线里最难的 2~3 个点（尤其是「既要效果又要可控」的地方）。',
    ].join('\n'),
  },
  {
    key: 'evolution-a1-a2',
    title: 'Agent A1 评论降噪 / Agent A2 本体抽取',
    prompt: [
      '## 你的维度',
      '**演化层入口**（评价 → 结构化标签）',
      '- engine/AgentA1ReviewFilter.java（238 行）',
      '- engine/AgentA2TagNormalizer.java（189 行）',
      '- engine/ 同包里其它文件、service/DishEvolutionEngine.java + impl/DishEvolutionEngineImpl.java（这是 A1~A4 的**编排者**，务必读）',
      '- 相关实体与表：搜 dish_review_tag、APPROVED、cleaned_content 等关键字',
      '',
      '必须回答：',
      '1. A1 的**降噪规则**具体是什么？如何区分「菜品反馈」与「服务/环境抱怨」与「水军」？判定用 LLM 还是规则？阈值多少？',
      '2. A1 输出的 cleaned_content 与状态 APPROVED 流转到哪？被过滤的怎么办？',
      '3. A2 的**六维本体**（FLAVOR/TEXTURE/SPICE/PORTION/TEMP/FRESH）如何映射？是查表、embedding 还是 LLM？',
      '4. **情感极性与置信度**怎么算出来的？归一化的具体做法？',
      '5. DishEvolutionEngine 如何编排 A1→A2→A3→A4？同步还是异步？失败重试/幂等如何处理？',
    ].join('\n'),
  },
  {
    key: 'evolution-a3-a4',
    title: 'Agent A3 时序演化 / Agent A4 异常审计',
    prompt: [
      '## 你的维度',
      '**演化与风控层**（系统里数学与容灾含量最高的部分）',
      '- engine/AgentA3DynamicEvolution.java（341 行）',
      '- engine/AgentA4MerchantAdvisory.java（274 行）',
      '- 相关：DishEvolutionEngine/Impl 里对 A3/A4 的调用；搜 feedback_index_dlq（降级队列）、vectorSynced、dish_anomaly_log、ACCUMULATING/ACTIVE 等关键字',
      '',
      '必须回答：',
      '1. A3 的**14 天指数半衰期**公式在代码里怎么落的？λ 是常量还是算出来的？权重如何作用到标签排名？取前几？',
      '2. **三级冷启动门禁**（评价数 <3 / ≥3 / 服务容灾降级）具体怎么判定与分支？为什么 <3 时不能写向量库？',
      '3. **容灾降级**：Qdrant 挂了怎么办？feedback_index_dlq 表结构/字段是什么？**为什么不能让 MySQL 事务回滚**？这段事务边界怎么写的？',
      '4. A4 的三类异常指标（NEGATIVE_SURGE / RATING_PLUNGE / TASTE_DRIFT）各自的**阈值与窗口**是多少？扫描是定时任务还是事件触发？',
      '5. A4 如何生成主厨建议（模板/LLM/知识库）？如何通过 WebSocket 预警？',
      '6. 这两个 Agent 里最难的 3 个点（尤其**数学正确性**与**分布式一致性**）。',
    ].join('\n'),
  },
  {
    key: 'crosscut-protocol-infra',
    title: '横切：两阶段 Action Card 协议 / SSE 流式 / 记忆 / 工具注册表',
    prompt: [
      '## 你的维度',
      '**贯穿所有 Agent 的基础设施**（这部分是「设计精华」最密集的地方）',
      '- service/impl/CopilotActionServiceImpl.java（412 行）+ service/CopilotActionService.java + entity/CopilotPendingAction.java + mapper/CopilotPendingActionMapper.java → **两阶段 Action Card 协议**',
      '- controller/CopilotStreamController.java → **SSE 流式输出**',
      '- service/impl/CopilotMemoryServiceImpl.java + service/CopilotMemoryService.java → 记忆',
      '- （对照）agent/waiter/fc/WaiterToolCatalog.java 与 agent/bi/fc/BiToolCatalog.java → 两套工具注册表的异同',
      '- 安全相关：security/ 包下与 Agent 工具执行相关的鉴权；搜 LambdaQueryWrapper、以及「零原生 SQL 注入」相关注释',
      '',
      '必须回答：',
      '1. **两阶段协议**的完整生命周期：第一阶段生成什么（预览卡片里有哪些字段：当前数量/变动量/目标数量/金额冲减预估）？第二阶段如何校验（防重放？防篡改？防过期？）？**并发点击确认**会怎样？',
      '2. CopilotPendingAction 的**表结构与状态机**是什么？超时如何清理？',
      '3. SSE 流式：如何把打字机效果从服务端推出去？断线怎么办？与 WebSocket 的分工是什么（为什么两套并存）？',
      '4. 为什么坚持**语义受限工具接口**而不是让 LLM 直接拼 SQL？代码里是怎么强制的？',
      '5. 这套基础设施里最难的 3 个点（重点看**一致性、幂等、越权**）。',
    ].join('\n'),
  },
  {
    key: 'frontend-embodied',
    title: '前端具身交互层（小程序 + H5）',
    prompt: [
      '## 你的维度',
      '**智能体的「具身」部分**——用户实际看到的 Copilot 交互是怎么实现的',
      '- 微信小程序：food-recommend-miniprogram/pages/dining/dining.js（3429 行，Copilot 抽屉 + 动作卡 + 语音 + 打字机）、pages/index/index.js、utils/waiterSocket.js、utils/mdParser.js、utils/voiceRecorder.js',
      '- H5 复刻：food-recommend-h5/src/views/DiningView.vue、src/stores/dining.js、src/composables/、src/platform/socket/stomp.js、src/utils/mdParser.js',
      '- 后端签名参考：controller/CopilotStreamController.java 的产出格式',
      '',
      '必须回答：',
      '1. **动作卡（Action Card）在前端如何渲染与确认**？confirm 后调什么接口、带什么参数？如何防重复提交？',
      '2. **打字机效果**：小程序用 setInterval 逐帧替换数组，H5 改成响应式——两版实现的差异与各自代价？',
      '3. **mdParser** 的实现要点：为什么必须做 HTML 转义与协议白名单（javascript:/data:）？这是**安全**问题还是渲染问题？',
      '4. 语音录制链路：小程序 mp3 vs H5 WebM→16kHz 单声道 WAV 的差异，为什么 H5 必须转码？',
      '5. 实时通道：STOMP over WebSocket 的帧处理有两种坑（只认 MESSAGE 帧、粘包），项目怎么修的？',
      '6. 前端侧最难的 2~3 个点。',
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
        '\n\n注意：你的 KEY 是 ' +
        d.key +
        '，笔记必须写到 ' +
        NOTES_DIR +
        '/' +
        d.key +
        '.md',
      { label: 'dive:' + d.key, phase: 'DeepDive', schema: DEEP_SCHEMA }
    ),
  (res, d) => {
    if (!res) return null
    const claims = JSON.stringify(
      {
        keyMechanisms: res.keyMechanisms,
        difficulties: res.difficulties,
        essence: res.essence,
      },
      null,
      1
    )
    return agent(
      COMMON +
        '\n\n## 你的角色：独立复核者（只做核对，不写笔记文件）\n' +
        '另一位工程师对维度「' +
        d.title +
        '」写了笔记，文件在 ' +
        NOTES_DIR +
        '/' +
        d.key +
        '.md。\n' +
        '**请亲自重读他引用的源码**，逐条核对下列关键论断是否属实（不要相信他的转述）：\n' +
        claims +
        '\n\n核对要点：\n' +
        '1. 他引用的**类名/方法名/字段名/表名是否真实存在**（用 grep 确认，不存在就是硬伤）\n' +
        '2. 他说的**行号附近是否真是那段逻辑**\n' +
        '3. 「难点」是否名副其实——有些其实三两行就写完了，那不算难点\n' +
        '4. 有没有把**推断**说成了**事实**\n' +
        '发现错误就写进 corrections；拿不出证据支持的论断写进 unsupportedClaims。\n' +
        '如果笔记整体扎实，corrections 返回空数组即可——**不要为了凑数而挑刺**。',
      { label: 'verify:' + d.key, phase: 'Verify', schema: VERIFY_SCHEMA }
    ).then((v) => ({ dim: d, dive: res, verify: v }))
  }
)

const ok = dived.filter(Boolean)
log('深读完成：' + ok.length + ' / ' + DIMENSIONS.length + ' 个维度，进入提炼阶段')

phase('Synthesize')

const digest = ok.map((x) => ({
  key: x.dim.key,
  title: x.dim.title,
  notes: x.dive.notesPath,
  mechanisms: x.dive.keyMechanisms,
  difficulties: x.dive.difficulties,
  essence: x.dive.essence,
  reusable: x.dive.reusable,
  corrections: (x.verify && x.verify.corrections) || [],
  unsupported: (x.verify && x.verify.unsupportedClaims) || [],
  quality: (x.verify && x.verify.notesQuality) || 'unknown',
}))

const digestJson = JSON.stringify(digest, null, 1)

const [hardParts, coreDesign, reusablePatterns] = await parallel([
  () =>
    agent(
      COMMON +
        '\n\n## 你的角色：难点提炼者\n' +
        '下面是 9 个维度的深读摘要（详细笔记在各自 notes 路径，**你需要打开这些文件读全文**，不要只看摘要）。\n\n' +
        digestJson +
        '\n\n请把**全部维度**的难点汇总成一份「具体难点清单」。要求：\n' +
        '1. **合并同类**：不同维度里本质相同的难点合并成一条，注明涉及哪些 Agent。\n' +
        '2. **排序**：按「真正卡人的程度」排，不按层级排。判断标准是——一个熟练工程师第一次写会不会写错、写错了后果是否严重。\n' +
        '3. 每条固定四段：**现象**（会出什么错）→ **为什么难**（哪里反直觉/有隐藏耦合）→ **本项目的解法**（给出 文件:行号）→ **通用教训**（换一个系统还成立吗）。\n' +
        '4. **剔除伪难点**：像「要注意并发」「要做好错误处理」这种不落地的，一律删掉。宁少勿滥，12~18 条为宜。\n' +
        '5. 明确标注**哪些难点是本项目特有的**（依赖它的业务形态），哪些是**通用的**。\n\n' +
        '把结果写进 ' +
        NOTES_DIR +
        '/synth-hard-parts.md（按上面的四段式，可直接用于成文）。\n' +
        '回传时 detail 每条 ≤80 字。',
      { label: 'synth:难点', phase: 'Synthesize', schema: findingsSchema() }
    ),
  () =>
    agent(
      COMMON +
        '\n\n## 你的角色：设计精华提炼者\n' +
        '下面是 9 个维度的深读摘要（**请打开各自 notes 文件读全文**）。\n\n' +
        digestJson +
        '\n\n请提炼这套系统的**设计核心与精华**——即「如果只能保留 5 个设计决策，保留哪 5 个」以及「哪些巧妙的做法不是所有人都想得到」。要求：\n' +
        '1. 每条说清：**这个设计解决了什么本质矛盾**（例如「既要 AI 自主，又要不出错」），**用什么机制解决**（文件:行号），**代价是什么**（有没有副作用/限制）。\n' +
        '2. 特别关注这几类：约束优于指令（用接口形状限制 LLM）、两阶段确认、硬隔离、降级与容灾、冷启动保护、状态机边界。\n' +
        '3. 区分「设计意图」（有文档/注释支撑）与「事后合理化」（代码看起来像但文档没说）——后者要标注为「推断」。\n' +
        '4. 12~16 条为宜，必须能读出**取舍**，而不是只夸好。\n\n' +
        '把结果写进 ' +
        NOTES_DIR +
        '/synth-core-design.md。回传时 detail 每条 ≤80 字。',
      { label: 'synth:精华', phase: 'Synthesize', schema: findingsSchema() }
    ),
  () =>
    agent(
      COMMON +
        '\n\n## 你的角色：可复用技术模式提炼者\n' +
        '下面是 9 个维度的深读摘要（**请打开各自 notes 文件读全文**）。\n\n' +
        digestJson +
        '\n\n请提炼**可复用技术模式**——删掉餐饮/推荐业务后仍然成立、能搬到其他 LLM 系统的模式。要求：\n' +
        '1. 每条给一个**可命名的模式名**（如「语义受限工具网关」「半衰期加权画像」），然后写：适用场景 / 核心结构（图或伪代码级别的描述，不贴大段代码）/ 落地要点 / 失败症状（不用这个模式会出现什么）/ 证据（文件:行号）。\n' +
        '2. 标准：一个没看过本项目的工程师读完能**自己实现出来**。做不到这一点就不算「可复用模式」。\n' +
        '3. 只挑真正有迁移价值的，**10~14 条**。不要写「用 DTO 传数据」这种常识。\n' +
        '4. 若某模式在本项目里实现得**不完整/有缺陷**，必须如实写明，并给出改进方向。\n\n' +
        '把结果写进 ' +
        NOTES_DIR +
        '/synth-reusable-patterns.md。回传时 detail 每条 ≤80 字。',
      { label: 'synth:复用模式', phase: 'Synthesize', schema: findingsSchema() }
    ),
])

phase('Critic')

const critic = await agent(
  COMMON +
    '\n\n## 你的角色：完备性批判者\n' +
    '上述 9 个维度已深读并复核，三份提炼稿已写入 ' +
    NOTES_DIR +
    '/synth-*.md。\n\n' +
    '已覆盖维度：\n' +
    ok.map((x) => '- ' + x.title + '（笔记质量: ' + ((x.verify && x.verify.notesQuality) || '?') + '）').join('\n') +
    '\n\n请回答三个问题（要 **grep 验证**后回答，不要凭印象）：\n' +
    '1. **还有哪些与智能体实现强相关、但完全没人看过的代码路径？** 例如定时任务、消息监听、事务切面、缓存层、幂等键、限流、审计日志、数据库迁移脚本、AI 调用的重试/超时封装。给出文件路径与你判断它重要的理由。\n' +
    '2. **有哪些「看起来实现了、但可能只是摆着」的东西？** 例如注释里写了机制但代码没实现、配置项没人读、异常被吞掉。这类是文档里最应该提醒读者的。\n' +
    '3. **三个提炼稿里，哪几条结论其实经不起推敲？** （例如把普通写法说成精华、把业务需求说成技术创新）请逐条指出并给出理由。\n\n' +
    '把结果写进 ' +
    NOTES_DIR +
    '/synthesis-critic.md。回传时 detail 每条 ≤80 字。',
  { label: 'completeness-critic', phase: 'Critic', schema: findingsSchema() }
)

return {
  notesDir: NOTES_DIR,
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
  hardParts: (hardParts && hardParts.items) || [],
  coreDesign: (coreDesign && coreDesign.items) || [],
  reusablePatterns: (reusablePatterns && reusablePatterns.items) || [],
  gaps: (critic && critic.items) || [],
}
