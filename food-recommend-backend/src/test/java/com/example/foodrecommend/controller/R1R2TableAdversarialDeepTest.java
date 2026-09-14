package com.example.foodrecommend.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.example.foodrecommend.common.BusinessException;
import com.example.foodrecommend.dto.TableDTO;
import com.example.foodrecommend.dto.TableSaveRequest;
import com.example.foodrecommend.entity.DiningSession;
import com.example.foodrecommend.entity.Store;
import com.example.foodrecommend.entity.StoreTable;
import com.example.foodrecommend.mapper.DiningSessionMapper;
import com.example.foodrecommend.mapper.StoreMapper;
import com.example.foodrecommend.mapper.StoreTableMapper;
import com.example.foodrecommend.service.impl.TableServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
public class R1R2TableAdversarialDeepTest {

    @Mock private StoreTableMapper storeTableMapper;
    @Mock private StoreMapper storeMapper;
    @Mock private DiningSessionMapper diningSessionMapper;

    @InjectMocks private TableServiceImpl tableService;

    @BeforeEach
    void setup() {
        Store store1 = new Store();
        store1.setId(1L);
        store1.setName("智味AI餐厅（总店）");
        lenient().when(storeMapper.selectById(1L)).thenReturn(store1);
        lenient().when(storeMapper.selectList(any())).thenReturn(List.of(store1));
    }

    // ==========================================
    // 1. Table Deletion Safety Tests
    // ==========================================

    @Test
    @DisplayName("Deletion Safety: Dining table (status=1) cannot be deleted even without active session ID")
    void deleteTable_diningStatusWithoutSession_blocked() {
        StoreTable table = new StoreTable();
        table.setId(10L);
        table.setStoreId(1L);
        table.setTableNumber("A10");
        table.setStatus(1); // 就餐中
        table.setCurrentSessionId(null);
        when(storeTableMapper.selectById(10L)).thenReturn(table);

        assertThatThrownBy(() -> tableService.deleteTable(10L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("就餐中的桌台不能删除，请先清台或完成结账");

        verify(storeTableMapper, never()).deleteById(anyLong());
    }

    @Test
    @DisplayName("Deletion Safety: Idle table (status=0) and cleaning table (status=2) can be safely deleted")
    void deleteTable_idleAndCleaning_succeeds() {
        // Status 0: Idle
        StoreTable idleTable = new StoreTable();
        idleTable.setId(20L);
        idleTable.setStatus(0);
        when(storeTableMapper.selectById(20L)).thenReturn(idleTable);

        tableService.deleteTable(20L);
        verify(storeTableMapper).deleteById(20L);

        // Status 2: Cleaning
        StoreTable cleanTable = new StoreTable();
        cleanTable.setId(21L);
        cleanTable.setStatus(2);
        when(storeTableMapper.selectById(21L)).thenReturn(cleanTable);

        tableService.deleteTable(21L);
        verify(storeTableMapper).deleteById(21L);
    }

    @Test
    @DisplayName("Deletion Safety: Deleting non-existent table throws BusinessException")
    void deleteTable_nonExistentTable_throwsBusinessException() {
        when(storeTableMapper.selectById(999L)).thenReturn(null);

        assertThatThrownBy(() -> tableService.deleteTable(999L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("桌位不存在");

        verify(storeTableMapper, never()).deleteById(999L);
    }

    // ==========================================
    // 2. Table Reset Idempotency Tests
    // ==========================================

    @Test
    @DisplayName("Reset Idempotency: Calling reset 10 times consecutively is strictly idempotent and safe")
    void resetTable_consecutiveTenCalls_idempotent() {
        StoreTable table = new StoreTable();
        table.setId(30L);
        table.setStoreId(1L);
        table.setTableNumber("A30");
        table.setStatus(1); // Initially dining
        table.setCurrentSessionId("sess_initial_30");

        when(storeTableMapper.selectById(30L)).thenReturn(table);

        // First call: cancels session and resets to 0
        TableDTO firstResult = tableService.resetTable(30L);
        assertThat(firstResult.getStatus()).isEqualTo(0);
        assertThat(firstResult.getCurrentSessionId()).isNull();
        assertThat(table.getStatus()).isEqualTo(0);
        assertThat(table.getCurrentSessionId()).isNull();
        verify(diningSessionMapper, times(1)).update(isNull(), any());

        // Subsequent 9 calls: table is already status=0, currentSessionId=null
        for (int i = 2; i <= 10; i++) {
            TableDTO nextResult = tableService.resetTable(30L);
            assertThat(nextResult.getStatus()).isEqualTo(0);
            assertThat(nextResult.getCurrentSessionId()).isNull();
        }

        // Session update should still only have occurred ONCE in total
        verify(diningSessionMapper, times(1)).update(isNull(), any());
        // Store table updateById called 10 times
        verify(storeTableMapper, times(10)).updateById(table);
    }

    @Test
    @DisplayName("Reset Idempotency: Table in cleaning status (status=2) resets cleanly to idle (status=0)")
    void resetTable_fromCleaningStatus_resetsToIdle() {
        StoreTable table = new StoreTable();
        table.setId(31L);
        table.setStoreId(1L);
        table.setTableNumber("A31");
        table.setStatus(2); // 待清理
        table.setCurrentSessionId(null);
        when(storeTableMapper.selectById(31L)).thenReturn(table);

        TableDTO result = tableService.resetTable(31L);
        assertThat(result.getStatus()).isEqualTo(0);
        assertThat(result.getCurrentSessionId()).isNull();
        verify(diningSessionMapper, never()).update(any(), any());
        verify(storeTableMapper).updateById(table);
    }

    @Test
    @DisplayName("Reset Idempotency: Resetting non-existent table throws BusinessException")
    void resetTable_nonExistent_throwsBusinessException() {
        when(storeTableMapper.selectById(888L)).thenReturn(null);

        assertThatThrownBy(() -> tableService.resetTable(888L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("桌位不存在");
    }

    // ==========================================
    // 3. Duplicate Table Number Validation Tests
    // ==========================================

    @Test
    @DisplayName("Duplicate Validation: Create duplicate table number in same store is blocked")
    void createTable_duplicateInSameStore_blocked() {
        when(storeTableMapper.selectCount(any())).thenReturn(1L);

        TableSaveRequest req = new TableSaveRequest();
        req.setStoreId(1L);
        req.setTableNumber("A01");

        assertThatThrownBy(() -> tableService.createTable(req))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("该门店已存在桌号: A01");

        verify(storeTableMapper, never()).insert(any(StoreTable.class));
    }

    @Test
    @DisplayName("Duplicate Validation: Create duplicate with leading/trailing spaces is trimmed and blocked")
    void createTable_duplicateWithWhitespace_trimmedAndBlocked() {
        when(storeTableMapper.selectCount(any())).thenReturn(1L);

        TableSaveRequest req = new TableSaveRequest();
        req.setStoreId(1L);
        req.setTableNumber("   A01   \t");

        assertThatThrownBy(() -> tableService.createTable(req))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("该门店已存在桌号: A01");

        verify(storeTableMapper, never()).insert(any(StoreTable.class));
    }

    @Test
    @DisplayName("Duplicate Validation: Create table trims spaces for new unique table")
    void createTable_uniqueWithWhitespace_trimmedAndInserted() {
        when(storeTableMapper.selectCount(any())).thenReturn(0L);
        ArgumentCaptor<StoreTable> captor = ArgumentCaptor.forClass(StoreTable.class);

        TableSaveRequest req = new TableSaveRequest();
        req.setStoreId(1L);
        req.setTableNumber("   VIP-888   ");

        tableService.createTable(req);
        verify(storeTableMapper).insert(captor.capture());
        assertThat(captor.getValue().getTableNumber()).isEqualTo("VIP-888");
    }

    @Test
    @DisplayName("Duplicate Validation: Cross-store allows identical table numbers")
    void createTable_crossStoreSameNumber_allowed() {
        Store store2 = new Store();
        store2.setId(2L);
        store2.setName("二号分店");
        when(storeMapper.selectById(2L)).thenReturn(store2);
        when(storeTableMapper.selectCount(any())).thenReturn(0L);

        TableSaveRequest req = new TableSaveRequest();
        req.setStoreId(2L);
        req.setTableNumber("A01"); // same number as store 1

        TableDTO dto = tableService.createTable(req);
        assertThat(dto.getStoreId()).isEqualTo(2L);
        assertThat(dto.getTableNumber()).isEqualTo("A01");
        verify(storeTableMapper).insert(any(StoreTable.class));
    }

    @Test
    @DisplayName("Duplicate Validation: Update table with same table number succeeds without duplicate error")
    void updateTable_sameNumber_doesNotTriggerDuplicateError() {
        StoreTable existing = new StoreTable();
        existing.setId(40L);
        existing.setStoreId(1L);
        existing.setTableNumber("A01");
        existing.setStatus(0);
        when(storeTableMapper.selectById(40L)).thenReturn(existing);

        TableSaveRequest req = new TableSaveRequest();
        req.setTableNumber("A01"); // same number
        req.setStatus(2);

        TableDTO updated = tableService.updateTable(40L, req);
        assertThat(updated.getTableNumber()).isEqualTo("A01");
        assertThat(updated.getStatus()).isEqualTo(2);
        // Verify selectCount was not even queried for duplicate check because tableNumber is identical
        verify(storeTableMapper, never()).selectCount(any());
        verify(storeTableMapper).updateById(existing);
    }

    @Test
    @DisplayName("Duplicate Validation: Update table to another existing table number in same store is blocked")
    void updateTable_toAnotherExistingNumber_blocked() {
        StoreTable table2 = new StoreTable();
        table2.setId(42L);
        table2.setStoreId(1L);
        table2.setTableNumber("A02");
        when(storeTableMapper.selectById(42L)).thenReturn(table2);
        when(storeTableMapper.selectCount(any())).thenReturn(1L); // "A01" exists on another table

        TableSaveRequest req = new TableSaveRequest();
        req.setTableNumber("A01");

        assertThatThrownBy(() -> tableService.updateTable(42L, req))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("该门店已存在桌号: A01");

        verify(storeTableMapper, never()).updateById(any(StoreTable.class));
    }

    @Test
    @DisplayName("Duplicate Validation: Update table to another table with spaces trims and blocks")
    void updateTable_toAnotherExistingNumberWithWhitespace_trimmedAndBlocked() {
        StoreTable table2 = new StoreTable();
        table2.setId(42L);
        table2.setStoreId(1L);
        table2.setTableNumber("A02");
        when(storeTableMapper.selectById(42L)).thenReturn(table2);
        when(storeTableMapper.selectCount(any())).thenReturn(1L);

        TableSaveRequest req = new TableSaveRequest();
        req.setTableNumber("   A01   ");

        assertThatThrownBy(() -> tableService.updateTable(42L, req))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("该门店已存在桌号: A01");

        verify(storeTableMapper, never()).updateById(any(StoreTable.class));
    }

    @Test
    @DisplayName("Duplicate Validation: Updating non-existent table throws BusinessException")
    void updateTable_nonExistentTable_throwsBusinessException() {
        when(storeTableMapper.selectById(777L)).thenReturn(null);

        TableSaveRequest req = new TableSaveRequest();
        req.setTableNumber("NewName");

        assertThatThrownBy(() -> tableService.updateTable(777L, req))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("桌位不存在");
    }
}
