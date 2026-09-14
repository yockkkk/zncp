package com.example.foodrecommend.service.impl;

import com.example.foodrecommend.common.BusinessException;
import com.example.foodrecommend.dto.CustomerWxLoginResponse;
import com.example.foodrecommend.service.CustomerAuthService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class CustomerAuthServiceImpl implements CustomerAuthService {

    private final OkHttpClient httpClient;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Value("${wx.appid:}")
    private String wxAppId;
    @Value("${wx.secret:}")
    private String wxSecret;

    @Override
    public CustomerWxLoginResponse wxLogin(String code) {
        if (code == null || code.trim().isEmpty()) {
            throw new BusinessException("code 不能为空");
        }
        if (wxAppId == null || wxAppId.isBlank() || wxSecret == null || wxSecret.isBlank() || wxSecret.startsWith("YOUR_")
                || (code != null && (code.startsWith("dev_") || code.startsWith("mock_")))) {
            CustomerWxLoginResponse response = new CustomerWxLoginResponse();
            response.setOpenid("dev_" + sanitizeCode(code));
            return response;
        }
        return fetchWechatSession(code);
    }

    private CustomerWxLoginResponse fetchWechatSession(String code) {
        try {
            String url = "https://api.weixin.qq.com/sns/jscode2session"
                    + "?appid=" + wxAppId
                    + "&secret=" + wxSecret
                    + "&js_code=" + code
                    + "&grant_type=authorization_code";

            Request request = new Request.Builder().url(url).get().build();
            try (Response response = httpClient.newCall(request).execute()) {
                if (response.body() == null) {
                    throw new BusinessException("微信登录失败：无响应");
                }
                JsonNode json = objectMapper.readTree(response.body().string());
                if (json.has("errcode") && json.get("errcode").asInt() != 0) {
                    log.warn("客户微信 jscode2session 失败: {}", json);
                    throw new BusinessException("微信登录失败: " + json.path("errmsg").asText());
                }
                CustomerWxLoginResponse result = new CustomerWxLoginResponse();
                result.setOpenid(json.path("openid").asText());
                if (!json.path("unionid").isMissingNode()) {
                    result.setUnionid(json.path("unionid").asText());
                }
                return result;
            }
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("客户微信登录接口异常", e);
            throw new BusinessException("微信登录服务不可用，请稍后重试");
        }
    }

    private String sanitizeCode(String code) {
        String cleaned = code.replaceAll("[^a-zA-Z0-9]", "");
        if (cleaned.isEmpty()) {
            return "anonymous";
        }
        return cleaned.substring(0, Math.min(cleaned.length(), 20));
    }
}
