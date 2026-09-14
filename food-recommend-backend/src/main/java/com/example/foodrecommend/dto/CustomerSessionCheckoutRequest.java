package com.example.foodrecommend.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class CustomerSessionCheckoutRequest {
    @NotBlank
    private String sessionId;

    @NotBlank
    private String openid;

    private String paymentMethod;
}
