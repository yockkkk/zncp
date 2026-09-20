package com.example.foodrecommend.dto.copilot;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.List;
import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "餐桌翻台率与周转分析 VO")
public class TableTurnoverVO implements Serializable {
    private static final long serialVersionUID = 1L;

    @Schema(description = "门店ID")
    private Long storeId;

    @Schema(description = "总餐桌数")
    private Integer totalTables;

    @Schema(description = "就餐会话总数")
    private Integer totalSessions;

    @Schema(description = "综合翻台率（次/天）", example = "2.8")
    private Double turnoverRate;

    @Schema(description = "平均用餐时长（分钟）", example = "58")
    private Integer averageDiningMinutes;

    @Schema(description = "高峰用餐时段", example = "18:00 - 20:30")
    private String peakTimeWindow;

    @Schema(description = "每日翻台率走势数据点 (日期 -> 翻台率)")
    private List<Map<String, Object>> dailyTrend;
}
