package com.example.foodrecommend.service;

import com.example.foodrecommend.dto.copilot.CustomerCopilotChatRequest;
import com.example.foodrecommend.dto.copilot.CustomerCopilotChatResponse;
import com.example.foodrecommend.dto.copilot.CustomerDishReturnRequest;
import com.example.foodrecommend.dto.copilot.DishReturnRequestVO;

public interface CustomerCopilotService {

    /**
     * 顾客端 Copilot 智能对话与两阶段行动卡片生成
     */
    CustomerCopilotChatResponse chat(CustomerCopilotChatRequest request);

    /**
     * 顾客端提交退菜/撤单申请（后厨已提交拦截防卫）
     */
    DishReturnRequestVO submitDishReturnRequest(CustomerDishReturnRequest request);
}
