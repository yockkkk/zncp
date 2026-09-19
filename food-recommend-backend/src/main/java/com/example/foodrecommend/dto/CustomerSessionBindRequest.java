package com.example.foodrecommend.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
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

    /** 规范就餐人数: 1-10人 */
    @Min(value = 1, message = "就餐人数必须在1-10人之间")
    @Max(value = 10, message = "就餐人数必须在1-10人之间")
    private Integer partySize;

    private String tableNumber;
}
