package com.example.foodrecommend.dto.copilot;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * 待确认动作视图对象（返回给前端渲染「确认执行 / 取消」卡片）。
 * 写操作不直接落库，必须先经店主确认。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "待确认的高危/写操作动作")
public class PendingActionVO implements Serializable {
    private static final long serialVersionUID = 1L;

    @Schema(description = "动作ID，确认/取消时回传", example = "act_20260922_ab12cd")
    private String actionId;

    @Schema(description = "动作类型", example = "IMPORT_DISHES")
    private String actionType;

    @Schema(description = "变更摘要（给店主看的一句话）", example = "将新增 48 道菜，跳过 2 道重名")
    private String summary;

    @Schema(description = "风险等级 HIGH/NORMAL", example = "HIGH")
    private String riskLevel;

    @Schema(description = "过期时间（ISO），过期后确认将被拒绝", example = "2026-09-22T10:30:00")
    private String expireAt;
}
