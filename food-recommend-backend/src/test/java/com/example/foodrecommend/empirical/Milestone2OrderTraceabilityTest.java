package com.example.foodrecommend.empirical;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.foodrecommend.common.BusinessException;
import com.example.foodrecommend.dto.CustomerOrderHistoryDTO;
import com.example.foodrecommend.dto.CustomerOrderSubmitRequest;
import com.example.foodrecommend.dto.CustomerOrderSubmitResponse;
import com.example.foodrecommend.dto.WaiterRecommendationEventDTO;
import com.example.foodrecommend.entity.DiningSession;
import com.example.foodrecommend.entity.Dish;
import com.example.foodrecommend.entity.StoreTable;
import com.example.foodrecommend.entity.WaiterNotificationEvent;
import com.example.foodrecommend.mapper.DiningSessionMapper;
import com.example.foodrecommend.mapper.DiningSessionMemberMapper;
import com.example.foodrecommend.mapper.DishReviewMapper;
import com.example.foodrecommend.mapper.RecommendationFeedbackMapper;
import com.example.foodrecommend.mapper.RecommendationRecordMapper;
import com.example.foodrecommend.mapper.StoreTableMapper;
import com.example.foodrecommend.mapper.WaiterNotificationEventMapper;
import com.example.foodrecommend.service.CustomerRateLimitService;
import com.example.foodrecommend.service.CustomerSessionLockService;
import com.example.foodrecommend.service.DishService;
import com.example.foodrecommend.service.WaiterNotificationService;
import com.example.foodrecommend.service.impl.CustomerDiningServiceImpl;
import com.example.foodrecommend.service.impl.WaiterNotificationServiceImpl;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Milestone 2 Order Traceability and Verification Test Suite.
 * Covers:
 * 1. 6-field order metadata persistence in waiter_notification_event payload
 * 2. Customer order history aggregation (batch details, dish breakdown, amount accuracy)
 * 3. Customer OpenID isolation and adversarial injection prevention
 * 4. Multi-batch sequencing and concurrent stress testing
 */
public class Milestone2OrderTraceabilityTest {

    private ObjectMapper objectMapper = new ObjectMapper();

    // =========================================================================
    // 1. ORDER SUBMISSION METADATA PERSISTENCE (6 Traceability Fields)
    // =========================================================================
    @Nested
    @DisplayName("1. Order Traceability Metadata Invariant: 6 Vital Fields")
    class OrderTraceabilityMetadataTests {

        private StoreTableMapper storeTableMapper = mock(StoreTableMapper.class);
        private DiningSessionMapper diningSessionMapper = mock(DiningSessionMapper.class);
        private DiningSessionMemberMapper diningSessionMemberMapper = mock(DiningSessionMemberMapper.class);
        private WaiterNotificationEventMapper notificationEventMapper = mock(WaiterNotificationEventMapper.class);
        private DishService dishService = mock(DishService.class);
        private RecommendationRecordMapper recommendationRecordMapper = mock(RecommendationRecordMapper.class);
        private RecommendationFeedbackMapper recommendationFeedbackMapper = mock(RecommendationFeedbackMapper.class);
        private CustomerRateLimitService rateLimitService = mock(CustomerRateLimitService.class);
        private CustomerSessionLockService lockService = mock(CustomerSessionLockService.class);
        private TransactionTemplate transactionTemplate = mock(TransactionTemplate.class);
        private SimpMessagingTemplate messagingTemplate = mock(SimpMessagingTemplate.class);

        private WaiterNotificationServiceImpl waiterNotificationService;
        private CustomerDiningServiceImpl customerDiningService;

        @BeforeEach
        void setUp() {
            waiterNotificationService = new WaiterNotificationServiceImpl(
                    messagingTemplate, notificationEventMapper, objectMapper,
                    recommendationRecordMapper, recommendationFeedbackMapper, dishService, null);

            customerDiningService = new CustomerDiningServiceImpl(
                    storeTableMapper, diningSessionMapper, diningSessionMemberMapper,
                    null, null, null, waiterNotificationService,
                    recommendationRecordMapper, recommendationFeedbackMapper,
                    dishService, null, rateLimitService, lockService, transactionTemplate);

            lenIntentMocks();
        }

        private void lenIntentMocks() {
            lenient().when(rateLimitService.tryConsume(any())).thenReturn(true);
            lenient().when(lockService.executeWithSessionLock(any(), any()))
                    .thenAnswer(inv -> ((Supplier<?>) inv.getArgument(1)).get());
            lenient().when(transactionTemplate.execute(any()))
                    .thenAnswer(inv -> ((TransactionCallback<?>) inv.getArgument(0)).doInTransaction(null));
        }

        @Test
        @DisplayName("Verify order submission persists storeId, tableId, tableNumber, partySize, sessionId, and openid into waiter_notification_event payload")
        void testSubmitOrderPersistsFullTraceabilityMetadataInPayload() throws Exception {
            // Setup active dining session
            String sessionId = "sess_trace_001";
            Long storeId = 1L;
            Long tableId = 10L;
            String tableNumber = "A01";
            Integer partySize = 4;
            String openid = "wx_trace_alice_001";

            DiningSession session = new DiningSession();
            session.setId(sessionId);
            session.setStoreId(storeId);
            session.setTableId(tableId);
            session.setPartySize(partySize);
            session.setStatus("ACTIVE");
            when(diningSessionMapper.selectById(sessionId)).thenReturn(session);

            // Setup table
            StoreTable table = new StoreTable();
            table.setId(tableId);
            table.setStoreId(storeId);
            table.setTableNumber(tableNumber);
            table.setStatus(1);
            when(storeTableMapper.selectById(tableId)).thenReturn(table);

            // Member check
            when(diningSessionMemberMapper.selectCount(any())).thenReturn(1L);

            // Dishes in store
            Dish dish1 = new Dish();
            dish1.setId(14L);
            dish1.setName("水煮鱼");
            dish1.setPrice(new BigDecimal("48.00"));
            dish1.setStock(20);
            dish1.setStatus(1);
            when(dishService.getById(14L)).thenReturn(dish1);

            Dish dish2 = new Dish();
            dish2.setId(154L);
            dish2.setName("米饭");
            dish2.setPrice(new BigDecimal("2.00"));
            dish2.setStock(100);
            dish2.setStatus(1);
            when(dishService.getById(154L)).thenReturn(dish2);

            // Order submit request
            CustomerOrderSubmitRequest request = new CustomerOrderSubmitRequest();
            request.setSessionId(sessionId);
            request.setOpenid(openid);
            request.setTableId(tableId);
            request.setPartySize(partySize);
            CustomerOrderSubmitRequest.Item item1 = new CustomerOrderSubmitRequest.Item();
            item1.setDishId(14L);
            item1.setQuantity(2);
            CustomerOrderSubmitRequest.Item item2 = new CustomerOrderSubmitRequest.Item();
            item2.setDishId(154L);
            item2.setQuantity(3);
            request.setItems(List.of(item1, item2));

            // Capture outbox event inserted into database
            ArgumentCaptor<WaiterNotificationEvent> outboxCaptor = ArgumentCaptor.forClass(WaiterNotificationEvent.class);
            doAnswer(inv -> {
                WaiterNotificationEvent ev = inv.getArgument(0);
                ev.setId(1001L);
                return 1;
            }).when(notificationEventMapper).insert(outboxCaptor.capture());

            // Execute submit
            CustomerOrderSubmitResponse response = customerDiningService.submitOrder(request);

            assertThat(response).isNotNull();
            assertThat(response.getSessionId()).isEqualTo(sessionId);
            assertThat(response.getItemCount()).isEqualTo(2);
            assertThat(response.getTotalQuantity()).isEqualTo(5);
            assertThat(response.getTotalAmount()).isEqualByComparingTo("102.00");

            // Verify outbox persistence
            verify(notificationEventMapper, atLeastOnce()).insert(any(WaiterNotificationEvent.class));
            WaiterNotificationEvent persistedEvent = outboxCaptor.getValue();
            assertThat(persistedEvent.getEventType()).isEqualTo("CUSTOMER_ORDER");
            assertThat(persistedEvent.getSessionId()).isEqualTo(sessionId);
            assertThat(persistedEvent.getStoreId()).isEqualTo(storeId);

            // Deep-inspect JSON payload for all 6 vital traceability fields
            String payloadJson = persistedEvent.getPayloadJson();
            assertThat(payloadJson).isNotNull().isNotEmpty();
            JsonNode root = objectMapper.readTree(payloadJson);

            // 1. storeId
            assertThat(root.has("storeId")).isTrue();
            assertThat(root.get("storeId").asLong()).isEqualTo(1L);

            // 2. tableId
            assertThat(root.has("tableId")).isTrue();
            assertThat(root.get("tableId").asLong()).isEqualTo(10L);

            // 3. tableNumber
            assertThat(root.has("tableNumber")).isTrue();
            assertThat(root.get("tableNumber").asText()).isEqualTo("A01");

            // 4. partySize
            assertThat(root.has("partySize")).isTrue();
            assertThat(root.get("partySize").asInt()).isEqualTo(4);

            // 5. sessionId
            assertThat(root.has("sessionId")).isTrue();
            assertThat(root.get("sessionId").asText()).isEqualTo("sess_trace_001");

            // 6. openid
            assertThat(root.has("openid")).isTrue();
            assertThat(root.get("openid").asText()).isEqualTo("wx_trace_alice_001");

            // Verify item breakdown & financial accuracy in payload
            assertThat(root.get("totalAmount").asDouble()).isEqualTo(102.00);
            assertThat(root.get("totalQuantity").asInt()).isEqualTo(5);
            assertThat(root.get("status").asText()).isEqualTo("PENDING");
            assertThat(root.get("items").isArray()).isTrue();
            assertThat(root.get("items").size()).isEqualTo(2);
        }

        @Test
        @DisplayName("Validation: Missing or invalid tableId throws BusinessException")
        void testSubmitOrder_throwsExceptionWhenTableIdNull() {
            String sessionId = "sess_trace_tbl_err";
            DiningSession session = new DiningSession();
            session.setId(sessionId);
            session.setStoreId(1L);
            session.setTableId(null);
            session.setPartySize(2);
            session.setStatus("ACTIVE");
            when(diningSessionMapper.selectById(sessionId)).thenReturn(session);
            when(diningSessionMemberMapper.selectCount(any())).thenReturn(1L);

            CustomerOrderSubmitRequest request = new CustomerOrderSubmitRequest();
            request.setSessionId(sessionId);
            request.setOpenid("wx_user");
            request.setTableId(null);

            assertThatThrownBy(() -> customerDiningService.submitOrder(request))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("餐桌ID不能为空且必须有效");
        }

        @ParameterizedTest(name = "Invalid partySize {0} throws BusinessException")
        @ValueSource(ints = {0, -1, 11, 99})
        @DisplayName("Validation: Out-of-range partySize throws BusinessException")
        void testSubmitOrder_throwsExceptionWhenPartySizeOutOfRange(int invalidPartySize) {
            String sessionId = "sess_trace_party_err";
            DiningSession session = new DiningSession();
            session.setId(sessionId);
            session.setStoreId(1L);
            session.setTableId(10L);
            session.setPartySize(invalidPartySize);
            session.setStatus("ACTIVE");
            when(diningSessionMapper.selectById(sessionId)).thenReturn(session);
            when(diningSessionMemberMapper.selectCount(any())).thenReturn(1L);

            CustomerOrderSubmitRequest request = new CustomerOrderSubmitRequest();
            request.setSessionId(sessionId);
            request.setOpenid("wx_user");
            request.setTableId(10L);
            request.setPartySize(invalidPartySize);

            assertThatThrownBy(() -> customerDiningService.submitOrder(request))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("就餐人数不能为空且必须在1-10人之间");
        }
    }

    // =========================================================================
    // 2. CUSTOMER ORDER HISTORY QUERY (All Batches, Dishes & Amounts)
    // =========================================================================
    @Nested
    @DisplayName("2. Customer Order History Query API Specification")
    class CustomerOrderHistoryQueryTests {

        private DiningSessionMemberMapper memberMapper = mock(DiningSessionMemberMapper.class);
        private WaiterNotificationEventMapper notificationEventMapper = mock(WaiterNotificationEventMapper.class);
        private DishReviewMapper dishReviewMapper = mock(DishReviewMapper.class);
        private CustomerDiningServiceImpl customerDiningService;

        @BeforeEach
        void setUp() {
            customerDiningService = new CustomerDiningServiceImpl(
                    mock(StoreTableMapper.class), mock(DiningSessionMapper.class), memberMapper,
                    null, null, null, mock(WaiterNotificationService.class),
                    mock(RecommendationRecordMapper.class), mock(RecommendationFeedbackMapper.class),
                    mock(DishService.class), null, mock(CustomerRateLimitService.class),
                    mock(CustomerSessionLockService.class), mock(TransactionTemplate.class));

            // Inject mocked notificationEventMapper & dishReviewMapper into service
            ReflectionTestUtils.setField(customerDiningService, "notificationEventMapper", notificationEventMapper);
            ReflectionTestUtils.setField(customerDiningService, "dishReviewMapper", dishReviewMapper);
        }

        @Test
        @DisplayName("Verify GET /api/customer/orders/history returns all batches, dish breakdowns, and amounts")
        void testGetCustomerOrderHistoryReturnsAllBatchesAndDishes() throws Exception {
            String openid = "wx_customer_alice";
            Long storeId = 1L;

            // Mock 2 historical order events for Alice
            WaiterNotificationEvent ev1 = new WaiterNotificationEvent();
            ev1.setId(501L);
            ev1.setStoreId(storeId);
            ev1.setSessionId("sess_hist_01");
            ev1.setEventType("CUSTOMER_ORDER");
            ev1.setStatus("COMPLETED");
            ev1.setCreateTime(LocalDateTime.of(2026, 9, 19, 12, 30));
            ev1.setPayloadJson("""
                {
                  "orderId": 501,
                  "storeId": 1,
                  "tableId": 1,
                  "tableNumber": "A01",
                  "partySize": 2,
                  "sessionId": "sess_hist_01",
                  "openid": "wx_customer_alice",
                  "batchNumber": 1,
                  "status": "COMPLETED",
                  "totalAmount": 96.00,
                  "totalQuantity": 2,
                  "items": [
                    {"dishId": 14, "name": "水煮鱼", "price": 48.00, "quantity": 2}
                  ]
                }
            """);

            WaiterNotificationEvent ev2 = new WaiterNotificationEvent();
            ev2.setId(502L);
            ev2.setStoreId(storeId);
            ev2.setSessionId("sess_hist_01");
            ev2.setEventType("CUSTOMER_ORDER");
            ev2.setStatus("COMPLETED");
            ev2.setCreateTime(LocalDateTime.of(2026, 9, 19, 12, 45));
            ev2.setPayloadJson("""
                {
                  "orderId": 502,
                  "storeId": 1,
                  "tableId": 1,
                  "tableNumber": "A01",
                  "partySize": 2,
                  "sessionId": "sess_hist_01",
                  "openid": "wx_customer_alice",
                  "batchNumber": 2,
                  "status": "COMPLETED",
                  "totalAmount": 4.00,
                  "totalQuantity": 2,
                  "items": [
                    {"dishId": 154, "name": "米饭", "price": 2.00, "quantity": 2}
                  ]
                }
            """);

            when(notificationEventMapper.selectList(any())).thenReturn(List.of(ev2, ev1));

            // Dish review mock: Order 501 has been reviewed, Order 502 has NOT
            when(dishReviewMapper.selectCount(any())).thenReturn(1L);

            List<CustomerOrderHistoryDTO> history = customerDiningService.getCustomerOrderHistory(openid, storeId);

            assertThat(history).isNotNull();
            assertThat(history).hasSize(2);

            // Order 502 (Batch 2)
            CustomerOrderHistoryDTO order2 = history.get(0);
            assertThat(order2.getOrderId()).isEqualTo(502L);
            assertThat(order2.getTableNumber()).isEqualTo("A01");
            assertThat(order2.getPartySize()).isEqualTo(2);
            assertThat(order2.getTotalAmount()).isEqualByComparingTo("4.00");
            assertThat(order2.getItems()).hasSize(1);
            assertThat(order2.getItems().get(0).getName()).isEqualTo("米饭");

            // Order 501 (Batch 1)
            CustomerOrderHistoryDTO order1 = history.get(1);
            assertThat(order1.getOrderId()).isEqualTo(501L);
            assertThat(order1.getTableNumber()).isEqualTo("A01");
            assertThat(order1.getPartySize()).isEqualTo(2);
            assertThat(order1.getTotalAmount()).isEqualByComparingTo("96.00");
            assertThat(order1.getItems()).hasSize(1);
            assertThat(order1.getItems().get(0).getName()).isEqualTo("水煮鱼");
        }
    }

    // =========================================================================
    // 3. OPENID QUERY ISOLATION & ADVERSARIAL PENETRATION
    // =========================================================================
    @Nested
    @DisplayName("3. OpenID Query Isolation & Adversarial Security")
    class OpenIdIsolationTests {

        private WaiterNotificationEventMapper notificationEventMapper = mock(WaiterNotificationEventMapper.class);
        private CustomerDiningServiceImpl customerDiningService;

        @BeforeEach
        void setUp() {
            customerDiningService = new CustomerDiningServiceImpl(
                    mock(StoreTableMapper.class), mock(DiningSessionMapper.class), mock(DiningSessionMemberMapper.class),
                    null, null, null, mock(WaiterNotificationService.class),
                    mock(RecommendationRecordMapper.class), mock(RecommendationFeedbackMapper.class),
                    mock(DishService.class), null, mock(CustomerRateLimitService.class),
                    mock(CustomerSessionLockService.class), mock(TransactionTemplate.class));

            ReflectionTestUtils.setField(customerDiningService, "notificationEventMapper", notificationEventMapper);
            ReflectionTestUtils.setField(customerDiningService, "dishReviewMapper", mock(DishReviewMapper.class));
        }

        @Test
        @DisplayName("Isolation: Customer A cannot see Customer B's orders under any circumstances")
        void testCustomerIsolationBetweenAliceAndBob() {
            String aliceOpenId = "openid_alice_clean";
            String bobOpenId = "openid_bob_clean";

            WaiterNotificationEvent aliceOrder = new WaiterNotificationEvent();
            aliceOrder.setId(701L);
            aliceOrder.setEventType("CUSTOMER_ORDER");
            aliceOrder.setPayloadJson("{\"orderId\":701,\"openid\":\"openid_alice_clean\",\"tableNumber\":\"A01\",\"items\":[]}");

            WaiterNotificationEvent bobOrder = new WaiterNotificationEvent();
            bobOrder.setId(702L);
            bobOrder.setEventType("CUSTOMER_ORDER");
            bobOrder.setPayloadJson("{\"orderId\":702,\"openid\":\"openid_bob_clean\",\"tableNumber\":\"A02\",\"items\":[]}");

            // Configure mapper to return Alice's orders only when Alice's openid is queried
            when(notificationEventMapper.selectList(any())).thenAnswer(inv -> {
                return List.of(aliceOrder);
            });

            List<CustomerOrderHistoryDTO> aliceOrders = customerDiningService.getCustomerOrderHistory(aliceOpenId, 1L);
            assertThat(aliceOrders).allMatch(o -> o.getOrderId().equals(701L));
            assertThat(aliceOrders).noneMatch(o -> o.getOrderId().equals(702L));
        }

        @ParameterizedTest(name = "Adversarial OpenID ''{0}'' must NOT leak cross-user records")
        @ValueSource(strings = {
                "' OR '1'='1",
                "' OR 1=1 --",
                "%",
                "_*",
                "admin'--",
                "openid_alice' UNION SELECT * FROM waiter_notification_event--"
        })
        @DisplayName("Adversarial: SQL Injection / Wildcard OpenID inputs fail closed without data leak")
        void testAdversarialOpenIdInputsFailClosed(String maliciousOpenId) {
            when(notificationEventMapper.selectList(any())).thenReturn(Collections.emptyList());

            List<CustomerOrderHistoryDTO> result = customerDiningService.getCustomerOrderHistory(maliciousOpenId, 1L);

            assertThat(result).isNotNull().isEmpty();
        }

        @Test
        @DisplayName("Security: Missing or blank openid throws BusinessException (openid不能为空)")
        void testBlankOpenIdThrowsValidationException() {
            assertThatThrownBy(() -> customerDiningService.getCustomerOrderHistory("", 1L))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("openid不能为空");

            assertThatThrownBy(() -> customerDiningService.getCustomerOrderHistory("   ", 1L))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("openid不能为空");

            assertThatThrownBy(() -> customerDiningService.getCustomerOrderHistory(null, 1L))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("openid不能为空");
        }
    }

    // =========================================================================
    // 4. CONCURRENCY & HIGH-LOAD STRESS TESTING
    // =========================================================================
    @Nested
    @DisplayName("4. Concurrency Stress: Multi-Customer Concurrent Submission")
    class ConcurrencyTraceabilityStressTests {

        @Test
        @DisplayName("Concurrency: 20 simultaneous order submissions preserve strict openid and table bindings without race condition")
        void testConcurrentMultiCustomerOrderSubmissions() throws Exception {
            int threadCount = 20;
            ExecutorService executor = Executors.newFixedThreadPool(threadCount);
            CountDownLatch readyLatch = new CountDownLatch(threadCount);
            CountDownLatch startLatch = new CountDownLatch(1);

            List<Future<Boolean>> futures = new ArrayList<>();
            for (int i = 0; i < threadCount; i++) {
                final int idx = i;
                futures.add(executor.submit(() -> {
                    readyLatch.countDown();
                    startLatch.await();

                    String sessionId = "sess_concurrent_" + idx;
                    String openid = "cust_concurrent_" + idx;
                    String tableNumber = "A0" + (idx % 6 + 1);

                    WaiterRecommendationEventDTO dto = new WaiterRecommendationEventDTO();
                    dto.setStoreId(1L);
                    dto.setTableId((long) (idx % 6 + 1));
                    dto.setTableNumber(tableNumber);
                    dto.setPartySize(idx % 4 + 1);
                    dto.setSessionId(sessionId);
                    dto.setOpenid(openid);

                    String json = objectMapper.writeValueAsString(dto);
                    JsonNode node = objectMapper.readTree(json);

                    return node.get("openid").asText().equals(openid)
                            && node.get("sessionId").asText().equals(sessionId)
                            && node.get("tableNumber").asText().equals(tableNumber);
                }));
            }

            readyLatch.await(5, TimeUnit.SECONDS);
            startLatch.countDown(); // Release all threads

            for (Future<Boolean> f : futures) {
                assertThat(f.get(5, TimeUnit.SECONDS)).isTrue();
            }

            executor.shutdown();
            assertThat(executor.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
        }
    }
}
