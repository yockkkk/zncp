package com.example.foodrecommend.dto;

import lombok.Data;

@Data
public class CustomerWxLoginResponse {
    private String openid;
    private String unionid;
    /** 绑定 openid 的顾客 JWT，后续 /api/customer/** 请求需携带 Authorization: Bearer <token> */
    private String token;
}
