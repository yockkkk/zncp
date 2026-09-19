package com.example.foodrecommend.dto;

import lombok.Data;

/**
 * 就餐会话核心传输对象 (Milestone 1 契约标准)
 */
@Data
public class DiningSessionDTO {
    private String sessionId;
    private Long storeId;
    private Long tableId;
    private String tableNumber;
    private Integer partySize;
    private String status;
}
