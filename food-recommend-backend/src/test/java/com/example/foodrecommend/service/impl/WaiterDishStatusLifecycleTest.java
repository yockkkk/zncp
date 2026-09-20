package com.example.foodrecommend.service.impl;

import com.example.foodrecommend.common.BusinessException;
import com.example.foodrecommend.dto.CustomerOrderItemDTO;
import com.example.foodrecommend.dto.WaiterOrderDTO;
import com.example.foodrecommend.dto.WaiterRecommendationEventDTO;
import com.example.foodrecommend.dto.copilot.WaiterCopilotCommandRequest;
import com.example.foodrecommend.dto.copilot.WaiterCopilotCommandResponse;
import com.example.foodrecommend.engine.WaiterCommandParser;
import com.example.foodrecommend.entity.StoreTable;
import com.example.foodrecommend.entity.WaiterNotificationEvent;
import com.example.foodrecommend.mapper.DiningSessionMapper;
import com.example.foodrecommend.mapper.RecommendationFeedbackMapper;
import com.example.foodrecommend.mapper.StoreTableMapper;
import com.example.foodrecommend.mapper.WaiterNotificationEventMapper;
import com.example.foodrecommend.security.UserPrincipal;
import com.example.foodrecommend.service.DishService;
import com.example.foodrecommend.service.TableService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
public class WaiterDishStatusLifecycleTest {

    @Mock
    private SimpMessagingTemplate messagingTemplate;
    @Mock
    private WaiterNotificationEventMapper notificationEventMapper;
    @Mock
    private RecommendationFeedbackMapper feedbackMapper;
    @Mock
    private DishService dishService;
    @Mock
    private StoreTableMapper storeTableMapper;
    @Mock
    private TableService tableService;
    @Mock
    private DiningSessionMapper diningSessionMapper;

    @Spy
    private ObjectMapper objectMapper = new ObjectMapper();

    private WaiterNotificationServiceImpl waiterNotificationService;
    private WaiterCopilotServiceImpl waiterCopilotService;
    private WaiterCommandParser commandParser;

    private WaiterNotificationEvent mockEvent;
    private WaiterRecommendationEventDTO mockPayload;
    private CustomerOrderItemDTO dishItem1;
    private CustomerOrderItemDTO dishItem2;

    @BeforeEach
    void setUp() throws Exception {
        commandParser = new WaiterCommandParser(storeTableMapper);
        waiterNotificationService = new WaiterNotificationServiceImpl(
                messagingTemplate,
                notificationEventMapper,
                objectMapper,
                null,
                feedbackMapper,
                dishService,
                null
        );
        waiterCopilotService = new WaiterCopilotServiceImpl(
                commandParser,
                tableService,
                storeTableMapper,
                notificationEventMapper,
                waiterNotificationService,
                dishService,
                feedbackMapper,
                diningSessionMapper,
                messagingTemplate
        );

        dishItem1 = new CustomerOrderItemDTO();
        dishItem1.setDishId(101L);
        dishItem1.setName("小炒肉");
        dishItem1.setPrice(new BigDecimal("38.00"));
        dishItem1.setQuantity(1);
        dishItem1.setDishStatus("PENDING");

        dishItem2 = new CustomerOrderItemDTO();
        dishItem2.setDishId(102L);
        dishItem2.setName("剁椒鱼头");
        dishItem2.setPrice(new BigDecimal("68.00"));
        dishItem2.setQuantity(1);
        dishItem2.setDishStatus("PENDING");

        mockPayload = new WaiterRecommendationEventDTO();
        mockPayload.setType("CUSTOMER_ORDER");
        mockPayload.setOrderId(1L);
        mockPayload.setStoreId(1L);
        mockPayload.setTableId(3L);
        mockPayload.setTableNumber("A03");
        mockPayload.setStatus("PENDING");
        mockPayload.setStockDeducted(true);
        mockPayload.setItems(List.of(dishItem1, dishItem2));
        mockPayload.setTotalQuantity(2);
        mockPayload.setTotalAmount(new BigDecimal("106.00"));

        mockEvent = new WaiterNotificationEvent();
        mockEvent.setId(1L);
        mockEvent.setStoreId(1L);
        mockEvent.setEventType("CUSTOMER_ORDER");
        mockEvent.setStatus("PENDING");
        mockEvent.setPayloadJson(objectMapper.writeValueAsString(mockPayload));
    }

    @Test
    @DisplayName("Feature 9: 菜品开始制作 -> 单品状态更新为 COOKING，订单状态自动推进为 CONFIRMED")
    void testDishTransitionToCooking() {
        when(notificationEventMapper.selectById(1L)).thenReturn(mockEvent);

        WaiterOrderDTO orderDTO = waiterNotificationService.updateDishStatus(1L, 101L, "COOKING", 888L);

        assertThat(orderDTO).isNotNull();
        assertThat(mockEvent.getStatus()).isEqualTo("CONFIRMED");

        CustomerOrderItemDTO updatedItem = orderDTO.getItems().stream()
                .filter(i -> i.getDishId().equals(101L))
                .findFirst().orElseThrow();
        assertThat(updatedItem.getDishStatus()).isEqualTo("COOKING");

        // 验证广播 DISH_STATUS_CHANGED
        verify(messagingTemplate).convertAndSend(eq("/topic/store/1/waiters"), any(Map.class));
    }

    @Test
    @DisplayName("Feature 9: 菜品全部上桌 -> 订单状态自动推进为 SERVED")
    void testAllDishesServedAdvancesOrderToServed() {
        when(notificationEventMapper.selectById(1L)).thenReturn(mockEvent);

        // 101L 上桌
        waiterNotificationService.updateDishStatus(1L, 101L, "SERVED", 888L);
        assertThat(mockEvent.getStatus()).isEqualTo("PENDING"); // 还有一个 102L 仍未上桌

        // 102L 也上桌
        WaiterOrderDTO finalOrder = waiterNotificationService.updateDishStatus(1L, 102L, "SERVED", 888L);

        // 所有菜品均已 SERVED，订单自动流转为 SERVED
        assertThat(mockEvent.getStatus()).isEqualTo("SERVED");
        assertThat(finalOrder.getStatus()).isEqualTo("SERVED");
    }

    @Test
    @DisplayName("Feature 9: 单品退菜 RETURNED -> 自动调用 dishService.restoreStock 回补库存")
    void testDishReturnedRestoresStock() {
        when(notificationEventMapper.selectById(1L)).thenReturn(mockEvent);

        WaiterOrderDTO res = waiterNotificationService.updateDishStatus(1L, 101L, "RETURNED", 888L);

        // 验证回补库存
        verify(dishService, times(1)).restoreStock(101L, 1);

        CustomerOrderItemDTO returnedItem = res.getItems().stream()
                .filter(i -> i.getDishId().equals(101L))
                .findFirst().orElseThrow();
        assertThat(returnedItem.getDishStatus()).isEqualTo("RETURNED");
    }

    @Test
    @DisplayName("Feature 9: 对已退菜品再次修改状态抛出 BusinessException")
    void testModifyReturnedDishThrowsException() {
        dishItem1.setDishStatus("RETURNED");
        try {
            mockEvent.setPayloadJson(objectMapper.writeValueAsString(mockPayload));
        } catch (Exception ignored) {}
        when(notificationEventMapper.selectById(1L)).thenReturn(mockEvent);

        assertThatThrownBy(() -> waiterNotificationService.updateDishStatus(1L, 101L, "COOKING", 888L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("已退菜，不可修改状态");
    }

    @Test
    @DisplayName("Feature 10: 服务员 Copilot 自然语言更新菜品出餐完成（A03剁椒鱼头已出餐）")
    void testNaturalLanguageDishReadyViaCopilot() throws Exception {
        StoreTable table = new StoreTable();
        table.setId(3L);
        table.setTableNumber("A03");
        table.setStoreId(1L);

        when(storeTableMapper.selectList(any())).thenReturn(List.of(table));
        when(notificationEventMapper.selectList(any())).thenReturn(List.of(mockEvent));
        when(notificationEventMapper.selectById(1L)).thenReturn(mockEvent);

        UserPrincipal principal = new UserPrincipal(999L, "waiter_tom", "WAITER");
        WaiterCopilotCommandRequest req = WaiterCopilotCommandRequest.builder()
                .storeId(1L)
                .commandText("A03的剁椒鱼头已出餐")
                .build();

        WaiterCopilotCommandResponse resp = waiterCopilotService.executeCommand(req, principal);

        assertThat(resp).isNotNull();
        assertThat(resp.getExecuted()).isTrue();
        assertThat(resp.getIntent()).isEqualTo("DISH_STATUS_UPDATE");
        assertThat(resp.getReply()).contains("A03");
        assertThat(resp.getReply()).contains("剁椒鱼头");
        assertThat(resp.getReply()).contains("出餐完成");

        WaiterRecommendationEventDTO updatedPayload = objectMapper.readValue(mockEvent.getPayloadJson(), WaiterRecommendationEventDTO.class);
        CustomerOrderItemDTO item = updatedPayload.getItems().stream()
                .filter(i -> i.getDishId().equals(102L))
                .findFirst().orElseThrow();
        assertThat(item.getDishStatus()).isEqualTo("READY");
    }

    @Test
    @DisplayName("Feature 10: 服务员 Copilot 自然语言更新菜品上桌（3号桌的小炒肉已上桌）")
    void testNaturalLanguageDishServedViaCopilot() throws Exception {
        StoreTable table = new StoreTable();
        table.setId(3L);
        table.setTableNumber("A03");
        table.setStoreId(1L);

        when(storeTableMapper.selectList(any())).thenReturn(List.of(table));
        when(notificationEventMapper.selectList(any())).thenReturn(List.of(mockEvent));
        when(notificationEventMapper.selectById(1L)).thenReturn(mockEvent);

        UserPrincipal principal = new UserPrincipal(999L, "waiter_tom", "WAITER");
        WaiterCopilotCommandRequest req = WaiterCopilotCommandRequest.builder()
                .storeId(1L)
                .commandText("3号桌的小炒肉已上桌")
                .build();

        WaiterCopilotCommandResponse resp = waiterCopilotService.executeCommand(req, principal);

        assertThat(resp).isNotNull();
        assertThat(resp.getExecuted()).isTrue();
        assertThat(resp.getIntent()).isEqualTo("DISH_STATUS_UPDATE");
        assertThat(resp.getReply()).contains("已上桌");

        WaiterRecommendationEventDTO updatedPayload = objectMapper.readValue(mockEvent.getPayloadJson(), WaiterRecommendationEventDTO.class);
        CustomerOrderItemDTO item = updatedPayload.getItems().stream()
                .filter(i -> i.getDishId().equals(101L))
                .findFirst().orElseThrow();
        assertThat(item.getDishStatus()).isEqualTo("SERVED");
    }
}
