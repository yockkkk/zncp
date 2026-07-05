package com.example.foodrecommend.entity;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("customer_global_profile")
public class CustomerGlobalProfile {
    @TableId
    private String openid;
    private String unionid;
    private String phone;
    private String realName;
    private String avoidIngredients;
    private String allergens;
    private String diseases;
    private String dietLifestyles;
    private String accumulatedTastesJson;
    private Integer privacyAccepted;
    private String consentVersion;
    private LocalDateTime consentTime;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
