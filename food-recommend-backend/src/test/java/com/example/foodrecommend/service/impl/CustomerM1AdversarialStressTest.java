package com.example.foodrecommend.service.impl;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.example.foodrecommend.common.BusinessException;
import com.example.foodrecommend.dto.CustomerOrderItemDTO;
import com.example.foodrecommend.dto.CustomerOrderSubmitRequest;
import com.example.foodrecommend.dto.CustomerOrderSubmitResponse;
import com.example.foodrecommend.dto.CustomerSessionCheckoutRequest;
import com.example.foodrecommend.dto.copilot.CustomerCopilotChatRequest;
import com.example.foodrecommend.dto.copilot.CustomerCopilotChatResponse;
import com.example.foodrecommend.engine.AgentB1CustomerCopilotEngine;
import com.example.foodrecommend.entity.DiningSession;
import com.example.foodrecommend.entity.DiningSessionMember;
import com.example.foodrecommend.entity.Dish;
import com.example.foodrecommend.entity.StoreTable;
import com.example.foodrecommend.mapper.CustomerGlobalProfileMapper;
import com.example.foodrecommend.mapper.DiningSessionMapper;
import com.example.foodrecommend.mapper.DiningSessionMemberMapper;
import com.example.foodrecommend.mapper.DishMapper;
import com.example.foodrecommend.mapper.RecommendationFeedbackMapper;
import com.example.foodrecommend.mapper.RecommendationRecordMapper;
import com.example.foodrecommend.mapper.StoreTableMapper;
import com.example.foodrecommend.service.CustomerRateLimitService;
import com.example.foodrecommend.service.CustomerSessionLockService;
import com.example.foodrecommend.service.DishService;
import com.example.foodrecommend.service.WaiterNotificationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
public class CustomerM1AdversarialStressTest {

    @Mock
    private StoreTableMapper storeTableMapper;
    @Mock
    private DiningSessionMapper diningSessionMapper;
    @Mock
    private DiningSessionMemberMapper diningSessionMemberMapper;
    @Mock
    private CustomerGlobalProfileMapper customerGlobalProfileMapper;
    @Mock
    private RecommendationRecordMapper recommendationRecordMapper;
    @Mock
    private RecommendationFeedbackMapper recommendationFeedbackMapper;
    @Mock
    private DishService dishService;
    @Mock
    private DishMapper dishMapper;
    @Mock
    private WaiterNotificationService waiterNotificationService;
    @Mock
    private CustomerRateLimitService customerRateLimitService;
    @Mock
    private CustomerSessionLockService customerSessionLockService;
    @Mock
    private TransactionTemplate transactionTemplate;
    @Mock
    private AgentB1CustomerCopilotEngine copilotEngine;
    @Mock
    private SimpMessagingTemplate messagingTemplate;

    @Mock
    private com.example.foodrecommend.service.EmbeddingService embeddingService;
    @Mock
    private com.example.foodrecommend.service.VectorSearchService vectorSearchService;

    @InjectMocks
    private CustomerDiningServiceImpl diningService;

    @InjectMocks
    private CustomerCopilotServiceImpl copilotService;

    @InjectMocks
    private DishServiceImpl dishServiceImpl;

    @BeforeEach
    void setUp() {
        lenient().when(customerSessionLockService.executeWithSessionLock(any(), any()))
                .thenAnswer(invocation -> ((java.util.function.Supplier<?>) invocation.getArgument(1)).get());
        lenient().when(transactionTemplate.execute(any())).thenAnswer(invocation -> {
            TransactionCallback<?> callback = invocation.getArgument(0);
            return callback.doInTransaction(null);
        });
    }

    // =========================================================================
    // SECTION 1: Atomic Stock Deduction & Spec Aggregation Stress
    // =========================================================================

    @Test
    @DisplayName("[STRESS-BE-01] Multi-spec aggregation: Same dish ordered with multiple specs correctly aggregates total quantity for atomic stock check")
    void testStockDeductionMultiSpecAggregationSuccess() {
        DiningSession session = new DiningSession();
        session.setId("sess_spec_success");
        session.setStoreId(1L);
        session.setTableId(10L);
        session.setPartySize(2);
        session.setStatus("ACTIVE");

        when(diningSessionMapper.selectById("sess_spec_success")).thenReturn(session);
        when(diningSessionMemberMapper.selectCount(any())).thenReturn(1L);

        StoreTable table = new StoreTable();
        table.setId(10L);
        table.setStoreId(1L);
        table.setTableNumber("T10");
        table.setStatus(1);
        when(storeTableMapper.selectById(10L)).thenReturn(table);

        Dish dish101 = new Dish();
        dish101.setId(101L);
        dish101.setName("招牌烤鱼");
        dish101.setPrice(new BigDecimal("88.00"));
        dish101.setStock(10);
        dish101.setStatus(1);
        when(dishService.getById(101L)).thenReturn(dish101);

        // Same dish 101 ordered in 2 different specs: 3x 微辣, 4x 特辣 -> total 7 <= stock 10
        CustomerOrderSubmitRequest.Item item1 = new CustomerOrderSubmitRequest.Item();
        item1.setDishId(101L);
        item1.setQuantity(3);
        item1.setSpecification("微辣");

        CustomerOrderSubmitRequest.Item item2 = new CustomerOrderSubmitRequest.Item();
        item2.setDishId(101L);
        item2.setQuantity(4);
        item2.setSpecification("特辣");

        CustomerOrderSubmitRequest req = new CustomerOrderSubmitRequest();
        req.setSessionId("sess_spec_success");
        req.setOpenid("user_member_1");
        req.setItems(List.of(item1, item2));

        CustomerOrderSubmitResponse resp = diningService.submitOrder(req);

        assertThat(resp).isNotNull();
        assertThat(resp.getTotalQuantity()).isEqualTo(7);
        assertThat(resp.getTotalAmount()).isEqualByComparingTo(new BigDecimal("616.00")); // 7 * 88
        assertThat(resp.getItems()).hasSize(2);

        // Atomic deduction must be called with aggregated total = 7
        verify(dishService, times(1)).deductStock(101L, 7);
        verify(waiterNotificationService, times(1)).publishCustomerOrder(eq(session), eq(table), any(), any());
    }

    @Test
    @DisplayName("[STRESS-BE-02] Multi-spec stock overrun: Aggregated quantity exceeding stock is rejected atomically before deduction")
    void testStockDeductionMultiSpecAggregationOverrun() {
        DiningSession session = new DiningSession();
        session.setId("sess_spec_overrun");
        session.setStoreId(1L);
        session.setTableId(10L);
        session.setPartySize(2);
        session.setStatus("ACTIVE");

        when(diningSessionMapper.selectById("sess_spec_overrun")).thenReturn(session);
        when(diningSessionMemberMapper.selectCount(any())).thenReturn(1L);

        StoreTable table = new StoreTable();
        table.setId(10L);
        table.setStoreId(1L);
        table.setTableNumber("T10");
        table.setStatus(1);
        when(storeTableMapper.selectById(10L)).thenReturn(table);

        Dish dish101 = new Dish();
        dish101.setId(101L);
        dish101.setName("限量烤鸭");
        dish101.setPrice(new BigDecimal("128.00"));
        dish101.setStock(5); // stock is only 5
        dish101.setStatus(1);
        when(dishService.getById(101L)).thenReturn(dish101);

        // Line 1: 3x "脆皮", Line 2: 3x "原味" -> total 6 > stock 5
        CustomerOrderSubmitRequest.Item item1 = new CustomerOrderSubmitRequest.Item();
        item1.setDishId(101L);
        item1.setQuantity(3);
        item1.setSpecification("脆皮");

        CustomerOrderSubmitRequest.Item item2 = new CustomerOrderSubmitRequest.Item();
        item2.setDishId(101L);
        item2.setQuantity(3);
        item2.setSpecification("原味");

        CustomerOrderSubmitRequest req = new CustomerOrderSubmitRequest();
        req.setSessionId("sess_spec_overrun");
        req.setOpenid("user_member_1");
        req.setItems(List.of(item1, item2));

        assertThatThrownBy(() -> diningService.submitOrder(req))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("库存不足")
                .hasMessageContaining("限量烤鸭");

        // Zero deductions permitted
        verify(dishService, never()).deductStock(any(), anyInt());
        verifyNoInteractions(waiterNotificationService);
    }

    @Test
    @DisplayName("[STRESS-BE-03] Concurrency simulation on DishServiceImpl.deductStock: Atomic DB row update controls stock depletion")
    void testDishServiceImplConcurrentDeductStock() throws InterruptedException {
        Dish dish = new Dish();
        dish.setId(301L);
        dish.setName("特价龙虾");
        dish.setStock(5);
        dish.setStatus(1);

        // Inject mock dishMapper into dishServiceImpl
        org.springframework.test.util.ReflectionTestUtils.setField(dishServiceImpl, "baseMapper", dishMapper);

        // Simulate atomic update rows: exactly 5 succeed, subsequent ones return 0 rows (depleted)
        // CFG-2：DishServiceImpl 现在走 DishMapper.deductStock（占位符绑定条件更新）
        AtomicInteger remaining = new AtomicInteger(5);
        when(dishMapper.selectById(301L)).thenReturn(dish);
        when(dishMapper.deductStock(eq(301L), anyInt())).thenAnswer(invocation -> {
            if (remaining.decrementAndGet() >= 0) {
                return 1; // 1 row updated
            } else {
                return 0; // 0 rows updated (stock exhausted)
            }
        });

        int totalThreads = 15;
        ExecutorService executor = Executors.newFixedThreadPool(totalThreads);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch endLatch = new CountDownLatch(totalThreads);

        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger failureCount = new AtomicInteger(0);

        for (int i = 0; i < totalThreads; i++) {
            executor.submit(() -> {
                try {
                    startLatch.await();
                    dishServiceImpl.deductStock(301L, 1);
                    successCount.incrementAndGet();
                } catch (BusinessException e) {
                    if (e.getMessage().contains("库存不足")) {
                        failureCount.incrementAndGet();
                    }
                } catch (Exception ignored) {
                } finally {
                    endLatch.countDown();
                }
            });
        }

        startLatch.countDown();
        endLatch.await();
        executor.shutdown();

        assertThat(successCount.get()).isEqualTo(5);
        assertThat(failureCount.get()).isEqualTo(10);
    }

    // =========================================================================
    // SECTION 2: Customer Session Isolation Stress
    // =========================================================================

    @Test
    @DisplayName("[STRESS-BE-04] Session isolation in Copilot chat: Non-member openid is strictly blocked")
    void testCopilotChatSessionIsolationBlocked() {
        CustomerCopilotChatRequest req = CustomerCopilotChatRequest.builder()
                .sessionId("sess_table_A")
                .openid("hacker_or_stranger")
                .message("查看当前桌消费账单")
                .build();

        // Mock: diningSessionMemberMapper returns 0 count for this openid + session
        when(diningSessionMemberMapper.selectCount(any())).thenReturn(0L);

        assertThatThrownBy(() -> copilotService.chat(req))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("openid is not a member of this session");

        verifyNoInteractions(copilotEngine);
    }

    @Test
    @DisplayName("[STRESS-BE-05] Session isolation in Copilot chat: Verified session member passes assertion")
    void testCopilotChatSessionIsolationAllowed() {
        CustomerCopilotChatRequest req = CustomerCopilotChatRequest.builder()
                .sessionId("sess_table_A")
                .openid("valid_dining_customer")
                .message("你好")
                .build();

        when(diningSessionMemberMapper.selectCount(any())).thenReturn(1L);

        DiningSession session = new DiningSession();
        session.setId("sess_table_A");
        session.setStoreId(1L);
        session.setTableId(2L);
        when(diningSessionMapper.selectById("sess_table_A")).thenReturn(session);

        StoreTable table = new StoreTable();
        table.setId(2L);
        table.setTableNumber("A02");
        when(storeTableMapper.selectById(2L)).thenReturn(table);

        when(dishService.listAvailable()).thenReturn(Collections.emptyList());
        when(copilotEngine.analyze(any(), any(), any())).thenReturn(CustomerCopilotChatResponse.builder()
                .reply("您好！很高兴为您服务。")
                .build());

        CustomerCopilotChatResponse resp = copilotService.chat(req);
        assertThat(resp).isNotNull();
        assertThat(resp.getReply()).contains("很高兴为您服务");
    }

    @Test
    @DisplayName("[STRESS-BE-06] Session isolation in submitOrder: Cross-table ordering by non-member throws exception")
    void testSubmitOrderSessionIsolationBlocked() {
        DiningSession session = new DiningSession();
        session.setId("sess_table_B");
        session.setStoreId(1L);
        session.setTableId(5L);
        session.setStatus("ACTIVE");

        when(diningSessionMapper.selectById("sess_table_B")).thenReturn(session);
        // User is NOT a member of sess_table_B
        when(diningSessionMemberMapper.selectCount(any())).thenReturn(0L);

        CustomerOrderSubmitRequest req = new CustomerOrderSubmitRequest();
        req.setSessionId("sess_table_B");
        req.setOpenid("trespasser_user");
        req.setItems(List.of(new CustomerOrderSubmitRequest.Item()));

        assertThatThrownBy(() -> diningService.submitOrder(req))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("openid is not a member of this session");

        verify(dishService, never()).deductStock(any(), anyInt());
    }

    @Test
    @DisplayName("[STRESS-BE-07] Session isolation in checkoutSession: Cross-table checkout by non-member throws exception")
    void testCheckoutSessionIsolationBlocked() {
        DiningSession session = new DiningSession();
        session.setId("sess_table_C");
        session.setStoreId(1L);
        session.setTableId(8L);
        session.setStatus("ACTIVE");

        when(diningSessionMapper.selectById("sess_table_C")).thenReturn(session);
        // User is NOT a member of sess_table_C
        when(diningSessionMemberMapper.selectCount(any())).thenReturn(0L);

        CustomerSessionCheckoutRequest req = new CustomerSessionCheckoutRequest();
        req.setSessionId("sess_table_C");
        req.setOpenid("unauthorized_checkout_user");

        assertThatThrownBy(() -> diningService.checkoutSession(req))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("openid is not a member of this session");
    }
}
