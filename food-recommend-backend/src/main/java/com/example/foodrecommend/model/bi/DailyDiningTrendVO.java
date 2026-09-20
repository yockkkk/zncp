package com.example.foodrecommend.model.bi;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "每日就餐趋势数据点 VO")
public class DailyDiningTrendVO implements Serializable {
    private static final long serialVersionUID = 1L;

    @Schema(description = "就餐日期 (YYYY-MM-DD)", example = "2026-09-13")
    private String diningDate;

    @Schema(description = "当天累计就餐人数", example = "48")
    private Integer totalHeadcount;

    @Schema(description = "当天就餐批次/桌数", example = "16")
    private Integer sessionCount;

    @Schema(description = "平均每桌人数", example = "3.0")
    private Double averagePartySize;

    public String getDate() { return diningDate; }
    public Long getHeadcount() { return totalHeadcount != null ? totalHeadcount.longValue() : 0L; }
}
