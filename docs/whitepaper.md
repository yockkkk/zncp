# 智味AI（ZhiWei AI）多智能体协同餐饮与自进化推荐系统 · 产品技术白皮书

> **首创餐饮行业“全链路多智能体协同 + 顾客评价驱动动态进化 + 三端多模态 Copilot”架构**  
> 核心定位：“不仅是全桌千人千面的极致安全配餐，更是具备自我演进能力与全域业务赋能的餐饮智能体中枢”

---

## 一、项目愿景与背景痛点

传统餐饮数字化系统多停留在“扫码点单 + 静态列表展示 + 基础报表统计”的孤岛状态，存在四大行业深层痛点：
1. **多人口味与安全防线冲突**：聚餐时多人忌口、过敏源（海鲜、坚果等）、基础疾病（高血压、高血糖、痛风）与宗教信仰（清真、素食）交织，人工翻找核对极易出现食品安全纰漏。
2. **菜品生命周期静态固化**：菜品评价沉淀为死数据，无法实时反哺配餐策略；新口味趋势与差评反馈滞后数月才能被后厨与店主感知。
3. **多人点餐交互成本极高**：面对十几人聚餐的大规模点餐场景，修改多份菜品、核对菜品分量往往需要在冗长列表中手动翻查，耗时费力。
4. **管理与一线服务割裂**：服务员对菜品知识与库存不熟练，店主缺乏穿透式的自然语言业务洞察，报表系统复杂难用。

**智味AI（ZhiWei AI）** 针对上述问题构建了**分层多智能体协同生态**：由面向前端交互的 3 端 Copilot 智能助手、多模态全桌推荐流水线、以及基于顾客评价自演进闭环与异常审计的后台智能体群构成，打造从一线服务到后厨决策的端到端自进化餐饮中枢。

---

## 二、三端协同矩阵与角色入口

系统构建了面向顾客、服务员、店主三维角色的立体交互网络：

| 角色 | 交互入口 | 核心能力与承载载体 | 专属 Copilot 智能助手 |
|---|---|---|---|
| **顾客（Customer）** | 微信小程序（堂食端） | 扫码入座、多人购物车协同、菜品全维详情、超时催菜、消费评价与标签反馈 | **B1 顾客伴随式 Copilot（全屏悬浮球）**：全业务意图识别、复杂购物车自然语言批处理、菜品答疑、澄清追问与兜底导流 |
| **服务员（Waiter）** | 微信小程序（语音端）<br/>服务员 Web 控制台 | 现场语音录入、全桌标签极速配餐、实时桌台翻台监控、退菜打折服务、个人绩效溯源 | **B2 服务员作业 Copilot**：支持口语化翻台清台、转台、催菜、退换菜两阶段确认卡片与个人业绩穿透查询 |
| **店主（Owner）** | PC 响应式决策大屏（Vue 3 + ECharts） | 菜品全维生命周期管理、动态演化标签监控、菜品异常智能审计、财务四金核算看板 | **B3 店主决策 BI Copilot**：基于大模型多轮 Function Calling 循环编排，调度 32 个类型安全业务工具（零 SQL 注入风险），流式生成结构化统计图表（ECharts）、数据血缘与下钻诊断卡片 |

---

## 三、4 层多智能体协同拓扑（Multi-Agent Ecosystem）

系统将原本单向线性的推荐流程，彻底升级为 **4 层共 13 个智能体** 紧密协同的自演进拓扑生态：

```mermaid
flowchart TD
  subgraph L1["第一层：一线交互与伴随式 Copilot 群 (Tier 1)"]
    direction LR
    B1["Agent B1<br/>顾客伴随式 Copilot<br/>(Miniprogram Floating)"]
    B2["Agent B2<br/>服务员作业 Copilot<br/>(Voice/Text Frontline)"]
    B3["Agent B3<br/>店主决策 BI Copilot<br/>(Web Generative BI)"]
    A0["Agent 0<br/>多模态语音理解<br/>(VoiceUnderstanding)"]
  end

  subgraph L2["第二层：多人口味实时配餐管线 (Tier 2)"]
    direction LR
    A1["Agent 1<br/>场景感知 Agent"] --> A2["Agent 2<br/>画像合成 Agent"]
    A2 --> A3["Agent 3<br/>向量召回与安全防护"]
    A3 --> A4["Agent 4<br/>高毛利权重重排"]
    A4 --> A5["Agent 5<br/>推荐话术生成"]
  end

  subgraph L3["第三层：评价降噪与标签时序演化闭环 (Tier 3)"]
    direction LR
    C_Review["顾客消费真实评价"] --> AgentA1["Agent A1<br/>评价降噪与意图过滤<br/>(双轨过滤 & 语义剥离)"]
    AgentA1 --> AgentA2["Agent A2<br/>规范标签本体抽取与对齐<br/>(30大本体倒排索引)"]
    AgentA2 --> AgentA3["Agent A3<br/>14天指数半衰期时序画像演化<br/>(时间衰减 + 冷启动门禁)"]
    AgentA3 --> TagDB[("dish_tag_evolution<br/>演化画像 & Qdrant向量同步")]
  end

  subgraph L4["第四层：菜品异常风控与主厨调优治理 (Tier 4)"]
    direction LR
    AgentA4["Agent A4<br/>菜品异常监测与主厨建议<br/>(7天滑动窗口预警 & SOP决策表)"]
  end

  %% 联动闭环
  B1 -.->|"加入/修改购物车/下单"| L2
  A0 -->|"语音转标签 DTO"| A2
  TagDB ==>|"动态标签时序画像注水"| A3
  AgentA3 ==>|"负向激增与评分骤降"| AgentA4
  AgentA4 ==>|"主厨改良SOP与异常日志"| B3
```

---

## 四、核心智能体职责与模型矩阵

| 智能体标识 | 智能体名称 | 核心职责 | 输入载荷 | 输出产物 | 驱动引擎 / 模型 |
|---|---|---|---|---|---|
| **Agent 0** | 语音理解智能体 | 服务员一线语音口语化指令与偏好解析为结构化标签参数 | 微信语音录音流（Base64 / 文本） | `TagInputDTO` (人数/口味/疾病/忌口) | 单轮 LLM (阿里 DashScope Qwen / SenseVoice) + 本地关键词正则漏斗快速兜底 |
| **Agent 1** | 视觉场景感知智能体 | 分析就餐包厢/卡座环境、聚餐氛围及商务/家庭属性 | 现场场景快照 URL | `SceneContextDTO` (环境标签/聚餐类型，容错为 null) | 单轮多模态视觉 LLM (阿里 DashScope Qwen-VL) |
| **Agent 2** | 画像动态合成智能体 | 融合多人口味偏好并集、过敏忌口交集、历史点餐记忆与当前场景合成向量检索词 | `TagInputDTO` + `SceneContextDTO` + 手机号 | `UserProfileDTO` + 向量检索 Query 文本 | 100% 确定性 Java 混合画像算法引擎（无外部 LLM 调用） |
| **Agent 3** | 菜品知识匹配与安全防护 | 1024 维高维向量相似度初筛，内存执行**四大安全硬隔离**（清真、过敏原、三高慢性病、素食一票否决） | 检索向量 + 疾病忌口标签 + 历史反馈 | Top-20 安全无违禁候选菜品集 | DashScope `text-embedding-v3` + Qdrant 向量检索 + 确定性安全规则引擎 |
| **Agent 4** | 收益权衡与智能重排 | 结合顾客偏好契合度与菜品毛利率动态综合调优排序 | 候选菜品列表 + 用户画像 + 菜品毛利率 | `RerankResultDTO` (Top-N 精准推荐单) | 单轮 LLM (DeepSeek `deepseek-flash` / DashScope Qwen) + 本地规则重排兜底 |
| **Agent 5** | 场景化话术生成智能体 | 生成服务员直接口述的推介金句与菜品卖点话术（若 Agent 4 已生成则短路跳过） | 推荐菜品组合 + 顾客群体特征 | `ScriptResultDTO` (开场白 + 逐菜推介话术) | 单轮 LLM (DeepSeek `deepseek-flash` / DashScope Qwen) |
| **Agent A1** | 评价降噪与意图过滤 | 过滤广告与无意义乱码，精准剥离服务/环境抱怨，提取纯净菜品风味评价 | 顾客提交的自然语言评论与星级 | `ReviewFilterResult` (valid, cleanedReview, rejectReason) | 双轨架构: 轻量LLM + 规则漏斗快速兜底 (`AgentA1ReviewFilter.java`) |
| **Agent A2** | 规范标签本体抽取与对齐 | 6大维度本体对齐，双向否定语境校正，彻底杜绝虚拟哈希 ID | Agent A1 清洗后的纯净菜品评语 | `List<NormalizedTag>` (真实 tagId, 规范 tagName, 维度, 极性, 置信度) | 双轨架构: 轻量LLM + 真实MySQL dish_tag 30大本体与同义词反向索引兜底 (`AgentA2TagNormalizer.java`) |
| **Agent A3** | 14天指数半衰期时序演化 | 执行半衰期时间衰减算法，动态聚合 `dish_tag_evolution` 权重，更新 `dish.tags` 并同步 Qdrant | 规范标签流 + 历史标签分值 + 评价时间差 | `EvolutionResult` (衰减画像、更新菜品标签、向量同步状态) | 100% 确定性数学衰减模型 + 3级冷启动门禁 (`AgentA3DynamicEvolution.java`) |
| **Agent A4** | 菜品异常监测与主厨建议 | 监测近7天负向标签激增（>40%）、评分骤降（>=0.8星）及食安高危词，生成主厨改良建议落库 | 近7天评价与退菜流水 + 菜品历史评分 | `AdvisoryResult` (异常等级、食安信号、主厨改良建议，持久化 `dish_anomaly_log`) | 100% 确定性7天滑动窗口专家系统SOP (`AgentA4MerchantAdvisory.java`) |
| **Agent B1** | 顾客伴随式点餐管家 | 小程序全场景业务管家，多轮意图识别、复杂购物车批量修改、后厨防卫门禁拦截 | 顾客日常提问（文本/语音） + 购物车与订单快照 | 意图识别/批量操作指令/澄清追问选项/友好导流 | 确定性 12 阶段状态机规则引擎 (1,913行) + 后厨防卫门禁 + 单轮 LLM (DeepSeek / DashScope) 意图辅助 (`AgentB1CustomerCopilotEngine.java`) |
| **Agent B2** | 服务员实操作业 Copilot | 移动/Web 端服务员操作自动化，自主调度 9 个工具执行翻台、转台、催菜、退菜审核与绩效穿透 | 服务员自然语言指令 + 当前桌台上下文 | 多轮思考帧流推、两阶段待确认操作卡片、业务执行结果 | True Multi-turn FC Loop: 单编排器 + `WaiterToolCatalog` 9个工具 (DeepSeek `deepseek-flash`) + SSE 流式推流 (`WaiterAgentOrchestrator.java`) |
| **Agent B3** | 店主决策 BI Copilot | 经营数据多维下钻、营业额与毛利分析、耗材溯源、图表渲染与两阶段写操作防卫 | 店主自然语言经营质询 | `OwnerCopilotChatResponse` + 动态图表卡片 | 单编排器 + BiToolCatalog 32个工具多轮 Function Calling 循环 + OwnerBiToolRegistry + DataAnalyticsMapper, 零SQL注入风险, 诚实降级 (`BiAgentOrchestrator.java`) |

---

## 五、核心创新机制与闭环算法

### 5.1 顾客评价驱动的标签动态自演化闭环（Dynamic Continuous Evolution）

系统打破传统系统评价“沉睡在数据库”的死循环，形成“**消费体验 → 真实评价 → 情感维度解构 → 动态演化衰减 → 菜品自动绑定 → 推荐向量注水 → 顾客更优体验**”的持续增强回路：

```mermaid
sequenceDiagram
    autonumber
    actor Customer as 顾客 (微信小程序)
    participant B1 as 顾客端 Copilot
    participant AgentA1 as Agent A1: 评价降噪与意图过滤
    participant AgentA2 as Agent A2: 规范标签本体抽取与对齐
    participant AgentA3 as Agent A3: 14天半衰期时序画像演化
    participant MySQL as MySQL (dish_tag_evolution)
    participant Qdrant as Qdrant 向量库
    participant Owner as 店主端 (Web大屏)
    participant A3 as Agent 3 推荐检索

    Customer->>B1: 提交就餐评价 (服务员态度很好，五花肉蒜香浓郁，外焦里嫩！)
    B1->>AgentA1: 触发异步评价清洗事件 (AFTER_COMMIT)
    AgentA1->>AgentA1: 双轨剥离服务抱怨，输出纯净菜品评价: "五花肉蒜香浓郁，外焦里嫩"
    AgentA1->>AgentA2: 提交纯净菜品评语
    AgentA2->>AgentA2: 30大本体倒排索引对齐，提取规范标签与真实tagId (蒜香浓郁 tagId=1, 外焦里嫩 tagId=8)
    AgentA2->>AgentA3: 提交规范化标签流并入库 dish_review_tag
    AgentA3->>AgentA3: 执行半衰期时间衰减计算 w(t)=0.5^(Δt/14)，校验三级冷启动门禁 (>=3次有效评价)
    AgentA3->>MySQL: 写入/更新 dish_tag_evolution 衰减权重画像
    AgentA3->>MySQL: 绑定菜品，同步更新 dish.tags 与 Top-5 语义描述
    AgentA3->>Qdrant: 同步生成 1024 维菜品语义向量 (若异常写入 feedback_index_dlq)
    AgentA3->>Owner: 实时推送标签变动通知 (店主端看板可见演化标签轨迹)
    Note over MySQL,A3: 演化标签被自动追加到向量检索 query 与 Prompt 中
    A3->>Customer: 下一位顾客偏好蒜香时，精准命中该演化标签并优先推荐
```

#### 14天指数半衰期时序画像演化数学模型
为防止陈旧评价永久影响菜品画像，系统采用**14天指数半衰期时间衰减算法**（$100\%$ 确定性数学实现，由 `AgentA3DynamicEvolution.java` 执行）：

$$w(t) = 0.5^{\frac{\Delta t}{14}}$$

衰减权重计算公式：
$$\text{decayed\_weight} = \text{raw\_count} \times 0.5^{\frac{\Delta t}{14}}$$

- $\Delta t$：评价时间距离当前日期的天数差（$\Delta t = \frac{\text{currentTime} - \text{reviewTime}}{86400000}$）。
- **3级冷启动门禁保护**：
  1. 评价数 $< 3$：系统判定处于 `ACCUMULATING`（风味积累中），绝不覆写 `dish.tags`，绝不触发高昂的 Qdrant 向量数据库远程网络写入，防止冷启动单点偏见中毒。
  2. 评价数 $\ge 3$：系统判定进入 `ACTIVE`（演化成熟），按衰减权重排名前 5 的规范标签动态覆写至菜品标签画像（`dish.tags`），并实时生成新的 1024 维语义向量写入 Qdrant 向量库。
  3. **服务容灾降级**：若 Qdrant 向量库断网或不可用，系统捕获异常并将 `vectorSynced` 置为 `false` 写入降级队列 `feedback_index_dlq`，本地 MySQL 数据库事务决不回滚。

---

### 5.2 3 端 Copilot 全域能力矩阵与澄清兜底机制

3 端 Copilot 绝非玩具式静态问答，而是具备**全功能覆盖、两阶段防误触卡片、槽位补全澄清追问、系统外友好拦截导流**的现代化协同智能体：

```mermaid
flowchart TD
  UserIn["用户自然语言提问 / 语音输入"] --> IntentParser{"意图识别与槽位提取"}
  
  IntentParser -->|"系统内明确意图 (槽位完整)"| ExecFlow["执行业务动作 / 生成两阶段操作卡片"]
  IntentParser -->|"系统内意图 (参数模糊 / 缺槽位)"| ClarifyFlow["生成追问话术 + 可选结构化芯片 (Clarification Chips)"]
  IntentParser -->|"超出系统业务边界 (天气/股票/通用杂谈)"| OutOfScopeFlow["系统边界礼貌拒绝 + 推荐系统核心快捷入口"]

  ClarifyFlow --> UserSelect["用户轻点候选芯片或补充说明"] --> IntentParser
  ExecFlow --> ResponseCard["返回操作结果 / 动态图表 / 实时状态变更"]
  OutOfScopeFlow --> QuickActions["提供：查看招牌菜 / 呼叫服务员 / 查排队"]
```

#### 典型高难度交互场景攻关：
1. **十余人聚餐复杂购物车批处理（“我要减5份五花肉”）**：
   - 顾客直接语音输入口语化减量要求，Agent B1 自动解析动作 `REDUCE`、目标菜品 `五花肉`、变动数值 `5`。
   - 引擎毫秒级比对当前购物车实时数量，执行防御式递减（若当前只有3份则安全移除并友好告知），无缝同步到本地状态与 UI。
2. **多重同义菜品澄清识别（“来份鸡”）**：
   - 当用户指令同时匹配 `辣子鸡`、`口水鸡`、`小鸡炖蘑菇` 时，Copilot 不盲目下单，而是触发 `CLARIFICATION_NEEDED`，并动态下发选项按钮，顾客一键即可确认。
3. **服务员高危操作安全护栏（“退掉3号桌的波士顿龙虾”）**：
   - 服务员端 Agent B2 识别涉及退菜退款等财产损益动作时，生成带有金额提示的两阶段二次确认卡片，点击确认后方调用 `OrderService.refund()`。
4. **店主端自由多维经营质询（“分析上周毛利前5的菜，对比上个月”）**：
   - Agent B3 解析时间区间与分析维度，自主调度 `BiToolCatalog` 32 个受控类型安全工具，由底层 `DataAnalyticsMapper` 执行预编译统计聚合（零 SQL 注入风险），向大屏前端流式返回包含趋势对比折线图、贡献率饼图的复合 Generative Widget。

---

### 5.3 多人配餐安全防线硬隔离（Hard Safety Invariants）

系统在推荐管线（Agent 3）中内置工业级食品安全规则引擎，实行**一票否决制**：
- **清真（Halal）防线**：全桌任意一人勾选“清真”，含猪肉、排骨、大肠、培根、猪油制品等成分的菜品全量强行拦截。
- **重度过敏源防线**：海鲜过敏者自动屏蔽含鱼、虾、蟹、贝、生蚝等菜品（“鱼香”类传统调味除外）；坚果/花生过敏者屏蔽含花生油、碎坚果点缀菜品。
- **三高/痛风慢性病防线**：糖尿病患者屏蔽糖醋、拔丝、高糖甜点饮品；痛风患者屏蔽高嘌呤海鲜浓汤、内脏类卤味；高血压患者屏蔽重盐腊味与强油炸品。
- **素食防线**：全量拦截一切动物源性蛋白质成分。

---

### 5.4 财务核算一致性不变量（Financial Consistency Invariants）

系统所有订单结算与营收看板严格遵循不可篡改的记账恒等式：

$$\text{Gross Sales (总销售额)} = \text{Net Revenue (净营收)} + \text{Abnormal Loss (异常损失/退款)}$$

- 实时入账校验规则：基准流水验证 $¥1,017.00 = ¥889.00 + ¥128.00$（随库种子数据真实核算口径）。
- 退菜流水独立入账并打上责任人与原因标签，自动供 Agent A4 进行质量与异常反向审计。

---

## 六、技术栈与工程化架构

| 架构层级 | 技术选型 | 版本要求 | 选型技术考量 |
|---|---|---|---|
| **后端开发框架** | Spring Boot | 3.2.5 (Java 17) | 现代企业级框架，原生虚拟线程友好，高并发订单流处理稳定 |
| **持久层与安全** | MyBatis Plus / Spring Security | 3.5.5 / 6.x | 极简高效 CRUD 操作，标准 JWT 无状态双角色权限隔离 |
| **关系型数据库** | MySQL | 8.0+ | ACID 严苛事务支持，高精度 DECIMAL(10,2) 财务金额保障 |
| **向量数据库** | Qdrant | 1.7+ | 纳秒级高性能向量检索，原生支持多条件 Payload 标量联合过滤 |
| **大模型生态** | DeepSeek / 阿里 DashScope | deepseek-flash / deepseek-chat / qwen-vl / text-embedding-v3 / qwen-flash | 顶尖多轮 Function Calling 逻辑编排、多模态视觉环境感知、高精度中文语义向量、轻量语义抽取与超低延时推理重排 |
| **前端 Web 端** | Vue 3 + Vite + Element Plus + Pinia | 3.4+ / 5.x | 响应式 SPA 单页应用，店主大屏 ECharts 60fps 丝滑渲染 |
| **移动微信端** | 微信小程序原生框架 | 基础库 3.x+ | 原生性能极佳，深度集成 RecorderManager 语音与悬浮动效系统 |
| **CI/CD 与质量体系** | GitHub Actions / Maven / Jest | Actions v4 / JUnit 5 | 全自动三端代码门禁、MySQL 容器化端到端集成测试、0-Warning 策略 |

---

## 七、文档导航与工程索引

本工程所有技术细节与研发规范已归档于 `docs/` 目录，便于团队协作与二次开发：

- [系统架构总览 (docs/architecture.md)](file:///c:/Users/lenovo/Desktop/zncp/docs/architecture.md)：包含四层 Agent 拓扑、端到端时序图、状态机与 ER 实体关系。
- [多智能体协同系统详解 (docs/multi-agent-system.md)](file:///c:/Users/lenovo/Desktop/zncp/docs/multi-agent-system.md)：深入阐述 13 个 Agent 的协同契约、时序衰减公式与演化触发机制。
- [三端 Copilot 智能助手体系 (docs/copilot-system.md)](file:///c:/Users/lenovo/Desktop/zncp/docs/copilot-system.md)：覆盖顾客、服务员、店主三端的意图矩阵、槽位规范、澄清逻辑与兜底策略。
- [接口规范与契约参考 (docs/api.md)](file:///c:/Users/lenovo/Desktop/zncp/docs/api.md)：囊括 10 大核心业务模块的全部 RESTful / WebSocket 接口参数与错误码定义。
- [开发规范与本地环境搭建 (docs/dev-guide.md)](file:///c:/Users/lenovo/Desktop/zncp/docs/dev-guide.md)：开发调试指南、CI 门禁规范与三端测试执行步骤。
- [生产环境部署与运维手册 (docs/deployment.md)](file:///c:/Users/lenovo/Desktop/zncp/docs/deployment.md)：Nginx 配置反代、MySQL 迁移脚本及容器化部署说明。
