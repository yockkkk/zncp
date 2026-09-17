package com.example.foodrecommend.service;

import com.example.foodrecommend.dto.CustomerReviewSubmitRequest;
import com.example.foodrecommend.dto.CustomerReviewSubmitResponse;

public interface CustomerReviewService {
    /**
     * 顾客提交就餐评价（快速校验并持久化原始记录，非阻塞分发事件）
     */
    CustomerReviewSubmitResponse submitReviews(CustomerReviewSubmitRequest request);
}
