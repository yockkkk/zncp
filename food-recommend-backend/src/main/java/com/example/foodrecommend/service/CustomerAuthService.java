package com.example.foodrecommend.service;

import com.example.foodrecommend.dto.CustomerWxLoginResponse;

public interface CustomerAuthService {
    CustomerWxLoginResponse wxLogin(String code);
}
