# xt ← yyy 合并验收清单（防丢核对）

> 两分支并行开发期间，工作区发生过 **3 次"旧副本覆盖新内容"**（`BiToolCatalog.java`、`BiAgentContext.java`、`schema.sql`，
> 均表现为"我的新增被整段删除、无对方新内容"，已从 HEAD 恢复）。
> 所以合并后请**逐项核对**以下标记——缺一项，就说明合并把某一侧的功能弄丢了。

## ⭐ 最新合并状态（2026-09-22 更新）

- **xt 的第一批（Excel 导入 + 审批框架 + 8 写工具）已被合入 yyy**：见 yyy 提交 `340890e`
  「merge: integrate remote xt updates into yyy (SSE streaming, Excel dish import, action approval, and UI optimizations)」
- **当前分叉**（以 `f6fef91` 为新 merge-base）：
  - **xt 独有 4 个提交**：`2fe1dd4`（财务+权限类）、`4b1d362`（桌台运营+品质）、`c755c35`（并行改动同步）、`e5703bf`（本清单）
  - **yyy 独有 5 个提交**：`65e4a22`（异常清台责任血缘 + 还款闭环 + 桌台状态一致性）、`340890e`（合并 xt 第一批）、`4cc99af`、`9ab2f8b`、`ebf9dc4`
- **SSE 流式已在双方**：`f8c13d0`~`3ad7a27`（SSE 流式输出/打字机/三端流式体验）在 xt 历史中，已随 `f6fef91` 进入 yyy；`CopilotStreamController`、前端 `markdown.js` 均在。
- **剩余待双向合并的就是上面这 4 + 5 个提交**；预计真冲突仍只有 `package.json`。

## ⚠️ `65e4a22`（yyy）与第二批工具的关系

yyy 的 `65e4a22` 给异常清台加了**责任血缘与还款闭环**（`repayAbnormalClear`、`RepayAbnormalClearRequest`、`TableServiceImpl +218 行`），
**与 xt 第二批的 `abnormal_clear_table` 工具兼容**——工具调用的是 `tableService.abnormalClearTable(tableId, request)`，该方法签名未变，yyy 侧只是增强了内部血缘与还款能力。
合并后建议追加一个 `repay_abnormal_clear` 工具（还款属财务类·HIGH），把这条闭环也暴露给智能体。

## A. 必须存在的后端文件与标记

### 1. 写操作审批框架 + 17 个写工具（xt 侧，勿丢）

**文件必须存在**：
- `entity/CopilotPendingAction.java`
- `mapper/CopilotPendingActionMapper.java`
- `service/CopilotActionService.java`
- `service/impl/CopilotActionServiceImpl.java`
- `agent/bi/fc/DishImportParser.java`（+ 同名 Test）

**`BiToolCatalog.java` 必须包含全部 32 个 `new ToolDef`**（核对：`grep -c "new ToolDef" BiToolCatalog.java` → 32），
其中这 17 个是写/运营工具，逐个 grep 确认：

```
create_dish  update_dish  delete_dish  batch_update_dish_status
create_table  update_table  delete_table  reset_table
abnormal_clear_table
create_staff  update_staff  update_staff_status  reset_staff_password  delete_staff
clean_table  init_default_tables  resolve_dish_anomaly
```

**`BiAgentContext.java` 的 System Prompt 必须包含规则 10-12**：
- 10「写操作必须走审批，严禁声称已完成」
- 11「Excel 批量导入菜品……点 📎 上传」
- 12「高危操作提醒」且含 `abnormal_clear_table`、`delete_staff`、`reset_staff_password` 字样

**`schema.sql`（main 与 test 两份）都必须含 `copilot_pending_action` 表**。

**`CopilotActionServiceImpl.java` 必须注入 4 个依赖**：`DishService`、`TableService`、`UserService`、`DishEvolutionQueryService`，
且 `SUPPORTED_TYPES` 共 **17 项**。

**密码安全（不可回退）**：`RESET_STAFF_PASSWORD` 执行成功后必须把 `payloadJson` 置空（单测 `dispatchResetStaffPasswordAndWipePayload` 守护）。

### 2. yyy 侧的功能（同样勿丢）

- `security/SecurityConfig.java` 含 **"双层防御"** 注释（顾客语音 401 修复，防 iOS/代理丢 Header）
- `service/CopilotMemoryService.java` + `impl/CopilotMemoryServiceImpl.java`（Copilot 会话/长期记忆）
- `agent/waiter/fc/*`（WaiterAgentOrchestrator / WaiterToolCatalog 等，服务员端 LLM FC 智能体）
- **SSE 流式**（⚠️ 两侧都有，需确认合并后仍完整）：
  - 后端：`controller/CopilotStreamController.java`、`BiAgentOrchestrator.StreamListener` 接口、`CopilotStreamListenerTest`
  - 前端：`utils/markdown.js`、`OwnerCopilotDrawer.vue` 的 SSE 分支（`chunk.type` 处理、打字机、`revealedSteps`）
  - 修复链：`f8c13d0`（SSE 流式输出）→ `4a6fe84`（ASYNC 派发流收尾）→ `f913dbf`（字面星号闪烁）→ `9f4cee8`（三端流式体验）→ `3ad7a27`（打字机被掐断）
- **异常清台责任血缘 + 还款闭环**（`65e4a22`）：
  - `TableServiceImpl` 的 +218 行（血缘、桌台状态一致性、还款）
  - `RepayAbnormalClearRequest` DTO、`TableController.repayAbnormalClear`、`CustomerDiningController.repaySession`
  - `AbnormalTableClearLog` 新增字段（生产库需 `ALTER TABLE`，见 B 节）
- `pages/dining/dining.js` 保留 `getCustomerAuthToken()` 与两处 `header['Authorization'] = 'Bearer ' + token`
- `pages/dining/dining.js` 的 544 行重构（checkout 清栈、桌台缓存清理、安全重绑）——合并冲突时**两边都要保**

## B. 数据库

1. 生产库必须存在表 `copilot_pending_action`：
   ```sql
   SHOW TABLES FROM food_recommend LIKE 'copilot%';
   ```
   缺失则执行 `main/resources/db/schema.sql` 中该表的 `CREATE TABLE` 语句。

2. **`abnormal_table_clear_log` 需要 5 个补缴字段**（yyy 的 `65e4a22` 还款闭环，缺了会运行时报错）：
   ```sql
   ALTER TABLE food_recommend.abnormal_table_clear_log
     ADD COLUMN repay_status  VARCHAR(20)  DEFAULT 'UNPAID' COMMENT '补缴状态: UNPAID/REPAID',
     ADD COLUMN repay_time    DATETIME     DEFAULT NULL    COMMENT '补缴到账时间',
     ADD COLUMN repay_channel VARCHAR(50)  DEFAULT NULL    COMMENT '补缴渠道: WECHAT_ONLINE/OFFLINE_COUNTER',
     ADD COLUMN repay_operator VARCHAR(100) DEFAULT NULL   COMMENT '补缴核销人',
     ADD COLUMN repay_amount  DECIMAL(10,2) DEFAULT NULL   COMMENT '补缴到账金额';
   ```
   （先 `SHOW COLUMNS FROM food_recommend.abnormal_table_clear_log LIKE 'repay_%';` 确认是否已加）

## C. 唯一预期的真冲突

`food-recommend-miniprogram/package.json` 的 `test` 脚本——两侧各加了测试，**取并集**；
`version` 取较大者（xt 为 1.2.6 起）。

`dining.js` / `index.js` 已用 `git merge-tree` 预演，**应能自动合并**；若真冲突，保留两侧语义（xt 侧：SSE/抽屉/亮色主题；yyy 侧：checkout 清栈/缓存清理/重绑定）。

## D. 合并后回归基线

```bash
# 后端（JAVA_HOME=C:\Users\29602\.jdks\ms-17.0.17）
mvn -B clean test -f food-recommend-backend/pom.xml
# 期望：916+ 用例 / 10 失败 / 0 错误（10 个失败全部为 empirical/* 与 AiRerank/CustomerM1 既有对抗用例）

# 前端
cd food-recommend-frontend && npm run lint && npm run build   # 全绿

# 小程序
cd food-recommend-miniprogram && npm run lint && npm test && npm run upload
```

## E. 部署后冒烟

1. `curl http://127.0.0.1:8080/actuator/health` → `{"status":"UP"}`
2. 生产库 `SHOW TABLES LIKE 'copilot%'` → `copilot_pending_action`
3. 管理端对话框：📎 上传 `菜品导入测试.xlsx` → 预览「共 10 行，可导入 4 行，错误 6 行」→ 确认导入 → 菜品管理出现 4 道【测试】菜
4. 对话让 AI「帮我把宫保鸡丁下架」→ 出现 **HIGH 风险确认卡片** → 确认后菜品管理中状态变为下架
