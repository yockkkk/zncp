package com.example.foodrecommend.service.impl;

import com.example.foodrecommend.config.CustomerRateLimitProperties;
import com.example.foodrecommend.service.CustomerRateLimitService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicInteger;

@Service
public class CustomerDailyRateLimitService implements CustomerRateLimitService {

    private final CustomerRateLimitProperties properties;
    private final Clock clock;
    private final ConcurrentMap<String, DailyCounter> counters = new ConcurrentHashMap<>();

    @Autowired
    public CustomerDailyRateLimitService(CustomerRateLimitProperties properties) {
        this(properties, Clock.systemDefaultZone());
    }

    CustomerDailyRateLimitService(CustomerRateLimitProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
    }

    @Override
    public boolean tryConsume(String openid) {
        if (!properties.isEnabled()) {
            return true;
        }
        int limit = properties.getDailyAiLimit();
        if (limit <= 0) {
            return false;
        }
        String key = normalize(openid);
        LocalDate today = LocalDate.now(clock);
        DailyCounter counter = counters.compute(key, (ignored, existing) -> {
            if (existing == null || !existing.date.equals(today)) {
                return new DailyCounter(today);
            }
            return existing;
        });
        return counter.count.incrementAndGet() <= limit;
    }

    private String normalize(String openid) {
        if (openid == null || openid.trim().isEmpty()) {
            return "anonymous";
        }
        return openid.trim();
    }

    private static class DailyCounter {
        private final LocalDate date;
        private final AtomicInteger count = new AtomicInteger();

        private DailyCounter(LocalDate date) {
            this.date = date;
        }
    }
}
