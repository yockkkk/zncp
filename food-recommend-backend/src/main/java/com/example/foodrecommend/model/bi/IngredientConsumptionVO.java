package com.example.foodrecommend.model.bi;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.math.BigDecimal;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "食材出餐消耗统计 VO")
public class IngredientConsumptionVO implements Serializable {
    private static final long serialVersionUID = 1L;

    @Schema(description = "食材标识代码", example = "pork")
    private String ingredientKey;

    @Schema(description = "食材显示名称", example = "猪肉")
    private String ingredientDisplayName;

    @Schema(description = "含该食材菜品累计出餐份数", example = "34")
    private Long totalServings;

    @Schema(description = "关联点单明细行数", example = "31")
    private Long orderLineCount;

    @Schema(description = "点过含该食材菜品的就餐桌次/批次数", example = "28")
    private Long sessionCount;

    @Schema(description = "食用过含该食材菜品的就餐人次（关联就餐批次人数去重求和）", example = "28")
    private Long estimatedDiners;

    @Schema(description = "涉及菜品种类数", example = "5")
    private Integer distinctDishCount;

    @Schema(description = "菜品出餐明细列表")
    private List<DishConsumptionDetailVO> dishDetails;

    @Schema(description = "理论估算原料消耗量 (kg)，按标准配方估算", example = "5.1")
    private BigDecimal estimatedIngredientGrams;

    @Schema(description = "数据类型：ACTUAL (实际流水) | ESTIMATED (理论配方估算)", example = "ACTUAL")
    private String dataType;

    @Schema(description = "统计时间区间", example = "全部历史")
    private String timeRange;

    @Schema(description = "是否有足够真实数据支撑", example = "true")
    private Boolean hasEnoughData;

    @Schema(description = "业务语义说明（R6口径规范）")
    private String semanticNote;

    public List<DishConsumptionDetailVO> getDishes() { return dishDetails; }
}
