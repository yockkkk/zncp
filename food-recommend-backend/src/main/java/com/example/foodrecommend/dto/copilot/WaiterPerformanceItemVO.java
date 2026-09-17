package com.example.foodrecommend.dto.copilot;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.math.BigDecimal;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "服务员业绩指标细项VO")
public class WaiterPerformanceItemVO implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long waiterId;
    private String waiterName;
    private Long totalRecs;
    private Long adoptedCount;
    private Double adoptionRate;
    private Long completedOrderCount;
    private BigDecimal revenue;
    private Long abnormalLossCount;
    private BigDecimal abnormalLossAmount;
}
