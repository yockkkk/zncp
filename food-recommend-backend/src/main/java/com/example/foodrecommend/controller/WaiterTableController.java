package com.example.foodrecommend.controller;

import com.example.foodrecommend.common.Result;
import com.example.foodrecommend.dto.AbnormalTableClearRequest;
import com.example.foodrecommend.dto.AbnormalTableClearVO;
import com.example.foodrecommend.dto.TableDTO;
import com.example.foodrecommend.security.UserPrincipal;
import com.example.foodrecommend.service.TableService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Tag(name = "服务员-餐桌与清台管理", description = "服务员餐桌全景监控与异常清台")
@RestController
@RequestMapping("/api/waiter/tables")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('WAITER', 'OWNER', 'ADMIN')")
public class WaiterTableController {

    private final TableService tableService;

    @Operation(summary = "服务员端获取门店餐桌全景列表")
    @GetMapping
    public Result<List<TableDTO>> listTables(
            @RequestParam(value = "storeId", required = false) Long storeId) {
        return Result.success(tableService.listTables(storeId));
    }

    @Operation(summary = "服务员发起异常清台")
    @PostMapping("/{tableId}/abnormal-clear")
    public Result<AbnormalTableClearVO> abnormalClearTable(
            @PathVariable("tableId") Long tableId,
            @RequestBody(required = false) AbnormalTableClearRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        if (request == null) {
            request = new AbnormalTableClearRequest();
        }
        if (principal != null) {
            if (request.getWaiterId() == null) {
                request.setWaiterId(principal.getUserId());
            }
            if (request.getWaiterName() == null) {
                request.setWaiterName(principal.getUsername());
            }
        }
        return Result.success("异常清台成功", tableService.abnormalClearTable(tableId, request));
    }

    @Operation(summary = "服务员完成正常清台")
    @PostMapping("/{tableId}/clean")
    public Result<TableDTO> cleanTable(@PathVariable("tableId") Long tableId) {
        return Result.success("清台完成，餐桌已恢复空闲", tableService.cleanTable(tableId));
    }
}
