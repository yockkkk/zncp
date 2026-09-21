package com.example.foodrecommend.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;

import java.util.List;

@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class WaiterRecommendationEventDTO {
    private String type;
    private Long storeId;
    private Long tableId;
    private String tableNumber;
    private String sessionId;
    /** 就餐人数 (1-10) */
    private Integer partySize;
    /** 下单顾客 OpenID */
    private String openid;
    /** 点单批次号 (1, 2, ...) */
    private Integer batchNumber;
    private Long recordId;
    private TagInputDTO customerProfile;
    private String script;
    private List<RecommendDishDTO> dishes;
    /** 顾客自助点单已确认的菜品明细（type=CUSTOMER_ORDER 时有值） */
    private List<CustomerOrderItemDTO> items;
    /** 订单 ID (对应 waiter_notification_event id) */
    private Long orderId;
    /** 订单状态：PENDING, CONFIRMED, SERVED, CANCELLED */
    private String status;
    /** 支付状态：UNPAID(待支付), PAID(已结账/已支付), ABNORMAL_CLEARED(异常清台挂账) */
    private String paymentStatus;
    /** 支付方式：WECHAT */
    private String payMethod;
    /** 支付时间 */
    private String paidTime;
    /** 接单服务员ID */
    private Long waiterId;
    private Integer totalQuantity;
    private java.math.BigDecimal totalAmount;
    private String createTime;
    /** 服务类型 (例如 "倒水服务", "纸巾服务", "餐具服务", "打包服务", "呼叫服务员") */
    private String serviceType;
    /** 服务卡片图标 (例如 🚰, 🥢, 🧻, 🥡, 🔔) */
    private String serviceIcon;
    /** 门店自助温馨引导 */
    private String selfServiceTip;
    /** 提醒消息摘要 */
    private String message;
    /** 标识库存是否已在下单阶段原子扣减 */
    private Boolean stockDeducted;
    /** 菜品状态更新事件字段 */
    private Long dishId;
    private String dishName;
    private String previousStatus;
    private String newStatus;
    private String timestamp;
    private String eventType;
}
