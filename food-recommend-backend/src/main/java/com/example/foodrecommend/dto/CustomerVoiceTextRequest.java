package com.example.foodrecommend.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class CustomerVoiceTextRequest {
    @NotBlank
    private String sessionId;
    @NotBlank
    private String openid;
    @NotBlank
    private String voiceText;
}
