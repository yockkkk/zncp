package com.example.foodrecommend.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.example.foodrecommend.common.BusinessException;
import com.example.foodrecommend.dto.*;
import com.example.foodrecommend.entity.AbnormalTableClearLog;
import com.example.foodrecommend.entity.DiningSession;
import com.example.foodrecommend.entity.Store;
import com.example.foodrecommend.entity.StoreTable;
import com.example.foodrecommend.mapper.AbnormalTableClearLogMapper;
import com.example.foodrecommend.mapper.DiningSessionMapper;
import com.example.foodrecommend.mapper.StoreMapper;
import com.example.foodrecommend.mapper.StoreTableMapper;
import com.example.foodrecommend.entity.DiningSessionMember;
import com.example.foodrecommend.mapper.DiningSessionMemberMapper;
import com.example.foodrecommend.security.PrivacyCryptoService;
import com.example.foodrecommend.service.TableService;
import com.example.foodrecommend.service.WaiterNotificationService;
import com.example.foodrecommend.entity.WaiterNotificationEvent;
import com.example.foodrecommend.mapper.WaiterNotificationEventMapper;
import com.example.foodrecommend.entity.User;
import com.example.foodrecommend.mapper.UserMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
public class TableServiceImpl implements TableService {

    private final StoreTableMapper storeTableMapper;
    private final StoreMapper storeMapper;
    private final DiningSessionMapper diningSessionMapper;
    private AbnormalTableClearLogMapper abnormalTableClearLogMapper;
    private WaiterNotificationService waiterNotificationService;
    private DiningSessionMemberMapper diningSessionMemberMapper;
    private PrivacyCryptoService privacyCryptoService;

    @Autowired(required = false)
    private UserMapper userMapper;

    @Autowired(required = false)
    private WaiterNotificationEventMapper waiterNotificationEventMapper;

    @Autowired(required = false)
    private ObjectMapper objectMapper;

    @Autowired
    public TableServiceImpl(StoreTableMapper storeTableMapper,
                            StoreMapper storeMapper,
                            DiningSessionMapper diningSessionMapper,
                            @Autowired(required = false) AbnormalTableClearLogMapper abnormalTableClearLogMapper,
                            @Autowired(required = false) WaiterNotificationService waiterNotificationService,
                            @Autowired(required = false) DiningSessionMemberMapper diningSessionMemberMapper,
                            @Autowired(required = false) PrivacyCryptoService privacyCryptoService) {
        this.storeTableMapper = storeTableMapper;
        this.storeMapper = storeMapper;
        this.diningSessionMapper = diningSessionMapper;
        this.abnormalTableClearLogMapper = abnormalTableClearLogMapper;
        this.waiterNotificationService = waiterNotificationService;
        this.diningSessionMemberMapper = diningSessionMemberMapper;
        this.privacyCryptoService = privacyCryptoService;
    }

    public TableServiceImpl(StoreTableMapper storeTableMapper,
                            StoreMapper storeMapper,
                            DiningSessionMapper diningSessionMapper,
                            AbnormalTableClearLogMapper abnormalTableClearLogMapper,
                            WaiterNotificationService waiterNotificationService) {
        this(storeTableMapper, storeMapper, diningSessionMapper, abnormalTableClearLogMapper, waiterNotificationService, null, null);
    }

    public TableServiceImpl(StoreTableMapper storeTableMapper,
                            StoreMapper storeMapper,
                            DiningSessionMapper diningSessionMapper) {
        this(storeTableMapper, storeMapper, diningSessionMapper, null, null, null, null);
    }



    @Override
    public List<TableDTO> listTables(Long storeId) {
        Long targetStoreId = storeId != null ? storeId : 1L;
        List<StoreTable> tables = storeTableMapper.selectList(
                new LambdaQueryWrapper<StoreTable>()
                        .eq(StoreTable::getStoreId, targetStoreId)
                        .orderByAsc(StoreTable::getId)
        );
        if (tables.isEmpty()) {
            return Collections.emptyList();
        }

        Map<Long, String> storeNames = getStoreNameMap();
        List<TableDTO> dtos = tables.stream().map(t -> toDTO(t, storeNames)).collect(Collectors.toList());
        enforceTableActiveConsistency(dtos, tables, targetStoreId);
        return dtos;
    }

    @Override
    public TableDTO getTable(Long id) {
        StoreTable table = storeTableMapper.selectById(id);
        if (table == null) {
            throw new BusinessException("桌位不存在");
        }
        TableDTO dto = toDTO(table, getStoreNameMap());
        enforceTableActiveConsistency(List.of(dto), List.of(table), table.getStoreId());
        return dto;
    }

    @Override
    @Transactional
    public TableDTO createTable(TableSaveRequest request) {
        Long storeId = request.getStoreId() != null ? request.getStoreId() : 1L;
        String tableNumber = request.getTableNumber().trim();

        // 检查桌号是否重复
        Long count = storeTableMapper.selectCount(
                new LambdaQueryWrapper<StoreTable>()
                        .eq(StoreTable::getStoreId, storeId)
                        .eq(StoreTable::getTableNumber, tableNumber)
        );
        if (count != null && count > 0) {
            throw new BusinessException("该门店已存在桌号: " + tableNumber);
        }

        // 确保门店存在
        ensureStoreExists(storeId);

        StoreTable table = new StoreTable();
        table.setStoreId(storeId);
        table.setTableNumber(tableNumber);
        table.setStatus(request.getStatus() != null ? request.getStatus() : 0);
        table.setCreateTime(LocalDateTime.now());
        storeTableMapper.insert(table);

        log.info("创建桌位成功: storeId={}, tableNumber={}, id={}", storeId, tableNumber, table.getId());
        return toDTO(table, getStoreNameMap());
    }

    @Override
    @Transactional
    public TableDTO updateTable(Long id, TableSaveRequest request) {
        StoreTable table = storeTableMapper.selectById(id);
        if (table == null) {
            throw new BusinessException("桌位不存在");
        }

        String tableNumber = request.getTableNumber() != null ? request.getTableNumber().trim() : null;
        if (tableNumber != null && !tableNumber.isEmpty() && !tableNumber.equals(table.getTableNumber())) {
            Long count = storeTableMapper.selectCount(
                    new LambdaQueryWrapper<StoreTable>()
                            .eq(StoreTable::getStoreId, table.getStoreId())
                            .eq(StoreTable::getTableNumber, tableNumber)
                            .ne(StoreTable::getId, id)
            );
            if (count != null && count > 0) {
                throw new BusinessException("该门店已存在桌号: " + tableNumber);
            }
            table.setTableNumber(tableNumber);
        }

        if (request.getStatus() != null) {
            table.setStatus(request.getStatus());
            if (request.getStatus() == 0) {
                table.setCurrentSessionId(null);
            }
        }

        storeTableMapper.updateById(table);
        return toDTO(table, getStoreNameMap());
    }

    @Override
    @Transactional
    public void deleteTable(Long id) {
        StoreTable table = storeTableMapper.selectById(id);
        if (table == null) {
            throw new BusinessException("桌位不存在");
        }
        if (table.getStatus() != null && table.getStatus() == 1) {
            throw new BusinessException("就餐中的桌台不能删除，请先清台或完成结账");
        }
        storeTableMapper.deleteById(id);
        log.info("删除桌位成功: id={}, tableNumber={}", id, table.getTableNumber());
    }

    @Override
    @Transactional
    public TableDTO resetTable(Long id) {
        StoreTable table = storeTableMapper.selectById(id);
        if (table == null) {
            throw new BusinessException("桌位不存在");
        }

        // 如果关联了就餐会话，将会话置为结束并取消未结订单
        if (table.getCurrentSessionId() != null) {
            diningSessionMapper.update(null, new UpdateWrapper<DiningSession>()
                    .eq("id", table.getCurrentSessionId())
                    .set("status", "CANCELLED"));
            if (waiterNotificationService != null) {
                try {
                    List<WaiterOrderDTO> orders = waiterNotificationService.listOrdersBySessionId(table.getCurrentSessionId());
                    if (orders != null) {
                        for (WaiterOrderDTO o : orders) {
                            if ("PENDING".equalsIgnoreCase(o.getStatus()) || "CONFIRMED".equalsIgnoreCase(o.getStatus()) || "SERVED".equalsIgnoreCase(o.getStatus())) {
                                waiterNotificationService.updateOrderStatus(o.getId(), "CANCELLED", null);
                            }
                        }
                    }
                } catch (Exception e) {
                    log.warn("重置桌台取消未结订单异常: {}", e.getMessage());
                }
            }
        }

        table.setStatus(0); // 空闲
        table.setCurrentSessionId(null);
        storeTableMapper.updateById(table);

        log.info("桌位重置为空闲状态: id={}, tableNumber={}", id, table.getTableNumber());
        return toDTO(table, getStoreNameMap());
    }

    @Override
    @Transactional
    public TableDTO cleanTable(Long id) {
        StoreTable table = storeTableMapper.selectById(id);
        if (table == null) {
            throw new BusinessException("桌位不存在");
        }

        String sessionId = table.getCurrentSessionId();
        if (sessionId != null && !sessionId.isEmpty()) {
            if (waiterNotificationService != null) {
                try {
                    List<WaiterOrderDTO> orders = waiterNotificationService.listOrdersBySessionId(sessionId);
                    if (orders != null) {
                        for (WaiterOrderDTO o : orders) {
                            if ("SERVED".equalsIgnoreCase(o.getStatus())) {
                                waiterNotificationService.updateOrderStatus(o.getId(), "COMPLETED", null);
                            } else if ("CONFIRMED".equalsIgnoreCase(o.getStatus())) {
                                waiterNotificationService.updateOrderStatus(o.getId(), "SERVED", null);
                                waiterNotificationService.updateOrderStatus(o.getId(), "COMPLETED", null);
                            } else if ("PENDING".equalsIgnoreCase(o.getStatus())) {
                                waiterNotificationService.updateOrderStatus(o.getId(), "CANCELLED", null);
                            }
                        }
                    }
                } catch (Exception e) {
                    log.warn("清台自动流转订单至 COMPLETED 异常: {}", e.getMessage());
                }
            }
            try {
                diningSessionMapper.update(null, new UpdateWrapper<DiningSession>()
                        .eq("id", sessionId)
                        .set("status", "COMPLETED"));
            } catch (Exception e) {
                log.warn("清台更新会话为 COMPLETED 异常: {}", e.getMessage());
            }
        } else {
            try {
                DiningSession recentSession = diningSessionMapper.selectOne(
                        new LambdaQueryWrapper<DiningSession>()
                                .eq(DiningSession::getTableId, table.getId())
                                .orderByDesc(DiningSession::getCreateTime)
                                .last("LIMIT 1"));
                if (recentSession != null) {
                    if (waiterNotificationService != null) {
                        List<WaiterOrderDTO> orders = waiterNotificationService.listOrdersBySessionId(recentSession.getId());
                        if (orders != null) {
                            for (WaiterOrderDTO o : orders) {
                                if ("SERVED".equalsIgnoreCase(o.getStatus())) {
                                    waiterNotificationService.updateOrderStatus(o.getId(), "COMPLETED", null);
                                } else if ("CONFIRMED".equalsIgnoreCase(o.getStatus())) {
                                    waiterNotificationService.updateOrderStatus(o.getId(), "SERVED", null);
                                    waiterNotificationService.updateOrderStatus(o.getId(), "COMPLETED", null);
                                } else if ("PENDING".equalsIgnoreCase(o.getStatus())) {
                                    waiterNotificationService.updateOrderStatus(o.getId(), "CANCELLED", null);
                                }
                            }
                        }
                    }
                    diningSessionMapper.update(null, new UpdateWrapper<DiningSession>()
                            .eq("id", recentSession.getId())
                            .set("status", "COMPLETED"));
                }
            } catch (Exception e) {
                log.warn("清台兜底更新订单至 COMPLETED 异常: {}", e.getMessage());
            }
        }

        table.setStatus(0); // 恢复空闲
        table.setCurrentSessionId(null);
        storeTableMapper.updateById(table);

        log.info("桌位完成清台，恢复空闲状态: id={}, tableNumber={}", id, table.getTableNumber());
        return toDTO(table, getStoreNameMap());
    }

    @Override
    @Transactional
    public List<TableDTO> initDefaultTables(Long storeId) {
        Long targetStoreId = storeId != null ? storeId : 1L;
        ensureStoreExists(targetStoreId);

        Long count = storeTableMapper.selectCount(
                new LambdaQueryWrapper<StoreTable>().eq(StoreTable::getStoreId, targetStoreId)
        );
        if (count != null && count > 0) {
            throw new BusinessException("当前门店已有桌台，无需重复初始化");
        }

        List<String> defaultNumbers = List.of("A01", "A02", "A03", "A04", "A05", "A06", "V01");
        for (String num : defaultNumbers) {
            StoreTable table = new StoreTable();
            table.setStoreId(targetStoreId);
            table.setTableNumber(num);
            table.setStatus(0);
            table.setCreateTime(LocalDateTime.now());
            storeTableMapper.insert(table);
        }

        log.info("完成门店 {} 初始桌台生成", targetStoreId);
        return listTables(targetStoreId);
    }

    @Override
    public List<Store> listStores() {
        List<Store> stores = storeMapper.selectList(new LambdaQueryWrapper<Store>().orderByAsc(Store::getId));
        if (stores.isEmpty()) {
            Store defaultStore = new Store();
            defaultStore.setId(1L);
            defaultStore.setMerchantId(1L);
            defaultStore.setName("智味AI餐厅（总店）");
            defaultStore.setAddress("科技园区智味大厦A座1楼");
            defaultStore.setPhone("010-88888888");
            defaultStore.setStatus(1);
            defaultStore.setCreateTime(LocalDateTime.now());
            storeMapper.insert(defaultStore);
            stores = List.of(defaultStore);
        }
        return stores;
    }

    private void ensureStoreExists(Long storeId) {
        Store store = storeMapper.selectById(storeId);
        if (store == null) {
            store = new Store();
            store.setId(storeId);
            store.setMerchantId(1L);
            store.setName("智味AI餐厅（总店）");
            store.setAddress("科技园区智味大厦A座1楼");
            store.setPhone("010-88888888");
            store.setStatus(1);
            store.setCreateTime(LocalDateTime.now());
            storeMapper.insert(store);
        }
    }

    private Map<Long, String> getStoreNameMap() {
        return storeMapper.selectList(null).stream()
                .collect(Collectors.toMap(Store::getId, Store::getName, (a, b) -> a));
    }

    private TableDTO toDTO(StoreTable table, Map<Long, String> storeNames) {
        TableDTO dto = new TableDTO();
        dto.setId(table.getId());
        dto.setStoreId(table.getStoreId());
        dto.setStoreName(storeNames.getOrDefault(table.getStoreId(), "智味AI餐厅"));
        dto.setTableNumber(table.getTableNumber());
        dto.setStatus(table.getStatus() != null ? table.getStatus() : 0);
        dto.setCurrentSessionId(table.getCurrentSessionId());
        dto.setQrCodeUrl(table.getQrCodeUrl());
        dto.setCreateTime(table.getCreateTime());
        dto.setMiniprogramPath("pages/dining/dining?storeId=" + table.getStoreId() + "&tableId=" + table.getId());
        dto.setMiniprogramQuery("storeId=" + table.getStoreId() + "&tableId=" + table.getId());
        if (dto.getStatus() == 0) {
            dto.setStatusText("空闲");
            dto.setActiveOrdersCount(0);
        } else if (dto.getStatus() == 2) {
            dto.setStatusText("待清理");
            dto.setActiveOrdersCount(0);
        } else {
            dto.setStatusText("就餐中");
            dto.setActiveOrdersCount(0);
        }
        if (table.getTableNumber() != null) {
            String num = table.getTableNumber().trim();
            if (num.startsWith("V")) dto.setName(num + " (VIP包厢)");
            else if ("A04".equalsIgnoreCase(num) || "A05".equalsIgnoreCase(num)) dto.setName(num + " (大厅六人桌)");
            else if ("A06".equalsIgnoreCase(num)) dto.setName(num + " (大厅二人桌)");
            else dto.setName(num + " (大厅四人桌)");
        }
        return dto;
    }

    @Override
    @Transactional
    public AbnormalTableClearVO abnormalClearTable(Long tableId, AbnormalTableClearRequest request) {
        StoreTable table = storeTableMapper.selectById(tableId);
        if (table == null) {
            throw new BusinessException("桌位不存在");
        }

        if (table.getStatus() == 0 && (table.getCurrentSessionId() == null || table.getCurrentSessionId().isEmpty())) {
            throw new BusinessException("餐桌当前处于空闲状态，无需异常清台");
        }

        BigDecimal unpaidAmount = BigDecimal.ZERO;
        String customerName = null;
        String customerPhone = null;
        String candidateOpenid = null;
        StringBuilder orderSummaryBuilder = new StringBuilder();

        // 如果存在关联就餐会话，计算未结金额并将会话置为 ABNORMAL_CLEARED
        String sessionId = table.getCurrentSessionId();
        if (sessionId != null && !sessionId.isEmpty()) {
            if (diningSessionMemberMapper != null) {
                try {
                    DiningSessionMember member = diningSessionMemberMapper.selectOne(
                            new LambdaQueryWrapper<DiningSessionMember>()
                                    .eq(DiningSessionMember::getSessionId, sessionId)
                                    .orderByAsc(DiningSessionMember::getId)
                                    .last("LIMIT 1"));
                    if (member != null) {
                        candidateOpenid = member.getOpenid();
                        if (member.getNickName() != null && !member.getNickName().trim().isEmpty()) {
                            customerName = member.getNickName().trim();
                        }
                        if (member.getPhone() != null && !member.getPhone().trim().isEmpty()) {
                            customerPhone = privacyCryptoService != null
                                    ? privacyCryptoService.decryptNullable(member.getPhone())
                                    : member.getPhone();
                        }
                    }
                } catch (Exception e) {
                    log.warn("获取就餐人信息异常: {}", e.getMessage());
                }
            }

            if (waiterNotificationService != null) {
                List<WaiterOrderDTO> orders = waiterNotificationService.listOrdersBySessionId(sessionId);
                if (orders != null) {
                    for (WaiterOrderDTO o : orders) {
                        if (candidateOpenid == null && o.getOpenid() != null && !o.getOpenid().trim().isEmpty()) {
                            candidateOpenid = o.getOpenid().trim();
                        }
                        if (o.getStatus() == null || !"CANCELLED".equalsIgnoreCase(o.getStatus())) {
                            if (o.getTotalAmount() != null) {
                                unpaidAmount = unpaidAmount.add(o.getTotalAmount());
                            }
                            if (o.getItems() != null && !o.getItems().isEmpty()) {
                                for (CustomerOrderItemDTO it : o.getItems()) {
                                    if (orderSummaryBuilder.length() > 0) {
                                        orderSummaryBuilder.append("；");
                                    }
                                    orderSummaryBuilder.append(it.getName() != null ? it.getName() : "菜品")
                                            .append(" x").append(it.getQuantity() != null ? it.getQuantity() : 1)
                                            .append(" (¥").append(it.getPrice() != null ? it.getPrice() : "0.00").append(")");
                                }
                            }
                        }

                        // 关键修复：收拢未结订单的终态，杜绝活动订单残留
                        if (o.getId() != null) {
                            try {
                                if ("PENDING".equalsIgnoreCase(o.getStatus())) {
                                    waiterNotificationService.updateOrderStatus(o.getId(), "CANCELLED", null);
                                } else if ("CONFIRMED".equalsIgnoreCase(o.getStatus()) || "SERVED".equalsIgnoreCase(o.getStatus())) {
                                    waiterNotificationService.updateOrderStatus(o.getId(), "COMPLETED", null);
                                }
                            } catch (Exception e) {
                                log.warn("异常清台收拢订单状态异常 orderId={}: {}", o.getId(), e.getMessage());
                            }
                        }
                    }
                }
            }

            // 二级/三级反查：若顾客姓名或手机号仍未登记，通过 openid 反查 User 登记信息
            if ((customerName == null || customerName.isEmpty() || customerPhone == null || customerPhone.isEmpty()) 
                    && candidateOpenid != null && userMapper != null) {
                try {
                    User user = userMapper.selectOne(new LambdaQueryWrapper<User>().eq(User::getOpenid, candidateOpenid).last("LIMIT 1"));
                    if (user != null) {
                        if (customerName == null || customerName.isEmpty()) {
                            String real = privacyCryptoService != null ? privacyCryptoService.decryptNullable(user.getRealName()) : user.getRealName();
                            if (real != null && !real.trim().isEmpty() && !"微信顾客".equals(real.trim())) {
                                customerName = real.trim();
                            } else if (user.getUsername() != null && !user.getUsername().trim().isEmpty()) {
                                customerName = user.getUsername().trim();
                            }
                        }
                        if (customerPhone == null || customerPhone.isEmpty()) {
                            String phone = privacyCryptoService != null ? privacyCryptoService.decryptNullable(user.getPhone()) : user.getPhone();
                            if (phone != null && !phone.trim().isEmpty()) {
                                customerPhone = phone.trim();
                            }
                        }
                    }
                } catch (Exception e) {
                    log.warn("反查User责任就餐人异常: {}", e.getMessage());
                }
            }

            // 四级格式化保底：即使无实名，也格式化为具体可追溯标识，绝不出现失控的“未登记顾客 -”
            if (customerName == null || customerName.trim().isEmpty()) {
                if (customerPhone != null && customerPhone.length() >= 7) {
                    customerName = "就餐顾客(" + customerPhone.substring(customerPhone.length() - 4) + ")";
                } else if (candidateOpenid != null && candidateOpenid.length() >= 4) {
                    customerName = "微信就餐人(" + candidateOpenid.substring(candidateOpenid.length() - 4) + ")";
                } else {
                    customerName = table.getTableNumber() + "号桌就餐人";
                }
            }
            if (customerPhone == null || customerPhone.trim().isEmpty()) {
                customerPhone = "现场未留电";
            }

            int updated = diningSessionMapper.update(null, new UpdateWrapper<DiningSession>()
                    .eq("id", sessionId)
                    .eq("status", "ACTIVE")
                    .set("status", "ABNORMAL_CLEARED"));
            if (updated != 1) {
                throw new BusinessException("该餐桌已被清台或已结账");
            }

            if (waiterNotificationEventMapper != null && objectMapper != null) {
                try {
                    List<WaiterNotificationEvent> sessionEvents = waiterNotificationEventMapper.selectList(
                            new LambdaQueryWrapper<WaiterNotificationEvent>()
                                    .eq(WaiterNotificationEvent::getSessionId, sessionId)
                                    .eq(WaiterNotificationEvent::getEventType, "CUSTOMER_ORDER"));
                    if (sessionEvents != null) {
                        for (WaiterNotificationEvent ev : sessionEvents) {
                            if (ev.getPayloadJson() != null) {
                                try {
                                    WaiterRecommendationEventDTO p = objectMapper.readValue(
                                            ev.getPayloadJson(), WaiterRecommendationEventDTO.class);
                                    p.setPaymentStatus("ABNORMAL_CLEARED");
                                    ev.setPayloadJson(objectMapper.writeValueAsString(p));
                                    waiterNotificationEventMapper.updateById(ev);
                                } catch (Exception ignored) {}
                            }
                        }
                    }
                } catch (Exception e) {
                    log.warn("异常清台同步更新订单支付状态异常: {}", e.getMessage());
                }
            }
        }

        // 释放桌台
        table.setStatus(0);
        table.setCurrentSessionId(null);
        storeTableMapper.updateById(table);

        // 插入异常清台审计日志
        AbnormalTableClearLog logRecord = new AbnormalTableClearLog();
        logRecord.setStoreId(table.getStoreId());
        logRecord.setTableId(table.getId());
        logRecord.setTableNumber(table.getTableNumber());
        logRecord.setSessionId(sessionId);
        logRecord.setCustomerName(customerName);
        logRecord.setCustomerPhone(customerPhone);
        logRecord.setOrderSummary(orderSummaryBuilder.length() > 0 ? orderSummaryBuilder.toString() : "无点餐明细");
        logRecord.setWaiterId(request != null ? request.getWaiterId() : null);
        logRecord.setWaiterName(request != null ? request.getWaiterName() : null);
        logRecord.setReason(request != null && request.getReason() != null ? request.getReason() : "顾客跑单/漏买单");
        logRecord.setRemark(request != null ? request.getRemark() : null);
        logRecord.setUnpaidAmount(unpaidAmount);
        logRecord.setRepayStatus("UNPAID");
        logRecord.setCreatedAt(LocalDateTime.now());
        if (abnormalTableClearLogMapper != null) {
            abnormalTableClearLogMapper.insert(logRecord);
        }

        log.warn("服务员发起异常清台: tableId={}, tableNumber={}, customerName={}, customerPhone={}, reason={}, unpaidAmount={}",
                tableId, table.getTableNumber(), logRecord.getCustomerName(), logRecord.getCustomerPhone(), logRecord.getReason(), unpaidAmount);

        AbnormalTableClearVO vo = toAbnormalClearVO(logRecord);
        vo.setTableStatus(0);
        return vo;
    }

    @Override
    @Transactional
    public AbnormalTableClearVO repayBySessionId(String sessionId, RepayAbnormalClearRequest request) {
        if (sessionId == null || sessionId.trim().isEmpty()) {
            throw new BusinessException("会话ID不能为空");
        }
        AbnormalTableClearLog logRecord = null;
        if (abnormalTableClearLogMapper != null) {
            logRecord = abnormalTableClearLogMapper.selectOne(
                    new LambdaQueryWrapper<AbnormalTableClearLog>()
                            .eq(AbnormalTableClearLog::getSessionId, sessionId.trim())
                            .orderByDesc(AbnormalTableClearLog::getId)
                            .last("LIMIT 1"));
        }
        if (logRecord == null) {
            throw new BusinessException("未找到与会话匹配的异常清台挂账记录");
        }
        return doRepay(logRecord, request);
    }

    @Override
    @Transactional
    public AbnormalTableClearVO repayByOrderId(Long orderId, RepayAbnormalClearRequest request) {
        if (orderId == null) {
            throw new BusinessException("订单ID不能为空");
        }
        String sid = null;
        if (waiterNotificationEventMapper != null) {
            WaiterNotificationEvent ev = waiterNotificationEventMapper.selectById(orderId);
            if (ev != null) {
                sid = ev.getSessionId();
                if ((sid == null || sid.isBlank()) && ev.getPayloadJson() != null && objectMapper != null) {
                    try {
                        WaiterRecommendationEventDTO payload = objectMapper.readValue(
                                ev.getPayloadJson(), WaiterRecommendationEventDTO.class);
                        if (payload != null && payload.getSessionId() != null) {
                            sid = payload.getSessionId();
                        }
                    } catch (Exception ignored) {}
                }
            }
        }
        if (sid == null || sid.isBlank()) {
            throw new BusinessException("未找到与订单 #" + orderId + " 关联的就餐会话");
        }
        return repayBySessionId(sid, request);
    }

    @Override
    @Transactional
    public AbnormalTableClearVO repayByLogId(Long logId, RepayAbnormalClearRequest request) {
        if (logId == null) {
            throw new BusinessException("异常清台记录ID不能为空");
        }
        AbnormalTableClearLog logRecord = abnormalTableClearLogMapper != null ? abnormalTableClearLogMapper.selectById(logId) : null;
        if (logRecord == null) {
            throw new BusinessException("未找到异常清台记录: " + logId);
        }
        return doRepay(logRecord, request);
    }

    private AbnormalTableClearVO doRepay(AbnormalTableClearLog logRecord, RepayAbnormalClearRequest request) {
        if ("REPAID".equalsIgnoreCase(logRecord.getRepayStatus())) {
            return toAbnormalClearVO(logRecord);
        }

        BigDecimal repayAmount = (request != null && request.getAmount() != null)
                ? request.getAmount()
                : (logRecord.getUnpaidAmount() != null ? logRecord.getUnpaidAmount() : BigDecimal.ZERO);
        String channel = (request != null && request.getChannel() != null && !request.getChannel().trim().isEmpty())
                ? request.getChannel().trim()
                : "WECHAT_ONLINE";
        String operator = (request != null && request.getOperator() != null && !request.getOperator().trim().isEmpty())
                ? request.getOperator().trim()
                : "顾客自主微信补缴";

        logRecord.setRepayStatus("REPAID");
        logRecord.setRepayTime(LocalDateTime.now());
        logRecord.setRepayChannel(channel);
        logRecord.setRepayOperator(operator);
        logRecord.setRepayAmount(repayAmount);
        if (request != null && request.getRemark() != null && !request.getRemark().trim().isEmpty()) {
            String oldRemark = logRecord.getRemark() != null ? logRecord.getRemark() : "";
            logRecord.setRemark((oldRemark + " [补缴核销备注: " + request.getRemark().trim() + "]").trim());
        }
        if (abnormalTableClearLogMapper != null) {
            abnormalTableClearLogMapper.updateById(logRecord);
        }

        // 1. 同步将关联就餐会话的状态更新为 COMPLETED，确保营业额与对账指标即刻转入实收
        if (logRecord.getSessionId() != null && diningSessionMapper != null) {
            try {
                DiningSession sess = diningSessionMapper.selectById(logRecord.getSessionId().trim());
                if (sess != null) {
                    sess.setStatus("COMPLETED");
                    diningSessionMapper.updateById(sess);
                }
            } catch (Exception e) {
                log.warn("补缴结账同步更新会话状态异常: {}", e.getMessage());
            }
        }

        // 2. 同步将该会话/订单的 paymentStatus 从 ABNORMAL_CLEARED 更新为 PAID，收拢终态为 COMPLETED
        if (logRecord.getSessionId() != null && waiterNotificationEventMapper != null && objectMapper != null) {
            try {
                String sid = logRecord.getSessionId().trim();
                List<WaiterNotificationEvent> sessionEvents = waiterNotificationEventMapper.selectList(
                        new LambdaQueryWrapper<WaiterNotificationEvent>()
                                .eq(WaiterNotificationEvent::getEventType, "CUSTOMER_ORDER")
                                .and(w -> w.eq(WaiterNotificationEvent::getSessionId, sid)
                                        .or().like(WaiterNotificationEvent::getPayloadJson, sid)));
                if (sessionEvents != null) {
                    for (WaiterNotificationEvent ev : sessionEvents) {
                        if (ev.getPayloadJson() != null) {
                            try {
                                WaiterRecommendationEventDTO p = objectMapper.readValue(
                                        ev.getPayloadJson(), WaiterRecommendationEventDTO.class);
                                p.setPaymentStatus("PAID");
                                p.setStatus("COMPLETED");
                                p.setPayMethod(channel.contains("WECHAT") ? "WECHAT" : "CASH");
                                p.setPaidTime(LocalDateTime.now().toString());
                                ev.setPayloadJson(objectMapper.writeValueAsString(p));
                                ev.setSessionId(sid);
                                if (ev.getStatus() == null || !"CANCELLED".equalsIgnoreCase(ev.getStatus())) {
                                    ev.setStatus("COMPLETED");
                                }
                                waiterNotificationEventMapper.updateById(ev);
                            } catch (Exception ignored) {}
                        }
                    }
                }
            } catch (Exception e) {
                log.warn("补缴结账同步更新订单状态异常: {}", e.getMessage());
            }
        }

        log.info("异常清台挂账补缴成功: logId={}, sessionId={}, table={}, repayAmount={}, channel={}, operator={}",
                logRecord.getId(), logRecord.getSessionId(), logRecord.getTableNumber(), repayAmount, channel, operator);

        return toAbnormalClearVO(logRecord);
    }

    private AbnormalTableClearVO toAbnormalClearVO(AbnormalTableClearLog logRecord) {
        AbnormalTableClearVO vo = new AbnormalTableClearVO();
        vo.setLogId(logRecord.getId());
        vo.setTableId(logRecord.getTableId());
        vo.setTableNumber(logRecord.getTableNumber());
        vo.setSessionId(logRecord.getSessionId());
        vo.setCustomerName(logRecord.getCustomerName());
        vo.setCustomerPhone(logRecord.getCustomerPhone());
        vo.setOrderSummary(logRecord.getOrderSummary());
        vo.setTableStatus(0);
        vo.setUnpaidAmount(logRecord.getUnpaidAmount());
        vo.setRepayStatus(logRecord.getRepayStatus());
        vo.setRepayTime(logRecord.getRepayTime());
        vo.setRepayChannel(logRecord.getRepayChannel());
        vo.setRepayOperator(logRecord.getRepayOperator());
        vo.setRepayAmount(logRecord.getRepayAmount());
        vo.setReason(logRecord.getReason());
        vo.setRemark(logRecord.getRemark());
        vo.setCreatedAt(logRecord.getCreatedAt());
        return vo;
    }

    @Override
    public List<AbnormalTableClearLog> listAbnormalClearLogs(Long storeId, String startTime, String endTime) {
        if (abnormalTableClearLogMapper == null) {
            return Collections.emptyList();
        }
        LambdaQueryWrapper<AbnormalTableClearLog> wrapper = new LambdaQueryWrapper<>();
        if (storeId != null) {
            wrapper.eq(AbnormalTableClearLog::getStoreId, storeId);
        }
        if (startTime != null && !startTime.trim().isEmpty()) {
            wrapper.ge(AbnormalTableClearLog::getCreatedAt, startTime.trim());
        }
        if (endTime != null && !endTime.trim().isEmpty()) {
            wrapper.le(AbnormalTableClearLog::getCreatedAt, endTime.trim());
        }
        wrapper.orderByDesc(AbnormalTableClearLog::getCreatedAt);
        return abnormalTableClearLogMapper.selectList(wrapper);
    }

    @Override
    public AbnormalTableClearSummaryDTO getAbnormalClearSummary(Long storeId, String startTime, String endTime) {
        List<AbnormalTableClearLog> logs = listAbnormalClearLogs(storeId, startTime, endTime);
        long totalCount = logs.size();
        BigDecimal totalAmount = BigDecimal.ZERO;
        BigDecimal repaidAmount = BigDecimal.ZERO;
        long repaidCount = 0L;
        long unpaidCount = 0L;
        Map<String, Long> distribution = new LinkedHashMap<>();

        for (AbnormalTableClearLog l : logs) {
            BigDecimal amt = l.getUnpaidAmount() != null ? l.getUnpaidAmount() : BigDecimal.ZERO;
            if ("REPAID".equalsIgnoreCase(l.getRepayStatus())) {
                repaidCount++;
                repaidAmount = repaidAmount.add(l.getRepayAmount() != null ? l.getRepayAmount() : amt);
            } else {
                unpaidCount++;
                totalAmount = totalAmount.add(amt);
            }
            String r = l.getReason() != null ? l.getReason() : "其他异常";
            distribution.put(r, distribution.getOrDefault(r, 0L) + 1L);
        }

        AbnormalTableClearSummaryDTO summary = new AbnormalTableClearSummaryDTO();
        summary.setTotalCount(totalCount);
        summary.setTotalUnpaidAmount(totalAmount);
        summary.setTotalRepaidAmount(repaidAmount);
        summary.setRepaidCount(repaidCount);
        summary.setUnpaidCount(unpaidCount);
        summary.setReasonDistribution(distribution);
        return summary;
    }

    private boolean isSessionExpired(DiningSession session) {
        if (session == null || session.getCreateTime() == null) {
            return false;
        }
        Duration duration = Duration.between(session.getCreateTime(), LocalDateTime.now());
        return duration.toMinutes() >= 15;
    }

    /**
     * 强一致性校验与动态纠正：杜绝“餐桌显示空闲，下方却有未完结活动单或活跃会话”的数据倒挂，
     * 以及“餐桌显示就餐中，但既无活跃会话又无活动订单”的幽灵就餐倒挂。
     * 同时支持对超过 15 分钟无任何点单的空开台会话进行自动过期回收，杜绝桌台被遗弃孤儿会话长期死锁。
     */
    private void enforceTableActiveConsistency(List<TableDTO> dtos, List<StoreTable> tables, Long storeId) {
        if (dtos == null || dtos.isEmpty()) {
            return;
        }
        Map<Long, StoreTable> tableMap = tables != null
                ? tables.stream().collect(Collectors.toMap(StoreTable::getId, t -> t, (a, b) -> a))
                : Collections.emptyMap();

        // 1. 获取活动订单（PENDING, CONFIRMED 与 SERVED）
        List<WaiterOrderDTO> activeOrders = new ArrayList<>();
        if (waiterNotificationService != null) {
            try {
                List<WaiterOrderDTO> pending = waiterNotificationService.listOrders(storeId, "PENDING", 200);
                if (pending != null) activeOrders.addAll(pending);
                List<WaiterOrderDTO> confirmed = waiterNotificationService.listOrders(storeId, "CONFIRMED", 200);
                if (confirmed != null) activeOrders.addAll(confirmed);
                List<WaiterOrderDTO> served = waiterNotificationService.listOrders(storeId, "SERVED", 200);
                if (served != null) activeOrders.addAll(served);
            } catch (Exception e) {
                log.warn("获取活动订单强一致校验异常: {}", e.getMessage());
            }
        }

        Map<String, List<WaiterOrderDTO>> ordersByTableNum = new HashMap<>();
        Map<Long, List<WaiterOrderDTO>> ordersByTableId = new HashMap<>();
        for (WaiterOrderDTO o : activeOrders) {
            // 关键过滤：已异常清台挂账或已取消的订单绝不计入活动订单，严防已清台桌台被误判倒挂而强制复活成就餐中
            if ("ABNORMAL_CLEARED".equalsIgnoreCase(o.getPaymentStatus()) || "CANCELLED".equalsIgnoreCase(o.getStatus())) {
                continue;
            }
            if (o.getSessionId() != null && diningSessionMapper != null) {
                try {
                    DiningSession ds = diningSessionMapper.selectById(o.getSessionId());
                    if (ds != null && !"ACTIVE".equalsIgnoreCase(ds.getStatus())) {
                        continue;
                    }
                } catch (Exception ignored) {}
            }
            if (o.getTableNumber() != null && !o.getTableNumber().trim().isEmpty()) {
                ordersByTableNum.computeIfAbsent(o.getTableNumber().trim(), k -> new ArrayList<>()).add(o);
            }
            if (o.getTableId() != null) {
                ordersByTableId.computeIfAbsent(o.getTableId(), k -> new ArrayList<>()).add(o);
            }
        }

        // 2. 遍历校验并修复倒挂状态与幽灵状态
        for (TableDTO dto : dtos) {
            String tableNum = dto.getTableNumber() != null ? dto.getTableNumber().trim() : null;
            List<WaiterOrderDTO> matchedOrders = new ArrayList<>();
            if (tableNum != null && ordersByTableNum.containsKey(tableNum)) {
                matchedOrders.addAll(ordersByTableNum.get(tableNum));
            }
            if (dto.getId() != null && ordersByTableId.containsKey(dto.getId())) {
                for (WaiterOrderDTO o : ordersByTableId.get(dto.getId())) {
                    if (!matchedOrders.contains(o)) {
                        matchedOrders.add(o);
                    }
                }
            }
            int activeOrdersCount = matchedOrders.size();
            WaiterOrderDTO firstOrder = matchedOrders.isEmpty() ? null : matchedOrders.get(0);

            // 正向修复：桌台显示空闲 (0)，但存在活动订单或活跃就餐会话
            if (dto.getStatus() == null || dto.getStatus() == 0) {
                if (firstOrder != null) {
                    log.warn("动态消除桌台状态倒挂: tableNumber={}, orderId={}, orderStatus={}, 强制空闲->就餐中(1)",
                            tableNum, firstOrder.getId(), firstOrder.getStatus());
                    dto.setStatus(1);
                    if ((dto.getCurrentSessionId() == null || dto.getCurrentSessionId().isEmpty()) && firstOrder.getSessionId() != null) {
                        dto.setCurrentSessionId(firstOrder.getSessionId());
                    }
                    StoreTable st = tableMap.get(dto.getId());
                    if (st != null) {
                        st.setStatus(1);
                        if ((st.getCurrentSessionId() == null || st.getCurrentSessionId().isEmpty()) && firstOrder.getSessionId() != null) {
                            st.setCurrentSessionId(firstOrder.getSessionId());
                        }
                        try {
                            storeTableMapper.updateById(st);
                        } catch (Exception e) {
                            log.warn("同步修复桌台状态至数据库异常: {}", e.getMessage());
                        }
                    }
                } else if (diningSessionMapper != null) {
                    try {
                        DiningSession activeSession = diningSessionMapper.selectOne(
                                new LambdaQueryWrapper<DiningSession>()
                                        .eq(DiningSession::getTableId, dto.getId())
                                        .eq(DiningSession::getStatus, "ACTIVE")
                                        .last("LIMIT 1"));
                        if (activeSession != null) {
                            if (isSessionExpired(activeSession)) {
                                log.info("清理空闲桌台关联的历史超时空会话: tableId={}, sessionId={}, createTime={}",
                                        dto.getId(), activeSession.getId(), activeSession.getCreateTime());
                                activeSession.setStatus("CANCELLED");
                                diningSessionMapper.updateById(activeSession);
                            } else {
                                log.warn("动态消除活跃会话倒挂: tableId={}, sessionId={}, 强制空闲->就餐中(1)",
                                        dto.getId(), activeSession.getId());
                                dto.setStatus(1);
                                dto.setCurrentSessionId(activeSession.getId());
                                StoreTable st = tableMap.get(dto.getId());
                                if (st != null) {
                                    st.setStatus(1);
                                    st.setCurrentSessionId(activeSession.getId());
                                    try {
                                        storeTableMapper.updateById(st);
                                    } catch (Exception e) {
                                        log.warn("同步修复桌台状态至数据库异常: {}", e.getMessage());
                                    }
                                }
                            }
                        }
                    } catch (Exception ignored) {
                    }
                }
            }

            // 逆向自愈（幽灵消除 Ghost Elimination）：桌台显示就餐中 (1)
            if (dto.getStatus() != null && dto.getStatus() == 1) {
                boolean hasActiveOrder = activeOrdersCount > 0;
                String currentSid = dto.getCurrentSessionId() != null ? dto.getCurrentSessionId().trim() : null;
                boolean hasActiveSession = false;

                if (diningSessionMapper != null) {
                    if (currentSid != null && !currentSid.isEmpty()) {
                        try {
                            DiningSession session = diningSessionMapper.selectById(currentSid);
                            if (session != null && "ACTIVE".equalsIgnoreCase(session.getStatus())) {
                                if (!hasActiveOrder && isSessionExpired(session)) {
                                    log.info("空开台无订单会话超时自动关闭: tableNumber={}, sessionId={}, createTime={}",
                                            tableNum, session.getId(), session.getCreateTime());
                                    session.setStatus("CANCELLED");
                                    diningSessionMapper.updateById(session);
                                } else {
                                    hasActiveSession = true;
                                }
                            }
                        } catch (Exception e) {
                            log.warn("查询桌台当前会话异常: {}", e.getMessage());
                        }
                    }

                    if (!hasActiveSession && dto.getId() != null) {
                        try {
                            DiningSession otherActive = diningSessionMapper.selectOne(
                                    new LambdaQueryWrapper<DiningSession>()
                                            .eq(DiningSession::getTableId, dto.getId())
                                            .eq(DiningSession::getStatus, "ACTIVE")
                                            .last("LIMIT 1"));
                            if (otherActive != null) {
                                if (!hasActiveOrder && isSessionExpired(otherActive)) {
                                    log.info("其他关联空开台会话超时自动关闭: tableId={}, sessionId={}",
                                            dto.getId(), otherActive.getId());
                                    otherActive.setStatus("CANCELLED");
                                    diningSessionMapper.updateById(otherActive);
                                } else {
                                    hasActiveSession = true;
                                    dto.setCurrentSessionId(otherActive.getId());
                                    StoreTable st = tableMap.get(dto.getId());
                                    if (st != null) {
                                        st.setCurrentSessionId(otherActive.getId());
                                        try {
                                            storeTableMapper.updateById(st);
                                        } catch (Exception e) {
                                            log.warn("同步修复桌台会话ID异常: {}", e.getMessage());
                                        }
                                    }
                                }
                            }
                        } catch (Exception ignored) {
                        }
                    }
                }

                // 若活跃会话与活动订单均不存在，则触发逆向自愈为 0
                if (!hasActiveOrder && !hasActiveSession) {
                    log.warn("动态消除幽灵就餐桌台倒挂: tableNumber={}, phantomSessionId={}, 强制就餐中(1)->空闲(0)",
                            tableNum, currentSid);
                    dto.setStatus(0);
                    dto.setCurrentSessionId(null);
                    dto.setStatusText("空闲");
                    dto.setActiveOrdersCount(0);
                    StoreTable st = tableMap.get(dto.getId());
                    if (st != null) {
                        st.setStatus(0);
                        st.setCurrentSessionId(null);
                        try {
                            storeTableMapper.updateById(st);
                        } catch (Exception e) {
                            log.warn("同步修复幽灵桌台状态至数据库异常: {}", e.getMessage());
                        }
                    }
                } else {
                    // 桌台合法维持就餐中 (1)
                    dto.setActiveOrdersCount(activeOrdersCount);
                    if (activeOrdersCount == 0) {
                        dto.setStatusText("已入座·选菜中 (0单)");
                    } else {
                        dto.setStatusText("就餐中 (" + activeOrdersCount + "单)");
                    }
                }
            } else if (dto.getStatus() == null || dto.getStatus() == 0) {
                dto.setStatus(0);
                dto.setStatusText("空闲");
                dto.setActiveOrdersCount(0);
            } else if (dto.getStatus() == 2) {
                dto.setStatusText("待清理");
                dto.setActiveOrdersCount(0);
            }
        }
    }
}
