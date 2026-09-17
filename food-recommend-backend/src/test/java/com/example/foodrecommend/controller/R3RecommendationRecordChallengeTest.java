package com.example.foodrecommend.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Empirical challenger test suite for R3: Recommendation Records Querying & Table Backfilling.
 */
@WebMvcTest(controllers = OwnerAnalyticsController.class)
@Import(SecurityConfig.class)
public class R3RecommendationRecordChallengeTest {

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
    @DisplayName("Edge Case 1: Invalid date range (startDate > endDate) returns empty results without crashing")
    @WithMockUser(roles = "OWNER")
    void testInvalidDateRange_returnsEmptyList() throws Exception {
        when(recordMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(Collections.emptyList());

        mockMvc.perform(get("/api/owner/records?startDate=2026-09-30&endDate=2026-09-01"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").isArray())
                .andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test
    @DisplayName("Edge Case 2: Malformed date strings do not throw 500 and return gracefully")
    @WithMockUser(roles = "OWNER")
    void testMalformedDateStrings_handledGracefully() throws Exception {
        when(recordMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(Collections.emptyList());

        mockMvc.perform(get("/api/owner/analytics/recommendations?startDate=invalid-date&endDate=corrupt"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").isArray())
                .andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test
    @DisplayName("Edge Case 3: Non-existent tableId returns empty list without error")
    @WithMockUser(roles = "OWNER")
    void testNonExistentTableId_returnsEmptyList() throws Exception {
        when(recordMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(Collections.emptyList());

        mockMvc.perform(get("/api/owner/records?tableId=999999"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").isArray())
                .andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test
    @DisplayName("Edge Case 4: Non-existent sessionId returns empty list without error")
    @WithMockUser(roles = "OWNER")
    void testNonExistentSessionId_returnsEmptyList() throws Exception {
        when(recordMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(Collections.emptyList());

        mockMvc.perform(get("/api/owner/records?sessionId=non_existent_session_9999"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").isArray())
                .andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test
    @DisplayName("Edge Case 5: Empty records in database returns empty list without NPE")
    @WithMockUser(roles = "OWNER")
    void testEmptyResults_returnsEmptyList() throws Exception {
        when(recordMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(Collections.emptyList());

        mockMvc.perform(get("/api/owner/records"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").isArray())
                .andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test
    @DisplayName("Edge Case 6: Mixed source types (CUSTOMER_SELF and WAITER_VOICE) returned together when unconstrained")
    @WithMockUser(roles = "OWNER")
    void testMixedSourceTypes_returnedCorrectly() throws Exception {
        RecommendationRecord rec1 = new RecommendationRecord();
        rec1.setId(101L);
        rec1.setSourceType("CUSTOMER_SELF");
        rec1.setTableId(1L);
        rec1.setSessionId("sess_self_001");
        rec1.setCreateTime(LocalDateTime.now());

        RecommendationRecord rec2 = new RecommendationRecord();
        rec2.setId(102L);
        rec2.setSourceType("WAITER_VOICE");
        rec2.setTableId(2L);
        rec2.setSessionId("sess_voice_002");
        rec2.setCreateTime(LocalDateTime.now());

        StoreTable t1 = new StoreTable();
        t1.setId(1L);
        t1.setTableNumber("A01");

        StoreTable t2 = new StoreTable();
        t2.setId(2L);
        t2.setTableNumber("A02");

        when(recordMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of(rec1, rec2));
        when(storeTableMapper.selectBatchIds(any())).thenReturn(List.of(t1, t2));
        when(feedbackMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(Collections.emptyList());

        mockMvc.perform(get("/api/owner/records"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].sourceType").value("CUSTOMER_SELF"))
                .andExpect(jsonPath("$.data[0].tableNumber").value("A01"))
                .andExpect(jsonPath("$.data[1].sourceType").value("WAITER_VOICE"))
                .andExpect(jsonPath("$.data[1].tableNumber").value("A02"));
    }

    @Test
    @DisplayName("Edge Case 7: Backfilling tableNumber when table was deleted from store_table does not throw NPE")
    @WithMockUser(roles = "OWNER")
    void testDeletedTable_backfillingDoesNotThrowNPE() throws Exception {
        RecommendationRecord rec = new RecommendationRecord();
        rec.setId(201L);
        rec.setSourceType("CUSTOMER_SELF");
        rec.setTableId(888L); // Table 888 does not exist in store_table
        rec.setSessionId("sess_deleted_table");
        rec.setCreateTime(LocalDateTime.now());

        when(recordMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of(rec));
        // storeTableMapper returns empty list or table with different ID
        when(storeTableMapper.selectBatchIds(any())).thenReturn(Collections.emptyList());
        when(feedbackMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(Collections.emptyList());

        mockMvc.perform(get("/api/owner/records"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(201))
                .andExpect(jsonPath("$.data[0].tableId").value(888))
                .andExpect(jsonPath("$.data[0].tableNumber").doesNotExist()); // tableNumber is null
    }

    @Test
    @DisplayName("Edge Case 8: Detail view backfilling tableNumber when table was deleted does not throw NPE")
    @WithMockUser(roles = "OWNER")
    void testGetRecordDetail_deletedTable_doesNotThrowNPE() throws Exception {
        RecommendationRecord rec = new RecommendationRecord();
        rec.setId(202L);
        rec.setSourceType("WAITER_VOICE");
        rec.setTableId(999L);
        rec.setCreateTime(LocalDateTime.now());

        when(recordMapper.selectById(202L)).thenReturn(rec);
        when(storeTableMapper.selectById(999L)).thenReturn(null); // table deleted
        when(feedbackMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(Collections.emptyList());

        mockMvc.perform(get("/api/owner/records/202"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.id").value(202))
                .andExpect(jsonPath("$.data.tableNumber").doesNotExist());
    }

    @Test
    @DisplayName("Edge Case 9: Detail view on non-existent record ID throws business exception / 400")
    @WithMockUser(roles = "OWNER")
    void testGetRecordDetail_nonExistentRecord_returnsNotFound() throws Exception {
        when(recordMapper.selectById(99999L)).thenReturn(null);

        mockMvc.perform(get("/api/owner/records/99999"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(500))
                .andExpect(jsonPath("$.message").value("记录不存在"));
    }
}
