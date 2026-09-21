package com.example.foodrecommend.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.Arrays;

/**
 * 生产环境密钥启动强校验（SEC-4）。
 *
 * <p>application-template.yml 中 jwt.secret / privacy.crypto.secret 带有公开的
 * {@code change-me-*} 默认弱值。prod Profile 下若未通过环境变量覆盖，或密钥长度不足
 * 32 字节，应用 fail-fast 拒绝启动，避免"配置疏漏即以公开密钥签发 JWT / 明文可解密 PII"。</p>
 */
@Slf4j
@Component
public class SecretsStartupValidator implements ApplicationRunner {

    private static final int MIN_SECRET_LENGTH = 32;
    private static final String WEAK_PREFIX = "change-me";

    private final Environment environment;

    @Value("${jwt.secret:}")
    private String jwtSecret;

    @Value("${privacy.crypto.secret:}")
    private String privacyCryptoSecret;

    public SecretsStartupValidator(Environment environment) {
        this.environment = environment;
    }

    @Override
    public void run(ApplicationArguments args) {
        boolean prodActive = Arrays.asList(environment.getActiveProfiles()).contains("prod");
        if (!prodActive) {
            return;
        }
        assertStrongSecret("jwt.secret", jwtSecret);
        assertStrongSecret("privacy.crypto.secret", privacyCryptoSecret);
        log.info("[SecretsStartupValidator] prod 环境密钥强度校验通过");
    }

    private void assertStrongSecret(String name, String value) {
        if (value == null || value.isBlank()
                || value.startsWith(WEAK_PREFIX)
                || value.length() < MIN_SECRET_LENGTH) {
            throw new IllegalStateException(
                    "生产环境启动被拒绝：" + name + " 未配置或仍为弱默认值。"
                            + "请通过环境变量设置长度 >= " + MIN_SECRET_LENGTH + " 的随机强密钥后再启动。");
        }
    }
}
