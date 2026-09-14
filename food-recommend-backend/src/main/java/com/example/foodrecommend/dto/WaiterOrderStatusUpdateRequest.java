package com.example.foodrecommend.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/**
 * 服务员更新点单状态请求
 */
@Data
public class WaiterOrderStatusUpdateRequest {
    @NotBlank(message = "状态不能为空")
    private String status; // CONFIRMED, SERVED, CANCELLED
}
