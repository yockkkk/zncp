package com.example.foodrecommend.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 推荐反馈实体
 */
@Data
@TableName("recommendation_feedback")
public class RecommendationFeedback {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long recordId;
    private Long waiterId;
    /** 来源标记：CUSTOMER_SELF 顾客扫码自助 / WAITER_VOICE 服务员代客语音推荐 */
    private String sourceType;
    private Long adoptedDishId;
    private Integer quantity;
    private Integer rating;
    private String note;
    /** 状态：PENDING / CONFIRMED / CANCELLED */
    private String status;
    private LocalDateTime createTime;
}
