package com.example.foodrecommend.dto.copilot;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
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
@JsonIgnoreProperties(ignoreUnknown = true)
public class WaiterRealtimeEventDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    /** 事件类型: DISH_RETURN_REQUEST, DISH_RETURN_AUDIT_RESULT, DISH_RUSH, TABLE_TRANSFER, TABLE_DIRTY, CUSTOMER_ORDER, ORDER_STATUS_UPDATE */
    private String type;

    private Long storeId;
    private Long tableId;
    private String tableNumber;
    private Long fromTableId;
    private String fromTableNumber;
    private Long toTableId;
    private String toTableNumber;

    private String sessionId;
    private Integer partySize;
    private String openid;
    private Integer batchNumber;
    private Long orderId;
    private List<Long> orderIds;
    private Integer rushCount;

    private String requestId;
    private Long dishId;
    private String dishName;
    private Integer quantity;
    private BigDecimal unitPrice;
    private BigDecimal refundAmount;

    private Boolean approved;
    private String auditReason;
    private String status;
    private Long waiterId;
    private String waiterName;

    private String timestamp;
    private String message;
}
