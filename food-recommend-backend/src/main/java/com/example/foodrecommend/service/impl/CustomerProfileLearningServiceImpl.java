package com.example.foodrecommend.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.foodrecommend.common.BusinessException;
import com.example.foodrecommend.dto.TagInputDTO;
import com.example.foodrecommend.entity.CustomerGlobalProfile;
import com.example.foodrecommend.entity.DiningSession;
import com.example.foodrecommend.entity.DiningSessionMember;
import com.example.foodrecommend.entity.RecommendationRecord;
import com.example.foodrecommend.mapper.CustomerGlobalProfileMapper;
import com.example.foodrecommend.mapper.DiningSessionMapper;
import com.example.foodrecommend.mapper.DiningSessionMemberMapper;
import com.example.foodrecommend.service.CustomerProfileLearningService;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

@Service
@RequiredArgsConstructor
public class CustomerProfileLearningServiceImpl implements CustomerProfileLearningService {

    private final DiningSessionMapper diningSessionMapper;
    private final DiningSessionMemberMapper diningSessionMemberMapper;
    private final CustomerGlobalProfileMapper customerGlobalProfileMapper;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Override
    public void learnFromAdoption(RecommendationRecord record) {
        if (record == null || isBlank(record.getSessionId())) {
            return;
        }
        DiningSession session = diningSessionMapper.selectById(record.getSessionId());
        if (session == null || isBlank(session.getAccumulatedTagsJson())) {
            return;
        }
        TagInputDTO sessionTags = readTags(session.getAccumulatedTagsJson());
        List<DiningSessionMember> members = diningSessionMemberMapper.selectList(
                new LambdaQueryWrapper<DiningSessionMember>()
                        .eq(DiningSessionMember::getSessionId, session.getId()));
        if (members == null || members.isEmpty()) {
            return;
        }
        for (DiningSessionMember member : members) {
            if (member == null || isBlank(member.getOpenid())) {
                continue;
            }
            upsertProfile(member.getOpenid(), sessionTags);
        }
    }

    private void upsertProfile(String openid, TagInputDTO sessionTags) {
        CustomerGlobalProfile profile = customerGlobalProfileMapper.selectById(openid);
        boolean insert = false;
        if (profile == null) {
            profile = new CustomerGlobalProfile();
            profile.setOpenid(openid);
            profile.setPrivacyAccepted(1);
            profile.setConsentTime(LocalDateTime.now());
            insert = true;
        }

        profile.setAvoidIngredients(writeList(mergeList(readList(profile.getAvoidIngredients()), sessionTags.getAvoidIngredients())));
        profile.setAllergens(writeList(mergeList(readList(profile.getAllergens()), sessionTags.getAllergens())));
        profile.setDiseases(writeList(mergeList(readList(profile.getDiseases()), sessionTags.getDiseases())));
        profile.setDietLifestyles(writeList(mergeList(readList(profile.getDietLifestyles()), sessionTags.getDietLifestyles())));
        profile.setAccumulatedTastesJson(writeTags(mergeTasteTags(readTags(profile.getAccumulatedTastesJson()), sessionTags)));

        if (insert) {
            customerGlobalProfileMapper.insert(profile);
        } else {
            customerGlobalProfileMapper.updateById(profile);
        }
    }

    private TagInputDTO mergeTasteTags(TagInputDTO existing, TagInputDTO incoming) {
        existing.setTastePreferences(mergeList(existing.getTastePreferences(), incoming.getTastePreferences()));
        existing.setAvoidIngredients(mergeList(existing.getAvoidIngredients(), incoming.getAvoidIngredients()));
        existing.setAllergens(mergeList(existing.getAllergens(), incoming.getAllergens()));
        existing.setDiseases(mergeList(existing.getDiseases(), incoming.getDiseases()));
        existing.setDietLifestyles(mergeList(existing.getDietLifestyles(), incoming.getDietLifestyles()));
        if (!isBlank(incoming.getDietaryRestriction())) existing.setDietaryRestriction(incoming.getDietaryRestriction());
        if (!isBlank(incoming.getBudgetLevel())) existing.setBudgetLevel(incoming.getBudgetLevel());
        if (!isBlank(incoming.getMealTime())) existing.setMealTime(incoming.getMealTime());
        return existing;
    }

    private TagInputDTO readTags(String json) {
        if (isBlank(json)) {
            return new TagInputDTO();
        }
        try {
            return objectMapper.readValue(json, TagInputDTO.class);
        } catch (Exception e) {
            throw new BusinessException("客户画像数据格式错误");
        }
    }

    private String writeTags(TagInputDTO tags) {
        try {
            return objectMapper.writeValueAsString(tags);
        } catch (Exception e) {
            throw new BusinessException("客户画像保存失败");
        }
    }

    private List<String> readList(String value) {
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

    private String writeList(List<String> values) {
        try {
            return objectMapper.writeValueAsString(values);
        } catch (Exception e) {
            throw new BusinessException("客户画像保存失败");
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

    private boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
