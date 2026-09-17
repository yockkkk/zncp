package com.example.foodrecommend.dto.copilot;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.math.BigDecimal;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "退菜审核响应结果")
public class DishReturnAuditVO implements Serializable {
    private static final long serialVersionUID = 1L;

    private String requestId;
    private Long orderId;
    private Long dishId;
    private String dishName;
    private Integer quantity;
    private Boolean approved;
    private BigDecimal refundAmount;
    private String auditReason;
    private String newOrderStatus;
    private String auditTime;
    private String message;
}
