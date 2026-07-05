package com.example.foodrecommend.service.impl;

import com.example.foodrecommend.dto.CustomerWxLoginResponse;
import okhttp3.OkHttpClient;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;

class CustomerAuthServiceImplTest {

    @Test
    void wxLogin_usesDevOpenidWhenWechatSecretIsNotConfigured() {
        CustomerAuthServiceImpl service = new CustomerAuthServiceImpl(new OkHttpClient());
        ReflectionTestUtils.setField(service, "wxSecret", "");

        CustomerWxLoginResponse response = service.wxLogin("dev-code-123");

        assertThat(response.getOpenid()).isEqualTo("dev_devcode123");
        assertThat(response.getUnionid()).isNull();
    }
}
