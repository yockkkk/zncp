package com.example.foodrecommend.controller;

import com.example.foodrecommend.agent.bi.fc.DishImportParser;
import com.example.foodrecommend.common.BusinessException;
import com.example.foodrecommend.common.Result;
import com.example.foodrecommend.dto.copilot.ActionConfirmRequest;
import com.example.foodrecommend.dto.copilot.ActionExecuteResultVO;
import com.example.foodrecommend.dto.copilot.DishImportPreviewVO;
import com.example.foodrecommend.dto.copilot.OwnerCopilotChatRequest;
import com.example.foodrecommend.dto.copilot.OwnerCopilotChatResponse;
import com.example.foodrecommend.entity.CopilotPendingAction;
import com.example.foodrecommend.entity.Dish;
import com.example.foodrecommend.security.UserPrincipal;
import com.example.foodrecommend.service.CopilotActionService;
import com.example.foodrecommend.service.DishService;
import com.example.foodrecommend.service.OwnerBiService;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 店主端 BI Copilot 对话分析控制器 (Agent-B3)
 *
 * 除对话外，还承载两件与"写"相关的能力（均遵循"LLM 不直接写库"红线）：
 * 1. Excel 批量导入：上传 → 解析预览（不落库）→ 生成待确认动作 → 店主确认后才入库。
 * 2. 审批框架入口：confirm / cancel 供前端卡片回调。
 */
@Slf4j
@Tag(name = "店主-智能决策Copilot", description = "基于语义工具注册中心的无原生SQL自然语言BI决策助手（含写操作审批）")
@RestController
@RequestMapping("/api/owner/copilot")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
public class OwnerCopilotController {

    /** 上传文件大小上限（字节） */
    private static final long MAX_FILE_BYTES = 5L * 1024 * 1024;
    /** 预览返回的最大行数（避免响应体过大） */
    private static final int PREVIEW_ROWS = 20;

    private final OwnerBiService ownerBiService;
    private final CopilotActionService copilotActionService;
    private final DishService dishService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Operation(summary = "店主智能决策对话接口", description = "接收自然语言提问，执行多步语义工具调用，返回思考链、分析叙事、生成式UI组件及深链跳转动作")
    @PostMapping("/chat")
    public Result<OwnerCopilotChatResponse> chat(@Valid @RequestBody OwnerCopilotChatRequest request) {
        OwnerCopilotChatResponse response = ownerBiService.chat(request);
        return Result.success("分析完成", response);
    }

    /**
     * Excel 批量导入菜品 —— 第一步：解析并预览（**不落库**）。
     *
     * 返回可导入/错误行明细，并登记一个 HIGH 风险的待确认动作；
     * 店主在前端点「确认导入」后才会真正写库。
     */
    @Operation(summary = "Excel 批量导入菜品（解析预览）", description = "上传 .xlsx，返回逐行校验结果与待确认动作；确认后才入库")
    @PostMapping(value = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Result<DishImportPreviewVO> importDishes(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "storeId", required = false, defaultValue = "1") Long storeId,
            @AuthenticationPrincipal UserPrincipal principal) {

        if (file == null || file.isEmpty()) {
            throw new BusinessException("请上传 Excel 文件");
        }
        if (file.getSize() > MAX_FILE_BYTES) {
            throw new BusinessException("文件过大，请控制在 5MB 以内");
        }
        String filename = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase();
        if (!filename.endsWith(".xlsx")) {
            throw new BusinessException("仅支持 .xlsx 格式（Excel 2007 及以上）");
        }

        // 库内已有菜品名，用于查重
        Set<String> existing = new HashSet<>();
        for (Dish d : dishService.listAll()) {
            if (d.getName() != null) {
                existing.add(d.getName().trim());
            }
        }

        DishImportParser.ParseResult parsed;
        try (InputStream in = file.getInputStream()) {
            parsed = DishImportParser.parse(in, existing);
        } catch (Exception e) {
            log.warn("菜品导入解析异常: {}", e.getMessage());
            throw new BusinessException("文件解析失败：" + e.getMessage());
        }

        DishImportPreviewVO.DishImportPreviewVOBuilder builder = DishImportPreviewVO.builder()
                .totalRows(parsed.totalRows)
                .validCount(parsed.validRows.size())
                .errorCount(parsed.errorRows.size())
                .truncated(parsed.truncated)
                .headerErrors(parsed.headerErrors);

        // 错误行明细（全量返回，便于店主修正）
        List<DishImportPreviewVO.ErrorRow> errorRows = new ArrayList<>();
        for (DishImportParser.ErrorRow e : parsed.errorRows) {
            errorRows.add(DishImportPreviewVO.ErrorRow.builder()
                    .rowNum(e.getRowNum())
                    .reason(e.getReason())
                    .rawName(e.getRawName())
                    .build());
        }
        builder.errorRows(errorRows);

        // 可导入行预览（截断展示）+ 构造待执行载荷
        List<DishImportPreviewVO.RowPreview> previews = new ArrayList<>();
        List<Map<String, Object>> payloadDishes = new ArrayList<>();
        int i = 0;
        for (DishImportParser.ParsedRow row : parsed.validRows) {
            Dish d = row.dish;
            if (i++ < PREVIEW_ROWS) {
                previews.add(DishImportPreviewVO.RowPreview.builder()
                        .rowNum(row.rowNum)
                        .name(d.getName())
                        .category(d.getCategory())
                        .price(d.getPrice())
                        .build());
            }
            payloadDishes.add(toDishMap(d));
        }
        builder.validPreview(previews);

        // 表头级错误或没有可导入行 → 不生成待确认动作
        if (parsed.hasHeaderErrors() || payloadDishes.isEmpty()) {
            builder.summary("未生成待确认操作：请先修正文件中的问题");
            return Result.success("解析完成", builder.build());
        }

        String summary = "共 " + parsed.totalRows + " 行，可导入 " + payloadDishes.size() + " 行"
                + (errorRows.isEmpty() ? "" : "，" + errorRows.size() + " 行有错误将被跳过")
                + (parsed.truncated ? "（超过单次 500 行上限，已截断）" : "");

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("dishes", payloadDishes);

        CopilotPendingAction action;
        try {
            action = copilotActionService.create("IMPORT_DISHES", summary, "HIGH",
                    objectMapper.writeValueAsString(payload), storeId,
                    principal == null ? null : principal.getUserId(), null);
        } catch (Exception e) {
            log.warn("登记导入动作失败: {}", e.getMessage());
            throw new BusinessException("登记待确认操作失败：" + e.getMessage());
        }

        builder.actionId(action.getActionId()).summary(summary);
        return Result.success("解析完成，请确认后导入", builder.build());
    }

    /** 店主确认执行待确认动作（真正的写库发生在这里） */
    @Operation(summary = "确认执行待确认动作", description = "幂等：同一动作只有第一次确认会执行；过期/越权/重复确认都会被拒绝")
    @PostMapping("/action/confirm")
    public Result<ActionExecuteResultVO> confirmAction(@Valid @RequestBody ActionConfirmRequest request,
                                                       @AuthenticationPrincipal UserPrincipal principal) {
        ActionExecuteResultVO result = copilotActionService.confirm(request.getActionId(), request.getStoreId(),
                principal == null ? null : principal.getUserId());
        return Result.success(result.getMessage(), result);
    }

    /** 取消待确认动作（不写库） */
    @Operation(summary = "取消待确认动作")
    @PostMapping("/action/cancel")
    public Result<Void> cancelAction(@Valid @RequestBody ActionConfirmRequest request,
                                     @AuthenticationPrincipal UserPrincipal principal) {
        copilotActionService.cancel(request.getActionId(), request.getStoreId(),
                principal == null ? null : principal.getUserId());
        return Result.success("已取消", null);
    }

    /** 只把 Dish 的非空业务字段放进 payload，避免 id/createTime 等被携带 */
    private Map<String, Object> toDishMap(Dish d) {
        Map<String, Object> m = new LinkedHashMap<>();
        putIfNotNull(m, "name", d.getName());
        putIfNotNull(m, "category", d.getCategory());
        putIfNotNull(m, "price", d.getPrice());
        putIfNotNull(m, "calories", d.getCalories());
        putIfNotNull(m, "protein", d.getProtein());
        putIfNotNull(m, "fat", d.getFat());
        putIfNotNull(m, "carbohydrate", d.getCarbohydrate());
        putIfNotNull(m, "taste", d.getTaste());
        putIfNotNull(m, "suitablePeople", d.getSuitablePeople());
        putIfNotNull(m, "scene", d.getScene());
        putIfNotNull(m, "tags", d.getTags());
        putIfNotNull(m, "ingredients", d.getIngredients());
        putIfNotNull(m, "imageUrl", d.getImageUrl());
        putIfNotNull(m, "description", d.getDescription());
        putIfNotNull(m, "stock", d.getStock());
        putIfNotNull(m, "status", d.getStatus() == null ? 1 : d.getStatus());
        return m;
    }

    private void putIfNotNull(Map<String, Object> m, String key, Object v) {
        if (v != null) {
            m.put(key, v);
        }
    }
}
