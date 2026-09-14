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
    }
}
