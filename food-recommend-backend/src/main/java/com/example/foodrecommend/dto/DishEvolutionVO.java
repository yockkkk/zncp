package com.example.foodrecommend.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "菜品动态演化与标签画像VO")
public class DishEvolutionVO implements Serializable {

    private static final long serialVersionUID = 1L;

    @Schema(description = "菜品ID", example = "101")
    private Long dishId;

    @Schema(description = "菜品名称", example = "小炒黄牛肉")
    private String dishName;

    @Schema(description = "分类", example = "热菜")
    private String category;

    @Schema(description = "演化状态: ACCUMULATING | ACTIVE", example = "ACTIVE")
    private String status;

    @Schema(description = "总评价数", example = "18")
    private Long totalReviews;

    @Schema(description = "是否处于冷启动反馈积累阶段（<3条）", example = "false")
    private Boolean accumulating;

    @Schema(description = "状态中文提示", example = "已建立动态风味画像")
    private String accumulatingStatusText;

    @Schema(description = "综合平均评分", example = "4.6")
    private Double averageRating;

    @Schema(description = "最近计算演化时间")
    private LocalDateTime lastCalculatedAt;

    @Schema(description = "动态风味标签列表（按半衰期衰减权重倒序）")
    private List<DishTagVO> tags;

    @Schema(description = "前端阶段别名: ACCUMULATING | ACTIVE", example = "ACTIVE")
    private String stage;

    @Schema(description = "前端标签列表别名")
    private List<DishTagVO> evolvedTags;

    @Schema(description = "当前未解决的品质异常告警数", example = "0")
    private Integer anomalyWarningCount;

    public String getStage() {
        return stage != null ? stage : status;
    }

    public List<DishTagVO> getEvolvedTags() {
        return evolvedTags != null ? evolvedTags : tags;
    }
}
