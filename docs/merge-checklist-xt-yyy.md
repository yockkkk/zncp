# xt ← yyy 合并验收清单（防丢核对）

> 两分支并行开发期间，工作区发生过 **3 次"旧副本覆盖新内容"**（`BiToolCatalog.java`、`BiAgentContext.java`、`schema.sql`，
> 均表现为"我的新增被整段删除、无对方新内容"，已从 HEAD 恢复）。
> 所以合并后请**逐项核对**以下标记——缺一项，就说明合并把某一侧的功能弄丢了。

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
- `pages/dining/dining.js` 保留 `getCustomerAuthToken()` 与两处 `header['Authorization'] = 'Bearer ' + token`
- `pages/dining/dining.js` 的 544 行重构（checkout 清栈、桌台缓存清理、安全重绑）——合并冲突时**两边都要保**

## B. 数据库

- 生产库必须存在表 `copilot_pending_action`：
  ```sql
  SHOW TABLES FROM food_recommend LIKE 'copilot%';
  ```
  缺失则执行 `main/resources/db/schema.sql` 中该表的 `CREATE TABLE` 语句。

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
