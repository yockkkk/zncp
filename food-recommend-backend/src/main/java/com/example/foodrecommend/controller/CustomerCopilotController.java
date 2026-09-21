package com.example.foodrecommend.controller;

import com.example.foodrecommend.common.Result;
import com.example.foodrecommend.dto.copilot.CustomerCopilotChatRequest;
import com.example.foodrecommend.dto.copilot.CustomerCopilotChatResponse;
import com.example.foodrecommend.dto.copilot.CustomerDishReturnRequest;
import com.example.foodrecommend.dto.copilot.DishReturnRequestVO;
import com.example.foodrecommend.security.SecurityUtils;
import com.example.foodrecommend.service.CustomerCopilotService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Customer Copilot", description = "顾客端 AI 专属管家与行动卡片协议接口")
@RestController
@RequestMapping("/api/customer/copilot")
@RequiredArgsConstructor
public class CustomerCopilotController {

    private final CustomerCopilotService customerCopilotService;

    @Operation(summary = "顾客 Copilot 对话交互与行动卡片生成")
    @PostMapping("/chat")
    public Result<CustomerCopilotChatResponse> chat(
            @Valid @RequestBody CustomerCopilotChatRequest request) {
        // SEC-1/2：openid 以令牌为唯一可信来源，覆盖请求体自报值
        request.setOpenid(SecurityUtils.resolveOpenid(request.getOpenid()));
        return Result.success(customerCopilotService.chat(request));
    }

    @Operation(summary = "提交退菜/撤单申请（后厨已提交拦截防卫）")
    @PostMapping("/dish-return-request")
    public Result<DishReturnRequestVO> submitDishReturnRequest(
            @Valid @RequestBody CustomerDishReturnRequest request) {
        return Result.success("退菜申请已提交", customerCopilotService.submitDishReturnRequest(request));
    }

    @Operation(summary = "取消店内服务呼叫（倒水/纸巾/餐具/打包/服务员）")
    @PostMapping("/service/cancel")
    public Result<java.util.Map<String, Object>> cancelServiceCall(
            @RequestBody(required = false) java.util.Map<String, Object> params) {
        if (customerCopilotService instanceof com.example.foodrecommend.service.impl.CustomerCopilotServiceImpl impl) {
            return Result.success("服务呼叫已取消", impl.cancelServiceCall(params != null ? params : java.util.Collections.emptyMap()));
        }
        java.util.Map<String, Object> fallback = new java.util.HashMap<>();
        fallback.put("status", "CANCELLED");
        fallback.put("message", "服务呼叫已取消");
        return Result.success("服务呼叫已取消", fallback);
    }
}
