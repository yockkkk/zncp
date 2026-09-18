package com.example.foodrecommend.dto.copilot;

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
public class CopilotActionCardDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    /** 卡片类型: ACTION_CARD */
    @Builder.Default
    private String type = "ACTION_CARD";

    /** 行动指令: CART_UPDATE, CART_CLEAR, DISH_RETURN_REQUEST */
    private String action;

    /** 幂等卡片唯一ID (例如 act_1726558291000_102) */
    private String cardId;

    /** 目标菜品ID */
    private Long dishId;

    /** 目标菜品名称 */
    private String dishName;

    /** 菜品图片URL */
    private String imageUrl;

    /** 菜品单价 */
    private BigDecimal unitPrice;

    /** 变动前数量 */
    private Integer currentQty;

    /** 变动增减量 (例如 -5, +2) */
    private Integer delta;

    /** 变动后目标数量 (下限安全截断为 0) */
    private Integer targetQty;

    /** 价格变动合计 (单价 * 有效变动量) */
    private BigDecimal priceDelta;

    /** 规格/偏好标注 (如 "微辣", "常温") */
    private String specification;

    /** 是否自动触发点单提交 (针对 "并下单" / "直接下单" 等指令) */
    @Builder.Default
    private Boolean autoSubmit = false;

    /** 是否需要用户显式确认 */
    @Builder.Default
    private Boolean requireConfirm = true;

    /** 确认按钮提示文案 */
    @Builder.Default
    private String confirmText = "确认修改";

    /** 取消按钮文案 */
    @Builder.Default
    private String cancelText = "暂不修改";

    /** 卡片提示/说明文案 */
    private String confirmPrompt;

    /** 已下单拦截专用字段: 关联厨房订单ID */
    private Long orderId;

    /** 已下单拦截专用字段: 订单当前状态 (PENDING / CONFIRMED / SERVED) */
    private String orderStatus;

    /** 已下单拦截专用字段: 订单状态可读描述 (例如 "后厨制作中") */
    private String orderStatusDesc;

    /** 预估退款金额 */
    private BigDecimal refundAmount;

    /** 退菜原因说明 */
    private String reason;
}
