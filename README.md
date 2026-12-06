# 智味AI（ZhiWei AI）— 三端 Copilot 协同与自进化智能餐饮平台

> **Constraint-Aware Multi-Agent Restaurant Platform**: 面向顾客、服务员与店主的三端 Copilot 协同系统，围绕 **受控 Function Calling 工具路由**、**食安四红线一票否决**、**确定性规则兜底** 与 **餐后评价 14 天半衰期自进化闭环** 构建可审计、不幻觉、生产可用的全栈工程方案。

[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.2.5-brightgreen)](https://spring.io/projects/spring-boot)
[![Java](https://img.shields.io/badge/JDK-17-orange)](https://openjdk.org/)
[![Vue](https://img.shields.io/badge/Vue-3.5-4fc08d)](https://vuejs.org/)
[![WeChat MiniProgram](https://img.shields.io/badge/WeChat-MiniProgram-07C160)](https://developers.weixin.com/)
[![MySQL](https://img.shields.io/badge/MySQL-8.0-4479A1)](https://www.mysql.com/)
[![Qdrant](https://img.shields.io/badge/Qdrant-Vector%20DB-dc244c)](https://qdrant.tech/)
[![CI](https://github.com/yockkkk/zncp/actions/workflows/ci.yml/badge.svg)](.github/workflows/ci.yml)
![License](https://img.shields.io/badge/License-MIT-blue)

---

## 1. 系统架构全景与 4 层 13 智能体真实形态

系统拒绝“所有模块都叫大模型 Agent”的虚胖包装，严格按后端源码实现划分为 **4 层协同拓扑 · 13 个专用智能体**（**2 个多轮 FC 编排器 + 4 个单轮 LLM 增强服务 + 7 个确定性/混合规则引擎**）：

```mermaid
flowchart TB
  subgraph Clients["三端全栈交互层"]
    MP["顾客 / 服务员微信小程序<br/>(8 个页面 · 语音点单/会话恢复/评价)"]
    Web["店主 / 服务员 / KDS 管理端 Vue 3<br/>(14 个视图 · Copilot 抽屉 · ECharts 生成式看板)"]
  end

  subgraph Core["Spring Boot 3.2.5 核心服务与智能体中枢"]
    direction TB
    subgraph L1["多轮 Function Calling 编排器 (2)"]
      B3["Agent B3: 店主 BI 大脑<br/>BiAgentOrchestrator (32 工具 / ≤8轮 / SSE)"]
      B2["Agent B2: 服务员作业助手<br/>WaiterAgentOrchestrator (9 工具 / ≤8轮 / SSE)"]
    end
    subgraph L2["顾客 Copilot 与配餐管线 (1 + 6)"]
      B1["Agent B1: 顾客点餐管家<br/>五级降级意图链 + 12 段确定性规则"]
      P01["Agent 0 语音理解 · Agent 1 视觉感知 (单轮 LLM)"]
      P23["Agent 2 画像合成 · Agent 3 Qdrant召回 + 四红线一票否决 (确定性)"]
      P45["Agent 4 毛利重排 (D⊆S 校验) · Agent 5 话术生成 (单轮 LLM)"]
    end
    subgraph L3["餐后评价自进化闭环 (4)"]
      A12["Agent A1 评价降噪(2500ms降级) → Agent A2 30本体对齐+否定校正"]
      A34["Agent A3 14天指数半衰期(<3冷启动) → Agent A4 7天异常预警与SOP"]
    end
    Guard["餐桌-会话-订单双向自愈 · 两阶段写审批(17写工具) · 唯一事实源财务对账"]
  end

  subgraph Data["存储与 AI 基础设施"]
    MySQL[("MySQL 8.0<br/>22 张核心表 · feedback_index_dlq · AES-GCM 密文")]
    Qdrant[("Qdrant 向量库<br/>1024维 text-embedding-v3 余弦检索")]
    LLM["DeepSeek (deepseek-flash JSON Mode)<br/>DashScope (paraformer-v2 / qwen-vl-max / text-embedding-v3 / qwen-flash)"]
  end

  MP <-->|"REST /api + STOMP /ws/waiter"| Core
  Web <-->|"REST /api + SSE + STOMP"| Core
  Core <--> MySQL
  Core <--> Qdrant
  Core <--> LLM
```

### 4 层 13 智能体真实技术形态分类表

| 真实技术形态 | 智能体 | 核心职责与工程约束 | 源码直达 |
|---|---|---|---|
| **多轮 FC 编排器 (2)** | **Agent B3** 店主 BI 大脑 | 单编排器 + `deepseek-flash` JSON Mode（最多 8 轮），调度 **32 个强类型语义工具**（12 查询 + 3 UI + 17 写操作）；零 Text-to-SQL | [`BiAgentOrchestrator.java`](food-recommend-backend/src/main/java/com/example/foodrecommend/agent/bi/fc/BiAgentOrchestrator.java)<br/>[`BiToolCatalog.java`](food-recommend-backend/src/main/java/com/example/foodrecommend/agent/bi/fc/BiToolCatalog.java) |
| **多轮 FC 编排器 (2)** | **Agent B2** 服务员助手 | 最多 8 轮 FC 循环，调度 **9 个一线作业工具**（换桌、催单、退菜审核、出餐状态、查台、查绩效），SSE 推流 | [`WaiterAgentOrchestrator.java`](food-recommend-backend/src/main/java/com/example/foodrecommend/agent/waiter/fc/WaiterAgentOrchestrator.java)<br/>[`WaiterToolCatalog.java`](food-recommend-backend/src/main/java/com/example/foodrecommend/agent/waiter/fc/WaiterToolCatalog.java) |
| **单轮 LLM 服务 (4)** | **Agent 0** 语音理解 | 单轮 LLM 抽取 `TagInputDTO`（禁用思维链），失败平滑降级本地正则；音频转写基于 DashScope `paraformer-v2` | [`VoiceUnderstandingServiceImpl.java`](food-recommend-backend/src/main/java/com/example/foodrecommend/service/impl/VoiceUnderstandingServiceImpl.java) |
| **单轮 LLM 服务 (4)** | **Agent 1** 场景感知 | 单轮调用 `qwen-vl-max` 识别聚餐氛围与人群构成，异常返回 `null` 不阻塞推荐主链 | [`ScenePerceptionServiceImpl.java`](food-recommend-backend/src/main/java/com/example/foodrecommend/service/impl/ScenePerceptionServiceImpl.java) |
| **单轮 LLM 服务 (4)** | **Agent 4** 毛利重排 | 结合 `gross_margin` 与画像重排，执行 **$D \subseteq S$ 成员断言**拦截幻觉 ID / 售罄 / 下架菜品，失败走规则兜底 | [`AiRerankServiceImpl.java`](food-recommend-backend/src/main/java/com/example/foodrecommend/service/impl/AiRerankServiceImpl.java) |
| **单轮 LLM 服务 (4)** | **Agent 5** 话术生成 | 生成服务员开场白与逐菜推介词；若 Agent 4 已生成话术则短路跳过 | [`ScriptGenerationServiceImpl.java`](food-recommend-backend/src/main/java/com/example/foodrecommend/service/impl/ScriptGenerationServiceImpl.java) |
| **确定性 / 混合引擎 (7)** | **Agent B1** 顾客管家 | **五级降级意图链 + 12 段确定性规则引擎**，拦截已提交后厨订单自动转退菜审批单，LLM 仅做辅助抽取 | [`AgentB1CustomerCopilotEngine.java`](food-recommend-backend/src/main/java/com/example/foodrecommend/engine/AgentB1CustomerCopilotEngine.java) |
| **确定性 / 混合引擎 (7)** | **Agent 2** 画像合成 | 100% 确定性 Java 集合运算：口味并集、过敏/忌口交集严格合并与检索词生成 | [`UserProfileServiceImpl.java`](food-recommend-backend/src/main/java/com/example/foodrecommend/service/impl/UserProfileServiceImpl.java) |
| **确定性 / 混合引擎 (7)** | **Agent 3** 匹配与食安 | Qdrant 1024 维召回 + 销量降级 + 内存**四红线一票否决** + 历史采纳 Boost 加权 | [`DishMatchingServiceImpl.java`](food-recommend-backend/src/main/java/com/example/foodrecommend/service/impl/DishMatchingServiceImpl.java) |
| **确定性 / 混合引擎 (7)** | **Agent A1** 评价降噪 | 前置规则漏斗 + 轻量 LLM 剥离服务/环境抱怨，硬超时 **2500ms** 自动降级本地词库 | [`AgentA1ReviewFilter.java`](food-recommend-backend/src/main/java/com/example/foodrecommend/engine/AgentA1ReviewFilter.java) |
| **确定性 / 混合引擎 (7)** | **Agent A2** 本体对齐 | 轻量 LLM + MySQL `dish_tag` **30 项规范本体**及同义词反向索引兜底，含否定语境校正与真实 `tagId` | [`AgentA2TagNormalizer.java`](food-recommend-backend/src/main/java/com/example/foodrecommend/engine/AgentA2TagNormalizer.java) |
| **确定性 / 混合引擎 (7)** | **Agent A3** 时序演化 | 100% 确定性 **14 天指数半衰期**（$w(t)=0.5^{\Delta t/14}$）与 `< 3` 条冷启动门禁，向量异常不回滚主事务 | [`AgentA3DynamicEvolution.java`](food-recommend-backend/src/main/java/com/example/foodrecommend/engine/AgentA3DynamicEvolution.java) |
| **确定性 / 混合引擎 (7)** | **Agent A4** 异常预警 | 7 天滑动窗口检测负向激增（>40%）、评分骤降（≥0.8 星）与食安高危信号，输出主厨 SOP 建议 | [`AgentA4MerchantAdvisory.java`](food-recommend-backend/src/main/java/com/example/foodrecommend/engine/AgentA4MerchantAdvisory.java) |

---

## 2. 核心工程设计与源码直达

| 工程问题与设计取舍 | 关键落地机制 | 源码验证入口 |
|---|---|---|
| **店主 BI 为什么弃用“5-Agent 串行流水线”？** | 串行流水线存在 10~15s 延迟累加、跨 Agent 文本传参放大数值幻觉、无法动态回溯下钻的问题。生产环境改用 **`BiAgentOrchestrator` 单编排器 + `BiToolCatalog` 32 个强类型语义工具**（最多 8 轮），所有聚合计算下沉 [`DataAnalyticsMapper`](food-recommend-backend/src/main/java/com/example/foodrecommend/mapper/DataAnalyticsMapper.java) 与 [`OwnerBiToolRegistry`](food-recommend-backend/src/main/java/com/example/foodrecommend/service/OwnerBiToolRegistry.java)，彻底杜绝 Text-to-SQL 与算术幻觉；`render_chart` 校验数据血缘，模型不可用时诚实抛出 `BiAgentUnavailableException`。 | [`BiAgentOrchestrator.java`](food-recommend-backend/src/main/java/com/example/foodrecommend/agent/bi/fc/BiAgentOrchestrator.java)<br/>[`OwnerBiToolRegistry.java`](food-recommend-backend/src/main/java/com/example/foodrecommend/service/OwnerBiToolRegistry.java) |
| **如何防止大模型越权改价、删菜、清台？** | **17 项敏感写操作**全部接入 `CopilotActionService` 两阶段审批协议：`create()` 仅写入 `copilot_pending_action` 生成预览卡片；`confirm()` 经发起人属主校验、30 分钟过期控制与 `status='PENDING'` CAS 条件更新抢占后方落库执行。 | [`CopilotActionServiceImpl.java`](food-recommend-backend/src/main/java/com/example/foodrecommend/service/impl/CopilotActionServiceImpl.java)<br/>[`CopilotActionService.java`](food-recommend-backend/src/main/java/com/example/foodrecommend/service/CopilotActionService.java) |
| **顾客自然语言点餐如何做到高可用且不误退后厨订单？** | `AgentB1CustomerCopilotEngine` 采用**五级降级意图链**：① 多轮澄清槽位回填（冰度/辣度/同名菜品）→ ② **已提交后厨订单防卫**（`SUBMITTED_ORDER_GUARD` 自动转为 `DISH_RETURN_REQUEST` 退菜审批单）→ ②.5 桌面服务呼叫（排除“水煮肉片”等菜名干扰）→ ②.6 健康咨询 → ③ 轻量 LLM 意图抽取（2500ms 超时熔断）→ ④ **12 段确定性规则引擎**完整托底。 | [`AgentB1CustomerCopilotEngine.java`](food-recommend-backend/src/main/java/com/example/foodrecommend/engine/AgentB1CustomerCopilotEngine.java) |
| **如何消除“幽灵就餐桌”与多端营收对不齐？** | `TableServiceImpl.enforceTableActiveConsistency()` 在查询餐桌时扫描活跃会话与未结订单执行**餐桌-会话-订单双向自愈**；全端营收与服务员绩效统一收敛至 `waiter_notification_event` 真实出餐事件（`SERVED`/`COMPLETED`），严格满足财务恒等式：`总出餐流水 = 实收净营业额 + 在桌待付 + 异常清台损失`。 | [`TableServiceImpl.java`](food-recommend-backend/src/main/java/com/example/foodrecommend/service/impl/TableServiceImpl.java)<br/>[`OwnerCustomerServiceImpl.java`](food-recommend-backend/src/main/java/com/example/foodrecommend/service/impl/OwnerCustomerServiceImpl.java) |
| **食安硬隔离、向量容灾与隐私合规如何落地？** | Agent 3 在 Qdrant 1024 维召回后于内存对**清真、过敏原、慢性病（高血压/糖尿病/痛风）、素食**执行**四红线一票否决**（向量库故障自动降级销量召回）；采纳反馈异步索引 Qdrant 失败时，由 `@Retryable` + `@Recover` 落入 **`feedback_index_dlq`** 降级表且不回滚主事务；顾客手机号与姓名使用 **`AES/GCM/NoPadding`**（`enc:v1:`）加密落库。 | [`DishMatchingServiceImpl.java`](food-recommend-backend/src/main/java/com/example/foodrecommend/service/impl/DishMatchingServiceImpl.java)<br/>[`RecommendationHistoryServiceImpl.java`](food-recommend-backend/src/main/java/com/example/foodrecommend/service/impl/RecommendationHistoryServiceImpl.java)<br/>[`PrivacyCryptoService.java`](food-recommend-backend/src/main/java/com/example/foodrecommend/security/PrivacyCryptoService.java) |
| **餐后评价如何反哺菜品推荐而不受冷启动与刷评污染？** | **A1-A4 异步闭环**：A1 过滤垃圾广告并按 2500ms 超时降级剥离纯服务抱怨；A2 对齐 `dish_tag` 30 项规范本体并做否定语境校正；A3 执行 **14 天指数半衰期衰减**与 `< 3` 条 `ACCUMULATING` 冷启动门禁，Qdrant 同步异常不回滚 MySQL；A4 监测 7 天窗口异常推送主厨调优建议。 | [`AgentA1ReviewFilter.java`](food-recommend-backend/src/main/java/com/example/foodrecommend/engine/AgentA1ReviewFilter.java)<br/>[`AgentA3DynamicEvolution.java`](food-recommend-backend/src/main/java/com/example/foodrecommend/engine/AgentA3DynamicEvolution.java)<br/>[`AgentA4MerchantAdvisory.java`](food-recommend-backend/src/main/java/com/example/foodrecommend/engine/AgentA4MerchantAdvisory.java) |

---

## 3. 基准实测与自动化测试验证

### 3.1 论文离线食安与排序基准实验

- **实验一（论文离线消融基准 [`experiments.json`](scripts/experiments/results/experiments.json)，152 道菜品）**：
  - 食安红线消融：无 Agent 3 时 8 个受限场景平均违规暴露率为 **0.2104**（约 `0.21`），累计暴露 **244 次**；接入 Agent 3 四红线过滤后违规暴露降至 **0**；
  - 对抗拦截与成员断言：`D ⊆ S` 对抗探针拦截 **6/6**；
  - 确定性规则层延迟：200 次运行平均耗时 **0.9462 ms**（约 `0.95 ms`，P95 为 `1.3614 ms`）。
- **实验二（Java JUnit 可复现基准 [`FoodSafetyEmpiricalBenchmarkTest.java`](food-recommend-backend/src/test/java/com/example/foodrecommend/engine/FoodSafetyEmpiricalBenchmarkTest.java)）**：

```bash
cd food-recommend-backend
mvn -B test -Dtest=FoodSafetyEmpiricalBenchmarkTest
```

实测输出（5/5 用例通过，基于 [`data-mysql.sql`](food-recommend-backend/src/main/resources/db/data-mysql.sql) 154 道在架菜品 / 139 道配料标注菜品）：
- 8 类受限全组合 **310 例对抗探针** 经 `isSafeForGuest` 管道验证 **0 漏放**（对比朴素关键词基线漏放率 `27.4%`、误杀率 `4.6%`）；
- `D ⊆ S` 污染输出对抗（幻觉 ID ×2、篡改菜名 ×2、售罄 ×1、下架 ×1）拦截 **6/6**；
- `buildRuleBasedFallback` 降级重排在 154 道菜品规模下 `P50 = 0.0445 ms`、`P95 = 0.0746 ms`。

### 3.2 三端自动化测试与构建门禁

| 端侧 / 模块 | 执行命令 | 实测结果 | 覆盖范围与说明 |
|---|---|---|---|
| **微信小程序** (`food-recommend-miniprogram`) | `npm run lint && npm test` | **17 个测试文件 / 195 条用例全绿**，ESLint 0 错误 0 警告 | Markdown 解析、STOMP 帧、顾客身份降级、点餐 Action Trace、服务卡片生命周期、结账状态机与评价防重等 |
| **管理端 Web** (`food-recommend-frontend`) | `npm run lint && npm run build && npm test` | **ESLint 0 错误 0 警告**，Vite 生产构建成功，语音测试 **77 + 687 项断言全绿** | 14 个管理端/KDS/服务员视图、`OwnerCopilotDrawer.vue`、`WaiterCopilotDrawer.vue`、`GenerativeChartWidget.vue` 与 Web Speech API 生命周期 |
| **后端核心引擎与安全** (`food-recommend-backend`) | `mvn -B test -Dtest=AgentB1CustomerCopilotEngineTest,AgentA1ReviewFilterTest,AgentA2TagNormalizerTest,AgentA3DynamicEvolutionTest,AgentA4MerchantAdvisoryTest,DishMatchingServiceImplTest,PrivacyCryptoServiceTest,TableServiceImplTest` | **55/55 全绿** | B1 规则引擎、A1-A4 演化闭环、食安四红线、AES-GCM 加解密、餐桌双向自愈 |
| **后端 FC 编排与容灾** (`food-recommend-backend`) | `mvn -B test -Dtest=BiAgentOrchestratorTest,CopilotActionServiceImplTest,CopilotStreamListenerTest,WaiterAgentIntegrationTest,RecommendationHistoryServiceTest` | **64/64 全绿** | B3/B2 多轮 FC 循环、SSE 推流、17 写操作审批幂等与属主校验、`feedback_index_dlq` 降级重试 |

> [!NOTE]
> 后端全仓共有 86 个测试类（含需连接本地 MySQL 8.0 与 Qdrant 的集成/E2E 测试）；离线环境可运行上述核心单测与 `FoodSafetyEmpiricalBenchmarkTest`，完整 CI 流水线配置见 [`.github/workflows/ci.yml`](.github/workflows/ci.yml)。

---

## 4. 快速开始（Docker Compose / 本地启动）

### 方式一：Docker Compose 一键编排

```bash
git clone https://github.com/yockkkk/zncp.git
cd zncp
cp .env.example .env   # 填写 MYSQL_PASSWORD、DEEPSEEK_API_KEY、DASHSCOPE_API_KEY、JWT_SECRET、PRIVACY_CRYPTO_SECRET 等

# 启动 MySQL 8.0 + Qdrant + Spring Boot 后端
docker compose up -d

# 可选：同时启动 Vue 3 管理端与 H5 演示端
docker compose --profile with-frontend --profile with-h5 up -d
```

### 方式二：本地源码分端启动

1. **初始化 MySQL 8.0（22 张核心表 + 154 道基准菜品与闭环业务数据）**：

```bash
mysql -u root -p < food-recommend-backend/src/main/resources/db/schema-mysql.sql
mysql -u root -p < food-recommend-backend/src/main/resources/db/data-mysql.sql
```

> 默认内置账号：管理员 `admin / admin123`；认证服务员 `waiter / 123456`、`waiter_li / 123456`、`waiter1 / 123456`。

2. **启动 Qdrant 与后端（`http://localhost:8080`）**：

```bash
docker run -d --name food-qdrant -p 6333:6333 qdrant/qdrant
cd food-recommend-backend
cp src/main/resources/application-template.yml src/main/resources/application.yml
mvn spring-boot:run
```

3. **启动 Vue 3 管理后台（`http://localhost:5173`）**：

```bash
cd food-recommend-frontend
npm install
npm run dev
```

4. **运行微信小程序**：使用微信开发者工具导入 [`food-recommend-miniprogram`](food-recommend-miniprogram/app.json)，本地开发直连 `http://127.0.0.1:8080`。

---

## 5. 仓库工程结构与文档索引

```text
zncp/
├── food-recommend-backend/               # Spring Boot 3.2.5 + Java 17 后端
│   ├── src/main/java/com/example/foodrecommend/
│   │   ├── agent/                        # B3(bi/fc) 与 B2(waiter/fc) 多轮 FC 编排器与工具目录
│   │   ├── engine/                       # B1 顾客管家引擎 + A1~A4 评价演化闭环引擎
│   │   ├── service/impl/                 # Agent 0~5、Copilot 两阶段审批、餐桌自愈、DLQ 容灾
│   │   ├── security/                     # JWT 鉴权与 PrivacyCryptoService (AES-GCM)
│   │   ├── controller/                   # Customer / Waiter / Owner / KDS / SSE 控制器
│   │   └── mapper/                       # DataAnalyticsMapper 与 MyBatis-Plus Mapper
│   └── src/main/resources/db/            # schema-mysql.sql (22表) & data-mysql.sql (154菜品)
├── food-recommend-frontend/              # Vue 3 管理端 (14 个视图 + Copilot 抽屉 + GenerativeChartWidget)
├── food-recommend-miniprogram/           # 微信小程序 (8 个页面, 17 测试文件 / 195 用例)
├── food-recommend-h5/                    # H5 演示端
├── scripts/experiments/                  # 论文食安与延迟消融实验脚本及 results/experiments.json
├── docs/                                 # 核心架构与研发文档
└── docker-compose.yml                    # 全栈容器编排配置
```

### 技术文档索引

- [系统架构设计白皮书](docs/architecture.md)：四端全景拓扑、状态机与核心表 ER 模型
- [多智能体协同演化白皮书](docs/multi-agent-system.md)：4 层 13 智能体技术界定、B3/B2/B1 选型依据与 A1-A4 闭环
- [三端 Copilot 规范与能力矩阵](docs/copilot-system.md)：顾客/服务员/店主三端能力矩阵、Action Trace 与语音/服务呼叫闭环
- [产品技术白皮书](docs/whitepaper.md)：业务痛点、模型矩阵与核心安全/财务不变量
- [API 接口速查手册](docs/api.md)：认证、堂食、三端 Copilot、评价演化、财务对账与 WebSocket 协议
- [开发者调试与测试指南](docs/dev-guide.md)：本地启动、三端自动化测试与 CI 门禁说明
- [生产部署与运维手册](docs/deployment.md)：Nginx 反代、热更新与环境变量清单

---

## 许可证

本项目基于 MIT License 开源。
