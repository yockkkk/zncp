package com.example.foodrecommend.dto.copilot;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * 动作执行结果。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "动作执行结果")
public class ActionExecuteResultVO implements Serializable {
    private static final long serialVersionUID = 1L;

    @Schema(description = "动作ID")
    private String actionId;

    @Schema(description = "动作类型", example = "IMPORT_DISHES")
    private String actionType;

    @Schema(description = "是否执行成功")
    private boolean success;

    @Schema(description = "执行结果说明", example = "已新增 48 道菜")
    private String message;

    @Schema(description = "影响条数", example = "48")
    private int affectedCount;
}
