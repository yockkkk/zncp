package com.example.foodrecommend.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.example.foodrecommend.common.BusinessException;
import com.example.foodrecommend.dto.CustomerRecommendTriggerRequest;
import com.example.foodrecommend.dto.CustomerSessionCheckoutRequest;
import com.example.foodrecommend.dto.CustomerSessionCheckoutResponse;
import com.example.foodrecommend.dto.CustomerSessionBindRequest;
import com.example.foodrecommend.dto.CustomerSessionBindResponse;
import com.example.foodrecommend.dto.CustomerVoiceTextRequest;
import com.example.foodrecommend.dto.CustomerVoiceTextResponse;
import com.example.foodrecommend.dto.RecommendRequestDTO;
import com.example.foodrecommend.dto.RecommendWithScriptDTO;
import com.example.foodrecommend.dto.TagInputDTO;
import com.example.foodrecommend.entity.CustomerGlobalProfile;
import com.example.foodrecommend.entity.DiningSession;
import com.example.foodrecommend.entity.DiningSessionMember;
import com.example.foodrecommend.entity.RecommendationRecord;
import com.example.foodrecommend.entity.StoreTable;
import com.example.foodrecommend.mapper.CustomerGlobalProfileMapper;
import com.example.foodrecommend.mapper.DiningSessionMapper;
import com.example.foodrecommend.mapper.DiningSessionMemberMapper;
import com.example.foodrecommend.mapper.RecommendationRecordMapper;
import com.example.foodrecommend.mapper.StoreTableMapper;
import com.example.foodrecommend.security.PrivacyCryptoService;
import com.example.foodrecommend.service.CustomerDiningService;
import com.example.foodrecommend.service.CustomerRateLimitService;
import com.example.foodrecommend.service.CustomerSessionLockService;
import com.example.foodrecommend.service.RecommendService;
import com.example.foodrecommend.service.VoiceUnderstandingService;
import com.example.foodrecommend.service.WaiterNotificationService;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;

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
    private final PrivacyCryptoService privacyCryptoService;
    private final CustomerRateLimitService customerRateLimitService;
    private final CustomerSessionLockService customerSessionLockService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Override
    @Transactional
    public CustomerSessionBindResponse bindTable(CustomerSessionBindRequest request) {
        if (!Boolean.TRUE.equals(request.getPrivacyAccepted())) {
            throw new BusinessException("请先同意隐私授权后再开始点餐");
        }

        StoreTable table = storeTableMapper.selectById(request.getTableId());
        if (table == null || !request.getStoreId().equals(table.getStoreId())) {
            throw new BusinessException("桌位不存在或不属于当前门店");
        }

        DiningSession session = findActiveSession(table);
        boolean newSession = false;
        if (session == null) {
            session = new DiningSession();
            session.setId("sess_" + UUID.randomUUID().toString().replace("-", ""));
            session.setStoreId(request.getStoreId());
            session.setTableId(request.getTableId());
            session.setStatus(ACTIVE);
            session.setAccumulatedTagsJson("{}");
            session.setIsRecommendationReady(0);
            diningSessionMapper.insert(session);

            table.setCurrentSessionId(session.getId());
            table.setStatus(1);
            storeTableMapper.updateById(table);
            newSession = true;
        }

        upsertMember(session.getId(), request, newSession ? CREATOR : MEMBER);
        CustomerGlobalProfile profile = customerGlobalProfileMapper.selectById(request.getOpenid());
        upsertCustomerGlobalProfile(request, profile);
        TagInputDTO accumulatedTags = readTags(session.getAccumulatedTagsJson());
        if (profile != null) {
            mergeGlobalProfile(accumulatedTags, profile);
            session.setAccumulatedTagsJson(writeTags(accumulatedTags));
            diningSessionMapper.updateById(session);
        }

        CustomerSessionBindResponse response = new CustomerSessionBindResponse();
        response.setSessionId(session.getId());
        response.setStoreId(session.getStoreId());
        response.setTableId(session.getTableId());
        response.setTableNumber(table.getTableNumber());
        response.setNewSession(newSession);
        response.setAccumulatedTags(accumulatedTags);
        response.setMemberCount(countMembers(session.getId()).intValue());
        response.setGlobalAvoids(accumulatedTags.getAvoidIngredients());
        response.setGlobalAllergens(accumulatedTags.getAllergens());
        response.setGlobalDiseases(accumulatedTags.getDiseases());
        return response;
    }

    @Override
    @Transactional
    public CustomerVoiceTextResponse collectVoiceText(CustomerVoiceTextRequest request) {
        DiningSession session = loadActiveSession(request.getSessionId());
        assertRateLimitAllowed(request.getOpenid());
        return customerSessionLockService.executeWithSessionLock(request.getSessionId(),
                () -> collectVoiceTextWithoutConsumingLimit(loadActiveSession(session.getId()), request));
    }

    @Override
    @Transactional
    public CustomerVoiceTextResponse collectVoiceAudio(String sessionId, String openid, MultipartFile file) {
        DiningSession session = loadActiveSession(sessionId);
        assertRateLimitAllowed(openid);
        if (file == null || file.isEmpty()) {
            throw new BusinessException("音频文件不能为空");
        }
        String text;
        try {
            text = recommendService.transcribeAudio(file);
        } catch (BusinessException e) {
            throw new BusinessException("语音识别暂时不可用，请改用文字输入或联系服务员协助");
        }
        if (isBlank(text)) {
            throw new BusinessException("未识别到有效语音内容");
        }
        CustomerVoiceTextRequest request = new CustomerVoiceTextRequest();
        request.setSessionId(sessionId);
        request.setOpenid(openid);
        request.setVoiceText(text);
        return customerSessionLockService.executeWithSessionLock(sessionId,
                () -> collectVoiceTextWithoutConsumingLimit(loadActiveSession(session.getId()), request));
    }

    @Override
    @Transactional
    public RecommendWithScriptDTO triggerRecommendation(CustomerRecommendTriggerRequest request) {
        DiningSession session = loadActiveSession(request.getSessionId());
        assertRateLimitAllowed(request.getOpenid());
        if (isBlank(session.getAccumulatedTagsJson())) {
            throw new BusinessException("当前餐桌还没有收集到偏好信息");
        }

        RecommendRequestDTO recommendRequest = new RecommendRequestDTO();
        recommendRequest.setTagInputJson(session.getAccumulatedTagsJson());
        RecommendWithScriptDTO result = recommendService.recommendByTags(recommendRequest, null, null);

        session.setRecommendationRecordId(result.getRecordId());
        session.setIsRecommendationReady(1);
        diningSessionMapper.updateById(session);

        if (result.getRecordId() != null) {
            RecommendationRecord record = recommendationRecordMapper.selectById(result.getRecordId());
            if (record != null) {
                record.setStoreId(session.getStoreId());
                record.setTableId(session.getTableId());
                record.setSessionId(session.getId());
                recommendationRecordMapper.updateById(record);
            }
        }
        StoreTable table = storeTableMapper.selectById(session.getTableId());
        waiterNotificationService.publishRecommendationReady(session, table, result);
        return result;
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

        session.setStatus(PAID);
        diningSessionMapper.updateById(session);

        storeTableMapper.update(null, new UpdateWrapper<StoreTable>()
                .eq("id", table.getId())
                .eq("current_session_id", session.getId())
                .set("current_session_id", null)
                .set("status", 2));

        CustomerSessionCheckoutResponse response = new CustomerSessionCheckoutResponse();
        response.setSessionId(session.getId());
        response.setSessionStatus(PAID);
        response.setTableId(table.getId());
        response.setTableStatus(2);
        return response;
    }

    private CustomerVoiceTextResponse collectVoiceTextWithoutConsumingLimit(
            DiningSession session,
            CustomerVoiceTextRequest request) {
        TagInputDTO parsed = parseVoiceTextForCustomer(request.getVoiceText());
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
        if (session == null || !ACTIVE.equals(session.getStatus())) {
            throw new BusinessException("用餐会话不存在或已结束");
        }
        return session;
    }

    private void upsertMember(String sessionId, CustomerSessionBindRequest request, String role) {
        Long count = diningSessionMemberMapper.selectCount(new LambdaQueryWrapper<DiningSessionMember>()
                .eq(DiningSessionMember::getSessionId, sessionId)
                .eq(DiningSessionMember::getOpenid, request.getOpenid()));
        if (count != null && count > 0) {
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
}
