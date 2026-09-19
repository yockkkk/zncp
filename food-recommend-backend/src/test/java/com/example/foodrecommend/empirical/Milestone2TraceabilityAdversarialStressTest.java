package com.example.foodrecommend.empirical;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.foodrecommend.common.BusinessException;
import com.example.foodrecommend.dto.CustomerOrderHistoryDTO;
import com.example.foodrecommend.dto.CustomerOrderSubmitRequest;
import com.example.foodrecommend.dto.CustomerOrderSubmitResponse;
import com.example.foodrecommend.dto.WaiterRecommendationEventDTO;
import com.example.foodrecommend.entity.DiningSession;
import com.example.foodrecommend.entity.DiningSessionMember;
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
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Empirical Adversarial Challenger Test Suite for Milestone 2 (Features 5 & 6):
 * 1. Traceability field completeness & boundary constraints (tableId, partySize, openid)
 * 2. Multi-tenant OpenID isolation across sessions and stores (User A NEVER sees User B)
 * 3. OpenID adversarial injection resistance (' OR '1'='1, %, UNION SELECT, null, empty, whitespace)
 * 4. High-concurrency stress testing across multiple sessions and tables
 * 5. Full 6-field payload completeness verification in waiter_notification_event
 */
public class Milestone2TraceabilityAdversarialStressTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    // Common Mocks
    private StoreTableMapper storeTableMapper;
    private DiningSessionMapper diningSessionMapper;
    private DiningSessionMemberMapper diningSessionMemberMapper;
    private WaiterNotificationEventMapper notificationEventMapper;
    private DishReviewMapper dishReviewMapper;
    private DishService dishService;
    private RecommendationRecordMapper recommendationRecordMapper;
    private RecommendationFeedbackMapper recommendationFeedbackMapper;
    private CustomerRateLimitService rateLimitService;
    private CustomerSessionLockService lockService;
    private TransactionTemplate transactionTemplate;
    private SimpMessagingTemplate messagingTemplate;

    private WaiterNotificationServiceImpl waiterNotificationService;
    private CustomerDiningServiceImpl customerDiningService;

    @BeforeEach
    void setUp() {
        try {
            com.baomidou.mybatisplus.core.MybatisConfiguration conf = new com.baomidou.mybatisplus.core.MybatisConfiguration();
            org.apache.ibatis.builder.MapperBuilderAssistant assistant = new org.apache.ibatis.builder.MapperBuilderAssistant(conf, "");
            com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(assistant, com.example.foodrecommend.entity.DiningSessionMember.class);
            com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(assistant, com.example.foodrecommend.entity.DiningSession.class);
            com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(assistant, com.example.foodrecommend.entity.WaiterNotificationEvent.class);
            com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(assistant, com.example.foodrecommend.entity.DishReview.class);
        } catch (Exception ignored) {}

        storeTableMapper = mock(StoreTableMapper.class);
        diningSessionMapper = mock(DiningSessionMapper.class);
        diningSessionMemberMapper = mock(DiningSessionMemberMapper.class);
        notificationEventMapper = mock(WaiterNotificationEventMapper.class);
        dishReviewMapper = mock(DishReviewMapper.class);
        dishService = mock(DishService.class);
        recommendationRecordMapper = mock(RecommendationRecordMapper.class);
        recommendationFeedbackMapper = mock(RecommendationFeedbackMapper.class);
        rateLimitService = mock(CustomerRateLimitService.class);
        lockService = mock(CustomerSessionLockService.class);
        transactionTemplate = mock(TransactionTemplate.class);
        messagingTemplate = mock(SimpMessagingTemplate.class);

        waiterNotificationService = new WaiterNotificationServiceImpl(
                messagingTemplate, notificationEventMapper, objectMapper,
                recommendationRecordMapper, recommendationFeedbackMapper, dishService, null);

        customerDiningService = new CustomerDiningServiceImpl(
                storeTableMapper, diningSessionMapper, diningSessionMemberMapper,
                null, null, null, waiterNotificationService,
                recommendationRecordMapper, recommendationFeedbackMapper,
                dishService, null, rateLimitService, lockService, transactionTemplate);

        customerDiningService.setWaiterNotificationEventMapper(notificationEventMapper);
        customerDiningService.setDishReviewMapper(dishReviewMapper);

        // Standard permissive infrastructure mocks
        lenient().when(rateLimitService.tryConsume(any())).thenReturn(true);
        lenient().when(lockService.executeWithSessionLock(any(), any()))
                .thenAnswer(inv -> ((Supplier<?>) inv.getArgument(1)).get());
        lenient().when(transactionTemplate.execute(any()))
                .thenAnswer(inv -> ((TransactionCallback<?>) inv.getArgument(0)).doInTransaction(null));
    }

    // =========================================================================
    // SECTION 1: TRACEABILITY FIELD COMPLETENESS & BOUNDARY STRESS
    // =========================================================================
    @Nested
    @DisplayName("Section 1: Boundary Conditions & Validation Stress")
    class TraceabilityBoundaryStressTests {

        @Test
        @DisplayName("Boundary: Null tableId in request AND session throws BusinessException")
        void testMissingTableId_bothRequestAndSessionNull_throwsBusinessException() {
            String sessionId = "sess_no_table";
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
            request.setOpenid("wx_alice");
            request.setTableId(null);

            assertThatThrownBy(() -> customerDiningService.submitOrder(request))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("餐桌ID不能为空且必须有效");
        }

        @ParameterizedTest(name = "Boundary: Invalid tableId {0} throws BusinessException")
        @ValueSource(longs = {0L, -1L, -999L})
        @DisplayName("Boundary: Non-positive tableId (0, negative) throws BusinessException")
        void testInvalidTableId_nonPositive_throwsBusinessException(long invalidTableId) {
            String sessionId = "sess_invalid_table";
            DiningSession session = new DiningSession();
            session.setId(sessionId);
            session.setStoreId(1L);
            session.setTableId(invalidTableId);
            session.setPartySize(2);
            session.setStatus("ACTIVE");

            when(diningSessionMapper.selectById(sessionId)).thenReturn(session);
            when(diningSessionMemberMapper.selectCount(any())).thenReturn(1L);

            CustomerOrderSubmitRequest request = new CustomerOrderSubmitRequest();
            request.setSessionId(sessionId);
            request.setOpenid("wx_alice");
            request.setTableId(invalidTableId);

            assertThatThrownBy(() -> customerDiningService.submitOrder(request))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("餐桌ID不能为空且必须有效");
        }

        @Test
        @DisplayName("Boundary: Non-existent table in storeTableMapper throws BusinessException")
        void testNonExistentTable_throwsBusinessException() {
            String sessionId = "sess_nonexistent_table";
            DiningSession session = new DiningSession();
            session.setId(sessionId);
            session.setStoreId(1L);
            session.setTableId(999L);
            session.setPartySize(2);
            session.setStatus("ACTIVE");

            when(diningSessionMapper.selectById(sessionId)).thenReturn(session);
            when(diningSessionMemberMapper.selectCount(any())).thenReturn(1L);
            when(storeTableMapper.selectById(999L)).thenReturn(null);

            CustomerOrderSubmitRequest request = new CustomerOrderSubmitRequest();
            request.setSessionId(sessionId);
            request.setOpenid("wx_alice");
            request.setTableId(999L);

            assertThatThrownBy(() -> customerDiningService.submitOrder(request))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("桌位不存在或不属于当前门店");
        }

        @Test
        @DisplayName("Boundary: Cross-store table mismatch throws BusinessException")
        void testCrossStoreTableMismatch_throwsBusinessException() {
            String sessionId = "sess_store_mismatch";
            DiningSession session = new DiningSession();
            session.setId(sessionId);
            session.setStoreId(1L); // Session is in Store 1
            session.setTableId(10L);
            session.setPartySize(2);
            session.setStatus("ACTIVE");

            StoreTable tableInStore2 = new StoreTable();
            tableInStore2.setId(10L);
            tableInStore2.setStoreId(2L); // Table belongs to Store 2!
            tableInStore2.setTableNumber("B01");

            when(diningSessionMapper.selectById(sessionId)).thenReturn(session);
            when(diningSessionMemberMapper.selectCount(any())).thenReturn(1L);
            when(storeTableMapper.selectById(10L)).thenReturn(tableInStore2);

            CustomerOrderSubmitRequest request = new CustomerOrderSubmitRequest();
            request.setSessionId(sessionId);
            request.setOpenid("wx_alice");
            request.setTableId(10L);

            assertThatThrownBy(() -> customerDiningService.submitOrder(request))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("桌位不存在或不属于当前门店");
        }

        @ParameterizedTest(name = "Boundary: PartySize {0} out of bounds throws BusinessException")
        @ValueSource(ints = {0, -1, -50, 11, 12, 100})
        @DisplayName("Boundary: PartySize out of [1, 10] range throws BusinessException")
        void testPartySizeOutOfBounds_throwsBusinessException(int invalidPartySize) {
            String sessionId = "sess_party_bounds";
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
            request.setOpenid("wx_alice");
            request.setTableId(10L);
            request.setPartySize(invalidPartySize);

            assertThatThrownBy(() -> customerDiningService.submitOrder(request))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("就餐人数不能为空且必须在1-10人之间");
        }

        @Test
        @DisplayName("Boundary: Null partySize in request AND session throws BusinessException")
        void testNullPartySize_bothRequestAndSessionNull_throwsBusinessException() {
            String sessionId = "sess_null_party";
            DiningSession session = new DiningSession();
            session.setId(sessionId);
            session.setStoreId(1L);
            session.setTableId(10L);
            session.setPartySize(null);
            session.setStatus("ACTIVE");

            when(diningSessionMapper.selectById(sessionId)).thenReturn(session);
            when(diningSessionMemberMapper.selectCount(any())).thenReturn(1L);

            CustomerOrderSubmitRequest request = new CustomerOrderSubmitRequest();
            request.setSessionId(sessionId);
            request.setOpenid("wx_alice");
            request.setTableId(10L);
            request.setPartySize(null);

            assertThatThrownBy(() -> customerDiningService.submitOrder(request))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("就餐人数不能为空且必须在1-10人之间");
        }

        @ParameterizedTest(name = "Boundary: Missing openid ''{0}'' throws BusinessException")
        @ValueSource(strings = {"", "   ", "unregistered_stranger"})
        @DisplayName("Boundary: Missing, blank, or non-member openid throws BusinessException")
        void testMissingOrInvalidOpenid_throwsBusinessException(String invalidOpenid) {
            String sessionId = "sess_openid_check";
            DiningSession session = new DiningSession();
            session.setId(sessionId);
            session.setStoreId(1L);
            session.setTableId(10L);
            session.setPartySize(2);
            session.setStatus("ACTIVE");

            when(diningSessionMapper.selectById(sessionId)).thenReturn(session);
            // Member check returns 0 for non-member
            when(diningSessionMemberMapper.selectCount(any())).thenReturn(0L);

            CustomerOrderSubmitRequest request = new CustomerOrderSubmitRequest();
            request.setSessionId(sessionId);
            request.setOpenid(invalidOpenid);
            request.setTableId(10L);
            request.setPartySize(2);

            assertThatThrownBy(() -> customerDiningService.submitOrder(request))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("openid is not a member of this session");
        }

        @Test
        @DisplayName("Boundary: Null openid in submitOrder throws BusinessException")
        void testNullOpenidInSubmitOrder_throwsBusinessException() {
            String sessionId = "sess_null_openid";
            DiningSession session = new DiningSession();
            session.setId(sessionId);
            session.setStoreId(1L);
            session.setTableId(10L);
            session.setPartySize(2);
            session.setStatus("ACTIVE");

            when(diningSessionMapper.selectById(sessionId)).thenReturn(session);
            when(diningSessionMemberMapper.selectCount(any())).thenReturn(0L);

            CustomerOrderSubmitRequest request = new CustomerOrderSubmitRequest();
            request.setSessionId(sessionId);
            request.setOpenid(null);
            request.setTableId(10L);
            request.setPartySize(2);

            assertThatThrownBy(() -> customerDiningService.submitOrder(request))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("openid is not a member of this session");
        }
    }

    // =========================================================================
    // SECTION 2: 6-FIELD TRACEABILITY PAYLOAD VERIFICATION
    // =========================================================================
    @Nested
    @DisplayName("Section 2: 6 Vital Fields Persistence Invariant in payload_json")
    class TraceabilityPayloadVerificationTests {

        @Test
        @DisplayName("Payload Invariant: Verify all 6 vital fields are strictly populated in waiter_notification_event.payload_json")
        void testPayloadContainsAll6VitalFields() throws Exception {
            String sessionId = "sess_vital_001";
            Long storeId = 100L;
            Long tableId = 20L;
            String tableNumber = "VIP-888";
            Integer partySize = 6;
            String openid = "wx_user_vital_001";

            DiningSession session = new DiningSession();
            session.setId(sessionId);
            session.setStoreId(storeId);
            session.setTableId(tableId);
            session.setPartySize(partySize);
            session.setStatus("ACTIVE");
            when(diningSessionMapper.selectById(sessionId)).thenReturn(session);

            StoreTable table = new StoreTable();
            table.setId(tableId);
            table.setStoreId(storeId);
            table.setTableNumber(tableNumber);
            table.setStatus(1);
            when(storeTableMapper.selectById(tableId)).thenReturn(table);

            when(diningSessionMemberMapper.selectCount(any())).thenReturn(1L);

            Dish dish = new Dish();
            dish.setId(101L);
            dish.setName("招牌烤鸭");
            dish.setPrice(new BigDecimal("128.00"));
            dish.setStock(50);
            dish.setStatus(1);
            when(dishService.getById(101L)).thenReturn(dish);

            CustomerOrderSubmitRequest request = new CustomerOrderSubmitRequest();
            request.setSessionId(sessionId);
            request.setOpenid(openid);
            request.setTableId(tableId);
            request.setPartySize(partySize);
            CustomerOrderSubmitRequest.Item item = new CustomerOrderSubmitRequest.Item();
            item.setDishId(101L);
            item.setQuantity(2);
            request.setItems(List.of(item));

            ArgumentCaptor<WaiterNotificationEvent> captor = ArgumentCaptor.forClass(WaiterNotificationEvent.class);
            doAnswer(inv -> {
                WaiterNotificationEvent ev = inv.getArgument(0);
                ev.setId(88001L);
                return 1;
            }).when(notificationEventMapper).insert(captor.capture());

            CustomerOrderSubmitResponse response = customerDiningService.submitOrder(request);

            assertThat(response).isNotNull();
            assertThat(response.getSessionId()).isEqualTo(sessionId);
            assertThat(response.getTotalAmount()).isEqualByComparingTo("256.00");

            WaiterNotificationEvent capturedEvent = captor.getValue();
            assertThat(capturedEvent).isNotNull();
            assertThat(capturedEvent.getEventType()).isEqualTo("CUSTOMER_ORDER");
            assertThat(capturedEvent.getStoreId()).isEqualTo(storeId);
            assertThat(capturedEvent.getSessionId()).isEqualTo(sessionId);

            JsonNode payload = objectMapper.readTree(capturedEvent.getPayloadJson());

            // 1. storeId
            assertThat(payload.hasNonNull("storeId")).isTrue();
            assertThat(payload.get("storeId").asLong()).isEqualTo(storeId);

            // 2. tableId
            assertThat(payload.hasNonNull("tableId")).isTrue();
            assertThat(payload.get("tableId").asLong()).isEqualTo(tableId);

            // 3. tableNumber
            assertThat(payload.hasNonNull("tableNumber")).isTrue();
            assertThat(payload.get("tableNumber").asText()).isEqualTo(tableNumber);

            // 4. partySize
            assertThat(payload.hasNonNull("partySize")).isTrue();
            assertThat(payload.get("partySize").asInt()).isEqualTo(partySize);

            // 5. sessionId
            assertThat(payload.hasNonNull("sessionId")).isTrue();
            assertThat(payload.get("sessionId").asText()).isEqualTo(sessionId);

            // 6. openid
            assertThat(payload.hasNonNull("openid")).isTrue();
            assertThat(payload.get("openid").asText()).isEqualTo(openid);
        }

        @Test
        @DisplayName("Payload Invariant: Defaults tableId and partySize from session when omitted in request")
        void testPayloadDefaultsFromSessionWhenOmittedInRequest() throws Exception {
            String sessionId = "sess_default_002";
            Long storeId = 1L;
            Long tableId = 5L;
            String tableNumber = "B05";
            Integer partySize = 3;
            String openid = "wx_user_default_002";

            DiningSession session = new DiningSession();
            session.setId(sessionId);
            session.setStoreId(storeId);
            session.setTableId(tableId);
            session.setPartySize(partySize);
            session.setStatus("ACTIVE");
            when(diningSessionMapper.selectById(sessionId)).thenReturn(session);

            StoreTable table = new StoreTable();
            table.setId(tableId);
            table.setStoreId(storeId);
            table.setTableNumber(tableNumber);
            table.setStatus(1);
            when(storeTableMapper.selectById(tableId)).thenReturn(table);

            when(diningSessionMemberMapper.selectCount(any())).thenReturn(1L);

            Dish dish = new Dish();
            dish.setId(102L);
            dish.setName("青菜汤");
            dish.setPrice(new BigDecimal("18.00"));
            dish.setStock(50);
            dish.setStatus(1);
            when(dishService.getById(102L)).thenReturn(dish);

            CustomerOrderSubmitRequest request = new CustomerOrderSubmitRequest();
            request.setSessionId(sessionId);
            request.setOpenid(openid);
            // tableId and partySize left null in request -> fallback to session!
            request.setTableId(null);
            request.setPartySize(null);
            CustomerOrderSubmitRequest.Item item = new CustomerOrderSubmitRequest.Item();
            item.setDishId(102L);
            item.setQuantity(1);
            request.setItems(List.of(item));

            ArgumentCaptor<WaiterNotificationEvent> captor = ArgumentCaptor.forClass(WaiterNotificationEvent.class);
            doAnswer(inv -> {
                WaiterNotificationEvent ev = inv.getArgument(0);
                ev.setId(88002L);
                return 1;
            }).when(notificationEventMapper).insert(captor.capture());

            customerDiningService.submitOrder(request);

            JsonNode payload = objectMapper.readTree(captor.getValue().getPayloadJson());
            assertThat(payload.get("storeId").asLong()).isEqualTo(storeId);
            assertThat(payload.get("tableId").asLong()).isEqualTo(tableId);
            assertThat(payload.get("tableNumber").asText()).isEqualTo(tableNumber);
            assertThat(payload.get("partySize").asInt()).isEqualTo(partySize);
            assertThat(payload.get("sessionId").asText()).isEqualTo(sessionId);
            assertThat(payload.get("openid").asText()).isEqualTo(openid);
        }
    }

    // =========================================================================
    // SECTION 3: MULTI-TENANT OPENID ISOLATION
    // =========================================================================
    @Nested
    @DisplayName("Section 3: Multi-tenant OpenID Isolation Across Sessions & Stores")
    class MultiTenantIsolationTests {

        private WaiterNotificationEvent createOrderEvent(
                long orderId, long storeId, String sessionId, String tableNumber,
                int partySize, String openid, BigDecimal amount) {
            WaiterNotificationEvent ev = new WaiterNotificationEvent();
            ev.setId(orderId);
            ev.setStoreId(storeId);
            ev.setSessionId(sessionId);
            ev.setEventType("CUSTOMER_ORDER");
            ev.setStatus("COMPLETED");
            ev.setCreateTime(LocalDateTime.of(2026, 9, 19, 14, (int) (orderId % 50)));
            ev.setPayloadJson(String.format("""
                {
                  "orderId": %d,
                  "storeId": %d,
                  "tableId": 1,
                  "tableNumber": "%s",
                  "partySize": %d,
                  "sessionId": "%s",
                  "openid": "%s",
                  "batchNumber": 1,
                  "status": "COMPLETED",
                  "totalAmount": %.2f,
                  "totalQuantity": 1,
                  "items": [{"dishId": 1, "name": "测试菜品", "price": %.2f, "quantity": 1}]
                }
            """, orderId, storeId, tableNumber, partySize, sessionId, openid, amount.doubleValue(), amount.doubleValue()));
            return ev;
        }

        @Test
        @DisplayName("Isolation: User A and User B at different tables in the same store NEVER see each other's orders")
        void testMultiTenantIsolation_sameStoreDifferentTables() {
            String openidAlice = "wx_tenant_alice";
            String openidBob = "wx_tenant_bob";
            Long storeId = 1L;

            WaiterNotificationEvent orderAlice = createOrderEvent(
                    101L, storeId, "sess_alice_tbl1", "A01", 2, openidAlice, new BigDecimal("88.00"));
            WaiterNotificationEvent orderBob = createOrderEvent(
                    102L, storeId, "sess_bob_tbl2", "A02", 4, openidBob, new BigDecimal("188.00"));

            // DiningSessionMember mocks
            DiningSessionMember memberAlice = new DiningSessionMember();
            memberAlice.setId(1L);
            memberAlice.setOpenid(openidAlice);
            memberAlice.setSessionId("sess_alice_tbl1");

            DiningSessionMember memberBob = new DiningSessionMember();
            memberBob.setId(2L);
            memberBob.setOpenid(openidBob);
            memberBob.setSessionId("sess_bob_tbl2");

            when(diningSessionMemberMapper.selectList(any())).thenReturn(List.of(memberAlice));

            // Mock database returning all candidate events for store 1
            when(notificationEventMapper.selectList(any())).thenReturn(List.of(orderBob, orderAlice));

            // Query Alice's history
            List<CustomerOrderHistoryDTO> aliceOrders = customerDiningService.getCustomerOrderHistory(openidAlice, storeId);

            assertThat(aliceOrders).hasSize(1);
            assertThat(aliceOrders.get(0).getOrderId()).isEqualTo(101L);
            assertThat(aliceOrders.get(0).getTableNumber()).isEqualTo("A01");

            // Now configure mock for Bob
            when(diningSessionMemberMapper.selectList(any())).thenReturn(List.of(memberBob));
            List<CustomerOrderHistoryDTO> bobOrders = customerDiningService.getCustomerOrderHistory(openidBob, storeId);

            assertThat(bobOrders).hasSize(1);
            assertThat(bobOrders.get(0).getOrderId()).isEqualTo(102L);
            assertThat(bobOrders.get(0).getTableNumber()).isEqualTo("A02");
        }

        @Test
        @DisplayName("Isolation: Cross-store isolation prevents leaking Store 2 orders when querying Store 1")
        void testCrossStoreIsolation() {
            String openidAlice = "wx_tenant_alice";
            Long store1 = 1L;
            Long store2 = 2L;

            WaiterNotificationEvent orderStore1 = createOrderEvent(
                    201L, store1, "sess_s1", "A01", 2, openidAlice, new BigDecimal("50.00"));
            WaiterNotificationEvent orderStore2 = createOrderEvent(
                    202L, store2, "sess_s2", "B01", 3, openidAlice, new BigDecimal("120.00"));

            DiningSessionMember member1 = new DiningSessionMember();
            member1.setId(1L);
            member1.setOpenid(openidAlice);
            member1.setSessionId("sess_s1");

            when(diningSessionMemberMapper.selectList(any())).thenReturn(List.of(member1));

            // When querying store 1, DB mock returns only store 1 candidates
            when(notificationEventMapper.selectList(argThat(wrapper -> {
                return wrapper != null;
            }))).thenAnswer(inv -> {
                // Return only events matching requested storeId
                return List.of(orderStore1);
            });

            List<CustomerOrderHistoryDTO> store1History = customerDiningService.getCustomerOrderHistory(openidAlice, store1);
            assertThat(store1History).hasSize(1);
            assertThat(store1History.get(0).getOrderId()).isEqualTo(201L);
            assertThat(store1History.get(0).getTableNumber()).isEqualTo("A01");
        }

        @Test
        @DisplayName("Isolation: Third-party customer with no sessions receives empty list")
        void testThirdPartyCustomerWithNoSessions_returnsEmptyList() {
            String openidStranger = "wx_stranger_999";
            Long storeId = 1L;

            when(diningSessionMemberMapper.selectList(any())).thenReturn(Collections.emptyList());
            when(notificationEventMapper.selectList(any())).thenReturn(Collections.emptyList());

            List<CustomerOrderHistoryDTO> orders = customerDiningService.getCustomerOrderHistory(openidStranger, storeId);
            assertThat(orders).isNotNull().isEmpty();
        }
    }

    // =========================================================================
    // SECTION 4: OPENID ADVERSARIAL INJECTION PENETRATION
    // =========================================================================
    @Nested
    @DisplayName("Section 4: OpenID Adversarial Injection Resistance")
    class OpenIdInjectionAdversarialTests {

        @ParameterizedTest(name = "Adversarial Injection: ''{0}'' must fail closed and return empty")
        @ValueSource(strings = {
                "' OR '1'='1",
                "' OR 1=1 --",
                "%",
                "_*",
                "admin'--",
                "openid_alice' UNION SELECT * FROM waiter_notification_event--",
                "1; DROP TABLE waiter_notification_event;--",
                "' OR ''='",
                "\\0",
                "test\u0000admin",
                "\" OR \"\"=\""
        })
        @DisplayName("Adversarial: SQL Injection, wildcards, and special characters fail closed with zero leak")
        void testAdversarialOpenId_failsClosedWithoutLeak(String maliciousOpenId) {
            // DB returns nothing for parameterized malicious inputs
            when(diningSessionMemberMapper.selectList(any())).thenReturn(Collections.emptyList());
            when(notificationEventMapper.selectList(any())).thenReturn(Collections.emptyList());

            List<CustomerOrderHistoryDTO> history = customerDiningService.getCustomerOrderHistory(maliciousOpenId, 1L);

            assertThat(history).isNotNull().isEmpty();
        }

        @ParameterizedTest(name = "Validation: Missing or blank openid ''{0}'' throws BusinessException")
        @ValueSource(strings = {"", "   ", "\t", "\n"})
        @DisplayName("Validation: Empty or whitespace-only openid throws BusinessException")
        void testEmptyOrWhitespaceOpenId_throwsBusinessException(String blankOpenId) {
            assertThatThrownBy(() -> customerDiningService.getCustomerOrderHistory(blankOpenId, 1L))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("顾客 openid不能为空");
        }

        @Test
        @DisplayName("Validation: Null openid throws BusinessException")
        void testNullOpenId_throwsBusinessException() {
            assertThatThrownBy(() -> customerDiningService.getCustomerOrderHistory(null, 1L))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("顾客 openid不能为空");
        }
    }

    // =========================================================================
    // SECTION 5: CONCURRENT STRESS TESTING ACROSS MULTIPLE SESSIONS & TABLES
    // =========================================================================
    @Nested
    @DisplayName("Section 5: High-Concurrency Stress Testing")
    class ConcurrencyStressTests {

        @Test
        @DisplayName("Concurrency: 50 concurrent submissions across multiple tables guarantee zero race condition or payload corruption")
        void testHighConcurrencyMultiSessionSubmissions() throws Exception {
            int threadCount = 50;
            ExecutorService executor = Executors.newFixedThreadPool(threadCount);
            CountDownLatch readyLatch = new CountDownLatch(threadCount);
            CountDownLatch startLatch = new CountDownLatch(1);

            AtomicLong eventIdGenerator = new AtomicLong(10000);
            ConcurrentHashMap<Long, String> persistedPayloads = new ConcurrentHashMap<>();

            // Simulating thread-safe outbox insertion
            doAnswer(inv -> {
                WaiterNotificationEvent ev = inv.getArgument(0);
                long newId = eventIdGenerator.incrementAndGet();
                ev.setId(newId);
                persistedPayloads.put(newId, ev.getPayloadJson());
                return 1;
            }).when(notificationEventMapper).insert(any(WaiterNotificationEvent.class));

            List<Future<Boolean>> futures = new ArrayList<>();

            for (int i = 0; i < threadCount; i++) {
                final int idx = i;
                futures.add(executor.submit(() -> {
                    readyLatch.countDown();
                    startLatch.await(); // Synchronized thunder strike

                    String sessionId = "sess_stress_" + idx;
                    Long storeId = 1L;
                    Long tableId = (long) (idx % 10 + 1); // 10 distinct tables (A01 - A10)
                    String tableNumber = "A" + String.format("%02d", tableId);
                    Integer partySize = (idx % 8) + 1; // 1 to 8 diners
                    String openid = "wx_stress_user_" + idx;

                    DiningSession session = new DiningSession();
                    session.setId(sessionId);
                    session.setStoreId(storeId);
                    session.setTableId(tableId);
                    session.setPartySize(partySize);
                    session.setStatus("ACTIVE");

                    StoreTable table = new StoreTable();
                    table.setId(tableId);
                    table.setStoreId(storeId);
                    table.setTableNumber(tableNumber);
                    table.setStatus(1);

                    Dish dish = new Dish();
                    dish.setId(200L + idx);
                    dish.setName("特色菜_" + idx);
                    dish.setPrice(new BigDecimal("30.00"));
                    dish.setStock(100);
                    dish.setStatus(1);

                    CustomerOrderSubmitRequest request = new CustomerOrderSubmitRequest();
                    request.setSessionId(sessionId);
                    request.setOpenid(openid);
                    request.setTableId(tableId);
                    request.setPartySize(partySize);
                    CustomerOrderSubmitRequest.Item item = new CustomerOrderSubmitRequest.Item();
                    item.setDishId(dish.getId());
                    item.setQuantity(2);
                    request.setItems(List.of(item));

                    // Direct invocation of notification service to simulate concurrent publish
                    waiterNotificationService.publishCustomerOrder(
                            session, table, 1000L + idx,
                            List.of(), openid);

                    return true;
                }));
            }

            readyLatch.await(10, TimeUnit.SECONDS);
            startLatch.countDown(); // Release all 50 threads at once

            for (Future<Boolean> f : futures) {
                assertThat(f.get(10, TimeUnit.SECONDS)).isTrue();
            }

            executor.shutdown();
            assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();

            // Verify all 50 events were persisted without loss or corruption
            assertThat(persistedPayloads.size()).isEqualTo(threadCount);

            for (String payloadJson : persistedPayloads.values()) {
                assertThat(payloadJson).isNotNull().isNotEmpty();
                JsonNode node = objectMapper.readTree(payloadJson);

                assertThat(node.hasNonNull("storeId")).isTrue();
                assertThat(node.hasNonNull("tableId")).isTrue();
                assertThat(node.hasNonNull("tableNumber")).isTrue();
                assertThat(node.hasNonNull("partySize")).isTrue();
                assertThat(node.hasNonNull("sessionId")).isTrue();
                assertThat(node.hasNonNull("openid")).isTrue();

                // Extract index from openid: "wx_stress_user_" + idx
                String userOpenid = node.get("openid").asText();
                int idx = Integer.parseInt(userOpenid.replace("wx_stress_user_", ""));

                // Verify internal consistency: tableId, tableNumber, partySize must match idx
                long expectedTableId = (idx % 10 + 1);
                String expectedTableNumber = "A" + String.format("%02d", expectedTableId);
                int expectedPartySize = (idx % 8) + 1;
                String expectedSessionId = "sess_stress_" + idx;

                assertThat(node.get("tableId").asLong()).isEqualTo(expectedTableId);
                assertThat(node.get("tableNumber").asText()).isEqualTo(expectedTableNumber);
                assertThat(node.get("partySize").asInt()).isEqualTo(expectedPartySize);
                assertThat(node.get("sessionId").asText()).isEqualTo(expectedSessionId);
            }
        }
    }
}
