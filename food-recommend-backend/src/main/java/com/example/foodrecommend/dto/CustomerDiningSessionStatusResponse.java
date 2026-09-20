package com.example.foodrecommend.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

/**
 * 顾客端就餐会话与订单状态聚合响应 DTO
 */
@Data
public class CustomerDiningSessionStatusResponse {
    private String sessionId;
    private Long storeId;
    private Long tableId;
    private String tableNumber;
    private Integer memberCount;
    private Integer partySize;
    private String sessionStatus;

    /** 偏好与安全边界 */
    private TagInputDTO accumulatedTags;
    private List<String> globalAvoids;
    private List<String> globalAllergens;
    private List<String> globalDiseases;

    /** AI 推荐状态 */
    private Boolean isRecommendationReady;
    private Long recommendationRecordId;

    /** 订单与就餐状态 */
    private List<WaiterOrderDTO> orders;
    private Boolean hasActiveOrders;
    /** 当前就餐阶段: ORDERING (点单中), PENDING (待接单), COOKING (后厨制作中), SERVED (已上齐), CHECKED_OUT (已结账) */
    private String currentDiningStage;
    private String currentDiningStageDesc;

    /** 累计消费统计 */
    private Integer grandTotalQuantity;
    private BigDecimal grandTotalAmount;
}
