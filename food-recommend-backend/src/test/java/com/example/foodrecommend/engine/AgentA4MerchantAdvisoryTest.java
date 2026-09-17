package com.example.foodrecommend.engine;

import com.example.foodrecommend.entity.Dish;
import com.example.foodrecommend.entity.DishAnomalyLog;
import com.example.foodrecommend.entity.DishReview;
import com.example.foodrecommend.entity.DishReviewTag;
import com.example.foodrecommend.mapper.DishAnomalyLogMapper;
import com.example.foodrecommend.mapper.DishMapper;
import com.example.foodrecommend.mapper.DishReviewMapper;
import com.example.foodrecommend.mapper.DishReviewTagMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AgentA4MerchantAdvisoryTest {

    private DishMapper dishMapper;
    private DishReviewMapper dishReviewMapper;
    private DishReviewTagMapper dishReviewTagMapper;
    private DishAnomalyLogMapper dishAnomalyLogMapper;
    private AgentA4MerchantAdvisory advisoryAgent;

    @BeforeEach
    void setUp() {
        dishMapper = mock(DishMapper.class);
        dishReviewMapper = mock(DishReviewMapper.class);
        dishReviewTagMapper = mock(DishReviewTagMapper.class);
        dishAnomalyLogMapper = mock(DishAnomalyLogMapper.class);

        advisoryAgent = new AgentA4MerchantAdvisory(
                dishMapper, dishReviewMapper, dishReviewTagMapper, dishAnomalyLogMapper
        );
    }

    @Test
    @DisplayName("A4-T1: 负向标签激增检测（7天内负向权重 > 40% 触发 NEGATIVE_SURGE 与主厨配方改进建议）")
    void testNegativeTagSurgeAdvisory() {
        Long dishId = 10L;
        Dish dish = new Dish();
        dish.setId(dishId);
        dish.setName("宫保鸡丁");

        when(dishMapper.selectById(dishId)).thenReturn(dish);

        DishReview r1 = new DishReview();
        r1.setId(301L);
        r1.setDishId(dishId);
        r1.setRating(2);
        r1.setAuditStatus("APPROVED");
        r1.setCreateTime(LocalDateTime.now().minusDays(1));

        DishReview r2 = new DishReview();
        r2.setId(302L);
        r2.setDishId(dishId);
        r2.setRating(2);
        r2.setAuditStatus("APPROVED");
        r2.setCreateTime(LocalDateTime.now().minusDays(2));

        when(dishReviewMapper.selectList(any())).thenReturn(List.of(r1, r2));

        DishReviewTag t1 = new DishReviewTag();
        t1.setReviewId(301L);
        t1.setTagName("偏咸");
        t1.setPolarity(-1);
        t1.setConfidence(BigDecimal.valueOf(0.95));

        DishReviewTag t2 = new DishReviewTag();
        t2.setReviewId(302L);
        t2.setTagName("偏咸");
        t2.setPolarity(-1);
        t2.setConfidence(BigDecimal.valueOf(0.95));

        when(dishReviewTagMapper.selectList(any())).thenReturn(List.of(t1, t2));

        AgentA4MerchantAdvisory.AdvisoryResult res = advisoryAgent.checkAndAdvise(dishId, 1L);

        assertTrue(res.isAnomalyDetected());
        ArgumentCaptor<DishAnomalyLog> captor = ArgumentCaptor.forClass(DishAnomalyLog.class);
        verify(dishAnomalyLogMapper, atLeastOnce()).insert(captor.capture());

        List<DishAnomalyLog> allLogs = captor.getAllValues();
        DishAnomalyLog logged = allLogs.stream()
                .filter(l -> "NEGATIVE_SURGE".equals(l.getAnomalyType()))
                .findFirst()
                .orElseThrow();
        assertEquals("NEGATIVE_SURGE", logged.getAnomalyType());
        assertTrue(logged.getChefRecommendation().contains("生抽与食盐用量建议调降 15%~20%"));
    }

    @Test
    @DisplayName("A4-T2: 评分骤降检测（近7天均分比历史基准下降 >= 0.8星触发 RATING_PLUNGE）")
    void testRatingPlungeAdvisory() {
        Long dishId = 11L;
        Dish dish = new Dish();
        dish.setId(dishId);
        dish.setName("红烧排骨");

        when(dishMapper.selectById(dishId)).thenReturn(dish);

        // 历史30天前：2条5星评价（均分5.0）
        DishReview h1 = new DishReview();
        h1.setId(401L);
        h1.setDishId(dishId);
        h1.setRating(5);
        h1.setAuditStatus("APPROVED");
        h1.setCreateTime(LocalDateTime.now().minusDays(30));

        DishReview h2 = new DishReview();
        h2.setId(402L);
        h2.setDishId(dishId);
        h2.setRating(5);
        h2.setAuditStatus("APPROVED");
        h2.setCreateTime(LocalDateTime.now().minusDays(25));

        // 近7天：2条3星评价（均分3.0，下跌 2.0星）
        DishReview r1 = new DishReview();
        r1.setId(403L);
        r1.setDishId(dishId);
        r1.setRating(3);
        r1.setAuditStatus("APPROVED");
        r1.setCreateTime(LocalDateTime.now().minusDays(1));

        DishReview r2 = new DishReview();
        r2.setId(404L);
        r2.setDishId(dishId);
        r2.setRating(3);
        r2.setAuditStatus("APPROVED");
        r2.setCreateTime(LocalDateTime.now().minusDays(2));

        when(dishReviewMapper.selectList(any())).thenReturn(List.of(h1, h2, r1, r2));

        AgentA4MerchantAdvisory.AdvisoryResult res = advisoryAgent.checkAndAdvise(dishId, 1L);

        assertTrue(res.isAnomalyDetected());
        ArgumentCaptor<DishAnomalyLog> captor = ArgumentCaptor.forClass(DishAnomalyLog.class);
        verify(dishAnomalyLogMapper, atLeastOnce()).insert(captor.capture());

        List<DishAnomalyLog> allLogs = captor.getAllValues();
        assertTrue(allLogs.stream().anyMatch(l -> l.getAnomalyType().equals("RATING_PLUNGE")));
    }
}
