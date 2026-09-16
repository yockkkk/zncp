# 智味AI——开发者调试与测试指南

## 1. 本地环境一键就绪
- **MySQL 8.0**：启动后导入 `food-recommend-backend/src/main/resources/db/schema-mysql.sql` 与 `data-mysql.sql`；
- **Qdrant**：`docker run -d -p 6333:6333 qdrant/qdrant`；
- **后端服务**：`cd food-recommend-backend && mvn spring-boot:run`；
- **Web 前端**：`cd food-recommend-frontend && npm run dev`；
- **微信小程序**：开发者工具导入 `food-recommend-miniprogram`。

## 2. 自动化测试套件
### 后端单元与集成测试
```bash
cd food-recommend-backend
mvn test
```
执行全部 270 个测试用例，覆盖推荐管线、餐桌状态自愈、订单状态流转与并发乐观锁。

### 前端与小程序检查与测试
```bash
# Web 前端
cd food-recommend-frontend
npm run lint
npm run build

# 小程序端
cd food-recommend-miniprogram
npm run lint
npm test
```

## 3. 端到端核心业务链路自动化核验
在项目根目录运行对账核验脚本：
```bash
python scratch/test_e2e_reconciliation.py
```
核验项目包含：
1. 管理端核心营收等式：总销售额 ¥4800.00 = 实收 ¥4623.00 + 跑单损失 ¥177.00；
2. 服务员个人流水之和与看板总销售额 100% 对齐（阿强 ¥2797.00 + 小李 ¥2003.00 = ¥4800.00）；
3. 小程序历史出餐流水无截断显示 ¥4800.00；
4. 餐桌全生命周期与清台流转闭环（扫码占用 → 点单接单 → 出餐上齐 → 结账待清 → 清台释放及订单流转 COMPLETED）。
