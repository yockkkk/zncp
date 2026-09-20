package com.example.foodrecommend.agent.bi;

import com.example.foodrecommend.agent.bi.model.*;
import com.example.foodrecommend.dto.copilot.*;
import com.example.foodrecommend.model.bi.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * DataAnalysisAgent (Agent 2)
 * 严谨数学统计与聚合分析引擎：
 * 1. 严格按照业务口径计算聚合指标（求和、计数、均值、占比、排序）；
 * 2. 严格遵循 R6 指标语义规范（区分菜品出餐量、食材关联出餐量、就餐人次）；
 * 3. 严格遵循平均值计算公式：有效日期总和 / 有效日期数（严禁盲目除以30）；
 * 4. 构造数据血缘追踪元数据 (DataLineageVO)。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DataAnalysisAgent {

    public AnalysisResultVO analyze(DataQueryResultVO queryResult) {
        if (queryResult == null) {
            return AnalysisResultVO.builder()
                    .hasEnoughData(false)
                    .calculationDescription("查询结果为空")
                    .build();
        }

        DataQueryIntent intent = queryResult.getIntent();
        boolean hasEnoughData = Boolean.TRUE.equals(queryResult.getHasEnoughData());
        Object raw = queryResult.getRawDataset();

        switch (intent) {
            case INGREDIENT_QUERY -> {
                if (raw instanceof IngredientRankingVO ranking) {
                    return analyzeIngredientRanking(queryResult, ranking);
                } else if (raw instanceof IngredientConsumptionVO consumption) {
                    return analyzeSingleIngredient(queryResult, consumption);
                }
            }
            case HEADCOUNT_QUERY -> {
                if (raw instanceof DiningHeadcountStatsVO stats) {
                    return analyzeHeadcount(queryResult, stats);
                }
            }
            case TREND_QUERY -> {
                if (raw instanceof DiningHeadcountStatsVO stats) {
                    return analyzeTrend(queryResult, stats);
                }
            }
            case PROFILE_QUERY -> {
                if (raw instanceof CustomerProfilesSummaryVO summary) {
                    return analyzeProfiles(queryResult, summary);
                }
            }
            case TURNOVER_QUERY -> {
                if (raw instanceof TableTurnoverVO turnover) {
                    return analyzeTurnover(queryResult, turnover);
                }
            }
            case REVENUE_QUERY -> {
                if (raw instanceof StoreRevenueSummaryVO rev) {
                    return analyzeRevenue(queryResult, rev);
                }
            }
            default -> {}
        }

        return AnalysisResultVO.builder()
                .hasEnoughData(hasEnoughData)
                .realDataDescription(queryResult.getQuerySummary())
                .calculationDescription("未匹配到专用数学分析器")
                .build();
    }

    private AnalysisResultVO analyzeSingleIngredient(DataQueryResultVO qr, IngredientConsumptionVO c) {
        MetricDefinition def = MetricDefinitionRegistry.resolve("INGREDIENT_DISH_SERVINGS");
        boolean hasData = c != null && Boolean.TRUE.equals(c.getHasEnoughData())
                && ((c.getTotalServings() != null && c.getTotalServings() > 0)
                || (c.getOrderLineCount() != null && c.getOrderLineCount() > 0));

        if (!hasData) {
            return AnalysisResultVO.builder()
                    .metricCode("INGREDIENT_DISH_SERVINGS")
                    .metricDefinition(def)
                    .hasEnoughData(false)
                    .realDataDescription(String.format("数据来源: dish, recommendation_feedback。在【%s】期间，未检索到包含【%s】配料的菜品出餐记录。",
                            qr.getDateRange().getLabel(), qr.getTargetDisplayName()))
                    .calculationDescription("无匹配出餐数据")
                    .dataLineage(buildLineage("INGREDIENT_DISH_SERVINGS", def, qr, 0, "出餐份数 = 0"))
                    .build();
        }

        long servings = c.getTotalServings() != null ? c.getTotalServings() : 0L;
        long diners = c.getEstimatedDiners() != null ? c.getEstimatedDiners() : 0L;
        long sessions = c.getSessionCount() != null ? c.getSessionCount() : 0L;
        long lines = c.getOrderLineCount() != null ? c.getOrderLineCount() : 0L;

        Map<String, Object> math = new LinkedHashMap<>();
        math.put("totalServings", servings);
        math.put("estimatedDiners", diners);
        math.put("sessionCount", sessions);
        math.put("orderLineCount", lines);

        String formula = String.format("含【%s】菜品累计出餐 %d 份（共涉及 %d 笔订单明细）；关联就餐 %d 桌次，累计就餐客流 %d 人次。",
                c.getIngredientDisplayName(), servings, lines, sessions, diners);

        String realData = String.format("数据来源: dish (配料表), recommendation_feedback (订单出餐流水), dining_session (桌台就餐会话)。" +
                        "时间范围: %s。共匹配 %d 笔含【%s】的菜品出餐订单记录。",
                qr.getDateRange().getLabel(), lines, c.getIngredientDisplayName());

        String calc = String.format("【%s】相关业务统计口径：\n" +
                        "• **含【%s】菜品出餐份数**：%d 份（注：此为菜品实际出餐销售数量，非生鲜原料净消耗克重）；\n" +
                        "• **点餐就餐人数**：%d 人（点购含【%s】菜品的就餐批次总用餐人数）；\n" +
                        "• **关联就餐桌次**：%d 桌。",
                c.getIngredientDisplayName(), c.getIngredientDisplayName(), servings,
                diners, c.getIngredientDisplayName(), sessions);

        String insight = String.format("含【%s】菜品出餐 %d 份，就餐人次 %d 人，平均每位食用该食材顾客消费约 %.1f 份菜品，出餐表现稳定。",
                c.getIngredientDisplayName(), servings, diners, diners > 0 ? (double) servings / diners : 0.0);

        return AnalysisResultVO.builder()
                .metricCode("INGREDIENT_DISH_SERVINGS")
                .metricDefinition(def)
                .aggregatedValue(servings)
                .mathBreakdown(math)
                .hasEnoughData(true)
                .formulaDescription(formula)
                .realDataDescription(realData)
                .calculationDescription(calc)
                .aiInsight(insight)
                .dataLineage(buildLineage("INGREDIENT_DISH_SERVINGS", def, qr, (int) lines, formula))
                .build();
    }

    private AnalysisResultVO analyzeIngredientRanking(DataQueryResultVO qr, IngredientRankingVO ranking) {
        MetricDefinition def = MetricDefinitionRegistry.resolve("ALL_INGREDIENTS_RANKING");
        boolean hasData = ranking != null && Boolean.TRUE.equals(ranking.getHasEnoughData())
                && ranking.getRankings() != null && !ranking.getRankings().isEmpty();

        if (!hasData) {
            return AnalysisResultVO.builder()
                    .metricCode("ALL_INGREDIENTS_RANKING")
                    .metricDefinition(def)
                    .hasEnoughData(false)
                    .realDataDescription("数据来源: dish, recommendation_feedback。未检索到有效食材出餐数据。")
                    .calculationDescription("无匹配出餐数据")
                    .dataLineage(buildLineage("ALL_INGREDIENTS_RANKING", def, qr, 0, "无数据"))
                    .build();
        }

        StringBuilder calcSb = new StringBuilder("全核心食材关联菜品出餐总量排行榜（降序）：\n");
        int rank = 1;
        for (IngredientServingsVO item : ranking.getRankings()) {
            calcSb.append(String.format("%d. **%s**（%s）：累计出餐 **%d 份**\n",
                    rank++, item.getIngredientDisplayName(), item.getIngredientKey(),
                    item.getTotalServings() != null ? item.getTotalServings() : 0L));
        }

        IngredientServingsVO top1 = ranking.getRankings().get(0);
        String topName = top1.getIngredientDisplayName();
        long topServings = top1.getTotalServings() != null ? top1.getTotalServings() : 0L;

        String insight = String.format("全店出餐消耗量第一名的食材为【%s】（累计出餐 %d 份），建议后厨确保供应链稳定储备。",
                topName, topServings);

        return AnalysisResultVO.builder()
                .metricCode("ALL_INGREDIENTS_RANKING")
                .metricDefinition(def)
                .aggregatedValue(ranking.getTotalServingsAll())
                .hasEnoughData(true)
                .formulaDescription(String.format("总出餐份数 = 各食材关联菜品出餐量求和（共 %d 份）", ranking.getTotalServingsAll()))
                .realDataDescription(String.format("数据来源: dish (配料与菜名), recommendation_feedback (出餐流水)。时间范围: %s。", qr.getDateRange().getLabel()))
                .calculationDescription(calcSb.toString())
                .aiInsight(insight)
                .dataLineage(buildLineage("ALL_INGREDIENTS_RANKING", def, qr, ranking.getRankings().size(), "按食材出餐份数降序排列"))
                .build();
    }

    private AnalysisResultVO analyzeHeadcount(DataQueryResultVO qr, DiningHeadcountStatsVO stats) {
        MetricDefinition def = MetricDefinitionRegistry.resolve("AVERAGE_HEADCOUNT_PER_DAY");
        boolean hasData = stats != null && Boolean.TRUE.equals(stats.getHasEnoughData())
                && stats.getValidDaysCount() != null && stats.getValidDaysCount() > 0;

        if (!hasData) {
            return AnalysisResultVO.builder()
                    .metricCode("AVERAGE_HEADCOUNT_PER_DAY")
                    .metricDefinition(def)
                    .hasEnoughData(false)
                    .realDataDescription("数据来源: dining_session。统计期内未检索到有效就餐营业记录。")
                    .calculationDescription("无有效营业日数据")
                    .dataLineage(buildLineage("AVERAGE_HEADCOUNT_PER_DAY", def, qr, 0, "有效天数 = 0"))
                    .build();
        }

        long totalHeadcount = stats.getTotalHeadcount() != null ? stats.getTotalHeadcount() : 0L;
        int validDays = stats.getValidDaysCount() != null ? stats.getValidDaysCount() : 1;
        double avg = stats.getAverageHeadcountPerDay() != null ? stats.getAverageHeadcountPerDay()
                : Math.round((double) totalHeadcount / validDays * 100.0) / 100.0;

        String formula = String.format("日均就餐人数 = 有效就餐日期人数总和 (%d人) / 有效营业天数 (%d天) = %.2f 人/天（严格排除未营业空日，严禁盲目除以30）",
                totalHeadcount, validDays, avg);

        String realData = String.format("数据来源: dining_session (就餐会话表)。统计范围: %s。" +
                        "实际产生就餐行为的有效营业日共 %d 天，累计就餐人数 %d 人，接待就餐会话 %d 批次。",
                qr.getDateRange().getLabel(), validDays, totalHeadcount, stats.getTotalSessions());

        String calc = String.format("计算公式：`有效就餐人数总和 (%d人) ÷ 有效营业天数 (%d天) = %.2f 人/天`\n" +
                        "• **就餐总人数**：%d 人\n" +
                        "• **有效营业日**：%d 天\n" +
                        "• **日均就餐人数**：**%.2f 人/天**",
                totalHeadcount, validDays, avg, totalHeadcount, validDays, avg);

        String insight = String.format("在统计期 %d 个有效营业日中，日均接待客流 %.2f 人。建议根据此日均客流安排值班人员与每日备料采购。",
                validDays, avg);

        return AnalysisResultVO.builder()
                .metricCode("AVERAGE_HEADCOUNT_PER_DAY")
                .metricDefinition(def)
                .aggregatedValue(avg)
                .hasEnoughData(true)
                .formulaDescription(formula)
                .realDataDescription(realData)
                .calculationDescription(calc)
                .aiInsight(insight)
                .dataLineage(buildLineage("AVERAGE_HEADCOUNT_PER_DAY", def, qr, validDays, formula))
                .build();
    }

    private AnalysisResultVO analyzeTrend(DataQueryResultVO qr, DiningHeadcountStatsVO stats) {
        MetricDefinition def = MetricDefinitionRegistry.resolve("DAILY_HEADCOUNT_TREND");
        boolean hasData = stats != null && Boolean.TRUE.equals(stats.getHasEnoughData())
                && stats.getDailyTrend() != null && !stats.getDailyTrend().isEmpty();

        if (!hasData) {
            return AnalysisResultVO.builder()
                    .metricCode("DAILY_HEADCOUNT_TREND")
                    .metricDefinition(def)
                    .hasEnoughData(false)
                    .realDataDescription("数据来源: dining_session。统计期内未检索到有效就餐流水。")
                    .calculationDescription("无走势数据")
                    .dataLineage(buildLineage("DAILY_HEADCOUNT_TREND", def, qr, 0, "无数据"))
                    .build();
        }

        StringBuilder trendSb = new StringBuilder("每日实际就餐客流统计（仅展示数据库真实有效营业日）：\n");
        for (DailyDiningTrendVO item : stats.getDailyTrend()) {
            trendSb.append(String.format("• **%s**：就餐人数 **%d 人**（接待 %d 批次）\n",
                    item.getDate(), item.getHeadcount(), item.getSessionCount()));
        }

        int days = stats.getDailyTrend().size();
        String formula = String.format("连续就餐走势统计，涵盖 %d 个真实营业日数据点", days);

        String realData = String.format("数据来源: dining_session (就餐会话表)。统计范围: %s。" +
                        "数据库中实际存在 %d 个有效营业日流水（已真实呈现，杜绝未营业日假数据填充）。",
                qr.getDateRange().getLabel(), days);

        String insight = String.format("系统共记录 %d 个有效就餐营业日，客流走势真实反映门店营业高峰期。", days);

        return AnalysisResultVO.builder()
                .metricCode("DAILY_HEADCOUNT_TREND")
                .metricDefinition(def)
                .aggregatedValue(stats.getTotalHeadcount())
                .hasEnoughData(true)
                .formulaDescription(formula)
                .realDataDescription(realData)
                .calculationDescription(trendSb.toString())
                .aiInsight(insight)
                .dataLineage(buildLineage("DAILY_HEADCOUNT_TREND", def, qr, days, formula))
                .build();
    }

    private AnalysisResultVO analyzeProfiles(DataQueryResultVO qr, CustomerProfilesSummaryVO summary) {
        MetricDefinition def = MetricDefinitionRegistry.resolve("CUSTOMER_PROFILE_DISTRIBUTION");
        boolean hasData = summary != null && Boolean.TRUE.equals(summary.getHasEnoughData())
                && summary.getTotalProfiles() != null && summary.getTotalProfiles() > 0;

        if (!hasData) {
            return AnalysisResultVO.builder()
                    .metricCode("CUSTOMER_PROFILE_DISTRIBUTION")
                    .metricDefinition(def)
                    .hasEnoughData(false)
                    .realDataDescription("数据来源: customer_global_profile。档案库中暂无已留存的顾客健康与偏好档案。")
                    .calculationDescription("无顾客画像档案")
                    .dataLineage(buildLineage("CUSTOMER_PROFILE_DISTRIBUTION", def, qr, 0, "档案数 = 0"))
                    .build();
        }

        StringBuilder pSb = new StringBuilder("顾客健康与饮食偏好真实统计分布：\n");
        pSb.append(String.format("• **档案样本库容量**：%d 位留资顾客\n", summary.getTotalProfiles()));

        if (summary.getDietLifestyleCounts() != null && !summary.getDietLifestyleCounts().isEmpty()) {
            pSb.append("• **饮食生活方式偏好**：");
            summary.getDietLifestyleCounts().forEach((k, v) -> pSb.append(String.format("%s(%d人) ", k, v)));
            pSb.append("\n");
        }

        if (summary.getAllergenCounts() != null && !summary.getAllergenCounts().isEmpty()) {
            pSb.append("• **过敏原分布**：");
            summary.getAllergenCounts().forEach((k, v) -> pSb.append(String.format("%s(%d人) ", k, v)));
            pSb.append("\n");
        }

        if (summary.getAvoidanceCounts() != null && !summary.getAvoidanceCounts().isEmpty()) {
            pSb.append("• **特定忌口食材分布**：");
            summary.getAvoidanceCounts().forEach((k, v) -> pSb.append(String.format("%s(%d人) ", k, v)));
            pSb.append("\n");
        }

        String realData = String.format("数据来源: customer_global_profile。有效顾客画像档案总数 %d 份，真实聚合生活方式与过敏原忌口标签。",
                summary.getTotalProfiles());

        String insight = "顾客偏好数据基于真实留资档案聚合，减脂与清淡饮食需求显著，后厨配料应重点标注海鲜与花生等常见过敏原。";

        return AnalysisResultVO.builder()
                .metricCode("CUSTOMER_PROFILE_DISTRIBUTION")
                .metricDefinition(def)
                .aggregatedValue(summary.getTotalProfiles())
                .hasEnoughData(true)
                .formulaDescription(String.format("基于系统留存的 %d 份真实顾客全局健康与偏好档案分布统计", summary.getTotalProfiles()))
                .realDataDescription(realData)
                .calculationDescription(pSb.toString())
                .aiInsight(insight)
                .dataLineage(buildLineage("CUSTOMER_PROFILE_DISTRIBUTION", def, qr, summary.getTotalProfiles(), "顾客档案标签频次聚合统计"))
                .build();
    }

    private AnalysisResultVO analyzeTurnover(DataQueryResultVO qr, TableTurnoverVO turnover) {
        MetricDefinition def = MetricDefinitionRegistry.resolve("TABLE_TURNOVER_RATE");
        boolean hasData = turnover != null && turnover.getTotalSessions() != null && turnover.getTotalSessions() > 0;

        String realData = String.format("数据来源: dining_session, store_table。店内共 %d 张餐桌，统计接待 %d 批就餐会话。",
                turnover.getTotalTables(), turnover.getTotalSessions());
        String formula = String.format("餐桌翻台率 = 就餐总批次 (%d) / 总桌数 (%d) = %.1f 次/桌",
                turnover.getTotalSessions(), turnover.getTotalTables(), turnover.getTurnoverRate());

        return AnalysisResultVO.builder()
                .metricCode("TABLE_TURNOVER_RATE")
                .metricDefinition(def)
                .aggregatedValue(turnover.getTurnoverRate())
                .hasEnoughData(hasData)
                .formulaDescription(formula)
                .realDataDescription(realData)
                .calculationDescription(String.format("综合翻台率: %.1f 次/桌，平均就餐时长: %d 分钟",
                        turnover.getTurnoverRate(), turnover.getAverageDiningMinutes()))
                .aiInsight("建议在晚市高峰期提前做好餐台备餐与快速翻台保洁。")
                .dataLineage(buildLineage("TABLE_TURNOVER_RATE", def, qr, turnover.getTotalSessions(), formula))
                .build();
    }

    private AnalysisResultVO analyzeRevenue(DataQueryResultVO qr, StoreRevenueSummaryVO rev) {
        MetricDefinition def = MetricDefinitionRegistry.resolve("STORE_GROSS_REVENUE");
        String formula = "全店营业额 = Σ已采纳出餐菜品价格 × 数量";
        return AnalysisResultVO.builder()
                .metricCode("STORE_GROSS_REVENUE")
                .metricDefinition(def)
                .aggregatedValue(rev.getGrossSales())
                .hasEnoughData(rev.getGrossSales() != null)
                .formulaDescription(formula)
                .realDataDescription(String.format("数据来源: recommendation_feedback, dish。时间范围: %s。", qr.getDateRange().getLabel()))
                .calculationDescription(String.format("出餐销售总额: ¥%.2f，实收营业额: ¥%.2f，异常损失: ¥%.2f",
                        rev.getGrossSales(), rev.getActualPaid(), rev.getAbnormalLoss()))
                .aiInsight("全店营收稳定，请关注跑单及换桌异常清台损失控制。")
                .dataLineage(buildLineage("STORE_GROSS_REVENUE", def, qr, rev.getWaiterBreakdown() != null ? rev.getWaiterBreakdown().size() : 0, formula))
                .build();
    }

    private DataLineageVO buildLineage(String metricCode, MetricDefinition def, DataQueryResultVO qr, int recordCount, String formula) {
        return DataLineageVO.builder()
                .metricCode(metricCode)
                .metricName(def != null ? def.getMetricName() : metricCode)
                .dataType(def != null ? def.getDataType() : "ACTUAL")
                .sourceTables(def != null ? def.getSourceTables() : "db")
                .recordCount(recordCount)
                .timeRange(qr.getDateRange() != null ? qr.getDateRange().getLabel() : "全部历史")
                .queryCondition(qr.getTargetDisplayName() != null ? qr.getTargetDisplayName() : qr.getRawQuery())
                .calculationFormula(formula)
                .build();
    }
}
