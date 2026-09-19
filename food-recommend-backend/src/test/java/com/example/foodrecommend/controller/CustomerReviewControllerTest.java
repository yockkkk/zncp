package com.example.foodrecommend.controller;

import com.example.foodrecommend.dto.CustomerReviewSubmitRequest;
import com.example.foodrecommend.dto.CustomerReviewSubmitResponse;
import com.example.foodrecommend.dto.DishReviewItemDTO;
import com.example.foodrecommend.mapper.*;
import com.example.foodrecommend.security.JwtAuthenticationFilter;
import com.example.foodrecommend.security.SecurityConfig;
import com.example.foodrecommend.service.CustomerReviewService;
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
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = CustomerReviewController.class)
@Import(SecurityConfig.class)
class CustomerReviewControllerTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;

    @MockBean private CustomerReviewService customerReviewService;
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
    @DisplayName("REST-1: 顾客成功提交菜品评价返回 200 与 QUEUED 状态")
    void testSubmitReviewSuccess() throws Exception {
        CustomerReviewSubmitRequest request = new CustomerReviewSubmitRequest();
        request.setSessionId("sess_test_100");
        request.setStoreId(1L);
        request.setTableId(2L);
        request.setOpenid("wx_test_openid");

        DishReviewItemDTO item = new DishReviewItemDTO();
        item.setDishId(11L);
        item.setRating(5);
        item.setContent("红烧排骨外酥里嫩，味道绝佳！");
        request.setReviews(List.of(item));

        CustomerReviewSubmitResponse mockResponse = CustomerReviewSubmitResponse.builder()
                .status("QUEUED")
                .batchId("batch_test_001")
                .reviewCount(1)
                .reviewIds(List.of(101L))
                .submittedAt(LocalDateTime.now())
                .message("评价已收到，AI风味画像正在计算更新中")
                .build();

        when(customerReviewService.submitReviews(any())).thenReturn(mockResponse);

        mockMvc.perform(post("/api/customer/session/review")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.status").value("QUEUED"))
                .andExpect(jsonPath("$.data.batchId").value("batch_test_001"))
                .andExpect(jsonPath("$.data.reviewCount").value(1));

        verify(customerReviewService, times(1)).submitReviews(any());
    }

    @Test
    @DisplayName("REST-2: 顾客提交评价缺少必要字段参数校验失败 400")
    void testSubmitReviewValidationFailure() throws Exception {
        // 缺少 reviews 和 sessionId
        CustomerReviewSubmitRequest request = new CustomerReviewSubmitRequest();
        request.setStoreId(1L);

        mockMvc.perform(post("/api/customer/session/review")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest());

        verify(customerReviewService, never()).submitReviews(any());
    }

    @Test
    @DisplayName("REST-3: 评分越界校验失败 400（例如评分 6 星）")
    void testSubmitReviewInvalidRating() throws Exception {
        CustomerReviewSubmitRequest request = new CustomerReviewSubmitRequest();
        request.setSessionId("sess_test_101");
        request.setStoreId(1L);
        request.setTableId(2L);

        DishReviewItemDTO item = new DishReviewItemDTO();
        item.setDishId(11L);
        item.setRating(6); // 越界，最高5分
        item.setContent("好吃");
        request.setReviews(List.of(item));

        mockMvc.perform(post("/api/customer/session/review")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("REST-4: 查询订单就餐评价详情返回 200 与 review detail")
    void testGetOrderReviewsSuccess() throws Exception {
        com.example.foodrecommend.dto.CustomerOrderReviewDetailDTO mockDetail =
                com.example.foodrecommend.dto.CustomerOrderReviewDetailDTO.builder()
                        .reviewed(true)
                        .hasReviewed(true)
                        .orderId(1001L)
                        .sessionId("sess_test_100")
                        .storeId(1L)
                        .tableNumber("A02")
                        .overallRating(5)
                        .serviceRating(5)
                        .dishReviews(List.of(
                                com.example.foodrecommend.dto.CustomerOrderReviewDetailDTO.CustomerDishReviewDetailItemDTO.builder()
                                        .dishId(11L)
                                        .dishName("招牌红烧肉")
                                        .rating(5)
                                        .content("好吃")
                                        .build()
                        ))
                        .build();

        when(customerReviewService.getOrderReviewDetail(eq(1001L), any(), any())).thenReturn(mockDetail);

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/customer/session/reviews")
                        .param("orderId", "1001")
                        .param("sessionId", "sess_test_100")
                        .param("openid", "wx_alice"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.reviewed").value(true))
                .andExpect(jsonPath("$.data.orderId").value(1001))
                .andExpect(jsonPath("$.data.dishReviews[0].dishName").value("招牌红烧肉"));

        verify(customerReviewService, times(1)).getOrderReviewDetail(eq(1001L), any(), any());
    }
}
