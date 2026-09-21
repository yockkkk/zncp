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
@Schema(description = "生成式UI组件VO")
public class GenerativeWidgetVO implements Serializable {
    private static final long serialVersionUID = 1L;

    @Schema(description = "组件唯一ID", example = "widget_top_dishes_bar")
    private String id;

    @Schema(description = "组件类型: METRIC_CARD_GROUP | BAR_CHART | LINE_CHART | PIE_CHART | AREA_CHART | HBAR_CHART | DONUT_CHART | ROSE_CHART | RADAR_CHART | DUAL_AXIS_CHART | TAG_PILLS | ADVISORY_ALERT | TABLE_STATUS_BADGE", example = "BAR_CHART")
    private String type;

    @Schema(description = "组件标题", example = "近期热销菜品出餐量 TOP 5")
    private String title;

    @Schema(description = "组件数据载荷（JSON对象或数组）")
    private Object data;

    @Schema(description = "ECharts 标准 Option 配置对象")
    private Object echartsOption;

    @Schema(description = "通用数据导出载荷 (headers, rows)")
    private Object exportData;
}
