package com.example.foodrecommend.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.foodrecommend.entity.RecommendationFeedback;
import com.example.foodrecommend.entity.RecommendationRecord;
import com.example.foodrecommend.entity.StoreTable;
import com.example.foodrecommend.mapper.*;
import com.example.foodrecommend.security.JwtAuthenticationFilter;
import com.example.foodrecommend.security.SecurityConfig;
import com.example.foodrecommend.service.UserService;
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
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = OwnerAnalyticsController.class)
@Import(SecurityConfig.class)
class OwnerAnalyticsControllerTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;

    @MockBean private RecommendationRecordMapper recordMapper;
    @MockBean private RecommendationFeedbackMapper feedbackMapper;
    @MockBean private StoreTableMapper storeTableMapper;
    @MockBean private DishMapper dishMapper;
    @MockBean private UserMapper userMapper;
    @MockBean private UserService userService;
    @MockBean private com.example.foodrecommend.service.TableService tableService;
    @MockBean private com.example.foodrecommend.security.PrivacyCryptoService privacyCryptoService;

    @MockBean private JwtAuthenticationFilter jwtAuthenticationFilter;
    @MockBean private com.example.foodrecommend.security.JwtTokenProvider jwtTokenProvider;
    @MockBean private PromptTemplateMapper promptTemplateMapper;
    @MockBean private FeedbackIndexDlqMapper feedbackIndexDlqMapper;
    @MockBean private StoreMapper storeMapper;
    @MockBean private DiningSessionMapper diningSessionMapper;
    @MockBean private DiningSessionMemberMapper diningSessionMemberMapper;
    @MockBean private CustomerGlobalProfileMapper customerGlobalProfileMapper;
    @MockBean private WaiterNotificationEventMapper waiterNotificationEventMapper;
    @MockBean private com.example.foodrecommend.service.WaiterNotificationService waiterNotificationService;
    @MockBean private DataAnalyticsMapper dataAnalyticsMapper;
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
    @WithMockUser(roles = "OWNER")
    void listAllRecords_customerSelfMainline_backfillsTableNumber() throws Exception {
        RecommendationRecord record = new RecommendationRecord();
        record.setId(101L);
        record.setSourceType("CUSTOMER_SELF");
        record.setTableId(2L);
        record.setSessionId("sess_12345678");
        record.setAdopted(1);
        record.setCreateTime(LocalDateTime.now());

        StoreTable table = new StoreTable();
        table.setId(2L);
        table.setTableNumber("A02");

        when(recordMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of(record));
        when(storeTableMapper.selectBatchIds(any())).thenReturn(List.of(table));
        when(feedbackMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of());

        // Test standard /api/owner/records endpoint with filter
        mockMvc.perform(get("/api/owner/records?sourceType=CUSTOMER_SELF&tableId=2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data[0].id").value(101))
                .andExpect(jsonPath("$.data[0].sourceType").value("CUSTOMER_SELF"))
                .andExpect(jsonPath("$.data[0].tableNumber").value("A02"))
                .andExpect(jsonPath("$.data[0].sessionId").value("sess_12345678"));

        // Test /api/owner/analytics/recommendations dual route
        mockMvc.perform(get("/api/owner/analytics/recommendations?sourceType=CUSTOMER_SELF"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data[0].sourceType").value("CUSTOMER_SELF"))
                .andExpect(jsonPath("$.data[0].tableNumber").value("A02"));
    }

    @Test
    @WithMockUser(roles = "OWNER")
    void getRecordDetail_backfillsTableNumber() throws Exception {
        RecommendationRecord record = new RecommendationRecord();
        record.setId(102L);
        record.setSourceType("WAITER_VOICE");
        record.setTableId(7L);
        record.setCreateTime(LocalDateTime.now());

        StoreTable table = new StoreTable();
        table.setId(7L);
        table.setTableNumber("V01");

        when(recordMapper.selectById(102L)).thenReturn(record);
        when(storeTableMapper.selectById(7L)).thenReturn(table);
        when(feedbackMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of());

        mockMvc.perform(get("/api/owner/records/102"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.id").value(102))
                .andExpect(jsonPath("$.data.sourceType").value("WAITER_VOICE"))
                .andExpect(jsonPath("$.data.tableNumber").value("V01"));

        mockMvc.perform(get("/api/owner/analytics/recommendations/102"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.tableNumber").value("V01"));
    }

    @Test
    @WithMockUser(roles = "OWNER")
    void getOverview_includesRepaidAbnormalClearInActualPaidRevenue() throws Exception {
        when(recordMapper.selectList(any())).thenReturn(List.of());
        when(dishMapper.selectCount(null)).thenReturn(10L);
        when(userMapper.selectCount(any())).thenReturn(2L);
        when(dishMapper.selectList(null)).thenReturn(List.of());

        com.example.foodrecommend.dto.AbnormalTableClearSummaryDTO clearSummary = new com.example.foodrecommend.dto.AbnormalTableClearSummaryDTO();
        clearSummary.setTotalCount(1L);
        clearSummary.setTotalUnpaidAmount(java.math.BigDecimal.ZERO); // 已经补缴，损失归零
        clearSummary.setTotalRepaidAmount(new java.math.BigDecimal("84.00"));
        when(tableService.getAbnormalClearSummary(null, null, null)).thenReturn(clearSummary);

        com.example.foodrecommend.dto.WaiterOrderDTO repaidOrder = new com.example.foodrecommend.dto.WaiterOrderDTO();
        repaidOrder.setId(201L);
        repaidOrder.setStatus("COMPLETED");
        repaidOrder.setPaymentStatus("PAID");
        repaidOrder.setSessionId("sess_repaid_84");
        repaidOrder.setTotalAmount(new java.math.BigDecimal("84.00"));

        when(waiterNotificationService.listOrders(eq(1L), any(), eq(2000)))
                .thenReturn(List.of(repaidOrder));

        com.example.foodrecommend.entity.DiningSession session = new com.example.foodrecommend.entity.DiningSession();
        session.setId("sess_repaid_84");
        session.setStatus("COMPLETED");
        when(diningSessionMapper.selectList(null)).thenReturn(List.of(session));

        mockMvc.perform(get("/api/owner/analytics/revenue-summary"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.actualPaidRevenue").value(84.0))
                .andExpect(jsonPath("$.data.totalRevenue").value(84.0))
                .andExpect(jsonPath("$.data.abnormalLossAmount").value(0));
    }
}
