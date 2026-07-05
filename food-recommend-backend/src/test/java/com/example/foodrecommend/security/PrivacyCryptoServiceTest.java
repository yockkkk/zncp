package com.example.foodrecommend.security;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PrivacyCryptoServiceTest {

    private final PrivacyCryptoService cryptoService =
            new PrivacyCryptoService("test-privacy-secret-at-least-32-bytes");

    @Test
    void encryptNullable_usesAuthenticatedCipherTextAndCanDecrypt() {
        String encrypted = cryptoService.encryptNullable("13812345678");

        assertThat(encrypted).startsWith("enc:v1:");
        assertThat(encrypted).doesNotContain("13812345678");
        assertThat(cryptoService.decryptNullable(encrypted)).isEqualTo("13812345678");
    }

    @Test
    void decryptNullable_keepsLegacyPlainTextReadable() {
        assertThat(cryptoService.decryptNullable("13812345678")).isEqualTo("13812345678");
        assertThat(cryptoService.decryptNullable(null)).isNull();
        assertThat(cryptoService.encryptNullable("   ")).isNull();
    }
}
