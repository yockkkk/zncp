package com.example.foodrecommend.e2e;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.foodrecommend.common.BusinessException;
import com.example.foodrecommend.common.Result;
import com.example.foodrecommend.config.AiModelConfig;
import com.example.foodrecommend.controller.CustomerDiningController;
import com.example.foodrecommend.controller.WaiterRecommendController;
import com.example.foodrecommend.dto.CustomerOrderItemDTO;
import com.example.foodrecommend.dto.CustomerOrderSubmitRequest;
import com.example.foodrecommend.dto.CustomerOrderSubmitResponse;
import com.example.foodrecommend.dto.CustomerRecommendTriggerRequest;
import com.example.foodrecommend.dto.CustomerSessionBindRequest;
import com.example.foodrecommend.dto.CustomerSessionBindResponse;
import com.example.foodrecommend.dto.CustomerSessionCheckoutRequest;
import com.example.foodrecommend.dto.CustomerSessionCheckoutResponse;
import com.example.foodrecommend.dto.RecommendDishDTO;
import com.example.foodrecommend.dto.RecommendWithScriptDTO;
import com.example.foodrecommend.dto.RerankResultDTO;
import com.example.foodrecommend.dto.UserProfileDTO;
import com.example.foodrecommend.dto.WaiterOrderDTO;
import com.example.foodrecommend.entity.DiningSession;
import com.example.foodrecommend.entity.Dish;
import com.example.foodrecommend.entity.RecommendationFeedback;
import com.example.foodrecommend.entity.RecommendationRecord;
import com.example.foodrecommend.entity.Store;
import com.example.foodrecommend.entity.StoreTable;
import com.example.foodrecommend.entity.WaiterNotificationEvent;
import com.example.foodrecommend.mapper.DiningSessionMapper;
import com.example.foodrecommend.mapper.DishMapper;
import com.example.foodrecommend.mapper.PromptTemplateMapper;
import com.example.foodrecommend.mapper.RecommendationFeedbackMapper;
import com.example.foodrecommend.mapper.RecommendationRecordMapper;
import com.example.foodrecommend.mapper.StoreMapper;
import com.example.foodrecommend.mapper.StoreTableMapper;
import com.example.foodrecommend.mapper.WaiterNotificationEventMapper;
import com.example.foodrecommend.security.UserPrincipal;
import com.example.foodrecommend.service.AiRerankService;
import com.example.foodrecommend.service.CustomerDiningService;
import com.example.foodrecommend.service.DishService;
import com.example.foodrecommend.service.RecommendService;
import com.example.foodrecommend.service.VoiceUnderstandingService;
import com.example.foodrecommend.service.WaiterNotificationService;
import com.example.foodrecommend.service.impl.AiRerankServiceImpl;
import com.fasterxml.jackson.databind.ObjectMapper;
import okhttp3.Call;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.jdbc.Sql;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * E2E Order Lifecycle Test Suite (Tiers 1 - 4).
 * Covers:
 * - AC1: Recommendation HA & Model Fallback (DeepSeek 401 / Timeout).
 * - AC2: Strict State Machine & Concurrent Claim Optimistic Locking.
 * - AC3: Deferred Stock Deduction, Atomic Backfill & Revenue Attribution / Rollback.
 * - AC4: Multi-Step Real-World Workflows (Customer Dining -> Waiter Fulfillment & Cancellation).
 */
@SpringBootTest
@Sql("classpath:db/schema.sql")
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:order_lifecycle_e2e;MODE=MySQL;DATABASE_TO_UPPER=false;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "privacy.crypto.secret=it-privacy-secret-at-least-32-bytes",
        "customer.rate-limit.daily-ai-limit=50",
        "jwt.secret=test-secret-for-jwt-provider-at-least-32-bytes",
        "jwt.expiration=86400000"
})
public class OrderLifecycleE2ETest {

    @Autowired private CustomerDiningController customerDiningController;
    @Autowired private CustomerDiningService customerDiningService;
    @Autowired private WaiterNotificationService waiterNotificationService;
    @Autowired private WaiterRecommendController waiterRecommendController;
    @Autowired private DishMapper dishMapper;
    @Autowired private DishService dishService;
    @Autowired private StoreMapper storeMapper;
    @Autowired private StoreTableMapper storeTableMapper;
    @Autowired private DiningSessionMapper diningSessionMapper;
    @Autowired private RecommendationRecordMapper recommendationRecordMapper;
    @Autowired private RecommendationFeedbackMapper recommendationFeedbackMapper;
    @Autowired private WaiterNotificationEventMapper waiterNotificationEventMapper;
    @Autowired private PromptTemplateMapper promptTemplateMapper;
    @Autowired private AiModelConfig aiModelConfig;
    @Autowired private ObjectMapper objectMapper;

    @MockBean private VoiceUnderstandingService voiceUnderstandingService;
    @MockBean private RecommendService recommendService;
    @MockBean private OkHttpClient mockOkHttpClient;

    private Store testStore;
    private StoreTable testTable;
    private Dish dishA;
    private Dish dishB;

    @BeforeEach
    void setUp() {
        testStore = new Store();
        testStore.setMerchantId(101L);
        testStore.setName("智味AI旗舰测试店");
        testStore.setAddress("深圳市科技园南区");
        storeMapper.insert(testStore);

        testTable = new StoreTable();
        testTable.setStoreId(testStore.getId());
        testTable.setTableNumber("T08");
        testTable.setStatus(0);
        storeTableMapper.insert(testTable);

        dishA = new Dish();
        dishA.setName("招牌松鼠桂鱼");
        dishA.setCategory("热菜");
        dishA.setPrice(new BigDecimal("98.00"));
        dishA.setStock(20);
        dishA.setSales(150);
        dishA.setStatus(1);
        dishA.setGrossMargin(new BigDecimal("0.75"));
        dishMapper.insert(dishA);

        dishB = new Dish();
        dishB.setName("清炒时蔬");
        dishB.setCategory("素菜");
        dishB.setPrice(new BigDecimal("28.00"));
        dishB.setStock(50);
        dishB.setSales(300);
        dishB.setStatus(1);
        dishB.setGrossMargin(new BigDecimal("0.85"));
        dishMapper.insert(dishB);
    }

    private UserPrincipal createWaiterPrincipal(Long waiterId) {
        UserPrincipal principal = new UserPrincipal(waiterId, "waiter_" + waiterId, "WAITER");
        org.springframework.security.authentication.UsernamePasswordAuthenticationToken auth =
                new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(
                        principal, null, java.util.List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_" + principal.getRole())));
        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(auth);
        return principal;
    }

    private CustomerOrderItemDTO orderItem(Long dishId, String name, BigDecimal price, int quantity) {
        CustomerOrderItemDTO item = new CustomerOrderItemDTO();
        item.setDishId(dishId);
        item.setName(name);
        item.setPrice(price);
        item.setQuantity(quantity);
        return item;
    }

    private CustomerOrderSubmitRequest.Item submitItem(Long dishId, int quantity) {
        CustomerOrderSubmitRequest.Item item = new CustomerOrderSubmitRequest.Item();
        item.setDishId(dishId);
        item.setQuantity(quantity);
        return item;
    }

    // =========================================================================
    // TIER 1: Core Feature Coverage (Happy Paths)
    // =========================================================================

    @Test
    @DisplayName("Tier 1 - AC1: Recommendation Fallback on DeepSeek 401 Unauthorized")
    void tier1_test01_recommendationRerankFallbackOnDeepSeek401() throws Exception {
        Call call = mock(Call.class);
        Response unauthorizedResp = new Response.Builder()
                .code(401)
                .message("Unauthorized")
                .request(new Request.Builder().url("https://api.deepseek.com/chat/completions").build())
                .protocol(Protocol.HTTP_1_1)
                .body(ResponseBody.create("{\"error\":{\"message\":\"Invalid API Key\"}}", MediaType.parse("application/json")))
                .build();
        when(mockOkHttpClient.newCall(any(Request.class))).thenReturn(call);
        when(call.execute()).thenReturn(unauthorizedResp);

        AiRerankServiceImpl rerankService = new AiRerankServiceImpl(
                aiModelConfig, promptTemplateMapper, objectMapper, mockOkHttpClient, dishMapper);

        UserProfileDTO profile = new UserProfileDTO();
        profile.setDiningScene("商务宴请");
        List<Dish> candidates = List.of(dishA, dishB);

        RerankResultDTO result = rerankService.rerank(profile, candidates, null);

        assertThat(result).isNotNull();
        assertThat(result.getRecommendations()).isNotEmpty();
        assertThat(result.getSummary()).isNotBlank();
        assertThat(result.getOpeningScript()).isNotBlank();
        assertThat(result.getRecommendations().get(0).getName()).isEqualTo("清炒时蔬"); // Higher sales (300) first
    }

    @Test
    @DisplayName("Tier 1 - AC1: Recommendation Fallback on DeepSeek Socket Timeout")
    void tier1_test02_recommendationRerankFallbackOnTimeout() throws Exception {
        Call call = mock(Call.class);
        when(mockOkHttpClient.newCall(any(Request.class))).thenReturn(call);
        when(call.execute()).thenThrow(new SocketTimeoutException("Read timed out after 30000ms"));

        AiRerankServiceImpl rerankService = new AiRerankServiceImpl(
                aiModelConfig, promptTemplateMapper, objectMapper, mockOkHttpClient, dishMapper);

        UserProfileDTO profile = new UserProfileDTO();
        List<Dish> candidates = List.of(dishA, dishB);

        RerankResultDTO result = rerankService.rerank(profile, candidates, null);

        assertThat(result).isNotNull();
        assertThat(result.getRecommendations()).hasSize(2);
        assertThat(result.getSummary()).contains("为您优选");
    }

    @Test
    @DisplayName("Tier 1 - AC2: Legal Sequential Status Transitions (PENDING -> CONFIRMED -> SERVED)")
    void tier1_test03_legalSequentialStatusTransitions() {
        WaiterNotificationEvent event = createCustomerOrderEvent("PENDING", List.of(orderItem(dishA.getId(), dishA.getName(), dishA.getPrice(), 1)));
        Long orderId = event.getId();

        // 1. PENDING -> CONFIRMED
        WaiterOrderDTO confirmed = waiterNotificationService.updateOrderStatus(orderId, "CONFIRMED", 1001L);
        assertThat(confirmed.getStatus()).isEqualTo("CONFIRMED");
        WaiterNotificationEvent dbEvent = waiterNotificationEventMapper.selectById(orderId);
        assertThat(dbEvent.getStatus()).isEqualTo("CONFIRMED");

        // 2. CONFIRMED -> SERVED
        WaiterOrderDTO served = waiterNotificationService.updateOrderStatus(orderId, "SERVED", 1001L);
        assertThat(served.getStatus()).isEqualTo("SERVED");
        dbEvent = waiterNotificationEventMapper.selectById(orderId);
        assertThat(dbEvent.getStatus()).isEqualTo("SERVED");
    }

    @Test
    @DisplayName("Tier 1 - AC3: Atomic Stock Deduction on Customer Order Submit")
    void tier1_test04_deferredStockDeductionOnSubmit() {
        int initialStock = dishMapper.selectById(dishA.getId()).getStock();

        DiningSession session = createBoundSession("openid-timing-1");
        RecommendationRecord record = createRecommendationRecord(session, List.of(dishA.getId()));

        CustomerOrderSubmitRequest req = new CustomerOrderSubmitRequest();
        req.setSessionId(session.getId());
        req.setOpenid("openid-timing-1");
        req.setItems(List.of(submitItem(dishA.getId(), 2)));

        customerDiningService.submitOrder(req);
        int stockAfterSubmit = dishMapper.selectById(dishA.getId()).getStock();
        // Contract check: stock is atomically deducted upon order submission (Feature 5)
        assertThat(stockAfterSubmit).isEqualTo(initialStock - 2);
    }

    @Test
    @DisplayName("Tier 1 - AC3: Waiter Confirm Deducts Stock & Attributes Waiter Revenue")
    void tier1_test05_waiterConfirmDeductsStockAndAttributesRevenue() {
        int stockBefore = dishMapper.selectById(dishA.getId()).getStock();

        DiningSession session = createBoundSession("openid-rev-1");
        RecommendationRecord record = createRecommendationRecord(session, List.of(dishA.getId()));

        WaiterNotificationEvent event = createCustomerOrderEventWithRecord(
                "PENDING", record.getId(), List.of(orderItem(dishA.getId(), dishA.getName(), dishA.getPrice(), 2)));

        Long waiterId = 888L;
        waiterNotificationService.updateOrderStatus(event.getId(), "CONFIRMED", waiterId);

        // Verify stock deducted
        int stockAfter = dishMapper.selectById(dishA.getId()).getStock();
        assertThat(stockAfter).isEqualTo(stockBefore - 2);

        // Serve order to realize revenue (SERVED / COMPLETED)
        waiterNotificationService.updateOrderStatus(event.getId(), "SERVED", waiterId);

        // Verify revenue query > 0
        UserPrincipal principal = createWaiterPrincipal(waiterId);
        Result<Map<String, Object>> revenueRes = waiterRecommendController.getMyRevenue(principal);
        assertThat(revenueRes.getCode()).isEqualTo(200);
        BigDecimal rev = (BigDecimal) revenueRes.getData().get("revenue");
        assertThat(rev).isGreaterThan(BigDecimal.ZERO);
        assertThat(rev).isEqualByComparingTo(dishA.getPrice().multiply(new BigDecimal("2")));
    }

    @Test
    @DisplayName("Tier 1 - AC2 & AC3: Order Cancellation Restores Stock & Offsets Revenue")
    void tier1_test06_orderCancellationRestoresStockAndOffsetsRevenue() {
        int initialStock = dishMapper.selectById(dishA.getId()).getStock();
        Long waiterId = 999L;

        DiningSession session = createBoundSession("openid-cancel-1");
        RecommendationRecord record = createRecommendationRecord(session, List.of(dishA.getId()));
        WaiterNotificationEvent event = createCustomerOrderEventWithRecord(
                "PENDING", record.getId(), List.of(orderItem(dishA.getId(), dishA.getName(), dishA.getPrice(), 1)));

        // Confirm order
        waiterNotificationService.updateOrderStatus(event.getId(), "CONFIRMED", waiterId);
        assertThat(dishMapper.selectById(dishA.getId()).getStock()).isEqualTo(initialStock - 1);

        // Cancel order
        WaiterOrderDTO cancelled = waiterNotificationService.updateOrderStatus(event.getId(), "CANCELLED", waiterId);
        assertThat(cancelled.getStatus()).isEqualTo("CANCELLED");

        // Verify stock rolled back to initial
        int stockAfterCancel = dishMapper.selectById(dishA.getId()).getStock();
        assertThat(stockAfterCancel).isEqualTo(initialStock);

        // Verify revenue is offset (excludes CANCELLED)
        Result<Map<String, Object>> revenueRes = waiterRecommendController.getMyRevenue(createWaiterPrincipal(waiterId));
        BigDecimal rev = (BigDecimal) revenueRes.getData().get("revenue");
        assertThat(rev).isEqualByComparingTo(BigDecimal.ZERO);
    }

    // =========================================================================
    // TIER 2: Boundary Conditions & Error Handling
    // =========================================================================

    @Test
    @DisplayName("Tier 2 - AC2: Illegal Reverse Transition SERVED -> PENDING Throws BusinessException")
    void tier2_test07_illegalTransition_servedToPending_throwsBusinessException() {
        WaiterNotificationEvent event = createCustomerOrderEvent("SERVED", List.of(orderItem(dishA.getId(), dishA.getName(), dishA.getPrice(), 1)));

        assertThatThrownBy(() -> waiterNotificationService.updateOrderStatus(event.getId(), "PENDING", 1001L))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("Tier 2 - AC2: Illegal Jump PENDING -> SERVED Throws BusinessException")
    void tier2_test08_illegalTransition_pendingToServed_throwsBusinessException() {
        WaiterNotificationEvent event = createCustomerOrderEvent("PENDING", List.of(orderItem(dishA.getId(), dishA.getName(), dishA.getPrice(), 1)));

        assertThatThrownBy(() -> waiterNotificationService.updateOrderStatus(event.getId(), "SERVED", 1001L))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("Tier 2 - AC2: Illegal Transition CANCELLED -> CONFIRMED Throws BusinessException")
    void tier2_test09_illegalTransition_cancelledToConfirmed_throwsBusinessException() {
        WaiterNotificationEvent event = createCustomerOrderEvent("CANCELLED", List.of(orderItem(dishA.getId(), dishA.getName(), dishA.getPrice(), 1)));

        assertThatThrownBy(() -> waiterNotificationService.updateOrderStatus(event.getId(), "CONFIRMED", 1001L))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("Tier 2 - AC3: Cancelling PENDING Order Does NOT Double Restore Stock")
    void tier2_test10_cancelPendingOrderDoesNotDoubleRestoreStock() {
        int initialStock = dishMapper.selectById(dishB.getId()).getStock();
        DiningSession session = createBoundSession("openid-pend-cancel");
        RecommendationRecord record = createRecommendationRecord(session, List.of(dishB.getId()));

        WaiterNotificationEvent event = createCustomerOrderEventWithRecord(
                "PENDING", record.getId(), List.of(orderItem(dishB.getId(), dishB.getName(), dishB.getPrice(), 3)));

        // Direct cancel without ever confirming
        waiterNotificationService.updateOrderStatus(event.getId(), "CANCELLED", 1001L);

        // Stock must still equal initial stock (no phantom stock created)
        int stockAfter = dishMapper.selectById(dishB.getId()).getStock();
        assertThat(stockAfter).isEqualTo(initialStock);
    }

    @Test
    @DisplayName("Tier 2 - AC3: Order Submission with Quantity Exceeding Stock Throws BusinessException")
    void tier2_test11_submitOrderWithExcessiveQuantity_throwsBusinessException() {
        DiningSession session = createBoundSession("openid-stock-exceeded");
        RecommendationRecord record = createRecommendationRecord(session, List.of(dishA.getId()));

        CustomerOrderSubmitRequest req = new CustomerOrderSubmitRequest();
        req.setSessionId(session.getId());
        req.setOpenid("openid-stock-exceeded");
        // Request 999 while stock is 20
        req.setItems(List.of(submitItem(dishA.getId(), 999)));

        assertThatThrownBy(() -> customerDiningService.submitOrder(req))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("库存不足");
    }

    @Test
    @DisplayName("Tier 2 - AC2: Update Non-Existent Order ID Throws BusinessException")
    void tier2_test12_updateNonExistentOrder_throwsBusinessException() {
        assertThatThrownBy(() -> waiterNotificationService.updateOrderStatus(999999L, "CONFIRMED", 1001L))
                .isInstanceOf(BusinessException.class);
    }

    // =========================================================================
    // TIER 3: Concurrency Simulation & Cross-Feature Interactions
    // =========================================================================

    @Test
    @DisplayName("Tier 3 - AC2: Concurrent Claim Simulation (Exactly 1 succeeds, 1 fails with conflict)")
    void tier3_test13_concurrentClaimSimulation_optimisticLocking() throws Exception {
        WaiterNotificationEvent event = createCustomerOrderEvent("PENDING", List.of(orderItem(dishA.getId(), dishA.getName(), dishA.getPrice(), 1)));
        Long orderId = event.getId();

        int threadCount = 2;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch startGate = new CountDownLatch(1);
        CountDownLatch endGate = new CountDownLatch(threadCount);

        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger conflictCount = new AtomicInteger(0);

        for (int i = 1; i <= threadCount; i++) {
            final long waiterId = 2000L + i;
            executor.submit(() -> {
                try {
                    startGate.await();
                    waiterNotificationService.updateOrderStatus(orderId, "CONFIRMED", waiterId);
                    successCount.incrementAndGet();
                } catch (BusinessException be) {
                    if (be.getMessage().contains("已被其他服务员处理") || be.getMessage().contains("请刷新")) {
                        conflictCount.incrementAndGet();
                    }
                } catch (Exception ignored) {
                } finally {
                    endGate.countDown();
                }
            });
        }

        startGate.countDown(); // Fire simultaneous requests
        boolean completed = endGate.await(5, TimeUnit.SECONDS);
        executor.shutdown();

        assertThat(completed).isTrue();
        assertThat(successCount.get()).isEqualTo(1);
        assertThat(conflictCount.get()).isEqualTo(1);

        // Database status and assignee verified
        WaiterNotificationEvent finalEvent = waiterNotificationEventMapper.selectById(orderId);
        assertThat(finalEvent.getStatus()).isEqualTo("CONFIRMED");
    }

    @Test
    @DisplayName("Tier 3 - AC3: Multi-Dish Order Atomic Stock Deduction & Atomic Restoration")
    void tier3_test14_multiDishOrder_atomicStockDeductionAndRestoration() {
        int stockABefore = dishMapper.selectById(dishA.getId()).getStock();
        int stockBBefore = dishMapper.selectById(dishB.getId()).getStock();

        DiningSession session = createBoundSession("openid-multi-1");
        RecommendationRecord record = createRecommendationRecord(session, List.of(dishA.getId(), dishB.getId()));

        List<CustomerOrderItemDTO> items = List.of(
                orderItem(dishA.getId(), dishA.getName(), dishA.getPrice(), 2),
                orderItem(dishB.getId(), dishB.getName(), dishB.getPrice(), 3)
        );
        WaiterNotificationEvent event = createCustomerOrderEventWithRecord("PENDING", record.getId(), items);

        // Confirm order -> both dishes deducted
        waiterNotificationService.updateOrderStatus(event.getId(), "CONFIRMED", 3001L);
        assertThat(dishMapper.selectById(dishA.getId()).getStock()).isEqualTo(stockABefore - 2);
        assertThat(dishMapper.selectById(dishB.getId()).getStock()).isEqualTo(stockBBefore - 3);

        // Cancel order -> both dishes restored
        waiterNotificationService.updateOrderStatus(event.getId(), "CANCELLED", 3001L);
        assertThat(dishMapper.selectById(dishA.getId()).getStock()).isEqualTo(stockABefore);
        assertThat(dishMapper.selectById(dishB.getId()).getStock()).isEqualTo(stockBBefore);
    }

    @Test
    @DisplayName("Tier 3 - AC3: Multiple Orders Revenue Aggregation & Partial Cancellation")
    void tier3_test15_multipleOrdersRevenueAggregationAndPartialCancellation() {
        Long waiterId = 5555L;

        // Order 1: 1 x dishA (98.00)
        DiningSession s1 = createBoundSession("openid-agg-1");
        RecommendationRecord r1 = createRecommendationRecord(s1, List.of(dishA.getId()));
        WaiterNotificationEvent ev1 = createCustomerOrderEventWithRecord(
                "PENDING", r1.getId(), List.of(orderItem(dishA.getId(), dishA.getName(), dishA.getPrice(), 1)));

        // Order 2: 2 x dishB (28.00 * 2 = 56.00)
        DiningSession s2 = createBoundSession("openid-agg-2");
        RecommendationRecord r2 = createRecommendationRecord(s2, List.of(dishB.getId()));
        WaiterNotificationEvent ev2 = createCustomerOrderEventWithRecord(
                "PENDING", r2.getId(), List.of(orderItem(dishB.getId(), dishB.getName(), dishB.getPrice(), 2)));

        // Confirm and serve both
        waiterNotificationService.updateOrderStatus(ev1.getId(), "CONFIRMED", waiterId);
        waiterNotificationService.updateOrderStatus(ev1.getId(), "SERVED", waiterId);
        waiterNotificationService.updateOrderStatus(ev2.getId(), "CONFIRMED", waiterId);
        waiterNotificationService.updateOrderStatus(ev2.getId(), "SERVED", waiterId);

        // Expected revenue: 98 + 56 = 154
        UserPrincipal principal = createWaiterPrincipal(waiterId);
        BigDecimal totalRev = (BigDecimal) waiterRecommendController.getMyRevenue(principal).getData().get("revenue");
        assertThat(totalRev).isEqualByComparingTo(new BigDecimal("154.00"));

        // Cancel Order 1 via dish return -> revenue becomes 56
        waiterNotificationService.updateDishStatus(ev1.getId(), dishA.getId(), "RETURNED", waiterId);
        BigDecimal postCancelRev = (BigDecimal) waiterRecommendController.getMyRevenue(principal).getData().get("revenue");
        assertThat(postCancelRev).isEqualByComparingTo(new BigDecimal("56.00"));
    }

    // =========================================================================
    // TIER 4: Real-World Multi-Step End-to-End User Workflows
    // =========================================================================

    @Test
    @DisplayName("Tier 4 - AC4: Full End-to-End Customer Dining & Waiter Fulfillment Journey")
    void tier4_test16_fullCustomerToWaiterFulfillmentJourney() {
        // Step 1: Customer binds session
        CustomerSessionBindRequest bindReq = new CustomerSessionBindRequest();
        bindReq.setStoreId(testStore.getId());
        bindReq.setTableId(testTable.getId());
        bindReq.setOpenid("e2e-workflow-user");
        bindReq.setPrivacyAccepted(true);
        bindReq.setConsentVersion("v1.0");

        CustomerSessionBindResponse bindResp = customerDiningController.bindTable(bindReq).getData();
        assertThat(bindResp.getSessionId()).startsWith("sess_");

        // Step 2: Trigger recommendation with mock result
        RecommendDishDTO recDish = new RecommendDishDTO();
        recDish.setDishId(dishA.getId());
        recDish.setName(dishA.getName());
        recDish.setPrice(dishA.getPrice());
        recDish.setScore(95);

        RecommendationRecord record = new RecommendationRecord();
        record.setStoreId(testStore.getId());
        record.setTableId(testTable.getId());
        record.setSessionId(bindResp.getSessionId());
        record.setRecommendedDishIds(dishA.getId().toString());
        recommendationRecordMapper.insert(record);

        RecommendWithScriptDTO mockResult = new RecommendWithScriptDTO();
        mockResult.setRecordId(record.getId());
        mockResult.setOpeningScript("欢迎光临，为您推荐招牌菜");
        mockResult.setRecommendations(List.of(recDish));
        when(recommendService.recommendByTags(any(), any(), any())).thenReturn(mockResult);

        CustomerRecommendTriggerRequest triggerReq = new CustomerRecommendTriggerRequest();
        triggerReq.setSessionId(bindResp.getSessionId());
        triggerReq.setOpenid("e2e-workflow-user");
        RecommendWithScriptDTO triggerResp = customerDiningController.triggerRecommendation(triggerReq).getData();
        assertThat(triggerResp.getRecordId()).isEqualTo(record.getId());

        // Step 3: Customer submits order (Deferred stock check)
        int stockBefore = dishMapper.selectById(dishA.getId()).getStock();
        CustomerOrderSubmitRequest orderReq = new CustomerOrderSubmitRequest();
        orderReq.setSessionId(bindResp.getSessionId());
        orderReq.setOpenid("e2e-workflow-user");
        orderReq.setItems(List.of(submitItem(dishA.getId(), 1)));

        CustomerOrderSubmitResponse orderResp = customerDiningController.submitOrder(orderReq).getData();
        assertThat(orderResp.getTotalQuantity()).isEqualTo(1);

        // Stock atomically deducted on submit (Feature 5)
        assertThat(dishMapper.selectById(dishA.getId()).getStock()).isEqualTo(stockBefore - 1);

        // Step 4: Waiter receives order notification and confirms
        List<WaiterOrderDTO> orders = waiterNotificationService.listOrders(testStore.getId(), "PENDING", 10);
        assertThat(orders).isNotEmpty();
        Long orderId = orders.get(0).getId();

        Long waiterId = 7777L;
        waiterNotificationService.updateOrderStatus(orderId, "CONFIRMED", waiterId);

        // Stock remains correctly deducted without double deduction
        assertThat(dishMapper.selectById(dishA.getId()).getStock()).isEqualTo(stockBefore - 1);

        // Step 5: Waiter serves dishes
        WaiterOrderDTO servedOrder = waiterNotificationService.updateOrderStatus(orderId, "SERVED", waiterId);
        assertThat(servedOrder.getStatus()).isEqualTo("SERVED");

        // Step 6: Verify revenue
        BigDecimal rev = (BigDecimal) waiterRecommendController.getMyRevenue(createWaiterPrincipal(waiterId)).getData().get("revenue");
        assertThat(rev).isEqualByComparingTo(dishA.getPrice());

        // Step 7: Checkout session
        CustomerSessionCheckoutRequest checkoutReq = new CustomerSessionCheckoutRequest();
        checkoutReq.setSessionId(bindResp.getSessionId());
        checkoutReq.setOpenid("e2e-workflow-user");
        CustomerSessionCheckoutResponse checkoutResp = customerDiningController.checkoutSession(checkoutReq).getData();
        assertThat(checkoutResp.getSessionStatus()).isEqualTo("PAID");
    }

    @Test
    @DisplayName("Tier 4 - AC4: Full End-to-End Customer Order Cancellation Journey")
    void tier4_test17_fullSelfServiceOrderCancellationJourney() {
        int initialStock = dishMapper.selectById(dishB.getId()).getStock();
        Long waiterId = 8888L;

        DiningSession session = createBoundSession("openid-cancel-journey");
        RecommendationRecord record = createRecommendationRecord(session, List.of(dishB.getId()));

        WaiterNotificationEvent event = createCustomerOrderEventWithRecord(
                "PENDING", record.getId(), List.of(orderItem(dishB.getId(), dishB.getName(), dishB.getPrice(), 2)));

        // Waiter confirms and serves order
        waiterNotificationService.updateOrderStatus(event.getId(), "CONFIRMED", waiterId);
        waiterNotificationService.updateOrderStatus(event.getId(), "SERVED", waiterId);
        assertThat(dishMapper.selectById(dishB.getId()).getStock()).isEqualTo(initialStock - 2);

        // Revenue attributed
        BigDecimal revBefore = (BigDecimal) waiterRecommendController.getMyRevenue(createWaiterPrincipal(waiterId)).getData().get("revenue");
        assertThat(revBefore).isGreaterThan(BigDecimal.ZERO);

        // Customer returns order via waiter
        waiterNotificationService.updateDishStatus(event.getId(), dishB.getId(), "RETURNED", waiterId);

        // Stock restored back to initial level
        assertThat(dishMapper.selectById(dishB.getId()).getStock()).isEqualTo(initialStock);

        // Revenue completely offset
        BigDecimal revAfter = (BigDecimal) waiterRecommendController.getMyRevenue(createWaiterPrincipal(waiterId)).getData().get("revenue");
        assertThat(revAfter).isEqualByComparingTo(BigDecimal.ZERO);
    }

    // =========================================================================
    // Test Data Helpers
    // =========================================================================

    private DiningSession createBoundSession(String openid) {
        CustomerSessionBindRequest req = new CustomerSessionBindRequest();
        req.setStoreId(testStore.getId());
        req.setTableId(testTable.getId());
        req.setOpenid(openid);
        req.setPrivacyAccepted(true);
        req.setConsentVersion("v1");
        CustomerSessionBindResponse resp = customerDiningService.bindTable(req);
        return diningSessionMapper.selectById(resp.getSessionId());
    }

    private RecommendationRecord createRecommendationRecord(DiningSession session, List<Long> dishIds) {
        RecommendationRecord record = new RecommendationRecord();
        record.setStoreId(session.getStoreId());
        record.setTableId(session.getTableId());
        record.setSessionId(session.getId());
        record.setQueryText("test e2e recommendation");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < dishIds.size(); i++) {
            if (i > 0) sb.append(",");
            sb.append(dishIds.get(i));
        }
        record.setRecommendedDishIds(sb.toString());
        recommendationRecordMapper.insert(record);

        session.setRecommendationRecordId(record.getId());
        session.setIsRecommendationReady(1);
        diningSessionMapper.updateById(session);
        return record;
    }

    private WaiterNotificationEvent createCustomerOrderEvent(String status, List<CustomerOrderItemDTO> items) {
        return createCustomerOrderEventWithRecord(status, null, items);
    }

    private WaiterNotificationEvent createCustomerOrderEventWithRecord(String status, Long recordId, List<CustomerOrderItemDTO> items) {
        WaiterNotificationEvent event = new WaiterNotificationEvent();
        event.setStoreId(testStore.getId());
        event.setEventType("CUSTOMER_ORDER");
        event.setStatus(status);

        try {
            com.example.foodrecommend.dto.WaiterRecommendationEventDTO payload =
                    new com.example.foodrecommend.dto.WaiterRecommendationEventDTO();
            payload.setType("CUSTOMER_ORDER");
            payload.setStoreId(testStore.getId());
            payload.setTableId(testTable.getId());
            payload.setTableNumber(testTable.getTableNumber());
            payload.setRecordId(recordId);
            payload.setStatus(status);
            payload.setItems(items);

            BigDecimal totalAmount = BigDecimal.ZERO;
            int totalQty = 0;
            if (items != null) {
                for (CustomerOrderItemDTO item : items) {
                    int q = item.getQuantity() != null ? item.getQuantity() : 1;
                    totalQty += q;
                    BigDecimal p = item.getPrice() != null ? item.getPrice() : BigDecimal.ZERO;
                    totalAmount = totalAmount.add(p.multiply(BigDecimal.valueOf(q)));

                    // Pre-seed recommendation_feedback row if recordId is present
                    if (recordId != null) {
                        RecommendationFeedback fb = new RecommendationFeedback();
                        fb.setRecordId(recordId);
                        fb.setAdoptedDishId(item.getDishId());
                        fb.setQuantity(q);
                        fb.setWaiterId(0L);
                        fb.setRating(5);
                        fb.setNote("E2E Test Self-Service Feedback");
                        recommendationFeedbackMapper.insert(fb);
                    }
                }
            }
            payload.setTotalQuantity(totalQty);
            payload.setTotalAmount(totalAmount);

            event.setPayloadJson(objectMapper.writeValueAsString(payload));
        } catch (Exception e) {
            throw new RuntimeException(e);
        }

        waiterNotificationEventMapper.insert(event);
        return event;
    }
}
