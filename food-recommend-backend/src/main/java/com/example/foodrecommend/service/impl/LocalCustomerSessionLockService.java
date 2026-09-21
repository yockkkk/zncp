package com.example.foodrecommend.service.impl;

import com.example.foodrecommend.service.CustomerSessionLockService;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

/**
 * 进程内会话锁（CON-2）。
 *
 * <p>锁表改用 Caffeine（限容 + 访问后过期），避免历史会话锁对象永不回收导致的
 * 内存缓慢增长。注意：该锁仅在单 JVM 内有效，多实例部署需替换为分布式锁
 * （如 Redis SET NX 或数据库行锁）。</p>
 */
@Service
public class LocalCustomerSessionLockService implements CustomerSessionLockService {

    private static final int MAX_LOCKS = 10_000;

    private final Cache<String, ReentrantLock> locks = Caffeine.newBuilder()
            .maximumSize(MAX_LOCKS)
            .expireAfterAccess(Duration.ofMinutes(30))
            .build();

    @Override
    public <T> T executeWithSessionLock(String sessionId, Supplier<T> action) {
        ReentrantLock lock = locks.get(normalize(sessionId), ignored -> new ReentrantLock());
        lock.lock();
        try {
            return action.get();
        } finally {
            lock.unlock();
        }
    }

    private String normalize(String sessionId) {
        if (sessionId == null || sessionId.trim().isEmpty()) {
            return "unknown";
        }
        return sessionId.trim();
    }
}
