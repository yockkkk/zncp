# 计划：店主 BI Copilot 重构为真正的数据智能体（LLM Function Calling 全量重构 + 部署验证）

> 版本 v3（实现级细节版）。用户诉求原文：**"不要按样例做答案，我需要的是真正的智能体，在机器人能活的所有数据中，对数据进行调取处理的智能体，查数据，能在需要的时候调取工具做图，在需要的时候帮用户跳转到对应数据页面的智能体！！！我的问题都只是举例"**。已确认决策：完整 Function Calling 重构；交付含测试→提交推送→部署服务器→线上验证。

---

## 0. 现状诊断（已实读代码证实，为什么现在不是智能体）

| # | 问题 | 证据位置 |
|---|------|---------|
| 1 | 意图识别 = 关键词正则，词典外必拒答 | `agent/bi/DataQueryAgent.java` `recognizeIntent()` L155-208（7 个枚举意图）；`service/impl/OwnerBiServiceImpl.java` `matchSales/matchRevenue/...` L199-208 |
| 2 | 实体提取 = 词典 + 停用词剔除 → 产出过「肉多少人」垃圾实体 | `DataQueryAgent.extractEntities()` L377-393（stopPhrases 数组硬编码） |
| 3 | 每种意图绑定一条预制报表与模板叙事（"按样例做答案"） | `DataAnalysisAgent`（全 String.format 模板）、`ReportAgent`、`OwnerBiServiceImpl` L580-638 叙事拼接 |
| 4 | 思考链造假：耗时硬编码 3ms/12ms/8ms/5ms | `OwnerBiServiceImpl` L67-75、L149-179 |
| 5 | 硬编码业务文案混入代码 | `OwnerBiServiceImpl` L442「王浩逃单(¥117)与张晓婷换桌未结(¥60)」 |
| 6 | BI 链路零 LLM 参与 | 全链 grep `chat/completions` 仅命中 4 处非 BI 服务（AiRerank/Script/Voice/Vision/AgentB1） |
| 7 | 线上数据雷同（猪肉/狗肉查询都返回 34份/31笔/28桌） | 服务器 jar 为旧版本；工作区有未提交的修复（`git status`：DataQueryAgent/OwnerBiServiceImpl 等 M + MultiIngredientConsumptionVO 未跟踪）但从未部署 |
| 8 | 真实资产：11 个真实 SQL 工具（保留复用） | `service/OwnerBiToolRegistry.java`（Tool1-11）+ `mapper/DataAnalyticsMapper.java`（注解 SQL，JOIN recommendation_feedback/dish/dining_session，MySQL8/H2 双兼容） |

**前端契约（零改动复用）**：`OwnerCopilotDrawer.vue` 渲染 `OwnerCopilotChatResponse{conversationId, query, narrative(markdown), thoughtSteps[ThoughtStepVO{step,title,description,toolName,toolArguments,executionDurationMs,status}], generativeWidgets[GenerativeWidgetVO{id,type,title,data,echartsOption,exportData}], deepLinks[DeepLinkVO{title,description,path,query,icon}], dataLineage}`。已有 widget type：`BAR_CHART/LINE_CHART/PIE_CHART/METRIC_CARDS/TAG_PILLS/ADVISORY_ALERT/TABLE_STATUS_BADGE/KPI_CARD/METRIC_CARD_GROUP`。

---

## 1. 目标架构（重构后）

```
POST /api/owner/copilot/chat (OWNER/ADMIN，鉴权不变)
  └─ OwnerBiServiceImpl.chat()  ← 重写：唯一路径
       └─ BiAgentOrchestrator.run(request)
            ├─ BiAgentContext.build()      ← 全库数据字典 + 实时词汇表 + 今天日期 + 口径红线
            ├─ 会话记忆(conversationId)     ← 最近12条，30min TTL
            └─ FC 循环（≤8轮，JSON 模式协议）：
                 LLM 输出 {"thought","tool","arguments"}
                   ├─ query_sales_aggregation ──┐
                   ├─ compare_ingredients       │ 全部执行真实 SQL
                   ├─ query_ingredient_detail   │（DataAnalyticsMapper /
                   ├─ search_dishes             │  OwnerBiToolRegistry 复用+新增）
                   ├─ query_dish_reviews        │
                   ├─ query_session_stats       │
                   ├─ query_revenue_summary     │
                   ├─ query_waiter_performance  │
                   ├─ query_table_panorama / query_abnormal_clear_logs
                   ├─ query_customer_profiles ──┘
                   ├─ render_chart(...)   ← 智能体决定画图（数据须来自本轮工具结果，防编造）
                   ├─ navigate(page,...)  ← 智能体决定跳转（页面白名单）
                   └─ reply_directly(narrative) ← 终答（markdown）
            └─ 组装 OwnerCopilotChatResponse（真实思考链/真实耗时/真实血缘）
  降级：Key缺失/超时/熔断 → 诚实报错（thoughtSteps 标 FAILED），绝不伪装回答
```

---

## 2. 改动清单（逐文件实现细节）

### 2.1 新增 `config/BiCopilotProperties.java`
```java
@ConfigurationProperties(prefix = "ai.bi")
@Data
public class BiCopilotProperties {
    private String apiKey;                 // ${DEEPSEEK_API_KEY:}
    private String baseUrl = "https://api.deepseek.com";
    private String model = "deepseek-flash";   // 用户红线：禁 pro 系列
    private int maxRounds = 8;
    private long timeoutMs = 20000;
    private boolean enabled = true;        // false 可整体关闭 FC 走诚实报错
}
```
启动类（`FoodRecommendApplication` 或现有 `@ConfigurationPropertiesScan` 位置）纳入扫描（执行时 grep 现有 `@EnableConfigurationProperties`/`@ConfigurationPropertiesScan` 写法照抄）。

### 2.2 修改 `src/main/resources/application-template.yml`
在 `ai:` 块（L25-51）后追加：
```yaml
  # 店主 BI Copilot 智能体：Function Calling 工具循环。
  # 模型只能用 flash 系列（deepseek-flash）；pro 系列成本高且用户明确禁用。
  bi:
    api-key: ${DEEPSEEK_API_KEY:}
    base-url: https://api.deepseek.com
    model: deepseek-flash
    max-rounds: 8
    timeout-ms: 20000
    enabled: ${BI_COPILOT_ENABLED:true}
```

### 2.3 新增 `agent/bi/fc/DeepSeekChatClient.java`
照抄 `AiRerankServiceImpl` L270-300 的成熟模式（JSON mode + baseUrl + Key 判空）：
```java
@Component
@RequiredArgsConstructor
public class DeepSeekChatClient {
    private final OkHttpClient httpClient;          // 复用现有 Bean（OwnerBiServiceImpl 已注入同款）
    private final BiCopilotProperties props;
    private final ObjectMapper objectMapper = new ObjectMapper();

    /** messages: [{role, content}]；返回模型 content 字符串。Key 缺失/超时/非200/空回包 → 抛 BiAgentUnavailableException */
    public String chat(List<Map<String, String>> messages) { /* POST {baseUrl}/chat/completions,
        body: {model, messages, response_format:{type:"json_object"}, temperature:0.2, max_tokens:2000} */ }
}
```
要点：`OkHttpClient` 需按 `props.timeoutMs` 调 `newBuilder().callTimeout(...).build()` 派生实例（不污染全局 Bean）；日志只打状态码与耗时，**不打 Key**。

### 2.4 新增 `agent/bi/fc/BiAgentContext.java`（让智能体"活在所有数据中"）
每次请求动态构建 System Prompt（一次 DB 查询装配，缓存 60s）：
```java
@Component
@RequiredArgsConstructor
public class BiAgentContext {
    private final DishMapper dishMapper;
    private final UserMapper userMapper;
    private final OwnerBiToolRegistry toolRegistry;   // 复用 listKnownIngredientTokens()

    /** 返回完整 system prompt 文本 */
    public String buildSystemPrompt() { ... }
}
```
**System Prompt 全文（写入代码常量 + 动态段拼接）**：
```
你是「智味经营 AI 专属顾问」，一家餐饮门店店主的数据智能体。你通过调用工具访问门店真实数据库，回答任何经营问题。

【工作规则——必须遵守】
1. 所有数字必须来自工具返回结果；工具没返回的数字严禁编造。
2. 查不到数据就明说"系统中没有…数据"，并给出可继续追问的建议方向。严禁虚构、严禁用估计值冒充真实值。
3. 指标口径：菜品"出餐份数"=recommendation_feedback 出餐流水数量求和，≠生鲜原料消耗克重；"就餐人数"=会话 party_size 求和；"日均"=有效营业日总和÷有效天数（严禁盲目除以30）；营业额=Σ已采纳出餐菜品单价×数量，实收=营业额-异常清台损失。
4. 当问题适合可视化（对比、趋势、占比）时，先调用查询工具拿到数据，再调用 render_chart 画图；数据必须引用你刚查到的真实结果。
5. 当用户问"在哪看/带我去/打开…页面/看板"或答案能被某个管理页面支撑时，调用 navigate 提供跳转。
6. 问题信息不足时，调用 reply_directly 主动追问澄清（一次最多追问 2 个关键参数：如时间范围、维度）。
7. 与门店经营无关的问题（天气/股票/闲聊），礼貌说明职责边界后 reply_directly。
8. 今天日期：{TODAY}。时间筛选参数用 ISO 格式 yyyy-MM-dd。

【全库数据字典（真实表与字段语义）】
- dish 菜品：id,name,category(分类),price,calories,protein,fat,carbohydrate,taste,scene,tags,ingredients(配料，逗号分隔),sales(累计销量),stock(库存),status(1在售),gross_margin(毛利率),image_url,create_time
- store_table 餐桌：id,table_number,status(0空闲/1就餐中/2待清理),current_session_id
- dining_session 就餐会话：id,store_id,table_id,party_size(就餐人数),status(PENDING_CONFIRM/ACTIVE/PAID/COMPLETED/CANCELLED),accumulated_tags_json,create_time
- dining_session_member 会话成员：session_id,openid
- recommendation_record 推荐记录：id,session_id,waiter_id,adopted,create_time
- recommendation_feedback 出餐流水（核心事实表）：id,record_id,waiter_id,source_type,adopted_dish_id,quantity(出餐份数),rating,note,status(SERVED/COMPLETED 有效；CANCELLED 冲销),create_time
- dish_review 菜品评价：id,session_id,order_id,store_id,table_id,openid,dish_id,rating,overall_rating,service_rating,content,cleaned_content,audit_status(APPROVED/…),feedback_type,create_time
- dish_anomaly_log 菜品异常预警：dish_id,dish_name,anomaly_type,severity,metric_name,metric_value,threshold_value,trigger_reason,chef_recommendation,status(UNRESOLVED/…)
- abnormal_table_clear_log 异常清台（跑单/换桌未结）：table_number,waiter_name,reason,unpaid_amount,created_at
- customer_global_profile 顾客全局档案：diet_lifestyles,avoid_ingredients,allergens,diseases,accumulated_tastes_json
- user 员工：username,real_name(可能加密 enc: 前缀，工具会自动解密),role(OWNER/ADMIN/WAITER),status

【本店实时词汇表（请求时从数据库装配，模型据此理解"店里有什么"）】
- 在售菜品（name|category|price）：{DISH_LIST_TOP50}
- 配料词汇（dish.ingredients 去重）：{INGREDIENT_TOKENS}
- 菜品分类：{CATEGORIES}
- 服务员名单：{WAITER_NAMES}

【工具目录】（共 {N} 个，参数 schema 见下）
{TOOL_CATALOG_JSON}

【输出协议——每轮只输出一个 JSON 对象，禁止输出其他任何文字】
{"thought":"一句话说明本轮推理","tool":"工具名","arguments":{...}}
```
词汇表装配细节：菜品 Top50（按 sales 降序，`name|category|¥price` 拼接，防 token 膨胀）；配料 token 去重上限 80；分类 `SELECT DISTINCT category`；服务员 `role IN ('WAITER','ADMIN','OWNER') AND status=1`（realName 有 `enc:` 前缀时经 `PrivacyCryptoService.decryptNullable` 解密——复用 `OwnerBiToolRegistry.resolveUserName` 逻辑抽成公共方法）。

### 2.5 新增 `agent/bi/fc/BiToolCatalog.java`（工具 schema，静态定义）
每个工具：名称、一句话说明、参数 JSON Schema。**12 个工具**：

| 工具名 | 参数 schema（摘要） | 后端实现（全部真实数据） |
|---|---|---|
| `query_sales_aggregation` | `dimension: enum(dish,category,day,waiter)`；`metric: enum(servings,revenue,orders)`（每行实际同时返回三项，此参数仅提示排序）；`start,end: yyyy-MM-dd 可空`；`dish_name,category: 可空`；`limit: 1-50 默认10` | 新增 `DataAnalyticsMapper.querySalesAggregation`（见 2.6，`<choose>` 白名单拼 GROUP BY，禁 LLM 触达 SQL 文本） |
| `compare_ingredients` | `ingredients: string[1..5]`（如 ["猪肉","牛肉"]）；`start,end 可空` | 循环调用 `OwnerBiToolRegistry.queryIngredientServings`（既有真实 SQL，tag/keyword 映射在 `resolveIngredientTag/Keyword`） |
| `query_ingredient_detail` | `ingredient: string`；`start,end 可空` | 同上单食材版，返回 `IngredientConsumptionVO`（含 dishDetails 明细、就餐人次、桌次） |
| `query_all_ingredients_ranking` | `start,end 可空` | 复用 `queryAllIngredientsRanking` |
| `search_dishes` | `keyword,category,ingredient 可空`；`limit≤20` | `DishMapper` LambdaQueryWrapper（复用 Tool2 的查询风格） |
| `query_dish_reviews` | `dish_name, sentiment: enum(positive,negative,all) 可空`；`rating_min: 1-5 可空`；`start,end 可空`；`limit≤20 默认10` | 新增 `DataAnalyticsMapper.queryDishReviews`（JOIN dish 取菜名；`audit_status='APPROVED'`） |
| `query_session_stats` | `dimension: enum(day,table)`；`start,end 可空` | day → 复用 `queryHeadcountStats`（+dailyTrend）；table → `queryTableTurnoverRate` |
| `query_revenue_summary` | `start,end 可空` | 复用 `queryStoreRevenueSummary`（含异常清台损失对账） |
| `query_waiter_performance` | `waiter_name 可空`；`start,end 可空` | 复用 `queryWaiterPerformance`（name→id：先 `userMapper` like realName/username） |
| `query_table_panorama` | 无参 | 复用 `queryTablePanorama` |
| `query_abnormal_clear_logs` | `start,end 可空`；`limit≤20` | 复用 `tableService.listAbnormalClearLogs` |
| `query_customer_profiles` | 无参 | 复用 `queryCustomerProfilesSummary` |
| `render_chart` | `type: enum(bar,line,pie)`；`title: string`；`data: array[{name,value}]（≤50）`；`x_label,y_label,series_name: string 可空` | Orchestrator 直接构造（见 2.8） |
| `navigate` | `page: enum(analytics,dishes,tables,users,dish-reputation,records,dashboard)`；`reason: string` | 页面白名单 → DeepLinkVO（见 2.8） |
| `reply_directly` | `narrative: string(markdown)` | 终答，循环结束 |

（表中 13 行 = 11 查询 + render_chart/navigate/reply_directly，实现时按此清点。）

### 2.6 新增 `DataAnalyticsMapper` 两个方法（注解 SQL，MySQL8/H2 双兼容，沿用现有 `<script>` 写法）
```java
// 通用销售聚合：dimension 已在 Java 层枚举校验后传入；每行同时返回三种指标
@Select("<script>" +
  "SELECT " +
  "  <choose>" +
  "    <when test=\"dimension == 'dish'\"> d.id AS groupKey, d.name AS groupName, d.category AS extra </when>" +
  "    <when test=\"dimension == 'category'\"> d.category AS groupKey, d.category AS groupName, COUNT(DISTINCT d.id) AS extra </when>" +
  "    <when test=\"dimension == 'waiter'\"> COALESCE(fb.waiter_id,0) AS groupKey, " +
  "        COALESCE(u.real_name, CONCAT('服务员#', COALESCE(fb.waiter_id,0))) AS groupName, u.id AS extra </when>" +
  "    otherwise> CAST(DATE(fb.create_time) AS CHAR(10)) AS groupKey, CAST(DATE(fb.create_time) AS CHAR(10)) AS groupName, NULL AS extra </otherwise>" +
  "  </choose>" +
  "  , COALESCE(SUM(fb.quantity),0) AS servings, " +
  "  COALESCE(SUM(fb.quantity * d.price),0) AS revenue, COUNT(DISTINCT fb.id) AS orders " +
  "FROM recommendation_feedback fb JOIN dish d ON fb.adopted_dish_id = d.id " +
  "LEFT JOIN user u ON fb.waiter_id = u.id " +
  "WHERE (fb.status IS NULL OR fb.status != 'CANCELLED') " +
  "  <if test='dishName != null'> AND d.name LIKE CONCAT('%',#{dishName},'%') </if>" +
  "  <if test='category != null'> AND d.category = #{category} </if>" +
  "  <if test='start != null'> AND fb.create_time &gt;= #{start} </if>" +
  "  <if test='end != null'> AND fb.create_time &lt;= #{end} </if>" +
  "GROUP BY groupKey, groupName " +   // waiter 维度 real_name 可能是 enc: 密文 → Java 层解密替换后再排序返回
  "ORDER BY servings DESC LIMIT #{limit}" +
  "</script>")
List<Map<String, Object>> querySalesAggregation(@Param("dimension") String dimension,
    @Param("dishName") String dishName, @Param("category") String category,
    @Param("start") LocalDateTime start, @Param("end") LocalDateTime end, @Param("limit") int limit);

@Select("<script>" +
  "SELECT dr.id, d.name AS dishName, dr.rating, dr.overall_rating, dr.service_rating, " +
  "  COALESCE(dr.cleaned_content, dr.content) AS content, dr.feedback_type, dr.create_time " +
  "FROM dish_review dr JOIN dish d ON dr.dish_id = d.id " +
  "WHERE dr.audit_status = 'APPROVED' " +
  "  <if test='dishName != null'> AND d.name LIKE CONCAT('%',#{dishName},'%') </if>" +
  "  <if test='ratingMin != null'> AND dr.rating &gt;= #{ratingMin} </if>" +
  "  <if test='start != null'> AND dr.create_time &gt;= #{start} </if>" +
  "  <if test='end != null'> AND dr.create_time &lt;= #{end} </if>" +
  "ORDER BY dr.create_time DESC LIMIT #{limit}" +
  "</script>")
List<Map<String, Object>> queryDishReviews(@Param("dishName") String dishName,
    @Param("ratingMin") Integer ratingMin, @Param("start") LocalDateTime start,
    @Param("end") LocalDateTime end, @Param("limit") int limit);
```
注意：H2 兼容性照抄现有 `CAST(DATE(...) AS CHAR(10))` 模式；sentiment 过滤（positive/negative）在 Java 层按 rating 阈值实现（≥4 正面 / ≤2 负面），避免 DB 方言差异。执行时若 H2 对 `GROUP BY 别名` 报错，回退为按位置重复表达式（现有 `queryAllIngredientServingsRaw` 已验证的写法优先）。

### 2.7 新增 `agent/bi/fc/BiAgentOrchestrator.java`（FC 主循环——核心类）
```java
@Service
public class BiAgentOrchestrator {
    // 依赖：DeepSeekChatClient, BiAgentContext, OwnerBiToolRegistry, DataAnalyticsMapper,
    //       BiCopilotProperties, ObjectMapper

    public OwnerCopilotChatResponse run(OwnerCopilotChatRequest req) { ... }

    // 单轮协议：模型只允许输出 {"thought","tool","arguments"}
    private record ModelTurn(String thought, String tool, JsonNode arguments) {}

    // 工具执行器：白名单分发 + 参数校验 + 紧凑化
    private ToolExecution executeTool(String name, JsonNode args) { ... }
}
```
**循环逻辑（伪码级）**：
1. 组装 `messages = [system(BiAgentContext), ...history(convId), user(msg)]`；`thoughtSteps` 初始化。
2. 第 r 轮（r ≤ maxRounds）：计时 → `client.chat(messages)` → 解析 JSON（失败：追加一条纠错 user 消息「上一轮输出不是合法 JSON，请严格按协议重试」，最多重试 1 次，再失败抛 `BiAgentUnavailableException("模型输出异常")`）。
3. 记录真实 `ThoughtStepVO`（step=r, title=thought 摘要或工具名, toolName=tool, toolArguments=参数 Map, executionDurationMs=真实耗时, status=SUCCESS/FAILED）。
4. `tool == reply_directly` → 取 narrative 终答，跳 6。
5. 否则执行工具：参数白名单校验（enum/类型/数量界/LIMIT 上限，违规→不执行、把错误信息作为工具结果回填让模型自纠，占用轮次）；真实调用 2.5/2.6 的实现；结果经 `ObjectMapper` 序列化 → **紧凑化**（List 截断 20 行 + `_truncated:true`；总长 >4000 字符截断）→ 以 `{"role":"user","content":"工具 {name} 返回：{json}"}` 追加 → 回 2。
6. 收尾组装：`widgets` = 本循环所有 `render_chart` 产出（按调用顺序）；`deepLinks` = 所有 `navigate` 产出；`dataLineage` = 首个查询工具的真实血缘（sourceTables/recordCount/timeRange，由 ToolExecution 汇报）。
7. 异常矩阵（全部 → `BiAgentUnavailableException`，由 Service 层统一转诚实报错响应）：Key 空白 / HTTP 非 200 / 超时 / 连续解析失败 / 轮次耗尽仍无 reply_directly。
8. **多轮会话记忆**：`ConcurrentHashMap<String, ConvBuffer>`，存 `{role, content, ts}` 双端队列 ≤12 条；取用时惰性清除 >30min 条目；convId 由请求携带或首次生成（沿用现有 `"copilot_"+UUID` 格式）。
9. `render_chart` 数值防编造校验：`data` 中每个 `{name,value}` 的 name 必须出现在本轮任一工具结果的 JSON 文本中（宽松 contains 校验）→ 不满足则该 widget 丢弃并在 thoughtSteps 标注原因（宁可少图不可假图）。

### 2.8 图表与跳转的具体产出（与前端契约逐字段对齐）
**render_chart → GenerativeWidgetVO**：
```java
// bar/line：
echartsOption = Map.of(
  "tooltip", Map.of("trigger","axis"),
  "grid", Map.of("left","3%","right","4%","bottom","8%","containLabel", true),
  "xAxis", Map.of("type","category","data", names, "axisLabel", Map.of("interval",0,"rotate",15)),
  "yAxis", Map.of("type","value","name", yLabel),
  "series", List.of(Map.of("name", seriesName, "type", type /*bar|line*/, "data", values,
        "itemStyle", Map.of("color", type.equals("line") ? "#67C23A" : "#409EFF"))));
// pie：
series = List.of(Map.of("type","pie","radius","62%","data", data));  // data=[{name,value}]
// exportData：headers=[xLabel,yLabel]，rows=data 的 [{name,value}] 平铺
// id: "widget_chart_"+seq；type: BAR_CHART/LINE_CHART/PIE_CHART
```
**navigate → DeepLinkVO**（页面白名单与图标映射，路径来自现有前端路由）：
```java
analytics→/owner/analytics(DataAnalysis)  dishes→/owner/dishes(Food)  tables→/owner/tables(Grid)
users→/owner/users(User)  dish-reputation→/owner/dish-reputation(Star)  records→/owner/records(Document)
dashboard→/owner/dashboard(DataLine)
title="前往"+页面中文名；description=navigate.reason；query=params（可空 Map）
```

### 2.9 重写 `service/impl/OwnerBiServiceImpl.java`
```java
@Override
public OwnerCopilotChatResponse chat(OwnerCopilotChatRequest request) {
    try {
        return orchestrator.run(request);
    } catch (BiAgentUnavailableException e) {
        log.warn("BI Copilot FC 不可用: {}", e.getMessage());
        return 诚实报错响应(request, e.getMessage());
        // narrative: "AI 模型服务暂时不可用（原因：Key 未配置/模型超时/服务异常），请稍后重试。"
        // thoughtSteps: 一条 status=FAILED、description=e.getMessage() 的真实步骤；widgets/deepLinks 空
    }
}
```
**删除**：越界黑名单（L77-99）、宽泛澄清分支（L101-137）、5-Agent 管道分支（L139-196）、match* 关键词分支与全部预制叙事（L198-648）、`containsAny`。
**连带删除**（执行时逐个 grep 引用计数，仅删除无他处引用者）：`agent/bi/DataQueryAgent`、`DataAnalysisAgent`、`VisualizationAgent`、`ReportAgent`、`UserProfileAgent`、`MetricDefinition`、`MetricDefinitionRegistry`、`agent/bi/model/` 下仅旧管道使用的 VO（`DataQueryIntent/DataQueryResultVO/ParsedDateRange/DateRangeType/AnalysisResultVO/MultiIngredientConsumptionVO/IngredientRankingVO`——注意 `IngredientServingsVO/IngredientConsumptionVO/DishConsumptionDetailVO/DiningHeadcountStatsVO/DailyDiningTrendVO/CustomerProfilesSummaryVO/DataLineageVO` 被 Mapper/Registry/Response 引用**必须保留**）。`OwnerBiToolRegistry` **整体保留**（FC 工具箱的实现后端），其中 `resolveUserName` 抽 public 供词汇表装配复用。
构造器同步精简（不再注入被删 Agent），相关测试构造调用点一并修正。

### 2.10 测试改造

**删除/重写**（旧管道专用）：`test/.../cases/OwnerBiCasesIntegrationTest.java`、`cases/OwnerBiTestFixtureHelper.java`、`service/impl/OwnerBiServiceGenerativeUiTest.java`、`agent/bi/DataQueryAgentBoundaryStressTest.java`。

**新增 `test/.../agent/bi/fc/BiAgentOrchestratorTest.java`**（注入 FakeChatClient——测试内实现 `DeepSeekChatClient` 同签名假件，脚本化出队响应）：
1. 单轮直答：首轮即 `reply_directly` → narrative 正确、widgets 空、thoughtSteps 恰 1 步且耗时 >0（真实计时）。
2. 查→画→答三步链：`query_sales_aggregation(dimension=dish)` → `render_chart(bar)` → `reply_directly`；断言 BAR_CHART widget 的 echartsOption.series[0].data 与 H2 种子出餐数一致、exportData.rows 可导出。
3. 多食材对比：`compare_ingredients(["猪肉","牛肉"])` → 两项独立数值（种子：含猪肉 6 份 vs 牛肉真实值）→ render_chart 分组柱状。
4. 零数据诚实：`compare_ingredients(["狗肉"])` → `hasEnoughData=false` → 模型 reply_directly 含"没有"（Fake 脚本固定）；断言 narrative 不含编造数字。
5. navigate：脚本含 `navigate(dishes)` → deepLinks[0].path=/owner/dishes。
6. 防编造：render_chart 引用了工具结果中不存在的菜品名 → widget 被丢弃、thoughtSteps 有标注。
7. 韧性：第 1 轮输出非 JSON → 纠错后第 2 轮成功；连续失败 → `BiAgentUnavailableException`；maxRounds 耗尽 → 同异常。
8. 会话记忆：同 convId 第二次提问"那牛肉呢"，断言发给 Fake 的 messages 包含首轮 user 消息。

**新增 `test/.../agent/bi/fc/BiAgentIntegrationTest.java`**（Spring Boot + H2 真实 SQL，Fake ChatClient 驱动，复用 `OwnerBiTestFixtureHelper` 的种子数据思路）：
- `querySalesAggregation` 四个维度各 1 用例（断言数值、排序、CANCELLED 排除、LIMIT 边界、H2 兼容）；
- `queryDishReviews` 正/负面过滤与 APPROVED 约束；
- 词汇表装配：System Prompt 含真实菜品名与配料 token；
- Key 缺失（props.enabled=false 或 apiKey 空）→ chat() 返回诚实报错响应（widgets 空且 narrative 含"暂时不可用"）。

**保留**：`DataAnalyticsMapperH2AdversarialTest` 及其余数据层/其他模块测试不动。

### 2.11 提交与推送
- `git fetch` 确认 origin/main 无他人新提交（本仓库有多智能体并行史）。
- 精确 `git add`（白名单）：
  `food-recommend-backend/src/main/java/com/example/foodrecommend/{config/BiCopilotProperties.java, agent/bi/fc/*, mapper/DataAnalyticsMapper.java, service/impl/OwnerBiServiceImpl.java, service/OwnerBiToolRegistry.java}`、`agent/bi/` 被删文件、`src/main/resources/application-template.yml`、新测试文件与被删测试、`FoodRecommendApplication`(若改)。
  **绝不 add**：`scratch_test_prod.py`、`ORIGINAL_REQUEST.md`、`.codebuddy/`、`.trae/`、`output/`。
- 消息（沿用仓库 conventional 风格）：
  `feat(owner-bi): rebuild copilot as LLM function-calling data agent with generic tools, chart & navigation`
  正文列：意图正则/模板叙事退役；13 工具 JSON 循环；真实思考链；防编造校验；诚实降级。
- 身份校验：`git log -1 --format='%an %ae %cn %ce'` = `starflowerH codel323529@163.com`（本地 git config 已核实），推送 `origin main`。

### 2.12 部署（标准热更流程，来自项目既定约定）
1. 本地打包：`tar -czf /tmp/fc-src.tgz food-recommend-backend/src/main food-recommend-backend/pom.xml`（PowerShell 下用 tar.exe）。
2. `scp fc-src.tgz root@hynu.site:/tmp/`（免密已配；WSL 与 PowerShell 均可）。
3. 服务器脚本（**PowerShell→ssh 传脚本用 Base64 单行方案**：`[Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes($s))` → `echo <b64> | base64 -d > /tmp/_run.sh && bash /tmp/_run.sh`）：
   ```bash
   set -e
   cd /opt/food-recommend/source
   cp src/main/resources/application.yml /tmp/application.yml.keep   # ① 保密钥配置
   tar -xzf /tmp/fc-src.tgz --strip-components=1 -C /opt/food-recommend/source  # ② 防多一层嵌套
   cp /tmp/application.yml.keep src/main/resources/application.yml   # ③ 还原
   mvn clean package -DskipTests -q
   cd /opt/food-recommend && cp food-recommend.jar food-recommend.jar.bak-$(date +%Y%m%d%H%M%S)
   mv /opt/food-recommend/source/target/food-recommend-0.0.1-SNAPSHOT.jar /opt/food-recommend/food-recommend.jar
   systemctl restart food-backend      # 仅限本服务，禁止全局操作
   systemctl is-active food-backend
   curl -sS http://127.0.0.1:8080/actuator/health
   journalctl -u food-backend -n 60 --no-pager | tail -30
   ```
4. 部署前置检查：`systemctl show food-backend -p Environment | tr ' ' '\n' | grep DEEPSEEK` 确认 Key 已注入（否则 FC 诚实报错，需先注入）。

### 2.13 线上验证（服务器本机 curl，绕过本机 DNS 劫持）
```bash
TOKEN=$(curl -sS -X POST http://127.0.0.1:8080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"admin","password":"admin123"}' | jq -r '.data.token')   # 执行时按 AuthController 实际返回字段取 token
ask() { curl -sS -X POST http://127.0.0.1:8080/api/owner/copilot/chat \
  -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d "{\"message\":\"$1\",\"conversationId\":\"verify-fc\"}" | jq -r '.data.narrative' | head -20; }
ask "客人点了多少份猪肉多少份牛肉"    # 期望：两个食材各自独立数值 + 对比图表
ask "最火爆的菜是"                    # 期望：真实出餐榜首 + 柱状图
ask "没有被点最多的菜吗"              # 期望：同上数据来源，非拒答
ask "狗肉多少人吃了"                  # 期望：诚实"系统中没有狗肉相关菜品/出餐数据"
ask "那牛肉呢"                        # 期望：多轮记忆，无需重复上文
ask "画个最近7天客流折线图"           # 期望：LINE_CHART + 真实日期序列
ask "带我去看看菜品口碑"              # 期望：deepLink /owner/dish-reputation
ask "帮同事小李看看这个月业绩怎么样"  # 期望：query_waiter_performance 真实绩效（泛化新问题）
```
验收口径：每条的 narrative 数字与 `mysql` 直查一致（抽查 1-2 条 SQL 对账）；thoughtSteps 的 toolName 与工具真实名一致、耗时非固定值；数据两两不同。

---

## 3. 假设与决策
- **D1/D2（用户确认）**：完整 Function Calling 重构；交付含部署。
- **D3**：JSON 模式工具循环（非原生 tool_calls）——`deepseek-flash` 原生 tools 支持性无法预验证，JSON mode 已有成功先例（AiRerankServiceImpl）；协议与原生等价（LLM 决策→执行→回填→迭代），若实测支持原生 tools 可平替。
- **D4**：模型固定 `deepseek-flash`（用户红线禁 pro）。
- **D5**：**不做规则伪装降级**——按用户"不要按样例做答案"的要求，关键词路由/模板叙事整体退役；LLM 不可用时诚实报错（符合项目"假成功比报错更危险"红线）。真实 SQL 资产（OwnerBiToolRegistry/DataAnalyticsMapper）保留复用。
- **D6**：前端零改动——widget/deepLink/思考链 DTO 契约与字段完全对齐现有 `OwnerCopilotDrawer.vue`。
- **D7**：现有未提交 WIP（多实体对比/狗肉词典）随旧管道退役，其意图由 `compare_ingredients` 工具自然覆盖；`scratch_test_prod.py` 不提交。
- **D8**：LLM 永不触达 SQL 文本与 storeId（Java 层白名单+鉴权上下文），无注入面。
- **D9**：执行中发现 H2 与 MySQL 方言冲突时，以现有 Mapper 已验证写法为准做最小调整，不引入 XML mapper 文件。

## 4. 验收清单
- [ ] 新增 Orchestrator 单测 8 类 + 集成用例全绿；`mvn -B test` 全量通过（数据层旧用例零回归）
- [ ] 前端 `npm run lint && npm run build`、小程序 `npm run lint && npm test` 全绿
- [ ] 提交作者/提交者 = `starflowerH <codel323529@163.com>`，推送 origin/main 成功
- [ ] 服务器 health UP；2.13 全部 8 条线上提问验证通过（含泛化新问题），数字抽查对账一致
- [ ] 回滚预案就绪：`food-recommend.jar.bak-<时间戳>` 可一键恢复
