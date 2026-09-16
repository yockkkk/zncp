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

### 4. 多端协同与严密财务对账体系
- 核心财务恒等式分毫不差：
  $$\text{总销售额 (¥4,800.00)} = \text{阿强 (¥2,797.00)} + \text{小李 (¥2,003.00)}$$
  $$\text{总销售额 (¥4,800.00)} - \text{跑单异常损失 (¥177.00)} = \text{实收营业额 (¥4,623.00)}$$
- 服务员个人中心出餐流水、店主数字化看板、小程序点单流水与明细分页全面打通对齐。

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
```bash
# 导入最新全量表结构
mysql -u root -p < food-recommend-backend/src/main/resources/db/schema-mysql.sql

# 导入基准业务与校验数据集
mysql -u root -p < food-recommend-backend/src/main/resources/db/data-mysql.sql
```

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
- 即可在模拟器体验顾客扫码就餐、语音点单及服务员移动工作台。

---

## 📁 项目工程结构

```
zncp/
├── food-recommend-backend/                     # Spring Boot 后端工程
│   ├── src/main/java/com/example/foodrecommend/
│   │   ├── common/                             # 全局异常、统一返回体 Result
│   │   ├── controller/                         # 接口控制层 (Customer/Waiter/Owner/Table)
│   │   ├── dto/                                # 传输对象 (画像、点单、结账、餐桌DTO)
│   │   ├── entity/                             # 数据库实体 (Dish, StoreTable, DiningSession)
│   │   ├── enums/                              # 状态枚举 (OrderStatus, TableStatus)
│   │   ├── service/impl/                       # 核心业务 (6-Agent推荐、餐桌一致性自愈引擎)
│   │   └── websocket/                          # WebSocket STOMP 事件推送配置
│   ├── src/main/resources/
│   │   ├── db/                                 # schema-mysql.sql 与 data-mysql.sql
│   │   └── application.yml                     # 数据库与 AI 模型密钥配置
│   └── pom.xml
│
├── food-recommend-frontend/                    # Vue 3 前端管理后台
│   ├── src/
│   │   ├── api/index.js                        # Axios API 封装
│   │   ├── layouts/MainLayout.vue              # 布局与侧边栏导航
│   │   └── views/
│   │       ├── LoginView.vue                   # 登录页
│   │       ├── TableManageView.vue             # 餐桌就餐全景监控与清台管理
│   │       ├── WaiterOrdersView.vue            # 服务员点单中心（五态筛选与流转）
│   │       ├── WaiterRecommendView.vue         # 服务员 5-Agent 推荐工作台
│   │       ├── OwnerDashboardView.vue          # 店主数字化营收总看板
│   │       ├── DishManageView.vue              # 菜品管理与向量重构
│   │       └── OwnerRecordsView.vue            # 全局推荐记录溯源
│   └── package.json
│
├── food-recommend-miniprogram/                 # 微信原生小程序工程
│   ├── pages/
│   │   ├── index/                              # 服务员移动工作台（实时接单、清台提醒）
│   │   ├── dining/                             # 顾客堂食页（扫码就餐、语音偏好、点单、买单）
│   │   └── history/                            # 订单流水历史与业绩统计
│   ├── utils/                                  # api请求封装、auth鉴权、waiterSocket实时通信
│   └── app.json
│
├── docs/                                       # 官方架构与设计文档
│   ├── whitepaper.md                           # 产品技术白皮书
│   ├── architecture.md                         # 系统全景架构设计
│   ├── api.md                                  # API 接口全量速查手册
│   ├── dev-guide.md                            # 开发者部署调试指南
│   └── deployment.md                           # 生产部署方案
│
├── PROJECT.md                                  # 项目重构与里程碑验收规范
├── TEST_INFRA.md                               # 全自动化测试基础设施
└── README.md                                   # 项目全景总览
```

---

## 🧪 质量与测试验证

系统具备完备的企业级自动化测试防护网：
- **后端单测与集成测试**：`mvn test` **270 个测试用例 100% 通过**；
- **前端规范检查**：`npm run lint` **0 错误 0 警告**，`npm run build` 生产构建成功；
- **小程序自动化测试**：`npm test` **18 个集成挑战测试用例 100% 通过**；
- **端到端业务与自愈核验**：覆盖扫码占桌、A02 倒挂自愈修复、出餐流转、结账待清广播、清台释放闭环及财务等式对账。

---

## 📄 许可证

本项目基于 MIT 许可证开源。
