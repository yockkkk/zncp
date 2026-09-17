package com.example.foodrecommend.dto.copilot;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.math.BigDecimal;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "服务员业绩指标VO")
public class WaiterPerformanceVO implements Serializable {
    private static final long serialVersionUID = 1L;

    private Integer totalWaiters;
    private BigDecimal totalServedRevenue;
    private List<WaiterPerformanceItemVO> items;
}
