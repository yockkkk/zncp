package com.example.foodrecommend.dto.copilot;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "店主 BI Copilot 对话请求 DTO")
public class OwnerCopilotChatRequest implements Serializable {
    private static final long serialVersionUID = 1L;

    @NotBlank(message = "对话输入内容不能为空")
    @Schema(description = "店主自然语言提问", example = "帮我统计这两天的销量高菜品和哪些菜品新增了哪些评论")
    private String message;

    @Schema(description = "对话会话ID（多轮交互上下文）", example = "copilot_sess_20260917_001")
    private String conversationId;

    @Schema(description = "门店ID，默认1", example = "1")
    @Builder.Default
    private Long storeId = 1L;

    @Schema(description = "可选时间范围快捷枚举：TODAY, YESTERDAY, RECENT_2D, RECENT_7D, ALL", example = "RECENT_2D")
    private String timeRange;
}
