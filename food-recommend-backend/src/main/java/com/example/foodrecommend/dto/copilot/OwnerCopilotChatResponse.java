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
@Schema(description = "店主 BI Copilot 对话响应 DTO")
public class OwnerCopilotChatResponse implements Serializable {
    private static final long serialVersionUID = 1L;

    @Schema(description = "对话会话ID")
    private String conversationId;

    @Schema(description = "原始提问文本")
    private String query;

    @Schema(description = "分析叙事内容（Markdown格式）")
    private String narrative;

    @Schema(description = "思考进展与执行工具调用链（前端折叠手风琴渲染）")
    private List<ThoughtStepVO> thoughtSteps;

    @Schema(description = "生成式UI组件卡片（指标卡、图表、标签胶囊、预警横幅）")
    private List<GenerativeWidgetVO> generativeWidgets;

    @Schema(description = "深链跳转导航操作卡片（预填筛选参数）")
    private List<DeepLinkVO> deepLinks;

    @Schema(description = "数据血缘与追溯元数据（R8标准）")
    private com.example.foodrecommend.model.bi.DataLineageVO dataLineage;

    @Schema(description = "待确认的写/高危动作（前端渲染「确认执行 / 取消」卡片）。为空表示本次无需确认")
    private List<PendingActionVO> pendingActions;
}
