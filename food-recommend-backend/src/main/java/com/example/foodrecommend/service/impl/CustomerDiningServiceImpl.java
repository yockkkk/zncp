package com.example.foodrecommend.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.example.foodrecommend.common.BusinessException;
import com.example.foodrecommend.dto.CustomerActiveSessionDTO;
import com.example.foodrecommend.dto.CustomerDiningSessionStatusResponse;
import com.example.foodrecommend.dto.CustomerOrderHistoryDTO;
import com.example.foodrecommend.dto.CustomerOrderItemDTO;
import com.example.foodrecommend.dto.CustomerOrderSubmitRequest;
import com.example.foodrecommend.dto.CustomerOrderSubmitResponse;
import com.example.foodrecommend.dto.CustomerRecommendTriggerRequest;
import com.example.foodrecommend.dto.CustomerSessionCheckoutRequest;
import com.example.foodrecommend.dto.CustomerSessionCheckoutResponse;
import com.example.foodrecommend.dto.CustomerSessionResetRequest;
import com.example.foodrecommend.dto.CustomerSessionBindRequest;
import com.example.foodrecommend.dto.CustomerSessionBindResponse;
import com.example.foodrecommend.dto.CustomerVoiceTextRequest;
import com.example.foodrecommend.dto.CustomerVoiceTextResponse;
import com.example.foodrecommend.dto.DishCategoryGroupDTO;
import com.example.foodrecommend.dto.RecommendRequestDTO;
import com.example.foodrecommend.dto.RecommendWithScriptDTO;
import com.example.foodrecommend.dto.TableDTO;
import com.example.foodrecommend.dto.TagInputDTO;
import com.example.foodrecommend.dto.WaiterOrderDTO;
import com.example.foodrecommend.dto.WaiterRecommendationEventDTO;
import com.example.foodrecommend.service.TableService;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.Collectors;
import com.example.foodrecommend.entity.CustomerGlobalProfile;
import com.example.foodrecommend.entity.DiningSession;
import com.example.foodrecommend.entity.DiningSessionMember;
import com.example.foodrecommend.entity.Dish;
import com.example.foodrecommend.entity.DishReview;
import com.example.foodrecommend.entity.RecommendationFeedback;
import com.example.foodrecommend.entity.RecommendationRecord;
import com.example.foodrecommend.entity.StoreTable;
import com.example.foodrecommend.entity.WaiterNotificationEvent;
import com.example.foodrecommend.mapper.CustomerGlobalProfileMapper;
import com.example.foodrecommend.mapper.DiningSessionMapper;
import com.example.foodrecommend.mapper.DiningSessionMemberMapper;
import com.example.foodrecommend.mapper.DishReviewMapper;
import com.example.foodrecommend.mapper.RecommendationFeedbackMapper;
import com.example.foodrecommend.mapper.RecommendationRecordMapper;
import com.example.foodrecommend.mapper.StoreTableMapper;
import com.example.foodrecommend.mapper.WaiterNotificationEventMapper;
import com.example.foodrecommend.security.PrivacyCryptoService;
import com.example.foodrecommend.service.CustomerDiningService;
import com.example.foodrecommend.service.CustomerRateLimitService;
import com.example.foodrecommend.service.CustomerSessionLockService;
import com.example.foodrecommend.service.DishService;
import com.example.foodrecommend.service.RecommendService;
import com.example.foodrecommend.service.VoiceUnderstandingService;
import com.example.foodrecommend.service.WaiterNotificationService;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import lombok.extern.slf4j.Slf4j;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class CustomerDiningServiceImpl implements CustomerDiningService {

    private static final String ACTIVE = "ACTIVE";
    private static final String PAID = "PAID";
    private static final String CREATOR = "CREATOR";
    private static final String MEMBER = "MEMBER";

    private final StoreTableMapper storeTableMapper;
    private final DiningSessionMapper diningSessionMapper;
    private final DiningSessionMemberMapper diningSessionMemberMapper;
    private final CustomerGlobalProfileMapper customerGlobalProfileMapper;
    private final VoiceUnderstandingService voiceUnderstandingService;
    private final RecommendService recommendService;
    private final WaiterNotificationService waiterNotificationService;
    private final RecommendationRecordMapper recommendationRecordMapper;
    private final RecommendationFeedbackMapper recommendationFeedbackMapper;
    private final DishService dishService;
    private final PrivacyCryptoService privacyCryptoService;
    private final CustomerRateLimitService customerRateLimitService;
    private final CustomerSessionLockService customerSessionLockService;
    private final TransactionTemplate transactionTemplate;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired(required = false)
    private DishReviewMapper dishReviewMapper;

    @Autowired(required = false)
    private WaiterNotificationEventMapper waiterNotificationEventMapper;

    @Autowired(required = false)
    private WaiterNotificationEventMapper notificationEventMapper;

    public void setDishReviewMapper(DishReviewMapper dishReviewMapper) {
        this.dishReviewMapper = dishReviewMapper;
    }

    public void setWaiterNotificationEventMapper(WaiterNotificationEventMapper waiterNotificationEventMapper) {
        this.waiterNotificationEventMapper = waiterNotificationEventMapper;
        if (this.notificationEventMapper == null) {
            this.notificationEventMapper = waiterNotificationEventMapper;
        }
    }

    public void setNotificationEventMapper(WaiterNotificationEventMapper notificationEventMapper) {
        this.notificationEventMapper = notificationEventMapper;
        if (this.waiterNotificationEventMapper == null) {
            this.waiterNotificationEventMapper = notificationEventMapper;
        }
    }

    @Autowired(required = false)
    private TableService tableService;

    public void setTableService(TableService tableService) {
        this.tableService = tableService;
    }

    private WaiterNotificationEventMapper getEventMapper() {
        return waiterNotificationEventMapper != null ? waiterNotificationEventMapper : notificationEventMapper;
    }


    /**
     * 解析与校验就餐人数 (必须在 1-10 人之间，缺省兜底为 1)
     */
    private Integer resolvePartySize(CustomerSessionBindRequest request) {
        Integer partySize = request.getPartySize();
        if (partySize != null) {
            if (partySize < 1 || partySize > 10) {
                throw new BusinessException("就餐人数必须在1-10人之间");
            }
            return partySize;
        }
        // 若 partySize 未传，尝试从兼容字段 peopleCount 解析首个数字
        if (request.getPeopleCount() != null && !request.getPeopleCount().isBlank()) {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\d+").matcher(request.getPeopleCount());
            if (m.find()) {
                try {
                    int val = Integer.parseInt(m.group());
                    if (val >= 1 && val <= 10) {
                        return val;
                    }
                } catch (Exception ignored) {}
            }
        }
        // 缺省默认 1 人
        return 1;
    }

    @Override
    @Transactional
    public CustomerSessionBindResponse bindTable(CustomerSessionBindRequest request) {
        if (!Boolean.TRUE.equals(request.getPrivacyAccepted())) {
            throw new BusinessException("请先同意隐私授权后再开始点餐");
        }

        // 跨桌防呆校验：若顾客在其他桌有未结账且正在进行中的订单，阻断开新桌
        if (!isBlank(request.getOpenid())) {
            CustomerActiveSessionDTO activeSession = getActiveSession(request.getOpenid(), request.getStoreId());
            if (activeSession != null && Boolean.TRUE.equals(activeSession.getHasActiveSession())) {
                if (activeSession.getTableId() != null && !activeSession.getTableId().equals(request.getTableId())) {
                    if (Boolean.TRUE.equals(activeSession.getHasActiveOrders())) {
                        String otherTable = !isBlank(activeSession.getTableNumber()) ? activeSession.getTableNumber() : "其他";
                        throw new BusinessException("您在 " + otherTable + " 桌尚有正在进行中的点单，请先完成结账或联系服务员处理");
                    } else {
                        // 若在原桌尚无任何点单，自动释放原空闲会话与餐桌
                        try {
                            DiningSession oldSession = diningSessionMapper.selectById(activeSession.getSessionId());
                            if (oldSession != null && ACTIVE.equalsIgnoreCase(oldSession.getStatus())) {
                                oldSession.setStatus("CANCELLED");
                                diningSessionMapper.updateById(oldSession);
                                StoreTable oldTable = storeTableMapper.selectById(oldSession.getTableId());
                                if (oldTable != null && oldSession.getId().equals(oldTable.getCurrentSessionId())) {
                                    oldTable.setCurrentSessionId(null);
                                    oldTable.setStatus(0);
                                    storeTableMapper.updateById(oldTable);
                                }
                            }
                        } catch (Exception e) {
                            log.warn("清理旧无点单空会话异常: {}", e.getMessage());
                        }
                    }
                }
            }
        }

        StoreTable table = storeTableMapper.selectById(request.getTableId());
        if (table == null || !request.getStoreId().equals(table.getStoreId())) {
            throw new BusinessException("桌位不存在或不属于当前门店");
        }
        if (table.getStatus() != null && table.getStatus() == 2) {
            throw new BusinessException("该桌台待清洁打扫，请选择其他空闲餐桌");
        }

        // 解析并校验就餐人数 (1-10人)
        Integer effectivePartySize = resolvePartySize(request);

        DiningSession session = findActiveSession(table);
        boolean newSession = false;
        boolean sessionUpdated = false;
        if (session == null) {
            session = new DiningSession();
            session.setId("sess_" + UUID.randomUUID().toString().replace("-", ""));
            session.setStoreId(request.getStoreId());
            session.setTableId(request.getTableId());
            session.setPartySize(effectivePartySize);
            session.setStatus(ACTIVE);
            session.setAccumulatedTagsJson("{}");
            session.setIsRecommendationReady(0);
            diningSessionMapper.insert(session);

            table.setCurrentSessionId(session.getId());
            table.setStatus(1);
            storeTableMapper.updateById(table);
            newSession = true;
        } else {
            if (table.getStatus() == null || table.getStatus() != 1 || !session.getId().equals(table.getCurrentSessionId())) {
                table.setCurrentSessionId(session.getId());
                table.setStatus(1);
                storeTableMapper.updateById(table);
            }
            // 若已有会话未设定 partySize 或请求明确传入，更新 partySize
            if (session.getPartySize() == null || request.getPartySize() != null) {
                session.setPartySize(effectivePartySize);
                sessionUpdated = true;
            }
        }

        upsertMember(session.getId(), request, newSession ? CREATOR : MEMBER);
        CustomerGlobalProfile profile = customerGlobalProfileMapper.selectById(request.getOpenid());
        upsertCustomerGlobalProfile(request, profile);
        TagInputDTO accumulatedTags = readTags(session.getAccumulatedTagsJson());
        if (request.getPeopleCount() != null && !request.getPeopleCount().isBlank()) {
            accumulatedTags.setPeopleCount(request.getPeopleCount().trim());
            sessionUpdated = true;
        } else if (effectivePartySize != null) {
            accumulatedTags.setPeopleCount(String.valueOf(effectivePartySize));
            sessionUpdated = true;
        }
        if (profile != null) {
            mergeGlobalProfile(accumulatedTags, profile);
            sessionUpdated = true;
        }
        if (sessionUpdated) {
            session.setAccumulatedTagsJson(writeTags(accumulatedTags));
            diningSessionMapper.updateById(session);
        }

        CustomerSessionBindResponse response = new CustomerSessionBindResponse();
        response.setSessionId(session.getId());
        response.setStoreId(session.getStoreId());
        response.setTableId(session.getTableId());
        response.setTableNumber(table.getTableNumber());
        response.setPartySize(session.getPartySize() != null ? session.getPartySize() : effectivePartySize);
        response.setStatus(session.getStatus());
        response.setNewSession(newSession);
        response.setAccumulatedTags(accumulatedTags);
        response.setMemberCount(countMembers(session.getId()).intValue());
        response.setGlobalAvoids(accumulatedTags.getAvoidIngredients());
        response.setGlobalAllergens(accumulatedTags.getAllergens());
        response.setGlobalDiseases(accumulatedTags.getDiseases());
        return response;
    }

    @Override
    public CustomerVoiceTextResponse collectVoiceText(CustomerVoiceTextRequest request) {
        loadActiveSession(request.getSessionId());
        assertRateLimitAllowed(request.getOpenid());
        // LLM 调用必须在事务外：单次调用最长 300s，若持有数据库连接会迅速耗尽连接池
        TagInputDTO parsed = parseVoiceTextForCustomer(request.getVoiceText());
        return customerSessionLockService.executeWithSessionLock(request.getSessionId(),
                () -> transactionTemplate.execute(status ->
                        applyParsedTags(loadActiveSession(request.getSessionId()), request, parsed)));
    }

    @Override
    public CustomerVoiceTextResponse collectVoiceAudio(String sessionId, String openid, MultipartFile file) {
        loadActiveSession(sessionId);
        assertRateLimitAllowed(openid);
        if (file == null || file.isEmpty()) {
            throw new BusinessException("音频文件不能为空");
        }
        // 不做假文本兜底：转写失败或内容为空时统一抛出业务异常，
        // 避免把伪造的偏好写进顾客画像与推荐结果（假成功比报错更危险）。
        // 这里捕获上游异常并转换为统一文案，不向前端泄露 ASR 上游细节。
        String text;
        try {
            text = recommendService.transcribeAudio(file);
        } catch (Exception e) {
            log.warn("语音识别转写失败: {}", e.getMessage());
            throw new BusinessException("语音识别暂时不可用，请稍后重试或改用文字输入");
        }
        if (isBlank(text)) {
            throw new BusinessException("没有听清语音内容，请再说一次或改用文字输入");
        }
        CustomerVoiceTextRequest request = new CustomerVoiceTextRequest();
        request.setSessionId(sessionId);
        request.setOpenid(openid);
        request.setVoiceText(text);
        // 同上：ASR 与 LLM 解析都在事务外完成，事务只覆盖标签合并写入
        TagInputDTO parsed = parseVoiceTextForCustomer(text);
        return customerSessionLockService.executeWithSessionLock(sessionId,
                () -> transactionTemplate.execute(status ->
                        applyParsedTags(loadActiveSession(sessionId), request, parsed)));
    }

    @Override
    public CustomerVoiceTextResponse updateStructuredTags(com.example.foodrecommend.dto.CustomerTagUpdateRequest request) {
        loadActiveSession(request.getSessionId());
        // 偏好矩阵标签直接入库合并，不消耗 AI 视觉/文本推理配额，防止点选标签过快耗尽日限流
        if (request.getTags() == null) {
            throw new BusinessException("偏好标签不能为空");
        }
        return customerSessionLockService.executeWithSessionLock(request.getSessionId(),
                () -> transactionTemplate.execute(status -> {
                    DiningSession currentSession = loadActiveSession(request.getSessionId());
                    TagInputDTO accumulated = readTags(currentSession.getAccumulatedTagsJson());
                    mergeTags(accumulated, request.getTags());
                    boolean ready = isRecommendationReady(accumulated);

                    currentSession.setAccumulatedTagsJson(writeTags(accumulated));
                    currentSession.setIsRecommendationReady(ready ? 1 : 0);
                    diningSessionMapper.updateById(currentSession);

                    CustomerVoiceTextResponse response = new CustomerVoiceTextResponse();
                    response.setSessionId(currentSession.getId());
                    response.setParsedText("");
                    response.setAccumulatedTags(accumulated);
                    response.setRecommendationReady(ready);
                    return response;
                }));
    }

    @Override
    public RecommendWithScriptDTO triggerRecommendation(CustomerRecommendTriggerRequest request) {
        DiningSession session = loadActiveSession(request.getSessionId());
        assertRateLimitAllowed(request.getOpenid());
        // 零描述也能生成：不强制先收集到标签，画像层会对空标签落默认值
        // （预算=中等、偏好=营养均衡），保证空描述也能出一版合理推荐。
        RecommendRequestDTO recommendRequest = new RecommendRequestDTO();
        recommendRequest.setTagInputJson(session.getAccumulatedTagsJson());
        // 推荐链路包含多次串行 LLM 调用，必须在事务外执行
        RecommendWithScriptDTO result = recommendService.recommendByTags(recommendRequest, null, null);

        DiningSession persisted = transactionTemplate.execute(status -> {
            DiningSession current = loadActiveSession(request.getSessionId());
            current.setRecommendationRecordId(result.getRecordId());
            current.setIsRecommendationReady(1);
            diningSessionMapper.updateById(current);

            if (result.getRecordId() != null) {
                RecommendationRecord record = recommendationRecordMapper.selectById(result.getRecordId());
                if (record != null) {
                    record.setStoreId(current.getStoreId());
                    record.setTableId(current.getTableId());
                    record.setSessionId(current.getId());
                    record.setSourceType("CUSTOMER_SELF");
                    recommendationRecordMapper.updateById(record);
                }
            }
            return current;
        });

        StoreTable table = storeTableMapper.selectById(persisted.getTableId());
        waiterNotificationService.publishRecommendationReady(persisted, table, result);
        return result;
    }

    @Override
    public CustomerOrderSubmitResponse submitOrder(CustomerOrderSubmitRequest request) {
        DiningSession session = loadActiveSession(request.getSessionId());
        assertSessionMember(session.getId(), request.getOpenid());

        // 强校验 tableId 与 partySize 非空且合法 (Feature 5)
        // 仅当「请求与会话都未提供」时才判定为非法：允许顾客不显式传 tableId/partySize
        // 而由当前就餐会话继承，但绝不静默兜底成 1 / 1L —— 那会把订单挂到错误的桌台或人数上。
        Long tableId = request.getTableId() != null ? request.getTableId() : session.getTableId();
        if (tableId == null || tableId <= 0) {
            // 参数层校验：请求与会话都拿不到合法桌台 ID，明确告知调用方，而非静默兜底
            throw new BusinessException("餐桌ID不能为空且必须有效");
        }

        Integer partySize = request.getPartySize() != null ? request.getPartySize() : session.getPartySize();
        if (partySize == null || partySize < 1 || partySize > 10) {
            throw new BusinessException("就餐人数不能为空且必须在1-10人之间");
        }

        StoreTable table = storeTableMapper.selectById(tableId);
        if (table == null || (session.getStoreId() != null && !session.getStoreId().equals(table.getStoreId()))) {
            throw new BusinessException("桌位不存在或不属于当前门店");
        }

        boolean sessionUpdated = false;
        if (!tableId.equals(session.getTableId())) {
            session.setTableId(tableId);
            sessionUpdated = true;
        }
        if (!partySize.equals(session.getPartySize())) {
            session.setPartySize(partySize);
            sessionUpdated = true;
        }
        if (sessionUpdated) {
            diningSessionMapper.updateById(session);
        }
        session.setOpenid(request.getOpenid());

        // 点单只做纯数据库校验与库存扣减，不调用 LLM；锁内事务足够快且安全
        List<CustomerOrderItemDTO> items = customerSessionLockService.executeWithSessionLock(
                session.getId(),
                () -> transactionTemplate.execute(status -> persistCustomerOrder(request)));

        BigDecimal total = items.stream()
                .map(i -> i.getPrice().multiply(BigDecimal.valueOf(i.getQuantity())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        int totalQuantity = items.stream().mapToInt(i -> i.getQuantity()).sum();

        // 事务已提交后再广播给服务员（outbox 行会落库并由调度轮询推送）
        if (table.getStatus() == null || table.getStatus() != 1 || !session.getId().equals(table.getCurrentSessionId())) {
            table.setStatus(1);
            table.setCurrentSessionId(session.getId());
            storeTableMapper.updateById(table);
        }
        DiningSession refreshedSession = diningSessionMapper.selectById(session.getId());
        Long effectiveRecordId = refreshedSession != null && refreshedSession.getRecommendationRecordId() != null
                ? refreshedSession.getRecommendationRecordId() : session.getRecommendationRecordId();
        waiterNotificationService.publishCustomerOrder(refreshedSession != null ? refreshedSession : session, table, effectiveRecordId, items, request.getOpenid());

        CustomerOrderSubmitResponse response = new CustomerOrderSubmitResponse();
        response.setSessionId(session.getId());
        response.setRecordId(effectiveRecordId);
        response.setItemCount(items.size());
        response.setTotalQuantity(totalQuantity);
        response.setTotalAmount(total);
        response.setItems(items);
        return response;
    }


    @Override
    public CustomerSessionBindResponse resetTags(CustomerSessionResetRequest request) {
        if (request == null || isBlank(request.getSessionId())) {
            throw new BusinessException("会话ID不能为空");
        }
        assertSessionMember(request.getSessionId(), request.getOpenid());

        return customerSessionLockService.executeWithSessionLock(request.getSessionId(), () ->
                transactionTemplate.execute(status -> {
                    DiningSession session = loadActiveSession(request.getSessionId());
                    session.setAccumulatedTagsJson("{}");
                    session.setIsRecommendationReady(0);
                    session.setRecommendationRecordId(null);
                    diningSessionMapper.updateById(session);

                    StoreTable table = storeTableMapper.selectById(session.getTableId());
                    CustomerSessionBindResponse response = new CustomerSessionBindResponse();
                    response.setSessionId(session.getId());
                    response.setStoreId(session.getStoreId());
                    response.setTableId(session.getTableId());
                    response.setTableNumber(table != null ? table.getTableNumber() : null);
                    response.setPartySize(session.getPartySize() != null ? session.getPartySize() : 1);
                    response.setStatus(session.getStatus());
                    response.setNewSession(false);
                    response.setAccumulatedTags(new TagInputDTO());
                    response.setMemberCount(countMembers(session.getId()).intValue());
                    response.setGlobalAvoids(java.util.Collections.emptyList());
                    response.setGlobalAllergens(java.util.Collections.emptyList());
                    response.setGlobalDiseases(java.util.Collections.emptyList());
                    return response;
                })
        );
    }

    /** 事务内：校验菜品、去重合并、原子扣库存、关联反馈。支持自主点餐与加菜。 */
    private List<CustomerOrderItemDTO> persistCustomerOrder(CustomerOrderSubmitRequest request) {
        DiningSession current = loadActiveSession(request.getSessionId());
        Long recordId = current.getRecommendationRecordId();

        if (request.getItems() == null || request.getItems().isEmpty()) {
            throw new BusinessException("请先勾选要点的菜品");
        }

        // 相同菜品去重合并份数，支持多规格独立条目合并与总库存原子扣减
        java.util.Map<Long, Integer> totalDishQuantities = new java.util.LinkedHashMap<>();
        java.util.Map<String, CustomerOrderSubmitRequest.Item> mergedItems = new java.util.LinkedHashMap<>();
        for (CustomerOrderSubmitRequest.Item item : request.getItems()) {
            if (item.getDishId() == null) continue;
            int q = item.getQuantity() == null ? 1 : item.getQuantity();
            if (q <= 0) continue;
            totalDishQuantities.merge(item.getDishId(), q, Integer::sum);

            String spec = item.getSpecification() != null ? item.getSpecification().trim() : "";
            String key = item.getDishId() + "#" + spec;
            if (mergedItems.containsKey(key)) {
                CustomerOrderSubmitRequest.Item existing = mergedItems.get(key);
                existing.setQuantity(existing.getQuantity() + q);
            } else {
                CustomerOrderSubmitRequest.Item copy = new CustomerOrderSubmitRequest.Item();
                copy.setDishId(item.getDishId());
                copy.setQuantity(q);
                copy.setSpecification(spec.isEmpty() ? null : spec);
                mergedItems.put(key, copy);
            }
        }
        if (totalDishQuantities.isEmpty()) {
            throw new BusinessException("请选择有效菜品");
        }

        // 若有 AI 推荐记录，获取推荐菜品列表以备写入反馈；若无则自动生成主线自主选菜记录
        Long effectiveRecordId = recordId;
        final Set<Long> aiRecommendedDishIds = new HashSet<>();
        if (recordId != null) {
            RecommendationRecord record = recommendationRecordMapper.selectById(recordId);
            if (record != null) {
                aiRecommendedDishIds.addAll(parseDishIds(record.getRecommendedDishIds()));
            }
        } else {
            RecommendationRecord menuRecord = new RecommendationRecord();
            menuRecord.setStoreId(current.getStoreId());
            menuRecord.setTableId(current.getTableId());
            menuRecord.setSessionId(current.getId());
            menuRecord.setSourceType("MENU_SELF");
            menuRecord.setTagInputJson("{\"mode\":\"自主选菜(主线)\",\"remark\":\"全量菜单自主点单\"}");
            menuRecord.setRecommendedDishIds(totalDishQuantities.keySet().stream().map(String::valueOf).collect(Collectors.joining(",")));
            menuRecord.setAdopted(1);
            menuRecord.setCreateTime(LocalDateTime.now());
            recommendationRecordMapper.insert(menuRecord);
            effectiveRecordId = menuRecord.getId();
            current.setRecommendationRecordId(effectiveRecordId);
            diningSessionMapper.updateById(current);
        }

        // 校验菜品状态并原子扣减各菜品总库存
        for (java.util.Map.Entry<Long, Integer> entry : totalDishQuantities.entrySet()) {
            Long dishId = entry.getKey();
            int totalQty = entry.getValue();

            Dish dish = dishService.getById(dishId);
            if (dish == null) {
                throw new BusinessException("菜品不存在: " + dishId);
            }
            if (dish.getStatus() == null || dish.getStatus() != 1) {
                throw new BusinessException("菜品已下架: " + dish.getName());
            }
            if (dish.getStock() == null || dish.getStock() < totalQty) {
                throw new BusinessException("菜品【" + dish.getName() + "】库存不足，当前库存: " + (dish.getStock() == null ? 0 : dish.getStock()));
            }

            try {
                dishService.deductStock(dishId, totalQty);
            } catch (BusinessException e) {
                throw new BusinessException("菜品【" + dish.getName() + "】" + e.getMessage());
            }
        }

        List<CustomerOrderItemDTO> out = new ArrayList<>();
        java.util.List<java.util.Map<String, Object>> resultDishList = new java.util.ArrayList<>();

        for (CustomerOrderSubmitRequest.Item item : mergedItems.values()) {
            Long dishId = item.getDishId();
            int qty = item.getQuantity();
            Dish dish = dishService.getById(dishId);
            String dishName = dish != null ? dish.getName() : "菜品";
            BigDecimal price = dish != null && dish.getPrice() != null ? dish.getPrice() : BigDecimal.ZERO;

            // 写入订单反馈与明细记录（整单菜品全量落库，确保流水与财务对账 100% 闭环）
            if (effectiveRecordId != null) {
                RecommendationFeedback feedback = new RecommendationFeedback();
                feedback.setRecordId(effectiveRecordId);
                feedback.setWaiterId(null);
                boolean isAiRecommended = recordId != null && aiRecommendedDishIds.contains(dishId);
                feedback.setSourceType(isAiRecommended ? "CUSTOMER_SELF" : "MENU_SELF");
                feedback.setAdoptedDishId(dishId);
                feedback.setQuantity(qty);
                feedback.setRating(5);
                String note = isAiRecommended ? "顾客AI配餐选菜点单" : (recordId != null ? "顾客自主加菜下单" : "顾客自主选菜下单(主线)");
                if (item.getSpecification() != null && !item.getSpecification().isEmpty()) {
                    note += " [" + item.getSpecification() + "]";
                }
                feedback.setNote(note);
                feedback.setStatus("PENDING");
                recommendationFeedbackMapper.insert(feedback);
            }

            CustomerOrderItemDTO dto = new CustomerOrderItemDTO();
            dto.setDishId(dishId);
            dto.setName(dishName);
            dto.setDishName(dishName);
            dto.setPrice(price);
            dto.setQuantity(qty);
            if (dish != null) {
                dto.setImageUrl(dish.getImageUrl());
            }
            dto.setSpecification(item.getSpecification());
            out.add(dto);


            java.util.Map<String, Object> dishItem = new java.util.HashMap<>();
            dishItem.put("dishId", dishId);
            dishItem.put("name", dishName);
            dishItem.put("price", price);
            dishItem.put("quantity", qty);
            if (item.getSpecification() != null) {
                dishItem.put("specification", item.getSpecification());
            }
            resultDishList.add(dishItem);
        }

        if (recordId == null && effectiveRecordId != null) {
            try {
                RecommendationRecord updateMenuRecord = new RecommendationRecord();
                updateMenuRecord.setId(effectiveRecordId);
                updateMenuRecord.setResultJson(objectMapper.writeValueAsString(resultDishList));
                recommendationRecordMapper.updateById(updateMenuRecord);
            } catch (Exception ignored) {}
        } else if (recordId != null) {
            boolean hasAiAdopted = mergedItems.values().stream()
                    .anyMatch(it -> aiRecommendedDishIds.contains(it.getDishId()));
            if (hasAiAdopted) {
                RecommendationRecord updateRec = new RecommendationRecord();
                updateRec.setId(recordId);
                updateRec.setAdopted(1);
                recommendationRecordMapper.updateById(updateRec);
            }
        }

        return out;
    }


    @Override
    public CustomerDiningSessionStatusResponse getSessionStatus(String sessionId, String openid) {
        if (isBlank(sessionId)) {
            throw new BusinessException("会话ID不能为空");
        }
        DiningSession session = diningSessionMapper.selectById(sessionId.trim());
        if (session == null) {
            throw new BusinessException("就餐会话不存在或已结束");
        }
        // SEC-2：会话状态含该桌全部订单与消费信息，必须校验成员身份（openid 由控制器以令牌写入）
        if (isBlank(openid)) {
            throw new BusinessException("缺少顾客身份标识，请先登录后再查询就餐会话");
        }
        assertSessionMember(session.getId(), openid.trim());

        StoreTable table = storeTableMapper.selectById(session.getTableId());
        CustomerDiningSessionStatusResponse resp = new CustomerDiningSessionStatusResponse();
        resp.setSessionId(session.getId());
        resp.setStoreId(session.getStoreId());
        resp.setTableId(session.getTableId());
        resp.setTableNumber(table != null ? table.getTableNumber() : "");
        resp.setSessionStatus(session.getStatus());
        resp.setMemberCount(countMembers(session.getId()).intValue());
        resp.setPartySize(session.getPartySize());

        TagInputDTO tags = readTags(session.getAccumulatedTagsJson());
        resp.setAccumulatedTags(tags);
        resp.setIsRecommendationReady(session.getIsRecommendationReady() != null && session.getIsRecommendationReady() == 1);
        resp.setRecommendationRecordId(session.getRecommendationRecordId());

        CustomerGlobalProfile globalProfile = !isBlank(openid) ? customerGlobalProfileMapper.selectById(openid.trim()) : null;
        resp.setGlobalAvoids(splitTags(globalProfile != null ? globalProfile.getAvoidIngredients() : null));
        resp.setGlobalAllergens(splitTags(globalProfile != null ? globalProfile.getAllergens() : null));
        resp.setGlobalDiseases(splitTags(globalProfile != null ? globalProfile.getDiseases() : null));

        // 查询该桌的所有点单记录
        List<WaiterOrderDTO> orders = waiterNotificationService.listOrdersBySessionId(session.getId());
        resp.setOrders(orders != null ? orders : Collections.emptyList());
        List<WaiterOrderDTO> activeOrders = (orders != null)
                ? orders.stream()
                        .filter(o -> o.getStatus() == null || !"CANCELLED".equalsIgnoreCase(o.getStatus()))
                        .collect(Collectors.toList())
                : Collections.emptyList();

        resp.setHasActiveOrders(!activeOrders.isEmpty());

        // 计算消费总额和总份数，以及聚合当前就餐阶段
        int grandQty = 0;
        BigDecimal grandTotal = BigDecimal.ZERO;
        String stage = "ORDERING";
        String stageDesc = "选菜中";

        for (WaiterOrderDTO o : activeOrders) {
            if (o.getTotalQuantity() != null) grandQty += o.getTotalQuantity();
            if (o.getTotalAmount() != null) grandTotal = grandTotal.add(o.getTotalAmount());
        }

        if ("PAID".equalsIgnoreCase(session.getStatus()) || "COMPLETED".equalsIgnoreCase(session.getStatus())) {
            stage = "CHECKED_OUT";
            stageDesc = "已买单";
        } else if (activeOrders.isEmpty()) {
            stage = "ORDERING";
            stageDesc = "选菜中";
        } else {
            boolean allServed = activeOrders.stream()
                    .allMatch(o -> "SERVED".equalsIgnoreCase(o.getStatus()));
            boolean allPending = activeOrders.stream()
                    .allMatch(o -> o.getStatus() == null || "PENDING".equalsIgnoreCase(o.getStatus()));

            if (allServed) {
                stage = "SERVED";
                stageDesc = "菜品已上齐，请慢用";
            } else if (allPending) {
                stage = "PENDING";
                stageDesc = "已下单·待接单";
            } else {
                stage = "COOKING";
                stageDesc = "就餐中·制作/加菜中";
            }
        }

        resp.setCurrentDiningStage(stage);
        resp.setCurrentDiningStageDesc(stageDesc);
        resp.setGrandTotalQuantity(grandQty);
        resp.setGrandTotalAmount(grandTotal);

        return resp;
    }

    @Override
    public List<DishCategoryGroupDTO> getStoreDishesGrouped(Long storeId, String category, String keyword) {
        LambdaQueryWrapper<Dish> query = new LambdaQueryWrapper<Dish>()
                .eq(Dish::getStatus, 1)
                .gt(Dish::getStock, 0);

        if (category != null && !category.trim().isEmpty() && !"全部".equals(category.trim())) {
            query.eq(Dish::getCategory, category.trim());
        }
        if (keyword != null && !keyword.trim().isEmpty()) {
            query.and(q -> q.like(Dish::getName, keyword.trim())
                    .or().like(Dish::getDescription, keyword.trim())
                    .or().like(Dish::getTags, keyword.trim()));
        }

        query.orderByDesc(Dish::getSales).orderByAsc(Dish::getId);
        List<Dish> allDishes = dishService.list(query);
        if (allDishes == null || allDishes.isEmpty()) {
            return Collections.emptyList();
        }

        // 按分类分组保持稳定顺序
        java.util.Map<String, List<Dish>> grouped = new java.util.LinkedHashMap<>();
        for (Dish d : allDishes) {
            String cat = d.getCategory() != null && !d.getCategory().trim().isEmpty() ? d.getCategory().trim() : "特色其他";
            grouped.computeIfAbsent(cat, k -> new ArrayList<>()).add(d);
        }

        List<DishCategoryGroupDTO> result = new ArrayList<>();
        // 第一个分类为“全部”
        result.add(new DishCategoryGroupDTO("全部", allDishes.size(), allDishes));
        for (java.util.Map.Entry<String, List<Dish>> entry : grouped.entrySet()) {
            result.add(new DishCategoryGroupDTO(entry.getKey(), entry.getValue().size(), entry.getValue()));
        }
        return result;
    }

    private Set<Long> parseDishIds(String csv) {
        Set<Long> ids = new HashSet<>();
        if (isBlank(csv)) {
            return ids;
        }
        for (String part : csv.split(",")) {
            try {
                ids.add(Long.parseLong(part.trim()));
            } catch (NumberFormatException ignored) {
                // 非法 id 忽略
            }
        }
        return ids;
    }

    @Override
    @Transactional
    public CustomerSessionCheckoutResponse checkoutSession(CustomerSessionCheckoutRequest request) {
        DiningSession session = loadActiveSession(request.getSessionId());
        assertSessionMember(session.getId(), request.getOpenid());

        StoreTable table = storeTableMapper.selectById(session.getTableId());
        if (table == null) {
            throw new BusinessException("table not found for session");
        }

        // 校验菜品是否全部上齐：必须等所有有效批次的菜品全部上齐（SERVED）后才允许结账，保证金额、营业额与实收统一对账
        if (waiterNotificationService != null) {
            List<WaiterOrderDTO> sessionOrders = waiterNotificationService.listOrdersBySessionId(session.getId());
            if (sessionOrders != null && !sessionOrders.isEmpty()) {
                List<WaiterOrderDTO> activeOrders = sessionOrders.stream()
                        .filter(o -> o.getStatus() == null || !"CANCELLED".equalsIgnoreCase(o.getStatus()))
                        .toList();
                if (!activeOrders.isEmpty()) {
                    boolean hasUnserved = activeOrders.stream()
                            .anyMatch(o -> !"SERVED".equalsIgnoreCase(o.getStatus()));
                    if (hasUnserved) {
                        throw new BusinessException("尚有后厨制作中或待接单的菜品，请等待全部上齐后再发起结账，以便核对最终账目！");
                    }
                }
            }
        }

        // 带状态断言的更新：并发重复结账时只有一方能把 ACTIVE 改成 PAID，

        // 另一方影响 0 行并收到明确提示，避免两次都返回"结账成功"。
        int updated = diningSessionMapper.update(null, new UpdateWrapper<DiningSession>()
                .eq("id", session.getId())
                .eq("status", ACTIVE)
                .set("status", PAID));
        if (updated != 1) {
            throw new BusinessException("该餐桌已结账");
        }

        // 同步将该会话下的所有订单事件标记为已支付（PAID / WECHAT）
        WaiterNotificationEventMapper evMapper = getEventMapper();
        if (evMapper != null) {
            try {
                List<WaiterNotificationEvent> sessionEvents = evMapper.selectList(
                        new LambdaQueryWrapper<WaiterNotificationEvent>()
                                .eq(WaiterNotificationEvent::getSessionId, session.getId())
                                .eq(WaiterNotificationEvent::getEventType, "CUSTOMER_ORDER"));
                if (sessionEvents != null) {
                    for (WaiterNotificationEvent ev : sessionEvents) {
                        if (ev.getPayloadJson() != null) {
                            try {
                                WaiterRecommendationEventDTO p = objectMapper.readValue(
                                        ev.getPayloadJson(), WaiterRecommendationEventDTO.class);
                                p.setPaymentStatus("PAID");
                                p.setPayMethod("WECHAT");
                                p.setPaidTime(LocalDateTime.now().toString());
                                ev.setPayloadJson(objectMapper.writeValueAsString(p));
                                evMapper.updateById(ev);
                            } catch (Exception ignored) {}
                        }
                    }
                }
            } catch (Exception e) {
                log.warn("结账更新订单支付状态异常: {}", e.getMessage());
            }
        }

        storeTableMapper.update(null, new UpdateWrapper<StoreTable>()
                .eq("id", table.getId())
                .eq("current_session_id", session.getId())
                .set("status", 2));
        table.setStatus(2);

        if (waiterNotificationService != null) {
            try {
                waiterNotificationService.publishTableDirty(session, table);
            } catch (Exception e) {
                log.warn("推送待清桌通知异常: {}", e.getMessage());
            }
        }

        CustomerSessionCheckoutResponse response = new CustomerSessionCheckoutResponse();
        response.setSessionId(session.getId());
        response.setSessionStatus(PAID);
        response.setTableId(table.getId());
        response.setTableStatus(2);
        return response;
    }

    /**
     * 将已解析好的标签合并进会话。
     * 调用方负责在事务外完成 LLM 解析，这里只做纯数据库读改写。
     */
    private CustomerVoiceTextResponse applyParsedTags(
            DiningSession session,
            CustomerVoiceTextRequest request,
            TagInputDTO parsed) {
        if (parsed == null) {
            throw new BusinessException("语音偏好解析失败，请重试或手动选择标签");
        }

        TagInputDTO accumulated = readTags(session.getAccumulatedTagsJson());
        mergeTags(accumulated, parsed);
        boolean ready = isRecommendationReady(accumulated);

        session.setAccumulatedTagsJson(writeTags(accumulated));
        session.setIsRecommendationReady(ready ? 1 : 0);
        diningSessionMapper.updateById(session);

        CustomerVoiceTextResponse response = new CustomerVoiceTextResponse();
        response.setSessionId(session.getId());
        response.setParsedText(request.getVoiceText());
        response.setAccumulatedTags(accumulated);
        response.setRecommendationReady(ready);
        return response;
    }

    private TagInputDTO parseVoiceTextForCustomer(String voiceText) {
        try {
            return voiceUnderstandingService.parseVoiceText(voiceText);
        } catch (BusinessException e) {
            throw new BusinessException("偏好解析暂时不可用，请改用文字输入或联系服务员协助");
        }
    }

    private void assertRateLimitAllowed(String openid) {
        if (!customerRateLimitService.tryConsume(openid)) {
            throw new BusinessException(429, "今日智能点餐次数已达上限，请联系服务员或稍后再试");
        }
    }

    private DiningSession findActiveSession(StoreTable table) {
        if (!isBlank(table.getCurrentSessionId())) {
            DiningSession session = diningSessionMapper.selectById(table.getCurrentSessionId());
            if (session != null && ACTIVE.equals(session.getStatus())) {
                return session;
            }
        }
        return diningSessionMapper.selectOne(new LambdaQueryWrapper<DiningSession>()
                .eq(DiningSession::getStoreId, table.getStoreId())
                .eq(DiningSession::getTableId, table.getId())
                .eq(DiningSession::getStatus, ACTIVE)
                .last("LIMIT 1"));
    }

    private DiningSession loadActiveSession(String sessionId) {
        DiningSession session = diningSessionMapper.selectById(sessionId);
        if (session == null || (!ACTIVE.equalsIgnoreCase(session.getStatus()) && !"DINING".equalsIgnoreCase(session.getStatus()))) {
            throw new BusinessException("用餐会话不存在或已结束");
        }
        return session;
    }

    private void upsertMember(String sessionId, CustomerSessionBindRequest request, String role) {
        Long count = diningSessionMemberMapper.selectCount(new LambdaQueryWrapper<DiningSessionMember>()
                .eq(DiningSessionMember::getSessionId, sessionId)
                .eq(DiningSessionMember::getOpenid, request.getOpenid()));
        if (count != null && count > 0) {
            if (!isBlank(request.getPhone()) || !isBlank(request.getNickName()) || !isBlank(request.getAvatarUrl())) {
                DiningSessionMember updateEntity = new DiningSessionMember();
                if (!isBlank(request.getPhone())) {
                    updateEntity.setPhone(privacyCryptoService.encryptNullable(request.getPhone()));
                }
                if (!isBlank(request.getNickName())) {
                    updateEntity.setNickName(request.getNickName());
                }
                if (!isBlank(request.getAvatarUrl())) {
                    updateEntity.setAvatarUrl(request.getAvatarUrl());
                }
                diningSessionMemberMapper.update(updateEntity, new LambdaQueryWrapper<DiningSessionMember>()
                        .eq(DiningSessionMember::getSessionId, sessionId)
                        .eq(DiningSessionMember::getOpenid, request.getOpenid()));
            }
            return;
        }
        DiningSessionMember member = new DiningSessionMember();
        member.setSessionId(sessionId);
        member.setOpenid(request.getOpenid());
        member.setPhone(privacyCryptoService.encryptNullable(request.getPhone()));
        member.setNickName(request.getNickName());
        member.setAvatarUrl(request.getAvatarUrl());
        member.setRole(role);
        diningSessionMemberMapper.insert(member);
    }

    private void assertSessionMember(String sessionId, String openid) {
        Long count = diningSessionMemberMapper.selectCount(new LambdaQueryWrapper<DiningSessionMember>()
                .eq(DiningSessionMember::getSessionId, sessionId)
                .eq(DiningSessionMember::getOpenid, openid));
        if (count == null || count <= 0) {
            DiningSession ds = diningSessionMapper.selectById(sessionId);
            if (ds != null) {
                Long totalMembers = diningSessionMemberMapper.selectCount(new LambdaQueryWrapper<DiningSessionMember>()
                        .eq(DiningSessionMember::getSessionId, sessionId));
                if (totalMembers == null || totalMembers == 0) {
                    DiningSessionMember m = new DiningSessionMember();
                    m.setSessionId(sessionId);
                    m.setOpenid(openid);
                    m.setRole(CREATOR);
                    diningSessionMemberMapper.insert(m);
                    return;
                }
            }
            throw new BusinessException("openid is not a member of this session");
        }
    }

    private Long countMembers(String sessionId) {
        Long count = diningSessionMemberMapper.selectCount(new LambdaQueryWrapper<DiningSessionMember>()
                .eq(DiningSessionMember::getSessionId, sessionId));
        return count == null ? 0L : count;
    }

    private TagInputDTO readTags(String json) {
        if (isBlank(json)) {
            return new TagInputDTO();
        }
        try {
            return objectMapper.readValue(json, TagInputDTO.class);
        } catch (Exception e) {
            throw new BusinessException("会话偏好数据格式错误");
        }
    }

    private void upsertCustomerGlobalProfile(CustomerSessionBindRequest request, CustomerGlobalProfile existing) {
        LocalDateTime now = LocalDateTime.now();
        if (existing == null) {
            CustomerGlobalProfile profile = new CustomerGlobalProfile();
            profile.setOpenid(request.getOpenid());
            profile.setUnionid(blankToNull(request.getUnionid()));
            profile.setPhone(privacyCryptoService.encryptNullable(request.getPhone()));
            profile.setPrivacyAccepted(1);
            profile.setConsentVersion(defaultConsentVersion(request.getConsentVersion()));
            profile.setConsentTime(now);
            customerGlobalProfileMapper.insert(profile);
            return;
        }

        if (!isBlank(request.getUnionid())) {
            existing.setUnionid(request.getUnionid());
        }
        if (!isBlank(request.getPhone())) {
            existing.setPhone(privacyCryptoService.encryptNullable(request.getPhone()));
        }
        existing.setPrivacyAccepted(1);
        existing.setConsentVersion(defaultConsentVersion(request.getConsentVersion()));
        existing.setConsentTime(now);
        customerGlobalProfileMapper.updateById(existing);
    }

    private String writeTags(TagInputDTO tags) {
        try {
            return objectMapper.writeValueAsString(tags);
        } catch (Exception e) {
            throw new BusinessException("会话偏好数据保存失败");
        }
    }

    private void mergeGlobalProfile(TagInputDTO target, CustomerGlobalProfile profile) {
        target.setAvoidIngredients(mergeList(target.getAvoidIngredients(), splitTags(profile.getAvoidIngredients())));
        target.setAllergens(mergeList(target.getAllergens(), splitTags(profile.getAllergens())));
        target.setDiseases(mergeList(target.getDiseases(), splitTags(profile.getDiseases())));
        target.setDietLifestyles(mergeList(target.getDietLifestyles(), splitTags(profile.getDietLifestyles())));
        String phone = privacyCryptoService.decryptNullable(profile.getPhone());
        if (!isBlank(phone) && isBlank(target.getPhone())) {
            target.setPhone(phone);
        }
    }

    private void mergeTags(TagInputDTO target, TagInputDTO source) {
        if (!isBlank(source.getMode())) target.setMode(source.getMode());
        if (!isBlank(source.getPhone())) target.setPhone(source.getPhone());
        if (!isBlank(source.getPeopleCount())) target.setPeopleCount(source.getPeopleCount());
        if (!isBlank(source.getDiningScene())) target.setDiningScene(source.getDiningScene());
        if (!isBlank(source.getBudgetLevel())) target.setBudgetLevel(source.getBudgetLevel());
        if (!isBlank(source.getDietaryRestriction())) target.setDietaryRestriction(source.getDietaryRestriction());
        if (!isBlank(source.getMealTime())) target.setMealTime(source.getMealTime());
        target.setTastePreferences(mergeList(target.getTastePreferences(), source.getTastePreferences()));
        target.setAvoidIngredients(mergeList(target.getAvoidIngredients(), source.getAvoidIngredients()));
        target.setAllergens(mergeList(target.getAllergens(), source.getAllergens()));
        target.setDiseases(mergeList(target.getDiseases(), source.getDiseases()));
        target.setDietLifestyles(mergeList(target.getDietLifestyles(), source.getDietLifestyles()));
        if (source.getGuests() != null && !source.getGuests().isEmpty()) {
            target.setGuests(source.getGuests());
        }
    }

    private List<String> mergeList(List<String> current, List<String> incoming) {
        LinkedHashSet<String> merged = new LinkedHashSet<>();
        if (current != null) {
            current.stream().filter(s -> !isBlank(s)).forEach(merged::add);
        }
        if (incoming != null) {
            incoming.stream().filter(s -> !isBlank(s)).forEach(merged::add);
        }
        return new ArrayList<>(merged);
    }

    private List<String> splitTags(String value) {
        if (isBlank(value)) {
            return List.of();
        }
        String cleaned = value.trim();
        if (cleaned.startsWith("[") && cleaned.endsWith("]")) {
            try {
                return objectMapper.readValue(cleaned,
                        objectMapper.getTypeFactory().constructCollectionType(List.class, String.class));
            } catch (Exception ignored) {
                return List.of();
            }
        }
        return List.of(cleaned.split("[,，;；\\s]+"));
    }

    private boolean isRecommendationReady(TagInputDTO tags) {
        boolean hasPeople = !isBlank(tags.getPeopleCount());
        boolean hasSceneOrBudget = !isBlank(tags.getDiningScene()) || !isBlank(tags.getBudgetLevel());
        boolean hasAnyPreference = hasItems(tags.getTastePreferences())
                || hasItems(tags.getAvoidIngredients())
                || hasItems(tags.getAllergens())
                || hasItems(tags.getDiseases())
                || hasItems(tags.getDietLifestyles())
                || !isBlank(tags.getDietaryRestriction());
        return hasPeople && hasSceneOrBudget && hasAnyPreference;
    }

    private boolean hasItems(List<String> values) {
        return values != null && values.stream().anyMatch(v -> !isBlank(v));
    }

    private boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }

    private String blankToNull(String value) {
        return isBlank(value) ? null : value;
    }

    private String defaultConsentVersion(String value) {
        return isBlank(value) ? "mvp-2026-06" : value;
    }

    @Override
    public List<CustomerOrderHistoryDTO> getOrderHistory(String openid, Long storeId) {
        if (openid == null || openid.trim().isEmpty()) {
            throw new BusinessException("顾客 openid不能为空");
        }

        String cleanOpenid = openid.trim();

        // 1. 查询该顾客参与过的所有 session_id (严格参数化查询，杜绝注入)
        Set<String> sessionIds = new LinkedHashSet<>();
        try {
            List<DiningSessionMember> members = diningSessionMemberMapper.selectList(
                    new LambdaQueryWrapper<DiningSessionMember>()
                            .eq(DiningSessionMember::getOpenid, cleanOpenid)
                            .orderByDesc(DiningSessionMember::getId));
            if (members != null) {
                for (DiningSessionMember m : members) {
                    if (m.getSessionId() != null && !m.getSessionId().isBlank()) {
                        sessionIds.add(m.getSessionId().trim());
                    }
                }
            }
        } catch (Exception e) {
            log.warn("Failed to query session members for openid {}: {}", cleanOpenid, e.getMessage());
        }

        // 2. 查询相关订单事件
        List<WaiterNotificationEvent> events = new ArrayList<>();
        WaiterNotificationEventMapper eventMapper = getEventMapper();
        if (eventMapper != null) {
            LambdaQueryWrapper<WaiterNotificationEvent> wrapper = new LambdaQueryWrapper<WaiterNotificationEvent>()
                    .eq(WaiterNotificationEvent::getEventType, "CUSTOMER_ORDER");
            if (storeId != null) {
                wrapper.eq(WaiterNotificationEvent::getStoreId, storeId);
            }
            wrapper.orderByDesc(WaiterNotificationEvent::getId).last("LIMIT 200");
            List<WaiterNotificationEvent> candidateEvents = eventMapper.selectList(wrapper);
            if (candidateEvents != null) {
                for (WaiterNotificationEvent ev : candidateEvents) {
                    boolean belongsToCustomer = false;
                    if (ev.getPayloadJson() != null) {
                        try {
                            WaiterRecommendationEventDTO p = objectMapper.readValue(ev.getPayloadJson(), WaiterRecommendationEventDTO.class);
                            if (cleanOpenid.equals(p.getOpenid())) {
                                belongsToCustomer = true;
                            }
                        } catch (Exception ignored) {}
                    }
                    if (!belongsToCustomer && ev.getSessionId() != null && sessionIds.contains(ev.getSessionId())) {
                        belongsToCustomer = true;
                    }
                    if (belongsToCustomer) {
                        events.add(ev);
                    }
                }
            }
        }

        // 3. 计算每个 session 内部各订单的批次序号 (batchNumber: 1, 2, 3...)
        java.util.Map<String, List<WaiterNotificationEvent>> sessionOrderMap = new java.util.HashMap<>();
        for (WaiterNotificationEvent ev : events) {
            String sid = ev.getSessionId() != null ? ev.getSessionId() : ("standalone_" + ev.getId());
            sessionOrderMap.computeIfAbsent(sid, k -> new ArrayList<>()).add(ev);
        }
        java.util.Map<Long, Integer> eventBatchNumberMap = new java.util.HashMap<>();
        for (List<WaiterNotificationEvent> sOrders : sessionOrderMap.values()) {
            sOrders.sort(java.util.Comparator.comparing(WaiterNotificationEvent::getId));
            for (int i = 0; i < sOrders.size(); i++) {
                eventBatchNumberMap.put(sOrders.get(i).getId(), i + 1);
            }
        }

        // 4. 转换 DTO
        List<CustomerOrderHistoryDTO> historyList = new ArrayList<>();
        for (WaiterNotificationEvent ev : events) {
            CustomerOrderHistoryDTO dto = toCustomerOrderHistoryDTO(ev, cleanOpenid, eventBatchNumberMap.get(ev.getId()));
            if (dto != null) {
                historyList.add(dto);
            }
        }

        // 按订单 ID 降序排列（最新订单排最前）
        historyList.sort((a, b) -> Long.compare(
                b.getOrderId() != null ? b.getOrderId() : 0L,
                a.getOrderId() != null ? a.getOrderId() : 0L));

        return historyList;
    }

    private CustomerOrderHistoryDTO toCustomerOrderHistoryDTO(
            WaiterNotificationEvent ev, String openid, Integer calculatedBatchNumber) {
        if (ev == null || ev.getPayloadJson() == null) {
            return null;
        }
        WaiterRecommendationEventDTO payload = null;
        try {
            payload = objectMapper.readValue(ev.getPayloadJson(), WaiterRecommendationEventDTO.class);
        } catch (Exception e) {
            log.warn("Failed to parse event payload for id={}: {}", ev.getId(), e.getMessage());
            return null;
        }

        CustomerOrderHistoryDTO dto = new CustomerOrderHistoryDTO();
        dto.setOrderId(ev.getId());

        String sid = (ev.getSessionId() != null && !ev.getSessionId().isBlank()) ? ev.getSessionId() : payload.getSessionId();
        dto.setSessionId(sid != null ? sid : "");

        Long targetTableId = payload.getTableId();
        dto.setTableId(targetTableId);

        // 批次号
        int batch = 1;
        if (payload.getBatchNumber() != null && payload.getBatchNumber() > 0) {
            batch = payload.getBatchNumber();
        } else if (calculatedBatchNumber != null && calculatedBatchNumber > 0) {
            batch = calculatedBatchNumber;
        }
        dto.setBatchNumber(batch);

        // 桌号
        String tableNumber = payload.getTableNumber();
        if ((tableNumber == null || tableNumber.isBlank()) && payload.getTableId() != null && storeTableMapper != null) {
            try {
                StoreTable table = storeTableMapper.selectById(payload.getTableId());
                if (table != null) tableNumber = table.getTableNumber();
            } catch (Exception ignored) {}
        }
        dto.setTableNumber(tableNumber != null ? tableNumber : "");

        // 就餐人数
        Integer partySize = payload.getPartySize();
        if (partySize == null && payload.getSessionId() != null && diningSessionMapper != null) {
            try {
                DiningSession session = diningSessionMapper.selectById(payload.getSessionId());
                if (session != null) partySize = session.getPartySize();
            } catch (Exception ignored) {}
        }
        dto.setPartySize(partySize != null && partySize >= 1 ? partySize : 1);

        // 创建时间
        String createTimeStr = "";
        if (ev.getCreateTime() != null) {
            createTimeStr = ev.getCreateTime().format(
                    java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
        } else if (payload.getCreateTime() != null) {
            createTimeStr = payload.getCreateTime();
        }
        dto.setCreateTime(createTimeStr);

        // 金额
        dto.setTotalAmount(payload.getTotalAmount() != null ? payload.getTotalAmount() : BigDecimal.ZERO);

        // 状态映射：PENDING, CONFIRMED, SERVED, COMPLETED, PAID
        String evStatus = ev.getStatus();
        if (evStatus == null || evStatus.isBlank()) {
            evStatus = payload.getStatus();
        }
        if (evStatus == null || evStatus.isBlank()) {
            evStatus = "PENDING";
        }
        evStatus = evStatus.toUpperCase();

        boolean isSessionPaid = false;
        if (sid != null && !sid.isBlank() && diningSessionMapper != null) {
            try {
                DiningSession session = diningSessionMapper.selectById(sid);
                if (session != null && ("PAID".equalsIgnoreCase(session.getStatus()) || "COMPLETED".equalsIgnoreCase(session.getStatus()))) {
                    isSessionPaid = true;
                }
            } catch (Exception ignored) {}
        }
        if (!isSessionPaid && "PAID".equalsIgnoreCase(payload.getPaymentStatus())) {
            isSessionPaid = true;
        }

        if (isSessionPaid && ("SERVED".equalsIgnoreCase(evStatus) || "COMPLETED".equalsIgnoreCase(evStatus) || "PAID".equalsIgnoreCase(evStatus))) {
            dto.setStatus("PAID");
        } else {
            dto.setStatus(evStatus);
        }

        String paymentStatus = isSessionPaid ? "PAID" : ("ABNORMAL_CLEARED".equalsIgnoreCase(payload.getPaymentStatus()) ? "ABNORMAL_CLEARED" : "UNPAID");
        dto.setPaymentStatus(paymentStatus);
        dto.setPayMethod("WECHAT");

        // 评价状态
        boolean reviewed = false;
        if (dishReviewMapper != null) {
            try {
                Long reviewCount = dishReviewMapper.selectCount(
                        new LambdaQueryWrapper<DishReview>()
                                .eq(DishReview::getOrderId, ev.getId()));
                if (reviewCount != null && reviewCount > 0) {
                    reviewed = true;
                } else if (sid != null && !sid.isBlank()) {
                    LambdaQueryWrapper<DishReview> revQuery = new LambdaQueryWrapper<DishReview>()
                            .eq(DishReview::getSessionId, sid);
                    if (openid != null && !openid.isBlank()) {
                        revQuery.eq(DishReview::getOpenid, openid);
                    }
                    Long sCount = dishReviewMapper.selectCount(revQuery);
                    if (sCount != null && sCount > 0) {
                        reviewed = true;
                    }
                }
            } catch (Exception ignored) {}
        }
        dto.setHasReviewed(reviewed);

        // 菜品清单
        List<CustomerOrderItemDTO> items = new ArrayList<>();
        if (payload.getItems() != null) {
            for (CustomerOrderItemDTO item : payload.getItems()) {
                CustomerOrderItemDTO itemDTO = new CustomerOrderItemDTO();
                itemDTO.setDishId(item.getDishId());
                itemDTO.setName(item.getName());
                itemDTO.setDishName(item.getDishName() != null ? item.getDishName() : item.getName());
                itemDTO.setPrice(item.getPrice());
                itemDTO.setQuantity(item.getQuantity());
                itemDTO.setImageUrl(item.getImageUrl());

                if ((itemDTO.getImageUrl() == null || itemDTO.getImageUrl().isBlank()) && item.getDishId() != null && dishService != null) {
                    try {
                        Dish dish = dishService.getById(item.getDishId());
                        if (dish != null) {
                            itemDTO.setImageUrl(dish.getImageUrl());
                            if (itemDTO.getDishName() == null || itemDTO.getDishName().isBlank()) {
                                itemDTO.setDishName(dish.getName());
                                itemDTO.setName(dish.getName());
                            }
                        }
                    } catch (Exception ignored) {}
                }
                items.add(itemDTO);
            }
        }
        dto.setItems(items);

        return dto;
    }

    @Override
    public List<TableDTO> getCustomerTables(Long storeId) {
        Long targetStoreId = storeId != null ? storeId : 1L;
        if (tableService != null) {
            try {
                return tableService.listTables(targetStoreId);
            } catch (Exception e) {
                log.warn("Failed to query tables from tableService: {}", e.getMessage());
            }
        }
        List<StoreTable> tables = storeTableMapper.selectList(
                new LambdaQueryWrapper<StoreTable>()
                        .eq(StoreTable::getStoreId, targetStoreId)
                        .orderByAsc(StoreTable::getId)
        );
        if (tables == null || tables.isEmpty()) {
            return Collections.emptyList();
        }
        List<TableDTO> result = new ArrayList<>();
        for (StoreTable t : tables) {
            TableDTO dto = new TableDTO();
            dto.setId(t.getId());
            dto.setStoreId(t.getStoreId());
            dto.setTableNumber(t.getTableNumber());
            dto.setStatus(t.getStatus() != null ? t.getStatus() : 0);
            dto.setCurrentSessionId(t.getCurrentSessionId());
            String num = t.getTableNumber() != null ? t.getTableNumber().trim() : "";
            if (num.startsWith("V")) dto.setName(num + " (VIP包厢)");
            else if ("A04".equalsIgnoreCase(num) || "A05".equalsIgnoreCase(num)) dto.setName(num + " (大厅六人桌)");
            else if ("A06".equalsIgnoreCase(num)) dto.setName(num + " (大厅二人桌)");
            else dto.setName(num + " (大厅四人桌)");
            dto.setStatusText(dto.getStatus() == 0 ? "空闲" : (dto.getStatus() == 2 ? "待清理" : "就餐中"));
            result.add(dto);
        }
        return result;
    }

    @Override
    public CustomerActiveSessionDTO getActiveSession(String openid, Long storeId) {
        CustomerActiveSessionDTO dto = new CustomerActiveSessionDTO();
        dto.setHasActiveSession(false);
        if (isBlank(openid)) {
            return dto;
        }

        String cleanOpenid = openid.trim();
        Long targetStoreId = storeId != null ? storeId : 1L;

        // 1. 收集该顾客参与过的会话 ID（按最新加入排序）
        List<String> sessionIds = new ArrayList<>();
        try {
            List<DiningSessionMember> members = diningSessionMemberMapper.selectList(
                    new LambdaQueryWrapper<DiningSessionMember>()
                            .eq(DiningSessionMember::getOpenid, cleanOpenid)
                            .orderByDesc(DiningSessionMember::getId));
            if (members != null) {
                for (DiningSessionMember m : members) {
                    if (!isBlank(m.getSessionId()) && !sessionIds.contains(m.getSessionId().trim())) {
                        sessionIds.add(m.getSessionId().trim());
                    }
                }
            }
        } catch (Exception e) {
            log.warn("查询顾客会话成员失败: {}", e.getMessage());
        }

        // 也从最近订单事件中查探该 openid 归属的 session（双重兜底）
        WaiterNotificationEventMapper eventMapper = getEventMapper();
        if (eventMapper != null) {
            try {
                List<WaiterNotificationEvent> recentEvents = eventMapper.selectList(
                        new LambdaQueryWrapper<WaiterNotificationEvent>()
                                .eq(WaiterNotificationEvent::getEventType, "CUSTOMER_ORDER")
                                .eq(targetStoreId != null, WaiterNotificationEvent::getStoreId, targetStoreId)
                                .orderByDesc(WaiterNotificationEvent::getId)
                                .last("LIMIT 50"));
                if (recentEvents != null) {
                    for (WaiterNotificationEvent ev : recentEvents) {
                        if (!isBlank(ev.getSessionId()) && !sessionIds.contains(ev.getSessionId().trim())) {
                            if (ev.getPayloadJson() != null && ev.getPayloadJson().contains(cleanOpenid)) {
                                sessionIds.add(ev.getSessionId().trim());
                            }
                        }
                    }
                }
            } catch (Exception ignored) {}
        }

        if (sessionIds.isEmpty()) {
            return dto;
        }

        for (String sid : sessionIds) {
            DiningSession session = diningSessionMapper.selectById(sid);
            if (session == null || !ACTIVE.equalsIgnoreCase(session.getStatus())) {
                continue;
            }
            if (targetStoreId != null && session.getStoreId() != null && !targetStoreId.equals(session.getStoreId())) {
                continue;
            }

            StoreTable table = storeTableMapper.selectById(session.getTableId());
            if (table == null) {
                continue;
            }
            // 若桌台已被清台并置为空闲，且不再指向该 session，说明该会话已过期
            if (table.getStatus() != null && table.getStatus() == 0 && !sid.equals(table.getCurrentSessionId())) {
                continue;
            }

            // 查询该 session 的有效点单
            List<WaiterOrderDTO> orders = waiterNotificationService != null
                    ? waiterNotificationService.listOrdersBySessionId(session.getId())
                    : Collections.emptyList();
            List<WaiterOrderDTO> activeOrders = (orders != null)
                    ? orders.stream()
                            .filter(o -> o.getStatus() == null || !"CANCELLED".equalsIgnoreCase(o.getStatus()))
                            .collect(Collectors.toList())
                    : Collections.emptyList();

            BigDecimal grandTotal = BigDecimal.ZERO;
            for (WaiterOrderDTO o : activeOrders) {
                if (o.getTotalAmount() != null) {
                    grandTotal = grandTotal.add(o.getTotalAmount());
                }
            }

            String stage = "ORDERING";
            String stageDesc = "选菜中";
            if (activeOrders.isEmpty()) {
                stage = "ORDERING";
                stageDesc = "选菜中";
            } else {
                boolean allServed = activeOrders.stream()
                        .allMatch(o -> "SERVED".equalsIgnoreCase(o.getStatus()));
                boolean allPending = activeOrders.stream()
                        .allMatch(o -> o.getStatus() == null || "PENDING".equalsIgnoreCase(o.getStatus()));

                if (allServed) {
                    stage = "SERVED";
                    stageDesc = "菜品已上齐，请慢用";
                } else if (allPending) {
                    stage = "PENDING";
                    stageDesc = "已下单·待接单";
                } else {
                    stage = "COOKING";
                    stageDesc = "就餐中·制作/加菜中";
                }
            }

            dto.setHasActiveSession(true);
            dto.setSessionId(session.getId());
            dto.setStoreId(session.getStoreId());
            dto.setTableId(session.getTableId());
            dto.setTableNumber(table.getTableNumber() != null ? table.getTableNumber() : "");
            dto.setPartySize(session.getPartySize() != null ? session.getPartySize() : 1);
            dto.setMemberCount(countMembers(session.getId()).intValue());
            dto.setSessionStatus(session.getStatus());
            dto.setHasActiveOrders(!activeOrders.isEmpty());
            dto.setOrderCount(activeOrders.size());
            dto.setCurrentDiningStage(stage);
            dto.setCurrentDiningStageDesc(stageDesc);
            dto.setGrandTotalAmount(grandTotal);
            return dto;
        }

        return dto;
    }

    @Override
    @Transactional
    public Map<String, Object> cancelEmptySession(String sessionId, Long tableId, Long storeId, String openid) {
        Map<String, Object> result = new HashMap<>();
        DiningSession session = null;
        if (sessionId != null && !sessionId.isBlank()) {
            session = diningSessionMapper.selectById(sessionId.trim());
        }
        if (session == null && tableId != null) {
            StoreTable table = storeTableMapper.selectById(tableId);
            if (table != null && table.getCurrentSessionId() != null) {
                session = diningSessionMapper.selectById(table.getCurrentSessionId());
            }
        }
        if (session == null && openid != null && !openid.isBlank()) {
            CustomerActiveSessionDTO active = getActiveSession(openid, storeId);
            if (active != null && active.getSessionId() != null) {
                session = diningSessionMapper.selectById(active.getSessionId());
            }
        }

        if (session == null) {
            result.put("released", false);
            result.put("message", "未找到可释放的会话");
            return result;
        }

        // 校验该会话是否存在有效已点单（非 CANCELLED）
        if (waiterNotificationService != null) {
            List<WaiterOrderDTO> orders = waiterNotificationService.listOrdersBySessionId(session.getId());
            boolean hasOrders = orders != null && orders.stream()
                    .anyMatch(o -> o.getStatus() == null || !"CANCELLED".equalsIgnoreCase(o.getStatus()));
            if (hasOrders) {
                throw new BusinessException("该餐桌已有已下单菜品，无法自动释放，请联系服务员处理");
            }
        }

        // 释放会话与桌台
        session.setStatus("CANCELLED");
        diningSessionMapper.updateById(session);

        StoreTable table = storeTableMapper.selectById(session.getTableId());
        if (table != null) {
            if (session.getId().equals(table.getCurrentSessionId()) || (table.getStatus() != null && table.getStatus() == 1)) {
                table.setCurrentSessionId(null);
                table.setStatus(0);
                storeTableMapper.updateById(table);
            }
        }

        result.put("released", true);
        result.put("sessionId", session.getId());
        result.put("tableId", session.getTableId());
        result.put("message", "空开台桌台已成功释放");
        log.info("空开台会话释放成功: sessionId={}, tableId={}", session.getId(), session.getTableId());
        return result;
    }
}

