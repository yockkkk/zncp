package com.example.foodrecommend.empirical;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.foodrecommend.common.BusinessException;
import com.example.foodrecommend.dto.CustomerOrderReviewDetailDTO;
import com.example.foodrecommend.dto.CustomerReviewSubmitRequest;
import com.example.foodrecommend.dto.CustomerReviewSubmitResponse;
import com.example.foodrecommend.dto.DishReviewItemDTO;
import com.example.foodrecommend.dto.DishReviewTagDTO;
import com.example.foodrecommend.dto.WaiterRecommendationEventDTO;
import com.example.foodrecommend.entity.Dish;
import com.example.foodrecommend.entity.DishReview;
import com.example.foodrecommend.entity.DishReviewTag;
import com.example.foodrecommend.entity.DishTag;
import com.example.foodrecommend.entity.StoreTable;
import com.example.foodrecommend.entity.WaiterNotificationEvent;
import com.example.foodrecommend.event.ReviewSubmittedEvent;
import com.example.foodrecommend.mapper.DishMapper;
import com.example.foodrecommend.mapper.DishReviewMapper;
import com.example.foodrecommend.mapper.DishReviewTagMapper;
import com.example.foodrecommend.mapper.DishTagMapper;
import com.example.foodrecommend.mapper.StoreTableMapper;
import com.example.foodrecommend.mapper.WaiterNotificationEventMapper;
import com.example.foodrecommend.service.impl.CustomerReviewServiceImpl;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Empirical Integration Test for Milestone 3 (Feature 8):
 * Customer Dining Review Submission and Review History Query Loop.
 */
public class Milestone3CustomerReviewTest {

    private DishReviewMapper dishReviewMapper;
    private DishReviewTagMapper dishReviewTagMapper;
    private DishMapper dishMapper;
    private DishTagMapper dishTagMapper;
    private WaiterNotificationEventMapper waiterNotificationEventMapper;
    private StoreTableMapper storeTableMapper;
    private ApplicationEventPublisher eventPublisher;

    private CustomerReviewServiceImpl reviewService;
    private ObjectMapper objectMapper = new ObjectMapper();

    // In-memory backing stores
    private Map<Long, DishReview> reviewStore;
    private List<DishReviewTag> reviewTagStore;
    private Map<Long, Dish> dishStore;
    private Map<Long, WaiterNotificationEvent> eventStore;
    private Map<Long, StoreTable> tableStore;

    @BeforeEach
    void setUp() {
        reviewStore = new HashMap<>();
        reviewTagStore = new ArrayList<>();
        dishStore = new HashMap<>();
        eventStore = new HashMap<>();
        tableStore = new HashMap<>();

        dishReviewMapper = mock(DishReviewMapper.class);
        dishReviewTagMapper = mock(DishReviewTagMapper.class);
        dishMapper = mock(DishMapper.class);
        dishTagMapper = mock(DishTagMapper.class);
        waiterNotificationEventMapper = mock(WaiterNotificationEventMapper.class);
        storeTableMapper = mock(StoreTableMapper.class);
        eventPublisher = mock(ApplicationEventPublisher.class);

        // Configure DishMapper
        when(dishMapper.selectById(any())).thenAnswer(inv -> dishStore.get(inv.getArgument(0)));

        // Configure DishReviewMapper
        doAnswer(inv -> {
            DishReview r = inv.getArgument(0);
            if (r.getId() == null) r.setId((long) (reviewStore.size() + 1));
            reviewStore.put(r.getId(), r);
            return 1;
        }).when(dishReviewMapper).insert(any());

        when(dishReviewMapper.selectList(any())).thenAnswer(inv -> {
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
            if (tag.getId() == null) tag.setId((long) (reviewTagStore.size() + 1));
            reviewTagStore.add(tag);
            return 1;
        }).when(dishReviewTagMapper).insert(any());

        when(dishReviewTagMapper.selectByReviewId(any())).thenAnswer(inv -> {
            Long rid = inv.getArgument(0);
            return reviewTagStore.stream().filter(t -> t.getReviewId().equals(rid)).toList();
        });

        when(dishReviewTagMapper.selectList(any())).thenAnswer(inv -> new ArrayList<>(reviewTagStore));

        // Configure WaiterNotificationEventMapper
        when(waiterNotificationEventMapper.selectById(any())).thenAnswer(inv -> eventStore.get(inv.getArgument(0)));

        // Configure StoreTableMapper
        when(storeTableMapper.selectById(any())).thenAnswer(inv -> tableStore.get(inv.getArgument(0)));

        // Seed baseline data
        Dish dish1 = new Dish();
        dish1.setId(11L);
        dish1.setName("招牌红烧肉");
        dish1.setPrice(new BigDecimal("48.00"));
        dish1.setImageUrl("http://img/pork.jpg");

        Dish dish2 = new Dish();
        dish2.setId(12L);
        dish2.setName("清炒时蔬");
        dish2.setPrice(new BigDecimal("22.00"));
        dish2.setImageUrl("http://img/veg.jpg");

        dishStore.put(11L, dish1);
        dishStore.put(12L, dish2);

        StoreTable table = new StoreTable();
        table.setId(2L);
        table.setStoreId(1L);
        table.setTableNumber("A02");
        tableStore.put(2L, table);

        WaiterRecommendationEventDTO payload = new WaiterRecommendationEventDTO();
        payload.setOrderId(1001L);
        payload.setTableId(2L);
        payload.setTableNumber("A02");
        payload.setStoreId(1L);

        try {
            WaiterNotificationEvent orderEvent = new WaiterNotificationEvent();
            orderEvent.setId(1001L);
            orderEvent.setStoreId(1L);
            orderEvent.setSessionId("sess_m3_001");
            orderEvent.setPayloadJson(objectMapper.writeValueAsString(payload));
            eventStore.put(1001L, orderEvent);
        } catch (Exception ignored) {}

        reviewService = new CustomerReviewServiceImpl(dishReviewMapper, dishMapper, eventPublisher);
        ReflectionTestUtils.setField(reviewService, "dishReviewTagMapper", dishReviewTagMapper);
        ReflectionTestUtils.setField(reviewService, "dishTagMapper", dishTagMapper);
        ReflectionTestUtils.setField(reviewService, "waiterNotificationEventMapper", waiterNotificationEventMapper);
        ReflectionTestUtils.setField(reviewService, "storeTableMapper", storeTableMapper);
    }

    @Nested
    @DisplayName("1. Review Submission with Ratings, OrderId & Tag Persistence")
    class SubmitReviewTests {

        @Test
        @DisplayName("1.1 Successfully submit full review with overall rating, service rating, dishes, and tags")
        void testSubmitFullReview() {
            DishReviewItemDTO item1 = DishReviewItemDTO.builder()
                    .dishId(11L)
                    .rating(5)
                    .content("红烧肉肥而不腻，入口即化！")
                    .tags(List.of(
                            DishReviewTagDTO.builder().tagName("份量充足").category("PORTION").polarity(1).build(),
                            DishReviewTagDTO.builder().tagName("鲜嫩多汁").category("TEXTURE").polarity(1).build()
                    ))
                    .build();

            DishReviewItemDTO item2 = DishReviewItemDTO.builder()
                    .dishId(12L)
                    .rating(4)
                    .content("蔬菜很新鲜！")
                    .tags(List.of(
                            DishReviewTagDTO.builder().tagName("咸淡适中").category("FLAVOR").polarity(1).build()
                    ))
                    .build();

            CustomerReviewSubmitRequest request = CustomerReviewSubmitRequest.builder()
                    .orderId(1001L)
                    .sessionId("sess_m3_001")
                    .storeId(1L)
                    .tableId(2L)
                    .tableNumber("A02")
                    .openid("wx_alice_001")
                    .overallRating(5)
                    .serviceRating(4)
                    .reviews(List.of(item1, item2))
                    .build();

            CustomerReviewSubmitResponse response = reviewService.submitReviews(request);

            assertThat(response).isNotNull();
            assertThat(response.getStatus()).isEqualTo("QUEUED");
            assertThat(response.getReviewCount()).isEqualTo(2);

            // Assert reviews stored in database
            assertThat(reviewStore).hasSize(2);
            DishReview savedR1 = reviewStore.get(1L);
            assertThat(savedR1.getOrderId()).isEqualTo(1001L);
            assertThat(savedR1.getOverallRating()).isEqualTo(5);
            assertThat(savedR1.getServiceRating()).isEqualTo(4);
            assertThat(savedR1.getRating()).isEqualTo(5);
            assertThat(savedR1.getDishId()).isEqualTo(11L);

            // Assert tags stored in dish_review_tag
            assertThat(reviewTagStore).hasSize(3);
            assertThat(reviewTagStore).anyMatch(t -> t.getTagName().equals("份量充足") && t.getConfidence().compareTo(BigDecimal.ONE) == 0);
            assertThat(reviewTagStore).anyMatch(t -> t.getTagName().equals("鲜嫩多汁") && t.getSnippet().equals("顾客评价勾选"));

            // Assert event published with enriched telemetry
            ArgumentCaptor<ReviewSubmittedEvent> eventCaptor = ArgumentCaptor.forClass(ReviewSubmittedEvent.class);
            verify(eventPublisher, times(1)).publishEvent(eventCaptor.capture());
            ReviewSubmittedEvent published = eventCaptor.getValue();
            assertThat(published.getOrderId()).isEqualTo(1001L);
            assertThat(published.getOverallRating()).isEqualTo(5);
            assertThat(published.getServiceRating()).isEqualTo(4);
            assertThat(published.getItems()).hasSize(2);
            assertThat(published.getItems().get(0).getTags()).hasSize(2);
        }

        @Test
        @DisplayName("1.2 TableId is inferred from orderId when tableId is null")
        void testInferTableIdFromOrderId() {
            DishReviewItemDTO item = DishReviewItemDTO.builder()
                    .dishId(11L)
                    .rating(5)
                    .content("很好吃")
                    .build();

            CustomerReviewSubmitRequest request = CustomerReviewSubmitRequest.builder()
                    .orderId(1001L) // tableId is omitted
                    .sessionId("sess_m3_001")
                    .storeId(1L)
                    .openid("wx_bob_002")
                    .overallRating(5)
                    .serviceRating(5)
                    .reviews(List.of(item))
                    .build();

            CustomerReviewSubmitResponse response = reviewService.submitReviews(request);
            assertThat(response.getStatus()).isEqualTo("QUEUED");

            DishReview saved = reviewStore.values().iterator().next();
            assertThat(saved.getTableId()).isEqualTo(2L);
        }

        @Test
        @DisplayName("1.3 Empty reviews or non-existent dish raises BusinessException")
        void testValidationFailures() {
            CustomerReviewSubmitRequest reqEmpty = CustomerReviewSubmitRequest.builder()
                    .orderId(1001L)
                    .sessionId("sess_1")
                    .storeId(1L)
                    .reviews(List.of())
                    .build();

            assertThatThrownBy(() -> reviewService.submitReviews(reqEmpty))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("评价列表不能为空");

            DishReviewItemDTO itemInvalid = DishReviewItemDTO.builder()
                    .dishId(99999L)
                    .rating(5)
                    .content("好")
                    .build();

            CustomerReviewSubmitRequest reqInvalidDish = CustomerReviewSubmitRequest.builder()
                    .orderId(1001L)
                    .sessionId("sess_1")
                    .storeId(1L)
                    .reviews(List.of(itemInvalid))
                    .build();

            assertThatThrownBy(() -> reviewService.submitReviews(reqInvalidDish))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("评价的菜品不存在");
        }
    }

    @Nested
    @DisplayName("2. Review Detail Query (GET /api/customer/session/reviews)")
    class GetReviewDetailTests {

        @Test
        @DisplayName("2.1 Returns reviewed=true with full dish ratings, comments, and tags when reviews exist")
        void testGetReviewDetailExisting() {
            // Seed a submitted review
            DishReview r = DishReview.builder()
                    .id(101L)
                    .orderId(1001L)
                    .sessionId("sess_m3_001")
                    .storeId(1L)
                    .tableId(2L)
                    .openid("wx_alice_001")
                    .dishId(11L)
                    .rating(5)
                    .overallRating(5)
                    .serviceRating(4)
                    .content("肉质非常嫩！")
                    .createTime(LocalDateTime.of(2026, 9, 20, 2, 0, 0))
                    .build();
            reviewStore.put(101L, r);

            DishReviewTag tag = DishReviewTag.builder()
                    .id(1L)
                    .reviewId(101L)
                    .dishId(11L)
                    .tagName("鲜嫩多汁")
                    .category("TEXTURE")
                    .polarity(1)
                    .confidence(BigDecimal.ONE)
                    .build();
            reviewTagStore.add(tag);

            CustomerOrderReviewDetailDTO detail = reviewService.getOrderReviewDetail(1001L, "sess_m3_001", "wx_alice_001");

            assertThat(detail).isNotNull();
            assertThat(detail.getReviewed()).isTrue();
            assertThat(detail.getHasReviewed()).isTrue();
            assertThat(detail.getOrderId()).isEqualTo(1001L);
            assertThat(detail.getOverallRating()).isEqualTo(5);
            assertThat(detail.getServiceRating()).isEqualTo(4);
            assertThat(detail.getTableNumber()).isEqualTo("A02");
            assertThat(detail.getDishReviews()).hasSize(1);

            CustomerOrderReviewDetailDTO.CustomerDishReviewDetailItemDTO item = detail.getDishReviews().get(0);
            assertThat(item.getDishName()).isEqualTo("招牌红烧肉");
            assertThat(item.getRating()).isEqualTo(5);
            assertThat(item.getContent()).isEqualTo("肉质非常嫩！");
            assertThat(item.getTags()).hasSize(1);
            assertThat(item.getTags().get(0).getTagName()).isEqualTo("鲜嫩多汁");
        }

        @Test
        @DisplayName("2.2 Returns reviewed=false with empty dish reviews when order has not been reviewed")
        void testGetReviewDetailUnreviewed() {
            CustomerOrderReviewDetailDTO detail = reviewService.getOrderReviewDetail(9999L, "sess_unknown", "wx_user");

            assertThat(detail).isNotNull();
            assertThat(detail.getReviewed()).isFalse();
            assertThat(detail.getHasReviewed()).isFalse();
            assertThat(detail.getDishReviews()).isEmpty();
        }

        @Test
        @DisplayName("2.3 Throws BusinessException when neither orderId nor sessionId is provided")
        void testGetReviewDetailMissingIdentifiers() {
            assertThatThrownBy(() -> reviewService.getOrderReviewDetail(null, null, "wx_user"))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("必须提供至少一个");
        }
    }
}
