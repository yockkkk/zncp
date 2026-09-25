# req2test 团队章程

> 对齐既有编排范式 `agent-team-orchestration`（角色分工、任务状态机、五要素交接、交叉评审、Orchestrator 不亲自执行），并按「需求 → 规划 → 分层实现 → 多维验证」裁剪为四阶段流水线。

## 1. 角色总表

| # | 角色 | 层 | agentMode | 读写边界 | 核心职责 | 禁止事项 |
|---|---|---|---|---|---|---|
| 0 | 主 Agent（Orchestrator） | L0 | — | 只路由与跟踪 | 派单、维护状态机、汇总门禁结论、对外汇报 | 不亲自实现、不代写测试、不替验证层签字 |
| 1 | `requirement-analyst` | L1 | agentic | 只读 | 模糊需求 → 可验收规格（功能点 / AC / 边界与异常 / 假设 / 非目标） | 不写代码、不做技术选型 |
| 2 | `solution-architect` | L2 | agentic | 只读 | 方案、任务拆解、文件归属矩阵、接口契约、风险与回退、验证计划 | 不写代码、不签发放行 |
| 3 | `backend-implementer` | L3 | agentic | 可写（限服务端目录） | 按归属领单、最小改动、附自测与复现命令 | 不碰界面层文件、不擅自扩大领单范围 |
| 4 | `ui-implementer` | L3 | agentic | 可写（限界面层目录） | Web 与客户端实现，遵守既有格式化与 lint 门禁 | 不碰服务端文件 |
| 5 | `code-reviewer` | L4 | agentic | 只读 | 规格一致性、越界改动、安全与可维护性、语义级影响面分析 | 不改代码，只出结论 |
| 6 | `test-author` | L4 | agentic | 仅写测试 | 以红 → 绿补单元与集成测试，覆盖真实行为 | 不改业务逻辑、不放宽既有断言 |
| 7 | `flow-verifier` | L4 | agentic | 可写测试 | 独立复现端到端用户旅程，按四 Tier 覆盖 | 不得把实现者自测当作唯一证据 |
| 8 | `quality-gate` | L4 | agentic | 只读 + 可跑命令 | 命令发现、全量回归、基线对比、假成功判定、放行或阻断 | 不修代码；发现不到命令必须报错，不得跳过 |

**分层铁律**：实现者与验证者必须是不同角色；同一代理不得既写业务代码又签发放行结论。

## 2. 任务状态机

```
Inbox → Assigned → In Progress → Review → Done
                        ↓
                     Failed（合法终态）
```

- 流转由 Orchestrator 独占，不依赖代理自报状态
- 每次流转留注释：谁、做了什么、为什么
- Failed 必须附**原始命令输出片段**与复现步骤；报告中不得出现密钥、令牌、口令

## 3. 留痕要求（可观测性）

每个代理在四个节点留痕：**开始 / 阻塞 / 交接 / 完成**。静默即视为卡住，Orchestrator 主动探询。

## 4. 交接协议（五要素）

1. **做了什么**：变更摘要
2. **产物确切路径**：逐条列出（仓库相对路径）
3. **如何验证**：可复制命令，或对应 AC 编号
4. **已知问题**：未完成项、风险、不确定性
5. **下一步**：接收方需执行的明确动作

反例：「做完了，看文件。」 正例：「在 `<路径>` 完成 X；运行 `<命令>` 验证；已知 Y 未覆盖；下一步请 Z。」

模板见 [references/handoff-protocol.md](references/handoff-protocol.md)。

## 5. 并行与文件归属

- L3 实现层可按模块并行派发，**归属矩阵由 `solution-architect` 在方案中显式给出**
- 并行者之间**文件零重叠**；同一文件同一时间只允许一个写入者
- 与其他智能体共存：实现者只允许精确 `git add <自己的文件>`，禁止 `git add -A`
- 分层控制在四层以内，规避嵌套上限（5 层）与会话派生上限（200 次）

## 6. 放行门禁（Definition of Done）

同时满足才可判 Done：

1. 需求规格中的 AC 全部有对应证据（测试、评审或业务流复现）
2. 全量回归**相对基线无新增失败**（不要求全绿）
3. 新增 / 变更逻辑有对应测试，且断言的是真实行为
4. 无「假成功」：无被跳过的断言、无被吞掉的异常、无降级伪造数据
5. 改动范围与方案一致，无越界改动
6. 每条结论都附可复现命令与原始输出片段

任一条不满足 → 打回对应角色并附原始输出，回到状态机 `Assigned`。

## 7. 硬约束（红线）

1. **禁止伪造**：不得返回假数据、假成功、伪造通过；「假成功」比报错更危险
2. **禁止批量添加**：只精确 `git add` 本次改动文件
3. **禁止提交**：`docs/ORIGINAL_REQUEST.md`、`.codebuddy/memory/`
4. **禁止线上操作**：不部署、不重启任何线上服务（本闭环仅本地）
5. **禁止绕过门禁**：不得通过改 lint 配置、加忽略、放宽断言来「变绿」
6. **禁止越界**：不改与本次需求无关的文件

## 8. 字段兼容策略

- 子代理 frontmatter 以 IDE 侧字段集为主干：`name`、`description`、`model`、`tools`、`agentMode`、`enabled`、`enabledAutoRun`
- 命令行专有字段（`permissionMode`、`effort`、`maxTurns`、`background`、`memory`）**仅在确认生效时使用**，避免未知字段导致整份配置失效
- `skills` 字段用于给验证层预载技能（`code-reviewer` → `lsp-code-analysis`、`test-author` → `tdd`、`flow-verifier` → `agent-browser`）；因该字段可能被忽略，**各代理正文内同时写明了「动手前先加载并遵循该技能」**，形成双保险
- 只读角色可开 `enabledAutoRun: true`（免确认）；可写角色默认保留确认，控制爆炸半径
- 需要手动接管某角色时，把该文件的 `agentMode` 改为 `manual` 即可，无需另建文件
- 新增子代理文件需**下次启动会话才加载**，改动后用 `git status` 与 Agent 列表核对是否生效

## 9. 引用

- 验证命令自动发现与基线对比：[references/verification-discovery.md](references/verification-discovery.md)
- 交接与报告模板：[references/handoff-protocol.md](references/handoff-protocol.md)
- 项目测试方法论（四 Tier）：`docs/testing/TEST_INFRA.md`
