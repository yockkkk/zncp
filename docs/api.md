# 智味AI · API 接口速查手册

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
2. [顾客堂食、开台校验与消费历史 `/api/customer/**`](#2-顾客堂食开台校验与消费历史-apicustomer)
3. [三端 Copilot 智能助手接口 `/api/*/copilot/**`](#3-三端-copilot-智能助手接口-apicopilot)
4. [顾客就餐后评价与多智能体动态演化 `/api/customer/reviews/**` & `/api/owner/dishes/evolution/**`](#4-顾客就餐后评价与多智能体动态演化)
5. [主厨调优改良与菜品异常预警 `/api/owner/dishes/anomalies/**`](#5-主厨调优改良与菜品异常预警)
6. [服务员工作台与点单调度 `/api/waiter/**`](#6-服务员工作台与点单调度-apiwaiter)
7. [餐桌全景与异常清台审计 `/api/owner/tables/**` & `/api/waiter/tables/**`](#7-餐桌全景与异常清台审计)
8. [店主数字化经营大屏与对账 `/api/owner/**`](#8-店主数字化经营大屏与对账-apiowner)
9. [顾客留资档案与消费穿透溯源 `/api/owner/customers/**`](#9-顾客留资档案与消费穿透溯源-apiownercustomers)
10. [员工与服务员账号安全管理 `/api/owner/staff/**`](#10-员工与服务员账号安全管理-apiownerstaff)
11. [菜品与向量知识库 `/api/owner/dishes/**`](#11-菜品与向量知识库-apiownerdishes)
12. [WebSocket STOMP 实时通讯协议 `/ws/waiter`](#12-websocket-stomp-实时通讯协议-wswaiter)

---

## 1. 认证与账户模块 `/api/auth/**`

| Method | Path | 权限 | 业务说明 |
|---|---|---|---|
| POST | `/api/auth/login` | 公开 | 用户名密码登录（支持 OWNER / WAITER，服务员必须使用管理员分派账号） |
| POST | `/api/auth/wx-login` | 公开 | 微信小程序一键登录（code 换取 openid 并签发 JWT，一律归为 CUSTOMER 权限） |
| POST | `/api/auth/register` | OWNER | 店主创建新服务员账号 |

#### 示例: 账号密码登录
```bash
curl -X POST http://localhost:8080/api/auth/login \
  -H "Content-Type: application/json" \
  -d '{"username":"admin","password":"admin123"}'
```

---

## 2. 顾客堂食、开台校验与消费历史 `/api/customer/**`

微信小程序端顾客扫码就餐、开台前置强校验（1-10人）、语音偏好采集、智能配餐、自助结账及个人消费流水查阅。

| Method | Path | 权限 | 业务说明 |
|---|---|---|---|
| POST | `/api/customer/session/bind` | 公开 | 扫码绑定桌台并建立就餐会话（**强前置校验：必须指定 1-10 人就餐人数 `partySize`**，餐桌确立为 `1 OCCUPIED`；**跨桌防呆拦截**：顾客在其他桌有进行中未结账单时拦截开台） |
| GET | `/api/customer/session/active` | 公开 | **查询顾客当前进行中活跃就餐会话**（传入 `openid` 与 `storeId`，返回未结账会话及桌单详情，支持冷启动断点自动恢复与重进保活） |
| POST | `/api/customer/session/voice-text` | 公开 | 提交文字偏好或语音转写文本，Agent 0 解析抽取多维标签 |
| POST | `/api/customer/session/voice` | 公开 | 上传语音音频文件（DashScope `paraformer-v2` 语音转写并抽取标签） |
| POST | `/api/customer/session/tags/reset` | 公开 | 重置当前会话偏好标签，支持重新输入 |
| POST | `/api/customer/session/recommend/trigger` | 公开 | 触发多智能体推荐管线（Agent 1~5），生成个性化推荐菜单与话术 |
| POST | `/api/customer/session/order/submit` | 公开 | 勾选推荐菜品后提交点单（**未绑定桌台或人数未确定时拒绝下单**，扣减库存，推送至服务员端） |
| POST | `/api/customer/session/checkout` | 公开 | **顾客微信支付结账**（仅限微信在线付款完成实收，废除线下现金与前台码；菜品全 SERVED 后方可买单，订单支付状态更新为 `PAID`，餐桌物理持久化置为 `2 DIRTY`，广播 `TABLE_DIRTY`，清理活跃就餐单进入历史订单） |
| GET | `/api/customer/session/status` | 公开 | 查询当前会话阶段与各批次订单进度（`ORDERING`/`PENDING`/`COOKING`/`SERVED`/`CHECKED_OUT`） |
| GET | `/api/customer/session/dishes` | 公开 | 获取全店菜品分类列表（按分类分组，供自选加菜） |
| GET | `/api/customer/tables` | 公开 | **顾客端实时餐桌占用查询**（返回大厅与VIP各桌台实时状态 0:空闲/1:就餐中/2:待清台，支持标识当前顾客本人就餐桌台免拦截恢复） |
| GET | `/api/customer/orders/history` | 公开 | **顾客查阅个人消费历史**（传入 `openid` 与 `storeId`，按时间倒序返回个人全部历史就餐订单、菜品明细、支付状态与评价入口） |

---

## 3. 三端 Copilot 智能助手接口 `/api/*/copilot/**`

智味AI三端全覆盖的对话即操作与多轮澄清中枢。

### 3.1 顾客端 Customer Copilot
| Method | Path | 权限 | 业务说明 |
|---|---|---|---|
| POST | `/api/customer/copilot/chat` | 公开 | 自然语言点菜、增减调量、查购物车、查出餐催单、店内服务、买单引导、多轮槽位澄清及越界拒答 |
| POST | `/api/customer/copilot/dish-return-request` | 公开 | 后厨防卫拦截后生成的退菜申请，推送至服务员端审批 |

#### 示例请求: 顾客要求减份数
```json
{
  "sessionId": "sess_20260916_001",
  "message": "10多个人点菜点多了，帮我减5份五花肉",
  "cart": [
    {"dishId": 102, "name": "精品五花肉", "price": 32.0, "quantity": 8}
  ]
}
```

### 3.2 服务员端 Waiter Copilot
| Method | Path | 权限 | 业务说明 |
|---|---|---|---|
| POST | `/api/waiter/copilot/command` | WAITER | 服务员自然语言/语音指令解析执行（查台、加急催单、跨桌换桌、清台释放、异常清台审批、出餐业绩统计） |
| POST | `/api/waiter/copilot/transfer-table` | WAITER | 换桌调度执行（会话与未完结点单原子迁移） |
| POST | `/api/waiter/copilot/audit-dish-return` | WAITER | 审核顾客退菜申请（批准回补库存/拒绝记录原因） |
| POST | `/api/waiter/copilot/rush-order` | WAITER | 加急向后厨广播指定桌位未上菜催单通知 |

### 3.3 店主端 Owner BI Copilot
| Method | Path | 权限 | 业务说明 |
|---|---|---|---|
| POST | `/api/owner/copilot/chat` | OWNER | 店主自然语言经营问答，输出思考过程手风琴、生成式UI组件（图表/词云/指标卡）与全站带参深链接 |

---

## 4. 顾客就餐后评价与多智能体动态演化

| Method | Path | 权限 | 业务说明 |
|---|---|---|---|
| POST | `/api/customer/reviews` | 公开 | 顾客就餐后提交菜品评价（触发 Agent A1 降噪 -> Agent A2 标签抽取 -> Agent A3 14天半衰期衰减演化 -> Agent A4 异常预警闭环） |
| GET | `/api/customer/reviews/session/{sessionId}` | 公开 | 查询指定就餐会话下所有菜品的已评状态与评语 |
| GET | `/api/owner/dishes/evolution/{dishId}` | OWNER | 查询指定菜品的动态风味画像（成熟度、近7天提及数、半衰期衰减正负标签列表） |
| GET | `/api/owner/dishes/evolution/batch` | OWNER | 批量获取全店菜品的动态标签摘要与演化状态 |

---

## 5. 主厨调优改良与菜品异常预警

| Method | Path | 权限 | 业务说明 |
|---|---|---|---|
| GET | `/api/owner/dishes/anomalies` | OWNER | 查询全店或指定菜品的异常监测日志（负向激增、评分骤降、口味漂移及主厨建议） |
| PUT | `/api/owner/dishes/anomalies/{id}/resolve` | OWNER | 标记主厨调优改良建议为已处理（RESOLVED），录入配方调优说明 |

---

## 6. 服务员工作台与点单调度 `/api/waiter/**`

| Method | Path | 权限 | 业务说明 |
|---|---|---|---|
| GET | `/api/waiter/orders` | WAITER | 获取堂食点单列表（支持 `status` 过滤：`PENDING`/`CONFIRMED`/`SERVED`/`COMPLETED`/`CANCELLED`/`ALL`） |
| PUT | `/api/waiter/orders/{id}/status` | WAITER | 订单状态流转（`CONFIRMED` 制作中 / `SERVED` 完成上菜 / `CANCELLED` 取消回补库存） |
| POST | `/api/waiter/tables/{id}/clean` | WAITER | 完成餐桌清台（桌台从 `2 DIRTY` 释放为 `0 IDLE`，订单确立为 `COMPLETED`） |
| GET | `/api/waiter/recommend/revenue` | WAITER | **服务员出餐营业额与单数统计**（与订单事件源及管理端看板绝对收敛对齐，统计 `SERVED`/`COMPLETED` 出餐流水） |


---

## 7. 餐桌全景与异常清台审计

| Method | Path | 权限 | 业务说明 |
|---|---|---|---|
| GET | `/api/owner/tables` | OWNER/WAITER | 获取全店餐桌全景状态列表（0空闲、1就餐中、2待清理，附带活跃会话与自愈保障） |
| POST | `/api/owner/tables/{id}/reset` | OWNER | 强制重置桌台状态为空闲 0（清理异常卡死会话） |
| POST | `/api/owner/tables/{id}/abnormal-clear` | OWNER/WAITER | 审批异常清台（登记逃单跑单/现场换桌未结，追溯损失金额 ¥128.00 基准） |
| GET | `/api/owner/tables/abnormal-clear-logs` | OWNER | 查阅异常清台损失审计日志与明细摘要 |
| GET | `/api/owner/tables/abnormal-clear-summary` | OWNER | 获取异常清台损失聚合看板（损失总额、原因分布） |

---

## 8. 店主数字化经营大屏与对账 `/api/owner/**`

| Method | Path | 权限 | 业务说明 |
|---|---|---|---|
| GET | `/api/owner/analytics/revenue-summary`（或 `/analytics/overview`） | OWNER | 获取全店营收对账看板。严格遵循四元财务守恒：`总出餐流水 (totalRevenue)` = `实收营业额 (actualPaidRevenue)` + `在桌待付 (unpaidActiveRevenue)` + `异常清台损失 (abnormalLossAmount)`。出餐计入总流水与待付，顾客微信支付买单后转入实收。 |
| GET | `/api/owner/analytics/waiter-performance` | OWNER | 获取服务员出餐量、采纳率、创收贡献及责任统计 |
| GET | `/api/owner/analytics/top-dishes` | OWNER | 获取出餐量 TOP 10 菜品明细与销售额占比 |

---

## 9. 顾客留资档案与消费穿透溯源 `/api/owner/customers/**`

| Method | Path | 权限 | 业务说明 |
|---|---|---|---|
| GET | `/api/owner/customers` | OWNER | 分页获取留资顾客画像列表（包含 OpenID、脱敏解密手机号/真实姓名、饮食禁忌偏好、历史累计消费与最近就餐桌位） |
| GET | `/api/owner/customers/{openid}/orders` | OWNER | **穿透溯源顾客历史所有订单**（深度联合同桌同行人 `dining_session_member`、明确支付状态、异常清台挂账追溯及责任服务员） |

---

## 10. 员工与服务员账号安全管理 `/api/owner/staff/**`

| Method | Path | 权限 | 业务说明 |
|---|---|---|---|
| GET | `/api/owner/staff` | OWNER | 获取全店员工与服务员列表（工号、姓名、角色、关联手机号、账号启用状态） |
| PUT | `/api/owner/staff/{id}/password` | OWNER | **管理员重置服务员密码**（支持店主在线重置员工登录密码，即时 BCrypt 加密生效） |
| PUT | `/api/owner/staff/{id}/status` | OWNER | 员工账号状态启用或停用（禁用后禁止登录服务员移动工作台） |

---

## 11. 菜品与向量知识库 `/api/owner/dishes/**`

| Method | Path | 权限 | 业务说明 |
|---|---|---|---|
| GET | `/api/owner/dishes` | OWNER | 菜品知识库分页列表（支持分类、口味、上下架状态查询） |
| POST | `/api/owner/dishes` | OWNER | 新增菜品（录入价格、营养成分、毛利率 `gross_margin`、配方及标签） |
| PUT | `/api/owner/dishes/{id}` | OWNER | 修改菜品信息（更新后自动标记 `vector_status=0` 待同步） |
| DELETE | `/api/owner/dishes/{id}` | OWNER | 下架或删除菜品 |
| POST | `/api/owner/dishes/{id}/vector` | OWNER | 单品语义向量重建（调用 DashScope 生成 1024 维向量写入 Qdrant） |
| POST | `/api/owner/dishes/vectors/batch` | OWNER | 全量菜品语义向量批量重建与知识库更新 |

---

## 12. WebSocket STOMP 实时通讯协议 `/ws/waiter`

端点：`ws://<host>:8080/ws/waiter` (基于 SockJS + STOMP)

### 订阅主题
- `/topic/store/{storeId}/waiters`：接收全店实时广播通知：
  - `CUSTOMER_ORDER`：新顾客点单提醒
  - `TABLE_DIRTY`：结账完毕待清理提示（服务员工作台常驻高亮）
  - `DISH_RUSH`：后厨催单加急通知
  - `TABLE_TRANSFER`：顾客跨桌换桌同步事件
  - `DISH_RETURN_REQUEST`：顾客退菜申请待审批
  - `DISH_RETURN_AUDIT_RESULT`：退菜审批结果广播
