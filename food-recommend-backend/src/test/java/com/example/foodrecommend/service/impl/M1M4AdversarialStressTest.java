package com.example.foodrecommend.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.example.foodrecommend.common.BusinessException;
import com.example.foodrecommend.dto.*;
import com.example.foodrecommend.entity.AbnormalTableClearLog;
import com.example.foodrecommend.entity.DiningSession;
import com.example.foodrecommend.entity.DiningSessionMember;
import com.example.foodrecommend.entity.Store;
import com.example.foodrecommend.entity.StoreTable;
import com.example.foodrecommend.mapper.*;
import com.example.foodrecommend.security.PrivacyCryptoService;
import com.example.foodrecommend.service.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
public class M1M4AdversarialStressTest {

    // =========================================================================
    // 1. Status Ladder Monotonic Guarantee & Multi-Batch Challenge Tests
    // =========================================================================
    @Nested
    @DisplayName("Status Ladder Monotonic Guarantee Tests")
    class StatusLadderChallengeTests {

        @Mock private StoreTableMapper storeTableMapper;
        @Mock private DiningSessionMapper diningSessionMapper;
        @Mock private DiningSessionMemberMapper diningSessionMemberMapper;
        @Mock private CustomerGlobalProfileMapper customerGlobalProfileMapper;
        @Mock private VoiceUnderstandingService voiceUnderstandingService;
        @Mock private RecommendService recommendService;
        @Mock private WaiterNotificationService waiterNotificationService;
        @Mock private RecommendationRecordMapper recommendationRecordMapper;
        @Mock private RecommendationFeedbackMapper recommendationFeedbackMapper;
        @Mock private DishService dishService;
        @Mock private PrivacyCryptoService privacyCryptoService;
        @Mock private CustomerRateLimitService customerRateLimitService;
        @Mock private CustomerSessionLockService customerSessionLockService;
        @Mock private TransactionTemplate transactionTemplate;

        @InjectMocks
        private CustomerDiningServiceImpl customerDiningService;

        private DiningSession testSession;
        private StoreTable testTable;

        @BeforeEach
        void setUp() {
            testSession = new DiningSession();
            testSession.setId("sess_ladder_001");
            testSession.setStoreId(1L);
            testSession.setTableId(10L);
            testSession.setStatus("ACTIVE");
            testSession.setAccumulatedTagsJson("{}");

            testTable = new StoreTable();
            testTable.setId(10L);
            testTable.setStoreId(1L);
            testTable.setTableNumber("A02");
            testTable.setStatus(1);
            testTable.setCurrentSessionId("sess_ladder_001");

            lenient().when(diningSessionMapper.selectById("sess_ladder_001")).thenReturn(testSession);
            lenient().when(storeTableMapper.selectById(10L)).thenReturn(testTable);
            lenient().when(diningSessionMemberMapper.selectCount(any())).thenReturn(1L);
        }

        @Test
        @DisplayName("Ladder 1: Batch 1 SERVED, Batch 2 PENDING -> must remain COOKING (Step 2), never regress to PENDING (Step 1)")
        void statusLadder_batch1Served_batch2Pending_mustRemainCookingNeverRegressToStep1() {
            WaiterOrderDTO batch1 = new WaiterOrderDTO();
            batch1.setId(101L);
            batch1.setStatus("SERVED");
            batch1.setTotalQuantity(2);
            batch1.setTotalAmount(new BigDecimal("68.00"));

            WaiterOrderDTO batch2 = new WaiterOrderDTO();
            batch2.setId(102L);
            batch2.setStatus("PENDING");
            batch2.setTotalQuantity(1);
            batch2.setTotalAmount(new BigDecimal("22.00"));

            when(waiterNotificationService.listOrdersBySessionId("sess_ladder_001"))
                    .thenReturn(List.of(batch1, batch2));

            CustomerDiningSessionStatusResponse resp =
                    customerDiningService.getSessionStatus("sess_ladder_001", "openid_user1");

            assertThat(resp.getCurrentDiningStage()).isEqualTo("COOKING");
            assertThat(resp.getCurrentDiningStageDesc()).isEqualTo("就餐中·制作/加菜中");
            assertThat(resp.getGrandTotalQuantity()).isEqualTo(3);
            assertThat(resp.getGrandTotalAmount()).isEqualByComparingTo("90.00");
            assertThat(resp.getHasActiveOrders()).isTrue();
        }

        @Test
        @DisplayName("Ladder 2: Batch 1 CONFIRMED, Batch 2 PENDING -> must remain COOKING (Step 2)")
        void statusLadder_batch1Confirmed_batch2Pending_mustRemainCooking() {
            WaiterOrderDTO batch1 = new WaiterOrderDTO();
            batch1.setStatus("CONFIRMED");
            batch1.setTotalQuantity(3);
            batch1.setTotalAmount(new BigDecimal("96.00"));

            WaiterOrderDTO batch2 = new WaiterOrderDTO();
            batch2.setStatus("PENDING");
            batch2.setTotalQuantity(1);
            batch2.setTotalAmount(new BigDecimal("18.00"));

            when(waiterNotificationService.listOrdersBySessionId("sess_ladder_001"))
                    .thenReturn(List.of(batch1, batch2));

            CustomerDiningSessionStatusResponse resp =
                    customerDiningService.getSessionStatus("sess_ladder_001", "openid_user1");

            assertThat(resp.getCurrentDiningStage()).isEqualTo("COOKING");
            assertThat(resp.getCurrentDiningStageDesc()).isEqualTo("就餐中·制作/加菜中");
            assertThat(resp.getGrandTotalQuantity()).isEqualTo(4);
            assertThat(resp.getGrandTotalAmount()).isEqualByComparingTo("114.00");
        }

        @Test
        @DisplayName("Ladder 3: All active orders SERVED -> stage must be SERVED (Step 3: 上菜完毕)")
        void statusLadder_allBatchesServed_becomesServedStep3() {
            WaiterOrderDTO batch1 = new WaiterOrderDTO();
            batch1.setStatus("SERVED");
            batch1.setTotalQuantity(2);
            batch1.setTotalAmount(new BigDecimal("50.00"));

            WaiterOrderDTO batch2 = new WaiterOrderDTO();
            batch2.setStatus("SERVED");
            batch2.setTotalQuantity(1);
            batch2.setTotalAmount(new BigDecimal("30.00"));

            when(waiterNotificationService.listOrdersBySessionId("sess_ladder_001"))
                    .thenReturn(List.of(batch1, batch2));

            CustomerDiningSessionStatusResponse resp =
                    customerDiningService.getSessionStatus("sess_ladder_001", "openid_user1");

            assertThat(resp.getCurrentDiningStage()).isEqualTo("SERVED");
            assertThat(resp.getCurrentDiningStageDesc()).isEqualTo("菜品已上齐，请慢用");
            assertThat(resp.getGrandTotalQuantity()).isEqualTo(3);
            assertThat(resp.getGrandTotalAmount()).isEqualByComparingTo("80.00");
        }

        @Test
        @DisplayName("Ladder 4: All active orders PENDING -> stage must be PENDING (Step 1: 待接单)")
        void statusLadder_allBatchesPending_becomesPendingStep1() {
            WaiterOrderDTO batch1 = new WaiterOrderDTO();
            batch1.setStatus("PENDING");
            batch1.setTotalQuantity(2);
            batch1.setTotalAmount(new BigDecimal("45.00"));

            WaiterOrderDTO batch2 = new WaiterOrderDTO();
            batch2.setStatus("PENDING");
            batch2.setTotalQuantity(1);
            batch2.setTotalAmount(new BigDecimal("25.00"));

            when(waiterNotificationService.listOrdersBySessionId("sess_ladder_001"))
                    .thenReturn(List.of(batch1, batch2));

            CustomerDiningSessionStatusResponse resp =
                    customerDiningService.getSessionStatus("sess_ladder_001", "openid_user1");

            assertThat(resp.getCurrentDiningStage()).isEqualTo("PENDING");
            assertThat(resp.getCurrentDiningStageDesc()).isEqualTo("已下单·待接单");
            assertThat(resp.getGrandTotalQuantity()).isEqualTo(3);
            assertThat(resp.getGrandTotalAmount()).isEqualByComparingTo("70.00");
        }

        @Test
        @DisplayName("Ladder 5: Cancelled orders must NEVER inflate grand total quantity or amount")
        void statusLadder_cancelledOrders_neverInflateGrandTotalOrQuantity() {
            // Batch 1: Cancelled massive order (e.g. 50 dishes, ¥9999.00)
            WaiterOrderDTO cancelledBatch = new WaiterOrderDTO();
            cancelledBatch.setStatus("CANCELLED");
            cancelledBatch.setTotalQuantity(50);
            cancelledBatch.setTotalAmount(new BigDecimal("9999.00"));

            // Batch 2: Valid active order (2 dishes, ¥48.00)
            WaiterOrderDTO activeBatch = new WaiterOrderDTO();
            activeBatch.setStatus("PENDING");
            activeBatch.setTotalQuantity(2);
            activeBatch.setTotalAmount(new BigDecimal("48.00"));

            when(waiterNotificationService.listOrdersBySessionId("sess_ladder_001"))
                    .thenReturn(List.of(cancelledBatch, activeBatch));

            CustomerDiningSessionStatusResponse resp =
                    customerDiningService.getSessionStatus("sess_ladder_001", "openid_user1");

            // Cancelled order is completely excluded from totals and stage calculation
            assertThat(resp.getGrandTotalQuantity()).isEqualTo(2);
            assertThat(resp.getGrandTotalAmount()).isEqualByComparingTo("48.00");
            assertThat(resp.getCurrentDiningStage()).isEqualTo("PENDING");
        }

        @Test
        @DisplayName("Ladder 6: When all orders are CANCELLED, resets to ORDERING (选菜中) with zero amount and quantity")
        void statusLadder_allOrdersCancelled_resetsToOrderingAndZeroTotals() {
            WaiterOrderDTO cancelled1 = new WaiterOrderDTO();
            cancelled1.setStatus("CANCELLED");
            cancelled1.setTotalQuantity(5);
            cancelled1.setTotalAmount(new BigDecimal("250.00"));

            WaiterOrderDTO cancelled2 = new WaiterOrderDTO();
            cancelled2.setStatus("CANCELLED");
            cancelled2.setTotalQuantity(3);
            cancelled2.setTotalAmount(new BigDecimal("180.00"));

            when(waiterNotificationService.listOrdersBySessionId("sess_ladder_001"))
                    .thenReturn(List.of(cancelled1, cancelled2));

            CustomerDiningSessionStatusResponse resp =
                    customerDiningService.getSessionStatus("sess_ladder_001", "openid_user1");

            assertThat(resp.getCurrentDiningStage()).isEqualTo("ORDERING");
            assertThat(resp.getCurrentDiningStageDesc()).isEqualTo("选菜中");
            assertThat(resp.getGrandTotalQuantity()).isEqualTo(0);
            assertThat(resp.getGrandTotalAmount()).isEqualByComparingTo(BigDecimal.ZERO);
            assertThat(resp.getHasActiveOrders()).isFalse();
        }

        @Test
        @DisplayName("Ladder 7: PAID session overrides dish stage to CHECKED_OUT (已买单)")
        void statusLadder_paidSession_forcesCheckedOutStageRegardlessOfDishes() {
            testSession.setStatus("PAID");

            WaiterOrderDTO activeDish = new WaiterOrderDTO();
            activeDish.setStatus("SERVED");
            activeDish.setTotalQuantity(2);
            activeDish.setTotalAmount(new BigDecimal("70.00"));

            when(waiterNotificationService.listOrdersBySessionId("sess_ladder_001"))
                    .thenReturn(List.of(activeDish));

            CustomerDiningSessionStatusResponse resp =
                    customerDiningService.getSessionStatus("sess_ladder_001", "openid_user1");

            assertThat(resp.getCurrentDiningStage()).isEqualTo("CHECKED_OUT");
            assertThat(resp.getCurrentDiningStageDesc()).isEqualTo("已买单");
            assertThat(resp.getGrandTotalQuantity()).isEqualTo(2);
            assertThat(resp.getGrandTotalAmount()).isEqualByComparingTo("70.00");
        }

        @Test
        @DisplayName("Ladder 8: Null safety edge cases (null status, null amount, null quantity)")
        void statusLadder_nullSafetyDefensiveHandling() {
            WaiterOrderDTO nullFieldsOrder = new WaiterOrderDTO();
            nullFieldsOrder.setStatus(null); // null status defaults to pending
            nullFieldsOrder.setTotalQuantity(null);
            nullFieldsOrder.setTotalAmount(null);

            when(waiterNotificationService.listOrdersBySessionId("sess_ladder_001"))
                    .thenReturn(List.of(nullFieldsOrder));

            CustomerDiningSessionStatusResponse resp =
                    customerDiningService.getSessionStatus("sess_ladder_001", "openid_user1");

            assertThat(resp.getCurrentDiningStage()).isEqualTo("PENDING");
            assertThat(resp.getGrandTotalQuantity()).isEqualTo(0);
            assertThat(resp.getGrandTotalAmount()).isEqualByComparingTo(BigDecimal.ZERO);
        }
    }

    // =========================================================================
    // 2. Abnormal Table Clear Invariants & Unpaid Calculation Tests
    // =========================================================================
    @Nested
    @DisplayName("Abnormal Table Clear Invariant Tests")
    class AbnormalClearInvariantTests {

        @Mock private StoreTableMapper storeTableMapper;
        @Mock private StoreMapper storeMapper;
        @Mock private DiningSessionMapper diningSessionMapper;
        @Mock private AbnormalTableClearLogMapper abnormalTableClearLogMapper;
        @Mock private WaiterNotificationService waiterNotificationService;

        @InjectMocks
        private TableServiceImpl tableService;

        private StoreTable occupiedTable;

        @BeforeEach
        void setUp() {
            occupiedTable = new StoreTable();
            occupiedTable.setId(20L);
            occupiedTable.setStoreId(1L);
            occupiedTable.setTableNumber("A05");
            occupiedTable.setStatus(1); // 1 = 就餐中
            occupiedTable.setCurrentSessionId("sess_abnormal_200");
            lenient().when(diningSessionMapper.update(any(), any())).thenReturn(1);
        }

        @Test
        @DisplayName("Abnormal Clear: Unpaid amount accurately sums only non-cancelled orders")
        void abnormalClear_unpaidCalculation_accurateSumExcludingCancelledOrders() {
            when(storeTableMapper.selectById(20L)).thenReturn(occupiedTable);

            // Order 1: CONFIRMED (¥55.50)
            WaiterOrderDTO o1 = new WaiterOrderDTO();
            o1.setStatus("CONFIRMED");
            o1.setTotalAmount(new BigDecimal("55.50"));

            // Order 2: SERVED (¥30.00)
            WaiterOrderDTO o2 = new WaiterOrderDTO();
            o2.setStatus("SERVED");
            o2.setTotalAmount(new BigDecimal("30.00"));

            // Order 3: PENDING (¥14.50)
            WaiterOrderDTO o3 = new WaiterOrderDTO();
            o3.setStatus("PENDING");
            o3.setTotalAmount(new BigDecimal("14.50"));

            // Order 4: CANCELLED (¥80.00) - MUST BE EXCLUDED!
            WaiterOrderDTO o4 = new WaiterOrderDTO();
            o4.setStatus("CANCELLED");
            o4.setTotalAmount(new BigDecimal("80.00"));

            // Order 5: null status treated as active (¥10.00)
            WaiterOrderDTO o5 = new WaiterOrderDTO();
            o5.setStatus(null);
            o5.setTotalAmount(new BigDecimal("10.00"));

            when(waiterNotificationService.listOrdersBySessionId("sess_abnormal_200"))
                    .thenReturn(List.of(o1, o2, o3, o4, o5));

            AbnormalTableClearRequest req = new AbnormalTableClearRequest();
            req.setWaiterId(5L);
            req.setWaiterName("张领班");
            req.setReason("顾客跑单/漏买单");
            req.setRemark("未支付直接离席");

            AbnormalTableClearVO vo = tableService.abnormalClearTable(20L, req);

            // 55.50 + 30.00 + 14.50 + 10.00 = 110.00 (80.00 cancelled excluded)
            assertThat(vo.getUnpaidAmount()).isEqualByComparingTo("110.00");
            assertThat(vo.getTableStatus()).isEqualTo(0);
            assertThat(vo.getReason()).isEqualTo("顾客跑单/漏买单");
            assertThat(vo.getRemark()).isEqualTo("未支付直接离席");

            // Verify audit log persistence
            ArgumentCaptor<AbnormalTableClearLog> captor = ArgumentCaptor.forClass(AbnormalTableClearLog.class);
            verify(abnormalTableClearLogMapper).insert(captor.capture());
            AbnormalTableClearLog logEntry = captor.getValue();
            assertThat(logEntry.getUnpaidAmount()).isEqualByComparingTo("110.00");
            assertThat(logEntry.getTableNumber()).isEqualTo("A05");
            assertThat(logEntry.getWaiterName()).isEqualTo("张领班");
        }

        @Test
        @DisplayName("Abnormal Clear Invariants: Table status released to 0 and current_session_id unlinked (null)")
        void abnormalClear_tableReleaseInvariants_statusZeroSessionUnlinked() {
            when(storeTableMapper.selectById(20L)).thenReturn(occupiedTable);
            when(waiterNotificationService.listOrdersBySessionId("sess_abnormal_200")).thenReturn(Collections.emptyList());

            AbnormalTableClearRequest req = new AbnormalTableClearRequest();
            req.setReason("系统死锁/误占用");

            AbnormalTableClearVO vo = tableService.abnormalClearTable(20L, req);

            // Invariant 1: table status is 0
            assertThat(occupiedTable.getStatus()).isEqualTo(0);
            // Invariant 2: currentSessionId is null
            assertThat(occupiedTable.getCurrentSessionId()).isNull();
            // Invariant 3: table update persisted to DB
            verify(storeTableMapper).updateById(occupiedTable);
            // Invariant 4: session updated to ABNORMAL_CLEARED
            verify(diningSessionMapper).update(eq(null), any());
        }

        @Test
        @DisplayName("Abnormal Clear: Idle table without session throws BusinessException")
        void abnormalClear_idleTableWithoutSession_throwsBusinessException() {
            StoreTable idleTable = new StoreTable();
            idleTable.setId(21L);
            idleTable.setStatus(0);
            idleTable.setCurrentSessionId(null);

            when(storeTableMapper.selectById(21L)).thenReturn(idleTable);

            AbnormalTableClearRequest req = new AbnormalTableClearRequest();
            req.setReason("现场换桌遗留");

            assertThatThrownBy(() -> tableService.abnormalClearTable(21L, req))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("餐桌当前处于空闲状态，无需异常清台");

            verify(diningSessionMapper, never()).update(any(), any());
            verify(abnormalTableClearLogMapper, never()).insert(any(AbnormalTableClearLog.class));
        }

        @Test
        @DisplayName("Abnormal Clear: Non-existent table throws BusinessException")
        void abnormalClear_nonExistentTable_throwsBusinessException() {
            when(storeTableMapper.selectById(999L)).thenReturn(null);

            assertThatThrownBy(() -> tableService.abnormalClearTable(999L, new AbnormalTableClearRequest()))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("桌位不存在");

            verify(abnormalTableClearLogMapper, never()).insert(any());
        }

        @Test
        @DisplayName("Abnormal Clear: Summary accurately calculates totals and reason distributions")
        void abnormalClear_summaryAndLogs_aggregatesMetricsAccurately() {
            AbnormalTableClearLog l1 = new AbnormalTableClearLog();
            l1.setStoreId(1L);
            l1.setReason("顾客跑单/漏买单");
            l1.setUnpaidAmount(new BigDecimal("150.00"));

            AbnormalTableClearLog l2 = new AbnormalTableClearLog();
            l2.setStoreId(1L);
            l2.setReason("顾客跑单/漏买单");
            l2.setUnpaidAmount(new BigDecimal("50.00"));

            AbnormalTableClearLog l3 = new AbnormalTableClearLog();
            l3.setStoreId(1L);
            l3.setReason("换桌未结");
            l3.setUnpaidAmount(new BigDecimal("75.00"));

            when(abnormalTableClearLogMapper.selectList(any())).thenReturn(List.of(l1, l2, l3));

            AbnormalTableClearSummaryDTO summary = tableService.getAbnormalClearSummary(1L, null, null);

            assertThat(summary.getTotalCount()).isEqualTo(3L);
            assertThat(summary.getTotalUnpaidAmount()).isEqualByComparingTo("275.00");
            assertThat(summary.getReasonDistribution().get("顾客跑单/漏买单")).isEqualTo(2L);
            assertThat(summary.getReasonDistribution().get("换桌未结")).isEqualTo(1L);
        }
    }

    // =========================================================================
    // 3. Concurrency & Race Conditions: Customer Checkout vs Waiter Abnormal Clear
    // =========================================================================
    @Nested
    @DisplayName("Concurrency & Race Conditions: Checkout vs Abnormal Clear")
    class ConcurrencyAndRaceConditionTests {

        @Mock private StoreTableMapper storeTableMapper;
        @Mock private DiningSessionMapper diningSessionMapper;
        @Mock private DiningSessionMemberMapper diningSessionMemberMapper;
        @Mock private CustomerGlobalProfileMapper customerGlobalProfileMapper;
        @Mock private VoiceUnderstandingService voiceUnderstandingService;
        @Mock private RecommendService recommendService;
        @Mock private WaiterNotificationService waiterNotificationService;
        @Mock private RecommendationRecordMapper recommendationRecordMapper;
        @Mock private RecommendationFeedbackMapper recommendationFeedbackMapper;
        @Mock private DishService dishService;
        @Mock private PrivacyCryptoService privacyCryptoService;
        @Mock private CustomerRateLimitService customerRateLimitService;
        @Mock private CustomerSessionLockService customerSessionLockService;
        @Mock private TransactionTemplate transactionTemplate;
        @Mock private AbnormalTableClearLogMapper abnormalTableClearLogMapper;
        @Mock private StoreMapper storeMapper;

        private CustomerDiningServiceImpl customerDiningService;
        private TableServiceImpl tableService;

        @BeforeEach
        void setUp() {
            customerDiningService = new CustomerDiningServiceImpl(
                    storeTableMapper,
                    diningSessionMapper,
                    diningSessionMemberMapper,
                    customerGlobalProfileMapper,
                    voiceUnderstandingService,
                    recommendService,
                    waiterNotificationService,
                    recommendationRecordMapper,
                    recommendationFeedbackMapper,
                    dishService,
                    privacyCryptoService,
                    customerRateLimitService,
                    customerSessionLockService,
                    transactionTemplate
            );

            tableService = new TableServiceImpl(
                    storeTableMapper,
                    storeMapper,
                    diningSessionMapper,
                    abnormalTableClearLogMapper,
                    waiterNotificationService
            );
        }

        @Test
        @DisplayName("Race Order 1: Customer Checkout finishes first -> Waiter Abnormal Clear does not overwrite PAID or report false unpaid loss")
        void raceCondition_sequentialCheckoutThenAbnormalClear_cleanReleaseAndNoFalseLoss() {
            // Initial state: Table is dining with session
            StoreTable table = new StoreTable();
            table.setId(30L);
            table.setStoreId(1L);
            table.setTableNumber("A06");
            table.setStatus(1); // 1 = 就餐中
            table.setCurrentSessionId("sess_race_300");

            DiningSession session = new DiningSession();
            session.setId("sess_race_300");
            session.setStoreId(1L);
            session.setTableId(30L);
            session.setStatus("ACTIVE");

            when(diningSessionMapper.selectById("sess_race_300")).thenReturn(session);
            when(diningSessionMemberMapper.selectCount(any())).thenReturn(1L);
            when(storeTableMapper.selectById(30L)).thenReturn(table);
            when(diningSessionMapper.update(eq(null), any())).thenReturn(1);

            // Step 1: Customer performs checkout
            CustomerSessionCheckoutRequest checkoutReq = new CustomerSessionCheckoutRequest();
            checkoutReq.setSessionId("sess_race_300");
            checkoutReq.setOpenid("openid_race_customer");

            CustomerSessionCheckoutResponse checkoutResp = customerDiningService.checkoutSession(checkoutReq);
            assertThat(checkoutResp.getSessionStatus()).isEqualTo("PAID");
            assertThat(checkoutResp.getTableStatus()).isEqualTo(2); // 待清理

            // In actual DB, customer checkout sets table.current_session_id = null and status = 2
            table.setCurrentSessionId(null);
            table.setStatus(2);
            session.setStatus("PAID");

            // Step 2: Waiter arrives at the empty table and triggers abnormal clear
            AbnormalTableClearRequest clearReq = new AbnormalTableClearRequest();
            clearReq.setReason("误操作开台/空桌清理");
            clearReq.setWaiterId(3L);
            clearReq.setWaiterName("小李");

            AbnormalTableClearVO clearVO = tableService.abnormalClearTable(30L, clearReq);

            // Invariant check:
            // 1. Table is released to 0 (空闲)
            assertThat(clearVO.getTableStatus()).isEqualTo(0);
            assertThat(table.getStatus()).isEqualTo(0);
            assertThat(table.getCurrentSessionId()).isNull();

            // 2. Unpaid amount is 0.00 because customer already paid, avoiding false accounting loss!
            assertThat(clearVO.getUnpaidAmount()).isEqualByComparingTo(BigDecimal.ZERO);

            // 3. Customer's session status remains PAID, was not overwritten to ABNORMAL_CLEARED
            assertThat(session.getStatus()).isEqualTo("PAID");
        }

        @Test
        @DisplayName("Race Order 2: Waiter Abnormal Clear finishes first -> Customer Checkout is safely rejected")
        void raceCondition_sequentialAbnormalClearThenCheckout_customerCheckoutSafelyBlocked() {
            // Initial state: Table is dining with session
            StoreTable table = new StoreTable();
            table.setId(31L);
            table.setStoreId(1L);
            table.setTableNumber("V01");
            table.setStatus(1);
            table.setCurrentSessionId("sess_race_301");

            DiningSession session = new DiningSession();
            session.setId("sess_race_301");
            session.setStoreId(1L);
            session.setTableId(31L);
            session.setStatus("ACTIVE");

            when(storeTableMapper.selectById(31L)).thenReturn(table);
            when(waiterNotificationService.listOrdersBySessionId("sess_race_301")).thenReturn(Collections.emptyList());
            when(diningSessionMapper.update(eq(null), any())).thenReturn(1);

            // Step 1: Waiter abnormal clears the table
            AbnormalTableClearRequest clearReq = new AbnormalTableClearRequest();
            clearReq.setReason("顾客跑单/漏买单");
            clearReq.setWaiterId(3L);

            AbnormalTableClearVO clearVO = tableService.abnormalClearTable(31L, clearReq);
            assertThat(clearVO.getTableStatus()).isEqualTo(0);
            assertThat(table.getCurrentSessionId()).isNull();

            // In actual DB, session is now ABNORMAL_CLEARED
            session.setStatus("ABNORMAL_CLEARED");
            when(diningSessionMapper.selectById("sess_race_301")).thenReturn(session);

            // Step 2: Customer tries to checkout after waiter abnormal clear
            CustomerSessionCheckoutRequest checkoutReq = new CustomerSessionCheckoutRequest();
            checkoutReq.setSessionId("sess_race_301");
            checkoutReq.setOpenid("openid_late_customer");

            // Customer checkout MUST throw BusinessException because session is no longer ACTIVE
            assertThatThrownBy(() -> customerDiningService.checkoutSession(checkoutReq))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("用餐会话不存在或已结束");

            // Table remains in released state
            assertThat(table.getStatus()).isEqualTo(0);
            assertThat(table.getCurrentSessionId()).isNull();
        }

        @Test
        @DisplayName("Race Order 3: Simultaneous Concurrent Multi-Threaded Invariant Stress Test")
        void raceCondition_concurrentCustomerCheckoutAndWaiterAbnormalClear_invariantsHold() throws Exception {
            final int iterations = 30;
            final AtomicInteger checkoutSuccessCount = new AtomicInteger(0);
            final AtomicInteger abnormalClearSuccessCount = new AtomicInteger(0);

            for (int i = 0; i < iterations; i++) {
                final long tableId = 100L + i;
                final String sessionId = "sess_concurrent_" + i;

                StoreTable sharedTable = new StoreTable();
                sharedTable.setId(tableId);
                sharedTable.setStoreId(1L);
                sharedTable.setTableNumber("T" + i);
                sharedTable.setStatus(1);
                sharedTable.setCurrentSessionId(sessionId);

                DiningSession sharedSession = new DiningSession();
                sharedSession.setId(sessionId);
                sharedSession.setStoreId(1L);
                sharedSession.setTableId(tableId);
                sharedSession.setStatus("ACTIVE");

                // Thread-safe mocks for this iteration
                StoreTableMapper localTableMapper = mock(StoreTableMapper.class);
                DiningSessionMapper localSessionMapper = mock(DiningSessionMapper.class);
                DiningSessionMemberMapper localMemberMapper = mock(DiningSessionMemberMapper.class);
                AbnormalTableClearLogMapper localClearLogMapper = mock(AbnormalTableClearLogMapper.class);
                WaiterNotificationService localWaiterService = mock(WaiterNotificationService.class);

                when(localTableMapper.selectById(tableId)).thenReturn(sharedTable);
                when(localSessionMapper.selectById(sessionId)).thenReturn(sharedSession);
                when(localMemberMapper.selectCount(any())).thenReturn(1L);
                when(localWaiterService.listOrdersBySessionId(sessionId)).thenReturn(Collections.emptyList());
                when(localSessionMapper.update(eq(null), any())).thenReturn(1);

                CustomerDiningServiceImpl localDiningService = new CustomerDiningServiceImpl(
                        localTableMapper, localSessionMapper, localMemberMapper,
                        customerGlobalProfileMapper, voiceUnderstandingService,
                        recommendService, localWaiterService, recommendationRecordMapper,
                        recommendationFeedbackMapper, dishService, privacyCryptoService,
                        customerRateLimitService, customerSessionLockService, transactionTemplate
                );

                TableServiceImpl localTableService = new TableServiceImpl(
                        localTableMapper, storeMapper, localSessionMapper,
                        localClearLogMapper, localWaiterService
                );

                CountDownLatch startGun = new CountDownLatch(1);
                CountDownLatch doneLatch = new CountDownLatch(2);

                ExecutorService executor = Executors.newFixedThreadPool(2);

                // Thread A: Customer Checkout
                executor.submit(() -> {
                    try {
                        startGun.await();
                        CustomerSessionCheckoutRequest req = new CustomerSessionCheckoutRequest();
                        req.setSessionId(sessionId);
                        req.setOpenid("openid_stress");
                        localDiningService.checkoutSession(req);
                        checkoutSuccessCount.incrementAndGet();
                    } catch (Exception ignored) {
                    } finally {
                        doneLatch.countDown();
                    }
                });

                // Thread B: Waiter Abnormal Clear
                executor.submit(() -> {
                    try {
                        startGun.await();
                        AbnormalTableClearRequest req = new AbnormalTableClearRequest();
                        req.setReason("并发测试");
                        localTableService.abnormalClearTable(tableId, req);
                        abnormalClearSuccessCount.incrementAndGet();
                    } catch (Exception ignored) {
                    } finally {
                        doneLatch.countDown();
                    }
                });

                startGun.countDown(); // Fire both simultaneously
                boolean finishedInTime = doneLatch.await(3, TimeUnit.SECONDS);
                executor.shutdown();

                assertThat(finishedInTime).isTrue();

                // Core Terminal Invariants:
                // 1. Table must be unlinked (currentSessionId is null)
                assertThat(sharedTable.getCurrentSessionId()).isNull();
                // 2. Table status must be either 0 (cleared) or 2 (checkout cleanup), never left at 1 (stuck dining)
                assertThat(sharedTable.getStatus()).isIn(0, 2);
            }

            // Both operations successfully handled requests without deadlock
            assertThat(checkoutSuccessCount.get() + abnormalClearSuccessCount.get()).isGreaterThan(0);
        }
    }
}
