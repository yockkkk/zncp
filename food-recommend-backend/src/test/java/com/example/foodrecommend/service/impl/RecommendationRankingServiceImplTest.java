package com.example.foodrecommend.service.impl;

import com.example.foodrecommend.dto.RecommendDishDTO;
import com.example.foodrecommend.dto.RerankResultDTO;
import com.example.foodrecommend.dto.UserProfileDTO;
import com.example.foodrecommend.entity.Dish;
import com.example.foodrecommend.service.AiRerankService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class RecommendationRankingServiceImplTest {

    @Mock
    private AiRerankServiceImpl aiRerankService;

    @InjectMocks
    private RecommendationRankingServiceImpl rankingService;

    @Test
    void rank_whenAiRerankServiceThrowsException_invokesFallback() {
        UserProfileDTO profile = new UserProfileDTO();
        List<Dish> candidates = List.of(new Dish());
        candidates.get(0).setId(1L);
        candidates.get(0).setName("测试菜品");

        RerankResultDTO fallbackResult = new RerankResultDTO();
        fallbackResult.setSummary("为您优选了以下菜品");
        fallbackResult.setOpeningScript("您好，为您优选了以下招牌菜品，请您过目。");
        RecommendDishDTO dish = new RecommendDishDTO();
        dish.setDishId(1L);
        dish.setName("测试菜品");
        fallbackResult.setRecommendations(List.of(dish));

        when(aiRerankService.rerank(any(), any())).thenThrow(new RuntimeException("DeepSeek service down"));
        when(aiRerankService.buildRuleBasedFallback(candidates, profile)).thenReturn(fallbackResult);

        RerankResultDTO result = rankingService.rank(profile, candidates);

        assertThat(result).isNotNull();
        assertThat(result.getSummary()).isEqualTo("为您优选了以下菜品");
        assertThat(result.getRecommendations()).hasSize(1);
        verify(aiRerankService).buildRuleBasedFallback(candidates, profile);
    }

    @Test
    void rank_whenAiRerankServiceReturnsNull_invokesFallback() {
        UserProfileDTO profile = new UserProfileDTO();
        List<Dish> candidates = List.of(new Dish());

        RerankResultDTO fallbackResult = new RerankResultDTO();
        fallbackResult.setSummary("为您优选了以下菜品");
        fallbackResult.setRecommendations(List.of(new RecommendDishDTO()));

        when(aiRerankService.rerank(any(), any())).thenReturn(null);
        when(aiRerankService.buildRuleBasedFallback(candidates, profile)).thenReturn(fallbackResult);

        RerankResultDTO result = rankingService.rank(profile, candidates);

        assertThat(result).isNotNull();
        assertThat(result.getRecommendations()).hasSize(1);
        verify(aiRerankService).buildRuleBasedFallback(candidates, profile);
    }

    @Test
    void rank_whenAiRerankServiceReturnsEmptyRecommendations_invokesFallback() {
        UserProfileDTO profile = new UserProfileDTO();
        List<Dish> candidates = List.of(new Dish());

        RerankResultDTO emptyResult = new RerankResultDTO();
        emptyResult.setRecommendations(new ArrayList<>());

        RerankResultDTO fallbackResult = new RerankResultDTO();
        fallbackResult.setSummary("为您优选了以下菜品");
        fallbackResult.setRecommendations(List.of(new RecommendDishDTO()));

        when(aiRerankService.rerank(any(), any())).thenReturn(emptyResult);
        when(aiRerankService.buildRuleBasedFallback(candidates, profile)).thenReturn(fallbackResult);

        RerankResultDTO result = rankingService.rank(profile, candidates);

        assertThat(result).isNotNull();
        assertThat(result.getRecommendations()).hasSize(1);
        verify(aiRerankService).buildRuleBasedFallback(candidates, profile);
    }

    @Test
    void rank_happyPath_returnsResult() {
        UserProfileDTO profile = new UserProfileDTO();
        List<Dish> candidates = List.of(new Dish());

        RerankResultDTO successResult = new RerankResultDTO();
        successResult.setSummary("AI 成功推荐");
        successResult.setRecommendations(List.of(new RecommendDishDTO()));

        when(aiRerankService.rerank(any(), any())).thenReturn(successResult);

        RerankResultDTO result = rankingService.rank(profile, candidates);

        assertThat(result).isNotNull();
        assertThat(result.getSummary()).isEqualTo("AI 成功推荐");
        verify(aiRerankService, never()).buildRuleBasedFallback(any(), any());
    }
}
