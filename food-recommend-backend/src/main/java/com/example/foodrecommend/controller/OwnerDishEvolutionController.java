package com.example.foodrecommend.controller;

import com.example.foodrecommend.common.Result;
import com.example.foodrecommend.dto.DishAnomalyVO;
import com.example.foodrecommend.dto.DishEvolutionVO;
import com.example.foodrecommend.service.DishEvolutionQueryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 老板端菜品风味动态演化与品质异常告警控制器
 * 权限：ROLE_OWNER
 */
@Tag(name = "店主-菜品演化与品质告警", description = "菜品动态风味画像、时间衰减标签权重与后厨改良建议")
@RestController
@RequestMapping("/api/owner/dishes")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
public class OwnerDishEvolutionController {

    private final DishEvolutionQueryService dishEvolutionQueryService;

    @Operation(summary = "菜品动态风味演化画像", description = "获取单道菜品的多维演化标签、冷启动积累状态及半衰期衰减权重")
    @GetMapping("/{dishId}/evolution")
    public Result<DishEvolutionVO> getDishEvolution(
            @Parameter(description = "菜品ID", required = true) @PathVariable Long dishId) {
        return Result.success(dishEvolutionQueryService.getDishEvolution(dishId));
    }

    @Operation(summary = "菜品品质异常预警与后厨建议", description = "获取未解决的菜品负向飙升、评分骤降预警及后厨改进建议")
    @GetMapping("/anomalies")
    public Result<List<DishAnomalyVO>> listAnomalies(
            @Parameter(description = "门店ID（可选）") @RequestParam(value = "storeId", required = false) Long storeId,
            @Parameter(description = "指定菜品ID（可选）") @RequestParam(value = "dishId", required = false) Long dishId,
            @Parameter(description = "是否已解决（可选，默认false）") @RequestParam(value = "resolved", required = false) Boolean resolved,
            @Parameter(description = "严重级别（可选，WARNING/CRITICAL/HIGH/MEDIUM/LOW）") @RequestParam(value = "severity", required = false) String severity) {
        return Result.success(dishEvolutionQueryService.listAnomalies(storeId, dishId, resolved, severity));
    }

    @Operation(summary = "标记品质异常为已处理", description = "老板或主厨处理完后厨改善事项后标记归档")
    @PutMapping("/anomalies/{id}/resolve")
    public Result<String> resolveAnomaly(
            @Parameter(description = "异常记录ID", required = true) @PathVariable Long id,
            @RequestBody(required = false) Map<String, String> body) {
        String notes = body != null ? body.get("notes") : null;
        dishEvolutionQueryService.resolveAnomaly(id, notes);
        return Result.success("异常告警已标记解决", null);
    }
}
