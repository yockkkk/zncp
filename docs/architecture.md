# 智味AI · 架构设计与技术方案白皮书

---

## 1. 系统全景拓扑图

```mermaid
flowchart TD
  subgraph Client_Access_Layer["客户端接入层（三端四端点）"]
    CustomerMini["顾客微信小程序<br/>• 扫码开台与语音偏好<br/>• 智能购物车与两阶段卡片<br/>• Customer Copilot 专属管家<br/>• 自助结账与餐后风味评价"]
    WaiterMini["服务员微信小程序<br/>• 移动接单与送餐流转<br/>• 脏台清理与催单处理<br/>• Waiter Copilot 智能调度助手"]
    WaiterWeb["服务员工作台 Web<br/>• 餐桌全景高亮脉冲监控<br/>• 退菜审核与异常清台审批"]
    OwnerWeb["店主数字化决策 Web<br/>• 数字化营收对账与损失追溯<br/>• 菜品动态标签演化画像与词云<br/>• Owner BI Copilot 经营决策大脑"]
  end

  subgraph Service_Core_Layer["后端核心服务层 (Spring Boot 3.2.5 + Java 17)"]
    Gateway["Spring Security + JWT 鉴权 / RBAC 权限隔离"]
    CopilotHub["三端 Copilot 智能中枢<br/>• Agent B1 顾客管家 (五级降级链/12段规则/后厨防卫)<br/>• Agent B2 服务员助手 (WaiterAgentOrchestrator + 9工具/SSE)<br/>• Agent B3 店主BI (BiAgentOrchestrator + 32工具/生成式UI)"]
    MultiAgentEngine["推荐决策多智能体管线<br/>• Agent 0: 语音理解与标签抽取<br/>• Agent 1: 视觉多模态场景感知<br/>• Agent 2: 顾客画像动态合成<br/>• Agent 3: Qdrant 召回与四红线一票否决<br/>• Agent 4: 毛利加权智能重排 (D⊆S校验)<br/>• Agent 5: 场景化推介话术生成"]
    EvolutionEngine["闭环动态演化智能体管线<br/>• Agent A1: 评价降噪与意图过滤<br/>• Agent A2: 规范标签本体归一抽取<br/>• Agent A3: 14天半衰期动态画像演化<br/>• Agent A4: 主厨配方调优与异常预警"]
    StateMachine["餐桌-会话-订单生命周期强一致性状态机"]
    WsHub["WebSocket STOMP 实时事件总线 (/ws/waiter)"]
  end

  subgraph Persistence_Layer["持久化与基础设施"]
    MySQL[("MySQL 8.0 关系数据库 (22张核心表)<br/>• 餐桌/会话/订单/菜品/待审批动作<br/>• 动态标签/评价/主厨预警/DLQ容灾")]
    Qdrant[("Qdrant 向量数据库<br/>1024维菜品语义向量库")]
  end

  subgraph External_AI_Services["外部大模型与基础设施"]
    DashScope["阿里百炼平台<br/>• paraformer-v2 语音转写<br/>• qwen-vl-max 视觉场景感知<br/>• text-embedding-v3 1024维向量编码<br/>• qwen-flash 评价过滤与标签抽取"]
    DeepSeek["DeepSeek LLM<br/>• deepseek-flash JSON Mode 多轮FC编排<br/>• deepseek-flash 智能重排与话术生成"]
    WeChatAPI["微信开放平台 API<br/>jscode2session / 小程序码"]
  end

  CustomerMini -- "REST /api + WebSocket" --> Gateway
  WaiterMini -- "REST /api + STOMP" --> Gateway
  WaiterWeb -- "REST /api + STOMP" --> Gateway
  OwnerWeb -- "REST /api" --> Gateway

  Gateway --> CopilotHub
  Gateway --> MultiAgentEngine
  Gateway --> EvolutionEngine
  Gateway --> StateMachine

  CopilotHub --> MySQL
  CopilotHub --> WsHub
  MultiAgentEngine --> Qdrant
  MultiAgentEngine --> DashScope
  MultiAgentEngine --> DeepSeek
  EvolutionEngine --> MySQL
  EvolutionEngine --> Qdrant
  StateMachine --> MySQL
  StateMachine --> WsHub
```

---

## 2. 闭环协同机制：就餐-评价-动态演化-主厨调优

```mermaid
sequenceDiagram
  autonumber
  actor 顾客 as 顾客 (Customer Mini)
  participant 后端 as Spring Boot 核心服务
  participant 数据库 as MySQL 8.0
  participant 向量库 as Qdrant 向量库
  actor 服务员 as 服务员 (Waiter Mini/Web)
  actor 店主 as 店主 (Owner Web)

  Note over 顾客,服务员: 阶段 1：微信登录、强前置人数绑定与智能点餐
  顾客->>后端: 微信一键登录 (POST /api/auth/wx-login 换取 openid，划归 CUSTOMER 角色)
  顾客->>后端: 扫码入座并确定就餐人数 (POST /customer/session/bind，严格校验 1-10 人)
  后端->>数据库: 确立餐桌状态=1(OCCUPIED) 并持久化 party_size
  顾客->>后端: 吩咐 Copilot：“来一份招牌菜，加2份五花肉”
  后端-->>顾客: 生成两阶段 Action Preview Card（含数量/单价/差价）
  顾客->>后端: 点击确认，提交点单 (POST /customer/session/order/submit，未绑定桌位人数则拦截)
  后端-->>服务员: WebSocket 广播 CUSTOMER_ORDER

  Note over 服务员,顾客: 阶段 2：后厨出餐与在线结账
  服务员->>后端: 订单接单流转为 CONFIRMED -> SERVED
  顾客->>后端: 在线买单结账 (session=PAID, table=2 待清理)
  后端-->>服务员: 广播 TABLE_DIRTY，服务员完成清台 (table=0 空闲)

  Note over 顾客,店主: 阶段 3：就餐评价与多智能体闭环演化
  顾客->>后端: POST /api/customer/reviews 提交菜品评价
  Note over 后端: Agent A1 评价降噪（过滤SPAM/纯服务抱怨，提取纯菜品评价）
  Note over 后端: Agent A2 标签标准化本体对齐（抽取口味/口感/辣度，计算置信度）
  Note over 后端: Agent A3 14天指数半衰期衰减加权计算
  alt 菜品累计有效评价 >= 3条 (进入成熟期)
    后端->>数据库: 动态覆写更新 dish.tags 动态风味标签
    后端->>向量库: 同步重新生成 1024 维 Embedding 并写入 Qdrant
  else 评价数 < 3条 (冷启动保护期)
    后端->>数据库: 状态保持 ACCUMULATING，绝不静默覆写防止冷启动中毒
  end
  Note over 后端: Agent A4 异常监测（负向激增/评分骤降/口味漂移）
  opt 触发异常阈值
    后端->>数据库: 记录 dish_anomaly_log 并生成专家调优改良建议
    后端-->>店主: 推送异常预警横幅与主厨对策
  end
  店主->>后端: 在 Owner Copilot 询问：“分析这两天菜品新增的评论与主厨改良建议”
  后端-->>店主: 呈现动态标签词云与主厨调优对策卡片

  Note over 顾客,店主: 阶段 4：顾客全景穿透溯源与异常清台复盘
  顾客->>后端: GET /api/customer/orders/history 查阅个人全部历史账单与出餐明细
  店主->>后端: GET /api/owner/customers 查阅留资顾客画像档案与累计消费
  店主->>后端: GET /api/owner/customers/{openid}/orders 穿透溯源该顾客及其同桌人全部订单
  后端->>数据库: 深度关联 dining_session_member、waiter_notification_event 与 abnormal_table_clear_log
  后端-->>店主: 明确展示支付状态、责任服务员及异常清台复盘明细（损失 ¥128.00 责任追溯）

  Note over 服务员,店主: 阶段 5：服务员账号分派与密码安全闭环
  店主->>后端: PUT /api/owner/staff/{id}/password 为服务员在线重置密码
  后端->>数据库: BCrypt 加密持久化并即时生效
  服务员->>后端: 凭管理员分派的账号密码登录移动工作台与接单出餐
```

---

## 3. 餐桌-订单生命周期强一致性状态机

### 3.1 餐桌三态流转与自愈机制
```mermaid
stateDiagram-v2
  state "0: IDLE (空闲)" as IDLE
  state "1: OCCUPIED (就餐中)" as OCCUPIED
  state "2: DIRTY (待清理)" as DIRTY

  [*] --> IDLE
  IDLE --> OCCUPIED: 顾客扫码入座 / 提交点单 (强制点单即占用)
  OCCUPIED --> DIRTY: 顾客结账买单 (物理持久化，严格保留会话引用)
  OCCUPIED --> IDLE: 服务员异常清台审批 (追溯跑单损失)
  DIRTY --> IDLE: 服务员点击【完成清台】 (流转订单为 COMPLETED，释放桌台)

  note right of OCCUPIED
    动态强一致性自愈守卫：
    查询餐桌时若存在未结订单或活跃就餐会话，
    系统自动自愈回写数据库为 1(OCCUPIED)，
    彻底杜绝状态倒挂。
  end note
```

### 3.2 订单五态流转状态机
```mermaid
stateDiagram-v2
  [*] --> PENDING: 顾客提交点单 (硬性锁定餐桌占用)
  PENDING --> CONFIRMED: 服务员接单确认 (后厨烹饪制作中)
  PENDING --> CANCELLED: 取消订单
  CONFIRMED --> SERVED: 服务员送餐完毕 (菜品已上齐)
  CONFIRMED --> CANCELLED: 退菜审批同意 (自动回补菜品库存)
  SERVED --> COMPLETED: 顾客买单且服务员清台 (完成离店)
  CANCELLED --> [*]
  COMPLETED --> [*]
```

### 3.3 顾客就餐会话持久化与跨桌防呆机制 (防僵尸单)
```mermaid
flowchart TD
  CustomerReentry["顾客冷启动 / 误退重进小程序"] --> CheckActive["拉取活跃就餐会话<br/>GET /api/customer/session/active"]
  CheckActive --> HasActive{"是否存在未结账活动会话?"}
  HasActive -- 是 --> AutoRestore["自动恢复餐桌上下文<br/>• 恢复桌号与就餐人数<br/>• 恢复未结账单与出餐制作状态<br/>• 直达『我的点单』，支持加菜/结账"]
  HasActive -- 否 --> ShowTablePicker["正常呈现桌台选择列表"]

  AutoRestore --> UserClickOther{"顾客尝试在其他桌位开台?"}
  UserClickOther -- 点击其他桌台 --> ModalBlock["🚫 模态弹窗强拦截<br/>'您在原桌位有进行中订单'<br/>提供【返回原桌】快捷跳转"]
  UserClickOther -- 点击本人所在桌台 --> ExemptPass["🔵 本桌豁免通行<br/>识别 isMyActive，无阻畅行"]

  AutoRestore --> CheckoutPay["顾客在线结账买单<br/>POST /api/customer/session/checkout"]
  CheckoutPay --> ClearActive["清理活跃就餐单进入历史订单<br/>桌台置为 2(DIRTY) 待清台<br/>彻底杜绝死锁僵尸单"]
```

> **营业额全端唯一事实源**：全端出餐营业额与单数统计（服务员个人中心、服务员出餐记录、管理端数据看板出餐总额、服务员表现及 BI 营收工具）均统一收敛对齐至 `waiter_notification_event` 中的实际出餐完成事件（`SERVED`/`COMPLETED`），彻底消除推荐反馈日志与真实订单流水双轨割裂导致的各端数据对不齐问题。


---

## 4. 实体关系模型 (ER Diagram)

```mermaid
erDiagram
  store ||--o{ store_table : "拥有餐桌"
  store ||--o{ dish : "管理菜品"
  store ||--o{ sys_user : "管理员工"
  store ||--o{ abnormal_table_clear_log : "审计记录"
  
  store_table ||--o{ dining_session : "承载会话"
  dining_session ||--o{ dining_session_member : "包含成员"
  dining_session ||--o{ waiter_notification_event : "产生订单"
  dining_session ||--o{ dish_review : "发表评价"
  
  dish ||--o{ dish_tag_evolution : "演化动态标签"
  dish ||--o{ dish_review : "接收顾客评价"
  dish ||--o{ dish_anomaly_log : "触发改良建议"
  
  dish_tag ||--o{ dish_review_tag : "规范映射"
  dish_review ||--o{ dish_review_tag : "抽取关联"

  store_table {
    bigint id PK
    bigint store_id FK
    varchar table_number "桌号(A01等)"
    tinyint status "0=空闲, 1=就餐中, 2=待清理"
    varchar current_session_id "当前就餐会话"
  }

  dish {
    bigint id PK
    varchar name "菜品名称"
    decimal price "单价"
    decimal gross_margin "毛利率"
    varchar tags "静态+动态演化标签"
    int sales "累计销量"
    int stock "实时库存"
  }

  dish_review {
    bigint id PK
    varchar session_id FK
    bigint dish_id FK
    tinyint rating "1-5星评分"
    text content "原始评价"
    text cleaned_content "Agent A1去噪纯化评价"
    varchar audit_status "PENDING/APPROVED/REJECTED"
    varchar feedback_type "CULINARY/SERVICE/ENVIRONMENT/SPAM"
  }

  dish_tag_evolution {
    bigint id PK
    bigint dish_id FK
    bigint tag_id FK
    varchar tag_name "规范标签快照"
    tinyint polarity "1正向, -1负向"
    decimal decayed_weight "14天半衰期衰减综合权重"
    int raw_count "历史累计提及数"
    int recent_7d_count "近7天提及数"
  }

  dish_anomaly_log {
    bigint id PK
    bigint store_id FK
    bigint dish_id FK
    varchar anomaly_type "NEGATIVE_SURGE/RATING_PLUNGE/TASTE_DRIFT"
    varchar severity "LOW/MEDIUM/HIGH/CRITICAL"
    text chef_recommendation "主厨调优改良建议"
    varchar status "UNRESOLVED/RESOLVED/IGNORED"
  }

  abnormal_table_clear_log {
    bigint id PK
    bigint store_id FK
    bigint table_id FK
    decimal unpaid_amount "关联未结账损失金额"
    varchar reason "逃单跑单/换桌未结"
    text order_summary "未付点餐明细"
  }
```
