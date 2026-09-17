package com.example.foodrecommend.controller;

import com.example.foodrecommend.dto.TableDTO;
import com.example.foodrecommend.dto.TableSaveRequest;
import com.example.foodrecommend.security.JwtAuthenticationFilter;
import com.example.foodrecommend.security.SecurityConfig;
import com.example.foodrecommend.service.TableService;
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
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = TableController.class)
@Import(SecurityConfig.class)
class TableControllerTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;

    @MockBean private TableService tableService;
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
    @WithMockUser(roles = "OWNER")
    void listTables_returnsTablesList() throws Exception {
        TableDTO table = new TableDTO();
        table.setId(1L);
        table.setStoreId(1L);
        table.setTableNumber("A01");
        table.setStatus(0);
        table.setMiniprogramPath("pages/dining/dining?storeId=1&tableId=1");
        when(tableService.listTables(1L)).thenReturn(List.of(table));

        mockMvc.perform(get("/api/owner/tables?storeId=1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data[0].id").value(1))
                .andExpect(jsonPath("$.data[0].tableNumber").value("A01"))
                .andExpect(jsonPath("$.data[0].miniprogramPath").value("pages/dining/dining?storeId=1&tableId=1"));
    }

    @Test
    @WithMockUser(roles = "OWNER")
    void createTable_success() throws Exception {
        TableSaveRequest req = new TableSaveRequest();
        req.setStoreId(1L);
        req.setTableNumber("B03");

        TableDTO created = new TableDTO();
        created.setId(7L);
        created.setStoreId(1L);
        created.setTableNumber("B03");
        created.setStatus(0);
        when(tableService.createTable(any(TableSaveRequest.class))).thenReturn(created);

        mockMvc.perform(post("/api/owner/tables")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.tableNumber").value("B03"));
    }

    @Test
    @WithMockUser(roles = "WAITER")
    void resetTable_waiterAllowed() throws Exception {
        TableDTO reset = new TableDTO();
        reset.setId(1L);
        reset.setStatus(0);
        when(tableService.resetTable(eq(1L))).thenReturn(reset);

        mockMvc.perform(post("/api/owner/tables/1/reset")
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.status").value(0));
    }

    @Test
    @WithMockUser(roles = "OWNER")
    void initDefaultTables_bothEndpointsWork() throws Exception {
        TableDTO table1 = new TableDTO();
        table1.setId(1L);
        table1.setTableNumber("A01");
        TableDTO table7 = new TableDTO();
        table7.setId(7L);
        table7.setTableNumber("V01");
        when(tableService.initDefaultTables(1L)).thenReturn(List.of(table1, table7));

        mockMvc.perform(post("/api/owner/tables/init-default?storeId=1").with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.message").value("默认桌台初始化成功"))
                .andExpect(jsonPath("$.data[0].tableNumber").value("A01"))
                .andExpect(jsonPath("$.data[1].tableNumber").value("V01"));

        mockMvc.perform(post("/api/owner/tables/init-defaults?storeId=1").with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.message").value("默认桌台初始化成功"));
    }
}
