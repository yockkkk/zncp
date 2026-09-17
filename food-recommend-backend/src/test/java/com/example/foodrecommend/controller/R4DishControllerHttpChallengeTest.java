package com.example.foodrecommend.controller;

import com.example.foodrecommend.common.BusinessException;
import com.example.foodrecommend.mapper.*;
import com.example.foodrecommend.security.JwtAuthenticationFilter;
import com.example.foodrecommend.security.SecurityConfig;
import com.example.foodrecommend.service.DishService;
import com.example.foodrecommend.service.RecommendService;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Empirical challenger test suite for R4: DishController HTTP Endpoints & Exception Handling.
 */
@WebMvcTest(controllers = DishController.class)
@Import(SecurityConfig.class)
public class R4DishControllerHttpChallengeTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;

    @MockBean private DishService dishService;
    @MockBean private RecommendService recommendService;

    @MockBean private JwtAuthenticationFilter jwtAuthenticationFilter;
    @MockBean private com.example.foodrecommend.security.JwtTokenProvider jwtTokenProvider;
    @MockBean private UserMapper userMapper;
    @MockBean private DishMapper dishMapper;
    @MockBean private PromptTemplateMapper promptTemplateMapper;
    @MockBean private RecommendationRecordMapper recommendationRecordMapper;
    @MockBean private RecommendationFeedbackMapper recommendationFeedbackMapper;
    @MockBean private FeedbackIndexDlqMapper feedbackIndexDlqMapper;
    @MockBean private StoreMapper storeMapper;
    @MockBean private StoreTableMapper storeTableMapper;
    @MockBean private DiningSessionMapper diningSessionMapper;
    @MockBean private DiningSessionMemberMapper diningSessionMemberMapper;
    @MockBean private CustomerGlobalProfileMapper customerGlobalProfileMapper;
    @MockBean private WaiterNotificationEventMapper waiterNotificationEventMapper;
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
    @DisplayName("Challenge 7: HTTP endpoint returns 400 when single dish rebuild fails with BusinessException")
    @WithMockUser(roles = "OWNER")
    void testHttpRebuildDishVector_notFound_returns400() throws Exception {
        doThrow(new BusinessException("菜品不存在"))
                .when(recommendService).rebuildDishVector(99999L);

        mockMvc.perform(post("/api/owner/dishes/99999/vector/rebuild"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(500))
                .andExpect(jsonPath("$.message").value("菜品不存在"));
    }

    @Test
    @DisplayName("Challenge 8: HTTP endpoint returns 200 when batch rebuild succeeds")
    @WithMockUser(roles = "OWNER")
    void testHttpBatchRebuildVectors_success_returns200() throws Exception {
        doNothing().when(recommendService).batchRebuildVectors();

        mockMvc.perform(post("/api/owner/dishes/vector/batch-rebuild"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.message").value("批量向量生成完成"));
    }

    @Test
    @DisplayName("Challenge 9: HTTP endpoint returns 400 when batch rebuild fails due to unreachable Qdrant")
    @WithMockUser(roles = "OWNER")
    void testHttpBatchRebuildVectors_qdrantDown_returns400() throws Exception {
        doThrow(new BusinessException("Qdrant 初始化失败，请确认服务已启动: Connection refused"))
                .when(recommendService).batchRebuildVectors();

        mockMvc.perform(post("/api/owner/dishes/vector/batch-rebuild"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(500))
                .andExpect(jsonPath("$.message").value("Qdrant 初始化失败，请确认服务已启动: Connection refused"));
    }
}
