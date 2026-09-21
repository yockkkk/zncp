package com.example.foodrecommend.dto.copilot;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.math.BigDecimal;
import java.util.List;

/**
 * 菜品 Excel 导入预览结果。
 *
 * 解析与校验完成后**不落库**，先返回预览与错误明细；店主确认后再走审批执行。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "菜品导入预览")
public class DishImportPreviewVO implements Serializable {
    private static final long serialVersionUID = 1L;

    @Schema(description = "待确认动作ID（确认导入时回传）")
    private String actionId;

    @Schema(description = "变更摘要", example = "共 50 行，可导入 48 行，2 行错误")
    private String summary;

    @Schema(description = "数据行总数（不含表头）")
    private int totalRows;

    @Schema(description = "可导入行数")
    private int validCount;

    @Schema(description = "错误行数")
    private int errorCount;

    @Schema(description = "是否因超过行数上限被截断")
    private boolean truncated;

    @Schema(description = "表头级错误，非空表示整个文件不可导入")
    private List<String> headerErrors;

    @Schema(description = "可导入行预览（前若干行）")
    private List<RowPreview> validPreview;

    @Schema(description = "错误行明细")
    private List<ErrorRow> errorRows;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @Schema(description = "行预览")
    public static class RowPreview implements Serializable {
        private static final long serialVersionUID = 1L;
        private int rowNum;
        private String name;
        private String category;
        private BigDecimal price;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @Schema(description = "错误行")
    public static class ErrorRow implements Serializable {
        private static final long serialVersionUID = 1L;
        private int rowNum;
        private String reason;
        private String rawName;
    }
}
