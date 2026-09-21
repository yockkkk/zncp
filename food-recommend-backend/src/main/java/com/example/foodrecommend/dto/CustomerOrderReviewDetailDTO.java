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
@Schema(description = "顾客订单评价详情DTO（用于【查看我的评价】）")
public class CustomerOrderReviewDetailDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    @Schema(description = "是否已评价", example = "true")
    private Boolean reviewed;

    @Schema(description = "是否已评价（别名）", example = "true")
    private Boolean hasReviewed;

    @Schema(description = "关联订单ID", example = "1001")
    private Long orderId;

    @Schema(description = "就餐会话ID", example = "dining_sess_001")
    private String sessionId;

    @Schema(description = "门店ID", example = "1")
    private Long storeId;

    @Schema(description = "餐桌桌号", example = "A01")
    private String tableNumber;

    @Schema(description = "顾客OpenID", example = "wx_user_123")
    private String openid;

    @Schema(description = "总体就餐评分（1-5星）", example = "5")
    private Integer overallRating;

    @Schema(description = "服务评分（1-5星）", example = "5")
    private Integer serviceRating;

    @Schema(description = "评价提交时间", example = "2026-09-20 02:00:00")
    private String createTime;

    @Schema(description = "各菜品评价列表")
    private List<CustomerDishReviewDetailItemDTO> dishReviews;

    public List<CustomerDishReviewDetailItemDTO> getReviews() {
        return dishReviews;
    }

    public void setReviews(List<CustomerDishReviewDetailItemDTO> reviews) {
        this.dishReviews = reviews;
    }

    public static CustomerOrderReviewDetailDTO notReviewed(
            Long orderId, String sessionId, Long storeId, String tableNumber, String openid) {
        CustomerOrderReviewDetailDTO dto = new CustomerOrderReviewDetailDTO();
        dto.setReviewed(false);
        dto.setHasReviewed(false);
        dto.setOrderId(orderId);
        dto.setSessionId(sessionId);
        dto.setStoreId(storeId);
        dto.setTableNumber(tableNumber != null ? tableNumber : "");
        dto.setOpenid(openid);
        dto.setOverallRating(null);
        dto.setServiceRating(null);
        dto.setCreateTime(null);
        dto.setDishReviews(java.util.Collections.emptyList());
        return dto;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @Schema(description = "单道菜品评价明细条目")
    public static class CustomerDishReviewDetailItemDTO implements Serializable {
        private static final long serialVersionUID = 1L;

        @Schema(description = "评价记录ID", example = "101")
        private Long reviewId;

        @Schema(description = "菜品ID", example = "11")
        private Long dishId;

        @Schema(description = "菜品名称", example = "招牌红烧肉")
        private String dishName;

        @Schema(description = "菜品图片URL", example = "https://...")
        private String dishImageUrl;

        @Schema(description = "菜品评分（1-5星）", example = "5")
        private Integer rating;

        @Schema(description = "评价文本", example = "肉质鲜嫩软烂，微甜适口！")
        private String content;

        @Schema(description = "评价文本别名(comment)", example = "肉质鲜嫩软烂，微甜适口！")
        private String comment;

        @Schema(description = "标签列表")
        private List<DishReviewTagDTO> tags;
    }
}
