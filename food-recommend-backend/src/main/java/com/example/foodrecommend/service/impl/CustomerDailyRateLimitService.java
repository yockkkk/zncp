package com.example.foodrecommend.service.impl;

import com.example.foodrecommend.config.CustomerRateLimitProperties;
import com.example.foodrecommend.service.CustomerRateLimitService;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 顾客 AI 调用日限流（SEC-5 / CON-2）。
 *
 * <p>限流 key 为 openid——该值自 SEC-1 起由控制器以 JWT 令牌身份写入，不可再由客户端
 * 任意变造。计数存储改用 Caffeine（限容 + 过期自动淘汰），杜绝伪造 key 撑爆内存的
 * 内存增长型 DoS；并增加全局限额兜底，防止单点身份爆破整体 LLM 调用预算。</p>
 */
@Service
public class CustomerDailyRateLimitService implements CustomerRateLimitService {

    /** 单身份计数上限（超出最老/最久未写条目自动淘汰） */
    private static final int MAX_IDENTITY_KEYS = 50_000;

    private final CustomerRateLimitProperties properties;
    private final Clock clock;
    private final Cache<String, DailyCounter> counters;
    private final AtomicInteger globalCount = new AtomicInteger();
    private volatile LocalDate globalDate;

    @Autowired
    public CustomerDailyRateLimitService(CustomerRateLimitProperties properties) {
        this(properties, Clock.systemDefaultZone());
    }

    CustomerDailyRateLimitService(CustomerRateLimitProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
        this.counters = Caffeine.newBuilder()
                .maximumSize(MAX_IDENTITY_KEYS)
                .expireAfterWrite(Duration.ofDays(2))
                .build();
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
        LocalDate today = LocalDate.now(clock);

        // 全局限额兜底：单实例每日 AI 调用总量上限，防整体预算被打穿
        int globalLimit = properties.getDailyGlobalLimit();
        if (globalLimit > 0 && incrementGlobal(today) > globalLimit) {
            return false;
        }

        String key = normalize(openid);
        DailyCounter counter = counters.asMap().compute(key, (ignored, existing) -> {
            if (existing == null || !existing.date.equals(today)) {
                return new DailyCounter(today);
            }
            return existing;
        });
        return counter.count.incrementAndGet() <= limit;
    }

    private int incrementGlobal(LocalDate today) {
        // 非严格并发的日重置：偶发跨零点误差可接受（兜底阀，非精确计量）
        if (!today.equals(globalDate)) {
            synchronized (this) {
                if (!today.equals(globalDate)) {
                    globalDate = today;
                    globalCount.set(0);
                }
            }
        }
        return globalCount.incrementAndGet();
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
