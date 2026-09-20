package com.example.foodrecommend.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.example.foodrecommend.common.BusinessException;
import com.example.foodrecommend.dto.AbnormalTableClearRequest;
import com.example.foodrecommend.dto.AbnormalTableClearVO;
import com.example.foodrecommend.dto.CustomerOrderItemDTO;
import com.example.foodrecommend.dto.WaiterRecommendationEventDTO;
import com.example.foodrecommend.dto.copilot.*;
import com.example.foodrecommend.engine.WaiterCommandParser;
import com.example.foodrecommend.entity.DiningSession;
import com.example.foodrecommend.entity.RecommendationFeedback;
import com.example.foodrecommend.entity.StoreTable;
import com.example.foodrecommend.entity.WaiterNotificationEvent;
import com.example.foodrecommend.mapper.DiningSessionMapper;
import com.example.foodrecommend.mapper.RecommendationFeedbackMapper;
import com.example.foodrecommend.mapper.StoreTableMapper;
import com.example.foodrecommend.mapper.WaiterNotificationEventMapper;
import com.example.foodrecommend.security.UserPrincipal;
import com.example.foodrecommend.service.DishService;
import com.example.foodrecommend.service.TableService;
import com.example.foodrecommend.service.WaiterCopilotService;
import com.example.foodrecommend.service.WaiterNotificationService;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class WaiterCopilotServiceImpl implements WaiterCopilotService {

    private final WaiterCommandParser commandParser;
    private final TableService tableService;
    private final StoreTableMapper storeTableMapper;
    private final WaiterNotificationEventMapper notificationEventMapper;
    private final WaiterNotificationService waiterNotificationService;
    private final DishService dishService;
    private final RecommendationFeedbackMapper feedbackMapper;
    private final DiningSessionMapper diningSessionMapper;
    private final SimpMessagingTemplate messagingTemplate;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Override
    public WaiterCopilotCommandResponse executeCommand(WaiterCopilotCommandRequest request, UserPrincipal principal) {
        Long storeId = request.getStoreId() != null ? request.getStoreId() : 1L;
        String rawText = request.getCommandText();

        WaiterCommandParser.ParsedCommand parsed = commandParser.parse(storeId, rawText);
        log.info("Waiter Copilot parsed command: rawText='{}', intent={}", rawText, parsed.getIntent());

        switch (parsed.getIntent()) {
            case "DISH_STATUS_UPDATE": {
                String tableNumber = parsed.getTableNumber();
                String dishName = parsed.getDishName();
                String targetStatus = parsed.getTargetDishStatus();
                Long waiterId = principal != null ? principal.getUserId() : null;

                if (tableNumber == null || dishName == null || targetStatus == null) {
                    return WaiterCopilotCommandResponse.builder()
                            .intent("CLARIFICATION_NEEDED")
                            .executed(false)
                            .actionType("NONE")
                            .reply("未能识别完整的桌号或菜品名称，请说明如：'3号桌的小炒肉已上桌' 或 '5号桌退菜红烧肉'。")
                            .suggestions(List.of("3号桌的小炒肉已上桌", "A01的剁椒鱼头已出餐", "5号桌退菜红烧肉"))
                            .build();
                }

                try {
                    com.example.foodrecommend.dto.WaiterOrderDTO updatedOrder = waiterNotificationService.updateDishStatusByTableAndDish(
                            storeId, tableNumber, dishName, targetStatus, waiterId);

                    String statusText;
                    switch (targetStatus) {
                        case "SERVED":
                            statusText = "已上桌";
                            break;
                        case "READY":
                            statusText = "出餐完成/待传菜";
                            break;
                        case "COOKING":
                            statusText = "制作中";
                            break;
                        case "RETURNED":
                            statusText = "已退菜并回补库存";
                            break;
                        default:
                            statusText = targetStatus;
                    }

                    String reply = String.format("已成功将【%s】桌的菜品【%s】状态更新为【%s】！",
                            tableNumber, dishName, statusText);

                    Map<String, Object> actionCard = new HashMap<>();
                    actionCard.put("title", "菜品状态流转卡片");
                    actionCard.put("tableNumber", tableNumber);
                    actionCard.put("dishName", dishName);
                    actionCard.put("targetStatus", targetStatus);
                    actionCard.put("statusText", statusText);
                    actionCard.put("orderId", updatedOrder.getId());
                    actionCard.put("orderStatus", updatedOrder.getStatus());

                    return WaiterCopilotCommandResponse.builder()
                            .intent("DISH_STATUS_UPDATE")
                            .executed(true)
                            .actionType("DISH_STATUS_UPDATE")
                            .actionData(actionCard)
                            .reply(reply)
                            .suggestions(List.of("查看" + tableNumber + "桌状态", "查看所有待出餐订单", "查看所有待清台桌位"))
                            .build();
                } catch (BusinessException be) {
                    return WaiterCopilotCommandResponse.builder()
                            .intent("DISH_STATUS_UPDATE")
                            .executed(false)
                            .actionType("NONE")
                            .reply("操作失败：" + be.getMessage())
                            .suggestions(List.of("查看" + tableNumber + "桌状态", "查看所有待出餐订单"))
                            .build();
                }
            }

            case "FILTER_DIRTY_TABLES": {
                List<StoreTable> dirtyTables = storeTableMapper.selectList(
                        new LambdaQueryWrapper<StoreTable>()
                                .eq(StoreTable::getStoreId, storeId)
                                .eq(StoreTable::getStatus, 2)
                                .orderByAsc(StoreTable::getTableNumber));
                int count = dirtyTables.size();
                String tableNames = dirtyTables.stream().map(StoreTable::getTableNumber).collect(Collectors.joining("、"));
                String reply = count > 0
                        ? String.format("当前共有 %d 张桌位待清理（%s），已在上方全景视图为您高亮标出！", count, tableNames)
                        : "当前没有待清理的桌位，全店餐桌运转正常。";
                return WaiterCopilotCommandResponse.builder()
                        .intent("FILTER_DIRTY_TABLES")
                        .executed(true)
                        .actionType("FILTER_TABLES")
                        .actionData(Map.of("targetStatus", 2, "tables", dirtyTables))
                        .reply(reply)
                        .suggestions(List.of("查看所有就餐中桌位", "催一下3号桌所有未上菜品"))
                        .build();
            }

            case "RUSH_TABLE_ORDERS": {
                if (parsed.getTableId() == null && parsed.getTableNumber() == null) {
                    return WaiterCopilotCommandResponse.builder()
                            .intent("RUSH_TABLE_ORDERS")
                            .executed(false)
                            .actionType("NONE")
                            .reply("未能识别您要催单的具体桌号，请说明如：'催一下3号桌所有未上菜品'。")
                            .suggestions(List.of("催一下3号桌所有未上菜品", "催一下A02桌"))
                            .build();
                }
                RushOrderRequest rushReq = new RushOrderRequest();
                rushReq.setStoreId(storeId);
                rushReq.setTableId(parsed.getTableId());
                rushReq.setTableNumber(parsed.getTableNumber());
                rushReq.setReason("语音/文本快捷催单");

                RushOrderVO rushVO = rushOrder(rushReq, principal);
                return WaiterCopilotCommandResponse.builder()
                        .intent("RUSH_TABLE_ORDERS")
                        .executed(true)
                        .actionType("RUSH_ORDER")
                        .actionData(rushVO)
                        .reply(rushVO.getMessage())
                        .suggestions(List.of("查看" + rushVO.getTableNumber() + "订单详情", "查看所有待清台桌位"))
                        .build();
            }

            case "TABLE_TRANSFER": {
                if (parsed.getFromTableId() == null || parsed.getToTableId() == null) {
                    return WaiterCopilotCommandResponse.builder()
                            .intent("TABLE_TRANSFER")
                            .executed(false)
                            .actionType("NONE")
                            .reply("未能识别完整的换桌桌号，请说明如：'把2号桌换到5号桌'。")
                            .suggestions(List.of("把2号桌换到5号桌", "把A02换到A05"))
                            .build();
                }
                TableTransferRequest transferReq = new TableTransferRequest();
                transferReq.setStoreId(storeId);
                transferReq.setFromTableId(parsed.getFromTableId());
                transferReq.setFromTableNumber(parsed.getFromTableNumber());
                transferReq.setToTableId(parsed.getToTableId());
                transferReq.setToTableNumber(parsed.getToTableNumber());
                transferReq.setReason("服务员语音快捷换桌");
                if (principal != null) {
                    transferReq.setWaiterId(principal.getUserId());
                    transferReq.setWaiterName(principal.getUsername());
                }

                TableTransferVO transferVO = transferTable(transferReq, principal);
                return WaiterCopilotCommandResponse.builder()
                        .intent("TABLE_TRANSFER")
                        .executed(true)
                        .actionType("TABLE_TRANSFER")
                        .actionData(transferVO)
                        .reply(transferVO.getMessage())
                        .suggestions(List.of("查看" + transferVO.getToTableNumber() + "桌状态", "查看所有待清台桌位"))
                        .build();
            }

            case "ABNORMAL_CLEAR": {
                if (parsed.getTableId() == null) {
                    return WaiterCopilotCommandResponse.builder()
                            .intent("ABNORMAL_CLEAR")
                            .executed(false)
                            .actionType("NONE")
                            .reply("未能识别需要异常清台的桌号，请说明如：'审批A02异常清台'。")
                            .suggestions(List.of("审批A02异常清台", "查看所有待清台桌位"))
                            .build();
                }
                AbnormalTableClearRequest clearReq = new AbnormalTableClearRequest();
                clearReq.setReason("服务员语音快捷审批");
                clearReq.setRemark("通过服务员 Copilot 语音指令直接审批清台");
                if (principal != null) {
                    clearReq.setWaiterId(principal.getUserId());
                    clearReq.setWaiterName(principal.getUsername());
                }

                AbnormalTableClearVO abnVO = tableService.abnormalClearTable(parsed.getTableId(), clearReq);
                String reply = String.format("已完成%s桌异常清台审批！产生未结账损失 ¥%.2f，桌台已释放为空闲，记录已归档。",
                        abnVO.getTableNumber(), abnVO.getUnpaidAmount());
                return WaiterCopilotCommandResponse.builder()
                        .intent("ABNORMAL_CLEAR")
                        .executed(true)
                        .actionType("ABNORMAL_CLEAR")
                        .actionData(abnVO)
                        .reply(reply)
                        .suggestions(List.of("查看所有待清台桌位", "查看今日异常清台汇总"))
                        .build();
            }

            case "QUERY_TABLES": {
                int status = parsed.getTargetStatus() != null ? parsed.getTargetStatus() : 0;
                List<StoreTable> matchTables = storeTableMapper.selectList(
                        new LambdaQueryWrapper<StoreTable>()
                                .eq(StoreTable::getStoreId, storeId)
                                .eq(StoreTable::getStatus, status)
                                .orderByAsc(StoreTable::getTableNumber));
                String desc = status == 0 ? "空闲" : (status == 1 ? "就餐中" : "待清理");
                String tableNames = matchTables.stream().map(StoreTable::getTableNumber).collect(Collectors.joining("、"));
                String reply = matchTables.isEmpty()
                        ? String.format("当前门店没有处于【%s】状态的桌位。", desc)
                        : String.format("当前共有 %d 张桌位【%s】（%s）。", matchTables.size(), desc, tableNames);
                return WaiterCopilotCommandResponse.builder()
                        .intent("QUERY_TABLES")
                        .executed(true)
                        .actionType("FILTER_TABLES")
                        .actionData(Map.of("targetStatus", status, "tables", matchTables))
                        .reply(reply)
                        .suggestions(List.of("查看所有待清台桌位", "催一下3号桌所有未上菜品"))
                        .build();
            }

            case "CLEAN_TABLE": {
                if (parsed.getTableId() == null) {
                    return WaiterCopilotCommandResponse.builder()
                            .intent("CLEAN_TABLE")
                            .executed(false)
                            .actionType("NONE")
                            .reply("未能识别需要清台的具体桌号，请说明如：'A01完成清台' 或 '清理3号桌'。")
                            .suggestions(List.of("A01完成清台", "查看所有待清台桌位"))
                            .build();
                }
                tableService.cleanTable(parsed.getTableId());
                String reply = String.format("桌台【%s】已完成清台并释放为空闲状态，可接待下一桌新客！", parsed.getTableNumber());
                return WaiterCopilotCommandResponse.builder()
                        .intent("CLEAN_TABLE")
                        .executed(true)
                        .actionType("CLEAN_TABLE")
                        .actionData(Map.of("tableId", parsed.getTableId(), "tableNumber", parsed.getTableNumber(), "status", 0))
                        .reply(reply)
                        .suggestions(List.of("查看所有空闲桌位", "查看所有待清台桌位"))
                        .build();
            }

            case "QUERY_TABLE_DETAIL": {
                if (parsed.getTableId() == null) {
                    return WaiterCopilotCommandResponse.builder()
                            .intent("QUERY_TABLE_DETAIL")
                            .executed(false)
                            .actionType("NONE")
                            .reply("未能识别您要查询的具体桌号，请说明如：'查看A01状态'。")
                            .suggestions(List.of("查看A01状态", "查看所有就餐中桌位"))
                            .build();
                }
                StoreTable table = storeTableMapper.selectById(parsed.getTableId());
                if (table == null) {
                    return WaiterCopilotCommandResponse.builder()
                            .intent("QUERY_TABLE_DETAIL")
                            .executed(false)
                            .actionType("NONE")
                            .reply("未找到桌位：" + parsed.getTableNumber())
                            .build();
                }
                int st = table.getStatus() != null ? table.getStatus() : 0;
                String stText = st == 0 ? "空闲" : (st == 1 ? "就餐中" : "待清理");
                String reply = String.format("桌台【%s】当前状态为【%s】%s。",
                        table.getTableNumber(), stText,
                        table.getCurrentSessionId() != null ? "（当前就餐会话：" + table.getCurrentSessionId() + "）" : "");

                return WaiterCopilotCommandResponse.builder()
                        .intent("QUERY_TABLE_DETAIL")
                        .executed(true)
                        .actionType("TABLE_DETAIL")
                        .actionData(table)
                        .reply(reply)
                        .suggestions(List.of("催一下" + table.getTableNumber() + "所有未上菜品", "查看所有待清台桌位"))
                        .build();
            }

            case "QUERY_ORDERS": {
                List<WaiterNotificationEvent> pendingOrders = notificationEventMapper.selectList(
                        new LambdaQueryWrapper<WaiterNotificationEvent>()
                                .eq(WaiterNotificationEvent::getStoreId, storeId)
                                .eq(WaiterNotificationEvent::getEventType, "CUSTOMER_ORDER")
                                .in(WaiterNotificationEvent::getStatus, List.of("PENDING", "CONFIRMED"))
                                .orderByDesc(WaiterNotificationEvent::getCreateTime)
                                .last("LIMIT 10"));

                int count = pendingOrders.size();
                String reply = count > 0
                        ? String.format("当前全店共有 %d 笔待处理/制作中的顾客点单，请关注后厨制作进度与出餐状态！", count)
                        : "当前暂无待出餐或待制作订单，后厨出餐运转顺畅。";

                return WaiterCopilotCommandResponse.builder()
                        .intent("QUERY_ORDERS")
                        .executed(true)
                        .actionType("LIST_ORDERS")
                        .actionData(Map.of("count", count, "orders", pendingOrders))
                        .reply(reply)
                        .suggestions(List.of("查看所有待清台桌位", "催一下3号桌所有未上菜品"))
                        .build();
            }

            case "QUERY_PERFORMANCE": {
                Long waiterId = principal != null ? principal.getUserId() : null;
                String waiterName = principal != null ? principal.getUsername() : "当前服务员";

                LambdaQueryWrapper<WaiterNotificationEvent> qw = new LambdaQueryWrapper<WaiterNotificationEvent>()
                        .eq(WaiterNotificationEvent::getStoreId, storeId);
                if (waiterId != null) qw.eq(WaiterNotificationEvent::getWaiterId, waiterId);
                long totalServed = notificationEventMapper.selectCount(qw);

                String reply = String.format("【%s】今日出餐与服务总计处理 %d 笔，请继续保持优质服务！", waiterName, totalServed);
                return WaiterCopilotCommandResponse.builder()
                        .intent("QUERY_PERFORMANCE")
                        .executed(true)
                        .actionType("PERFORMANCE")
                        .actionData(Map.of("waiterName", waiterName, "totalServed", totalServed))
                        .reply(reply)
                        .suggestions(List.of("查看所有待清台桌位", "查看所有就餐中桌位"))
                        .build();
            }

            case "CLARIFICATION_NEEDED": {
                String prompt = parsed.getClarifyPrompt() != null
                        ? parsed.getClarifyPrompt()
                        : "请提供更详细的桌号或指令要求。例如：'把2号桌换到5号桌' 或 '催一下3号桌所有未上菜品'。";
                return WaiterCopilotCommandResponse.builder()
                        .intent("CLARIFICATION_NEEDED")
                        .executed(false)
                        .actionType("NONE")
                        .reply(prompt)
                        .suggestions(List.of("把2号桌换到5号桌", "催一下3号桌所有未上菜品", "查看所有待清台桌位"))
                        .build();
            }

            case "OUT_OF_SCOPE_FALLBACK": {
                return WaiterCopilotCommandResponse.builder()
                        .intent("OUT_OF_SCOPE_FALLBACK")
                        .executed(false)
                        .actionType("NONE")
                        .reply("抱歉，我是服务员专属工作助手。该功能超出服务员端操作权限或属于非餐饮外部业务。服务员助手专注于：餐桌全景监控、加急催单、跨桌换桌、退菜审核及异常清台审批。")
                        .suggestions(List.of("查看所有待清台桌位", "催一下3号桌所有未上菜品", "把2号桌换到5号桌", "审批A02异常清台"))
                        .build();
            }

            default:
                return WaiterCopilotCommandResponse.builder()
                        .intent("UNKNOWN")
                        .executed(false)
                        .actionType("NONE")
                        .reply("我是服务员智能工作助手，未能识别该指令。您可以对我说：\n• '查看所有待清台桌位'\n• '催一下3号桌所有未上菜品'\n• '把2号桌换到5号桌'\n• 'A01完成清台'\n• '审批A02异常清台'")
                        .suggestions(List.of("查看所有待清台桌位", "催一下3号桌所有未上菜品", "把2号桌换到5号桌", "A01完成清台", "审批A02异常清台"))
                        .build();
        }
    }

    @Override
    @Transactional
    public RushOrderVO rushOrder(RushOrderRequest request, UserPrincipal principal) {
        Long storeId = request.getStoreId() != null ? request.getStoreId() : 1L;
        StoreTable table;
        if (request.getTableId() != null) {
            table = storeTableMapper.selectById(request.getTableId());
        } else if (request.getTableNumber() != null) {
            table = commandParser.resolveTable(storeId, request.getTableNumber());
        } else {
            throw new BusinessException("桌位ID与桌号不能同时为空");
        }

        if (table == null) {
            throw new BusinessException("桌位不存在: " + (request.getTableNumber() != null ? request.getTableNumber() : request.getTableId()));
        }

        // 查询该桌未上菜的活动订单 (PENDING 或 CONFIRMED)
        LambdaQueryWrapper<WaiterNotificationEvent> query = new LambdaQueryWrapper<WaiterNotificationEvent>()
                .eq(WaiterNotificationEvent::getStoreId, storeId)
                .eq(WaiterNotificationEvent::getEventType, "CUSTOMER_ORDER")
                .in(WaiterNotificationEvent::getStatus, List.of("PENDING", "CONFIRMED"));

        if (table.getCurrentSessionId() != null && !table.getCurrentSessionId().isEmpty()) {
            query.eq(WaiterNotificationEvent::getSessionId, table.getCurrentSessionId());
        }

        if (request.getOrderId() != null) {
            query.eq(WaiterNotificationEvent::getId, request.getOrderId());
        }

        List<WaiterNotificationEvent> activeOrders = notificationEventMapper.selectList(query);
        if (activeOrders.isEmpty()) {
            // 兜底匹配 tableId
            List<WaiterNotificationEvent> allActive = notificationEventMapper.selectList(
                    new LambdaQueryWrapper<WaiterNotificationEvent>()
                            .eq(WaiterNotificationEvent::getStoreId, storeId)
                            .eq(WaiterNotificationEvent::getEventType, "CUSTOMER_ORDER")
                            .in(WaiterNotificationEvent::getStatus, List.of("PENDING", "CONFIRMED")));
            for (WaiterNotificationEvent ev : allActive) {
                if (ev.getPayloadJson() != null && ev.getPayloadJson().contains("\"tableId\":" + table.getId())) {
                    activeOrders.add(ev);
                }
            }
        }

        if (activeOrders.isEmpty()) {
            throw new BusinessException("桌台【" + table.getTableNumber() + "】暂无待备菜或制作中的订单，无需催单！");
        }

        List<Long> orderIds = new ArrayList<>();
        for (WaiterNotificationEvent ev : activeOrders) {
            orderIds.add(ev.getId());
        }

        // WebSocket 广播 DISH_RUSH
        WaiterRealtimeEventDTO rushEvent = WaiterRealtimeEventDTO.builder()
                .type("DISH_RUSH")
                .storeId(storeId)
                .tableId(table.getId())
                .tableNumber(table.getTableNumber())
                .sessionId(table.getCurrentSessionId())
                .orderIds(orderIds)
                .rushCount(1)
                .timestamp(LocalDateTime.now().toString())
                .message("🔥 " + table.getTableNumber() + " 桌发起了菜品催单！共 " + orderIds.size() + " 笔未上菜品，请后厨加急制作")
                .build();

        try {
            messagingTemplate.convertAndSend("/topic/store/" + storeId + "/waiters", rushEvent);
        } catch (Exception e) {
            log.warn("Failed to broadcast DISH_RUSH event: {}", e.getMessage());
        }

        return RushOrderVO.builder()
                .storeId(storeId)
                .tableId(table.getId())
                .tableNumber(table.getTableNumber())
                .sessionId(table.getCurrentSessionId())
                .rushedOrderCount(orderIds.size())
                .orderIds(orderIds)
                .rushCount(1)
                .rushedTime(LocalDateTime.now().toString())
                .message("已为" + table.getTableNumber() + "桌催单！共催促 " + orderIds.size() + " 笔未上菜品，已向后厨广播加急。")
                .build();
    }

    @Override
    @Transactional
    public DishReturnAuditVO auditDishReturn(DishReturnAuditRequest request, UserPrincipal principal) {
        Long storeId = request.getStoreId() != null ? request.getStoreId() : 1L;
        Long orderId = request.getOrderId();
        Long dishId = request.getDishId();
        int returnQty = request.getQuantity() != null ? Math.max(1, request.getQuantity()) : 1;

        WaiterNotificationEvent event = notificationEventMapper.selectById(orderId);
        if (event == null) {
            throw new BusinessException("点单记录不存在: " + orderId);
        }

        if ("CANCELLED".equalsIgnoreCase(event.getStatus())) {
            throw new BusinessException("该订单已取消，无法重复审核退菜");
        }
        if ("COMPLETED".equalsIgnoreCase(event.getStatus())) {
            throw new BusinessException("该订单已结账离店，无法办理退菜");
        }

        WaiterRecommendationEventDTO payload;
        try {
            payload = objectMapper.readValue(event.getPayloadJson(), WaiterRecommendationEventDTO.class);
        } catch (Exception e) {
            throw new BusinessException("订单明细解析失败: " + e.getMessage());
        }

        List<CustomerOrderItemDTO> items = payload.getItems();
        if (items == null || items.isEmpty()) {
            throw new BusinessException("订单明细为空，无法退菜");
        }

        CustomerOrderItemDTO targetItem = null;
        for (CustomerOrderItemDTO it : items) {
            if (it.getDishId() != null && it.getDishId().equals(dishId)) {
                targetItem = it;
                break;
            }
        }

        if (targetItem == null) {
            throw new BusinessException("订单中未找到菜品ID为 " + dishId + " 的菜品");
        }

        String dishName = targetItem.getName() != null ? targetItem.getName() : "菜品" + dishId;
        BigDecimal unitPrice = targetItem.getPrice() != null ? targetItem.getPrice() : BigDecimal.ZERO;
        BigDecimal refundAmount = unitPrice.multiply(BigDecimal.valueOf(returnQty));

        Long waiterId = request.getWaiterId() != null ? request.getWaiterId()
                : (principal != null ? principal.getUserId() : null);
        String waiterName = request.getWaiterName() != null ? request.getWaiterName()
                : (principal != null ? principal.getUsername() : "值班服务员");

        if (Boolean.TRUE.equals(request.getApproved())) {
            // 审核同意退菜
            if (returnQty >= targetItem.getQuantity()) {
                items.remove(targetItem);
            } else {
                targetItem.setQuantity(targetItem.getQuantity() - returnQty);
            }

            // 1. 回补库存
            dishService.restoreStock(dishId, returnQty);
            log.info("退菜审核通过，回补菜品 {} 库存 {} 份", dishName, returnQty);

            // 2. 重新计算总数量与总金额
            int newTotalQty = items.stream().mapToInt(i -> i.getQuantity() != null ? i.getQuantity() : 0).sum();
            BigDecimal newTotalAmount = items.stream()
                    .map(i -> (i.getPrice() != null ? i.getPrice() : BigDecimal.ZERO)
                            .multiply(BigDecimal.valueOf(i.getQuantity() != null ? i.getQuantity() : 1)))
                    .reduce(BigDecimal.ZERO, BigDecimal::add);

            payload.setItems(items);
            payload.setTotalQuantity(newTotalQty);
            payload.setTotalAmount(newTotalAmount);

            // 若全部菜品已退，整单流转为 CANCELLED
            if (items.isEmpty() || newTotalQty == 0) {
                event.setStatus("CANCELLED");
                payload.setStatus("CANCELLED");
            }

            try {
                event.setPayloadJson(objectMapper.writeValueAsString(payload));
                notificationEventMapper.updateById(event);
            } catch (Exception e) {
                throw new BusinessException("更新订单明细失败: " + e.getMessage());
            }

            // 同步反馈表状态
            if (payload.getRecordId() != null) {
                try {
                    LambdaUpdateWrapper<RecommendationFeedback> fbWrapper = new LambdaUpdateWrapper<>();
                    fbWrapper.eq(RecommendationFeedback::getRecordId, payload.getRecordId());
                    fbWrapper.eq(RecommendationFeedback::getAdoptedDishId, dishId);
                    fbWrapper.set(RecommendationFeedback::getStatus, "CANCELLED");
                    feedbackMapper.update(null, fbWrapper);
                } catch (Exception ignored) {}
            }

            // 广播 DISH_RETURN_AUDIT_RESULT
            WaiterRealtimeEventDTO auditResult = WaiterRealtimeEventDTO.builder()
                    .type("DISH_RETURN_AUDIT_RESULT")
                    .storeId(storeId)
                    .requestId(request.getRequestId())
                    .orderId(orderId)
                    .dishId(dishId)
                    .dishName(dishName)
                    .quantity(returnQty)
                    .refundAmount(refundAmount)
                    .approved(true)
                    .auditReason(request.getAuditReason() != null ? request.getAuditReason() : "后厨未制作，同意退菜")
                    .status(event.getStatus())
                    .waiterId(waiterId)
                    .waiterName(waiterName)
                    .timestamp(LocalDateTime.now().toString())
                    .message(String.format("菜品【%s × %d】退菜申请已批准，库存已回补，账单已扣减 ¥%.2f", dishName, returnQty, refundAmount))
                    .build();

            try {
                messagingTemplate.convertAndSend("/topic/store/" + storeId + "/waiters", auditResult);
            } catch (Exception e) {
                log.warn("Failed to broadcast DISH_RETURN_AUDIT_RESULT: {}", e.getMessage());
            }

            return DishReturnAuditVO.builder()
                    .requestId(request.getRequestId())
                    .orderId(orderId)
                    .dishId(dishId)
                    .dishName(dishName)
                    .quantity(returnQty)
                    .approved(true)
                    .refundAmount(refundAmount)
                    .auditReason(request.getAuditReason() != null ? request.getAuditReason() : "后厨未制作，同意退菜")
                    .newOrderStatus(event.getStatus())
                    .auditTime(LocalDateTime.now().toString())
                    .message(String.format("退菜成功！已退【%s × %d】，回补库存并冲减金额 ¥%.2f", dishName, returnQty, refundAmount))
                    .build();

        } else {
            // 审核拒绝退菜
            String reason = request.getAuditReason() != null ? request.getAuditReason() : "后厨已出餐制作，无法退菜";
            log.info("退菜审核被拒绝: orderId={}, dishId={}, reason={}", orderId, dishId, reason);

            WaiterRealtimeEventDTO auditResult = WaiterRealtimeEventDTO.builder()
                    .type("DISH_RETURN_AUDIT_RESULT")
                    .storeId(storeId)
                    .requestId(request.getRequestId())
                    .orderId(orderId)
                    .dishId(dishId)
                    .dishName(dishName)
                    .quantity(returnQty)
                    .refundAmount(BigDecimal.ZERO)
                    .approved(false)
                    .auditReason(reason)
                    .status(event.getStatus())
                    .waiterId(waiterId)
                    .waiterName(waiterName)
                    .timestamp(LocalDateTime.now().toString())
                    .message(String.format("菜品【%s】退菜申请已被拒绝：%s", dishName, reason))
                    .build();

            try {
                messagingTemplate.convertAndSend("/topic/store/" + storeId + "/waiters", auditResult);
            } catch (Exception e) {
                log.warn("Failed to broadcast DISH_RETURN_AUDIT_RESULT: {}", e.getMessage());
            }

            return DishReturnAuditVO.builder()
                    .requestId(request.getRequestId())
                    .orderId(orderId)
                    .dishId(dishId)
                    .dishName(dishName)
                    .quantity(returnQty)
                    .approved(false)
                    .refundAmount(BigDecimal.ZERO)
                    .auditReason(reason)
                    .newOrderStatus(event.getStatus())
                    .auditTime(LocalDateTime.now().toString())
                    .message("退菜申请已拒绝：" + reason)
                    .build();
        }
    }

    @Override
    @Transactional
    public TableTransferVO transferTable(TableTransferRequest request, UserPrincipal principal) {
        Long storeId = request.getStoreId() != null ? request.getStoreId() : 1L;

        // 1. 查找源桌位
        StoreTable fromTable = null;
        if (request.getFromTableId() != null) {
            fromTable = storeTableMapper.selectById(request.getFromTableId());
        } else if (request.getFromTableNumber() != null) {
            fromTable = storeTableMapper.selectOne(new LambdaQueryWrapper<StoreTable>()
                    .eq(StoreTable::getStoreId, storeId)
                    .eq(StoreTable::getTableNumber, request.getFromTableNumber().trim()));
        }
        if (fromTable == null) {
            throw new BusinessException("源桌位不存在: " + (request.getFromTableNumber() != null ? request.getFromTableNumber() : request.getFromTableId()));
        }

        // 2. 校验源桌位状态：必须为 OCCUPIED (1) 且有 active 就餐会话
        if (fromTable.getStatus() == null || fromTable.getStatus() != 1) {
            String st = (fromTable.getStatus() != null && fromTable.getStatus() == 0) ? "空闲" : "待清理";
            throw new BusinessException(String.format("源桌位【%s】当前处于%s状态，无就餐顾客，无法换桌", fromTable.getTableNumber(), st));
        }
        String sessionId = fromTable.getCurrentSessionId();
        if (sessionId == null || sessionId.trim().isEmpty()) {
            throw new BusinessException("源桌位【" + fromTable.getTableNumber() + "】无有效就餐会话，无法换桌");
        }

        // 3. 查找目标桌位
        StoreTable toTable = null;
        if (request.getToTableId() != null) {
            toTable = storeTableMapper.selectById(request.getToTableId());
        } else if (request.getToTableNumber() != null) {
            toTable = storeTableMapper.selectOne(new LambdaQueryWrapper<StoreTable>()
                    .eq(StoreTable::getStoreId, storeId)
                    .eq(StoreTable::getTableNumber, request.getToTableNumber().trim()));
        }
        if (toTable == null) {
            throw new BusinessException("目标桌位不存在: " + (request.getToTableNumber() != null ? request.getToTableNumber() : request.getToTableId()));
        }

        // 4. 校验目标桌位：不能同桌，且必须为空闲 IDLE (0)
        if (fromTable.getId().equals(toTable.getId())) {
            throw new BusinessException("目标桌位不能与源桌位相同");
        }
        if (toTable.getStatus() != null && toTable.getStatus() != 0) {
            String st = toTable.getStatus() == 1 ? "就餐中" : "待清理";
            throw new BusinessException(String.format("目标桌位【%s】当前处于%s状态，不可换入！请选择空闲桌位", toTable.getTableNumber(), st));
        }

        // 5. 执行原子状态流转
        // 目标桌位绑定会话，状态翻转为 1 (就餐中)
        toTable.setStatus(1);
        toTable.setCurrentSessionId(sessionId);
        storeTableMapper.updateById(toTable);

        // 源桌位解绑会话，状态翻转为 0 (空闲)
        fromTable.setStatus(0);
        fromTable.setCurrentSessionId(null);
        storeTableMapper.updateById(fromTable);

        // 6. 更新就餐会话表关联的 table_id
        diningSessionMapper.update(null, new UpdateWrapper<DiningSession>()
                .eq("id", sessionId)
                .set("table_id", toTable.getId()));

        // 7. 同步更新 waiter_notification_event 中该会话活跃订单的 tableId 和 tableNumber
        int activeOrderCount = 0;
        List<WaiterNotificationEvent> sessionOrders = notificationEventMapper.selectList(
                new LambdaQueryWrapper<WaiterNotificationEvent>()
                        .eq(WaiterNotificationEvent::getSessionId, sessionId)
                        .in(WaiterNotificationEvent::getStatus, List.of("PENDING", "CONFIRMED", "SERVED")));
        for (WaiterNotificationEvent ev : sessionOrders) {
            activeOrderCount++;
            try {
                WaiterRecommendationEventDTO dto = objectMapper.readValue(ev.getPayloadJson(), WaiterRecommendationEventDTO.class);
                dto.setTableId(toTable.getId());
                dto.setTableNumber(toTable.getTableNumber());
                ev.setPayloadJson(objectMapper.writeValueAsString(dto));
                notificationEventMapper.updateById(ev);
            } catch (Exception e) {
                log.warn("换桌更新点单载荷桌号异常: {}", e.getMessage());
            }
        }

        log.info("换桌成功: 源桌【{}】 -> 目标桌【{}】, 会话={}, 迁移订单数={}",
                fromTable.getTableNumber(), toTable.getTableNumber(), sessionId, activeOrderCount);

        // 8. 实时广播 TABLE_TRANSFER 事件到 STOMP /topic/store/{storeId}/waiters
        WaiterRealtimeEventDTO transferNotice = WaiterRealtimeEventDTO.builder()
                .type("TABLE_TRANSFER")
                .storeId(storeId)
                .fromTableId(fromTable.getId())
                .fromTableNumber(fromTable.getTableNumber())
                .toTableId(toTable.getId())
                .toTableNumber(toTable.getTableNumber())
                .sessionId(sessionId)
                .timestamp(LocalDateTime.now().toString())
                .message(String.format("换桌通知：%s桌顾客已换至%s桌，就餐会话与%d笔未完结订单已同步迁移",
                        fromTable.getTableNumber(), toTable.getTableNumber(), activeOrderCount))
                .build();

        try {
            messagingTemplate.convertAndSend("/topic/store/" + storeId + "/waiters", transferNotice);
        } catch (Exception e) {
            log.warn("Failed to broadcast TABLE_TRANSFER event: {}", e.getMessage());
        }

        return TableTransferVO.builder()
                .storeId(storeId)
                .fromTableId(fromTable.getId())
                .fromTableNumber(fromTable.getTableNumber())
                .toTableId(toTable.getId())
                .toTableNumber(toTable.getTableNumber())
                .sessionId(sessionId)
                .activeOrderCount(activeOrderCount)
                .transferTime(LocalDateTime.now().toString())
                .message(String.format("换桌成功！已将%s桌顾客迁移至%s桌，就餐会话与未出餐品已同步绑定。",
                        fromTable.getTableNumber(), toTable.getTableNumber()))
                .build();
    }
}
