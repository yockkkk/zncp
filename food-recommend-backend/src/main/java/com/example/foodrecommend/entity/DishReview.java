package com.example.foodrecommend.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 顾客就餐后菜品评价实体
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@TableName("dish_review")
public class DishReview {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String sessionId;
    private Long orderId;
    private Long storeId;
    private Long tableId;
    private String openid;
    private Long dishId;
    private Integer rating;
    /** 总体就餐评分 1-5 */
    private Integer overallRating;
    /** 服务评分 1-5 */
    private Integer serviceRating;
    private String content;
    /** 审核/降噪状态：PENDING(待处理) / APPROVED(通过) / REJECTED(过滤拦截) */
    private String auditStatus;
    /** 反馈类型：CULINARY(菜品烹饪) / SERVICE(服务) / ENVIRONMENT(环境) / HYBRID(混合) / SPAM(垃圾广告) */
    private String feedbackType;
    /** 降噪拦截原因 */
    private String filteredReason;
    /** 去噪清洗后纯菜品评价内容 */
    private String cleanedContent;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
