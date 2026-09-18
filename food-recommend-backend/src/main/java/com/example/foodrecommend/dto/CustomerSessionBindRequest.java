package com.example.foodrecommend.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class CustomerSessionBindRequest {
    @NotNull
    private Long storeId;
    @NotNull
    private Long tableId;
    @NotBlank
    private String openid;
    private String unionid;
    private String phone;
    private String nickName;
    private String avatarUrl;
    private Boolean privacyAccepted;
    private String consentVersion;
    private String peopleCount;
}
