package com.example.foodrecommend.model.bi;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.math.BigDecimal;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "单品菜品出餐明细 VO")
public class DishConsumptionDetailVO implements Serializable {
    private static final long serialVersionUID = 1L;

    @Schema(description = "菜品ID")
    private Long dishId;

    @Schema(description = "菜品名称")
    private String dishName;

    @Schema(description = "出餐份数")
    private Long servings;

    @Schema(description = "单价")
    private BigDecimal price;

    @Schema(description = "销售总额")
    private BigDecimal totalAmount;

    @Schema(description = "菜品分类")
    private String category;

    public Long getOrderCount() { return servings; }
}
