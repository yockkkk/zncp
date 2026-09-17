package com.example.foodrecommend.dto.copilot;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "桌台催单请求")
public class RushOrderRequest implements Serializable {
    private static final long serialVersionUID = 1L;

    @Schema(description = "门店ID", example = "1")
    @Builder.Default
    private Long storeId = 1L;

    @Schema(description = "桌位ID（与tableNumber二选一）", example = "3")
    private Long tableId;

    @Schema(description = "桌号（如 A03、3号桌）", example = "A03")
    private String tableNumber;

    @Schema(description = "指定催单的订单ID（可选，为空则催全桌所有未上菜品）", example = "65")
    private Long orderId;

    @Schema(description = "催单原因备注", example = "顾客催促快点上菜")
    private String reason;
}
