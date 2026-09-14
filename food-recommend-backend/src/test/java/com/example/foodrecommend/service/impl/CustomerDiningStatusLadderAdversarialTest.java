package com.example.foodrecommend.service.impl;

import com.example.foodrecommend.dto.CustomerDiningSessionStatusResponse;
import com.example.foodrecommend.dto.WaiterOrderDTO;
import com.example.foodrecommend.entity.DiningSession;
import com.example.foodrecommend.entity.StoreTable;
import com.example.foodrecommend.mapper.CustomerGlobalProfileMapper;
import com.example.foodrecommend.mapper.DiningSessionMapper;
import com.example.foodrecommend.mapper.DiningSessionMemberMapper;
import com.example.foodrecommend.mapper.StoreTableMapper;
import com.example.foodrecommend.service.CustomerRateLimitService;
import com.example.foodrecommend.service.CustomerSessionLockService;
import com.example.foodrecommend.service.RecommendService;
import com.example.foodrecommend.service.VoiceUnderstandingService;
import com.example.foodrecommend.service.WaiterNotificationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CustomerDiningStatusLadderAdversarialTest {

    @Mock private StoreTableMapper storeTableMapper;
    @Mock private DiningSessionMapper diningSessionMapper;
    @Mock private DiningSessionMemberMapper diningSessionMemberMapper;
    @Mock private CustomerGlobalProfileMapper customerGlobalProfileMapper;
    @Mock private VoiceUnderstandingService voiceUnderstandingService;
    @Mock private RecommendService recommendService;
    @Mock private WaiterNotificationService waiterNotificationService;
    @Mock private CustomerRateLimitService customerRateLimitService;
    @Mock private CustomerSessionLockService customerSessionLockService;
    @Mock private TransactionTemplate transactionTemplate;

    @InjectMocks
    private CustomerDiningServiceImpl service;

    private DiningSession activeSession;
    private StoreTable table;

    @BeforeEach
    void setUp() {
        activeSession = new DiningSession();
        activeSession.setId("sess_adversarial_1");
        activeSession.setStoreId(1L);
        activeSession.setTableId(2L);
        activeSession.setStatus("ACTIVE");
        activeSession.setAccumulatedTagsJson("{}");

        table = new StoreTable();
        table.setId(2L);
        table.setStoreId(1L);
        table.setTableNumber("A02");
        table.setStatus(1);

        lenient().when(diningSessionMapper.selectById("sess_adversarial_1")).thenReturn(activeSession);
        lenient().when(diningSessionMemberMapper.selectCount(any())).thenReturn(1L);
        lenient().when(storeTableMapper.selectById(2L)).thenReturn(table);
    }

    private WaiterOrderDTO makeOrder(long id, String status, int qty, String amount) {
        WaiterOrderDTO order = new WaiterOrderDTO();
        order.setId(id);
        order.setStatus(status);
        order.setTotalQuantity(qty);
        order.setTotalAmount(new BigDecimal(amount));
        return order;
    }

    @Test
    void challenge_allPendingBatches_resolvesToPending() {
        when(waiterNotificationService.listOrdersBySessionId("sess_adversarial_1"))
                .thenReturn(List.of(
                        makeOrder(1L, "PENDING", 2, "60.00"),
                        makeOrder(2L, "PENDING", 1, "25.00")
                ));

        CustomerDiningSessionStatusResponse resp = service.getSessionStatus("sess_adversarial_1", "openid-1");

        assertThat(resp.getCurrentDiningStage()).isEqualTo("PENDING");
        assertThat(resp.getCurrentDiningStageDesc()).contains("待接单");
        assertThat(resp.getGrandTotalQuantity()).isEqualTo(3);
        assertThat(resp.getGrandTotalAmount()).isEqualByComparingTo("85.00");
    }

    @Test
    void challenge_firstBatchCooking_newBatchAddedPending_monotonicNoRegression() {
        // Batch 1 is CONFIRMED (Cooking), customer加菜 Batch 2 is PENDING
        when(waiterNotificationService.listOrdersBySessionId("sess_adversarial_1"))
                .thenReturn(List.of(
                        makeOrder(1L, "CONFIRMED", 2, "88.00"),
                        makeOrder(2L, "PENDING", 1, "30.00")
                ));

        CustomerDiningSessionStatusResponse resp = service.getSessionStatus("sess_adversarial_1", "openid-1");

        // CRITICAL: Stage must NOT regress to PENDING (Step 1)
        assertThat(resp.getCurrentDiningStage()).isEqualTo("COOKING");
        assertThat(resp.getCurrentDiningStageDesc()).contains("制作/加菜中");
        assertThat(resp.getGrandTotalQuantity()).isEqualTo(3);
        assertThat(resp.getGrandTotalAmount()).isEqualByComparingTo("118.00");
    }

    @Test
    void challenge_firstBatchServed_newBatchAddedPending_monotonicNoRegression() {
        // Batch 1 is SERVED, customer加菜 Batch 2 is PENDING
        when(waiterNotificationService.listOrdersBySessionId("sess_adversarial_1"))
                .thenReturn(List.of(
                        makeOrder(1L, "SERVED", 2, "88.00"),
                        makeOrder(2L, "PENDING", 1, "30.00")
                ));

        CustomerDiningSessionStatusResponse resp = service.getSessionStatus("sess_adversarial_1", "openid-1");

        // CRITICAL: Stage must be COOKING (Step 2), neither PENDING (Step 1) nor SERVED (Step 3)
        assertThat(resp.getCurrentDiningStage()).isEqualTo("COOKING");
        assertThat(resp.getCurrentDiningStageDesc()).contains("制作/加菜中");
    }

    @Test
    void challenge_allActiveBatchesServed_resolvesToServed() {
        when(waiterNotificationService.listOrdersBySessionId("sess_adversarial_1"))
                .thenReturn(List.of(
                        makeOrder(1L, "SERVED", 2, "88.00"),
                        makeOrder(2L, "SERVED", 1, "30.00")
                ));

        CustomerDiningSessionStatusResponse resp = service.getSessionStatus("sess_adversarial_1", "openid-1");

        assertThat(resp.getCurrentDiningStage()).isEqualTo("SERVED");
        assertThat(resp.getCurrentDiningStageDesc()).contains("菜品已上齐");
        assertThat(resp.getGrandTotalQuantity()).isEqualTo(3);
        assertThat(resp.getGrandTotalAmount()).isEqualByComparingTo("118.00");
    }

    @Test
    void challenge_cancelledOrdersExcludedFromTotalsAndStage() {
        // Batch 1: SERVED (¥100, 2 qty)
        // Batch 2: CANCELLED (¥500, 10 qty) - Customer cancelled or out of stock
        // Batch 3: SERVED (¥50, 1 qty)
        when(waiterNotificationService.listOrdersBySessionId("sess_adversarial_1"))
                .thenReturn(List.of(
                        makeOrder(1L, "SERVED", 2, "100.00"),
                        makeOrder(2L, "CANCELLED", 10, "500.00"),
                        makeOrder(3L, "SERVED", 1, "50.00")
                ));

        CustomerDiningSessionStatusResponse resp = service.getSessionStatus("sess_adversarial_1", "openid-1");

        // Cancelled orders should be completely ignored in totals
        assertThat(resp.getGrandTotalQuantity()).isEqualTo(3);
        assertThat(resp.getGrandTotalAmount()).isEqualByComparingTo("150.00");
        // All active orders are SERVED -> stage SERVED
        assertThat(resp.getCurrentDiningStage()).isEqualTo("SERVED");
    }

    @Test
    void challenge_onlyCancelledOrders_stageIsOrdering() {
        when(waiterNotificationService.listOrdersBySessionId("sess_adversarial_1"))
                .thenReturn(List.of(
                        makeOrder(1L, "CANCELLED", 2, "100.00")
                ));

        CustomerDiningSessionStatusResponse resp = service.getSessionStatus("sess_adversarial_1", "openid-1");

        assertThat(resp.getHasActiveOrders()).isFalse();
        assertThat(resp.getCurrentDiningStage()).isEqualTo("ORDERING");
        assertThat(resp.getGrandTotalQuantity()).isEqualTo(0);
        assertThat(resp.getGrandTotalAmount()).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    void challenge_paidSession_overridesAllStagesToCheckedOut() {
        activeSession.setStatus("PAID");

        when(waiterNotificationService.listOrdersBySessionId("sess_adversarial_1"))
                .thenReturn(List.of(
                        makeOrder(1L, "SERVED", 2, "100.00"),
                        makeOrder(2L, "COOKING", 1, "50.00")
                ));

        CustomerDiningSessionStatusResponse resp = service.getSessionStatus("sess_adversarial_1", "openid-1");

        assertThat(resp.getCurrentDiningStage()).isEqualTo("CHECKED_OUT");
        assertThat(resp.getCurrentDiningStageDesc()).isEqualTo("已买单");
    }

    // Parameterized test matrix testing all possible status combinations
    static Stream<Arguments> statusCombinationsProvider() {
        return Stream.of(
                Arguments.of(List.of("PENDING"), "PENDING"),
                Arguments.of(List.of("PENDING", "PENDING"), "PENDING"),
                Arguments.of(List.of("CONFIRMED"), "COOKING"),
                Arguments.of(List.of("COOKING"), "COOKING"),
                Arguments.of(List.of("CONFIRMED", "PENDING"), "COOKING"),
                Arguments.of(List.of("SERVED", "PENDING"), "COOKING"),
                Arguments.of(List.of("SERVED", "CONFIRMED"), "COOKING"),
                Arguments.of(List.of("SERVED", "SERVED"), "SERVED"),
                Arguments.of(List.of("SERVED", "SERVED", "SERVED"), "SERVED"),
                Arguments.of(List.of("CANCELLED", "PENDING"), "PENDING"),
                Arguments.of(List.of("CANCELLED", "CONFIRMED"), "COOKING"),
                Arguments.of(List.of("CANCELLED", "SERVED"), "SERVED")
        );
    }

    @ParameterizedTest
    @MethodSource("statusCombinationsProvider")
    void challenge_combinatorialStatusMatrix(List<String> statuses, String expectedStage) {
        List<WaiterOrderDTO> orders = new ArrayList<>();
        long id = 1;
        for (String st : statuses) {
            orders.add(makeOrder(id++, st, 1, "10.00"));
        }

        when(waiterNotificationService.listOrdersBySessionId("sess_adversarial_1"))
                .thenReturn(orders);

        CustomerDiningSessionStatusResponse resp = service.getSessionStatus("sess_adversarial_1", "openid-1");
        assertThat(resp.getCurrentDiningStage())
                .as("Statuses " + statuses + " must resolve to " + expectedStage)
                .isEqualTo(expectedStage);
    }
}
