package com.example.foodrecommend.service;

import com.example.foodrecommend.dto.AbnormalTableClearRequest;
import com.example.foodrecommend.dto.AbnormalTableClearSummaryDTO;
import com.example.foodrecommend.dto.AbnormalTableClearVO;
import com.example.foodrecommend.dto.TableDTO;
import com.example.foodrecommend.dto.TableSaveRequest;
import com.example.foodrecommend.entity.AbnormalTableClearLog;
import com.example.foodrecommend.entity.Store;

import java.util.List;

public interface TableService {
    List<TableDTO> listTables(Long storeId);
    TableDTO getTable(Long id);
    TableDTO createTable(TableSaveRequest request);
    TableDTO updateTable(Long id, TableSaveRequest request);
    void deleteTable(Long id);
    TableDTO resetTable(Long id);
    TableDTO cleanTable(Long id);
    List<TableDTO> initDefaultTables(Long storeId);
    List<Store> listStores();

    AbnormalTableClearVO abnormalClearTable(Long tableId, AbnormalTableClearRequest request);
    List<AbnormalTableClearLog> listAbnormalClearLogs(Long storeId, String startTime, String endTime);
    AbnormalTableClearSummaryDTO getAbnormalClearSummary(Long storeId, String startTime, String endTime);
    AbnormalTableClearVO repayBySessionId(String sessionId, com.example.foodrecommend.dto.RepayAbnormalClearRequest request);
    AbnormalTableClearVO repayByOrderId(Long orderId, com.example.foodrecommend.dto.RepayAbnormalClearRequest request);
    AbnormalTableClearVO repayByLogId(Long logId, com.example.foodrecommend.dto.RepayAbnormalClearRequest request);
}
