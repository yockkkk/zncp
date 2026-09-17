package com.example.foodrecommend.controller;

import com.example.foodrecommend.dto.DishAnomalyVO;
import com.example.foodrecommend.dto.DishEvolutionVO;
import com.example.foodrecommend.dto.DishTagEvolutionItemVO;
import com.example.foodrecommend.mapper.*;
import com.example.foodrecommend.security.JwtAuthenticationFilter;
import com.example.foodrecommend.security.SecurityConfig;
import com.example.foodrecommend.service.DishEvolutionQueryService;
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
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = OwnerDishEvolutionController.class)
@Import(SecurityConfig.class)
class OwnerDishEvolutionControllerTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;

    @MockBean private DishEvolutionQueryService dishEvolutionQueryService;
    @MockBean private JwtAuthenticationFilter jwtAuthenticationFilter;
    @MockBean private com.example.foodrecommend.security.JwtTokenProvider jwtTokenProvider;

    @MockBean private RecommendationRecordMapper recordMapper;
    @MockBean private RecommendationFeedbackMapper feedbackMapper;
    @MockBean private StoreTableMapper storeTableMapper;
    @MockBean private DishMapper dishMapper;
    @MockBean private UserMapper userMapper;
    @MockBean private PromptTemplateMapper promptTemplateMapper;
    @MockBean private FeedbackIndexDlqMapper feedbackIndexDlqMapper;
    @MockBean private StoreMapper storeMapper;
    @MockBean private DiningSessionMapper diningSessionMapper;
    @MockBean private DiningSessionMemberMapper diningSessionMemberMapper;
    @MockBean private CustomerGlobalProfileMapper customerGlobalProfileMapper;
    @MockBean private WaiterNotificationEventMapper waiterNotificationEventMapper;
    @MockBean private AbnormalTableClearLogMapper abnormalTableClearLogMapper;
    @MockBean private DishAnomalyLogMapper dishAnomalyLogMapper;
    @MockBean private DishReviewMapper dishReviewMapper;
    @MockBean private DishReviewTagMapper dishReviewTagMapper;
    @MockBean private DishTagEvolutionMapper dishTagEvolutionMapper;
    @MockBean private DishTagMapper dishTagMapper;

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
    @WithMockUser(roles = "OWNER")
    @DisplayName("OWNER-1: 店主查询菜品动态风味画像返回 200 与演化标签")
    void testGetDishEvolutionAsOwner() throws Exception {
        DishEvolutionVO vo = DishEvolutionVO.builder()
                .dishId(11L)
                .dishName("红烧排骨")
                .category("热菜")
                .status("ACTIVE")
                .totalReviews(5L)
                .accumulating(false)
                .averageRating(4.5)
                .tags(List.of(
                        DishTagEvolutionItemVO.builder()
                                .tagId(5L)
                                .tagName("太咸")
                                .category("FLAVOR")
                                .polarity(-1)
                                .rawCount(4)
                                .recent7dCount(4)
                                .decayedWeight(3.82)
                                .build()
                ))
                .build();

        when(dishEvolutionQueryService.getDishEvolution(11L)).thenReturn(vo);

        mockMvc.perform(get("/api/owner/dishes/11/evolution"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.dishName").value("红烧排骨"))
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.accumulating").value(false))
                .andExpect(jsonPath("$.data.tags[0].tagName").value("太咸"));
    }

    @Test
    @WithMockUser(roles = "OWNER")
    @DisplayName("OWNER-2: 店主查询菜品品质异常预警列表")
    void testListAnomaliesAsOwner() throws Exception {
        DishAnomalyVO anomaly = DishAnomalyVO.builder()
                .id(1L)
                .dishId(11L)
                .dishName("红烧排骨")
                .anomalyType("NEGATIVE_SURGE")
                .severity("HIGH")
                .metricName("negative_tag_ratio")
                .metricValue(0.57)
                .thresholdValue(0.40)
                .triggerReason("近7天【太咸】负向标签占比激增至 57.1%")
                .chefRecommendation("建议后厨严控大火收汁时间")
                .status("UNRESOLVED")
                .createTime(LocalDateTime.now())
                .build();

        when(dishEvolutionQueryService.listAnomalies(any(), any(), any(), any()))
                .thenReturn(List.of(anomaly));

        mockMvc.perform(get("/api/owner/dishes/anomalies"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data[0].anomalyType").value("NEGATIVE_SURGE"))
                .andExpect(jsonPath("$.data[0].dishName").value("红烧排骨"));
    }

    @Test
    @WithMockUser(roles = "OWNER")
    @DisplayName("OWNER-3: 店主标记品质异常已解决")
    void testResolveAnomalyAsOwner() throws Exception {
        doNothing().when(dishEvolutionQueryService).resolveAnomaly(eq(1L), any());

        mockMvc.perform(put("/api/owner/dishes/anomalies/1/resolve")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("notes", "已完成厨师调味培训与控盐标准化"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.message").value("异常告警已标记解决"));

        verify(dishEvolutionQueryService, times(1)).resolveAnomaly(eq(1L), eq("已完成厨师调味培训与控盐标准化"));
    }

    @Test
    @WithMockUser(roles = "WAITER")
    @DisplayName("OWNER-4: 非店主角色（WAITER）访问菜品演化接口返回 403 Forbidden")
    void testGetDishEvolutionForbiddenForWaiter() throws Exception {
        mockMvc.perform(get("/api/owner/dishes/11/evolution"))
                .andExpect(status().isForbidden());
    }
}
