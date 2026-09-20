package com.example.foodrecommend.agent.bi.model;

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
@Schema(description = "DataQueryAgent 执行结果结构体")
public class DataQueryResultVO implements Serializable {
    private static final long serialVersionUID = 1L;

    @Schema(description = "识别出的查询意图")
    private DataQueryIntent intent;

    @Schema(description = "动态解析的时间范围")
    private ParsedDateRange dateRange;

    @Schema(description = "用户原始自然语言提问")
    private String rawQuery;

    @Schema(description = "提取的目标实体标识代码", example = "pork")
    private String targetEntity;

    @Schema(description = "目标实体中文展示名", example = "猪肉")
    private String targetDisplayName;

    @Schema(description = "底层工具真实返回的结构化数据集")
    private Object rawDataset;

    @Schema(description = "匹配到的真实业务记录条数", example = "31")
    private Integer recordCount;

    @Schema(description = "系统中是否有足够真实数据支撑结论", example = "true")
    private Boolean hasEnoughData;

    @Schema(description = "查询执行真实耗时 (毫秒)", example = "18")
    private Long executionDurationMs;

    @Schema(description = "查询语义摘要")
    private String querySummary;
}
