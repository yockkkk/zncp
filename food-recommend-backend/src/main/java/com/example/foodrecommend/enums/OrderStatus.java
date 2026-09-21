package com.example.foodrecommend.enums;

import com.example.foodrecommend.common.BusinessException;

/**
 * 订单生命周期状态枚举（五态）。
 *
 * <p>合法流转：PENDING → CONFIRMED → SERVED → COMPLETED；
 * PENDING/CONFIRMED → CANCELLED（取消）；COMPLETED / CANCELLED 为终态不可再变更。
 * 同状态重复设置视为非法，由 {@link #validateTransition} 显式拒绝。</p>
 *
 * <p>注意区分「订单级」状态（本枚举）与「菜品级」状态（{@link DishStatus}），二者词表独立。</p>
 */
public enum OrderStatus {
    PENDING,
    CONFIRMED,
    SERVED,
    COMPLETED,
    CANCELLED;

    public static OrderStatus fromString(String status) {
        if (status == null || status.trim().isEmpty()) {
            throw new BusinessException("订单状态不能为空");
        }
        try {
            return OrderStatus.valueOf(status.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new BusinessException("不支持的订单状态: " + status);
        }
    }

    public static void validateTransition(String currentStatus, String targetStatus) {
        OrderStatus current = fromString(currentStatus);
        OrderStatus target = fromString(targetStatus);
        validateTransition(current, target);
    }

    public static void validateTransition(OrderStatus current, OrderStatus target) {
        if (current == null || target == null) {
            throw new BusinessException("订单状态不能为空");
        }
        if (current == target) {
            throw new BusinessException("非法状态流转: 从 " + current.name() + " 到 " + target.name());
        }

        boolean valid = false;
        switch (current) {
            case PENDING:
                valid = (target == CONFIRMED || target == CANCELLED);
                break;
            case CONFIRMED:
                valid = (target == SERVED || target == CANCELLED);
                break;
            case SERVED:
                valid = (target == COMPLETED);
                break;
            case COMPLETED:
            case CANCELLED:
                valid = false;
                break;
        }

        if (!valid) {
            throw new BusinessException("非法状态流转: 从 " + current.name() + " 到 " + target.name());
        }
    }
}
