package com.example.foodrecommend.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
public class AbnormalTableClearVO {
    private Long logId;
    private Long tableId;
    private String tableNumber;
    private String sessionId;
    private String customerName;
    private String customerPhone;
    private Integer tableStatus;
    private BigDecimal unpaidAmount;
    private String orderSummary;
    private String reason;
    private String remark;
    private LocalDateTime createdAt;
}

