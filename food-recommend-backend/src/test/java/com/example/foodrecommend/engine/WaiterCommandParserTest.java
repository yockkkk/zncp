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

    @Test
    @DisplayName("解析清洁完成清台指令：A02完成清台 -> CLEAN_TABLE")
    void testParseCleanTable() {
        WaiterCommandParser.ParsedCommand cmd = parser.parse(1L, "A02完成清台");
        assertEquals("CLEAN_TABLE", cmd.getIntent());
        assertEquals(2L, cmd.getTableId());
        assertEquals("A02", cmd.getTableNumber());
    }

    @Test
    @DisplayName("解析单桌详情洞察指令：查看3号桌状态 -> QUERY_TABLE_DETAIL")
    void testParseQueryTableDetail() {
        WaiterCommandParser.ParsedCommand cmd = parser.parse(1L, "查看3号桌状态");
        assertEquals("QUERY_TABLE_DETAIL", cmd.getIntent());
        assertEquals(3L, cmd.getTableId());
        assertEquals("A03", cmd.getTableNumber());
    }

    @Test
    @DisplayName("解析出餐订单列表查询：查看所有待制作订单 -> QUERY_ORDERS")
    void testParseQueryOrders() {
        WaiterCommandParser.ParsedCommand cmd = parser.parse(1L, "查看所有待制作订单");
        assertEquals("QUERY_ORDERS", cmd.getIntent());
    }

    @Test
    @DisplayName("解析服务员业绩查询：查看我的出餐业绩 -> QUERY_PERFORMANCE")
    void testParseQueryPerformance() {
        WaiterCommandParser.ParsedCommand cmd = parser.parse(1L, "查看我的出餐业绩");
        assertEquals("QUERY_PERFORMANCE", cmd.getIntent());
    }

    @Test
    @DisplayName("模糊指令多轮追问：换桌未指定桌号 -> CLARIFICATION_NEEDED")
    void testParseClarificationNeeded() {
        WaiterCommandParser.ParsedCommand cmd = parser.parse(1L, "帮我换桌");
        assertEquals("CLARIFICATION_NEEDED", cmd.getIntent());
        assertNotNull(cmd.getClarifyPrompt());
        assertTrue(cmd.getClarifyPrompt().contains("未能识别完整的换桌桌号"));
    }

    @Test
    @DisplayName("越界与越权指令拦截：修改菜品价格 -> OUT_OF_SCOPE_FALLBACK")
    void testParseOutOfScopeFallback() {
        WaiterCommandParser.ParsedCommand cmd = parser.parse(1L, "帮我修改菜品价格");
        assertEquals("OUT_OF_SCOPE_FALLBACK", cmd.getIntent());
    }

    @Test
    @DisplayName("Feature 10: 解析3号桌的小炒肉已上桌 -> DISH_STATUS_UPDATE SERVED")
    void testParseDishStatusServed() {
        WaiterCommandParser.ParsedCommand cmd = parser.parse(1L, "3号桌的小炒肉已上桌");
        assertEquals("DISH_STATUS_UPDATE", cmd.getIntent());
        assertEquals("A03", cmd.getTableNumber());
        assertEquals(3L, cmd.getTableId());
        assertEquals("小炒肉", cmd.getDishName());
        assertEquals("SERVED", cmd.getTargetDishStatus());
    }

    @Test
    @DisplayName("Feature 10: 解析A01的剁椒鱼头已出餐 -> DISH_STATUS_UPDATE READY")
    void testParseDishStatusReady() {
        WaiterCommandParser.ParsedCommand cmd = parser.parse(1L, "A01的剁椒鱼头已出餐");
        assertEquals("DISH_STATUS_UPDATE", cmd.getIntent());
        assertEquals("A01", cmd.getTableNumber());
        assertEquals("剁椒鱼头", cmd.getDishName());
        assertEquals("READY", cmd.getTargetDishStatus());
    }

    @Test
    @DisplayName("Feature 10: 解析2号桌牛肉制作中 -> DISH_STATUS_UPDATE COOKING")
    void testParseDishStatusCooking() {
        WaiterCommandParser.ParsedCommand cmd = parser.parse(1L, "2号桌牛肉制作中");
        assertEquals("DISH_STATUS_UPDATE", cmd.getIntent());
        assertEquals("A02", cmd.getTableNumber());
        assertEquals(2L, cmd.getTableId());
        assertEquals("牛肉", cmd.getDishName());
        assertEquals("COOKING", cmd.getTargetDishStatus());
    }

    @Test
    @DisplayName("Feature 10: 解析5号桌退菜红烧肉 -> DISH_STATUS_UPDATE RETURNED")
    void testParseDishStatusReturned() {
        WaiterCommandParser.ParsedCommand cmd = parser.parse(1L, "5号桌退菜红烧肉");
        assertEquals("DISH_STATUS_UPDATE", cmd.getIntent());
        assertEquals("A05", cmd.getTableNumber());
        assertEquals(5L, cmd.getTableId());
        assertEquals("红烧肉", cmd.getDishName());
        assertEquals("RETURNED", cmd.getTargetDishStatus());
    }

    @Test
    @DisplayName("Feature 10: 解析模糊退菜未提供菜品 -> CLARIFICATION_NEEDED")
    void testParseDishStatusClarificationNeeded() {
        WaiterCommandParser.ParsedCommand cmd = parser.parse(1L, "退菜");
        assertEquals("CLARIFICATION_NEEDED", cmd.getIntent());
        assertTrue(cmd.getClarifyPrompt().contains("未能识别退菜的桌号与菜品"));
    }
}
