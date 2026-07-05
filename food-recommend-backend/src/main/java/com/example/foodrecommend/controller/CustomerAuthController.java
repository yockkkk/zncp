package com.example.foodrecommend.controller;

import com.example.foodrecommend.common.Result;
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
}
