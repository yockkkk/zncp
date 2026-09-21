package com.example.foodrecommend.dto.copilot;

import io.swagger.v3.oas.annotations.media.Schema;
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
@Schema(description = "服务员 Copilot 指令响应")
public class WaiterCopilotCommandResponse implements Serializable {
    private static final long serialVersionUID = 1L;

    @Schema(description = "语音或文字回复话术", example = "已为3号桌（A03）催单！共催促 1 笔制作中订单，已向后厨广播加急。")
    private String reply;

    @Schema(description = "识别意图: FILTER_DIRTY_TABLES, RUSH_TABLE_ORDERS, TABLE_TRANSFER, ABNORMAL_CLEAR, QUERY_TABLES, UNKNOWN")
    private String intent;

    @Schema(description = "是否直接执行了业务变更", example = "true")
    private Boolean executed;

    @Schema(description = "动作类型: FILTER_TABLES, RUSH_ORDER, TABLE_TRANSFER, ABNORMAL_CLEAR, NONE")
    private String actionType;

    @Schema(description = "结构化动作数据供前端响应联动渲染")
    private Object actionData;

    @Schema(description = "智能后续建议提示词")
    private List<String> suggestions;

    @Schema(description = "多轮会话ID（供前端回传以驱动长期记忆）", example = "waiter_xxx")
    private String conversationId;
}
