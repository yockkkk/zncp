package com.example.foodrecommend.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.foodrecommend.dto.TableDTO;
import com.example.foodrecommend.dto.WaiterOrderDTO;
import com.example.foodrecommend.entity.DiningSession;
import com.example.foodrecommend.entity.Store;
import com.example.foodrecommend.entity.StoreTable;
import com.example.foodrecommend.mapper.DiningSessionMapper;
import com.example.foodrecommend.mapper.StoreMapper;
import com.example.foodrecommend.mapper.StoreTableMapper;
import com.example.foodrecommend.service.WaiterNotificationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Adversarial and Empirical Verification Test Suite for Milestone M1
 * Challenge Focus: Bidirectional Table Consistency & Ghost Elimination in TableServiceImpl and data-mysql.sql.
 */
@ExtendWith(MockitoExtension.class)
public class TableServiceEmpiricalChallengeTest {

    @Mock private StoreTableMapper storeTableMapper;
    @Mock private StoreMapper storeMapper;
    @Mock private DiningSessionMapper diningSessionMapper;
    @Mock private WaiterNotificationService waiterNotificationService;

    @InjectMocks private TableServiceImpl tableService;

    @BeforeEach
    void setupCommonMocks() {
        Store store = new Store();
        store.setId(1L);
        store.setName("智味AI餐厅（总店）");
        lenient().when(storeMapper.selectById(1L)).thenReturn(store);
        lenient().when(storeMapper.selectList(any())).thenReturn(List.of(store));
        lenient().when(waiterNotificationService.listOrders(any(), any(), anyInt())).thenReturn(Collections.emptyList());
    }

    // -------------------------------------------------------------
    // Challenge Dimension 1: Reverse Self-Healing (Ghost Elimination)
    // -------------------------------------------------------------

    @Test
    @DisplayName("Challenge 1.1: Ghost Table with null sessionId and 0 active orders must heal to status=0 (idle)")
    void reverseHealing_ghostTableWithNullSessionIdAndZeroOrders_healsToIdle() {
        StoreTable ghost = new StoreTable();
        ghost.setId(10L);
        ghost.setStoreId(1L);
        ghost.setTableNumber("A10");
        ghost.setStatus(1); // Stored as dining
        ghost.setCurrentSessionId(null);

        when(storeTableMapper.selectList(any())).thenReturn(List.of(ghost));
        when(diningSessionMapper.selectOne(any())).thenReturn(null);

        List<TableDTO> dtos = tableService.listTables(1L);

        assertThat(dtos).hasSize(1);
        TableDTO healed = dtos.get(0);
        assertThat(healed.getStatus()).isEqualTo(0);
        assertThat(healed.getCurrentSessionId()).isNull();
        assertThat(healed.getStatusText()).isEqualTo("空闲");
        assertThat(healed.getActiveOrdersCount()).isEqualTo(0);

        ArgumentCaptor<StoreTable> captor = ArgumentCaptor.forClass(StoreTable.class);
        verify(storeTableMapper).updateById(captor.capture());
        assertThat(captor.getValue().getStatus()).isEqualTo(0);
        assertThat(captor.getValue().getCurrentSessionId()).isNull();
    }

    @Test
    @DisplayName("Challenge 1.2: Ghost Table with phantom non-existent sessionId and 0 active orders must heal to status=0")
    void reverseHealing_ghostTableWithNonExistentSessionId_healsToIdle() {
        StoreTable ghost = new StoreTable();
        ghost.setId(3L);
        ghost.setStoreId(1L);
        ghost.setTableNumber("A03");
        ghost.setStatus(1);
        ghost.setCurrentSessionId("sess_phantom_non_existent_id");

        when(storeTableMapper.selectList(any())).thenReturn(List.of(ghost));
        when(diningSessionMapper.selectById("sess_phantom_non_existent_id")).thenReturn(null);
        when(diningSessionMapper.selectOne(any())).thenReturn(null);

        List<TableDTO> dtos = tableService.listTables(1L);

        assertThat(dtos).hasSize(1);
        TableDTO healed = dtos.get(0);
        assertThat(healed.getStatus()).isEqualTo(0);
        assertThat(healed.getCurrentSessionId()).isNull();
        assertThat(healed.getStatusText()).isEqualTo("空闲");
        assertThat(healed.getActiveOrdersCount()).isEqualTo(0);

        ArgumentCaptor<StoreTable> captor = ArgumentCaptor.forClass(StoreTable.class);
        verify(storeTableMapper).updateById(captor.capture());
        assertThat(captor.getValue().getStatus()).isEqualTo(0);
        assertThat(captor.getValue().getCurrentSessionId()).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"COMPLETED", "CANCELLED", "PAID", "ABNORMAL_CLEARED", "FINISHED", "CLOSED"})
    @DisplayName("Challenge 1.3: Ghost Table with inactive session status (not ACTIVE) must heal to status=0")
    void reverseHealing_ghostTableWithInactiveSessionStatus_healsToIdle(String inactiveStatus) {
        StoreTable ghost = new StoreTable();
        ghost.setId(3L);
        ghost.setStoreId(1L);
        ghost.setTableNumber("A03");
        ghost.setStatus(1);
        ghost.setCurrentSessionId("sess_inactive_session");

        DiningSession session = new DiningSession();
        session.setId("sess_inactive_session");
        session.setStatus(inactiveStatus);

        when(storeTableMapper.selectList(any())).thenReturn(List.of(ghost));
        when(diningSessionMapper.selectById("sess_inactive_session")).thenReturn(session);
        when(diningSessionMapper.selectOne(any())).thenReturn(null);

        List<TableDTO> dtos = tableService.listTables(1L);

        assertThat(dtos).hasSize(1);
        TableDTO healed = dtos.get(0);
        assertThat(healed.getStatus()).isEqualTo(0);
        assertThat(healed.getCurrentSessionId()).isNull();
        assertThat(healed.getStatusText()).isEqualTo("空闲");
        assertThat(healed.getActiveOrdersCount()).isEqualTo(0);

        ArgumentCaptor<StoreTable> captor = ArgumentCaptor.forClass(StoreTable.class);
        verify(storeTableMapper).updateById(captor.capture());
        assertThat(captor.getValue().getStatus()).isEqualTo(0);
        assertThat(captor.getValue().getCurrentSessionId()).isNull();
    }

    @Test
    @DisplayName("Challenge 1.4: Ghost Table with stale sessionId BUT has another ACTIVE session in DB must bind the active session and keep status=1")
    void reverseHealing_tableWithStaleSessionId_bindsActiveSessionAndKeepsDining() {
        StoreTable table = new StoreTable();
        table.setId(1L);
        table.setStoreId(1L);
        table.setTableNumber("A01");
        table.setStatus(1);
        table.setCurrentSessionId("sess_stale_123");

        DiningSession freshActive = new DiningSession();
        freshActive.setId("sess_fresh_999");
        freshActive.setStatus("ACTIVE");

        when(storeTableMapper.selectList(any())).thenReturn(List.of(table));
        when(diningSessionMapper.selectById("sess_stale_123")).thenReturn(null); // stale
        when(diningSessionMapper.selectOne(any())).thenReturn(freshActive); // finds active

        List<TableDTO> dtos = tableService.listTables(1L);

        assertThat(dtos).hasSize(1);
        TableDTO result = dtos.get(0);
        assertThat(result.getStatus()).isEqualTo(1);
        assertThat(result.getCurrentSessionId()).isEqualTo("sess_fresh_999");
        assertThat(result.getStatusText()).isEqualTo("已入座·选菜中 (0单)");
        assertThat(result.getActiveOrdersCount()).isEqualTo(0);

        ArgumentCaptor<StoreTable> captor = ArgumentCaptor.forClass(StoreTable.class);
        verify(storeTableMapper).updateById(captor.capture());
        assertThat(captor.getValue().getCurrentSessionId()).isEqualTo("sess_fresh_999");
        assertThat(captor.getValue().getStatus()).isEqualTo(1);
    }

    @Test
    @DisplayName("Challenge 1.5: Table status=1, null session, but active kitchen order exists -> must NOT heal to 0, remains status=1")
    void reverseHealing_tableWithOrders_doesNotHealToIdle() {
        StoreTable table = new StoreTable();
        table.setId(1L);
        table.setStoreId(1L);
        table.setTableNumber("A01");
        table.setStatus(1);
        table.setCurrentSessionId(null);

        WaiterOrderDTO order = new WaiterOrderDTO();
        order.setId(201L);
        order.setTableNumber("A01");
        order.setStatus("CONFIRMED");

        when(storeTableMapper.selectList(any())).thenReturn(List.of(table));
        when(waiterNotificationService.listOrders(1L, "CONFIRMED", 200)).thenReturn(List.of(order));

        List<TableDTO> dtos = tableService.listTables(1L);

        assertThat(dtos).hasSize(1);
        TableDTO result = dtos.get(0);
        assertThat(result.getStatus()).isEqualTo(1);
        assertThat(result.getActiveOrdersCount()).isEqualTo(1);
        assertThat(result.getStatusText()).isEqualTo("就餐中 (1单)");
        verify(storeTableMapper, never()).updateById(any());
    }

    // -------------------------------------------------------------
    // Challenge Dimension 2: Forward Self-Healing
    // -------------------------------------------------------------

    @Test
    @DisplayName("Challenge 2.1: Table stored as status=0, but has active kitchen order -> forward heals to status=1 and binds order sessionId")
    void forwardHealing_tableIdleWithActiveOrder_healsToDining() {
        StoreTable table = new StoreTable();
        table.setId(2L);
        table.setStoreId(1L);
        table.setTableNumber("A02");
        table.setStatus(0); // stored as idle!
        table.setCurrentSessionId(null);

        WaiterOrderDTO activeOrder = new WaiterOrderDTO();
        activeOrder.setId(301L);
        activeOrder.setTableNumber("A02");
        activeOrder.setTableId(2L);
        activeOrder.setSessionId("sess_order_active_888");
        activeOrder.setStatus("PENDING");

        when(storeTableMapper.selectList(any())).thenReturn(List.of(table));
        when(waiterNotificationService.listOrders(1L, "PENDING", 200)).thenReturn(List.of(activeOrder));

        List<TableDTO> dtos = tableService.listTables(1L);

        assertThat(dtos).hasSize(1);
        TableDTO healed = dtos.get(0);
        assertThat(healed.getStatus()).isEqualTo(1);
        assertThat(healed.getCurrentSessionId()).isEqualTo("sess_order_active_888");
        assertThat(healed.getActiveOrdersCount()).isEqualTo(1);
        assertThat(healed.getStatusText()).isEqualTo("就餐中 (1单)");

        ArgumentCaptor<StoreTable> captor = ArgumentCaptor.forClass(StoreTable.class);
        verify(storeTableMapper).updateById(captor.capture());
        assertThat(captor.getValue().getStatus()).isEqualTo(1);
        assertThat(captor.getValue().getCurrentSessionId()).isEqualTo("sess_order_active_888");
    }

    @Test
    @DisplayName("Challenge 2.2: Table stored as status=0, 0 kitchen orders, but has ACTIVE session in DB -> forward heals to status=1 and shows 已入座·选菜中 (0单)")
    void forwardHealing_tableIdleWithActiveSession_healsToDiningSeated() {
        StoreTable table = new StoreTable();
        table.setId(2L);
        table.setStoreId(1L);
        table.setTableNumber("A02");
        table.setStatus(0); // stored as idle
        table.setCurrentSessionId(null);

        DiningSession activeSession = new DiningSession();
        activeSession.setId("sess_active_scanned_777");
        activeSession.setStatus("ACTIVE");

        when(storeTableMapper.selectList(any())).thenReturn(List.of(table));
        when(diningSessionMapper.selectOne(any())).thenReturn(activeSession);
        when(diningSessionMapper.selectById("sess_active_scanned_777")).thenReturn(activeSession);

        List<TableDTO> dtos = tableService.listTables(1L);

        assertThat(dtos).hasSize(1);
        TableDTO healed = dtos.get(0);
        assertThat(healed.getStatus()).isEqualTo(1);
        assertThat(healed.getCurrentSessionId()).isEqualTo("sess_active_scanned_777");
        assertThat(healed.getActiveOrdersCount()).isEqualTo(0);
        assertThat(healed.getStatusText()).isEqualTo("已入座·选菜中 (0单)");

        ArgumentCaptor<StoreTable> captor = ArgumentCaptor.forClass(StoreTable.class);
        verify(storeTableMapper).updateById(captor.capture());
        assertThat(captor.getValue().getStatus()).isEqualTo(1);
        assertThat(captor.getValue().getCurrentSessionId()).isEqualTo("sess_active_scanned_777");
    }

    // -------------------------------------------------------------
    // Challenge Dimension 3: statusText & activeOrdersCount Precision
    // -------------------------------------------------------------

    @Test
    @DisplayName("Challenge 3.1: Seated table with active session and 0 orders must have statusText = '已入座·选菜中 (0单)'")
    void statusText_seatedTableZeroOrders_displaysCorrectText() {
        StoreTable table = new StoreTable();
        table.setId(1L);
        table.setStoreId(1L);
        table.setTableNumber("A01");
        table.setStatus(1);
        table.setCurrentSessionId("sess_seated_001");

        DiningSession activeSession = new DiningSession();
        activeSession.setId("sess_seated_001");
        activeSession.setStatus("ACTIVE");

        when(storeTableMapper.selectList(any())).thenReturn(List.of(table));
        when(diningSessionMapper.selectById("sess_seated_001")).thenReturn(activeSession);

        List<TableDTO> dtos = tableService.listTables(1L);

        assertThat(dtos).hasSize(1);
        assertThat(dtos.get(0).getStatus()).isEqualTo(1);
        assertThat(dtos.get(0).getActiveOrdersCount()).isEqualTo(0);
        assertThat(dtos.get(0).getStatusText()).isEqualTo("已入座·选菜中 (0单)");
    }

    @Test
    @DisplayName("Challenge 3.2: Table with active orders across PENDING, CONFIRMED, SERVED must aggregate count and display '就餐中 (N单)'")
    void statusText_tableWithMultipleOrders_displaysAggregatedCount() {
        StoreTable table = new StoreTable();
        table.setId(1L);
        table.setStoreId(1L);
        table.setTableNumber("A01");
        table.setStatus(1);
        table.setCurrentSessionId("sess_dining_001");

        DiningSession activeSession = new DiningSession();
        activeSession.setId("sess_dining_001");
        activeSession.setStatus("ACTIVE");

        WaiterOrderDTO order1 = new WaiterOrderDTO();
        order1.setId(101L);
        order1.setTableNumber("A01");
        order1.setStatus("PENDING");

        WaiterOrderDTO order2 = new WaiterOrderDTO();
        order2.setId(102L);
        order2.setTableNumber("A01");
        order2.setStatus("CONFIRMED");

        WaiterOrderDTO order3 = new WaiterOrderDTO();
        order3.setId(103L);
        order3.setTableNumber("A01");
        order3.setStatus("SERVED");

        when(storeTableMapper.selectList(any())).thenReturn(List.of(table));
        when(diningSessionMapper.selectById("sess_dining_001")).thenReturn(activeSession);
        when(waiterNotificationService.listOrders(1L, "PENDING", 200)).thenReturn(List.of(order1));
        when(waiterNotificationService.listOrders(1L, "CONFIRMED", 200)).thenReturn(List.of(order2));
        when(waiterNotificationService.listOrders(1L, "SERVED", 200)).thenReturn(List.of(order3));

        List<TableDTO> dtos = tableService.listTables(1L);

        assertThat(dtos).hasSize(1);
        assertThat(dtos.get(0).getStatus()).isEqualTo(1);
        assertThat(dtos.get(0).getActiveOrdersCount()).isEqualTo(3);
        assertThat(dtos.get(0).getStatusText()).isEqualTo("就餐中 (3单)");
    }

    @Test
    @DisplayName("Challenge 3.3: Idle table (status=0) must display statusText='空闲' and activeOrdersCount=0")
    void statusText_idleTable_displaysEmpty() {
        StoreTable table = new StoreTable();
        table.setId(5L);
        table.setStoreId(1L);
        table.setTableNumber("A05");
        table.setStatus(0);
        table.setCurrentSessionId(null);

        when(storeTableMapper.selectList(any())).thenReturn(List.of(table));

        List<TableDTO> dtos = tableService.listTables(1L);

        assertThat(dtos).hasSize(1);
        assertThat(dtos.get(0).getStatus()).isEqualTo(0);
        assertThat(dtos.get(0).getActiveOrdersCount()).isEqualTo(0);
        assertThat(dtos.get(0).getStatusText()).isEqualTo("空闲");
    }

    @Test
    @DisplayName("Challenge 3.4: Dirty table (status=2) must display statusText='待清理' and activeOrdersCount=0")
    void statusText_dirtyTable_displaysDirty() {
        StoreTable table = new StoreTable();
        table.setId(6L);
        table.setStoreId(1L);
        table.setTableNumber("A06");
        table.setStatus(2);
        table.setCurrentSessionId(null);

        when(storeTableMapper.selectList(any())).thenReturn(List.of(table));

        List<TableDTO> dtos = tableService.listTables(1L);

        assertThat(dtos).hasSize(1);
        assertThat(dtos.get(0).getStatus()).isEqualTo(2);
        assertThat(dtos.get(0).getActiveOrdersCount()).isEqualTo(0);
        assertThat(dtos.get(0).getStatusText()).isEqualTo("待清理");
    }

    // -------------------------------------------------------------
    // Challenge Dimension 4: getTable(id) Single Table Self-Healing
    // -------------------------------------------------------------

    @Test
    @DisplayName("Challenge 4.1: getTable(id) on ghost table heals table in single-fetch mode")
    void getTable_onGhostTable_healsDirectly() {
        StoreTable ghost = new StoreTable();
        ghost.setId(3L);
        ghost.setStoreId(1L);
        ghost.setTableNumber("A03");
        ghost.setStatus(1);
        ghost.setCurrentSessionId("sess_phantom_single_get");

        when(storeTableMapper.selectById(3L)).thenReturn(ghost);
        when(diningSessionMapper.selectById("sess_phantom_single_get")).thenReturn(null);
        when(diningSessionMapper.selectOne(any())).thenReturn(null);

        TableDTO dto = tableService.getTable(3L);

        assertThat(dto.getStatus()).isEqualTo(0);
        assertThat(dto.getCurrentSessionId()).isNull();
        assertThat(dto.getStatusText()).isEqualTo("空闲");
        assertThat(dto.getActiveOrdersCount()).isEqualTo(0);

        ArgumentCaptor<StoreTable> captor = ArgumentCaptor.forClass(StoreTable.class);
        verify(storeTableMapper).updateById(captor.capture());
        assertThat(captor.getValue().getStatus()).isEqualTo(0);
        assertThat(captor.getValue().getCurrentSessionId()).isNull();
    }

    // -------------------------------------------------------------
    // Challenge Dimension 5: Order Deduplication Stress Test
    // -------------------------------------------------------------

    @Test
    @DisplayName("Challenge 5.1: An active order matching both tableNumber and tableId must be counted exactly once")
    void orderCount_matchingBothTableNumberAndTableId_deduplicatedCorrectly() {
        StoreTable table = new StoreTable();
        table.setId(1L);
        table.setStoreId(1L);
        table.setTableNumber("A01");
        table.setStatus(1);
        table.setCurrentSessionId("sess_order_dup_1");

        DiningSession activeSession = new DiningSession();
        activeSession.setId("sess_order_dup_1");
        activeSession.setStatus("ACTIVE");

        WaiterOrderDTO order = new WaiterOrderDTO();
        order.setId(555L);
        order.setTableId(1L); // matches tableId
        order.setTableNumber("A01"); // AND matches tableNumber
        order.setStatus("CONFIRMED");

        when(storeTableMapper.selectList(any())).thenReturn(List.of(table));
        when(diningSessionMapper.selectById("sess_order_dup_1")).thenReturn(activeSession);
        when(waiterNotificationService.listOrders(1L, "CONFIRMED", 200)).thenReturn(List.of(order));

        List<TableDTO> dtos = tableService.listTables(1L);

        assertThat(dtos).hasSize(1);
        assertThat(dtos.get(0).getActiveOrdersCount()).isEqualTo(1); // Not 2!
        assertThat(dtos.get(0).getStatusText()).isEqualTo("就餐中 (1单)");
    }

    // -------------------------------------------------------------
    // Challenge Dimension 6: Table A03 Seed Invariant in data-mysql.sql
    // -------------------------------------------------------------

    @Test
    @DisplayName("Challenge 6.1: Verify data-mysql.sql line for Table A03 has status=0 and NULL current_session_id")
    void verifyTableA03SeedInSqlFile() throws IOException {
        Path sqlPath = Path.of("src/main/resources/db/data-mysql.sql");
        assertThat(sqlPath).exists();

        String sqlContent = Files.readString(sqlPath);
        // Match insert into store_table
        // E.g. (3,1,'A03','',NULL,0,'2026-09-13 01:54:34')
        Pattern pattern = Pattern.compile("\\(\\s*3\\s*,\\s*1\\s*,\\s*'A03'\\s*,\\s*''\\s*,\\s*(NULL|null|'[^']*')\\s*,\\s*(\\d+)\\s*,\\s*'[^']*'\\s*\\)");
        Matcher matcher = pattern.matcher(sqlContent);

        assertThat(matcher.find())
                .as("Table A03 insert record must be found in data-mysql.sql")
                .isTrue();

        String sessionIdVal = matcher.group(1);
        String statusVal = matcher.group(2);

        assertThat(sessionIdVal.toUpperCase())
                .as("Table A03 current_session_id must be NULL")
                .isEqualTo("NULL");
        assertThat(statusVal)
                .as("Table A03 status must be 0 (idle)")
                .isEqualTo("0");
    }
}
