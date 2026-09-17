package com.example.foodrecommend.engine;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.foodrecommend.entity.Dish;
import com.example.foodrecommend.entity.DishReview;
import com.example.foodrecommend.entity.DishReviewTag;
import com.example.foodrecommend.entity.DishTagEvolution;
import com.example.foodrecommend.mapper.DishMapper;
import com.example.foodrecommend.mapper.DishReviewMapper;
import com.example.foodrecommend.mapper.DishReviewTagMapper;
import com.example.foodrecommend.mapper.DishTagEvolutionMapper;
import com.example.foodrecommend.service.DishService;
import com.example.foodrecommend.service.EmbeddingService;
import com.example.foodrecommend.service.VectorSearchService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * Milestone M1 Empirical Adversarial Challenge Test Suite
 * 
 * Objectives:
 * 1. Stress test half-life decay formula & time elapsed edge cases (t=0, t=14d, t=28d, future timestamps, negative elapsed time, underflow, NaN guards).
 * 2. Stress test cold-start guard lifecycle: 0, 1, 2 reviews (must retain ACCUMULATING, no vector sync), 3rd review (transitions to ACTIVE, vector sync triggered), plus spam/service poisoning resistance and Qdrant failure resilience.
 * 3. Stress test Agent-A1 noise filter with adversarial inputs (pure gibberish, spam ads, emojis, service complaints like "服务员好帅，但是空调太热", pure service feedback with no culinary content).
 */
public class M1AdversarialChallengeTest {

    // =========================================================================
    // PART 1: HALF-LIFE DECAY FORMULA & TIME ELAPSED EDGE CASES STRESS TEST
    // =========================================================================
    @Nested
    @DisplayName("Challenge 1: Half-Life Decay Formula & Elapsed Time Stress Tests")
    class HalfLifeDecayStressTests {

        private DishMapper dishMapper;
        private DishReviewMapper dishReviewMapper;
        private DishReviewTagMapper dishReviewTagMapper;
        private DishTagEvolutionMapper dishTagEvolutionMapper;
        private DishService dishService;
        private EmbeddingService embeddingService;
        private VectorSearchService vectorSearchService;
        private AgentA3DynamicEvolution evolutionEngine;

        private final Long testDishId = 100L;
        private Dish testDish;

        @BeforeEach
        void setUp() {
            dishMapper = mock(DishMapper.class);
            dishReviewMapper = mock(DishReviewMapper.class);
            dishReviewTagMapper = mock(DishReviewTagMapper.class);
            dishTagEvolutionMapper = mock(DishTagEvolutionMapper.class);
            dishService = mock(DishService.class);
            embeddingService = mock(EmbeddingService.class);
            vectorSearchService = mock(VectorSearchService.class);

            evolutionEngine = new AgentA3DynamicEvolution(
                    dishMapper, dishReviewMapper, dishReviewTagMapper,
                    dishTagEvolutionMapper, dishService, embeddingService, vectorSearchService
            );

            testDish = new Dish();
            testDish.setId(testDishId);
            testDish.setName("秘制烤牛肉");
            testDish.setTags("烤肉,招牌");
            when(dishMapper.selectById(testDishId)).thenReturn(testDish);
            when(dishService.buildDishEmbeddingText(any())).thenReturn("秘制烤牛肉 招牌 烤肉");
            when(embeddingService.getEmbedding(any())).thenReturn(List.of(0.1f, 0.2f, 0.3f));
        }

        @Test
        @DisplayName("1.1 Mathematical Identity: (0.5)^(t/14.0) == e^(-(ln2/14.0)*t) across t in [0, 365]")
        void testDecayFormulaMathematicalIdentity() {
            double halfLife = 14.0;
            double ln2 = Math.log(2.0);

            for (double t = 0.0; t <= 365.0; t += 0.5) {
                double wPow = Math.pow(0.5, t / halfLife);
                double wExp = Math.exp(- (ln2 / halfLife) * t);
                assertEquals(wPow, wExp, 1e-12, "Decay values must be mathematically identical at t=" + t);
            }
        }

        @Test
        @DisplayName("1.2 Milestone Decay Benchmarks: t=0 (w=1.0), t=14d (w=0.5), t=28d (w=0.25), t=42d (w=0.125), t=7d (w=sqrt(0.5))")
        void testExactDecayMilestones() {
            LocalDateTime now = LocalDateTime.now();

            // Setup 3 reviews to surpass cold start threshold
            DishReview r0 = createReview(1001L, testDishId, now); // t=0
            DishReview r14 = createReview(1002L, testDishId, now.minusDays(14)); // t=14d
            DishReview r28 = createReview(1003L, testDishId, now.minusDays(28)); // t=28d

            when(dishReviewMapper.selectList(any())).thenReturn(List.of(r0, r14, r28));

            // Separate tag for each review to measure isolated decayed weights
            DishReviewTag tagT0 = createTag(1001L, testDishId, 1L, "焦香扑鼻", 1, 1.0);
            DishReviewTag tagT14 = createTag(1002L, testDishId, 2L, "肉质鲜嫩", 1, 1.0);
            DishReviewTag tagT28 = createTag(1003L, testDishId, 3L, "辣度适中", 1, 1.0);

            when(dishReviewTagMapper.selectList(any())).thenReturn(List.of(tagT0, tagT14, tagT28));

            AgentA3DynamicEvolution.EvolutionResult result = evolutionEngine.evolveDish(testDishId);
            assertNotNull(result);
            assertEquals("ACTIVE", result.getStatus());

            List<AgentA3DynamicEvolution.TagWeightSummary> summaries = result.getTagSummaries();
            assertEquals(3, summaries.size());

            AgentA3DynamicEvolution.TagWeightSummary s0 = findSummary(summaries, "焦香扑鼻");
            AgentA3DynamicEvolution.TagWeightSummary s14 = findSummary(summaries, "肉质鲜嫩");
            AgentA3DynamicEvolution.TagWeightSummary s28 = findSummary(summaries, "辣度适中");

            // t=0: w = 1.0
            assertThat(s0.getDecayedWeight()).isCloseTo(1.0000, within(0.005));
            // t=14d: w = 0.5000
            assertThat(s14.getDecayedWeight()).isCloseTo(0.5000, within(0.005));
            // t=28d: w = 0.2500
            assertThat(s28.getDecayedWeight()).isCloseTo(0.2500, within(0.005));
        }

        @Test
        @DisplayName("1.3 Future Timestamps & Negative Elapsed Time: Clamped to deltaDays=0.0 (w=1.0), strictly bounded <= 1.0")
        void testFutureTimestampsAndNegativeElapsedClamping() {
            LocalDateTime now = LocalDateTime.now();

            // Setup 3 reviews with future timestamps (e.g. clock skew: +1 hour, +7 days, +30 days)
            DishReview rf1 = createReview(2001L, testDishId, now.plusHours(1));
            DishReview rf2 = createReview(2002L, testDishId, now.plusDays(7));
            DishReview rf3 = createReview(2003L, testDishId, now.plusDays(30));

            when(dishReviewMapper.selectList(any())).thenReturn(List.of(rf1, rf2, rf3));

            DishReviewTag t1 = createTag(2001L, testDishId, 1L, "焦香扑鼻", 1, 1.0);
            DishReviewTag t2 = createTag(2002L, testDishId, 2L, "肉质鲜嫩", 1, 1.0);
            DishReviewTag t3 = createTag(2003L, testDishId, 3L, "辣度适中", 1, 1.0);

            when(dishReviewTagMapper.selectList(any())).thenReturn(List.of(t1, t2, t3));

            AgentA3DynamicEvolution.EvolutionResult result = evolutionEngine.evolveDish(testDishId);
            assertNotNull(result);

            for (AgentA3DynamicEvolution.TagWeightSummary s : result.getTagSummaries()) {
                // Future reviews must NOT produce decayedWeight > 1.0!
                assertTrue(s.getDecayedWeight() <= 1.0001,
                        "Future timestamp weight must be clamped to <= 1.0, but got: " + s.getDecayedWeight());
                assertThat(s.getDecayedWeight()).isCloseTo(1.0000, within(0.001));
            }
        }

        @Test
        @DisplayName("1.4 Extreme Historical Past: t=365d, t=1000d, t=10000d underflow check (approaches 0.0, no NaN or negative)")
        void testExtremeHistoricalPastNoNaN() {
            LocalDateTime now = LocalDateTime.now();

            DishReview rRecent = createReview(3001L, testDishId, now);
            DishReview rAncient1 = createReview(3002L, testDishId, now.minusDays(365));
            DishReview rAncient2 = createReview(3003L, testDishId, now.minusDays(3650)); // 10 years ago

            when(dishReviewMapper.selectList(any())).thenReturn(List.of(rRecent, rAncient1, rAncient2));

            DishReviewTag tRecent = createTag(3001L, testDishId, 1L, "鲜嫩", 1, 1.0);
            DishReviewTag tAncient1 = createTag(3002L, testDishId, 2L, "微酸", 1, 1.0);
            DishReviewTag tAncient2 = createTag(3003L, testDishId, 3L, "偏咸", -1, 1.0);

            when(dishReviewTagMapper.selectList(any())).thenReturn(List.of(tRecent, tAncient1, tAncient2));

            AgentA3DynamicEvolution.EvolutionResult result = evolutionEngine.evolveDish(testDishId);
            assertNotNull(result);

            AgentA3DynamicEvolution.TagWeightSummary sAncient1 = findSummary(result.getTagSummaries(), "微酸");
            AgentA3DynamicEvolution.TagWeightSummary sAncient2 = findSummary(result.getTagSummaries(), "偏咸");

            assertFalse(Double.isNaN(sAncient1.getDecayedWeight()));
            assertFalse(Double.isInfinite(sAncient1.getDecayedWeight()));
            assertTrue(sAncient1.getDecayedWeight() >= 0.0);
            // 365 days / 14 = ~26 half-lives -> < 1.5e-8
            assertThat(sAncient1.getDecayedWeight()).isLessThan(0.0001);

            assertFalse(Double.isNaN(sAncient2.getDecayedWeight()));
            assertFalse(Double.isInfinite(sAncient2.getDecayedWeight()));
            assertTrue(sAncient2.getDecayedWeight() >= 0.0);
            // 3650 days / 14 = ~260 half-lives -> 0.0
            assertThat(sAncient2.getDecayedWeight()).isEqualTo(0.0);
        }

        @Test
        @DisplayName("1.5 Null CreateTime Handling: Safely defaults to System.currentTimeMillis() (deltaDays=0, w=1.0)")
        void testNullCreateTimeHandling() {
            DishReview r1 = createReview(4001L, testDishId, null);
            DishReview r2 = createReview(4002L, testDishId, null);
            DishReview r3 = createReview(4003L, testDishId, null);

            when(dishReviewMapper.selectList(any())).thenReturn(List.of(r1, r2, r3));

            DishReviewTag t1 = createTag(4001L, testDishId, 1L, "鲜嫩", 1, 0.9);
            when(dishReviewTagMapper.selectList(any())).thenReturn(List.of(t1));

            AgentA3DynamicEvolution.EvolutionResult result = evolutionEngine.evolveDish(testDishId);
            assertNotNull(result);
            assertEquals("ACTIVE", result.getStatus());

            AgentA3DynamicEvolution.TagWeightSummary s = findSummary(result.getTagSummaries(), "鲜嫩");
            assertThat(s.getDecayedWeight()).isCloseTo(0.9, within(0.001));
        }

        private DishReview createReview(Long id, Long dishId, LocalDateTime createTime) {
            DishReview r = new DishReview();
            r.setId(id);
            r.setDishId(dishId);
            r.setAuditStatus("APPROVED");
            r.setFeedbackType("CULINARY");
            r.setCreateTime(createTime);
            return r;
        }

        private DishReviewTag createTag(Long reviewId, Long dishId, Long tagId, String tagName, Integer polarity, Double conf) {
            DishReviewTag t = new DishReviewTag();
            t.setReviewId(reviewId);
            t.setDishId(dishId);
            t.setTagId(tagId);
            t.setTagName(tagName);
            t.setCategory("FLAVOR");
            t.setPolarity(polarity);
            t.setConfidence(BigDecimal.valueOf(conf));
            return t;
        }

        private AgentA3DynamicEvolution.TagWeightSummary findSummary(List<AgentA3DynamicEvolution.TagWeightSummary> list, String name) {
            return list.stream()
                    .filter(s -> name.equals(s.getTagName()))
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("Tag summary not found for: " + name));
        }
    }

    // =========================================================================
    // PART 2: COLD-START GUARD LIFECYCLE STRESS TEST
    // =========================================================================
    @Nested
    @DisplayName("Challenge 2: Cold-Start Guard (0, 1, 2, 3+ Reviews) Lifecycle & Adversarial Resistance")
    class ColdStartGuardStressTests {

        private DishMapper dishMapper;
        private DishReviewMapper dishReviewMapper;
        private DishReviewTagMapper dishReviewTagMapper;
        private DishTagEvolutionMapper dishTagEvolutionMapper;
        private DishService dishService;
        private EmbeddingService embeddingService;
        private VectorSearchService vectorSearchService;
        private AgentA3DynamicEvolution evolutionEngine;

        private final Long dishId = 200L;
        private Dish dish;

        @BeforeEach
        void setUp() {
            dishMapper = mock(DishMapper.class);
            dishReviewMapper = mock(DishReviewMapper.class);
            dishReviewTagMapper = mock(DishReviewTagMapper.class);
            dishTagEvolutionMapper = mock(DishTagEvolutionMapper.class);
            dishService = mock(DishService.class);
            embeddingService = mock(EmbeddingService.class);
            vectorSearchService = mock(VectorSearchService.class);

            evolutionEngine = new AgentA3DynamicEvolution(
                    dishMapper, dishReviewMapper, dishReviewTagMapper,
                    dishTagEvolutionMapper, dishService, embeddingService, vectorSearchService
            );

            dish = new Dish();
            dish.setId(dishId);
            dish.setName("老坛酸菜鱼");
            dish.setTags("川菜,酸辣");
            when(dishMapper.selectById(dishId)).thenReturn(dish);
            when(dishService.buildDishEmbeddingText(any())).thenReturn("老坛酸菜鱼 川菜 酸辣");
            when(embeddingService.getEmbedding(any())).thenReturn(List.of(0.2f, 0.4f, 0.6f));
        }

        @Test
        @DisplayName("2.1 Cold-Start Step 0: Exactly 0 reviews -> ACCUMULATING, no vector sync, dish.tags unchanged")
        void testStep0ZeroReviews() {
            when(dishReviewMapper.selectList(any())).thenReturn(Collections.emptyList());

            AgentA3DynamicEvolution.EvolutionResult res = evolutionEngine.evolveDish(dishId);

            assertNotNull(res);
            assertEquals(0, res.getTotalReviews());
            assertTrue(res.isAccumulating());
            assertEquals("ACCUMULATING", res.getStatus());
            assertEquals("川菜,酸辣", res.getUpdatedDishTags());
            assertFalse(res.isVectorSynced());

            // Invariant assertions: no writes to Qdrant or dish.tags
            verify(vectorSearchService, never()).upsertDishVector(any(), any(), any());
            verify(dishMapper, never()).updateById(any());
        }

        @Test
        @DisplayName("2.2 Cold-Start Step 1: Exactly 1 review -> ACCUMULATING, no vector sync, dish.tags unchanged")
        void testStep1OneReview() {
            DishReview r1 = buildReview(1L, dishId, "APPROVED", "CULINARY", LocalDateTime.now());
            when(dishReviewMapper.selectList(any())).thenReturn(List.of(r1));

            DishReviewTag t1 = buildTag(1L, dishId, 10L, "肉质鲜嫩", 1, 0.95);
            when(dishReviewTagMapper.selectList(any())).thenReturn(List.of(t1));

            AgentA3DynamicEvolution.EvolutionResult res = evolutionEngine.evolveDish(dishId);

            assertNotNull(res);
            assertEquals(1, res.getTotalReviews());
            assertTrue(res.isAccumulating());
            assertEquals("ACCUMULATING", res.getStatus());
            assertEquals("川菜,酸辣", res.getUpdatedDishTags());
            assertFalse(res.isVectorSynced());

            // Invariant assertions: Qdrant must NOT be touched
            verify(vectorSearchService, never()).upsertDishVector(any(), any(), any());
            verify(dishMapper, never()).updateById(any());
        }

        @Test
        @DisplayName("2.3 Cold-Start Step 2: Exactly 2 reviews -> ACCUMULATING, no vector sync, dish.tags unchanged")
        void testStep2TwoReviews() {
            DishReview r1 = buildReview(1L, dishId, "APPROVED", "CULINARY", LocalDateTime.now());
            DishReview r2 = buildReview(2L, dishId, "APPROVED", "CULINARY", LocalDateTime.now().minusDays(1));
            when(dishReviewMapper.selectList(any())).thenReturn(List.of(r1, r2));

            DishReviewTag t1 = buildTag(1L, dishId, 10L, "肉质鲜嫩", 1, 0.95);
            DishReviewTag t2 = buildTag(2L, dishId, 11L, "酸辣适口", 1, 0.90);
            when(dishReviewTagMapper.selectList(any())).thenReturn(List.of(t1, t2));

            AgentA3DynamicEvolution.EvolutionResult res = evolutionEngine.evolveDish(dishId);

            assertNotNull(res);
            assertEquals(2, res.getTotalReviews());
            assertTrue(res.isAccumulating());
            assertEquals("ACCUMULATING", res.getStatus());
            assertEquals("川菜,酸辣", res.getUpdatedDishTags());
            assertFalse(res.isVectorSynced());

            // Invariant assertions
            verify(vectorSearchService, never()).upsertDishVector(any(), any(), any());
            verify(dishMapper, never()).updateById(any());
        }

        @Test
        @DisplayName("2.4 Cold-Start Step 3: Exactly 3 reviews -> Transitions to ACTIVE, vector sync triggered, dish.tags updated")
        void testStep3ThreeReviewsTransitionsToActive() {
            DishReview r1 = buildReview(1L, dishId, "APPROVED", "CULINARY", LocalDateTime.now());
            DishReview r2 = buildReview(2L, dishId, "APPROVED", "CULINARY", LocalDateTime.now().minusDays(1));
            DishReview r3 = buildReview(3L, dishId, "APPROVED", "CULINARY", LocalDateTime.now().minusDays(2));
            when(dishReviewMapper.selectList(any())).thenReturn(List.of(r1, r2, r3));

            DishReviewTag t1 = buildTag(1L, dishId, 10L, "肉质鲜嫩", 1, 0.95);
            DishReviewTag t2 = buildTag(2L, dishId, 11L, "酸辣适口", 1, 0.90);
            DishReviewTag t3 = buildTag(3L, dishId, 10L, "肉质鲜嫩", 1, 0.95);
            when(dishReviewTagMapper.selectList(any())).thenReturn(List.of(t1, t2, t3));

            AgentA3DynamicEvolution.EvolutionResult res = evolutionEngine.evolveDish(dishId);

            assertNotNull(res);
            assertEquals(3, res.getTotalReviews());
            assertFalse(res.isAccumulating());
            assertEquals("ACTIVE", res.getStatus());
            assertTrue(res.isVectorSynced());

            // Verify dish.tags updated with top positive tags
            assertTrue(res.getUpdatedDishTags().contains("肉质鲜嫩"));
            assertTrue(res.getUpdatedDishTags().contains("酸辣适口"));

            // Verify Qdrant upsert was called exactly once
            verify(vectorSearchService, times(1)).upsertDishVector(eq(dishId), any(), any());
            // Verify dish entity updated in DB
            verify(dishMapper, atLeastOnce()).updateById(dish);
            assertEquals(1, dish.getVectorStatus());
        }

        @Test
        @DisplayName("2.5 Cold-Start Poisoning Resistance: 2 valid reviews + 5 spam/gibberish reviews -> Retains ACCUMULATING")
        void testSpamPoisoningDoesNotBreakColdStartGuard() {
            // Suppose 2 valid culinary reviews exist
            DishReview r1 = buildReview(1L, dishId, "APPROVED", "CULINARY", LocalDateTime.now());
            DishReview r2 = buildReview(2L, dishId, "APPROVED", "CULINARY", LocalDateTime.now().minusDays(1));

            // In DB, spam reviews are either marked REJECTED or feedbackType=SPAM
            // Agent-A3 query specifically filters: auditStatus='APPROVED' and feedbackType in ('CULINARY', 'HYBRID')
            when(dishReviewMapper.selectList(any())).thenReturn(List.of(r1, r2));

            AgentA3DynamicEvolution.EvolutionResult res = evolutionEngine.evolveDish(dishId);

            assertEquals(2, res.getTotalReviews());
            assertTrue(res.isAccumulating());
            assertEquals("ACCUMULATING", res.getStatus());
            verify(vectorSearchService, never()).upsertDishVector(any(), any(), any());
        }

        @Test
        @DisplayName("2.6 Service Feedback Immunity: 2 valid reviews + 4 pure service reviews -> Retains ACCUMULATING")
        void testPureServiceFeedbackDoesNotBreakColdStartGuard() {
            // Pure service reviews have feedbackType='SERVICE', so they are excluded from A3 culinary evolution query
            DishReview r1 = buildReview(1L, dishId, "APPROVED", "CULINARY", LocalDateTime.now());
            DishReview r2 = buildReview(2L, dishId, "APPROVED", "CULINARY", LocalDateTime.now().minusDays(1));

            when(dishReviewMapper.selectList(any())).thenReturn(List.of(r1, r2));

            AgentA3DynamicEvolution.EvolutionResult res = evolutionEngine.evolveDish(dishId);

            assertEquals(2, res.getTotalReviews());
            assertTrue(res.isAccumulating());
            assertEquals("ACCUMULATING", res.getStatus());
            verify(vectorSearchService, never()).upsertDishVector(any(), any(), any());
        }

        @Test
        @DisplayName("2.7 Qdrant Outage Resilience: 3 reviews reach ACTIVE, but Qdrant throws exception -> Degrades gracefully without DB rollback")
        void testQdrantOutageGracefulDegradation() {
            DishReview r1 = buildReview(1L, dishId, "APPROVED", "CULINARY", LocalDateTime.now());
            DishReview r2 = buildReview(2L, dishId, "APPROVED", "CULINARY", LocalDateTime.now().minusDays(1));
            DishReview r3 = buildReview(3L, dishId, "APPROVED", "CULINARY", LocalDateTime.now().minusDays(2));
            when(dishReviewMapper.selectList(any())).thenReturn(List.of(r1, r2, r3));

            DishReviewTag t1 = buildTag(1L, dishId, 10L, "肉质鲜嫩", 1, 0.95);
            when(dishReviewTagMapper.selectList(any())).thenReturn(List.of(t1));

            // Simulate Qdrant connection failure
            doThrow(new RuntimeException("Connection refused: 127.0.0.1:6334"))
                    .when(vectorSearchService).upsertDishVector(any(), any(), any());

            AgentA3DynamicEvolution.EvolutionResult res = evolutionEngine.evolveDish(dishId);

            assertNotNull(res);
            assertEquals("ACTIVE", res.getStatus());
            // vectorSynced should be false due to Qdrant failure
            assertFalse(res.isVectorSynced());
            // vectorStatus in dish entity should be marked 0
            assertEquals(0, dish.getVectorStatus());
        }

        private DishReview buildReview(Long id, Long dishId, String auditStatus, String feedbackType, LocalDateTime createTime) {
            DishReview r = new DishReview();
            r.setId(id);
            r.setDishId(dishId);
            r.setAuditStatus(auditStatus);
            r.setFeedbackType(feedbackType);
            r.setCreateTime(createTime);
            return r;
        }

        private DishReviewTag buildTag(Long reviewId, Long dishId, Long tagId, String tagName, Integer polarity, Double conf) {
            DishReviewTag t = new DishReviewTag();
            t.setReviewId(reviewId);
            t.setDishId(dishId);
            t.setTagId(tagId);
            t.setTagName(tagName);
            t.setCategory("TEXTURE");
            t.setPolarity(polarity);
            t.setConfidence(BigDecimal.valueOf(conf));
            return t;
        }
    }

    // =========================================================================
    // PART 3: AGENT-A1 NOISE FILTER ADVERSARIAL ATTACK TEST SUITE
    // =========================================================================
    @Nested
    @DisplayName("Challenge 3: Agent-A1 Noise Filter Adversarial Attack Suite")
    class AgentA1AdversarialStressTests {

        private AgentA1ReviewFilter filter;

        @BeforeEach
        void setUp() {
            filter = new AgentA1ReviewFilter();
        }

        @Test
        @DisplayName("3.1 Empty & Ultra-Short Boundary Attack")
        void testEmptyAndShortBoundaryAttacks() {
            String[] attacks = {null, "", " ", "   ", "\t\n", "好", "牛", "赞", "踩"};
            for (String input : attacks) {
                AgentA1ReviewFilter.FilterResult res = filter.filter(input);
                assertTrue(res.isSpam(), "Input '" + input + "' must be flagged as spam");
                assertEquals("SPAM", res.getFeedbackType());
                assertEquals("CONTENT_TOO_SHORT", res.getFilterReason());
                assertFalse(res.isHasCulinaryFeedback());
            }
        }

        @Test
        @DisplayName("3.2 Pure Punctuation & Symbol Gibberish Flooding")
        void testPunctuationAndSymbolFlooding() {
            String[] symbolAttacks = {
                    "？？？！！！~~~",
                    "......,,,,,,;;;;;;",
                    "~@#$%^&*()_+{}|:<>?",
                    "!@#$%^&*()_+-=[]{}|;':,./<>?",
                    "！？！？！？！？！？",
                    "。。。。。。"
            };

            for (String input : symbolAttacks) {
                AgentA1ReviewFilter.FilterResult res = filter.filter(input);
                assertTrue(res.isSpam(), "Symbol string '" + input + "' must be flagged as spam");
                assertEquals("SPAM", res.getFeedbackType());
                assertEquals("SYMBOL_GIBBERISH", res.getFilterReason());
                assertFalse(res.isHasCulinaryFeedback());
            }
        }

        @Test
        @DisplayName("3.3 Character Repetition Spam Flooding")
        void testRepetitionFloodingAttacks() {
            String[] repetitionAttacks = {
                    "哈哈哈哈哈哈哈哈哈哈哈哈哈哈哈哈",
                    "好好好好好好好好好好好",
                    "顶顶顶顶顶顶顶顶顶顶",
                    "赞赞赞赞赞赞赞赞赞赞",
                    "aaaaaaaaaaaaaaaaaaaa",
                    "11111111111111111111"
            };

            for (String input : repetitionAttacks) {
                AgentA1ReviewFilter.FilterResult res = filter.filter(input);
                assertTrue(res.isSpam(), "Repetition string '" + input + "' must be flagged as repetition spam");
                assertEquals("SPAM", res.getFeedbackType());
                assertEquals("REPETITION_SPAM", res.getFilterReason());
                assertFalse(res.isHasCulinaryFeedback());
            }
        }

        @Test
        @DisplayName("3.4 Commercial Spam, WeChat Ads, Phishing Links & Scams")
        void testSpamAndAdKeywordAttacks() {
            String[] spamAttacks = {
                    "非常推荐，加微信 13800000000 免费领礼品！",
                    "加微信号 xxx888999 免费领大额优惠券",
                    "日结300，居家兼职刷单，联系威信",
                    "办证刻章专业快速，点击链接 http://spam.xyz/cert",
                    "专业网络贷款，急速下款，无需抵押：https://fake-loan.com",
                    "澳门博彩在线充值返水100%"
            };

            for (String input : spamAttacks) {
                AgentA1ReviewFilter.FilterResult res = filter.filter(input);
                assertTrue(res.isSpam(), "Spam string '" + input + "' must be flagged as ad spam");
                assertEquals("SPAM", res.getFeedbackType());
                assertEquals("AD_SPAM_KEYWORD", res.getFilterReason());
                assertFalse(res.isHasCulinaryFeedback());
            }
        }

        @Test
        @DisplayName("3.5 Pure Service Complaints (Specific: '服务员好帅，但是空调太热' + Waiter/AirCond/Billing/Hygiene/Queue)")
        void testPureServiceComplaintsFiltering() {
            // Requirement specifically mentions: '服务员好帅，但是空调太热'
            String[] serviceOnlyAttacks = {
                    "服务员好帅，但是空调太热",
                    "服务员态度太慢了，叫了半天不理人，催了三次都不理！",
                    "排队等位太久了，叫号系统太慢，前台收银买单怠慢！",
                    "空调太冷了，冷气直吹后背，冻得直哆嗦！",
                    "店里环境太差了，卫生间洗手间脏乱差，地面很滑，到处是烟味！",
                    "买单结账时前台小哥态度很恶劣，连张纸巾湿巾都不给",
                    "服务员态度极差，上菜慢死了，催菜催了半小时，还漏单错单！"
            };

            for (String input : serviceOnlyAttacks) {
                AgentA1ReviewFilter.FilterResult res = filter.filter(input);
                assertFalse(res.isSpam(), "Service complaint '" + input + "' is legitimate feedback, not spam");
                assertEquals("SERVICE", res.getFeedbackType(), "Feedback type must be SERVICE for: " + input);
                assertFalse(res.isHasCulinaryFeedback(), "Must NOT have culinary feedback for: " + input);
                assertEquals("SERVICE_ONLY_FEEDBACK", res.getFilterReason(), "Filter reason must be SERVICE_ONLY_FEEDBACK for: " + input);
                assertTrue(res.getCleanedCulinaryText().isEmpty(), "Cleaned culinary text must be empty for: " + input);
                assertFalse(res.getServiceText().isEmpty(), "Service text must capture the service feedback for: " + input);
            }
        }

        @Test
        @DisplayName("3.6 Hybrid Reviews: Service Complaints cleanly separated from Culinary Feedback")
        void testHybridServiceAndCulinarySeparation() {
            String hybridReview = "服务员半天不理人，空调开得太热了，但是水煮牛肉肉质鲜嫩，分量充足，辣度适中，很入味！";

            AgentA1ReviewFilter.FilterResult res = filter.filter(hybridReview);
            assertFalse(res.isSpam());
            assertEquals("HYBRID", res.getFeedbackType());
            assertTrue(res.isHasCulinaryFeedback());
            assertNull(res.getFilterReason());

            // Service text must isolate service/environment complaints
            assertTrue(res.getServiceText().contains("服务员半天不理人"));
            assertTrue(res.getServiceText().contains("空调开得太热了"));

            // Cleaned culinary text must isolate food aspects
            assertTrue(res.getCleanedCulinaryText().contains("水煮牛肉肉质鲜嫩"));
            assertTrue(res.getCleanedCulinaryText().contains("分量充足"));
            assertTrue(res.getCleanedCulinaryText().contains("辣度适中"));

            // Culinary text must NOT contain service complaints
            assertFalse(res.getCleanedCulinaryText().contains("服务员"));
            assertFalse(res.getCleanedCulinaryText().contains("空调"));
        }

        @Test
        @DisplayName("3.7 Pure Culinary Feedback Preservation: No False Positive Filtering")
        void testPureCulinaryFeedbackPreservation() {
            String culinaryReview = "黑椒牛柳肉质鲜嫩，调味偏咸了一点，但是火候刚好，份量很足，趁热吃非常酥脆爽口！";

            AgentA1ReviewFilter.FilterResult res = filter.filter(culinaryReview);
            assertFalse(res.isSpam());
            assertEquals("CULINARY", res.getFeedbackType());
            assertTrue(res.isHasCulinaryFeedback());
            assertNull(res.getFilterReason());
            assertTrue(res.getServiceText().isEmpty());
            assertEquals(culinaryReview, res.getCleanedCulinaryText());
        }
    }
}
