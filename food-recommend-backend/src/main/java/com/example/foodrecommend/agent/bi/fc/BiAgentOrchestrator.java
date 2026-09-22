package com.example.foodrecommend.agent.bi.fc;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.foodrecommend.config.AiModelConfig;
import com.example.foodrecommend.dto.TableSaveRequest;
import com.example.foodrecommend.dto.copilot.DeepLinkVO;
import com.example.foodrecommend.dto.copilot.GenerativeWidgetVO;
import com.example.foodrecommend.dto.copilot.OwnerCopilotChatRequest;
import com.example.foodrecommend.dto.copilot.OwnerCopilotChatResponse;
import com.example.foodrecommend.dto.copilot.PendingActionVO;
import com.example.foodrecommend.dto.copilot.ThoughtStepVO;
import com.example.foodrecommend.entity.AbnormalTableClearLog;
import com.example.foodrecommend.entity.CopilotPendingAction;
import com.example.foodrecommend.entity.Dish;
import com.example.foodrecommend.entity.User;
import com.example.foodrecommend.mapper.DataAnalyticsMapper;
import com.example.foodrecommend.mapper.DishMapper;
import com.example.foodrecommend.mapper.UserMapper;
import com.example.foodrecommend.model.bi.DataLineageVO;
import com.example.foodrecommend.security.UserPrincipal;
import com.example.foodrecommend.service.OwnerBiToolRegistry;
import com.example.foodrecommend.service.CopilotActionService;
import com.example.foodrecommend.service.CopilotMemoryService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;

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
    /** 写操作审批框架：所有写工具只登记待确认动作，绝不直接落库 */
    private final CopilotActionService actionService;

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

    /** 单系列图表类型（沿用 data:[{name,value}] 协议，1-50 点） */
    private static final Set<String> SINGLE_SERIES_TYPES =
            Set.of("bar", "line", "pie", "area", "hbar", "donut", "rose");
    /** 多系列图表类型：radar 用 indicators+series，dual_axis 用 categories+series */
    private static final Set<String> MULTI_SERIES_TYPES = Set.of("radar", "dual_axis");
    /** 多系列总点数上限（所有 series 数据长度之和） */
    private static final int MULTI_SERIES_POINT_CAP = 200;
    /** 图表主题主色（与前端 ECharts 主题一致） */
    private static final String PRIMARY_COLOR = "#409EFF";
    private static final String LINE_COLOR = "#67C23A";
    /** render_chart 的 type -> 前端组件枚举名映射 */
    private static final Map<String, String> WIDGET_TYPES = Map.of(
            "bar", "BAR_CHART", "line", "LINE_CHART", "pie", "PIE_CHART",
            "area", "AREA_CHART", "hbar", "HBAR_CHART", "donut", "DONUT_CHART",
            "rose", "ROSE_CHART", "radar", "RADAR_CHART", "dual_axis", "DUAL_AXIS_CHART");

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
        List<PendingActionVO> pendingActions = new ArrayList<>();
        DataLineageVO lineage = null;
        List<String> queryTraces = new ArrayList<>();
        Long ownerId = currentOwnerId();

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

            ToolExecution exec = executeTool(storeId, ownerId, convId, tool, args, queryTraces, pendingActions);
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
                .pendingActions(pendingActions.isEmpty() ? null : pendingActions)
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

    /** 可写入 Dish 的字段白名单（防止模型塞入 id/createTime 等不该由对话控制的字段） */
    private static final java.util.Set<String> DISH_WRITE_FIELDS = java.util.Set.of(
            "name", "category", "price", "calories", "protein", "fat", "carbohydrate",
            "taste", "suitablePeople", "scene", "tags", "ingredients", "imageUrl",
            "description", "stock", "status");

    /** 抽取 args 中属于 Dish 的可写字段，构成 execute 阶段可反序列化的 Map（空值一律忽略，不覆盖既有数据） */
    private Map<String, Object> dishPayload(JsonNode args) {
        Map<String, Object> d = new LinkedHashMap<>();
        for (String f : DISH_WRITE_FIELDS) {
            JsonNode v = args.path(f);
            if (v.isMissingNode() || v.isNull()) {
                continue;
            }
            String s = v.asText("");
            if (s.isEmpty()) {
                continue;
            }
            d.put(f, v.isNumber() ? v.numberValue() : s);
        }
        return d;
    }

    /** 餐桌可写字段 */
    private Map<String, Object> tablePayload(JsonNode args, Long storeId) {
        Map<String, Object> t = new LinkedHashMap<>();
        t.put("storeId", storeId);
        JsonNode num = args.path("tableNumber");
        if (!num.isMissingNode() && !num.asText("").isEmpty()) {
            t.put("tableNumber", num.asText());
        }
        JsonNode st = args.path("status");
        if (st.isNumber()) {
            t.put("status", st.asInt());
        }
        return t;
    }

    private List<Long> longList(JsonNode arr) {
        List<Long> ids = new ArrayList<>();
        if (arr != null && arr.isArray()) {
            for (JsonNode n : arr) {
                ids.add(n.asLong());
            }
        }
        return ids;
    }

    /**
     * 登记写操作为「待店主确认」动作 —— 审批框架的唯一入口。
     * **不落业务数据**，只产出 pendingActions 卡片；店主在前端点确认后才真正执行。
     */
    private ToolExecution registerWrite(Long storeId, Long ownerId, String convId, List<PendingActionVO> sink,
                                        String actionType, String riskLevel, String summary, Object payload) {
        try {
            String payloadJson = om.writeValueAsString(payload);
            CopilotPendingAction act = actionService.create(actionType, summary, riskLevel, payloadJson,
                    storeId, ownerId, convId);
            if (sink != null) {
                sink.add(actionService.toVO(act));
            }
            return new ToolExecution("{\"status\":\"PENDING_CONFIRMATION\",\"actionId\":\"" + act.getActionId()
                    + "\",\"summary\":" + om.writeValueAsString(act.getSummary())
                    + ",\"hint\":\"已生成待店主确认的卡片，必须等店主点击确认后才生效；请在最终回答中明确告知需要确认\"}",
                    null, null, null, null);
        } catch (Exception e) {
            log.warn("登记待确认动作失败: type={}, err={}", actionType, e.getMessage());
            return err("登记待确认动作失败: " + e.getMessage());
        }
    }

    /** 取当前登录店主ID；非 Web 上下文（如单测直调）返回 null，不阻断主流程 */
    private Long currentOwnerId() {
        try {
            var auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth != null && auth.getPrincipal() instanceof UserPrincipal up) {
                return up.getUserId();
            }
        } catch (Exception e) {
            log.debug("取当前登录用户失败（非 Web 上下文可忽略）: {}", e.getMessage());
        }
        return null;
    }

    private ToolExecution executeTool(Long storeId, Long ownerId, String convId, String tool, JsonNode args,
                                      List<String> queryTraces, List<PendingActionVO> pendingSink) {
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
                // =====================================================================
                // 写操作：一律只登记「待店主确认」动作，绝不直接落库（审批框架）
                // =====================================================================
                case "create_dish" -> {
                    Map<String, Object> p = new LinkedHashMap<>();
                    p.put("dish", dishPayload(args));
                    return registerWrite(storeId, ownerId, convId, pendingSink, "CREATE_DISH", "NORMAL",
                            "将新增菜品「" + args.path("name").asText("") + "」", p);
                }
                case "update_dish" -> {
                    Map<String, Object> p = new LinkedHashMap<>();
                    p.put("id", args.path("id").asLong());
                    p.put("dish", dishPayload(args));
                    return registerWrite(storeId, ownerId, convId, pendingSink, "UPDATE_DISH", "NORMAL",
                            "将修改菜品（ID " + args.path("id").asLong() + "）的价格/分类/口味等资料", p);
                }
                case "delete_dish" -> {
                    Map<String, Object> p = new LinkedHashMap<>();
                    p.put("id", args.path("id").asLong());
                    p.put("name", args.path("name").asText(""));
                    return registerWrite(storeId, ownerId, convId, pendingSink, "DELETE_DISH", "HIGH",
                            "将删除菜品「" + args.path("name").asText("ID " + args.path("id").asLong()) + "」（不可恢复）", p);
                }
                case "batch_update_dish_status" -> {
                    Map<String, Object> p = new LinkedHashMap<>();
                    p.put("ids", longList(args.path("ids")));
                    p.put("status", args.path("status").asInt(1));
                    return registerWrite(storeId, ownerId, convId, pendingSink, "BATCH_UPDATE_DISH_STATUS", "HIGH",
                            "将批量" + (args.path("status").asInt(1) == 1 ? "上架" : "下架") + " "
                                    + args.path("ids").size() + " 道菜", p);
                }
                case "create_table" -> {
                    Map<String, Object> p = new LinkedHashMap<>();
                    p.put("table", tablePayload(args, storeId));
                    return registerWrite(storeId, ownerId, convId, pendingSink, "CREATE_TABLE", "NORMAL",
                            "将新增餐桌「" + args.path("tableNumber").asText("") + "」", p);
                }
                case "update_table" -> {
                    Map<String, Object> p = new LinkedHashMap<>();
                    p.put("id", args.path("id").asLong());
                    p.put("table", tablePayload(args, storeId));
                    return registerWrite(storeId, ownerId, convId, pendingSink, "UPDATE_TABLE", "NORMAL",
                            "将修改餐桌（ID " + args.path("id").asLong() + "）", p);
                }
                case "delete_table" -> {
                    Map<String, Object> p = new LinkedHashMap<>();
                    p.put("id", args.path("id").asLong());
                    p.put("tableNumber", args.path("tableNumber").asText(""));
                    return registerWrite(storeId, ownerId, convId, pendingSink, "DELETE_TABLE", "HIGH",
                            "将删除餐桌「" + args.path("tableNumber").asText("ID " + args.path("id").asLong()) + "」（不可恢复）", p);
                }
                case "reset_table" -> {
                    Map<String, Object> p = new LinkedHashMap<>();
                    p.put("id", args.path("id").asLong());
                    return registerWrite(storeId, ownerId, convId, pendingSink, "RESET_TABLE", "NORMAL",
                            "将重置餐桌（ID " + args.path("id").asLong() + "）的占用状态", p);
                }
                // ---------- 财务类（高危） ----------
                case "abnormal_clear_table" -> {
                    Map<String, Object> p = new LinkedHashMap<>();
                    p.put("id", args.path("id").asLong());
                    p.put("reason", args.path("reason").asText(""));
                    p.put("remark", args.path("remark").asText(""));
                    return registerWrite(storeId, ownerId, convId, pendingSink, "ABNORMAL_CLEAR_TABLE", "HIGH",
                            "将异常清台（桌台ID " + args.path("id").asLong() + "），原因："
                                    + args.path("reason").asText("未填写") + "；该操作会计入损失审计",
                            p);
                }
                // ---------- 权限类（高危，摘要中绝不回显密码） ----------
                case "create_staff" -> {
                    Map<String, Object> p = new LinkedHashMap<>();
                    p.put("username", args.path("username").asText(""));
                    p.put("password", args.path("password").asText(""));
                    p.put("realName", args.path("realName").asText(""));
                    p.put("phone", args.path("phone").asText(""));
                    return registerWrite(storeId, ownerId, convId, pendingSink, "CREATE_STAFF", "HIGH",
                            "将新增员工账号「" + args.path("username").asText("") + "」", p);
                }
                case "update_staff" -> {
                    Map<String, Object> p = new LinkedHashMap<>();
                    p.put("id", args.path("id").asLong());
                    p.put("realName", args.path("realName").asText(""));
                    p.put("phone", args.path("phone").asText(""));
                    return registerWrite(storeId, ownerId, convId, pendingSink, "UPDATE_STAFF", "HIGH",
                            "将修改员工「" + args.path("name").asText("ID " + args.path("id").asLong()) + "」的姓名/手机号", p);
                }
                case "update_staff_status" -> {
                    Map<String, Object> p = new LinkedHashMap<>();
                    p.put("id", args.path("id").asLong());
                    p.put("status", args.path("status").asInt(1));
                    return registerWrite(storeId, ownerId, convId, pendingSink, "UPDATE_STAFF_STATUS", "HIGH",
                            "将" + (args.path("status").asInt(1) == 1 ? "启用" : "停用") + "员工「"
                                    + args.path("name").asText("ID " + args.path("id").asLong()) + "」的账号", p);
                }
                case "reset_staff_password" -> {
                    Map<String, Object> p = new LinkedHashMap<>();
                    p.put("id", args.path("id").asLong());
                    p.put("password", args.path("password").asText(""));
                    return registerWrite(storeId, ownerId, convId, pendingSink, "RESET_STAFF_PASSWORD", "HIGH",
                            "将重置员工「" + args.path("name").asText("ID " + args.path("id").asLong()) + "」的登录密码", p);
                }
                case "delete_staff" -> {
                    Map<String, Object> p = new LinkedHashMap<>();
                    p.put("id", args.path("id").asLong());
                    return registerWrite(storeId, ownerId, convId, pendingSink, "DELETE_STAFF", "HIGH",
                            "将删除员工账号「" + args.path("name").asText("ID " + args.path("id").asLong()) + "」（不可恢复）", p);
                }
                // ---------- 桌台运营与品质运营（第三批） ----------
                case "clean_table" -> {
                    Map<String, Object> p = new LinkedHashMap<>();
                    p.put("id", args.path("id").asLong());
                    return registerWrite(storeId, ownerId, convId, pendingSink, "CLEAN_TABLE", "NORMAL",
                            "将正常清台「" + args.path("tableNumber").asText("ID " + args.path("id").asLong()) + "」", p);
                }
                case "init_default_tables" -> {
                    Map<String, Object> p = new LinkedHashMap<>();
                    p.put("storeId", args.path("storeId").asLong(storeId));
                    return registerWrite(storeId, ownerId, convId, pendingSink, "INIT_DEFAULT_TABLES", "HIGH",
                            "将初始化本店默认桌台（会一次性创建一批餐桌）", p);
                }
                case "resolve_dish_anomaly" -> {
                    Map<String, Object> p = new LinkedHashMap<>();
                    p.put("id", args.path("id").asLong());
                    p.put("notes", args.path("notes").asText(""));
                    return registerWrite(storeId, ownerId, convId, pendingSink, "RESOLVE_DISH_ANOMALY", "NORMAL",
                            "将把菜品「" + args.path("dishName").asText("异常记录 " + args.path("id").asLong())
                                    + "」的品质预警标记为已处理", p);
                }
                default -> {
                    return err("未知工具 " + tool + "。可用工具: " + String.join(", ",
                            QUERY_TOOLS) + ", render_chart, navigate, reply_directly, "
                            + "create_dish, update_dish, delete_dish, batch_update_dish_status, "
                            + "create_table, update_table, delete_table, reset_table");
                }
            }
        } catch (BiAgentUnavailableException e) {
            throw e;
        } catch (Exception e) {
            log.warn("BI 工具 {} 执行异常: {}", tool, e.getMessage());
            return err("工具执行异常: " + e.getMessage());
        }
    }

    /**
     * render_chart：构造 ECharts 组件；数据点/类目/指标必须能在本轮工具结果中找到（防编造红线）。
     * 支持 10 种类型：单系列 bar/line/pie/area/hbar/donut/rose，多系列 radar/dual_axis。
     */
    private ToolExecution renderChart(JsonNode args, List<String> queryTraces) {
        String type = optText(args, "type");
        String title = optText(args, "title");
        if (type == null || (!SINGLE_SERIES_TYPES.contains(type) && !MULTI_SERIES_TYPES.contains(type))) {
            return err("type 必须为 bar/line/pie/area/hbar/donut/rose/radar/dual_axis 之一");
        }
        if (title == null || title.trim().isEmpty()) return err("title 必填");
        String allTraces = String.join("\n", queryTraces);
        if ("radar".equals(type)) return renderRadarChart(title, args, allTraces);
        if ("dual_axis".equals(type)) return renderDualAxisChart(title, args, allTraces);
        return renderSingleSeriesChart(type, title, args, allTraces);
    }

    /** 单系列图表：bar/line/pie/area/hbar/donut/rose，协议 data:[{name,value}]（1-50 点） */
    private ToolExecution renderSingleSeriesChart(String type, String title, JsonNode args, String allTraces) {
        JsonNode data = args.path("data");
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
            if (!isFiniteNumber(n.get("value"))) {
                return err("data 中的 value 必须为有限数字（不允许 NaN/Infinity/字符串）");
            }
            names.add(n.get("name").asText());
            values.add(n.get("value").numberValue());
            rows.add(List.of(n.get("name").asText(), n.get("value").numberValue()));
        }
        // 防编造校验：每个 name 必须出现在本轮查询工具返回的 JSON 中
        for (String name : names) {
            if (!allTraces.contains(name)) {
                return err("图表数据点【" + name + "】未出现在任何工具返回结果中，疑似编造，已拒绝渲染。"
                        + "请重新基于真实查询结果调用 render_chart。");
            }
        }

        String seriesName = optText(args, "series_name") != null ? optText(args, "series_name") : title;
        String yLabel = optText(args, "y_label") != null ? optText(args, "y_label") : "数值";
        boolean isPieFamily = "pie".equals(type) || "donut".equals(type) || "rose".equals(type);
        Map<String, Object> echartsOption;
        if (isPieFamily) {
            List<Map<String, Object>> pieData = new ArrayList<>();
            for (int i = 0; i < names.size(); i++) {
                pieData.add(Map.of("name", names.get(i), "value", values.get(i)));
            }
            Map<String, Object> series = new LinkedHashMap<>();
            series.put("name", seriesName);
            series.put("type", "pie");
            if ("donut".equals(type)) {
                series.put("radius", List.of("45%", "68%"));
            } else if ("rose".equals(type)) {
                series.put("roseType", "radius");
                series.put("radius", List.of("15%", "70%"));
            } else {
                series.put("radius", "62%");
            }
            series.put("data", pieData);
            echartsOption = Map.of(
                    "tooltip", Map.of("trigger", "item"),
                    "legend", Map.of("orient", "vertical", "left", "left"),
                    "series", List.of(series));
        } else if ("hbar".equals(type)) {
            // 横向条形（排行榜）：类目在 y 轴，数值在 x 轴，柱条右侧圆角
            echartsOption = Map.of(
                    "tooltip", Map.of("trigger", "axis", "axisPointer", Map.of("type", "shadow")),
                    "grid", Map.of("left", "3%", "right", "6%", "bottom", "8%", "containLabel", true),
                    "xAxis", Map.of("type", "value", "name", yLabel),
                    "yAxis", Map.of("type", "category", "data", names,
                            "axisLabel", Map.of("interval", 0)),
                    "series", List.of(Map.of(
                            "name", seriesName, "type", "bar", "data", values,
                            "itemStyle", Map.of("color", PRIMARY_COLOR, "borderRadius", List.of(0, 4, 4, 0)))));
        } else {
            boolean isLine = "line".equals(type) || "area".equals(type);
            Map<String, Object> series = new LinkedHashMap<>();
            series.put("name", seriesName);
            series.put("type", isLine ? "line" : "bar");
            series.put("smooth", isLine);
            series.put("data", values);
            series.put("itemStyle", Map.of("color", isLine ? LINE_COLOR : PRIMARY_COLOR));
            if ("area".equals(type)) {
                // 面积渐变用纯 JSON 对象表达（等价 echarts.graphic.LinearGradient，避免函数导致无法序列化）
                series.put("areaStyle", Map.of(
                        "opacity", 0.35,
                        "color", Map.of(
                                "type", "linear", "x", 0, "y", 0, "x2", 0, "y2", 1,
                                "colorStops", List.of(
                                        Map.of("offset", 0, "color", "rgba(64,158,255,0.55)"),
                                        Map.of("offset", 1, "color", "rgba(64,158,255,0.05)")))));
            }
            echartsOption = Map.of(
                    "tooltip", Map.of("trigger", "axis", "axisPointer", Map.of("type", "shadow")),
                    "grid", Map.of("left", "3%", "right", "4%", "bottom", "8%", "containLabel", true),
                    "xAxis", Map.of("type", "category", "data", names,
                            "axisLabel", Map.of("interval", 0, "rotate", 15)),
                    "yAxis", Map.of("type", "value", "name", yLabel),
                    "series", List.of(series));
        }

        List<Object> headers = new ArrayList<>();
        headers.add(optText(args, "x_label") != null ? optText(args, "x_label") : "名称");
        headers.add(optText(args, "y_label") != null ? optText(args, "y_label") : "数值");
        return buildWidget(WIDGET_TYPES.get(type), title,
                Map.of("points", rows), echartsOption, headers, rows, names.size());
    }

    /** 多系列雷达图：indicators:[{name,max}]（2-8）+ series:[{name,values}]（1-4，长度对齐） */
    private ToolExecution renderRadarChart(String title, JsonNode args, String allTraces) {
        JsonNode indicators = args.path("indicators");
        if (!indicators.isArray() || indicators.size() < 2 || indicators.size() > 8) {
            return err("radar 需要 indicators 为 2-8 个 {name,max} 的数组");
        }
        List<String> indNames = new ArrayList<>();
        List<Map<String, Object>> radarIndicator = new ArrayList<>();
        for (JsonNode ind : indicators) {
            if (!ind.hasNonNull("name") || ind.get("name").asText("").trim().isEmpty()) {
                return err("indicators 每项必须含非空 name");
            }
            Double max = isFiniteNumber(ind.get("max")) ? ind.get("max").doubleValue() : null;
            if (max == null) return err("indicators 每项的 max 必须为有限数字");
            String n = ind.get("name").asText();
            indNames.add(n);
            radarIndicator.add(Map.of("name", n, "max", max));
            // 防编造校验：指标名必须出现在本轮工具返回结果中
            if (!allTraces.contains(n)) {
                return err("雷达图指标【" + n + "】未出现在任何工具返回结果中，疑似编造，已拒绝渲染。"
                        + "请重新基于真实查询结果调用 render_chart。");
            }
        }

        JsonNode seriesNode = args.path("series");
        if (!seriesNode.isArray() || seriesNode.isEmpty() || seriesNode.size() > 4) {
            return err("radar 需要 series 为 1-4 个 {name,values} 的数组");
        }
        List<Map<String, Object>> radarData = new ArrayList<>();
        List<String> seriesNames = new ArrayList<>();
        List<List<Object>> seriesValues = new ArrayList<>();
        int totalPoints = 0;
        for (JsonNode s : seriesNode) {
            String sname = s.path("name").asText("").trim();
            if (sname.isEmpty()) return err("series 每项必须含 name");
            // series name 采用宽松校验：可能是"份数""销售额"这类聚合列名，
            // 若工具返回文本中确实不存在该字面词则不拦截，避免误拒（数值仍严格校验）。
            JsonNode vals = s.path("values");
            if (!vals.isArray() || vals.size() != indNames.size()) {
                return err("series【" + sname + "】的 values 长度必须等于 indicators 长度(" + indNames.size() + ")");
            }
            List<Object> vlist = new ArrayList<>();
            for (JsonNode v : vals) {
                if (!isFiniteNumber(v)) return err("series【" + sname + "】的数值必须为有限数字（不允许 NaN/Infinity/字符串）");
                vlist.add(v.numberValue());
            }
            totalPoints += vlist.size();
            seriesNames.add(sname);
            seriesValues.add(vlist);
            Map<String, Object> one = new LinkedHashMap<>();
            one.put("name", sname);
            one.put("value", vlist);
            one.put("areaStyle", Map.of("opacity", 0.15));
            radarData.add(one);
        }
        if (totalPoints > MULTI_SERIES_POINT_CAP) {
            return err("多系列总点数不得超过 " + MULTI_SERIES_POINT_CAP + "（当前 " + totalPoints + "）");
        }

        Map<String, Object> echartsOption = new LinkedHashMap<>();
        echartsOption.put("tooltip", Map.of("trigger", "item"));
        echartsOption.put("legend", Map.of("orient", "vertical", "left", "left"));
        echartsOption.put("radar", Map.of("indicator", radarIndicator));
        echartsOption.put("series", List.of(Map.of("type", "radar", "data", radarData)));

        List<List<Object>> rows = new ArrayList<>();
        for (int i = 0; i < indNames.size(); i++) {
            List<Object> row = new ArrayList<>();
            row.add(indNames.get(i));
            for (List<Object> sv : seriesValues) row.add(sv.get(i));
            rows.add(row);
        }
        List<Object> headers = new ArrayList<>();
        headers.add("指标");
        headers.addAll(seriesNames);
        return buildWidget(WIDGET_TYPES.get("radar"), title,
                Map.of("indicators", indNames, "series", radarData), echartsOption, headers, rows, totalPoints);
    }

    /** 双轴组合图：categories:[...]（1-50）+ series:[{name,type:'bar'|'line',data:[...]}]（2-3，长度对齐） */
    private ToolExecution renderDualAxisChart(String title, JsonNode args, String allTraces) {
        JsonNode cats = args.path("categories");
        if (!cats.isArray() || cats.isEmpty() || cats.size() > 50) {
            return err("dual_axis 需要 categories 为 1-50 个字符串的数组");
        }
        List<String> categories = new ArrayList<>();
        for (JsonNode c : cats) {
            String name = c.asText("").trim();
            if (name.isEmpty()) return err("categories 每项必须为非空字符串");
            categories.add(name);
            // 防编造校验：类目名必须出现在本轮工具返回结果中
            if (!allTraces.contains(name)) {
                return err("图表类目【" + name + "】未出现在任何工具返回结果中，疑似编造，已拒绝渲染。"
                        + "请重新基于真实查询结果调用 render_chart。");
            }
        }

        JsonNode seriesNode = args.path("series");
        if (!seriesNode.isArray() || seriesNode.size() < 2 || seriesNode.size() > 3) {
            return err("dual_axis 需要 series 为 2-3 个 {name,type,data} 的数组");
        }
        List<Map<String, Object>> echartsSeries = new ArrayList<>();
        List<String> seriesNames = new ArrayList<>();
        List<List<Object>> seriesValues = new ArrayList<>();
        int totalPoints = 0;
        for (int idx = 0; idx < seriesNode.size(); idx++) {
            JsonNode s = seriesNode.get(idx);
            String sname = s.path("name").asText("").trim();
            if (sname.isEmpty()) return err("series 每项必须含 name");
            // series name 宽松校验：聚合列名（份数/销售额）可能不出现在工具文本中，不拦截。
            String stype = s.path("type").asText("").trim();
            if (!"bar".equals(stype) && !"line".equals(stype)) {
                return err("series【" + sname + "】的 type 必须为 bar 或 line");
            }
            JsonNode vals = s.path("data");
            if (!vals.isArray() || vals.size() != categories.size()) {
                return err("series【" + sname + "】的 data 长度必须等于 categories 长度(" + categories.size() + ")");
            }
            List<Object> vlist = new ArrayList<>();
            for (JsonNode v : vals) {
                if (!isFiniteNumber(v)) return err("series【" + sname + "】的数值必须为有限数字（不允许 NaN/Infinity/字符串）");
                vlist.add(v.numberValue());
            }
            totalPoints += vlist.size();
            seriesNames.add(sname);
            seriesValues.add(vlist);
            Map<String, Object> one = new LinkedHashMap<>();
            one.put("name", sname);
            one.put("type", stype);
            one.put("data", vlist);
            // 第 1 个系列挂左轴，第 2 个挂右轴，第 3 个（如有）回到左轴用折线
            one.put("yAxisIndex", idx == 1 ? 1 : 0);
            if ("line".equals(stype)) one.put("smooth", true);
            one.put("itemStyle", Map.of("color", idx == 1 ? LINE_COLOR : PRIMARY_COLOR));
            echartsSeries.add(one);
        }
        if (totalPoints > MULTI_SERIES_POINT_CAP) {
            return err("多系列总点数不得超过 " + MULTI_SERIES_POINT_CAP + "（当前 " + totalPoints + "）");
        }

        Map<String, Object> echartsOption = new LinkedHashMap<>();
        echartsOption.put("tooltip", Map.of("trigger", "axis", "axisPointer", Map.of("type", "cross")));
        echartsOption.put("legend", Map.of("top", 0));
        echartsOption.put("grid", Map.of("left", "3%", "right", "4%", "bottom", "8%", "containLabel", true));
        echartsOption.put("xAxis", List.of(Map.of("type", "category", "data", categories,
                "axisLabel", Map.of("interval", 0, "rotate", 18))));
        echartsOption.put("yAxis", List.of(
                Map.of("type", "value", "name", seriesNames.get(0)),
                Map.of("type", "value", "name", seriesNames.get(1))));
        echartsOption.put("series", echartsSeries);

        List<List<Object>> rows = new ArrayList<>();
        for (int i = 0; i < categories.size(); i++) {
            List<Object> row = new ArrayList<>();
            row.add(categories.get(i));
            for (List<Object> sv : seriesValues) row.add(sv.get(i));
            rows.add(row);
        }
        List<Object> headers = new ArrayList<>();
        headers.add("类目");
        headers.addAll(seriesNames);
        List<Map<String, Object>> payloadSeries = new ArrayList<>();
        for (int i = 0; i < seriesNames.size(); i++) {
            Map<String, Object> one = new LinkedHashMap<>();
            one.put("name", seriesNames.get(i));
            one.put("type", echartsSeries.get(i).get("type"));
            one.put("data", seriesValues.get(i));
            payloadSeries.add(one);
        }
        return buildWidget(WIDGET_TYPES.get("dual_axis"), title,
                Map.of("categories", categories, "series", payloadSeries), echartsOption, headers, rows, totalPoints);
    }

    /** 统一装配 GenerativeWidgetVO（exportData 为 {headers, rows} 通用导出载荷） */
    private ToolExecution buildWidget(String widgetType, String title, Object payload,
                                      Map<String, Object> echartsOption,
                                      List<Object> headers, List<List<Object>> rows, int pointCount) {
        GenerativeWidgetVO widget = GenerativeWidgetVO.builder()
                .id("widget_chart_" + UUID.randomUUID().toString().substring(0, 6))
                .type(widgetType)
                .title(title.trim())
                .data(payload)
                .echartsOption(echartsOption)
                .exportData(Map.of("headers", headers, "rows", rows))
                .build();
        return new ToolExecution("{\"chartRendered\":true,\"points\":" + pointCount + "}", null, widget, null, null);
    }

    /** 是否为有限数值节点；非数字或 NaN/Infinity 返回 false（用于拒绝非法数值，保留原数值类型用于导出） */
    private boolean isFiniteNumber(JsonNode node) {
        return node != null && node.isNumber() && Double.isFinite(node.doubleValue());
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
