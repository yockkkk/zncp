# 智能餐饮推荐系统 · 架构与技术方案

---

## 图一：三端全景拓扑图

```mermaid
flowchart LR
  subgraph 客户端接入层
    OwnerWeb[店主 Web<br/>Vue 3 + Vite<br/>菜品知识库 / 数字化营收看板]
    WaiterWeb[服务员 Web<br/>Vue 3 + Vite<br/>点单中心 / 餐桌全景监控 / 5-Agent推荐]
    WaiterMini[服务员小程序<br/>微信原生<br/>移动接单 / 结账清台提醒 / 业绩统计]
    CustomerMini[顾客就餐小程序<br/>微信原生<br/>扫码入桌 / 语音偏好 / 智能点单 / 自助结账]
  end

  subgraph 后端核心服务
    Spring[Spring Boot 3.2.5 (Java 17)<br/>• 6-Agent 推荐管线调度引擎<br/>• 餐桌-会话-订单生命周期状态机<br/>• 动态强一致性保真与自愈引擎<br/>• WebSocket STOMP 事件推送]
    MySQL[(MySQL 8<br/>• store_table 餐桌<br/>• dining_session 就餐会话<br/>• waiter_notification_event 点单事件<br/>• dish 菜品 / record 推荐记录)]
    Qdrant[(Qdrant 向量数据库<br/>1024 维菜品语义向量)]
  end

  subgraph 外部 AI 与开放平台
    SenseVoice[DashScope SenseVoice<br/>毫秒级语音转写识别]
    VLMax[DashScope Qwen-VL-Max<br/>视觉多模态场景理解]
    Embed[DashScope text-embedding-v3<br/>1024 维菜品语义 Embedding]
    DeepSeek[DeepSeek LLM<br/>高毛利加权重排序 & AI 话术生成]
    OSS[阿里云 OSS<br/>场景图片与多媒体存储]
    WX[微信开放平台 API<br/>jscode2session / 小程序菊花码]
  end

  OwnerWeb -- JWT REST /api --> Spring
  WaiterWeb -- JWT REST /api --> Spring
  WaiterMini -- WebSocket STOMP /ws/waiter --> Spring
  WaiterMini -- JWT REST /api --> Spring
  CustomerMini -- REST /api --> Spring
  CustomerMini -- wx.login --> WX
  WX -- openid --> Spring
  Spring --- MySQL
  Spring --- Qdrant
  Spring -- 语音识别 --> SenseVoice
  Spring -- 视觉感知 --> VLMax
  Spring -- 菜品检索 --> Embed
  Spring -- 重排与话术 --> DeepSeek
  Spring -- 场景存储 --> OSS
```

---

## 图二：餐桌-会话-订单生命周期强一致性与结账清台闭环时序图

```mermaid
sequenceDiagram
  autonumber
  actor 顾客 as 顾客 (小程序)
  participant 后端 as Spring Boot 核心引擎
  participant 数据库 as MySQL 持久化
  actor 服务员 as 服务员 (小程序/Web)

  Note over 顾客,服务员: 1. 扫码入座与点单即占用
  顾客->>后端: POST /api/customer/session/bind (扫码入座)
  后端->>数据库: 创建 session (ACTIVE), store_table status=1 (OCCUPIED)
  顾客->>后端: POST /order/submit (提交点单)
  后端->>数据库: 强制确保 table status=1, 插入 order (PENDING)
  后端-->>服务员: WebSocket 广播 CUSTOMER_ORDER

  Note over 顾客,服务员: 2. 后厨接单与出餐就餐
  服务员->>后端: PUT /orders/{id}/status (CONFIRMED) -> 制作中
  服务员->>后端: PUT /orders/{id}/status (SERVED) -> 就餐中 · 菜品已上齐
  后端->>数据库: 更新订单为 SERVED (所有菜齐，就餐中)

  Note over 顾客,服务员: 3. 在线结账与待清提醒 (物理持久化)
  顾客->>后端: POST /checkout (在线买单)
  Note over 后端: 校验所有批次菜品已全部 SERVED
  后端->>数据库: session 设为 PAID, table 设为 2 (DIRTY, 待清理), 严格保留 currentSessionId
  后端-->>服务员: WebSocket 广播 TABLE_DIRTY (振动 + Toast 提醒)
  Note over 服务员: 服务员工作台常驻高亮展示【完成清台】按钮

  Note over 顾客,服务员: 4. 服务员清台与桌台释放闭环
  服务员->>后端: POST /waiter/tables/{id}/clean (点击【完成清台】)
  后端->>数据库: 关联订单确立为 COMPLETED (已完成 · 结账离店)
  后端->>数据库: session 设为 COMPLETED, table 设为 0 (IDLE, 空闲), currentSessionId 置空
  后端-->>服务员: 桌台恢复空闲，可接待下一桌新客
```

---

## 图三：订单生命周期五态流转状态机

```mermaid
stateDiagram-v2
  [*] --> PENDING: 顾客提交点单 (硬性锁定餐桌 status=1 OCCUPIED)
  PENDING --> CONFIRMED: 服务员工作台接单 (后厨烹饪制作中)
  PENDING --> CANCELLED: 取消订单
  CONFIRMED --> SERVED: 服务员送餐完毕 (就餐中 · 菜品已上齐)
  CONFIRMED --> CANCELLED: 取消订单 (自动回补菜品库存)
  SERVED --> COMPLETED: 顾客买单且服务员清台 (已完成 · 结账离店)
  CANCELLED --> [*]
  COMPLETED --> [*]
```

---

## 图四：餐桌状态机与强一致性自愈机制

```mermaid
stateDiagram-v2
  state "0: IDLE (空闲)" as IDLE
  state "1: OCCUPIED (就餐中)" as OCCUPIED
  state "2: DIRTY (待清理)" as DIRTY

  [*] --> IDLE
  IDLE --> OCCUPIED: 顾客扫码入座 / 点单提交 (点单即占用)
  OCCUPIED --> DIRTY: 顾客在线买单结账 (保留当前会话引用)
  OCCUPIED --> IDLE: 服务员一键重置 / 异常清台
  DIRTY --> IDLE: 服务员点击【完成清台】 (流转订单为 COMPLETED, 释放桌台)

  note right of OCCUPIED
    动态强一致性与自愈：
    查询桌台时若存在未结订单或活跃会话，
    系统强制返回 OCCUPIED 并自愈回写数据库，
    彻底根除状态倒挂。
  end note
```

---

## 图五：实体关系模型 (ER Diagram)

```mermaid
erDiagram
  store ||--o{ store_table : "owns"
  store ||--o{ dish : "manages"
  store ||--o{ sys_user : "employs"
  
  store_table ||--o{ dining_session : "hosts"
  dining_session ||--o{ dining_session_member : "includes"
  dining_session ||--o{ waiter_notification_event : "places"
  
  recommendation_record ||--o{ recommendation_feedback : "generates"
  dish ||--o{ recommendation_feedback : "evaluates"
  sys_user ||--o{ waiter_notification_event : "handles"
  sys_user ||--o{ recommendation_feedback : "serves"

  store_table {
    bigint id PK
    bigint store_id FK
    varchar table_number
    tinyint status "0=IDLE, 1=OCCUPIED, 2=DIRTY"
    varchar current_session_id
    varchar qr_code_url
  }

  dining_session {
    varchar id PK "sessionId"
    bigint store_id FK
    bigint table_id FK
    varchar status "ACTIVE, PAID, COMPLETED, ABNORMAL_CLEARED"
    text accumulated_tags_json
    tinyint is_recommendation_ready
    bigint recommendation_record_id
  }

  waiter_notification_event {
    bigint id PK "orderId"
    bigint store_id FK
    varchar event_type "CUSTOMER_ORDER, TABLE_DIRTY"
    varchar status "PENDING, CONFIRMED, SERVED, COMPLETED, CANCELLED"
    bigint waiter_id FK
    varchar session_id FK
    text payload_json
  }

  recommendation_feedback {
    bigint id PK
    bigint record_id FK
    bigint waiter_id FK
    bigint adopted_dish_id FK
    int quantity
    varchar status "PENDING, CONFIRMED, SERVED, COMPLETED, CANCELLED"
  }

  dish {
    bigint id PK
    varchar name
    decimal price
    int stock
    tinyint status "1=active, 0=inactive"
    decimal gross_margin "毛利率"
  }
```
