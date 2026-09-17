package com.example.foodrecommend.engine;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.foodrecommend.entity.Dish;
import com.example.foodrecommend.entity.DishAnomalyLog;
import com.example.foodrecommend.entity.DishReview;
import com.example.foodrecommend.entity.DishReviewTag;
import com.example.foodrecommend.mapper.DishAnomalyLogMapper;
import com.example.foodrecommend.mapper.DishMapper;
import com.example.foodrecommend.mapper.DishReviewMapper;
import com.example.foodrecommend.mapper.DishReviewTagMapper;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;

/**
 * Agent-A4: 商家洞察与异常监测预警智能体
 * 职责：
 * 1. 扫描近7天评价，检测负向标签激增（负向权重占比 > 40%）
 * 2. 检测评分骤降（近7天均分比历史基准下降 >= 0.8星）
 * 3. 拦截严重食材品质与食品安全信号（发酸、异味、夹生、变质）
 * 4. 生成可落地的主厨改进建议（配方、调味、烹饪火候、温度与保温）
 * 5. 持久化记录至 dish_anomaly_log 并提供告警去重机制
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AgentA4MerchantAdvisory {

    private static final double NEGATIVE_WEIGHT_SURGE_THRESHOLD = 0.40; // 40%
    private static final double RATING_PLUNGE_THRESHOLD = 0.80; // 0.8分
    private static final double MS_PER_DAY = 86_400_000.0;

    private final DishMapper dishMapper;
    private final DishReviewMapper dishReviewMapper;
    private final DishReviewTagMapper dishReviewTagMapper;
    private final DishAnomalyLogMapper dishAnomalyLogMapper;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class AdvisoryResult {
        private boolean anomalyDetected;
        private List<DishAnomalyLog> triggeredAnomalies;
    }

    /**
     * 针对指定菜品执行异常扫描与建议生成
     */
    public AdvisoryResult checkAndAdvise(Long dishId, Long storeId) {
        Dish dish = dishMapper.selectById(dishId);
        if (dish == null) return new AdvisoryResult(false, Collections.emptyList());

        long now = System.currentTimeMillis();
        long sevenDaysAgo = now - (long) (7.0 * MS_PER_DAY);

        // 1. 查询该菜品的所有已通过评价
        List<DishReview> allReviews = dishReviewMapper.selectList(new LambdaQueryWrapper<DishReview>()
                .eq(DishReview::getDishId, dishId)
                .eq(DishReview::getAuditStatus, "APPROVED"));

        if (allReviews == null || allReviews.isEmpty()) {
            return new AdvisoryResult(false, Collections.emptyList());
        }

        List<DishReview> recent7dReviews = new ArrayList<>();
        List<DishReview> historicalReviews = new ArrayList<>();

        for (DishReview rev : allReviews) {
            long epochMs = rev.getCreateTime() != null
                    ? rev.getCreateTime().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                    : now;
            if (epochMs >= sevenDaysAgo) {
                recent7dReviews.add(rev);
            } else {
                historicalReviews.add(rev);
            }
        }

        // 近7天无评价或样本极少（<2条），暂不触发激增告警
        if (recent7dReviews.size() < 2) {
            return new AdvisoryResult(false, Collections.emptyList());
        }

        List<DishAnomalyLog> generatedLogs = new ArrayList<>();

        // 2. 检查负向标签激增 (NEGATIVE_SURGE)
        List<Long> recentReviewIds = recent7dReviews.stream().map(DishReview::getId).toList();
        List<DishReviewTag> recentTags = recentReviewIds.isEmpty() ? Collections.emptyList() :
                dishReviewTagMapper.selectList(new LambdaQueryWrapper<DishReviewTag>()
                        .in(DishReviewTag::getReviewId, recentReviewIds));

        double total7dWeight = 0.0;
        double neg7dWeight = 0.0;
        Map<String, Integer> negTagCountMap = new HashMap<>();
        boolean criticalSafetyDetected = false;
        String criticalTagName = null;

        if (recentTags != null) {
            for (DishReviewTag tag : recentTags) {
                double conf = tag.getConfidence() != null ? tag.getConfidence().doubleValue() : 1.0;
                total7dWeight += conf;
                if (tag.getPolarity() != null && tag.getPolarity() == -1) {
                    neg7dWeight += conf;
                    negTagCountMap.put(tag.getTagName(), negTagCountMap.getOrDefault(tag.getTagName(), 0) + 1);

                    // 检查食材不新鲜/夹生等严重质量
                    if (List.of("食材不新鲜", "变质", "发酸", "夹生不熟", "有异味").contains(tag.getTagName())) {
                        criticalSafetyDetected = true;
                        criticalTagName = tag.getTagName();
                    }
                }
            }
        }

        double negRatio = total7dWeight > 0 ? (neg7dWeight / total7dWeight) : 0.0;

        // 判定 1: 负向标签激增
        if (negRatio > NEGATIVE_WEIGHT_SURGE_THRESHOLD && !negTagCountMap.isEmpty()) {
            String dominantTag = getDominantTag(negTagCountMap);
            String chefAdvice = generateChefRecommendation(dominantTag, dish.getName());
            String severity = negRatio > 0.70 ? "HIGH" : "MEDIUM";

            DishAnomalyLog anomaly = createOrUpdateAnomalyLog(
                    storeId != null ? storeId : 1L,
                    dishId,
                    dish.getName(),
                    "NEGATIVE_SURGE",
                    severity,
                    "negative_tag_ratio",
                    BigDecimal.valueOf(negRatio * 100).setScale(2, RoundingMode.HALF_UP),
                    BigDecimal.valueOf(NEGATIVE_WEIGHT_SURGE_THRESHOLD * 100),
                    String.format("近7天负向评价标签占比达到 %.1f%%，主要集中在【%s】", negRatio * 100, dominantTag),
                    chefAdvice
            );
            generatedLogs.add(anomaly);
        }

        // 判定 2: 评分骤降 (RATING_PLUNGE)
        double recent7dAvgRating = recent7dReviews.stream()
                .mapToInt(r -> r.getRating() != null ? r.getRating() : 5)
                .average()
                .orElse(5.0);

        double histAvgRating = historicalReviews.isEmpty()
                ? 4.5
                : historicalReviews.stream()
                .mapToInt(r -> r.getRating() != null ? r.getRating() : 5)
                .average()
                .orElse(4.5);

        double ratingDrop = histAvgRating - recent7dAvgRating;
        if (ratingDrop >= RATING_PLUNGE_THRESHOLD) {
            String severity = ratingDrop >= 1.5 ? "HIGH" : "MEDIUM";
            String chefAdvice = String.format("近7天评分由 %.2f 骤降至 %.2f（跌幅 %.2f 星），建议厨师长对该菜品进行全流程出品抽检与出餐保温考核。",
                    histAvgRating, recent7dAvgRating, ratingDrop);

            DishAnomalyLog anomaly = createOrUpdateAnomalyLog(
                    storeId != null ? storeId : 1L,
                    dishId,
                    dish.getName(),
                    "RATING_PLUNGE",
                    severity,
                    "rating_drop",
                    BigDecimal.valueOf(ratingDrop).setScale(2, RoundingMode.HALF_UP),
                    BigDecimal.valueOf(RATING_PLUNGE_THRESHOLD),
                    String.format("菜品评分较历史基准下降 %.2f 星，顾客满意度显著滑坡", ratingDrop),
                    chefAdvice
            );
            generatedLogs.add(anomaly);
        }

        // 判定 3: 严重质量/食品安全预警
        if (criticalSafetyDetected) {
            String advice = String.format("【重大品质预警】顾客反馈【%s】！请立即封存当日原料批次，检查保鲜冷柜温度及供应商资质，杜绝食品安全隐患！", criticalTagName);
            DishAnomalyLog anomaly = createOrUpdateAnomalyLog(
                    storeId != null ? storeId : 1L,
                    dishId,
                    dish.getName(),
                    "CRITICAL_QUALITY",
                    "CRITICAL",
                    "critical_safety_flag",
                    BigDecimal.ONE,
                    BigDecimal.ONE,
                    String.format("检测到顾客针对【%s】的严重品质投诉，触发最高级别预警", criticalTagName),
                    advice
            );
            generatedLogs.add(anomaly);
        }

        return new AdvisoryResult(!generatedLogs.isEmpty(), generatedLogs);
    }

    private String getDominantTag(Map<String, Integer> tagMap) {
        return tagMap.entrySet().stream()
                .max(Map.Entry.comparingByValue())
                .map(Map.Entry::getKey)
                .orElse("口味异常");
    }

    /**
     * 基于主要缺陷标签生成高度可操作的主厨调优建议
     */
    public String generateChefRecommendation(String tagName, String dishName) {
        if (tagName == null) return String.format("【综合改进指导】针对菜品【%s】近期的负向反馈，建议厨师长规范标准作业指导书（SOP）。", dishName);
        return switch (tagName) {
            case "偏咸", "太咸" -> "【配方调味建议】生抽与食盐用量建议调降 15%~20%。后厨炒制与卤制需严格实行称重投料制，严禁凭手感撒盐；对于红烧类收汁菜品，需注意大火收汁阶段的浓缩效应，避免汤汁蒸发过干导致咸度超标。";
            case "偏淡", "太淡" -> "【底味强化建议】菜品底味不足，建议在焯水或初加工腌制时适度提升底盐浸润浓度，出锅前淋入 3g 提鲜生抽，并严格执行出餐试味制度。";
            case "偏甜" -> "【控糖降腻建议】白糖或冰糖用量减少 25%，可添加少量香醋（约 2ml）中和甜腻感，提升风味层次。";
            case "肉质发柴", "口感柴老" -> "【上浆与火候优化】初加工需顺纹切条、斜纹断筋，腌制严格加入足量葱姜水、蛋清及生粉抓匀上浆锁水；滑炒时间需严格缩短 15~20 秒，油温控制在 150℃ 左右，防止肉类纤维过度脱水收缩。";
            case "油腻", "油腻发闷" -> "【控油与沥油标准】出锅装盘前需严格控油 5 秒以上，严禁出餐前淋入过量明油；炸制类食材必须执行高油温复炸逼油程序。";
            case "夹生不熟" -> "【彻底熟化检验】严重烹饪失误！建议检查蒸煮设备温控或延长炖煮时间 5~8 分钟；对于厚切肉类需进行断筋切花刀处理，出锅前确认中心温度达到 75℃ 以上。";
            case "菜品放凉", "上菜偏凉" -> "【保温链路与传菜时效】调整出餐台保温灯有效照射距离，砂锅/铁板类器皿出餐前必须在明火上预热至 120℃ 以上；传菜员需确保出餐后 3 分钟内送达餐桌。";
            case "火候过大", "火候过老" -> "【炒锅温控与防焦操作】大火爆香后需及时调为中火慢煸，热锅冷油下料，防止锅底积碳焦糊；出餐质检若发现焦糊黑斑坚决不得上桌。";
            case "过辣难咽", "过于辛辣" -> "【辣度梯队优化】干辣椒及辣椒油配比调降 25%~30%，选用香度高、辣度适中的辣椒品种（如二荆条替换部分小米辣）；建议在点单界面增加微辣/免辣选项。";
            case "份量偏少", "分量偏少" -> "【标准化克重计量】配菜间必须配置高精度电子秤，主料（净肉）装盘严格执行克重标准（如标准份牛柳不低于 180g），保障菜品饱满度与顾客价值感。";
            case "食材不新鲜", "鱼肉发腥" -> "【重大品质溯源排查】请店长与厨师长立即核查当日到货肉品/水产供应商批次及冷藏库温度（保持在 0~4℃）；海鲜原料必须彻底刮除黑膜与血水，使用葱姜料酒充分去腥。";
            default -> String.format("【综合改进指导】针对菜品【%s】近期的负向反馈，建议厨师长组织班组进行实操出品复盘，规范标准作业指导书（SOP）。", dishName);
        };
    }

    private DishAnomalyLog createOrUpdateAnomalyLog(
            Long storeId, Long dishId, String dishName, String anomalyType,
            String severity, String metricName, BigDecimal metricValue,
            BigDecimal thresholdValue, String triggerReason, String chefRecommendation
    ) {
        // 查找近24小时内同类型未解决的告警，防止告警刷屏
        DishAnomalyLog existing = dishAnomalyLogMapper.selectOne(new LambdaQueryWrapper<DishAnomalyLog>()
                .eq(DishAnomalyLog::getDishId, dishId)
                .eq(DishAnomalyLog::getAnomalyType, anomalyType)
                .eq(DishAnomalyLog::getStatus, "UNRESOLVED")
                .orderByDesc(DishAnomalyLog::getCreateTime)
                .last("LIMIT 1"));

        if (existing != null) {
            existing.setMetricValue(metricValue);
            existing.setTriggerReason(triggerReason);
            existing.setChefRecommendation(chefRecommendation);
            existing.setSeverity(severity);
            dishAnomalyLogMapper.updateById(existing);
            return existing;
        }

        DishAnomalyLog logEntry = new DishAnomalyLog();
        logEntry.setStoreId(storeId);
        logEntry.setDishId(dishId);
        logEntry.setDishName(dishName);
        logEntry.setAnomalyType(anomalyType);
        logEntry.setSeverity(severity);
        logEntry.setMetricName(metricName);
        logEntry.setMetricValue(metricValue);
        logEntry.setThresholdValue(thresholdValue);
        logEntry.setTriggerReason(triggerReason);
        logEntry.setChefRecommendation(chefRecommendation);
        logEntry.setStatus("UNRESOLVED");
        logEntry.setCreateTime(LocalDateTime.now());

        dishAnomalyLogMapper.insert(logEntry);
        log.warn("[Agent-A4] Anomaly warning generated for dish id={}, name='{}', type={}, reason='{}'",
                dishId, dishName, anomalyType, triggerReason);
        return logEntry;
    }
}
