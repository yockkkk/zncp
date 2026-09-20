package com.example.foodrecommend.service;

import com.example.foodrecommend.dto.CustomerOrderItemDTO;
import com.example.foodrecommend.dto.RecommendWithScriptDTO;
import com.example.foodrecommend.entity.DiningSession;
import com.example.foodrecommend.entity.StoreTable;

import java.util.List;

public interface WaiterNotificationService {
    void publishRecommendationReady(DiningSession session, StoreTable table, RecommendWithScriptDTO result);

    /** 顾客扫码自助点单确认后，把已采纳菜品实时推给这桌服务员 */
    void publishCustomerOrder(DiningSession session, StoreTable table, Long recordId, List<CustomerOrderItemDTO> items);

    /** 顾客扫码自助点单确认后，把已采纳菜品实时推给这桌服务员（包含 openid 追溯） */
    void publishCustomerOrder(DiningSession session, StoreTable table, Long recordId, List<CustomerOrderItemDTO> items, String openid);

    /** 顾客结账后，推送待清桌通知给服务员 */
    void publishTableDirty(DiningSession session, StoreTable table);

    /** 查询门店点单列表（支持按状态过滤） */
    List<com.example.foodrecommend.dto.WaiterOrderDTO> listOrders(Long storeId, String status, int limit);

    /** 查询门店点单列表（支持按状态与服务员过滤） */
    List<com.example.foodrecommend.dto.WaiterOrderDTO> listOrders(Long storeId, String status, Long waiterId, int limit);

    /** 按桌台会话查询点单列表 */
    List<com.example.foodrecommend.dto.WaiterOrderDTO> listOrdersBySessionId(String sessionId);

    /** 更新点单处理状态（接单、完成上菜等） */
    com.example.foodrecommend.dto.WaiterOrderDTO updateOrderStatus(Long orderId, String newStatus, Long waiterId);

    /** 更新订单中指定菜品的状态（COOKING, READY, SERVED, RETURNED） */
    com.example.foodrecommend.dto.WaiterOrderDTO updateDishStatus(Long orderId, Long dishId, String status, Long waiterId);

    /** 根据桌号和菜品名称更新菜品状态 */
    com.example.foodrecommend.dto.WaiterOrderDTO updateDishStatusByTableAndDish(Long storeId, String tableNumber, String dishName, String status, Long waiterId);
}
