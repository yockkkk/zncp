package com.example.foodrecommend.controller;

import com.example.foodrecommend.common.Result;
import com.example.foodrecommend.dto.CustomerGuestLoginRequest;
import com.example.foodrecommend.dto.CustomerWxLoginRequest;
import com.example.foodrecommend.dto.CustomerWxLoginResponse;
import com.example.foodrecommend.service.CustomerAuthService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/customer/auth")
@RequiredArgsConstructor
public class CustomerAuthController {

    private final CustomerAuthService customerAuthService;

    @PostMapping("/wx-login")
    public Result<CustomerWxLoginResponse> wxLogin(@Valid @RequestBody CustomerWxLoginRequest request) {
        return Result.success("客户微信身份获取成功", customerAuthService.wxLogin(request.getCode()));
    }

    /**
     * 访客身份签发（SEC-1 兜底通道）：微信授权不可用时仍返回绑定 guest_* openid 的顾客令牌。
     */
    @PostMapping("/guest-login")
    public Result<CustomerWxLoginResponse> guestLogin(
            @RequestBody(required = false) CustomerGuestLoginRequest request) {
        String requested = request != null ? request.getOpenid() : null;
        return Result.success("访客身份签发成功", customerAuthService.guestLogin(requested));
    }
}
