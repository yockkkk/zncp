package com.example.foodrecommend.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.math.BigDecimal;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "管理端订单异常溯源与消费明细VO")
public class OwnerOrderTraceVO implements Serializable {
    private static final long serialVersionUID = 1L;

    @Schema(description = "订单/事件ID", example = "1001")
    private Long orderId;

    @Schema(description = "点单批次号", example = "1")
    private Integer batchNumber;

    @Schema(description = "就餐会话ID (6大溯源核心)", example = "dining_sess_001")
    private String sessionId;

    @Schema(description = "门店ID", example = "1")
    private Long storeId;

    @Schema(description = "餐桌ID", example = "3")
    private Long tableId;

    @Schema(description = "餐桌号", example = "A01")
    private String tableNumber;

    @Schema(description = "就餐人数", example = "4")
    private Integer partySize;

    @Schema(description = "顾客OpenID", example = "wx_user_openid_12345")
    private String openid;

    @Schema(description = "顾客昵称/姓名", example = "微信顾客")
    private String customerName;

    @Schema(description = "顾客联系电话", example = "13800000001")
    private String customerPhone;

    @Schema(description = "订单状态: PENDING/CONFIRMED/SERVED/COMPLETED/PAID/CANCELLED", example = "PAID")
    private String status;

    @Schema(description = "订单总额", example = "168.00")
    private BigDecimal totalAmount;

    @Schema(description = "下单时间", example = "2026-09-20 01:30:00")
    private String createTime;

    @Schema(description = "菜品明细清单")
    private List<CustomerOrderItemDTO> items;

    @Schema(description = "是否已评价", example = "true")
    private Boolean hasReviewed;

    @Schema(description = "评价综合评分", example = "5")
    private Integer overallRating;

    @Schema(description = "评价服务评分", example = "5")
    private Integer serviceRating;

    @Schema(description = "评价详情与菜品口碑标签")
    private CustomerOrderReviewDetailDTO reviewDetail;
}
