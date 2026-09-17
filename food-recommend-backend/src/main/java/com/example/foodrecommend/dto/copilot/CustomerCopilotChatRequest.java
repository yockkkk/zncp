package com.example.foodrecommend.dto.copilot;

import jakarta.validation.constraints.NotBlank;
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
public class CustomerCopilotChatRequest implements Serializable {
    private static final long serialVersionUID = 1L;

    @NotBlank(message = "sessionId 不能为空")
    private String sessionId;

    private String openid;
    private Long storeId;
    private Long tableId;
    private String tableNumber;

    @NotBlank(message = "message 不能为空")
    private String message;

    /** 客户端当前购物车条目列表 */
    private List<CustomerCartItemDTO> cart;

    /** 多轮澄清上下文（由上一轮回复带回，无澄清时为 null） */
    private ClarificationContextDTO clarificationContext;
}
