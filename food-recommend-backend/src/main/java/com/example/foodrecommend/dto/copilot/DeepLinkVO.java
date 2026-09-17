package com.example.foodrecommend.dto.copilot;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "深链路由跳转VO")
public class DeepLinkVO implements Serializable {
    private static final long serialVersionUID = 1L;

    @Schema(description = "操作标题", example = "前往菜品管理调整配方")
    private String title;

    @Schema(description = "跳转描述/提示", example = "定位至红烧排骨并打开风味画像演化面板")
    private String description;

    @Schema(description = "Vue 前端路由路径", example = "/owner/dishes")
    private String path;

    @Schema(description = "预填查询参数（触发 keep-alive 页面筛选刷新）")
    private Map<String, Object> query;

    @Schema(description = "Element-Plus 图标名", example = "Food")
    private String icon;
}
