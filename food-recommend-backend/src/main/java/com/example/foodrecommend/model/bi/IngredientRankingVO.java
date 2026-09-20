package com.example.foodrecommend.model.bi;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "食材出餐量总榜排行 VO")
public class IngredientRankingVO implements Serializable {
    private static final long serialVersionUID = 1L;

    @Schema(description = "各食材出餐排行榜列表")
    private List<IngredientServingsVO> rankings;

    @Schema(description = "所有统计食材累计总出餐份数", example = "150")
    private Long totalServingsAll;

    @Schema(description = "统计时间区间", example = "全部历史")
    private String timeRange;

    @Schema(description = "是否有足够真实数据支撑", example = "true")
    private Boolean hasEnoughData;

    @Schema(description = "业务语义说明（R6口径规范）")
    private String semanticNote;
}
