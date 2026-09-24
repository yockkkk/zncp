package com.example.foodrecommend.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.foodrecommend.dto.*;
import com.example.foodrecommend.entity.*;
import com.example.foodrecommend.mapper.*;
import com.example.foodrecommend.security.PrivacyCryptoService;
import com.example.foodrecommend.service.CustomerReviewService;
import com.example.foodrecommend.service.OwnerCustomerService;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class OwnerCustomerServiceImpl implements OwnerCustomerService {

    private final UserMapper userMapper;
    private final WaiterNotificationEventMapper eventMapper;
    private final DishReviewMapper dishReviewMapper;
    private final DishReviewTagMapper dishReviewTagMapper;
    private final DishAnomalyLogMapper dishAnomalyLogMapper;
    private final DishMapper dishMapper;
    private final PrivacyCryptoService privacyCryptoService;
    private final CustomerReviewService customerReviewService;
    private final ObjectMapper objectMapper;

    @Autowired(required = false)
    private AbnormalTableClearLogMapper abnormalTableClearLogMapper;
    @Autowired(required = false)
    private DiningSessionMapper diningSessionMapper;
    @Autowired(required = false)
    private CustomerGlobalProfileMapper customerGlobalProfileMapper;
    @Autowired(required = false)
    private DiningSessionMemberMapper diningSessionMemberMapper;

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    @Override
    public List<OwnerCustomerVO> listCustomers(String keyword, Long storeId) {
        // 1. 查询所有顾客系统用户
        LambdaQueryWrapper<User> userWrapper = new LambdaQueryWrapper<User>()
                .eq(User::getRole, "CUSTOMER")
                .orderByDesc(User::getCreateTime);

        List<User> userList = userMapper.selectList(userWrapper);
        if (userList == null) userList = new ArrayList<>();

        // 2. 预加载所有点单事件
        LambdaQueryWrapper<WaiterNotificationEvent> eventWrapper = new LambdaQueryWrapper<WaiterNotificationEvent>()
                .eq(WaiterNotificationEvent::getEventType, "CUSTOMER_ORDER");
        if (storeId != null) {
            eventWrapper.eq(WaiterNotificationEvent::getStoreId, storeId);
        }
        eventWrapper.orderByDesc(WaiterNotificationEvent::getId).last("LIMIT 1000");
        List<WaiterNotificationEvent> allEvents = eventMapper.selectList(eventWrapper);
        if (allEvents == null) allEvents = new ArrayList<>();

        // 3. 将订单按 openid 归类（关联主叫点单人与同桌同行就餐成员）
        Map<String, Set<String>> sessionToOpenids = new HashMap<>();
        if (diningSessionMemberMapper != null) {
            List<DiningSessionMember> members = diningSessionMemberMapper.selectList(null);
            if (members != null) {
                for (DiningSessionMember m : members) {
                    if (m.getSessionId() != null && m.getOpenid() != null && !m.getOpenid().isBlank()) {
                        sessionToOpenids.computeIfAbsent(m.getSessionId().trim(), k -> new HashSet<>()).add(m.getOpenid().trim());
                    }
                }
            }
        }

        Map<String, List<WaiterRecommendationEventDTO>> ordersByOpenid = new HashMap<>();
        Map<String, List<WaiterNotificationEvent>> rawEventsByOpenid = new HashMap<>();
        Map<String, List<WaiterRecommendationEventDTO>> primaryOrdersByOpenid = new HashMap<>();

        for (WaiterNotificationEvent ev : allEvents) {
            if (ev.getPayloadJson() == null) continue;
            try {
                WaiterRecommendationEventDTO payload = objectMapper.readValue(ev.getPayloadJson(), WaiterRecommendationEventDTO.class);
                Set<String> targetOpenids = new HashSet<>();
                if (payload.getOpenid() != null && !payload.getOpenid().isBlank()) {
                    String pOpenid = payload.getOpenid().trim();
                    targetOpenids.add(pOpenid);
                    primaryOrdersByOpenid.computeIfAbsent(pOpenid, k -> new ArrayList<>()).add(payload);
                }
                String sid = ev.getSessionId() != null ? ev.getSessionId().trim() : (payload.getSessionId() != null ? payload.getSessionId().trim() : null);
                if (sid != null && sessionToOpenids.containsKey(sid)) {
                    targetOpenids.addAll(sessionToOpenids.get(sid));
                }
                for (String op : targetOpenids) {
                    ordersByOpenid.computeIfAbsent(op, k -> new ArrayList<>()).add(payload);
                    rawEventsByOpenid.computeIfAbsent(op, k -> new ArrayList<>()).add(ev);
                }
            } catch (Exception ignored) {}
        }

        // 4. 汇总组装客户列表（去重 openid）
        Map<String, OwnerCustomerVO> customerMap = new LinkedHashMap<>();

        for (User u : userList) {
            String openid = u.getOpenid();
            if (openid == null || openid.isBlank()) continue;

            String realName = privacyCryptoService != null ? privacyCryptoService.decryptNullable(u.getRealName()) : u.getRealName();
            String phone = privacyCryptoService != null ? privacyCryptoService.decryptNullable(u.getPhone()) : u.getPhone();

            OwnerCustomerVO vo = OwnerCustomerVO.builder()
                    .id(u.getId())
                    .openid(openid)
                    .username(u.getUsername())
                    .nickname(realName != null ? realName : "微信顾客")
                    .phone(phone != null ? phone : "")
                    .createTime(u.getCreateTime() != null ? u.getCreateTime().format(FMT) : "")
                    .orderCount(0)
                    .totalSpend(BigDecimal.ZERO)
                    .build();

            customerMap.put(openid, vo);
        }

        // 4.1 涵盖 customer_global_profile 中已留资或微信登录的顾客
        if (customerGlobalProfileMapper != null) {
            List<CustomerGlobalProfile> profiles = customerGlobalProfileMapper.selectList(null);
            if (profiles != null) {
                for (CustomerGlobalProfile p : profiles) {
                    if (p.getOpenid() == null || p.getOpenid().isBlank()) continue;
                    String openid = p.getOpenid();
                    String realName = privacyCryptoService != null ? privacyCryptoService.decryptNullable(p.getRealName()) : p.getRealName();
                    String phone = privacyCryptoService != null ? privacyCryptoService.decryptNullable(p.getPhone()) : p.getPhone();

                    OwnerCustomerVO existing = customerMap.get(openid);
                    if (existing == null) {
                        customerMap.put(openid, OwnerCustomerVO.builder()
                                .openid(openid)
                                .username("wx_" + (openid.length() > 8 ? openid.substring(openid.length() - 8) : openid))
                                .nickname(realName != null && !realName.isBlank() ? realName : "微信顾客")
                                .phone(phone != null ? phone : "")
                                .createTime(p.getCreateTime() != null ? p.getCreateTime().format(FMT) : "")
                                .orderCount(0)
                                .totalSpend(BigDecimal.ZERO)
                                .build());
                    } else {
                        if ((existing.getNickname() == null || "微信顾客".equals(existing.getNickname())) && realName != null && !realName.isBlank()) {
                            existing.setNickname(realName);
                        }
                        if ((existing.getPhone() == null || existing.getPhone().isBlank()) && phone != null) {
                            existing.setPhone(phone);
                        }
                    }
                }
            }
        }

        // 4.2 涵盖 dining_session_member 中开台的同行/主叫顾客
        if (diningSessionMemberMapper != null) {
            List<DiningSessionMember> members = diningSessionMemberMapper.selectList(null);
            if (members != null) {
                for (DiningSessionMember m : members) {
                    if (m.getOpenid() == null || m.getOpenid().isBlank()) continue;
                    String openid = m.getOpenid();
                    String memberNick = privacyCryptoService != null ? privacyCryptoService.decryptNullable(m.getNickName()) : m.getNickName();
                    String memberPhone = privacyCryptoService != null ? privacyCryptoService.decryptNullable(m.getPhone()) : m.getPhone();

                    OwnerCustomerVO existing = customerMap.get(openid);
                    if (existing == null) {
                        customerMap.put(openid, OwnerCustomerVO.builder()
                                .openid(openid)
                                .username("wx_" + (openid.length() > 8 ? openid.substring(openid.length() - 8) : openid))
                                .nickname(memberNick != null && !memberNick.isBlank() ? memberNick : "微信顾客")
                                .phone(memberPhone != null ? memberPhone : "")
                                .createTime(m.getCreateTime() != null ? m.getCreateTime().format(FMT) : "")
                                .orderCount(0)
                                .totalSpend(BigDecimal.ZERO)
                                .build());
                    } else {
                        if ((existing.getNickname() == null || "微信顾客".equals(existing.getNickname())) && memberNick != null && !memberNick.isBlank()) {
                            existing.setNickname(memberNick);
                        }
                        if ((existing.getPhone() == null || existing.getPhone().isBlank()) && memberPhone != null) {
                            existing.setPhone(memberPhone);
                        }
                    }
                }
            }
        }

        // 4.3 也涵盖有落单记录但暂未落入 sys_user 的顾客
        for (String openid : ordersByOpenid.keySet()) {
            if (!customerMap.containsKey(openid)) {
                customerMap.put(openid, OwnerCustomerVO.builder()
                        .openid(openid)
                        .username("wx_" + (openid.length() > 8 ? openid.substring(openid.length() - 8) : openid))
                        .nickname("微信顾客")
                        .phone("")
                        .orderCount(0)
                        .totalSpend(BigDecimal.ZERO)
                        .build());
            }
        }

        // 5. 聚合消费指标与最近就餐信息
        for (Map.Entry<String, OwnerCustomerVO> entry : customerMap.entrySet()) {
            String openid = entry.getKey();
            OwnerCustomerVO vo = entry.getValue();

            List<WaiterRecommendationEventDTO> allRelatedOrders = ordersByOpenid.getOrDefault(openid, Collections.emptyList());
            List<WaiterRecommendationEventDTO> primaryOrders = primaryOrdersByOpenid.getOrDefault(openid, Collections.emptyList());
            List<WaiterNotificationEvent> rawEvs = rawEventsByOpenid.getOrDefault(openid, Collections.emptyList());

            // 核心对账：累计消费金额与就餐批次严格归属主叫买单顾客，杜绝同行人员重复加总导致全店虚高
            // 统计基准严格限定为实际已完成送达上桌的订单 (SERVED / COMPLETED / PAID)，未出餐的进行中订单不计入已消费金额
            BigDecimal total = BigDecimal.ZERO;
            int validOrderCount = 0;
            for (WaiterRecommendationEventDTO o : primaryOrders) {
                if (o == null) continue;
                String st = o.getStatus() != null ? o.getStatus().toUpperCase() : "";
                String paySt = o.getPaymentStatus() != null ? o.getPaymentStatus().toUpperCase() : "";
                boolean isValidPaidOrServed = "PAID".equals(paySt) || "PAID".equals(st) || "SERVED".equals(st) || "COMPLETED".equals(st);
                if (isValidPaidOrServed && !"CANCELLED".equals(st) && o.getTotalAmount() != null) {
                    total = total.add(o.getTotalAmount());
                    validOrderCount++;
                }
            }
            vo.setOrderCount(validOrderCount);
            vo.setTotalSpend(total);

            if (!allRelatedOrders.isEmpty()) {
                WaiterRecommendationEventDTO latest = allRelatedOrders.get(0);
                vo.setLastTableNumber(latest.getTableNumber());
                vo.setLastVisitTime(normalizeTime(latest.getCreateTime(), !rawEvs.isEmpty() ? rawEvs.get(0).getCreateTime() : null));
            }
        }

        // 6. 关键词过滤 (支持 openid, 昵称, 手机号, 用户名, 餐桌号)
        List<OwnerCustomerVO> result = new ArrayList<>(customerMap.values());
        if (keyword != null && !keyword.trim().isEmpty()) {
            String kw = keyword.trim().toLowerCase();
            result = result.stream().filter(c ->
                    (c.getOpenid() != null && c.getOpenid().toLowerCase().contains(kw)) ||
                    (c.getNickname() != null && c.getNickname().toLowerCase().contains(kw)) ||
                    (c.getPhone() != null && c.getPhone().contains(kw)) ||
                    (c.getUsername() != null && c.getUsername().toLowerCase().contains(kw)) ||
                    (c.getLastTableNumber() != null && matchTableNumber(c.getLastTableNumber(), kw))
            ).collect(Collectors.toList());
        }

        // 过滤掉开发测试遗留的无消费且无有效身份的废弃脏账号（如微信服务员或未解密密文）
        result = result.stream().filter(c -> {
            boolean hasOrders = c.getOrderCount() != null && c.getOrderCount() > 0;
            boolean hasTrace = ordersByOpenid.containsKey(c.getOpenid());
            boolean isTestStray = "微信服务员".equals(c.getNickname()) || (c.getNickname() != null && c.getNickname().startsWith("enc:"));
            return (hasOrders || hasTrace) && !isTestStray;
        }).collect(Collectors.toList());

        // 排序：有消费记录的优先按最近到店时间倒序
        result.sort((a, b) -> {
            String t1 = a.getLastVisitTime() != null ? a.getLastVisitTime() : (a.getCreateTime() != null ? a.getCreateTime() : "");
            String t2 = b.getLastVisitTime() != null ? b.getLastVisitTime() : (b.getCreateTime() != null ? b.getCreateTime() : "");
            return t2.compareTo(t1);
        });

        return result;
    }

    @Override
    public List<OwnerOrderTraceVO> getCustomerOrders(String openid, Long storeId) {
        if (openid == null || openid.trim().isEmpty()) {
            return Collections.emptyList();
        }
        return traceOrders(null, null, null, openid.trim(), null, storeId);
    }

    @Override
    public List<OwnerOrderTraceVO> traceOrders(Long orderId, String tableNumber, String sessionId, String openid, String status, Long storeId) {
        LambdaQueryWrapper<WaiterNotificationEvent> wrapper = new LambdaQueryWrapper<WaiterNotificationEvent>()
                .eq(WaiterNotificationEvent::getEventType, "CUSTOMER_ORDER");

        if (orderId != null) {
            wrapper.eq(WaiterNotificationEvent::getId, orderId);
        }
        if (sessionId != null && !sessionId.isBlank()) {
            wrapper.eq(WaiterNotificationEvent::getSessionId, sessionId);
        }
        if (storeId != null) {
            wrapper.eq(WaiterNotificationEvent::getStoreId, storeId);
        }
        wrapper.orderByDesc(WaiterNotificationEvent::getId).last("LIMIT 200");

        List<WaiterNotificationEvent> events = eventMapper.selectList(wrapper);
        if (events == null || events.isEmpty()) {
            return Collections.emptyList();
        }

        List<OwnerOrderTraceVO> list = new ArrayList<>();

        for (WaiterNotificationEvent ev : events) {
            WaiterRecommendationEventDTO payload = null;
            if (ev.getPayloadJson() != null) {
                try {
                    payload = objectMapper.readValue(ev.getPayloadJson(), WaiterRecommendationEventDTO.class);
                } catch (Exception ignored) {}
            }

            // 过滤 openid / tableNumber / status
            if (openid != null && !openid.isBlank()) {
                String evOpenid = payload != null ? payload.getOpenid() : null;
                boolean matched = openid.trim().equals(evOpenid != null ? evOpenid.trim() : null);
                if (!matched && diningSessionMemberMapper != null) {
                    String sid = ev.getSessionId() != null ? ev.getSessionId().trim() : (payload != null && payload.getSessionId() != null ? payload.getSessionId().trim() : null);
                    if (sid != null) {
                        Long memberCount = diningSessionMemberMapper.selectCount(
                                new LambdaQueryWrapper<DiningSessionMember>()
                                        .eq(DiningSessionMember::getSessionId, sid)
                                        .eq(DiningSessionMember::getOpenid, openid.trim())
                        );
                        if (memberCount != null && memberCount > 0) {
                            matched = true;
                        }
                    }
                }
                if (!matched) {
                    continue;
                }
            }
            if (tableNumber != null && !tableNumber.isBlank()) {
                String evTable = payload != null ? payload.getTableNumber() : null;
                if (!matchTableNumber(evTable, tableNumber)) {
                    continue;
                }
            }
            String currentStatus = payload != null && payload.getStatus() != null ? payload.getStatus() : ev.getStatus();
            if (status != null && !status.isBlank()) {
                if (!status.equalsIgnoreCase(currentStatus)) {
                    continue;
                }
            }

            // 获取菜品清单
            List<CustomerOrderItemDTO> items = new ArrayList<>();
            if (payload != null && payload.getItems() != null) {
                items.addAll(payload.getItems());
            }

            // 追查该订单评价详情
            CustomerOrderReviewDetailDTO reviewDetail = null;
            Integer overallRating = null;
            Integer serviceRating = null;
            Boolean hasReviewed = false;
            try {
                reviewDetail = customerReviewService.getOrderReviewDetail(ev.getId(), ev.getSessionId(), payload != null ? payload.getOpenid() : null);
                if (reviewDetail != null && Boolean.TRUE.equals(reviewDetail.getReviewed())) {
                    hasReviewed = true;
                    overallRating = reviewDetail.getOverallRating();
                    serviceRating = reviewDetail.getServiceRating();
                }
            } catch (Throwable t) {
                log.warn("[traceOrders] 获取评价详情异常, orderId={}: {}", ev.getId(), t.getMessage());
            }

            String timeStr = normalizeTime(payload != null ? payload.getCreateTime() : null, ev.getCreateTime());

            String effectiveSessionId = ev.getSessionId() != null ? ev.getSessionId() : (payload != null ? payload.getSessionId() : "");
            DiningSession session = null;
            if (!effectiveSessionId.isBlank() && diningSessionMapper != null) {
                try {
                    session = diningSessionMapper.selectById(effectiveSessionId);
                } catch (Exception ignored) {}
            }

            // 异常清台关联复盘
            // 异常清台关联复盘：严格关联当前会话ID，严防同桌历史异动挂账错误关联到后续正常点单
            AbnormalTableClearLog clearLog = null;
            if (abnormalTableClearLogMapper != null && !effectiveSessionId.isBlank()) {
                try {
                    clearLog = abnormalTableClearLogMapper.selectOne(new LambdaQueryWrapper<AbnormalTableClearLog>()
                            .eq(AbnormalTableClearLog::getSessionId, effectiveSessionId)
                            .orderByDesc(AbnormalTableClearLog::getId)
                            .last("LIMIT 1"));
                } catch (Exception ignored) {}
            }

            String paymentStatus = "UNPAID";
            boolean hasAbnormalClear = false;
            OwnerOrderTraceVO.AbnormalClearDetailVO abnormalClearInfo = null;

            // 1. 核心判定：优先识别该笔订单自身是否已完成付款（PAID）
            // 严防因桌台重置或结账后清台把会话设为 CANCELLED 而把已支付成功的订单错误倒挂为 UNPAID
            boolean orderIsPaid = false;
            if (payload != null && "PAID".equalsIgnoreCase(payload.getPaymentStatus())) {
                orderIsPaid = true;
            } else if (payload != null && payload.getPaidTime() != null && !payload.getPaidTime().isBlank()) {
                orderIsPaid = true;
            } else if ("PAID".equalsIgnoreCase(currentStatus)) {
                orderIsPaid = true;
            } else if (session != null && ("PAID".equalsIgnoreCase(session.getStatus()) || "COMPLETED".equalsIgnoreCase(session.getStatus()))) {
                orderIsPaid = true;
            }

            if (orderIsPaid) {
                paymentStatus = "PAID";
            } else if (clearLog != null) {
                hasAbnormalClear = true;
                paymentStatus = "ABNORMAL_CLEARED";
                abnormalClearInfo = OwnerOrderTraceVO.AbnormalClearDetailVO.builder()
                        .logId(clearLog.getId())
                        .reason(clearLog.getReason() != null ? clearLog.getReason() : "异常清台挂账")
                        .remark(clearLog.getRemark() != null ? clearLog.getRemark() : "")
                        .unpaidAmount(clearLog.getUnpaidAmount() != null ? clearLog.getUnpaidAmount() : BigDecimal.ZERO)
                        .waiterName(clearLog.getWaiterName() != null ? clearLog.getWaiterName() : "服务员")
                        .clearTime(clearLog.getCreatedAt() != null ? clearLog.getCreatedAt().format(FMT) : "")
                        .build();
            } else if (session != null && "ABNORMAL_CLEARED".equalsIgnoreCase(session.getStatus())) {
                hasAbnormalClear = true;
                paymentStatus = "ABNORMAL_CLEARED";
            } else if ("CANCELLED".equalsIgnoreCase(currentStatus)) {
                paymentStatus = "CANCELLED";
            } else if (payload != null && payload.getPaymentStatus() != null && !payload.getPaymentStatus().isBlank()) {
                paymentStatus = payload.getPaymentStatus();
            } else {
                paymentStatus = "UNPAID";
            }

            Integer effectivePartySize = 1;
            if (session != null && session.getPartySize() != null && session.getPartySize() > 0) {
                effectivePartySize = session.getPartySize();
            } else if (payload != null && payload.getPartySize() != null && payload.getPartySize() > 0) {
                effectivePartySize = payload.getPartySize();
            }

            // 查找客户真实名称与手机
            String custName = "微信顾客";
            String custPhone = "";
            String eventOpenid = payload != null ? payload.getOpenid() : null;
            if (eventOpenid != null && !eventOpenid.isBlank() && customerGlobalProfileMapper != null) {
                try {
                    CustomerGlobalProfile cgp = customerGlobalProfileMapper.selectById(eventOpenid);
                    if (cgp != null) {
                        String realName = privacyCryptoService != null ? privacyCryptoService.decryptNullable(cgp.getRealName()) : cgp.getRealName();
                        String phone = privacyCryptoService != null ? privacyCryptoService.decryptNullable(cgp.getPhone()) : cgp.getPhone();
                        if (realName != null && !realName.isBlank()) custName = realName;
                        if (phone != null && !phone.isBlank()) custPhone = phone;
                    }
                } catch (Exception ignored) {}
            }

            // 注意：三元表达式一侧为包装类型、另一侧为基本类型字面量时，整个表达式会被提升为基本类型，
            // 从而对包装类型操作数发生隐式拆箱；payload 非空但其字段为 null 时会直接抛 NPE（订单溯源曾因此 500）。
            Integer traceBatchNumber =
                    (payload != null && payload.getBatchNumber() != null) ? payload.getBatchNumber() : 1;
            Long traceStoreId = ev.getStoreId() != null
                    ? ev.getStoreId()
                    : ((payload != null && payload.getStoreId() != null) ? payload.getStoreId() : 1L);

            OwnerOrderTraceVO vo = OwnerOrderTraceVO.builder()
                    .orderId(ev.getId())
                    .batchNumber(traceBatchNumber)
                    .sessionId(effectiveSessionId)
                    .sessionStatus(session != null ? session.getStatus() : null)
                    .storeId(traceStoreId)
                    .tableId(payload != null ? payload.getTableId() : null)
                    .tableNumber(payload != null ? payload.getTableNumber() : "未定桌")
                    .partySize(effectivePartySize)
                    .openid(payload != null ? payload.getOpenid() : "")
                    .customerName(custName)
                    .customerPhone(custPhone)
                    .status(currentStatus != null ? currentStatus : "PENDING")
                    .paymentStatus(paymentStatus)
                    .payMethod("WECHAT")
                    .hasAbnormalClear(hasAbnormalClear)
                    .abnormalClearInfo(abnormalClearInfo)
                    .totalAmount(payload != null && payload.getTotalAmount() != null ? payload.getTotalAmount() : BigDecimal.ZERO)
                    .createTime(timeStr)
                    .items(items)
                    .hasReviewed(hasReviewed)
                    .overallRating(overallRating)
                    .serviceRating(serviceRating)
                    .reviewDetail(reviewDetail)
                    .build();

            list.add(vo);
        }

        return list;
    }

    @Override
    public DishQualityOverviewVO getQualityOverview(Long storeId) {
        // 1. 查询全部已审核评价
        LambdaQueryWrapper<DishReview> reviewWrapper = new LambdaQueryWrapper<DishReview>()
                .eq(DishReview::getAuditStatus, "APPROVED")
                .orderByDesc(DishReview::getId);
        if (storeId != null) {
            reviewWrapper.eq(DishReview::getStoreId, storeId);
        }
        reviewWrapper.last("LIMIT 1000");

        List<DishReview> reviews = dishReviewMapper.selectList(reviewWrapper);
        if (reviews == null) reviews = new ArrayList<>();

        long totalReviews = reviews.size();
        double avgRating = 0.0;
        double goodRate = 0.0;

        if (totalReviews > 0) {
            double totalStars = reviews.stream().mapToInt(r -> r.getRating() != null ? r.getRating() : 5).sum();
            avgRating = Math.round((totalStars / totalReviews) * 10.0) / 10.0;
            long goodCount = reviews.stream().filter(r -> r.getRating() != null && r.getRating() >= 4).count();
            goodRate = Math.round((goodCount * 1000.0) / totalReviews) / 10.0;
        }

        // 2. 预加载全部菜品映射
        List<Dish> allDishes = dishMapper.selectList(null);
        Map<Long, Dish> dishMap = allDishes != null
                ? allDishes.stream().filter(d -> d.getId() != null).collect(Collectors.toMap(Dish::getId, d -> d, (a, b) -> a))
                : Collections.emptyMap();

        // 3. 预加载评价标签
        List<DishReviewTag> allReviewTags = dishReviewTagMapper.selectList(null);
        if (allReviewTags == null) allReviewTags = new ArrayList<>();
        Map<Long, List<DishReviewTag>> tagsByDish = allReviewTags.stream()
                .filter(t -> t.getDishId() != null)
                .collect(Collectors.groupingBy(DishReviewTag::getDishId));

        // 4. 按菜品聚合统计
        Map<Long, List<DishReview>> reviewsByDish = reviews.stream()
                .filter(r -> r.getDishId() != null)
                .collect(Collectors.groupingBy(DishReview::getDishId));

        List<DishQualityOverviewVO.DishQualityItemVO> qualityItems = new ArrayList<>();

        for (Map.Entry<Long, List<DishReview>> entry : reviewsByDish.entrySet()) {
            Long dishId = entry.getKey();
            List<DishReview> dReviews = entry.getValue();
            Dish dish = dishMap.get(dishId);
            String dishName = dish != null ? dish.getName() : ("菜品#" + dishId);

            long dCount = dReviews.size();
            double dSum = dReviews.stream().mapToInt(r -> r.getRating() != null ? r.getRating() : 5).sum();
            double dAvg = Math.round((dSum / dCount) * 10.0) / 10.0;
            long dGood = dReviews.stream().filter(r -> r.getRating() != null && r.getRating() >= 4).count();
            double dGoodRate = Math.round((dGood * 1000.0) / dCount) / 10.0;

            // 提取该菜品的热门标签
            List<DishReviewTag> dTags = tagsByDish.getOrDefault(dishId, Collections.emptyList());
            List<String> topTags = dTags.stream()
                    .collect(Collectors.groupingBy(DishReviewTag::getTagName, Collectors.counting()))
                    .entrySet().stream()
                    .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                    .limit(5)
                    .map(Map.Entry::getKey)
                    .toList();

            qualityItems.add(DishQualityOverviewVO.DishQualityItemVO.builder()
                    .dishId(dishId)
                    .dishName(dishName)
                    .averageRating(dAvg)
                    .reviewCount(dCount)
                    .goodRate(dGoodRate)
                    .topTags(topTags)
                    .build());
        }

        // 好评榜单 (好评率高 & 评分高)
        List<DishQualityOverviewVO.DishQualityItemVO> topDishes = qualityItems.stream()
                .sorted(Comparator.comparing(DishQualityOverviewVO.DishQualityItemVO::getAverageRating).reversed()
                        .thenComparing(Comparator.comparing(DishQualityOverviewVO.DishQualityItemVO::getReviewCount).reversed()))
                .limit(10)
                .toList();

        // 5. 预警列表（包含未解决的品质告警和低分菜品）
        LambdaQueryWrapper<DishAnomalyLog> anomalyWrapper = new LambdaQueryWrapper<DishAnomalyLog>()
                .eq(DishAnomalyLog::getStatus, "UNRESOLVED")
                .orderByDesc(DishAnomalyLog::getId);
        if (storeId != null) {
            anomalyWrapper.eq(DishAnomalyLog::getStoreId, storeId);
        }
        List<DishAnomalyLog> anomalyLogs = dishAnomalyLogMapper.selectList(anomalyWrapper);
        if (anomalyLogs == null) anomalyLogs = new ArrayList<>();

        long unresolvedCount = anomalyLogs.size();

        List<DishAnomalyVO> recentAnomalies = anomalyLogs.stream().map(a -> {
            Dish d = dishMap.get(a.getDishId());
            return DishAnomalyVO.builder()
                    .id(a.getId())
                    .storeId(a.getStoreId())
                    .dishId(a.getDishId())
                    .dishName(d != null ? d.getName() : "菜品#" + a.getDishId())
                    .anomalyType(a.getAnomalyType())
                    .severity(a.getSeverity())
                    .metricName(a.getMetricName())
                    .metricValue(a.getMetricValue() != null ? a.getMetricValue().doubleValue() : null)
                    .thresholdValue(a.getThresholdValue() != null ? a.getThresholdValue().doubleValue() : null)
                    .triggerReason(a.getTriggerReason())
                    .chefRecommendation(a.getChefRecommendation())
                    .status(a.getStatus() != null ? a.getStatus() : "UNRESOLVED")
                    .createTime(a.getCreateTime())
                    .resolveTime(a.getResolveTime())
                    .build();
        }).limit(10).toList();

        // 预警菜品列表
        Set<Long> anomalyDishIds = anomalyLogs.stream().map(DishAnomalyLog::getDishId).collect(Collectors.toSet());
        List<DishQualityOverviewVO.DishQualityItemVO> warningDishes = qualityItems.stream()
                .filter(item -> item.getAverageRating() < 4.0 || anomalyDishIds.contains(item.getDishId()))
                .sorted(Comparator.comparing(DishQualityOverviewVO.DishQualityItemVO::getAverageRating))
                .limit(10)
                .toList();

        // 6. 最新评价流水
        List<DishQualityOverviewVO.DishRecentReviewVO> recentReviews = new ArrayList<>();
        int reviewLimit = 0;
        for (DishReview r : reviews) {
            if (reviewLimit++ >= 20) break;
            Dish d = dishMap.get(r.getDishId());
            Long rid = r.getId();
            List<String> tagNames = new ArrayList<>();
            if (rid != null) {
                for (DishReviewTag t : allReviewTags) {
                    if (rid.equals(t.getReviewId()) && t.getTagName() != null) {
                        tagNames.add(t.getTagName());
                    }
                }
            }
            recentReviews.add(DishQualityOverviewVO.DishRecentReviewVO.builder()
                    .reviewId(r.getId())
                    .orderId(r.getOrderId())
                    .dishId(r.getDishId())
                    .dishName(d != null ? d.getName() : "菜品#" + r.getDishId())
                    .rating(r.getRating())
                    .content(r.getContent())
                    .tags(tagNames)
                    .createTime(r.getCreateTime() != null ? r.getCreateTime().format(FMT) : "")
                    .build());
        }

        return DishQualityOverviewVO.builder()
                .totalReviews(totalReviews)
                .averageRating(avgRating)
                .positiveRate(goodRate)
                .unresolvedAnomalyCount(unresolvedCount)
                .topDishes(topDishes)
                .warningDishes(warningDishes)
                .recentAnomalies(recentAnomalies)
                .recentReviews(recentReviews)
                .build();
    }

    private String normalizeTime(String rawTime, LocalDateTime fallback) {
        if (rawTime != null && !rawTime.isBlank()) {
            String s = rawTime.replace("T", " ").trim();
            int dotIdx = s.indexOf(".");
            if (dotIdx > 0) {
                s = s.substring(0, dotIdx);
            }
            return s;
        }
        if (fallback != null) {
            return fallback.format(FMT);
        }
        return "";
    }

    private boolean matchTableNumber(String actualTable, String queryTable) {
        if (actualTable == null || queryTable == null) return false;
        String a = actualTable.trim().toLowerCase();
        String q = queryTable.trim().toLowerCase();
        if (a.contains(q) || q.contains(a)) return true;
        String aNorm = a.replaceAll("^([a-z]+)0+(\\d+)$", "$1$2");
        String qNorm = q.replaceAll("^([a-z]+)0+(\\d+)$", "$1$2");
        return aNorm.contains(qNorm) || qNorm.contains(aNorm);
    }
}
