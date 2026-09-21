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
@Schema(description = "服务员 Copilot 指令请求")
public class WaiterCopilotCommandRequest implements Serializable {
    private static final long serialVersionUID = 1L;

    @Schema(description = "门店ID，默认1", example = "1")
    @Builder.Default
    private Long storeId = 1L;

    @NotBlank(message = "指令文本不能为空")
    @Schema(description = "语音转写或键盘输入的自然语言指令", example = "催一下3号桌所有未上菜品")
    private String commandText;

    @Schema(description = "是否语音模式输入", example = "false")
    @Builder.Default
    private Boolean voiceMode = false;

    @Schema(description = "多轮会话ID（前端同一抽屉会话回传以驱动长期记忆）", example = "waiter_xxx")
    private String conversationId;
}
