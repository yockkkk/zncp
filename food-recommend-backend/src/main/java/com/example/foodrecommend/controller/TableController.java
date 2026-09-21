package com.example.foodrecommend.controller;

import com.example.foodrecommend.common.Result;
import com.example.foodrecommend.dto.TableDTO;
import com.example.foodrecommend.dto.TableSaveRequest;
import com.example.foodrecommend.entity.Store;
import com.example.foodrecommend.service.TableService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Tag(name = "桌位与桌码管理", description = "门店桌台管理、桌码生成、一键清台")
@RestController
@RequestMapping("/api/owner/tables")
@RequiredArgsConstructor
public class TableController {

    private final TableService tableService;

    @Operation(summary = "获取门店桌台列表")
    @GetMapping
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'WAITER')")
    public Result<List<TableDTO>> listTables(@RequestParam(value = "storeId", required = false) Long storeId) {
        return Result.success(tableService.listTables(storeId));
    }

    @Operation(summary = "获取桌台详情与桌码参数")
    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'WAITER')")
    public Result<TableDTO> getTable(@PathVariable Long id) {
        return Result.success(tableService.getTable(id));
    }

    @Operation(summary = "创建新桌台")
    @PostMapping
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    public Result<TableDTO> createTable(@Valid @RequestBody TableSaveRequest request) {
        return Result.success("桌台创建成功", tableService.createTable(request));
    }

    @Operation(summary = "修改桌台")
    @PutMapping("/{id}")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    public Result<TableDTO> updateTable(@PathVariable Long id, @RequestBody TableSaveRequest request) {
        return Result.success("桌台修改成功", tableService.updateTable(id, request));
    }

    @Operation(summary = "删除桌台")
    @DeleteMapping("/{id}")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    public Result<Void> deleteTable(@PathVariable Long id) {
        tableService.deleteTable(id);
        return Result.success("桌台删除成功", null);
    }

    @Operation(summary = "一键清台/重置空闲")
    @PostMapping("/{id}/reset")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'WAITER')")
    public Result<TableDTO> resetTable(@PathVariable Long id) {
        return Result.success("桌台已重置为空闲", tableService.resetTable(id));
    }

    @Operation(summary = "正常完成清台（释放空闲并流转订单为已完成）")
    @PostMapping("/{id}/clean")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'WAITER')")
    public Result<TableDTO> cleanTable(@PathVariable Long id) {
        return Result.success("桌台已清台并恢复空闲", tableService.cleanTable(id));
    }

    @Operation(summary = "一键初始化默认桌台（A01-A06, V01）")
    @PostMapping({"/init-default", "/init-defaults"})
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    public Result<List<TableDTO>> initDefaultTables(@RequestParam(value = "storeId", required = false) Long storeId) {
        return Result.success("默认桌台初始化成功", tableService.initDefaultTables(storeId));
    }

    @Operation(summary = "获取所有门店列表")
    @GetMapping("/stores")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'WAITER')")
    public Result<List<Store>> listStores() {
        return Result.success(tableService.listStores());
    }

    @Operation(summary = "异常清台（释放餐桌并记入审计日志）")
    @PostMapping("/{id}/abnormal-clear")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'WAITER')")
    public Result<com.example.foodrecommend.dto.AbnormalTableClearVO> abnormalClearTable(
            @PathVariable Long id,
            @RequestBody(required = false) com.example.foodrecommend.dto.AbnormalTableClearRequest request,
            @org.springframework.security.core.annotation.AuthenticationPrincipal com.example.foodrecommend.security.UserPrincipal principal) {
        if (request == null) {
            request = new com.example.foodrecommend.dto.AbnormalTableClearRequest();
        }
        if (principal != null) {
            if (request.getWaiterId() == null) {
                request.setWaiterId(principal.getUserId());
            }
            if (request.getWaiterName() == null) {
                request.setWaiterName(principal.getUsername());
            }
        }
        return Result.success("异常清台处理完成", tableService.abnormalClearTable(id, request));
    }

    @Operation(summary = "获取异常清台审计日志列表")
    @GetMapping("/abnormal-clear/logs")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'WAITER')")
    public Result<List<com.example.foodrecommend.entity.AbnormalTableClearLog>> listAbnormalClearLogs(
            @RequestParam(value = "storeId", required = false) Long storeId,
            @RequestParam(value = "startTime", required = false) String startTime,
            @RequestParam(value = "endTime", required = false) String endTime) {
        return Result.success(tableService.listAbnormalClearLogs(storeId, startTime, endTime));
    }

    @Operation(summary = "获取异常清台复盘汇总数据")
    @GetMapping("/abnormal-clear/summary")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'WAITER')")
    public Result<com.example.foodrecommend.dto.AbnormalTableClearSummaryDTO> getAbnormalClearSummary(
            @RequestParam(value = "storeId", required = false) Long storeId,
            @RequestParam(value = "startTime", required = false) String startTime,
            @RequestParam(value = "endTime", required = false) String endTime) {
        return Result.success(tableService.getAbnormalClearSummary(storeId, startTime, endTime));
    }

    @Operation(summary = "线下补缴核销异常清台挂账")
    @PostMapping("/abnormal-clear/{logId}/repay")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'WAITER')")
    public Result<com.example.foodrecommend.dto.AbnormalTableClearVO> repayAbnormalClear(
            @PathVariable Long logId,
            @RequestBody(required = false) com.example.foodrecommend.dto.RepayAbnormalClearRequest request,
            @org.springframework.security.core.annotation.AuthenticationPrincipal com.example.foodrecommend.security.UserPrincipal principal) {
        if (request == null) {
            request = new com.example.foodrecommend.dto.RepayAbnormalClearRequest();
        }
        if (request.getChannel() == null || request.getChannel().trim().isEmpty()) {
            request.setChannel("OFFLINE_COUNTER");
        }
        if (principal != null && (request.getOperator() == null || request.getOperator().trim().isEmpty())) {
            request.setOperator(principal.getUsername());
        }
        return Result.success("挂账补缴核销成功", tableService.repayByLogId(logId, request));
    }
}
