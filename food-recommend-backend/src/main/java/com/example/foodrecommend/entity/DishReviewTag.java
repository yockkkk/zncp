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
 * 评价抽取规范标签明细关联实体
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@TableName("dish_review_tag")
public class DishReviewTag {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long reviewId;
    private Long dishId;
    private Long tagId;
    private String tagName;
    private String category;
    private Integer polarity;
    /** 置信度：0.000 ~ 1.000 */
    private BigDecimal confidence;
    /** 证据片段 */
    private String snippet;
    private LocalDateTime createTime;
}
