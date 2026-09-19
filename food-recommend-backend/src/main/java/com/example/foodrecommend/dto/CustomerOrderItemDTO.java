package com.example.foodrecommend.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;

import java.math.BigDecimal;

/**
 * 顾客确认点单的条目（同时用于：提交响应 + 推送给服务员的事件载荷 + 历史订单菜品明细）
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class CustomerOrderItemDTO {
    private Long dishId;
    private String name;
    private String dishName;
    private BigDecimal price;
    private Integer quantity;
    private String imageUrl;

    public String getDishName() {
        return dishName != null ? dishName : name;
    }

    public String getName() {
        return name != null ? name : dishName;
    }

    public void setDishName(String dishName) {
        this.dishName = dishName;
        if (this.name == null) {
            this.name = dishName;
        }
    }

    public void setName(String name) {
        this.name = name;
        if (this.dishName == null) {
            this.dishName = name;
        }
    }
}

