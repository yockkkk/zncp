package com.example.foodrecommend.controller;

import com.example.foodrecommend.common.BusinessException;
import com.example.foodrecommend.dto.DishVectorDTO;
import com.example.foodrecommend.entity.Dish;
import com.example.foodrecommend.mapper.RecommendationRecordMapper;
import com.example.foodrecommend.service.*;
import com.example.foodrecommend.service.impl.RecommendServiceImpl;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * Empirical challenger test suite for R4: Dish Vector Regeneration & MySQL vector_status synchronization.
 */
@ExtendWith(MockitoExtension.class)
public class R4DishVectorChallengeTest {

    @Mock private DishService dishService;
    @Mock private VectorSearchService vectorSearchService;
    @Mock private EmbeddingService embeddingService;
    @Mock private OssService ossService;
    @Mock private VisionModelService visionModelService;
    @Mock private AiRerankService aiRerankService;
    @Mock private RecommendationRecordMapper recordMapper;
    @Mock private ScenePerceptionService scenePerceptionService;
    @Mock private UserProfileService userProfileService;
    @Mock private DishMatchingService dishMatchingService;
    @Mock private RecommendationRankingService recommendationRankingService;
    @Mock private ScriptGenerationService scriptGenerationService;
    @Mock private VoiceUnderstandingService voiceUnderstandingService;

    @InjectMocks
    private RecommendServiceImpl recommendService;

    @Test
    @DisplayName("Challenge 1: Rebuild vector on non-existent dish ID throws BusinessException and does not update DB")
    void testRebuildDishVector_nonExistentDish_throwsException() {
        when(dishService.getById(99999L)).thenReturn(null);

        assertThatThrownBy(() -> recommendService.rebuildDishVector(99999L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("菜品不存在");

        verify(vectorSearchService, never()).initCollection();
        verify(dishService, never()).updateById(any());
    }

    @Test
    @DisplayName("Challenge 2: Rebuild single vector when Qdrant unreachable throws exception and does NOT update vector_status")
    void testRebuildDishVector_qdrantUnreachable_doesNotUpdateStatus() {
        Dish dish = new Dish();
        dish.setId(10L);
        dish.setName("青椒肉丝");
        dish.setVectorStatus(0);

        when(dishService.getById(10L)).thenReturn(dish);
        doThrow(new BusinessException("Qdrant 初始化失败，请确认服务已启动: Connection refused"))
                .when(vectorSearchService).initCollection();

        assertThatThrownBy(() -> recommendService.rebuildDishVector(10L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("Qdrant 初始化失败");

        // Verify MySQL update was NEVER invoked, dish vectorStatus remains 0
        verify(dishService, never()).updateById(any());
        assertThat(dish.getVectorStatus()).isEqualTo(0);
    }

    @Test
    @DisplayName("Challenge 3: Rebuild single vector when Embedding API fails throws exception and does NOT update vector_status")
    void testRebuildDishVector_embeddingFails_doesNotUpdateStatus() {
        Dish dish = new Dish();
        dish.setId(11L);
        dish.setName("宫保鸡丁");
        dish.setVectorStatus(0);

        when(dishService.getById(11L)).thenReturn(dish);
        when(dishService.buildDishEmbeddingText(dish)).thenReturn("宫保鸡丁 text");
        when(embeddingService.getEmbedding("宫保鸡丁 text"))
                .thenThrow(new BusinessException("DashScope API 500"));

        assertThatThrownBy(() -> recommendService.rebuildDishVector(11L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("DashScope API 500");

        verify(dishService, never()).updateById(any());
        assertThat(dish.getVectorStatus()).isEqualTo(0);
    }

    @Test
    @DisplayName("Challenge 4: Single rebuild SUCCESS accurately sets vector_status=1 and persists to MySQL")
    void testRebuildDishVector_success_updatesVectorStatusToOne() {
        Dish dish = new Dish();
        dish.setId(12L);
        dish.setName("水煮牛肉");
        dish.setPrice(BigDecimal.valueOf(58.0));
        dish.setVectorStatus(0);

        when(dishService.getById(12L)).thenReturn(dish);
        when(dishService.buildDishEmbeddingText(dish)).thenReturn("水煮牛肉 text");
        when(embeddingService.getEmbedding("水煮牛肉 text")).thenReturn(List.of(0.1f, 0.2f, 0.3f));

        recommendService.rebuildDishVector(12L);

        verify(vectorSearchService).initCollection();
        verify(vectorSearchService).upsertDishVector(eq(12L), anyList(), any(DishVectorDTO.class));
        verify(dishService).updateById(dish);
        assertThat(dish.getVectorStatus()).isEqualTo(1);
    }

    @Test
    @DisplayName("Challenge 5: Batch rebuild with partial failures only updates vector_status for successful dishes")
    void testBatchRebuildVectors_partialFailures_updatesOnlySuccessfulDishes() {
        Dish dishA = new Dish();
        dishA.setId(1L);
        dishA.setName("成功菜品A");
        dishA.setVectorStatus(0);

        Dish dishB = new Dish();
        dishB.setId(2L);
        dishB.setName("失败菜品B");
        dishB.setVectorStatus(0);

        Dish dishC = new Dish();
        dishC.setId(3L);
        dishC.setName("成功菜品C");
        dishC.setVectorStatus(0);

        when(dishService.listAll()).thenReturn(List.of(dishA, dishB, dishC));
        when(dishService.buildDishEmbeddingText(dishA)).thenReturn("textA");
        when(dishService.buildDishEmbeddingText(dishB)).thenReturn("textB");
        when(dishService.buildDishEmbeddingText(dishC)).thenReturn("textC");

        when(embeddingService.getEmbedding("textA")).thenReturn(List.of(0.1f));
        // Dish B fails embedding
        when(embeddingService.getEmbedding("textB")).thenThrow(new RuntimeException("Embedding timeout for Dish B"));
        when(embeddingService.getEmbedding("textC")).thenReturn(List.of(0.3f));

        recommendService.batchRebuildVectors();

        // Captor to inspect which dishes were updated in MySQL
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Dish>> captor = ArgumentCaptor.forClass(List.class);
        verify(dishService).updateBatchById(captor.capture());

        List<Dish> updatedList = captor.getValue();
        assertThat(updatedList).hasSize(2);
        assertThat(updatedList).extracting(Dish::getId).containsExactlyInAnyOrder(1L, 3L);
        assertThat(updatedList).extracting(Dish::getVectorStatus).containsOnly(1);

        // Dish B was NEVER marked as 1
        assertThat(dishB.getVectorStatus()).isEqualTo(0);
    }

    @Test
    @DisplayName("Challenge 6: Batch rebuild when Qdrant is unreachable throws BusinessException and updates NO dishes")
    void testBatchRebuildVectors_qdrantUnreachable_updatesZeroDishes() {
        doThrow(new BusinessException("Qdrant 初始化失败，请确认服务已启动: Connection refused"))
                .when(vectorSearchService).initCollection();

        assertThatThrownBy(() -> recommendService.batchRebuildVectors())
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("Qdrant 初始化失败");

        verify(dishService, never()).listAll();
        verify(dishService, never()).updateBatchById(anyList());
    }
}
