package com.example.foodrecommend.controller;

import com.example.foodrecommend.common.Result;
import com.example.foodrecommend.dto.WaiterOrderDTO;
import com.example.foodrecommend.security.UserPrincipal;
import com.example.foodrecommend.service.WaiterNotificationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@Tag(name = "服务员/后厨-菜品状态机", description = "菜品单项生命周期流转控制接口")
@Slf4j
@RestController
@RequestMapping("/api/waiter")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('WAITER', 'OWNER', 'ADMIN')")
public class WaiterNotificationController {

    private final WaiterNotificationService waiterNotificationService;

    /**
     * 更新订单中指定菜品项的状态
     * PUT /api/waiter/orders/{orderId}/items/{dishId}/status?status=COOKING|READY|SERVED|RETURNED
     */
    @Operation(summary = "更新订单中指定菜品的状态", description = "将订单中指定菜品更新为 COOKING/READY/SERVED/RETURNED")
    @PutMapping("/orders/{orderId}/items/{dishId}/status")
    public Result<WaiterOrderDTO> updateDishStatus(
            @PathVariable Long orderId,
            @PathVariable Long dishId,
            @RequestParam("status") String status,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long waiterId = principal != null ? principal.getUserId() : null;
        WaiterOrderDTO updated = waiterNotificationService.updateDishStatus(orderId, dishId, status, waiterId);
        return Result.success("菜品状态更新成功", updated);
    }

    /**
     * 根据桌号和菜品名称更新菜品状态
     * PUT /api/waiter/orders/tables/{tableNumber}/items/{dishName}/status?status=COOKING|READY|SERVED|RETURNED
     */
    @Operation(summary = "按桌号和菜品名更新状态", description = "根据桌号与菜品名称更新菜品出餐或上桌状态")
    @PutMapping("/orders/tables/{tableNumber}/items/{dishName}/status")
    public Result<WaiterOrderDTO> updateDishStatusByTableAndDish(
            @PathVariable String tableNumber,
            @PathVariable String dishName,
            @RequestParam("status") String status,
            @RequestParam(value = "storeId", required = false) Long storeId,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long waiterId = principal != null ? principal.getUserId() : null;
        Long targetStoreId = storeId != null ? storeId : 1L;
        WaiterOrderDTO updated = waiterNotificationService.updateDishStatusByTableAndDish(
                targetStoreId, tableNumber, dishName, status, waiterId);
        return Result.success("菜品状态更新成功", updated);
    }
}
