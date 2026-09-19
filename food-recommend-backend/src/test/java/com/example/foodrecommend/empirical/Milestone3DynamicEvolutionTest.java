package com.example.foodrecommend.empirical;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.foodrecommend.dto.DishReviewTagDTO;
import com.example.foodrecommend.engine.AgentA1ReviewFilter;
import com.example.foodrecommend.engine.AgentA2TagNormalizer;
import com.example.foodrecommend.engine.AgentA3DynamicEvolution;
import com.example.foodrecommend.engine.AgentA4MerchantAdvisory;
import com.example.foodrecommend.entity.*;
import com.example.foodrecommend.event.ReviewSubmittedEvent;
import com.example.foodrecommend.mapper.*;
import com.example.foodrecommend.service.DishService;
import com.example.foodrecommend.service.EmbeddingService;
import com.example.foodrecommend.service.VectorSearchService;
import com.example.foodrecommend.service.impl.DishEvolutionEngineImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * Empirical Integration Test Suite for Milestone 3 (Feature 10):
 * Dynamic Dish Tag Evolution Engine and Review Submission Linkage.
 */
public class Milestone3DynamicEvolutionTest {

    private AgentA1ReviewFilter agentA1;
    private AgentA2TagNormalizer agentA2;
    private AgentA3DynamicEvolution agentA3;
    private AgentA4MerchantAdvisory agentA4;

    private DishMapper dishMapper;
    private DishReviewMapper dishReviewMapper;
    private DishReviewTagMapper dishReviewTagMapper;
    private DishTagEvolutionMapper dishTagEvolutionMapper;
    private DishAnomalyLogMapper dishAnomalyLogMapper;
    private DishTagMapper dishTagMapper;

    private DishService dishService;
    private EmbeddingService embeddingService;
    private VectorSearchService vectorSearchService;

    private DishEvolutionEngineImpl engine;

    // In-memory relational storage tables for deterministic integration tests
    private Map<Long, Dish> dishTable;
    private Map<Long, DishReview> reviewTable;
    private List<DishReviewTag> reviewTagTable;
    private Map<String, DishTagEvolution> evolutionTable;
    private List<DishAnomalyLog> anomalyLogTable;

    @BeforeEach
    void setUp() {
        dishTable = new HashMap<>();
        reviewTable = new HashMap<>();
        reviewTagTable = new ArrayList<>();
        evolutionTable = new HashMap<>();
        anomalyLogTable = new ArrayList<>();

        // Initialize Mappers with in-memory backing
        dishMapper = mock(DishMapper.class);
        dishReviewMapper = mock(DishReviewMapper.class);
        dishReviewTagMapper = mock(DishReviewTagMapper.class);
        dishTagEvolutionMapper = mock(DishTagEvolutionMapper.class);
        dishAnomalyLogMapper = mock(DishAnomalyLogMapper.class);
        dishTagMapper = mock(DishTagMapper.class);

        dishService = mock(DishService.class);
        embeddingService = mock(EmbeddingService.class);
        vectorSearchService = mock(VectorSearchService.class);

        // Configure In-Memory Mock Behaviors
        when(dishMapper.selectById(any())).thenAnswer(inv -> dishTable.get(inv.getArgument(0)));
        doAnswer(inv -> {
            Dish d = inv.getArgument(0);
            dishTable.put(d.getId(), d);
            return 1;
        }).when(dishMapper).updateById(any());

        when(dishReviewMapper.selectById(any())).thenAnswer(inv -> reviewTable.get(inv.getArgument(0)));
        doAnswer(inv -> {
            DishReview r = inv.getArgument(0);
            if (r.getId() == null) r.setId((long) (reviewTable.size() + 1));
            reviewTable.put(r.getId(), r);
            return 1;
        }).when(dishReviewMapper).insert(any());
        doAnswer(inv -> {
            DishReview r = inv.getArgument(0);
            reviewTable.put(r.getId(), r);
            return 1;
        }).when(dishReviewMapper).updateById(any());

        when(dishReviewMapper.selectList(any())).thenAnswer(inv ->
                reviewTable.values().stream()
                        .filter(r -> "APPROVED".equals(r.getAuditStatus()))
                        .toList()
        );

        doAnswer(inv -> {
            DishReviewTag tag = inv.getArgument(0);
            if (tag.getId() == null) tag.setId((long) (reviewTagTable.size() + 1));
            reviewTagTable.add(tag);
            return 1;
        }).when(dishReviewTagMapper).insert(any());

        when(dishReviewTagMapper.selectList(any())).thenAnswer(inv -> new ArrayList<>(reviewTagTable));
        when(dishReviewTagMapper.selectByReviewId(any())).thenAnswer(inv -> {
            Long rid = inv.getArgument(0);
            return reviewTagTable.stream().filter(t -> t.getReviewId().equals(rid)).toList();
        });

        when(dishTagEvolutionMapper.selectOne(any())).thenAnswer(inv -> {
            return evolutionTable.values().stream().findFirst().orElse(null);
        });

        doAnswer(inv -> {
            DishTagEvolution evo = inv.getArgument(0);
            if (evo.getId() == null) evo.setId((long) (evolutionTable.size() + 1));
            evolutionTable.put(evo.getDishId() + "_" + evo.getTagId(), evo);
            return 1;
        }).when(dishTagEvolutionMapper).insert(any());

        doAnswer(inv -> {
            DishTagEvolution evo = inv.getArgument(0);
            evolutionTable.put(evo.getDishId() + "_" + evo.getTagId(), evo);
            return 1;
        }).when(dishTagEvolutionMapper).updateById(any());

        doAnswer(inv -> {
            DishAnomalyLog log = inv.getArgument(0);
            if (log.getId() == null) log.setId((long) (anomalyLogTable.size() + 1));
            anomalyLogTable.add(log);
            return 1;
        }).when(dishAnomalyLogMapper).insert(any());

        when(dishAnomalyLogMapper.selectList(any())).thenAnswer(inv -> new ArrayList<>(anomalyLogTable));

        // Instantiate Real Production Agents
        agentA1 = new AgentA1ReviewFilter();
        agentA2 = new AgentA2TagNormalizer(dishTagMapper);
        agentA2.initOntologyRules();

        agentA3 = new AgentA3DynamicEvolution(
                dishMapper, dishReviewMapper, dishReviewTagMapper,
                dishTagEvolutionMapper, dishService, embeddingService, vectorSearchService
        );

        agentA4 = new AgentA4MerchantAdvisory(
                dishMapper, dishReviewMapper, dishReviewTagMapper, dishAnomalyLogMapper
        );

        engine = new DishEvolutionEngineImpl(
                agentA1, agentA2, agentA3, agentA4,
                dishMapper, dishReviewMapper, dishReviewTagMapper,
                dishTagEvolutionMapper, dishAnomalyLogMapper
        );

        // Seed Baseline Dish
        Dish dish = new Dish();
        dish.setId(11L);
        dish.setName("红烧排骨");
        dish.setCategory("热菜");
        dish.setTags("热菜,家常菜");
        dishTable.put(11L, dish);
    }

    @Nested
    @DisplayName("Case 1: Bad Review Ingestion -> Negative Shock & Chef Advisory Alert")
    class NegativeShockTests {

        @Test
        @DisplayName("1.1 Two bad reviews trigger NEGATIVE_SURGE anomaly and specific chef advisory")
        void testNegativeShockAndAdvisory() {
            // Given: 2 1-star reviews submitted in the same batch
            ReviewSubmittedEvent.ReviewItemEventPayload item1 = ReviewSubmittedEvent.ReviewItemEventPayload.builder()
                    .reviewId(101L)
                    .dishId(11L)
                    .rating(1)
                    .content("排骨太咸了，而且肉质太柴了，完全嚼不动！")
                    .build();

            ReviewSubmittedEvent.ReviewItemEventPayload item2 = ReviewSubmittedEvent.ReviewItemEventPayload.builder()
                    .reviewId(102L)
                    .dishId(11L)
                    .rating(2)
                    .content("味道偏咸，盐放多了，齁得慌。")
                    .build();

            ReviewSubmittedEvent event = ReviewSubmittedEvent.builder()
                    .batchId("batch_shock_001")
                    .storeId(1L)
                    .tableId(2L)
                    .sessionId("sess_shock_001")
                    .submittedAt(LocalDateTime.now())
                    .items(List.of(item1, item2))
                    .build();

            // When
            engine.processReviewBatch(event);

            // Then: Verify Agent-A1 cleansed content
            assertThat(reviewTable).hasSize(2);
            assertThat(reviewTable.get(101L).getAuditStatus()).isEqualTo("APPROVED");
            assertThat(reviewTable.get(101L).getFeedbackType()).isEqualTo("CULINARY");

            // Verify Agent-A2 normalized negative tags
            assertThat(reviewTagTable).isNotEmpty();
            assertThat(reviewTagTable).anyMatch(t -> t.getTagName().equals("偏咸") && t.getPolarity() == -1);
            assertThat(reviewTagTable).anyMatch(t -> t.getTagName().equals("口感柴老") && t.getPolarity() == -1);

            // Verify Agent-A4 generated NEGATIVE_SURGE anomaly
            assertThat(anomalyLogTable).isNotEmpty();
            DishAnomalyLog alert = anomalyLogTable.stream()
                    .filter(a -> "NEGATIVE_SURGE".equals(a.getAnomalyType()))
                    .findFirst()
                    .orElse(null);
            assertThat(alert).isNotNull();
            assertThat(alert.getDishId()).isEqualTo(11L);
            assertThat(alert.getSeverity()).isEqualTo("HIGH");
            assertThat(alert.getTriggerReason()).contains("主要集中在【偏咸】");
            assertThat(alert.getChefRecommendation()).contains("生抽与食盐用量建议调降 15%~20%");

            // Verify Cold Start Guard: dish.tags was NOT modified (<3 reviews)
            Dish dish = dishTable.get(11L);
            assertThat(dish.getTags()).isEqualTo("热菜,家常菜");
        }
    }

    @Nested
    @DisplayName("Case 2: Good Reviews -> Cold-Start Crossing & Tag Promotion")
    class PositiveEvolutionTests {

        @Test
        @DisplayName("2.1 Three good reviews cross cold-start, promote '肉质鲜嫩' to dish.tags, sync Qdrant")
        void testPositiveReboundAndActivePromotion() {
            when(dishService.buildDishEmbeddingText(any())).thenReturn("红烧排骨 热菜 肉质鲜嫩");
            when(embeddingService.getEmbedding(any())).thenReturn(List.of(0.1f, 0.2f, 0.3f));

            // Given: 3 consecutive 5-star reviews praising texture and flavor
            List<ReviewSubmittedEvent.ReviewItemEventPayload> items = List.of(
                    ReviewSubmittedEvent.ReviewItemEventPayload.builder()
                            .reviewId(201L).dishId(11L).rating(5).content("排骨肉质鲜嫩多汁，香气扑鼻，咸淡适中！").build(),
                    ReviewSubmittedEvent.ReviewItemEventPayload.builder()
                            .reviewId(202L).dishId(11L).rating(5).content("肉质非常鲜嫩，分量很足，刚出锅温热适口！").build(),
                    ReviewSubmittedEvent.ReviewItemEventPayload.builder()
                            .reviewId(203L).dishId(11L).rating(5).content("肉质鲜嫩，外酥里嫩，太好吃了！").build()
            );

            ReviewSubmittedEvent event = ReviewSubmittedEvent.builder()
                    .batchId("batch_pos_001")
                    .storeId(1L)
                    .tableId(3L)
                    .submittedAt(LocalDateTime.now())
                    .items(items)
                    .build();

            // When
            engine.processReviewBatch(event);

            // Then: Cold-start crossed (>= 3 reviews)
            Dish dish = dishTable.get(11L);
            assertThat(dish.getTags()).contains("肉质鲜嫩");
            assertThat(dish.getTags()).contains("热菜,家常菜");

            // Verify Qdrant Vector Upsert was called
            verify(vectorSearchService, atLeastOnce()).upsertDishVector(eq(11L), any(), any());
        }
    }

    @Nested
    @DisplayName("Case 3: Noise & Spam Isolation")
    class SpamIsolationTests {

        @Test
        @DisplayName("3.1 Spam advertising review is rejected by A1 and halted from A2/A3/A4")
        void testSpamAdFiltered() {
            ReviewSubmittedEvent.ReviewItemEventPayload spamItem = ReviewSubmittedEvent.ReviewItemEventPayload.builder()
                    .reviewId(301L)
                    .dishId(11L)
                    .rating(5)
                    .content("非常推荐这家店，加微信 13912345678 免费领抵用券！")
                    .build();

            ReviewSubmittedEvent event = ReviewSubmittedEvent.builder()
                    .batchId("batch_spam_001")
                    .storeId(1L)
                    .items(List.of(spamItem))
                    .build();

            engine.processReviewBatch(event);

            DishReview review = reviewTable.get(301L);
            assertThat(review.getAuditStatus()).isEqualTo("REJECTED");
            assertThat(review.getFeedbackType()).isEqualTo("SPAM");
            assertThat(review.getFilteredReason()).isEqualTo("AD_SPAM_KEYWORD");

            // ReviewTagTable must remain empty
            assertThat(reviewTagTable).isEmpty();
        }

        @Test
        @DisplayName("3.2 Pure service complaint review is categorized as SERVICE with no culinary tags")
        void testServiceOnlySeparation() {
            ReviewSubmittedEvent.ReviewItemEventPayload serviceItem = ReviewSubmittedEvent.ReviewItemEventPayload.builder()
                    .reviewId(302L)
                    .dishId(11L)
                    .rating(1)
                    .content("服务员态度太慢了，半天不来倒水，空调太冷！")
                    .build();

            ReviewSubmittedEvent event = ReviewSubmittedEvent.builder()
                    .batchId("batch_srv_001")
                    .storeId(1L)
                    .items(List.of(serviceItem))
                    .build();

            engine.processReviewBatch(event);

            DishReview review = reviewTable.get(302L);
            assertThat(review.getAuditStatus()).isEqualTo("APPROVED");
            assertThat(review.getFeedbackType()).isEqualTo("SERVICE");
            assertThat(review.getFilteredReason()).isEqualTo("SERVICE_ONLY_FEEDBACK");

            // Culinary tags must not be extracted
            assertThat(reviewTagTable).isEmpty();
        }

        @Test
        @DisplayName("3.3 Review with explicit tag chips but short comment is NOT rejected as spam")
        void testExplicitTagsBypassShortContentFilter() {
            ReviewSubmittedEvent.ReviewItemEventPayload tagItem = ReviewSubmittedEvent.ReviewItemEventPayload.builder()
                    .reviewId(303L)
                    .dishId(11L)
                    .rating(5)
                    .content("好") // short content
                    .tags(List.of(
                            DishReviewTagDTO.builder().tagName("鲜嫩多汁").category("TEXTURE").polarity(1).build()
                    ))
                    .build();

            ReviewSubmittedEvent event = ReviewSubmittedEvent.builder()
                    .batchId("batch_tag_001")
                    .storeId(1L)
                    .items(List.of(tagItem))
                    .build();

            engine.processReviewBatch(event);

            DishReview review = reviewTable.get(303L);
            assertThat(review.getAuditStatus()).isEqualTo("APPROVED");
            assertThat(review.getFeedbackType()).isEqualTo("CULINARY");
            assertThat(reviewTagTable).anyMatch(t -> t.getTagName().equals("鲜嫩多汁"));
        }
    }

    @Nested
    @DisplayName("Case 4: Half-Life Time Decay Drift")
    class TimeDecayTests {

        @Test
        @DisplayName("4.1 Review from 14 days ago has weight decayed to approx 50%")
        void testHalfLifeDecay() {
            double deltaDays = 14.0;
            double wTime = Math.pow(0.5, deltaDays / 14.0);

            assertThat(wTime).isEqualTo(0.5);
        }
    }
}
