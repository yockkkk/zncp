package com.example.foodrecommend.service;

import com.example.foodrecommend.dto.copilot.OwnerCopilotChatRequest;
import com.example.foodrecommend.dto.copilot.OwnerCopilotChatResponse;

public interface OwnerBiService {

    /**
     * 店主端 BI Copilot 自然语言对话交互与生成式决策分析
     */
    OwnerCopilotChatResponse chat(OwnerCopilotChatRequest request);
}
