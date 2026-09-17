package com.example.foodrecommend.service;

import com.example.foodrecommend.dto.DishAnomalyVO;
import com.example.foodrecommend.dto.DishEvolutionVO;

import java.util.List;

public interface DishEvolutionQueryService {
    /**
     * 获取指定菜品的动态风味画像与演化标签
     */
    DishEvolutionVO getDishEvolution(Long dishId);

    /**
     * 查询菜品品质异常告警列表
     */
    List<DishAnomalyVO> listAnomalies(Long storeId, Long dishId, Boolean resolved, String severity);

    /**
     * 标记异常已解决
     */
    void resolveAnomaly(Long anomalyId, String resolutionNotes);
}
