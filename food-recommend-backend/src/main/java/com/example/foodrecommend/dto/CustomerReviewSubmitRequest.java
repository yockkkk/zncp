package com.example.foodrecommend.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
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

    @Schema(description = "就餐会话ID", example = "dining_sess_20260917_001")
    @NotBlank(message = "就餐会话ID不能为空")
    @Size(max = 64, message = "会话ID长度不能超过64字符")
    private String sessionId;

    @Schema(description = "门店ID", example = "1")
    @NotNull(message = "门店ID不能为空")
    private Long storeId;

    @Schema(description = "餐桌ID", example = "5")
    @NotNull(message = "餐桌ID不能为空")
    private Long tableId;

    @Schema(description = "顾客OpenID（可选）", example = "wx_user_openid_12345")
    @Size(max = 64, message = "OpenID长度不能超过64字符")
    private String openid;

    @Schema(description = "菜品评价列表")
    @NotEmpty(message = "评价列表不能为空")
    @Size(min = 1, max = 20, message = "单次评价菜品数量须在1-20道之间")
    @Valid
    private List<DishReviewItemDTO> reviews;
}
