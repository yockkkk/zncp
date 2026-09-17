package com.example.foodrecommend.dto.copilot;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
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
public class CustomerDishReturnRequest implements Serializable {
    private static final long serialVersionUID = 1L;

    @NotBlank(message = "sessionId 不能为空")
    private String sessionId;

    @NotNull(message = "storeId 不能为空")
    private Long storeId;

    private Long tableId;
    private String tableNumber;

    @NotNull(message = "orderId 不能为空")
    private Long orderId;

    @NotNull(message = "dishId 不能为空")
    private Long dishId;

    private String dishName;

    @NotNull(message = "退菜份数不能为空")
    @Min(value = 1, message = "退菜份数至少为 1")
    private Integer quantity;

    private BigDecimal refundAmount;
    private String reason;
}
