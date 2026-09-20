package com.example.foodrecommend.mapper;

import com.example.foodrecommend.entity.CustomerGlobalProfile;
import com.example.foodrecommend.model.bi.*;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 餐饮经营多智能体核心数据分析与 SQL 聚合 Mapper
 * 严格支持 MySQL 8 与 H2 内存库（MySQL 兼容模式）双向兼容
 * 遵循 R1, R2, R6, R7, R8 指标语义真实性与血缘可追溯红线
 */
@Mapper
public interface DataAnalyticsMapper {

    // =========================================================================
    // 1. 底层 SQL 聚合方法
    // =========================================================================

    /**
     * 查询指定食材/关键词关联的单品菜品出餐明细列表
     */
    @Select("<script>" +
            "SELECT " +
            "    d.id AS dishId, " +
            "    d.name AS dishName, " +
            "    COALESCE(SUM(fb.quantity), 0) AS servings, " +
            "    d.price AS price, " +
            "    COALESCE(SUM(fb.quantity * d.price), 0.00) AS totalAmount, " +
            "    d.category AS category " +
            "FROM recommendation_feedback fb " +
            "JOIN dish d ON fb.adopted_dish_id = d.id " +
            "LEFT JOIN recommendation_record rr ON fb.record_id = rr.id " +
            "WHERE (fb.status IS NULL OR fb.status != 'CANCELLED') " +
            "  AND ( " +
            "      (#{tag} IS NOT NULL AND #{tag} != '' AND (CONCAT(',', COALESCE(d.ingredients, ''), ',') LIKE CONCAT('%,', #{tag}, ',%') OR d.ingredients LIKE CONCAT('%', #{tag}, '%'))) " +
            "      OR " +
            "      (#{keyword} IS NOT NULL AND #{keyword} != '' AND d.name LIKE CONCAT('%', #{keyword}, '%')) " +
            "  ) " +
            "  <if test='start != null'> AND fb.create_time &gt;= #{start} </if> " +
            "  <if test='end != null'> AND fb.create_time &lt;= #{end} </if> " +
            "GROUP BY d.id, d.name, d.price, d.category " +
            "ORDER BY servings DESC" +
            "</script>")
    List<DishConsumptionDetailVO> queryDishConsumptionDetails(
            @Param("tag") String tag,
            @Param("keyword") String keyword,
            @Param("start") LocalDateTime start,
            @Param("end") LocalDateTime end);

    /**
     * 查询点过含指定食材菜品的独立就餐会话涉及的真实就餐人次（去重会话 party_size 求和）
     */
    @Select("<script>" +
            "SELECT COALESCE(SUM(COALESCE(ds.party_size, 1)), 0) " +
            "FROM dining_session ds " +
            "WHERE ds.id IN ( " +
            "    SELECT DISTINCT rr.session_id " +
            "    FROM recommendation_feedback fb " +
            "    JOIN dish d ON fb.adopted_dish_id = d.id " +
            "    JOIN recommendation_record rr ON fb.record_id = rr.id " +
            "    WHERE (fb.status IS NULL OR fb.status != 'CANCELLED') " +
            "      AND ( " +
            "          (#{tag} IS NOT NULL AND #{tag} != '' AND (CONCAT(',', COALESCE(d.ingredients, ''), ',') LIKE CONCAT('%,', #{tag}, ',%') OR d.ingredients LIKE CONCAT('%', #{tag}, '%'))) " +
            "          OR " +
            "          (#{keyword} IS NOT NULL AND #{keyword} != '' AND d.name LIKE CONCAT('%', #{keyword}, '%')) " +
            "      ) " +
            "      <if test='start != null'> AND fb.create_time &gt;= #{start} </if> " +
            "      <if test='end != null'> AND fb.create_time &lt;= #{end} </if> " +
            ")" +
            "</script>")
    Long queryIngredientEstimatedDiners(
            @Param("tag") String tag,
            @Param("keyword") String keyword,
            @Param("start") LocalDateTime start,
            @Param("end") LocalDateTime end);

    /**
     * 查询点单行数与关联就餐批次/桌数
     */
    @Select("<script>" +
            "SELECT " +
            "    COUNT(DISTINCT fb.id) AS orderLineCount, " +
            "    COUNT(DISTINCT rr.session_id) AS sessionCount " +
            "FROM recommendation_feedback fb " +
            "JOIN dish d ON fb.adopted_dish_id = d.id " +
            "LEFT JOIN recommendation_record rr ON fb.record_id = rr.id " +
            "WHERE (fb.status IS NULL OR fb.status != 'CANCELLED') " +
            "  AND ( " +
            "      (#{tag} IS NOT NULL AND #{tag} != '' AND (CONCAT(',', COALESCE(d.ingredients, ''), ',') LIKE CONCAT('%,', #{tag}, ',%') OR d.ingredients LIKE CONCAT('%', #{tag}, '%'))) " +
            "      OR " +
            "      (#{keyword} IS NOT NULL AND #{keyword} != '' AND d.name LIKE CONCAT('%', #{keyword}, '%')) " +
            "  ) " +
            "  <if test='start != null'> AND fb.create_time &gt;= #{start} </if> " +
            "  <if test='end != null'> AND fb.create_time &lt;= #{end} </if>" +
            "</script>")
    Map<String, Object> queryIngredientOrderAndSessionCount(
            @Param("tag") String tag,
            @Param("keyword") String keyword,
            @Param("start") LocalDateTime start,
            @Param("end") LocalDateTime end);

    /**
     * 按日分组统计每日就餐人数与就餐批次（MySQL / H2 双向兼容）
     */
    @Select("<script>" +
            "SELECT " +
            "    CAST(DATE(create_time) AS CHAR(10)) AS diningDate, " +
            "    SUM(COALESCE(party_size, 1)) AS totalHeadcount, " +
            "    COUNT(id) AS sessionCount, " +
            "    ROUND(SUM(COALESCE(party_size, 1)) * 1.0 / COUNT(id), 1) AS averagePartySize " +
            "FROM dining_session " +
            "WHERE (status IS NULL OR status != 'CANCELLED') " +
            "  <if test='start != null'> AND create_time &gt;= #{start} </if> " +
            "  <if test='end != null'> AND create_time &lt;= #{end} </if> " +
            "GROUP BY CAST(DATE(create_time) AS CHAR(10)) " +
            "ORDER BY diningDate ASC" +
            "</script>")
    List<DailyDiningTrendVO> queryDailyDiningTrend(
            @Param("start") LocalDateTime start,
            @Param("end") LocalDateTime end);

    /**
     * 聚合就餐人数宏观统计指标
     */
    @Select("<script>" +
            "SELECT " +
            "    COALESCE(SUM(COALESCE(party_size, 1)), 0) AS totalHeadcount, " +
            "    COUNT(id) AS totalSessions, " +
            "    COUNT(DISTINCT DATE(create_time)) AS validDaysCount, " +
            "    CASE WHEN COUNT(DISTINCT DATE(create_time)) > 0 " +
            "         THEN ROUND(SUM(COALESCE(party_size, 1)) * 1.0 / COUNT(DISTINCT DATE(create_time)), 2) " +
            "         ELSE 0.0 END AS averageHeadcountPerDay, " +
            "    CASE WHEN COUNT(id) > 0 " +
            "         THEN ROUND(SUM(COALESCE(party_size, 1)) * 1.0 / COUNT(id), 2) " +
            "         ELSE 0.0 END AS averageHeadcountPerSession " +
            "FROM dining_session " +
            "WHERE (status IS NULL OR status != 'CANCELLED') " +
            "  <if test='start != null'> AND create_time &gt;= #{start} </if> " +
            "  <if test='end != null'> AND create_time &lt;= #{end} </if>" +
            "</script>")
    DiningHeadcountStatsVO queryHeadcountStatsAggregate(
            @Param("start") LocalDateTime start,
            @Param("end") LocalDateTime end);

    /**
     * 聚合所有标准核心食材出餐总量排行
     */
    @Select("<script>" +
            "SELECT " +
            "    'chicken' AS ingredientKey, '鸡肉类' AS ingredientDisplayName, " +
            "    COALESCE(SUM(fb.quantity), 0) AS totalServings, COUNT(DISTINCT d.id) AS dishCount " +
            "FROM recommendation_feedback fb JOIN dish d ON fb.adopted_dish_id = d.id " +
            "WHERE (fb.status IS NULL OR fb.status != 'CANCELLED') " +
            "  AND (CONCAT(',', COALESCE(d.ingredients, ''), ',') LIKE '%,chicken,%' OR d.name LIKE '%鸡%') " +
            "  <if test='start != null'> AND fb.create_time &gt;= #{start} </if> " +
            "  <if test='end != null'> AND fb.create_time &lt;= #{end} </if> " +
            "UNION ALL " +
            "SELECT " +
            "    'pork' AS ingredientKey, '猪肉类' AS ingredientDisplayName, " +
            "    COALESCE(SUM(fb.quantity), 0) AS totalServings, COUNT(DISTINCT d.id) AS dishCount " +
            "FROM recommendation_feedback fb JOIN dish d ON fb.adopted_dish_id = d.id " +
            "WHERE (fb.status IS NULL OR fb.status != 'CANCELLED') " +
            "  AND (CONCAT(',', COALESCE(d.ingredients, ''), ',') LIKE '%,pork,%' OR d.name LIKE '%猪%' OR d.name LIKE '%排骨%' OR d.name LIKE '%肉%') " +
            "  <if test='start != null'> AND fb.create_time &gt;= #{start} </if> " +
            "  <if test='end != null'> AND fb.create_time &lt;= #{end} </if> " +
            "UNION ALL " +
            "SELECT " +
            "    'egg' AS ingredientKey, '蛋类' AS ingredientDisplayName, " +
            "    COALESCE(SUM(fb.quantity), 0) AS totalServings, COUNT(DISTINCT d.id) AS dishCount " +
            "FROM recommendation_feedback fb JOIN dish d ON fb.adopted_dish_id = d.id " +
            "WHERE (fb.status IS NULL OR fb.status != 'CANCELLED') " +
            "  AND (CONCAT(',', COALESCE(d.ingredients, ''), ',') LIKE '%,egg,%' OR d.name LIKE '%蛋%') " +
            "  <if test='start != null'> AND fb.create_time &gt;= #{start} </if> " +
            "  <if test='end != null'> AND fb.create_time &lt;= #{end} </if> " +
            "UNION ALL " +
            "SELECT " +
            "    'fish' AS ingredientKey, '鱼类' AS ingredientDisplayName, " +
            "    COALESCE(SUM(fb.quantity), 0) AS totalServings, COUNT(DISTINCT d.id) AS dishCount " +
            "FROM recommendation_feedback fb JOIN dish d ON fb.adopted_dish_id = d.id " +
            "WHERE (fb.status IS NULL OR fb.status != 'CANCELLED') " +
            "  AND (CONCAT(',', COALESCE(d.ingredients, ''), ',') LIKE '%,fish,%' OR d.name LIKE '%鱼%') " +
            "  <if test='start != null'> AND fb.create_time &gt;= #{start} </if> " +
            "  <if test='end != null'> AND fb.create_time &lt;= #{end} </if> " +
            "UNION ALL " +
            "SELECT " +
            "    'shrimp' AS ingredientKey, '虾类' AS ingredientDisplayName, " +
            "    COALESCE(SUM(fb.quantity), 0) AS totalServings, COUNT(DISTINCT d.id) AS dishCount " +
            "FROM recommendation_feedback fb JOIN dish d ON fb.adopted_dish_id = d.id " +
            "WHERE (fb.status IS NULL OR fb.status != 'CANCELLED') " +
            "  AND (CONCAT(',', COALESCE(d.ingredients, ''), ',') LIKE '%,shrimp,%' OR d.name LIKE '%虾%') " +
            "  <if test='start != null'> AND fb.create_time &gt;= #{start} </if> " +
            "  <if test='end != null'> AND fb.create_time &lt;= #{end} </if> " +
            "UNION ALL " +
            "SELECT " +
            "    'beef' AS ingredientKey, '牛肉类' AS ingredientDisplayName, " +
            "    COALESCE(SUM(fb.quantity), 0) AS totalServings, COUNT(DISTINCT d.id) AS dishCount " +
            "FROM recommendation_feedback fb JOIN dish d ON fb.adopted_dish_id = d.id " +
            "WHERE (fb.status IS NULL OR fb.status != 'CANCELLED') " +
            "  AND (CONCAT(',', COALESCE(d.ingredients, ''), ',') LIKE '%,beef,%' OR d.name LIKE '%牛%') " +
            "  <if test='start != null'> AND fb.create_time &gt;= #{start} </if> " +
            "  <if test='end != null'> AND fb.create_time &lt;= #{end} </if>" +
            "</script>")
    List<IngredientServingsVO> queryAllIngredientServingsRaw(
            @Param("start") LocalDateTime start,
            @Param("end") LocalDateTime end);

    /**
     * 查询全量用户全局画像数据
     */
    @Select("SELECT * FROM customer_global_profile")
    List<CustomerGlobalProfile> selectAllGlobalProfiles();

    /**
     * 统计到店独立就餐人总数
     */
    @Select("SELECT COUNT(DISTINCT openid) FROM dining_session_member")
    Integer countDistinctDiningMembers();

    // =========================================================================
    // 2. 接口契约实现（高阶业务聚合装配）
    // =========================================================================

    /**
     * 单食材/关键词出餐与消耗全维度统计 (Case 1, Case 2, Case 8)
     */
    default IngredientConsumptionVO queryIngredientConsumption(String tag, String keyword, LocalDateTime start, LocalDateTime end) {
        String effectiveKey = (tag != null && !tag.trim().isEmpty()) ? tag.trim().toLowerCase()
                : (keyword != null ? keyword.trim() : "unknown");
        String displayName = resolveIngredientDisplayName(effectiveKey, keyword);

        List<DishConsumptionDetailVO> details = queryDishConsumptionDetails(tag, keyword, start, end);
        long totalServings = details.stream()
                .mapToLong(d -> d.getServings() != null ? d.getServings() : 0L)
                .sum();

        if (totalServings == 0) {
            return IngredientConsumptionVO.builder()
                    .ingredientKey(effectiveKey)
                    .ingredientDisplayName(displayName)
                    .totalServings(0L)
                    .orderLineCount(0L)
                    .sessionCount(0L)
                    .estimatedDiners(0L)
                    .distinctDishCount(0)
                    .dishDetails(Collections.emptyList())
                    .estimatedIngredientGrams(BigDecimal.ZERO)
                    .dataType("ACTUAL")
                    .timeRange(formatTimeRange(start, end))
                    .hasEnoughData(false)
                    .semanticNote("当前系统中没有足够的真实数据支持该结论。")
                    .build();
        }

        Long estimatedDiners = queryIngredientEstimatedDiners(tag, keyword, start, end);
        Map<String, Object> counts = queryIngredientOrderAndSessionCount(tag, keyword, start, end);
        long orderLineCount = counts != null && counts.get("orderLineCount") != null
                ? ((Number) counts.get("orderLineCount")).longValue() : details.size();
        long sessionCount = counts != null && counts.get("sessionCount") != null
                ? ((Number) counts.get("sessionCount")).longValue() : 1L;

        // R6 指标语义真实性：标准 BOM 配方理论估算（克/份）
        double gramsPerServing = resolveEstimatedGramsPerServing(effectiveKey);
        BigDecimal estimatedKg = BigDecimal.valueOf(totalServings * gramsPerServing / 1000.0)
                .setScale(2, RoundingMode.HALF_UP);

        String semanticNote = String.format(
                "含%s菜品出餐共 %d 份，关联就餐批次 %d 桌，涉及就餐人次约 %d 人。" +
                "理论配方估算原料消耗约 %s kg（注意：此为标准配方理论估算值，非库存实际称重出库量）。",
                displayName, totalServings, sessionCount, estimatedDiners, estimatedKg.toPlainString());

        return IngredientConsumptionVO.builder()
                .ingredientKey(effectiveKey)
                .ingredientDisplayName(displayName)
                .totalServings(totalServings)
                .orderLineCount(orderLineCount)
                .sessionCount(sessionCount)
                .estimatedDiners(estimatedDiners)
                .distinctDishCount(details.size())
                .dishDetails(details)
                .estimatedIngredientGrams(estimatedKg)
                .dataType("ACTUAL")
                .timeRange(formatTimeRange(start, end))
                .hasEnoughData(true)
                .semanticNote(semanticNote)
                .build();
    }

    /**
     * 就餐人数与客流均值严谨聚合 (Case 3, Case 4, Case 7)
     */
    default DiningHeadcountStatsVO queryHeadcountStats(LocalDateTime start, LocalDateTime end) {
        DiningHeadcountStatsVO aggregate = queryHeadcountStatsAggregate(start, end);
        List<DailyDiningTrendVO> dailyTrend = queryDailyDiningTrend(start, end);

        long totalHeadcount = aggregate != null && aggregate.getTotalHeadcount() != null ? aggregate.getTotalHeadcount() : 0L;
        long totalSessions = aggregate != null && aggregate.getTotalSessions() != null ? aggregate.getTotalSessions() : 0L;
        int validDays = aggregate != null && aggregate.getValidDaysCount() != null ? aggregate.getValidDaysCount() : 0;

        double avgPerDay = validDays > 0
                ? Math.round((double) totalHeadcount * 100.0 / validDays) / 100.0 : 0.0;
        double avgPerSession = totalSessions > 0
                ? Math.round((double) totalHeadcount * 100.0 / totalSessions) / 100.0 : 0.0;

        boolean hasEnoughData = validDays > 0;
        String formula = hasEnoughData
                ? String.format("平均就餐人数 = 有效就餐日期人数总和 (%d人) / 有效就餐天数 (%d天) = %.2f 人/天",
                totalHeadcount, validDays, avgPerDay)
                : "当前系统中没有足够的真实就餐数据支持该计算。";

        return DiningHeadcountStatsVO.builder()
                .totalHeadcount(totalHeadcount)
                .totalSessions(totalSessions)
                .validDaysCount(validDays)
                .averageHeadcountPerDay(avgPerDay)
                .averageHeadcountPerSession(avgPerSession)
                .dailyTrend(dailyTrend != null ? dailyTrend : Collections.emptyList())
                .timeRange(formatTimeRange(start, end))
                .formulaDescription(formula)
                .hasEnoughData(hasEnoughData)
                .build();
    }

    /**
     * 所有食材出餐量排行与销售份额 (Case 6)
     */
    default List<IngredientServingsVO> queryAllIngredientServings(LocalDateTime start, LocalDateTime end) {
        List<IngredientServingsVO> rawList = queryAllIngredientServingsRaw(start, end);
        if (rawList == null || rawList.isEmpty()) {
            return Collections.emptyList();
        }

        long totalAll = rawList.stream()
                .mapToLong(i -> i.getTotalServings() != null ? i.getTotalServings() : 0L)
                .sum();

        List<IngredientServingsVO> result = new ArrayList<>();
        for (IngredientServingsVO item : rawList) {
            long servings = item.getTotalServings() != null ? item.getTotalServings() : 0L;
            double share = totalAll > 0 ? Math.round(servings * 1000.0 / totalAll) / 10.0 : 0.0;

            // 获取该食材出餐量前 3 的代表菜品
            List<DishConsumptionDetailVO> topDishes = queryDishConsumptionDetails(
                    item.getIngredientKey(), null, start, end);
            List<String> topDishNames = topDishes.stream()
                    .limit(3)
                    .map(DishConsumptionDetailVO::getDishName)
                    .collect(Collectors.toList());

            result.add(IngredientServingsVO.builder()
                    .ingredientKey(item.getIngredientKey())
                    .ingredientDisplayName(item.getIngredientDisplayName())
                    .totalServings(servings)
                    .dishCount(item.getDishCount())
                    .salesSharePercent(share)
                    .topDishes(topDishNames)
                    .build());
        }

        result.sort((a, b) -> Long.compare(b.getTotalServings(), a.getTotalServings()));
        return result;
    }

    /**
     * 聚合全量顾客画像属性与偏好分布 (Case 5)
     */
    default CustomerProfilesSummaryVO queryCustomerProfiles() {
        List<CustomerGlobalProfile> profiles = selectAllGlobalProfiles();
        Integer memberCount = countDistinctDiningMembers();

        if (profiles == null || profiles.isEmpty()) {
            return CustomerProfilesSummaryVO.builder()
                    .totalProfiles(0)
                    .dietLifestyleDistribution(Collections.emptyMap())
                    .avoidIngredientsDistribution(Collections.emptyMap())
                    .allergensDistribution(Collections.emptyMap())
                    .diseasesDistribution(Collections.emptyMap())
                    .tasteDistribution(Collections.emptyMap())
                    .totalDiningMembers(memberCount != null ? memberCount : 0)
                    .timeRange("全量真实档案")
                    .hasEnoughData(false)
                    .build();
        }

        Map<String, Long> lifestyleMap = new HashMap<>();
        Map<String, Long> avoidMap = new HashMap<>();
        Map<String, Long> allergenMap = new HashMap<>();
        Map<String, Long> diseaseMap = new HashMap<>();
        Map<String, Long> tasteMap = new HashMap<>();

        for (CustomerGlobalProfile p : profiles) {
            parseAndAccumulateTags(p.getDietLifestyles(), lifestyleMap);
            parseAndAccumulateTags(p.getAvoidIngredients(), avoidMap);
            parseAndAccumulateTags(p.getAllergens(), allergenMap);
            parseAndAccumulateTags(p.getDiseases(), diseaseMap);
            parseAndAccumulateTags(p.getAccumulatedTastesJson(), tasteMap);
        }

        return CustomerProfilesSummaryVO.builder()
                .totalProfiles(profiles.size())
                .dietLifestyleDistribution(lifestyleMap)
                .avoidIngredientsDistribution(avoidMap)
                .allergensDistribution(allergenMap)
                .diseasesDistribution(diseaseMap)
                .tasteDistribution(tasteMap)
                .totalDiningMembers(memberCount != null ? memberCount : profiles.size())
                .timeRange("全量真实档案")
                .hasEnoughData(true)
                .build();
    }

    // =========================================================================
    // 3. 语义解析与辅助工具方法
    // =========================================================================

    private static void parseAndAccumulateTags(String raw, Map<String, Long> targetMap) {
        if (raw == null || raw.trim().isEmpty()) return;
        // 兼容中英文逗号与空格
        String[] tokens = raw.split("[,，、;；\\s]+");
        for (String t : tokens) {
            String trimmed = t.trim();
            if (!trimmed.isEmpty() && !trimmed.equals("无") && !trimmed.equals("暂无")) {
                targetMap.put(trimmed, targetMap.getOrDefault(trimmed, 0L) + 1L);
            }
        }
    }

    private static String resolveIngredientDisplayName(String key, String keyword) {
        if (keyword != null && !keyword.trim().isEmpty()) {
            return keyword.trim();
        }
        return switch (key.toLowerCase()) {
            case "pork" -> "猪肉";
            case "beef" -> "牛肉";
            case "chicken" -> "鸡肉";
            case "egg" -> "蛋类";
            case "tomato" -> "番茄";
            case "fish" -> "鱼类";
            case "shrimp" -> "虾类";
            case "seafood" -> "海鲜";
            default -> key;
        };
    }

    private static double resolveEstimatedGramsPerServing(String key) {
        return switch (key.toLowerCase()) {
            case "pork" -> 150.0;
            case "beef" -> 180.0;
            case "chicken" -> 160.0;
            case "egg" -> 60.0;
            case "tomato" -> 120.0;
            case "fish" -> 180.0;
            case "shrimp" -> 100.0;
            default -> 120.0;
        };
    }

    private static String formatTimeRange(LocalDateTime start, LocalDateTime end) {
        if (start == null && end == null) return "全部历史";
        if (start != null && end != null) {
            return start.toLocalDate().toString() + " 至 " + end.toLocalDate().toString();
        }
        if (start != null) return start.toLocalDate().toString() + " 至今";
        return "截至 " + end.toLocalDate().toString();
    }
}
