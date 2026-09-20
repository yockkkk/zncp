package com.example.foodrecommend.agent.bi.model;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "动态时间区间类型")
public enum DateRangeType {
    TODAY("今天"),
    YESTERDAY("昨天"),
    LAST_7_DAYS("最近7天"),
    LAST_30_DAYS("最近30天"),
    ALL_TIME("全部历史"),
    CUSTOM("自定义区间");

    private final String description;

    DateRangeType(String description) {
        this.description = description;
    }

    public String getDescription() {
        return description;
    }
}
