# Original User Request

## 2026-09-10T07:04:44Z

微信小程序餐饮推荐系统服务员端业务重构：实现顾客自主选菜并通知服务员的持久化接收与处理工作台（主线功能），重构页面层级与导航结构，将主线功能设为首页核心展示，将服务员手动语音推荐降为兜底辅助功能。

Working directory: c:\Users\lenovo\Desktop\zncp
Integrity mode: development

## Requirements

### R1. 后端顾客点单通知持久化与拉取/处理接口
- 完善顾客点单通知与记录流转：在顾客通过客户端提交推荐菜品点单后，服务端不仅通过 WebSocket 广播，还需提供持久化的服务员端查询接口（如 `GET /api/waiter/orders` 或对应通知查询接口），支持按门店拉取最近未处理及历史点单（包含桌号、会话 ID、菜品清单、份数、单价、总额、提交时间及处理状态）。
- 提供服务员订单状态流转接口（如确认接单、标记上菜/已处理），形成闭环管理。
- 确保服务员在顾客点单之后登录或刷新页面时，依然能够完整查询并展示这些菜品点单通知。

### R2. 微信小程序端服务员点单接收工作台（主线功能，设为首页）
- 在微信小程序端构建专门接收顾客已选菜品通知的独立主页工作台（设为 Tab 1 首页）。
- 工作台展示各桌顾客提交的最新点单卡片列表：明确标示桌号、点单时间、菜品名称、数量、单价与合计金额、当前状态（待备菜/已确认/已完成等）。
- 支持 WebSocket 实时推送监听（收到点单时震动/提示音/即时弹窗或高亮提醒），同时具备下拉刷新或加载最新列表机制，保障离线后上线不漏单。
- 卡片支持点击查看完整详情，并支持一键“确认接单/备菜”操作。

### R3. 页面层级与导航结构重配（突出主线、弱化兜底）
- 小程序 Tab 1（默认首页）重命名并切换为「点单中心」或「工作台」，作为服务员最高频触达的主线功能页面。
- 原有的“服务员手动语音推荐”功能作为兜底策略降级，不再大面积占用首页黄金视觉；提供优雅便捷的次级入口（如点单中心顶部/浮动“代客语音点单”按钮，或作为辅助独立页面/折叠卡片），保持原有 5 Agent 语音识别与推荐功能可用但视觉轻量化。
- 保证 TabBar 导航清晰明了（Tab 1: 点单中心，Tab 2: 我的记录，Tab 3: 个人中心），统一视觉风格。

## Acceptance Criteria

### 后端接口与持久化验收
- [ ] 后端新增或扩充服务员查询点单通知接口，在顾客通过客户端 `/api/customer/session/order/submit` 提交点单后，即使服务员尚未建立 WebSocket 连接，服务员登录后请求接口依然能返回该桌点单明细（桌号、菜品、份数、金额）。
- [ ] 服务员可对点单执行状态更新（如接单/确认），接口返回成功且状态持久化保存。
- [ ] 后端 Maven 测试通过，保证已有测试用例不被破坏且新增接口有测试覆盖。

### 小程序端页面与交互验收
- [ ] 打开服务员小程序时，默认进入 Tab 1「点单中心」首页，能够直观看到当前餐桌顾客提交的点单通知列表。
- [ ] 顾客端（`pages/dining/dining`）在推荐菜单中选择菜品并点击“通知服务员”后，服务员端在线时可实时收到提醒并自动刷新卡片列表；服务员离线重登后首页亦可正常展示该单。
- [ ] 点单卡片清晰呈现：桌号、菜品名称与份数、总金额、状态操作按钮（如“确认接单”）。
- [ ] 原“语音推荐”模块成功从首页全屏退居为兜底辅助入口，点击可正常唤起原有的语音录制与推荐逻辑，功能不缺失且不再霸占首页主要视觉。
- [ ] 小程序整体运行无报错，样式统一规范。

## 2026-09-11T09:32:32Z

# 智味AI 餐饮系统核心架构加固与生产级流转改造（完整方案）

Working directory: `c:\Users\lenovo\Desktop\zncp`
Integrity mode: development

智味AI 餐饮推荐与订单履约系统的核心缺陷修复与生产级加固，全面实施完整方案：包含推荐重排序高可用降级兜底、订单三状态流转与并发乐观锁控制、取消单与库存/营收时机对齐、以及顾客自助扫码单的业绩归属彻底解决。

## Requirements

### R1. 推荐服务高可用兜底与环境启动稳定性 (P0)
- **本地启动与配置适配**：保证后端能够通过环境变量（`DEEPSEEK_API_KEY`, `DASHSCOPE_API_KEY`, `MYSQL_URL`, `QDRANT_HOST`）在本地非 Docker 环境平滑直连 MySQL 与 Qdrant 启动。
- **Agent4 重排序容错降级**：
  - 在 `RecommendServiceImpl` 及相关重排序调用层增加容错捕获。
  - 当 DeepSeek Rerank 模型抛出异常（HTTP 401/429/500、连接超时、限流等）时，平滑降级为基于规则（如按菜品销量/毛利率排序截取 TopN），并附带静态兜底话术（如"为您优选了以下菜品"）。
  - 兜底返回必须完整填充 `RerankResultDTO`，保证下游 `saveRecommendationRecord` 正常生成 `recordId` 与 `recommendedDishIds`，确保顾客端点单与后续流程永不因模型单点故障而中断或弹窗报错。

### R2. 订单三状态流转与并发安全机制 (P1)
- **服务端严格状态机**：
  - 显式定义并强制校验订单状态生命周期：仅允许 `PENDING` → `CONFIRMED` → `SERVED`，以及 `PENDING` / `CONFIRMED` → `CANCELLED`。
  - 拒绝一切逆向流转（如 `SERVED` 回退）与非法状态跳转，非法操作时抛出规范业务异常。
- **并发防抢单与乐观锁**：
  - 针对订单状态流转（特别是接单操作）引入条件更新（如 `UPDATE waiter_notification_event SET status=?, waiter_id=? WHERE id=? AND status='PENDING'`）或版本号机制。
  - 当发生并发接单冲突时，失败方感知并给出明确冲突提示（"该订单已被其他服务员处理，请刷新"），杜绝双人接单重复备菜。
- **状态单一真实源**：
  - 统一以数据库持久化状态列为准，消除列状态与 `payloadJson` 内快照状态的不一致性。
- **CANCELLED 取消单闭环**：
  - 服务端与前端支持取消订单（CANCELLED）操作。
  - 订单取消时必须执行库存回补与营收冲销。
- **实时通信连接弹性**：
  - 优化服务员端 STOMP/WebSocket 通信，增加断网/异常关闭后的重连机制，并在重连成功后触发全量订单列表补偿拉取，防止离线/重连期间漏单。

### R3. 自助单归属与库存/营收时机对齐 (P2)
- **推荐与反馈来源维度标记**：
  - 为推荐记录 (`recommendation_record`) 与反馈 (`recommendation_feedback`) 建立清晰的来源标记（`CUSTOMER_SELF` 顾客扫码自助 vs `WAITER_VOICE` 服务员代客语音推荐）。
- **接单业绩原子性回填**：
  - 顾客自助扫码单在服务员接单确认（CONFIRMED）时，在同一本地事务中原子性将接单人 `waiterId` 回填至对应的 `recommendation_record` 以及该记录下所有的 `recommendation_feedback`。
  - 彻底解决"历史列表中能看到自助单，但业绩报表中贡献 0 元营收"的账实不符问题。
- **库存扣减与营收计入时机后移**：
  - 调整生命周期顺序：顾客提交自助订单时仅做必要校验并通知，不扣减真实库存且不提前计入正式业绩营收；
  - 延迟至服务员确认接单（`CONFIRMED`）时，统一原子执行库存扣减与营收计入；
  - 订单取消（`CANCELLED`）时，若已确认则回滚库存并标记/冲销营收。
- **历史记录与报表支持**：
  - 服务端 `/waiter/history` 与 `/waiter/revenue` 支持包含自助单与语音单的统计口径，去除误导性空态提示。

## Verification Resources

- 现有 Maven 测试工程：`food-recommend-backend/pom.xml` 及 `src/test/java/...`
- 现有测试参考脚本：`tmp/order_e2e.ps1`
- 交付包含：Spring Boot 单元与集成测试用例，以及端到端验证脚本（用于在后端运行时全链路测试降级、防并发抢单、取消回补及业绩归因）。

## Acceptance Criteria

### AC1. 推荐服务高可用降级验证
- [ ] 自动化测试验证：Mock/注入 DeepSeek Rerank 抛出 401 Unauthorized 或网络超时异常时，推荐接口仍正常返回 HTTP 200，推荐菜品为有效的 TopN 规则兜底列表，且 `recordId` 正常持久化。
- [ ] 顾客端在无外部模型可用时仍能顺利获取推荐并完成点单提交。

### AC2. 状态机与并发防抢单验证
- [ ] 单元/集成测试验证状态机：合法的 `PENDING` → `CONFIRMED` → `SERVED` 以及 `CANCELLED` 成功执行；非法跳跃（如 `SERVED` → `PENDING`）被拦截并返回指定错误。
- [ ] 并发验证：模拟两个线程/服务员同时对同一张 `PENDING` 订单调用接单，保证仅有 1 个成功更新，另一个返回已处理冲突错误，数据库中订单状态和接单人无脏写。
- [ ] 取消验证：已确认或待备菜订单取消后，对应菜品库存被精确回补原数值。

### AC3. 自助单归属与库存营收一致性验证
- [ ] 顾客自助扫码下单时，菜品库存不发生变化；服务员接单（CONFIRMED）后，库存发生真实扣减。
- [ ] 服务员接单后，该订单对应的所有 `recommendation_feedback` 记录的 `waiter_id` 均成功更新为接单服务员 ID，且在 `/waiter/revenue` 营收统计中能够准确汇总统计出对应金额，消除账实不符。
- [ ] 取消订单后，若已扣库存则库存被回补，且营收统计不产生虚高。

### AC4. 自动化构建与回归测试验证
- [ ] `food-recommend-backend` 执行 `mvn clean test` 全部通过，无编译失败与测试用例断言失败。
- [ ] 提供可执行的 E2E 验证脚本，能在服务运行状态下一步运行并通过所有关键路径检验。

## 2026-09-12T16:20:25Z

使用完整多智能体团队，全面修复与升级智味AI餐饮系统中的桌台桌码、顾客点餐扫码、推荐记录主线与菜品向量同步四大核心业务闭环。

Working directory: c:\Users\lenovo\Desktop\zncp
Integrity mode: development

## Requirements

### R1. 桌台与桌码管理修复与去演示化
- 排查并彻底解决桌台管理页面（`/owner/tables`）加载报错（如「系统繁忙，请稍后重试」等由于接口路径或服务异常引起的问题）。
- 去除界面所有「演示桌位」、「演示提示」等 Demo 临时文案与占位提示，系统直接预置或自动初始化默认桌台数据（如 A01-A06、V01 等），保持生产级专业运营界面。
- 提供稳定可用的「生成桌码」功能，支持生成携带门店与桌台参数的小程序二维码，支持清晰预览与保存下载。
- 管理员可随时查看桌台实时状态（空闲、就餐中、待清理等），并可直接在线编辑桌号/配置、一键清台重置以及增删桌台。

### R2. 顾客扫码入座点餐闭环
- 顾客通过微信小程序扫描桌码后，小程序能正确读取桌台与门店参数并进入对应桌位的点餐就餐会话。
- 管理端与服务员端能够联动感知桌位状态变更为就餐中，并关联当前就餐会话。

### R3. 推荐记录页面改版以契合自主推荐主线
- 重构推荐记录页面与菜单定位，将系统核心叙事从「服务员代客语音推荐（兜底）」调整为「顾客扫码自主推荐（主线）」。
- 记录列表中明确标注推荐来源（如顾客自主推荐 vs 服务员代客推荐），提供按来源类型、桌号、就餐会话、日期的筛选与检索。
- 详情展示中完整呈现顾客画像分析、推荐菜品、采纳状态，以及对应的桌位信息。

### R4. 菜品向量状态同步与维护
- 排查菜品管理页面中所有菜品向量状态显示为「未生成」的原因（检查向量生成执行、向量库存储、状态字段持久化与前端数据展示）。
- 在菜品管理页提供「批量生成向量」与单菜品「重新生成向量」功能，并具备直观的执行反馈与加载提示。
- 保证菜品新增、修改或批量生成向量后，数据库与前端列表状态准确同步为「已生成」。

## Acceptance Criteria

### 1. 桌台与桌码功能
- [ ] 访问桌台管理页无任何请求报错或弹窗错误提示。
- [ ] 页面已移除全部「演示」字样及 Demo 提示栏，默认显示预设桌台。
- [ ] 点击「生成桌码」能正确弹出包含门店与桌台信息的小程序二维码，且下载功能正常。
- [ ] 管理员可在表格中正常执行编辑桌台、添加桌台、删除桌台及一键清台操作，数据即时更新。

### 2. 扫码与就餐会话
- [ ] 小程序接收桌台二维码参数后，能正确绑定桌位并进入点餐会话。
- [ ] 桌台管理列表中该桌台的状态与当前就餐会话正确联动更新。

### 3. 推荐记录展示
- [ ] 推荐记录列表默认突显顾客扫码自主推荐，并支持根据推荐类型（自主推荐 / 兜底推荐）和桌台进行筛选。
- [ ] 点击记录可查看详细的顾客画像、推荐结果、采纳菜品及对应桌号。

### 4. 菜品向量状态与同步
- [ ] 菜品管理页具备一键「批量生成向量」和单个菜品向量生成能力。
- [ ] 触发生成后，菜品向量状态能正常由「未生成」更新为「已生成」，页面刷新后保持最新状态。
- [ ] 前端构建（`npm run build`）及后端核心测试通过，无语法或编译错误。

## 2026-09-13T14:36:30Z

餐饮系统交互体验完善、多批次就餐总状态智能梯级流转、顾客结账演示与服务员异常清台管理端预警体系重构。

Working directory: c:\Users\lenovo\Desktop\zncp
Integrity mode: development

## Requirements

### R1. 客户端交互按键与组件隔离修复
- **店员通道导航解耦**：点击“店员通道”确保可直接打开登录页面（`/pages/login/login`），支持输入账号密码（如 `waiter` / `admin123`）登录，禁止因检测到已有顾客 Session 而自动重定向回工作台导致 403 权限不足拦截死锁。
- **换桌体验重构**：重构换桌交互，避免在 PC/IDE 环境下直接唤起系统相册/文件选择框；提供包含“手动切换/输入桌号”、“扫码换桌”与“退出清桌”的弹窗菜单。
- **购物车组件绝对隔离**：修复 WXML 条件语法，确保底部悬浮购物车栏仅在【自主选菜】与【AI智能配餐】且购物车数量大于 0 时展示，在【我的桌单】中严禁展示购物车底栏。
- **定时轮询生命周期防护**：对页面实时状态轮询做生命周期安全托管，页面隐藏（`onHide`）和销毁（`onUnload`）时彻底停止并清除定时器，杜绝 `Cannot read property '__subPageFrameEndTime__' of null` 运行时异常。

### R2. 多批次点单整体状态智能聚合与流转
- **智能梯级总状态算法**：
  - 若所有活跃订单均为 `PENDING`：总状态为【已下单 · 待接单】（时间轴高亮步骤 1）；
  - 若存在已接单（`CONFIRMED`）或部分上菜（`SERVED`），且有新增加菜处于待接单：总状态判定为【就餐中 · 制作/加菜中】（时间轴高亮步骤 2），严禁倒退为步骤 1；
  - 若所有批次订单均已上齐（`SERVED`）：总状态判定为【菜品已上齐，请慢用】（时间轴高亮步骤 3）；
  - 若已结账（`PAID`）：总状态判定为【已结账离店】。
- **批次与总状态联动展示**：在【我的桌单】顶部清晰展示当前总状态标签，并在下方批次卡片中如实展示每个批次的独立状态（如“批次 #1 已上菜”、“批次 #2 待接单”）。

### R3. 顾客端就餐结账清桌演示
- 在【我的桌单】提供【结账买单】操作按钮（当总状态为“已上齐”时高亮，也允许随时提前买单）。
- 弹出账单核对与买单演示浮层：展示全桌已点菜品明细清单、总份数、消费总金额，提供模拟支付选项（微信支付、前台现金/扫码）。
- 顾客确认买单后，将该桌台会话标记为 `PAID`，将餐桌状态释放为“空闲”或“待清台”，并友好提示顾客“买单成功，欢迎下次光临”。

### R4. 服务员端餐桌监控与异常清台通知管理端
- 服务员工作台支持查看各桌台就餐状态全景（如：A01 就餐中、A02 待清台、A03 空闲）。
- 提供【异常清台】功能：当顾客未买单离开或桌台占用异常时，服务员可主动发起清台。
- 异常清台交互提供快捷原因选择（如：顾客跑单/漏买单、系统测试/误占用、现场换桌未结等）及补充备注输入。
- 异常清台执行后：
  1. 重置并释放该桌台状态；
  2. 自动向管理端/后台生成一条异常桌台处理记录（记录操作服务员ID、桌号、异常原因、备注、产生时间及关联未结账金额）；
  3. 后台管理/老板端可汇总查看这些异常清台日志，便于核对账目与复盘问题。

## Acceptance Criteria

### 客户端交互与组件
- [ ] 点击“店员通道”能直接进入登录界面并能重新使用服务员账号成功登录。
- [ ] 点击“换桌”弹出友好选择面板，不强制唤起本地文件浏览框。
- [ ] 切换至【我的桌单】时，底栏不再出现购物车或“去下单(0)”浮条。
- [ ] 页面在切换、离开、热重载时控制台无 `__subPageFrameEndTime__` 报错。

### 状态聚合与展示
- [ ] 存在已上菜批次且有新加菜批次时，总状态保持在“就餐中/制作中”，时间轴不会倒退至第一步“已下单”。
- [ ] 当所有批次均服务员上菜后，总状态自动流转为“已上齐”。

### 结账演示与清台通知
- [ ] 顾客端点击结账可完成完整演示流程，桌台会话更新为结账完成。
- [ ] 服务员端能查看桌台状态并执行异常清台，弹出快捷原因选择。
- [ ] 异常清台成功落库并可在管理端接口/记录中查到对应的异常清台事件及明细。

### 自动化验证
- [ ] 后端 Maven 单元与端到端测试全绿通过。

## 2026-09-15T12:10:54Z

重构与严密对齐餐饮系统全链路营收对账逻辑（服务员上菜营业额之和精确等于全店总销售额，总销售额减去异常未支付损失等于实收营业额），并深度打通顾客点单-服务员接单-桌台状态-结账清台（点单占用、结账待清桌通知、清台释放空闲、订单完成）的全生命周期闭环体系。

Working directory: c:\Users\lenovo\Desktop\zncp
Integrity mode: development

## Requirements

### R1. 营收与服务员业绩数据全链路穿透与精确对齐
- **等式一（出餐流水一致性）**：所有服务员个人完成上菜的营业额之和，必须严格等于管理后台数据看板的“总销售额（所有已上菜流水）¥4800.00”。
- **等式二（实收与损耗一致性）**：总销售额（¥4800.00）减去异常跑单/未支付损失（¥177.00），必须严格等于“实收营业额（已结到账）¥4623.00”，且各服务员名下的实收与坏账归属清晰。
- **分页截断与全量汇总修复**：
  - 修复服务员端接口与页面（`GET /api/waiter/orders` 默认 `limit=50`）导致的截断问题（原本只返回前 50 单，已上菜流水被截断为 ¥3427.00）。
  - 服务员端小程序“本店全部订单”与个人业绩统计必须支持全量统计与准确汇总，完整呈现 64 笔历史订单（或从专属聚合统计接口获取权威数字）。
- **多端数据一致性**：管理端数据看板卡片、员工表现列表、小程序端个人中心与点单中心订单流水 100% 吻合。

### R2. 顾客点餐-服务员接单-桌台状态-结账清台全生命周期闭环联动
- **扫码与点单占用**：
  - 顾客扫码并在某桌台提交点单后，该桌台状态实时由 `IDLE (0, 空闲)` 变更为 `OCCUPIED (1, 就餐中)`，并绑定当前就餐会话。
  - 服务员点单中心（小程序与 Web 端）实时接收该桌新订单，清晰展示对应桌号、就餐人数、订单批次及菜品明细。
- **制作出餐与接单履约**：
  - 服务员在点单中心进行“确认接单/备菜”与“完成上菜”。全部菜品完成上菜后，订单状态变为 `SERVED`。
  - 只有在所有菜品均已上齐时，顾客端才允许结账买单。
- **结账、待清桌通知与正常清台释放**：
  - 顾客在线完成结账买单后，桌台状态由 `1 (就餐中)` 自动变更为 `2 (待清理 / DIRTY)`，同时向服务员端推送“待清桌”通知。
  - 服务员点单中心/全景监控支持“一键完成清台”操作。
  - 服务员点击“完成清台”后：
    1. 桌台状态恢复为 `0 (IDLE, 空闲)`，解绑会话，可接待下一批扫码顾客；
    2. 对应订单生命周期流转为 `COMPLETED (已完成)`；
    3. 异常清台流程（逃单/撤单等）继续保持审计与损失记录。

### R3. 自动化对抗校验与系统健壮性
- 编写端到端数据核验脚本与状态机流转测试用例，覆盖全链路数据等式与桌台状态扭转。
- 确保微信小程序、Vue 管理后台与 Spring Boot 后端热更新/重启后协同顺畅，无语法或运行时报错。

## Acceptance Criteria

### 营收与业绩数据核对
- [ ] 服务员小李的出餐营业额 + 服务员阿强的出餐营业额 == 管理端总销售额 ¥4800.00
- [ ] 管理端总销售额 ¥4800.00 - 异常未支付金额 ¥177.00 == 实收营业额 ¥4623.00
- [ ] 小程序服务员端“本店全部订单”列表及顶部卡片展示完整 64 笔历史订单，已上菜营业额精确显示为 ¥4800.00，不再出现 50 单 / ¥3427.00 的分页截断丢失
- [ ] 管理端数据看板员工表现表中，服务员累计营业额展示清晰且与小程序个人中心完全对应

### 桌台与订单全生命周期联动
- [ ] 顾客新扫码点单提交后，桌台管理与监控中对应桌台即刻呈现为“就餐中”（状态 1）
- [ ] 服务员完成所有菜品上菜后，顾客结账成功，桌台即刻流转为“待清理”（状态 2），并向服务员工作台发出待清桌提醒
- [ ] 服务员工作台展示“完成清台”按钮，点击清台后桌台重置为空闲（状态 0），关联订单状态流转为 COMPLETED
- [ ] 桌台流转至空闲后，新顾客扫桌码进入可开启全新就餐会话，不残留上一单脏数据

### 质量与测试
- [ ] 自动化端到端测试用例 100% 通过（无断言失败）
- [ ] 前端与小程序 Lint 0 错误 0 警告
- [ ] 变更代码完整提交并同步至 GitHub 远程仓库

## 2026-09-16T08:12:58Z

重构与彻底闭环餐饮系统“桌台-就餐会话-订单状态”生命周期强一致性体系，杜绝“桌台显示空闲但存在制作中订单”的数据倒挂，严格区分“已上菜（就餐中）”与“已结账（已完成）”，确保扫码点单即占用、结账清台即释放，订单信息与桌台状态层层呼应。

Working directory: c:\Users\lenovo\Desktop\zncp
Integrity mode: development

## Requirements

### R1. 桌台全景与活动订单强一致性联动（点单即占用）
- **状态强关联约束**：
  - 凡是该桌台存在未完结活动订单（`PENDING` 待备菜、`CONFIRMED` 制作中、或尚未结账的 `SERVED` 已上菜）或活跃就餐会话（`ACTIVE`），桌台状态必须严格展示并保持为 `1 (OCCUPIED, 就餐占用)`，绝不允许出现“桌台监控显示空闲（0），下方却在制作该桌订单”的脱节状态。
  - 清理现存历史测试遗留的孤儿活动订单或将会话与桌台状态完全绑定校准。

### R2. 订单全生命周期清晰归宿（区分“就餐中·已上菜”与“已结账·已完成”）
- **状态机精准演进**：
  - `PENDING` (待备菜) -> `CONFIRMED` (制作中) -> `SERVED` (已上菜·就餐中) -> `COMPLETED` (已结账·已完成)。
- **解决“单独已上菜分不清是否结账”的痛点**：
  - 顾客就餐完毕买单结账后，订单状态必须确立流转至 `COMPLETED`（已完成）；
  - 全量校准历史已结账离店的 64 笔出餐订单状态为 `COMPLETED`；
  - 小程序与 Web 管理端订单卡片与状态筛选标签：
    - 处于 `SERVED` 状态的订单标注：`就餐中 · 菜品已上齐`（对应桌台为“就餐中”）；
    - 处于 `COMPLETED` 状态的订单标注：`已完成 · 结账离店`（对应桌台已清台恢复“空闲”）；
    - 彻底消除“桌台已空闲多时，历史订单却依然标记为已上菜分不清走没走”的界面混乱。

### R3. 结账、清桌广播与桌台复位闭环
- **结账与清桌联动**：
  - 顾客在线完成结账后，桌台即刻流转为状态 `2 (DIRTY, 待清理)`，并通过 WebSocket 向服务员端广播清桌提醒；
  - 服务员工作台全景卡片提供高亮【完成清台】操作；
  - 服务员点击“完成清台”后，桌台恢复为 `0 (IDLE, 空闲)` 并解绑会话，关联订单流转为 `COMPLETED`，桌台可接下一桌新客。

### R4. 营收核算等式稳固保持
- 统计已出餐总流水时兼容计算 `SERVED` 与 `COMPLETED` 状态，确保核心财务等式稳如磐石：
  - 总销售额（出餐总流水）严格等于 ¥4,800.00；
  - 阿强上菜流水 ¥2,797.00 + 小李上菜流水 ¥2,003.00 == ¥4,800.00；
  - 总销售额 ¥4,800.00 - 跑单损失 ¥177.00 == 实收营业额 ¥4,623.00。

## Acceptance Criteria

### 桌台与订单状态强一致性
- [ ] 桌台全景监控中，只要某桌台有 PENDING、CONFIRMED 或未结账 SERVED 订单，该桌台必定呈现为“就餐中”，绝无空闲状态倒挂
- [ ] 现存 A02 桌“空闲但有制作中订单”的矛盾彻底消除，桌台状态与活动订单 100% 同步
- [ ] 历史已结账离店订单在订单列表明确显示为“已完成”，不再悬挂“已上菜”混淆视听
- [ ] 仅当顾客当前还在桌就餐且菜已上齐时，订单卡片才显示为“就餐中·已上齐”

### 结账清台闭环流程
- [ ] 顾客在线结账后，桌台自动流转为待清理（状态 2）并推送清桌提醒
- [ ] 服务员点击“完成清台”后，桌台状态复位为空闲（状态 0），关联订单变为已完成（COMPLETED）
- [ ] 空闲桌台可立即接待新顾客扫码点餐，开启全新独立就餐会话

### 财务核算与系统稳定
- [ ] 管理端总销售额（4800）= 阿强（2797）+ 小李（2003）= 实收（4623）+ 异常损失（177）保持 100% 严密对齐
- [ ] 全链路端到端自动化测试用例 100% 通过
- [ ] 前端与小程序 Lint 0 错误 0 警告
- [ ] 变更代码已提交并成功推送至 GitHub 远程 main 主干

## 2026-09-17T07:05:47Z

# Teamwork Project Prompt — Multi-Agent Smart Restaurant OS

> Status: Launched
> Goal: Multi-Agent collaborative intelligence & Copilot across Customer, Waiter, and Owner
> Requested team: Full team (Specialized Multi-Agent Orchestration, Backend, Frontend, and Mini-Program)

Build an end-to-end Multi-Agent Collaborative Restaurant System ("Smart Food OS") featuring closed-loop dish profile evolution from customer reviews, client-side Copilot action assistants across WeChat Mini-program and Waiter workbench, and an executive natural-language analytics Copilot on the Vue3 web management portal.

Working directory: c:/Users/lenovo/Desktop/zncp
Integrity mode: development

## Architecture & Agent Topology

The system orchestrates specialized collaborating agents across two core domains:

1. **Dish Evolution & Knowledge Feedback Agents (Data & Learning Engine)**:
   - **Agent-A1 (Review Ingestion & Noise Filter Agent)**: Audits incoming reviews, filters out spam/gibberish, and strictly separates service/environment complaints from dish culinary feedback.
   - **Agent-A2 (Semantic Tag Normalization Agent)**: Maps free-form review descriptions to canonical multidimensional dish tags (e.g., taste, spice level, crispiness, portion, temperature) with sentiment polarity and confidence scoring.
   - **Agent-A3 (Dish Dynamic Evolution Agent)**: Employs an exponential time-decay half-life algorithm to merge new tags with historical dish profiles, updating vector embeddings (Qdrant) and relational profiles in MySQL.
   - **Agent-A4 (Merchant Advisory & Anomaly Agent)**: Identifies significant drift (e.g., negative tag surges) and generates actionable chef improvement recommendations for the owner.

2. **Cross-Terminal Conversational Action Agents (Interaction & Execution Engine)**:
   - **Agent-B1 (Mini-Program Customer Copilot)**: Interacts via a floating drawer UI. Implements intent extraction, multi-turn clarification, and structured Action Card generation for dish/cart mutations (e.g., "减5份五花肉") executed safely through global reactive state.
   - **Agent-B2 (Waiter Workbench Copilot)**: Handles high-paced service commands (batch table status check, dish rush notification, table transfer, abnormal clear approval).
   - **Agent-B3 (Owner Web BI Copilot)**: Employs a semantic tool registry (avoiding risky raw SQL) to aggregate multi-day sales and review evolution metrics, generating analytical narratives and deep-linking to corresponding views with pre-filtered state.

---

## Requirements

### R1. Multi-Agent Review Digest & Dynamic Dish Tag Evolution Closed-Loop
- **Ingestion & De-noising**: Capture post-dining reviews upon order completion/checkout. Filter irrelevant noise and classify feedback into dish-specific vs. service-specific signals.
- **Normalized Tag Extraction**: Extract structured tags using a standardized restaurant ontology. Associate tags with specific dish IDs with polarity (+1/-1) and confidence ratings.
- **Time-Decayed Dynamic Evolution**: Implement a dynamic tag weight calculation formula where recent reviews hold higher weights than older ones, preventing stale feedback from permanently skewing dish profiles. Synchronize updated tag profiles to Qdrant vector memory and MySQL dish entities.
- **Merchant Insights**: Surface emerging and decaying tags on the owner dashboard, highlighting dish recipe/preparation improvement recommendations.

### R2. Customer Mini-Program Floating AI Copilot & Safe Action Dispatch
- **Floating UI Drawer**: Mount a non-intrusive floating assistant avatar/widget (inspired by Cloud Assistant Kiki) accessible from dining and ordering views.
- **Intent Disambiguation & Dialogue Flow**: Parse customer requests with conversational fallback for out-of-scope requests or ambiguous queries (e.g., clarifying dish specifications or serving size).
- **Two-Phase Action Card Protocol**:
  - *Cart Phase*: Parse operations like "减5份五花肉" -> produce an interactive Action Preview Card displaying current count, target delta, and new count -> update local/global cart reactive state upon confirmation or explicit voice confirmation.
  - *Submitted Order Phase Guard*: If items have already been sent to the kitchen (`PENDING`, `CONFIRMED`, `SERVED`), intercept direct deletion and convert to a formal "Dish Return / Cancellation Request" dispatched to the waiter workbench.
- **Visual Feedback**: Auto-scroll and highlight the target dish row upon successful agent action.

### R3. Waiter Workbench Copilot & Multi-Agent Dispatch
- **Voice / Text Quick Action**: Provide waiter-facing quick assistance for table-level operations (e.g., "查看所有待清台桌位", "催一下3号桌所有未上菜品").
- **Coordinated Notification**: Broadcast table status shifts (dirty table, abnormal cancellation, urgent call) between waiter devices and backend notification event bus.

### R4. Owner Web Executive Copilot & Cross-Module Operational BI
- **Embedded Web Copilot Drawer**: Implement a collapsible assistant drawer on the Vue 3 dashboard showing agent thought progression, tool invocations, and synthesized findings.
- **Semantic Tool Calling**: Bind natural language questions (e.g., "帮我统计这两天的销量高菜品和哪些菜品新增了哪些评论") to verified query tools with date bounds, preventing raw Text-to-SQL syntax or security vulnerabilities.
- **Generative UI & Cross-Page Routing**: Present answers using formatted metric cards/charts alongside deep-link action triggers that navigate the owner dashboard to relevant tabs (e.g., Table Panorama, Menu Performance, Dish Evolution) with contextual filters pre-applied.

---

## Technical Feasibility & Fallback Specifications

1. **Mini-Program Sandbox Isolation Fallback**:
   - Direct DOM/UI tree simulation is strictly prohibited by WeChat Mini-Program architecture.
   - *Resolution*: Agents MUST emit structured JSON Action Payloads (`{ action: 'CART_UPDATE', dishId: 102, delta: -5, requireConfirm: true }`). The mini-program host controller processes payloads through its reactive Store, updating the UI declaratively.
2. **Financial & Order State Consistency Guard**:
   - Order mutations triggered by AI must strictly adhere to the established "Table - Session - Order" invariants (Gross sales calculations, abnormal loss records, `dining_session` consistency).
3. **Review Cold Start & Spam Protection**:
   - If an item has fewer than 3 reviews, display an "Accumulating Feedback" status rather than generating skewed tags.
   - Batch process review evolution asynchronously (event-driven via Spring Async/EventListener) to prevent blocking checkout response latency.

---

## Acceptance Criteria

### Tag Evolution & Closed-Loop
- [ ] Submitting reviews creates structured review logs, triggers the multi-agent evolution pipeline, and extracts normalized tags.
- [ ] Tags display dynamic weights calculated with time decay (recent reviews weighted higher).
- [ ] Updated tags are visible on the owner dish management screen and can be filtered by positive/negative polarity.
- [ ] System generates actionable anomaly warnings when negative tags exceed predefined thresholds.

### Mini-Program Customer Copilot
- [ ] Floating AI icon can be toggled without breaking native mini-program page navigation or layout.
- [ ] Requesting "我要减5份五花肉" parses the cart, renders an Action Preview Card, and correctly modifies the cart quantity upon confirmation.
- [ ] Unrecognized or out-of-boundary requests trigger clarifying questions or polite decline responses.
- [ ] Attempting to delete items from an already submitted order redirects to a waiter-approved refund/cancellation flow.

### Waiter & Owner Copilots
- [ ] Waiter Copilot executes table queries and batch operation shortcuts accurately.
- [ ] Owner Web Copilot answers multi-dimensional queries (sales + new tags/reviews) with validated data and provides functional deep-links that switch views and apply query filters.
- [ ] All existing financial invariants (`Gross Sales = 4800.00`, `Net Revenue = 4623.00` in initial seed baseline) and table lifecycle unit tests pass without regression.

## 2026-09-18T02:17:54Z

# Teamwork Project Prompt — Smart Restaurant OS: Full-Link End-to-End Overhaul & Systemic Cohesion

> Status: Launched
> Goal: Craft prompt → get user approval → delegate to teamwork_preview
> Requested team: Full team (Specialized Multi-Agent Orchestration, Backend Engine, Mini-Program Reactive Sync, and Waiter Workbench)

Comprehensively review and fix the broken end-to-end execution links across the Smart Restaurant OS. Eliminate false conversational claims by AI assistants where text promises action but cart/order state is never mutated. Fix table-session-order state desynchronization (e.g., Table 3 showing dining without orders or session), implement bidirectional self-healing state invariants, and ensure real-time consistency across customer, waiter, and merchant touchpoints.

Working directory: c:/Users/lenovo/Desktop/zncp
Integrity mode: development

---

## Technical Findings & Invariant Decisions (Aligned with User)

1. **Intelligent Copilot Cart Protocol (Zero False Claims)**:
   - **Pre-check Invariant**: AI must never state "已为您减少/添加..." unless the dish is validated. If the dish is not in the unsubmitted cart or kitchen orders, return a clear, polite clarification ("您当前暂未点选【XX】，请确认菜品名称~") and provide alternative chips.
   - **Addition Flow**: When adding a dish (e.g. "加2份米饭", "来一份宫保鸡丁"), locate the dish in `availableDishes`, automatically add/update it in the mini-program reactive cart (`this.data.cart`), recalculate totals, and trigger high-visibility toast + item highlight.
   - **Reduction / Deletion Flow**:
     - *Unsubmitted cart item*: Generate an interactive `ACTION_CARD` displaying current quantity, reduction delta, and new quantity, requiring customer one-tap confirmation before modifying the cart.
     - *Submitted kitchen order item* (`PENDING`, `CONFIRMED`, `SERVED`): Trigger the two-phase security guard, generating a `DISH_RETURN_REQUEST` card that dispatches an approval event to the waiter workbench.
   - **LLM Engine Alignment**: In `AgentB1CustomerCopilotEngine.tryLlmAnalyze`, parse `candidateDish`, `delta`, and `targetQty` into structured payload instead of returning naked text without action data.

2. **Bidirectional Table-Session-Order Invariant & Ghost State Self-Healing**:
   - In `TableServiceImpl.enforceTableActiveConsistency`:
     - *Forward check*: Table is idle (0) but has active orders/session -> heal to dining (1).
     - *Reverse check (Ghost Elimination)*: Table is marked as dining (1), but its `currentSessionId` is null or does not exist in `dining_session` (or is not `ACTIVE`), AND it has no active (`PENDING`/`CONFIRMED`/`SERVED`) kitchen orders -> automatically self-heal the table to idle (0) and nullify `current_session_id`.
   - Reconcile database table `store_table` to eliminate lingering phantom session IDs (e.g. Table A03's orphan session ID `sess_d053e420ef494da293cb9223510b5e56`).

3. **System-wide Cohesion & Waiter Workbench Synchronization**:
   - Ensure the Waiter monitoring board (`餐桌就餐全景监控`) and Order list (`待接单 / 待备菜 / 就餐中`) are 100% synchronized with database state.
   - When a table is genuinely occupied without orders (customer scanned QR but hasn't finalized cart), display "已入座·选菜中 (0单)".

---

## Requirements

### R1. True Copilot Action Card Protocol & Real Cart/Order Mutation
- In `AgentB1CustomerCopilotEngine`, validate dish existence against `availableDishes` and cart/order records. Disallow false confirmation when the dish does not exist.
- In `tryLlmAnalyze`, properly construct `CopilotActionCardDTO` and action payloads (`action: 'CART_UPDATE' | 'CART_ADD' | 'DISH_RETURN_REQUEST'`).
- In `food-recommend-miniprogram/pages/dining/dining.js`, implement immediate reactive cart mutation for dish additions, and render the interactive Action Preview Card for dish reductions/cancellations with confirmed execution handlers.

### R2. Bidirectional Table-Session-Order State Reconciliation & Self-Healing
- Enhance `TableServiceImpl` with reverse consistency checks to automatically detect and heal ghost dining tables lacking active sessions and active orders.
- Correct the database status of Table A03 and ensure clean state transitions across all 7 store tables.

### R3. Comprehensive Automated Verification & Zero Regression
- Verify all Copilot scenarios (dish addition, reduction, out-of-scope rejection, and submitted order return guard) via automated unit and integration tests.
- Verify that all 347 existing backend tests, 23 miniprogram tests, and frontend build remain 100% green.

---

## Acceptance Criteria

### Copilot Real Execution & Integrity
- [ ] Saying "帮我减5份五花肉" when 五花肉 is not in the cart/order triggers a clarifying notice ("当前未点此菜品") with suggestion chips; no false reduction claim is made.
- [ ] Saying "加2份米饭" (or other menu dish) automatically mutates the mini-program cart, updates total quantity and bill amount immediately, and shows visual feedback.
- [ ] Saying "减1份兰州拉面" for an item in the cart renders an Action Preview Card; clicking "确认修改" reduces quantity and updates the cart total.
- [ ] Attempting to reduce an item already submitted to the kitchen generates a `DISH_RETURN_REQUEST` card requiring waiter approval.

### Table & Order State Invariants
- [ ] Table A03 (and any table without active session/orders) is automatically reconciled to idle (0), completely eliminating ghost dining states.
- [ ] Waiter monitoring panorama and order lists reflect consistent table counts and order statuses.
- [ ] Completing normal/abnormal clear cleanly archives sessions and orders without leaving dangling states.

### Regression Free
- [ ] Backend test suite (`mvn test`) runs with 0 failures and 0 errors.
- [ ] Miniprogram test suite (`npm test`) runs with 0 failures.
- [ ] Frontend lint (`npm run lint`) passes with 0 warnings.

## 2026-09-18T12:05:41Z

微信小程序顾客点餐端全链路体验与入座流优化：支持未扫码进入时交互式选择预设10个桌台、彻底修复换桌服务参数丢失缺陷、接入微信快捷身份并直接选择就餐人数（取消手机号与昵称强制输入绑定要求），打通自主选菜、AI智能配餐与AI管家端到端可用。

Working directory: c:\Users\29602\Desktop\cany
Integrity mode: development

## Requirements

### R1. 未扫码入座交互与预设桌台兜底 (Fallback Table Picker)
当顾客未通过扫码进入（页面参数缺失 `storeId` 或 `tableId`）且本地缓存无就餐桌台时，禁止直接 toast 报错并中断返回导致黑屏/空页面。应提供友好的桌台选择交互组件或弹窗，预设 10 个桌台（如 A01~A06、V01~V04，默认门店 `storeId=1`），用户点击选择任意可用桌台后，自动绑定桌台并拉取该桌就餐会话（`sessionId`）与全量分类菜品菜单。

### R2. 换桌服务参数丢失排查与修复 (Table Switch Fix)
排查并修复换桌时参数丢失的根本原因：
1. **扫码换桌容错**：处理 `wx.scanCode` 返回结果既可能是 `path` 相对路径、也可能是完整 URL 字符串（`result`）或带 `scene` 小程序码的情况，统一健壮解析出目标 `storeId` 与 `tableId`，防止参数被截断或变为空。
2. **手动切桌保留上下文**：手动输入桌号时，必须继承并持久化正确的 `storeId`，清除旧桌 `sessionId` 与旧订单的同时，立即重新触发 `bindTable()` 生成新就餐会话，并无缝拉取新桌数据更新缓存 `active_dining_session`。

### R3. 微信静默/快捷登录与轻量就餐人数选择 (WeChat Auth & Diners Flow)
1. 顾客端打开小程序时，通过 `wx.login` 自动换取微信 OpenID（若未配置或离线降级为开发身份），无需繁琐引导。
2. **解除强留资阻断**：彻底取消进入点餐前强制输入真实姓名和 11 位手机号的硬性弹窗（`isCustomerProfileComplete` 强校验阻断），不得将手机号与昵称作为进入点餐或浏览菜单的前提条件。
3. **直接选择就餐人数**：顾客入座后，直接通过轻量卡片或弹窗快速选择就餐人数（预设：1人、2人、3-4人、5人以上），选定后保存到就餐偏好，随后立即呈现自主选菜与 AI 推荐。

### R4. 端到端功能闭环与 AI 管家可用性 (Full End-to-End Coherence)
1. 解决目前因未绑定桌台导致自主选菜列表为空的问题，确保分类栏与菜品卡片完整展示。
2. 解决 AI 悬浮管家（Customer Copilot）由于 `sessionId` 缺失而向后端请求失败（报错“sessionId: sessionId 不能为空”）的问题，确保对话与操作卡片（加减菜、催单）全流程打通。
3. 确保 AI 智能配餐页面的语音与偏好输入可以正常向后端提交并获得智能排序推荐结果。

## Acceptance Criteria

### 1. 入座与选桌能力 (Table Binding)
- [ ] 模拟器或真机未带任何 URL 参数打开 `pages/dining/dining`，界面自动弹出或提供 10 个预设桌台供用户选择。
- [ ] 用户点击某张桌台（如 A01）后，顶部正确显示桌号 `#A01`，成功从后端获取 `sessionId`，自主选菜列表立即展示分类与 154 道菜品。

### 2. 换桌服务稳定性 (Table Switching)
- [ ] 点击“换桌/重扫”选择手动切桌到新桌（如 A02），`tableId`、`tableNumber` 与 `sessionId` 均正确更新，不出现 `storeId` 丢失为 0 或空的情况。
- [ ] 扫码换桌时兼容普通 URL 与小程序码格式，换桌成功后本地缓存与就餐状态保持同步。

### 3. 用户身份与就餐流 (Customer Identity & Flow)
- [ ] 新用户进入时无需强制填写姓名与手机号即可顺畅浏览菜单与加购。
- [ ] 进入页面提供直观的人数选择器，选择人数后自动记录为就餐画像参数。

### 4. AI 功能与全链路端到端 (AI & Copilot)
- [ ] 打开 AI 悬浮管家发送消息（如“加2份米饭”或打招呼），后端正常返回结构化回复或操作卡片，不再出现 `sessionId 不能为空` 错误。
- [ ] 运行小程序自动化单元测试与集成测试（`npm test`），全部通过且无语法与逻辑回归。

## 2026-09-18T17:32:32Z

为智味AI系统更新微信小程序凭据，全面升级三端 Copilot 界面至现代卡片式抽屉视觉规范（参考微信图样），并构建顾客端 Copilot 指令“执行过程可视化联动 + 自主加菜下单”端到端完整闭环，同步更新技术文档并提交推送至远程仓库。

Working directory: c:\Users\lenovo\Desktop\zncp
Integrity mode: development

## Requirements

### R1. 微信 AppID 与 Secret 全局更新
- 将后端配置（`food-recommend-backend/src/main/resources/application.yml`）中的微信凭据更新为：
  - `wx.appid`: `wxccfa9c28c40e97e7`
  - `wx.secret`: `8a2e3bbbefeb418ee39815f3381fb696`
- 确保小程序端（`food-recommend-miniprogram/project.config.json`）的 `appid` 保持一致为 `wxccfa9c28c40e97e7`。
- 确保后端认证服务（如 `CustomerAuthServiceImpl`、`UserServiceImpl`）及开发模式兼容性正常。

### R2. 三端 Copilot 界面现代化升级（参考视觉规范）
参考用户提供的移动端现代 AI 助手交互界面（圆角抽屉、顶部手柄与设置、结构化信息卡片、底部快捷胶囊芯片与语音/多功能输入栏，参考图路径 `C:\Users\lenovo\Pictures\微信图片_20260918214716_10785_48.jpg`）：
- **顾客端小程序（Dining / Customer Copilot）**：
  - 打造精致的半屏/自适应浮层抽屉，包含顶部抓手条（Drag Handle）、标题与设置区；
  - 升级消息气泡与交互卡片，支持图文列表、标签属性展示；
  - 引入底部快捷指令胶囊条（Quick Chips，如“招牌推荐”、“查后厨进度”、“呼叫服务员”、“帮我倒水”等）；
  - 升级输入框样式，集成功能拓展与精致视觉反馈。
- **服务员端与店主端（Web）**：
  - 在 `food-recommend-frontend` 中适配升级服务员与店主 Copilot 抽屉/弹窗的卡片视觉、状态芯片及快捷指令区域，保持产品矩阵的一致性。

### R3. 顾客端“对话即操作”具身执行过程可视化与下单闭环
针对顾客发出的具体操作指令（例如：“帮我加两份五花肉”、“点两份五花肉并下单”）：
- **过程可视化（Action Trace）**：AI 助手不仅回复文本，还在对话界面中动态展示执行步骤（例如：`🔍 定位菜品: 精品五花肉` -> `🛒 加入购物车: 数量 x2` -> `🧾 自动提交点单`）；
- **界面与购物车联动**：驱动前台页面动作，高亮目标菜品项、播放飞入购物车动画并实时刷新购物车角标与金额；
- **自主落单与反馈闭环**：对于明确的加菜下单指令，无缝衔接至点单提交接口，完成后呈现下单成功的就餐批次状态卡片（带友好撤销/催单引导），达成完整无感闭环。

### R4. 技术与架构文档同步更新
- 同步更新 docs/copilot-system.md 与 docs/dev-guide.md；
- 记录最新的凭据配置规范、三端 Copilot UI 设计系统、Action Trace 联动机制及点单闭环交互流程。

### R5. 自动化验证与代码推送
- 运行测试用例（小程序单元测试与后端集成测试），验证新流程无回归。
- 完成所有更改后，以标准语义化 Commit 规范提交全部修改，并安全推送到远程 GitHub 仓库 (`origin/main`)。

## Verification Resources

- 小程序端现有测试套件：`food-recommend-miniprogram/pages/dining/dining.test.cjs`、`dining.adversarial.test.cjs`、`dining_r3_r4_stress.test.cjs`
- 后端现有单元/集成测试：`Milestone1ChallengerEmpiricalTest.java`、`CustomerDiningServiceImplTest.java` 等
- 业务设计规范与架构图：`docs/copilot-system.md`
- 视觉参考图：`C:\Users\lenovo\Pictures\微信图片_20260918214716_10785_48.jpg`

## Acceptance Criteria

### 配置与认证
- [ ] 后端 `application.yml` 与小程序配置中的 AppID (`wxccfa9c28c40e97e7`) 与 Secret 已正确生效。
- [ ] 认证相关测试与本地服务无凭据异常。

### 界面与交互体验
- [ ] 顾客端 Copilot 抽屉具备参考图的圆角卡片化风格、快捷胶囊建议条与精致输入栏。
- [ ] Web 端服务员与店主 Copilot 面板视觉协调升级。

### 具身执行与闭环流程
- [ ] 发出“加菜”或“加菜并下单”指令时，用户能直接在界面看到清晰的执行中动态过程。
- [ ] 页面联动正确定位菜品并更新购物车数据。
- [ ] 自动下单执行成功，生成新批次点单记录并展示反馈卡片。

### 交付与工程完整性
- [ ] 相关技术文档与架构图已同步更新。
- [ ] 单元测试与语法检查无错误。
- [ ] 代码已通过 `git commit` 并推送到 GitHub 远程仓库 (`origin/main`)。

## 2026-09-19T03:29:19Z

全量切换为参考图（图二）纯净白与浅灰质感现代卡片视觉规范并移除冗余拍照入口；彻底打通“帮我倒水/呼叫服务员”等服务诉求由后端持久化呼叫、WebSocket 实时推送服务员端到端侧可操作服务卡片（Service Card）的真实业务闭环；全面实装三端（小程序、服务员 Web、店主 Web）真实语音交互能力，确保所有 AI 助手回复均由真实数据与业务动作承载。

Working directory: c:\Users\lenovo\Desktop\zncp
Integrity mode: development

## Requirements

### R1. 界面视觉 1:1 对标参考图二（纯净白/浅灰质感卡片）并清理冗余入口
- **全量切换浅色现代卡片视觉体系**：
  - 彻底淘汰上一版的暗黑深色系样式，全面重构为图二所示的**纯净白/浅灰现代圆角卡片抽屉**；
  - 采用纯白 `#ffffff` 独立信息卡片容器、柔和弥散阴影、浅灰底衬 `#f8fafc`、顶部极简浅灰拉动手柄与清新绿色圆形助手头像；
  - 聊天气泡、Action Trace 步骤指示器、推荐卡片与底部操作栏全部重构为清爽高对比度的浅色现代质感；
- **移除无用伪功能**：
  - 坚决移除底部输入栏无实际落地业务场景的“相机/拍照识别”图标与按钮，输入栏纯粹聚焦于文字输入与真实语音交互。

### R2. “帮我倒水/加水/呼叫服务员”真链路闭环与具身服务卡片（Service Card）
杜绝大模型口头空泛答应，必须由真实系统事件与交互卡片承载：
- **后端服务事件落库与实时广播**：
  - 顾客提出“帮我倒水/加水/拿纸巾/拿筷子/呼叫服务员/打包”时，后端 `CustomerCopilotServiceImpl` 真正向 `waiter_notification_event` 表写入 `WAITER_CALL` 呼叫事件；
  - 触发服务员工作台实时 WebSocket 弹窗与声音/红点提醒，服务员端能真实看到“【A01桌】顾客需要倒水”；
- **Action Trace 步骤追踪**：
  - 下发结构化执行步骤序列，如：`[ "🔍 识别需求: 倒水服务", "🔔 呼叫服务员: 已向值班服务员广播待办", "📍 桌面定位: A01号桌（等待服务员前往）" ]`；
- **可操作具身服务卡片（Service Action Card）**：
  - 会话中渲染服务确认卡片，展示当前桌号（A01桌）、呼叫项目（🚰 倒水服务）、状态（“服务员已接单前往”）、自助提示（“茶水自助区位于调料台右侧，可免费自取”）、以及【取消呼叫】操作按钮，点击取消可联动撤回服务呼叫。

### R3. 三端真实语音交流能力全量实装（Voice Interaction Across 3 Ends）
- **微信小程序端**：
  - 接入微信原生录音管理器（`wx.getRecorderManager`），在输入框右侧话筒集成完整的录音交互（按住说话/点击录音、波形动效、录音计时与状态感知）；
  - 录音完成后自动转换为文字填入输入框或直接向 Copilot 发起交互，顾客可全程无障碍通过语音点餐、加菜、倒水与下单；
- **Web 服务员端（Waiter Copilot）**：
  - 抽屉输入栏集成现代浏览器原生 Web Speech API（`webkitSpeechRecognition` / `SpeechRecognition`），服务员点击话筒说话自动无缝转写为“查看待清台桌位”、“催一下3号桌”，一键秒级执行；
- **Web 店主端（Owner Copilot）**：
  - 同样集成 Web Speech 语音识别引擎，店主可通过语音问答查营收、看菜品排行与经营预警。

### R4. 全栈自动化测试与架构文档同步
- 新增/更新后端呼叫事件与语音测试用例，运行小程序与前端全套测试确保 100% 绿灯；
- 同步更新系统架构文档 `docs/copilot-system.md` 与 `docs/dev-guide.md`；
- 规范执行 Git commit 并安全推送到 GitHub 远程仓库 (`origin/main`)。

## Acceptance Criteria

### 视觉与界面
- [x] 小程序 Copilot 抽屉完全切换为图二的清爽浅色纯白卡片设计，与图二视觉质感 1:1 契合。
- [x] 底部输入栏已完全移除假拍照图标，布局简洁精致。

### 服务呼叫真实闭环
- [x] 顾客发送“帮我倒水”，不再只是文字敷衍，而是下发 Action Trace 与真实呼叫服务卡片。
- [x] 后端真实写入服务员通知 Outbox，并在服务员端产生呼叫待办与提醒。
- [x] 服务卡片展示正确的桌号、服务项目、自助说明及【取消呼叫】按钮。

### 三端语音能力
- [x] 小程序端点击/按住麦克风可真实录音，松手后自动识别为文字并执行指令。
- [x] Web 服务员端与店主端点击麦克风可唤起浏览器语音识别并自动输入文本。

### 交付与工程
- [x] 后端 Maven 测试、小程序 Jest 自动化测试及前端 Lint/Build 全部绿灯。
- [x] 提交代码并安全推送至远程 GitHub 仓库。

## 2026-09-19T16:06:07Z

重构微信小程序与 Web 端的登录身份分流机制，实行顾客点餐前强制绑定餐桌与就餐人数的订单溯源闭环，补齐客户端历史消费记录与细粒度菜品评价体系，并全链路打通评价驱动菜品标签自进化与管理端/老板端菜品质量看板。

Working directory: c:\Users\lenovo\Desktop\zncp
Integrity mode: development

## Requirements

### R1. 登录体系重构与角色权限严格分流
- **顾客端分流**：小程序端微信一键登录（`wx.login` / `auth.wxLogin()`）一律归类为“顾客（CUSTOMER）”，登录成功后直接路由至点餐就餐页面（`pages/dining/dining`），彻底杜绝误跳转至服务员或管理端工作台。
- **员工/服务员端分流**：服务员与店内员工必须使用管理员在后台分派的特定工号/账号及密码登录（支持小程序的“员工专用登录”入口及 Web 端服务员工作台），禁止普通微信用户混登为服务员。
- **权限安全防护**：后端接口校验顾客身份与员工身份，顾客 Token 无法越权访问服务员工作台与管理端数据。

### R2. 点餐前置“桌号绑定 + 就餐人数”强校验与溯源追踪
- **开台前置校验**：顾客微信登录后，在进入点餐页时若未携带有效桌号与人数参数（例如非扫桌码直接进入），页面必须主动弹出/呈现优雅的“绑定餐桌并确认就餐人数”开台卡片/弹窗，必须选定有效餐桌（如 A01）并设定就餐人数（1-10人）完成开台，方可解锁菜品浏览、加菜及 AI 智能配餐。
- **落单溯源闭环**：未绑定桌台与就餐人数时，强拦截加入购物车与点单提交；每笔落单及批次数据结构必须严格完整持久化 `storeId`、`tableId`、`tableNumber`、`partySize`、`sessionId` 及顾客 `openid`，使管理员对任意异常订单均能 100% 溯源至具体桌号、就餐人数与就餐批次。

### R3. 顾客端消费记录（历史订单）与订单明细
- **页面入口与列表**：小程序点餐页顶部/菜单栏提供清晰的“消费记录 / 我的账单”入口，进入独立的消费记录页面（`pages/order-history/order-history` 或就餐页专属消费记录抽屉/面板）。
- **订单批次展示**：清晰列出顾客在该店消费过的历史就餐订单列表，包含就餐桌号、就餐时间、就餐人数、消费总额、支付/就餐状态（制作中、已上齐、已结账）及所点菜品明细清单。
- **评价入口指引**：对已完成就餐/结账的订单批次，显化呈现【评价本次就餐】快捷按钮；若已评价，则展示【查看我的评价】。

### R4. 顾客就餐评价闭环与菜品标签自进化联动
- **细粒度评价界面**：顾客点击评价进入评价界面，支持：
  1. 总体就餐与服务评分（1-5星）；
  2. 针对本次所点的各个具体菜品进行星级评分、快捷口味/分量/温度标签（如“份量十足”、“香浓可口”、“偏咸”、“太淡”、“新鲜度高”等）及文字反馈。
- **数据持久化落库**：评价数据提交后，后端由评价服务真实写入 `dish_review` 与 `dish_review_tag` 表，关联订单批次、桌号、openid 及具体菜品 ID。
- **标签自进化算法联动**：真实触发后端动态进化算法（`AgentA3DynamicEvolution` / `DishEvolutionEngine`），根据顾客打分与标签正负极性，实时/动态更新对应菜品的关联标签权重、极性及置信度，实现算法引擎从顾客真实就餐反馈中的自进化。

### R5. 管理端“用户管理与消费溯源看板”及老板端“菜品质量口碑看板”
- **管理端用户管理与消费溯源**：在 `food-recommend-frontend` 管理端（`/admin/`）新增/完善【用户管理】页面：
  - 展示用户列表（OpenID、手机号/昵称、首次到店时间、累计消费频次、累计消费金额）；
  - 点击用户可展开查看该用户的所有历史消费订单记录，支持按桌号、异常订单号、就餐时间进行双向溯源追查。
- **老板端菜品质量看板**：在老板端系统（Owner Dashboard / Web）新增/补齐【菜品质量与口碑洞察】看板：
  - 实时聚合展示全店及各菜品的近期好评率、平均星级、差评预警（如近7天差评集中的菜品）；
  - 直观呈现菜品自进化标签的变动趋势（如因好评自动强化的优势标签、因负评被降权或新触发的口感预警标签），让老板一目了然掌握菜品真实质量。

### R6. 全栈自动化验证、文档同步与代码推仓
- 编写/更新后端测试用例（覆盖登录分流、桌号人数强制开台校验、订单溯源持久化、评价提交与标签自进化算法联动）、小程序端测试用例及前端 Web 测试。
- 同步更新系统架构与接口文档（`docs/copilot-system.md`、`docs/dev-guide.md`）。
- 全栈代码以语义化规范执行 Git commit 并安全推送到远程 GitHub 仓库（`origin/main`）。

## Acceptance Criteria

### 身份认证与权限分流
- [ ] 小程序微信一键登录严格将用户定位为顾客，登录成功后直接进入点餐就餐界面，杜绝跳转服务员工作台。
- [ ] 服务员账号登录必须通过特定账号密码验证，且服务员与顾客权限严格隔离。

### 餐桌绑定与溯源完整性
- [ ] 顾客未绑定桌台或未确认就餐人数前，点餐/加菜/配餐按钮被受控拦截，并弹出选桌开台卡片。
- [ ] 提交点单时，数据库记录完整绑定桌号、就餐人数、sessionId 与 openid，后端溯源接口可精准查出。

### 历史消费记录与评价系统
- [ ] 小程序具备明显的消费记录入口，能清晰查看顾客历史订单详情与菜品明细。
- [ ] 已完成订单可发起就餐评价，提交菜品评分与口味标签，数据真实持久化至 `dish_review`。

### 标签自进化与管理/老板端看板
- [ ] 提交的评价能够触发 `DishEvolutionEngine` / `AgentA3DynamicEvolution` 运算，并在 `dish_tag` 权重上产生可观测的自进化演变。
- [ ] 管理端能够按用户查看完整的消费订单与溯源信息；老板端具备专门的菜品质量洞察与口碑看板。

### 工程规范与回归验证
- [ ] 后端 Maven 测试全部绿灯通过（0 failure, 0 error）。
- [ ] 小程序与前端代码静态检查无错误（0 lint warning/error），构建成功。
- [ ] 文档同步更新，全部修改已提交并推送到 GitHub 远程仓库 `origin/main`。


