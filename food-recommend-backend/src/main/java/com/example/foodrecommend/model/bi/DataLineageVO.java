package com.example.foodrecommend.model.bi;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * R8 数据血缘与可追溯性元数据 (Data Lineage)
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DataLineageVO implements Serializable {
    private static final long serialVersionUID = 1L;

    private String metricCode;
    private String metricName;
    private String dataType;
    private String sourceTables;
    private Integer recordCount;
    private String timeRange;
    private String queryCondition;
    private String calculationFormula;
}
