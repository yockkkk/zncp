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
│                        ──────                          │ ◄── 顶部居中药丸拖拽把手 (Drag Handle, 80rpx * 8rpx)
│  ✨ 智味 AI 伙伴  ● (在线)                         ⚙  ✕   │ ◄── 顶部状态呼吸灯、设置齿轮与关闭
├────────────────────────────────────────────────────────┤
│  🟢 (清新绿光三叶草头像)                                │
│  ┌──────────────────────────────────────────────────┐  │ ◄── 纯净白独立卡片 (Pure White #ffffff)
│  │ [菜品] 精品五花肉                                  │  │     带高对比度方形徽标与柔和弥散阴影
│  │ 单价: ¥38.00 | 口味: 秘制香辣                      │  │
│  └──────────────────────────────────────────────────┘  │
│                                                        │
│  🔍 步骤追踪: [✓ 定位] ➔ [✓ 加购] ➔ [✓ 自动提交]      │ ◄── Action Trace 具身步骤条
│                                                        │
│  ┌──────────────────────────────────────────────────┐  │ ◄── 订单批次状态卡片 / 桌面服务卡片
│  │ 🧾 点单批次 #2026091901 (已入后厨)                 │  │
│  │ 明细: 精品五花肉 x2 (¥76.00)                      │  │
│  │ [🔔 催单]              [🛡️ 申请退单]             │  │ ◄── 快捷催单/退单闭环按钮
│  └──────────────────────────────────────────────────┘  │
├────────────────────────────────────────────────────────┤
│  [🔥 招牌推荐]  [⏱️ 查后厨进度]  [🔔 呼叫服务员]  [💧 倒水]   │ ◄── 底部快捷胶囊芯片条 (Quick Chips)
├────────────────────────────────────────────────────────┤
│  [ 打字或对我说 “加两份五花肉并下单”...          ] (🎙️) (➤) │ ◄── 纯白悬浮药丸胶囊输入栏 (纯净文字与真实语音)
└────────────────────────────────────────────────────────┘
```

#### 6.2.1 顾客端小程序抽屉 (`pages/dining/dining.wxml`, `wxss`, `js`)
1. **容器与抓手 (`.copilot-drawer`)**：
   - 采用半屏浅灰底衬卡片浮层（`background: #f8fafc`），顶部圆角 `border-top-left-radius: 40rpx`、`border-top-right-radius: 40rpx`，微柔弥散阴影 `0 -10rpx 40rpx rgba(0, 0, 0, 0.08)`；
   - 顶部居中药丸拖拽手柄 (`.copilot-drag-handle`)：`width: 80rpx; height: 8rpx; border-radius: 999rpx; background: #d1d5db`；
   - 顶部 Header (`.copilot-header`)：呈现深炭灰标题 `#0f172a`（font-weight 800）、翠绿呼吸在线状态点 (`.copilot-status-dot: #10b981`)、设置齿轮按钮 (`.copilot-gear-btn`) 及轻量关闭图标。
2. **清新绿光三叶草头像 (`.copilot-msg-avatar`)**：
   - 助手回复左侧渲染清新绿色圆形头像，内置多重径向渐变三叶草光晕核心（`#bef264` -> `#22c55e` -> `#15803d`），内含能量高光点 (`.copilot-orb-inner`)，视觉科技感与亲和力并重。
3. **纯白独立卡片与方形徽标 (`.copilot-structured-card`, `.copilot-msg-bubble`)**：
   - 助手消息气泡与信息卡片采用纯白 `#ffffff` 独立容器，边框 `1rpx solid #edf2f7`，配备极柔微浮雕弥散阴影 (`box-shadow: 0 4rpx 18rpx rgba(0, 0, 0, 0.04)`)；
   - 卡片左上角配备鲜艳高饱和度方形徽标 (`.structured-card-badge`)，标明分类属性（如 `[菜品]`、`[加购]`、`[点单]`、`[推荐]`），下方排布单价、口味标签与辅助描述。
4. **底部横向滑动快捷胶囊芯片条 (`<scroll-view class="copilot-chips-bar" scroll-x="true">`)**：
   - 紧贴输入栏上方锚定，纯白胶囊药丸（`background: #ffffff`，边框 `1rpx solid #e2e8f0`，字体 `#334155`），支持丝滑横向惯性滚动；
   - 内置前置彩色 Emoji（如 `[🔥 招牌推荐]`、`[⏱️ 查后厨进度]`、`[🔔 呼叫服务员]`、`[💧 帮我倒水]`），单手轻触即可组装意图发送。
5. **纯白现代悬浮胶囊输入栏 (`.copilot-input-bar`) 与伪入口剥离**：
   - 整体造型为纯白悬浮药丸圆角（`background: #ffffff; border: 1rpx solid #e2e8f0; border-radius: 999rpx`），底部自适应吸顶及全面屏安全边距 (`calc(16rpx + env(safe-area-inset-bottom))`)；
   - **彻底剥离伪功能**：坚决剔除了早期版本无实际业务支撑的拍照/相机按钮（`📷`），输入框纯粹聚焦于文字输入与真实语音交互；
   - **向后兼容守卫**：在 `dining.js` 中完整保留 `onCopilotAccessory()` 空安全兜底方法，保障历史自动化测试与断言 100% 稳定运行；
   - 居中友好提示文案（`“打字或对我说 “加两份五花肉并下单”...”`），右侧集成原生语音录制按钮（`#10b981`）与圆形发送按键。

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

## 7. 纯净浅色现代卡片体系与服务呼叫真链路闭环 (Milestone 1 & Milestone 2)

### 7.1 图二 1:1 纯净白现代卡片与伪功能剥离 (Milestone 1)
针对上一版本深暗色调与生硬霓虹边框，系统在 Milestone 1 全面切换为对标设计参考图（图二）的**纯净白/浅灰色系现代卡片抽屉视觉规范**：
1. **纯净白独立卡片与浅灰底衬**：
   - 消息气泡（`.copilot-msg-bubble`）与各类信息卡片采用纯白 `#ffffff` 独立容器，边框精致为 `1rpx solid #edf2f7`，配备极轻微柔弥散阴影（`box-shadow: 0 4rpx 18rpx rgba(0, 0, 0, 0.04)`）；
   - 抽屉整体底色切换为清爽浅灰 `#f8fafc`，顶部圆角弧度 `border-top-left-radius: 40rpx`、`border-top-right-radius: 40rpx`，柔和上边缘阴影 `0 -10rpx 40rpx rgba(0, 0, 0, 0.08)`；
   - 顶部居中极简药丸拖拽手柄（`.copilot-drag-handle`）：尺寸规整为 `width: 80rpx; height: 8rpx; border-radius: 999rpx; background: #d1d5db`；
   - 助手头像（`.copilot-msg-avatar`）：清新绿色圆形头像，内置三叶草光晕核心（`#bef264` -> `#22c55e` -> `#15803d`），活力与科技感兼备；
   - 顶部标题区（`.copilot-header`）：深炭黑主标题 `#0f172a`（font-weight 800），配合翠绿呼吸点（`#10b981`）与轻量设置/关闭按钮。
2. **纯白悬浮药丸输入栏与伪入口彻底剔除**：
   - 底部输入栏（`.copilot-input-bar`）设计为纯白高雅药丸胶囊（`background: #ffffff; border: 1rpx solid #e2e8f0; border-radius: 999rpx`）；
   - **坚决剔除伪入口**：彻底剥离早期版本无实际业务场景支撑的“相机/拍照识别（`📷`）”图标按钮（`.copilot-accessory-btn`），输入框纯粹聚焦于文字键入与真实语音交互；
   - **100% 向后兼容性**：在 `dining.js` 中完整保留 `onCopilotAccessory()` 空安全兜底实现，保障自动化测试用例（如 `dining_action_trace.test.cjs` 与 `dining_m2_adversarial_challenge.test.cjs`）无缝通过。

---

### 7.2 顾客端服务呼叫真链路闭环体系 (Milestone 2)
系统彻底杜绝大模型口头空泛答应的“幻觉承诺”，构建了由服务端物理服务意图引擎识别、数据库持久化落库、WebSocket 实时全网广播、端侧具身服务卡片交互与双向撤回取消的完整工程闭环：

```mermaid
sequenceDiagram
  autonumber
  actor Customer as 顾客端小程序
  participant Engine as Agent B1 Copilot 引擎
  participant Service as CustomerCopilotServiceImpl
  participant Outbox as 数据库 (waiter_notification_event)
  participant STOMP as WebSocket 广播中心
  participant WaiterMP as 服务员小程序工作台
  participant WaiterWeb as 服务员 Web Copilot 抽屉

  Customer->>Engine: POST /api/customer/copilot/chat ("帮我倒水")
  Note over Engine: checkServiceAssistance 意图检测<br/>1. 命中物理服务词法 ("倒水")<br/>2. 排除餐饮菜品干扰 ("水煮肉片"等)<br/>3. 生成 3 步 Action Trace<br/>4. 组装 ServiceCardDTO (status=PENDING)
  Engine-->>Service: 返回 CustomerCopilotChatResponse (含 serviceCard)
  Service->>Outbox: persistAndBroadcastServiceCall: 写入 waiter_notification_event<br/>(event_type='WAITER_CALL', status='PENDING')
  Service->>STOMP: convertAndSend("/topic/store/{id}/waiters", eventDTO)
  par 服务员多端并发告警
    STOMP-->>WaiterMP: 推送 WAITER_CALL 事件<br/>• wx.vibrateShort 物理震动<br/>• wx.showToast 顶部弹窗<br/>• 挂载 latestServiceCall 待办卡片
    STOMP-->>WaiterWeb: 推送 WAITER_CALL 事件<br/>• Web Audio API 双频和弦铃声 (880Hz->1318.5Hz)<br/>• ElNotification.warning 悬浮通知<br/>• 抽屉追加带操作服务卡片
  end
  Service-->>Customer: 下发 actionTrace + serviceCard (携带持久化 eventId)
  Customer->>Customer: 渲染 🚰 桌面专属服务卡片<br/>(桌号#A01、倒水服务、自取水指引、[取消呼叫]按钮)

  opt 顾客主动撤回呼叫
    Customer->>Service: POST /api/customer/copilot/service/cancel ({ eventId, sessionId })
    Note over Customer: 乐观更新: 状态即刻置为 CANCELLED<br/>隐藏取消按钮防止重入
    Service->>Outbox: UPDATE status='CANCELLED' WHERE id=eventId
    Service->>STOMP: 广播 WAITER_CALL_CANCEL 事件
    STOMP-->>WaiterMP: 清理 latestServiceCall 待办横幅
    STOMP-->>WaiterWeb: ElNotification.info 提示呼叫已取消
    Service-->>Customer: 返回取消成功响应
  end
```

#### 7.2.1 核心组件与关键实现细节
1. **服务意图检测引擎 (`AgentB1CustomerCopilotEngine.checkServiceAssistance`)**：
   - 精准匹配 6 大类物理服务诉求：`倒水服务`（"帮我倒水"、"加水"）、`纸巾服务`（"拿纸巾"、"餐巾纸"）、`餐具服务`（"多拿两双筷子"、"拿勺子"）、`打包服务`（"打包盒"、"打包袋"）、`呼叫服务员`（"叫人过来"、"人工服务"）；
   - **菜品词法安全过滤**：严格排除含有“水”字的菜品名称（如“水煮肉片”、“水果沙拉”、“水饺”、“糖水”），杜绝顾客点选“加一份水饺”时错误触发倒水服务呼叫；
   - **结构化 3 步 Action Trace**：
     1. `🔍 识别需求: <serviceType>`
     2. `🔔 呼叫服务员: 已向值班服务员广播待办`
     3. `📍 桌面定位: <tableNumber>号桌（等待服务员前往）`
   - 生成 `ServiceCardDTO`：包含图标（`🚰`、`🧻`、`🥢`、`🥡`、`🔔`）、标题（`"桌面专属服务"`）、状态（`"PENDING"`）、状态描述（`"服务员已接单前往"`）、桌号、服务类型及自助温馨提示（如`"💡 店内自助饮水区位于调料台右侧，温水/大麦茶可免费自取"`）。
2. **事件持久化与出餐业务严格隔离 (`waiter_notification_event`)**：
   - 插入 `waiter_notification_event` 表，设定 `event_type = 'WAITER_CALL'`，`status = 'PENDING'`，将完整的 `WaiterRecommendationEventDTO` 序列化持久化至 `payload_json`；
   - **出餐与财务防污染隔离**：`WaiterNotificationServiceImpl.listOrders` 强制使用 `eventType = 'CUSTOMER_ORDER'` 条件查询，确保服务呼叫事件绝不污染后厨待制作菜品流水、订单批次及店面财务营收对账报表；
   - **反序列化兼容保护**：在 `WaiterRecommendationEventDTO` 类上标注 `@JsonIgnoreProperties(ignoreUnknown = true)`，避免后台 Outbox 补偿轮询器（`dispatchPendingEvents`）因字段扩充抛出 Jackson 异常。
3. **服务员双端实时广播与多模态告警**：
   - **广播通道**：STOMP Topic `/topic/store/{storeId}/waiters`；
   - **微信小程序服务员工作台 (`pages/index/index.js`)**：
     - `handleWaiterRealtimeEvent` 监听 `WAITER_CALL`；
     - 触发机身短震动 `wx.vibrateShort()`；
     - 弹出顶部浮动 Toast：`🔔 【{table}】顾客需要{service}`；
     - 页面顶端高亮挂载 `latestServiceCall` 待办卡片，支持一键知晓或标记处理；
   - **Web 服务员端工作台 (`WaiterCopilotDrawer.vue`)**：
     - 原生 WebSocket STOMP 自动重连监听器；
     - Web Audio API 双频和弦提示音：`playNotificationChime` 采用 880Hz（A5音）平滑滑移至 1318.5Hz（E6音），音色优雅清脆；
     - Element Plus 悬浮告警：`ElNotification.warning({ title: '顾客服务呼叫', message: '...' })`。
4. **具身服务卡片交互与双向撤回机制**：
   - 顾客端抽屉内渲染 `.copilot-service-card` 结构化卡片；
   - 底部提供【取消呼叫】按钮（`bindtap="cancelServiceCall"`）；
   - **乐观 UI 更新**：点击取消即刻本地标记 `status: 'CANCELLED'`，状态文案变为“已取消呼叫”，自动隐藏取消按钮杜绝重复触发；
   - **安全撤回接口**：异步调用 `POST /api/customer/copilot/service/cancel`（在 `SecurityConfig` 中配置 `.permitAll()` 保证免鉴权畅通调用），服务端将数据库事件状态翻转为 `CANCELLED`，并通过 WebSocket 广播 `WAITER_CALL_CANCEL` 事件，协同清除服务员端待办提醒。

---

## 8. 三端真实语音交互能力全量实装 (Milestone 3)

### 8.1 微信小程序端真实语音录制与防抖体系 (`pages/dining/dining.js`, `wxss`)
小程序端接入微信官方原生录音管理器（`wx.getRecorderManager()`），构建了集长按手势、声波 HUD、手势消抖及安全降级于一体的生产级语音交互能力：

1. **按住说话与松开执行手势设计**：
   - 麦克风图标支持按下长按（`catchtouchstart="startCopilotRecord"`）与抬手释放（`catchtouchend="stopCopilotRecord"`）；
   - 上滑触发取消（`touchmove` 判定 Y 轴位移差超过 50px 时激活 `copilotRecordCancelling = true`）；
   - HUD 界面呈现 5 柱动态跳动波形条与实时录音计时器，滑移时即刻呈现警示红底及“松开手指，取消发送”文案。
2. **400ms 触摸/点击防碰撞手势消抖 (`_lastTouchEndTime`)**：
   - **问题现象**：在移动端 WebView 与微信手势层，手指离开屏幕时触发 `touchend` 后约 10~30ms 微信系统会自动合成并派发一个 `tap` 事件给同一按钮绑定的 `toggleVoiceMode`，导致松手停止录音后又被误判为“点击切换”，再次触发意外录音；
   - **解决方案**：在 `stopCopilotRecord` 与 `cancelCopilotRecord` 离开手势时，精确记录 `this._lastTouchEndTime = Date.now()`；
   - 在 `toggleVoiceMode` 开头增加防御拦截：
     ```javascript
     if (_e && _e.type === 'tap' && this._lastTouchEndTime && (Date.now() - this._lastTouchEndTime < 400)) {
       return;
     }
     ```
   - 彻底阻断 400ms 内连带派发的虚假 `tap` 事件，同时保证通过键盘模式/纯点击唤起录音的流畅可用。
3. **空闲取消状态安全自愈**：
   - 在 `cancelCopilotRecord` 中加入前置状态校验：`if (!this.data.copilotRecording) { this.setData({ copilotRecordCancelling: false }); return; }`；
   - 避免在录音尚未就绪或已结束状态下误触取消导致 `copilotRecordCancelling: true` 永久残留挂死。
4. **幂等初始化与生命周期销毁守卫**：
   - `initCopilotRecorder()` 设置 `_copilotRecorderInited` 标识，严防多轮页面生命周期重复绑定 `onStop`、`onError` 监听器造成内存泄漏与回调雪崩；
   - 在页面 `onUnload()` 中对录音机实例进行彻底重置与解绑。
5. **安全上传失败友好降级**：
   - 语音文件上传识别失败（`uploadFile.fail`）时，弹出友好轻提示 `wx.showToast({ title: '语音识别失败，请重试', icon: 'none' })`；
   - 彻底移除了早前测试桩代码中降级硬编码字符串（`"帮我倒水"`）并自动派发服务单的隐患，杜绝非预期骚扰服务员。

---

### 8.2 Web 服务员端语音识别 (`WaiterCopilotDrawer.vue`)
1. **浏览器原生 Web Speech API 接入**：
   - 集成 `window.SpeechRecognition || window.webkitSpeechRecognition`；
   - 配置目标语言 `recognition.lang = 'zh-CN'`，单次识别 `continuous = false`，`interimResults = false`；
2. **状态联动与即时指令派发**：
   - 点击话筒触发录音动画，图标呈现呼吸脉冲与动态波形；
   - 语音输入转写成功（`onresult`）后，自动提取文本并置入输入框，直接调用 `sendWaiterCopilotCommand` 派发执行，实现“催3号桌菜”、“查待清台”秒级口述调度；
3. **生命周期防御**：
   - 页面隐藏、抽屉折叠（`watch: drawerVisible`）或组件销毁（`onUnmounted`）时主动调用 `recognitionInstance.abort()` 释放麦克风硬件资源。

---

### 8.3 Web 店主端语音识别与 W3C 单次使用规范生命周期保护 (`OwnerCopilotDrawer.vue`)
1. **单次使用规范与实例动态重建 (W3C Single-Use Compliance)**：
   - **Chromium / Blink 内核机制**：按照 W3C SpeechRecognition 规范定义，一个已经 `stop()` 或 `abort()` 结束的识别实例不能再次调用 `.start()`，否则立即抛出 `DOMException: Failed to execute 'start' on 'SpeechRecognition': recognition has already started.`；
   - **实现方案**：在 `startSpeechRecognition` 中，若检测到旧实例立即执行 `recognition.abort()` 并重置 `recognition = null`；每次语音识别启动时均通过 `initSpeechRecognition()` 创建全新干净实例；
2. **全流程全生命周期清理**：
   - 在 `rec.onerror`、`rec.onend` 以及外部调用的 `stopSpeechRecognition()` 中，均统一将 `recognition = null` 并重置 `isListening.value = false`；
   - 组件卸载（`onUnmounted`）时妥善执行 `recognition.abort()`，杜绝孤儿识别进程后台录音；
3. **完备的异常反馈指引**：
   - 针对 `no-speech`：友好提示“未检测到语音输入，请重试”；
   - 针对 `not-allowed`：明确提示“麦克风权限被拒绝，请在浏览器地址栏允许麦克风访问”；
   - 针对 `audio-capture`：提示“未检测到可用麦克风硬件输入设备”；
   - 针对用户主动取消（`aborted`）：静默清理状态，不打扰用户体验。

