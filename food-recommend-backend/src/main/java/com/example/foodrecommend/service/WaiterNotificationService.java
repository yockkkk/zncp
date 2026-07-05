package com.example.foodrecommend.service;

import com.example.foodrecommend.dto.RecommendWithScriptDTO;
import com.example.foodrecommend.entity.DiningSession;
import com.example.foodrecommend.entity.StoreTable;

public interface WaiterNotificationService {
    void publishRecommendationReady(DiningSession session, StoreTable table, RecommendWithScriptDTO result);
}
