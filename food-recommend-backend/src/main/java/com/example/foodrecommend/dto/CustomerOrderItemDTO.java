package com.example.foodrecommend.dto;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 顾客确认点单的条目（同时用于：提交响应 + 推送给服务员的事件载荷）
 */
@Data
public class CustomerOrderItemDTO {
    private Long dishId;
    private String name;
    private BigDecimal price;
    private Integer quantity;
}
