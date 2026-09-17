package com.example.foodrecommend.service;

import com.example.foodrecommend.dto.DishAnomalyVO;
import com.example.foodrecommend.dto.DishEvolutionVO;
import com.example.foodrecommend.event.ReviewSubmittedEvent;

import java.util.List;

/**
 * 菜品风味动态演化与智能体协同总线接口
 */
public interface DishEvolutionEngine {

    /**
     * 处理顾客就餐后异步评价批次事件
     * 顺序触发 Agent-A1 -> Agent-A2 -> Agent-A3 -> Agent-A4 协同流水线
     */
    void processReviewBatch(ReviewSubmittedEvent event);

    /**
     * 查询指定菜品的动态风味画像与演化标签（含冷启动累积状态）
     */
    DishEvolutionVO getDishEvolution(Long dishId);

    /**
     * 查询所有未解决的菜品异常告警与主厨调优建议
     */
    List<DishAnomalyVO> getUnresolvedAnomalies(Long storeId);
}
