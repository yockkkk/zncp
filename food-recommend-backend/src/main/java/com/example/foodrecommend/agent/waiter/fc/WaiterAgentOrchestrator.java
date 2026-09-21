package com.example.foodrecommend.agent.waiter.fc;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.foodrecommend.common.BusinessException;
import com.example.foodrecommend.config.AiModelConfig;
import com.example.foodrecommend.agent.bi.fc.BiAgentUnavailableException;
import com.example.foodrecommend.agent.bi.fc.DeepSeekChatClient;
import com.example.foodrecommend.dto.copilot.*;
import com.example.foodrecommend.entity.StoreTable;
import com.example.foodrecommend.entity.WaiterNotificationEvent;
import com.example.foodrecommend.mapper.StoreTableMapper;
import com.example.foodrecommend.mapper.WaiterNotificationEventMapper;
import com.example.foodrecommend.security.UserPrincipal;
import com.example.foodrecommend.service.CopilotMemoryService;
import com.example.foodrecommend.service.WaiterCopilotService;
import com.example.foodrecommend.service.WaiterNotificationService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.*;

/**
 * 服务员 FC 智能体主循环。与 BI 同构：LLM 每轮输出 {"thought","tool","arguments"}，
 * 执行器映射到真实业务服务（换桌/催单/退菜审核/菜品状态 + 只读查询），回填直至 reply_directly。
 * 输出统一转为 WaiterCopilotCommandResponse（前端契约兼容）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WaiterAgentOrchestrator {

    private final DeepSeekChatClient chatClient;
    private final CopilotMemoryService memoryService;
    private final AiModelConfig aiModelConfig;
    private final WaiterCopilotService waiterCopilotService;
    private final WaiterNotificationService waiterNotificationService;
    private final StoreTableMapper storeTableMapper;
    private final WaiterNotificationEventMapper notificationEventMapper;

    private static final String AGENT_TYPE = "waiter";
    private static final int HISTORY_CAP = 24;
    private static final int MAX_ROUNDS = 8;

    private final ObjectMapper om = new ObjectMapper();

    public WaiterCopilotCommandResponse run(WaiterCopilotCommandRequest request, UserPrincipal principal) {
        return run(request, principal, null);
    }

    /**
     * SSE 流式监听器：与 BI 同构。waiter 无 thoughtSteps 列表，
     * 每轮以「thought 文本 + 工具名」构造简版 ThoughtStepVO 整帧回调。
     */
    public interface StreamListener {
        void onThought(ThoughtStepVO step);
        void onMessage(String reply);
        void onComplete(WaiterCopilotCommandResponse resp);
        void onError(String message);
    }

    public WaiterCopilotCommandResponse run(WaiterCopilotCommandRequest request, UserPrincipal principal, StreamListener listener) {
        AiModelConfig.Bi cfg = aiModelConfig.getBi();
        String rawText = request.getCommandText() != null ? request.getCommandText().trim() : "";
        Long storeId = request.getStoreId() != null ? request.getStoreId() : 1L;
        String convId = (request.getConversationId() != null && !request.getConversationId().trim().isEmpty())
                ? request.getConversationId().trim()
                : "waiter_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        int maxRounds = cfg != null && cfg.getMaxRounds() > 0 ? cfg.getMaxRounds() : MAX_ROUNDS;

        List<Map<String, String>> messages = new ArrayList<>();
        String system = WaiterAgentContext.buildSystemPrompt();
        String longTerm = memoryService.loadLongTermMemory(AGENT_TYPE, storeId);
        if (longTerm != null && !longTerm.isBlank()) {
            system += "\n\n【你记住的关于本门店/服务员的长期记忆】\n" + longTerm;
        }
        messages.add(Map.of("role", "system", "content", system));
        messages.addAll(memoryService.loadMessages(AGENT_TYPE, convId, HISTORY_CAP));
        messages.add(Map.of("role", "user", "content", rawText));

        String finalReply = null;
        String finalIntent = "UNKNOWN";
        String finalActionType = "NONE";
        Object finalActionData = null;
        List<String> finalSuggestions = List.of("查看所有待出餐订单", "查看所有待清台桌位", "查看所有就餐中桌位");
        boolean executed = false;
        boolean parseRetried = false;
        String intentOverride = null;
        int round = 0;

        try {
            while (round++ < maxRounds && finalReply == null) {
                String raw = chatClient.chat(messages);
                JsonNode turn;
                try {
                    turn = om.readTree(raw);
                } catch (Exception e) {
                    if (parseRetried) {
                        throw new BiAgentUnavailableException("模型连续输出非法 JSON，已中止");
                    }
                    parseRetried = true;
                    messages.add(Map.of("role", "assistant", "content", raw));
                    messages.add(Map.of("role", "user", "content",
                            "上一轮输出不是合法 JSON。请严格只输出一个 JSON：{\"thought\":\"...\",\"tool\":\"工具名\",\"arguments\":{...}}"));
                    continue;
                }

                String tool = turn.path("tool").asText("");
                JsonNode args = turn.path("arguments").isObject() ? turn.path("arguments") : om.createObjectNode();
                long roundDur = 1L;

                if ("reply_directly".equals(tool)) {
                    String narrative = args.path("narrative").asText("");
                    if (narrative.trim().isEmpty()) {
                        throw new BiAgentUnavailableException("模型返回空回答");
                    }
                    emitThought(listener, stepVO(round, "综合研判并组织回答",
                            turn.path("thought").asText(""), null, roundDur));
                    finalReply = narrative;
                    // 允许模型显式声明意图（如澄清/越界），供下游复用 legacy 意图语义
                    String hint = args.path("intent").asText("");
                    if (hint != null && !hint.isBlank()) {
                        intentOverride = hint;
                    }
                    messages.add(Map.of("role", "assistant", "content", raw));
                    break;
                }

                ToolResult tr = executeTool(storeId, tool, args, principal);
                if (tr.error != null) {
                    emitThought(listener, stepVO(round, "工具调用失败: " + tool, tr.error, null, roundDur));
                    messages.add(Map.of("role", "assistant", "content", raw));
                    messages.add(Map.of("role", "user", "content",
                            "工具 " + tool + " 调用失败：" + tr.error + "。请修正参数重试，或改用其他工具。"));
                } else {
                    if (tr.executed) {
                        executed = true;
                    }
                    if (tr.actionType != null && !"NONE".equals(tr.actionType)) {
                        finalActionType = tr.actionType;
                    }
                    if (tr.actionData != null) {
                        finalActionData = tr.actionData;
                    }
                    emitThought(listener, stepVO(round,
                            tr.executed ? "执行操作: " + tool : "查询: " + tool,
                            turn.path("thought").asText(""), tool, roundDur));
                    messages.add(Map.of("role", "assistant", "content", raw));
                    messages.add(Map.of("role", "user", "content", "工具 " + tool + " 返回：" + tr.compact));
                }
            }

            if (finalReply == null) {
                throw new BiAgentUnavailableException("模型未在 " + maxRounds + " 轮内给出最终回答，已熔断");
            }
            finalIntent = intentOverride != null && !intentOverride.isBlank()
                    ? intentOverride
                    : (finalActionType != null && !"NONE".equals(finalActionType) ? finalActionType : "OUT_OF_SCOPE");
            if (executed) {
                finalIntent = finalActionType != null ? finalActionType : "EXECUTED";
            }

            // 记忆：短期持久化 + 长期蒸馏增强（写失败不阻塞）
            try {
                String distilled = distill(rawText, finalReply);
                if (distilled != null && !distilled.isBlank()) {
                    memoryService.appendLongTermMemory(AGENT_TYPE, storeId, distilled, 1200);
                }
            } catch (Exception e) {
                log.debug("Waiter 长期记忆蒸馏跳过: {}", e.getMessage());
            }
            memoryService.saveMessages(AGENT_TYPE, convId, storeId, messages);
        } catch (BiAgentUnavailableException e) {
            WaiterCopilotCommandResponse fallback = WaiterCopilotCommandResponse.builder()
                    .conversationId(convId)
                    .reply("抱歉，服务员智能助手暂时不可用（原因：" + e.getMessage() + "）。当前无法执行操作，请在后厨/点单页手动办理。")
                    .intent("OUT_OF_SCOPE_FALLBACK")
                    .executed(false)
                    .actionType("NONE")
                    .suggestions(List.of("查看所有待出餐订单", "查看所有待清台桌位"))
                    .build();
            if (listener != null) {
                try {
                    listener.onMessage(fallback.getReply());
                    listener.onComplete(fallback);
                } catch (Exception ex) {
                    log.warn("Waiter 降级帧推送失败: {}", ex.getMessage());
                }
            }
            return fallback;
        } catch (Exception e) {
            log.error("Waiter FC 智能体未预期异常", e);
            String errReply = "服务内部异常：" + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
            if (listener != null) {
                try {
                    listener.onError(errReply);
                } catch (Exception ex) {
                    log.warn("Waiter error 帧推送失败: {}", ex.getMessage());
                }
            }
            return WaiterCopilotCommandResponse.builder()
                    .conversationId(convId)
                    .reply(errReply)
                    .intent("UNKNOWN")
                    .executed(false)
                    .actionType("NONE")
                    .suggestions(List.of("查看所有待出餐订单", "查看所有待清台桌位"))
                    .build();
        }

        WaiterCopilotCommandResponse resp = WaiterCopilotCommandResponse.builder()
                .conversationId(convId)
                .reply(finalReply)
                .intent(finalIntent)
                .executed(executed)
                .actionType(finalActionType)
                .actionData(finalActionData)
                .suggestions(finalSuggestions)
                .build();
        if (listener != null) {
            try {
                listener.onMessage(finalReply);
                listener.onComplete(resp);
            } catch (Exception e) {
                log.warn("Waiter 流式回调发送失败（不影响结果）: {}", e.getMessage());
            }
        }
        return resp;
    }

    /** 简版思维步构造（waiter 无完整 thoughtSteps 列表，仅供 SSE thought 帧使用） */
    private ThoughtStepVO stepVO(int step, String title, String description, String toolName, long durMs) {
        return ThoughtStepVO.builder()
                .step(step)
                .title(title)
                .description(description)
                .toolName(toolName)
                .executionDurationMs(durMs)
                .status("SUCCESS")
                .build();
    }

    private void emitThought(StreamListener listener, ThoughtStepVO vo) {
        if (listener == null || vo == null) return;
        try {
            listener.onThought(vo);
        } catch (Exception e) {
            log.warn("Waiter thought 帧推送失败（不影响主流程）: {}", e.getMessage());
        }
    }

    // =========================================================================
    // 工具执行器
    // =========================================================================

    private record ToolResult(String compact, String error, boolean executed,
                              String actionType, Object actionData) {}

    private ToolResult executeTool(Long storeId, String tool, JsonNode args, UserPrincipal principal) {
        try {
            Long waiterId = principal != null ? principal.getUserId() : null;
            String waiterName = principal != null ? principal.getUsername() : null;
            switch (tool == null ? "" : tool) {
                case "transfer_table" -> {
                    String from = optText(args, "from_table");
                    String to = optText(args, "to_table");
                    if (from == null || to == null) {
                        return err("换桌需要 from_table 与 to_table");
                    }
                    TableTransferRequest req = new TableTransferRequest();
                    req.setStoreId(storeId);
                    req.setFromTableNumber(from);
                    req.setToTableNumber(to);
                    req.setReason("服务员 AI 智能体换桌");
                    req.setWaiterId(waiterId);
                    req.setWaiterName(waiterName);
                    TableTransferVO vo = waiterCopilotService.transferTable(req, principal);
                    return ok(toJson(vo), true, "TABLE_TRANSFER", vo);
                }
                case "rush_order" -> {
                    String table = optText(args, "table");
                    RushOrderRequest req = new RushOrderRequest();
                    req.setStoreId(storeId);
                    if (args.hasNonNull("table_id")) {
                        req.setTableId(args.get("table_id").asLong());
                    } else {
                        req.setTableNumber(table);
                    }
                    req.setReason("服务员 AI 智能体催单");
                    RushOrderVO vo = waiterCopilotService.rushOrder(req, principal);
                    return ok(toJson(vo), true, "RUSH_ORDER", vo);
                }
                case "audit_dish_return" -> {
                    if (!args.hasNonNull("order_id") || !args.hasNonNull("dish_id") || !args.hasNonNull("approved")) {
                        return err("退菜审核需要 order_id、dish_id、approved");
                    }
                    DishReturnAuditRequest req = new DishReturnAuditRequest();
                    req.setStoreId(storeId);
                    req.setOrderId(args.get("order_id").asLong());
                    req.setDishId(args.get("dish_id").asLong());
                    req.setApproved(args.get("approved").asBoolean());
                    req.setQuantity(optInt(args, "quantity", 1, 1, 99));
                    req.setAuditReason(optText(args, "audit_reason"));
                    req.setWaiterId(waiterId);
                    req.setWaiterName(waiterName);
                    DishReturnAuditVO vo = waiterCopilotService.auditDishReturn(req, principal);
                    return ok(toJson(vo), true, "DISH_RETURN_AUDIT", vo);
                }
                case "mark_dish_status" -> {
                    String table = optText(args, "table");
                    String dishName = optText(args, "dish_name");
                    String status = optText(args, "status");
                    if (table == null || dishName == null || status == null) {
                        return err("需要 table、dish_name、status");
                    }
                    var updated = waiterNotificationService.updateDishStatusByTableAndDish(
                            storeId, table, dishName, status, waiterId);
                    return ok(toJson(updated), true, "DISH_STATUS_UPDATE", updated);
                }
                case "query_tables" -> {
                    Integer status = args.hasNonNull("status") ? args.get("status").asInt() : null;
                    LambdaQueryWrapper<StoreTable> qw = new LambdaQueryWrapper<StoreTable>()
                            .eq(StoreTable::getStoreId, storeId)
                            .orderByAsc(StoreTable::getTableNumber);
                    if (status != null) qw.eq(StoreTable::getStatus, status);
                    List<StoreTable> tables = storeTableMapper.selectList(qw);
                    String desc = status == null ? "全部" : (status == 0 ? "空闲" : (status == 1 ? "就餐中" : "待清理"));
                    String reply = tables.isEmpty()
                            ? "当前没有【" + desc + "】状态的桌位。"
                            : "当前共有 " + tables.size() + " 张桌位【" + desc + "】（" +
                                    String.join("、", tables.stream().map(StoreTable::getTableNumber).toList()) + "）。";
                    return ok(reply, false, "FILTER_TABLES", Map.of("tables", tables, "reply", reply));
                }
                case "query_table_detail" -> {
                    StoreTable table = resolveTable(storeId, optText(args, "table"));
                    if (table == null) return err("未找到桌位");
                    String reply = "桌台【" + table.getTableNumber() + "】状态=" + statusText(table.getStatus()) +
                            (table.getCurrentSessionId() != null ? "，会话=" + table.getCurrentSessionId() : "");
                    return ok(reply, false, "TABLE_DETAIL", table);
                }
                case "query_pending_orders" -> {
                    List<WaiterNotificationEvent> pending = notificationEventMapper.selectList(
                            new LambdaQueryWrapper<WaiterNotificationEvent>()
                                    .eq(WaiterNotificationEvent::getStoreId, storeId)
                                    .eq(WaiterNotificationEvent::getEventType, "CUSTOMER_ORDER")
                                    .in(WaiterNotificationEvent::getStatus, List.of("PENDING", "CONFIRMED"))
                                    .orderByDesc(WaiterNotificationEvent::getCreateTime)
                                    .last("LIMIT 10"));
                    int count = pending.size();
                    String reply = count > 0
                            ? "当前全店共有 " + count + " 笔待处理/制作中的顾客点单。"
                            : "当前暂无待出餐或待制作订单。";
                    return ok(reply, false, "LIST_ORDERS", Map.of("count", count, "orders", pending));
                }
                case "query_my_performance" -> {
                    LambdaQueryWrapper<WaiterNotificationEvent> qw = new LambdaQueryWrapper<WaiterNotificationEvent>()
                            .eq(WaiterNotificationEvent::getStoreId, storeId);
                    if (waiterId != null) qw.eq(WaiterNotificationEvent::getWaiterId, waiterId);
                    long total = notificationEventMapper.selectCount(qw);
                    String reply = (waiterName != null ? "【" + waiterName + "】" : "当前服务员")
                            + "今日出餐与服务总计处理 " + total + " 笔。";
                    return ok(reply, false, "PERFORMANCE", Map.of("totalServed", total));
                }
                default -> {
                    return err("未知工具 " + tool);
                }
            }
        } catch (BusinessException be) {
            return err(be.getMessage());
        } catch (Exception e) {
            log.warn("Waiter 工具 {} 执行异常: {}", tool, e.getMessage());
            return err("工具执行异常: " + e.getMessage());
        }
    }

    private StoreTable resolveTable(Long storeId, String raw) {
        if (raw == null || raw.isBlank()) return null;
        String s = raw.replaceAll("[号桌]", "").trim()
                .replace("一", "1").replace("二", "2").replace("两", "2")
                .replace("三", "3").replace("四", "4").replace("五", "5")
                .replace("六", "6").replace("七", "7").replace("八", "8")
                .replace("九", "9").replace("十", "10");
        List<StoreTable> tables = storeTableMapper.selectList(
                new LambdaQueryWrapper<StoreTable>().eq(StoreTable::getStoreId, storeId));
        for (StoreTable t : tables) {
            if (t.getTableNumber().equalsIgnoreCase(s)) return t;
        }
        String paddedA = "A0" + s;
        for (StoreTable t : tables) {
            if (t.getTableNumber().equalsIgnoreCase(paddedA)) return t;
        }
        try {
            Long id = Long.parseLong(s);
            for (StoreTable t : tables) {
                if (t.getId().equals(id)) return t;
            }
        } catch (NumberFormatException ignored) {}
        return null;
    }

    private String statusText(Integer st) {
        if (st == null) return "未知";
        return st == 0 ? "空闲" : (st == 1 ? "就餐中" : "待清理");
    }

    private ToolResult ok(String compact, boolean executed, String actionType, Object actionData) {
        return new ToolResult(compact, null, executed, actionType, actionData);
    }

    private ToolResult err(String message) {
        return new ToolResult(null, message, false, null, null);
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

    private String toJson(Object o) {
        try {
            return om.writeValueAsString(o);
        } catch (Exception e) {
            return "{\"error\":\"序列化失败\"}";
        }
    }

    private String distill(String question, String answer) {
        if (question == null || question.isBlank()) return null;
        String q = question.trim();
        if (q.length() > 120) q = q.substring(0, 120) + "…";
        StringBuilder sb = new StringBuilder("服务员曾发起指令：「" + q + "」");
        if (answer != null && !answer.isBlank()) {
            String a = answer.replaceAll("\\s+", " ").trim();
            if (a.length() > 160) a = a.substring(0, 160) + "…";
            sb.append("，结果要点：").append(a);
        }
        return sb.toString();
    }
}