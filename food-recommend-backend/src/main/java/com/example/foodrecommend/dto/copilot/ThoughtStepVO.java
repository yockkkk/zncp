package com.example.foodrecommend.dto.copilot;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "思考与工具执行步骤VO")
public class ThoughtStepVO implements Serializable {
    private static final long serialVersionUID = 1L;

    @Schema(description = "步骤序号，从1递增", example = "1")
    private Integer step;

    @Schema(description = "步骤标题", example = "意图解析与分析规划")
    private String title;

    @Schema(description = "步骤执行说明", example = "识别出双重分析诉求：1. 近期热销菜品排行榜；2. 菜品新增评价与口碑演化动态")
    private String description;

    @Schema(description = "调用的语义工具名称（非工具步骤为null）", example = "query_top_dishes_by_sales")
    private String toolName;

    @Schema(description = "工具入参快照")
    private Map<String, Object> toolArguments;

    @Schema(description = "工具执行耗时（毫秒）", example = "12")
    private Long executionDurationMs;

    @Schema(description = "步骤状态: SUCCESS | FAILED", example = "SUCCESS")
    private String status;
}
