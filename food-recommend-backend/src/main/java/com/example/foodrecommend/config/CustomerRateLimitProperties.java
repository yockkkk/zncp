package com.example.foodrecommend.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Data
@Configuration
@ConfigurationProperties(prefix = "customer.rate-limit")
public class CustomerRateLimitProperties {
    private boolean enabled = true;
    private int dailyAiLimit = 30;
}
