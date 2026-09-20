package com.example.foodrecommend.service.impl;

import com.example.foodrecommend.dto.CustomerOrderItemDTO;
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
import static org.mockito.ArgumentMatchers.eq;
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

    @Test
    void listOrders_deserializesCustomerOrdersAndCalculatesTotals() throws Exception {
        WaiterNotificationServiceImpl service = new WaiterNotificationServiceImpl(
                messagingTemplate,
                notificationEventMapper,
                objectMapper);

        WaiterNotificationEvent event = new WaiterNotificationEvent();
        event.setId(101L);
        event.setStoreId(1L);
        event.setEventType("CUSTOMER_ORDER");
        event.setStatus("PENDING");

        WaiterRecommendationEventDTO payload = new WaiterRecommendationEventDTO();
        payload.setType("CUSTOMER_ORDER");
        payload.setTableNumber("B02");
        payload.setTableId(2L);
        payload.setStatus("PENDING");
        CustomerOrderItemDTO item1 = new CustomerOrderItemDTO();
        item1.setDishId(1L);
        item1.setName("宫保鸡丁");
        item1.setPrice(new BigDecimal("22.00"));
        item1.setQuantity(2);
        payload.setItems(List.of(item1));
        event.setPayloadJson(objectMapper.writeValueAsString(payload));

        when(notificationEventMapper.selectList(any())).thenReturn(List.of(event));

        List<com.example.foodrecommend.dto.WaiterOrderDTO> result = service.listOrders(1L, "PENDING", 20);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).getId()).isEqualTo(101L);
        assertThat(result.get(0).getTableNumber()).isEqualTo("B02");
        assertThat(result.get(0).getTotalQuantity()).isEqualTo(2);
        assertThat(result.get(0).getTotalAmount()).isEqualByComparingTo("44.00");
        assertThat(result.get(0).getStatus()).isEqualTo("PENDING");
    }

    @Test
    void updateOrderStatus_updatesEventAndBroadcastsStatusUpdate() throws Exception {
        WaiterNotificationServiceImpl service = new WaiterNotificationServiceImpl(
                messagingTemplate,
                notificationEventMapper,
                objectMapper);

        WaiterNotificationEvent event = new WaiterNotificationEvent();
        event.setId(102L);
        event.setStoreId(1L);
        event.setEventType("CUSTOMER_ORDER");
        event.setStatus("PENDING");

        WaiterRecommendationEventDTO payload = new WaiterRecommendationEventDTO();
        payload.setType("CUSTOMER_ORDER");
        payload.setTableNumber("A01");
        payload.setStatus("PENDING");
        event.setPayloadJson(objectMapper.writeValueAsString(payload));

        when(notificationEventMapper.selectById(102L)).thenReturn(event);
        when(notificationEventMapper.update(any(), any())).thenReturn(1);

        com.example.foodrecommend.dto.WaiterOrderDTO updated = service.updateOrderStatus(102L, "CONFIRMED", 2L);

        assertThat(updated.getStatus()).isEqualTo("CONFIRMED");
        verify(notificationEventMapper).update(eq(event), any());
        verify(messagingTemplate).convertAndSend(
                eq("/topic/store/1/waiters"),
                any(WaiterRecommendationEventDTO.class));
    }

    @Test
    void toOrderDTO_excludesReturnedItemsInTotalQuantityAndAmount() throws Exception {
        WaiterNotificationServiceImpl service = new WaiterNotificationServiceImpl(
                messagingTemplate,
                notificationEventMapper,
                objectMapper);

        WaiterNotificationEvent event = new WaiterNotificationEvent();
        event.setId(201L);
        event.setStoreId(1L);
        event.setEventType("CUSTOMER_ORDER");
        event.setStatus("CONFIRMED");

        CustomerOrderItemDTO activeDish = new CustomerOrderItemDTO();
        activeDish.setDishId(1L);
        activeDish.setName("鸡胸肉沙拉");
        activeDish.setPrice(new BigDecimal("28.00"));
        activeDish.setQuantity(2);
        activeDish.setDishStatus("CONFIRMED");

        CustomerOrderItemDTO returnedDish = new CustomerOrderItemDTO();
        returnedDish.setDishId(2L);
        returnedDish.setName("西兰花");
        returnedDish.setPrice(new BigDecimal("15.00"));
        returnedDish.setQuantity(1);
        returnedDish.setDishStatus("RETURNED");

        WaiterRecommendationEventDTO payload = new WaiterRecommendationEventDTO();
        payload.setType("CUSTOMER_ORDER");
        payload.setTableNumber("A02");
        payload.setStatus("CONFIRMED");
        payload.setItems(List.of(activeDish, returnedDish));
        event.setPayloadJson(objectMapper.writeValueAsString(payload));

        when(notificationEventMapper.selectList(any())).thenReturn(List.of(event));

        List<com.example.foodrecommend.dto.WaiterOrderDTO> orders = service.listOrders(1L, "CONFIRMED", 10);
        assertThat(orders).hasSize(1);
        com.example.foodrecommend.dto.WaiterOrderDTO dto = orders.get(0);
        // RETURNED items should be excluded from totalQuantity and totalAmount
        assertThat(dto.getTotalQuantity()).isEqualTo(2);
        assertThat(dto.getTotalAmount()).isEqualByComparingTo("56.00");
    }

    @Test
    void updateDishStatus_returnedRecalculatesPayloadTotals() throws Exception {
        WaiterNotificationServiceImpl service = new WaiterNotificationServiceImpl(
                messagingTemplate,
                notificationEventMapper,
                objectMapper);

        WaiterNotificationEvent event = new WaiterNotificationEvent();
        event.setId(301L);
        event.setStoreId(1L);
        event.setEventType("CUSTOMER_ORDER");
        event.setStatus("CONFIRMED");

        CustomerOrderItemDTO dish1 = new CustomerOrderItemDTO();
        dish1.setDishId(10L);
        dish1.setName("鱼香肉丝");
        dish1.setPrice(new BigDecimal("32.00"));
        dish1.setQuantity(1);
        dish1.setDishStatus("COOKING");

        CustomerOrderItemDTO dish2 = new CustomerOrderItemDTO();
        dish2.setDishId(20L);
        dish2.setName("白米饭");
        dish2.setPrice(new BigDecimal("3.00"));
        dish2.setQuantity(2);
        dish2.setDishStatus("PENDING");

        WaiterRecommendationEventDTO payload = new WaiterRecommendationEventDTO();
        payload.setType("CUSTOMER_ORDER");
        payload.setTableNumber("B01");
        payload.setStatus("CONFIRMED");
        payload.setTotalQuantity(3);
        payload.setTotalAmount(new BigDecimal("38.00"));
        payload.setItems(new java.util.ArrayList<>(List.of(dish1, dish2)));
        event.setPayloadJson(objectMapper.writeValueAsString(payload));

        when(notificationEventMapper.selectById(301L)).thenReturn(event);
        when(notificationEventMapper.updateById(any())).thenReturn(1);

        com.example.foodrecommend.dto.WaiterOrderDTO result = service.updateDishStatus(301L, 20L, "RETURNED", 1L);

        // Result DTO and updated event payload should exclude dish2 (RETURNED)
        assertThat(result.getTotalQuantity()).isEqualTo(1);
        assertThat(result.getTotalAmount()).isEqualByComparingTo("32.00");

        ArgumentCaptor<WaiterNotificationEvent> captor = ArgumentCaptor.forClass(WaiterNotificationEvent.class);
        verify(notificationEventMapper).updateById(captor.capture());
        WaiterNotificationEvent updatedEv = captor.getValue();
        WaiterRecommendationEventDTO updatedPayload = objectMapper.readValue(
                updatedEv.getPayloadJson(),
                WaiterRecommendationEventDTO.class);
        assertThat(updatedPayload.getTotalQuantity()).isEqualTo(1);
        assertThat(updatedPayload.getTotalAmount()).isEqualByComparingTo("32.00");
    }
}
