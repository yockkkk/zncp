package com.example.foodrecommend.service;

import com.example.foodrecommend.dto.CustomerRecommendTriggerRequest;
import com.example.foodrecommend.dto.CustomerSessionCheckoutRequest;
import com.example.foodrecommend.dto.CustomerSessionCheckoutResponse;
import com.example.foodrecommend.dto.CustomerSessionBindRequest;
import com.example.foodrecommend.dto.CustomerSessionBindResponse;
import com.example.foodrecommend.dto.CustomerVoiceTextRequest;
import com.example.foodrecommend.dto.CustomerVoiceTextResponse;
import com.example.foodrecommend.dto.RecommendWithScriptDTO;
import org.springframework.web.multipart.MultipartFile;

public interface CustomerDiningService {
    CustomerSessionBindResponse bindTable(CustomerSessionBindRequest request);

    CustomerVoiceTextResponse collectVoiceText(CustomerVoiceTextRequest request);

    CustomerVoiceTextResponse collectVoiceAudio(String sessionId, String openid, MultipartFile file);

    RecommendWithScriptDTO triggerRecommendation(CustomerRecommendTriggerRequest request);

    CustomerSessionCheckoutResponse checkoutSession(CustomerSessionCheckoutRequest request);
}
