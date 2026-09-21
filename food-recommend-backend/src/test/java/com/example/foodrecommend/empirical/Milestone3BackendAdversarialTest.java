package com.example.foodrecommend.empirical;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.foodrecommend.common.BusinessException;
import com.example.foodrecommend.dto.*;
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
import com.example.foodrecommend.service.impl.CustomerReviewServiceImpl;
import com.example.foodrecommend.service.impl.DishEvolutionEngineImpl;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Empirical Adversarial Challenger Test Suite for Milestone 3 (Features 8, 9, 10):
 * - Boundary ratings (0, 1, 5, 6, negative, null, overflow)
 * - Empty, blank, oversized, spam comments and explicit tag interactions
 * - Tag boundaries, extreme counts, custom serialization and cross-pipeline duplicates
 * - Collection size limits (0, 1, 20, 21 dishes)
 * - Concurrent review submissions & thread safety
 * - Dynamic tag evolution half-life mathematics, cold-start transition, and anomaly alerts
 * - Review lookup consistency and query boundaries
 */
public class Milestone3BackendAdversarialTest {

    private Validator validator;
    private ObjectMapper objectMapper;

    // Backend components
    private DishReviewMapper dishReviewMapper;
    private DishReviewTagMapper dishReviewTagMapper;
    private DishMapper dishMapper;
    private DishTagMapper dishTagMapper;
    private DishTagEvolutionMapper dishTagEvolutionMapper;
    private DishAnomalyLogMapper dishAnomalyLogMapper;
    private WaiterNotificationEventMapper waiterNotificationEventMapper;
    private StoreTableMapper storeTableMapper;
    private ApplicationEventPublisher eventPublisher;

    private DishService dishService;
    private EmbeddingService embeddingService;
    private VectorSearchService vectorSearchService;

    private AgentA1ReviewFilter agentA1;
    private AgentA2TagNormalizer agentA2;
    private AgentA3DynamicEvolution agentA3;
    private AgentA4MerchantAdvisory agentA4;

    private CustomerReviewServiceImpl reviewService;
    private DishEvolutionEngineImpl evolutionEngine;

    // Concurrent in-memory stores for thread-safe empirical verification
    private Map<Long, DishReview> reviewStore;
    private List<DishReviewTag> reviewTagStore;
    private Map<Long, Dish> dishStore;
    private Map<String, DishTagEvolution> evolutionStore;
    private List<DishAnomalyLog> anomalyStore;
    private Map<Long, WaiterNotificationEvent> eventStore;
    private Map<Long, StoreTable> tableStore;
    private AtomicLong idGenerator;

    @BeforeEach
    void setUp() {
        ValidatorFactory factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
        objectMapper = new ObjectMapper();

        idGenerator = new AtomicLong(100);
        reviewStore = new ConcurrentHashMap<>();
        reviewTagStore = new CopyOnWriteArrayList<>();
        dishStore = new ConcurrentHashMap<>();
        evolutionStore = new ConcurrentHashMap<>();
        anomalyStore = new CopyOnWriteArrayList<>();
        eventStore = new ConcurrentHashMap<>();
        tableStore = new ConcurrentHashMap<>();

        dishReviewMapper = mock(DishReviewMapper.class);
        dishReviewTagMapper = mock(DishReviewTagMapper.class);
        dishMapper = mock(DishMapper.class);
        dishTagMapper = mock(DishTagMapper.class);
        dishTagEvolutionMapper = mock(DishTagEvolutionMapper.class);
        dishAnomalyLogMapper = mock(DishAnomalyLogMapper.class);
        waiterNotificationEventMapper = mock(WaiterNotificationEventMapper.class);
        storeTableMapper = mock(StoreTableMapper.class);
        eventPublisher = mock(ApplicationEventPublisher.class);

        dishService = mock(DishService.class);
        embeddingService = mock(EmbeddingService.class);
        vectorSearchService = mock(VectorSearchService.class);

        // Configure DishMapper
        when(dishMapper.selectById(any())).thenAnswer(inv -> dishStore.get(inv.getArgument(0)));
        doAnswer(inv -> {
            Dish d = inv.getArgument(0);
            dishStore.put(d.getId(), d);
            return 1;
        }).when(dishMapper).updateById(any());

        // Configure DishReviewMapper
        doAnswer(inv -> {
            DishReview r = inv.getArgument(0);
            if (r.getId() == null) r.setId(idGenerator.incrementAndGet());
            reviewStore.put(r.getId(), r);
            return 1;
        }).when(dishReviewMapper).insert(any());

        doAnswer(inv -> {
            DishReview r = inv.getArgument(0);
            reviewStore.put(r.getId(), r);
            return 1;
        }).when(dishReviewMapper).updateById(any());

        when(dishReviewMapper.selectById(any())).thenAnswer(inv -> reviewStore.get(inv.getArgument(0)));

        when(dishReviewMapper.selectList(any())).thenAnswer(inv -> {
            LambdaQueryWrapper<DishReview> qw = inv.getArgument(0);
            // Return all stored reviews or approved ones
            return new ArrayList<>(reviewStore.values());
        });

        when(dishReviewMapper.selectCount(any())).thenAnswer(inv -> {
            LambdaQueryWrapper<DishReview> qw = inv.getArgument(0);
            if (qw != null) {
                try {
                    qw.getTargetSql();
                    if (qw.getParamNameValuePairs() != null && !qw.getParamNameValuePairs().isEmpty()) {
                        for (Object val : qw.getParamNameValuePairs().values()) {
                            if (val instanceof Long targetOrderId) {
                                return reviewStore.values().stream()
                                        .filter(r -> targetOrderId.equals(r.getOrderId()))
                                        .count();
                            }
                        }
                    }
                } catch (Exception ignored) {}
            }
            return reviewStore.values().stream().filter(r -> r.getOrderId() != null).count();
        });

        // Configure DishReviewTagMapper
        doAnswer(inv -> {
            DishReviewTag tag = inv.getArgument(0);
            if (tag.getId() == null) tag.setId(idGenerator.incrementAndGet());
            reviewTagStore.add(tag);
            return 1;
        }).when(dishReviewTagMapper).insert(any());

        when(dishReviewTagMapper.selectByReviewId(any())).thenAnswer(inv -> {
            Long rid = inv.getArgument(0);
            return reviewTagStore.stream().filter(t -> t.getReviewId().equals(rid)).toList();
        });

        when(dishReviewTagMapper.selectList(any())).thenAnswer(inv -> new ArrayList<>(reviewTagStore));

        // Configure DishTagEvolutionMapper
        doAnswer(inv -> {
            DishTagEvolution evo = inv.getArgument(0);
            if (evo.getId() == null) evo.setId(idGenerator.incrementAndGet());
            evolutionStore.put(evo.getDishId() + "_" + evo.getTagId(), evo);
            return 1;
        }).when(dishTagEvolutionMapper).insert(any());

        doAnswer(inv -> {
            DishTagEvolution evo = inv.getArgument(0);
            evolutionStore.put(evo.getDishId() + "_" + evo.getTagId(), evo);
            return 1;
        }).when(dishTagEvolutionMapper).updateById(any());

        when(dishTagEvolutionMapper.selectOne(any())).thenAnswer(inv -> {
            // Find in evolution store
            return evolutionStore.values().stream().findFirst().orElse(null);
        });

        when(dishTagEvolutionMapper.selectList(any())).thenAnswer(inv -> new ArrayList<>(evolutionStore.values()));

        // Configure DishAnomalyLogMapper
        doAnswer(inv -> {
            DishAnomalyLog log = inv.getArgument(0);
            if (log.getId() == null) log.setId(idGenerator.incrementAndGet());
            anomalyStore.add(log);
            return 1;
        }).when(dishAnomalyLogMapper).insert(any());

        when(dishAnomalyLogMapper.selectList(any())).thenAnswer(inv -> new ArrayList<>(anomalyStore));

        // Configure WaiterNotificationEventMapper & StoreTableMapper
        when(waiterNotificationEventMapper.selectById(any())).thenAnswer(inv -> eventStore.get(inv.getArgument(0)));
        when(storeTableMapper.selectById(any())).thenAnswer(inv -> tableStore.get(inv.getArgument(0)));

        // Seed Dishes
        Dish d1 = new Dish();
        d1.setId(101L);
        d1.setName("精品红烧肉");
        d1.setPrice(new BigDecimal("58.00"));
        d1.setCategory("热菜");
        d1.setTags("热菜,招牌");
        dishStore.put(101L, d1);

        Dish d2 = new Dish();
        d2.setId(102L);
        d2.setName("清蒸鲈鱼");
        d2.setPrice(new BigDecimal("68.00"));
        d2.setCategory("热菜");
        d2.setTags("热菜,海鲜");
        dishStore.put(102L, d2);

        // Seed Store Table & Order Event
        StoreTable table = new StoreTable();
        table.setId(1L);
        table.setStoreId(1L);
        table.setTableNumber("A01");
        tableStore.put(1L, table);

        WaiterRecommendationEventDTO payload = new WaiterRecommendationEventDTO();
        payload.setOrderId(2001L);
        payload.setTableId(1L);
        payload.setTableNumber("A01");
        payload.setStoreId(1L);

        try {
            WaiterNotificationEvent orderEvent = new WaiterNotificationEvent();
            orderEvent.setId(2001L);
            orderEvent.setStoreId(1L);
            orderEvent.setSessionId("sess_adv_001");
            orderEvent.setPayloadJson(objectMapper.writeValueAsString(payload));
            eventStore.put(2001L, orderEvent);
        } catch (Exception ignored) {}

        // Initialize Real Agents & Services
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

        reviewService = new CustomerReviewServiceImpl(dishReviewMapper, dishMapper, eventPublisher);
        ReflectionTestUtils.setField(reviewService, "dishReviewTagMapper", dishReviewTagMapper);
        ReflectionTestUtils.setField(reviewService, "dishTagMapper", dishTagMapper);
        ReflectionTestUtils.setField(reviewService, "waiterNotificationEventMapper", waiterNotificationEventMapper);
        ReflectionTestUtils.setField(reviewService, "storeTableMapper", storeTableMapper);

        evolutionEngine = new DishEvolutionEngineImpl(
                agentA1, agentA2, agentA3, agentA4,
                dishMapper, dishReviewMapper, dishReviewTagMapper,
                dishTagEvolutionMapper, dishAnomalyLogMapper
        );
    }

    // =========================================================================
    // 1. Boundary & Illegal Star Ratings (0, 1, 5, 6, Negative, Null, Max Value)
    // =========================================================================
    @Nested
    @DisplayName("1. Boundary & Malformed Ratings Tests")
    class RatingBoundaryTests {

        @ParameterizedTest(name = "Overall rating {0} must violate constraint")
        @ValueSource(ints = {0, -1, -5, 6, 7, 100})
        @DisplayName("1.1 Overall rating outside [1, 5] is rejected by validation")
        void testInvalidOverallRatings(int invalidRating) {
            CustomerReviewSubmitRequest request = CustomerReviewSubmitRequest.builder()
                    .sessionId("sess_001")
                    .storeId(1L)
                    .overallRating(invalidRating)
                    .serviceRating(5)
                    .reviews(List.of(DishReviewItemDTO.builder().dishId(101L).rating(5).content("很好").build()))
                    .build();

            Set<ConstraintViolation<CustomerReviewSubmitRequest>> violations = validator.validate(request);
            assertThat(violations).isNotEmpty();
            assertThat(violations).anyMatch(v -> v.getPropertyPath().toString().equals("overallRating"));
        }

        @ParameterizedTest(name = "Service rating {0} must violate constraint")
        @ValueSource(ints = {0, -1, 6, 10})
        @DisplayName("1.2 Service rating outside [1, 5] is rejected by validation")
        void testInvalidServiceRatings(int invalidRating) {
            CustomerReviewSubmitRequest request = CustomerReviewSubmitRequest.builder()
                    .sessionId("sess_001")
                    .storeId(1L)
                    .overallRating(5)
                    .serviceRating(invalidRating)
                    .reviews(List.of(DishReviewItemDTO.builder().dishId(101L).rating(5).content("很好").build()))
                    .build();

            Set<ConstraintViolation<CustomerReviewSubmitRequest>> violations = validator.validate(request);
            assertThat(violations).isNotEmpty();
            assertThat(violations).anyMatch(v -> v.getPropertyPath().toString().equals("serviceRating"));
        }

        @ParameterizedTest(name = "Dish rating {0} must violate constraint")
        @ValueSource(ints = {0, -1, 6, 99})
        @DisplayName("1.3 Dish rating outside [1, 5] is rejected by validation")
        void testInvalidDishRatings(int invalidRating) {
            DishReviewItemDTO item = DishReviewItemDTO.builder()
                    .dishId(101L)
                    .rating(invalidRating)
                    .content("味道不错")
                    .build();

            Set<ConstraintViolation<DishReviewItemDTO>> violations = validator.validate(item);
            assertThat(violations).isNotEmpty();
            assertThat(violations).anyMatch(v -> v.getPropertyPath().toString().equals("rating"));
        }

        @Test
        @DisplayName("1.4 Boundary ratings 1 and 5 are strictly valid")
        void testValidBoundaryRatings() {
            for (int rating : List.of(1, 5)) {
                CustomerReviewSubmitRequest req = CustomerReviewSubmitRequest.builder()
                        .sessionId("sess_valid")
                        .storeId(1L)
                        .overallRating(rating)
                        .serviceRating(rating)
                        .reviews(List.of(DishReviewItemDTO.builder().dishId(101L).rating(rating).content("好评").build()))
                        .build();

                Set<ConstraintViolation<CustomerReviewSubmitRequest>> violations = validator.validate(req);
                assertThat(violations).isEmpty();
            }
        }

        @Test
        @DisplayName("1.5 Null overallRating and serviceRating default to 5 in service logic")
        void testNullRatingsDefaultToFive() {
            CustomerReviewSubmitRequest req = CustomerReviewSubmitRequest.builder()
                    .sessionId("sess_valid")
                    .storeId(1L)
                    .orderId(2001L)
                    .overallRating(null)
                    .serviceRating(null)
                    .reviews(List.of(DishReviewItemDTO.builder().dishId(101L).rating(4).content("不错").build()))
                    .build();

            CustomerReviewSubmitResponse resp = reviewService.submitReviews(req);
            assertThat(resp.getStatus()).isEqualTo("QUEUED");

            DishReview saved = reviewStore.values().iterator().next();
            assertThat(saved.getOverallRating()).isEqualTo(5);
            assertThat(saved.getServiceRating()).isEqualTo(5);
        }

        @Test
        @DisplayName("1.6 Null dish rating is strictly rejected by @NotNull")
        void testNullDishRatingRejected() {
            DishReviewItemDTO item = DishReviewItemDTO.builder()
                    .dishId(101L)
                    .rating(null)
                    .content("好")
                    .build();

            Set<ConstraintViolation<DishReviewItemDTO>> violations = validator.validate(item);
            assertThat(violations).isNotEmpty();
            assertThat(violations).anyMatch(v -> v.getPropertyPath().toString().equals("rating") && v.getMessage().contains("不能为空"));
        }
    }

    // =========================================================================
    // 2. Comment & Content Edge Cases (Blank, Synthesized, Spam, Length Bounds)
    // =========================================================================
    @Nested
    @DisplayName("2. Comment & Content Edge Cases Tests")
    class CommentContentTests {

        @Test
        @DisplayName("2.1 Blank comment with tags synthesizes content from tag names")
        void testBlankCommentSynthesizesFromTags() {
            DishReviewItemDTO item = DishReviewItemDTO.builder()
                    .dishId(101L)
                    .rating(5)
                    .content("") // blank
                    .tags(List.of(
                            DishReviewTagDTO.builder().tagName("份量充足").category("PORTION").polarity(1).build(),
                            DishReviewTagDTO.builder().tagName("肉质鲜嫩").category("TEXTURE").polarity(1).build()
                    ))
                    .build();

            CustomerReviewSubmitRequest req = CustomerReviewSubmitRequest.builder()
                    .sessionId("sess_blank_tags")
                    .storeId(1L)
                    .orderId(2001L)
                    .reviews(List.of(item))
                    .build();

            reviewService.submitReviews(req);
            DishReview saved = reviewStore.values().iterator().next();
            assertThat(saved.getContent()).isEqualTo("份量充足，肉质鲜嫩");
        }

        @Test
        @DisplayName("2.2 Blank comment without tags synthesizes default fallback '顾客就餐好评'")
        void testBlankCommentWithoutTagsSynthesizesFallback() {
            DishReviewItemDTO item = DishReviewItemDTO.builder()
                    .dishId(101L)
                    .rating(5)
                    .content("    ") // whitespace only
                    .tags(Collections.emptyList())
                    .build();

            CustomerReviewSubmitRequest req = CustomerReviewSubmitRequest.builder()
                    .sessionId("sess_blank_notags")
                    .storeId(1L)
                    .orderId(2001L)
                    .reviews(List.of(item))
                    .build();

            reviewService.submitReviews(req);
            DishReview saved = reviewStore.values().iterator().next();
            assertThat(saved.getContent()).isEqualTo("顾客就餐好评");
        }

        @Test
        @DisplayName("2.3 Single character comment without tags is rejected by Agent-A1 as CONTENT_TOO_SHORT")
        void testSingleCharCommentRejectedAsSpam() {
            AgentA1ReviewFilter.FilterResult res = agentA1.filter("好");
            assertThat(res.isSpam()).isTrue();
            assertThat(res.getFilterReason()).isEqualTo("CONTENT_TOO_SHORT");
            assertThat(res.getFeedbackType()).isEqualTo("SPAM");
        }

        @Test
        @DisplayName("2.4 Single character comment WITH tags is rescued by engine and approved")
        void testSingleCharCommentWithTagsRescued() {
            DishReviewItemDTO item = DishReviewItemDTO.builder()
                    .dishId(101L)
                    .rating(5)
                    .content("好")
                    .tags(List.of(DishReviewTagDTO.builder().tagName("肉质鲜嫩").polarity(1).build()))
                    .build();

            ReviewSubmittedEvent event = ReviewSubmittedEvent.builder()
                    .batchId("batch_short_tags")
                    .storeId(1L)
                    .submittedAt(LocalDateTime.now())
                    .items(List.of(ReviewSubmittedEvent.ReviewItemEventPayload.builder()
                            .reviewId(501L)
                            .dishId(101L)
                            .rating(5)
                            .content("好")
                            .tags(item.getTags())
                            .build()))
                    .build();

            DishReview review = new DishReview();
            review.setId(501L);
            review.setDishId(101L);
            review.setContent("好");
            reviewStore.put(501L, review);

            evolutionEngine.processReviewBatch(event);

            DishReview processed = reviewStore.get(501L);
            assertThat(processed.getAuditStatus()).isEqualTo("APPROVED");
            assertThat(processed.getFeedbackType()).isEqualTo("CULINARY");
        }

        @Test
        @DisplayName("2.5 Exactly 500 characters comment is valid, 501 characters violates @Size")
        void testCommentLengthBoundaries() {
            String exact500 = "好吃".repeat(250);
            String exceed501 = exact500 + "啊";

            DishReviewItemDTO validItem = DishReviewItemDTO.builder()
                    .dishId(101L)
                    .rating(5)
                    .content(exact500)
                    .build();
            assertThat(validator.validate(validItem)).isEmpty();

            DishReviewItemDTO invalidItem = DishReviewItemDTO.builder()
                    .dishId(101L)
                    .rating(5)
                    .content(exceed501)
                    .build();
            Set<ConstraintViolation<DishReviewItemDTO>> violations = validator.validate(invalidItem);
            assertThat(violations).isNotEmpty();
            assertThat(violations).anyMatch(v -> v.getPropertyPath().toString().equals("content"));
        }

        @Test
        @DisplayName("2.6 Adversarial gibberish and advertising keywords are filtered as SPAM")
        void testSpamAdversarialPatterns() {
            // Symbol only
            AgentA1ReviewFilter.FilterResult r1 = agentA1.filter("???!!!~~~@@@###");
            assertThat(r1.isSpam()).isTrue();
            assertThat(r1.getFilterReason()).isEqualTo("SYMBOL_GIBBERISH");

            // Ad keyword
            AgentA1ReviewFilter.FilterResult r2 = agentA1.filter("味道很好，加微信 13800000000 免费领外卖券！");
            assertThat(r2.isSpam()).isTrue();
            assertThat(r2.getFilterReason()).isEqualTo("AD_SPAM_KEYWORD");

            // Repetition spam
            AgentA1ReviewFilter.FilterResult r3 = agentA1.filter("啊啊啊啊啊啊啊啊啊啊啊啊啊啊啊");
            assertThat(r3.isSpam()).isTrue();
            assertThat(r3.getFilterReason()).isEqualTo("REPETITION_SPAM");
        }

        @Test
        @DisplayName("2.7 Hybrid review separates service text from culinary text")
        void testHybridTextSeparation() {
            String hybrid = "排骨肉质鲜嫩入味，但是服务员上菜太慢了，半天不理人！";
            AgentA1ReviewFilter.FilterResult res = agentA1.filter(hybrid);

            assertThat(res.isSpam()).isFalse();
            assertThat(res.getFeedbackType()).isEqualTo("HYBRID");
            assertThat(res.getCleanedCulinaryText()).contains("排骨肉质鲜嫩入味");
            assertThat(res.getServiceText()).contains("服务员上菜太慢了");
        }
    }

    // =========================================================================
    // 3. Tag Boundaries, Extremes & Cross-Pipeline Deduplication
    // =========================================================================
    @Nested
    @DisplayName("3. Tag Constraints & Cross-Pipeline Deduplication Tests")
    class TagAdversarialTests {

        @Test
        @DisplayName("3.1 Blank or null tag names are safely omitted from database persistence")
        void testBlankTagNamesIgnored() {
            DishReviewItemDTO item = DishReviewItemDTO.builder()
                    .dishId(101L)
                    .rating(5)
                    .content("好")
                    .tags(List.of(
                            DishReviewTagDTO.builder().tagName("").category("FLAVOR").polarity(1).build(),
                            DishReviewTagDTO.builder().tagName("   ").category("FLAVOR").polarity(1).build(),
                            DishReviewTagDTO.builder().tagName(null).category("FLAVOR").polarity(1).build(),
                            DishReviewTagDTO.builder().tagName("份量充足").category("PORTION").polarity(1).build()
                    ))
                    .build();

            CustomerReviewSubmitRequest req = CustomerReviewSubmitRequest.builder()
                    .sessionId("sess_tag_blank")
                    .storeId(1L)
                    .orderId(2001L)
                    .reviews(List.of(item))
                    .build();

            reviewService.submitReviews(req);

            assertThat(reviewTagStore).hasSize(1);
            assertThat(reviewTagStore.get(0).getTagName()).isEqualTo("份量充足");
        }

        @Test
        @DisplayName("3.2 String-based tag chips array in JSON deserializes cleanly")
        void testStringArrayTagDeserialization() throws Exception {
            String jsonPayload = """
                    {
                      "sessionId": "sess_str_tags",
                      "storeId": 1,
                      "orderId": 2001,
                      "reviews": [
                        {
                          "dishId": 101,
                          "rating": 5,
                          "content": "美味",
                          "tags": ["肉质鲜嫩", "份量充足", "咸淡适中"]
                        }
                      ]
                    }
                    """;

            CustomerReviewSubmitRequest deserialized = objectMapper.readValue(jsonPayload, CustomerReviewSubmitRequest.class);
            assertThat(deserialized.getReviews().get(0).getTags()).hasSize(3);
            assertThat(deserialized.getReviews().get(0).getTags().get(0).getTagName()).isEqualTo("肉质鲜嫩");
            assertThat(deserialized.getReviews().get(0).getTags().get(0).getPolarity()).isEqualTo(1);
        }

        @Test
        @DisplayName("3.3 EMPIRICAL CHECK: Cross-pipeline tag insertion behavior when submitReviews & processReviewBatch run sequentially")
        void testCrossPipelineTagPersistenceBehavior() {
            // Customer submits review with explicit tag chip "份量充足"
            DishReviewItemDTO item = DishReviewItemDTO.builder()
                    .dishId(101L)
                    .rating(5)
                    .content("好吃，真的很推荐！")
                    .tags(List.of(
                            DishReviewTagDTO.builder().tagName("份量充足").category("PORTION").polarity(1).build()
                    ))
                    .build();

            CustomerReviewSubmitRequest req = CustomerReviewSubmitRequest.builder()
                    .sessionId("sess_pipe_test")
                    .storeId(1L)
                    .orderId(2001L)
                    .tableId(1L)
                    .reviews(List.of(item))
                    .build();

            // 1. Submit review synchronously
            CustomerReviewSubmitResponse resp = reviewService.submitReviews(req);
            Long reviewId = resp.getReviewIds().get(0);

            // Verify synchronous tags inserted by submitReviews
            long initialTagCount = reviewTagStore.stream().filter(t -> t.getReviewId().equals(reviewId)).count();
            assertThat(initialTagCount).isEqualTo(1);

            // 2. Simulate asynchronous event listener executing processReviewBatch
            ReviewSubmittedEvent event = ReviewSubmittedEvent.builder()
                    .batchId(resp.getBatchId())
                    .storeId(1L)
                    .tableId(1L)
                    .orderId(2001L)
                    .sessionId("sess_pipe_test")
                    .submittedAt(LocalDateTime.now())
                    .items(List.of(ReviewSubmittedEvent.ReviewItemEventPayload.builder()
                            .reviewId(reviewId)
                            .dishId(101L)
                            .rating(5)
                            .content("好吃，真的很推荐！")
                            .tags(item.getTags())
                            .build()))
                    .build();

            evolutionEngine.processReviewBatch(event);

            // Check how many tags exist for this reviewId
            List<DishReviewTag> finalTags = reviewTagStore.stream().filter(t -> t.getReviewId().equals(reviewId)).toList();

            System.out.println("[EMPIRICAL FINDING] Tag count for reviewId " + reviewId + ": " + finalTags.size());
            for (DishReviewTag t : finalTags) {
                System.out.println("  -> Tag: " + t.getTagName() + ", id=" + t.getId() + ", snippet=" + t.getSnippet());
            }

            // Strictly assert NO duplicates after sequential execution of submitReviews and processReviewBatch
            assertThat(finalTags).hasSize(1);
            assertThat(finalTags.get(0).getTagName()).isEqualTo("份量充足");

            CustomerOrderReviewDetailDTO detail = reviewService.getOrderReviewDetail(2001L, "sess_pipe_test", "openid_pipe_test");
            assertThat(detail.getDishReviews()).isNotEmpty();
            List<DishReviewTagDTO> detailTags = detail.getDishReviews().get(0).getTags();
            System.out.println("[EMPIRICAL FINDING] Detail tags count seen by user: " + detailTags.size());

            // Assert that tags are strictly deduplicated across both persistence and detail queries
            boolean hasDuplicates = finalTags.size() > 1;
            assertThat(detailTags).hasSize(1);
            assertThat(detailTags.get(0).getTagName()).isEqualTo("份量充足");
            assertThat(hasDuplicates).isFalse();
        }
    }

    // =========================================================================
    // 4. Collection Size Limits & Entity Existence Guard
    // =========================================================================
    @Nested
    @DisplayName("4. Collection Size Limits & Existence Tests")
    class CollectionBoundsTests {

        @Test
        @DisplayName("4.1 Empty dish reviews list is rejected by validation")
        void testEmptyReviewsListRejected() {
            CustomerReviewSubmitRequest req = CustomerReviewSubmitRequest.builder()
                    .sessionId("sess_empty")
                    .storeId(1L)
                    .reviews(Collections.emptyList())
                    .build();

            Set<ConstraintViolation<CustomerReviewSubmitRequest>> violations = validator.validate(req);
            assertThat(violations).isNotEmpty();
            assertThat(violations).anyMatch(v -> v.getPropertyPath().toString().equals("reviews"));
        }

        @Test
        @DisplayName("4.2 Boundary: exactly 1 dish is valid, exactly 20 dishes is valid")
        void testDishCountMinMaxBoundaries() {
            // Exactly 1
            CustomerReviewSubmitRequest req1 = CustomerReviewSubmitRequest.builder()
                    .sessionId("sess_1")
                    .storeId(1L)
                    .reviews(List.of(DishReviewItemDTO.builder().dishId(101L).rating(5).content("ok").build()))
                    .build();
            assertThat(validator.validate(req1)).isEmpty();

            // Exactly 20
            List<DishReviewItemDTO> items20 = new ArrayList<>();
            for (int i = 0; i < 20; i++) {
                items20.add(DishReviewItemDTO.builder().dishId(101L).rating(5).content("ok").build());
            }
            CustomerReviewSubmitRequest req20 = CustomerReviewSubmitRequest.builder()
                    .sessionId("sess_20")
                    .storeId(1L)
                    .reviews(items20)
                    .build();
            assertThat(validator.validate(req20)).isEmpty();
        }

        @Test
        @DisplayName("4.3 21 dishes exceeds @Size(max=20) boundary and is rejected")
        void testExceed20DishesRejected() {
            List<DishReviewItemDTO> items21 = new ArrayList<>();
            for (int i = 0; i < 21; i++) {
                items21.add(DishReviewItemDTO.builder().dishId(101L).rating(5).content("ok").build());
            }
            CustomerReviewSubmitRequest req21 = CustomerReviewSubmitRequest.builder()
                    .sessionId("sess_21")
                    .storeId(1L)
                    .reviews(items21)
                    .build();

            Set<ConstraintViolation<CustomerReviewSubmitRequest>> violations = validator.validate(req21);
            assertThat(violations).isNotEmpty();
            assertThat(violations).anyMatch(v -> v.getPropertyPath().toString().equals("reviews"));
        }

        @Test
        @DisplayName("4.4 Reviewing non-existent dish raises BusinessException")
        void testNonExistentDishThrowsException() {
            CustomerReviewSubmitRequest req = CustomerReviewSubmitRequest.builder()
                    .sessionId("sess_unknown_dish")
                    .storeId(1L)
                    .reviews(List.of(DishReviewItemDTO.builder().dishId(999999L).rating(5).content("好").build()))
                    .build();

            assertThatThrownBy(() -> reviewService.submitReviews(req))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("评价的菜品不存在");
        }

        @Test
        @DisplayName("4.5 Missing sessionId or null storeId triggers validation failure")
        void testMissingIdentifiers() {
            CustomerReviewSubmitRequest reqNoSession = CustomerReviewSubmitRequest.builder()
                    .sessionId("") // blank
                    .storeId(1L)
                    .reviews(List.of(DishReviewItemDTO.builder().dishId(101L).rating(5).build()))
                    .build();
            assertThat(validator.validate(reqNoSession)).anyMatch(v -> v.getPropertyPath().toString().equals("sessionId"));

            CustomerReviewSubmitRequest reqNoStore = CustomerReviewSubmitRequest.builder()
                    .sessionId("sess_ok")
                    .storeId(null) // null
                    .reviews(List.of(DishReviewItemDTO.builder().dishId(101L).rating(5).build()))
                    .build();
            assertThat(validator.validate(reqNoStore)).anyMatch(v -> v.getPropertyPath().toString().equals("storeId"));
        }

        @Test
        @DisplayName("4.6 Idempotency: duplicate review submission with same orderId throws BusinessException")
        void testDuplicateOrderReviewSubmissionRejected() {
            CustomerReviewSubmitRequest req1 = CustomerReviewSubmitRequest.builder()
                    .sessionId("sess_idem_1")
                    .storeId(1L)
                    .orderId(9999L)
                    .reviews(List.of(DishReviewItemDTO.builder().dishId(101L).rating(5).content("首评").build()))
                    .build();
            reviewService.submitReviews(req1);

            CustomerReviewSubmitRequest req2 = CustomerReviewSubmitRequest.builder()
                    .sessionId("sess_idem_2")
                    .storeId(1L)
                    .orderId(9999L)
                    .reviews(List.of(DishReviewItemDTO.builder().dishId(101L).rating(4).content("重试评").build()))
                    .build();

            assertThatThrownBy(() -> reviewService.submitReviews(req2))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("该订单已提交过评价，无需重复提交");
        }

        @Test
        @DisplayName("4.7 Validation: DishReviewItemDTO with 21 tags is rejected by @Size(max = 20)")
        void testDishReviewItemTagsExceed20Rejected() {
            List<DishReviewTagDTO> tags21 = new ArrayList<>();
            for (int i = 0; i < 21; i++) {
                tags21.add(DishReviewTagDTO.builder().tagName("标签" + i).build());
            }
            DishReviewItemDTO item = DishReviewItemDTO.builder()
                    .dishId(101L)
                    .rating(5)
                    .content("标签超限测试")
                    .tags(tags21)
                    .build();

            Set<ConstraintViolation<DishReviewItemDTO>> violations = validator.validate(item);
            assertThat(violations).isNotEmpty();
            assertThat(violations).anyMatch(v -> v.getPropertyPath().toString().equals("tags")
                    && v.getMessage().contains("单道菜品标签数量最多不能超过20个"));
        }

        @Test
        @DisplayName("4.8 Deduplication: single review with duplicate tags in request is deduplicated to 1 row")
        void testSingleDishPayloadTagsDeduplication() {
            DishReviewItemDTO item = DishReviewItemDTO.builder()
                    .dishId(101L)
                    .rating(5)
                    .content("重复标签测试")
                    .tags(List.of(
                            DishReviewTagDTO.builder().tagName("份量充足").polarity(1).build(),
                            DishReviewTagDTO.builder().tagName("份量充足").polarity(1).build()
                    ))
                    .build();

            CustomerReviewSubmitRequest req = CustomerReviewSubmitRequest.builder()
                    .sessionId("sess_dedup_tags")
                    .storeId(1L)
                    .orderId(8888L)
                    .reviews(List.of(item))
                    .build();

            CustomerReviewSubmitResponse resp = reviewService.submitReviews(req);
            Long rId = resp.getReviewIds().get(0);
            long count = reviewTagStore.stream().filter(t -> t.getReviewId().equals(rId)).count();
            assertThat(count).isEqualTo(1);
        }
    }

    // =========================================================================
    // 5. Concurrent Review Submissions & Multi-Threading Stress
    // =========================================================================
    @Nested
    @DisplayName("5. Concurrency & Multi-Threading Stress Tests")
    class ConcurrencyStressTests {

        @Test
        @DisplayName("5.1 20 concurrent threads submitting reviews for the same dish maintain data integrity")
        void testConcurrentReviewSubmissions() throws Exception {
            int threadCount = 20;
            ExecutorService executor = Executors.newFixedThreadPool(threadCount);
            CountDownLatch readyLatch = new CountDownLatch(threadCount);
            CountDownLatch startLatch = new CountDownLatch(1);
            CountDownLatch doneLatch = new CountDownLatch(threadCount);

            List<Future<CustomerReviewSubmitResponse>> futures = new ArrayList<>();

            for (int i = 0; i < threadCount; i++) {
                final int idx = i;
                futures.add(executor.submit(() -> {
                    readyLatch.countDown();
                    startLatch.await(); // simultaneous explosion
                    try {
                        CustomerReviewSubmitRequest req = CustomerReviewSubmitRequest.builder()
                                .sessionId("sess_concurrent_" + idx)
                                .storeId(1L)
                                .orderId(2001L + idx)
                                .overallRating(4)
                                .serviceRating(5)
                                .reviews(List.of(DishReviewItemDTO.builder()
                                        .dishId(101L)
                                        .rating(5)
                                        .content("并发测试评论 #" + idx)
                                        .tags(List.of(DishReviewTagDTO.builder().tagName("份量充足").polarity(1).build()))
                                        .build()))
                                .build();

                        return reviewService.submitReviews(req);
                    } finally {
                        doneLatch.countDown();
                    }
                }));
            }

            readyLatch.await(10, TimeUnit.SECONDS);
            startLatch.countDown(); // trigger all threads
            boolean completed = doneLatch.await(20, TimeUnit.SECONDS);
            executor.shutdown();

            assertThat(completed).isTrue();

            for (Future<CustomerReviewSubmitResponse> f : futures) {
                CustomerReviewSubmitResponse resp = f.get();
                assertThat(resp).isNotNull();
                assertThat(resp.getStatus()).isEqualTo("QUEUED");
            }

            // All 20 reviews persisted in reviewStore
            assertThat(reviewStore).hasSize(threadCount);
            // All 20 tags persisted in reviewTagStore
            assertThat(reviewTagStore).hasSize(threadCount);
        }

        @Test
        @DisplayName("5.2 Concurrent dynamic evolution executions on the same dish complete safely")
        void testConcurrentDynamicEvolutionExecutions() throws Exception {
            // Seed 3 approved reviews for dish 101
            for (int i = 1; i <= 3; i++) {
                DishReview r = DishReview.builder()
                        .id((long) i)
                        .dishId(101L)
                        .rating(5)
                        .auditStatus("APPROVED")
                        .feedbackType("CULINARY")
                        .createTime(LocalDateTime.now())
                        .build();
                reviewStore.put(r.getId(), r);

                DishReviewTag tag = DishReviewTag.builder()
                        .id((long) i)
                        .reviewId(r.getId())
                        .dishId(101L)
                        .tagId(10L)
                        .tagName("肉质鲜嫩")
                        .category("TEXTURE")
                        .polarity(1)
                        .confidence(BigDecimal.ONE)
                        .build();
                reviewTagStore.add(tag);
            }

            int concurrency = 10;
            ExecutorService executor = Executors.newFixedThreadPool(concurrency);
            CountDownLatch latch = new CountDownLatch(concurrency);

            List<Future<AgentA3DynamicEvolution.EvolutionResult>> futures = new ArrayList<>();
            for (int i = 0; i < concurrency; i++) {
                futures.add(executor.submit(() -> {
                    try {
                        return agentA3.evolveDish(101L);
                    } finally {
                        latch.countDown();
                    }
                }));
            }

            boolean allDone = latch.await(5, TimeUnit.SECONDS);
            executor.shutdown();

            assertThat(allDone).isTrue();
            for (Future<AgentA3DynamicEvolution.EvolutionResult> f : futures) {
                AgentA3DynamicEvolution.EvolutionResult res = f.get();
                assertThat(res).isNotNull();
                assertThat(res.getStatus()).isEqualTo("ACTIVE");
                assertThat(res.getTotalReviews()).isEqualTo(3);
            }
        }
    }

    // =========================================================================
    // 6. Dynamic Tag Evolution Mathematics & State Engine Verification
    // =========================================================================
    @Nested
    @DisplayName("6. Dynamic Tag Evolution Algorithmic Correctness")
    class EvolutionAlgorithmTests {

        @Test
        @DisplayName("6.1 Cold-start state transition: 1 or 2 reviews stays ACCUMULATING, 3 reviews transitions to ACTIVE")
        void testColdStartTransition() {
            // 1 Review -> ACCUMULATING
            DishReview r1 = DishReview.builder().id(1L).dishId(102L).rating(5).auditStatus("APPROVED").feedbackType("CULINARY").createTime(LocalDateTime.now()).build();
            reviewStore.put(1L, r1);
            AgentA3DynamicEvolution.EvolutionResult res1 = agentA3.evolveDish(102L);
            assertThat(res1.isAccumulating()).isTrue();
            assertThat(res1.getStatus()).isEqualTo("ACCUMULATING");
            assertThat(dishStore.get(102L).getTags()).isEqualTo("热菜,海鲜"); // untouched

            // 2 Reviews -> Still ACCUMULATING
            DishReview r2 = DishReview.builder().id(2L).dishId(102L).rating(5).auditStatus("APPROVED").feedbackType("CULINARY").createTime(LocalDateTime.now()).build();
            reviewStore.put(2L, r2);
            AgentA3DynamicEvolution.EvolutionResult res2 = agentA3.evolveDish(102L);
            assertThat(res2.isAccumulating()).isTrue();
            assertThat(res2.getStatus()).isEqualTo("ACCUMULATING");

            // 3 Reviews -> Transitions to ACTIVE
            DishReview r3 = DishReview.builder().id(3L).dishId(102L).rating(5).auditStatus("APPROVED").feedbackType("CULINARY").createTime(LocalDateTime.now()).build();
            reviewStore.put(3L, r3);

            // Add tag to review 3
            reviewTagStore.add(DishReviewTag.builder().id(1L).reviewId(1L).dishId(102L).tagId(20L).tagName("食材新鲜").category("FRESH").polarity(1).confidence(BigDecimal.ONE).build());
            reviewTagStore.add(DishReviewTag.builder().id(2L).reviewId(2L).dishId(102L).tagId(20L).tagName("食材新鲜").category("FRESH").polarity(1).confidence(BigDecimal.ONE).build());
            reviewTagStore.add(DishReviewTag.builder().id(3L).reviewId(3L).dishId(102L).tagId(20L).tagName("食材新鲜").category("FRESH").polarity(1).confidence(BigDecimal.ONE).build());

            AgentA3DynamicEvolution.EvolutionResult res3 = agentA3.evolveDish(102L);
            assertThat(res3.isAccumulating()).isFalse();
            assertThat(res3.getStatus()).isEqualTo("ACTIVE");
            assertThat(dishStore.get(102L).getTags()).contains("食材新鲜");
        }

        @Test
        @DisplayName("6.2 Half-life exponential decay values match mathematical formula w = (0.5)^(Δt / 14)")
        void testExponentialHalfLifeDecayFormula() {
            double halfLifeDays = 14.0;

            // Day 0: 0.5^0 = 1.0000
            assertThat(Math.pow(0.5, 0.0 / halfLifeDays)).isEqualTo(1.0);

            // Day 7: 0.5^(7/14) = 0.5^0.5 ≈ 0.7071
            assertThat(Math.pow(0.5, 7.0 / halfLifeDays)).isCloseTo(0.707106, org.assertj.core.data.Offset.offset(0.0001));

            // Day 14: 0.5^(14/14) = 0.5000 (Exact half-life)
            assertThat(Math.pow(0.5, 14.0 / halfLifeDays)).isEqualTo(0.5);

            // Day 28: 0.5^(28/14) = 0.2500 (Quarter)
            assertThat(Math.pow(0.5, 28.0 / halfLifeDays)).isEqualTo(0.25);

            // Day 56: 0.5^(56/14) = 0.0625
            assertThat(Math.pow(0.5, 56.0 / halfLifeDays)).isEqualTo(0.0625);
        }

        @Test
        @DisplayName("6.3 Future review timestamp (deltaDays < 0) does not produce weight > 1.0 (clamped)")
        void testFutureTimestampClamping() {
            // Future review: createTime is tomorrow (+1 day)
            DishReview futureRev = DishReview.builder()
                    .id(999L)
                    .dishId(101L)
                    .rating(5)
                    .auditStatus("APPROVED")
                    .feedbackType("CULINARY")
                    .createTime(LocalDateTime.now().plusDays(1))
                    .build();
            reviewStore.put(999L, futureRev);

            reviewTagStore.add(DishReviewTag.builder()
                    .id(999L)
                    .reviewId(999L)
                    .dishId(101L)
                    .tagId(10L)
                    .tagName("肉质鲜嫩")
                    .category("TEXTURE")
                    .polarity(1)
                    .confidence(BigDecimal.ONE)
                    .build());

            AgentA3DynamicEvolution.EvolutionResult res = agentA3.evolveDish(101L);
            assertThat(res).isNotNull();

            // The decayed weight must not exceed confidence * 1.0
            Optional<AgentA3DynamicEvolution.TagWeightSummary> summary = res.getTagSummaries().stream()
                    .filter(s -> s.getTagName().equals("肉质鲜嫩"))
                    .findFirst();

            assertThat(summary).isPresent();
            assertThat(summary.get().getDecayedWeight()).isLessThanOrEqualTo(1.0001);
        }

        @Test
        @DisplayName("6.4 Negation rule in AgentA2: '不新鲜' does NOT trigger positive '食材新鲜'")
        void testNegationDoesNotTriggerPositiveTag() {
            List<AgentA2TagNormalizer.NormalizedTag> tags = agentA2.normalize(101L, "鱼肉一点都不新鲜，有臭味", 1);
            assertThat(tags).isNotEmpty();

            // Must NOT contain positive "食材新鲜"
            assertThat(tags).noneMatch(t -> t.getTagName().equals("食材新鲜") && t.getPolarity() == 1);

            // MUST contain negative "食材不新鲜"
            assertThat(tags).anyMatch(t -> t.getTagName().equals("食材不新鲜") && t.getPolarity() == -1);
        }
    }

    // =========================================================================
    // 7. Review History Query Loop (GET /api/customer/session/reviews)
    // =========================================================================
    @Nested
    @DisplayName("7. Review History Query Loop Tests")
    class QueryLoopTests {

        @Test
        @DisplayName("7.1 Query by orderId returns full review details with dish items, ratings, and tags")
        void testQueryByOrderIdSuccess() {
            DishReview r = DishReview.builder()
                    .id(601L)
                    .orderId(2001L)
                    .sessionId("sess_q_001")
                    .storeId(1L)
                    .tableId(1L)
                    .openid("wx_charles")
                    .dishId(101L)
                    .rating(5)
                    .overallRating(5)
                    .serviceRating(4)
                    .content("红烧肉真不错！")
                    .createTime(LocalDateTime.of(2026, 9, 20, 4, 30, 0))
                    .build();
            reviewStore.put(601L, r);

            reviewTagStore.add(DishReviewTag.builder()
                    .id(601L)
                    .reviewId(601L)
                    .dishId(101L)
                    .tagName("份量充足")
                    .category("PORTION")
                    .polarity(1)
                    .build());

            CustomerOrderReviewDetailDTO detail = reviewService.getOrderReviewDetail(2001L, null, "wx_charles");
            assertThat(detail.getReviewed()).isTrue();
            assertThat(detail.getHasReviewed()).isTrue();
            assertThat(detail.getOrderId()).isEqualTo(2001L);
            assertThat(detail.getOverallRating()).isEqualTo(5);
            assertThat(detail.getServiceRating()).isEqualTo(4);
            assertThat(detail.getTableNumber()).isEqualTo("A01");
            assertThat(detail.getDishReviews()).hasSize(1);
            assertThat(detail.getDishReviews().get(0).getDishName()).isEqualTo("精品红烧肉");
            assertThat(detail.getDishReviews().get(0).getTags()).hasSize(1);
        }

        @Test
        @DisplayName("7.2 Query when unreviewed returns reviewed=false and empty dish list")
        void testQueryUnreviewedOrder() {
            CustomerOrderReviewDetailDTO detail = reviewService.getOrderReviewDetail(8888L, "sess_none", "wx_dave");
            assertThat(detail.getReviewed()).isFalse();
            assertThat(detail.getHasReviewed()).isFalse();
            assertThat(detail.getDishReviews()).isEmpty();
        }

        @Test
        @DisplayName("7.3 Query without both orderId and sessionId raises BusinessException")
        void testQueryWithoutIdentifiersThrows() {
            assertThatThrownBy(() -> reviewService.getOrderReviewDetail(null, null, "wx_user"))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("必须提供至少一个");
        }
    }
}
