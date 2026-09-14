package com.example.foodrecommend.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.foodrecommend.dto.TableDTO;
import com.example.foodrecommend.entity.DiningSession;
import com.example.foodrecommend.entity.Store;
import com.example.foodrecommend.entity.StoreTable;
import com.example.foodrecommend.mapper.DiningSessionMapper;
import com.example.foodrecommend.mapper.StoreMapper;
import com.example.foodrecommend.mapper.StoreTableMapper;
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

    @InjectMocks private TableServiceImpl tableService;

    @BeforeEach
    void setupStore() {
        Store store = new Store();
        store.setId(1L);
        store.setName("智味AI餐厅（总店）");
        lenient().when(storeMapper.selectById(1L)).thenReturn(store);
        lenient().when(storeMapper.selectList(any())).thenReturn(List.of(store));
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
}
