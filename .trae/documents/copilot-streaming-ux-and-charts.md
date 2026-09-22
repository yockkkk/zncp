# 三端流式体验修复 + 场景化思考文案 + Markdown 补全 + 图表全面扩展

## Summary

用户反馈三个问题，本计划逐项落地：

1. **「流式一口气输出完」** — 根因不在 SSE 链路（thought 帧确实逐轮实时到达），而在前端打字机的「追赶规则」：`if (buffer.length > MAX_BUFFER) count = buffer.length`（MAX_BUFFER=100）导致整段 narrative 灌入后，下一个 16ms tick 直接全吐。**决策：后端保持整段返回，只修前端打字机为平滑限速逐字输出**（用户已确认）。
2. **「等待时只写正在思考」** — 三端改为**场景化轮播文案**（结合真实 thought 帧的工具名 + 用户提问关键词选择文案池），纯展示性质、不要求真实反映后端（用户已确认）。
3. **「制图太简单」** — 图表**全面扩展**（用户已确认）：新增折线面积图、环形图、南丁格尔玫瑰、横向条形、雷达图、双轴组合图，LLM 按数据规模/场景自动选型，需扩展后端数据协议支持多系列。
4. **顺带修复**：`dining.js:2424` 的 `_copilotAnimState` 漏初始化 `typeIdx/traceIdx` → `NaN` 导致小程序文字永远打不出（真机致命 bug，测试沙箱因无 setInterval 而掩盖）。
5. **Markdown 补全**：小程序 mdParser 缺链接/图片；小程序多处 AI 文本仍以纯文本渲染。

最后：全链路测试 → 上传体验版 → 部署服务器 → 推送 xt。

## Current State Analysis（三路调研确认）

### 流式与打字机
| 端 | 现状 | 问题 |
|---|---|---|
| Web Owner | `createAdaptiveTypewriter` L473-517，`MAX_BUFFER=100` L478，追赶全吐 L485-486；message 帧整段 `typewriter.add(narrative)` L775 | **瞬间全出**（根因） |
| Web Waiter | 同构：`MAX_BUFFER=100` L388、追赶 L395-396、整段 add L640 | 同问题 |
| 小程序 dining | `_playCopilotMessageAnimation` L2411-2492，30ms/2字符 | **L2424 漏 typeIdx/traceIdx → NaN → 文字恒空 + 动画永不结束** |
| 小程序 index | `_playWaiterCopilotAnimation` L641-668，`shown:0` 已初始化 | 参数偏慢（30ms/2字 = 66字/秒） |
| 后端 | `DeepSeekChatClient.chat()` L39-97：stream=false + json_object 整包；`onMessage(finalNarrative)` 整段一次 | 保持不动（用户决策） |

### 思考等待文案
- Web Owner：`thinkingTexts` L438 固定 3 条（正在理解您的问题/正在检索经营数据/正在组织分析结论），1.8s 轮播 L444-449
- Web Waiter：L349 固定 3 条，轮播 L358-360
- 小程序 dining：`dining.wxml` L1105 **静态**「智能体正在思考…」，无轮播
- 小程序 index：`index.wxml` L293 **静态**，无轮播
- 已有真实 thought 帧（含 `toolName`）可用作场景化依据

### Markdown
- Web：`src/utils/markdown.js` marked+DOMPurify，代码块语言角标 L15-21，表格外包 L56-57，**完整**
- 小程序：`utils/mdParser.js` 支持标题/加粗/斜体/行内代码/代码块/列表/表格/引用/分隔线，**缺链接与图片**
- 仍纯文本渲染 AI 文本处：dining/index 的 assistant 兜底 `<text wx:else>{{item.content}}</text>`（dining.wxml L884-885、index.wxml L275-276）；serviceCard（dining.wxml L1023-1052）；actionTrace（L974-990）

### 图表
- 前端 `GenerativeChartWidget.vue`（256行）：类型映射 L46-50（仅 BAR/LINE/PIE），优先用后端 `echartsOption` L57-60，兜底只画柱状 L62-107，高度固定 240px L248-255，ResizeObserver L120-125，导出 PNG/CSV L128-185
- 后端 `render_chart`：`BiToolCatalog.java` L51-53 参数 `type(bar|line|pie)` + `data([{name,value}] 1-50点)`；`BiAgentOrchestrator.renderChart()` L498-568：type 白名单 L502-504、点数 1-50 L506-508、**防编造校验（name 必须出现在 queryTraces）** L520-527、pie 配置 L536-540、bar/line L541-555
- `GenerativeWidgetVO`：`id/type/title/data/echartsOption/exportData`；@Schema 类型枚举滞后（未含 LINE/PIE）
- prompt：`BiAgentContext.java` L122 第 4 条（无按规模选型引导）
- **echarts 6.1.0 已是前端依赖**（package.json L17），无需新增
- 参考项目 aichat **无图表能力**（仅 markdown 表格），图表靠自研扩展
- 数据源：`query_sales_aggregation` 维度 dish/category/day/waiter，limit 默认 10 上限 50（L244-265）→ 天然支撑"多点自动选型"

## Proposed Changes

### 模块 1：打字机平滑化（三端）

**1.1 Web 两抽屉**（`OwnerCopilotDrawer.vue`、`WaiterCopilotDrawer.vue`）
- 修改 `createAdaptiveTypewriter` 的调速规则：删除「>MAX_BUFFER 一次性全吐」，改为**限速封顶**
  ```
  TICK_INTERVAL = 16
  count = Math.min(4, Math.max(1, Math.ceil(buffer.length / 80)))
  ```
  效果：缓冲 80 字→1字/tick，320 字→4字/tick（约 250 字/秒）；**永不一次性全吐**；600 字回答约 2.4 秒平滑打完。参数集中为常量便于微调。
- 同步修改两文件的 `MAX_BUFFER` 常量为上述参数（或删除该常量，改用 `SPEED_DIVISOR=80` + `MAX_CHARS_PER_TICK=4`）
- 保留 `finishTypewriter()` 的 flush 兜底（流结束立即补全，不残留半截）

**1.2 小程序 dining**（`pages/dining/dining.js`）
- **必修**：L2424 恢复为 `{ msgIndex, fullText, typeIdx: 0, traceIdx: 0 }`（并保留 L2422-2423 的说明注释）
- 打字速率调整：`state.typeIdx = Math.min(fullText.length, state.typeIdx + 2)`（L2433）→ 改为 `+ Math.min(4, Math.max(1, Math.ceil((fullText.length - state.typeIdx) / 60)))`，避免长文本 9 秒才打完

**1.3 小程序 index**（`pages/index/index.js`）
- `_playWaiterCopilotAnimation` 的 `pending.shown + COPILOT_TYPE_CHARS_PER_TICK`（L655）→ 改为同样的自适应步长；`COPILOT_TYPE_CHARS_PER_TICK=2` 常量替换为 `SPEED_DIVISOR`/`MAX_CHARS_PER_TICK`

### 模块 2：场景化思考文案（三端）

设计原则（用户明确）：**纯展示，不要求真实反映后端**；文案随场景切换。采用「关键词命中文案池 + 真实 thought 帧工具名覆盖」双层策略。

**2.1 新建 Web 共享工具** `food-recommend-frontend/src/utils/thinkingPhrases.js`
- 导出 `pickThinkingPhrases(question)`：按用户提问关键词返回对应文案池（每条 8~10 句）
  - 含「销量/排行/卖得」→ `['正在统计菜品销量…','正在汇总出餐流水…','正在按份数排序…','正在核对销售额…']`
  - 含「菜品/菜/配方」→ `['正在查看菜品信息…','正在检索菜品档案…','正在核对配料与成本…']`
  - 含「顾客/用户/画像」→ `['正在分析顾客画像…','正在读取消费偏好…','正在汇总口味标签…']`
  - 含「桌/台/清台」→ `['正在查看桌台状态…','正在核对就餐会话…']`
  - 含「订单/出餐/后厨」→ `['正在查询订单进度…','正在核对后厨队列…']`
  - 含「评价/口碑/评分」→ `['正在读取顾客评价…','正在分析口碑趋势…']`
  - 含「建议/优化/改良」→ `['正在分析经营问题…','正在生成改进建议…']`
  - 兜底通用池：`['正在理解您的问题…','正在调用知识库…','正在分析问题…','正在组织回答…','正在整理分析结论…']`
- 导出 `phraseForTool(toolName)`：真实 thought 帧到达时，用工具名映射更精确文案（如 `query_sales_aggregation` → `正在统计销量数据…`、`search_dishes` → `正在检索菜品…`、`render_chart` → `正在绘制图表…`、`navigate` → `正在准备跳转…`、`transfer_table` → `正在执行换桌…`、`query_tables` → `正在查看桌台…`）

**2.2 Web 两抽屉接入**
- `OwnerCopilotDrawer.vue`：`startThinkingRotation`（L438-454）改为接收文案池参数；`sendMessage` 里 `startThinkingRotation()` → `startThinkingRotation(pickThinkingPhrases(query))`；轮播间隔 1.8s 保持
- 收到 thought 帧时（`chunk.type === 'thought'` 分支）：若 `step.toolName` 存在，把当前等待文案**立即切换**为 `phraseForTool(step.toolName)`（真场景化）
- `WaiterCopilotDrawer.vue` 同构接入（服务员语境文案池 + 工具名映射：`transfer_table`/`rush_order`/`mark_dish_status`/`audit_dish_return`/`query_*`）

**2.3 小程序两页面接入**
- `pages/dining/dining.js`：新增 `_startThinkingRotation(question)` / `_stopThinkingRotation()`（setInterval 1.8s 切换 `copilotThinkingText`），在 `sendCopilotMessage` 请求开始时启动、finally 停止；`dining.wxml` L1105 的静态文案改为 `{{copilotThinkingText}}`
- 文案池内联到页面（小程序不便共享 import 也可放 `utils/thinkingPhrases.js` 供两页面 require）→ **决策：新建 `food-recommend-miniprogram/utils/thinkingPhrases.js`，两页面 require**
- `pages/index/index.js` 同构（`index.wxml` L293 改绑定）
- 小程序端在 actionTrace 逐条点亮时，同步切换为 `phraseForTool` 文案（trace step 里有 title/icon，可提取工具语义）

### 模块 3：Markdown 补全（小程序为主）

**3.1 `utils/mdParser.js` 增强**
- 新增**链接**：`[text](url)` → `<a style="color:#2563eb;text-decoration:underline;">text</a>`（**仅渲染文本，不生成可点跳转**——rich-text 内 a 标签在小程序中不可靠，故降级为带色文本 + 保留 URL 文本）
- 新增**图片**：`![alt](url)` → 小程序 rich-text 支持 `<img>`，输出 `<img src="..." style="max-width:100%;border-radius:6px;margin:4px 0;" />`；URL 需白名单校验（仅 http/https，防 javascript: 注入）
- 新增**任务列表** `- [ ]` / `- [x]`（可选，若成本低则加）
- 保持"先转义再解析"的安全前提；新增语法必须在转义后处理（`[` `]` `(` `)` 不涉及转义冲突，`<img` 由转义保证安全）

**3.2 小程序纯文本渲染位置改造**
- `dining.wxml` L884-885、`index.wxml` L275-276：assistant 兜底 `<text wx:else>{{item.content}}</text>` → 改为 `<rich-text wx:else nodes="{{item.contentHtml}}"></rich-text>`（js 侧在推送消息时统一生成 `contentHtml`）
- `serviceCard`（dining.wxml L1023-1052）中的说明文本字段 → 走 mdParser（若字段为固定短文案可保留纯文本；**决策：仅当字段可能含 markdown 时才转，固定文案不改，避免过度改动**）
- `actionTrace` 的 title/desc（L974-990）→ 保持纯文本（结构化短文案，无需 markdown）

### 模块 4：图表全面扩展

**4.1 后端协议扩展**（`BiToolCatalog.java` + `BiAgentOrchestrator.renderChart`）

新增 type 白名单（保持旧三种兼容）：
| type | 用途 | 数据结构 |
|---|---|---|
| `bar`（旧） | 柱状对比 | `data:[{name,value}]` |
| `line`（旧） | 趋势 | `data:[{name,value}]` |
| `pie`（旧） | 占比 | `data:[{name,value}]` |
| `area` | 折线面积（趋势+累计感） | `data:[{name,value}]` |
| `hbar` | 横向条形（排行榜友好） | `data:[{name,value}]` |
| `donut` | 环形图（占比+中心汇总） | `data:[{name,value}]` |
| `rose` | 南丁格尔玫瑰（占比差异放大） | `data:[{name,value}]` |
| `radar` | 雷达图（多维对比） | `indicators:[{name,max}]` + `series:[{name,values:[...]}]` |
| `dual_axis` | 双轴组合（份数+销售额） | `categories:[...]` + `series:[{name,type:'bar'\|'line',data:[...]}]` |

- 参数扩展：新增可选 `categories`、`indicators`、`series`（多系列）；旧 `data` 单系列仍支持
- 点数上限：单系列仍 1-50；多系列总点数上限 200
- **防编造校验扩展**：单系列沿用现有 name 校验（L520-527）；多系列时校验每个 series 的 name 与 categories 均出现在 `queryTraces` 中，否则拒绝
- `echartsOption` 生成：为每种新类型生成完整 option（含渐变色、圆角、标签、legend、tooltip、grid、axisLabel 旋转/省略等），**前端零配置直接渲染**
- **自适应高度**：option 内不再固定，改为前端按数据规模计算高度（见 4.2）
- `GenerativeWidgetVO` 的 @Schema 类型枚举补齐全部新类型

**4.2 前端 `GenerativeChartWidget.vue` 增强**
- 类型映射（L46-50）补齐新类型 label
- **自适应高度**：`chartHeight` 计算属性 —— 基准 240px；数据点 >12 或含多系列 → 320px；雷达/双轴 → 340px；横向条形按条目数 `max(240, 条目数*32)`；上限 480px
- 兜底渲染（L62-107）扩展：无 `echartsOption` 时按 type 分别兜底（bar/hbar/line/area/pie/donut/rose），避免新类型退化成柱状
- 空数据处理：无数据点时渲染空态提示（"暂无可视化数据"）而非空白
- 保留导出 PNG/CSV（CSV 需适配多系列：表头为 categories + 各 series 列）

**4.3 prompt 引导**（`BiAgentContext.java` BASE_PROMPT 第 4 条）
- 补充选型规则：数据点 >8 且为占比 → `pie`/`donut`/`rose`；时间维度趋势 → `line`/`area`；排行榜 → `hbar`；多维对比（如配料）→ `radar`；同时含份数与金额 → `dual_axis`；简单对比 → `bar`
- 强调"数据点必须逐字来自工具返回"（保持防编造红线）

### 模块 5：修复与收尾
- `dining.js` L2424 恢复 typeIdx/traceIdx（含在 1.2）
- 新增回归测试 `pages/dining/dining_typing_animation.test.cjs`（已写好，3 用例，用**受控假定时器**注入 setInterval 真正跑动画路径——这正是现有测试的盲区）；需把它加入 `package.json` 的 test 脚本链
- 检查 `WaiterCopilotDrawer.vue` 是否有与 Owner 一致的 safeMarkdownPrefix（上轮已加，确认存在）

## Assumptions & Decisions

| 决策 | 理由 |
|---|---|
| 后端叙事保持整段，只改前端打字机 | 用户明确选择；零后端风险；视觉上同样逐字 |
| 打字机限速 `count=min(4, max(1, ceil(buffer/80)))` | 永不一次性全吐；600 字约 2.4 秒；参数集中可调 |
| 思考文案「关键词池 + 真实工具名覆盖」双层 | 兼顾"场景化展示"（用户要求）与"真实 thought 帧可用"的既有能力 |
| 思考文案池独立成 utils 文件（Web + 小程序各一份） | 三/四端复用，避免文案散落 |
| 图表新增 6 种类型，后端下发完整 echartsOption | 前端零配置；参考项目无图表能力，需自研 |
| 多系列协议向后兼容（旧 data 单系列仍支持） | 不破坏现有 render_chart 调用与测试 |
| 防编造校验扩展到多系列 | 保持"数据必须来自工具返回"红线 |
| 小程序链接渲染为带色文本（不生成跳转） | rich-text 内 a 标签不可靠，避免假跳转 |
| 不动顾客端后端引擎（规则优先，SSE 收益有限） | 用户选择"只修前端打字机"，顾客端沿用本地打字机 + 场景化文案 |

## 工作流编排（并行子代理）

| 代理 | 范围 | 交付 |
|---|---|---|
| **A（后端图表）** | 模块 4.1 + 4.3 | `BiToolCatalog.java`、`BiAgentOrchestrator.renderChart`、`BiAgentContext.java`、`GenerativeWidgetVO.java` + 单测 |
| **B（Web 前端）** | 模块 1.1 + 2.1 + 2.2 + 4.2 | `OwnerCopilotDrawer.vue`、`WaiterCopilotDrawer.vue`、`thinkingPhrases.js`(新)、`GenerativeChartWidget.vue` |
| **C（小程序）** | 模块 1.2 + 1.3 + 2.3 + 3.1 + 3.2 + 5 | `dining.js/wxml`、`index.js/wxml`、`mdParser.js`、`thinkingPhrases.js`(新)、`package.json`、测试文件 |
| **D（验证）** | 全链路测试 | 由主控执行（不并行，依赖 A/B/C 完成） |

A/B/C 无文件交集，可并行。完成后主控统一跑三端测试 → 部署 → 实测。

## Verification

1. **单测**：后端 `mvn test`（图表新类型 + 防编造扩展用例；旧 860 用例零新增失败）；前端 `npm run lint && npm run build`；小程序 `npm run lint && npm test`（含新增 typing 动画用例）
2. **打字机实测**：本地/线上浏览器观察 narrative **明显逐字平滑输出**（非瞬间全出）；小程序开发者工具观察文字逐字出现（验证 NaN bug 已修）
3. **思考文案实测**：提问不同类型问题（销量/菜品/顾客/桌台），观察等待文案随场景变化；thought 帧到达时文案切换为工具语义
4. **图表实测**：分别触发 bar/line/pie/area/hbar/donut/rose/radar/dual_axis，确认渲染正确、高度自适应、导出正常
5. **Markdown 实测**：小程序验证链接/图片渲染 + 兜底消息走 rich-text
6. **部署**：后端 jar 重建替换重启 + 前端 dist 替换 + 小程序 `npm run upload`（版本号 1.2.6→1.2.7）+ 推送 xt（身份 starflowerH，精确 add）
