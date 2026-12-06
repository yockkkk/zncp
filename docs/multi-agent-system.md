# 智味AI · 多智能体协同演化系统技术白皮书

> 本文档详细阐述智味AI系统的核心创新架构——**4层多智能体协同网络（Multi-Agent Collaboration）**、**13个智能体的真实技术驱动分类**与**就餐评价-动态标签演化-主厨调优双向闭环机制**。

---

## 1. 架构总览：4层多智能体协同网络与13智能体真实技术界定

智味AI彻底摆脱传统单一、固化的点餐推荐模式，构建由 **13 个专用智能体** 分层协同运转的具身智能餐饮控制系统：

```mermaid
flowchart TD
  subgraph L1_感知与推荐决策管线
    A0[Agent 0: 语音偏好理解] --> A2[Agent 2: 顾客画像动态合成]
    A1[Agent 1: 视觉多模态场景感知] --> A2
    A2 --> A3[Agent 3: 菜品知识匹配与四层安全防御]
    A3 --> A4[Agent 4: 收益权衡智能重排]
    A4 --> A5[Agent 5: 场景化推介话术生成]
  end

  subgraph L2_三端具身Copilot智能体
    B1[Agent B1: 顾客伴随式点餐管家]
    B2[Agent B2: 服务员实操作业助手]
    B3[Agent B3: 店主数字化经营决策大脑]
  end

  subgraph L3_闭环评价与演化管线
    AA1[Agent A1: 评价降噪与意图过滤]
    AA2[Agent A2: 规范标签本体抽取与对齐]
    AA3[Agent A3: 14天指数半衰期时序画像演化]
    AA4[Agent A4: 菜品异常监测与主厨改良建议]
  end

  L1_感知与推荐决策管线 -. 推荐菜品出餐 .-> L2_三端具身Copilot智能体
  L2_三端具身Copilot智能体 -. 顾客用餐消费并评价 .-> AA1
  AA1 --> AA2 --> AA3 --> AA4
  AA3 -. 标签与权重回流赋能 .-> A3
  AA3 -. 动态向量同步 .-> Qdrant[(Qdrant 向量库)]
  AA4 -. 异常预警与SOP建议 .-> B3
```

### 1.1 13 个智能体的真实技术驱动形态与实事实证归类

系统恪守“实事求是、拒绝过度包装”的工程准则，根据后端真实代码实现，将全系统 13 个智能体严格划分为三大类别：

#### 一、多轮 Function Calling 循环编排器 (2 个)
1. **Agent B3: 店主数字化经营决策大脑 (`BiAgentOrchestrator.java`)**:
   - 位于包 `com.example.foodrecommend.agent.bi.fc`，采用成熟的“单编排器 + 语义工具路由”架构。
   - 由 `DeepSeekChatClient`（JSON Mode）驱动受控的 Function Calling 循环（最多 8 轮），自主调度 `BiToolCatalog` 定义的 **32 个强类型工具**（12 个分析查询、3 个 UI/图表、17 个两阶段写操作）。
   - 数据真实性红线：所有业务指标由底层 `DataAnalyticsMapper` 执行，严防大模型算术幻觉；模型断网或不可用时诚实抛出 `BiAgentUnavailableException`，拒绝虚假模板兜底。
2. **Agent B2: 服务员实操作业助手 (`WaiterAgentOrchestrator.java`)**:
   - 位于包 `com.example.foodrecommend.agent.waiter.fc`，运行多轮 Function Calling 循环（最多 8 轮）。
   - 调度 `WaiterToolCatalog` 声明的 9 个一线作业工具（转台、催菜、退菜审核、桌台状态重置、服务员绩效穿透等），通过 SSE 实时向服务员端推流思考与操作帧。

#### 二、单轮大模型增强型服务 (4 个)
3. **Agent 0: 语音偏好理解智能体 (`VoiceUnderstandingServiceImpl.java`)**:
   - 单轮调用 DeepSeek (`deepseek-flash`) 将口语化文本提取为结构化 `TagInputDTO`（人数、口味、过敏原、忌口），强制 JSON mode 并关闭推理链冗余输出；若大模型网络超时或不可用，自动平滑降级至本地关键词正则规则提取（`fallbackParseVoiceText`）。音频转写由 `RecommendServiceImpl.transcribeAudio` 调用 DashScope `paraformer-v2` 完成。
4. **Agent 1: 视觉多模态场景感知智能体 (`ScenePerceptionServiceImpl.java`)**:
   - 单轮调用多模态视觉大模型（DashScope `qwen-vl-max`）分析就餐包厢快照，提取就餐氛围与聚餐类型（`SceneContextDTO`）；若调用失败直接返回 `null`，不阻塞主推荐管线。
5. **Agent 4: 收益权衡与智能重排智能体 (`AiRerankServiceImpl.java`)**:
   - 单轮调用 LLM（`deepseek-flash`）综合顾客偏好、历史反馈与菜品毛利率动态调整候选集排序，并执行 $D \subseteq S$ 成员断言过滤幻觉 ID/售罄/下架菜品；若 LLM 超时或解析失败，平滑降级为 `buildRuleBasedFallback` 规则重排。
6. **Agent 5: 场景化推介话术生成智能体 (`ScriptGenerationServiceImpl.java`)**:
   - 单轮调用 LLM 根据推荐菜品组合与顾客就餐特征合成服务员推介口播话术；若 Agent 4 已生成推介话术，系统直接短路跳过 Agent 5，节省 Token 与延时。

#### 三、确定性算法与混合规则引擎 (7 个)
7. **Agent B1: 顾客伴随式点餐管家 (`AgentB1CustomerCopilotEngine.java`)**:
   - 采用**“五级降级意图链 + 12 段确定性规则引擎”**架构（核心引擎共 1,962 行）：依次经过①多轮澄清槽位回填（`resolveClarification`）、②已提交后厨订单防卫（`checkSubmittedOrderGuard`，自动转为 `DISH_RETURN_REQUEST` 退菜审批单）、②.5 桌面服务呼叫（`checkServiceAssistance`，含“水煮肉片”等菜名防误触）、②.6 健康饮食咨询（`checkHealthDietaryAdvisory`）、③轻量 LLM 意图与槽位抽取（2500ms 超时熔断）并④自动降级至 **12 段确定性规则引擎**（`deterministicRuleAnalyze`），严苛把关加菜、减菜、清空与自动落单等操作。
8. **Agent 2: 顾客画像动态合成智能体 (`UserProfileServiceImpl.java`)**:
   - 100% 确定性 Java 业务逻辑，无任何外部 LLM 调用。负责多顾客口味偏好并集、过敏原与忌口交集严格合并、预算区间转换，并生成用于后续向量检索的合成 Prompt 文本。
9. **Agent 3: 菜品知识匹配与四层安全防御 (`DishMatchingServiceImpl.java`)**:
   - Qdrant 向量检索粗排（向量库不可用时降级为销量排序）；在内存中严格执行四大食品安全硬隔离（清真、海鲜/坚果过敏、高血压/糖尿病/痛风慢性病、素食一票否决制），结合历史采纳反馈执行 Boost 加权。推荐采纳反馈异步索引 Qdrant 失败时，由 `RecommendationHistoryServiceImpl` 经 `@Retryable` + `@Recover` 落入 `feedback_index_dlq` 容灾表，不回滚主事务。
10. **Agent A1: 评价降噪与意图过滤 (`AgentA1ReviewFilter.java`)**:
    - 双轨真智能体架构：前置快速规则短路过滤（字数、广告词、纯符号）+ DashScope 轻量 LLM 结构化抽取，精准剥离服务与环境抱怨，纯化菜品风味评价；设置 **2500ms** 硬超时，异常时平滑降级为本地正则词库。
11. **Agent A2: 规范标签本体抽取与对齐 (`AgentA2TagNormalizer.java`)**:
    - 双轨真智能体架构：轻量 LLM 语义识别 + 本地真实 MySQL `dish_tag` 30 大本体库及其 `synonyms`（同义词）反向索引兜底；修复否定语境（如“不太咸”不再被误判为负向“太咸(-1)”），100% 确保输出真实合规的 `tagId`，彻底废除虚拟哈希 ID。
12. **Agent A3: 14天指数半衰期时序演化 (`AgentA3DynamicEvolution.java`)**:
    - 100% 确定性数学计算引擎，严格按照 $w(t) = 0.5^{\Delta t / 14}$ 计算时间权重衰减；实行冷启动门禁（有效评价 `< 3` 保持 `ACCUMULATING`，跳过 `dish.tags` 覆写与 Qdrant 写入；`>= 3` 提取正向标签并同步 Qdrant；Qdrant 同步异常时捕获异常并将 `vectorStatus` 置 `0` / `vectorSynced` 置 `false`，不回滚 MySQL 主事务）。
13. **Agent A4: 菜品异常监测与主厨建议 (`AgentA4MerchantAdvisory.java`)**:
    - 100% 确定性专家系统，基于 7 天滑动窗口统计负向标签激增（> 40%）、评分骤降（>= 0.8 星）及食安高危词，匹配餐饮专家 SOP switch-case 生成标准后厨整改建议，落库 `dish_anomaly_log`。

### 1.2 架构演化深度决策：为什么“单编排器 + 语义工具路由”远优于“5-Agent 串行流水线”？

在系统演进初期，曾有方案设想将店主 BI 拆解为 5 个串行阶段（按“数据检索 → 聚合计算 → 用户画像 → 图表渲染 → 最终报告”串行拆解的流水线）。但在实际工程落地与高保真实测中，该流水线暴露出了严重的设计缺陷，最终被当前生产环境生效的 **`BiAgentOrchestrator` 单编排器 + `BiToolCatalog` 32 工具动态 Function Calling 循环** 架构全面替代。

| 架构评估维度 | “5-Agent 串行流水线”方案缺陷 | 生产环境现行的“单编排器 + FC 工具路由”优势 |
|---|---|---|
| **决策灵活性 (Reasoning Flexibility)** | **刚性单向瀑布流**：必须机械按照 Query → Analysis → Vis → Report 顺序传递，面对复合质询（如“对比上周牛肉与猪肉出餐，并找出退菜率最高的菜”）无法回溯补充查询或分支下钻。 | **动态自主闭环**：LLM 充当唯一动态决策中枢，在受控循环（最多 8 轮）内自主研判中间工具输出，按需自主决定继续调用其他分析工具（如补查配方或评价）或直接渲染复合图表。 |
| **数据真实性与防幻觉 (Data Integrity & Anti-Hallucination)** | **错误与幻觉级联放大**：5 个 Agent 之间通过大段 JSON 自然语言文本层层序列化与传递，数字极易被后续 Agent 篡改、遗漏或脑补，产生无法追溯的级联幻觉。 | **思考与计算物理隔离**：LLM 仅负责语义理解与工具调度；所有底层数字聚合、BOM 耗用换算、有效营业日均值计算 100% 委托给 `DataAnalyticsMapper` 底层 SQL 与 Java 严谨算子，数据血缘（Data Lineage）100% 可回溯。 |
| **系统安全与写操作护栏 (Security & Action Guardrails)** | **越权隐患与 SQL 注入风险**：中间 Agent 权限难以统一界定，若采用 Text-to-SQL 极易引发任意 SQL 注入或执行全表全量扫描导致数据库宕机；无法拦截破坏性写操作。 | **强类型语义契约与两阶段审批**：32 个工具采用静态受控参数契约；所有 17 项敏感写操作（改价/删菜/清台/调薪）强制进入 `CopilotActionService` 生成待确认卡片，绝不静默落库。 |
| **端到端延迟与资源开销 (Latency & Token Cost)** | **启动与传输开销巨大**：每次用户提问均需串行启动 5 个 Agent 实例，反复重复注入 System Prompt 与全量上下文，端到端延迟常突破 10~15 秒，Token 消耗极其昂贵。 | **极速收敛与实时流式推送**：典型质询在 1~3 轮工具调度后即收敛结答，并通过 `/api/owner/copilot/chat/stream` SSE 流式端点实时向前端 `OwnerCopilotDrawer.vue` 推送思考帧与图表帧，交互体验平滑。 |

---

## 2. 闭环演化机制：Agent A1 ~ A4 协同流程

传统点餐系统的评价往往沦为冷静态数据，而智味AI系统通过 Agent A1 ~ A4 将每一次真实的顾客评价转化为驱动菜品画像进化和后厨质量改良的闭环反馈流：

### 2.1 Agent A1：就餐后评价降噪与意图过滤
- **职责**：顾客消费结账后提交菜品评价，过滤广告水军（SPAM）、纯服务/环境抱怨（SERVICE/ENVIRONMENT）与无意义灌水。
- **双轨架构设计**：
  - **前置本地漏斗**：字数检查（MIN=2）、重复无意义符号过滤、广告敏感词匹配。
  - **轻量 LLM 语义识别**：调用 DashScope 轻量模型（Qwen-Flash），精准识别服务员态度、上菜速度、包厢卫生与菜品本体风味的混合表述，剥离非菜品语句，输出纯化的菜品风味正文（`cleaned_content`），突破旧版 38 个显式菜品名词白名单造成的漏判瓶颈。
  - **超时熔断与兜底**：设置硬超时（≤ 2500ms），一旦网络超时或模型输出异常，平滑降级至本地正则与词库分句过滤，确保后台异步事件线程池绝不阻塞。

### 2.2 Agent A2：标准化菜品标签本体库抽取与置信度归一化
- **职责**：将口语化评语规范化映射到六大维度本体库：
  - `FLAVOR`（风味，如麻辣、咸鲜、酸爽）
  - `TEXTURE`（口感，如外酥里嫩、嫩滑、软烂）
  - `SPICE`（辣度，如特辣、微辣、微麻）
  - `PORTION`（分量，如量大实惠、分量足）
  - `TEMP`（温度，如热气腾腾、冰爽解腻）
  - `FRESH`（鲜度，如鲜嫩多汁、食材新鲜）
- **真本体对齐与真实 tagId**：
  - 启动期载入 MySQL 数据库 `dish_tag` 真实本体表（30 条标准标签）及其 `synonyms`（同义词）字段，构建全量倒排索引。
  - **彻底废除虚拟哈希 ID**：严格禁止 `Math.abs(hashCode) % 10000 + 1`，输出的每一个 `tagId` 均必须为真实 `dish_tag` 表中的有效主键。
  - **否定语境语义校正**：精准识别修饰词语境（如“不太咸”、“不是很辣”），正确反转极性或过滤属性，避免因单字符逆序扫描将“不太咸”错误判为负向“太咸(-1)”。
  - **置信度加权**：为每个抽取标签赋予情感极性（+1 正向，-1 负向）与置信度权重（0.000 ~ 1.000），持久化至 `dish_review_tag`。

### 2.3 Agent A3：14天指数半衰期时间衰减画像演化引擎
- **半衰期衰减数学模型**：
  餐饮菜品的风味受季节、厨师更替、原料批次影响具有显著时效性。Agent A3 采用经典的 **14 天半衰期指数衰减算法**：
  \[
  \lambda = \frac{\ln(2)}{14} \approx 0.04951
  \]
  对于评价时间距今天数 \(\Delta t\)，其时间权重衰减因子为：
  \[
  Weight(\Delta t) = \text{confidence} \times 2^{-\frac{\Delta t}{14}}
  \]
- **冷启动门禁与容灾降级**：
  1. 评价数 `< 3`：系统判定处于 `ACCUMULATING`（风味积累中），仅累积 `dish_tag_evolution` 明细，跳过 `dish.tags` 覆写与 Qdrant 向量写入，防止冷启动单点偏见中毒。
  2. 评价数 `≥ 3`：系统判定进入 `ACTIVE`（演化成熟），提取高权重正向动态标签并结合已有标签同步更新至 `dish.tags`，同时生成 1024 维语义向量同步 Qdrant 向量库。
  3. **向量容灾边界**：在 A3 演化阶段，若 Qdrant 向量库不可用，`syncToQdrantSafe` 捕获异常并将 `vectorSynced` 置为 `false`、`dish.vector_status` 置为 `0`，**跳过向量覆盖且不回滚本地 MySQL 主事务**；而在推荐采纳反馈索引链路中（`RecommendationHistoryServiceImpl`），Qdrant 写入经 `@Retryable` 两次重试仍失败时，由 `@Recover` 落入独立容灾表 **`feedback_index_dlq`** 留痕兜底，同样确保主事务不受影响。

### 2.4 Agent A4：菜品异常监测与主厨智能改良建议
- **监控指标**：
  - `NEGATIVE_SURGE`：近 7 天负向标签提及次数占比超过阈值（如负向占比 > 40%）。
  - `RATING_PLUNGE`：近 3 天平均评分较历史基准骤降（如滑落至 3.5 星以下，或骤降 ≥ 0.8 星）。
  - `TASTE_DRIFT`：关键风味标签严重漂移（如原招牌“清淡鲜香”突增“过咸”、“偏油”）。
  - `FOOD_SAFETY`：出现变质、异物、腹泻等食安高危警报。
- **主厨建议自愈**：一旦触发异常，Agent A4 匹配餐饮专家标准配方 SOP 规则决策表生成针对性调优建议（如“控制出锅前食盐克重降至3g”、“火候提前30秒出锅”），写入 `dish_anomaly_log` 并即刻通过 WebSocket 预警店主与主厨工作台。

---

## 3. 核心不变式与安全性设计

1. **零 Text-to-SQL 与受控工具契约**：所有智能体调用工具严格通过 MyBatis-Plus 类型安全 `LambdaQueryWrapper`、预编译 `@Param` 绑定查询（`DataAnalyticsMapper`）及 `OwnerBiToolRegistry` 语义受限接口执行，从根源杜绝 Text-to-SQL 带来的任意 SQL 注入风险与不可控数据库开销。
2. **两阶段行动协议（Two-Phase Action Card Protocol）**：涉及改价、库存、删菜、清台等 17 类高敏写操作，AI 绝不静默越权修改，统一由 `CopilotActionService` 生成附带当前状态、变动参数及影响范围的预览卡片，必须经当事人点击确认（含属主校验、30 分钟过期控制与 CAS 状态抢占）后方才提交事务。
3. **后厨阶段防卫拦截（Submitted Order Phase Guard）**：已提交后厨出餐制作中的订单不可通过购物车直接撤销，由 `AgentB1CustomerCopilotEngine` 自动拦截并转换为退菜审核申请，推送服务员端审核。
4. **向量写链路容灾降级**：推荐采纳反馈写 Qdrant 异常由 `RecommendationHistoryServiceImpl` 落入 `feedback_index_dlq`，A3 演化同步 Qdrant 异常则降级置 `vectorStatus=0` 并跳过覆写，二者均确保不阻塞、不回滚 MySQL 主事务。
5. **财务核算一致性不变量**：全店出餐销售额严格保持记账平衡：
   $$\text{Gross Sales (总销售额)} = \text{Net Revenue (净营收)} + \text{Abnormal Loss (异常跑单损失)}$$
   基准核算流水严谨对齐：$¥1,017.00 = ¥889.00 + ¥128.00$。
6. **隐私与敏感信息合规**：顾客手机号与敏感身份严格走 `security.PrivacyCryptoService` AES-GCM（`AES/GCM/NoPadding`）密文存储，智能体端仅呈现脱敏展示。
