package com.example.foodrecommend.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.foodrecommend.dto.DishAnomalyVO;
import com.example.foodrecommend.dto.DishEvolutionVO;
import com.example.foodrecommend.dto.DishTagVO;
import com.example.foodrecommend.engine.AgentA1ReviewFilter;
import com.example.foodrecommend.engine.AgentA2TagNormalizer;
import com.example.foodrecommend.engine.AgentA3DynamicEvolution;
import com.example.foodrecommend.engine.AgentA4MerchantAdvisory;
import com.example.foodrecommend.entity.*;
import com.example.foodrecommend.event.ReviewSubmittedEvent;
import com.example.foodrecommend.mapper.*;
import com.example.foodrecommend.service.DishEvolutionEngine;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class DishEvolutionEngineImpl implements DishEvolutionEngine {

    private final AgentA1ReviewFilter agentA1;
    private final AgentA2TagNormalizer agentA2;
    private final AgentA3DynamicEvolution agentA3;
    private final AgentA4MerchantAdvisory agentA4;

    private final DishMapper dishMapper;
    private final DishReviewMapper dishReviewMapper;
    private final DishReviewTagMapper dishReviewTagMapper;
    private final DishTagEvolutionMapper dishTagEvolutionMapper;
    private final DishAnomalyLogMapper dishAnomalyLogMapper;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void processReviewBatch(ReviewSubmittedEvent event) {
        if (event == null || event.getItems() == null || event.getItems().isEmpty()) {
            return;
        }

        Set<Long> affectedDishIds = new LinkedHashSet<>();

        for (ReviewSubmittedEvent.ReviewItemEventPayload item : event.getItems()) {
            Long reviewId = item.getReviewId();
            DishReview review = null;
            if (reviewId != null) {
                review = dishReviewMapper.selectById(reviewId);
            }

            if (review == null) {
                review = new DishReview();
                if (reviewId != null) {
                    review.setId(reviewId);
                }
                review.setSessionId(event.getSessionId());
                review.setStoreId(event.getStoreId());
                review.setTableId(event.getTableId());
                review.setOpenid(event.getOpenid());
                review.setDishId(item.getDishId());
                review.setRating(item.getRating());
                review.setContent(item.getContent());
                review.setCreateTime(event.getSubmittedAt() != null ? event.getSubmittedAt() : LocalDateTime.now());
                dishReviewMapper.insert(review);
            }

            // Step 1: Agent-A1 降噪过滤与语义剥离
            boolean hasExplicitTags = item.getTags() != null && !item.getTags().isEmpty();
            AgentA1ReviewFilter.FilterResult filterResult = agentA1.filter(item.getContent());

            if (hasExplicitTags && filterResult.isSpam() && "CONTENT_TOO_SHORT".equals(filterResult.getFilterReason())) {
                review.setAuditStatus("APPROVED");
                review.setFeedbackType("CULINARY");
                review.setFilteredReason(null);
                review.setCleanedContent(item.getContent() != null ? item.getContent() : "");
            } else {
                review.setAuditStatus(filterResult.isSpam() ? "REJECTED" : "APPROVED");
                review.setFeedbackType(filterResult.getFeedbackType());
                review.setFilteredReason(filterResult.getFilterReason());
                review.setCleanedContent(filterResult.getCleanedCulinaryText());
            }
            review.setUpdateTime(LocalDateTime.now());
            dishReviewMapper.updateById(review);

            if ("REJECTED".equals(review.getAuditStatus()) || (!filterResult.isHasCulinaryFeedback() && !hasExplicitTags)) {
                log.info("[DishEvolutionEngine] Review id={} filtered: isSpam={}, reason={}",
                        review.getId(), filterResult.isSpam(), filterResult.getFilterReason());
                continue;
            }

            // Step 2: Agent-A2 语义标签规范化
            String textToNormalize = filterResult.getCleanedCulinaryText();
            if ((textToNormalize == null || textToNormalize.isBlank()) && item.getContent() != null) {
                textToNormalize = item.getContent();
            }
            List<AgentA2TagNormalizer.NormalizedTag> tags = agentA2.normalize(
                    item.getDishId(), textToNormalize, item.getRating());

            for (AgentA2TagNormalizer.NormalizedTag nt : tags) {
                DishReviewTag drt = new DishReviewTag();
                drt.setReviewId(review.getId());
                drt.setDishId(item.getDishId());
                drt.setTagId(nt.getTagId());
                drt.setTagName(nt.getTagName());
                drt.setCategory(nt.getCategory());
                drt.setPolarity(nt.getPolarity());
                drt.setConfidence(java.math.BigDecimal.valueOf(nt.getConfidence()));
                drt.setSnippet(nt.getSnippet());
                drt.setCreateTime(LocalDateTime.now());
                dishReviewTagMapper.insert(drt);
            }

            // 若事件载荷包含顾客显式勾选标签，补充写入未在文本中识别出的标签
            if (hasExplicitTags && review.getId() != null) {
                for (com.example.foodrecommend.dto.DishReviewTagDTO tagDTO : item.getTags()) {
                    if (tagDTO == null || tagDTO.getTagName() == null || tagDTO.getTagName().isBlank()) {
                        continue;
                    }
                    String tagName = tagDTO.getTagName().trim();
                    boolean alreadyExists = tags != null && tags.stream().anyMatch(t -> t.getTagName().equals(tagName));
                    if (!alreadyExists) {
                        DishReviewTag drt = new DishReviewTag();
                        drt.setReviewId(review.getId());
                        drt.setDishId(item.getDishId());
                        drt.setTagId(tagDTO.getTagId() != null ? tagDTO.getTagId() : 0L);
                        drt.setTagName(tagName);
                        drt.setCategory(tagDTO.getCategory() != null ? tagDTO.getCategory() : "FLAVOR");
                        drt.setPolarity(tagDTO.getPolarity() != null ? tagDTO.getPolarity() : 1);
                        drt.setConfidence(java.math.BigDecimal.valueOf(1.000));
                        drt.setSnippet("顾客评价勾选");
                        drt.setCreateTime(LocalDateTime.now());
                        dishReviewTagMapper.insert(drt);
                    }
                }
            }

            affectedDishIds.add(item.getDishId());
        }

        // Step 3 & 4: 对受影响的菜品依次执行 Agent-A3 动态演化与 Agent-A4 异常监测
        for (Long dishId : affectedDishIds) {
            try {
                agentA3.evolveDish(dishId);
                agentA4.checkAndAdvise(dishId, event.getStoreId());
            } catch (Exception e) {
                log.error("[DishEvolutionEngine] Error evolving dish id={}: {}", dishId, e.getMessage(), e);
            }
        }
    }

    @Override
    public DishEvolutionVO getDishEvolution(Long dishId) {
        Dish dish = dishMapper.selectById(dishId);
        if (dish == null) {
            return null;
        }

        List<DishReview> approvedReviews = dishReviewMapper.selectList(new LambdaQueryWrapper<DishReview>()
                .eq(DishReview::getDishId, dishId)
                .eq(DishReview::getAuditStatus, "APPROVED")
                .in(DishReview::getFeedbackType, List.of("CULINARY", "HYBRID")));

        long totalReviews = approvedReviews != null ? approvedReviews.size() : 0L;
        boolean isAccumulating = totalReviews < 3;
        String status = isAccumulating ? "ACCUMULATING" : "ACTIVE";
        String statusText = isAccumulating
                ? String.format("反馈积累中（当前 %d/3 条），暂未锁定动态风味画像", totalReviews)
                : "已建立动态风味画像";

        double avgRating = 5.0;
        if (approvedReviews != null && !approvedReviews.isEmpty()) {
            avgRating = approvedReviews.stream()
                    .mapToInt(r -> r.getRating() != null ? r.getRating() : 5)
                    .average()
                    .orElse(5.0);
            avgRating = Math.round(avgRating * 10.0) / 10.0;
        }

        List<DishTagEvolution> evoList = dishTagEvolutionMapper.selectList(new LambdaQueryWrapper<DishTagEvolution>()
                .eq(DishTagEvolution::getDishId, dishId)
                .orderByDesc(DishTagEvolution::getDecayedWeight));

        List<DishTagVO> tagVOs = new ArrayList<>();
        LocalDateTime lastCalculated = null;
        if (evoList != null) {
            for (DishTagEvolution evo : evoList) {
                if (lastCalculated == null && evo.getUpdateTime() != null) {
                    lastCalculated = evo.getUpdateTime();
                }
                tagVOs.add(DishTagVO.builder()
                        .tagId(evo.getTagId())
                        .tagName(evo.getTagName())
                        .category(evo.getCategory())
                        .polarity(evo.getPolarity())
                        .rawCount(evo.getRawCount())
                        .recent7dCount(evo.getRecent7dCount())
                        .decayedWeight(evo.getDecayedWeight() != null ? evo.getDecayedWeight().doubleValue() : 0.0)
                        .build());
            }
        }

        long unresolvedCount = dishAnomalyLogMapper.selectCount(new LambdaQueryWrapper<DishAnomalyLog>()
                .eq(DishAnomalyLog::getDishId, dishId)
                .eq(DishAnomalyLog::getStatus, "UNRESOLVED"));

        return DishEvolutionVO.builder()
                .dishId(dish.getId())
                .dishName(dish.getName())
                .category(dish.getCategory())
                .status(status)
                .totalReviews(totalReviews)
                .accumulating(isAccumulating)
                .accumulatingStatusText(statusText)
                .averageRating(avgRating)
                .lastCalculatedAt(lastCalculated)
                .tags(tagVOs)
                .anomalyWarningCount((int) unresolvedCount)
                .build();
    }

    @Override
    public List<DishAnomalyVO> getUnresolvedAnomalies(Long storeId) {
        LambdaQueryWrapper<DishAnomalyLog> qw = new LambdaQueryWrapper<DishAnomalyLog>()
                .eq(DishAnomalyLog::getStatus, "UNRESOLVED")
                .orderByDesc(DishAnomalyLog::getCreateTime);

        if (storeId != null) {
            qw.eq(DishAnomalyLog::getStoreId, storeId);
        }

        List<DishAnomalyLog> logs = dishAnomalyLogMapper.selectList(qw);
        List<DishAnomalyVO> result = new ArrayList<>();
        if (logs != null) {
            for (DishAnomalyLog al : logs) {
                result.add(DishAnomalyVO.builder()
                        .id(al.getId())
                        .storeId(al.getStoreId())
                        .dishId(al.getDishId())
                        .dishName(al.getDishName())
                        .anomalyType(al.getAnomalyType())
                        .severity(al.getSeverity())
                        .metricName(al.getMetricName())
                        .metricValue(al.getMetricValue() != null ? al.getMetricValue().doubleValue() : 0.0)
                        .thresholdValue(al.getThresholdValue() != null ? al.getThresholdValue().doubleValue() : 0.0)
                        .triggerReason(al.getTriggerReason())
                        .chefRecommendation(al.getChefRecommendation())
                        .status(al.getStatus())
                        .createTime(al.getCreateTime())
                        .resolveTime(al.getResolveTime())
                        .build());
            }
        }
        return result;
    }
}
