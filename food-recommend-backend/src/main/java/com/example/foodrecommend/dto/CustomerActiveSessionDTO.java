package com.example.foodrecommend.dto;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 顾客进行中就餐会话检测响应 DTO
 */
@Data
public class CustomerActiveSessionDTO {
    private Boolean hasActiveSession;
    private String sessionId;
    private Long storeId;
    private Long tableId;
    private String tableNumber;
    private Integer partySize;
    private Integer memberCount;
    private String sessionStatus;
    private Boolean hasActiveOrders;
    private Integer orderCount;
    private String currentDiningStage;
    private String currentDiningStageDesc;
    private BigDecimal grandTotalAmount;
}
