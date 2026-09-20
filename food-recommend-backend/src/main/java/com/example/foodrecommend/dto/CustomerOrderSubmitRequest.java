package com.example.foodrecommend.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/**
 * 顾客扫码自助点单提交请求：只允许勾选 AI 推荐菜单里的菜。
 */
@Data
public class CustomerOrderSubmitRequest {

    @NotBlank(message = "sessionId 不能为空")
    private String sessionId;

    @NotBlank(message = "openid 不能为空")
    private String openid;

    /** 桌台 ID（可选，若未传则继承当前会话绑定桌台） */
    private Long tableId;

    /** 就餐人数（可选，1-10人，若未传则继承当前会话就餐人数） */
    @Min(value = 1, message = "就餐人数至少为 1 人")
    @Max(value = 10, message = "就餐人数最多为 10 人")
    private Integer partySize;

    @NotEmpty(message = "请先勾选要采纳的菜品")
    @Size(max = 20, message = "一次最多提交 20 道菜")
    @Valid
    private List<Item> items;

    @Data
    public static class Item {
        @NotNull(message = "菜品不能为空")
        private Long dishId;

        @NotNull(message = "份数不能为空")
        @Min(value = 1, message = "份数至少为 1")
        @Max(value = 99, message = "单菜份数不能超过 99")
        private Integer quantity;

        /** 定制口味与规格备注: 如 "微辣, 免葱, 常温" */
        private String specification;
    }
}
