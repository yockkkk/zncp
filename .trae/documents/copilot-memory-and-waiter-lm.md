# Copilot 长期记忆 + 服务员端 FC 智能体重构 — 实施方案

> 目标 1（BI/店主端）：打通"跨会话长期记忆"，且修复多轮上下文在 UI 层根本不生效的现状。
> 目标 2（服务员端）：把纯正则的服务员 Copilot 全面重构为与 BI 一致的 LLM Function Calling 智能体，能调用真实业务服务。
> 已确认决策：**数据库持久化记忆**（非仅扩内存）；服务员端**全面重构为 FC 智能体**（非正则+LLM 路由）。

## 一、现状分析（Phase 1 探索结论）

### A. BI 店主端 — 记忆现状
- 后端记忆在 [BiAgentOrchestrator.java](file:///c:/Users/29602/Desktop/cany/food-recommend-backend/src/main/java/com/example/foodrecommend/agent/bi/fc/BiAgentOrchestrator.java#L78-L98) `conversations: ConcurrentHashMap<String,Deque>`，仅内存、30 分钟 TTL、单会话窗口 12 条。
- **致命问题**：前端 [OwnerCopilotDrawer.vue](file:///c:/Users/29602/Desktop/cany/food-recommend-frontend/src/components/copilot/OwnerCopilotDrawer.vue#L528-L531) 调用 `sendOwnerCopilotChat({message, storeId})` **从不传 `conversationId`** → 后端每次都新建随机 convId → 即便后端有内存记忆，UI 每轮都是全新会话，多轮上下文实际从未生效。
- 记忆仅进程内存，**服务重启即全部丢失**，无跨天/跨会话能力。

### B. 服务员端智能体 — 现状
- [WaiterCopilotController.java](file:///c:/Users/29602/Desktop/cany/food-recommend-backend/src/main/java/com/example/foodrecommend/controller/WaiterCopilotController.java#L29-L33) → [WaiterCopilotServiceImpl.executeCommand](file:///c:/Users/29602/Desktop/cany/food-recommend-backend/src/main/java/com/example/foodrecommend/service/impl/WaiterCopilotServiceImpl.java#L54-L399)：纯正则 [WaiterCommandParser](file:///c:/Users/29602/Desktop/cany/food-recommend-backend/src/main/java/com/example/foodrecommend/engine/WaiterCommandParser.java) 匹配意图 → `switch` 调用写死的业务方法。**完全无 LLM**：无法理解自然语言、无自主推理、无工具调用。未知/越界一律模板话术。
- 可复用的真实业务服务已存在：`rushOrder`、`auditDishReturn`、`transferTable`（在 [WaiterCopilotService.java](file:///c:/Users/29602/Desktop/cany/food-recommend-backend/src/main/java/com/example/foodrecommend/service/WaiterCopilotService.java)）——重构后作为工具被 LLM 调用。
- 前端 [WaiterCopilotDrawer.vue](file:///c:/Users/29602/Desktop/cany/food-recommend-frontend/src/components/copilot/WaiterCopilotDrawer.vue#L407-L426) 调用 `sendWaiterCopilotCommand({storeId, command, commandText, voiceMode})`，渲染 `reply/intent/executed/actionType/actionData/suggestions`——**该响应契约需保持兼容**，前端改动尽量小。

### C. 可复用基建（BI FC 已建好）
- [DeepSeekChatClient](file:///c:/Users/29602/Desktop/cany/food-recommend-backend/src/main/java/com/example/foodrecommend/agent/bi/fc/DeepSeekChatClient.java)：JSON mode + flash 模型 + 诚实降级（`BiAgentUnavailableException`），可被子类脚本化假客户端继承（用于测试）。
- `AiModelConfig.Bi`（[AiModelConfig.java](file:///c:/Users/29602/Desktop/cany/food-recommend-backend/src/main/java/com/example/foodrecommend/config/AiModelConfig.java#L21-L31)）：apiKey/baseUrl/model(flash)/maxRounds/timeout/enabled，服务端已注入 `DEEPSEEK_API_KEY`。
- 测试规范：`@SpringBootTest + @Sql("classpath:db/schema.sql")` + `@Primary` 替换成脚本化假 LLM（参照 [BiAgentIntegrationTest](file:///c:/Users/29602/Desktop/cany/food-recommend-backend/src/test/java/com/example/foodrecommend/agent/bi/fc/BiAgentIntegrationTest.java)）。

## 二、目标方案总览

```
┌─ 新增层 CopilotMemoryService（DB 持久化长期记忆，双端共用）
│    ├── 短期多轮：按 conversationId 持久化每轮消息（滚动窗口），替代纯内存
│    ├── 长期记忆：按 storeId 蒸馏"记忆摘要"，跨会话注入 system prompt
│    └── 前端补传 conversationId（Owner + Waiter 两处）
│
├─ BI 店主端 Orchestrator：内存记忆 → 接 CopilotMemoryService（DB）
│
└─ 新增 Waiter FC 包：WaiterAgentOrchestrator + WaiterToolCatalog + WaiterAgentContext
     └── executeCommand → 委托同款 FC 主循环，工具=真实业务服务 + 只读查询
```

## 三、数据库设计（新增表，`schema.sql` 追加）

新建文件/表（`@Sql` 测试会自动加载 `schema.sql`，测试零额外改动）：

1. `ai_conversation_message`（短期多轮持久化）
   ```sql
   CREATE TABLE IF NOT EXISTS ai_conversation_message (
     id BIGINT PRIMARY KEY AUTO_INCREMENT,
     conversation_id VARCHAR(64) NOT NULL COMMENT '会话ID',
     agent_type VARCHAR(20) NOT NULL COMMENT 'bi/waiter',
     store_id BIGINT NOT NULL DEFAULT 1,
     role VARCHAR(16) NOT NULL COMMENT 'system/user/assistant/tool',
     content TEXT NOT NULL,
     created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
     INDEX idx_conv_time (conversation_id, agent_type, created_at)
   )
   ```
   - 只持久化非 system 的用户/助手内容；每会话滚动保留最近 N（如 40）条，多余删除（`DELETE ... WHERE conversation_id=? AND agent_type=? AND id NOT IN (SELECT ... 最近N)`）。TTL 放宽到 7 天（不伤内存）。
2. `ai_long_term_memory`（长期记忆摘要，跨会话）
   ```sql
   CREATE TABLE IF NOT EXISTS ai_long_term_memory (
     id BIGINT PRIMARY KEY AUTO_INCREMENT,
     agent_type VARCHAR(20) NOT NULL,
     store_id BIGINT NOT NULL DEFAULT 1,
     memory_key VARCHAR(64) NOT NULL DEFAULT 'default',
     content TEXT NOT NULL COMMENT '蒸馏后长期记忆摘要/NLP',
     updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
     UNIQUE KEY uq_agent_store_key (agent_type, store_id, memory_key)
   )
   ```
   - 存"该店主/门店关心的口径偏好、常问维度、已澄清事实"。供双端 system prompt 注入 `{LONG_TERM_MEMORY}` 块。

实体与 Mapper（MyBatis-Plus，参照现有 `entity/*.java` + `mapper/*Mapper.java` 风格）：
- `entity/AiConversationMessage.java`、`entity/AiLongTermMemory.java`
- `mapper/AiConversationMessageMapper.java`、`mapper/AiLongTermMemoryMapper.java`（继承 `BaseMapper`）
- 扫描：`AiModelConfig` 类已有 `@MapperScan`（`FoodRecommendApplication`，lazy=true），新 Mapper 自动纳入。

## 四、后端改动

### 1. 新增 `CopilotMemoryService`（双端共用）
路径 `service/CopilotMemoryService.java` + `service/impl/CopilotMemoryServiceImpl.java`
接口：
- `List<Map<String,String>> loadMessages(String agentType, String conversationId, int limit)` — 读 DB 最近 N 条用户/助手消息（含 `_ts`，供窗口裁剪）。
- `void saveMessages(String agentType, String conversationId, Long storeId, List<Map<String,String>> messages)` — 只写非 system，滚动裁剪到 ≤N。
- `String loadLongTermMemory(String agentType, Long storeId)` — 读摘要，空则返回空串。
- `void updateLongTermMemory(String agentType, Long storeId, String content)` — upsert 摘要。
- 长期记忆蒸馏策略（决策）：
  - BI 端：每条回复结束后，若消息含明确的偏好/口径/事实类信息，用一次轻量 LLM 调用从本轮全部对话中抽"需长期记住的点"（≤3 条）追加进摘要（摘要封顶 ~600 字，超限截断）。LLM 不可用时不失败、静默跳过（记忆属增强，不阻塞主流程）。
  - Waiter 端：同样轻量蒸馏（如门店出餐节奏、常催桌号等），按实际价值走同一条 pipe。

### 2. 改造 `BiAgentOrchestrator.run/loadHistory/saveHistory`
- 注入 `CopilotMemoryService`。
- `loadHistory(convId)` → 改成 `memoryService.loadMessages("bi", convId, HISTORY_CAP)`（DB）。
- `saveHistory(convId, messages)` → `memoryService.saveMessages("bi", convId, storeId, messages)`。
- 删除内存 `conversations` 字段（不再需要纯内存缓存；若要防抖可保留最近 30 分钟"写缓冲"，但为控制复杂度，直接读写 DB）。
- `messages.add(system)` 拼接时，在 system prompt 尾追加 `\n\n【你记住的关于本店主的长期记忆】\n{memoryService.loadLongTermMemory("bi", storeId)}`（空则省略）。

### 3. 前端补传 conversationId
- `OwnerCopilotDrawer.vue`：`sendOwnerCopilotChat` 请求体加 `conversationId: currentConvId`；收到响应后把 `data.conversationId` 存入一个 `ref`（页面会话内保持）并随后续请求回传；`clearMessages` 时重置为 null（新会话）。这样多轮上下文真正生效。
- （可选加分，先做本项以最小改动达成目标 1 的"多轮"体验。）

### 4. Waiter 端 FC 重构
新增包 `agent/waiter/fc/`：
- `WaiterAgentContext.java`：装配 system prompt（规则 + 店员可见数据字典：store_table/dining_session/waiter_notification_event/dish + 输出协议 `{"thought","tool","arguments"}`），注入 `{LONG_TERM_MEMORY}`。参照 `BiAgentContext`。
- `WaiterToolCatalog.java`：声明工具 schema（名称/描述/参数）。工具集合：
  - 写操作（复用既有方法）：`transfer_table`→`transferTable`、`rush_order`→`rushOrder`、`audit_dish_return`→`auditDishReturn`、`mark_dish_status`→`waiterNotificationService.updateDishStatusByTableAndDish`（原正则分支已具备的能力）。
  - 只读查询：`query_tables`(状态过滤)、`query_table_detail`、`query_pending_orders`、`query_my_performance`。
  - 动作：`reply_directly`（终答/澄清）。
- `WaiterAgentOrchestrator.java`：与 `BiAgentOrchestrator` 同构的主循环（复用 `DeepSeekChatClient` 与 `AiModelConfig.Bi`，`agent_type="waiter"`），经 `CopilotMemoryService` 读写 waiter 会话记忆与长期记忆；工具执行器调用上述真实服务，结果回填直至 `reply_directly`。输出统一映射为 `WaiterCopilotCommandResponse`（保 `reply/intent/executed/actionType/actionData/suggestions` 兼容字段：intent 取工具名/`OUT_OF_SCOPE`，actionData 由工具返回，suggestions 由 LLM 给出的后续建议或默认集合）。
  - `transcribeToResult(LLM 输出, 工具结果)` 组装响应。
- 改造 [WaiterCopilotServiceImpl.executeCommand](file:///c:/Users/29602/Desktop/cany/food-recommend-backend/src/main/java/com/example/foodrecommend/service/impl/WaiterCopilotServiceImpl.java#L54-L55)：
  - 注入 `WaiterAgentOrchestrator`，`executeCommand` 直接委托 `orchestrator.run(request, principal, storeId)`。
  - `WaiterAgentOrchestratorUnavailableException`（复用 `BiAgentUnavailableException` 或同款异常）→ 诚实降级返回：回复"服务员智能体暂不可用（原因…），无法执行操作"、`executed=false`、`actionType=NONE`、不含伪造话术。
  - 删除 `executeCommand` 内旧的巨型正则 `switch`；`WaiterCommandParser` 保留（供 `rushOrder` 的 tableNumber 解析复用），但不再作为意图入口。
- `WaiterCopilotCommandRequest`（[现文件](file:///c:/Users/29602/Desktop/cany/food-recommend-backend/src/main/java/com/example/foodrecommend/dto/copilot/WaiterCopilotCommandRequest.java)）新增 `conversationId` 可空字段；`WaiterCopilotCommandResponse` 新增 `conversationId` 返回（供前端回传）。前端 `WaiterCopilotDrawer.vue` 同步补传 `conversationId`（请求体加字段 + 读取响应回存）。
- 保留并暴露 `WaiterCopilotService` 其余方法（`rushOrder/auditDishReturn/transferTable`）——它们是工具底层，Controller 的 `/rush-order`、`/dish-return-audit`、`/transfer-table` 端点不变。

## 五、配置

- 复用现有 `ai.bi.*` 配置（`AiModelConfig.Bi`），**不新增环境变量**（服务端已注入 `DEEPSEEK_API_KEY`）。
- 若需独立控制 waiter 开关/超时，可在 `AiModelConfig` 增 `Waiter` 嵌套配置（默认启用、复用 flash），但为控制跨度默认直接复用 `bi`。

## 六、测试（新增，与现有规范一致）

- `CopilotMemoryServiceTest`（H2 + 真实 mapper）：会话读写、滚动裁剪、长期摘要 upsert。
- `BiAgentIntegrationTest` 增强：断言从 DB 读到历史（"那牛肉呢"模拟两轮，第二轮消息含第一轮上下文）。
- `WaiterAgentOrchestratorTest` + `WaiterAgentIntegrationTest`：`@Primary` 脚本化假 LLM，覆盖 `transfer_table`、`query_pending_orders`、`reply_directly`、不可用降级。
- 回归：全量后端 `mvn test`（预期仍剩 11 个预存失败，与本任务无关，基线同样红）。

## 七、验证步骤

1. 本地后端：`JAVA_HOME=ms-17.0.17 mvn -B test -f food-recommend-backend/pom.xml`（新增用例全绿）。
2. 前端：`npm run lint && npm run build`（两处 CopilotDrawer 改动无 lint 报错）。
3. 小程序：本任务不改小程序业务，跑 `npm run lint && npm test` 回归。
4. 部署服务器（按既定流程）：打包 → scp → 解包 → 保留 `application.yml`（`ai.bi` 块已在）→ `mvn package -DskipTests` → 备份 jar → 原子替换 → `systemctl restart food-backend`。更新后需 `执行建表 SQL`（新增两张表）：以 `food_user` 在 `food_recommend` 库执行 `schema.sql` 中新增的两段 `CREATE TABLE IF NOT EXISTS`（`IF NOT EXISTS` 幂等安全）；或部署时用一次性 SQL 注入。
5. 线上验证：SSH 到服务器 `curl http://127.0.0.1:8080/...`：
   - BI：三轮连续提问带同一 `conversationId`（第 1 轮"分析今日销量"，第 2 轮"那刚才说的第几名是哪道"），确认第二/三轮能参考第一轮上下文（多轮记忆）。再新起一个会话问已确立的偏好性事实，验证长期记忆注入可见。
   - Waiter：发"把2号桌换到5号桌""查看所有待出餐订单"等，确认 LLM 正确调用真实工具并返回 `WaiterCopilotCommandResponse` 结构；断开 LLM/坏 Key 时返回诚实降级（不伪造"已执行"）。
6. git 提交（`starflowerH <codel323529@163.com>`），精确 `git add` 涉改文件，推送 `xt` 分支。

## 八、假设与决策

- 长期记忆 = DB 持久化 + 前端补传 conversationId（用户已确认选 DB 持久化）。
- 服务员端 = 全量 FC 智能体，响应 DTO 契约向后兼容，前端改动最小化。
- 长期记忆蒸馏用轻量 LLM；LLM 不可用时记忆增强静默降级（不阻塞正确主流程），但**业务工具执行结果/降级报错仍诚实**。
- 服务端建表在部署时执行（幂等 `IF NOT EXISTS`）；测试库由 `@Sql schema.sql` 自动覆盖。
- 不引入 Redis/外部缓存，避免增加部署复杂度（DB 直读足够，量级极小）。