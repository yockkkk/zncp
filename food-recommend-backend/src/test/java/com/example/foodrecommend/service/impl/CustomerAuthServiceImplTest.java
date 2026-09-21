package com.example.foodrecommend.service.impl;

import com.example.foodrecommend.dto.CustomerWxLoginResponse;
import com.example.foodrecommend.security.JwtTokenProvider;
import okhttp3.OkHttpClient;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;

class CustomerAuthServiceImplTest {

    private static final String TEST_JWT_SECRET = "unit-test-jwt-secret-key-please-32bytes-min";

    @Test
    void wxLogin_usesDevOpenidWhenWechatSecretIsNotConfigured() {
        CustomerAuthServiceImpl service = new CustomerAuthServiceImpl(
                new OkHttpClient(), new JwtTokenProvider(TEST_JWT_SECRET, 3_600_000L));
        ReflectionTestUtils.setField(service, "wxSecret", "");

        CustomerWxLoginResponse response = service.wxLogin("dev-code-123");

        assertThat(response.getOpenid()).isEqualTo("dev_devcode123");
        assertThat(response.getUnionid()).isNull();
        // SEC-1：开发态回退同样签发绑定 openid 的顾客令牌
        assertThat(response.getToken()).isNotBlank();
    }
}
