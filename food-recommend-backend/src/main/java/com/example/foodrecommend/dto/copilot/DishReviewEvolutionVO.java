package com.example.foodrecommend.dto.copilot;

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
@Schema(description = "菜品评价与口碑演化VO")
public class DishReviewEvolutionVO implements Serializable {
    private static final long serialVersionUID = 1L;

    private Integer totalDishesAnalyzed;
    private List<DishEvolutionDetailVO> dishes;
}
