# 智味AI · 开发者调试与测试指南

## 1. 本地环境一键就绪
- **MySQL 8.0**：启动后导入 `food-recommend-backend/src/main/resources/db/schema-mysql.sql` 与 `data-mysql.sql`；
- **Qdrant 向量数据库**：`docker run -d -p 6333:6333 qdrant/qdrant`；
- **微信小程序凭据与环境配置**：
  - `application.yml` 已配置基线微信凭据：
    - `wx.appid: ${WX_APPID:wxccfa9c28c40e97e7}`
    - `wx.secret: ${WX_SECRET:8a2e3bbbefeb418ee39815f3381fb696}`
  - 小程序端 `project.config.json` 保持一致使用 `wxccfa9c28c40e97e7`；
  - 本地测试/离线开发支持 `dev_` 或 `mock_` 前缀的免密快速凭据，无需外网微信服务器连接。
- **后端服务**：`cd food-recommend-backend && mvn spring-boot:run`；
- **店主/服务员 Web 端**：`cd food-recommend-frontend && npm run dev`；
- **微信小程序**：微信开发者工具导入 `food-recommend-miniprogram`。

---

## 2. 自动化测试套件

### 后端单元与集成测试
```bash
cd food-recommend-backend

# 执行全量测试套件（404+ 测试用例 100% 绿灯）
mvn test

# 单独执行 Action Trace 具身步骤、服务呼叫持久化与微信认证增强测试集
mvn test "-Dtest=AgentB1CustomerCopilotEngineTest,CustomerServiceCallPersistenceTest,Milestone2ChallengerEmpiricalTest,WechatAuthChallengerEmpiricalTest,M1CopilotActionTraceStressTest"

# 单独执行三端 Copilot 联动集成测试集
mvn test "-Dtest=AgentB1CustomerCopilotEngineTest,WaiterCommandParserTest,CustomerAndOwnerCopilotIntegrationTest"

# 单独执行动态演化与餐桌自愈测试集
mvn test "-Dtest=AgentA3DynamicEvolutionTest,TableServiceImplTest,OrderLifecycleE2ETest"
```
测试用例覆盖率：
- **450+ 个单元与集成测试用例** 100% 绿灯通过；
- 覆盖：Agent B1 具身 Action Trace 步骤生成、WAITER_CALL 呼叫事件入库与广播、服务撤回取消接口、微信登录凭据与 Mock 回退矩阵、餐桌活跃状态双向自愈对齐、三端 Copilots B1~B3 交互与拦截。

### Web 前端代码检查与构建
```bash
cd food-recommend-frontend
npm run lint
npm run build
```
- 严格遵循 ESLint 0 警告 / 0 错误准则；
- 包含店主端 `OwnerCopilotDrawer.vue` 与服务员端 `WaiterCopilotDrawer.vue` 现代圆角卡片抽屉组件（支持 Web Speech 原生语音交互与服务呼叫 WebSocket 提示音）；
- 产物构建在 `dist/` 目录下，零打包构建报错。

### 微信小程序代码检查与自动化测试
```bash
cd food-recommend-miniprogram
npm run lint
npm test
node pages/dining/dining_m1_challenger_empirical.test.cjs
node pages/dining/dining_voice_lifecycle_stress.test.cjs
node pages/dining/service_card_lifecycle_adversarial.test.cjs
```
- **100+ 个自动化测试用例全绿通过**（包含 Jest/Node 风格单元测试、服务呼叫卡片对抗验证套件与真实录音生命周期压力测试）；
- ESLint 代码静态检查 0 错误、0 警告；
- 深度覆盖：Customer Copilot 现代卡片抽屉交互、Action Trace 具身步骤动态格式化与渲染、购物车弹跳动效（`@keyframes cartBadgeBounce`）、自动提交点单闭环（`/customer/session/order/submit`）与点单批次状态卡片催单/退单交互。

---

## 3. GitHub Actions CI/CD 流水线守护
项目在 `.github/workflows/ci.yml` 中建立了云端自动化门禁：
1. **`backend-test`**：基于 Temurin JDK 17、MySQL 8.0 与 Qdrant 服务容器，自动初始化 `schema-mysql.sql` 与 `data-mysql.sql`，执行 `mvn -B verify`。
2. **`frontend-build`**：Node.js 20 环境下执行 `npm ci` -> `npm run lint` -> `npm run build`。
3. **`miniprogram-lint`**：Node.js 20 环境下执行 `npm install` -> `npm run lint` -> `npm test`。

---

## 4. 核心业务与财务对账核验
在项目根目录运行对账核验：
```bash
python scratch/test_e2e_reconciliation.py
```
核验项目包含：
1. **管理端核心营收等式**：总出餐销售额 `¥4800.00` = 实收净营业额 `¥4623.00` + 跑单损失 `¥177.00`；
2. **服务员个人创收分布**：阿强 `¥2797.00` + 小李 `¥2003.00` = `¥4800.00`（100% 对齐）；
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
