package com.example.foodrecommend.agent.bi;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * R7 指标定义实体 (Metric Definition)
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MetricDefinition implements Serializable {
    private static final long serialVersionUID = 1L;

    private String metricCode;
    private String metricName;
    private String displayName;
    private String definition;
    private String sourceTables;
    private String unit;
    private String dataType; // ACTUAL(真实采集), ESTIMATED(理论估算), CALCULATED(严谨推导)
}
