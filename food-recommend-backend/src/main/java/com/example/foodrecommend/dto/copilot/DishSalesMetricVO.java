package com.example.foodrecommend.dto.copilot;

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
@Schema(description = "菜品销售指标VO")
public class DishSalesMetricVO implements Serializable {
    private static final long serialVersionUID = 1L;

    private Integer rank;
    private Long dishId;
    private String dishName;
    private String category;
    private BigDecimal price;
    private Long salesCount;
    private BigDecimal grossAmount;
    private Double salesSharePercent;
}
