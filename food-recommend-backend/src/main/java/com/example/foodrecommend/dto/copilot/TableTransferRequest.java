package com.example.foodrecommend.dto.copilot;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "服务员换桌请求")
public class TableTransferRequest implements Serializable {
    private static final long serialVersionUID = 1L;

    @Schema(description = "门店ID", example = "1")
    @Builder.Default
    private Long storeId = 1L;

    @Schema(description = "源桌ID（与fromTableNumber二选一）", example = "2")
    private Long fromTableId;

    @Schema(description = "源桌号（如 A02、2号桌）", example = "A02")
    private String fromTableNumber;

    @Schema(description = "目标桌ID（与toTableNumber二选一）", example = "5")
    private Long toTableId;

    @Schema(description = "目标桌号（如 A05、5号桌）", example = "A05")
    private String toTableNumber;

    @Schema(description = "换桌原因", example = "顾客现场换桌")
    private String reason;

    @Schema(description = "操作服务员ID", example = "2")
    private Long waiterId;

    @Schema(description = "操作服务员姓名", example = "服务员阿强")
    private String waiterName;
}
