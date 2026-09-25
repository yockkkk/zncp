---
name: req2test
description: "多代理研发流水线：把需求理解、方案规划、分层实现与多维测试闭环串成一条可复用链路，实现与验证强制分离。Use when 需要端到端完成一个需求（从理解到验证），或需要单独调用某个角色处理局部任务，例如「走一遍 req2test」「用需求分析代理梳理需求」「只跑质量门禁」。"
---

# req2test：需求 → 规划 → 实现 → 验证 闭环团队

## 快速开始

用户侧一句话即可，二选一：

- **全流程**：`/req2test <需求描述>` —— 拉起整条流水线
- **单角色**：直接点名，例如「用 req2test 的需求分析代理梳理这个需求」「只跑质量门禁」

主 Agent 承担 **Orchestrator**：只做路由、跟踪状态、汇总结论，**不亲自写代码**（保住全局监督）。

## 四阶段流水线

| 阶段 | 角色（子代理） | 产出 | 边界 |
|---|---|---|---|
| L1 需求理解 | `requirement-analyst` | 需求规格：功能点、AC、边界与异常清单、假设与待确认项、非目标 | 只读 |
| L2 规划 | `solution-architect` | 技术方案、任务拆解、受影响文件与归属矩阵、接口契约、风险与回退、验证计划 | 只读 |
| L3 实现 | `backend-implementer` / `ui-implementer` | 可运行的最小改动（按归属矩阵并行，文件零重叠） | 可写（限各自目录） |
| L4 验证 | `code-reviewer` / `test-author` / `flow-verifier` → `quality-gate` | 评审结论、测试、业务流证据 → 门禁放行或阻断 | 验证层与实现层分离 |

## 任务状态机

```
Inbox → Assigned → In Progress → Review → Done
                        ↓
                     Failed（合法终态，须附原始输出）
```

流转由 Orchestrator 独占；每次流转留痕：谁、做了什么、为什么。

## 交接协议（五要素，缺一不可）

做了什么 / 产物确切路径 / 如何验证（可复制命令或 AC 编号）/ 已知问题 / 下一步

详见 [references/handoff-protocol.md](references/handoff-protocol.md)。

## 放行门禁

**相对基线无新增失败**即放行，不要求全绿（仓库存在既有失败）。

- 基线快照与命令自动发现规程：[references/verification-discovery.md](references/verification-discovery.md)
- 发现不到验证命令 → **明确报错并列出已探测路径**，禁止静默跳过
- 识别「假成功」：断言被跳过、异常被吞、降级返回伪造数据 → 一律判 Failed

## 硬约束（红线）

1. 禁止伪造或降级返回假数据、假成功
2. 禁止 `git add -A`，只精确添加本次改动文件
3. 禁止提交 `docs/ORIGINAL_REQUEST.md` 与 `.codebuddy/memory/`
4. 禁止部署、重启线上服务或任何线上操作（本闭环仅本地）
5. 禁止改动与本次需求无关的文件

完整章程（角色边界、留痕要求、字段兼容策略）见 [TEAM.md](TEAM.md)。
