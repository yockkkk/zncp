package com.example.foodrecommend.engine;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.foodrecommend.dto.DishVectorDTO;
import com.example.foodrecommend.entity.Dish;
import com.example.foodrecommend.entity.DishReview;
import com.example.foodrecommend.entity.DishReviewTag;
import com.example.foodrecommend.entity.DishTagEvolution;
import com.example.foodrecommend.mapper.DishMapper;
import com.example.foodrecommend.mapper.DishReviewMapper;
import com.example.foodrecommend.mapper.DishReviewTagMapper;
import com.example.foodrecommend.mapper.DishTagEvolutionMapper;
import com.example.foodrecommend.service.DishService;
import com.example.foodrecommend.service.EmbeddingService;
import com.example.foodrecommend.service.VectorSearchService;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;

/**
 * Agent-A3: 菜品动态标签演化智能体
 * 职责：
 * 1. 半衰期指数时间衰减算法：w_time(i) = (0.5)^(Δt / 14.0)
 * 2. 菜品各标签动态综合权重计算与聚合更新（dish_tag_evolution）
 * 3. 冷启动守卫（Cold-Start Guard）：评价数 < 3 保留 ACCUMULATING 状态，不修改基础标签与 Qdrant 向量
 * 4. 评价数 >= 3 时，提取顶层正向标签更新 MySQL dish.tags 并同步 Qdrant 向量数据库（dish_vector_collection）
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AgentA3DynamicEvolution {

    private static final double HALF_LIFE_DAYS = 14.0;
    private static final int COLD_START_MIN_REVIEWS = 3;
    private static final double MS_PER_DAY = 86_400_000.0;

    private final DishMapper dishMapper;
    private final DishReviewMapper dishReviewMapper;
    private final DishReviewTagMapper dishReviewTagMapper;
    private final DishTagEvolutionMapper dishTagEvolutionMapper;
    private final DishService dishService;
    private final EmbeddingService embeddingService;
    private final VectorSearchService vectorSearchService;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class EvolutionResult {
        private Long dishId;
        private String dishName;
        private int totalReviews;
        private boolean isAccumulating;
        private String status; // ACCUMULATING | ACTIVE
        private List<TagWeightSummary> tagSummaries;
        private String updatedDishTags;
        private boolean vectorSynced;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class TagWeightSummary {
        private Long tagId;
        private String tagName;
        private String category;
        private Integer polarity;
        private int rawCount;
        private int recent7dCount;
        private double positiveWeight;
        private double negativeWeight;
        private double decayedWeight;
    }

    /**
     * 对指定菜品执行动态标签全量时间衰减演化
     */
    @Transactional(rollbackFor = Exception.class)
    public EvolutionResult evolveDish(Long dishId) {
        Dish dish = dishMapper.selectById(dishId);
        if (dish == null) {
            log.warn("Dish {} does not exist, skipping evolution", dishId);
            return null;
        }

        // 1. 查询该菜品所有已审核通过且含菜品反馈的评价
        List<DishReview> reviews = dishReviewMapper.selectList(new LambdaQueryWrapper<DishReview>()
                .eq(DishReview::getDishId, dishId)
                .eq(DishReview::getAuditStatus, "APPROVED")
                .in(DishReview::getFeedbackType, List.of("CULINARY", "HYBRID")));

        int totalReviews = reviews != null ? reviews.size() : 0;
        boolean isAccumulating = totalReviews < COLD_START_MIN_REVIEWS;
        String status = isAccumulating ? "ACCUMULATING" : "ACTIVE";

        log.info("[Agent-A3] Dish id={}, name='{}', totalReviews={}, status={}",
                dishId, dish.getName(), totalReviews, status);

        if (totalReviews == 0) {
            return EvolutionResult.builder()
                    .dishId(dishId)
                    .dishName(dish.getName())
                    .totalReviews(0)
                    .isAccumulating(true)
                    .status("ACCUMULATING")
                    .tagSummaries(Collections.emptyList())
                    .updatedDishTags(dish.getTags())
                    .vectorSynced(false)
                    .build();
        }

        // 2. 收集评价对应的时间戳映射 (reviewId -> submissionEpochMs)
        long now = System.currentTimeMillis();
        Map<Long, Long> reviewTimeMap = new HashMap<>();
        for (DishReview rev : reviews) {
            long epochMs = rev.getCreateTime() != null
                    ? rev.getCreateTime().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                    : now;
            reviewTimeMap.put(rev.getId(), epochMs);
        }

        // 3. 查询所有抽取出来的标签记录
        List<Long> reviewIds = new ArrayList<>(reviewTimeMap.keySet());
        List<DishReviewTag> reviewTags = reviewIds.isEmpty() ? Collections.emptyList() :
                dishReviewTagMapper.selectList(new LambdaQueryWrapper<DishReviewTag>()
                        .in(DishReviewTag::getReviewId, reviewIds));

        // 4. 执行时间衰减聚合计算
        Map<Long, TagAccumulator> accumulatorMap = new LinkedHashMap<>();

        if (reviewTags != null) {
            Set<String> seenReviewTagPairs = new HashSet<>();
            for (DishReviewTag rt : reviewTags) {
                if (rt.getReviewId() == null || rt.getTagName() == null) continue;
                String pairKey = rt.getReviewId() + ":" + rt.getTagName().trim();
                if (!seenReviewTagPairs.add(pairKey)) {
                    continue; // 忽略同一评价下重复持久化的同名标签行
                }
                Long reviewId = rt.getReviewId();
                long reviewTime = reviewTimeMap.getOrDefault(reviewId, now);
                double deltaDays = Math.max(0.0, (now - reviewTime) / MS_PER_DAY);

                // 半衰期公式: w_time = 0.5 ^ (deltaDays / 14.0)
                double wTime = Math.pow(0.5, deltaDays / HALF_LIFE_DAYS);
                double conf = rt.getConfidence() != null ? rt.getConfidence().doubleValue() : 1.0;
                double termWeight = wTime * conf;

                TagAccumulator acc = accumulatorMap.computeIfAbsent(rt.getTagId(), k ->
                        new TagAccumulator(rt.getTagId(), rt.getTagName(), rt.getCategory(), rt.getPolarity()));

                acc.rawCount++;
                if (deltaDays <= 7.0) {
                    acc.recent7dCount++;
                }

                if (rt.getPolarity() != null && rt.getPolarity() == 1) {
                    acc.positiveCount++;
                    acc.positiveWeight += termWeight;
                } else {
                    acc.negativeCount++;
                    acc.negativeWeight += termWeight;
                }
                acc.totalConfidenceSum += conf;
                acc.lastReviewTime = Math.max(acc.lastReviewTime, reviewTime);
            }
        }

        // 5. 更新持久化 `dish_tag_evolution` 表
        List<TagWeightSummary> summaries = new ArrayList<>();
        for (TagAccumulator acc : accumulatorMap.values()) {
            double decayedWeight = acc.positiveWeight + acc.negativeWeight;
            if (decayedWeight < 1e-12) {
                decayedWeight = 0.0;
            }
            if (acc.positiveWeight < 1e-12) {
                acc.positiveWeight = 0.0;
            }
            if (acc.negativeWeight < 1e-12) {
                acc.negativeWeight = 0.0;
            }
            double avgConfidence = acc.rawCount > 0 ? acc.totalConfidenceSum / acc.rawCount : 1.0;

            DishTagEvolution evo = dishTagEvolutionMapper.selectOne(new LambdaQueryWrapper<DishTagEvolution>()
                    .eq(DishTagEvolution::getDishId, dishId)
                    .eq(DishTagEvolution::getTagId, acc.tagId));

            if (evo == null) {
                evo = new DishTagEvolution();
                evo.setDishId(dishId);
                evo.setTagId(acc.tagId);
                evo.setTagName(acc.tagName);
                evo.setCategory(acc.category);
                evo.setPolarity(acc.polarity);
                evo.setCreateTime(LocalDateTime.now());
            }

            evo.setRawCount(acc.rawCount);
            evo.setPositiveCount(acc.positiveCount);
            evo.setNegativeCount(acc.negativeCount);
            evo.setRecent7dCount(acc.recent7dCount);
            evo.setDecayedWeight(BigDecimal.valueOf(decayedWeight).setScale(4, RoundingMode.HALF_UP));
            evo.setConfidenceScore(BigDecimal.valueOf(avgConfidence).setScale(3, RoundingMode.HALF_UP));
            if (acc.lastReviewTime > 0) {
                evo.setLastReviewTime(LocalDateTime.ofInstant(Instant.ofEpochMilli(acc.lastReviewTime), ZoneId.systemDefault()));
            }
            evo.setUpdateTime(LocalDateTime.now());

            if (evo.getId() == null) {
                dishTagEvolutionMapper.insert(evo);
            } else {
                dishTagEvolutionMapper.updateById(evo);
            }

            summaries.add(TagWeightSummary.builder()
                    .tagId(acc.tagId)
                    .tagName(acc.tagName)
                    .category(acc.category)
                    .polarity(acc.polarity)
                    .rawCount(acc.rawCount)
                    .recent7dCount(acc.recent7dCount)
                    .positiveWeight(acc.positiveWeight)
                    .negativeWeight(acc.negativeWeight)
                    .decayedWeight(decayedWeight)
                    .build());
        }

        // 6. 冷启动判定与 MySQL / Qdrant 同步
        String updatedTags = dish.getTags();
        boolean vectorSynced = false;

        if (isAccumulating) {
            log.info("[Agent-A3] Dish id={} is in ACCUMULATING stage ({} reviews < {}). Base tags & Qdrant vector overwrite skipped.",
                    dishId, totalReviews, COLD_START_MIN_REVIEWS);
        } else {
            // 已越过冷启动门槛，筛选 Top 动态正向标签
            List<TagAccumulator> topPositiveTags = accumulatorMap.values().stream()
                    .filter(a -> a.polarity == 1 && a.positiveWeight >= 0.5)
                    .sorted((a, b) -> Double.compare(b.positiveWeight, a.positiveWeight))
                    .limit(4)
                    .toList();

            Set<String> newTagSet = new LinkedHashSet<>();
            if (dish.getTags() != null && !dish.getTags().isBlank()) {
                String[] existing = dish.getTags().split(",");
                for (String t : existing) {
                    if (!t.isBlank()) newTagSet.add(t.trim());
                }
            }
            for (TagAccumulator pt : topPositiveTags) {
                newTagSet.add(pt.tagName);
            }

            updatedTags = String.join(",", newTagSet);
            dish.setTags(updatedTags);
            dish.setUpdateTime(LocalDateTime.now());
            dishMapper.updateById(dish);

            // 触发 Qdrant 向量同步更新
            vectorSynced = syncToQdrantSafe(dish);
        }

        return EvolutionResult.builder()
                .dishId(dishId)
                .dishName(dish.getName())
                .totalReviews(totalReviews)
                .isAccumulating(isAccumulating)
                .status(status)
                .tagSummaries(summaries)
                .updatedDishTags(updatedTags)
                .vectorSynced(vectorSynced)
                .build();
    }

    private boolean syncToQdrantSafe(Dish dish) {
        try {
            if (vectorSearchService == null || dishService == null || embeddingService == null) {
                return false;
            }
            vectorSearchService.initCollection();
            String text = dishService.buildDishEmbeddingText(dish);
            List<Float> vector = embeddingService.getEmbedding(text);

            DishVectorDTO payload = new DishVectorDTO();
            payload.setDishId(dish.getId());
            payload.setName(dish.getName());
            payload.setCategory(dish.getCategory());
            payload.setPrice(dish.getPrice() != null ? dish.getPrice().doubleValue() : 0.0);
            payload.setCalories(dish.getCalories() != null ? dish.getCalories() : 0);
            payload.setProtein(dish.getProtein() != null ? dish.getProtein().doubleValue() : 0.0);
            payload.setTaste(dish.getTaste());
            payload.setTags(dish.getTags() != null ? Arrays.asList(dish.getTags().split(",")) : Collections.emptyList());
            payload.setGrossMargin(dish.getGrossMargin() != null ? dish.getGrossMargin().doubleValue() : 0.60);

            vectorSearchService.upsertDishVector(dish.getId(), vector, payload);
            dish.setVectorStatus(1);
            dishMapper.updateById(dish);
            log.info("[Agent-A3] Qdrant vector successfully refreshed for dish id={}", dish.getId());
            return true;
        } catch (Exception e) {
            log.warn("[Agent-A3] Qdrant sync skipped/failed for dish id={}: {}", dish.getId(), e.getMessage());
            dish.setVectorStatus(0);
            dishMapper.updateById(dish);
            return false;
        }
    }

    private static class TagAccumulator {
        Long tagId;
        String tagName;
        String category;
        int polarity;
        int rawCount = 0;
        int positiveCount = 0;
        int negativeCount = 0;
        int recent7dCount = 0;
        double positiveWeight = 0.0;
        double negativeWeight = 0.0;
        double totalConfidenceSum = 0.0;
        long lastReviewTime = 0L;

        TagAccumulator(Long tagId, String tagName, String category, int polarity) {
            this.tagId = tagId;
            this.tagName = tagName;
            this.category = category;
            this.polarity = polarity;
        }
    }
}
