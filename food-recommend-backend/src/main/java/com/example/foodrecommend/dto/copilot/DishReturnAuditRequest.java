package com.example.foodrecommend.dto.copilot;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "服务员退菜审核请求")
public class DishReturnAuditRequest implements Serializable {
    private static final long serialVersionUID = 1L;

    @Schema(description = "门店ID", example = "1")
    @Builder.Default
    private Long storeId = 1L;

    @Schema(description = "顾客退菜申请ID", example = "ret_1726558300000_65_10")
    private String requestId;

    @NotNull(message = "订单ID不能为空")
    @Schema(description = "订单ID", example = "65")
    private Long orderId;

    @NotNull(message = "菜品ID不能为空")
    @Schema(description = "待退菜品ID", example = "10")
    private Long dishId;

    @Schema(description = "退菜份数，默认1", example = "1")
    @Builder.Default
    private Integer quantity = 1;

    @NotNull(message = "审核结果不能为空")
    @Schema(description = "是否同意退菜: true=同意, false=拒绝", example = "true")
    private Boolean approved;

    @Schema(description = "审核原因或拒绝说明", example = "后厨尚未下锅，同意退菜")
    private String auditReason;

    @Schema(description = "审核服务员ID", example = "2")
    private Long waiterId;

    @Schema(description = "审核服务员姓名", example = "服务员阿强")
    private String waiterName;
}
