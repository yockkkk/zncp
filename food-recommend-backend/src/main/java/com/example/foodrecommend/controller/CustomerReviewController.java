package com.example.foodrecommend.controller;

import com.example.foodrecommend.common.Result;
import com.example.foodrecommend.dto.CustomerReviewSubmitRequest;
import com.example.foodrecommend.dto.CustomerReviewSubmitResponse;
import com.example.foodrecommend.service.CustomerReviewService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 顾客就餐评价控制器
 * 公开访问（SecurityConfig permitAll）
 */
@Slf4j
@Tag(name = "顾客端-评价", description = "顾客就餐后对菜品的非阻塞评价接入与事件分发")
@RestController
@RequestMapping("/api/customer/session")
@RequiredArgsConstructor
public class CustomerReviewController {

    private final CustomerReviewService customerReviewService;

    @Operation(summary = "提交菜品评价", description = "非阻塞接收顾客就餐评价，快速落库并异步触发菜品风味演化")
    @PostMapping("/review")
    public Result<CustomerReviewSubmitResponse> submitReview(
            @Valid @RequestBody CustomerReviewSubmitRequest request) {
        log.info("[CustomerReviewController] Received review submission for sessionId={}, dishCount={}",
                request.getSessionId(), request.getReviews() != null ? request.getReviews().size() : 0);
        CustomerReviewSubmitResponse response = customerReviewService.submitReviews(request);
        return Result.success("评价已收到，感谢您的反馈！", response);
    }
}
