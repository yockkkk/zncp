package com.example.foodrecommend.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class CustomerWxLoginRequest {
    @NotBlank(message = "code 不能为空")
    private String code;
}
