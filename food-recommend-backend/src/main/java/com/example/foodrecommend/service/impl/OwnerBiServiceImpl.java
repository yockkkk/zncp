package com.example.foodrecommend.service.impl;

import com.example.foodrecommend.agent.bi.fc.BiAgentOrchestrator;
import com.example.foodrecommend.agent.bi.fc.BiAgentUnavailableException;
import com.example.foodrecommend.dto.copilot.DeepLinkVO;
import com.example.foodrecommend.dto.copilot.GenerativeWidgetVO;
import com.example.foodrecommend.dto.copilot.OwnerCopilotChatRequest;
import com.example.foodrecommend.dto.copilot.OwnerCopilotChatResponse;
import com.example.foodrecommend.dto.copilot.ThoughtStepVO;
import com.example.foodrecommend.service.OwnerBiService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * 店主 BI Copilot 服务实现。
 * 唯一路径 = LLM Function Calling 智能体（BiAgentOrchestrator）：模型自主调度真实 SQL 工具查数、
 * 在需要时调用 render_chart 画图、navigate 提供页面跳转，最终 reply_directly 作答。
 * 降级红线：LLM 不可用（Key 缺失/超时/轮次熔断）时诚实报错，严禁用关键词规则或模板伪装成智能回答
 * ——历史教训：模板化"死回答"会产出与问题无关的数据与伪造思考链，比明确报错更危险。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OwnerBiServiceImpl implements OwnerBiService {

    private final BiAgentOrchestrator orchestrator;

    @Override
    public OwnerCopilotChatResponse chat(OwnerCopilotChatRequest request) {
        try {
            return orchestrator.run(request);
        } catch (BiAgentUnavailableException e) {
            log.warn("BI Copilot 智能体不可用: {}", e.getMessage());
            return unavailableResponse(request, e.getMessage());
        } catch (Exception e) {
            log.error("BI Copilot 未预期异常", e);
            return unavailableResponse(request, "服务内部异常: " + e.getMessage());
        }
    }

    /** 诚实降级：明确告知不可用与原因，不伪造任何回答/图表 */
    private OwnerCopilotChatResponse unavailableResponse(OwnerCopilotChatRequest request, String reason) {
        String convId = (request.getConversationId() != null && !request.getConversationId().trim().isEmpty())
                ? request.getConversationId()
                : "copilot_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        return OwnerCopilotChatResponse.builder()
                .conversationId(convId)
                .query(request.getMessage())
                .narrative("抱歉，AI 智能体服务暂时不可用（原因：" + reason + "）。\n\n"
                        + "本助手的所有经营结论都必须来自真实模型推理与真实数据库查询，不做规则伪装回答。"
                        + "请确认已配置 DEEPSEEK_API_KEY 后重试，或稍后再试。")
                .thoughtSteps(List.of(ThoughtStepVO.builder()
                        .step(1)
                        .title("AI 智能体不可用")
                        .description(reason)
                        .executionDurationMs(0L)
                        .status("FAILED")
                        .build()))
                .generativeWidgets(Collections.emptyList())
                .deepLinks(Collections.<DeepLinkVO>emptyList())
                .build();
    }
}
