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
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class CustomerCopilotServiceImpl implements CustomerCopilotService {

    private final AgentB1CustomerCopilotEngine copilotEngine;
    private final DishService dishService;
    private final WaiterNotificationService waiterNotificationService;
    private final DiningSessionMapper diningSessionMapper;
    private final StoreTableMapper storeTableMapper;
    private final WaiterNotificationEventMapper notificationEventMapper;
    private final SimpMessagingTemplate messagingTemplate;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Override
    public CustomerCopilotChatResponse chat(CustomerCopilotChatRequest request) {
        if (request == null || request.getMessage() == null || request.getMessage().trim().isEmpty()) {
            throw new BusinessException("消息内容不能为空");
        }

        // 校验或补全就餐会话
        if (request.getSessionId() != null && !request.getSessionId().trim().isEmpty()) {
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
        return copilotEngine.analyze(request, availableDishes, activeOrders);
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
}
