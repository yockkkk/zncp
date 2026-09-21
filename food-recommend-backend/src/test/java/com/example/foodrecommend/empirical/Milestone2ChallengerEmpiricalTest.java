package com.example.foodrecommend.empirical;

import com.example.foodrecommend.dto.CustomerOrderItemDTO;
import com.example.foodrecommend.dto.WaiterOrderDTO;
import com.example.foodrecommend.dto.WaiterRecommendationEventDTO;
import com.example.foodrecommend.dto.copilot.CustomerCartItemDTO;
import com.example.foodrecommend.dto.copilot.CustomerCopilotChatRequest;
import com.example.foodrecommend.dto.copilot.CustomerCopilotChatResponse;
import com.example.foodrecommend.dto.copilot.CustomerCopilotIntent;
import com.example.foodrecommend.dto.copilot.ServiceCardDTO;
import com.example.foodrecommend.engine.AgentB1CustomerCopilotEngine;
import com.example.foodrecommend.entity.Dish;
import com.example.foodrecommend.entity.WaiterNotificationEvent;
import com.example.foodrecommend.mapper.DiningSessionMapper;
import com.example.foodrecommend.mapper.StoreTableMapper;
import com.example.foodrecommend.mapper.WaiterNotificationEventMapper;
import com.example.foodrecommend.service.DishService;
import com.example.foodrecommend.service.WaiterNotificationService;
import com.example.foodrecommend.service.impl.CustomerCopilotServiceImpl;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Challenger M2-1: Empirical Adversarial Verification Suite
 * Verifies backend service call persistence, intent classification precision,
 * false-positive immunity on food names containing "水", and cancellation robustness.
 */
@ExtendWith(MockitoExtension.class)
public class Milestone2ChallengerEmpiricalTest {

    @Mock
    private AgentB1CustomerCopilotEngine copilotEngine;
    @Mock
    private DishService dishService;
    @Mock
    private WaiterNotificationService waiterNotificationService;
    @Mock
    private DiningSessionMapper diningSessionMapper;
    @Mock
    private StoreTableMapper storeTableMapper;
    @Mock
    private WaiterNotificationEventMapper notificationEventMapper;
    @Mock
    private SimpMessagingTemplate messagingTemplate;

    @InjectMocks
    private CustomerCopilotServiceImpl customerCopilotService;

    private AgentB1CustomerCopilotEngine realEngine;
    private ObjectMapper objectMapper;
    private List<Dish> availableDishes;

    @BeforeEach
    void setUp() {
        realEngine = new AgentB1CustomerCopilotEngine(null, null);
        objectMapper = new ObjectMapper();

        // Standard test dishes
        availableDishes = List.of(
                createDish(14L, "水煮鱼", "川湘菜", new BigDecimal("48.00")),
                createDish(15L, "水煮牛肉", "川湘菜", new BigDecimal("46.00")),
                createDish(47L, "柠檬薄荷水", "饮品", new BigDecimal("10.00")),
                createDish(48L, "酸奶水果碗", "甜品", new BigDecimal("22.00")),
                createDish(49L, "水果沙拉", "凉菜", new BigDecimal("20.00")),
                createDish(73L, "口水鸡", "川湘菜", new BigDecimal("32.00")),
                createDish(153L, "精品五花肉", "家常菜", new BigDecimal("38.00")),
                createDish(154L, "米饭", "主食", new BigDecimal("2.00"))
        );
    }

    private Dish createDish(Long id, String name, String category, BigDecimal price) {
        Dish d = new Dish();
        d.setId(id);
        d.setName(name);
        d.setCategory(category);
        d.setPrice(price);
        d.setStatus(1);
        return d;
    }

    // =========================================================================
    // 1. POSITIVE VERIFICATION: Service calls generate ServiceCardDTO & persist
    // =========================================================================
    @Nested
    @DisplayName("1. Positive Verification: Physical Service Calls")
    class PositiveServiceCallTests {

        @ParameterizedTest(name = "Message ''{0}'' triggers serviceType ''{1}'' with icon ''{2}''")
        @CsvSource({
                "帮我倒水, 倒水服务, 🚰",
                "加水, 倒水服务, 🚰",
                "拿筷子, 餐具服务, 🥢",
                "呼叫服务员, 呼叫服务员, 🔔",
                "拿纸巾, 纸巾服务, 🧻",
                "打包, 打包服务, 🥡"
        })
        @DisplayName("Engine: Positives generate SERVICE_ASSISTANCE, 3-step action trace and ServiceCardDTO")
        void testEngineGeneratesServiceCardAndActionTrace(String message, String expectedType, String expectedIcon) {
            CustomerCopilotChatRequest req = CustomerCopilotChatRequest.builder()
                    .sessionId("sess_pos_001")
                    .storeId(1L)
                    .tableId(10L)
                    .tableNumber("A02")
                    .message(message)
                    .cart(Collections.emptyList())
                    .build();

            CustomerCopilotChatResponse response = realEngine.analyze(req, availableDishes, Collections.emptyList());

            assertNotNull(response, "Response must not be null for: " + message);
            assertEquals(CustomerCopilotIntent.SERVICE_ASSISTANCE.name(), response.getIntent());

            // Check 3-step Action Trace
            List<String> trace = response.getActionTrace();
            assertNotNull(trace);
            assertEquals(3, trace.size());
            assertTrue(trace.get(0).startsWith("🔍 识别需求: " + expectedType));
            assertEquals("🔔 呼叫服务员: 已向值班服务员广播待办", trace.get(1));
            assertTrue(trace.get(2).startsWith("📍 桌面定位: A02号桌"));

            // Check ServiceCardDTO
            ServiceCardDTO card = response.getServiceCard();
            assertNotNull(card, "Service card must be populated for: " + message);
            assertEquals(expectedType, card.getServiceType());
            assertEquals(expectedIcon, card.getIcon());
            assertEquals("桌面专属服务", card.getTitle());
            assertEquals("PENDING", card.getStatus());
            assertEquals("服务员已接单前往", card.getStatusDesc());
            assertEquals("A02", card.getTableNumber());
            assertNotNull(card.getSelfServiceTip());
        }

        @Test
        @DisplayName("Service: Positives actually insert into waiter_notification_event and broadcast to STOMP")
        void testChatPersistsToWaiterNotificationEvent() {
            CustomerCopilotChatRequest req = CustomerCopilotChatRequest.builder()
                    .sessionId("sess_persist_01")
                    .openid("member_openid_persist_01")
                    .storeId(2L)
                    .tableId(5L)
                    .tableNumber("V01")
                    .message("帮我倒水")
                    .build();

            ServiceCardDTO mockCard = ServiceCardDTO.builder()
                    .icon("🚰")
                    .title("桌面专属服务")
                    .status("PENDING")
                    .statusDesc("服务员已接单前往")
                    .serviceType("倒水服务")
                    .tableNumber("V01")
                    .selfServiceTip("茶水自助区位于调料台右侧，可免费自取")
                    .build();

            CustomerCopilotChatResponse mockResponse = CustomerCopilotChatResponse.builder()
                    .reply("收到！已通知服务员~")
                    .intent(CustomerCopilotIntent.SERVICE_ASSISTANCE.name())
                    .serviceCard(mockCard)
                    .actionTrace(List.of("step1", "step2", "step3"))
                    .build();

            when(dishService.listAvailable()).thenReturn(availableDishes);
            when(copilotEngine.analyze(any(), any(), any())).thenReturn(mockResponse);

            doAnswer(inv -> {
                WaiterNotificationEvent evt = inv.getArgument(0);
                evt.setId(505L);
                return 1;
            }).when(notificationEventMapper).insert(any(WaiterNotificationEvent.class));

            CustomerCopilotChatResponse result = customerCopilotService.chat(req);

            assertNotNull(result);
            assertNotNull(result.getServiceCard());
            assertEquals(505L, result.getServiceCard().getEventId());

            // Verify database insert
            ArgumentCaptor<WaiterNotificationEvent> eventCaptor = ArgumentCaptor.forClass(WaiterNotificationEvent.class);
            verify(notificationEventMapper, atLeastOnce()).insert(eventCaptor.capture());
            WaiterNotificationEvent inserted = eventCaptor.getValue();
            assertEquals("WAITER_CALL", inserted.getEventType());
            assertEquals("PENDING", inserted.getStatus());
            assertEquals(2L, inserted.getStoreId());
            assertEquals("sess_persist_01", inserted.getSessionId());

            // Verify STOMP broadcast
            ArgumentCaptor<WaiterRecommendationEventDTO> broadcastCaptor = ArgumentCaptor.forClass(WaiterRecommendationEventDTO.class);
            verify(messagingTemplate).convertAndSend(eq("/topic/store/2/waiters"), broadcastCaptor.capture());
            WaiterRecommendationEventDTO sent = broadcastCaptor.getValue();
            assertEquals("WAITER_CALL", sent.getType());
            assertEquals(505L, sent.getOrderId());
            assertEquals("PENDING", sent.getStatus());
            assertEquals("倒水服务", sent.getServiceType());
            assertEquals("V01", sent.getTableNumber());
        }
    }

    // =========================================================================
    // 2. NEGATIVE VERIFICATION: Food names with "水" MUST NOT trigger WAITER_CALL
    // =========================================================================
    @Nested
    @DisplayName("2. Negative Verification: Food names containing '水'")
    class NegativeFoodNamesTests {

        @ParameterizedTest(name = "Message ''{0}'' must NOT trigger SERVICE_ASSISTANCE")
        @ValueSource(strings = {
                "水煮牛肉",
                "水果沙拉",
                "水饺",
                "糖水",
                "水煮鱼",
                "水煮肉片",
                "水果拼盘",
                "红豆糖水",
                "三鲜水饺",
                "加一份水煮牛肉",
                "来份水煮鱼",
                "点一份水果沙拉",
                "退一份水煮牛肉",
                "水煮鱼多少钱"
        })
        @DisplayName("Engine: Dishes containing '水煮', '水果', '水饺', '糖水' do NOT falsely trigger SERVICE_ASSISTANCE")
        void testNegativesDoNotTriggerServiceAssistance(String message) {
            CustomerCopilotChatRequest req = CustomerCopilotChatRequest.builder()
                    .sessionId("sess_neg_001")
                    .storeId(1L)
                    .tableId(1L)
                    .tableNumber("A01")
                    .message(message)
                    .cart(Collections.emptyList())
                    .build();

            CustomerCopilotChatResponse response = realEngine.analyze(req, availableDishes, Collections.emptyList());

            assertNotNull(response);
            assertNotEquals(CustomerCopilotIntent.SERVICE_ASSISTANCE.name(), response.getIntent(),
                    "Food query '" + message + "' must NOT be classified as SERVICE_ASSISTANCE!");
            assertNull(response.getServiceCard(),
                    "Food query '" + message + "' must NOT generate ServiceCardDTO!");
        }

        @Test
        @DisplayName("Service: Negative food query '水煮牛肉' never inserts WAITER_CALL into database")
        void testNegativeFoodQueryNeverInsertsWaiterCall() {
            CustomerCopilotChatRequest req = CustomerCopilotChatRequest.builder()
                    .sessionId("sess_neg_service")
                    .openid("member_openid_neg_service")
                    .storeId(1L)
                    .tableId(1L)
                    .tableNumber("A01")
                    .message("来一份水煮牛肉")
                    .cart(Collections.emptyList())
                    .build();

            CustomerCopilotChatResponse foodResponse = CustomerCopilotChatResponse.builder()
                    .reply("已为您找到水煮牛肉并加入购物车~")
                    .intent(CustomerCopilotIntent.CART_MUTATION.name())
                    .serviceCard(null) // No service card
                    .build();

            when(dishService.listAvailable()).thenReturn(availableDishes);
            when(copilotEngine.analyze(any(), any(), any())).thenReturn(foodResponse);

            CustomerCopilotChatResponse result = customerCopilotService.chat(req);

            assertNotNull(result);
            assertNull(result.getServiceCard());
            verify(notificationEventMapper, never()).insert(any(WaiterNotificationEvent.class));
            verify(messagingTemplate, never()).convertAndSend(anyString(), any(Object.class));
        }
    }

    // =========================================================================
    // 3. ADVERSARIAL EDGE CASE MINING: Boundary testing on food names
    // =========================================================================
    @Nested
    @DisplayName("3. Adversarial Edge Case Mining: Food Names and Ambiguities")
    class AdversarialEdgeCaseTests {

        @Test
        @DisplayName("Adversarial: Test whether '口水鸡' or '加一份口水鸡' falsely triggers water service")
        void testKouShuiChickenEdgeCase() {
            // "口水鸡" contains "水", length is 3, doesn't contain "水煮" / "水果" / "水饺" / "糖水"
            CustomerCopilotChatRequest reqDirect = CustomerCopilotChatRequest.builder()
                    .sessionId("sess_edge_001")
                    .message("口水鸡")
                    .cart(Collections.emptyList())
                    .build();

            CustomerCopilotChatResponse resDirect = realEngine.analyze(reqDirect, availableDishes, Collections.emptyList());
            System.out.println("[Adversarial Observation] Query '口水鸡' -> intent=" + resDirect.getIntent() +
                    ", hasServiceCard=" + (resDirect.getServiceCard() != null));

            CustomerCopilotChatRequest reqAdd = CustomerCopilotChatRequest.builder()
                    .sessionId("sess_edge_002")
                    .message("加一份口水鸡")
                    .cart(Collections.emptyList())
                    .build();

            CustomerCopilotChatResponse resAdd = realEngine.analyze(reqAdd, availableDishes, Collections.emptyList());
            System.out.println("[Adversarial Observation] Query '加一份口水鸡' -> intent=" + resAdd.getIntent() +
                    ", hasServiceCard=" + (resAdd.getServiceCard() != null));

            // Document the exact behavior observed
            boolean kouShuiChickenFalselyTriggered = (resDirect.getServiceCard() != null) || (resAdd.getServiceCard() != null);
            System.out.println("[Adversarial Verdict] KouShuiChicken falsely triggered water call: " + kouShuiChickenFalselyTriggered);
        }

        @Test
        @DisplayName("Adversarial: Test whether drink '柠檬薄荷水' falsely triggers physical water service")
        void testLemonMintWaterEdgeCase() {
            CustomerCopilotChatRequest reqDrink = CustomerCopilotChatRequest.builder()
                    .sessionId("sess_edge_003")
                    .message("加一份柠檬薄荷水")
                    .cart(Collections.emptyList())
                    .build();

            CustomerCopilotChatResponse resDrink = realEngine.analyze(reqDrink, availableDishes, Collections.emptyList());
            System.out.println("[Adversarial Observation] Query '加一份柠檬薄荷水' -> intent=" + resDrink.getIntent() +
                    ", hasServiceCard=" + (resDrink.getServiceCard() != null));
        }

        @Test
        @DisplayName("Adversarial: Test whether bowl dish '酸奶水果碗' falsely triggers tableware assistance")
        void testSuanNaiFruitBowlTablewareEdgeCase() {
            CustomerCopilotChatRequest reqBowl = CustomerCopilotChatRequest.builder()
                    .sessionId("sess_edge_005")
                    .message("酸奶水果碗")
                    .cart(Collections.emptyList())
                    .build();

            CustomerCopilotChatResponse resBowl = realEngine.analyze(reqBowl, availableDishes, Collections.emptyList());
            System.out.println("[Adversarial Observation] Query '酸奶水果碗' -> intent=" + resBowl.getIntent() +
                    ", hasServiceCard=" + (resBowl.getServiceCard() != null) +
                    ", serviceType=" + (resBowl.getServiceCard() != null ? resBowl.getServiceCard().getServiceType() : "none"));

            CustomerCopilotChatRequest reqAddBowl = CustomerCopilotChatRequest.builder()
                    .sessionId("sess_edge_006")
                    .message("加一份酸奶水果碗")
                    .cart(Collections.emptyList())
                    .build();

            CustomerCopilotChatResponse resAddBowl = realEngine.analyze(reqAddBowl, availableDishes, Collections.emptyList());
            System.out.println("[Adversarial Observation] Query '加一份酸奶水果碗' -> intent=" + resAddBowl.getIntent() +
                    ", hasServiceCard=" + (resAddBowl.getServiceCard() != null));
        }

        @Test
        @DisplayName("Adversarial: Mixed utterance with water dish and water request")
        void testMixedUtterance() {
            CustomerCopilotChatRequest req = CustomerCopilotChatRequest.builder()
                    .sessionId("sess_edge_004")
                    .message("先给我上一杯水，另外水煮鱼加微辣")
                    .cart(Collections.emptyList())
                    .build();

            CustomerCopilotChatResponse res = realEngine.analyze(req, availableDishes, Collections.emptyList());
            System.out.println("[Adversarial Observation] Query '先给我上一杯水，另外水煮鱼加微辣' -> intent=" + res.getIntent());
        }
    }

    // =========================================================================
    // 4. CANCELLATION ENDPOINT: State transition, idempotence & error resilience
    // =========================================================================
    @Nested
    @DisplayName("4. Cancellation Endpoint Robustness & Concurrency")
    class CancellationRobustnessTests {

        @Test
        @DisplayName("Cancel: Normal flow marks PENDING -> CANCELLED in DB & payloadJson, broadcasts STOMP")
        void testCancelServiceCallNormal() {
            WaiterNotificationEvent mockEvt = new WaiterNotificationEvent();
            mockEvt.setId(201L);
            mockEvt.setStoreId(1L);
            mockEvt.setSessionId("sess_cancel_201");
            mockEvt.setEventType("WAITER_CALL");
            mockEvt.setStatus("PENDING");
            mockEvt.setPayloadJson("{\"orderId\":201,\"type\":\"WAITER_CALL\",\"status\":\"PENDING\",\"tableNumber\":\"A01\",\"serviceType\":\"倒水服务\"}");

            when(notificationEventMapper.selectById(201L)).thenReturn(mockEvt);

            Map<String, Object> params = Map.of(
                    "eventId", 201L,
                    "sessionId", "sess_cancel_201",
                    "storeId", 1L,
                    "tableNumber", "A01"
            );

            Map<String, Object> res = customerCopilotService.cancelServiceCall(params);

            assertNotNull(res);
            assertEquals("CANCELLED", res.get("status"));
            assertEquals("201", res.get("eventId"));
            assertEquals("服务呼叫已取消", res.get("message"));

            // Verify DB update
            ArgumentCaptor<WaiterNotificationEvent> captor = ArgumentCaptor.forClass(WaiterNotificationEvent.class);
            verify(notificationEventMapper).updateById(captor.capture());
            WaiterNotificationEvent updated = captor.getValue();
            assertEquals("CANCELLED", updated.getStatus());
            assertTrue(updated.getPayloadJson().contains("\"status\":\"CANCELLED\""));

            // Verify STOMP broadcast
            ArgumentCaptor<WaiterRecommendationEventDTO> stompCaptor = ArgumentCaptor.forClass(WaiterRecommendationEventDTO.class);
            verify(messagingTemplate).convertAndSend(eq("/topic/store/1/waiters"), stompCaptor.capture());
            WaiterRecommendationEventDTO stompEvt = stompCaptor.getValue();
            assertEquals("WAITER_CALL_CANCEL", stompEvt.getType());
            assertEquals("CANCELLED", stompEvt.getStatus());
            assertEquals(201L, stompEvt.getOrderId());
            assertEquals("A01", stompEvt.getTableNumber());
        }

        @Test
        @DisplayName("Cancel: Repeat cancel on already CANCELLED event succeeds idempotently")
        void testCancelServiceCallRepeatIdempotence() {
            WaiterNotificationEvent mockEvt = new WaiterNotificationEvent();
            mockEvt.setId(202L);
            mockEvt.setStoreId(1L);
            mockEvt.setSessionId("sess_cancel_202");
            mockEvt.setEventType("WAITER_CALL");
            mockEvt.setStatus("CANCELLED"); // Already cancelled
            mockEvt.setPayloadJson("{\"orderId\":202,\"type\":\"WAITER_CALL\",\"status\":\"CANCELLED\",\"tableNumber\":\"A03\"}");

            when(notificationEventMapper.selectById(202L)).thenReturn(mockEvt);

            Map<String, Object> params = Map.of(
                    "eventId", "202",
                    "sessionId", "sess_cancel_202"
            );

            // Repeat cancel call
            Map<String, Object> res = customerCopilotService.cancelServiceCall(params);

            assertNotNull(res);
            assertEquals("CANCELLED", res.get("status"));
            assertEquals("202", res.get("eventId"));
            verify(notificationEventMapper).updateById(any(WaiterNotificationEvent.class));
        }

        @ParameterizedTest(name = "Prefix ''{0}'' should be parsed to numeric ID 303")
        @ValueSource(strings = {"303", "evt_303", "evt_call_303", "  303  "})
        @DisplayName("Cancel: Event IDs with string prefixes (evt_, evt_call_) are cleanly normalized")
        void testCancelServiceCallPrefixParsing(String rawEventId) {
            WaiterNotificationEvent mockEvt = new WaiterNotificationEvent();
            mockEvt.setId(303L);
            mockEvt.setStoreId(1L);
            mockEvt.setSessionId("sess_prefix");
            mockEvt.setStatus("PENDING");
            mockEvt.setPayloadJson("{\"orderId\":303,\"status\":\"PENDING\"}");

            when(notificationEventMapper.selectById(303L)).thenReturn(mockEvt);

            Map<String, Object> params = new HashMap<>();
            params.put("eventId", rawEventId);

            Map<String, Object> res = customerCopilotService.cancelServiceCall(params);

            assertNotNull(res);
            assertEquals("CANCELLED", res.get("status"));
            assertEquals("303", res.get("eventId"));
        }

        @Test
        @DisplayName("Cancel: Non-existent ID returns CANCELLED gracefully without throwing exception")
        void testCancelServiceCallNonExistentIdGraceful() {
            when(notificationEventMapper.selectById(999999L)).thenReturn(null);

            Map<String, Object> params = Map.of(
                    "eventId", 999999L,
                    "sessionId", "ghost_session"
            );

            Map<String, Object> res = customerCopilotService.cancelServiceCall(params);

            assertNotNull(res);
            assertEquals("CANCELLED", res.get("status"));
            assertEquals("999999", res.get("eventId"));
            assertEquals("服务呼叫已取消", res.get("message"));
        }

        @Test
        @DisplayName("Cancel: Null or empty eventId falls back to finding latest PENDING event by sessionId")
        void testCancelServiceCallFallbackToSessionId() {
            WaiterNotificationEvent mockEvt = new WaiterNotificationEvent();
            mockEvt.setId(404L);
            mockEvt.setStoreId(1L);
            mockEvt.setSessionId("sess_fallback_404");
            mockEvt.setStatus("PENDING");
            mockEvt.setPayloadJson("{\"orderId\":404,\"status\":\"PENDING\",\"tableNumber\":\"V02\"}");

            when(notificationEventMapper.selectOne(any())).thenReturn(mockEvt);

            Map<String, Object> params = new HashMap<>();
            params.put("eventId", null);
            params.put("sessionId", "sess_fallback_404");

            Map<String, Object> res = customerCopilotService.cancelServiceCall(params);

            assertNotNull(res);
            assertEquals("CANCELLED", res.get("status"));
            assertEquals("404", res.get("eventId"));
            verify(notificationEventMapper).updateById(mockEvt);
        }

        @Test
        @DisplayName("Cancel: Concurrency stress testing multiple cancel invocations")
        void testConcurrentCancellations() throws InterruptedException, ExecutionException {
            int threadCount = 10;
            ExecutorService executor = Executors.newFixedThreadPool(threadCount);
            CountDownLatch latch = new CountDownLatch(1);

            WaiterNotificationEvent sharedEvt = new WaiterNotificationEvent();
            sharedEvt.setId(777L);
            sharedEvt.setStoreId(1L);
            sharedEvt.setSessionId("sess_concurrent");
            sharedEvt.setStatus("PENDING");
            sharedEvt.setPayloadJson("{\"orderId\":777,\"status\":\"PENDING\",\"tableNumber\":\"A01\"}");

            when(notificationEventMapper.selectById(777L)).thenReturn(sharedEvt);

            List<Future<Map<String, Object>>> futures = new ArrayList<>();
            for (int i = 0; i < threadCount; i++) {
                final int idx = i;
                futures.add(executor.submit(() -> {
                    latch.await();
                    Map<String, Object> p = new HashMap<>();
                    p.put("eventId", 777L);
                    p.put("sessionId", "sess_concurrent");
                    return customerCopilotService.cancelServiceCall(p);
                }));
            }

            latch.countDown(); // Fire all threads simultaneously

            for (Future<Map<String, Object>> f : futures) {
                Map<String, Object> res = f.get();
                assertNotNull(res);
                assertEquals("CANCELLED", res.get("status"));
                assertEquals("777", res.get("eventId"));
            }

            executor.shutdown();
            assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS));
        }
    }
}
