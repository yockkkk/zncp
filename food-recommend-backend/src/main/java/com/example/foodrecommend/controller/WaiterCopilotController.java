package com.example.foodrecommend.controller;

import com.example.foodrecommend.common.Result;
import com.example.foodrecommend.dto.copilot.*;
import com.example.foodrecommend.security.UserPrincipal;
import com.example.foodrecommend.service.WaiterCopilotService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Waiter Copilot", description = "服务员端智能工作助手与快捷指令接口")
@RestController
@RequestMapping("/api/waiter/copilot")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('WAITER', 'OWNER', 'ADMIN')")
public class WaiterCopilotController {

    private final WaiterCopilotService waiterCopilotService;

    @Operation(summary = "服务员自然语言快捷指令执行")
    @PostMapping("/command")
    public Result<WaiterCopilotCommandResponse> executeCommand(
            @Valid @RequestBody WaiterCopilotCommandRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        return Result.success(waiterCopilotService.executeCommand(request, principal));
    }

    @Operation(summary = "服务员对桌台未上菜品发起催单")
    @PostMapping("/rush-order")
    public Result<RushOrderVO> rushOrder(
            @Valid @RequestBody RushOrderRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        return Result.success("催单成功", waiterCopilotService.rushOrder(request, principal));
    }

    @Operation(summary = "服务员审核顾客退菜申请")
    @PostMapping("/dish-return-audit")
    public Result<DishReturnAuditVO> auditDishReturn(
            @Valid @RequestBody DishReturnAuditRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        return Result.success("审核完成", waiterCopilotService.auditDishReturn(request, principal));
    }

    @Operation(summary = "服务员桌台换桌迁移")
    @PostMapping("/transfer-table")
    public Result<TableTransferVO> transferTable(
            @Valid @RequestBody TableTransferRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        return Result.success("换桌成功", waiterCopilotService.transferTable(request, principal));
    }
}
