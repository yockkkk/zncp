package com.example.foodrecommend.dto.copilot;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "全店营收对账汇总VO")
public class StoreRevenueSummaryVO implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long storeId;
    private String timeRangeText;
    private BigDecimal grossSales;          // ¥4,800.00
    private BigDecimal actualPaidRevenue;    // ¥4,623.00
    private BigDecimal unpaidActiveRevenue;  // 在桌就餐待结
    private BigDecimal abnormalLoss;         // ¥177.00
    private Long abnormalLossCount;          // 2
    private Double lossRate;                 // 3.69%
    private List<WaiterRevenueItemVO> waiterBreakdown;
    private Map<String, BigDecimal> abnormalReasonBreakdown;

    public BigDecimal getActualPaid() { return actualPaidRevenue; }
}
