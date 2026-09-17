# 智味AI · 开发者调试与测试指南

## 1. 本地环境一键就绪
- **MySQL 8.0**：启动后导入 `food-recommend-backend/src/main/resources/db/schema-mysql.sql` 与 `data-mysql.sql`；
- **Qdrant 向量数据库**：`docker run -d -p 6333:6333 qdrant/qdrant`；
- **后端服务**：`cd food-recommend-backend && mvn spring-boot:run`；
- **店主/服务员 Web 端**：`cd food-recommend-frontend && npm run dev`；
- **微信小程序**：微信开发者工具导入 `food-recommend-miniprogram`。

---

## 2. 自动化测试套件

### 后端单元与集成测试
```bash
cd food-recommend-backend

# 执行全部测试用例（含推荐管线、多智能体闭环演化、Copilot 三端中枢与餐桌状态自愈）
mvn test

# 单独执行三端 Copilot 测试集
mvn test "-Dtest=AgentB1CustomerCopilotEngineTest,WaiterCommandParserTest,CustomerAndOwnerCopilotIntegrationTest"

# 单独执行动态演化与主厨预警测试集
mvn test "-Dtest=AgentA3DynamicEvolutionTest,M1AdversarialChallengeTest"
```
测试用例覆盖率：
- **340+ 个单元与集成测试用例** 100% 绿灯；
- 覆盖：6-Agent 推荐排序、Agents A1~A4 评价与半衰期演化、三端 Copilots B1~B3 交互与拦截、餐桌-会话-订单生命周期强一致性、并发乐观锁。

### Web 前端代码检查与构建
```bash
cd food-recommend-frontend
npm run lint
npm run build
```
- 严格遵循 ESLint 0 警告 / 0 错误准则；
- 产物构建在 `dist/` 目录下。

### 微信小程序代码检查与单元测试
```bash
cd food-recommend-miniprogram
npm run lint
npm test
```
- 基于 Jest 的自动化测试套件（23+ 测试用例全绿）；
- 覆盖 Customer Copilot 两阶段行动卡片、Waiter 语音指令分发与全景高亮。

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
