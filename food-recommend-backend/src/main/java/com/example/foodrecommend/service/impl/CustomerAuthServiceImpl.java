package com.example.foodrecommend.service.impl;

import com.example.foodrecommend.common.BusinessException;
import com.example.foodrecommend.dto.CustomerWxLoginResponse;
import com.example.foodrecommend.security.JwtTokenProvider;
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

import java.util.UUID;
import java.util.regex.Pattern;

@Slf4j
@Service
@RequiredArgsConstructor
public class CustomerAuthServiceImpl implements CustomerAuthService {

    private final OkHttpClient httpClient;
    private final JwtTokenProvider jwtTokenProvider;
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
            response.setToken(jwtTokenProvider.generateCustomerToken(response.getOpenid()));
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
                // SEC-1：签发绑定 openid 的短时 JWT，后续顾客接口以令牌为唯一可信身份
                result.setToken(jwtTokenProvider.generateCustomerToken(result.getOpenid()));
                return result;
            }
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("客户微信登录接口异常", e);
            throw new BusinessException("微信登录服务不可用，请稍后重试");
        }
    }

    /** 合法访客 openid：guest_ 前缀 + 字母数字下划线，长度受限，杜绝客户端申领他人真实 openid。 */
    private static final Pattern GUEST_OPENID_PATTERN = Pattern.compile("^guest_[A-Za-z0-9_]{1,57}$");

    @Override
    public CustomerWxLoginResponse guestLogin(String requestedOpenid) {
        String openid;
        if (requestedOpenid != null && GUEST_OPENID_PATTERN.matcher(requestedOpenid.trim()).matches()) {
            openid = requestedOpenid.trim();
        } else {
            openid = "guest_" + UUID.randomUUID().toString().replace("-", "");
        }
        CustomerWxLoginResponse response = new CustomerWxLoginResponse();
        response.setOpenid(openid);
        response.setToken(jwtTokenProvider.generateCustomerToken(openid));
        log.info("[CustomerAuth] 签发访客顾客令牌 openid={}", openid);
        return response;
    }

    private String sanitizeCode(String code) {
        String cleaned = code.replaceAll("[^a-zA-Z0-9]", "");
        if (cleaned.isEmpty()) {
            return "anonymous";
        }
        return cleaned.substring(0, Math.min(cleaned.length(), 20));
    }
}
