package com.example.foodrecommend.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class CustomerSessionResetRequest {
    @NotBlank(message = "sessionId 不能为空")
    private String sessionId;

    @NotBlank(message = "openid 不能为空")
    private String openid;
}
