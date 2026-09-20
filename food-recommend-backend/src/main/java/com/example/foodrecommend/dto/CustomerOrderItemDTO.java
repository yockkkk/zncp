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
    private String specification;
    /**
     * 菜品单项流转状态: PENDING (待备菜) / COOKING (制作中) / READY (出餐完成/待传菜) / SERVED (已上桌) / RETURNED (已退菜)
     */
    private String dishStatus = "PENDING";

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

    public String getDishStatus() {
        return dishStatus != null && !dishStatus.trim().isEmpty() ? dishStatus : "PENDING";
    }
}
