package com.example.foodrecommend.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 菜品异常监测与主厨调优建议实体
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@TableName("dish_anomaly_log")
public class DishAnomalyLog {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long storeId;
    private Long dishId;
    private String dishName;
    /** 异常类型：NEGATIVE_SURGE(负向激增) / RATING_PLUNGE(评分骤降) / TASTE_DRIFT(口味偏离) / CRITICAL_QUALITY(严重品质) */
    private String anomalyType;
    /** 告警严重度：LOW / MEDIUM / HIGH / CRITICAL */
    private String severity;
    /** 指标名称（如 negative_tag_ratio, rating_drop） */
    private String metricName;
    /** 触发时指标数值 */
    private BigDecimal metricValue;
    /** 告警阈值 */
    private BigDecimal thresholdValue;
    /** 告警触发原因详情 */
    private String triggerReason;
    /** 主厨调优改进建议 */
    private String chefRecommendation;
    /** 状态：UNRESOLVED(待处理) / RESOLVED(已优化) / IGNORED(已忽略) */
    private String status;
    private Long resolvedBy;
    private String resolutionNote;
    private LocalDateTime createTime;
    private LocalDateTime resolveTime;

    /** 辅助兼容 getter / setter */
    public Integer getIsResolved() {
        return "RESOLVED".equalsIgnoreCase(status) ? 1 : 0;
    }

    public void setIsResolved(Integer isResolved) {
        if (isResolved != null && isResolved == 1) {
            this.status = "RESOLVED";
        } else {
            this.status = "UNRESOLVED";
        }
    }

    public LocalDateTime getResolvedAt() {
        return resolveTime;
    }

    public void setResolvedAt(LocalDateTime resolvedAt) {
        this.resolveTime = resolvedAt;
    }

    public String getResolutionNotes() {
        return resolutionNote;
    }

    public void setResolutionNotes(String notes) {
        this.resolutionNote = notes;
    }

    public String getChefAdvisory() {
        return chefRecommendation;
    }

    public String getSummary() {
        return triggerReason;
    }

    public String getTriggerMetric() {
        return metricName;
    }

    public Double getCurrentValue() {
        return metricValue != null ? metricValue.doubleValue() : null;
    }

    public Double getThresholdValueDouble() {
        return thresholdValue != null ? thresholdValue.doubleValue() : null;
    }
}
