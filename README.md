# 智味AI——多智能体协同的餐饮个性化推荐与数字化营收管理平台

> 基于多模态大模型与向量数据库的新一代智能餐饮推荐与数字化营收管理平台  
> 一张图片，读懂顾客；多智能体协同，精准配餐；全链路餐桌订单闭环，严密财务对账。

[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.2.5-brightgreen)](https://spring.io/projects/spring-boot)
[![Vue](https://img.shields.io/badge/Vue-3.x-4fc08d)](https://vuejs.org/)
[![WeChat MiniProgram](https://img.shields.io/badge/WeChat-MiniProgram-07C160)](https://developers.weixin.qq.com/)
[![JDK](https://img.shields.io/badge/JDK-17-orange)](https://openjdk.org/)
[![License](https://img.shields.io/badge/License-MIT-blue)](LICENSE)
![CI](https://github.com/yockkkk/zncp/actions/workflows/ci.yml/badge.svg)

---

## 🌟 核心体系与创新特性

本系统实现了一套完整的**顾客端（小程序）+ 服务员端（小程序/Web）+ 店主端（Web 后台）**三位一体智能餐饮全链路解决方案：

```
顾客扫码/语音输入/场景拍图 
  → 语音理解 Agent (Agent 0) 
  → 场景感知 Agent (Agent 1) 
  → 顾客画像 Agent (Agent 2)
  → 菜品向量语义检索 (Agent 3, Qdrant 1024维) 
  → 高毛利加权重排 (Agent 4) 
  → AI个性化话术生成 (Agent 5)
  → 顾客勾选点单 
  → 服务员工作台接单出餐 
  → 顾客在线买单结账 
  → 服务员清台释放闭环 
  → 营收数据看板与严密财务对账
```

### 1. 多模态与长期记忆自适应
- **双模输入**：支持微信语音直传（SenseVoice 快速高精转写）、文字偏好输入与场景图片识别（Qwen-VL-Max）。
- **长期记忆与偏好轨迹**：支持顾客手机号查询熟客历史口味轨迹与长效食物禁忌（过敏原/慢性病/忌口食材），一键自动套用与自愈式更新。

### 2. 6-Agent 智能推荐管线
- **Agent 0 (语音理解)**：短语音/口语文本抽取标准化就餐场景、口味倾向与预算标签。
- **Agent 1 (场景感知)**：基于视觉大模型分析同桌顾客构成（商务/情侣/亲子/朋友聚餐）。
- **Agent 2 (顾客画像)**：综合短期输入与长期档案生成高维画像及语义检索文本。
- **Agent 3 (菜品匹配)**：调用 DashScope `text-embedding-v3` 生成 1024 维向量，在 Qdrant 中进行余弦相似度混召检索，并严格执行健康禁忌硬过滤。
- **Agent 4 (智能重排)**：结合餐厅毛利率（`gross_margin`）隐形加权与荤素营养配比重排序。
- **Agent 5 (话术生成)**：针对顾客就餐特征，秒级生成服务员贴心推荐开场白与每道菜特色推介词。

### 3. 餐桌-会话-订单生命周期一致性与结账清台闭环
- **点单即占用**：顾客扫码或点单，餐桌状态确立为 `1 (OCCUPIED, 就餐中)` 并绑定 `currentSessionId`；
- **动态强一致保真与自愈**：只要餐桌关联存在未完结活动单（`PENDING`、`CONFIRMED`、活动 `SERVED`）或活跃会话（`ACTIVE`），系统接口对外严格保真为 `1 (OCCUPIED)`，毫秒级自愈修复数据库，彻底消除“桌台显示空闲但挂着制作中订单”的状态倒挂；
- **订单生命周期五态流转**：
  - `PENDING`：待备菜（顾客提交，待接单）
  - `CONFIRMED`：制作中（服务员确认接单，后厨制作）
  - `SERVED`：就餐中 · 菜品已上齐（菜品全齐，顾客在桌就餐）
  - `COMPLETED`：已完成 · 结账离店（顾客结账且清台完毕，真正离店归档）
  - `CANCELLED`：已取消（订单冲销，菜品库存原子回补）
- **结账清台闭环联动**：
  - 顾客在线买单 → 会话为 `PAID`，餐桌物理持久化置为 `2 (DIRTY, 待清理)` 且保留会话引用，WebSocket 实时广播 `TABLE_DIRTY` 提醒服务员；
  - 服务员工作台全时可见待清理桌台并高亮【完成清台】；
  - 服务员收拾完毕点击【完成清台】 → 关联订单与会话归档至 `COMPLETED`，餐桌恢复 `0 (IDLE, 空闲)` 并清空会话，餐桌完全释放迎接新客。
- **就餐会话持久化与重进自动恢复（彻底消除僵尸单）**：
  - 顾客在就餐过程中退出小程序、锁屏或切后台，再次打开小程序时通过 `/api/customer/session/active` 自动无缝恢复正在进行中的桌单、出餐状态与加菜结账通道；
  - **本桌豁免与跨桌强拦截**：桌台列表自动识别顾客本人所在桌位（`🔵 我的就餐桌`）并豁免占用拦截；若顾客尝试开其他桌位，强弹窗拦截并引导【返回原桌】，彻底解决过去因系统把顾客本人当外人拦截导致被迫换桌、原桌单死锁为僵尸单的缺陷；
  - 顾客只有在点单页点击【结账买单】成功后，订单才会从「我的点单」移除流转至「历史订单」，并释放桌位进入清台流程。

### 4. 多端协同与严密财务对账体系
- **出餐营业额与单数唯一事实源收敛**：
  - 服务员个人中心出餐流水、服务员出餐记录明细、管理端数据看板出餐总额、管理端服务员表现统计及 BI 营收工具，全面收敛对齐至订单真实出餐完成事件（`waiter_notification_event` `SERVED`/`COMPLETED`）；
  - 彻底终结历史遗留的 AI 推荐反馈表（未含自主点菜）与真实出餐流水“双轨割裂”导致的数据对不齐问题。
- 核心财务恒等式四端完全闭环、分毫不差：
  $$\text{已出餐总营业额 (¥1,017.00)} = \text{一号 (¥332.00)} + \text{阿强 (¥385.00)} + \text{小李 (¥300.00)}$$
  $$\text{实收净营业额 (¥889.00)} = \text{已出餐总营业额 (¥1,017.00)} - \text{异常清台损失 (¥128.00)}$$
- **KDS 与服务员批次出餐流转**：移除单菜出餐与上桌流转，单菜仅保留带二次确认的退菜操作；卡片底部提供批次一键全部出餐与一键完成上菜，确保业务动作与批次状态一致。
- **纯净测试支持**：提供 `src/main/resources/db/clean_test_db.sql` 脚本，支持一键清空测试流水、重置桌台为空闲，供从零单开始严密验证。


### 5. 微信一键登录隔离、开台人数强校验与全景消费溯源
- **微信一键登录身份隔离**：微信小程序授权一键登录一律划归为**顾客（CUSTOMER）**，自动绑定获取用户 OpenID；服务员禁止使用普通微信登录，必须凭管理员专属分派的账号密码登录。
- **智能开台桌位占用可视与强前置校验（1-10人）**：
  - 选桌时实时展示全店桌台状态胶囊角标（`🟢 空闲` / `🔴 就餐中` / `🟡 待清台`），已被占用的桌台置灰并禁止开台，彻底防止混桌与撞桌事故；
  - 顾客在点菜前**必须先绑定餐桌并确定用餐人数**（严格限定 1~10 人，多端双向联动防死锁），杜绝无归属无人数的异常订单。
- **全景溯源与同行人穿透**：
  - **顾客端个人消费记录**：顾客可在小程序随时查阅历史就餐账单、点菜明细与出餐状态；
  - **管理端全景穿透**：店主后台穿透查阅顾客档案、累计消费、历史订单，姓名与手机号采用高安全 AES-GCM 解密明文展示；累计消费金额严格绑定主叫下单人，杜绝同桌同行成员重复叠加；深度联合同桌同行人（`dining_session_member`）与异常清台跑单复盘日志，实现异常订单精准定责溯源。

### 6. 顾客就餐后评价、菜品风味标签自进化与主厨异常改进闭环
- **就餐后评价入口**：订单完成后提供菜品评价入口，顾客可对已点菜品进行星级打分与文字反馈；
- **Agent A1~A4 闭环管线**：
  - Agent A1 评价降噪与反作弊过滤；
  - Agent A2 抽取 6 维标准化风味/口感标签并计算置信度；
  - Agent A3 引入 14 天指数半衰期时间衰减算法，动态刷新成熟期菜品标签画像；
  - Agent A4 异常监测预警（负向激增/评分骤降/口味漂移），实时生成主厨调优改进建议。

### 7. 认证服务员账号体系与安全管理
- **账号专权分派**：服务员账号（初始内置：阿强 `waiter`、小李 `waiter_li`、一号 `waiter1`，统一密码 `123456`）统一由管理员在后台分配与维护；
- **密码在线重置与账号启停**：管理员可在 Web 管理后台【员工管理】随时为指定服务员重置密码或启停账号。

---

## 🏗️ 系统架构

```
┌──────────────────────────────────────────────┐
│        移动端 / 小程序端（微信小程序原生）        │
│    • 顾客端: 扫码绑定 / 语音偏好 / 点单 / 买单   │
│    • 服务员: 工作台 / 接单出餐 / 清台 / 业绩     │
└──────────────────────┬───────────────────────┘
                       │ HTTP / WebSocket (STOMP)
┌──────────────────────▼───────────────────────┐
│        管理端 Web（Vue 3 + Element Plus）     │
│    • 店主营业看板 / 餐桌与桌码 / 菜品向量管理    │
│    • 服务员点单中心 / 历史推荐与反馈明细         │
└──────────────────────┬───────────────────────┘
                       │ HTTP /api
┌──────────────────────▼───────────────────────┐
│        后端核心（Spring Boot 3.2.5 + Java 17） │
│    • 6-Agent 推荐管线调度引擎                │
│    • 餐桌-会话-订单状态机与一致性自愈引擎     │
│    • WebSocket 实时事件广播 (/ws/waiter)     │
│    • JWT 双角色鉴权与数据权限隔离             │
└──────┬──────────────┬──────────────┬─────────┘
       │              │              │
┌──────▼──────┐ ┌─────▼──────┐ ┌─────▼─────────────────────────┐
│    MySQL    │ │   Qdrant   │ │           AI 大模型平台        │
│  业务数据库 │ │ 向量数据库 │ │                               │
│  • dish     │ │ 1024维语义 │ │ • DashScope SenseVoice (语音) │
│  • table    │ │ 向量检索   │ │ • Qwen-VL-Max (视觉场景感知)  │
│  • session  │ └────────────┘ │ • text-embedding-v3 (向量化)  │
│  • event    │                │ • DeepSeek-V4-Pro (重排&话术) │
└─────────────┘                └───────────────────────────────┘
```

---

## 🚀 快速开始

### 环境要求
- JDK 17+
- Maven 3.9+
- Node.js 18+
- 微信开发者工具
- MySQL 8.0+
- Qdrant 向量数据库（Docker 或独立进程，端口 6333）

### 1. 克隆项目
```bash
git clone https://github.com/yockkkk/zncp.git
cd zncp
```

### 2. 初始化 MySQL 数据库
详细脚本体系与账号指引请参考 [数据库脚本文档](file:///food-recommend-backend/src/main/resources/db/README.md)。
```bash
# 1. 导入最新全量 19 张表结构
mysql -u root -p < food-recommend-backend/src/main/resources/db/schema-mysql.sql

# 2. 导入全量 154 道菜品、配料、提示词、3位服务员、顾客画像及四端一致性业务数据集
mysql -u root -p < food-recommend-backend/src/main/resources/db/data-mysql.sql
```
> [!TIP]
> 默认内置账号：管理员 `admin / admin123`；3 位认证服务员：`waiter / 123456`、`waiter_li / 123456`、`waiter1 / 123456`。

### 3. 启动 Qdrant 向量数据库
```bash
docker run -d --name food-qdrant -p 6333:6333 qdrant/qdrant
```

### 4. 启动后端 Spring Boot
```bash
cd food-recommend-backend
mvn spring-boot:run
```
后端默认运行在 `http://localhost:8080`。

### 5. 启动前端 Web 管理后台
```bash
cd food-recommend-frontend
npm install
npm run dev
```
前端界面运行在 `http://localhost:5173`。

### 6. 微信小程序导入与运行
使用微信开发者工具打开 `food-recommend-miniprogram` 目录：
- AppID：使用测试号或已配置好的餐饮小程序 AppID；
- 开发设置勾选：“不校验合法域名、web-view（业务域名）、TLS 版本以及 HTTPS 证书”；
- 本地开发环境自动直连本机 `http://127.0.0.1:8080`，即可体验顾客开台选人（1-10人）、语音偏好点单、查看消费记录、就餐评价，以及服务员工作台接单出餐与清台。

---

## 📁 项目工程结构

```
zncp/
├── food-recommend-backend/                     # Spring Boot 后端工程
│   ├── src/main/java/com/example/foodrecommend/
│   │   ├── common/                             # 全局异常、统一返回体 Result、加密脱敏
│   │   ├── controller/                         # 接口控制层 (Customer/Waiter/Owner/Table/Staff)
│   │   ├── dto/                                # 传输对象 (画像、点单、结账、餐桌DTO、溯源VO)
│   │   ├── entity/                             # 数据库实体 (Dish, StoreTable, DiningSession, Review)
│   │   ├── enums/                              # 状态枚举 (OrderStatus, TableStatus, ReviewAudit)
│   │   ├── service/impl/                       # 核心业务 (6-Agent推荐、标签自进化、一致性自愈)
│   │   └── websocket/                          # WebSocket STOMP 事件推送配置
│   ├── src/main/resources/
│   │   ├── db/                                 # schema-mysql.sql, data-mysql.sql, README.md
│   │   └── application.yml                     # 数据库与 AI 模型密钥配置
│   └── pom.xml
│
├── food-recommend-frontend/                    # Vue 3 前端管理后台
│   ├── src/
│   │   ├── api/index.js                        # Axios API 封装
│   │   ├── layouts/MainLayout.vue              # 布局与侧边栏导航
│   │   └── views/
│   │       ├── LoginView.vue                   # 登录页（账号密码鉴权）
│   │       ├── TableManageView.vue             # 餐桌就餐全景监控与清台管理
│   │       ├── WaiterOrdersView.vue            # 服务员点单中心（五态筛选与流转）
│   │       ├── WaiterRecommendView.vue         # 服务员 5-Agent 推荐工作台
│   │       ├── OwnerDashboardView.vue          # 店主数字化营收总看板（四端一致财务对账）
│   │       ├── CustomerTraceView.vue           # 顾客与消费溯源中心（同行人穿透与异常复盘）
│   │       ├── DishEvolutionView.vue           # 菜品风味标签自进化与主厨异常改进工作台
│   │       ├── StaffManageView.vue             # 员工与服务员账号管理（密码重置、启停）
│   │       ├── DishManageView.vue              # 菜品知识库管理与向量重建
│   │       └── OwnerRecordsView.vue            # 全局推荐记录溯源
│   └── package.json
│
├── food-recommend-miniprogram/                 # 微信原生小程序工程
│   ├── pages/
│   │   ├── login/                              # 角色选择与微信一键登录
│   │   ├── index/                              # 服务员移动工作台（实时接单、清台提醒）
│   │   ├── dining/                             # 顾客堂食页（扫码开台选人、语音偏好、点单、买单）
│   │   ├── order-history/                      # 顾客个人消费历史与明细
│   │   ├── review/                             # 顾客餐后菜品评价与星级打分
│   │   └── history/                            # 服务员订单流水历史与出餐业绩统计
│   ├── utils/                                  # api请求封装(双轨制环境解析)、auth鉴权、waiterSocket
│   └── app.json
│
├── docs/                                       # 官方架构与设计文档
│   ├── whitepaper.md                           # 产品技术白皮书
│   ├── architecture.md                         # 系统全景架构设计
│   ├── api.md                                  # API 接口全量速查手册
│   ├── dev-guide.md                            # 开发者部署调试指南
│   ├── deployment.md                           # 生产部署方案
│   ├── copilot-system.md                       # 三端 Copilot 协同设计说明
│   ├── multi-agent-system.md                   # 多智能体系统设计说明
│   ├── PROJECT.md                              # 项目重构与里程碑验收规范
│   ├── ORIGINAL_REQUEST.md                     # 原始需求书与验收清单
│   ├── competition/                            # 竞赛答辩与商业化材料
│   │   ├── 智味AI_湖南省程序设计竞赛_答辩演讲逐字稿与专家问答预案.md
│   │   ├── 智味AI_商业计划书.pdf
│   │   └── 智味AI_项目审查与修复计划.md
│   └── testing/                                # 测试基础设施与验收基线
│       ├── TEST_INFRA.md                       # 全自动化测试基础设施
│       └── TEST_READY.md                       # Owner BI 验收用例基线
│
└── README.md                                   # 项目全景总览
```

---

## 🧪 质量与测试验证

系统具备完备的企业级自动化测试防护网：
- **后端单测与集成测试**：`mvn test` 全量 **864 个用例**回归执行，含食安对抗基准（`FoodSafetyEmpiricalBenchmarkTest`）、状态机幂等、CAS 抢单并发与四端财务恒等断言；其中 **117 例失败为改造前既有的历史遗留**（集中于共享 Spring 上下文加载受限的 Controller/E2E 类），已单独跟踪，**不属于本次交付范围**；
- **前端规范检查**：`npm run lint` **0 错误 0 警告**，`npm run build` 生产构建成功；
- **小程序自动化测试**：`npm test` **13 个测试文件 / 134 例断言全绿**（顾客身份解析、会话隔离、订单历史、评价链路等）；
- **端到端业务与自愈核验**：覆盖扫码占桌、A02 倒挂自愈修复、出餐流转、结账待清广播、清台释放闭环及财务等式对账。

---

## 📄 许可证

本项目基于 MIT 许可证开源。
