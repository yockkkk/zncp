package com.example.foodrecommend.service.impl;

import com.example.foodrecommend.dto.RerankResultDTO;
import com.example.foodrecommend.dto.UserProfileDTO;
import com.example.foodrecommend.entity.Dish;
import com.example.foodrecommend.service.AiRerankService;
import com.example.foodrecommend.service.RecommendationRankingService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Agent 4 实现: 推荐排序
 * 委托给现有的 AiRerankService 进行 LLM 重排序
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RecommendationRankingServiceImpl implements RecommendationRankingService {

    private final AiRerankService aiRerankService;

    @Override
    public RerankResultDTO rank(UserProfileDTO profile, List<Dish> candidateDishes) {
        log.info("Agent4-推荐排序: 对 {} 条候选菜品进行 LLM 重排序", candidateDishes != null ? candidateDishes.size() : 0);
        RerankResultDTO result = null;
        try {
            result = aiRerankService.rerank(profile, candidateDishes);
        } catch (Exception e) {
            log.warn("Agent4-推荐排序: 调用 aiRerankService.rerank 异常: {}", e.getMessage(), e);
        }

        if (result == null || result.getRecommendations() == null || result.getRecommendations().isEmpty()) {
            log.warn("Agent4-推荐排序: 重排序返回空或无推荐菜品，触发规则兜底");
            if (aiRerankService instanceof AiRerankServiceImpl) {
                result = ((AiRerankServiceImpl) aiRerankService).buildRuleBasedFallback(candidateDishes, profile);
            }
            if (result == null) {
                result = new RerankResultDTO();
                result.setSummary("为您优选了以下菜品");
                result.setOpeningScript("您好，为您优选了以下招牌菜品，请您过目。");
                result.setRecommendations(new java.util.ArrayList<>());
                result.setDishScripts(new java.util.ArrayList<>());
            }
        }
        if (result.getRecommendations() == null) {
            result.setRecommendations(new java.util.ArrayList<>());
        }
        log.info("Agent4-推荐排序完成: 排序 {} 条", result.getRecommendations().size());
        return result;
    }
}
