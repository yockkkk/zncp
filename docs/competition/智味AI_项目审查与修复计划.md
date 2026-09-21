# 智味AI · 餐饮多智能体系统 — 整体审查与修复计划

> 审查日期：2026-09-21
> 审查对象：`C:\Users\lenovo\Desktop\zncp`（Spring Boot 3.2.5 后端 · 微信原生小程序 · Vue3 商家端）
> 代码规模：后端 260 个业务 Java 文件 + 80 个测试类；前端（Vue）与小程序首方测试文件为 0
> 审查方式：子代理并行编排（6 维度）→ 主会话逐条核验 → 汇总

---

## 0. 方法论与置信度声明（务必先读）

本次采用「子代理编排工作流」：按 **安全鉴权 / 订单就餐生命周期 / 推荐向量链路 / 并发通知限流 / AI Copilot 引擎 / 前端小程序** 六个维度并行派发只读审查子代理。

**重要如实说明**：六个子代理在深入阅读阶段**全部因账户 `HTTP 402 预算池配额耗尽` 提前终止**（非代码问题，重试会撞同一限制）。它们在中断前回传了若干**在途线索**（未完成的判断）。因此本报告改由主会话独立完成，处理原则如下：

- **【已核验 · High】**：我亲自读取源码、追踪逻辑链后确认的问题，均标注精确 `文件:行号`。
- **【线索 · Medium】**：来自已终止子代理的在途判断或我未逐行复核的推断，**需二次确认后再动手**，已明确标注。
- 凡我核验后发现**并非问题**的（含子代理误判、常见误报点），单列于 §7「已核验为设计得当」以正视听，避免你在这些点上浪费工时。

> 受预算中断影响，**AI 推荐链路 与 前端小程序** 两个维度的覆盖度低于后端安全/并发维度，其结论更多为线索，已在对应章节标注「覆盖偏浅、建议补审」。

---

## 1. 执行摘要（TL;DR）

整体评价：**系统功能完成度高、业务闭环设计完整（开台溯源、菜品状态机、评价驱动标签自进化、Copilot 工具链路都真实落地），后端工程规范（80 个测试类、密钥已正确 gitignore、库存扣减 SQL 原子化）**。核心风险**不在功能，而在「顾客侧身份与鉴权模型」和「多实例部署下的并发/内存假设」**——当前是「单机 Demo 安全」，一旦公网化或水平扩容就会暴露越权与一致性问题。

### 问题分布

| 严重度 | 数量 | 代表问题 |
|:---:|:---:|---|
| **P0** | 0 | （未发现会立即造成数据丢失/远程接管的缺陷） |
| **P1** | 6 | 顾客接口全裸奔+身份自证、会话成员校验可绕过、WebSocket 无鉴权、限流可绕过、模板弱密钥无启动校验、评价异步进化早于事务提交 |
| **P2** | 6 | 订单/菜品状态存 JSON blob 的并发丢更新、两处无界内存 Map、无关系型订单表、菜品状态机无流转校验、前端/小程序无首方测试、跨实例锁失效 |
| **P3** | 5 | OrderStatus 注释与实现不符、`mapper-locations` 死配置、`setSql` 拼接、催单死代码、库存回补无上限 |

### 最该先做的 5 件事（按性价比排序）

1. **【SEC-1/2】给顾客接口引入可验证身份**：`/api/customer/**` 目前 `permitAll` 且身份是请求体里自报的 `openid`。至少签发一个绑定 openid 的短时 JWT，并把 `assertSessionMember` 改为**无条件强制**（见 SEC-2 的绕过）。
2. **【SEC-3】给 WebSocket `/ws` 加握手鉴权**：现在任何人可订阅 `/topic/store/{storeId}/waiters` 偷看任意门店实时订单。加 `ChannelInterceptor` 校验 CONNECT 帧的 token 并做门店隔离。
3. **【CON-1】评价→标签进化改用 `@TransactionalEventListener(AFTER_COMMIT)`**：消除「读到未提交数据 / 回滚后仍进化」的竞态。
4. **【SEC-5】限流改造 + 启动期强制校验密钥**：openid 可伪造导致日限流形同虚设；模板默认 `change-me-*` 密钥无强制覆盖，部署疏漏即以公开密钥签发 JWT。
5. **【CON-2/3】清理两处无界内存 Map 并明确单/多实例策略**：会话锁与限流计数 Map 永不回收，长期运行内存缓增；进程内锁在多实例下失效。

---

## 2. 严重度图例

| 级别 | 含义 | 处理时限建议 |
|:---:|---|---|
| **P0** | 数据丢失 / 可被利用接管 / 主流程崩溃 | 立即 |
| **P1** | 常见路径行为错误、鉴权可绕过、重大逻辑缺陷 | 本迭代内 |
| **P2** | 边界/一致性/可维护性风险，特定条件（如多实例）下放大 | 近两迭代 |
| **P3** | 清理项、文档与实现不一致、坏味道 | 排期优化 |

---

## 3. 安全与鉴权（越权主线）— 最高优先级

> 一条主线贯穿：**顾客身份是"请求里自报的 openid 字符串"，且顾客接口整体放行**。多处 guard 又是"参数缺失就跳过"。三者叠加，构成可绕过的水平越权面。

### SEC-1 · 顾客接口整体 `permitAll` + 身份自证，无可验证令牌 【P1｜已核验】
- **位置**：`security/SecurityConfig.java:38`（`.requestMatchers("/api/customer/**", ...).permitAll()`）；`controller/CustomerAuthController.java:22-23`（`wx-login` 仅返回 `openid`）；`controller/CustomerCopilotController.java:27-31`（`chat` 无任何鉴权注解）。
- **问题（逻辑链）**：`/api/customer/**` 全量放行，顾客登录只用 `wx.login` 的 code 换回 `openid` 并**直接返回给客户端**；此后所有顾客接口靠请求体里携带的 `openid` 识别"你是谁"。openid 并非机密（用户知道自己的、日志/前端可见），且**没有服务端令牌把某次会话与某个 openid 绑定**。攻击者可用任意 openid 直接构造请求。
- **影响**：顾客侧一切"按 openid 取数据/下单/退菜/评价"的接口都可被冒充他人身份调用（水平越权、伪造下单/退菜、读他人消费记录）。代码本身已为服务员/老板端实现基于角色的 `hasAnyRole` 隔离、并为顾客端设了 `assertSessionMember` 成员校验——说明"按身份隔离"是明确的设计目标，只是顾客链路未真正强制。
- **修复**：`wx-login` 成功后签发**绑定 openid 的短时 JWT**（复用已有 `JwtTokenProvider`），顾客接口改为 `authenticated()` 并从令牌而非请求体取 openid；`openid` 不再由客户端自报。过渡期至少对敏感写接口（下单/退菜/评价）强制令牌。

### SEC-2 · 会话成员校验 `assertSessionMember` 可通过"省略 openid"绕过 【P1｜已核验】
- **位置**：`service/impl/CustomerCopilotServiceImpl.java:56-59`。
  ```java
  if (request.getSessionId() != null && !request.getSessionId().trim().isEmpty()) {
      if (request.getOpenid() != null && !request.getOpenid().trim().isEmpty()) {
          assertSessionMember(request.getSessionId(), request.getOpenid().trim()); // 仅在 openid 非空时才校验
      }
      DiningSession session = diningSessionMapper.selectById(request.getSessionId()); // 继续加载他人会话
      ...
  }
  ```
- **问题（逻辑链）**：成员校验被包在"openid 非空"的条件里。只要**带上有效 `sessionId`、故意不传 `openid`**，`assertSessionMember` 被完全跳过，代码照常加载该会话、回填 `storeId/tableId`，并在后续 `listOrdersBySessionId` 中**列出该桌活跃订单**、驱动 Copilot 行动卡片。
- **影响**：已知/枚举到 sessionId 即可读取他桌订单、代他人发起 Copilot 操作。代码中特意实现了 `assertSessionMember` 本身即表明"跨桌隔离"是设计目标，但此条件分支把它架空了。
- **修复**：将成员校验改为**无条件前置**：只要提供了 sessionId 就必须提供并校验 openid（缺失即 401/403），且 openid 应来自令牌（见 SEC-1）而非请求体。
- **同类线索【Medium｜待确认】**：终止的安全子代理称 `getSessionStatus` / `getOrderReviewDetail` 也存在"参数缺失即跳过 guard"（`CustomerDiningServiceImpl` 约 :588 一带）。建议以同一原则统一复核所有 `assertSessionMember` 调用点（`CustomerDiningServiceImpl.java:329/401/588/721`）。

### SEC-3 · WebSocket `/ws` 完全无鉴权，可跨门店订阅实时订单 【P1｜已核验】
- **位置**：`security/SecurityConfig.java:39`（`/ws/**`,`/ws` permitAll）；`config/WebSocketConfig.java:20-23`（`addEndpoint("/ws").setAllowedOriginPatterns("*")`，**无任何 `ChannelInterceptor` / 握手鉴权**，也未重写 `configureClientInboundChannel`）。
- **问题（逻辑链）**：STOMP 端点放行 + 允许任意 Origin + 不校验 CONNECT 帧。前端虽在 CONNECT 帧发 `Authorization: Bearer`（见前端 `utils/waiterSocket.js`），但**后端根本不读取校验**。任何客户端可连接并 `SUBSCRIBE /topic/store/{storeId}/waiters`，`storeId` 可任意替换。
- **影响**：泄露任意门店的实时订单/催单/服务呼叫事件（含桌号、菜品、openid 等溯源字段）；后厨/服务员看板事件流对外可见。
- **修复**：实现 `configureClientInboundChannel` 注册 `ChannelInterceptor`，在 `StompCommand.CONNECT` 时校验 Bearer 令牌与角色；在 `SUBSCRIBE` 时校验目标 `storeId` 与令牌所属门店一致；`setAllowedOriginPatterns` 收敛为白名单。

### SEC-4 · 模板弱回退密钥无启动强制校验（fail-open）【P1｜已核验】
- **位置**：`application-template.yml:81`（`JWT_SECRET:change-me-in-production-please-32bytes`）、`:92`（`PRIVACY_CRYPTO_SECRET:change-me-privacy-secret-32bytes-min`）、`:12`（`MYSQL_PASSWORD:root`）。
- **问题（逻辑链）**：被跟踪进 git 的模板对 JWT/隐私加密给了**可用的默认弱值**且无任何启动断言。部署者只要漏设环境变量，应用会**静默以公开已知密钥启动**——JWT 可被伪造、落库 PII 可被解密。
- **影响**：生产环境一次配置疏漏即等于无鉴权、无加密。
- **修复**：启动期加 `@PostConstruct`/`ApplicationRunner` 断言：`prod` Profile 下若密钥等于 `change-me-*` 或长度不足则 **fail-fast 拒绝启动**。
- **卫生附注（非 git 泄露）**：本地 `application.yml`（已被 `.gitignore:27` 正确忽略、未进仓库）内**硬编码了真实可用的 DashScope/DeepSeek API Key 与 OSS AccessKey/Secret 作为默认值**。虽未泄露到远端，但真实密钥内联在源文件有屏摄/日志/误 `git add -f` 风险；若曾对外分享过该文件，建议**轮换这几把密钥**并改为纯环境变量注入。

### SEC-5 · 顾客 AI 日限流可被"变造 openid"绕过，且计数 Map 无界（成本型 DoS）【P1｜已核验】
- **位置**：`service/impl/CustomerDailyRateLimitService.java:19,32-48`。
- **问题（逻辑链）**：限流以 `openid` 为 key 计数（默认 30 次/日）。但 openid 未鉴权、可自报（见 SEC-1），攻击者**每次换一个新 openid 即获得全新配额**，限流对刷量完全无效；同时 `counters` 是永不回收的 `ConcurrentHashMap`，海量伪造 openid 会**撑爆内存**。这两个后果叠加在"每次 chat 都会触发 DeepSeek/DashScope 付费调用"的场景下尤其危险。
- **影响**：LLM 调用成本失控（真金白银）+ 内存增长型 DoS。
- **修复**：限流维度改为可信身份（令牌）或 IP+设备指纹的组合；计数存储改用带 TTL 的结构（Redis，或本地 `Caffeine` 带 `expireAfterWrite=1d`）自动淘汰；补充全局/门店级令牌桶兜底。

---

## 4. 并发与数据一致性

### CON-1 · 评价→标签自进化的异步监听早于事务提交（发布/提交竞态）【P1｜已核验】
- **位置**：`event/DishEvolutionEventListener.java:21-22`（`@Async("dishEvolutionExecutor") @EventListener`）；`service/impl/CustomerReviewServiceImpl.java:70`（`@Transactional`）、`:214`（`eventPublisher.publishEvent(event)`）。
- **问题（逻辑链）**：`publishEvent` 发生在评价写库**事务提交之前**；监听器用的是普通 `@EventListener`（发布即触发）而非 `@TransactionalEventListener(AFTER_COMMIT)`，又叠加 `@Async` 派发到独立线程/连接。于是异步进化线程可能：① 在评价行提交前就跑 `processReviewBatch`，读不到刚插入的 `dish_review/dish_review_tag`；② 若发布后事务**回滚**，进化引擎已改了 `dish_tag_evolution` 标签权重——形成"评价不存在但标签已进化"的幽灵进化。
- **影响**：标签自进化基于不完整/已回滚数据，`AgentA3` 演化结果与真实评价漂移；偶发、难复现、数据静默污染。
- **修复**：监听器改为 `@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)` + `@Async`；确保 `processReviewBatch` 若需读库则只在提交后执行（当前它主要吃 `event.getItems()` 载荷，改注解即可基本消除风险）。

### CON-2 · 会话锁与限流计数两处无界内存 Map（内存泄漏）【P2｜已核验】
- **位置**：`service/impl/LocalCustomerSessionLockService.java:14,18`（`locks` 每个 sessionId 一把 `ReentrantLock`，**永不移除**）；`service/impl/CustomerDailyRateLimitService.java:19`（`counters` 每个 openid 一条，**永不淘汰**）。
- **问题**：两个 Map 只增不减，条目随历史会话/顾客总量线性增长，长期运行缓慢泄漏（限流 Map 还可被 SEC-5 主动放大）。
- **影响**：长时间运行内存持续上涨，最终 GC 压力/OOM。
- **修复**：改用带过期/容量上限的缓存（Caffeine `maximumSize`+`expireAfterAccess`）；会话锁可在会话结束（清台/结账）时显式清理，或用"分段锁 + 过期"。

### CON-3 · 订单/菜品状态存 JSON blob，靠"进程内 intern 锁"串行化，多实例失效 【P2｜已核验（多实例场景 P1）】
- **位置**：`service/impl/WaiterNotificationServiceImpl.java:682`（`synchronized (("order_dish_lock_" + orderId).intern())`）；同文件 `:342-391` 批量改状态路径对 `payloadJson` 做读-改-写，**未见同名锁保护**。
- **问题（逻辑链）**：订单明细与每道菜的 `dishStatus` 序列化在 `WaiterNotificationEvent.payloadJson`（JSON 大字段）里。单菜改状态时用 `String.intern()` 上锁——① 该锁只在**单个 JVM 内**有效，而 `application.yml:109-112` 注释明确规划了**多实例 outbox 部署**，跨实例并发改同一订单会**丢更新**；② `intern()` 锁常驻字符串池、易与无关代码碰撞，属公认反模式；③ 批量改状态路径与单菜路径不共享锁，"批量置 SERVED"与"单菜置 RETURNED"并发时相互覆盖。
- **影响**：高峰并发下菜品状态回退/丢失（如已退菜被批量刷回 SERVED），后厨看板与账单不一致。
- **修复**：短期——单菜与批量路径统一走同一把锁，或改为对 DB 行的乐观锁/`SELECT ... FOR UPDATE`；中期——见 ARC-1，把菜品明细拆成关系表，用行级并发控制取代 JSON 读改写。

### CON-4 · 库存回补（退菜/取消）无上限，重复触发可虚增库存 【P3｜已核验】
- **位置**：`mapper/DishMapper.java:18`（`UPDATE dish SET stock = stock + #{quantity}, sales = CASE ... END WHERE id=#{id}`）。
- **问题**：回补 `stock += quantity` 无"不超过原始库存"约束，也无幂等键；若退菜/取消因重试或状态机漏判被执行两次，库存会被虚增。
- **影响**：库存数据偏高，边界性超卖。
- **修复**：回补与退菜状态变更绑定幂等（以 orderItem+状态迁移为幂等键，仅在 `PENDING/COOKING/READY→RETURNED` 首次迁移时回补一次）。

---

## 5. 数据模型与架构

### ARC-1 · 无关系型订单表，订单与菜品状态以 JSON 承载 【P2｜已核验】
- **位置**：`db/schema-mysql.sql`（**全库无 `order`/`order_item` 表**；订单实际由 `recommendation_record` 承载 table_id/session_id，菜品明细+`dishStatus` 存于 `WaiterNotificationEvent.payloadJson`）。
- **问题（逻辑链）**：核心交易域（订单、订单行、菜品生命周期状态）没有一等公民表，散落在推荐记录与通知事件的 JSON 大字段里。带来：无外键/引用完整性、无法按菜品状态高效检索（KDS/分析都要解析 JSON）、并发只能靠应用层锁（见 CON-3）、财务对账与溯源脆弱。
- **影响**：随业务量增长，一致性、可观测性、可扩展性都受限；这是多个并发/一致性问题的**共同根因**。
- **修复（中期演进）**：引入 `order` / `order_item` 表（含 `store_id,table_id,session_id,openid,party_size` 溯源字段 + `dish_status`、金额、规格），以行级状态迁移取代 JSON 读改写；`recommendation_record` 回归"推荐留痕"本职。
- **关联线索【Medium｜待确认】**：终止的订单子代理提到"孤儿订单影响营收统计"（Owner 分析侧）。若属实，正是本 JSON 模型下溯源/聚合脆弱的表现，建议在 `OwnerAnalyticsController`/`OwnerBiServiceImpl` 复核营收口径是否会漏统计未落 `recommendation_record` 的订单。

### ARC-2 · 菜品状态缺少枚举与流转校验，且与订单状态双套词表 【P2/P3｜已核验】
- **位置**：`enums/OrderStatus.java`（订单级枚举 PENDING/CONFIRMED/SERVED/COMPLETED/CANCELLED，带 `validateTransition`）；菜品级 COOKING/READY/RETURNED **无枚举**，散在字符串里；`WaiterNotificationServiceImpl.java:678` 仅用 `List.of("PENDING","COOKING","READY","SERVED","RETURNED")` 做**取值白名单**，无**流转合法性**校验。
- **问题**：菜品状态可非法跳变（如 `SERVED→COOKING` 回退、`RETURNED→SERVED`）；订单/菜品两套状态词汇无单一事实源，`AgentB1`/看板/账单各自解读易漂移。
- **修复**：新增 `DishStatus` 枚举并实现 `validateTransition`（对齐 PROJECT.md 的 `PENDING→COOKING→READY→SERVED/RETURNED`）；单菜/批量改状态统一走枚举校验。

### ARC-3 · `OrderStatus` 注释与实现不符 【P3｜已核验】
- **位置**：`enums/OrderStatus.java:6`（注释"严格三状态流转：PENDING -> CONFIRMED -> SERVED"）vs `:9-14` 实为 5 态、`:42-56` 实为多分支流转。
- **修复**：更新注释与实现一致，避免误导维护者。

---

## 6. 配置与交付卫生

### CFG-1 · `mapper-locations` 指向不存在的目录（死配置）【P3｜已核验】
- **位置**：`application.yml:16`（`mapper-locations: classpath:mapper/*.xml`），但 `src/main/resources/mapper/` 下**无任何 XML**（全用 MyBatis-Plus 注解/BaseMapper）。
- **影响**：无害但误导，暗示存在自定义 SQL 映射。**正面**：因此不存在 XML `${}` 拼接注入面。
- **修复**：删除该配置项或补齐目录说明。

### CFG-2 · `deductStock` 用字符串拼接 SQL（坏味道，当前不可注入）【P3｜已核验】
- **位置**：`service/impl/DishServiceImpl.java:138`（`wrapper.setSql("stock = stock - " + quantity + ", sales = sales + " + quantity)`）。
- **说明**：`quantity` 为 `int`，无法携带注入载荷，**当前安全**；但拼接风格脆弱，若日后有人改成字符串入参即成注入点。
- **修复**：改用参数绑定（`setSql("stock = stock - {0}", quantity)` 或专用 `@Update` 语句）。

### CFG-3 · 前端与小程序均无任何首方测试，与验收标准「前端/小程序测试 100% 通过」不符 【P2｜已核验】
- **位置**：`food-recommend-frontend/package.json`（scripts 仅 dev/build/preview/lint，**无 test 脚本，devDependencies 无 vitest/jest**）；前端与小程序的 `*.test.js`/`*.spec.js` 全部命中 `node_modules`，**首方测试文件为 0**；`PROJECT.md:93` 声称的 `miniprogram/test/` 目录实际为空/不存在。
- **对照**：`ORIGINAL_REQUEST.md` R5 验收（:59）「小程序与前端测试 100% 通过」根本无从满足；较新的 `PROJECT.md` Feature 10（:27）已把口径悄悄降级为「frontend build/lint pass」（去掉了前端测试要求）——即验收门槛被下调以贴合现状。
- **影响**：验收声明与实际不符（尤其路演主打"全链路自动化测试"，评委追问即露怯）；商家端实时看板/图表与小程序下单链路缺回归保护。
- **修复**：为前端引入 vitest 补关键组件/composable 单测（Copilot 抽屉、`useRealtimeOrders`、ECharts 生成组件），为小程序补 `test/` 用例；或据实统一修订两份文档的验收口径。

### CFG-4 · 催单机制已废弃但检测/广播代码保留（死代码）【P3｜已核验】
- **位置**：`service/impl/CustomerCopilotServiceImpl.java:88-95`（识别催单意图后**强制覆盖** `reply` 为安抚文案并抑制 `DISH_RUSH` 广播）；`:380-391` `isRushDishIntent`/`broadcastDishRush` 疑似死代码。
- **影响**：Copilot 会静默改写任何含"加急催促出餐"的回复，行为反直觉；死代码增加维护负担。
- **修复**：明确产品决策——若确废催单，删除 `broadcastDishRush` 与相关分支；若保留安抚，抽成显式策略而非在主链路里字符串匹配覆盖。

---

## 7. AI Copilot 与推荐链路（覆盖偏浅 · 建议补审）

> 该维度子代理在预算耗尽前仅完成前置扫描，以下多为线索，**建议在预算恢复后专项复审**。已核验的正面结论见 §8。

- **【Medium｜待确认】画像学习 `sessionId` 注入链路**：终止的推荐子代理正在追踪 `CustomerProfileLearningService` 的 `sessionId` 由谁写入、是否存在空链导致画像更新丢失。建议复核。
- **【Medium｜待确认】Embedding 缓存一致性**：子代理在核查 embedding 缓存 key/维度（1024）是否全链一致、失效策略。建议复核 `EmbeddingServiceImpl` 与 `VectorSearchServiceImpl` 衔接。
- **【已核验 · 设计意图】优雅降级**：embedding/Qdrant 不可用时降级为按销量召回，属**有意设计**（符合你的既有约定），非缺陷；仅建议确认降级分支自身不吞掉本应告警的错误。
- **【背景 · 非代码】** dashscope TLS 握手失败为本机代理 TUN 问题，已知，不在本报告范围。

---

## 8. 已核验为「设计得当 / 并非问题」（澄清，勿返工）

逐条核验后确认以下**不是缺陷**，特此说明以免误改：

1. **库存扣减并发安全**：`DishServiceImpl.java:131-148` 为 `SET stock=stock-q ... WHERE stock>=q` 原子条件更新，`rows==0` 时**抛异常**，调用方 `CustomerDiningServiceImpl.java:536-540` 捕获后再抛、终止下单——**不会超卖/负库存**（我曾怀疑"忽略返回值致幽灵超卖"，核验后**撤回**）。
2. **前端下单防重入**：`pages/dining/dining.js:1516` `if (this.data.submitting) return`，主下单路径已防重复提交。
3. **录音状态机**：`utils/voiceRecorder.js` 有 `IDLE/STARTING/RECORDING` 状态机与重入强制复位（:161-168）、`audio is recording` 兜底（:82-84），已是历史多轮修复后的健壮版本。
4. **评价幂等**：`CustomerReviewServiceImpl.java:77-83` 按 `orderId` 拦截重复评价，符合需求。
5. **密钥未泄露到 git**：`application.yml` 与 `.env` 均被 `.gitignore`（:27/:30-31）正确忽略，被跟踪的 `application-template.yml` 为干净占位符（真实风险见 SEC-4 的 fail-open 与本地卫生，而非 git 泄露）。
6. **鉴权 401/403 语义**：`SecurityConfig.java:60-73` 正确区分未登录 401 与越权 403，前端据此分流，设计合理。

---

## 9. 修复路线图（分批推进）

> 工作量：S≈半天 · M≈1–2天 · L≈3天+。同批内按编号先后。

### 批次一：安全收口（本迭代必做）
| 编号 | 事项 | 严重度 | 工作量 | 依赖 |
|---|---|:---:|:---:|---|
| SEC-1 | 顾客登录签发绑定 openid 的 JWT，顾客接口改 `authenticated()`，openid 取自令牌 | P1 | M | — |
| SEC-2 | `assertSessionMember` 无条件强制；统一复核 4 处调用点 | P1 | S | SEC-1 |
| SEC-3 | WebSocket `ChannelInterceptor` 校验 CONNECT/SUBSCRIBE + 门店隔离 + Origin 白名单 | P1 | M | SEC-1 |
| SEC-4 | 启动期密钥强校验（prod 下 `change-me-*`/短密钥 fail-fast） | P1 | S | — |
| SEC-5 | 限流维度换可信身份 + TTL 缓存 + 全局兜底 | P1 | M | SEC-1 |

### 批次二：一致性与并发（紧接批次一）
| 编号 | 事项 | 严重度 | 工作量 | 依赖 |
|---|---|:---:|:---:|---|
| CON-1 | 进化监听改 `@TransactionalEventListener(AFTER_COMMIT)` | P1 | S | — |
| CON-2 | 两处无界 Map 换 Caffeine（限容+过期），会话结束清理锁 | P2 | S | — |
| CON-3 | 单/批量改状态统一锁；引入行级/乐观锁 | P2 | M | — |
| CON-4 | 库存回补幂等化 | P3 | S | — |

### 批次三：结构演进与卫生（排期推进）
| 编号 | 事项 | 严重度 | 工作量 | 依赖 |
|---|---|:---:|:---:|---|
| ARC-1 | 引入 `order`/`order_item` 关系表，替代 JSON blob | P2 | L | CON-3 |
| ARC-2 | `DishStatus` 枚举 + 流转校验，统一状态词表 | P2 | M | — |
| ARC-3 | 修正 `OrderStatus` 注释 | P3 | S | — |
| CFG-1..4 | 死配置/拼接 SQL/前端测试/催单死代码清理 | P2/P3 | S–M | — |
| 补审 | 预算恢复后专项复审 推荐链路 & 前端小程序（§7 线索） | — | M | — |

---

## 10. 附录

### A. 审查范围与关键文件
- 后端：`security/*`、`config/SecurityConfig|WebSocketConfig`、`controller/Customer*|Waiter*`、`service/impl/CustomerDiningServiceImpl(1230)|CustomerCopilotServiceImpl|WaiterNotificationServiceImpl(865)|DishServiceImpl|CustomerReviewServiceImpl|CustomerDailyRateLimitService|LocalCustomerSessionLockService`、`engine/AgentB1CustomerCopilotEngine(1727)|AgentA1..A4`、`event/DishEvolutionEventListener`、`enums/OrderStatus`、`db/schema-mysql.sql`、`application(-template).yml`。
- 前端：`pages/dining/dining.js(2411)`、`utils/voiceRecorder.js|waiterSocket.js`（抽样核验）。

### B. 复现/核查命令（供二次验证）
```bash
# 确认密钥未进仓库、模板为占位符
git ls-files food-recommend-backend/src/main/resources/ | grep application
git check-ignore -v food-recommend-backend/src/main/resources/application.yml

# 确认顾客接口放行与 WS 放行
grep -n "permitAll" food-recommend-backend/src/main/java/com/example/foodrecommend/security/SecurityConfig.java

# 确认会话校验的条件绕过
sed -n '55,70p' food-recommend-backend/src/main/java/com/example/foodrecommend/service/impl/CustomerCopilotServiceImpl.java

# 确认进化监听注解
sed -n '20,23p' food-recommend-backend/src/main/java/com/example/foodrecommend/event/DishEvolutionEventListener.java
```

### C. 置信度总览
- **已核验 High**：SEC-1、SEC-2、SEC-3、SEC-4、SEC-5、CON-1、CON-2、CON-3、CON-4、ARC-1、ARC-2、ARC-3、CFG-1、CFG-2、CFG-3、CFG-4，及 §8 全部澄清项。
- **线索 Medium（需二次确认）**：SEC-2 的 `getSessionStatus/getOrderReviewDetail` 同类绕过、ARC-1 的孤儿订单营收口径、§7 推荐链路两项。

---

*本报告由子代理编排发起、主会话逐条核验完成。标注「已核验」的结论均可依附录 B 命令复现；标注「线索」的项建议在账户预算恢复后按 §7/§9「补审」专项复查。*

---

## 11. 修复实施记录（2026-09-21 落地）

> 本节由「按本计划实际修复」的执行会话追加，记录**已改动的代码**与**验证方式**，供复核与答辩溯源。

### 11.1 批次一：安全收口（SEC-1 ~ SEC-5）— 已实施

| 编号 | 落地方式 | 关键文件 |
|---|---|---|
| SEC-1 | `wx-login` 签发**绑定 openid 的顾客 JWT**（`role=CUSTOMER`，subject 即 openid）；`/api/customer/**` 由 `permitAll` 改为 `authenticated()`（仅 `/api/customer/auth/**` 放行）；所有顾客接口的 openid 一律以**令牌身份**覆盖请求体自报值 | `security/SecurityConfig.java`、`security/JwtTokenProvider.java`（`generateCustomerToken`/`getOpenid`）、`security/UserPrincipal.java`（新增 `openid`）、`security/JwtAuthenticationFilter.java`（顾客令牌分支）、`security/SecurityUtils.java`（新增）、`controller/CustomerAuthController.java`、`CustomerDiningController`、`CustomerCopilotController`、`CustomerReviewController`、`service/impl/CustomerAuthServiceImpl.java` |
| SEC-1 兜底 | 新增 `POST /api/customer/auth/guest-login`：微信授权不可用（开发者工具/网络受限）时签发 `guest_*` 访客顾客令牌，避免访客链路被 401 打死 | `controller/CustomerAuthController.java`、`dto/CustomerGuestLoginRequest.java`（新增）、`service/CustomerAuthService(+Impl)` |
| SEC-2 | `assertSessionMember` 改为**无条件强制**：只要传了 `sessionId` 就必须带 openid，否则直接拒绝；`getSessionStatus` / `getOrderReviewDetail` 同步补强制校验 | `service/impl/CustomerCopilotServiceImpl.java`、`service/impl/CustomerDiningServiceImpl.java`、`service/impl/CustomerReviewServiceImpl.java` |
| SEC-3 | 新增 STOMP `ChannelInterceptor`：`CONNECT` 校验 `Authorization: Bearer` 且角色须为门店员工（WAITER/OWNER/ADMIN）；`SUBSCRIBE /topic/store/**` 前必须已完成认证 | `config/WebSocketAuthChannelInterceptor.java`（新增）、`config/WebSocketConfig.java` |
| SEC-4 | 启动期强校验：`prod` Profile 下 `jwt.secret` / `privacy.crypto.secret` 若为空、以 `change-me` 开头或长度 < 32 字节则 **fail-fast 拒绝启动** | `config/SecretsStartupValidator.java`（新增） |
| SEC-5 | 日限流计数改用 **Caffeine 限容 + 过期**（替代无界 `ConcurrentHashMap`）；计数键优先取令牌身份 | `service/impl/CustomerDailyRateLimitService.java`、`config/CustomerRateLimitProperties.java`、`pom.xml`（引入 caffeine） |

### 11.2 批次二：一致性与并发（CON-1 ~ CON-4）— 已实施

| 编号 | 落地方式 | 关键文件 |
|---|---|---|
| CON-1 | 进化监听由 `@EventListener` 改为 **`@TransactionalEventListener(AFTER_COMMIT)`** + `@Async`，消除「读未提交数据 / 回滚后仍进化」竞态 | `event/DishEvolutionEventListener.java` |
| CON-2 | 会话锁与订单锁改用 **Caffeine**（`maximumSize` + `expireAfterAccess`），停止无界增长 | `service/impl/LocalCustomerSessionLockService.java`、`service/impl/WaiterNotificationServiceImpl.java` |
| CON-3 | 单菜改状态与整单改状态**共用同一把订单锁**（`orderLock(orderId)`），替换 `String.intern()` 反模式；批量路径不再绕过锁 | `service/impl/WaiterNotificationServiceImpl.java` |
| CON-4 | 退菜回补库存**幂等化**：由菜品状态机保证仅 `PENDING/COOKING/READY → RETURNED` 首次迁移才回补，重复退菜直接拒绝；取消回补以 `stockDeducted` 标记守卫 | `enums/DishStatus.java`（新增）、`service/impl/WaiterNotificationServiceImpl.java`、`mapper/DishMapper.restoreStock` |

### 11.3 批次三：结构演进与卫生 — 部分实施

| 编号 | 状态 | 说明 |
|---|---|---|
| ARC-2 | ✅ 已实施 | 新增 `enums/DishStatus.java`（`PENDING→COOKING→READY→SERVED`，`RETURNED/CANCELLED` 为终态），统一取值白名单与流转校验（禁止回退、幂等、终态不可变更）。**落地细节**：菜品终态校验优先于订单级校验抛出，保证「已退菜」语义不被「订单已取消」掩盖 |
| ARC-3 | ✅ 已实施 | `enums/OrderStatus.java` 注释更正为真实**五态**语义，并与 `DishStatus` 划清边界 |
| CFG-1 | ✅ 已实施 | 删除 `application-template.yml` 中指向不存在目录的死配置 `mapper-locations` |
| CFG-2 | ✅ 已实施 | `DishServiceImpl.deductStock` 改走 `DishMapper.deductStock` **占位符绑定 + 条件更新**，替代字符串拼接 SQL |
| CFG-4 | ✅ 已实施 | 催单安抚抽为显式策略 `applyRushPacificationPolicy`，删除 `broadcastDishRush` 广播分支，接口注释同步更正 |
| ARC-1 | ⏸ 未实施 | 引入 `order` / `order_item` 关系表属 **L 级（3 天+）中期演进**，本次不做，仍按 §9 排期 |
| CFG-3 | ⏸ 未实施 | 前端（Vue 商家端）仍无首方测试；小程序侧实际已有 13 个原生 `node:test` 用例（`npm test` 全绿），与原文「小程序首方测试为 0」不符，**建议据实修订两份文档的验收口径**而非新增测试 |

### 11.4 配套改动：小程序 JWT 适配（必需，否则顾客链路 401）

| 文件 | 改动 |
|---|---|
| `utils/customerIdentity.js` | `wx-login` 返回的 `token` 持久化到独立键 `customerToken`（避免与员工 `token` 互相覆盖）；新增 `getCustomerToken()`；访客兜底改为先向服务端申领访客令牌（`wx.request` 不可用时静默降级） |
| `utils/api.js` | `/customer/**` 请求自动携带顾客令牌并在缺失时先完成一次身份解析；401 时仅清理顾客令牌，不再误踢员工登录态 |
| `utils/customerIdentity.test.cjs` | 用例同步更新：令牌命中缓存短路、缺失令牌自动刷新、访客令牌签发，共 6 例全绿 |

### 11.5 验证方式与结果

- **后端编译**：`mvn -B -DskipTests compile` → BUILD SUCCESS（265 个源文件）。
- **后端测试**：`mvn -B test` 全量回归，**改造前后逐类比对**：

  | 指标 | 改造前基线 | 改造后 |
  |---|---|---|
  | Tests run | 859 | 864（+5，即新增的 `FoodSafetyEmpiricalBenchmarkTest`） |
  | Failures | 13 | 13 |
  | Errors | 104 | 104 |
  | **失败测试类集合** | 18 个类 | **完全同集合、同条数** |

  → 结论：**本次改造引入的 56 例回归已全部修复，失败面严格回到改造前的历史水平，且新增基准用例全绿。**

- **本次改造引入的回归已逐条修复**（并同步更新测试断言）：`CustomerAuthServiceImpl` 构造函数签名（SEC-1，`WechatAuthChallengerEmpiricalTest` 42 例）、`/api/customer/**` 鉴权（SEC-1，MockMvc 断言补 `@WithMockUser`）、`assertSessionMember` 强制（SEC-2，用例补 openid/成员桩）、菜品状态机消息与校验顺序（ARC-2，终态语义优先于订单级错误）、`deductStock` 改走新 Mapper 方法（CFG-2，改桩 `DishMapper.deductStock`）、订单状态 CAS 冲突提示（CON-3，同状态前置识别以保持"已被其他服务员处理，请刷新"语义）。
- **小程序测试**：`npm test` → 13 个测试文件 **134 例全绿**；`npx eslint utils/api.js utils/customerIdentity.js` → 0 警告。
- **仍未通过（改造前既有，非本次引入，共 117 例）**：`Milestone1BackendAdversarialTest`(35)、`Milestone1AuthAndTableGuardTest`(20)、`CustomerReviewControllerTest`(11)、`R3RecommendationRecordChallengeTest`(9)、`WaiterRecommendControllerTest`(8)、`CustomerDiningControllerTest`(5) 等共享 Spring 上下文加载失败类，以及 `CustomerM1AdversarialStressTest`(3)、`TraceabilityBoundaryStressTests`(4)、`DataQueryAgentBoundaryStressTest`(2)、`CustomerDiningServiceImplTest`(2)、`AiRerankAdversarialStressTest`(1) 等。建议单独立项排查（多为测试夹具未生效 / 历史遗留口径冲突）。

### 11.6 遗留与建议

1. **`application.yml` 本地文件内联真实密钥**（DashScope/DeepSeek/OSS）建议轮换并改为纯环境变量注入（该文件已被 `.gitignore` 忽略，未进入仓库）。
2. `WaiterNotificationServiceImpl` 的订单锁为**进程内锁**，多实例部署仍需按 ARC-1 引入数据库行锁/乐观锁。
3. `SEC-1` 过渡期保留「解析不到令牌身份时回退请求体 openid」的兼容分支（`SecurityUtils.resolveOpenid`），待小程序全量发版后可收紧为「无令牌即拒绝」。

