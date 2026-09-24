package com.example.foodrecommend.empirical;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.foodrecommend.dto.*;
import com.example.foodrecommend.entity.*;
import com.example.foodrecommend.mapper.*;
import com.example.foodrecommend.security.PrivacyCryptoService;
import com.example.foodrecommend.service.CustomerReviewService;
import com.example.foodrecommend.service.impl.OwnerCustomerServiceImpl;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Milestone 4 & 5 Empirical Integration Test Suite:
 * Management-side Customer Consumption Traceability & Owner Dish Quality Overview.
 */
public class Milestone4OwnerManagementTest {

    private UserMapper userMapper;
    private WaiterNotificationEventMapper eventMapper;
    private DishReviewMapper dishReviewMapper;
    private DishReviewTagMapper dishReviewTagMapper;
    private DishAnomalyLogMapper dishAnomalyLogMapper;
    private DishMapper dishMapper;
    private PrivacyCryptoService privacyCryptoService;
    private CustomerReviewService customerReviewService;
    private DiningSessionMapper diningSessionMapper;
    private ObjectMapper objectMapper;

    private OwnerCustomerServiceImpl ownerCustomerService;

    @BeforeEach
    void setUp() {
        userMapper = mock(UserMapper.class);
        eventMapper = mock(WaiterNotificationEventMapper.class);
        dishReviewMapper = mock(DishReviewMapper.class);
        dishReviewTagMapper = mock(DishReviewTagMapper.class);
        dishAnomalyLogMapper = mock(DishAnomalyLogMapper.class);
        dishMapper = mock(DishMapper.class);
        privacyCryptoService = mock(PrivacyCryptoService.class);
        customerReviewService = mock(CustomerReviewService.class);
        diningSessionMapper = mock(DiningSessionMapper.class);
        objectMapper = new ObjectMapper();

        when(privacyCryptoService.decryptNullable(any())).thenAnswer(inv -> inv.getArgument(0));

        ownerCustomerService = new OwnerCustomerServiceImpl(
                userMapper, eventMapper, dishReviewMapper, dishReviewTagMapper,
                dishAnomalyLogMapper, dishMapper, privacyCryptoService,
                customerReviewService, objectMapper
        );
        org.springframework.test.util.ReflectionTestUtils.setField(ownerCustomerService, "diningSessionMapper", diningSessionMapper);
    }

    @Nested
    @DisplayName("R5.1: Customer Management & Consumption Aggregation")
    class CustomerListTests {

        @Test
        @DisplayName("1.1 listCustomers aggregates order count, total spend, and last table for customer")
        void testListCustomersAggregation() throws Exception {
            // Given: 1 customer user
            User user = new User();
            user.setId(101L);
            user.setUsername("wx_cust_101");
            user.setRealName("张顾客");
            user.setPhone("13812345678");
            user.setOpenid("wx_openid_101");
            user.setRole("CUSTOMER");
            user.setCreateTime(LocalDateTime.now().minusDays(3));

            when(userMapper.selectList(any())).thenReturn(List.of(user));

            // Given: 2 completed orders for this customer
            WaiterRecommendationEventDTO order1 = new WaiterRecommendationEventDTO();
            order1.setOrderId(1001L);
            order1.setOpenid("wx_openid_101");
            order1.setTableNumber("A01");
            order1.setPartySize(3);
            order1.setStatus("PAID");
            order1.setTotalAmount(new BigDecimal("128.50"));
            order1.setCreateTime("2026-09-18 19:00:00");

            WaiterRecommendationEventDTO order2 = new WaiterRecommendationEventDTO();
            order2.setOrderId(1002L);
            order2.setOpenid("wx_openid_101");
            order2.setTableNumber("B02");
            order2.setPartySize(2);
            order2.setStatus("PAID");
            order2.setTotalAmount(new BigDecimal("88.00"));
            order2.setCreateTime("2026-09-19 12:30:00");

            WaiterNotificationEvent ev1 = new WaiterNotificationEvent();
            ev1.setId(1001L);
            ev1.setPayloadJson(objectMapper.writeValueAsString(order1));
            ev1.setCreateTime(LocalDateTime.now().minusDays(2));

            WaiterNotificationEvent ev2 = new WaiterNotificationEvent();
            ev2.setId(1002L);
            ev2.setPayloadJson(objectMapper.writeValueAsString(order2));
            ev2.setCreateTime(LocalDateTime.now().minusDays(1));

            when(eventMapper.selectList(any())).thenReturn(List.of(ev1, ev2));

            // When
            List<OwnerCustomerVO> customers = ownerCustomerService.listCustomers(null, 1L);

            // Then
            assertThat(customers).hasSize(1);
            OwnerCustomerVO c = customers.get(0);
            assertThat(c.getOpenid()).isEqualTo("wx_openid_101");
            assertThat(c.getNickname()).isEqualTo("张顾客");
            assertThat(c.getOrderCount()).isEqualTo(2);
            assertThat(c.getTotalSpend()).isEqualByComparingTo(new BigDecimal("216.50"));
            assertThat(c.getLastTableNumber()).isEqualTo("A01");
        }
    }

    @Nested
    @DisplayName("R5.2: Order Traceability with 6 Core Traceability Fields")
    class OrderTraceabilityTests {

        @Test
        @DisplayName("2.1 traceOrders returns full 6 traceability fields and linked customer review")
        void testTraceOrdersWithReview() throws Exception {
            CustomerOrderItemDTO item1 = new CustomerOrderItemDTO();
            item1.setDishId(11L);
            item1.setDishName("红烧排骨");
            item1.setPrice(new BigDecimal("58.00"));
            item1.setQuantity(2);

            WaiterRecommendationEventDTO payload = new WaiterRecommendationEventDTO();
            payload.setOrderId(2001L);
            payload.setBatchNumber(1);
            payload.setSessionId("sess_trace_001");
            payload.setStoreId(1L);
            payload.setTableId(5L);
            payload.setTableNumber("A08");
            payload.setPartySize(4);
            payload.setOpenid("wx_openid_trace");
            payload.setStatus("PAID");
            payload.setTotalAmount(new BigDecimal("116.00"));
            payload.setCreateTime("2026-09-20 01:00:00");
            payload.setItems(List.of(item1));

            WaiterNotificationEvent ev = new WaiterNotificationEvent();
            ev.setId(2001L);
            ev.setSessionId("sess_trace_001");
            ev.setStoreId(1L);
            ev.setStatus("PAID");
            ev.setPayloadJson(objectMapper.writeValueAsString(payload));
            ev.setCreateTime(LocalDateTime.now());

            when(eventMapper.selectList(any())).thenReturn(List.of(ev));

            // Review details mock
            CustomerOrderReviewDetailDTO reviewDetail = CustomerOrderReviewDetailDTO.builder()
                    .reviewed(true)
                    .hasReviewed(true)
                    .overallRating(5)
                    .serviceRating(4)
                    .tableNumber("A08")
                    .build();
            when(customerReviewService.getOrderReviewDetail(eq(2001L), eq("sess_trace_001"), eq("wx_openid_trace")))
                    .thenReturn(reviewDetail);

            // When
            List<OwnerOrderTraceVO> traces = ownerCustomerService.traceOrders(2001L, "A08", null, null, null, 1L);

            // Then
            assertThat(traces).hasSize(1);
            OwnerOrderTraceVO trace = traces.get(0);
            assertThat(trace.getOrderId()).isEqualTo(2001L);
            assertThat(trace.getSessionId()).isEqualTo("sess_trace_001");
            assertThat(trace.getTableNumber()).isEqualTo("A08");
            assertThat(trace.getPartySize()).isEqualTo(4);
            assertThat(trace.getOpenid()).isEqualTo("wx_openid_trace");
            assertThat(trace.getStatus()).isEqualTo("PAID");
            assertThat(trace.getTotalAmount()).isEqualByComparingTo(new BigDecimal("116.00"));
            assertThat(trace.getItems()).hasSize(1);
            assertThat(trace.getItems().get(0).getDishName()).isEqualTo("红烧排骨");
            assertThat(trace.getHasReviewed()).isTrue();
            assertThat(trace.getOverallRating()).isEqualTo(5);
        }

        @Test
        @DisplayName("2.2 traceOrders retains PAID payment status even if dining session was subsequently CANCELLED")
        void testTraceOrdersRetainsPaidStatusEvenIfSessionCancelled() throws Exception {
            WaiterRecommendationEventDTO payload = new WaiterRecommendationEventDTO();
            payload.setOrderId(2002L);
            payload.setSessionId("sess_paid_then_cancelled");
            payload.setStoreId(1L);
            payload.setTableId(5L);
            payload.setTableNumber("A05");
            payload.setOpenid("wx_openid_test");
            payload.setStatus("SERVED");
            payload.setPaymentStatus("PAID");
            payload.setPaidTime("2026-09-23 17:52:39");
            payload.setTotalAmount(new BigDecimal("98.00"));
            payload.setItems(Collections.emptyList());

            WaiterNotificationEvent ev = new WaiterNotificationEvent();
            ev.setId(2002L);
            ev.setSessionId("sess_paid_then_cancelled");
            ev.setStoreId(1L);
            ev.setStatus("SERVED");
            ev.setPayloadJson(objectMapper.writeValueAsString(payload));
            ev.setCreateTime(LocalDateTime.now());

            when(eventMapper.selectList(any())).thenReturn(List.of(ev));

            DiningSession cancelledSession = new DiningSession();
            cancelledSession.setId("sess_paid_then_cancelled");
            cancelledSession.setStatus("CANCELLED");
            cancelledSession.setTableId(5L);
            when(diningSessionMapper.selectById("sess_paid_then_cancelled")).thenReturn(cancelledSession);

            List<OwnerOrderTraceVO> traces = ownerCustomerService.traceOrders(2002L, null, null, null, null, 1L);

            assertThat(traces).hasSize(1);
            OwnerOrderTraceVO vo = traces.get(0);
            assertThat(vo.getPaymentStatus()).isEqualTo("PAID");
            assertThat(vo.getSessionStatus()).isEqualTo("CANCELLED");
        }
    }

    @Nested
    @DisplayName("R5.3: Owner Dish Quality Overview & Self-Evolution Dashboard")
    class DishQualityOverviewTests {

        @Test
        @DisplayName("3.1 getQualityOverview computes positive rate, top dishes, warning dishes, and reviews")
        void testQualityOverview() {
            // Dishes
            Dish d1 = new Dish();
            d1.setId(11L);
            d1.setName("红烧排骨");

            Dish d2 = new Dish();
            d2.setId(12L);
            d2.setName("清炒时蔬");

            when(dishMapper.selectList(any())).thenReturn(List.of(d1, d2));

            // Reviews: 3 5-star reviews for d1, 1 2-star review for d2
            DishReview r1 = new DishReview();
            r1.setId(1L); r1.setDishId(11L); r1.setRating(5); r1.setAuditStatus("APPROVED"); r1.setContent("好吃");
            r1.setCreateTime(LocalDateTime.now());

            DishReview r2 = new DishReview();
            r2.setId(2L); r2.setDishId(11L); r2.setRating(5); r2.setAuditStatus("APPROVED"); r2.setContent("棒");
            r2.setCreateTime(LocalDateTime.now());

            DishReview r3 = new DishReview();
            r3.setId(3L); r3.setDishId(11L); r3.setRating(4); r3.setAuditStatus("APPROVED"); r3.setContent("不错");
            r3.setCreateTime(LocalDateTime.now());

            DishReview r4 = new DishReview();
            r4.setId(4L); r4.setDishId(12L); r4.setRating(2); r4.setAuditStatus("APPROVED"); r4.setContent("偏咸");
            r4.setCreateTime(LocalDateTime.now());

            when(dishReviewMapper.selectList(any())).thenReturn(List.of(r1, r2, r3, r4));

            // Tags
            DishReviewTag t1 = new DishReviewTag();
            t1.setReviewId(1L); t1.setDishId(11L); t1.setTagName("鲜嫩多汁"); t1.setPolarity(1);
            DishReviewTag t2 = new DishReviewTag();
            t2.setReviewId(4L); t2.setDishId(12L); t2.setTagName("偏咸"); t2.setPolarity(-1);
            when(dishReviewTagMapper.selectList(any())).thenReturn(List.of(t1, t2));

            // Anomalies
            DishAnomalyLog anomaly = DishAnomalyLog.builder()
                    .id(1L)
                    .storeId(1L)
                    .dishId(12L)
                    .anomalyType("NEGATIVE_SURGE")
                    .severity("HIGH")
                    .triggerReason("近7天【偏咸】标签占比高")
                    .chefRecommendation("减少生抽用量")
                    .status("UNRESOLVED")
                    .createTime(LocalDateTime.now())
                    .build();
            when(dishAnomalyLogMapper.selectList(any())).thenReturn(List.of(anomaly));

            // When
            DishQualityOverviewVO vo = ownerCustomerService.getQualityOverview(1L);

            // Then
            assertThat(vo.getTotalReviews()).isEqualTo(4L);
            assertThat(vo.getPositiveRate()).isEqualTo(75.0); // 3 of 4 are >= 4 stars
            assertThat(vo.getUnresolvedAnomalyCount()).isEqualTo(1L);

            // Top Dishes: d1 is top with 4.7 stars
            assertThat(vo.getTopDishes()).isNotEmpty();
            assertThat(vo.getTopDishes().get(0).getDishId()).isEqualTo(11L);
            assertThat(vo.getTopDishes().get(0).getAverageRating()).isEqualTo(4.7);
            assertThat(vo.getTopDishes().get(0).getTopTags()).contains("鲜嫩多汁");

            // Warning Dishes: d2 has rating 2.0 < 4.0
            assertThat(vo.getWarningDishes()).isNotEmpty();
            assertThat(vo.getWarningDishes().get(0).getDishId()).isEqualTo(12L);
            assertThat(vo.getWarningDishes().get(0).getAverageRating()).isEqualTo(2.0);

            // Anomalies
            assertThat(vo.getRecentAnomalies()).hasSize(1);
            assertThat(vo.getRecentAnomalies().get(0).getDishName()).isEqualTo("清炒时蔬");
            assertThat(vo.getRecentAnomalies().get(0).getChefRecommendation()).isEqualTo("减少生抽用量");

            // Recent Reviews
            assertThat(vo.getRecentReviews()).hasSize(4);
        }
    }
}
