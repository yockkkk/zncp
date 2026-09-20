package com.example.foodrecommend.model.bi;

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
@Schema(description = "顾客群体全局画像摘要 VO")
public class CustomerProfilesSummaryVO implements Serializable {
    private static final long serialVersionUID = 1L;

    @Schema(description = "画像档案总数", example = "14")
    private Integer totalProfiles;

    @Schema(description = "饮食生活方式与目标分布 (减脂, 清淡, 增肌等)")
    private Map<String, Long> dietLifestyleDistribution;

    @Schema(description = "避吃食材忌口分布 (葱, 蒜, 肥肉等)")
    private Map<String, Long> avoidIngredientsDistribution;

    @Schema(description = "过敏源分布 (海鲜, 花生等)")
    private Map<String, Long> allergensDistribution;

    @Schema(description = "慢病/健康禁忌分布 (高血压, 痛风等)")
    private Map<String, Long> diseasesDistribution;

    @Schema(description = "偏好口味分布 (清淡, 微辣等)")
    private Map<String, Long> tasteDistribution;

    @Schema(description = "到店就餐顾客总独立ID数 (OpenID)", example = "14")
    private Integer totalDiningMembers;

    @Schema(description = "统计时间区间", example = "全量真实档案")
    private String timeRange;

    @Schema(description = "是否有足够真实数据支撑", example = "true")
    private Boolean hasEnoughData;

    public Map<String, Long> getDietLifestyleCounts() { return dietLifestyleDistribution; }
    public Map<String, Long> getAllergenCounts() { return allergensDistribution; }
    public Map<String, Long> getAvoidanceCounts() { return avoidIngredientsDistribution; }
}
