package com.example.foodrecommend.controller;

import com.example.foodrecommend.common.Result;
import com.example.foodrecommend.dto.CustomerOrderReviewDetailDTO;
import com.example.foodrecommend.dto.CustomerReviewSubmitRequest;
import com.example.foodrecommend.dto.CustomerReviewSubmitResponse;
import com.example.foodrecommend.security.SecurityUtils;
import com.example.foodrecommend.service.CustomerReviewService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 顾客就餐评价控制器
 * 公开访问（SecurityConfig permitAll）
 */
@Slf4j
@Tag(name = "顾客端-评价", description = "顾客就餐后对菜品的非阻塞评价接入、查询与事件分发")
@RestController
@RequestMapping("/api/customer/session")
@RequiredArgsConstructor
public class CustomerReviewController {

    private final CustomerReviewService customerReviewService;

    @Operation(summary = "提交菜品评价", description = "非阻塞接收顾客就餐评价，快速落库并异步触发菜品风味演化")
    @PostMapping("/review")
    public Result<CustomerReviewSubmitResponse> submitReview(
            @Valid @RequestBody CustomerReviewSubmitRequest request) {
        log.info("[CustomerReviewController] Received review submission for orderId={}, sessionId={}, dishCount={}",
                request.getOrderId(), request.getSessionId(), request.getReviews() != null ? request.getReviews().size() : 0);
        request.setOpenid(SecurityUtils.resolveOpenid(request.getOpenid()));
        CustomerReviewSubmitResponse response = customerReviewService.submitReviews(request);
        return Result.success("评价已收到，感谢您的反馈！", response);
    }

    @Operation(summary = "查询订单就餐评价", description = "按订单ID或就餐会话查询已提交的评价与标签（供【查看我的评价】使用）")
    @GetMapping("/reviews")
    public Result<CustomerOrderReviewDetailDTO> getOrderReviews(
            @RequestParam(value = "orderId", required = false) Long orderId,
            @RequestParam(value = "sessionId", required = false) String sessionId,
            @RequestParam(value = "openid", required = false) String openid) {
        log.info("[CustomerReviewController] Querying review for orderId={}, sessionId={}, openid={}",
                orderId, sessionId, openid);
        CustomerOrderReviewDetailDTO detail = customerReviewService.getOrderReviewDetail(
                orderId, sessionId, SecurityUtils.resolveOpenid(openid));
        return Result.success(detail);
    }
}
