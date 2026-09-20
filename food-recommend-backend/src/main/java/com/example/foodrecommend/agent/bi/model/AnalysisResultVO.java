package com.example.foodrecommend.agent.bi.model;

import com.example.foodrecommend.agent.bi.MetricDefinition;
import com.example.foodrecommend.model.bi.DataLineageVO;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.Map;

/**
 * DataAnalysisAgent 分析处理结果实体
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AnalysisResultVO implements Serializable {
    private static final long serialVersionUID = 1L;

    private String metricCode;
    private MetricDefinition metricDefinition;
    private Object aggregatedValue;
    private Map<String, Object> mathBreakdown;
    private boolean hasEnoughData;
    private DataLineageVO dataLineage;
    private String formulaDescription;
    private String realDataDescription;
    private String calculationDescription;
    private String aiInsight;
}
