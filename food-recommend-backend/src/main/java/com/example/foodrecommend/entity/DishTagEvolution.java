package com.example.foodrecommend.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 菜品动态标签演化画像实体
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@TableName("dish_tag_evolution")
public class DishTagEvolution {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long dishId;
    private Long tagId;
    private String tagName;
    private String category;
    private Integer polarity;
    /** 历史累计提及次数 */
    private Integer rawCount;
    /** 正向评价提及次数 */
    private Integer positiveCount;
    /** 负向评价提及次数 */
    private Integer negativeCount;
    /** 近7天提及次数 */
    @TableField("recent_7d_count")
    private Integer recent7dCount;
    /** 时间衰减动态综合权重 */
    private BigDecimal decayedWeight;
    /** 平均置信度 */
    private BigDecimal confidenceScore;
    /** 最近一次评价时间 */
    private LocalDateTime lastReviewTime;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;

    /**
     * 兼容别名获取最后计算时间
     */
    public LocalDateTime getLastCalculatedAt() {
        return updateTime != null ? updateTime : createTime;
    }
}
