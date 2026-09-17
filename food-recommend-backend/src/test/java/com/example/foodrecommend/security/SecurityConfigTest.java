package com.example.foodrecommend.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

@WebMvcTest(controllers = SecurityConfigTest.DummyController.class)
@Import({SecurityConfig.class, SecurityConfigTest.DummyController.class})
class SecurityConfigTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private JwtAuthenticationFilter jwtAuthenticationFilter;

    @MockBean private com.example.foodrecommend.mapper.CustomerGlobalProfileMapper customerGlobalProfileMapper;
    @MockBean private com.example.foodrecommend.mapper.DiningSessionMapper diningSessionMapper;
    @MockBean private com.example.foodrecommend.mapper.DiningSessionMemberMapper diningSessionMemberMapper;
    @MockBean private com.example.foodrecommend.mapper.DishMapper dishMapper;
    @MockBean private com.example.foodrecommend.mapper.FeedbackIndexDlqMapper feedbackIndexDlqMapper;
    @MockBean private com.example.foodrecommend.mapper.PromptTemplateMapper promptTemplateMapper;
    @MockBean private com.example.foodrecommend.mapper.RecommendationFeedbackMapper recommendationFeedbackMapper;
    @MockBean private com.example.foodrecommend.mapper.RecommendationRecordMapper recommendationRecordMapper;
    @MockBean private com.example.foodrecommend.mapper.StoreMapper storeMapper;
    @MockBean private com.example.foodrecommend.mapper.StoreTableMapper storeTableMapper;
    @MockBean private com.example.foodrecommend.mapper.UserMapper userMapper;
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
    void permitsWebSocketHandshakeEndpoint() throws Exception {
        mockMvc.perform(get("/ws"))
                .andExpect(status().isOk());
    }

    @RestController
    public static class DummyController {
        @GetMapping("/ws")
        String ws() {
            return "ok";
        }
    }
}
