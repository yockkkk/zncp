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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TableServiceImplTest {

    @Mock private StoreTableMapper storeTableMapper;
    @Mock private StoreMapper storeMapper;
    @Mock private DiningSessionMapper diningSessionMapper;
    @Mock private WaiterNotificationService waiterNotificationService;

    @InjectMocks private TableServiceImpl tableService;

    @BeforeEach
    void setupStore() {
        Store store = new Store();
        store.setId(1L);
        store.setName("智味AI餐厅（总店）");
        lenient().when(storeMapper.selectById(1L)).thenReturn(store);
        lenient().when(storeMapper.selectList(any())).thenReturn(List.of(store));
        lenient().when(waiterNotificationService.listOrders(any(), any(), anyInt())).thenReturn(Collections.emptyList());
    }

    @Test
    void initDefaultTables_createsSevenTables_A01ToA06AndV01() {
        when(storeTableMapper.selectCount(any())).thenReturn(0L);

        List<StoreTable> createdTables = new ArrayList<>();
        when(storeTableMapper.insert(any(StoreTable.class))).thenAnswer(invocation -> {
            StoreTable st = invocation.getArgument(0);
            st.setId((long) (createdTables.size() + 1));
            createdTables.add(st);
            return 1;
        });

        when(storeTableMapper.selectList(any())).thenAnswer(invocation -> createdTables);

        List<TableDTO> tables = tableService.initDefaultTables(1L);

        assertThat(tables).hasSize(7);
        assertThat(tables.stream().map(TableDTO::getTableNumber).toList())
                .containsExactly("A01", "A02", "A03", "A04", "A05", "A06", "V01");
        assertThat(tables.get(0).getStoreName()).isEqualTo("智味AI餐厅（总店）");
    }

    @Test
    void listTables_whenEmpty_returnsEmptyListWithoutAutoInsert() {
        when(storeTableMapper.selectList(any())).thenReturn(Collections.emptyList());

        List<TableDTO> result = tableService.listTables(1L);

        assertThat(result).isEmpty();
        verify(storeTableMapper, never()).insert(any(StoreTable.class));
    }

    @Test
    void resetTable_clearsCurrentSessionAndSetsIdleStatus() {
        StoreTable table = new StoreTable();
        table.setId(1L);
        table.setStoreId(1L);
        table.setTableNumber("A01");
        table.setStatus(1);
        table.setCurrentSessionId("sess_test_123");

        when(storeTableMapper.selectById(1L)).thenReturn(table);

        TableDTO reset = tableService.resetTable(1L);

        assertThat(reset.getStatus()).isEqualTo(0);
        assertThat(reset.getCurrentSessionId()).isNull();

        ArgumentCaptor<StoreTable> tableCaptor = ArgumentCaptor.forClass(StoreTable.class);
        verify(storeTableMapper).updateById(tableCaptor.capture());
        assertThat(tableCaptor.getValue().getStatus()).isEqualTo(0);
        assertThat(tableCaptor.getValue().getCurrentSessionId()).isNull();

        verify(diningSessionMapper).update(isNull(), any());
    }

    @Test
    void enforceTableActiveConsistency_healsGhostDiningTableWithoutSessionOrOrders() {
        StoreTable ghostTable = new StoreTable();
        ghostTable.setId(3L);
        ghostTable.setStoreId(1L);
        ghostTable.setTableNumber("A03");
        ghostTable.setStatus(1);
        ghostTable.setCurrentSessionId("sess_d053e420ef494da293cb9223510b5e56");

        when(storeTableMapper.selectList(any())).thenReturn(List.of(ghostTable));
        when(diningSessionMapper.selectById("sess_d053e420ef494da293cb9223510b5e56")).thenReturn(null);
        when(diningSessionMapper.selectOne(any())).thenReturn(null);

        List<TableDTO> result = tableService.listTables(1L);

        assertThat(result).hasSize(1);
        TableDTO healed = result.get(0);
        assertThat(healed.getTableNumber()).isEqualTo("A03");
        assertThat(healed.getStatus()).isEqualTo(0);
        assertThat(healed.getCurrentSessionId()).isNull();
        assertThat(healed.getStatusText()).isEqualTo("空闲");
        assertThat(healed.getActiveOrdersCount()).isEqualTo(0);

        ArgumentCaptor<StoreTable> tableCaptor = ArgumentCaptor.forClass(StoreTable.class);
        verify(storeTableMapper).updateById(tableCaptor.capture());
        assertThat(tableCaptor.getValue().getStatus()).isEqualTo(0);
        assertThat(tableCaptor.getValue().getCurrentSessionId()).isNull();
    }

    @Test
    void enforceTableActiveConsistency_retainsDiningStatusWhenActiveSessionHasZeroOrders() {
        StoreTable occupiedTable = new StoreTable();
        occupiedTable.setId(1L);
        occupiedTable.setStoreId(1L);
        occupiedTable.setTableNumber("A01");
        occupiedTable.setStatus(1);
        occupiedTable.setCurrentSessionId("sess_active_001");

        DiningSession activeSession = new DiningSession();
        activeSession.setId("sess_active_001");
        activeSession.setStatus("ACTIVE");

        when(storeTableMapper.selectList(any())).thenReturn(List.of(occupiedTable));
        when(diningSessionMapper.selectById("sess_active_001")).thenReturn(activeSession);

        List<TableDTO> result = tableService.listTables(1L);

        assertThat(result).hasSize(1);
        TableDTO table = result.get(0);
        assertThat(table.getTableNumber()).isEqualTo("A01");
        assertThat(table.getStatus()).isEqualTo(1);
        assertThat(table.getCurrentSessionId()).isEqualTo("sess_active_001");
        assertThat(table.getActiveOrdersCount()).isEqualTo(0);
        assertThat(table.getStatusText()).isEqualTo("已入座·选菜中 (0单)");

        verify(storeTableMapper, never()).updateById(any());
    }

    @Test
    void enforceTableActiveConsistency_healsExpiredEmptySessionAfter15Minutes() {
        StoreTable occupiedTable = new StoreTable();
        occupiedTable.setId(2L);
        occupiedTable.setStoreId(1L);
        occupiedTable.setTableNumber("A02");
        occupiedTable.setStatus(1);
        occupiedTable.setCurrentSessionId("sess_abandoned_002");

        DiningSession abandonedSession = new DiningSession();
        abandonedSession.setId("sess_abandoned_002");
        abandonedSession.setStatus("ACTIVE");
        abandonedSession.setCreateTime(java.time.LocalDateTime.now().minusMinutes(20));

        when(storeTableMapper.selectList(any())).thenReturn(List.of(occupiedTable));
        when(diningSessionMapper.selectById("sess_abandoned_002")).thenReturn(abandonedSession);

        List<TableDTO> result = tableService.listTables(1L);

        assertThat(result).hasSize(1);
        TableDTO table = result.get(0);
        assertThat(table.getTableNumber()).isEqualTo("A02");
        assertThat(table.getStatus()).isEqualTo(0);
        assertThat(table.getCurrentSessionId()).isNull();
        assertThat(table.getStatusText()).isEqualTo("空闲");

        verify(diningSessionMapper).updateById(abandonedSession);
        assertThat(abandonedSession.getStatus()).isEqualTo("CANCELLED");

        ArgumentCaptor<StoreTable> tableCaptor = ArgumentCaptor.forClass(StoreTable.class);
        verify(storeTableMapper).updateById(tableCaptor.capture());
        assertThat(tableCaptor.getValue().getStatus()).isEqualTo(0);
        assertThat(tableCaptor.getValue().getCurrentSessionId()).isNull();
    }

    @Test
    void enforceTableActiveConsistency_computesActiveOrdersCountAndStatusText() {
        StoreTable diningTable = new StoreTable();
        diningTable.setId(2L);
        diningTable.setStoreId(1L);
        diningTable.setTableNumber("A02");
        diningTable.setStatus(1);
        diningTable.setCurrentSessionId("sess_live_002");

        DiningSession session = new DiningSession();
        session.setId("sess_live_002");
        session.setStatus("ACTIVE");

        WaiterOrderDTO order1 = new WaiterOrderDTO();
        order1.setId(101L);
        order1.setTableNumber("A02");
        order1.setStatus("CONFIRMED");

        WaiterOrderDTO order2 = new WaiterOrderDTO();
        order2.setId(102L);
        order2.setTableNumber("A02");
        order2.setStatus("SERVED");

        when(storeTableMapper.selectList(any())).thenReturn(List.of(diningTable));
        when(waiterNotificationService.listOrders(1L, "PENDING", 200)).thenReturn(Collections.emptyList());
        when(waiterNotificationService.listOrders(1L, "CONFIRMED", 200)).thenReturn(List.of(order1));
        when(waiterNotificationService.listOrders(1L, "SERVED", 200)).thenReturn(List.of(order2));
        when(diningSessionMapper.selectById("sess_live_002")).thenReturn(session);

        List<TableDTO> result = tableService.listTables(1L);

        assertThat(result).hasSize(1);
        TableDTO table = result.get(0);
        assertThat(table.getTableNumber()).isEqualTo("A02");
        assertThat(table.getStatus()).isEqualTo(1);
        assertThat(table.getActiveOrdersCount()).isEqualTo(2);
        assertThat(table.getStatusText()).isEqualTo("就餐中 (2单)");
    }
}
