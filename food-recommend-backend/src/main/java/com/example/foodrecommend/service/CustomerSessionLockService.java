package com.example.foodrecommend.service;

import java.util.function.Supplier;

public interface CustomerSessionLockService {
    <T> T executeWithSessionLock(String sessionId, Supplier<T> action);
}
