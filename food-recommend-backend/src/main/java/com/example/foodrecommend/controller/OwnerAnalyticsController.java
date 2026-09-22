package com.example.foodrecommend.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.foodrecommend.common.BusinessException;
import com.example.foodrecommend.common.Result;
import com.example.foodrecommend.dto.AnalyticsDTO;
import com.example.foodrecommend.entity.DiningSession;
import com.example.foodrecommend.entity.DiningSessionMember;
import com.example.foodrecommend.entity.Dish;
import com.example.foodrecommend.entity.RecommendationFeedback;
import com.example.foodrecommend.entity.RecommendationRecord;
import com.example.foodrecommend.entity.User;
import com.example.foodrecommend.entity.StoreTable;
import com.example.foodrecommend.mapper.DiningSessionMapper;
import com.example.foodrecommend.mapper.DiningSessionMemberMapper;
import com.example.foodrecommend.mapper.DishMapper;
import com.example.foodrecommend.mapper.RecommendationFeedbackMapper;
import com.example.foodrecommend.mapper.RecommendationRecordMapper;
import com.example.foodrecommend.mapper.StoreTableMapper;
import com.example.foodrecommend.mapper.UserMapper;
import com.example.foodrecommend.security.PrivacyCryptoService;
import com.example.foodrecommend.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 老板控制器：数据分析 + 员工管理 + 全部记录
 */
@Tag(name = "店主-管理", description = "数据概览、员工管理、全部推荐记录")
@RestController
@RequestMapping("/api/owner")
@PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
public class OwnerAnalyticsController {

    private final RecommendationRecordMapper recordMapper;
    private final RecommendationFeedbackMapper feedbackMapper;
    private final StoreTableMapper storeTableMapper;
    private final DishMapper dishMapper;
    private final UserMapper userMapper;
    private final UserService userService;
    private final com.example.foodrecommend.service.TableService tableService;
    private final DiningSessionMemberMapper diningSessionMemberMapper;
    private final PrivacyCryptoService privacyCryptoService;
    private final com.example.foodrecommend.service.WaiterNotificationService waiterNotificationService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private DiningSessionMapper diningSessionMapper;

    @org.springframework.beans.factory.annotation.Autowired
    public OwnerAnalyticsController(
            RecommendationRecordMapper recordMapper,
            RecommendationFeedbackMapper feedbackMapper,
            StoreTableMapper storeTableMapper,
            DishMapper dishMapper,
            UserMapper userMapper,
            UserService userService,
            com.example.foodrecommend.service.TableService tableService,
            DiningSessionMemberMapper diningSessionMemberMapper,
            PrivacyCryptoService privacyCryptoService,
            @org.springframework.lang.Nullable com.example.foodrecommend.service.WaiterNotificationService waiterNotificationService) {
        this.recordMapper = recordMapper;
        this.feedbackMapper = feedbackMapper;
        this.storeTableMapper = storeTableMapper;
        this.dishMapper = dishMapper;
        this.userMapper = userMapper;
        this.userService = userService;
        this.tableService = tableService;
        this.diningSessionMemberMapper = diningSessionMemberMapper;
        this.privacyCryptoService = privacyCryptoService;
        this.waiterNotificationService = waiterNotificationService;
    }

    public OwnerAnalyticsController(
            RecommendationRecordMapper recordMapper,
            RecommendationFeedbackMapper feedbackMapper,
            StoreTableMapper storeTableMapper,
            DishMapper dishMapper,
            UserMapper userMapper,
            UserService userService,
            com.example.foodrecommend.service.TableService tableService,
            DiningSessionMemberMapper diningSessionMemberMapper,
            PrivacyCryptoService privacyCryptoService) {
        this(recordMapper, feedbackMapper, storeTableMapper, dishMapper, userMapper, userService, tableService, diningSessionMemberMapper, privacyCryptoService, null);
    }

    /**
     * 数据概览
     */
    @Operation(summary = "数据概览", description = "获取推荐总数、采纳率、营业额、热门菜品、服务员表现与异常清台损失监控")
    @Transactional(readOnly = true)
    @GetMapping({"/analytics/overview", "/dashboard/overview", "/analytics/revenue-summary"})
    public Result<AnalyticsDTO> getOverview() {
        List<RecommendationRecord> allRecords = recordMapper.selectList(
                new LambdaQueryWrapper<RecommendationRecord>()
                        .orderByDesc(RecommendationRecord::getCreateTime)
                        .last("LIMIT 10000")
        );
        long totalRecs = allRecords.size();
        long adoptedCount = allRecords.stream()
                .filter(r -> r.getAdopted() != null && r.getAdopted() == 1)
                .count();
        double adoptionRate = totalRecs > 0 ? Math.round((double) adoptedCount / totalRecs * 1000.0) / 10.0 : 0.0;

        Long totalDishes = dishMapper.selectCount(null);

        // 活跃服务员数（按系统角色查询 WAITER）
        long activeWaiters = Optional.ofNullable(userMapper.selectCount(
                new LambdaQueryWrapper<User>().eq(User::getRole, "WAITER")
        )).orElse(0L);

        // 查所有菜品价格
        Map<Long, BigDecimal> dishPriceMap = Optional.ofNullable(dishMapper.selectList(null))
                .orElse(Collections.emptyList()).stream()
                .filter(d -> d.getId() != null)
                .collect(Collectors.toMap(Dish::getId, Dish::getPrice, (a, b) -> a));

        // 异常清台与跑单损失监控统计
        com.example.foodrecommend.dto.AbnormalTableClearSummaryDTO clearSummary = null;
        if (tableService != null) {
            try {
                clearSummary = tableService.getAbnormalClearSummary(null, null, null);
            } catch (Exception ignored) {}
        }
        long abnormalCount = clearSummary != null && clearSummary.getTotalCount() != null
                ? clearSummary.getTotalCount() : 0L;
        java.math.BigDecimal abnormalLoss = clearSummary != null && clearSummary.getTotalUnpaidAmount() != null
                ? clearSummary.getTotalUnpaidAmount() : java.math.BigDecimal.ZERO;
        Map<String, Long> reasonStats = clearSummary != null && clearSummary.getReasonDistribution() != null
                ? clearSummary.getReasonDistribution() : Collections.emptyMap();

        // 计算流水与营业额统计：权威对齐服务员端点单中心与全部订单事实源（只统计 SERVED/COMPLETED 出餐流水）
        List<com.example.foodrecommend.dto.WaiterOrderDTO> allOrders = waiterNotificationService != null
                ? waiterNotificationService.listOrders(1L, null, 2000)
                : Collections.emptyList();

        java.math.BigDecimal totalRevenue = java.math.BigDecimal.ZERO;
        java.math.BigDecimal actualPaid = java.math.BigDecimal.ZERO;
        java.math.BigDecimal unpaidActive = java.math.BigDecimal.ZERO;
        Map<Long, java.math.BigDecimal> waiterRevenueMap = new HashMap<>();

        if (allOrders != null && !allOrders.isEmpty()) {
            Map<String, DiningSession> sessionMap = new HashMap<>();
            if (diningSessionMapper != null) {
                try {
                    List<DiningSession> sessions = diningSessionMapper.selectList(null);
                    if (sessions != null) {
                        for (DiningSession s : sessions) {
                            if (s.getId() != null) {
                                sessionMap.put(s.getId(), s);
                            }
                        }
                    }
                } catch (Exception ignored) {}
            }

            for (com.example.foodrecommend.dto.WaiterOrderDTO o : allOrders) {
                boolean isServed = "SERVED".equalsIgnoreCase(o.getStatus()) || "COMPLETED".equalsIgnoreCase(o.getStatus());
                if (isServed) {
                    java.math.BigDecimal amt = o.getTotalAmount() != null ? o.getTotalAmount() : java.math.BigDecimal.ZERO;
                    totalRevenue = totalRevenue.add(amt);
                    if (o.getWaiterId() != null) {
                        waiterRevenueMap.put(o.getWaiterId(),
                                waiterRevenueMap.getOrDefault(o.getWaiterId(), java.math.BigDecimal.ZERO).add(amt));
                    }

                    // 支付对账：只要已完成付款或挂账已补缴（PAID/COMPLETED）即计入实收营业额，就餐中未买单算作在桌待付
                    String payStatus = o.getPaymentStatus();
                    DiningSession sess = o.getSessionId() != null ? sessionMap.get(o.getSessionId()) : null;
                    boolean isPaid = "PAID".equalsIgnoreCase(payStatus)
                            || (sess != null && ("PAID".equalsIgnoreCase(sess.getStatus()) || "COMPLETED".equalsIgnoreCase(sess.getStatus())));
                    boolean isAbnormal = !isPaid && ("ABNORMAL_CLEARED".equalsIgnoreCase(payStatus)
                            || (sess != null && "ABNORMAL_CLEARED".equalsIgnoreCase(sess.getStatus())));

                    if (isPaid) {
                        actualPaid = actualPaid.add(amt);
                    } else if (!isAbnormal) {
                        unpaidActive = unpaidActive.add(amt);
                    }
                }
            }
        } else {
            // 兼容回退：当无订单事件流时（如离线单元测试环境），从 feedback 聚合流水
            List<RecommendationFeedback> allFeedbacks = Optional.ofNullable(feedbackMapper.selectList(
                    new LambdaQueryWrapper<RecommendationFeedback>()
                            .orderByDesc(RecommendationFeedback::getId)
                            .last("LIMIT 10000")
            )).orElse(Collections.emptyList());
            for (RecommendationFeedback fb : allFeedbacks) {
                if (fb.getStatus() != null && "SERVED".equalsIgnoreCase(fb.getStatus())) {
                    BigDecimal price = dishPriceMap.getOrDefault(fb.getAdoptedDishId(), BigDecimal.ZERO);
                    int qty = fb.getQuantity() != null ? fb.getQuantity() : 1;
                    BigDecimal itemTotal = price.multiply(BigDecimal.valueOf(qty));
                    totalRevenue = totalRevenue.add(itemTotal);
                    if (fb.getWaiterId() != null) {
                        waiterRevenueMap.put(fb.getWaiterId(),
                                waiterRevenueMap.getOrDefault(fb.getWaiterId(), BigDecimal.ZERO).add(itemTotal));
                    }
                }
            }
            actualPaid = totalRevenue.subtract(abnormalLoss).max(java.math.BigDecimal.ZERO);
            unpaidActive = java.math.BigDecimal.ZERO;
        }

        AnalyticsDTO dto = new AnalyticsDTO();
        dto.setTotalRecommendations(totalRecs);
        dto.setAdoptionRate(adoptionRate);
        dto.setTotalDishes(totalDishes);
        dto.setActiveWaiters(activeWaiters);

        dto.setAbnormalClearCount(abnormalCount);
        dto.setAbnormalLossAmount(abnormalLoss);
        dto.setAbnormalReasonStats(reasonStats);

        // 总销售额 = 所有服务员只要完成了上菜就算（包含正常完成支付的流水 + 在桌待结 + 跑单各种异常已上菜流水）
        java.math.BigDecimal totalGrossSales = totalRevenue;
        dto.setTotalRevenue(totalGrossSales);
        dto.setActualPaidRevenue(actualPaid);
        dto.setUnpaidActiveRevenue(unpaidActive);

        double lossRate = 0.0;
        if (totalGrossSales.compareTo(java.math.BigDecimal.ZERO) > 0 && abnormalLoss.compareTo(java.math.BigDecimal.ZERO) > 0) {
            lossRate = Math.round(abnormalLoss.doubleValue() * 10000.0 / totalGrossSales.doubleValue()) / 100.0;
        }
        dto.setLossRate(lossRate);

        // 热门菜品
        dto.setTopDishes(computeTopDishes(allRecords));
        // 服务员表现
        dto.setWaiterStats(computeWaiterStats(allRecords, waiterRevenueMap));

        return Result.success(dto);
    }


    /**
     * 全部推荐记录（附带反馈明细与桌号）
     */
    @Operation(summary = "全部推荐记录", description = "支持按 sourceType/tableId/sessionId/日期/adopted/waiterId 多维过滤，附反馈明细与桌号，最多200条")
    @GetMapping({"/records", "/analytics/recommendations"})
    public Result<List<RecommendationRecord>> listAllRecords(
            @RequestParam(value = "sourceType", required = false) String sourceType,
            @RequestParam(value = "tableId", required = false) Long tableId,
            @RequestParam(value = "sessionId", required = false) String sessionId,
            @RequestParam(value = "startDate", required = false) String startDate,
            @RequestParam(value = "endDate", required = false) String endDate,
            @RequestParam(value = "adopted", required = false) Integer adopted,
            @RequestParam(value = "waiterId", required = false) Long waiterId) {

        LambdaQueryWrapper<RecommendationRecord> wrapper =
                new LambdaQueryWrapper<RecommendationRecord>()
                        .orderByDesc(RecommendationRecord::getCreateTime);

        if (sourceType != null && !sourceType.trim().isEmpty()) {
            wrapper.eq(RecommendationRecord::getSourceType, sourceType.trim());
        }
        if (tableId != null) {
            wrapper.eq(RecommendationRecord::getTableId, tableId);
        }
        if (sessionId != null && !sessionId.trim().isEmpty()) {
            wrapper.like(RecommendationRecord::getSessionId, sessionId.trim());
        }
        if (startDate != null && !startDate.trim().isEmpty()) {
            try {
                String startStr = startDate.trim();
                LocalDateTime start = startStr.length() == 10
                        ? LocalDate.parse(startStr).atStartOfDay()
                        : LocalDateTime.parse(startStr.replace(" ", "T"));
                wrapper.ge(RecommendationRecord::getCreateTime, start);
            } catch (Exception ignored) {}
        }
        if (endDate != null && !endDate.trim().isEmpty()) {
            try {
                String endStr = endDate.trim();
                LocalDateTime end = endStr.length() == 10
                        ? LocalDate.parse(endStr).atTime(LocalTime.MAX)
                        : LocalDateTime.parse(endStr.replace(" ", "T"));
                wrapper.le(RecommendationRecord::getCreateTime, end);
            } catch (Exception ignored) {}
        }
        if (adopted != null) {
            wrapper.eq(RecommendationRecord::getAdopted, adopted);
        }
        if (waiterId != null) {
            wrapper.eq(RecommendationRecord::getWaiterId, waiterId);
        }
        wrapper.last("LIMIT 200");

        List<RecommendationRecord> records = recordMapper.selectList(wrapper);

        // 批量回填桌号与反馈明细
        if (!records.isEmpty()) {
            Set<Long> tableIds = records.stream()
                    .map(RecommendationRecord::getTableId)
                    .filter(Objects::nonNull)
                    .collect(Collectors.toSet());
            Map<Long, String> tableNumberMap = new HashMap<>();
            if (!tableIds.isEmpty()) {
                List<StoreTable> storeTables = storeTableMapper.selectBatchIds(tableIds);
                if (storeTables != null) {
                    for (StoreTable st : storeTables) {
                        if (st != null && st.getId() != null) {
                            tableNumberMap.put(st.getId(), st.getTableNumber());
                        }
                    }
                }
            }

            List<Long> recordIds = records.stream().map(RecommendationRecord::getId).toList();
            List<RecommendationFeedback> allFeedbacks = feedbackMapper.selectList(
                    new LambdaQueryWrapper<RecommendationFeedback>()
                            .in(RecommendationFeedback::getRecordId, recordIds)
            );
            Map<Long, List<RecommendationFeedback>> feedbackMap = new HashMap<>();
            for (RecommendationFeedback fb : allFeedbacks) {
                feedbackMap.computeIfAbsent(fb.getRecordId(), k -> new ArrayList<>()).add(fb);
            }

            // 批量查询并映射责任就餐人信息
            Set<String> sessionIds = records.stream()
                    .map(RecommendationRecord::getSessionId)
                    .filter(s -> s != null && !s.isBlank())
                    .collect(Collectors.toSet());
            Map<String, DiningSessionMember> sessionMemberMap = new HashMap<>();
            if (!sessionIds.isEmpty() && diningSessionMemberMapper != null) {
                List<DiningSessionMember> members = diningSessionMemberMapper.selectList(
                        new LambdaQueryWrapper<DiningSessionMember>()
                                .in(DiningSessionMember::getSessionId, sessionIds)
                                .orderByDesc(DiningSessionMember::getId)
                );
                if (members != null) {
                    for (DiningSessionMember m : members) {
                        if (m != null && m.getSessionId() != null) {
                            sessionMemberMap.putIfAbsent(m.getSessionId(), m);
                        }
                    }
                }
            }

            for (RecommendationRecord r : records) {
                r.setFeedbacks(feedbackMap.getOrDefault(r.getId(), Collections.emptyList()));
                if (r.getTableId() != null) {
                    r.setTableNumber(tableNumberMap.get(r.getTableId()));
                }
                if (r.getSessionId() != null) {
                    DiningSessionMember member = sessionMemberMap.get(r.getSessionId());
                    if (member != null) {
                        r.setCustomerName(member.getNickName());
                        if (privacyCryptoService != null && member.getPhone() != null) {
                            r.setCustomerPhone(privacyCryptoService.decryptNullable(member.getPhone()));
                        }
                    }
                }
            }
        }

        return Result.success(records);
    }

    /**
     * 获取推荐记录详情（附带反馈明细与桌号）
     */
    @Operation(summary = "推荐记录详情", description = "获取单条推荐记录及反馈明细与桌号")
    @GetMapping({"/records/{id}", "/analytics/recommendations/{id}"})
    public Result<RecommendationRecord> getRecordDetail(@PathVariable Long id) {
        RecommendationRecord record = recordMapper.selectById(id);
        if (record == null) {
            throw new BusinessException("记录不存在");
        }
        if (record.getTableId() != null) {
            StoreTable table = storeTableMapper.selectById(record.getTableId());
            if (table != null) {
                record.setTableNumber(table.getTableNumber());
            }
        }
        if (record.getSessionId() != null && diningSessionMemberMapper != null) {
            DiningSessionMember member = diningSessionMemberMapper.selectOne(
                    new LambdaQueryWrapper<DiningSessionMember>()
                            .eq(DiningSessionMember::getSessionId, record.getSessionId())
                            .isNotNull(DiningSessionMember::getPhone)
                            .orderByDesc(DiningSessionMember::getId)
                            .last("LIMIT 1")
            );
            if (member == null) {
                member = diningSessionMemberMapper.selectOne(
                        new LambdaQueryWrapper<DiningSessionMember>()
                                .eq(DiningSessionMember::getSessionId, record.getSessionId())
                                .orderByDesc(DiningSessionMember::getId)
                                .last("LIMIT 1")
                );
            }
            if (member != null) {
                record.setCustomerName(member.getNickName());
                if (privacyCryptoService != null && member.getPhone() != null) {
                    record.setCustomerPhone(privacyCryptoService.decryptNullable(member.getPhone()));
                }
            }
        }
        List<RecommendationFeedback> feedbacks = feedbackMapper.selectList(
                new LambdaQueryWrapper<RecommendationFeedback>()
                        .eq(RecommendationFeedback::getRecordId, id)
                        .orderByDesc(RecommendationFeedback::getCreateTime)
        );
        record.setFeedbacks(feedbacks);
        return Result.success(record);
    }


    /**
     * 员工管理：列表
     */
    @Operation(summary = "员工列表", description = "获取全部服务员列表")
    @GetMapping("/staff")
    public Result<List<User>> listStaff() {
        return Result.success(userService.listWaiters());
    }

    /**
     * 员工管理：新增
     */
    @Operation(summary = "新增员工", description = "老板创建服务员账号")
    @PostMapping("/staff")
    public Result<User> createStaff(@RequestBody Map<String, String> body) {
        User user = userService.createWaiter(
                body.get("username"),
                body.get("password"),
                body.get("realName"),
                body.get("phone")
        );
        return Result.success("创建成功", user);
    }

    /**
     * 员工管理：启用/禁用
     */
    @Operation(summary = "启用/禁用员工", description = "更新服务员账号状态（1启用/0禁用）")
    @PutMapping("/staff/{id}/status")
    public Result<String> updateStaffStatus(@PathVariable Long id,
                                             @RequestBody Map<String, Integer> body) {
        userService.updateStatus(id, body.get("status"));
        return Result.success("操作成功", null);
    }

    /**
     * 员工管理：重置密码
     */
    @Operation(summary = "重置员工密码", description = "管理员分派或重置服务员账号登录密码")
    @PutMapping("/staff/{id}/password")
    public Result<String> resetStaffPassword(@PathVariable Long id,
                                             @RequestBody Map<String, String> body) {
        userService.resetPassword(id, body.get("password"));
        return Result.success("密码重置成功", null);
    }

    /**
     * 员工管理：修改信息
     */
    @Operation(summary = "更新员工信息", description = "修改服务员姓名、手机号")
    @PutMapping("/staff/{id}")
    public Result<User> updateStaff(@PathVariable Long id,
                                    @RequestBody Map<String, String> body) {
        User updated = userService.updateWaiter(id, body.get("realName"), body.get("phone"));
        return Result.success("更新成功", updated);
    }

    /**
     * 员工管理：删除
     */
    @Operation(summary = "删除员工", description = "删除服务员账号")
    @DeleteMapping("/staff/{id}")
    public Result<String> deleteStaff(@PathVariable Long id) {
        userService.deleteWaiter(id);
        return Result.success("删除成功", null);
    }

    // ========== 私有统计方法 ==========

    private List<AnalyticsDTO.DishStat> computeTopDishes(List<RecommendationRecord> records) {
        Map<Long, long[]> dishStats = new HashMap<>(); // dishId -> [recommendCount, adoptedCount]

        // 先加载所有采纳反馈，构建 recordId → Set<adoptedDishId>
        Map<Long, Set<Long>> adoptedMap = new HashMap<>();
        if (!records.isEmpty()) {
            List<Long> recordIds = records.stream().map(RecommendationRecord::getId).collect(Collectors.toList());
            List<RecommendationFeedback> feedbacks = feedbackMapper.selectList(
                    new LambdaQueryWrapper<RecommendationFeedback>()
                            .in(RecommendationFeedback::getRecordId, recordIds)
                            .isNotNull(RecommendationFeedback::getAdoptedDishId)
            );
            for (RecommendationFeedback fb : feedbacks) {
                adoptedMap.computeIfAbsent(fb.getRecordId(), k -> new HashSet<>())
                        .add(fb.getAdoptedDishId());
            }
        }

        for (RecommendationRecord r : records) {
            if (r.getRecommendedDishIds() == null || r.getRecommendedDishIds().isEmpty()) continue;
            Set<Long> adoptedSet = adoptedMap.getOrDefault(r.getId(), Collections.emptySet());
            String[] ids = r.getRecommendedDishIds().split(",");
            for (String idStr : ids) {
                try {
                    Long dishId = Long.parseLong(idStr.trim());
                    long[] stats = dishStats.computeIfAbsent(dishId, k -> new long[2]);
                    stats[0]++; // 推荐次数
                    if (adoptedSet.contains(dishId)) {
                        stats[1]++; // 采纳次数
                    }
                } catch (NumberFormatException ignored) {}
            }
        }

        return dishStats.entrySet().stream()
                .sorted((a, b) -> Long.compare(b.getValue()[0], a.getValue()[0]))
                .limit(10)
                .map(e -> {
                    AnalyticsDTO.DishStat stat = new AnalyticsDTO.DishStat();
                    stat.setDishId(e.getKey());
                    Dish dish = dishMapper.selectById(e.getKey());
                    stat.setDishName(dish != null ? dish.getName() : "未知菜品");
                    stat.setRecommendCount(e.getValue()[0]);
                    stat.setAdoptedCount(e.getValue()[1]);
                    return stat;
                })
                .collect(Collectors.toList());
    }

    private List<AnalyticsDTO.WaiterStat> computeWaiterStats(List<RecommendationRecord> records, Map<Long, java.math.BigDecimal> waiterRevenueMap) {
        Map<Long, long[]> waiterStats = new HashMap<>(); // waiterId -> [total, adopted]

        for (RecommendationRecord r : records) {
            if (r.getWaiterId() == null) continue;
            long[] stats = waiterStats.computeIfAbsent(r.getWaiterId(), k -> new long[2]);
            stats[0]++;
            if (r.getAdopted() != null && r.getAdopted() == 1) {
                stats[1]++;
            }
        }

        // 确保产生过出餐销售额的服务员都在统计列表中
        for (Long wid : waiterRevenueMap.keySet()) {
            waiterStats.putIfAbsent(wid, new long[]{0, 0});
        }

        return waiterStats.entrySet().stream()
                .sorted((a, b) -> Long.compare(b.getValue()[0], a.getValue()[0]))
                .map(e -> {
                    AnalyticsDTO.WaiterStat stat = new AnalyticsDTO.WaiterStat();
                    stat.setWaiterId(e.getKey());
                    User user = userService.getById(e.getKey());
                    String rawName = user != null ? user.getRealName() : null;
                    if (rawName == null || rawName.trim().isEmpty()) {
                        rawName = user != null ? user.getUsername() : "服务员#" + e.getKey();
                    } else if (privacyCryptoService != null && rawName.startsWith("enc:")) {
                        try {
                            String dec = privacyCryptoService.decryptNullable(rawName);
                            if (dec != null && !dec.trim().isEmpty()) {
                                rawName = dec;
                            }
                        } catch (Exception ignored) {}
                    }
                    stat.setWaiterName(rawName);
                    stat.setTotalRecs(e.getValue()[0]);
                    stat.setAdoptedCount(e.getValue()[1]);
                    stat.setAdoptionRate(e.getValue()[0] > 0 ?
                            Math.round(e.getValue()[1] * 10000.0 / e.getValue()[0]) / 100.0 : 100.0);
                    stat.setRevenue(waiterRevenueMap.getOrDefault(e.getKey(), java.math.BigDecimal.ZERO));
                    return stat;
                })
                .collect(Collectors.toList());
    }
}
