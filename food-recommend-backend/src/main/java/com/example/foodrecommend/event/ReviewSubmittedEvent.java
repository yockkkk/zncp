package com.example.foodrecommend.event;

import com.example.foodrecommend.dto.DishReviewTagDTO;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 顾客就餐评价提交事件
 * 由 CustomerReviewController 发布，异步由 DishEvolutionEventListener 处理
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ReviewSubmittedEvent implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 评价批次追踪ID */
    private String batchId;

    /** 关联订单ID */
    private Long orderId;

    /** 就餐会话ID */
    private String sessionId;

    /** 门店ID */
    private Long storeId;

    /** 桌位ID */
    private Long tableId;

    /** 顾客微信OpenID（可选） */
    private String openid;

    /** 总体就餐评分 */
    private Integer overallRating;

    /** 服务评分 */
    private Integer serviceRating;

    /** 提交时间 */
    private LocalDateTime submittedAt;

    /** 包含的各菜品评价条目 */
    private List<ReviewItemEventPayload> items;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ReviewItemEventPayload implements Serializable {
        private static final long serialVersionUID = 1L;

        /** 持久化生成的 dish_review 主键ID */
        private Long reviewId;

        /** 菜品ID */
        private Long dishId;

        /** 评分 1-5 */
        private Integer rating;

        /** 评价内容 */
        private String content;

        /** 顾客勾选的标签列表（可选） */
        private List<DishReviewTagDTO> tags;
    }
}
