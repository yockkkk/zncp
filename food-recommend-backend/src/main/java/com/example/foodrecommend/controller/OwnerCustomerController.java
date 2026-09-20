package com.example.foodrecommend.controller;

import com.example.foodrecommend.common.Result;
import com.example.foodrecommend.dto.DishQualityOverviewVO;
import com.example.foodrecommend.dto.OwnerCustomerVO;
import com.example.foodrecommend.dto.OwnerOrderTraceVO;
import com.example.foodrecommend.service.OwnerCustomerService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 管理端顾客消费追踪与订单异常溯源控制器
 * 权限：ROLE_OWNER
 */
@Slf4j
@Tag(name = "店主-顾客与订单溯源", description = "顾客就餐档案、消费频次/金额聚合与异常订单全链路溯源")
@RestController
@RequestMapping("/api/owner")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
public class OwnerCustomerController {

    private final OwnerCustomerService ownerCustomerService;

    @Operation(summary = "顾客列表与消费聚合", description = "获取所有进店顾客列表、累计点餐频次、累计消费金额及最近就餐桌号")
    @GetMapping("/customers")
    public Result<List<OwnerCustomerVO>> listCustomers(
            @Parameter(description = "模糊搜索关键词（OpenID/手机号/昵称）")
            @RequestParam(value = "keyword", required = false) String keyword,
            @Parameter(description = "门店ID（可选）")
            @RequestParam(value = "storeId", required = false) Long storeId) {
        log.info("[OwnerCustomerController] listCustomers keyword={}, storeId={}", keyword, storeId);
        return Result.success(ownerCustomerService.listCustomers(keyword, storeId));
    }

    @Operation(summary = "顾客消费记录追查", description = "查看指定顾客的历史就餐账单、菜品明细、就餐人数与就餐评价")
    @GetMapping("/customers/{openid}/orders")
    public Result<List<OwnerOrderTraceVO>> getCustomerOrders(
            @Parameter(description = "顾客OpenID", required = true)
            @PathVariable("openid") String openid,
            @Parameter(description = "门店ID（可选）")
            @RequestParam(value = "storeId", required = false) Long storeId) {
        log.info("[OwnerCustomerController] getCustomerOrders openid={}, storeId={}", openid, storeId);
        return Result.success(ownerCustomerService.getCustomerOrders(openid, storeId));
    }

    @Operation(summary = "订单全链路溯源检索", description = "按订单号、桌号、会话ID等精准追查任意订单的就餐人、就餐批次、消费菜品与评价")
    @GetMapping({"/orders/trace", "/customers/orders/trace"})
    public Result<List<OwnerOrderTraceVO>> traceOrders(
            @Parameter(description = "订单ID（可选）")
            @RequestParam(value = "orderId", required = false) Long orderId,
            @Parameter(description = "桌号（可选）")
            @RequestParam(value = "tableNumber", required = false) String tableNumber,
            @Parameter(description = "会话ID（可选）")
            @RequestParam(value = "sessionId", required = false) String sessionId,
            @Parameter(description = "顾客OpenID（可选）")
            @RequestParam(value = "openid", required = false) String openid,
            @Parameter(description = "订单状态（可选）")
            @RequestParam(value = "status", required = false) String status,
            @Parameter(description = "门店ID（可选）")
            @RequestParam(value = "storeId", required = false) Long storeId) {
        log.info("[OwnerCustomerController] traceOrders orderId={}, tableNumber={}, sessionId={}, openid={}",
                orderId, tableNumber, sessionId, openid);
        return Result.success(ownerCustomerService.traceOrders(orderId, tableNumber, sessionId, openid, status, storeId));
    }

    @Operation(summary = "菜品品质与自进化看板概览", description = "聚合菜品好评率、平均星级、差评预警、动态演化标签变动与最新评价流水")
    @GetMapping("/dishes/quality-overview")
    public Result<DishQualityOverviewVO> getQualityOverview(
            @Parameter(description = "门店ID（可选）")
            @RequestParam(value = "storeId", required = false) Long storeId) {
        log.info("[OwnerCustomerController] getQualityOverview storeId={}", storeId);
        return Result.success(ownerCustomerService.getQualityOverview(storeId));
    }
}
