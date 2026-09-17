package com.example.foodrecommend.dto.copilot;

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
@Schema(description = "热销菜品排行VO")
public class TopDishesVO implements Serializable {
    private static final long serialVersionUID = 1L;

    private Integer totalTopCount;
    private BigDecimal totalTopGrossAmount;
    private List<DishSalesMetricVO> items;
}
