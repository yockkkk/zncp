package com.example.foodrecommend.agent.bi;

import com.example.foodrecommend.agent.bi.model.AnalysisResultVO;
import com.example.foodrecommend.agent.bi.model.DataQueryIntent;
import com.example.foodrecommend.agent.bi.model.DataQueryResultVO;
import com.example.foodrecommend.dto.copilot.GenerativeWidgetVO;
import com.example.foodrecommend.model.bi.*;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.*;

/**
 * VisualizationAgent (Agent 4)
 * 生成式可视化图表引擎：
 * 1. 100% 绑定真实数据库计算流水（数据库有几天就画几天，严禁填充静态假数据）；
 * 2. 面对无数据或空数据时，绝对禁止伪造图表（返回空列表）；
 * 3. 图表附带标准 exportData 数据集，便于导出 CSV。
 */
@Slf4j
@Component
public class VisualizationAgent {

    public List<GenerativeWidgetVO> buildWidgets(DataQueryResultVO queryResult, AnalysisResultVO analysis) {
        if (queryResult == null || analysis == null || !analysis.isHasEnoughData()) {
            return Collections.emptyList();
        }

        List<GenerativeWidgetVO> widgets = new ArrayList<>();
        DataQueryIntent intent = queryResult.getIntent();
        Object raw = queryResult.getRawDataset();

        if (intent == DataQueryIntent.TREND_QUERY || intent == DataQueryIntent.HEADCOUNT_QUERY) {
            if (raw instanceof DiningHeadcountStatsVO stats && stats.getDailyTrend() != null && !stats.getDailyTrend().isEmpty()) {
                widgets.add(buildDailyTrendLineChart(stats.getDailyTrend()));
            }
        } else if (intent == DataQueryIntent.INGREDIENT_QUERY) {
            if (raw instanceof IngredientRankingVO ranking && ranking.getRankings() != null && !ranking.getRankings().isEmpty()) {
                widgets.add(buildIngredientRankingBarChart(ranking.getRankings()));
            } else if (raw instanceof IngredientConsumptionVO consumption && consumption.getDishes() != null && !consumption.getDishes().isEmpty()) {
                widgets.add(buildDishBreakdownBarChart(consumption));
            }
        } else if (intent == DataQueryIntent.PROFILE_QUERY) {
            if (raw instanceof CustomerProfilesSummaryVO summary && summary.getDietLifestyleCounts() != null && !summary.getDietLifestyleCounts().isEmpty()) {
                widgets.add(buildProfilePieChart(summary));
            }
        }

        return widgets;
    }

    private GenerativeWidgetVO buildDailyTrendLineChart(List<DailyDiningTrendVO> dailyTrend) {
        List<String> xDates = new ArrayList<>();
        List<Long> yHeadcounts = new ArrayList<>();
        List<List<Object>> exportRows = new ArrayList<>();

        for (DailyDiningTrendVO item : dailyTrend) {
            String d = item.getDate();
            long count = item.getHeadcount() != null ? item.getHeadcount() : 0L;
            long sess = item.getSessionCount() != null ? item.getSessionCount() : 0L;
            xDates.add(d);
            yHeadcounts.add(count);
            exportRows.add(List.of(d, count, sess));
        }

        Map<String, Object> echartsOption = new LinkedHashMap<>();
        echartsOption.put("title", Map.of("text", "每日真实到店就餐客流走势（人次）", "left", "center"));
        echartsOption.put("tooltip", Map.of("trigger", "axis"));
        echartsOption.put("xAxis", Map.of("type", "category", "data", xDates));
        echartsOption.put("yAxis", Map.of("type", "value", "name", "就餐人次"));
        echartsOption.put("series", List.of(Map.of(
                "name", "就餐人数",
                "type", "line",
                "smooth", true,
                "data", yHeadcounts,
                "itemStyle", Map.of("color", "#409EFF")
        )));

        Map<String, Object> exportData = Map.of(
                "headers", List.of("日期", "就餐人数", "就餐批次"),
                "columns", List.of("日期", "就餐人数", "就餐批次"),
                "rows", exportRows
        );

        return GenerativeWidgetVO.builder()
                .id("widget_headcount_trend_" + UUID.randomUUID().toString().substring(0, 8))
                .type("LINE_CHART")
                .title("每日客流走势折线图")
                .echartsOption(echartsOption)
                .data(Map.of("exportData", exportData))
                .exportData(exportData)
                .build();
    }

    private GenerativeWidgetVO buildIngredientRankingBarChart(List<IngredientServingsVO> rankings) {
        List<String> categories = new ArrayList<>();
        List<Long> values = new ArrayList<>();
        List<List<Object>> exportRows = new ArrayList<>();

        for (IngredientServingsVO item : rankings) {
            String name = item.getIngredientDisplayName() != null ? item.getIngredientDisplayName() : item.getIngredientKey();
            long servings = item.getTotalServings() != null ? item.getTotalServings() : 0L;
            categories.add(name);
            values.add(servings);
            exportRows.add(List.of(name, item.getIngredientKey(), servings));
        }

        Map<String, Object> echartsOption = new LinkedHashMap<>();
        echartsOption.put("title", Map.of("text", "核心食材关联菜品出餐排行榜", "left", "center"));
        echartsOption.put("tooltip", Map.of("trigger", "axis"));
        echartsOption.put("xAxis", Map.of("type", "category", "data", categories));
        echartsOption.put("yAxis", Map.of("type", "value", "name", "出餐份数"));
        echartsOption.put("series", List.of(Map.of(
                "name", "出餐份数",
                "type", "bar",
                "data", values,
                "itemStyle", Map.of("color", "#67C23A")
        )));

        Map<String, Object> exportData = Map.of(
                "headers", List.of("食材名称", "标识Key", "出餐份数"),
                "columns", List.of("食材名称", "标识Key", "出餐份数"),
                "rows", exportRows
        );

        return GenerativeWidgetVO.builder()
                .id("widget_ingredient_ranking_" + UUID.randomUUID().toString().substring(0, 8))
                .type("BAR_CHART")
                .title("食材出餐排行榜柱状图")
                .echartsOption(echartsOption)
                .data(Map.of("exportData", exportData))
                .exportData(exportData)
                .build();
    }

    private GenerativeWidgetVO buildDishBreakdownBarChart(IngredientConsumptionVO consumption) {
        List<String> dishes = new ArrayList<>();
        List<Long> servings = new ArrayList<>();
        List<List<Object>> exportRows = new ArrayList<>();

        for (DishConsumptionDetailVO d : consumption.getDishes()) {
            dishes.add(d.getDishName());
            long s = d.getServings() != null ? d.getServings() : 0L;
            servings.add(s);
            exportRows.add(List.of(d.getDishName(), s, d.getOrderCount() != null ? d.getOrderCount() : 0L));
        }

        Map<String, Object> echartsOption = new LinkedHashMap<>();
        echartsOption.put("title", Map.of("text", "含【" + consumption.getIngredientDisplayName() + "】菜品出餐构成", "left", "center"));
        echartsOption.put("tooltip", Map.of("trigger", "axis"));
        echartsOption.put("xAxis", Map.of("type", "category", "data", dishes));
        echartsOption.put("yAxis", Map.of("type", "value", "name", "份数"));
        echartsOption.put("series", List.of(Map.of(
                "name", "出餐份数",
                "type", "bar",
                "data", servings,
                "itemStyle", Map.of("color", "#E6A23C")
        )));

        Map<String, Object> exportData = Map.of(
                "headers", List.of("菜品名称", "出餐份数", "订单项数"),
                "columns", List.of("菜品名称", "出餐份数", "订单项数"),
                "rows", exportRows
        );

        return GenerativeWidgetVO.builder()
                .id("widget_dish_breakdown_" + UUID.randomUUID().toString().substring(0, 8))
                .type("BAR_CHART")
                .title("菜品出餐分布")
                .echartsOption(echartsOption)
                .data(Map.of("exportData", exportData))
                .exportData(exportData)
                .build();
    }

    private GenerativeWidgetVO buildProfilePieChart(CustomerProfilesSummaryVO summary) {
        List<Map<String, Object>> pieData = new ArrayList<>();
        summary.getDietLifestyleCounts().forEach((name, count) -> {
            pieData.add(Map.of("name", name, "value", count));
        });

        Map<String, Object> echartsOption = new LinkedHashMap<>();
        echartsOption.put("title", Map.of("text", "顾客饮食偏好分布", "left", "center"));
        echartsOption.put("tooltip", Map.of("trigger", "item"));
        echartsOption.put("series", List.of(Map.of(
                "type", "pie",
                "radius", "55%",
                "data", pieData
        )));

        return GenerativeWidgetVO.builder()
                .id("widget_profile_pie_" + UUID.randomUUID().toString().substring(0, 8))
                .type("PIE_CHART")
                .title("偏好分布饼图")
                .echartsOption(echartsOption)
                .build();
    }
}
