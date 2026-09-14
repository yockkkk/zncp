package com.example.foodrecommend.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

/**
 * 顾客点单提交结果（同步回顾客端，并据此通知服务员）
 */
@Data
public class CustomerOrderSubmitResponse {
    private String sessionId;
    private Long recordId;
    /** 菜品种数 */
    private Integer itemCount;
    /** 总份数 */
    private Integer totalQuantity;
    private BigDecimal totalAmount;
    private List<CustomerOrderItemDTO> items;
}
