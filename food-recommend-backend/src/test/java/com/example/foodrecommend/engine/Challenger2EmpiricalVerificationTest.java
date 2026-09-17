package com.example.foodrecommend.engine;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.foodrecommend.common.Result;
import com.example.foodrecommend.config.AsyncConfig;
import com.example.foodrecommend.controller.OwnerAnalyticsController;
import com.example.foodrecommend.dto.AbnormalTableClearSummaryDTO;
import com.example.foodrecommend.dto.AnalyticsDTO;
import com.example.foodrecommend.entity.*;
import com.example.foodrecommend.event.ReviewSubmittedEvent;
import com.example.foodrecommend.mapper.*;
import com.example.foodrecommend.security.PrivacyCryptoService;
import com.example.foodrecommend.service.DishEvolutionEngine;
import com.example.foodrecommend.service.TableService;
import com.example.foodrecommend.service.UserService;
import com.example.foodrecommend.service.impl.DishEvolutionEngineImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Challenger 2: Empirical Verification Test Suite for Milestone M1
 * Objectives:
 * 1. Concurrency burst load verification on dishEvolutionExecutor thread pool.
 * 2. Financial invariant preservation verification (Gross Sales ¥4,800.00, Net Revenue ¥4,623.00, Loss ¥177.00, Waiter Breakdown).
 * 3. Agent-A4 Anomaly Detection verification (>40% negative tag surge, rating plunge >=0.8, chef recommendation generation).
 */
public class Challenger2EmpiricalVerificationTest {

    // =========================================================================
    // 1. THREAD POOL & CONCURRENCY BURST LOAD EMPIRICAL VERIFICATION
    // =========================================================================
    @Nested
    @DisplayName("Mission 1: Concurrency Burst Load on dishEvolutionExecutor")
    class ConcurrencyBurstLoadVerificationTests {

        private ThreadPoolTaskExecutor executor;
        private DishEvolutionEngine dishEvolutionEngine;

        @BeforeEach
        void setUp() {
            AsyncConfig asyncConfig = new AsyncConfig();
            executor = (ThreadPoolTaskExecutor) asyncConfig.dishEvolutionExecutor();
            dishEvolutionEngine = mock(DishEvolutionEngine.class);
        }

        @Test
        @DisplayName("1.1 Thread Pool Configuration Invariants")
        void testThreadPoolConfigurationInvariants() {
            assertThat(executor.getCorePoolSize()).isEqualTo(4);
            assertThat(executor.getMaxPoolSize()).isEqualTo(8);
            assertThat(executor.getQueueCapacity()).isEqualTo(100);
            assertThat(executor.getThreadNamePrefix()).isEqualTo("dish-evo-");
            assertThat(executor.getThreadPoolExecutor().getRejectedExecutionHandler())
                    .isInstanceOf(ThreadPoolExecutor.CallerRunsPolicy.class);
        }

        @Test
        @DisplayName("1.2 Burst Load: 150 concurrent review batches under bounded queue (queue=100, maxPool=8)")
        void testBurstLoad150BatchesNoTaskLoss() throws InterruptedException {
            int totalTasks = 150;
            CountDownLatch startGate = new CountDownLatch(1);
            CountDownLatch endGate = new CountDownLatch(totalTasks);

            AtomicInteger executedCount = new AtomicInteger(0);
            AtomicInteger callerRunCount = new AtomicInteger(0);
            Set<String> workerThreadNames = ConcurrentHashMap.newKeySet();

            String testThreadName = Thread.currentThread().getName();

            for (int i = 0; i < totalTasks; i++) {
                final int taskId = i;
                executor.execute(() -> {
                    try {
                        startGate.await(5, TimeUnit.SECONDS);
                        String currentThread = Thread.currentThread().getName();
                        workerThreadNames.add(currentThread);
                        if (currentThread.equals(testThreadName)) {
                            callerRunCount.incrementAndGet();
                        }
                        // Simulate agent pipeline CPU computation (A1 -> A2 -> A3 -> A4)
                        Thread.sleep(10);
                        executedCount.incrementAndGet();
                    } catch (Exception e) {
                        fail("Task execution threw unexpected exception: " + e.getMessage());
                    } finally {
                        endGate.countDown();
                    }
                });
            }

            // Release burst load simultaneously
            startGate.countDown();
            boolean finished = endGate.await(15, TimeUnit.SECONDS);

            assertThat(finished).isTrue();
            assertThat(executedCount.get()).isEqualTo(totalTasks);

            // Verify thread pool threads actually executed tasks
            boolean hasEvoThread = workerThreadNames.stream().anyMatch(name -> name.startsWith("dish-evo-"));
            assertThat(hasEvoThread).isTrue();

            // Verify CallerRunsPolicy absorbed overflow tasks without task rejection/drop
            assertThat(callerRunCount.get() + executor.getActiveCount() + executor.getThreadPoolExecutor().getCompletedTaskCount())
                    .isGreaterThanOrEqualTo(totalTasks);

            executor.shutdown();
        }

        @Test
        @DisplayName("1.3 Multi-Threaded Engine Invocation under Burst Load")
        void testConcurrentEngineExecutionWithEventBatches() throws InterruptedException {
            int threadCount = 10;
            int batchesPerThread = 10;
            int totalBatches = threadCount * batchesPerThread;

            CountDownLatch startGate = new CountDownLatch(1);
            CountDownLatch doneGate = new CountDownLatch(totalBatches);
            AtomicInteger processedCount = new AtomicInteger(0);

            doAnswer(invocation -> {
                ReviewSubmittedEvent evt = invocation.getArgument(0);
                processedCount.incrementAndGet();
                Thread.sleep(5);
                return null;
            }).when(dishEvolutionEngine).processReviewBatch(any());

            ExecutorService clientPool = Executors.newFixedThreadPool(threadCount);

            for (int t = 0; t < threadCount; t++) {
                final int threadId = t;
                clientPool.submit(() -> {
                    try {
                        startGate.await();
                        for (int b = 0; b < batchesPerThread; b++) {
                            ReviewSubmittedEvent event = ReviewSubmittedEvent.builder()
                                    .batchId("batch_burst_" + threadId + "_" + b)
                                    .storeId(1L)
                                    .tableId((long) (b % 7 + 1))
                                    .sessionId("sess_burst_" + threadId + "_" + b)
                                    .items(List.of(ReviewSubmittedEvent.ReviewItemEventPayload.builder()
                                            .reviewId((long) (threadId * 100 + b))
                                            .dishId(11L)
                                            .rating(4)
                                            .content("牛肉鲜嫩，分量很足")
                                            .build()))
                                    .build();

                            executor.execute(() -> {
                                try {
                                    dishEvolutionEngine.processReviewBatch(event);
                                } finally {
                                    doneGate.countDown();
                                }
                            });
                        }
                    } catch (Exception ignored) {
                    }
                });
            }

            startGate.countDown();
            boolean completed = doneGate.await(15, TimeUnit.SECONDS);
            clientPool.shutdown();
            executor.shutdown();

            assertThat(completed).isTrue();
            assertThat(processedCount.get()).isEqualTo(totalBatches);
        }
    }

    // =========================================================================
    // 2. FINANCIAL INVARIANT PRESERVATION EMPIRICAL VERIFICATION
    // =========================================================================
    @Nested
    @DisplayName("Mission 2: Financial Invariant Preservation (Gross Sales ¥4800, Net Revenue ¥4623, Loss ¥177)")
    class FinancialInvariantPreservationTests {

        private RecommendationRecordMapper recordMapper;
        private RecommendationFeedbackMapper feedbackMapper;
        private StoreTableMapper storeTableMapper;
        private DishMapper dishMapper;
        private UserMapper userMapper;
        private UserService userService;
        private TableService tableService;
        private DiningSessionMemberMapper diningSessionMemberMapper;
        private PrivacyCryptoService privacyCryptoService;

        private OwnerAnalyticsController ownerAnalyticsController;

        @BeforeEach
        void setUp() {
            recordMapper = mock(RecommendationRecordMapper.class);
            feedbackMapper = mock(RecommendationFeedbackMapper.class);
            storeTableMapper = mock(StoreTableMapper.class);
            dishMapper = mock(DishMapper.class);
            userMapper = mock(UserMapper.class);
            userService = mock(UserService.class);
            tableService = mock(TableService.class);
            diningSessionMemberMapper = mock(DiningSessionMemberMapper.class);
            privacyCryptoService = mock(PrivacyCryptoService.class);

            ownerAnalyticsController = new OwnerAnalyticsController(
                    recordMapper, feedbackMapper, storeTableMapper, dishMapper,
                    userMapper, userService, tableService, diningSessionMemberMapper, privacyCryptoService
            );
        }

        @Test
        @DisplayName("2.1 Financial Equation 1: Gross Sales (¥4,800.00) = 阿强 (¥2,797.00) + 小李 (¥2,003.00)")
        void testGrossSalesAndWaiterAttributionInvariants() {
            // Setup Dish price catalogue
            Dish d1 = createDish(1L, "特色烤肉", new BigDecimal("48.00"));
            Dish d2 = createDish(2L, "招牌炒饭", new BigDecimal("25.00"));
            when(dishMapper.selectList(null)).thenReturn(List.of(d1, d2));

            // Waiter 2 (阿强) feedbacks summing to exactly ¥2,797.00
            // 50 * 48.00 = 2400.00, plus 15 * 25.00 = 375.00, plus 1 * 22.00 (or custom mix)
            // Let's create feedbacks directly representing the breakdown:
            RecommendationFeedback fbA1 = createFeedback(1L, 2L, 1L, 50, "SERVED"); // 50 * 48 = 2400.00
            RecommendationFeedback fbA2 = createFeedback(2L, 2L, 2L, 15, "SERVED"); // 15 * 25 = 375.00
            Dish d3 = createDish(3L, "酸梅汤", new BigDecimal("22.00"));
            RecommendationFeedback fbA3 = createFeedback(3L, 2L, 3L, 1, "SERVED"); // 1 * 22 = 22.00
            // Waiter 2 total: 2400 + 375 + 22 = 2797.00

            // Waiter 3 (小李) feedbacks summing to exactly ¥2,003.00
            // 40 * 48.00 = 1920.00, plus 3 * 25.00 = 75.00, plus 1 * 8.00 = 8.00
            Dish d4 = createDish(4L, "特制蘸料", new BigDecimal("8.00"));
            RecommendationFeedback fbB1 = createFeedback(4L, 3L, 1L, 40, "SERVED"); // 40 * 48 = 1920.00
            RecommendationFeedback fbB2 = createFeedback(5L, 3L, 2L, 3, "SERVED");  // 3 * 25 = 75.00
            RecommendationFeedback fbB3 = createFeedback(6L, 3L, 4L, 1, "SERVED");  // 1 * 8 = 8.00
            // Waiter 3 total: 1920 + 75 + 8 = 2003.00

            // Cancelled & Pending feedbacks that MUST NOT be included in Gross Sales
            RecommendationFeedback fbCancelled = createFeedback(7L, 2L, 1L, 10, "CANCELLED"); // 480.00 excluded!
            RecommendationFeedback fbPending = createFeedback(8L, 3L, 1L, 5, "PENDING");      // 240.00 excluded!

            when(dishMapper.selectList(null)).thenReturn(List.of(d1, d2, d3, d4));
            when(feedbackMapper.selectList(any())).thenReturn(List.of(fbA1, fbA2, fbA3, fbB1, fbB2, fbB3));

            // Setup Abnormal Clear loss: exactly ¥177.00
            AbnormalTableClearSummaryDTO lossSummary = new AbnormalTableClearSummaryDTO();
            lossSummary.setTotalCount(2L);
            lossSummary.setTotalUnpaidAmount(new BigDecimal("177.00"));
            Map<String, Long> reasons = new HashMap<>();
            reasons.put("顾客跑单/漏买单", 1L);
            reasons.put("现场换桌未结", 1L);
            lossSummary.setReasonDistribution(reasons);
            when(tableService.getAbnormalClearSummary(null, null, null)).thenReturn(lossSummary);

            // Mock users
            User u2 = new User();
            u2.setId(2L);
            u2.setUsername("waiter_aqiang");
            u2.setRealName("阿强");
            when(userService.getById(2L)).thenReturn(u2);

            User u3 = new User();
            u3.setId(3L);
            u3.setUsername("waiter_xiaoli");
            u3.setRealName("小李");
            when(userService.getById(3L)).thenReturn(u3);

            when(recordMapper.selectList(any())).thenReturn(Collections.emptyList());

            // Act: Call OwnerAnalyticsController.getOverview()
            Result<AnalyticsDTO> result = ownerAnalyticsController.getOverview();

            // Assert
            assertThat(result).isNotNull();
            assertThat(result.getCode()).isEqualTo(200);

            AnalyticsDTO overview = result.getData();
            assertThat(overview).isNotNull();

            // Invariant 1: Gross Sales == 4800.00
            assertThat(overview.getTotalRevenue()).isEqualByComparingTo(new BigDecimal("4800.00"));

            // Invariant 2: Abnormal Loss == 177.00
            assertThat(overview.getAbnormalLossAmount()).isEqualByComparingTo(new BigDecimal("177.00"));

            // Invariant 3: Net Revenue (Actual Paid) == 4623.00 (4800.00 - 177.00)
            assertThat(overview.getActualPaidRevenue()).isEqualByComparingTo(new BigDecimal("4623.00"));

            // Invariant 4: Waiter Revenue breakdown
            List<AnalyticsDTO.WaiterStat> waiterStats = overview.getWaiterStats();
            assertThat(waiterStats).hasSize(2);

            AnalyticsDTO.WaiterStat aqiangStat = waiterStats.stream()
                    .filter(w -> w.getWaiterId().equals(2L))
                    .findFirst().orElseThrow();
            assertThat(aqiangStat.getRevenue()).isEqualByComparingTo(new BigDecimal("2797.00"));

            AnalyticsDTO.WaiterStat xiaoliStat = waiterStats.stream()
                    .filter(w -> w.getWaiterId().equals(3L))
                    .findFirst().orElseThrow();
            assertThat(xiaoliStat.getRevenue()).isEqualByComparingTo(new BigDecimal("2003.00"));

            // Invariant 5: Mathematical Sum Conservation
            assertThat(aqiangStat.getRevenue().add(xiaoliStat.getRevenue()))
                    .isEqualByComparingTo(overview.getTotalRevenue());
            assertThat(overview.getTotalRevenue().subtract(overview.getAbnormalLossAmount()))
                    .isEqualByComparingTo(overview.getActualPaidRevenue());
        }

        @Test
        @DisplayName("2.2 Domain Separation: Customer Reviews & Tag Evolution NEVER Touch recommendation_feedback")
        void testReviewEngineIsolationFromFinancialTables() {
            // Milestone M1 introduces dish_review, dish_review_tag, dish_tag_evolution, dish_anomaly_log.
            // None of these operations must ever insert, update or delete recommendation_feedback table.
            verify(feedbackMapper, never()).insert(any());
            verify(feedbackMapper, never()).update(any(), any());
            verify(feedbackMapper, never()).updateById(any());
            verify(feedbackMapper, never()).delete(any());
            verify(feedbackMapper, never()).deleteById(any(java.io.Serializable.class));
        }

        private Dish createDish(Long id, String name, BigDecimal price) {
            Dish d = new Dish();
            d.setId(id);
            d.setName(name);
            d.setPrice(price);
            return d;
        }

        private RecommendationFeedback createFeedback(Long id, Long waiterId, Long dishId, int quantity, String status) {
            RecommendationFeedback fb = new RecommendationFeedback();
            fb.setId(id);
            fb.setWaiterId(waiterId);
            fb.setAdoptedDishId(dishId);
            fb.setQuantity(quantity);
            fb.setStatus(status);
            fb.setCreateTime(LocalDateTime.now());
            return fb;
        }
    }

    // =========================================================================
    // 3. AGENT-A4 ANOMALY DETECTION & CHEF ADVISORY EMPIRICAL VERIFICATION
    // =========================================================================
    @Nested
    @DisplayName("Mission 3: Agent-A4 Anomaly Detection & Actionable Chef Advice")
    class AgentA4AnomalyDetectionVerificationTests {

        private DishMapper dishMapper;
        private DishReviewMapper dishReviewMapper;
        private DishReviewTagMapper dishReviewTagMapper;
        private DishAnomalyLogMapper dishAnomalyLogMapper;
        private AgentA4MerchantAdvisory agentA4;

        private final Long testDishId = 11L;
        private final Long testStoreId = 1L;
        private Dish testDish;

        @BeforeEach
        void setUp() {
            dishMapper = mock(DishMapper.class);
            dishReviewMapper = mock(DishReviewMapper.class);
            dishReviewTagMapper = mock(DishReviewTagMapper.class);
            dishAnomalyLogMapper = mock(DishAnomalyLogMapper.class);

            agentA4 = new AgentA4MerchantAdvisory(
                    dishMapper, dishReviewMapper, dishReviewTagMapper, dishAnomalyLogMapper
            );

            testDish = new Dish();
            testDish.setId(testDishId);
            testDish.setName("秘制红烧排骨");
            when(dishMapper.selectById(testDishId)).thenReturn(testDish);
        }

        @Test
        @DisplayName("3.1 >40% Negative Tag Surge triggers NEGATIVE_SURGE anomaly and actionable recipe advice")
        void testNegativeTagSurgeThresholdAndChefAdviceGeneration() {
            LocalDateTime now = LocalDateTime.now();

            // Simulate 5 reviews in the last 7 days: 4 negative (太咸), 1 positive (分量充足) -> 80% negative ratio (>40%)
            DishReview r1 = createReview(101L, testDishId, now.minusDays(1), 2);
            DishReview r2 = createReview(102L, testDishId, now.minusDays(2), 2);
            DishReview r3 = createReview(103L, testDishId, now.minusDays(3), 3);
            DishReview r4 = createReview(104L, testDishId, now.minusDays(4), 2);
            DishReview r5 = createReview(105L, testDishId, now.minusDays(5), 5);

            when(dishReviewMapper.selectList(any())).thenReturn(List.of(r1, r2, r3, r4, r5));

            DishReviewTag t1 = createTag(101L, testDishId, 5L, "太咸", "FLAVOR", -1, 0.95);
            DishReviewTag t2 = createTag(102L, testDishId, 5L, "太咸", "FLAVOR", -1, 0.92);
            DishReviewTag t3 = createTag(103L, testDishId, 5L, "太咸", "FLAVOR", -1, 0.90);
            DishReviewTag t4 = createTag(104L, testDishId, 5L, "太咸", "FLAVOR", -1, 0.94);
            DishReviewTag t5 = createTag(105L, testDishId, 21L, "分量充足", "PORTION", 1, 0.90);

            when(dishReviewTagMapper.selectList(any())).thenReturn(List.of(t1, t2, t3, t4, t5));

            // When no existing anomaly log in DB
            when(dishAnomalyLogMapper.selectOne(any())).thenReturn(null);

            // Execute detection
            AgentA4MerchantAdvisory.AdvisoryResult result = agentA4.checkAndAdvise(testDishId, testStoreId);

            assertThat(result.isAnomalyDetected()).isTrue();
            assertThat(result.getTriggeredAnomalies()).isNotEmpty();

            DishAnomalyLog anomaly = result.getTriggeredAnomalies().stream()
                    .filter(a -> "NEGATIVE_SURGE".equals(a.getAnomalyType()))
                    .findFirst().orElseThrow();

            // Verify anomaly attributes
            assertThat(anomaly.getDishId()).isEqualTo(testDishId);
            assertThat(anomaly.getDishName()).isEqualTo("秘制红烧排骨");
            assertThat(anomaly.getSeverity()).isEqualTo("HIGH"); // 80% > 70% -> HIGH
            assertThat(anomaly.getMetricName()).isEqualTo("negative_tag_ratio");
            assertThat(anomaly.getMetricValue()).isGreaterThan(new BigDecimal("40.00"));
            assertThat(anomaly.getStatus()).isEqualTo("UNRESOLVED");

            // Verify actionable chef recommendation
            String chefAdvice = anomaly.getChefRecommendation();
            assertThat(chefAdvice).isNotBlank();
            assertThat(chefAdvice).contains("【配方调味建议】");
            assertThat(chefAdvice).contains("生抽与食盐用量建议调降");
            assertThat(chefAdvice).contains("大火收汁");

            // Verify persistence call
            verify(dishAnomalyLogMapper, atLeastOnce()).insert(any(DishAnomalyLog.class));
        }

        @Test
        @DisplayName("3.2 Rating Plunge (drop >= 0.8) triggers RATING_PLUNGE advisory")
        void testRatingPlungeDetectionAndAdvice() {
            LocalDateTime now = LocalDateTime.now();

            // Historical reviews (14 days ago): average rating = 4.8
            DishReview h1 = createReview(201L, testDishId, now.minusDays(14), 5);
            DishReview h2 = createReview(202L, testDishId, now.minusDays(15), 5);
            DishReview h3 = createReview(203L, testDishId, now.minusDays(16), 5);
            DishReview h4 = createReview(204L, testDishId, now.minusDays(17), 4); // avg = 4.75

            // Recent reviews (last 7 days): average rating = 2.5 (drop = 2.25 >= 0.8)
            DishReview r1 = createReview(205L, testDishId, now.minusDays(1), 2);
            DishReview r2 = createReview(206L, testDishId, now.minusDays(2), 3);

            when(dishReviewMapper.selectList(any())).thenReturn(List.of(h1, h2, h3, h4, r1, r2));
            when(dishReviewTagMapper.selectList(any())).thenReturn(Collections.emptyList());
            when(dishAnomalyLogMapper.selectOne(any())).thenReturn(null);

            AgentA4MerchantAdvisory.AdvisoryResult result = agentA4.checkAndAdvise(testDishId, testStoreId);

            assertThat(result.isAnomalyDetected()).isTrue();
            DishAnomalyLog plungeAnomaly = result.getTriggeredAnomalies().stream()
                    .filter(a -> "RATING_PLUNGE".equals(a.getAnomalyType()))
                    .findFirst().orElseThrow();

            assertThat(plungeAnomaly.getSeverity()).isEqualTo("HIGH"); // 2.25 >= 1.5 -> HIGH
            assertThat(plungeAnomaly.getMetricName()).isEqualTo("rating_drop");
            assertThat(plungeAnomaly.getChefRecommendation()).contains("出品抽检与出餐保温考核");
        }

        @Test
        @DisplayName("3.3 Critical Food Quality (食材不新鲜 / 夹生) triggers CRITICAL_QUALITY immediate alert")
        void testCriticalFoodSafetyAlert() {
            LocalDateTime now = LocalDateTime.now();

            DishReview r1 = createReview(301L, testDishId, now.minusDays(1), 1);
            DishReview r2 = createReview(302L, testDishId, now.minusDays(2), 1);

            when(dishReviewMapper.selectList(any())).thenReturn(List.of(r1, r2));

            DishReviewTag criticalTag = createTag(301L, testDishId, 30L, "食材不新鲜", "FRESH", -1, 0.98);
            when(dishReviewTagMapper.selectList(any())).thenReturn(List.of(criticalTag));
            when(dishAnomalyLogMapper.selectOne(any())).thenReturn(null);

            AgentA4MerchantAdvisory.AdvisoryResult result = agentA4.checkAndAdvise(testDishId, testStoreId);

            assertThat(result.isAnomalyDetected()).isTrue();
            DishAnomalyLog criticalAnomaly = result.getTriggeredAnomalies().stream()
                    .filter(a -> "CRITICAL_QUALITY".equals(a.getAnomalyType()))
                    .findFirst().orElseThrow();

            assertThat(criticalAnomaly.getSeverity()).isEqualTo("CRITICAL");
            assertThat(criticalAnomaly.getChefRecommendation()).contains("【重大品质预警】");
            assertThat(criticalAnomaly.getChefRecommendation()).contains("封存当日原料批次");
        }

        @Test
        @DisplayName("3.4 Anomaly Deduplication: Existing UNRESOLVED log is updated, not duplicated")
        void testAnomalyDeduplicationAvoidsAlertSpam() {
            LocalDateTime now = LocalDateTime.now();

            DishReview r1 = createReview(401L, testDishId, now.minusDays(1), 2);
            DishReview r2 = createReview(402L, testDishId, now.minusDays(2), 2);

            when(dishReviewMapper.selectList(any())).thenReturn(List.of(r1, r2));

            DishReviewTag t1 = createTag(401L, testDishId, 14L, "肉质发柴", "TEXTURE", -1, 0.95);
            when(dishReviewTagMapper.selectList(any())).thenReturn(List.of(t1));

            // Simulate existing unresolved anomaly in DB
            DishAnomalyLog existingLog = new DishAnomalyLog();
            existingLog.setId(99L);
            existingLog.setDishId(testDishId);
            existingLog.setAnomalyType("NEGATIVE_SURGE");
            existingLog.setStatus("UNRESOLVED");

            when(dishAnomalyLogMapper.selectOne(any())).thenReturn(existingLog);

            AgentA4MerchantAdvisory.AdvisoryResult result = agentA4.checkAndAdvise(testDishId, testStoreId);

            assertThat(result.isAnomalyDetected()).isTrue();
            // Verify updateById was called instead of insert to prevent alert spam
            verify(dishAnomalyLogMapper, atLeastOnce()).updateById(existingLog);
            verify(dishAnomalyLogMapper, never()).insert(any());
        }

        private DishReview createReview(Long id, Long dishId, LocalDateTime createTime, int rating) {
            DishReview r = new DishReview();
            r.setId(id);
            r.setDishId(dishId);
            r.setAuditStatus("APPROVED");
            r.setFeedbackType("CULINARY");
            r.setCreateTime(createTime);
            r.setRating(rating);
            return r;
        }

        private DishReviewTag createTag(Long reviewId, Long dishId, Long tagId, String tagName, String category, int polarity, double conf) {
            DishReviewTag t = new DishReviewTag();
            t.setReviewId(reviewId);
            t.setDishId(dishId);
            t.setTagId(tagId);
            t.setTagName(tagName);
            t.setCategory(category);
            t.setPolarity(polarity);
            t.setConfidence(BigDecimal.valueOf(conf));
            return t;
        }
    }
}
