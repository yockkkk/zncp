package com.example.foodrecommend.service;

import com.example.foodrecommend.dto.DishQualityOverviewVO;
import com.example.foodrecommend.dto.OwnerCustomerVO;
import com.example.foodrecommend.dto.OwnerOrderTraceVO;

import java.util.List;

/**
 * 管理端顾客消费记录溯源与菜品质量看板服务
 */
public interface OwnerCustomerService {

    /**
     * 查询顾客列表及消费聚合统计
     */
    List<OwnerCustomerVO> listCustomers(String keyword, Long storeId);

    /**
     * 查询指定顾客的完整历史订单与溯源明细
     */
    List<OwnerOrderTraceVO> getCustomerOrders(String openid, Long storeId);

    /**
     * 多维度异常订单溯源追查（按桌号、订单号、会话ID等）
     */
    List<OwnerOrderTraceVO> traceOrders(Long orderId, String tableNumber, String sessionId, String openid, String status, Long storeId);

    /**
     * 查询菜品品质口碑与动态演化看板概览
     */
    DishQualityOverviewVO getQualityOverview(Long storeId);
}
