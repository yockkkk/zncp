package com.example.foodrecommend.service;

import com.example.foodrecommend.dto.CustomerOrderReviewDetailDTO;
import com.example.foodrecommend.dto.CustomerReviewSubmitRequest;
import com.example.foodrecommend.dto.CustomerReviewSubmitResponse;

public interface CustomerReviewService {
    /**
     * 顾客提交就餐评价（快速校验并持久化原始记录，非阻塞分发事件）
     */
    CustomerReviewSubmitResponse submitReviews(CustomerReviewSubmitRequest request);

    /**
     * 查询订单就餐评价详情（供【查看我的评价】流转使用）
     *
     * @param orderId   订单通知事件ID
     * @param sessionId 就餐会话ID（可选兜底）
     * @param openid    顾客微信OpenID（可选校验）
     * @return 订单评价详情DTO
     */
    CustomerOrderReviewDetailDTO getOrderReviewDetail(Long orderId, String sessionId, String openid);
}
