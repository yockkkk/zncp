package com.example.foodrecommend.controller;

import com.example.foodrecommend.common.Result;
import com.example.foodrecommend.dto.copilot.OwnerCopilotChatRequest;
import com.example.foodrecommend.dto.copilot.OwnerCopilotChatResponse;
import com.example.foodrecommend.service.OwnerBiService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 店主端 BI Copilot 对话分析控制器 (Agent-B3)
 */
@Tag(name = "店主-智能决策Copilot", description = "基于语义工具注册中心的无原生SQL自然语言BI决策助手")
@RestController
@RequestMapping("/api/owner/copilot")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
public class OwnerCopilotController {

    private final OwnerBiService ownerBiService;

    @Operation(summary = "店主智能决策对话接口", description = "接收自然语言提问，执行多步语义工具调用，返回思考链、分析叙事、生成式UI组件及深链跳转动作")
    @PostMapping("/chat")
    public Result<OwnerCopilotChatResponse> chat(@Valid @RequestBody OwnerCopilotChatRequest request) {
        OwnerCopilotChatResponse response = ownerBiService.chat(request);
        return Result.success("分析完成", response);
    }
}
