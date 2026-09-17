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
@Schema(description = "菜品品质异常预警与后厨建议VO")
public class DishAnomalyVO implements Serializable {

    private static final long serialVersionUID = 1L;

    @Schema(description = "异常记录ID", example = "12")
    private Long id;

    @Schema(description = "门店ID", example = "1")
    private Long storeId;

    @Schema(description = "菜品ID", example = "103")
    private Long dishId;

    @Schema(description = "菜品名称", example = "清蒸鲈鱼")
    private String dishName;

    @Schema(description = "菜品分类", example = "热菜")
    private String category;

    @Schema(description = "异常类型: NEGATIVE_SURGE | RATING_PLUNGE | CRITICAL_QUALITY", example = "NEGATIVE_SURGE")
    private String anomalyType;

    @Schema(description = "严重等级: LOW | MEDIUM | HIGH | CRITICAL", example = "HIGH")
    private String severity;

    @Schema(description = "触发指标: negative_tag_ratio | rating_drop", example = "negative_tag_ratio")
    private String metricName;

    @Schema(description = "当前指标值", example = "57.1")
    private Double metricValue;

    @Schema(description = "触发阈值", example = "40.0")
    private Double thresholdValue;

    @Schema(description = "异常情况摘要", example = "近7天【太咸】负向标签占比激增至 57.1%（阈值 40.0%）")
    private String triggerReason;

    @Schema(description = "AI后厨改进建议（配方/火候/调味）", example = "建议后厨严控大火收汁时间，避免汤汁过度浓缩加重咸度")
    private String chefRecommendation;

    @Schema(description = "触发该告警的核心负向标签列表", example = "[\"太咸\", \"肉质发柴\"]")
    private List<String> negativeTags;

    @Schema(description = "处理状态: UNRESOLVED | RESOLVED", example = "UNRESOLVED")
    private String status;

    @Schema(description = "处理人用户ID")
    private Long resolvedBy;

    @Schema(description = "处理备注")
    private String resolutionNote;

    @Schema(description = "告警产生时间")
    private LocalDateTime createTime;

    @Schema(description = "解决时间")
    private LocalDateTime resolveTime;

    // --- 兼容别名方法，支持多端与不同测试用例属性访问 ---

    public String getSummary() {
        return triggerReason;
    }

    public String getChefAdvisory() {
        return chefRecommendation;
    }

    public String getTriggerMetric() {
        return metricName;
    }

    public Double getCurrentValue() {
        return metricValue;
    }

    public Boolean getIsResolved() {
        return "RESOLVED".equalsIgnoreCase(status);
    }

    public LocalDateTime getResolvedAt() {
        return resolveTime;
    }

    public LocalDateTime getCreatedAt() {
        return createTime;
    }
}
