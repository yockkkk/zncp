# 智味AI · 三端 Copilot 智能助手全景规范与能力矩阵

> 本文档详细阐述智味AI面向**顾客端（Customer）**、**服务员端（Waiter）**与**店主端（Owner）**的三端 Copilot 具身智能助手体系。助手全面覆盖系统内所有已有业务功能，并具备主动多轮追问澄清与明确的业务安全边界。

---

## 1. 架构定位与核心原则

传统点餐系统受制于死板的菜单翻找与多层页面跳转，而智味AI将“对话即操作（Chat-as-an-Interface）”与“图形交互（Generative UI）”深度融合：

```mermaid
flowchart LR
  subgraph 顾客端小程序
    CustomerCopilot[顾客专属管家 Agent B1<br/>• 购物车全生命周期<br/>• 具身 Action Trace 步骤跟踪<br/>• 自动落单闭环 (Auto-Order)<br/>• 现代卡片式抽屉 UI<br/>• 多维配餐推荐与单品咨询<br/>• 两阶段行动卡片与后厨防卫]
  end

  subgraph 服务员端工作台
    WaiterCopilot[服务员智能助手 Agent B2<br/>• 专属琥珀橙现代工作抽屉<br/>• 快捷服务胶囊与指令解析<br/>• 后厨出餐查询与催单广播<br/>• 跨桌迁移与跑单审批<br/>• POST /api/waiter/copilot/command]
  end

  subgraph 店主端Web大屏
    OwnerCopilot[店主决策大脑 Agent B3<br/>• 现代圆角卡片抽屉 UI<br/>• 营收对账与异常损失核算<br/>• 畅销榜单与毛利率分析<br/>• 经营快捷胶囊与深度思考<br/>• 全系统带参深链接导航]
  end
```

### 五大交互与安全原则
1. **系统功能全覆盖**：只要是系统已有的业务操作，AI 助手均能直接调度或生成交互卡片。
2. **零虚假承诺守卫（Truthfulness Guard）**：AI 助手对购物车修改、退菜等操作严格基于实时菜单、购物车及在席订单校验。若顾客要求减去未选购的菜品，坚决杜绝大模型“已帮您减去”的虚假承诺幻觉，必须如实澄清并给出购物车现有条目的快捷建议。
3. **加菜即刻生效与减菜两阶段确认（Direct Add vs. Confirmed Reduction）**：
   - **加菜**（`CART_ADD` 或 `delta > 0`）：后端下发 `requireConfirm: false`，小程序端即刻突变更新本地购物车并重新计价，触发 Toast 提示与菜品高亮；
   - **减菜**（`CART_UPDATE` 且 `delta < 0`）：后端下发 `requireConfirm: true`，生成 `Action Preview Card`，顾客单点确认后方才执行扣减；
   - **清空**（`CART_CLEAR`）：生成带警示的清空卡片，防止误触；
   - **后厨出餐防卫**（`DISH_RETURN_REQUEST`）：针对已提交制作的订单，生成退菜审批工单推送到服务员端。
4. **主动多轮澄清与越界拦截**：当缺少必要槽位时主动追问；针对非餐饮意图礼貌告知业务边界并推荐核心能力。
5. **具身执行追踪与自主落单闭环（Embodied Action Trace & Auto-Order Loop）**：
   - 复杂加菜与下单指令下发结构化执行步骤轨迹（`actionTrace`）；
   - 前端触发目标菜品脉冲、购物车弹跳微动效（`@keyframes cartBadgeBounce`）；
   - 明确下单指令无缝打通 `/customer/session/order/submit`，并在会话中呈现带催单与退单交互的就餐批次状态卡片。

---

## 2. 顾客端 Customer Copilot 能力全景

### 2.1 全业务功能覆盖矩阵

| 意图代码 (`intent`) | 典型用户问法示例 | 系统执行动作 / 响应形态 |
|---|---|---|
| `CART_MUTATION` (加菜) | “来一份番茄炒蛋”、“加2碗米饭”、“添一份五花肉” | 识别菜品与数量，下发 `requireConfirm: false`，下发 Action Trace（定位 -> 加购 -> 待确认），小程序端即刻添加至购物车、重新计价并脉冲高亮菜品 |
| `CART_MUTATION` (加菜并下单) | “加2份精品五花肉并下单”、“点一份宫保鸡丁直接下单”、“来两份米饭立刻提交” | 识别加菜与自动下单倾向，下发 `actionTrace`（🔍 定位菜品 -> 🛒 加入购物车 -> 🧾 自动提交点单），下发 `autoSubmit: true` 与 `CART_ADD_AND_SUBMIT`，小程序端即刻落单提交并呈现带催单/退单交互的点单批次卡片 |
| `CART_MUTATION` (减菜) | “帮我减5份五花肉”、“只要1碗米饭”、“不要可乐了” | 校验购物车真实存在性；生成带当前数量、变动量、目标数量与退款差额的**两阶段 Action Preview Card**，确认后扣减 |
| `CART_MUTATION` (清空) | “清空购物车”、“不要了全部清空” | 生成带警告提示的 `CART_CLEAR` 确认卡片，确认后整车重置 |
| `CART_QUERY` | “购物车里有什么”、“现在选了多少钱”、“一共几道菜了”、“购物车明细” | 聚合当前购物车条目，统计总件数与总金额，输出带单价的清单与快捷修改建议 |
| `DISH_INQUIRY` | “精品五花肉多少钱”、“西瓜汁怎么卖”、“红烧肉有什么原料”、“番茄炒蛋热量高吗” | 检索菜品库，展示单价、分类、口味、卡路里与描述，并附带加购按钮 |
| `RECOMMENDATION_QUERY` | “有哪些不辣的菜”、“推荐几个招牌”、“减脂高蛋白吃什么”、“适合老人小孩的菜”、“有什么喝的” | 多维动态筛选（辣度/人群/品类/卡路里/销量），输出精选菜品并生成快捷点餐 Chips |
| `ORDER_STATUS_QUERY` | “菜做好了吗”、“怎么还没上菜”、“后厨进度”、“催一下菜”、“快点上菜” | 检索当前会话在后厨制作中的批次订单状态，向后厨广播催单提醒，安抚顾客 |
| `CHECKOUT_QUERY` | “我要买单”、“结账”、“买单多少钱”、“买单怎么操作” | 核算全部已出餐批次金额，引导顾客在页面下方点击【立即买单】或呼叫服务员结算 |
| `SERVICE_ASSISTANCE` | “呼叫服务员”、“倒水”、“拿几张餐巾纸”、“多拿两双筷子”、“WiFi密码是多少”、“打包盒” | 精准解答（如输出店内 WiFi 账号密码），或触发服务员前往桌位提供餐具、打包袋等服务 |
| `REVIEW_FEEDBACK` | “我要评价菜品”、“这道菜太好吃了”、“菜太咸了” | 说明系统多智能体闭环机制，引导结账后为各菜品评分并提取标签推动主厨改良 |
| `CLARIFICATION_NEEDED` | “来份冰摇柠檬茶”（未说冷热）、“来份鸡”（粗粒度多歧义） | 生成 `ClarificationContextDTO`，展示“正常冰/去冰/常温”或“宫保鸡丁/辣子鸡/白切鸡”供点击 |
| `SUBMITTED_ORDER_GUARD` | “刚刚点的五花肉不要了，退一份” | 触发后厨防卫拦截，生成 `DISH_RETURN_REQUEST` 退菜卡片，推送服务员端审批 |
| `OUT_OF_SCOPE_FALLBACK` | “今天天气怎么样”、“帮我推荐几只股票”、“订一张去北京的机票” | 礼貌告知属于非餐饮业务，提示：“我是堂食点餐管家，系统暂无此项业务哦~”并引导选餐 |

---

## 3. 服务员端 Waiter Copilot 能力全景

### 3.1 全业务功能覆盖矩阵

| 意图代码 (`intent`) | 典型服务员指令示例 | 系统执行动作 |
|---|---|---|
| `FILTER_DIRTY_TABLES` | “查看所有待清台桌位”、“待清台桌位” | 筛选 `status=2` 待清理餐桌，联动前端全景视图高亮脉冲 |
| `QUERY_TABLES` | “查看所有就餐中桌位”、“查看所有空闲桌位” | 快速按状态过滤餐桌全景视图 |
| `QUERY_TABLE_DETAIL` | “查看A01状态”、“3号桌情况”、“A02有人吗” | 查看指定餐桌就餐会话、绑定订单数与当前状态 |
| `RUSH_TABLE_ORDERS` | “催一下3号桌所有未上菜品”、“给A02加急催单” | 检索该桌未上菜订单，向 STOMP `/topic/store/{id}/waiters` 广播 `DISH_RUSH` |
| `TABLE_TRANSFER` | “把2号桌换到5号桌”、“把A02转到A05” | 校验源桌就餐中与目标桌空闲，原子迁移会话与未出餐点单载荷，广播 `TABLE_TRANSFER` |
| `ABNORMAL_CLEAR` | “审批A02异常清台”、“A03跑单清台” | 登记跑单/换桌未结损失至 `abnormal_table_clear_log`，释放桌位为空闲 |
| `CLEAN_TABLE` | “A01完成清台”、“清理3号桌”、“打扫A02” | 调用 `tableService.cleanTable`，将桌台由待清理（2）释放为空闲（0） |
| `QUERY_ORDERS` | “查看所有待制作订单”、“待出餐订单” | 检索全店所有处于 `PENDING`/`CONFIRMED` 状态的点单明细 |
| `QUERY_PERFORMANCE` | “查看我的出餐业绩”、“今天送了多少单” | 统计当前服务员出餐量与创收指标 |
| `CLARIFICATION_NEEDED` | “帮我换桌”（未指定桌号）、“催单”（未指桌号） | 主动追问：“请说明要将几号桌换到几号桌，例如：'把2号桌换到5号桌'” |
| `OUT_OF_SCOPE_FALLBACK` | “修改菜品价格”、“查看全店利润分红” | 拦截越权指令：“该功能属于店主管理权限，服务员助手暂不支持此操作。” |

---

## 4. 店主端 Owner BI Copilot 能力全景

### 4.1 全业务功能覆盖矩阵

| 核心分析领域 | 语义工具名称 | 生成式UI形态 (`GenerativeWidgetVO`) | 深链接导航跳转 (`DeepLinkVO`) |
|---|---|---|---|
| **全店营收与损失核算** | `query_store_revenue_summary` | `STAT_CARD` 指标卡（出餐总销售额 ¥4,800.00、实收净营收 ¥4,623.00、异常损失 ¥177.00） | 前往经营大屏 `/owner/analytics` |
| **爆款排行与毛利率** | `query_top_dishes_by_sales` | `BAR_CHART` 条形图（出餐量 TOP 5 与品类分布占比，基于 `gross_margin`） | 前往菜品管理 `/owner/dishes`（带高亮） |
| **顾客风味与标签演化** | `query_dish_review_evolution` | `TAG_CLOUD` 标签词云（14天半衰期衰减正负标签胶囊与真实顾客评价摘要） | 前往菜品管理查阅标签画像 |
| **主厨改良预警** | `query_chef_advisories` | `TIMELINE` 时间线（负向激增/评分骤降预警及配方调优对策） | 前往配方调优中心 |
| **餐桌流转与翻台率** | `query_table_panorama` | `TABLE_GRID` 餐桌全景矩阵（空闲/就餐/待清台与异常清台损失分布） | 前往餐桌全景 `/owner/tables` |
| **员工绩效与创收贡献** | `query_waiter_performance` | `KPI_CARD` 服务员出餐排行（服务员出餐销售额与异常跑单责任归属） | 前往员工管理 `/owner/users` |
| **诉求过于宽泛追问** | 澄清引导 | 渲染经营切入维度选择卡片 | 引导至大屏及菜品管理 |
| **非经营外部请求拦截** | 边界兜底 | 友好礼貌拒绝并呈现经营大屏快捷入口 | 前往大屏 `/owner/analytics` |

---

## 5. 餐桌状态与在席订单双向自愈体系（Table-Order Self-Healing）

针对历史点单遗留的“悬挂会话”和“幽灵就餐桌”（无任何订单却显示就餐中），系统在 `TableServiceImpl` 引入了双向自愈对齐引擎：

```mermaid
flowchart TD
  Query["查询餐桌列表 (GET /api/waiter/tables)"] --> Check{"扫描餐桌与其活跃订单"}
  Check -->|"状态=就餐中 但 活跃订单=0 & 无有效会话"| HealIdle["【自愈释放】更新 status=0, session_id=null<br/>标签: 空闲"]
  Check -->|"状态=空闲 但 存在未完成订单/活跃会话"| HealOccupied["【自愈激活】更新 status=1<br/>标签: 就餐中 (N单)"]
  Check -->|"状态=就餐中 且 活跃订单=0 (仅扫码未下单)"| LabelSeated["【精确标定】status=1<br/>标签: 已入座·选菜中 (0单)"]
  Check -->|"状态=就餐中 且 活跃订单>0"| LabelDining["【精确标定】status=1<br/>标签: 就餐中 (N单)"]
```

### 核心特性：
1. **零幽灵就餐桌**：彻底规避如“3号桌没有任何订单却显示就餐中”的问题，后台主动纠偏；
2. **三端动态标签呈现**：
   - `statusText`: `"空闲"`（0）、`"已入座·选菜中 (0单)"`（1且无单）、`"就餐中 (N单)"`（1且N>0单）、`"待清理"`（2）；
   - `activeOrdersCount`: 携带精准在途订单数量，供服务员与店主实时全景监控。

---

## 6. 三端现代卡片式抽屉、具身执行追踪与自主下单闭环体系

### 6.1 微信小程序凭据配置与安全认证规范 (WeChat Credentials)

系统在生产与开发环境中统一微信官方小程序生态认证凭据：

- **官方微信凭据**：
  - `wx.appid`: `wxccfa9c28c40e97e7`
  - `wx.secret`: `8a2e3bbbefeb418ee39815f3381fb696`
- **后端统一注入规范 (`application.yml`)**：
  ```yaml
  wx:
    appid: ${WX_APPID:wxccfa9c28c40e97e7}
    secret: ${WX_SECRET:8a2e3bbbefeb418ee39815f3381fb696}
  ```
  环境变量覆盖支持：优先读取 `WX_APPID` 与 `WX_SECRET` 环境变量，未设置时默认 fallback 到系统基线凭据。
- **小程序客户端配置 (`project.config.json`)**：
  ```json
  "appid": "wxccfa9c28c40e97e7"
  ```
- **开发与离线容灾策略**：
  `CustomerAuthServiceImpl` 与 `UserServiceImpl` 严格维护 `code.startsWith("dev_") || code.startsWith("mock_")` 的测试降级逻辑。在本地无外网沙箱、CI/CD 自动化流水线或单元测试中，直接生成确定性开发用户身份与 JWT Token，避免外部 WeChat API 握手阻塞。

---

### 6.2 三端现代卡片式抽屉视觉规范 (3-Terminal Modern Card Drawer UI Spec)

设计规范深度对齐行业最新具身 AI 界面标准（视觉参考基准：`微信图片_20260918214716_10785_48.jpg`），以圆角卡片化容器、顶部轻量抓手、发光能量球态助手头像、结构化方形徽标卡片、底部滑动快捷胶囊条与胶囊浮层输入栏构建三端协同体验：

```
┌────────────────────────────────────────────────────────┐
│                        ──────                          │ ◄── 顶部居中药丸拖拽把手 (Drag Handle)
│  ✨ 智味 AI 伙伴  ● (在线)                         ⚙  ✕   │ ◄── 顶部状态呼吸灯、设置齿轮与关闭
├────────────────────────────────────────────────────────┤
│  🟢 (发光能量球)                                      │
│  ┌──────────────────────────────────────────────────┐  │ ◄── 结构化消息卡片
│  │ [菜品] 精品五花肉                                  │  │     带高对比度方形徽标
│  │ 单价: ¥38.00 | 口味: 秘制香辣                      │  │
│  └──────────────────────────────────────────────────┘  │
│                                                        │
│  🔍 步骤追踪: [✓ 定位] ➔ [✓ 加购] ➔ [✓ 自动提交]      │ ◄── Action Trace 具身步骤条
│                                                        │
│  ┌──────────────────────────────────────────────────┐  │ ◄── 订单批次状态卡片
│  │ 🧾 点单批次 #2026091901 (已入后厨)                 │  │
│  │ 明细: 精品五花肉 x2 (¥76.00)                      │  │
│  │ [🔔 催单]              [🛡️ 申请退单]             │  │ ◄── 快捷催单/退单闭环按钮
│  └──────────────────────────────────────────────────┘  │
├────────────────────────────────────────────────────────┤
│  [🔥 招牌推荐]  [⏱️ 查后厨进度]  [🔔 呼叫服务员]  [💧 倒水]   │ ◄── 底部快捷胶囊芯片条 (Quick Chips)
├────────────────────────────────────────────────────────┤
│  (📷)  [ 打字或对我说 “加两份五花肉并下单”...    ] (🎙️) (➤) │ ◄── 悬浮药丸胶囊输入栏 (多模态)
└────────────────────────────────────────────────────────┘
```

#### 6.2.1 顾客端小程序抽屉 (`pages/dining/dining.wxml`, `wxss`, `js`)
1. **容器与抓手 (`.copilot-drawer`)**：
   - 采用半屏卡片浮层，顶部圆角 `border-top-left-radius: 36rpx`、`border-top-right-radius: 36rpx`；
   - 顶部居中药丸拖拽手柄 (`.copilot-drag-handle`)：`width: 72rpx; height: 8rpx; border-radius: 4rpx; background: #cbd5e1`；
   - 顶部 Header (`.copilot-header`)：呈现品牌助手标题、绿意呼吸在线状态点 (`.copilot-status-dot`)、设置齿轮按钮 (`.copilot-gear-btn`) 及轻量关闭图标。
2. **具身光晕头像 (`.copilot-msg-avatar`)**：
   - 助手回复左侧渲染翠绿/青柠径向渐变光晕球体 (`radial-gradient(circle at 35% 35%, #86efac 0%, #22c55e 55%, #15803d 100%)`)，内含能量高光点 (`.copilot-orb-inner`)，视觉呈现灵动科技感。
3. **结构化卡片与方形徽标 (`.copilot-structured-card`)**：
   - 信息卡片采用纯白微浮雕阴影 (`box-shadow: 0 4rpx 16rpx rgba(0,0,0,0.04)`)；
   - 卡片左上角配备鲜艳高饱和度方形徽标 (`.structured-card-badge`)，标明分类属性（如 `[菜品]`、`[加购]`、`[点单]`、`[推荐]`），下方排布价格、口味标签与辅助描述。
4. **底部横向滑动快捷胶囊芯片条 (`<scroll-view class="copilot-chips-bar" scroll-x="true">`)**：
   - 紧贴输入栏上方锚定，支持丝滑横向惯性滚动；
   - 胶囊药丸采用 `border-radius: 999px; background: #f1f5f9`，内置前置彩色 Emoji（如 `[🔥 招牌推荐]`、`[⏱️ 查后厨进度]`、`[🔔 呼叫服务员]`、`[💧 帮我倒水]`），单手轻触即可组装意图发送。
5. **现代悬浮胶囊输入栏 (`.copilot-input-bar`)**：
   - 整体造型为现代药丸圆角 (`border-radius: 999px`)，底部自适应吸顶及全面屏安全边距 (`calc(16rpx + env(safe-area-inset-bottom))`)；
   - 集成左侧多模态入口按键 (`📷` 图标)、中心友好提示文案（`“打字或对我说 “加两份五花肉并下单”...”`）、右侧语音波形切换图标 (`🎙️`) 及圆形发送按键。

#### 6.2.2 店主端 Web 抽屉 (`OwnerCopilotDrawer.vue`)
1. **圆角卡片抽屉框架**：
   - 基于 Element Plus Drawer 深度改造，应用现代圆角 `:deep(.el-drawer) { border-top-left-radius: 20px; border-bottom-left-radius: 20px; box-shadow: -8px 0 32px rgba(15, 23, 42, 0.12); }`；
   - 抽屉顶部设置居中药丸把手 (`.drawer-drag-handle`: `width: 40px; height: 4px; border-radius: 999px; background: #cbd5e1;`)。
2. **经营结构化卡片与思考链**：
   - 助手消息带翡翠绿渐变头像徽章与呼吸绿点；
   - 消息卡片内置深海蓝方形徽标 (`.card-badge-square` 标示“经营”)；
   - 完整支持展开/折叠的思考推理过程（Thought Steps）及耗时时间戳芯片。
3. **底部快捷经营胶囊条 (`.drawer-footer-wrapper` -> `.quick-chips-wrapper`)**：
   - 置于输入框正上方，包含：`[🔥 菜品销量排行]`、`[⚠️ 跑单损耗对账]`、`[🍽️ 桌台状态全景]`、`[👨‍🍳 主厨改良建议]`。
4. **悬浮药丸输入条 (`.floating-capsule-input`)**：
   - 药丸圆角 `border-radius: 24px`，浅灰精致底色 `#f8fafc` 与高亮边框，内置 `ChatDotRound` 图标与右侧激活渐变发送按键。

#### 6.2.3 服务员端 Web 抽屉 (`WaiterCopilotDrawer.vue`)
1. **专属温暖琥珀橙品牌**：
   - 采用活力琥珀橙渐变 (`linear-gradient(135deg, #f59e0b 0%, #d97706 100%)`)，与店主端的翡翠绿形成明确的角色分工认知；
   - 页面右下角常驻悬浮圆形唤起球 (`.copilot-floating-trigger`)，带铃铛摇摆动效 (`Bell`) 与“服务助手”提示。
2. **服务员专属快捷操作胶囊**：
   - `[🔥 查看待出餐]`：一键检索后厨全部待出餐菜品清单；
   - `[⏱️ 催单广播]`：向后厨系统发出加急广播；
   - `[🍽️ 桌台巡检]`：巡检全店空闲、就餐中与待清台桌位；
   - `[📋 缺料预警]`：即时盘点后厨估清与紧俏原料。
3. **后端指令集成与业务深链接**：
   - 对接后端 `POST /api/waiter/copilot/command`（`sendWaiterCopilotCommand`）；
   - 输出带“服务”方形徽标的结构化反馈卡片，并提供前往服务员工作台 `/waiter/orders` 与 `/waiter/history` 的无缝 Deep Link。

---

### 6.3 具身执行追踪机制 (Action Trace Protocol)

针对顾客的具身操作指令（如加菜、减菜、加菜并下单），系统摆脱单纯的“对话答复”，建立“意图识别 ➔ 动作分解 ➔ 过程可视化”的执行轨迹。

#### 6.3.1 数据协议契约
- **DTO 定义**：`CustomerCopilotChatResponse.actionTrace` (`List<String>`)
- **执行步骤标准轨迹序列**：
  ```json
  {
    "intent": "CART_MUTATION",
    "reply": "已为您添加 2 份【精品五花肉】并提交点单~",
    "actionTrace": [
      "🔍 定位菜品: 精品五花肉",
      "🛒 加入购物车: 数量 x2",
      "🧾 自动提交点单"
    ],
    "actionCard": {
      "action": "CART_ADD_AND_SUBMIT",
      "dishId": 1,
      "dishName": "精品五花肉",
      "delta": 2,
      "autoSubmit": true,
      "confirmText": "确认点单并提交",
      "confirmPrompt": "已为您添加 2 份【精品五花肉】并自动提交点单。"
    }
  }
  ```
- **后端生成引擎 (`AgentB1CustomerCopilotEngine.buildActionTrace`)**：
  - Step 1: `🔍 定位菜品: <dishName>` —— 精准命中菜单实体与规格；
  - Step 2: `🛒 加入购物车: 数量 x<delta>` —— 变更购物车内存快照与计价；
  - Step 3 (自动落单分支): `🧾 自动提交点单` —— 触发无缝点单闭环；
  - Step 3 (普通加购分支): `⏳ 留存购物车待确认` —— 保持待结状态。

#### 6.3.2 小程序端动态渲染与步进动效
1. **Trace 归一化 (`formatActionTrace` in `dining.js`)**：
   前端接收到 `actionTrace` 数组后，自动解析图标 Emoji、标题与详情，转换为结构化步进模型：
   ```javascript
   { step: 1, icon: "🔍", title: "定位菜品", desc: "精品五花肉", status: "done" }
   ```
2. **界面动效展示 (`.copilot-trace-container`)**：
   - 对话流中渲染带有序号导引线的步骤进度组；
   - 每一步呈现完成打勾或动态状态，让顾客对 AI 的具身介入动作一目了然。

---

### 6.4 自主加菜下单全链路闭环 (Embodied Auto-Order Loop)

对于顾客发出的“点菜并下单”、“加两份五花肉直接落单”等高确定性动作，系统驱动全流程自动化闭环：

```mermaid
sequenceDiagram
  autonumber
  actor Customer as 顾客
  participant MP as 小程序 (dining.js)
  participant B1 as Agent B1 Copilot
  participant OrderAPI as 订单中心 (/order/submit)
  participant Kitchen as 后厨/服务员端

  Customer->>MP: 发送 “加两份精品五花肉并下单”
  MP->>B1: POST /api/customer/copilot/chat
  Note over B1: isAutoOrderIntent 命中<br/>生成 Action Trace<br/>构建 CART_ADD_AND_SUBMIT
  B1-->>MP: actionTrace + actionCard (autoSubmit=true)
  MP->>MP: 1. 渲染 Action Trace 步骤可视化
  MP->>MP: 2. 突变本地购物车 (cart), 触发 cartBadgeBounce 动画
  MP->>OrderAPI: 3. POST /customer/session/order/submit (自动落单)
  OrderAPI->>Kitchen: 派单至后厨 (PENDING/CONFIRMED)
  OrderAPI-->>MP: 返回 OrderSubmitResponse (batchNumber, totalAmount)
  MP->>MP: 4. 清空本地已下单购物车, 重新拉取 session 状态
  MP->>Customer: 5. 会话追加 Order Batch Status Card (含催单/退单按钮)
```

#### 6.4.1 前端响应式购物车联动与微动效
1. **菜品聚焦高亮**：
   定位到目标菜品后，页面自动标记 `highlightDishId`，触发 3.5s 柔和脉冲光晕，指引菜单目标。
2. **购物车弹跳微动效 (`@keyframes cartBadgeBounce`)**：
   加菜或落单时，`dining.js` 设置 `cartBouncing: true` 并延迟重置，悬浮购物车图标与数量角标播放 1.25 倍放大回弹弹性动画，数字与总额平滑刷新。

#### 6.4.2 自动落单与就餐批次状态卡片
1. **无缝落单调度**：
   检测到 `card.autoSubmit === true` 或用户输入命中 `/并下单|直接下单|立刻下单|立刻提交|自动下单|帮我下单/` 时，小程序在将菜品合入本地购物车后，立即调用 `api.post('/customer/session/order/submit', { sessionId, openid, items })`。
2. **会话内点单批次卡片 (`.order-batch-status-card`)**：
   落单成功后，系统在 Copilot 对话流中直接插入点单批次卡片：
   - 包含生成的批次号（如 `批次 #2`）、菜品明细与总金额；
   - 提供两大核心闭环动作：
     - **`[🔔 催单]`**：调用 `sendCopilotPreset` 发起加急催单，向后厨广播提醒；
     - **`[🛡️ 申请退单]`**：调用 `onBatchCardReturn`，向服务员端提交该批次未出餐菜品的退单审批。

---

## 7. 纯净浅色现代卡片体系与服务呼叫真链路闭环

### 7.1 图二 1:1 纯净白现代卡片与伪功能剥离
针对上一版本深暗主题，系统全面切换为对标设计图（图二）的**纯净白/浅灰色系卡片抽屉**：
1. **轻量纯白独立卡片**：
   - 信息卡片采用纯白 `#ffffff` 背景，搭配 `rgba(0, 0, 0, 0.04)` 微柔弥散阴影与 `1px solid #f1f5f9` 细腻边框；
   - 抽屉背景采用 `#f8fafc` 浅灰极简底衬，顶部浅灰药丸拖拽手柄 (`#cbd5e1`)；
   - 彻底移除了深黑色/暗夜色生硬风格，保证日间点餐光线下文字清晰度极高。
2. **坚决剥离无用伪入口**：
   - 彻底移除输入框左侧无实际落地业务场景的“拍照识别/相机 📷”图标，保持输入栏纯粹聚焦于文字与真实语音交互。

### 7.2 “帮我倒水/加水/呼叫服务员”端到端真实闭环
系统彻底杜绝大模型口头空泛答应，构建由后端真实持久化、WebSocket 实时广播到端侧可操作服务卡片的闭环：

```mermaid
sequenceDiagram
  autonumber
  actor Customer as 顾客
  participant MP as 小程序 (dining.js)
  participant B1 as 顾客端 Copilot (Backend)
  participant Outbox as 数据库 (waiter_notification_event)
  participant WaiterWS as 服务员工作台 (WebSocket)

  Customer->>MP: 发送 “帮我倒水”
  MP->>B1: POST /api/customer/copilot/chat
  Note over B1: 识别 SERVICE_ASSISTANCE<br/>持久化 WAITER_CALL 事件入 Outbox<br/>构建 ServiceCardDTO
  B1->>Outbox: INSERT INTO waiter_notification_event (event_type='WAITER_CALL')
  B1->>WaiterWS: STOMP 广播 /topic/store/{id}/waiters
  WaiterWS-->>WaiterWS: 播放铃声提醒 + 弹出待办：“【A01桌】需要倒水”
  B1-->>MP: actionTrace + serviceCard (包含事件ID与自助说明)
  MP->>Customer: 渲染 🚰 桌面专属服务卡片<br/>（展示状态、调料台自取水指引、取消呼叫按钮）
  
  opt 顾客点击取消呼叫
    Customer->>MP: 点击【取消呼叫】
    MP->>B1: POST /api/customer/copilot/service/cancel
    B1->>Outbox: UPDATE status='CANCELLED'
    B1->>WaiterWS: STOMP 广播 WAITER_CALL_CANCEL
    MP->>Customer: 卡片状态即刻更新为“已取消”，恢复常态
  end
```

- **Action Trace 步骤指示**：
  `[ "🔍 识别需求: 倒水服务", "🔔 呼叫服务员: 已向值班服务员广播待办", "📍 桌面定位: A01号桌（等待服务员前往）" ]`
- **具身服务卡片 (`copilot-service-card`)**：
  - 显示服务桌号（`#A01`）、需求项目（`倒水服务`）；
  - 贴心展示自助提示（`💡 店内自助饮水区位于调料台右侧，温水/大麦茶可免费自取`）；
  - 附带【取消呼叫】按钮，点击安全调用 `/api/customer/copilot/service/cancel`，前后端状态强一致。

---

## 8. 三端真实语音交互能力全量实装 (3-Terminal Real Voice)

### 8.1 微信小程序端 (WeChat Native Recorder)
1. **原生录音管理 (`wx.getRecorderManager`)**：
   - 麦克风按钮支持长按/点击录音，状态机严格处理录音生命周期（`start`、`stop`、`error`、`cancel`）；
   - 配备 400ms 触摸/点击防碰撞手势消抖机制，杜绝 `touchend` 与 `tap` 双触发。
2. **纯白卡片式声波 HUD 动效**：
   - 录音时弹出现代圆角录音悬浮条，配备绿点呼吸灯、动态计时器与 5 柱动态跳动音频波形（Waveform）；
   - 手指滑开时即刻切换为“松开手指，取消录音”，提示色温和过渡。
3. **语音识别与自动指令派发**：
   - 录音完成（时长 >= 800ms）后，调用后端音频识别接口（或离线降级），解析为文字后自动送入 Copilot 执行闭环。

### 8.2 Web 服务员端 (Waiter Copilot Web Speech API)
- 在 `WaiterCopilotDrawer.vue` 抽屉输入栏中集成现代浏览器原生 `SpeechRecognition` / `webkitSpeechRecognition`；
- 服务员点击话筒说话，即刻实时转写并填入输入框，自动触发查台、催单、退单审核指令，作业零敲击负担。

### 8.3 Web 店主端 (Owner Copilot Web Speech API)
- 在 `OwnerCopilotDrawer.vue` 经营抽屉中同样集成 Web Speech 原生语音识别引擎；
- 每次启动时动态创建干净的语音识别实例并于结束时妥善注销，彻底消除浏览器 `InvalidStateError`；
- 店主可通过口头语言快速发起：“看今天的净营收”、“有哪些菜品评分异常”，直接驱动 Generative UI 卡片呈现。

