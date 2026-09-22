package com.example.foodrecommend.controller;

import com.example.foodrecommend.common.BusinessException;
import com.example.foodrecommend.dto.CustomerSessionCheckoutResponse;
import com.example.foodrecommend.dto.CustomerSessionBindResponse;
import com.example.foodrecommend.dto.CustomerVoiceTextResponse;
import com.example.foodrecommend.security.JwtAuthenticationFilter;
import com.example.foodrecommend.security.SecurityConfig;
import com.example.foodrecommend.service.CustomerDiningService;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.springframework.security.test.context.support.WithMockUser;

@WebMvcTest(controllers = CustomerDiningController.class)
@Import(SecurityConfig.class)
@WithMockUser(roles = {"CUSTOMER"})
class CustomerDiningControllerTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;

    @MockBean private CustomerDiningService customerDiningService;
    /** yyy 侧为 Controller 新增了还款接口（repaySession），引入 TableService 依赖 */
    @MockBean private com.example.foodrecommend.service.TableService tableService;
    @MockBean private JwtAuthenticationFilter jwtAuthenticationFilter;
    @MockBean private com.example.foodrecommend.security.JwtTokenProvider jwtTokenProvider;

    @MockBean private com.example.foodrecommend.mapper.UserMapper userMapper;
    @MockBean private com.example.foodrecommend.mapper.DishMapper dishMapper;
    @MockBean private com.example.foodrecommend.mapper.PromptTemplateMapper promptTemplateMapper;
    @MockBean private com.example.foodrecommend.mapper.RecommendationRecordMapper recommendationRecordMapper;
    @MockBean private com.example.foodrecommend.mapper.RecommendationFeedbackMapper recommendationFeedbackMapper;
    @MockBean private com.example.foodrecommend.mapper.FeedbackIndexDlqMapper feedbackIndexDlqMapper;
    @MockBean private com.example.foodrecommend.mapper.StoreMapper storeMapper;
    @MockBean private com.example.foodrecommend.mapper.StoreTableMapper storeTableMapper;
    @MockBean private com.example.foodrecommend.mapper.DiningSessionMapper diningSessionMapper;
    @MockBean private com.example.foodrecommend.mapper.DiningSessionMemberMapper diningSessionMemberMapper;
    @MockBean private com.example.foodrecommend.mapper.CustomerGlobalProfileMapper customerGlobalProfileMapper;
    @MockBean private com.example.foodrecommend.mapper.WaiterNotificationEventMapper waiterNotificationEventMapper;
    @MockBean private com.example.foodrecommend.mapper.AbnormalTableClearLogMapper abnormalTableClearLogMapper;
    @MockBean private com.example.foodrecommend.mapper.DishAnomalyLogMapper dishAnomalyLogMapper;
    @MockBean private com.example.foodrecommend.mapper.DishReviewMapper dishReviewMapper;
    @MockBean private com.example.foodrecommend.mapper.DishReviewTagMapper dishReviewTagMapper;
    @MockBean private com.example.foodrecommend.mapper.DishTagEvolutionMapper dishTagEvolutionMapper;
    @MockBean private com.example.foodrecommend.mapper.DishTagMapper dishTagMapper;
    @MockBean private com.example.foodrecommend.mapper.DataAnalyticsMapper dataAnalyticsMapper;

    @BeforeEach
    void configureFilterCallThrough() throws Exception {
        doAnswer(invocation -> {
            FilterChain chain = invocation.getArgument(2);
            chain.doFilter(invocation.getArgument(0), invocation.getArgument(1));
            return null;
        }).when(jwtAuthenticationFilter).doFilter(
                any(ServletRequest.class), any(ServletResponse.class), any(FilterChain.class));
    }

    @Test
    void bindTable_isPublicAndReturnsSessionPayload() throws Exception {
        CustomerSessionBindResponse response = new CustomerSessionBindResponse();
        response.setSessionId("sess_1");
        response.setStoreId(1L);
        response.setTableId(12L);
        response.setTableNumber("A03");
        response.setNewSession(true);
        when(customerDiningService.bindTable(any())).thenReturn(response);

        String body = objectMapper.writeValueAsString(java.util.Map.of(
                "storeId", 1,
                "tableId", 12,
                "openid", "openid-1"
        ));

        mockMvc.perform(post("/api/customer/session/bind")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.sessionId").value("sess_1"))
                .andExpect(jsonPath("$.data.tableNumber").value("A03"));

        verify(customerDiningService).bindTable(any());
    }

    @Test
    void collectVoiceAudio_isPublicAndReturnsParsedSessionTags() throws Exception {
        CustomerVoiceTextResponse response = new CustomerVoiceTextResponse();
        response.setSessionId("sess_1");
        response.setParsedText("三个人，不吃香菜");
        response.setRecommendationReady(true);
        when(customerDiningService.collectVoiceAudio(any(), any(), any())).thenReturn(response);

        MockMultipartFile file = new MockMultipartFile(
                "file",
                "voice.mp3",
                "audio/mpeg",
                "fake audio".getBytes(java.nio.charset.StandardCharsets.UTF_8));

        mockMvc.perform(multipart("/api/customer/session/voice")
                        .file(file)
                        .param("sessionId", "sess_1")
                        .param("openid", "openid-1")
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.parsedText").value("三个人，不吃香菜"))
                .andExpect(jsonPath("$.data.recommendationReady").value(true));

        verify(customerDiningService).collectVoiceAudio(any(), any(), any());
    }

    @Test
    void collectVoiceAudio_returnsTooManyRequestsWhenRateLimited() throws Exception {
        when(customerDiningService.collectVoiceAudio(any(), any(), any()))
                .thenThrow(new BusinessException(429, "今日智能点餐次数已达上限，请联系服务员或稍后再试"));

        MockMultipartFile file = new MockMultipartFile(
                "file",
                "voice.mp3",
                "audio/mpeg",
                "fake audio".getBytes(java.nio.charset.StandardCharsets.UTF_8));

        mockMvc.perform(multipart("/api/customer/session/voice")
                        .file(file)
                        .param("sessionId", "sess_1")
                        .param("openid", "openid-1")
                        .with(csrf()))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value(429))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("今日智能点餐次数已达上限")));
    }

    @Test
    void checkoutSession_isPublicAndReturnsClosedSessionStatus() throws Exception {
        CustomerSessionCheckoutResponse response = new CustomerSessionCheckoutResponse();
        response.setSessionId("sess_1");
        response.setSessionStatus("PAID");
        response.setTableId(12L);
        response.setTableStatus(2);
        when(customerDiningService.checkoutSession(any())).thenReturn(response);

        String body = objectMapper.writeValueAsString(java.util.Map.of(
                "sessionId", "sess_1",
                "openid", "openid-1"
        ));

        mockMvc.perform(post("/api/customer/session/checkout")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.sessionId").value("sess_1"))
                .andExpect(jsonPath("$.data.sessionStatus").value("PAID"))
                .andExpect(jsonPath("$.data.tableStatus").value(2));

        verify(customerDiningService).checkoutSession(any());
    }

    @Test
    void getOrderHistory_isPublicAndReturnsHistoryDTOList() throws Exception {
        com.example.foodrecommend.dto.CustomerOrderHistoryDTO dto = new com.example.foodrecommend.dto.CustomerOrderHistoryDTO();
        dto.setOrderId(101L);
        dto.setTableNumber("A01");
        dto.setPartySize(3);
        dto.setStatus("PENDING");
        when(customerDiningService.getOrderHistory(org.mockito.ArgumentMatchers.eq("openid-1"), any()))
                .thenReturn(java.util.List.of(dto));

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/customer/orders/history")
                        .param("openid", "openid-1")
                        .param("storeId", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data[0].orderId").value(101))
                .andExpect(jsonPath("$.data[0].tableNumber").value("A01"));

        verify(customerDiningService).getOrderHistory(org.mockito.ArgumentMatchers.eq("openid-1"), any());
    }

    @Test
    void cancelEmptySession_releasesTableSuccessfully() throws Exception {
        java.util.Map<String, Object> resp = new java.util.HashMap<>();
        resp.put("released", true);
        resp.put("sessionId", "sess_empty_123");
        resp.put("tableId", 3L);
        when(customerDiningService.cancelEmptySession(any(), any(), any(), any())).thenReturn(resp);

        mockMvc.perform(post("/api/customer/session/cancel-empty")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sessionId\":\"sess_empty_123\",\"tableId\":3}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.released").value(true))
                .andExpect(jsonPath("$.data.sessionId").value("sess_empty_123"));

        verify(customerDiningService).cancelEmptySession(any(), any(), any(), any());
    }
}

