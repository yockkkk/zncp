package com.example.foodrecommend.agent.bi.model;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.time.LocalDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "动态时间解析结果 VO")
public class ParsedDateRange implements Serializable {
    private static final long serialVersionUID = 1L;

    @Schema(description = "时间范围类型")
    private DateRangeType type;

    @Schema(description = "可读标签", example = "最近30天")
    private String label;

    @Schema(description = "起始日期字符串 (YYYY-MM-DD)", example = "2026-08-22")
    private String startDateStr;

    @Schema(description = "结束日期字符串 (YYYY-MM-DD)", example = "2026-09-20")
    private String endDateStr;

    @Schema(description = "起始绝对时间")
    private LocalDateTime startDateTime;

    @Schema(description = "结束绝对时间")
    private LocalDateTime endDateTime;
}
