package com.example.foodrecommend.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "顾客就餐评价提交请求DTO")
public class CustomerReviewSubmitRequest implements Serializable {

    private static final long serialVersionUID = 1L;

    @Schema(description = "关联订单ID（通知事件ID）", example = "1001")
    private Long orderId;

    @Schema(description = "就餐会话ID", example = "dining_sess_20260917_001")
    @NotBlank(message = "就餐会话ID不能为空")
    @Size(max = 64, message = "会话ID长度不能超过64字符")
    private String sessionId;

    @Schema(description = "门店ID", example = "1")
    @NotNull(message = "门店ID不能为空")
    private Long storeId;

    @Schema(description = "餐桌ID（可选，可由orderId推导）", example = "5")
    private Long tableId;

    @Schema(description = "餐桌号快照（可选）", example = "A01")
    private String tableNumber;

    @Schema(description = "顾客OpenID（可选）", example = "wx_user_openid_12345")
    @Size(max = 64, message = "OpenID长度不能超过64字符")
    private String openid;

    @Schema(description = "总体就餐评分（1-5星）", example = "5")
    @Min(value = 1, message = "总体就餐评分最低为1星")
    @Max(value = 5, message = "总体就餐评分最高为5星")
    private Integer overallRating;

    @Schema(description = "服务评分（1-5星）", example = "5")
    @Min(value = 1, message = "服务评分最低为1星")
    @Max(value = 5, message = "服务评分最高为5星")
    private Integer serviceRating;

    @Schema(description = "菜品评价列表")
    @NotEmpty(message = "评价列表不能为空")
    @Size(min = 1, max = 20, message = "单次评价菜品数量须在1-20道之间")
    @Valid
    private List<DishReviewItemDTO> reviews;
}
