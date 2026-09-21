package com.example.foodrecommend.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.foodrecommend.common.BusinessException;
import com.example.foodrecommend.dto.CustomerOrderItemDTO;
import com.example.foodrecommend.dto.RecommendWithScriptDTO;
import com.example.foodrecommend.dto.WaiterOrderDTO;
import com.example.foodrecommend.dto.WaiterRecommendationEventDTO;
import com.example.foodrecommend.entity.DiningSession;
import com.example.foodrecommend.entity.RecommendationRecord;
import com.example.foodrecommend.entity.StoreTable;
import com.example.foodrecommend.entity.WaiterNotificationEvent;
import com.example.foodrecommend.mapper.RecommendationRecordMapper;
import com.example.foodrecommend.mapper.WaiterNotificationEventMapper;
import com.example.foodrecommend.service.WaiterNotificationService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.example.foodrecommend.entity.RecommendationFeedback;
import com.example.foodrecommend.enums.DishStatus;
import com.example.foodrecommend.enums.OrderStatus;
import com.example.foodrecommend.mapper.RecommendationFeedbackMapper;
import com.example.foodrecommend.service.DishService;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
public class WaiterNotificationServiceImpl implements WaiterNotificationService {

    private static final String TYPE_RECOMMENDATION_READY = "RECOMMENDATION_READY";
    private static final String TYPE_CUSTOMER_ORDER = "CUSTOMER_ORDER";
    private static final String TYPE_TABLE_DIRTY = "TABLE_DIRTY";
    private static final int BATCH_SIZE = 100;

    private final SimpMessagingTemplate messagingTemplate;
    private final WaiterNotificationEventMapper notificationEventMapper;
    private final ObjectMapper objectMapper;
    private final RecommendationRecordMapper recommendationRecordMapper;
    private final RecommendationFeedbackMapper recommendationFeedbackMapper;
    private final DishService dishService;
    private final JdbcTemplate jdbcTemplate;
    private volatile long lastDispatchedId = 0L;

    /**
     * 订单级互斥锁（CON-3）：订单整单改状态与单菜改状态共用同一把锁，
     * 串行化对 payloadJson 的读-改-写，防止并发相互覆盖。
     * Caffeine 限容+过期，避免锁对象随历史订单无限累积（CON-2）。
     * 注意：仅单 JVM 内有效，多实例部署需以数据库行锁/乐观锁替代（见 ARC-1 演进规划）。
     */
    private final Cache<Long, Object> orderLocks = Caffeine.newBuilder()
            .maximumSize(5_000)
            .expireAfterAccess(Duration.ofMinutes(30))
            .build();

    private Object orderLock(Long orderId) {
        return orderLocks.get(orderId, ignored -> new Object());
    }

    public WaiterNotificationServiceImpl(
            SimpMessagingTemplate messagingTemplate,
            WaiterNotificationEventMapper notificationEventMapper,
            ObjectMapper objectMapper) {
        this(messagingTemplate, notificationEventMapper, objectMapper, null, null, null, null);
    }

    @Autowired
    public WaiterNotificationServiceImpl(
            SimpMessagingTemplate messagingTemplate,
            WaiterNotificationEventMapper notificationEventMapper,
            ObjectMapper objectMapper,
            @Autowired(required = false) RecommendationRecordMapper recommendationRecordMapper,
            @Autowired(required = false) RecommendationFeedbackMapper recommendationFeedbackMapper,
            @Autowired(required = false) DishService dishService,
            @Autowired(required = false) JdbcTemplate jdbcTemplate) {
        this.messagingTemplate = messagingTemplate;
        this.notificationEventMapper = notificationEventMapper;
        this.objectMapper = objectMapper;
        this.recommendationRecordMapper = recommendationRecordMapper;
        this.recommendationFeedbackMapper = recommendationFeedbackMapper;
        this.dishService = dishService;
        this.jdbcTemplate = jdbcTemplate;
    }

    @PostConstruct
    public void initializeDispatchWatermark() {
        if (jdbcTemplate != null) {
            try {
                jdbcTemplate.execute("ALTER TABLE waiter_notification_event ADD COLUMN status VARCHAR(20) DEFAULT 'PENDING'");
                log.info("Verified status column on waiter_notification_event table");
            } catch (Exception ignored) {
                // Column already exists or table not ready
            }
            try {
                jdbcTemplate.execute("ALTER TABLE waiter_notification_event ADD COLUMN waiter_id BIGINT DEFAULT NULL");
                log.info("Verified waiter_id column on waiter_notification_event table");
            } catch (Exception ignored) {
                // Column already exists or table not ready
            }
            try {
                jdbcTemplate.execute("ALTER TABLE waiter_notification_event ADD COLUMN session_id VARCHAR(50) DEFAULT NULL");
                log.info("Verified session_id column on waiter_notification_event table");
            } catch (Exception ignored) {
                // Column already exists or table not ready
            }
        }
        try {
            List<WaiterNotificationEvent> latest = notificationEventMapper.selectList(
                    new LambdaQueryWrapper<WaiterNotificationEvent>()
                            .orderByDesc(WaiterNotificationEvent::getId)
                            .last("LIMIT 1"));
            if (latest != null && !latest.isEmpty() && latest.get(0).getId() != null) {
                lastDispatchedId = latest.get(0).getId();
            }
        } catch (Exception e) {
            log.warn("waiter notification outbox watermark init skipped reason={}", e.getMessage());
        }
    }

    @Override
    public void publishRecommendationReady(DiningSession session, StoreTable table, RecommendWithScriptDTO result) {
        if (session == null || session.getStoreId() == null || result == null) {
            return;
        }

        WaiterRecommendationEventDTO event = new WaiterRecommendationEventDTO();
        event.setType(TYPE_RECOMMENDATION_READY);
        event.setStoreId(session.getStoreId());
        event.setTableId(session.getTableId());
        event.setTableNumber(table != null ? table.getTableNumber() : null);
        event.setSessionId(session.getId());
        event.setRecordId(result.getRecordId());
        event.setScript(result.getOpeningScript());
        event.setDishes(result.getRecommendations());
        event.setStatus("READY");
        event.setCreateTime(LocalDateTime.now().toString());

        enqueue(session.getStoreId(), TYPE_RECOMMENDATION_READY, event);
    }

    @Override
    public void publishCustomerOrder(DiningSession session, StoreTable table, Long recordId, List<CustomerOrderItemDTO> items) {
        publishCustomerOrder(session, table, recordId, items, session != null ? session.getOpenid() : null);
    }

    @Override
    public void publishCustomerOrder(DiningSession session, StoreTable table, Long recordId, List<CustomerOrderItemDTO> items, String openid) {
        if (session == null || session.getStoreId() == null) {
            return;
        }

        String effectiveOpenid = openid;
        if (effectiveOpenid == null && session.getOpenid() != null) {
            effectiveOpenid = session.getOpenid();
        }

        WaiterRecommendationEventDTO event = new WaiterRecommendationEventDTO();
        event.setType(TYPE_CUSTOMER_ORDER);
        event.setStoreId(session.getStoreId());
        event.setTableId(table != null && table.getId() != null ? table.getId() : session.getTableId());
        event.setTableNumber(table != null ? table.getTableNumber() : null);
        event.setPartySize(session.getPartySize());
        event.setSessionId(session.getId());
        event.setOpenid(effectiveOpenid);
        event.setRecordId(recordId);
        if (items != null) {
            items.forEach(it -> {
                if (it.getDishStatus() == null || it.getDishStatus().trim().isEmpty()) {
                    it.setDishStatus("PENDING");
                }
            });
        }
        event.setItems(items);
        event.setStatus("PENDING");
        event.setPaymentStatus("UNPAID");
        event.setPayMethod("WECHAT");
        event.setStockDeducted(true);
        if (items != null) {
            int qty = items.stream().mapToInt(i -> i.getQuantity() != null ? i.getQuantity() : 0).sum();
            BigDecimal total = items.stream()
                    .map(i -> (i.getPrice() != null ? i.getPrice() : BigDecimal.ZERO)
                            .multiply(BigDecimal.valueOf(i.getQuantity() != null ? i.getQuantity() : 1)))
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            event.setTotalQuantity(qty);
            event.setTotalAmount(total);
        }
        event.setCreateTime(LocalDateTime.now().toString());

        enqueue(session.getStoreId(), TYPE_CUSTOMER_ORDER, event);
    }


    @Override
    public void publishTableDirty(DiningSession session, StoreTable table) {
        if (session == null || session.getStoreId() == null) {
            return;
        }

        WaiterRecommendationEventDTO event = new WaiterRecommendationEventDTO();
        event.setType(TYPE_TABLE_DIRTY);
        event.setStoreId(session.getStoreId());
        event.setTableId(table != null ? table.getId() : session.getTableId());
        event.setTableNumber(table != null ? table.getTableNumber() : null);
        event.setSessionId(session.getId());
        event.setStatus("DIRTY");
        event.setCreateTime(LocalDateTime.now().toString());

        enqueue(session.getStoreId(), TYPE_TABLE_DIRTY, event);
    }

    /** 写入 outbox 表，由调度器统一轮询广播（写失败在调用方事务内回滚） */
    private void enqueue(Long storeId, String eventType, WaiterRecommendationEventDTO event) {
        WaiterNotificationEvent outboxEvent = new WaiterNotificationEvent();
        outboxEvent.setStoreId(storeId);
        outboxEvent.setEventType(eventType);
        outboxEvent.setStatus(event.getStatus() != null ? event.getStatus() : "PENDING");
        outboxEvent.setSessionId(event.getSessionId());
        outboxEvent.setPayloadJson(writePayload(event));
        notificationEventMapper.insert(outboxEvent);

        if (outboxEvent.getId() != null) {
            event.setOrderId(outboxEvent.getId());
            outboxEvent.setPayloadJson(writePayload(event));
            notificationEventMapper.updateById(outboxEvent);
        }
    }

    @Override
    public List<WaiterOrderDTO> listOrders(Long storeId, String status, int limit) {
        return listOrders(storeId, status, null, limit);
    }

    @Override
    public List<WaiterOrderDTO> listOrders(Long storeId, String status, Long waiterId, int limit) {
        if (storeId == null) {
            storeId = 1L;
        }
        LambdaQueryWrapper<WaiterNotificationEvent> query = new LambdaQueryWrapper<WaiterNotificationEvent>()
                .eq(WaiterNotificationEvent::getStoreId, storeId)
                .eq(WaiterNotificationEvent::getEventType, TYPE_CUSTOMER_ORDER);

        if (status != null && !status.trim().isEmpty() && !status.equalsIgnoreCase("ALL")) {
            query.eq(WaiterNotificationEvent::getStatus, status.trim().toUpperCase());
        }

        if (waiterId != null) {
            query.eq(WaiterNotificationEvent::getWaiterId, waiterId);
        }

        query.orderByDesc(WaiterNotificationEvent::getId)
                .last("LIMIT " + Math.max(1, Math.min(limit, 500)));

        List<WaiterNotificationEvent> events = notificationEventMapper.selectList(query);
        if (events == null || events.isEmpty()) {
            return Collections.emptyList();
        }

        List<WaiterOrderDTO> orders = new ArrayList<>();
        for (WaiterNotificationEvent ev : events) {
            WaiterOrderDTO dto = toOrderDTO(ev);
            if (dto != null) {
                orders.add(dto);
            }
        }
        return orders;
    }

    @Override
    public List<WaiterOrderDTO> listOrdersBySessionId(String sessionId) {
        if (sessionId == null || sessionId.trim().isEmpty()) {
            return Collections.emptyList();
        }
        String sid = sessionId.trim();
        List<WaiterNotificationEvent> events = null;
        try {
            events = notificationEventMapper.selectList(
                    new LambdaQueryWrapper<WaiterNotificationEvent>()
                            .eq(WaiterNotificationEvent::getEventType, TYPE_CUSTOMER_ORDER)
                            .eq(WaiterNotificationEvent::getSessionId, sid)
                            .orderByAsc(WaiterNotificationEvent::getId));
        } catch (Exception e) {
            log.warn("Query by sessionId failed, falling back to payload search: {}", e.getMessage());
        }

        if (events == null || events.isEmpty()) {
            List<WaiterNotificationEvent> allOrders = notificationEventMapper.selectList(
                    new LambdaQueryWrapper<WaiterNotificationEvent>()
                            .eq(WaiterNotificationEvent::getEventType, TYPE_CUSTOMER_ORDER)
                            .orderByAsc(WaiterNotificationEvent::getId)
                            .last("LIMIT 100"));
            if (allOrders != null) {
                events = new ArrayList<>();
                for (WaiterNotificationEvent ev : allOrders) {
                    if (ev.getPayloadJson() != null && ev.getPayloadJson().contains(sid)) {
                        events.add(ev);
                    }
                }
            }
        }

        if (events == null || events.isEmpty()) {
            return Collections.emptyList();
        }

        List<WaiterOrderDTO> orders = new ArrayList<>();
        for (WaiterNotificationEvent ev : events) {
            WaiterOrderDTO dto = toOrderDTO(ev);
            if (dto != null) {
                orders.add(dto);
            }
        }
        return orders;
    }

    @Override
    @Transactional
    public WaiterOrderDTO updateOrderStatus(Long orderId, String newStatus, Long waiterId) {
        if (orderId == null) {
            throw new BusinessException("订单ID不能为空");
        }
        // CON-3：与单菜改状态共用同一把订单锁，杜绝批量/单菜并发读改写 payloadJson 相互覆盖
        synchronized (orderLock(orderId)) {
            return doUpdateOrderStatus(orderId, newStatus, waiterId);
        }
    }

    private WaiterOrderDTO doUpdateOrderStatus(Long orderId, String newStatus, Long waiterId) {
        if (newStatus == null || newStatus.trim().isEmpty()) {
            throw new BusinessException("订单状态不能为空");
        }
        String upperStatus = newStatus.trim().toUpperCase();

        WaiterNotificationEvent event = notificationEventMapper.selectById(orderId);
        if (event == null) {
            throw new BusinessException("点单记录不存在");
        }

        String currentStatus = event.getStatus();
        if (currentStatus == null || currentStatus.trim().isEmpty()) {
            currentStatus = "PENDING";
        }
        currentStatus = currentStatus.trim().toUpperCase();

        // 1. 并发抢单冲突前置识别：目标状态与当前状态相同，说明已被其他服务员抢先处理，
        //    返回与 CAS 冲突一致的提示（保证"乐观锁防抢单"对外语义稳定）
        if (currentStatus.equals(upperStatus)) {
            if ("CONFIRMED".equals(upperStatus)) {
                throw new BusinessException("该订单已被其他服务员处理，请刷新");
            }
            throw new BusinessException("订单状态已变更或已被处理，请刷新");
        }

        // 2. 严格状态机校验
        OrderStatus.validateTransition(currentStatus, upperStatus);

        // 反序列化负载
        WaiterRecommendationEventDTO payload = null;
        try {
            if (event.getPayloadJson() != null) {
                payload = objectMapper.readValue(event.getPayloadJson(), WaiterRecommendationEventDTO.class);
            }
        } catch (Exception e) {
            log.warn("Failed to deserialize payload for order id={}", orderId);
        }

        // 2. 状态与接单人更新
        event.setStatus(upperStatus);
        if (waiterId != null) {
            event.setWaiterId(waiterId);
        }

        // 更新 payload 内的状态、waiterId 以及所有菜品的 dishStatus 批次状态
        if (payload != null) {
            payload.setStatus(upperStatus);
            if (waiterId != null) {
                payload.setWaiterId(waiterId);
            }
            if (payload.getItems() != null) {
                for (CustomerOrderItemDTO item : payload.getItems()) {
                    if ("CONFIRMED".equals(upperStatus)) {
                        if (item.getDishStatus() == null || DishStatus.PENDING.name().equalsIgnoreCase(item.getDishStatus())) {
                            item.setDishStatus(DishStatus.COOKING.name());
                        }
                    } else if ("SERVED".equals(upperStatus)) {
                        if (!DishStatus.RETURNED.name().equalsIgnoreCase(item.getDishStatus())) {
                            item.setDishStatus(DishStatus.SERVED.name());
                        }
                    } else if ("CANCELLED".equals(upperStatus)) {
                        if (!DishStatus.RETURNED.name().equalsIgnoreCase(item.getDishStatus())) {
                            item.setDishStatus(DishStatus.CANCELLED.name());
                        }
                    }
                }
            }
            try {
                event.setPayloadJson(objectMapper.writeValueAsString(payload));
            } catch (Exception e) {
                log.warn("Failed to update payload json for event id={}", orderId);
            }
        } else {
            // 兜底更新 JSON
            try {
                JsonNode node = objectMapper.readTree(event.getPayloadJson());
                if (node.isObject()) {
                    ((ObjectNode) node).put("status", upperStatus);
                    if (waiterId != null) {
                        ((ObjectNode) node).put("waiterId", waiterId);
                    }
                    event.setPayloadJson(objectMapper.writeValueAsString(node));
                }
            } catch (Exception e) {
                log.warn("Failed to update status in payload json for event id={}", orderId);
            }
        }

        // 3. 并发乐观锁条件更新
        LambdaUpdateWrapper<WaiterNotificationEvent> updateWrapper = new LambdaUpdateWrapper<>();
        updateWrapper.eq(WaiterNotificationEvent::getId, orderId);

        if ("CONFIRMED".equals(upperStatus)) {
            updateWrapper.eq(WaiterNotificationEvent::getStatus, "PENDING");
        } else if ("SERVED".equals(upperStatus)) {
            updateWrapper.eq(WaiterNotificationEvent::getStatus, "CONFIRMED");
        } else if ("COMPLETED".equals(upperStatus)) {
            updateWrapper.eq(WaiterNotificationEvent::getStatus, "SERVED");
        } else if ("CANCELLED".equals(upperStatus)) {
            updateWrapper.in(WaiterNotificationEvent::getStatus, List.of("PENDING", "CONFIRMED"));
        } else {
            throw new BusinessException("非法目标状态: " + upperStatus);
        }

        int affected = notificationEventMapper.update(event, updateWrapper);
        if (affected == 0) {
            if ("CONFIRMED".equals(upperStatus)) {
                throw new BusinessException("该订单已被其他服务员处理，请刷新");
            } else {
                throw new BusinessException("订单状态已变更或已被处理，请刷新");
            }
        }

        // 4. 业务联动：CONFIRMED 阶段（扣减库存、原子回填 waiterId 到 record 与 feedback）
        if ("CONFIRMED".equals(upperStatus)) {
            // 扣减库存（若下单阶段已扣减则不重复扣减）
            if (payload != null && !Boolean.TRUE.equals(payload.getStockDeducted())) {
                if (payload.getItems() != null && dishService != null) {
                    for (CustomerOrderItemDTO item : payload.getItems()) {
                        if (item.getDishId() != null && item.getQuantity() != null && item.getQuantity() > 0) {
                            dishService.deductStock(item.getDishId(), item.getQuantity());
                        }
                    }
                }
                payload.setStockDeducted(true);
            }

            Long recordId = resolveEffectiveRecordId(payload, event);
            if (recordId != null) {
                // 回填 recommendation_record
                if (recommendationRecordMapper != null) {
                    RecommendationRecord record = recommendationRecordMapper.selectById(recordId);
                    if (record != null) {
                        record.setAdopted(1);
                        if (waiterId != null) {
                            record.setWaiterId(waiterId);
                        }
                        recommendationRecordMapper.updateById(record);
                    }
                }
                // 回填所有关联的 recommendation_feedback: waiterId, status='CONFIRMED'
                if (recommendationFeedbackMapper != null) {
                    LambdaUpdateWrapper<RecommendationFeedback> fbWrapper = new LambdaUpdateWrapper<>();
                    fbWrapper.eq(RecommendationFeedback::getRecordId, recordId);
                    fbWrapper.set(RecommendationFeedback::getStatus, "CONFIRMED");
                    if (waiterId != null) {
                        fbWrapper.set(RecommendationFeedback::getWaiterId, waiterId);
                    }
                    recommendationFeedbackMapper.update(null, fbWrapper);
                }
            }
        }

        // 4.5 业务联动：SERVED 阶段（更新 feedback 状态为 SERVED）
        if ("SERVED".equals(upperStatus)) {
            Long recordId = resolveEffectiveRecordId(payload, event);
            if (recordId != null && recommendationFeedbackMapper != null) {
                LambdaUpdateWrapper<RecommendationFeedback> fbWrapper = new LambdaUpdateWrapper<>();
                fbWrapper.eq(RecommendationFeedback::getRecordId, recordId);
                fbWrapper.set(RecommendationFeedback::getStatus, "SERVED");
                if (waiterId != null) {
                    fbWrapper.set(RecommendationFeedback::getWaiterId, waiterId);
                }
                recommendationFeedbackMapper.update(null, fbWrapper);
            }
        }

        // 4.6 业务联动：COMPLETED 阶段（更新 feedback 状态为 COMPLETED）
        if ("COMPLETED".equals(upperStatus)) {
            Long recordId = resolveEffectiveRecordId(payload, event);
            if (recordId != null && recommendationFeedbackMapper != null) {
                LambdaUpdateWrapper<RecommendationFeedback> fbWrapper = new LambdaUpdateWrapper<>();
                fbWrapper.eq(RecommendationFeedback::getRecordId, recordId);
                fbWrapper.set(RecommendationFeedback::getStatus, "COMPLETED");
                if (waiterId != null) {
                    fbWrapper.set(RecommendationFeedback::getWaiterId, waiterId);
                }
                recommendationFeedbackMapper.update(null, fbWrapper);
            }
        }

        // 5. 业务联动：CANCELLED 阶段（若前序已扣库存或处于 CONFIRMED 则回补库存，并将 feedback 标记为 CANCELLED）
        if ("CANCELLED".equals(upperStatus)) {
            if ("CONFIRMED".equals(currentStatus) || (payload != null && Boolean.TRUE.equals(payload.getStockDeducted()))) {
                if (payload != null && payload.getItems() != null && dishService != null) {
                    for (CustomerOrderItemDTO item : payload.getItems()) {
                        if (item.getDishId() != null && item.getQuantity() != null && item.getQuantity() > 0) {
                            dishService.restoreStock(item.getDishId(), item.getQuantity());
                        }
                    }
                }
            }

            Long recordId = payload != null ? payload.getRecordId() : null;
            if (recordId != null && recommendationFeedbackMapper != null) {
                LambdaUpdateWrapper<RecommendationFeedback> fbWrapper = new LambdaUpdateWrapper<>();
                fbWrapper.eq(RecommendationFeedback::getRecordId, recordId);
                fbWrapper.set(RecommendationFeedback::getStatus, "CANCELLED");
                recommendationFeedbackMapper.update(null, fbWrapper);
            }
        }

        WaiterOrderDTO result = toOrderDTO(event);

        try {
            WaiterRecommendationEventDTO updateNotice = new WaiterRecommendationEventDTO();
            updateNotice.setType("ORDER_STATUS_UPDATE");
            updateNotice.setOrderId(orderId);
            updateNotice.setStoreId(event.getStoreId());
            updateNotice.setStatus(upperStatus);
            if (waiterId != null) {
                updateNotice.setWaiterId(waiterId);
            }
            if (result != null) {
                updateNotice.setTableNumber(result.getTableNumber());
                updateNotice.setTableId(result.getTableId());
                updateNotice.setPartySize(result.getPartySize());
                updateNotice.setOpenid(result.getOpenid());
                updateNotice.setBatchNumber(result.getBatchNumber());
            }
            messagingTemplate.convertAndSend("/topic/store/" + event.getStoreId() + "/waiters", updateNotice);
        } catch (Exception e) {
            log.warn("Failed to broadcast order status update id={}: {}", orderId, e.getMessage());
        }

        return result;
    }

    private WaiterOrderDTO toOrderDTO(WaiterNotificationEvent ev) {
        if (ev == null || ev.getPayloadJson() == null) {
            return null;
        }
        try {
            WaiterRecommendationEventDTO payload = objectMapper.readValue(
                    ev.getPayloadJson(), WaiterRecommendationEventDTO.class);
            WaiterOrderDTO dto = new WaiterOrderDTO();
            dto.setId(ev.getId());
            dto.setStoreId(ev.getStoreId());
            dto.setTableId(payload.getTableId());
            dto.setTableNumber(payload.getTableNumber());
            dto.setPartySize(payload.getPartySize());
            dto.setOpenid(payload.getOpenid());
            dto.setBatchNumber(payload.getBatchNumber());
            dto.setSessionId(payload.getSessionId());
            dto.setRecordId(payload.getRecordId());
            dto.setItems(payload.getItems());
            dto.setEventType(ev.getEventType());
            dto.setCreateTime(ev.getCreateTime());
            dto.setWaiterId(ev.getWaiterId());


            String st = ev.getStatus();
            if (st == null || st.trim().isEmpty()) {
                st = payload.getStatus();
            }
            if (st == null || st.trim().isEmpty()) {
                st = "PENDING";
            }
            dto.setStatus(st.toUpperCase());

            String payStatus = payload.getPaymentStatus();
            if (payStatus == null || payStatus.isBlank()) {
                payStatus = "UNPAID";
            }
            dto.setPaymentStatus(payStatus);
            dto.setPayMethod(payload.getPayMethod() != null ? payload.getPayMethod() : "WECHAT");
            dto.setPaidTime(payload.getPaidTime());

            List<CustomerOrderItemDTO> items = payload.getItems();
            if (items != null) {
                items.forEach(it -> {
                    if (it.getDishStatus() == null || it.getDishStatus().trim().isEmpty()) {
                        it.setDishStatus("PENDING");
                    }
                });
                dto.setItemCount(items.size());
                int totalQty = items.stream()
                        .filter(i -> !"RETURNED".equalsIgnoreCase(i.getDishStatus()))
                        .mapToInt(i -> i.getQuantity() != null ? i.getQuantity() : 0)
                        .sum();
                BigDecimal totalAmount = items.stream()
                        .filter(i -> !"RETURNED".equalsIgnoreCase(i.getDishStatus()))
                        .map(i -> (i.getPrice() != null ? i.getPrice() : BigDecimal.ZERO)
                                .multiply(BigDecimal.valueOf(i.getQuantity() != null ? i.getQuantity() : 1)))
                        .reduce(BigDecimal.ZERO, BigDecimal::add);
                dto.setTotalQuantity(totalQty);
                dto.setTotalAmount(totalAmount);
            } else {
                dto.setItemCount(0);
                dto.setTotalQuantity(0);
                dto.setTotalAmount(BigDecimal.ZERO);
            }
            return dto;
        } catch (Exception e) {
            log.warn("Failed to parse waiter notification event payload id={}: {}", ev.getId(), e.getMessage());
            return null;
        }
    }

    @Scheduled(fixedDelayString = "${waiter.notification.outbox-poll-ms:1000}")
    public void dispatchPendingEvents() {
        List<WaiterNotificationEvent> events;
        try {
            events = notificationEventMapper.selectList(
                    new LambdaQueryWrapper<WaiterNotificationEvent>()
                            .gt(WaiterNotificationEvent::getId, lastDispatchedId)
                            .orderByAsc(WaiterNotificationEvent::getId)
                            .last("LIMIT " + BATCH_SIZE));
        } catch (Exception e) {
            log.warn("waiter notification outbox poll skipped reason={}", e.getMessage());
            return;
        }
        if (events == null || events.isEmpty()) {
            return;
        }
        for (WaiterNotificationEvent event : events) {
            if (!dispatch(event)) {
                log.warn("waiter notification dispatch halted at eventId={}, will retry next poll", event.getId());
                return;
            }
            if (event.getId() != null && event.getId() > lastDispatchedId) {
                lastDispatchedId = event.getId();
            }
        }
    }

    /** @return true 表示已成功广播（或事件无效可安全跳过），false 表示应重试 */
    private boolean dispatch(WaiterNotificationEvent event) {
        if (event == null || event.getStoreId() == null || event.getPayloadJson() == null) {
            return true;
        }
        WaiterRecommendationEventDTO payload;
        try {
            payload = objectMapper.readValue(
                    event.getPayloadJson(),
                    WaiterRecommendationEventDTO.class);
            if (payload.getOrderId() == null) {
                payload.setOrderId(event.getId());
            }
            if (payload.getStatus() == null && event.getStatus() != null) {
                payload.setStatus(event.getStatus());
            }
        } catch (Exception e) {
            log.warn("waiter notification payload unreadable eventId={} reason={}", event.getId(), e.getMessage());
            return true;
        }
        try {
            messagingTemplate.convertAndSend("/topic/store/" + event.getStoreId() + "/waiters", payload);
            return true;
        } catch (Exception e) {
            log.warn("waiter notification dispatch failed eventId={} reason={}", event.getId(), e.getMessage());
            return false;
        }
    }

    private String writePayload(WaiterRecommendationEventDTO event) {
        try {
            return objectMapper.writeValueAsString(event);
        } catch (Exception e) {
            throw new BusinessException("服务员通知事件序列化失败");
        }
    }

    @Override
    @Transactional
    public WaiterOrderDTO updateDishStatus(Long orderId, Long dishId, String status, Long waiterId) {
        if (orderId == null) {
            throw new BusinessException("订单ID不能为空");
        }
        if (dishId == null) {
            throw new BusinessException("菜品ID不能为空");
        }
        if (status == null || status.trim().isEmpty()) {
            throw new BusinessException("菜品目标状态不能为空");
        }
        // ARC-2：菜品状态词表统一由 DishStatus 枚举承载（取值白名单 + 流转合法性）
        DishStatus target = DishStatus.fromString(status);
        String targetStatus = target.name();

        // CON-3：与整单改状态共用同一把订单锁（替换 String.intern() 反模式）
        synchronized (orderLock(orderId)) {
            WaiterNotificationEvent event = notificationEventMapper.selectById(orderId);
            if (event == null) {
                throw new BusinessException("点单记录不存在: " + orderId);
            }
            WaiterRecommendationEventDTO payload;
            try {
                payload = objectMapper.readValue(event.getPayloadJson(), WaiterRecommendationEventDTO.class);
            } catch (Exception e) {
                throw new BusinessException("订单明细解析失败: " + e.getMessage());
            }

            List<CustomerOrderItemDTO> items = payload.getItems();
            if (items == null || items.isEmpty()) {
                throw new BusinessException("订单菜品明细为空");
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

            String previousStatus = targetItem.getDishStatus();
            if (previousStatus == null || previousStatus.trim().isEmpty()) {
                previousStatus = DishStatus.PENDING.name();
            }
            previousStatus = previousStatus.toUpperCase();

            // 1) 菜品终态优先拦截：已退菜/已取消的菜品无论订单处于什么状态都不可再变更
            try {
                DishStatus.assertNotTerminal(DishStatus.fromString(previousStatus));
            } catch (BusinessException e) {
                throw new BusinessException("菜品【" + targetItem.getName() + "】" + e.getMessage());
            }

            // 2) 订单级终态拦截：整单已取消/已结账时，非终态菜品也不允许再变更
            if ("CANCELLED".equalsIgnoreCase(event.getStatus()) && !"RETURNED".equals(targetStatus)) {
                throw new BusinessException("订单已取消，无法修改菜品状态");
            }
            if ("COMPLETED".equalsIgnoreCase(event.getStatus())) {
                throw new BusinessException("订单已结账完成，无法修改菜品状态");
            }

            // 3) ARC-2/CON-4：菜品级流转合法性校验（禁止回退、退菜仅首次迁移有效，
            //    重复退菜在此被拒绝，库存回补不会重复触发）
            try {
                DishStatus.validateTransition(previousStatus, targetStatus);
            } catch (BusinessException e) {
                throw new BusinessException("菜品【" + targetItem.getName() + "】" + e.getMessage());
            }

            // 更新单品状态
            targetItem.setDishStatus(targetStatus);

            // 如果变为 RETURNED，执行退菜回补库存
            if ("RETURNED".equals(targetStatus)) {
                int returnQty = targetItem.getQuantity() != null ? targetItem.getQuantity() : 1;
                if (dishService != null) {
                    dishService.restoreStock(dishId, returnQty);
                    log.info("单品退菜成功，回补菜品 {} (id={}) 库存 {} 份", targetItem.getName(), dishId, returnQty);
                }
                // 同步反馈表状态
                if (payload.getRecordId() != null && recommendationFeedbackMapper != null) {
                    try {
                        LambdaUpdateWrapper<RecommendationFeedback> fbWrapper = new LambdaUpdateWrapper<>();
                        fbWrapper.eq(RecommendationFeedback::getRecordId, payload.getRecordId());
                        fbWrapper.eq(RecommendationFeedback::getAdoptedDishId, dishId);
                        fbWrapper.set(RecommendationFeedback::getStatus, "CANCELLED");
                        recommendationFeedbackMapper.update(null, fbWrapper);
                    } catch (Exception ignored) {}
                }
                // 动态重新计算整单总份数与总金额（剔除已退菜品）
                int validQty = items.stream()
                        .filter(i -> !"RETURNED".equalsIgnoreCase(i.getDishStatus()))
                        .mapToInt(i -> i.getQuantity() != null ? i.getQuantity() : 0)
                        .sum();
                BigDecimal validAmount = items.stream()
                        .filter(i -> !"RETURNED".equalsIgnoreCase(i.getDishStatus()))
                        .map(i -> (i.getPrice() != null ? i.getPrice() : BigDecimal.ZERO)
                                .multiply(BigDecimal.valueOf(i.getQuantity() != null ? i.getQuantity() : 1)))
                        .reduce(BigDecimal.ZERO, BigDecimal::add);
                payload.setTotalQuantity(validQty);
                payload.setTotalAmount(validAmount);
            }

            boolean orderStatusChanged = false;

            // 检查是否所有未退菜品均已上桌 (SERVED)
            List<CustomerOrderItemDTO> activeItems = items.stream()
                    .filter(i -> !"RETURNED".equalsIgnoreCase(i.getDishStatus()))
                    .toList();

            if (!activeItems.isEmpty() && activeItems.stream().allMatch(i -> "SERVED".equalsIgnoreCase(i.getDishStatus()))) {
                // 所有非退菜品均已上桌 -> 订单自动流转为 SERVED
                if (!"SERVED".equalsIgnoreCase(event.getStatus()) && !"COMPLETED".equalsIgnoreCase(event.getStatus())) {
                    event.setStatus("SERVED");
                    payload.setStatus("SERVED");
                    orderStatusChanged = true;
                    if (waiterId != null) {
                        event.setWaiterId(waiterId);
                    }
                    if (payload.getRecordId() != null && recommendationFeedbackMapper != null) {
                        LambdaUpdateWrapper<RecommendationFeedback> fbWrapper = new LambdaUpdateWrapper<>();
                        fbWrapper.eq(RecommendationFeedback::getRecordId, payload.getRecordId());
                        fbWrapper.set(RecommendationFeedback::getStatus, "SERVED");
                        if (waiterId != null) {
                            fbWrapper.set(RecommendationFeedback::getWaiterId, waiterId);
                        }
                        recommendationFeedbackMapper.update(null, fbWrapper);
                    }
                }
            } else if (activeItems.isEmpty()) {
                // 所有菜品均已退菜 -> 订单流转为 CANCELLED
                if (!"CANCELLED".equalsIgnoreCase(event.getStatus())) {
                    event.setStatus("CANCELLED");
                    payload.setStatus("CANCELLED");
                    orderStatusChanged = true;
                }
            } else if ("PENDING".equalsIgnoreCase(event.getStatus()) && ("COOKING".equalsIgnoreCase(targetStatus) || "READY".equalsIgnoreCase(targetStatus))) {
                // 订单仍处于待备菜，有菜品开始制作或出餐 -> 订单自动流转为 CONFIRMED (制作中)
                event.setStatus("CONFIRMED");
                payload.setStatus("CONFIRMED");
                orderStatusChanged = true;
                if (waiterId != null) {
                    event.setWaiterId(waiterId);
                }
                if (payload.getRecordId() != null && recommendationFeedbackMapper != null) {
                    LambdaUpdateWrapper<RecommendationFeedback> fbWrapper = new LambdaUpdateWrapper<>();
                    fbWrapper.eq(RecommendationFeedback::getRecordId, payload.getRecordId());
                    fbWrapper.set(RecommendationFeedback::getStatus, "CONFIRMED");
                    if (waiterId != null) {
                        fbWrapper.set(RecommendationFeedback::getWaiterId, waiterId);
                    }
                    recommendationFeedbackMapper.update(null, fbWrapper);
                }
            }

            // 保存更新
            try {
                event.setPayloadJson(objectMapper.writeValueAsString(payload));
                notificationEventMapper.updateById(event);
            } catch (Exception e) {
                throw new BusinessException("更新订单菜品明细失败: " + e.getMessage());
            }

            // 广播 DISH_STATUS_CHANGED 事件
            try {
                Map<String, Object> broadcastMap = new HashMap<>();
                broadcastMap.put("type", "DISH_STATUS_CHANGED");
                broadcastMap.put("eventType", "DISH_STATUS_CHANGED");
                broadcastMap.put("orderId", orderId);
                broadcastMap.put("tableNumber", payload.getTableNumber());
                broadcastMap.put("tableId", payload.getTableId());
                broadcastMap.put("dishId", dishId);
                broadcastMap.put("dishName", targetItem.getName());
                broadcastMap.put("previousStatus", previousStatus);
                broadcastMap.put("newStatus", targetStatus);
                broadcastMap.put("orderStatus", event.getStatus());
                broadcastMap.put("timestamp", LocalDateTime.now().toString());
                messagingTemplate.convertAndSend("/topic/store/" + event.getStoreId() + "/waiters", broadcastMap);
            } catch (Exception e) {
                log.warn("Failed to broadcast DISH_STATUS_CHANGED: {}", e.getMessage());
            }

            // 如果订单状态自动发生了流转，同步广播 ORDER_STATUS_UPDATE
            if (orderStatusChanged) {
                try {
                    WaiterRecommendationEventDTO updateNotice = new WaiterRecommendationEventDTO();
                    updateNotice.setType("ORDER_STATUS_UPDATE");
                    updateNotice.setOrderId(orderId);
                    updateNotice.setStoreId(event.getStoreId());
                    updateNotice.setStatus(event.getStatus());
                    updateNotice.setTableNumber(payload.getTableNumber());
                    updateNotice.setTableId(payload.getTableId());
                    if (waiterId != null) {
                        updateNotice.setWaiterId(waiterId);
                    }
                    messagingTemplate.convertAndSend("/topic/store/" + event.getStoreId() + "/waiters", updateNotice);
                } catch (Exception e) {
                    log.warn("Failed to broadcast ORDER_STATUS_UPDATE on dish status change: {}", e.getMessage());
                }
            }

            return toOrderDTO(event);
        }
    }

    @Override
    @Transactional
    public WaiterOrderDTO updateDishStatusByTableAndDish(Long storeId, String tableNumber, String dishName, String status, Long waiterId) {
        if (tableNumber == null || tableNumber.trim().isEmpty()) {
            throw new BusinessException("桌号不能为空");
        }
        if (dishName == null || dishName.trim().isEmpty()) {
            throw new BusinessException("菜品名称不能为空");
        }
        Long targetStoreId = storeId != null ? storeId : 1L;
        String cleanTable = tableNumber.trim();
        String cleanDish = dishName.trim();

        // 查找该桌活动订单 (PENDING, CONFIRMED, SERVED)
        List<WaiterNotificationEvent> activeOrders = notificationEventMapper.selectList(
                new LambdaQueryWrapper<WaiterNotificationEvent>()
                        .eq(WaiterNotificationEvent::getStoreId, targetStoreId)
                        .eq(WaiterNotificationEvent::getEventType, TYPE_CUSTOMER_ORDER)
                        .in(WaiterNotificationEvent::getStatus, List.of("PENDING", "CONFIRMED", "SERVED"))
                        .orderByDesc(WaiterNotificationEvent::getId)
                        .last("LIMIT 50"));

        for (WaiterNotificationEvent ev : activeOrders) {
            if (ev.getPayloadJson() == null) continue;
            try {
                WaiterRecommendationEventDTO p = objectMapper.readValue(ev.getPayloadJson(), WaiterRecommendationEventDTO.class);
                // 检查桌号是否匹配
                boolean tableMatch = false;
                if (p.getTableNumber() != null && (p.getTableNumber().equalsIgnoreCase(cleanTable)
                        || p.getTableNumber().replaceAll("[号桌]", "").equalsIgnoreCase(cleanTable.replaceAll("[号桌]", "")))) {
                    tableMatch = true;
                }
                if (!tableMatch) continue;

                if (p.getItems() != null) {
                    for (CustomerOrderItemDTO item : p.getItems()) {
                        if (item.getName() != null && (item.getName().equalsIgnoreCase(cleanDish)
                                || item.getName().contains(cleanDish) || cleanDish.contains(item.getName()))) {
                            return updateDishStatus(ev.getId(), item.getDishId(), status, waiterId);
                        }
                    }
                }
            } catch (Exception ignored) {}
        }

        throw new BusinessException("未找到桌台【" + tableNumber + "】包含菜品【" + dishName + "】的未完成订单");
    }

    private Long resolveEffectiveRecordId(WaiterRecommendationEventDTO payload, WaiterNotificationEvent event) {
        if (payload != null && payload.getRecordId() != null) {
            return payload.getRecordId();
        }
        if (event != null && event.getSessionId() != null && recommendationRecordMapper != null) {
            RecommendationRecord r = recommendationRecordMapper.selectOne(
                    new LambdaQueryWrapper<RecommendationRecord>()
                            .eq(RecommendationRecord::getSessionId, event.getSessionId())
                            .orderByDesc(RecommendationRecord::getId)
                            .last("LIMIT 1")
            );
            if (r != null) {
                if (payload != null) {
                    payload.setRecordId(r.getId());
                }
                return r.getId();
            }
        }
        return null;
    }
}
