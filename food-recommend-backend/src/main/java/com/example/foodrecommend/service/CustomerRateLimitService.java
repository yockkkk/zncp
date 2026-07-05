package com.example.foodrecommend.service;

public interface CustomerRateLimitService {
    boolean tryConsume(String openid);
}
