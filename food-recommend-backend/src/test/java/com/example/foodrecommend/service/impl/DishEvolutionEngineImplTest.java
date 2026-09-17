package com.example.foodrecommend.service.impl;

import com.example.foodrecommend.dto.DishAnomalyVO;
import com.example.foodrecommend.dto.DishEvolutionVO;
import com.example.foodrecommend.engine.AgentA1ReviewFilter;
import com.example.foodrecommend.engine.AgentA2TagNormalizer;
import com.example.foodrecommend.engine.AgentA3DynamicEvolution;
import com.example.foodrecommend.engine.AgentA4MerchantAdvisory;
import com.example.foodrecommend.entity.*;
import com.example.foodrecommend.event.ReviewSubmittedEvent;
import com.example.foodrecommend.mapper.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class DishEvolutionEngineImplTest {

    private AgentA1ReviewFilter agentA1;
    private AgentA2TagNormalizer agentA2;
    private AgentA3DynamicEvolution agentA3;
    private AgentA4MerchantAdvisory agentA4;

    private DishMapper dishMapper;
    private DishReviewMapper dishReviewMapper;
    private DishReviewTagMapper dishReviewTagMapper;
    private DishTagEvolutionMapper dishTagEvolutionMapper;
    private DishAnomalyLogMapper dishAnomalyLogMapper;

    private DishEvolutionEngineImpl engine;

    @BeforeEach
    void setUp() {
        agentA1 = mock(AgentA1ReviewFilter.class);
        agentA2 = mock(AgentA2TagNormalizer.class);
        agentA3 = mock(AgentA3DynamicEvolution.class);
        agentA4 = mock(AgentA4MerchantAdvisory.class);

        dishMapper = mock(DishMapper.class);
        dishReviewMapper = mock(DishReviewMapper.class);
        dishReviewTagMapper = mock(DishReviewTagMapper.class);
        dishTagEvolutionMapper = mock(DishTagEvolutionMapper.class);
        dishAnomalyLogMapper = mock(DishAnomalyLogMapper.class);

        engine = new DishEvolutionEngineImpl(
                agentA1, agentA2, agentA3, agentA4,
                dishMapper, dishReviewMapper, dishReviewTagMapper,
                dishTagEvolutionMapper, dishAnomalyLogMapper
        );
    }

    @Test
    @DisplayName("ENGINE-1: processReviewBatch 正常流转 A1->A2->A3->A4")
    void testProcessReviewBatchSuccess() {
        ReviewSubmittedEvent.ReviewItemEventPayload item = ReviewSubmittedEvent.ReviewItemEventPayload.builder()
                .reviewId(101L)
                .dishId(11L)
                .rating(5)
                .content("排骨非常鲜嫩多汁，外酥里嫩！")
                .build();

        ReviewSubmittedEvent event = ReviewSubmittedEvent.builder()
                .batchId("batch_1")
                .sessionId("sess_1")
                .storeId(1L)
                .tableId(2L)
                .submittedAt(LocalDateTime.now())
                .items(List.of(item))
                .build();

        DishReview review = new DishReview();
        review.setId(101L);
        review.setDishId(11L);
        review.setContent(item.getContent());
        when(dishReviewMapper.selectById(101L)).thenReturn(review);

        // A1 降噪结果
        AgentA1ReviewFilter.FilterResult filterResult = AgentA1ReviewFilter.FilterResult.builder()
                .isSpam(false)
                .feedbackType("CULINARY")
                .cleanedCulinaryText("排骨非常鲜嫩多汁，外酥里嫩！")
                .hasCulinaryFeedback(true)
                .build();
        when(agentA1.filter(any())).thenReturn(filterResult);

        // A2 归一化结果
        AgentA2TagNormalizer.NormalizedTag tag = AgentA2TagNormalizer.NormalizedTag.builder()
                .tagId(10L)
                .tagName("鲜嫩多汁")
                .category("TEXTURE")
                .polarity(1)
                .confidence(0.95)
                .snippet("鲜嫩多汁")
                .build();
        when(agentA2.normalize(eq(11L), any(), eq(5))).thenReturn(List.of(tag));

        engine.processReviewBatch(event);

        // 验证 A1, A2, A3, A4 都被按序调用
        verify(agentA1, times(1)).filter(item.getContent());
        verify(agentA2, times(1)).normalize(eq(11L), eq("排骨非常鲜嫩多汁，外酥里嫩！"), eq(5));
        verify(dishReviewTagMapper, times(1)).insert(any(DishReviewTag.class));
        verify(agentA3, times(1)).evolveDish(11L);
        verify(agentA4, times(1)).checkAndAdvise(11L, 1L);
    }

    @Test
    @DisplayName("ENGINE-2: 垃圾评价被 A1 拦截，拒绝进入 A2/A3/A4 流水线")
    void testProcessReviewBatchSpamFiltered() {
        ReviewSubmittedEvent.ReviewItemEventPayload item = ReviewSubmittedEvent.ReviewItemEventPayload.builder()
                .reviewId(102L)
                .dishId(11L)
                .rating(1)
                .content("加微信 13800000000 领优惠券！")
                .build();

        ReviewSubmittedEvent event = ReviewSubmittedEvent.builder()
                .batchId("batch_2")
                .sessionId("sess_2")
                .storeId(1L)
                .items(List.of(item))
                .build();

        DishReview review = new DishReview();
        review.setId(102L);
        when(dishReviewMapper.selectById(102L)).thenReturn(review);

        AgentA1ReviewFilter.FilterResult filterResult = AgentA1ReviewFilter.FilterResult.builder()
                .isSpam(true)
                .filterReason("AD_SPAM_KEYWORD")
                .feedbackType("SPAM")
                .hasCulinaryFeedback(false)
                .build();
        when(agentA1.filter(any())).thenReturn(filterResult);

        engine.processReviewBatch(event);

        // 验证 A2, A3, A4 没有被调用
        verify(agentA2, never()).normalize(any(), any(), any());
        verify(dishReviewTagMapper, never()).insert(any());
        verify(agentA3, never()).evolveDish(any());
        verify(agentA4, never()).checkAndAdvise(any(), any());
    }

    @Test
    @DisplayName("ENGINE-3: getDishEvolution 冷启动状态判断（<3条评价为 ACCUMULATING）")
    void testGetDishEvolutionColdStart() {
        Long dishId = 15L;
        Dish dish = new Dish();
        dish.setId(dishId);
        dish.setName("青椒炒肉");
        dish.setCategory("热菜");

        when(dishMapper.selectById(dishId)).thenReturn(dish);
        DishReview r1 = new DishReview();
        r1.setRating(4);
        DishReview r2 = new DishReview();
        r2.setRating(5);
        when(dishReviewMapper.selectList(any())).thenReturn(List.of(r1, r2));

        DishEvolutionVO vo = engine.getDishEvolution(dishId);

        assertThat(vo).isNotNull();
        assertThat(vo.getStatus()).isEqualTo("ACCUMULATING");
        assertThat(vo.getAccumulating()).isTrue();
        assertThat(vo.getTotalReviews()).isEqualTo(2L);
    }

    @Test
    @DisplayName("ENGINE-4: getUnresolvedAnomalies 查询待处理告警")
    void testGetUnresolvedAnomalies() {
        DishAnomalyLog log1 = DishAnomalyLog.builder()
                .id(1L)
                .storeId(1L)
                .dishId(11L)
                .dishName("红烧排骨")
                .anomalyType("NEGATIVE_SURGE")
                .severity("HIGH")
                .metricName("negative_tag_ratio")
                .metricValue(BigDecimal.valueOf(57.1))
                .thresholdValue(BigDecimal.valueOf(40.0))
                .triggerReason("太咸激增")
                .chefRecommendation("减少生抽用量15%")
                .status("UNRESOLVED")
                .createTime(LocalDateTime.now())
                .build();

        when(dishAnomalyLogMapper.selectList(any())).thenReturn(List.of(log1));

        List<DishAnomalyVO> anomalies = engine.getUnresolvedAnomalies(1L);

        assertThat(anomalies).hasSize(1);
        assertThat(anomalies.get(0).getAnomalyType()).isEqualTo("NEGATIVE_SURGE");
        assertThat(anomalies.get(0).getDishName()).isEqualTo("红烧排骨");
    }
}
