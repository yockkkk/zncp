# 智味AI——Web 管理后台工程说明

## 技术栈
- Vue 3 (Composition API)
- Vite 7.0
- Element Plus
- Pinia / Vue Router
- Axios / WebSocket

## 页面模块概览
1. **餐桌与桌码管理 (`TableManageView.vue`)**：
   - 实时餐桌全景管理，动态一致性自愈保真；
   - 支持空闲、就餐中、待清理状态清晰展示；
   - 桌台菊花码生成与展示、完成清台、一键清台重置与异常清台日志回溯。
2. **点单中心 (`WaiterOrdersView.vue`)**：
   - 实时接收顾客点单卡片；
   - 提供全部、待备菜、制作中、就餐中、已完成、已取消多状态过滤单选 Tab；
   - 接单制作、完成上菜、订单取消（库存自动释放）全生命周期流转。
3. **5-Agent 智能推荐工作台 (`WaiterRecommendView.vue`)**：
   - 服务员端手工标签面板 + 场景图片多模态输入；
   - 5 Agent 协同推荐，高毛利重排序与推介话术输出；
   - 采纳打钩反馈与库存扣减。
4. **店主数字化营收看板 (`OwnerDashboardView.vue`)**：
   - 核心财务总览：总销售额、实收营业额、跑单未付损失金额；
   - 服务员出餐业绩排行榜、热门菜品销量榜。
5. **菜品与向量知识库 (`DishManageView.vue`)**：
   - 菜品增删改查、价格与毛利率维护、上下架状态切换；
   - 1024 维 Qdrant 向量批量重建与单菜品重建。
6. **顾客与消费溯源中心 (`CustomerTraceView.vue`)**：
   - 留资顾客画像档案、历史累计消费与最近就餐桌位；
   - 穿透溯源订单明细、同桌同行人穿透关联、明确支付状态；
   - 异常清台跑单订单复盘卡片（责任服务员、损失金额、清台原因）。
7. **菜品风味标签自进化画像 (`DishEvolutionView.vue`)**：
   - 菜品成熟期判断（冷启动防护）、14天半衰期衰减正负风味标签；
   - 主厨调优改良建议列表与在线处理闭环（RESOLVED）。
8. **员工与服务员账号管理 (`StaffManageView.vue`)**：
   - 全店员工与服务员列表管理；
   - 管理员在线重置服务员密码与账号启用/禁用切换。

## 开发与构建
```bash
npm install
npm run dev    # 本地启动 http://localhost:5173
npm run lint   # ESLint 检查 (0 错误 0 警告)
npm run build  # 生产环境打包
```
