package com.example.foodrecommend.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 服务员端点单通知与记录 DTO
 */
@Data
public class WaiterOrderDTO {
    /** 通知事件 ID / 订单 ID */
    private Long id;
    private Long storeId;
    private Long tableId;
    private String tableNumber;
    private String sessionId;
    /** 就餐人数 (1-10) */
    private Integer partySize;
    /** 下单顾客 OpenID */
    private String openid;
    /** 点单批次号 (1, 2, ...) */
    private Integer batchNumber;
    private Long recordId;
    /** 菜品明细 */
    private List<CustomerOrderItemDTO> items;
    /** 菜品种类总数 */
    private Integer itemCount;
    /** 菜品总份数 */
    private Integer totalQuantity;
    /** 总金额 */
    private BigDecimal totalAmount;
    /** 订单状态：PENDING(待备菜), CONFIRMED(制作中/已接单), SERVED(已上菜), CANCELLED(已取消) */
    private String status;
    /** 支付状态：UNPAID(待支付), PAID(已结账/已支付), ABNORMAL_CLEARED(异常清台挂账) */
    private String paymentStatus;
    /** 支付方式：WECHAT */
    private String payMethod;
    /** 支付时间 */
    private String paidTime;
    /** 接单服务员ID */
    private Long waiterId;
    /** 事件类型 */
    private String eventType;
    /** 下单时间 */
    private LocalDateTime createTime;
}
