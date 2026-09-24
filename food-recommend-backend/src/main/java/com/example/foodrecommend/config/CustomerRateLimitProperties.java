package com.example.foodrecommend.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Data
@Configuration
@ConfigurationProperties(prefix = "customer.rate-limit")
public class CustomerRateLimitProperties {
    private boolean enabled = true;
    private int dailyAiLimit = 100;
    /** 全局限额兜底：单实例每日 AI 调用总量上限，<=0 表示不限制 */
    private int dailyGlobalLimit = 10000;
}
