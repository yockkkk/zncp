package com.example.foodrecommend.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.math.BigDecimal;
import java.util.List;

/**
 * 顾客端消费记录（历史订单）返回 DTO
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class CustomerOrderHistoryDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    /** 订单/事件 ID */
    private Long orderId;

    /** 点单批次号 (1, 2, ...) */
    private Integer batchNumber;

    /** 关联就餐会话ID（用于补缴与就餐溯源） */
    private String sessionId;

    /** 餐桌ID */
    private Long tableId;

    /** 就餐桌号 (如 A01) */
    private String tableNumber;

    /** 就餐人数 (1-10) */
    private Integer partySize;

    /** 下单时间 (格式: yyyy-MM-dd HH:mm:ss) */
    private String createTime;

    /** 本单消费总金额 */
    private BigDecimal totalAmount;

    /** 订单状态: PENDING, CONFIRMED, SERVED, COMPLETED, PAID */
    private String status;

    /** 支付状态: UNPAID(待支付), PAID(已支付/已结账), ABNORMAL_CLEARED(异常清台挂账) */
    private String paymentStatus;

    /** 支付方式: WECHAT */
    private String payMethod;

    /** 是否已对本单完成评价 */
    private Boolean hasReviewed;

    /** 菜品明细清单 */
    private List<CustomerOrderItemDTO> items;
}
