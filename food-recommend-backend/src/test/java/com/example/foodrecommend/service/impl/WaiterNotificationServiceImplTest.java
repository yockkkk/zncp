package com.example.foodrecommend.service.impl;

import com.example.foodrecommend.dto.RecommendDishDTO;
import com.example.foodrecommend.dto.RecommendWithScriptDTO;
import com.example.foodrecommend.dto.WaiterRecommendationEventDTO;
import com.example.foodrecommend.entity.DiningSession;
import com.example.foodrecommend.entity.WaiterNotificationEvent;
import com.example.foodrecommend.entity.StoreTable;
import com.example.foodrecommend.mapper.WaiterNotificationEventMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WaiterNotificationServiceImplTest {

    @Mock
    private SimpMessagingTemplate messagingTemplate;
    @Mock
    private WaiterNotificationEventMapper notificationEventMapper;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void publishRecommendationReady_sendsStoreScopedPayload() throws Exception {
        WaiterNotificationServiceImpl service = new WaiterNotificationServiceImpl(
                messagingTemplate,
                notificationEventMapper,
                objectMapper);

        DiningSession session = new DiningSession();
        session.setId("sess_1");
        session.setStoreId(1L);
        session.setTableId(12L);

        StoreTable table = new StoreTable();
        table.setId(12L);
        table.setStoreId(1L);
        table.setTableNumber("A03");

        RecommendDishDTO dish = new RecommendDishDTO();
        dish.setDishId(5L);
        dish.setName("清蒸鲈鱼");
        dish.setPrice(new BigDecimal("88.00"));

        RecommendWithScriptDTO result = new RecommendWithScriptDTO();
        result.setRecordId(99L);
        result.setOpeningScript("您好，推荐这几道菜。");
        result.setRecommendations(List.of(dish));

        service.publishRecommendationReady(session, table, result);

        ArgumentCaptor<WaiterNotificationEvent> eventCaptor =
                ArgumentCaptor.forClass(WaiterNotificationEvent.class);
        verify(notificationEventMapper).insert(eventCaptor.capture());
        verify(messagingTemplate, never()).convertAndSend(any(String.class), any(Object.class));

        WaiterNotificationEvent saved = eventCaptor.getValue();
        assertThat(saved.getStoreId()).isEqualTo(1L);
        assertThat(saved.getEventType()).isEqualTo("RECOMMENDATION_READY");

        WaiterRecommendationEventDTO payload = objectMapper.readValue(
                saved.getPayloadJson(),
                WaiterRecommendationEventDTO.class);
        assertThat(payload.getType()).isEqualTo("RECOMMENDATION_READY");
        assertThat(payload.getStoreId()).isEqualTo(1L);
        assertThat(payload.getTableId()).isEqualTo(12L);
        assertThat(payload.getTableNumber()).isEqualTo("A03");
        assertThat(payload.getSessionId()).isEqualTo("sess_1");
        assertThat(payload.getRecordId()).isEqualTo(99L);
        assertThat(payload.getScript()).isEqualTo("您好，推荐这几道菜。");
        assertThat(payload.getDishes()).hasSize(1);
        assertThat(payload.getDishes().get(0).getName()).isEqualTo("清蒸鲈鱼");
    }

    @Test
    void dispatchPendingEvents_broadcastsNewOutboxEventsOncePerInstance() throws Exception {
        WaiterNotificationServiceImpl service = new WaiterNotificationServiceImpl(
                messagingTemplate,
                notificationEventMapper,
                objectMapper);

        WaiterRecommendationEventDTO payload = new WaiterRecommendationEventDTO();
        payload.setType("RECOMMENDATION_READY");
        payload.setStoreId(2L);
        payload.setTableNumber("B01");

        WaiterNotificationEvent event = new WaiterNotificationEvent();
        event.setId(10L);
        event.setStoreId(2L);
        event.setEventType("RECOMMENDATION_READY");
        event.setPayloadJson(objectMapper.writeValueAsString(payload));

        when(notificationEventMapper.selectList(any())).thenReturn(List.of(event), List.of());

        service.dispatchPendingEvents();
        service.dispatchPendingEvents();

        ArgumentCaptor<WaiterRecommendationEventDTO> payloadCaptor =
                ArgumentCaptor.forClass(WaiterRecommendationEventDTO.class);
        verify(messagingTemplate).convertAndSend(
                org.mockito.ArgumentMatchers.eq("/topic/store/2/waiters"),
                payloadCaptor.capture());
        assertThat(payloadCaptor.getValue().getTableNumber()).isEqualTo("B01");
    }

    @Test
    void initializeDispatchWatermarkSkipsHistoricalEventsOnStartup() throws Exception {
        WaiterNotificationServiceImpl service = new WaiterNotificationServiceImpl(
                messagingTemplate,
                notificationEventMapper,
                objectMapper);

        WaiterNotificationEvent historical = new WaiterNotificationEvent();
        historical.setId(10L);
        historical.setStoreId(2L);
        historical.setEventType("RECOMMENDATION_READY");
        historical.setPayloadJson("{}");

        WaiterNotificationEvent fresh = new WaiterNotificationEvent();
        fresh.setId(11L);
        fresh.setStoreId(2L);
        fresh.setEventType("RECOMMENDATION_READY");
        WaiterRecommendationEventDTO payload = new WaiterRecommendationEventDTO();
        payload.setType("RECOMMENDATION_READY");
        payload.setStoreId(2L);
        fresh.setPayloadJson(objectMapper.writeValueAsString(payload));

        when(notificationEventMapper.selectList(any())).thenReturn(List.of(historical), List.of(fresh));

        service.initializeDispatchWatermark();
        service.dispatchPendingEvents();

        verify(messagingTemplate).convertAndSend(
                org.mockito.ArgumentMatchers.eq("/topic/store/2/waiters"),
                any(WaiterRecommendationEventDTO.class));
    }
}
