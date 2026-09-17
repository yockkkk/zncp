package com.example.foodrecommend.engine;

import com.example.foodrecommend.entity.StoreTable;
import com.example.foodrecommend.mapper.StoreTableMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

class WaiterCommandParserTest {

    private WaiterCommandParser parser;
    private StoreTableMapper tableMapper;

    @BeforeEach
    void setUp() {
        tableMapper = Mockito.mock(StoreTableMapper.class);
        parser = new WaiterCommandParser(tableMapper);

        StoreTable t2 = new StoreTable();
        t2.setId(2L);
        t2.setTableNumber("A02");
        t2.setStatus(1);

        StoreTable t3 = new StoreTable();
        t3.setId(3L);
        t3.setTableNumber("A03");
        t3.setStatus(1);

        StoreTable t5 = new StoreTable();
        t5.setId(5L);
        t5.setTableNumber("A05");
        t5.setStatus(0);

        when(tableMapper.selectList(any())).thenReturn(List.of(t2, t3, t5));
    }

    @Test
    @DisplayName("解析待清台脏桌指令：帮我查看所有待清理的脏台桌位 -> FILTER_DIRTY_TABLES")
    void testParseDirtyTables() {
        WaiterCommandParser.ParsedCommand cmd = parser.parse(1L, "帮我查看所有待清理的脏台桌位");
        assertEquals("FILTER_DIRTY_TABLES", cmd.getIntent());
        assertEquals(2, cmd.getTargetStatus());
    }

    @Test
    @DisplayName("解析换桌指令：把2号桌换到5号桌 -> TABLE_TRANSFER 并对齐桌号与ID")
    void testParseTableTransfer() {
        WaiterCommandParser.ParsedCommand cmd = parser.parse(1L, "把2号桌换到5号桌");
        assertEquals("TABLE_TRANSFER", cmd.getIntent());
        assertEquals("A02", cmd.getFromTableNumber());
        assertEquals(2L, cmd.getFromTableId());
        assertEquals("A05", cmd.getToTableNumber());
        assertEquals(5L, cmd.getToTableId());
    }

    @Test
    @DisplayName("解析催单指令：催一下3号桌所有未上菜品 -> RUSH_TABLE_ORDERS 提取3号桌")
    void testParseRushOrder() {
        WaiterCommandParser.ParsedCommand cmd = parser.parse(1L, "催一下3号桌所有未上菜品");
        assertEquals("RUSH_TABLE_ORDERS", cmd.getIntent());
        assertEquals("A03", cmd.getTableNumber());
        assertEquals(3L, cmd.getTableId());
    }

    @Test
    @DisplayName("解析异常清台指令：审批A02异常清台 -> ABNORMAL_CLEAR 提取A02")
    void testParseAbnormalClear() {
        WaiterCommandParser.ParsedCommand cmd = parser.parse(1L, "审批A02异常清台");
        assertEquals("ABNORMAL_CLEAR", cmd.getIntent());
        assertEquals("A02", cmd.getTableNumber());
        assertEquals(2L, cmd.getTableId());
    }

    @Test
    @DisplayName("解析状态查询：查看所有就餐中桌位 -> QUERY_TABLES, targetStatus = 1")
    void testParseQueryTables() {
        WaiterCommandParser.ParsedCommand cmd = parser.parse(1L, "查看所有就餐中桌位");
        assertEquals("QUERY_TABLES", cmd.getIntent());
        assertEquals(1, cmd.getTargetStatus());
    }
}
