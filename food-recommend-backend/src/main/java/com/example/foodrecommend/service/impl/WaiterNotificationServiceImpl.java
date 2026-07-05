package com.example.foodrecommend.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.foodrecommend.dto.RecommendWithScriptDTO;
import com.example.foodrecommend.dto.WaiterRecommendationEventDTO;
import com.example.foodrecommend.entity.DiningSession;
import com.example.foodrecommend.entity.StoreTable;
import com.example.foodrecommend.entity.WaiterNotificationEvent;
import com.example.foodrecommend.mapper.WaiterNotificationEventMapper;
import com.example.foodrecommend.service.WaiterNotificationService;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class WaiterNotificationServiceImpl implements WaiterNotificationService {

    private static final String TYPE_RECOMMENDATION_READY = "RECOMMENDATION_READY";
    private static final int BATCH_SIZE = 100;

    private final SimpMessagingTemplate messagingTemplate;
    private final WaiterNotificationEventMapper notificationEventMapper;
    private final ObjectMapper objectMapper;
    private long lastDispatchedId = 0L;

    @PostConstruct
    public void initializeDispatchWatermark() {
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

        WaiterNotificationEvent outboxEvent = new WaiterNotificationEvent();
        outboxEvent.setStoreId(session.getStoreId());
        outboxEvent.setEventType(TYPE_RECOMMENDATION_READY);
        outboxEvent.setPayloadJson(writePayload(event));
        notificationEventMapper.insert(outboxEvent);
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
            dispatch(event);
            if (event.getId() != null && event.getId() > lastDispatchedId) {
                lastDispatchedId = event.getId();
            }
        }
    }

    private void dispatch(WaiterNotificationEvent event) {
        if (event == null || event.getStoreId() == null || event.getPayloadJson() == null) {
            return;
        }
        try {
            WaiterRecommendationEventDTO payload = objectMapper.readValue(
                    event.getPayloadJson(),
                    WaiterRecommendationEventDTO.class);
            messagingTemplate.convertAndSend("/topic/store/" + event.getStoreId() + "/waiters", payload);
        } catch (Exception e) {
            log.warn("waiter notification dispatch failed eventId={} reason={}", event.getId(), e.getMessage());
        }
    }

    private String writePayload(WaiterRecommendationEventDTO event) {
        try {
            return objectMapper.writeValueAsString(event);
        } catch (Exception e) {
            throw new com.example.foodrecommend.common.BusinessException("服务员通知事件序列化失败");
        }
    }
}
