package com.example.foodrecommend.controller;

import com.example.foodrecommend.common.Result;
import com.example.foodrecommend.dto.CustomerRecommendTriggerRequest;
import com.example.foodrecommend.dto.CustomerSessionCheckoutRequest;
import com.example.foodrecommend.dto.CustomerSessionCheckoutResponse;
import com.example.foodrecommend.dto.CustomerSessionBindRequest;
import com.example.foodrecommend.dto.CustomerSessionBindResponse;
import com.example.foodrecommend.dto.CustomerVoiceTextRequest;
import com.example.foodrecommend.dto.CustomerVoiceTextResponse;
import com.example.foodrecommend.dto.RecommendWithScriptDTO;
import com.example.foodrecommend.service.CustomerDiningService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/customer/session")
@RequiredArgsConstructor
public class CustomerDiningController {

    private final CustomerDiningService customerDiningService;

    @PostMapping("/bind")
    public Result<CustomerSessionBindResponse> bindTable(
            @Valid @RequestBody CustomerSessionBindRequest request) {
        return Result.success("绑定餐桌成功", customerDiningService.bindTable(request));
    }

    @PostMapping("/voice-text")
    public Result<CustomerVoiceTextResponse> collectVoiceText(
            @Valid @RequestBody CustomerVoiceTextRequest request) {
        return Result.success("偏好收集成功", customerDiningService.collectVoiceText(request));
    }

    @PostMapping("/voice")
    public Result<CustomerVoiceTextResponse> collectVoiceAudio(
            @RequestParam("sessionId") String sessionId,
            @RequestParam("openid") String openid,
            @RequestParam("file") MultipartFile file) {
        return Result.success("语音偏好收集成功",
                customerDiningService.collectVoiceAudio(sessionId, openid, file));
    }

    @PostMapping("/recommend/trigger")
    public Result<RecommendWithScriptDTO> triggerRecommendation(
            @Valid @RequestBody CustomerRecommendTriggerRequest request) {
        return Result.success("推荐生成成功", customerDiningService.triggerRecommendation(request));
    }

    @PostMapping("/checkout")
    public Result<CustomerSessionCheckoutResponse> checkoutSession(
            @Valid @RequestBody CustomerSessionCheckoutRequest request) {
        return Result.success("结账成功", customerDiningService.checkoutSession(request));
    }
}
