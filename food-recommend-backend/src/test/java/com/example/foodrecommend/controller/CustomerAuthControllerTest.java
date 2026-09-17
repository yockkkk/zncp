package com.example.foodrecommend.controller;

import com.example.foodrecommend.dto.CustomerWxLoginResponse;
import com.example.foodrecommend.security.JwtAuthenticationFilter;
import com.example.foodrecommend.security.SecurityConfig;
import com.example.foodrecommend.service.CustomerAuthService;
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
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = CustomerAuthController.class)
@Import(SecurityConfig.class)
class CustomerAuthControllerTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;

    @MockBean private CustomerAuthService customerAuthService;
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
    void wxLogin_isPublicAndReturnsCustomerOpenid() throws Exception {
        CustomerWxLoginResponse response = new CustomerWxLoginResponse();
        response.setOpenid("openid-1");
        response.setUnionid("union-1");
        when(customerAuthService.wxLogin(any())).thenReturn(response);

        mockMvc.perform(post("/api/customer/auth/wx-login")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(java.util.Map.of("code", "wx-code"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.openid").value("openid-1"))
                .andExpect(jsonPath("$.data.unionid").value("union-1"));

        verify(customerAuthService).wxLogin(any());
        verifyNoInteractions(userMapper);
    }
}
