package com.example.foodrecommend.enums;

import com.example.foodrecommend.common.BusinessException;

/**
 * 菜品级生命周期状态枚举（单一事实源，ARC-2）。
 *
 * <p>正常推进链：PENDING → COOKING → READY → SERVED；
 * 任意制作中状态可退菜（RETURNED，终态）或随订单取消（CANCELLED，终态）。</p>
 *
 * <p>流转规则：正常态只允许前进或平级幂等，禁止回退（如 SERVED→COOKING）；
 * 终态（RETURNED/CANCELLED）不可再变更。</p>
 */
public enum DishStatus {
    PENDING(0),
    COOKING(1),
    READY(2),
    SERVED(3),
    RETURNED(4),
    CANCELLED(4);

    /** 制作进度等级，用于"禁止回退"判定（终态不参与比较） */
    private final int progressRank;

    DishStatus(int progressRank) {
        this.progressRank = progressRank;
    }

    public boolean isTerminal() {
        return this == RETURNED || this == CANCELLED;
    }

    public static DishStatus fromString(String status) {
        if (status == null || status.trim().isEmpty()) {
            throw new BusinessException("菜品状态不能为空");
        }
        try {
            return DishStatus.valueOf(status.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new BusinessException("非法菜品状态: " + status);
        }
    }

    public static void validateTransition(String currentStatus, String targetStatus) {
        validateTransition(fromString(currentStatus), fromString(targetStatus));
    }

    /**
     * 断言当前状态不是终态。上层（订单级校验之前）可先调用本方法，保证
     * "菜品已退菜/已取消" 的语义优先于订单状态错误返回给调用方。
     */
    public static void assertNotTerminal(DishStatus current) {
        if (current != null && current.isTerminal()) {
            throw new BusinessException("菜品已" +
                    (current == RETURNED ? "退菜" : "取消") + "，不可修改状态");
        }
    }

    public static void validateTransition(DishStatus current, DishStatus target) {
        if (current == null || target == null) {
            throw new BusinessException("菜品状态不能为空");
        }
        assertNotTerminal(current);
        if (current == target) {
            // 正常态重复设置视为幂等（网络重试场景），不视为非法流转
            return;
        }
        boolean valid;
        switch (target) {
            case RETURNED:
                // 首次退菜：任意非终态均可退
                valid = true;
                break;
            case CANCELLED:
                // 已上桌菜品不随单取消（已完成交付）
                valid = current != SERVED;
                break;
            default:
                // 正常推进：只允许前进，禁止回退
                valid = target.progressRank >= current.progressRank;
                break;
        }
        if (!valid) {
            throw new BusinessException("非法菜品状态流转: 从 " + current.name() + " 到 " + target.name());
        }
    }
}
