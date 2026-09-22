package com.example.foodrecommend.service;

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
import org.springframework.web.multipart.MultipartFile;

public interface CustomerDiningService {
    CustomerSessionBindResponse bindTable(CustomerSessionBindRequest request);

    CustomerVoiceTextResponse collectVoiceText(CustomerVoiceTextRequest request);

    CustomerVoiceTextResponse collectVoiceAudio(String sessionId, String openid, MultipartFile file);
 
    /** 顾客端通过结构化选项卡直接更新偏好，无需走语音/LLM文本理解 */
    CustomerVoiceTextResponse updateStructuredTags(com.example.foodrecommend.dto.CustomerTagUpdateRequest request);

    RecommendWithScriptDTO triggerRecommendation(CustomerRecommendTriggerRequest request);

    CustomerSessionCheckoutResponse checkoutSession(CustomerSessionCheckoutRequest request);

    /** 顾客从 AI 推荐菜单勾选确认后提交，扣减库存并实时通知服务员 */
    CustomerOrderSubmitResponse submitOrder(CustomerOrderSubmitRequest request);

    /** 顾客重置当前桌台偏好与已推荐状态，支持重新录入 */
    CustomerSessionBindResponse resetTags(com.example.foodrecommend.dto.CustomerSessionResetRequest request);

    /** 查询当前桌台会话就餐与订单聚合状态（实时同步上菜进度） */
    com.example.foodrecommend.dto.CustomerDiningSessionStatusResponse getSessionStatus(String sessionId, String openid);

    /** 顾客自主点餐：获取全店菜品分类及列表 */
    java.util.List<com.example.foodrecommend.dto.DishCategoryGroupDTO> getStoreDishesGrouped(Long storeId, String category, String keyword);

    /** 查询顾客历史点单记录列表 */
    java.util.List<com.example.foodrecommend.dto.CustomerOrderHistoryDTO> getOrderHistory(String openid, Long storeId);

    /** 顾客查询门店餐桌实时占用列表（空闲/就餐中/待清台） */
    java.util.List<com.example.foodrecommend.dto.TableDTO> getCustomerTables(Long storeId);

    /** 检测顾客当前是否有进行中未结账的就餐会话与订单 */
    com.example.foodrecommend.dto.CustomerActiveSessionDTO getActiveSession(String openid, Long storeId);

    /** 检测并释放无点单的空开台会话，防止员工/顾客误开台产生假占用 */
    java.util.Map<String, Object> cancelEmptySession(String sessionId, Long tableId, Long storeId, String openid);

    /** 兼容别名方法 */
    default java.util.List<com.example.foodrecommend.dto.CustomerOrderHistoryDTO> getCustomerOrderHistory(String openid, Long storeId) {
        return getOrderHistory(openid, storeId);
    }
}

