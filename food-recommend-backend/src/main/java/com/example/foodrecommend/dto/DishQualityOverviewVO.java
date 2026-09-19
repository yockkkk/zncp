package com.example.foodrecommend.dto;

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
@Schema(description = "老板端菜品品质与自进化看板概览VO")
public class DishQualityOverviewVO implements Serializable {
    private static final long serialVersionUID = 1L;

    @Schema(description = "累计评价总数", example = "128")
    private Long totalReviews;

    @Schema(description = "全店综合好评率(%)", example = "95.5")
    private Double positiveRate;

    @Schema(description = "全店菜品平均星级", example = "4.7")
    private Double averageRating;

    @Schema(description = "待处理品质异常预警数", example = "2")
    private Long unresolvedAnomalyCount;

    @Schema(description = "好评榜单 Top 菜品")
    private List<DishQualityItemVO> topDishes;

    @Schema(description = "差评预警与待改良菜品")
    private List<DishQualityItemVO> warningDishes;

    @Schema(description = "近期未处理品质告警列表")
    private List<DishAnomalyVO> recentAnomalies;

    @Schema(description = "最新顾客评价与标签流水")
    private List<DishRecentReviewVO> recentReviews;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class DishQualityItemVO implements Serializable {
        private static final long serialVersionUID = 1L;
        private Long dishId;
        private String dishName;
        private Double averageRating;
        private Long reviewCount;
        private Double goodRate;
        private List<String> topTags;
        private String anomalyReason;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class DishRecentReviewVO implements Serializable {
        private static final long serialVersionUID = 1L;
        private Long reviewId;
        private Long orderId;
        private Long dishId;
        private String dishName;
        private Integer rating;
        private String content;
        private List<String> tags;
        private String createTime;
    }
}
