package com.example.foodrecommend.service.impl;

import com.example.foodrecommend.dto.AbnormalTableClearRequest;
import com.example.foodrecommend.dto.AbnormalTableClearSummaryDTO;
import com.example.foodrecommend.dto.AbnormalTableClearVO;
import com.example.foodrecommend.dto.WaiterOrderDTO;
import com.example.foodrecommend.entity.AbnormalTableClearLog;
import com.example.foodrecommend.entity.DiningSession;
import com.example.foodrecommend.entity.StoreTable;
import com.example.foodrecommend.mapper.AbnormalTableClearLogMapper;
import com.example.foodrecommend.mapper.DiningSessionMapper;
import com.example.foodrecommend.mapper.StoreMapper;
import com.example.foodrecommend.mapper.StoreTableMapper;
import com.example.foodrecommend.service.WaiterNotificationService;
import com.example.foodrecommend.common.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AbnormalTableClearTest {

    @Mock private StoreTableMapper storeTableMapper;
    @Mock private StoreMapper storeMapper;
    @Mock private DiningSessionMapper diningSessionMapper;
    @Mock private AbnormalTableClearLogMapper abnormalTableClearLogMapper;
    @Mock private WaiterNotificationService waiterNotificationService;

    @InjectMocks private TableServiceImpl tableService;

    private StoreTable diningTable;

    @BeforeEach
    void setUp() {
        diningTable = new StoreTable();
        diningTable.setId(10L);
        diningTable.setStoreId(1L);
        diningTable.setTableNumber("A02");
        diningTable.setStatus(1); // 就餐中
        diningTable.setCurrentSessionId("sess_test_100");
    }

    @Test
    void abnormalClearTable_withActiveOrders_calculatesUnpaidAndReleasesTable() {
        when(storeTableMapper.selectById(10L)).thenReturn(diningTable);

        // Mock 2 orders: one CONFIRMED (¥88), one PENDING (¥42), one CANCELLED (¥50)
        WaiterOrderDTO o1 = new WaiterOrderDTO();
        o1.setStatus("CONFIRMED");
        o1.setTotalAmount(new BigDecimal("88.00"));

        WaiterOrderDTO o2 = new WaiterOrderDTO();
        o2.setStatus("PENDING");
        o2.setTotalAmount(new BigDecimal("42.00"));

        WaiterOrderDTO o3 = new WaiterOrderDTO();
        o3.setStatus("CANCELLED");
        o3.setTotalAmount(new BigDecimal("50.00"));

        when(waiterNotificationService.listOrdersBySessionId("sess_test_100"))
                .thenReturn(List.of(o1, o2, o3));

        when(diningSessionMapper.update(eq(null), any())).thenReturn(1);

        AbnormalTableClearRequest req = new AbnormalTableClearRequest();
        req.setReason("顾客跑单/漏买单");
        req.setRemark("顾客未结账悄悄离开");
        req.setWaiterId(2L);
        req.setWaiterName("服务员阿强");

        AbnormalTableClearVO vo = tableService.abnormalClearTable(10L, req);

        // 验证返回VO
        assertThat(vo).isNotNull();
        assertThat(vo.getTableId()).isEqualTo(10L);
        assertThat(vo.getTableNumber()).isEqualTo("A02");
        assertThat(vo.getTableStatus()).isEqualTo(0);
        assertThat(vo.getUnpaidAmount()).isEqualByComparingTo("130.00"); // 88 + 42, excluding cancelled 50
        assertThat(vo.getReason()).isEqualTo("顾客跑单/漏买单");
        assertThat(vo.getRemark()).isEqualTo("顾客未结账悄悄离开");

        // 验证餐桌重置
        assertThat(diningTable.getStatus()).isEqualTo(0);
        assertThat(diningTable.getCurrentSessionId()).isNull();
        verify(storeTableMapper).updateById(diningTable);

        // 验证会话置为 ABNORMAL_CLEARED
        verify(diningSessionMapper).update(eq(null), any());

        // 验证审计日志插入
        ArgumentCaptor<AbnormalTableClearLog> logCaptor = ArgumentCaptor.forClass(AbnormalTableClearLog.class);
        verify(abnormalTableClearLogMapper).insert(logCaptor.capture());
        AbnormalTableClearLog savedLog = logCaptor.getValue();
        assertThat(savedLog.getTableNumber()).isEqualTo("A02");
        assertThat(savedLog.getWaiterName()).isEqualTo("服务员阿强");
        assertThat(savedLog.getUnpaidAmount()).isEqualByComparingTo("130.00");
    }

    @Test
    void abnormalClearTable_idleTable_throwsBusinessException() {
        StoreTable idleTable = new StoreTable();
        idleTable.setId(11L);
        idleTable.setStoreId(1L);
        idleTable.setTableNumber("A03");
        idleTable.setStatus(0);
        idleTable.setCurrentSessionId(null);

        when(storeTableMapper.selectById(11L)).thenReturn(idleTable);

        AbnormalTableClearRequest req = new AbnormalTableClearRequest();
        req.setReason("系统测试/误占用");

        assertThatThrownBy(() -> tableService.abnormalClearTable(11L, req))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("餐桌当前处于空闲状态，无需异常清台");

        verify(abnormalTableClearLogMapper, never()).insert(any(AbnormalTableClearLog.class));
    }

    @Test
    void abnormalClearTable_concurrentConflict_throwsBusinessException() {
        when(storeTableMapper.selectById(10L)).thenReturn(diningTable);
        when(diningSessionMapper.update(eq(null), any())).thenReturn(0);

        AbnormalTableClearRequest req = new AbnormalTableClearRequest();
        req.setReason("顾客跑单/漏买单");

        assertThatThrownBy(() -> tableService.abnormalClearTable(10L, req))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("该餐桌已被清台或已结账");

        verify(abnormalTableClearLogMapper, never()).insert(any(AbnormalTableClearLog.class));
    }

    @Test
    void getAbnormalClearSummary_aggregatesTotalsAndDistribution() {
        AbnormalTableClearLog log1 = new AbnormalTableClearLog();
        log1.setId(1L);
        log1.setStoreId(1L);
        log1.setReason("顾客跑单/漏买单");
        log1.setUnpaidAmount(new BigDecimal("120.00"));
        log1.setCreatedAt(LocalDateTime.now());

        AbnormalTableClearLog log2 = new AbnormalTableClearLog();
        log2.setId(2L);
        log2.setStoreId(1L);
        log2.setReason("顾客跑单/漏买单");
        log2.setUnpaidAmount(new BigDecimal("80.00"));
        log2.setCreatedAt(LocalDateTime.now());

        AbnormalTableClearLog log3 = new AbnormalTableClearLog();
        log3.setId(3L);
        log3.setStoreId(1L);
        log3.setReason("系统测试/误占用");
        log3.setUnpaidAmount(BigDecimal.ZERO);
        log3.setCreatedAt(LocalDateTime.now());

        when(abnormalTableClearLogMapper.selectList(any())).thenReturn(List.of(log1, log2, log3));

        AbnormalTableClearSummaryDTO summary = tableService.getAbnormalClearSummary(1L, null, null);

        assertThat(summary.getTotalCount()).isEqualTo(3L);
        assertThat(summary.getTotalUnpaidAmount()).isEqualByComparingTo("200.00");
        assertThat(summary.getReasonDistribution().get("顾客跑单/漏买单")).isEqualTo(2L);
        assertThat(summary.getReasonDistribution().get("系统测试/误占用")).isEqualTo(1L);
    }

    @Test
    void repayByLogId_marksRepaidAndUpdatesLog() {
        AbnormalTableClearLog logRecord = new AbnormalTableClearLog();
        logRecord.setId(101L);
        logRecord.setStoreId(1L);
        logRecord.setSessionId("sess_repay_01");
        logRecord.setRepayStatus("UNPAID");
        logRecord.setUnpaidAmount(new BigDecimal("158.00"));
        logRecord.setRemark("跑单");

        when(abnormalTableClearLogMapper.selectById(101L)).thenReturn(logRecord);

        com.example.foodrecommend.dto.RepayAbnormalClearRequest req = new com.example.foodrecommend.dto.RepayAbnormalClearRequest();
        req.setAmount(new BigDecimal("158.00"));
        req.setChannel("OFFLINE_CASH");
        req.setOperator("店长张三");
        req.setRemark("顾客现场补交现金");

        AbnormalTableClearVO vo = tableService.repayByLogId(101L, req);

        assertThat(vo).isNotNull();
        assertThat(vo.getRepayStatus()).isEqualTo("REPAID");
        assertThat(logRecord.getRepayStatus()).isEqualTo("REPAID");
        assertThat(logRecord.getRepayChannel()).isEqualTo("OFFLINE_CASH");
        assertThat(logRecord.getRepayOperator()).isEqualTo("店长张三");
        assertThat(logRecord.getRepayAmount()).isEqualByComparingTo("158.00");
        assertThat(logRecord.getRemark()).contains("顾客现场补交现金");
        verify(abnormalTableClearLogMapper).updateById(logRecord);
    }

    @Test
    void repayBySessionId_marksRepaid() {
        AbnormalTableClearLog logRecord = new AbnormalTableClearLog();
        logRecord.setId(102L);
        logRecord.setStoreId(1L);
        logRecord.setSessionId("sess_online_02");
        logRecord.setRepayStatus("UNPAID");
        logRecord.setUnpaidAmount(new BigDecimal("99.00"));

        when(abnormalTableClearLogMapper.selectOne(any())).thenReturn(logRecord);

        DiningSession session = new DiningSession();
        session.setId("sess_online_02");
        session.setStatus("ABNORMAL_CLEARED");
        when(diningSessionMapper.selectById("sess_online_02")).thenReturn(session);

        com.example.foodrecommend.dto.RepayAbnormalClearRequest req = new com.example.foodrecommend.dto.RepayAbnormalClearRequest();
        req.setAmount(new BigDecimal("99.00"));
        req.setChannel("WECHAT_ONLINE");
        req.setOperator("顾客微信自主补缴");

        AbnormalTableClearVO vo = tableService.repayBySessionId("sess_online_02", req);

        assertThat(vo).isNotNull();
        assertThat(vo.getRepayStatus()).isEqualTo("REPAID");
        assertThat(logRecord.getRepayChannel()).isEqualTo("WECHAT_ONLINE");
        verify(abnormalTableClearLogMapper).updateById(logRecord);
        assertThat(session.getStatus()).isEqualTo("COMPLETED");
        verify(diningSessionMapper).updateById(session);
    }
}

