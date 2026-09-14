package com.example.foodrecommend.dto;

import lombok.Data;

import java.util.List;

@Data
public class WaiterRecommendationEventDTO {
    private String type;
    private Long storeId;
    private Long tableId;
    private String tableNumber;
    private String sessionId;
    private Long recordId;
    private TagInputDTO customerProfile;
    private String script;
    private List<RecommendDishDTO> dishes;
    /** 顾客自助点单已确认的菜品明细（type=CUSTOMER_ORDER 时有值） */
    private List<CustomerOrderItemDTO> items;
    /** 订单 ID (对应 waiter_notification_event id) */
    private Long orderId;
    /** 订单状态：PENDING, CONFIRMED, SERVED, CANCELLED */
    private String status;
    /** 接单服务员ID */
    private Long waiterId;
    private Integer totalQuantity;
    private java.math.BigDecimal totalAmount;
    private String createTime;
}
