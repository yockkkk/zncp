# 智味AI——API 接口速查手册

> 完整交互式文档见 Swagger UI: `http://<host>:8080/swagger-ui/index.html` (或 `/doc.html`)

所有接口响应统一采用规范 JSON 结构：
```json
{ 
  "code": 200, 
  "message": "ok", 
  "data": { ... } 
}
```

需鉴权的接口请在 HTTP 请求头携带：
`Authorization: Bearer <jwt_token>`

---

## 目录
1. [认证与账户模块 `/api/auth/**`](#1-认证与账户模块-apiauth)
2. [顾客堂食与点单会话 `/api/customer/session/**`](#2-顾客堂食与点单会话-apicustomersession)
3. [服务员工作台与点单管理 `/api/waiter/**`](#3-服务员工作台与点单管理-apiwaiter)
4. [餐桌全景与清台管理 `/api/owner/tables/**` & `/api/waiter/tables/**`](#4-餐桌全景与清台管理-apiownertables--apiwaitertables)
5. [店主管理与数字化营收 `/api/owner/**`](#5-店主管理与数字化营收-apiowner)
6. [菜品与向量知识库 `/api/owner/dishes/**`](#6-菜品与向量知识库-apiownerdishes)
7. [文件上传与多媒体 `/api/upload`](#7-文件上传与多媒体-apiupload)
8. [WebSocket 实时通讯协议 `/ws/waiter`](#8-websocket-实时通讯协议-wswaiter)

---

## 1. 认证与账户模块 `/api/auth/**`

| Method | Path | 权限 | 业务说明 |
|---|---|---|---|
| POST | `/api/auth/login` | 公开 | 用户名密码登录（支持 OWNER / WAITER） |
| POST | `/api/auth/wx-login` | 公开 | 微信小程序一键登录（code 换取 openid 并签发 JWT） |
| POST | `/api/auth/register` | OWNER | 店主创建新服务员账号 |

#### 示例: 账号密码登录
```bash
curl -X POST http://localhost:8080/api/auth/login   -H "Content-Type: application/json"   -d '{"username":"admin","password":"admin123"}'
```

---

## 2. 顾客堂食与点单会话 `/api/customer/session/**`

微信小程序端顾客扫码就餐、语音偏好采集、智能配餐与自助结账全链路。

| Method | Path | 权限 | 业务说明 |
|---|---|---|---|
| POST | `/api/customer/session/bind` | 公开 | 扫码绑定桌台并建立就餐会话（餐桌状态确立为 `1 OCCUPIED`） |
| POST | `/api/customer/session/voice-text` | 公开 | 提交文字偏好或语音转写文本，Agent 0 解析抽取多维标签 |
| POST | `/api/customer/session/voice` | 公开 | 上传语音音频文件（SenseVoice 智能转写并抽取标签） |
| POST | `/api/customer/session/tags/reset` | 公开 | 重置当前会话偏好标签，支持重新输入 |
| POST | `/api/customer/session/recommend/trigger` | 公开 | 触发 5-Agent 推荐管线，生成个性化推荐菜单与话术 |
| POST | `/api/customer/session/order/submit` | 公开 | 勾选推荐菜品后提交点单（硬性锁定餐桌占用状态 1、扣减库存、推送到服务员工作台） |
| POST | `/api/customer/session/checkout` | 公开 | 顾客在线结账（菜品全 SERVED 后方可买单，餐桌物理持久化置为 `2 DIRTY`，保留会话引用，广播 `TABLE_DIRTY`） |
| GET | `/api/customer/session/status` | 公开 | 查询当前会话阶段与各批次订单进度（`ORDERING` / `PENDING` / `COOKING` / `SERVED` / `CHECKED_OUT`） |
| GET | `/api/customer/session/dishes` | 公开 | 获取全店菜品分类列表（按分类分组，供自选加菜） |

#### 示例: 顾客提交点单
```bash
curl -X POST http://localhost:8080/api/customer/session/order/submit   -H "Content-Type: application/json"   -d '{
    "sessionId": "sess_live_20260916_001",
    "openid": "wx_user_123",
    "items": [
      {"dishId": 9, "name": "番茄炒蛋", "price": 16.0, "quantity": 1}
    ]
  }'
```

---

## 3. 服务员工作台与点单管理 `/api/waiter/**`

| Method | Path | 权限 | 业务说明 |
|---|---|---|---|
| GET | `/api/waiter/orders` | WAITER | 获取堂食点单列表（支持 `status` 过滤：`PENDING`/`CONFIRMED`/`SERVED`/`COMPLETED`/`CANCELLED`/`ALL`，解除截断支持至 500 条） |
| PUT | `/api/waiter/orders/{id}/status` | WAITER | 订单状态流转（`CONFIRMED` 制作中 / `SERVED` 完成上菜 / `CANCELLED` 取消回补库存） |
| GET | `/api/waiter/orders/session/{sessionId}` | WAITER | 查询指定会话的所有点单批次明细 |
| POST | `/api/waiter/recommend` | WAITER | 服务员端 5-Agent 智能推荐（标签 + 现场场景图片） |
| POST | `/api/waiter/recommend/voice` | WAITER | 服务员端语音输入推荐（Agent 0 + 5-Agent） |
| GET | `/api/waiter/customer/profile` | WAITER | 根据手机号查询熟客长期口味偏好轨迹与忌口 |
| GET | `/api/waiter/history` | WAITER | 服务员个人推荐历史记录 |
| GET | `/api/waiter/history/{id}` | WAITER | 单条推荐记录详情与采纳分析 |
| POST | `/api/waiter/feedback/{recordId}` | WAITER | 提交推荐菜品采纳结果 |
| GET | `/api/waiter/revenue` | WAITER | 查询服务员本人累计出餐营业额与服务单数 |

---

## 4. 餐桌全景与清台管理 `/api/owner/tables/**` & `/api/waiter/tables/**`

| Method | Path | 权限 | 业务说明 |
|---|---|---|---|
| GET | `/api/owner/tables` | OWNER/WAITER | 获取全店餐桌列表（**强一致性保障**：反查未结活动单与活跃会话，动态保真为 `1 OCCUPIED` 并自愈纠偏） |
| GET | `/api/owner/tables/{id}` | OWNER/WAITER | 获取单张餐桌详情与当前会话绑定信息 |
| POST | `/api/owner/tables` | OWNER | 新建餐桌 |
| PUT | `/api/owner/tables/{id}` | OWNER | 修改餐桌信息（桌号等） |
| DELETE | `/api/owner/tables/{id}` | OWNER | 删除餐桌 |
| POST | `/api/owner/tables/{id}/clean` | OWNER/WAITER | **完成清台**：桌台恢复 `0 IDLE`，解除会话引用，关联订单终态确立为 `COMPLETED` |
| POST | `/api/owner/tables/{id}/reset` | OWNER | 一键清台重置餐桌（取消残留活动单） |
| POST | `/api/owner/tables/init-default` | OWNER | 一键初始化标准餐桌体系 (A01 - V01) |
| GET | `/api/owner/tables/{id}/qrcode` | OWNER | 获取/生成桌台专用小程序菊花码 |
| GET | `/api/waiter/tables` | WAITER | 服务员工作台就餐全景监控列表 |
| POST | `/api/waiter/tables/{id}/clean` | WAITER | 服务员端【完成清台】接口 |
| POST | `/api/waiter/tables/{id}/abnormal-clear` | WAITER | **异常清台**（跑单/现场换桌未结等登记，记录未付损失） |
| GET | `/api/owner/tables/abnormal-clear/logs` | OWNER | 查看全店异常清台与跑单损失监控日志 |

---

## 5. 店主管理与数字化营收 `/api/owner/**`

| Method | Path | 权限 | 业务说明 |
|---|---|---|---|
| GET | `/api/owner/analytics/overview` | OWNER | 核心营收看板（总销售额、实收营业额、跑单损失金额、热门菜品、服务员业绩排行榜） |
| GET | `/api/owner/records` | OWNER | 全局推荐记录溯源（多维过滤：时间、服务员、采纳状态） |
| GET | `/api/owner/records/{id}` | OWNER | 推荐记录画像与智能分析明细 |
| GET | `/api/owner/staff` | OWNER | 员工列表与账号状态 |
| POST | `/api/owner/staff` | OWNER | 添加服务员账号 |
| PUT | `/api/owner/staff/{id}/status` | OWNER | 启用/禁用员工账号 |
| DELETE | `/api/owner/staff/{id}` | OWNER | 删除员工账号 |

> 📌 **核心财务对账等式**：
> $$\text{总销售额 (¥4800.00)} = \text{阿强 (¥2797.00)} + \text{小李 (¥2003.00)}$$
> $$\text{总销售额 (¥4800.00)} - \text{跑单异常损失 (¥177.00)} = \text{实收营业额 (¥4623.00)}$$

---

## 6. 菜品与向量知识库 `/api/owner/dishes/**`

| Method | Path | 权限 | 业务说明 |
|---|---|---|---|
| GET | `/api/owner/dishes` | OWNER | 查询全店菜品（含库存、价格、营养、上下架状态与向量状态） |
| GET | `/api/owner/dishes/{id}` | OWNER | 获取单个菜品详情 |
| POST | `/api/owner/dishes` | OWNER | 添加新菜品（自动触发 1024 维 Embedding 构建并入库 Qdrant） |
| PUT | `/api/owner/dishes/{id}` | OWNER | 编辑菜品属性或切换上下架状态 |
| DELETE | `/api/owner/dishes/{id}` | OWNER | 删除菜品并同步清空向量索引 |
| POST | `/api/owner/dishes/vector/batch-rebuild` | OWNER | 全量重新生成所有在架菜品的向量索引 |
| POST | `/api/owner/dishes/{id}/vector/rebuild` | OWNER | 单菜品重新构建向量索引 |

---

## 7. 文件上传与多媒体 `/api/upload`

| Method | Path | 权限 | 业务说明 |
|---|---|---|---|
| POST | `/api/upload` | 登录用户 | 上传图片到阿里云 OSS（或本地 Mock 存储），返回可公开访问的 URL |

---

## 8. WebSocket 实时通讯协议 `/ws/waiter`

- **协议标准**：WebSocket + STOMP
- **连接端点**：`ws://<host>:8080/ws/waiter` (原生 WebSocket) 或 `http://<host>:8080/ws/waiter` (SockJS 兜底)
- **客户端订阅频道**：`/topic/store/{storeId}/waiters`
- **消息 Payload 格式**：
```json
{
  "type": "TABLE_DIRTY",
  "storeId": 1,
  "tableId": 2,
  "tableNumber": "A02",
  "sessionId": "sess_live_20260916_001",
  "message": "A02 桌 顾客已结账，请前往清桌！",
  "timestamp": "2026-09-16T18:40:00"
}
```

### 广播事件类型清单：
1. `CUSTOMER_ORDER`：顾客提交新批次点单，服务员端收到语音/振动提醒并刷新订单列表；
2. `TABLE_DIRTY`：顾客结账买单，餐桌转为待清理，服务员端高亮提示【完成清台】；
3. `ORDER_STATUS_UPDATE`：订单状态更新（接单/出餐/取消/完成）；
4. `RECOMMENDATION_READY`：顾客就餐会话 AI 推荐菜单已生成就绪。
