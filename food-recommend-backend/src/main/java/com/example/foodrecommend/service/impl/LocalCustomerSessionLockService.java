package com.example.foodrecommend.service.impl;

import com.example.foodrecommend.service.CustomerSessionLockService;
import org.springframework.stereotype.Service;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

@Service
public class LocalCustomerSessionLockService implements CustomerSessionLockService {

    private final ConcurrentMap<String, ReentrantLock> locks = new ConcurrentHashMap<>();

    @Override
    public <T> T executeWithSessionLock(String sessionId, Supplier<T> action) {
        ReentrantLock lock = locks.computeIfAbsent(normalize(sessionId), ignored -> new ReentrantLock());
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
