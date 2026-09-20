package com.example.foodrecommend.model.bi;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "就餐人数与客流统计 VO")
public class DiningHeadcountStatsVO implements Serializable {
    private static final long serialVersionUID = 1L;

    @Schema(description = "累计就餐总人次 (SUM(party_size))", example = "85")
    private Long totalHeadcount;

    @Schema(description = "累计接待就餐批次/桌数", example = "48")
    private Long totalSessions;

    @Schema(description = "有效营业就餐天数 (COUNT(DISTINCT DATE))", example = "3")
    private Integer validDaysCount;

    @Schema(description = "平均每日就餐人数 (totalHeadcount / validDaysCount)", example = "28.33")
    private Double averageHeadcountPerDay;

    @Schema(description = "平均每桌/每批次就餐人数 (totalHeadcount / totalSessions)", example = "1.77")
    private Double averageHeadcountPerSession;

    @Schema(description = "每日就餐趋势明细")
    private List<DailyDiningTrendVO> dailyTrend;

    @Schema(description = "统计时间区间", example = "最近30天")
    private String timeRange;

    @Schema(description = "计算公式说明（严格可追溯）", example = "平均每日就餐人数 = 有效就餐日期人数总和 (85人) / 有效就餐天数 (3天) = 28.33 人/天")
    private String formulaDescription;

    @Schema(description = "是否有足够真实数据支撑", example = "true")
    private Boolean hasEnoughData;
}
