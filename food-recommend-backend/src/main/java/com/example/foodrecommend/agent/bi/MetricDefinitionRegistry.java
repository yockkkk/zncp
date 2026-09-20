package com.example.foodrecommend.agent.bi;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * R7 统一指标定义注册机制 (Metric Definition Registry)
 * 集中管理系统指标元数据，杜绝各 Agent 自行编造指标口径与语义
 */
public class MetricDefinitionRegistry {

    private static final Map<String, MetricDefinition> REGISTRY = new ConcurrentHashMap<>();

    static {
        register(MetricDefinition.builder()
                .metricCode("INGREDIENT_DISH_SERVINGS")
                .metricName("食材关联菜品出餐份数")
                .displayName("食材关联菜品出餐份数")
                .definition("系统中配料表命中指定食材标签或菜名包含关键词的菜品累计出餐/订单份数")
                .sourceTables("dish, recommendation_feedback")
                .unit("份")
                .dataType("ACTUAL")
                .build());

        register(MetricDefinition.builder()
                .metricCode("INGREDIENT_DINERS_COUNT")
                .metricName("食材关联就餐人数")
                .displayName("食材关联就餐人数")
                .definition("就餐期间点购过含指定食材菜品的顾客人数总和（基于dining_session.party_size）")
                .sourceTables("dish, recommendation_feedback, dining_session")
                .unit("人")
                .dataType("ACTUAL")
                .build());

        register(MetricDefinition.builder()
                .metricCode("AVERAGE_HEADCOUNT_PER_DAY")
                .metricName("日均就餐人数")
                .displayName("日均就餐人数")
                .definition("统计期内有效营业日期的就餐顾客总人数除以有效营业天数（有效就餐总人数 / 有效营业天数）")
                .sourceTables("dining_session")
                .unit("人/天")
                .dataType("CALCULATED")
                .build());

        register(MetricDefinition.builder()
                .metricCode("DAILY_HEADCOUNT_TREND")
                .metricName("每日就餐人数走势")
                .displayName("每日就餐人数走势")
                .definition("按自然日统计的实际就餐到店客流人次时间序列")
                .sourceTables("dining_session")
                .unit("人")
                .dataType("ACTUAL")
                .build());

        register(MetricDefinition.builder()
                .metricCode("ALL_INGREDIENTS_RANKING")
                .metricName("全食材出餐排行榜")
                .displayName("全食材出餐排行榜")
                .definition("系统中主要核心食材（鸡肉、蛋类、猪肉、鱼类、虾类、牛肉等）关联菜品累计出餐总量降序排名")
                .sourceTables("dish, recommendation_feedback")
                .unit("份")
                .dataType("ACTUAL")
                .build());

        register(MetricDefinition.builder()
                .metricCode("CUSTOMER_PROFILE_DISTRIBUTION")
                .metricName("顾客全局画像分布")
                .displayName("顾客全局画像分布")
                .definition("基于留存顾客全局偏好档案的饮食生活方式、偏好风味与过敏原忌口真实分布")
                .sourceTables("customer_global_profile")
                .unit("人")
                .dataType("ACTUAL")
                .build());

        register(MetricDefinition.builder()
                .metricCode("TABLE_TURNOVER_RATE")
                .metricName("餐桌翻台率")
                .displayName("餐桌翻台率")
                .definition("统计期内接待就餐会话总批次 / 店内有效餐桌总数")
                .sourceTables("dining_session, store_table")
                .unit("次/桌")
                .dataType("CALCULATED")
                .build());

        register(MetricDefinition.builder()
                .metricCode("STORE_GROSS_REVENUE")
                .metricName("全店出餐销售总额")
                .displayName("全店出餐销售总额")
                .definition("统计期内所有已出餐/已采纳订单项的商品标价累计流水金额")
                .sourceTables("recommendation_feedback, dish")
                .unit("元")
                .dataType("ACTUAL")
                .build());
    }

    public static void register(MetricDefinition def) {
        if (def != null && def.getMetricCode() != null) {
            REGISTRY.put(def.getMetricCode().toUpperCase(), def);
        }
    }

    public static MetricDefinition resolve(String metricCode) {
        if (metricCode == null) return null;
        return REGISTRY.get(metricCode.trim().toUpperCase());
    }
}
