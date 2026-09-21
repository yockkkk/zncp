package com.example.foodrecommend.agent.bi.fc;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.foodrecommend.config.AiModelConfig;
import com.example.foodrecommend.dto.copilot.DeepLinkVO;
import com.example.foodrecommend.dto.copilot.GenerativeWidgetVO;
import com.example.foodrecommend.dto.copilot.OwnerCopilotChatRequest;
import com.example.foodrecommend.dto.copilot.OwnerCopilotChatResponse;
import com.example.foodrecommend.dto.copilot.ThoughtStepVO;
import com.example.foodrecommend.entity.AbnormalTableClearLog;
import com.example.foodrecommend.entity.Dish;
import com.example.foodrecommend.entity.User;
import com.example.foodrecommend.mapper.DataAnalyticsMapper;
import com.example.foodrecommend.mapper.DishMapper;
import com.example.foodrecommend.mapper.UserMapper;
import com.example.foodrecommend.model.bi.DataLineageVO;
import com.example.foodrecommend.service.OwnerBiToolRegistry;
import com.example.foodrecommend.service.CopilotMemoryService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * BI 智能体 FC 主循环（Function Calling Orchestrator）。
 * LLM 是唯一大脑：每轮输出 {"thought","tool","arguments"}，执行器调用真实 SQL 工具，
 * 结果回填直至 reply_directly 终答。思考链/耗时/血缘全部真实生成。
 * 红线：所有数字只能来自工具返回；render_chart 数据点必须出现在本轮工具结果中（防编造）；
 * LLM 不可用 → 抛 BiAgentUnavailableException，由 OwnerBiServiceImpl 诚实报错。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BiAgentOrchestrator {

    private final DeepSeekChatClient chatClient;
    private final BiAgentContext context;
    private final OwnerBiToolRegistry toolRegistry;
    private final DataAnalyticsMapper dataAnalyticsMapper;
    private final DishMapper dishMapper;
    private final UserMapper userMapper;
    private final AiModelConfig aiModelConfig;
    private final com.example.foodrecommend.service.TableService tableService;
    private final CopilotMemoryService memoryService;

    private final ObjectMapper om = new ObjectMapper();

    private static final int COMPACT_ARRAY_CAP = 20;
    private static final int COMPACT_JSON_MAX = 4000;
    private static final int HISTORY_CAP = 24;

    /** 页面白名单：page -> (路径, 中文名, 图标)。路径必须与前端 router 的 /owner/* 真实路由一致，否则会跳到 404 */
    private static final Map<String, String[]> NAV_PAGES = Map.of(
            "analytics", new String[]{"/owner/dashboard", "数据看板", "DataAnalysis"},
            "dishes", new String[]{"/owner/dishes", "菜品管理", "Food"},
            "tables", new String[]{"/owner/tables", "桌台与桌码", "Grid"},
            "users", new String[]{"/owner/customers", "顾客与消费溯源", "User"},
            "dish-reputation", new String[]{"/owner/quality", "菜品品质看板", "Star"},
            "records", new String[]{"/owner/records", "推荐记录", "Document"},
            "dashboard", new String[]{"/owner/dashboard", "数据看板", "DataLine"}
    );

    private static final Set<String> QUERY_TOOLS = Set.of(
            "query_sales_aggregation", "compare_ingredients", "query_ingredient_detail",
            "query_all_ingredients_ranking", "search_dishes", "query_dish_reviews",
            "query_session_stats", "query_revenue_summary", "query_waiter_performance",
            "query_table_panorama", "query_abnormal_clear_logs", "query_customer_profiles");

    /** 会话记忆由 CopilotMemoryService（DB 持久化）负责，本类仅保留工具执行状态 */

    public OwnerCopilotChatResponse run(OwnerCopilotChatRequest request) {
        return run(request, null);
    }

    /**
     * SSE 流式监听器：轮次思维帧 / 最终回答帧 / 完成帧 / 错误帧。
     * JSON mode 约束下每轮输出必须整段解析，故 thought 为整帧粒度（真实实时——每轮工具执行完立刻回调）。
     */
    public interface StreamListener {
        void onThought(ThoughtStepVO step);
        void onMessage(String narrative);
        void onComplete(OwnerCopilotChatResponse resp);
        void onError(String message);
    }

    public OwnerCopilotChatResponse run(OwnerCopilotChatRequest request, StreamListener listener) {
        AiModelConfig.Bi cfg = aiModelConfig.getBi();
        int maxRounds = cfg != null && cfg.getMaxRounds() > 0 ? cfg.getMaxRounds() : 8;
        String msg = request.getMessage() != null ? request.getMessage().trim() : "";
        String convId = (request.getConversationId() != null && !request.getConversationId().trim().isEmpty())
                ? request.getConversationId().trim()
                : "copilot_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        Long storeId = request.getStoreId() != null && request.getStoreId() > 0 ? request.getStoreId() : 1L;

        List<ThoughtStepVO> steps = new ArrayList<>();
        List<GenerativeWidgetVO> widgets = new ArrayList<>();
        List<DeepLinkVO> links = new ArrayList<>();
        DataLineageVO lineage = null;
        List<String> queryTraces = new ArrayList<>();

        List<Map<String, String>> messages = new ArrayList<>();
        String system = context.buildSystemPrompt();
        String longTerm = memoryService.loadLongTermMemory("bi", storeId);
        if (longTerm != null && !longTerm.isBlank()) {
            system += "\n\n【你记住的关于本店主的长期记忆（跨会话）】\n" + longTerm;
        }
        messages.add(Map.of("role", "system", "content", system));
        messages.addAll(loadHistory(convId));
        messages.add(Map.of("role", "user", "content", msg));

        String finalNarrative = null;
        boolean parseRetried = false;
        int round = 0;

        while (round++ < maxRounds && finalNarrative == null) {
            long t0 = System.currentTimeMillis();
            String raw = chatClient.chat(messages);
            long dur = Math.max(System.currentTimeMillis() - t0, 1L);

            JsonNode turn;
            try {
                turn = om.readTree(raw);
            } catch (Exception e) {
                if (parseRetried) {
                    throw new BiAgentUnavailableException("模型连续输出非法 JSON，已中止");
                }
                parseRetried = true;
                log.warn("BI Copilot 第{}轮输出非法 JSON，纠错重试", round);
                messages.add(Map.of("role", "assistant", "content", raw));
                messages.add(Map.of("role", "user", "content",
                        "上一轮输出不是合法 JSON。请严格只输出一个 JSON 对象：{\"thought\":\"...\",\"tool\":\"工具名\",\"arguments\":{...}}"));
                steps.add(stepVO(round, "输出协议纠错", "模型输出非法 JSON，已要求严格按协议重试", null, null, dur, "FAILED"));
                emitThought(listener, steps.get(steps.size() - 1));
                continue;
            }

            String tool = turn.path("tool").asText("");
            String thought = turn.path("thought").asText("");
            JsonNode args = turn.path("arguments").isObject() ? turn.path("arguments") : om.createObjectNode();

            if ("reply_directly".equals(tool)) {
                String narrative = args.path("narrative").asText("");
                if (narrative.trim().isEmpty()) {
                    throw new BiAgentUnavailableException("模型返回空回答");
                }
                steps.add(stepVO(round, "综合研判与最终回答", thought, null, null, dur, "SUCCESS"));
                emitThought(listener, steps.get(steps.size() - 1));
                finalNarrative = narrative;
                messages.add(Map.of("role", "assistant", "content", raw));
                break;
            }

            ToolExecution exec = executeTool(storeId, tool, args, queryTraces);
            boolean failed = exec.error() != null;
            steps.add(stepVO(round,
                    failed ? "工具调用失败: " + tool : "调用工具: " + tool,
                    failed ? exec.error() : thought,
                    failed ? null : tool,
                    failed ? null : argsToMap(args),
                    dur, failed ? "FAILED" : "SUCCESS"));
            emitThought(listener, steps.get(steps.size() - 1));

            if (exec.widget() != null) {
                widgets.add(exec.widget());
            }
            if (exec.link() != null) {
                links.add(exec.link());
            }
            if (lineage == null && exec.lineage() != null) {
                lineage = exec.lineage();
            }

            messages.add(Map.of("role", "assistant", "content", raw));
            messages.add(Map.of("role", "user", "content", failed
                    ? "工具 " + tool + " 调用失败：" + exec.error() + "。请修正参数后重试，或改用其他工具。"
                    : "工具 " + tool + " 返回：" + exec.compactJson()));
        }

        if (finalNarrative == null) {
            throw new BiAgentUnavailableException("模型未在 " + maxRounds + " 轮内给出最终回答，已熔断");
        }

        // 蒸馏：把本轮"用户提问 → AI 结论"收敛成一两条长期印象，供下次新会话默认携带。
        // 记忆写失败不阻塞主流程（记忆属增强能力）。
        try {
            String distilled = distill(msg, finalNarrative);
            if (distilled != null && !distilled.isBlank()) {
                memoryService.appendLongTermMemory("bi", storeId, distilled, 1200);
            }
        } catch (Exception e) {
            log.debug("BI 长期记忆蒸馏跳过（不影响主流程）: {}", e.getMessage());
        }

        saveHistory(convId, storeId, messages);

        OwnerCopilotChatResponse resp = OwnerCopilotChatResponse.builder()
                .conversationId(convId)
                .query(msg)
                .narrative(finalNarrative)
                .thoughtSteps(steps)
                .generativeWidgets(widgets)
                .deepLinks(links)
                .dataLineage(lineage)
                .build();
        if (listener != null) {
            try {
                listener.onMessage(finalNarrative);
                listener.onComplete(resp);
            } catch (Exception e) {
                log.warn("BI 流式回调发送失败（不影响结果）: {}", e.getMessage());
            }
        }
        return resp;
    }

    private void emitThought(StreamListener listener, ThoughtStepVO step) {
        if (listener == null || step == null) return;
        try {
            listener.onThought(step);
        } catch (Exception e) {
            log.warn("BI thought 帧推送失败（不影响主流程）: {}", e.getMessage());
        }
    }

    // =========================================================================
    // 工具执行器
    // =========================================================================

    private record ToolExecution(String compactJson, String error, GenerativeWidgetVO widget,
                                 DeepLinkVO link, DataLineageVO lineage) {}

    private ToolExecution executeTool(Long storeId, String tool, JsonNode args, List<String> queryTraces) {
        try {
            switch (tool == null ? "" : tool) {
                case "query_sales_aggregation" -> {
                    String dimension = optText(args, "dimension");
                    if (dimension == null || !Set.of("dish", "category", "day", "waiter").contains(dimension)) {
                        return err("dimension 必须为 dish/category/day/waiter 之一");
                    }
                    LocalDateTime start = parseDateTime(optText(args, "start"), true);
                    LocalDateTime end = parseDateTime(optText(args, "end"), false);
                    List<Map<String, Object>> rows = dataAnalyticsMapper.querySalesAggregation(
                            dimension, optText(args, "dish_name"), optText(args, "category"), start, end);
                    if ("waiter".equals(dimension)) {
                        rows.forEach(r -> r.put("groupName", toolRegistry.decryptUserName(
                                String.valueOf(r.get("groupName")), ((Number) r.getOrDefault("groupKey", 0)).longValue())));
                    }
                    int limit = optInt(args, "limit", 10, 1, 50);
                    List<Map<String, Object>> capped = rows.size() > limit ? rows.subList(0, limit) : rows;
                    String json = compact(capped, "salesAggregation.rows");
                    queryTraces.add(json);
                    return new ToolExecution(json, null, null, null,
                            lineage(tool, "recommendation_feedback,dish,user", rows.size(),
                                    rangeLabel(start, end),
                                    "按" + dimension + "维度聚合出餐份数/销售额/订单数（排除 CANCELLED 冲销）", args));
                }
                case "compare_ingredients" -> {
                    JsonNode arr = args.path("ingredients");
                    if (!arr.isArray() || arr.isEmpty() || arr.size() > 5) {
                        return err("ingredients 必须为 1-5 个食材名的数组");
                    }
                    LocalDateTime start = parseDateTime(optText(args, "start"), true);
                    LocalDateTime end = parseDateTime(optText(args, "end"), false);
                    List<Map<String, Object>> items = new ArrayList<>();
                    for (JsonNode n : arr) {
                        String ing = n.asText("").trim();
                        if (ing.isEmpty() || ing.length() > 20) {
                            return err("食材名不合法: " + ing);
                        }
                        var c = toolRegistry.queryIngredientServings(storeId, ing,
                                start == null ? null : start.toLocalDate().toString(),
                                end == null ? null : end.toLocalDate().toString());
                        Map<String, Object> item = new LinkedHashMap<>();
                        item.put("ingredient", ing);
                        item.put("ingredientDisplayName", c.getIngredientDisplayName());
                        item.put("totalServings", c.getTotalServings());
                        item.put("orderLineCount", c.getOrderLineCount());
                        item.put("sessionCount", c.getSessionCount());
                        item.put("estimatedDiners", c.getEstimatedDiners());
                        item.put("hasEnoughData", Boolean.TRUE.equals(c.getHasEnoughData()));
                        items.add(item);
                    }
                    String json = compact(items, "ingredientComparison");
                    queryTraces.add(json);
                    return new ToolExecution(json, null, null, null,
                            lineage(tool, "dish,recommendation_feedback,dining_session", items.size(),
                                    rangeLabel(start, end),
                                    "各食材关联菜品出餐份数/就餐人次对比（口径：出餐份数≠原料克重）", args));
                }
                case "query_ingredient_detail" -> {
                    String ing = optText(args, "ingredient");
                    if (ing == null || ing.trim().isEmpty()) return err("ingredient 必填");
                    LocalDateTime start = parseDateTime(optText(args, "start"), true);
                    LocalDateTime end = parseDateTime(optText(args, "end"), false);
                    var c = toolRegistry.queryIngredientServings(storeId, ing.trim(),
                            start == null ? null : start.toLocalDate().toString(),
                            end == null ? null : end.toLocalDate().toString());
                    String json = compact(c, "ingredientDetail");
                    queryTraces.add(json);
                    return new ToolExecution(json, null, null, null,
                            lineage(tool, "dish,recommendation_feedback,dining_session",
                                    c.getOrderLineCount() != null ? c.getOrderLineCount().intValue() : 0,
                                    rangeLabel(start, end), "单食材关联菜品出餐明细与就餐人次", args));
                }
                case "query_all_ingredients_ranking" -> {
                    LocalDateTime start = parseDateTime(optText(args, "start"), true);
                    LocalDateTime end = parseDateTime(optText(args, "end"), false);
                    var r = toolRegistry.queryAllIngredientsRanking(storeId,
                            start == null ? null : start.toLocalDate().toString(),
                            end == null ? null : end.toLocalDate().toString());
                    String json = compact(r, "ingredientRanking");
                    queryTraces.add(json);
                    return new ToolExecution(json, null, null, null,
                            lineage(tool, "dish,recommendation_feedback", r.getRankings() != null ? r.getRankings().size() : 0,
                                    rangeLabel(start, end), "六大核心食材关联出餐量排行", args));
                }
                case "search_dishes" -> {
                    LambdaQueryWrapper<Dish> qw = new LambdaQueryWrapper<Dish>().eq(Dish::getStatus, 1);
                    String keyword = optText(args, "keyword");
                    String category = optText(args, "category");
                    String ingredient = optText(args, "ingredient");
                    if (keyword != null) qw.like(Dish::getName, keyword);
                    if (category != null) qw.eq(Dish::getCategory, category);
                    if (ingredient != null) qw.like(Dish::getIngredients, ingredient);
                    qw.last("LIMIT " + optInt(args, "limit", 10, 1, 20));
                    List<Dish> dishes = dishMapper.selectList(qw);
                    List<Map<String, Object>> items = new ArrayList<>();
                    for (Dish d : dishes) {
                        Map<String, Object> m = new LinkedHashMap<>();
                        m.put("dishId", d.getId());
                        m.put("name", d.getName());
                        m.put("category", d.getCategory());
                        m.put("price", d.getPrice());
                        m.put("sales", d.getSales());
                        m.put("stock", d.getStock());
                        m.put("grossMargin", d.getGrossMargin());
                        m.put("ingredients", d.getIngredients());
                        items.add(m);
                    }
                    String json = compact(items, "dishes");
                    queryTraces.add(json);
                    return new ToolExecution(json, null, null, null,
                            lineage(tool, "dish", items.size(), rangeLabel(null, null), "菜品目录检索", args));
                }
                case "query_dish_reviews" -> {
                    String sentiment = optText(args, "sentiment");
                    Integer ratingMin = args.hasNonNull("rating_min") ? args.get("rating_min").asInt() : null;
                    if ("positive".equalsIgnoreCase(sentiment)) ratingMin = ratingMin != null ? Math.max(ratingMin, 4) : 4;
                    Integer ratingMax = args.hasNonNull("rating_max") ? args.get("rating_max").asInt() : null;
                    if ("negative".equalsIgnoreCase(sentiment)) ratingMax = ratingMax != null ? Math.min(ratingMax, 2) : 2;
                    LocalDateTime start = parseDateTime(optText(args, "start"), true);
                    LocalDateTime end = parseDateTime(optText(args, "end"), false);
                    int limit = optInt(args, "limit", 10, 1, 20);
                    List<Map<String, Object>> rows = dataAnalyticsMapper.queryDishReviews(
                            optText(args, "dish_name"), ratingMin, ratingMax, start, end, limit);
                    String json = compact(rows, "dishReviews");
                    queryTraces.add(json);
                    return new ToolExecution(json, null, null, null,
                            lineage(tool, "dish_review,dish", rows.size(), rangeLabel(start, end),
                                    "已审核通过评价明细检索", args));
                }
                case "query_session_stats" -> {
                    String dimension = optText(args, "dimension");
                    if (!"day".equals(dimension) && !"table".equals(dimension)) {
                        return err("dimension 必须为 day 或 table");
                    }
                    LocalDateTime start = parseDateTime(optText(args, "start"), true);
                    LocalDateTime end = parseDateTime(optText(args, "end"), false);
                    Object vo = "day".equals(dimension)
                            ? toolRegistry.queryDiningHeadcountStats(storeId,
                                    dateStr(start), dateStr(end))
                            : toolRegistry.queryTableTurnoverRate(storeId,
                                    dateStr(start), dateStr(end));
                    String json = compact(vo, "sessionStats");
                    queryTraces.add(json);
                    return new ToolExecution(json, null, null, null,
                            lineage(tool, "dining_session" + ("table".equals(dimension) ? ",store_table" : ""),
                                    0, rangeLabel(start, end),
                                    "day=每日就餐人数与日均（有效营业日口径）；table=翻台率", args));
                }
                case "query_revenue_summary" -> {
                    LocalDateTime start = parseDateTime(optText(args, "start"), true);
                    LocalDateTime end = parseDateTime(optText(args, "end"), false);
                    var rev = toolRegistry.queryStoreRevenueSummary(storeId, dateStr(start), dateStr(end));
                    String json = compact(rev, "revenueSummary");
                    queryTraces.add(json);
                    return new ToolExecution(json, null, null, null,
                            lineage(tool, "recommendation_feedback,dish,abnormal_table_clear_log", 0,
                                    rangeLabel(start, end), "营业额=Σ出餐流水；实收=营业额-异常清台损失", args));
                }
                case "query_waiter_performance" -> {
                    String waiterName = optText(args, "waiter_name");
                    Long waiterId = null;
                    if (waiterName != null && !waiterName.trim().isEmpty()) {
                        List<User> matched = userMapper.selectList(new LambdaQueryWrapper<User>()
                                .and(w -> w.like(User::getRealName, waiterName.trim()).or().like(User::getUsername, waiterName.trim()))
                                .last("LIMIT 5"));
                        waiterId = matched.isEmpty() ? null : matched.get(0).getId();
                    }
                    LocalDateTime start = parseDateTime(optText(args, "start"), true);
                    LocalDateTime end = parseDateTime(optText(args, "end"), false);
                    var perf = toolRegistry.queryWaiterPerformance(storeId, dateStr(start), dateStr(end), waiterId);
                    String json = compact(perf, "waiterPerformance");
                    queryTraces.add(json);
                    return new ToolExecution(json, null, null, null,
                            lineage(tool, "recommendation_feedback,recommendation_record,user", perf.getItems() != null ? perf.getItems().size() : 0,
                                    rangeLabel(start, end), "服务员营收/采纳率/异常损失归属", args));
                }
                case "query_table_panorama" -> {
                    var p = toolRegistry.queryTablePanorama(storeId, null, null);
                    String json = compact(p, "tablePanorama");
                    queryTraces.add(json);
                    return new ToolExecution(json, null, null, null,
                            lineage(tool, "store_table", p.getTotalTables() != null ? p.getTotalTables() : 0,
                                    rangeLabel(null, null), "餐桌实时状态全景", args));
                }
                case "query_abnormal_clear_logs" -> {
                    LocalDateTime start = parseDateTime(optText(args, "start"), true);
                    LocalDateTime end = parseDateTime(optText(args, "end"), false);
                    List<AbnormalTableClearLog> logs = tableService.listAbnormalClearLogs(storeId,
                            dateStr(start), dateStr(end));
                    List<Map<String, Object>> items = new ArrayList<>();
                    for (AbnormalTableClearLog l : logs) {
                        Map<String, Object> m = new LinkedHashMap<>();
                        m.put("tableNumber", l.getTableNumber());
                        m.put("waiterName", toolRegistry.decryptUserName(l.getWaiterName(), l.getWaiterId()));
                        m.put("reason", l.getReason());
                        m.put("unpaidAmount", l.getUnpaidAmount());
                        m.put("createdAt", l.getCreatedAt() != null ? l.getCreatedAt().toString() : null);
                        items.add(m);
                    }
                    int limit = optInt(args, "limit", 10, 1, 20);
                    List<Map<String, Object>> capped = items.size() > limit ? items.subList(0, limit) : items;
                    String json = compact(capped, "abnormalClearLogs");
                    queryTraces.add(json);
                    return new ToolExecution(json, null, null, null,
                            lineage(tool, "abnormal_table_clear_log", items.size(), rangeLabel(start, end),
                                    "异常清台（跑单/换桌未结）明细", args));
                }
                case "query_customer_profiles" -> {
                    var p = toolRegistry.queryCustomerProfilesSummary(storeId);
                    String json = compact(p, "customerProfiles");
                    queryTraces.add(json);
                    return new ToolExecution(json, null, null, null,
                            lineage(tool, "customer_global_profile", p.getTotalProfiles() != null ? p.getTotalProfiles() : 0,
                                    rangeLabel(null, null), "顾客全局画像分布统计", args));
                }
                case "render_chart" -> {
                    return renderChart(args, queryTraces);
                }
                case "navigate" -> {
                    String page = optText(args, "page");
                    String[] meta = NAV_PAGES.get(page);
                    if (meta == null) {
                        return err("page 必须为以下之一: " + String.join("/", NAV_PAGES.keySet()));
                    }
                    Map<String, Object> query = new LinkedHashMap<>();
                    JsonNode params = args.path("params");
                    if (params.isObject()) {
                        Iterator<Map.Entry<String, JsonNode>> it = params.fields();
                        while (it.hasNext()) {
                            Map.Entry<String, JsonNode> e = it.next();
                            query.put(e.getKey(), e.getValue().isValueNode() ? e.getValue().asText() : e.getValue().toString());
                        }
                    }
                    DeepLinkVO link = DeepLinkVO.builder()
                            .title("前往" + meta[1])
                            .description(optText(args, "reason") != null ? optText(args, "reason") : "直达对应管理页面")
                            .path(meta[0])
                            .query(query.isEmpty() ? null : query)
                            .icon(meta[2])
                            .build();
                    return new ToolExecution("{\"page\":\"" + page + "\"}", null, null, link, null);
                }
                default -> {
                    return err("未知工具 " + tool + "。可用工具: " + String.join(", ",
                            QUERY_TOOLS) + ", render_chart, navigate, reply_directly");
                }
            }
        } catch (BiAgentUnavailableException e) {
            throw e;
        } catch (Exception e) {
            log.warn("BI 工具 {} 执行异常: {}", tool, e.getMessage());
            return err("工具执行异常: " + e.getMessage());
        }
    }

    /** render_chart：构造 ECharts 组件；数据点必须能在本轮工具结果中找到（防编造） */
    private ToolExecution renderChart(JsonNode args, List<String> queryTraces) {
        String type = optText(args, "type");
        String title = optText(args, "title");
        JsonNode data = args.path("data");
        if (!Set.of("bar", "line", "pie").contains(type)) {
            return err("type 必须为 bar/line/pie");
        }
        if (title == null || title.trim().isEmpty()) return err("title 必填");
        if (!data.isArray() || data.isEmpty() || data.size() > 50) {
            return err("data 必须为 1-50 个 {name,value} 的数组");
        }
        List<String> names = new ArrayList<>();
        List<Object> values = new ArrayList<>();
        List<List<Object>> rows = new ArrayList<>();
        for (JsonNode n : data) {
            if (!n.hasNonNull("name") || !n.hasNonNull("value") || !n.get("value").isNumber()) {
                return err("data 每项必须为 {name, value(number)}");
            }
            names.add(n.get("name").asText());
            values.add(n.get("value").numberValue());
            rows.add(List.of(n.get("name").asText(), n.get("value").numberValue()));
        }
        // 防编造校验：每个 name 必须出现在本轮查询工具返回的 JSON 中
        String allTraces = String.join("\n", queryTraces);
        for (String name : names) {
            if (!allTraces.contains(name)) {
                return err("图表数据点【" + name + "】未出现在任何工具返回结果中，疑似编造，已拒绝渲染。"
                        + "请重新基于真实查询结果调用 render_chart。");
            }
        }

        String widgetType = "bar".equals(type) ? "BAR_CHART" : "line".equals(type) ? "LINE_CHART" : "PIE_CHART";
        Map<String, Object> echartsOption;
        if ("pie".equals(type)) {
            List<Map<String, Object>> pieData = new ArrayList<>();
            for (int i = 0; i < names.size(); i++) {
                pieData.add(Map.of("name", names.get(i), "value", values.get(i)));
            }
            echartsOption = Map.of(
                    "tooltip", Map.of("trigger", "item"),
                    "legend", Map.of("orient", "vertical", "left", "left"),
                    "series", List.of(Map.of("name", optText(args, "series_name") != null ? optText(args, "series_name") : title,
                            "type", "pie", "radius", "62%", "data", pieData)));
        } else {
            echartsOption = Map.of(
                    "tooltip", Map.of("trigger", "axis", "axisPointer", Map.of("type", "shadow")),
                    "grid", Map.of("left", "3%", "right", "4%", "bottom", "8%", "containLabel", true),
                    "xAxis", Map.of("type", "category", "data", names,
                            "axisLabel", Map.of("interval", 0, "rotate", 15)),
                    "yAxis", Map.of("type", "value", "name",
                            optText(args, "y_label") != null ? optText(args, "y_label") : "数值"),
                    "series", List.of(Map.of(
                            "name", optText(args, "series_name") != null ? optText(args, "series_name") : title,
                            "type", type,
                            "smooth", "line".equals(type),
                            "data", values,
                            "itemStyle", Map.of("color", "line".equals(type) ? "#67C23A" : "#409EFF"))));
        }
        GenerativeWidgetVO widget = GenerativeWidgetVO.builder()
                .id("widget_chart_" + UUID.randomUUID().toString().substring(0, 6))
                .type(widgetType)
                .title(title.trim())
                .data(Map.of("points", rows))
                .echartsOption(echartsOption)
                .exportData(Map.of(
                        "headers", List.of(optText(args, "x_label") != null ? optText(args, "x_label") : "名称",
                                optText(args, "y_label") != null ? optText(args, "y_label") : "数值"),
                        "rows", rows))
                .build();
        return new ToolExecution("{\"chartRendered\":true,\"points\":" + names.size() + "}", null, widget, null, null);
    }

    // =========================================================================
    // 辅助方法
    // =========================================================================

    private ThoughtStepVO stepVO(int step, String title, String description, String toolName,
                                 Map<String, Object> toolArguments, long durationMs, String status) {
        return ThoughtStepVO.builder()
                .step(step)
                .title(title)
                .description(description)
                .toolName(toolName)
                .toolArguments(toolArguments)
                .executionDurationMs(durationMs)
                .status(status)
                .build();
    }

    private DataLineageVO lineage(String tool, String sourceTables, int recordCount,
                                  String timeRange, String formula, JsonNode args) {
        return DataLineageVO.builder()
                .metricCode(tool)
                .metricName(tool)
                .dataType("ACTUAL")
                .sourceTables(sourceTables)
                .recordCount(recordCount)
                .timeRange(timeRange)
                .queryCondition(args.toString())
                .calculationFormula(formula)
                .build();
    }

    private ToolExecution err(String message) {
        return new ToolExecution(null, message, null, null, null);
    }

    private String optText(JsonNode args, String field) {
        if (args == null || !args.hasNonNull(field)) return null;
        String v = args.get(field).asText("").trim();
        return v.isEmpty() ? null : v;
    }

    private int optInt(JsonNode args, String field, int def, int min, int max) {
        if (args == null || !args.hasNonNull(field)) return def;
        int v;
        try {
            v = args.get(field).asInt(def);
        } catch (Exception e) {
            return def;
        }
        return Math.max(min, Math.min(max, v));
    }

    private LocalDateTime parseDateTime(String s, boolean startOfDay) {
        if (s == null) return null;
        try {
            if (s.length() == 10) {
                LocalDate d = LocalDate.parse(s);
                return startOfDay ? d.atStartOfDay() : d.atTime(LocalTime.MAX);
            }
            return LocalDateTime.parse(s.replace(" ", "T"));
        } catch (Exception e) {
            throw new IllegalArgumentException("日期格式不合法: " + s + "（应为 yyyy-MM-dd）");
        }
    }

    private String dateStr(LocalDateTime dt) {
        return dt != null ? dt.toLocalDate().toString() : null;
    }

    private String rangeLabel(LocalDateTime start, LocalDateTime end) {
        if (start == null && end == null) return "全部历史";
        if (start != null && end != null) return start.toLocalDate() + " 至 " + end.toLocalDate();
        if (start != null) return start.toLocalDate() + " 至今";
        return "截至 " + end.toLocalDate();
    }

    private Map<String, Object> argsToMap(JsonNode args) {
        Map<String, Object> map = new LinkedHashMap<>();
        if (args != null && args.isObject()) {
            Iterator<Map.Entry<String, JsonNode>> it = args.fields();
            while (it.hasNext()) {
                Map.Entry<String, JsonNode> e = it.next();
                map.put(e.getKey(), e.getValue().isValueNode() ? e.getValue().asText() : e.getValue().toString());
            }
        }
        return map;
    }

    /** 递归压缩：数组超长截断，总长超限二次压缩 */
    private String compact(Object vo, String label) {
        try {
            JsonNode node = om.valueToTree(vo);
            String s = om.writeValueAsString(compactNode(node, COMPACT_ARRAY_CAP));
            if (s.length() > COMPACT_JSON_MAX) {
                s = om.writeValueAsString(compactNode(node, 5));
            }
            if (s.length() > COMPACT_JSON_MAX) {
                s = s.substring(0, COMPACT_JSON_MAX) + "...[结果过长已截断]";
            }
            return s;
        } catch (Exception e) {
            return "{\"error\":\"结果序列化失败: " + e.getMessage() + "\"}";
        }
    }

    private JsonNode compactNode(JsonNode node, int cap) {
        if (node.isArray()) {
            ArrayNode arr = om.createArrayNode();
            int total = node.size();
            int kept = 0;
            for (JsonNode n : node) {
                if (kept++ < cap) arr.add(compactNode(n, cap));
            }
            if (total > cap) {
                ObjectNode note = om.createObjectNode();
                note.put("_truncated", true);
                note.put("_omitted", total - cap);
                arr.add(note);
            }
            return arr;
        }
        if (node.isObject()) {
            ObjectNode obj = om.createObjectNode();
            Iterator<Map.Entry<String, JsonNode>> it = node.fields();
            while (it.hasNext()) {
                Map.Entry<String, JsonNode> e = it.next();
                obj.set(e.getKey(), compactNode(e.getValue(), cap));
            }
            return obj;
        }
        return node;
    }

    // =========================================================================
    // 会话记忆（DB 持久化，经 CopilotMemoryService）
    // =========================================================================

    private List<Map<String, String>> loadHistory(String convId) {
        return memoryService.loadMessages("bi", convId, HISTORY_CAP);
    }

    private void saveHistory(String convId, Long storeId, List<Map<String, String>> messages) {
        memoryService.saveMessages("bi", convId, storeId, messages);
    }

    /** 轻量蒸馏：把本轮提问与结论抽象成跨会话长期印象（无 LLM，纯字符串收敛，安全兜底）。 */
    private String distill(String question, String answer) {
        if (question == null || question.isBlank()) return null;
        String q = question.trim();
        if (q.length() > 120) {
            q = q.substring(0, 120) + "…";
        }
        StringBuilder sb = new StringBuilder("用户曾在经营分析中问过：「" + q + "」");
        if (answer != null && !answer.isBlank()) {
            String a = answer.replaceAll("\\s+", " ").trim();
            if (a.length() > 160) {
                a = a.substring(0, 160) + "…";
            }
            sb.append("，当时结论要点：").append(a);
        }
        return sb.toString();
    }
}
