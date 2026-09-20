package com.example.foodrecommend.dto.copilot;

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
public class CustomerCopilotChatResponse implements Serializable {
    private static final long serialVersionUID = 1L;

    /** 智能回复文本 */
    private String reply;

    /** 识别的意图 */
    private String intent;

    /** 行动卡片（当产生购物车变动或后厨退单拦截时填充） */
    private CopilotActionCardDTO actionCard;

    /** 多轮澄清选项标签（当 intent 为 CLARIFICATION_NEEDED 时提供快捷点击芯片） */
    private List<String> clarificationOptions;

    /** 多轮澄清上下文（下轮请求需带回） */
    private ClarificationContextDTO clarificationContext;

    /** 执行步骤跟踪 (Action Trace) */
    private List<String> actionTrace;

    /** 快捷提示建议标签 */
    private List<String> suggestionChips;

    /** 具身服务卡片（当呼叫服务员、倒水、纸巾、餐具、打包等产生店内服务协助时填充） */
    private ServiceCardDTO serviceCard;

    /** 智能推荐卡片（健康饮食关怀、招牌组合搭配推荐） */
    private RecommendationCardDTO recommendationCard;
}
