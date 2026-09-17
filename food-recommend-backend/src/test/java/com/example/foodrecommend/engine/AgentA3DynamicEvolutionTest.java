package com.example.foodrecommend.engine;

import com.example.foodrecommend.entity.Dish;
import com.example.foodrecommend.entity.DishReview;
import com.example.foodrecommend.entity.DishReviewTag;
import com.example.foodrecommend.mapper.DishMapper;
import com.example.foodrecommend.mapper.DishReviewMapper;
import com.example.foodrecommend.mapper.DishReviewTagMapper;
import com.example.foodrecommend.mapper.DishTagEvolutionMapper;
import com.example.foodrecommend.service.DishService;
import com.example.foodrecommend.service.EmbeddingService;
import com.example.foodrecommend.service.VectorSearchService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AgentA3DynamicEvolutionTest {

    private DishMapper dishMapper;
    private DishReviewMapper dishReviewMapper;
    private DishReviewTagMapper dishReviewTagMapper;
    private DishTagEvolutionMapper dishTagEvolutionMapper;
    private DishService dishService;
    private EmbeddingService embeddingService;
    private VectorSearchService vectorSearchService;
    private AgentA3DynamicEvolution evolutionEngine;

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
    }

    @Test
    @DisplayName("A3-T1: 冷启动守卫验证（评价数 < 3 时保持 ACCUMULATING，不覆写基础标签与向量）")
    void testColdStartAccumulatingPolicy() {
        Long dishId = 1L;
        Dish dish = new Dish();
        dish.setId(dishId);
        dish.setName("鸡胸肉沙拉");
        dish.setTags("低脂,高蛋白");

        when(dishMapper.selectById(dishId)).thenReturn(dish);

        DishReview r1 = new DishReview();
        r1.setId(101L);
        r1.setDishId(dishId);
        r1.setAuditStatus("APPROVED");
        r1.setFeedbackType("CULINARY");
        r1.setCreateTime(LocalDateTime.now());

        DishReview r2 = new DishReview();
        r2.setId(102L);
        r2.setDishId(dishId);
        r2.setAuditStatus("APPROVED");
        r2.setFeedbackType("CULINARY");
        r2.setCreateTime(LocalDateTime.now().minusDays(1));

        when(dishReviewMapper.selectList(any())).thenReturn(List.of(r1, r2));

        AgentA3DynamicEvolution.EvolutionResult res = evolutionEngine.evolveDish(dishId);

        assertNotNull(res);
        assertEquals(2, res.getTotalReviews());
        assertTrue(res.isAccumulating());
        assertEquals("ACCUMULATING", res.getStatus());
        assertEquals("低脂,高蛋白", res.getUpdatedDishTags());
        assertFalse(res.isVectorSynced());

        // 验证未调用 Qdrant 写入与 Dish.tags 覆写
        verify(vectorSearchService, never()).upsertDishVector(any(), any(), any());
    }

    @Test
    @DisplayName("A3-T2: 达标演化验证（评价数 >= 3 时激活 ACTIVE，执行半衰期衰减与顶层标签融合）")
    void testActiveEvolutionWithDecay() {
        Long dishId = 2L;
        Dish dish = new Dish();
        dish.setId(dishId);
        dish.setName("水煮牛肉");
        dish.setTags("川菜,麻辣");

        when(dishMapper.selectById(dishId)).thenReturn(dish);

        // 构造3条评价：第1条今天(w=1.0)，第2条14天前(w=0.5)，第3条28天前(w=0.25)
        DishReview r1 = new DishReview();
        r1.setId(201L);
        r1.setDishId(dishId);
        r1.setAuditStatus("APPROVED");
        r1.setFeedbackType("CULINARY");
        r1.setCreateTime(LocalDateTime.now());

        DishReview r2 = new DishReview();
        r2.setId(202L);
        r2.setDishId(dishId);
        r2.setAuditStatus("APPROVED");
        r2.setFeedbackType("CULINARY");
        r2.setCreateTime(LocalDateTime.now().minusDays(14));

        DishReview r3 = new DishReview();
        r3.setId(203L);
        r3.setDishId(dishId);
        r3.setAuditStatus("APPROVED");
        r3.setFeedbackType("CULINARY");
        r3.setCreateTime(LocalDateTime.now().minusDays(28));

        when(dishReviewMapper.selectList(any())).thenReturn(List.of(r1, r2, r3));

        DishReviewTag t1 = new DishReviewTag();
        t1.setReviewId(201L);
        t1.setDishId(dishId);
        t1.setTagId(11L);
        t1.setTagName("肉质鲜嫩");
        t1.setCategory("TEXTURE");
        t1.setPolarity(1);
        t1.setConfidence(BigDecimal.valueOf(0.95));

        DishReviewTag t2 = new DishReviewTag();
        t2.setReviewId(202L);
        t2.setDishId(dishId);
        t2.setTagId(11L);
        t2.setTagName("肉质鲜嫩");
        t2.setCategory("TEXTURE");
        t2.setPolarity(1);
        t2.setConfidence(BigDecimal.valueOf(0.95));

        when(dishReviewTagMapper.selectList(any())).thenReturn(List.of(t1, t2));
        when(dishService.buildDishEmbeddingText(any())).thenReturn("菜品文本");
        when(embeddingService.getEmbedding(any())).thenReturn(List.of(0.1f, 0.2f, 0.3f));

        AgentA3DynamicEvolution.EvolutionResult res = evolutionEngine.evolveDish(dishId);

        assertNotNull(res);
        assertEquals(3, res.getTotalReviews());
        assertFalse(res.isAccumulating());
        assertEquals("ACTIVE", res.getStatus());
        assertTrue(res.getUpdatedDishTags().contains("肉质鲜嫩"));

        // 验证 Qdrant 写入已执行
        verify(vectorSearchService, times(1)).upsertDishVector(eq(dishId), any(), any());
    }
}
