package com.example.foodrecommend.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.util.Map;

@Data
public class AbnormalTableClearSummaryDTO {
    private Long totalCount;
    private BigDecimal totalUnpaidAmount;
    private BigDecimal totalRepaidAmount;
    private Long repaidCount;
    private Long unpaidCount;
    private Map<String, Long> reasonDistribution;
}
