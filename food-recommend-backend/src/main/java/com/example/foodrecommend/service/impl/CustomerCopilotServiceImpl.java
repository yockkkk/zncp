package com.example.foodrecommend.service.impl;

import com.example.foodrecommend.common.BusinessException;
import com.example.foodrecommend.dto.CustomerOrderItemDTO;
import com.example.foodrecommend.dto.WaiterOrderDTO;
import com.example.foodrecommend.dto.WaiterRecommendationEventDTO;
import com.example.foodrecommend.dto.copilot.*;
import com.example.foodrecommend.engine.AgentB1CustomerCopilotEngine;
import com.example.foodrecommend.entity.DiningSession;
import com.example.foodrecommend.entity.Dish;
import com.example.foodrecommend.entity.StoreTable;
import com.example.foodrecommend.entity.WaiterNotificationEvent;
import com.example.foodrecommend.entity.DiningSessionMember;
import com.example.foodrecommend.mapper.DiningSessionMemberMapper;
import com.example.foodrecommend.mapper.DiningSessionMapper;
import com.example.foodrecommend.mapper.StoreTableMapper;
import com.example.foodrecommend.mapper.WaiterNotificationEventMapper;
import com.example.foodrecommend.service.CustomerCopilotService;
import com.example.foodrecommend.service.DishService;
import com.example.foodrecommend.service.WaiterNotificationService;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class CustomerCopilotServiceImpl implements CustomerCopilotService {

    private final AgentB1CustomerCopilotEngine copilotEngine;
    private final DishService dishService;
    private final WaiterNotificationService waiterNotificationService;
    private final DiningSessionMapper diningSessionMapper;
    private final DiningSessionMemberMapper diningSessionMemberMapper;
    private final StoreTableMapper storeTableMapper;
    private final WaiterNotificationEventMapper notificationEventMapper;
    private final SimpMessagingTemplate messagingTemplate;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Override
    public CustomerCopilotChatResponse chat(CustomerCopilotChatRequest request) {
        if (request == null || request.getMessage() == null || request.getMessage().trim().isEmpty()) {
            throw new BusinessException("消息内容不能为空");
        }

        // 校验或补全就餐会话与成员身份隔离
        if (request.getSessionId() != null && !request.getSessionId().trim().isEmpty()) {
            if (request.getOpenid() != null && !request.getOpenid().trim().isEmpty()) {
                assertSessionMember(request.getSessionId(), request.getOpenid().trim());
            }
            DiningSession session = diningSessionMapper.selectById(request.getSessionId());
            if (session != null) {
                if (request.getStoreId() == null) request.setStoreId(session.getStoreId());
                if (request.getTableId() == null) request.setTableId(session.getTableId());
                if (request.getTableNumber() == null && session.getTableId() != null) {
                    StoreTable table = storeTableMapper.selectById(session.getTableId());
                    if (table != null) request.setTableNumber(table.getTableNumber());
                }
            }
        }

        // 获取全店可点菜品清单
        List<Dish> availableDishes = dishService.listAvailable();

        // 获取当前桌位已提交后厨的活跃订单
        List<WaiterOrderDTO> activeOrders = null;
        if (request.getSessionId() != null && !request.getSessionId().trim().isEmpty()) {
            activeOrders = waiterNotificationService.listOrdersBySessionId(request.getSessionId());
        }

        // 执行意图识别、两阶段行动卡片与后厨拦截防卫
        CustomerCopilotChatResponse response = copilotEngine.analyze(request, availableDishes, activeOrders);

        // 若识别为店内服务需求并生成了 ServiceCardDTO，则持久化 WAITER_CALL 事件并实时广播服务员端
        if (response != null && response.getServiceCard() != null) {
            persistAndBroadcastServiceCall(request, response.getServiceCard());
        }

        // 废除催单机制：消除 DISH_RUSH STOMP 广播，统一返回亲切安抚文案维护后厨生产秩序
        if (isRushDishIntent(request.getMessage(), response)) {
            if (response != null) {
                response.setReply("后厨师傅正在按制作顺序精心烹饪中，美味值得稍候片刻，菜品一出锅会第一时间为您送达上桌~");
            }
            log.info("[CustomerCopilot] Rush intent detected for table={}, suppressed DISH_RUSH broadcast per rush abolition policy",
                    request.getTableNumber());
        }

        return response;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public DishReturnRequestVO submitDishReturnRequest(CustomerDishReturnRequest request) {
        if (request == null || request.getOrderId() == null || request.getDishId() == null) {
            throw new BusinessException("退菜参数不完整");
        }

        // 1. 校验点单记录
        WaiterNotificationEvent orderEvent = notificationEventMapper.selectById(request.getOrderId());
        if (orderEvent == null) {
            throw new BusinessException("目标订单记录不存在: #" + request.getOrderId());
        }

        String orderStatus = orderEvent.getStatus() != null ? orderEvent.getStatus().toUpperCase() : "PENDING";
        if ("COMPLETED".equals(orderStatus)) {
            throw new BusinessException("该订单已结账完成，如需退款请联系服务台人工处理");
        }
        if ("CANCELLED".equals(orderStatus)) {
            throw new BusinessException("该订单已取消，无需重复申请退菜");
        }

        // 2. 校验菜品在订单中是否存在
        WaiterRecommendationEventDTO orderPayload = null;
        try {
            orderPayload = objectMapper.readValue(orderEvent.getPayloadJson(), WaiterRecommendationEventDTO.class);
        } catch (Exception e) {
            log.warn("无法解析原订单 payload id={}: {}", orderEvent.getId(), e.getMessage());
        }

        boolean dishFound = false;
        BigDecimal unitPrice = BigDecimal.ZERO;
        String dishName = request.getDishName();

        if (orderPayload != null && orderPayload.getItems() != null) {
            for (CustomerOrderItemDTO item : orderPayload.getItems()) {
                if (request.getDishId().equals(item.getDishId())) {
                    dishFound = true;
                    unitPrice = item.getPrice() != null ? item.getPrice() : BigDecimal.ZERO;
                    if (dishName == null || dishName.trim().isEmpty()) {
                        dishName = item.getName();
                    }
                    if (request.getQuantity() > item.getQuantity()) {
                        throw new BusinessException("申请退菜份数超过下单份数（下单 " + item.getQuantity() + " 份）");
                    }
                    break;
                }
            }
        }

        if (!dishFound) {
            Dish dish = dishService.getById(request.getDishId());
            if (dish != null) {
                dishName = dish.getName();
                unitPrice = dish.getPrice();
            }
        }

        BigDecimal refundAmount = unitPrice.multiply(BigDecimal.valueOf(request.getQuantity()));
        String requestId = "RET_" + System.currentTimeMillis() + "_" + request.getDishId();

        // 3. 构造并持久化退菜申请通知事件入 outbox
        WaiterNotificationEvent returnEvent = new WaiterNotificationEvent();
        returnEvent.setStoreId(request.getStoreId());
        returnEvent.setEventType("DISH_RETURN_REQUEST");
        returnEvent.setStatus("PENDING");
        returnEvent.setSessionId(request.getSessionId());

        WaiterRecommendationEventDTO eventDTO = new WaiterRecommendationEventDTO();
        eventDTO.setType("DISH_RETURN_REQUEST");
        eventDTO.setStoreId(request.getStoreId());
        eventDTO.setTableId(request.getTableId());
        eventDTO.setTableNumber(request.getTableNumber());
        eventDTO.setSessionId(request.getSessionId());
        eventDTO.setOrderId(request.getOrderId());
        eventDTO.setStatus("PENDING");
        eventDTO.setTotalQuantity(request.getQuantity());
        eventDTO.setTotalAmount(refundAmount);
        eventDTO.setCreateTime(LocalDateTime.now().toString());

        CustomerOrderItemDTO retItem = new CustomerOrderItemDTO();
        retItem.setDishId(request.getDishId());
        retItem.setName(dishName);
        retItem.setPrice(unitPrice);
        retItem.setQuantity(request.getQuantity());
        eventDTO.setItems(List.of(retItem));

        try {
            returnEvent.setPayloadJson(objectMapper.writeValueAsString(eventDTO));
        } catch (Exception e) {
            throw new BusinessException("退菜事件序列化失败");
        }

        notificationEventMapper.insert(returnEvent);

        // 4. WebSocket 广播至服务员端工作台
        try {
            messagingTemplate.convertAndSend("/topic/store/" + request.getStoreId() + "/waiters", eventDTO);
            log.info("[CustomerCopilot] Broadcasted DISH_RETURN_REQUEST to store={}: table={}, dish={}",
                    request.getStoreId(), request.getTableNumber(), dishName);
        } catch (Exception e) {
            log.warn("[CustomerCopilot] Direct broadcast failed, outbox poller will dispatch: {}", e.getMessage());
        }

        return DishReturnRequestVO.builder()
                .requestId(requestId)
                .orderId(request.getOrderId())
                .dishId(request.getDishId())
                .dishName(dishName)
                .quantity(request.getQuantity())
                .refundAmount(refundAmount)
                .status("PENDING_APPROVAL")
                .message("退菜申请已送达服务员端工作台，服务员正为您处理并核对后厨制作进度，请稍候~")
                .createTime(LocalDateTime.now().toString())
                .build();
    }

    /**
     * 持久化 WAITER_CALL 事件到 waiter_notification_event 表，并向服务员端广播 WebSocket 实时消息
     */
    private void persistAndBroadcastServiceCall(CustomerCopilotChatRequest request, ServiceCardDTO serviceCard) {
        try {
            Long storeId = request.getStoreId() != null ? request.getStoreId() : 1L;
            String tableNumber = serviceCard.getTableNumber() != null ? serviceCard.getTableNumber()
                    : (request.getTableNumber() != null ? request.getTableNumber() : "当前桌");

            WaiterNotificationEvent event = new WaiterNotificationEvent();
            event.setStoreId(storeId);
            event.setEventType("WAITER_CALL");
            event.setStatus("PENDING");
            event.setSessionId(request.getSessionId());

            WaiterRecommendationEventDTO eventDTO = new WaiterRecommendationEventDTO();
            eventDTO.setType("WAITER_CALL");
            eventDTO.setStoreId(storeId);
            eventDTO.setTableId(request.getTableId());
            eventDTO.setTableNumber(tableNumber);
            eventDTO.setSessionId(request.getSessionId());
            eventDTO.setStatus("PENDING");
            eventDTO.setServiceType(serviceCard.getServiceType());
            eventDTO.setServiceIcon(serviceCard.getIcon());
            eventDTO.setSelfServiceTip(serviceCard.getSelfServiceTip());
            eventDTO.setMessage("【" + tableNumber + "】顾客需要" + serviceCard.getServiceType());
            eventDTO.setCreateTime(LocalDateTime.now().toString());

            // 1. 初始持久化
            event.setPayloadJson(objectMapper.writeValueAsString(eventDTO));
            notificationEventMapper.insert(event);

            // 2. 回填自增 ID 到卡片与 payload_json
            serviceCard.setEventId(event.getId());
            eventDTO.setOrderId(event.getId());
            event.setPayloadJson(objectMapper.writeValueAsString(eventDTO));
            notificationEventMapper.updateById(event);

            // 3. 实时广播至服务员端工作台
            try {
                messagingTemplate.convertAndSend("/topic/store/" + storeId + "/waiters", eventDTO);
                log.info("[CustomerCopilot] Broadcasted WAITER_CALL event #{} to /topic/store/{}/waiters: table={}, service={}",
                        event.getId(), storeId, tableNumber, serviceCard.getServiceType());
            } catch (Exception wsEx) {
                log.warn("[CustomerCopilot] Direct WebSocket broadcast failed, outbox will dispatch: {}", wsEx.getMessage());
            }
        } catch (Exception e) {
            log.error("[CustomerCopilot] Failed to persist WAITER_CALL event: {}", e.getMessage(), e);
        }
    }

    /**
     * 取消店内服务呼叫：更新状态为 CANCELLED 并向服务员端广播取消通知
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> cancelServiceCall(Map<String, Object> params) {
        if (params == null) {
            throw new BusinessException("参数不能为空");
        }

        Object eventIdObj = params.get("eventId");
        String sessionId = params.get("sessionId") != null ? String.valueOf(params.get("sessionId")) : null;
        Long storeId = null;
        if (params.get("storeId") != null) {
            try {
                storeId = Long.parseLong(String.valueOf(params.get("storeId")));
            } catch (Exception ignored) {}
        }
        String tableNumber = params.get("tableNumber") != null ? String.valueOf(params.get("tableNumber")) : null;

        Long eventId = null;
        if (eventIdObj != null) {
            String raw = String.valueOf(eventIdObj).trim().replaceAll("^(evt_call_|evt_)", "");
            try {
                eventId = Long.parseLong(raw);
            } catch (NumberFormatException ignored) {}
        }

        WaiterNotificationEvent event = null;
        if (eventId != null) {
            event = notificationEventMapper.selectById(eventId);
        }

        // 若根据 ID 未找到，且提供了 sessionId，尝试查询该会话下最新的 PENDING WAITER_CALL 事件
        if (event == null && sessionId != null && !sessionId.trim().isEmpty()) {
            event = notificationEventMapper.selectOne(
                    new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<WaiterNotificationEvent>()
                            .eq(WaiterNotificationEvent::getSessionId, sessionId)
                            .eq(WaiterNotificationEvent::getEventType, "WAITER_CALL")
                            .eq(WaiterNotificationEvent::getStatus, "PENDING")
                            .orderByDesc(WaiterNotificationEvent::getId)
                            .last("LIMIT 1")
            );
        }

        if (event == null) {
            log.warn("[CustomerCopilot] Service call event not found for eventId={}, sessionId={}. Returning idempotent cancel.", eventIdObj, sessionId);
            Map<String, Object> result = new HashMap<>();
            result.put("eventId", eventIdObj != null ? String.valueOf(eventIdObj) : "0");
            result.put("status", "CANCELLED");
            result.put("message", "服务呼叫已取消");
            result.put("cancelTime", LocalDateTime.now().toString());
            return result;
        }

        if (storeId == null) {
            storeId = event.getStoreId() != null ? event.getStoreId() : 1L;
        }

        // 更新数据库状态为 CANCELLED
        event.setStatus("CANCELLED");
        try {
            if (event.getPayloadJson() != null) {
                WaiterRecommendationEventDTO dto = objectMapper.readValue(event.getPayloadJson(), WaiterRecommendationEventDTO.class);
                dto.setStatus("CANCELLED");
                event.setPayloadJson(objectMapper.writeValueAsString(dto));
                if (tableNumber == null) {
                    tableNumber = dto.getTableNumber();
                }
            }
        } catch (Exception e) {
            log.warn("[CustomerCopilot] Failed to update payloadJson status to CANCELLED: {}", e.getMessage());
        }
        notificationEventMapper.updateById(event);

        // 广播取消事件 WAITER_CALL_CANCEL 给服务员端
        try {
            WaiterRecommendationEventDTO cancelNotice = new WaiterRecommendationEventDTO();
            cancelNotice.setType("WAITER_CALL_CANCEL");
            cancelNotice.setOrderId(event.getId());
            cancelNotice.setStoreId(storeId);
            cancelNotice.setSessionId(event.getSessionId());
            cancelNotice.setStatus("CANCELLED");
            cancelNotice.setTableNumber(tableNumber != null ? tableNumber : "当前桌");
            cancelNotice.setMessage("【" + (tableNumber != null ? tableNumber : "餐桌") + "】顾客已取消服务呼叫");
            cancelNotice.setCreateTime(LocalDateTime.now().toString());

            messagingTemplate.convertAndSend("/topic/store/" + storeId + "/waiters", cancelNotice);
            log.info("[CustomerCopilot] Broadcasted WAITER_CALL_CANCEL for event #{} to /topic/store/{}/waiters",
                    event.getId(), storeId);
        } catch (Exception wsEx) {
            log.warn("[CustomerCopilot] Broadcast WAITER_CALL_CANCEL failed: {}", wsEx.getMessage());
        }

        Map<String, Object> result = new HashMap<>();
        result.put("eventId", String.valueOf(event.getId()));
        result.put("status", "CANCELLED");
        result.put("message", "服务呼叫已取消");
        result.put("cancelTime", LocalDateTime.now().toString());
        return result;
    }

    private void assertSessionMember(String sessionId, String openid) {
        if (diningSessionMemberMapper != null) {
            Long count = diningSessionMemberMapper.selectCount(
                    new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<DiningSessionMember>()
                            .eq(DiningSessionMember::getSessionId, sessionId)
                            .eq(DiningSessionMember::getOpenid, openid));
            if (count == null || count <= 0) {
                throw new BusinessException("openid is not a member of this session");
            }
        }
    }

    private boolean isRushDishIntent(String message, CustomerCopilotChatResponse response) {
        if (message == null) return false;
        String m = message.trim();
        boolean keywordMatch = m.contains("催单") || m.contains("催一下") || m.contains("催菜")
                || m.contains("快点上菜") || m.contains("加急") || m.contains("太慢")
                || m.contains("还没上") || m.equalsIgnoreCase("RUSH_DISH");
        boolean responseMatch = response != null && response.getReply() != null
                && response.getReply().contains("加急催促出餐");
        return keywordMatch || responseMatch;
    }

    private void broadcastDishRush(CustomerCopilotChatRequest request, List<WaiterOrderDTO> activeOrders) {
        try {
            Long storeId = request.getStoreId() != null ? request.getStoreId() : 1L;
            String tableNumber = request.getTableNumber() != null ? request.getTableNumber() : "当前桌";
            Long orderId = null;
            List<Long> orderIds = new java.util.ArrayList<>();
            if (activeOrders != null) {
                for (WaiterOrderDTO o : activeOrders) {
                    if (o.getId() != null) {
                        orderIds.add(o.getId());
                    }
                }
                if (!orderIds.isEmpty()) {
                    orderId = orderIds.get(0);
                }
            }

            String timestamp = LocalDateTime.now().toString();
            WaiterRealtimeEventDTO rushEvent = WaiterRealtimeEventDTO.builder()
                    .type("DISH_RUSH")
                    .storeId(storeId)
                    .tableId(request.getTableId())
                    .tableNumber(tableNumber)
                    .sessionId(request.getSessionId())
                    .orderId(orderId)
                    .orderIds(orderIds)
                    .rushCount(1)
                    .timestamp(timestamp)
                    .message("🔥 " + tableNumber + " 桌顾客发起了催单！请后厨加急制作")
                    .build();

            messagingTemplate.convertAndSend("/topic/store/" + storeId + "/waiters", rushEvent);
            log.info("[CustomerCopilot] Broadcasted DISH_RUSH event for table={}, orderId={}, storeId={}", tableNumber, orderId, storeId);
        } catch (Exception e) {
            log.warn("[CustomerCopilot] Failed to broadcast DISH_RUSH event: {}", e.getMessage());
        }
    }
}
