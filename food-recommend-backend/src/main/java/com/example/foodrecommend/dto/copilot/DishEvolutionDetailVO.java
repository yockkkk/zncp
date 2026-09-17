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
@Schema(description = "菜品风味评价演化详情VO")
public class DishEvolutionDetailVO implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long dishId;
    private String dishName;
    private String category;
    private String status;                  // ACCUMULATING | ACTIVE
    private Boolean accumulating;           // true if < 3 reviews
    private String accumulatingStatusText;
    private Long totalReviews;
    private Double averageRating;
    private List<TagPillVO> dynamicTags;
    private Integer anomalyCount;
    private List<ReviewSnippetVO> recentReviews;
}
