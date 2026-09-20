package com.example.foodrecommend.agent.bi.model;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "BI 数据查询语义意图枚举")
public enum DataQueryIntent {
    /** 食材与单品出餐消耗查询 (Case 1 猪肉, Case 2 番茄, Case 6 排行, Case 8 无数据) */
    INGREDIENT_QUERY,

    /** 就餐人数与日均客流严谨统计 (Case 3) */
    HEADCOUNT_QUERY,

    /** 每日就餐人次走势与时间序列 (Case 4, Case 7) */
    TREND_QUERY,

    /** 顾客群体全局画像分布 (Case 5) */
    PROFILE_QUERY,

    /** 营业额与销售实收统计 */
    REVENUE_QUERY,

    /** 餐桌翻台率与周转效率 */
    TURNOVER_QUERY,

    /** 无法识别或通用经营咨询 */
    UNKNOWN
}
