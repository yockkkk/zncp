# 智味AI · 开发者调试与测试指南

## 1. 本地环境一键就绪
- **MySQL 8.0/9.0**：启动后导入 `food-recommend-backend/src/main/resources/db/schema-mysql.sql`（22 张核心表）与 `data-mysql.sql`（154 道基准菜品与闭环业务数据，详情查阅 `food-recommend-backend/src/main/resources/db/README.md`）；
- **系统内置认证账号**：
  - 管理员：`admin` / `admin123`（拥有店主端大屏、员工管理与密码重置、菜品与知识库权限）
  - 认证服务员（统一初始密码 `123456`）：
    - `waiter`（服务员阿强，手机号 13800001111）
    - `waiter_li`（服务员小李，手机号 13900002222）
    - `waiter1`（服务员一号，手机号 13800000001）
  - 微信顾客：微信小程序一键登录，直接以 CUSTOMER 角色进入，点餐前强制绑定餐桌并确定就餐人数（1-10人）。
- **Qdrant 向量数据库**：`docker run -d -p 6333:6333 qdrant/qdrant`；
- **微信小程序凭据与环境配置**：
  - `application.yml` 通过环境变量注入微信凭据：
    - `wx.appid: ${WX_APPID:wxccfa9c28c40e97e7}`
    - `wx.secret: ${WX_SECRET:}`（生产环境请通过 `WX_SECRET` 注入，勿写入仓库）
  - 小程序端 `project.config.json` 保持一致使用 `wxccfa9c28c40e97e7`；
  - 本地测试/离线开发支持 `dev_` 或 `mock_` 前缀的免密快速凭据，无需外网微信服务器连接。
- **后端服务**：`cd food-recommend-backend && mvn spring-boot:run`；
- **店主/服务员 Web 端**：`cd food-recommend-frontend && npm run dev`；
- **微信小程序**：微信开发者工具导入 `food-recommend-miniprogram`。

---

## 2. 自动化测试套件与全栈门禁

### 2.1 后端单元、基准与集成测试 (`food-recommend-backend`)
```bash
cd food-recommend-backend

# 1. 执行论文与答辩离线食安/排序/延迟基准测试（5/5 全绿，无需启动 MySQL/Qdrant）
mvn -B test -Dtest=FoodSafetyEmpiricalBenchmarkTest

# 2. 执行核心智能体、食安四红线、AES-GCM 加密与餐桌自愈单测（8 个测试类 / 55 用例全绿）
mvn -B test "-Dtest=AgentB1CustomerCopilotEngineTest,AgentA1ReviewFilterTest,AgentA2TagNormalizerTest,AgentA3DynamicEvolutionTest,AgentA4MerchantAdvisoryTest,DishMatchingServiceImplTest,PrivacyCryptoServiceTest,TableServiceImplTest"

# 3. 执行多轮 FC 编排、两阶段审批、SSE 推流与 DLQ 容灾单测（5 个测试类 / 64 用例全绿）
mvn -B test "-Dtest=BiAgentOrchestratorTest,CopilotActionServiceImplTest,CopilotStreamListenerTest,WaiterAgentIntegrationTest,RecommendationHistoryServiceTest"

# 4. 完整构建与测试套件（共 86 个测试类；完整集成/E2E 用例需本地 MySQL/Qdrant 或 CI 环境）
mvn -B verify
```
核心验证覆盖：
- **食安离线基准 (`FoodSafetyEmpiricalBenchmarkTest`)**：154 道在架菜品 / 139 道配料标注菜品全量验证，310 例受限对抗探针零漏放，`D ⊆ S` 污染输出拦截 6/6，`buildRuleBasedFallback` P50 耗时 `0.0445 ms`；
- **三端 Copilot 与演化引擎**：覆盖 `BiAgentOrchestrator`（32 工具）、`WaiterAgentOrchestrator`（9 工具）、`AgentB1CustomerCopilotEngine`（五级降级链 + 12 段规则）、A1-A4 演化闭环、`CopilotActionService` 两阶段确认与 `feedback_index_dlq` 降级。

### 2.2 Web 前端代码检查、格式化与测试构建 (`food-recommend-frontend`)
```bash
cd food-recommend-frontend

# 1. 静态语法与代码规范检查 (0 warnings, 0 errors)
npm run lint

# 2. Web Speech API 语音识别与生命周期自动化测试（77 + 687 项断言全部通过）
npm test

# 3. Vite 生产环境打包编译构建
npm run build
```
- 严格遵循 ESLint `--max-warnings 0` 准则（0 警告 0 错误）；
- `npm test` 串联执行 `tests/copilot_speech_recognition.test.cjs`（77 项用例）与 `tests/copilot_speech_stress.test.cjs`（687 项压力断言），覆盖 W3C 单次使用生命周期守卫、不支持浏览器降级、权限拒绝拦截、抽屉折叠/卸载资源回收；
- 包含店主端 `OwnerCopilotDrawer.vue`、服务员端 `WaiterCopilotDrawer.vue` 与 `GenerativeChartWidget.vue`，Vite 生产构建产物输出至 `dist/`。

### 2.3 微信小程序代码检查与全量测试套件 (`food-recommend-miniprogram`)
```bash
cd food-recommend-miniprogram

# 1. ESLint 代码静态检查 (0 warnings, 0 errors)
npm run lint

# 2. 全量自动化测试套件 (17 个测试文件 / 195 条用例全部通过)
npm test
```
- **17 个测试文件 / 195 条自动化用例全绿通过**：覆盖 `utils/mdParser.test.cjs`、`utils/waiterSocket.test.cjs`、`utils/customerIdentity.test.cjs`、`pages/dining/dining.test.cjs`、`dining_action_trace.test.cjs`、`dining_typing_animation.test.cjs`、`dining_health_advisory.test.cjs`、`service_card_lifecycle_adversarial.test.cjs`、`dining_m1_features.test.cjs`、`dining_m1_stress_challenger.test.cjs`、`dining_checkout_navigation_cache.test.cjs`、`dining_adversarial_review.test.cjs`、`pages/index/index.test.cjs`、`pages/order-history/order_history.test.cjs`、`order_history_adversarial.test.cjs`、`pages/review/review.test.cjs`、`review.adversarial.test.cjs`；
- ESLint 代码静态检查 0 错误、0 警告（严格遵守 `--max-warnings 0`）。

---

## 3. GitHub Actions CI/CD 流水线守护
项目在 `.github/workflows/ci.yml` 中建立了云端自动化门禁：
1. **`backend-test`**：Temurin JDK 17 环境下拷贝 `application-template.yml` 为 `application.yml`，执行 `mvn -B verify` 并归档 Surefire 报告；
2. **`frontend-build`**：Node.js 20 环境下执行 `npm ci` -> `npm run lint` -> `npm run build`；
3. **`miniprogram-lint`**：Node.js 20 环境下执行 `npm install` -> `npm run lint` -> `npm test`。

---

## 4. 核心业务与财务对账核验
```bash
cd food-recommend-backend
mvn -B test -Dtest=DataAnalyticsMapperH2AdversarialTest,OwnerAnalyticsControllerTest
```
核验项目包含：
1. **管理端核心营收等式**：已出餐总流水 `¥1,017.00` = 实收净营业额 `¥889.00` + 跑单损失 `¥128.00`；
2. **服务员个人创收分布**：一号 `¥332.00` + 阿强 `¥385.00` + 小李 `¥300.00` = `¥1,017.00`（100% 对齐小程序与管理端）；
3. **餐桌全生命周期流转**：扫码占用 (1) → 点单制作 (CONFIRMED) → 出餐送达 (SERVED) → 结账待清 (2) → 服务员清台 (0)；
4. **两阶段安全拦截**：顾客退已出单菜品自动拦截转为 `DISH_RETURN_REQUEST`，服务员审批后回补库存并冲减账单。

---

## 5. Action Trace 具身追踪与自动下单 (Auto-Order) 端到端核验指南

### 5.1 顾客端具身执行与自动下单核验
1. **启动测试环境**：
   - 导入小程序并在 `pages/dining/dining` 界面通过预设桌台选择器选择 `A01` 桌；
   - 点击右下角 Copilot 悬浮助手唤起现代卡片抽屉。
2. **触发意图指令**：
   - 在输入框键入并发送：“加两份精品五花肉并下单”。
3. **核验 Action Trace 步骤渲染**：
   - 检查会话流中是否渲染出带序号与图标的步骤追踪组：
     - `步骤 1`: `🔍 定位菜品: 精品五花肉`；
     - `步骤 2`: `🛒 加入购物车: 数量 x2`；
     - `步骤 3`: `🧾 自动提交点单`。
4. **核验购物车联动与动效**：
   - 目标菜品卡片高亮脉冲 3.5 秒；
   - 悬浮购物车图标与角标触发 `@keyframes cartBadgeBounce` 放大弹性动画；
   - 菜品数量与总价实时刷新。
5. **核验自动落单与状态卡片**：
   - 前端无需顾客二次确认，直接调用 `POST /customer/session/order/submit`；
   - 落单成功后本地购物车重置，重新请求 `GET /customer/session/status`；
   - 会话流中自动追加渲染【点单批次状态卡片】，包含批次单号与菜品详情；
   - 点击卡片下方的 `[🔔 催单]` 按钮，验证向后厨发送催单广播；
   - 点击 `[🛡️ 申请退单]` 按钮，验证向服务员端提交未出餐菜品的退单审批。

### 5.2 服务员端 Copilot 抽屉与指令核验
1. **服务员端唤起**：
   - 登录服务员身份访问 Web 端工作台，点击右下角琥珀橙悬浮铃铛球唤起 `WaiterCopilotDrawer`；
2. **快捷胶囊指令**：
   - 点击 `[🔥 查看待出餐]` 胶囊，核验向 `POST /api/waiter/copilot/command` 提交并在卡片中反馈待出餐点单列表；
   - 点击 `[⏱️ 催单广播]` 胶囊，核验广播加急消息并附带前往 `/waiter/orders` 的快捷导航链接。

---

## 6. Web Speech API 浏览器兼容性、硬件权限与生命周期规范

### 6.1 浏览器支持矩阵与探测机制
前端（店主端 `OwnerCopilotDrawer.vue` 与服务员端 `WaiterCopilotDrawer.vue`）采用 W3C 标准与厂商前缀双重探测：
```javascript
const getSpeechRecognitionClass = () => {
  if (typeof window === 'undefined') return null;
  return window.SpeechRecognition || window.webkitSpeechRecognition || null;
};
```
- **主流支持浏览器**：
  - Google Chrome（版本 >= 25，原生内置，体验最稳定）；
  - Microsoft Edge（Chromium 内核，版本 >= 79，原生内置）；
  - Safari（iOS 14.5+ / macOS，需使用 `webkitSpeechRecognition` 前缀）；
- **非支持环境与优雅降级**：
  - Mozilla Firefox（Gecko 内核目前未默认开启 Web Speech API 识别接口）、IE、桌面端老旧内核浏览器；
  - 降级行为：点击麦克风时系统弹出友好轻提示（`当前浏览器暂不支持 Web Speech API 语音识别，建议使用 Chrome 或 Edge 浏览器访问`），按钮状态安全重置（`isListening.value = false`），绝不崩溃。

### 6.2 硬件权限与安全上下文
1. **安全上下文约束 (HTTPS / localhost)**：
   - W3C 规范要求 Web Speech API 与 getUserMedia 仅允许在 HTTPS 安全源或 `http://localhost` 本地开发环境下启动；
2. **麦克风权限流程**：
   - 首次点击录音时，浏览器自动唤起系统级麦克风录音权限对话框；
   - **用户拒绝授权 (`onerror: not-allowed`)**：系统捕获 `not-allowed` 错误码，弹出针对性明确指引：`麦克风权限被拒绝，请在浏览器地址栏允许麦克风访问`；
   - **硬件设备缺失 (`onerror: audio-capture`)**：提示：`未检测到可用麦克风硬件输入设备`；
   - **静默/无声音 (`onerror: no-speech`)**：提示：`未检测到语音输入，请重试`；
   - **主动中止 (`onerror: aborted`)**：用户主动关闭抽屉或再次点击话筒取消时，静默抑制报错，避免打扰用户。

### 6.3 W3C 单次使用生命周期守卫 (Single-Use Invariant)
- **底层机制**：Chromium / Blink 引擎严格执行 W3C 规范：同一个 `SpeechRecognition` 实例一旦进入已结束（`onend`）或已中止（`abort()`）状态，严禁对其再次调用 `.start()`，否则直接抛出致命 DOM 异常：
  `DOMException: Failed to execute 'start' on 'SpeechRecognition': recognition has already started.`
- **前端工程规范设计**：
  - 实行**单次即焚、每次动态重建**策略；
  - 在 `startSpeechRecognition` 中：若当前持有未完全销毁的旧实例，立即执行 `recognition.abort()` 并显式置空 `recognition = null`；
  - 每次重新调用 `initSpeechRecognition()` 构造全新的识别实例，重新挂载 `onstart`、`onresult`、`onerror`、`onend` 事件监听；
  - 在 `onend`、`onerror`、`stopSpeechRecognition` 以及 Vue 组件卸载钩子 `onUnmounted` 中，全面执行 `recognition = null`，杜绝孤儿实例复用与内存泄漏。

---

## 7. WebSocket 反向代理配置与端到端实时通信架构 (`/ws`)

### 7.1 开发环境 Vite 反向代理配置
在 Web 前端开发服务器（`food-recommend-frontend/vite.config.js`）中，为实现前后端本地同源通信与 WebSocket 协议握手无缝升级，配置了 `/ws` 反向代理：

```javascript
// food-recommend-frontend/vite.config.js
export default defineConfig({
  base: '/admin/',
  server: {
    port: 5173,
    proxy: {
      '/api': {
        target: 'http://localhost:8080',
        changeOrigin: true
      },
      '/ws': {
        target: 'http://localhost:8080',
        ws: true // 关键：开启 HTTP 101 Switching Protocols 协议握手升级
      }
    }
  }
})
```

### 7.2 端到端通信链路与握手流程
1. **协议协商**：
   - 浏览器客户端发起请求：`GET http://localhost:5173/ws/websocket`；
   - Vite 代理通过 `ws: true` 向后端 `http://localhost:8080/ws/websocket` 发起 Upgrade 协商，返回 `HTTP/101 Switching Protocols`，建立全双工 TCP 通道；
2. **零外部依赖原生 STOMP 客户端 (`WaiterCopilotDrawer.vue`)**：
   - 组件挂载（`onMounted`）时通过 `new WebSocket(wsUrl)` 直连建立连接；
   - 发送 STOMP `CONNECT` 帧，接收 `CONNECTED` 帧并订阅目标 Topic：
     `SUBSCRIBE id:sub-0 destination:/topic/store/${storeId}/waiters`；
3. **心跳与故障自愈**：
   - 内置 25s 定时器发送 `\n` 心跳包保持长连接；
   - 当检测到连接意外断开（`socket.onclose`）时，启动 5s 指数退避自动重连机制；
4. **消息分发与音效触发**：
   - 当后端广播 `WAITER_CALL` 事件时，解析 JSON 负载，触发 Web Audio API 双频和弦铃声（880Hz -> 1318.5Hz）与 Element Plus 通知，实现秒级响应。

---

## 8. 身份分流、开台溯源、菜品自进化与双端管理看板体系

### 8.1 登录身份分流与权限隔离
- **微信一键登录顾客专享**：小程序端通过 `wx.login` 授权登录后，后端 `UserServiceImpl.wxLogin` 严格赋予 `CUSTOMER` 角色，登录后直达点餐页面（`pages/dining/dining`），杜绝越权访问服务员工作台；
- **服务员/员工账号分派**：服务员必须使用管理员在后台（`/owner/staff`）预先录入分派的专属账号与密码登录；
- **Spring Security 403 严格隔离**：顾客 Token 无法访问 `/api/waiter/**` 与 `/api/owner/**` 接口。

### 8.2 开台前置强校验与订单 6 大溯源字段持久化
- **开台强拦截**：顾客进入点餐页后，若未携带有效桌号与就餐人数（例如非扫码直接打开），页面弹出开台卡片，强拦截加菜、购物车与落单；
- **6 大溯源字段持久化**：每笔点单与就餐批次严格持久化：
  1. `storeId` (门店ID)
  2. `tableId` (餐桌ID)
  3. `tableNumber` (餐桌号快照，如 A01)
  4. `partySize` (就餐人数，1-10人)
  5. `sessionId` (就餐会话ID)
  6. `openid` (顾客微信标识)
  支持管理端针对任意异常订单 100% 溯源至具体桌号、就餐批次与顾客。

### 8.3 客户端历史消费记录与细粒度就餐评价
- **消费记录页面 (`pages/order-history/order-history`)**：
  - 点餐页顶部提供【📜 消费记录】导航入口；
  - 呈现历史账单列表、桌号、就餐人数、消费菜品清单、订单状态；
  - 已完成订单显化呈现【⭐ 评价本次就餐】与【✨ 查看我的评价】入口。
- **细粒度评价页面 (`pages/review/review`)**：
  - 支持综合满意度（1-5星）与服务环境（1-5星）评分；
  - 针对所点的各个具体菜品进行单品星级打分、快捷口味/分量/温度标签（如“鲜嫩多汁”、“偏咸”、“口感极佳”等）以及文字建议；
  - 评价通过 `POST /api/customer/session/review` 异步落库并分发 `ReviewSubmittedEvent`。

### 8.4 菜品标签动态自进化算法联动
- **多智能体演化流水线**：
  1. `Agent-A1 ReviewFilter`：过滤广告垃圾短评，提取纯净烹饪反馈；
  2. `Agent-A2 TagNormalizer`：将顾客口语化评价与标签映射至本体知识库标准风味标签；
  3. `Agent-A3 DynamicEvolution`：计算半衰期时间衰减权重，冷启动保护（>=3条评价），动态提权优质标签并同步至 Qdrant 向量检索库；
  4. `Agent-A4 MerchantAdvisory`：实时监控负向飙升（NEGATIVE_SURGE）与评分骤降（RATING_PLUNGE），生成后厨改良建议并告警。

### 8.5 管理端顾客管理与订单溯源中心 (`/owner/customers`)
- **顾客档案与消费聚合**：展示全部进店顾客列表、OpenID、手机号、累计就餐批次、累计消费总额及最近就餐桌号；
- **异常订单精准溯源**：支持按订单号、桌台号、会话ID等维度快速检索，展开查看对应账单的完整菜品清单与顾客真实评价。

### 8.6 老板端菜品品质与自进化口碑看板 (`/owner/quality`)
- **品质全景看板**：全店综合好评率、平均星级、评价总数与待处理后厨品质告警；
- **好评榜与差评预警榜**：直观呈现招牌菜品与差评预警菜品，点击菜品可打开【动态风味自进化画像】，查看动态标签权重分布；
- **后厨改良闭环**：对负向告警查看主厨改良建议，支持一键【标记已解决】归档。

### 8.7 评价幂等性、防重提交与安全边界加固
- **端侧快速连击与防重窗口锁定**：
  - 小程序端在 `onSubmitReview()` 中增加 `hasSubmitted` 状态守卫，提交成功后置灰按钮并展示“评价已提交完成”，杜绝 1500ms 延时退出过渡期内的连击风险；
  - 在 `review.adversarial.test.cjs` 中建立 20 项高对抗边界测试集，全量纳入 `package.json` 测试流水线。
- **后端跨通道标签双写去重与订单防重复打分**：
  - `CustomerReviewServiceImpl` 校验 `orderId`，若订单已评价强拦截重复提交；同时对前端提交的同名标签去重；
  - `DishEvolutionEngineImpl` 异步处理前预查数据库已有标签，杜绝同步与异步流水线重复插入；
  - `DishReviewItemDTO` 施加 `@Size(max = 20)` 集合边界校验。

