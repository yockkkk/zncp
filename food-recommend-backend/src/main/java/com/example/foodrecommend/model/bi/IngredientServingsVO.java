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
@Schema(description = "食材关联出餐排名项 VO")
public class IngredientServingsVO implements Serializable {
    private static final long serialVersionUID = 1L;

    @Schema(description = "食材代码", example = "chicken")
    private String ingredientKey;

    @Schema(description = "食材显示名称", example = "鸡肉")
    private String ingredientDisplayName;

    @Schema(description = "出餐总份数", example = "57")
    private Long totalServings;

    @Schema(description = "涉及菜品种类数", example = "6")
    private Integer dishCount;

    @Schema(description = "销售份额占比 (%)", example = "38.5")
    private Double salesSharePercent;

    @Schema(description = "关联代表菜品名称列表")
    private List<String> topDishes;
}
