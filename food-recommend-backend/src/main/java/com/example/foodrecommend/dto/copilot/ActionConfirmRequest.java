package com.example.foodrecommend.dto.copilot;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * 待确认动作的确认 / 取消请求。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "动作确认/取消请求")
public class ActionConfirmRequest implements Serializable {
    private static final long serialVersionUID = 1L;

    @NotBlank(message = "actionId 不能为空")
    @Schema(description = "待确认动作ID", example = "act_20260922_ab12cd")
    private String actionId;

    @Schema(description = "门店ID，默认1", example = "1")
    @Builder.Default
    private Long storeId = 1L;
}
