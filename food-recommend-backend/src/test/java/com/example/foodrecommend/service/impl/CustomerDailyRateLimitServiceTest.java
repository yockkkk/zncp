package com.example.foodrecommend.service.impl;

import com.example.foodrecommend.config.CustomerRateLimitProperties;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;

class CustomerDailyRateLimitServiceTest {

    @Test
    void tryConsumeAllowsOnlyConfiguredDailyQuotaPerOpenid() {
        CustomerRateLimitProperties properties = new CustomerRateLimitProperties();
        properties.setDailyAiLimit(2);
        Clock clock = Clock.fixed(Instant.parse("2026-07-04T00:00:00Z"), ZoneId.of("UTC"));
        CustomerDailyRateLimitService service = new CustomerDailyRateLimitService(properties, clock);

        assertThat(service.tryConsume("openid-1")).isTrue();
        assertThat(service.tryConsume("openid-1")).isTrue();
        assertThat(service.tryConsume("openid-1")).isFalse();
        assertThat(service.tryConsume("openid-2")).isTrue();
    }

    @Test
    void tryConsumeResetsQuotaOnNextDay() {
        CustomerRateLimitProperties properties = new CustomerRateLimitProperties();
        properties.setDailyAiLimit(1);
        MutableClock clock = new MutableClock(Instant.parse("2026-07-04T00:00:00Z"), ZoneId.of("UTC"));
        CustomerDailyRateLimitService service = new CustomerDailyRateLimitService(properties, clock);

        assertThat(service.tryConsume("openid-1")).isTrue();
        assertThat(service.tryConsume("openid-1")).isFalse();

        clock.setInstant(Instant.parse("2026-07-05T00:00:00Z"));

        assertThat(service.tryConsume("openid-1")).isTrue();
    }

    @Test
    void tryConsumeAlwaysAllowsWhenRateLimitDisabled() {
        CustomerRateLimitProperties properties = new CustomerRateLimitProperties();
        properties.setEnabled(false);
        properties.setDailyAiLimit(0);
        CustomerDailyRateLimitService service = new CustomerDailyRateLimitService(
                properties,
                Clock.fixed(Instant.parse("2026-07-04T00:00:00Z"), ZoneId.of("UTC")));

        assertThat(service.tryConsume("openid-1")).isTrue();
        assertThat(service.tryConsume("openid-1")).isTrue();
    }

    private static class MutableClock extends Clock {
        private Instant instant;
        private final ZoneId zone;

        MutableClock(Instant instant, ZoneId zone) {
            this.instant = instant;
            this.zone = zone;
        }

        void setInstant(Instant instant) {
            this.instant = instant;
        }

        @Override
        public ZoneId getZone() {
            return zone;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return new MutableClock(instant, zone);
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
