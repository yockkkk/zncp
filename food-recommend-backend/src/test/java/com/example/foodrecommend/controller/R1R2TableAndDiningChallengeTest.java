package com.example.foodrecommend.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.foodrecommend.common.BusinessException;
import com.example.foodrecommend.dto.CustomerSessionBindRequest;
import com.example.foodrecommend.dto.CustomerSessionBindResponse;
import com.example.foodrecommend.dto.TableDTO;
import com.example.foodrecommend.dto.TableSaveRequest;
import com.example.foodrecommend.entity.*;
import com.example.foodrecommend.mapper.*;
import com.example.foodrecommend.security.JwtAuthenticationFilter;
import com.example.foodrecommend.security.SecurityConfig;
import com.example.foodrecommend.service.TableService;
import com.example.foodrecommend.service.impl.CustomerDiningServiceImpl;
import com.example.foodrecommend.service.impl.TableServiceImpl;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Empirical challenger test suite for R1 (Table & QR Code Management) and R2 (Customer Scan & Session Link).
 */
public class R1R2TableAndDiningChallengeTest {

    @Nested
    @ExtendWith(MockitoExtension.class)
    @DisplayName("R1 Table Management Service Stress Tests")
    class TableServiceStressTest {

        @Mock private StoreTableMapper storeTableMapper;
        @Mock private StoreMapper storeMapper;
        @Mock private DiningSessionMapper diningSessionMapper;

        @InjectMocks private TableServiceImpl tableService;

        @BeforeEach
        void setup() {
            Store store = new Store();
            store.setId(1L);
            store.setName("智味AI餐厅（总店）");
            lenient().when(storeMapper.selectById(1L)).thenReturn(store);
            lenient().when(storeMapper.selectList(any())).thenReturn(List.of(store));
        }

        @Test
        @DisplayName("Create Table: Duplicate table number in the same store throws BusinessException")
        void createTable_duplicateTableNumber_throwsBusinessException() {
            when(storeTableMapper.selectCount(any())).thenReturn(1L);

            TableSaveRequest req = new TableSaveRequest();
            req.setStoreId(1L);
            req.setTableNumber("A01");

            assertThatThrownBy(() -> tableService.createTable(req))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("该门店已存在桌号: A01");
        }

        @Test
        @DisplayName("Create Table: Same table number in a different store succeeds")
        void createTable_differentStoreSameTableNumber_succeeds() {
            when(storeTableMapper.selectCount(any())).thenReturn(0L);
            Store store2 = new Store();
            store2.setId(2L);
            store2.setName("二号分店");
            when(storeMapper.selectById(2L)).thenReturn(store2);
            when(storeTableMapper.insert(any(StoreTable.class))).thenAnswer(inv -> {
                StoreTable st = inv.getArgument(0);
                st.setId(102L);
                return 1;
            });

            TableSaveRequest req = new TableSaveRequest();
            req.setStoreId(2L);
            req.setTableNumber("A01");

            TableDTO result = tableService.createTable(req);
            assertThat(result.getId()).isEqualTo(102L);
            assertThat(result.getTableNumber()).isEqualTo("A01");
            assertThat(result.getStoreId()).isEqualTo(2L);
        }

        @Test
        @DisplayName("Create Table: Automatically trims leading/trailing whitespace")
        void createTable_trimsWhitespace() {
            when(storeTableMapper.selectCount(any())).thenReturn(0L);
            ArgumentCaptor<StoreTable> captor = ArgumentCaptor.forClass(StoreTable.class);

            TableSaveRequest req = new TableSaveRequest();
            req.setStoreId(1L);
            req.setTableNumber("   B05   ");

            tableService.createTable(req);
            verify(storeTableMapper).insert(captor.capture());
            assertThat(captor.getValue().getTableNumber()).isEqualTo("B05");
        }

        @Test
        @DisplayName("Update Table: Duplicate table number in same store throws BusinessException")
        void updateTable_duplicateTableNumber_throwsBusinessException() {
            StoreTable existing = new StoreTable();
            existing.setId(2L);
            existing.setStoreId(1L);
            existing.setTableNumber("A02");
            when(storeTableMapper.selectById(2L)).thenReturn(existing);
            when(storeTableMapper.selectCount(any())).thenReturn(1L);

            TableSaveRequest req = new TableSaveRequest();
            req.setTableNumber("A01");

            assertThatThrownBy(() -> tableService.updateTable(2L, req))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("该门店已存在桌号: A01");
        }

        @Test
        @DisplayName("Update Table: Retaining same table number does not trigger duplicate error")
        void updateTable_sameTableNumberForSameTable_doesNotThrow() {
            StoreTable existing = new StoreTable();
            existing.setId(1L);
            existing.setStoreId(1L);
            existing.setTableNumber("A01");
            existing.setStatus(0);
            when(storeTableMapper.selectById(1L)).thenReturn(existing);

            TableSaveRequest req = new TableSaveRequest();
            req.setTableNumber("A01");
            req.setStatus(2); // Change status to 待清理

            TableDTO updated = tableService.updateTable(1L, req);
            assertThat(updated.getStatus()).isEqualTo(2);
            verify(storeTableMapper).updateById(existing);
        }

        @Test
        @DisplayName("Delete Table: Deleting dining table (status=1) throws BusinessException")
        void deleteTable_statusDining_throwsBusinessException() {
            StoreTable table = new StoreTable();
            table.setId(1L);
            table.setStatus(1); // 就餐中
            when(storeTableMapper.selectById(1L)).thenReturn(table);

            assertThatThrownBy(() -> tableService.deleteTable(1L))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("就餐中的桌台不能删除");
            verify(storeTableMapper, never()).deleteById(anyLong());
        }

        @Test
        @DisplayName("Delete Table: Deleting idle (status=0) or needs-cleaning (status=2) table succeeds")
        void deleteTable_statusIdleOrNeedsCleaning_allowed() {
            StoreTable table = new StoreTable();
            table.setId(1L);
            table.setStatus(0); // 空闲
            when(storeTableMapper.selectById(1L)).thenReturn(table);

            tableService.deleteTable(1L);
            verify(storeTableMapper).deleteById(1L);

            StoreTable table2 = new StoreTable();
            table2.setId(2L);
            table2.setStatus(2); // 待清理
            when(storeTableMapper.selectById(2L)).thenReturn(table2);

            tableService.deleteTable(2L);
            verify(storeTableMapper).deleteById(2L);
        }

        @Test
        @DisplayName("Reset Table: Dining table with active session cancels session and resets to status=0")
        void resetTable_whenDiningWithActiveSession_cancelsSessionAndResetsToIdle() {
            StoreTable table = new StoreTable();
            table.setId(1L);
            table.setStoreId(1L);
            table.setTableNumber("A01");
            table.setStatus(1);
            table.setCurrentSessionId("sess_active_123");
            when(storeTableMapper.selectById(1L)).thenReturn(table);

            TableDTO res = tableService.resetTable(1L);

            assertThat(res.getStatus()).isEqualTo(0);
            assertThat(res.getCurrentSessionId()).isNull();
            verify(diningSessionMapper).update(isNull(), any());
            verify(storeTableMapper).updateById(table);
        }

        @Test
        @DisplayName("Reset Table: Idle table without active session safely resets to idle")
        void resetTable_whenIdleWithoutSession_remainsIdleAndNullSession() {
            StoreTable table = new StoreTable();
            table.setId(1L);
            table.setStoreId(1L);
            table.setTableNumber("A01");
            table.setStatus(0);
            table.setCurrentSessionId(null);
            when(storeTableMapper.selectById(1L)).thenReturn(table);

            TableDTO res = tableService.resetTable(1L);

            assertThat(res.getStatus()).isEqualTo(0);
            assertThat(res.getCurrentSessionId()).isNull();
            verify(diningSessionMapper, never()).update(any(), any());
            verify(storeTableMapper).updateById(table);
        }

        @Test
        @DisplayName("Query: Empty table list returns empty list without side-effects")
        void listTables_whenEmpty_returnsEmptyListWithoutSideEffects() {
            when(storeTableMapper.selectList(any())).thenReturn(Collections.emptyList());

            List<TableDTO> tables = tableService.listTables(1L);
            assertThat(tables).isEmpty();
            verify(storeTableMapper, never()).insert(any(StoreTable.class));
        }

        @Test
        @DisplayName("Init Default: Calling initDefaultTables when tables exist throws BusinessException")
        void initDefaultTables_whenTablesAlreadyExist_throwsBusinessException() {
            when(storeTableMapper.selectCount(any())).thenReturn(5L);

            assertThatThrownBy(() -> tableService.initDefaultTables(1L))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("当前门店已有桌台，无需重复初始化");
        }
    }

    @Nested
    @WebMvcTest(controllers = TableController.class)
    @Import(SecurityConfig.class)
    @DisplayName("R1 Table Controller HTTP & Boundary Challenges")
    class TableControllerHttpChallengeTest {

        @Autowired private MockMvc mockMvc;
        @Autowired private ObjectMapper objectMapper;

        @MockBean private TableService tableService;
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
        void setup() throws Exception {
            doAnswer(invocation -> {
                FilterChain chain = invocation.getArgument(2);
                chain.doFilter(invocation.getArgument(0), invocation.getArgument(1));
                return null;
            }).when(jwtAuthenticationFilter).doFilter(
                    any(ServletRequest.class), any(ServletResponse.class), any(FilterChain.class));
        }

        @Test
        @WithMockUser(roles = "OWNER")
        @DisplayName("HTTP Boundary: Creating table with boundary capacities (0, 999, negative) is gracefully handled (ignored since capacity is unmapped)")
        void createTable_boundaryCapacities_gracefullyHandled() throws Exception {
            TableDTO created = new TableDTO();
            created.setId(99L);
            created.setStoreId(1L);
            created.setTableNumber("C01");
            created.setStatus(0);
            when(tableService.createTable(any(TableSaveRequest.class))).thenReturn(created);

            // Test capacity: 0
            String jsonCapacity0 = "{\"storeId\":1,\"tableNumber\":\"C01\",\"capacity\":0}";
            mockMvc.perform(post("/api/owner/tables")
                            .with(csrf())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(jsonCapacity0))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200))
                    .andExpect(jsonPath("$.data.tableNumber").value("C01"));

            // Test capacity: 999
            String jsonCapacity999 = "{\"storeId\":1,\"tableNumber\":\"C01\",\"capacity\":999}";
            mockMvc.perform(post("/api/owner/tables")
                            .with(csrf())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(jsonCapacity999))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200));

            // Test capacity: -5
            String jsonCapacityNeg = "{\"storeId\":1,\"tableNumber\":\"C01\",\"capacity\":-5}";
            mockMvc.perform(post("/api/owner/tables")
                            .with(csrf())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(jsonCapacityNeg))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200));
        }

        @Test
        @WithMockUser(roles = "OWNER")
        @DisplayName("HTTP Validation: Blank or whitespace-only table number rejected with 400 Bad Request")
        void createTable_blankTableNumber_rejectedWith400() throws Exception {
            String jsonBlank = "{\"storeId\":1,\"tableNumber\":\"   \"}";
            mockMvc.perform(post("/api/owner/tables")
                            .with(csrf())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(jsonBlank))
                    .andExpect(status().isBadRequest());
        }

        @Test
        @WithMockUser(roles = "OWNER")
        @DisplayName("HTTP Delete: Deleting table with active dining session throws BusinessException (400)")
        void deleteTable_diningTable_returns400() throws Exception {
            doThrow(new BusinessException("就餐中的桌台不能删除，请先清台或完成结账"))
                    .when(tableService).deleteTable(1L);

            mockMvc.perform(delete("/api/owner/tables/1").with(csrf()))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("就餐中的桌台不能删除，请先清台或完成结账"));
        }
    }

    @Nested
    @ExtendWith(MockitoExtension.class)
    @DisplayName("R2 Customer Scan & Table Status Transition (0 -> 1 -> 0) Challenges")
    class CustomerScanAndStatusTransitionChallengeTest {

        @Mock private StoreTableMapper storeTableMapper;
        @Mock private DiningSessionMapper diningSessionMapper;
        @Mock private DiningSessionMemberMapper diningSessionMemberMapper;
        @Mock private CustomerGlobalProfileMapper customerGlobalProfileMapper;
        @Mock private com.example.foodrecommend.service.VoiceUnderstandingService voiceUnderstandingService;
        @Mock private com.example.foodrecommend.service.RecommendService recommendService;
        @Mock private com.example.foodrecommend.service.WaiterNotificationService waiterNotificationService;
        @Mock private RecommendationRecordMapper recommendationRecordMapper;
        @Mock private RecommendationFeedbackMapper recommendationFeedbackMapper;
        @Mock private com.example.foodrecommend.service.DishService dishService;
        @Mock private com.example.foodrecommend.security.PrivacyCryptoService privacyCryptoService;
        @Mock private com.example.foodrecommend.service.CustomerRateLimitService customerRateLimitService;
        @Mock private com.example.foodrecommend.service.CustomerSessionLockService customerSessionLockService;
        @Mock private org.springframework.transaction.support.TransactionTemplate transactionTemplate;
        @Mock private StoreMapper storeMapper;

        @InjectMocks private CustomerDiningServiceImpl customerDiningService;
        @InjectMocks private TableServiceImpl tableService;

        @BeforeEach
        void setupCrypto() {
            lenient().when(privacyCryptoService.encryptNullable(any())).thenAnswer(inv -> inv.getArgument(0));
            lenient().when(privacyCryptoService.decryptNullable(any())).thenAnswer(inv -> inv.getArgument(0));
        }

        @Test
        @DisplayName("Status Transition: Table transitions 0 (idle) -> 1 (dining) on scan & bind, then 1 -> 0 on reset")
        void tableStatusTransition_0_to_1_to_0() {
            // Step 1: Initial state (Table is idle: status=0, currentSessionId=null)
            StoreTable table = new StoreTable();
            table.setId(5L);
            table.setStoreId(1L);
            table.setTableNumber("A05");
            table.setStatus(0);
            table.setCurrentSessionId(null);
            when(storeTableMapper.selectById(5L)).thenReturn(table);

            // Step 2: Customer scans QR code and binds table
            CustomerSessionBindRequest bindReq = new CustomerSessionBindRequest();
            bindReq.setStoreId(1L);
            bindReq.setTableId(5L);
            bindReq.setOpenid("openid_customer_test");
            bindReq.setPrivacyAccepted(true);
            bindReq.setConsentVersion("mvp-2026-06");

            lenient().when(diningSessionMapper.selectOne(any())).thenReturn(null);
            lenient().when(diningSessionMapper.selectById(any())).thenReturn(null);
            lenient().when(customerGlobalProfileMapper.selectById(any())).thenReturn(null);
            lenient().when(diningSessionMemberMapper.selectCount(any())).thenReturn(1L);

            CustomerSessionBindResponse bindResp = customerDiningService.bindTable(bindReq);

            // Verify table transitioned from status 0 to status 1 (dining)
            assertThat(table.getStatus()).isEqualTo(1);
            assertThat(table.getCurrentSessionId()).isEqualTo(bindResp.getSessionId());
            assertThat(bindResp.getNewSession()).isTrue();
            assertThat(bindResp.getTableNumber()).isEqualTo("A05");
            verify(storeTableMapper, atLeastOnce()).updateById(table);

            // Step 3: Waiter / Owner resets the table
            TableDTO resetResult = tableService.resetTable(5L);

            // Verify table transitioned from status 1 back to status 0 (idle)
            assertThat(resetResult.getStatus()).isEqualTo(0);
            assertThat(resetResult.getCurrentSessionId()).isNull();
            assertThat(table.getStatus()).isEqualTo(0);
            assertThat(table.getCurrentSessionId()).isNull();
            verify(diningSessionMapper).update(isNull(), any());
        }

        @Test
        @DisplayName("Customer Bind: Reject when table does not exist or storeId does not match")
        void bindTable_storeMismatch_throwsBusinessException() {
            StoreTable table = new StoreTable();
            table.setId(5L);
            table.setStoreId(1L);
            table.setTableNumber("A05");
            when(storeTableMapper.selectById(5L)).thenReturn(table);

            CustomerSessionBindRequest req = new CustomerSessionBindRequest();
            req.setStoreId(99L); // Wrong store
            req.setTableId(5L);
            req.setPrivacyAccepted(true);

            assertThatThrownBy(() -> customerDiningService.bindTable(req))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("桌位不存在或不属于当前门店");
        }

        @Test
        @DisplayName("Customer Bind: Reject when privacy consent is not granted")
        void bindTable_withoutPrivacy_throwsBusinessException() {
            CustomerSessionBindRequest req = new CustomerSessionBindRequest();
            req.setStoreId(1L);
            req.setTableId(5L);
            req.setPrivacyAccepted(false);

            assertThatThrownBy(() -> customerDiningService.bindTable(req))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("请先同意隐私授权后再开始点餐");
        }
    }
}
