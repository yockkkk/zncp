package com.example.foodrecommend.copilot;

import com.example.foodrecommend.dto.WaiterRecommendationEventDTO;
import com.example.foodrecommend.dto.copilot.CustomerCopilotChatRequest;
import com.example.foodrecommend.dto.copilot.CustomerCopilotChatResponse;
import com.example.foodrecommend.dto.copilot.CustomerCopilotIntent;
import com.example.foodrecommend.dto.copilot.ServiceCardDTO;
import com.example.foodrecommend.engine.AgentB1CustomerCopilotEngine;
import com.example.foodrecommend.entity.DiningSession;
import com.example.foodrecommend.entity.Dish;
import com.example.foodrecommend.entity.WaiterNotificationEvent;
import com.example.foodrecommend.mapper.DiningSessionMemberMapper;
import com.example.foodrecommend.mapper.DiningSessionMapper;
import com.example.foodrecommend.mapper.StoreTableMapper;
import com.example.foodrecommend.mapper.WaiterNotificationEventMapper;
import com.example.foodrecommend.service.DishService;
import com.example.foodrecommend.service.WaiterNotificationService;
import com.example.foodrecommend.service.impl.CustomerCopilotServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
public class CustomerServiceCallPersistenceTest {

    @Mock
    private AgentB1CustomerCopilotEngine copilotEngine;
    @Mock
    private DishService dishService;
    @Mock
    private WaiterNotificationService waiterNotificationService;
    @Mock
    private DiningSessionMapper diningSessionMapper;
    @Mock
    private DiningSessionMemberMapper diningSessionMemberMapper;
    @Mock
    private StoreTableMapper storeTableMapper;
    @Mock
    private WaiterNotificationEventMapper notificationEventMapper;
    @Mock
    private SimpMessagingTemplate messagingTemplate;

    @InjectMocks
    private CustomerCopilotServiceImpl customerCopilotService;

    private AgentB1CustomerCopilotEngine realEngine;

    @BeforeEach
    void setUp() {
        realEngine = new AgentB1CustomerCopilotEngine(null, null);
    }

    @Test
    @DisplayName("Engine: 识别 '帮我倒水' 生成 3 步 Action Trace 与 ServiceCardDTO")
    void testEngineDetectWaterService() {
        CustomerCopilotChatRequest request = CustomerCopilotChatRequest.builder()
                .sessionId("sess_001")
                .storeId(1L)
                .tableId(2L)
                .tableNumber("A01")
                .message("帮我倒水")
                .cart(Collections.emptyList())
                .build();

        CustomerCopilotChatResponse response = realEngine.analyze(request, Collections.emptyList(), Collections.emptyList());

        assertNotNull(response);
        assertEquals(CustomerCopilotIntent.SERVICE_ASSISTANCE.name(), response.getIntent());

        // 3 步 Action Trace 校验
        List<String> trace = response.getActionTrace();
        assertNotNull(trace);
        assertEquals(3, trace.size());
        assertTrue(trace.get(0).contains("🔍 识别需求") && trace.get(0).contains("倒水服务"));
        assertEquals("🔔 呼叫服务员: 已向值班服务员广播待办", trace.get(1));
        assertTrue(trace.get(2).contains("📍 桌面定位") && trace.get(2).contains("A01号桌"));

        // ServiceCardDTO 校验
        ServiceCardDTO card = response.getServiceCard();
        assertNotNull(card);
        assertEquals("🚰", card.getIcon());
        assertEquals("桌面专属服务", card.getTitle());
        assertEquals("PENDING", card.getStatus());
        assertEquals("服务员已接单前往", card.getStatusDesc());
        assertEquals("倒水服务", card.getServiceType());
        assertEquals("A01", card.getTableNumber());
        assertTrue(card.getSelfServiceTip().contains("茶水自助区"));
    }

    @Test
    @DisplayName("Engine: 识别 '加水', '拿纸巾', '拿筷子', '呼叫服务员', '打包' 均生成专属服务卡片")
    void testEngineDetectOtherServices() {
        List<String[]> testCases = List.of(
                new String[]{"加水", "倒水服务", "🚰"},
                new String[]{"拿纸巾", "纸巾服务", "🧻"},
                new String[]{"拿筷子", "餐具服务", "🥢"},
                new String[]{"打包", "打包服务", "🥡"},
                new String[]{"呼叫服务员", "呼叫服务员", "🔔"}
        );

        for (String[] tc : testCases) {
            String msg = tc[0];
            String expectedType = tc[1];
            String expectedIcon = tc[2];

            CustomerCopilotChatRequest req = CustomerCopilotChatRequest.builder()
                    .sessionId("sess_test")
                    .tableNumber("V02")
                    .message(msg)
                    .build();

            CustomerCopilotChatResponse res = realEngine.analyze(req, Collections.emptyList(), Collections.emptyList());
            assertNotNull(res, "Failed for msg: " + msg);
            assertEquals(CustomerCopilotIntent.SERVICE_ASSISTANCE.name(), res.getIntent());
            assertNotNull(res.getServiceCard(), "Service card should exist for: " + msg);
            assertEquals(expectedType, res.getServiceCard().getServiceType());
            assertEquals(expectedIcon, res.getServiceCard().getIcon());
            assertEquals(3, res.getActionTrace().size());
        }
    }

    @Test
    @DisplayName("Service: 顾客呼叫服务时真正落库 waiter_notification_event 并 WebSocket 广播")
    void testChatServiceCallPersistenceAndBroadcast() {
        CustomerCopilotChatRequest request = CustomerCopilotChatRequest.builder()
                .sessionId("sess_service_001")
                .storeId(1L)
                .tableId(3L)
                .tableNumber("A03")
                .message("帮我倒水")
                .build();

        ServiceCardDTO mockCard = ServiceCardDTO.builder()
                .icon("🚰")
                .title("桌面专属服务")
                .status("PENDING")
                .statusDesc("服务员已接单前往")
                .serviceType("倒水服务")
                .tableNumber("A03")
                .selfServiceTip("茶水自助区位于调料台右侧，可免费自取")
                .build();

        CustomerCopilotChatResponse mockResponse = CustomerCopilotChatResponse.builder()
                .reply("收到！已通知值班服务员前往斟水~")
                .intent(CustomerCopilotIntent.SERVICE_ASSISTANCE.name())
                .actionTrace(List.of("🔍 识别需求: 倒水服务", "🔔 呼叫服务员: 已向值班服务员广播待办", "📍 桌面定位: A03号桌（等待服务员前往）"))
                .serviceCard(mockCard)
                .build();

        when(dishService.listAvailable()).thenReturn(Collections.emptyList());
        when(copilotEngine.analyze(any(), any(), any())).thenReturn(mockResponse);

        // 模拟 insert 时设置自增 ID
        doAnswer(invocation -> {
            WaiterNotificationEvent evt = invocation.getArgument(0);
            evt.setId(999L);
            return 1;
        }).when(notificationEventMapper).insert(any(WaiterNotificationEvent.class));

        CustomerCopilotChatResponse actual = customerCopilotService.chat(request);

        assertNotNull(actual);
        assertNotNull(actual.getServiceCard());
        assertEquals(999L, actual.getServiceCard().getEventId());

        // 验证数据库插入事件
        ArgumentCaptor<WaiterNotificationEvent> eventCaptor = ArgumentCaptor.forClass(WaiterNotificationEvent.class);
        verify(notificationEventMapper, atLeastOnce()).insert(eventCaptor.capture());
        WaiterNotificationEvent inserted = eventCaptor.getValue();
        assertEquals("WAITER_CALL", inserted.getEventType());
        assertEquals("PENDING", inserted.getStatus());
        assertEquals(1L, inserted.getStoreId());
        assertEquals("sess_service_001", inserted.getSessionId());

        // 验证 WebSocket 广播
        ArgumentCaptor<WaiterRecommendationEventDTO> broadcastCaptor = ArgumentCaptor.forClass(WaiterRecommendationEventDTO.class);
        verify(messagingTemplate).convertAndSend(eq("/topic/store/1/waiters"), broadcastCaptor.capture());
        WaiterRecommendationEventDTO broadcasted = broadcastCaptor.getValue();
        assertEquals("WAITER_CALL", broadcasted.getType());
        assertEquals(999L, broadcasted.getOrderId());
        assertEquals("PENDING", broadcasted.getStatus());
        assertEquals("倒水服务", broadcasted.getServiceType());
        assertEquals("A03", broadcasted.getTableNumber());
    }

    @Test
    @DisplayName("Service: POST /service/cancel 正常更新状态为 CANCELLED 并广播取消通知")
    void testCancelServiceCallSuccessful() {
        WaiterNotificationEvent mockEvent = new WaiterNotificationEvent();
        mockEvent.setId(102L);
        mockEvent.setStoreId(1L);
        mockEvent.setSessionId("sess_service_102");
        mockEvent.setEventType("WAITER_CALL");
        mockEvent.setStatus("PENDING");
        mockEvent.setPayloadJson("{\"orderId\":102,\"type\":\"WAITER_CALL\",\"status\":\"PENDING\",\"tableNumber\":\"A02\",\"serviceType\":\"倒水服务\"}");

        when(notificationEventMapper.selectById(102L)).thenReturn(mockEvent);

        Map<String, Object> params = new HashMap<>();
        params.put("eventId", "102");
        params.put("sessionId", "sess_service_102");
        params.put("storeId", 1L);

        Map<String, Object> result = customerCopilotService.cancelServiceCall(params);

        assertNotNull(result);
        assertEquals("CANCELLED", result.get("status"));
        assertEquals("102", result.get("eventId"));
        assertEquals("服务呼叫已取消", result.get("message"));

        // 验证数据库更新为 CANCELLED
        ArgumentCaptor<WaiterNotificationEvent> updateCaptor = ArgumentCaptor.forClass(WaiterNotificationEvent.class);
        verify(notificationEventMapper).updateById(updateCaptor.capture());
        assertEquals("CANCELLED", updateCaptor.getValue().getStatus());

        // 验证广播 WAITER_CALL_CANCEL
        ArgumentCaptor<WaiterRecommendationEventDTO> cancelNoticeCaptor = ArgumentCaptor.forClass(WaiterRecommendationEventDTO.class);
        verify(messagingTemplate).convertAndSend(eq("/topic/store/1/waiters"), cancelNoticeCaptor.capture());
        assertEquals("WAITER_CALL_CANCEL", cancelNoticeCaptor.getValue().getType());
        assertEquals("CANCELLED", cancelNoticeCaptor.getValue().getStatus());
    }

    @Test
    @DisplayName("Service: 取消服务呼叫在 ID 找不到时幂等返回 CANCELLED")
    void testCancelServiceCallIdempotentWhenNotFound() {
        when(notificationEventMapper.selectById(888L)).thenReturn(null);

        Map<String, Object> params = new HashMap<>();
        params.put("eventId", 888L);
        params.put("sessionId", "unknown_sess");

        Map<String, Object> result = customerCopilotService.cancelServiceCall(params);

        assertNotNull(result);
        assertEquals("CANCELLED", result.get("status"));
        assertEquals("888", result.get("eventId"));
    }

    @Test
    @DisplayName("Security: 顾客端会话隔离 - 非就餐会话成员 openid 拒绝调用并抛出 BusinessException")
    void testChatSessionMemberIsolation_rejectsUnauthorizedOpenid() {
        CustomerCopilotChatRequest request = CustomerCopilotChatRequest.builder()
                .sessionId("sess_table_999")
                .openid("unauthorized_stranger_openid")
                .storeId(1L)
                .message("帮我查一下这桌账单")
                .build();

        when(diningSessionMemberMapper.selectCount(any())).thenReturn(0L);

        com.example.foodrecommend.common.BusinessException ex = assertThrows(
                com.example.foodrecommend.common.BusinessException.class,
                () -> customerCopilotService.chat(request)
        );
        assertTrue(ex.getMessage().contains("openid is not a member of this session"));
        verifyNoInteractions(copilotEngine);
    }

    @Test
    @DisplayName("M1 Feature 6: 顾客催单自然语言指令触发 STOMP DISH_RUSH 广播至 /topic/store/{storeId}/waiters")
    void testChatUrgeDish_broadcastsDishRushEvent() {
        CustomerCopilotChatRequest request = CustomerCopilotChatRequest.builder()
                .sessionId("sess_rush_001")
                .openid("openid_rush_user")
                .storeId(1L)
                .tableId(5L)
                .tableNumber("B05")
                .message("催一下菜品，后厨做好了吗？快点上菜")
                .build();

        DiningSession mockSession = new DiningSession();
        mockSession.setId("sess_rush_001");
        mockSession.setStoreId(1L);
        mockSession.setTableId(5L);

        when(diningSessionMemberMapper.selectCount(any())).thenReturn(1L);
        when(diningSessionMapper.selectById("sess_rush_001")).thenReturn(mockSession);

        com.example.foodrecommend.dto.WaiterOrderDTO orderDTO = new com.example.foodrecommend.dto.WaiterOrderDTO();
        orderDTO.setId(777L);
        orderDTO.setStatus("CONFIRMED");
        when(waiterNotificationService.listOrdersBySessionId("sess_rush_001")).thenReturn(List.of(orderDTO));

        CustomerCopilotChatResponse mockResponse = CustomerCopilotChatResponse.builder()
                .intent("ORDER_STATUS_QUERY")
                .reply("已为您向后厨服务台加急催促出餐，请您稍候片刻~")
                .build();
        when(copilotEngine.analyze(any(), any(), any())).thenReturn(mockResponse);

        CustomerCopilotChatResponse actual = customerCopilotService.chat(request);
        assertNotNull(actual);

        ArgumentCaptor<com.example.foodrecommend.dto.copilot.WaiterRealtimeEventDTO> rushCaptor =
                ArgumentCaptor.forClass(com.example.foodrecommend.dto.copilot.WaiterRealtimeEventDTO.class);
        verify(messagingTemplate).convertAndSend(eq("/topic/store/1/waiters"), rushCaptor.capture());

        com.example.foodrecommend.dto.copilot.WaiterRealtimeEventDTO sent = rushCaptor.getValue();
        assertEquals("DISH_RUSH", sent.getType());
        assertEquals("B05", sent.getTableNumber());
        assertEquals(777L, sent.getOrderId());
        assertNotNull(sent.getTimestamp());
        assertTrue(sent.getMessage().contains("催单"));
    }
}

