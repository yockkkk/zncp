package com.example.foodrecommend.controller;

import com.example.foodrecommend.common.Result;
import com.example.foodrecommend.dto.CustomerOrderSubmitRequest;
import com.example.foodrecommend.dto.CustomerOrderSubmitResponse;
import com.example.foodrecommend.dto.CustomerRecommendTriggerRequest;
import com.example.foodrecommend.dto.CustomerSessionCheckoutRequest;
import com.example.foodrecommend.dto.CustomerSessionCheckoutResponse;
import com.example.foodrecommend.dto.CustomerSessionBindRequest;
import com.example.foodrecommend.dto.CustomerSessionBindResponse;
import com.example.foodrecommend.dto.CustomerVoiceTextRequest;
import com.example.foodrecommend.dto.CustomerVoiceTextResponse;
import com.example.foodrecommend.dto.RecommendWithScriptDTO;
import com.example.foodrecommend.security.SecurityUtils;
import com.example.foodrecommend.service.CustomerDiningService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping({"/api/customer/session", "/api/customer"})
@RequiredArgsConstructor
public class CustomerDiningController {


    private final CustomerDiningService customerDiningService;
    private final com.example.foodrecommend.service.TableService tableService;

    @PostMapping("/bind")
    public Result<CustomerSessionBindResponse> bindTable(
            @Valid @RequestBody CustomerSessionBindRequest request) {
        request.setOpenid(SecurityUtils.resolveOpenid(request.getOpenid()));
        return Result.success("绑定餐桌成功", customerDiningService.bindTable(request));
    }

    @PostMapping("/voice-text")
    public Result<CustomerVoiceTextResponse> collectVoiceText(
            @Valid @RequestBody CustomerVoiceTextRequest request) {
        request.setOpenid(SecurityUtils.resolveOpenid(request.getOpenid()));
        return Result.success("偏好收集成功", customerDiningService.collectVoiceText(request));
    }

    @PostMapping("/voice")
    public Result<CustomerVoiceTextResponse> collectVoiceAudio(
            @RequestParam("sessionId") String sessionId,
            @RequestParam(value = "openid", required = false) String openid,
            @RequestParam("file") MultipartFile file) {
        return Result.success("语音偏好收集成功",
                customerDiningService.collectVoiceAudio(sessionId, SecurityUtils.resolveOpenid(openid), file));
    }

    @PostMapping("/tags/update")
    public Result<CustomerVoiceTextResponse> updateTags(
            @Valid @RequestBody com.example.foodrecommend.dto.CustomerTagUpdateRequest request) {
        request.setOpenid(SecurityUtils.resolveOpenid(request.getOpenid()));
        return Result.success("偏好已更新", customerDiningService.updateStructuredTags(request));
    }

    @PostMapping("/tags/reset")
    public Result<CustomerSessionBindResponse> resetTags(
            @Valid @RequestBody com.example.foodrecommend.dto.CustomerSessionResetRequest request) {
        request.setOpenid(SecurityUtils.resolveOpenid(request.getOpenid()));
        return Result.success("偏好已清空，可重新录入", customerDiningService.resetTags(request));
    }

    @PostMapping("/recommend/trigger")
    public Result<RecommendWithScriptDTO> triggerRecommendation(
            @Valid @RequestBody CustomerRecommendTriggerRequest request) {
        request.setOpenid(SecurityUtils.resolveOpenid(request.getOpenid()));
        return Result.success("推荐生成成功", customerDiningService.triggerRecommendation(request));
    }

    /** 顾客从 AI 推荐菜单勾选采纳后提交，扣库存并把点单实时推给服务员 */
    @PostMapping("/order/submit")
    public Result<CustomerOrderSubmitResponse> submitOrder(
            @Valid @RequestBody CustomerOrderSubmitRequest request) {
        request.setOpenid(SecurityUtils.resolveOpenid(request.getOpenid()));
        return Result.success("已通知服务员", customerDiningService.submitOrder(request));
    }

    @PostMapping("/checkout")
    public Result<CustomerSessionCheckoutResponse> checkoutSession(
            @Valid @RequestBody CustomerSessionCheckoutRequest request) {
        request.setOpenid(SecurityUtils.resolveOpenid(request.getOpenid()));
        return Result.success("结账成功", customerDiningService.checkoutSession(request));
    }

    /** 顾客线上补缴异常清台挂账（微信支付结账） */
    @PostMapping("/session/{sessionId}/repay")
    public Result<com.example.foodrecommend.dto.AbnormalTableClearVO> repaySession(
            @org.springframework.web.bind.annotation.PathVariable("sessionId") String sessionId,
            @RequestBody(required = false) com.example.foodrecommend.dto.RepayAbnormalClearRequest request) {
        if (request == null) {
            request = new com.example.foodrecommend.dto.RepayAbnormalClearRequest();
        }
        if (request.getChannel() == null || request.getChannel().trim().isEmpty()) {
            request.setChannel("WECHAT_ONLINE");
        }
        if (request.getOperator() == null || request.getOperator().trim().isEmpty()) {
            request.setOperator("顾客微信自主补缴");
        }
        return Result.success("补缴结账成功，感谢您的光临与诚信！", tableService.repayBySessionId(sessionId, request));
    }

    /** 顾客线上补缴异常清台挂账（按订单ID反查补缴） */
    @PostMapping("/order/{orderId}/repay")
    public Result<com.example.foodrecommend.dto.AbnormalTableClearVO> repayOrder(
            @org.springframework.web.bind.annotation.PathVariable("orderId") Long orderId,
            @RequestBody(required = false) com.example.foodrecommend.dto.RepayAbnormalClearRequest request) {
        if (request == null) {
            request = new com.example.foodrecommend.dto.RepayAbnormalClearRequest();
        }
        if (request.getChannel() == null || request.getChannel().trim().isEmpty()) {
            request.setChannel("WECHAT_ONLINE");
        }
        if (request.getOperator() == null || request.getOperator().trim().isEmpty()) {
            request.setOperator("顾客微信自主补缴");
        }
        return Result.success("补缴结账成功，感谢您的光临与诚信！", tableService.repayByOrderId(orderId, request));
    }

    /** 查询当前就餐会话状态与实时订单进度 */
    @GetMapping("/status")
    public Result<com.example.foodrecommend.dto.CustomerDiningSessionStatusResponse> getSessionStatus(
            @RequestParam("sessionId") String sessionId,
            @RequestParam(value = "openid", required = false) String openid) {
        return Result.success(customerDiningService.getSessionStatus(sessionId, SecurityUtils.resolveOpenid(openid)));
    }

    /** 顾客自主选菜：获取全店菜品列表（按分类分组） */
    @GetMapping("/dishes")
    public Result<java.util.List<com.example.foodrecommend.dto.DishCategoryGroupDTO>> getStoreDishes(
            @RequestParam(value = "storeId", required = false) Long storeId,
            @RequestParam(value = "category", required = false) String category,
            @RequestParam(value = "keyword", required = false) String keyword) {
        return Result.success(customerDiningService.getStoreDishesGrouped(storeId, category, keyword));
    }

    /** 查询顾客历史消费点单记录 */
    @GetMapping({"/orders/history", "/order/history"})
    public Result<java.util.List<com.example.foodrecommend.dto.CustomerOrderHistoryDTO>> getOrderHistory(
            @RequestParam(value = "openid", required = false) String openid,
            @RequestParam(value = "storeId", required = false) Long storeId) {
        return Result.success(customerDiningService.getOrderHistory(SecurityUtils.resolveOpenid(openid), storeId));
    }

    /** 顾客端查询当前门店餐桌列表及其实时占用状态（空闲/就餐中/待清台） */
    @GetMapping({"/tables", "/session/tables"})
    public Result<java.util.List<com.example.foodrecommend.dto.TableDTO>> getCustomerTables(
            @RequestParam(value = "storeId", required = false) Long storeId) {
        Long targetStoreId = storeId != null ? storeId : 1L;
        return Result.success(customerDiningService.getCustomerTables(targetStoreId));
    }

    /** 检测顾客当前是否有未结账的就餐会话与订单（支持重进恢复与跨桌防呆） */
    @GetMapping({"/active", "/session/active"})
    public Result<com.example.foodrecommend.dto.CustomerActiveSessionDTO> getActiveSession(
            @RequestParam(value = "openid", required = false) String openid,
            @RequestParam(value = "storeId", required = false) Long storeId) {
        return Result.success(customerDiningService.getActiveSession(SecurityUtils.resolveOpenid(openid), storeId));
    }

    /** 释放无点单的空开台餐桌，杜绝假占用 */
    @PostMapping({"/session/cancel-empty", "/session/release-empty"})
    public Result<java.util.Map<String, Object>> cancelEmptySession(
            @RequestBody(required = false) java.util.Map<String, Object> params) {
        String sessionId = params != null && params.get("sessionId") != null ? params.get("sessionId").toString() : null;
        Long tableId = null;
        if (params != null && params.get("tableId") != null) {
            try {
                tableId = Long.valueOf(params.get("tableId").toString());
            } catch (Exception ignored) {}
        }
        Long storeId = null;
        if (params != null && params.get("storeId") != null) {
            try {
                storeId = Long.valueOf(params.get("storeId").toString());
            } catch (Exception ignored) {}
        }
        String openid = params != null && params.get("openid") != null ? params.get("openid").toString() : null;
        openid = SecurityUtils.resolveOpenid(openid);
        return Result.success("空餐桌会话已释放", customerDiningService.cancelEmptySession(sessionId, tableId, storeId, openid));
    }
}

