package com.example.foodrecommend.service.impl;

import com.example.foodrecommend.entity.CustomerGlobalProfile;
import com.example.foodrecommend.entity.DiningSession;
import com.example.foodrecommend.entity.DiningSessionMember;
import com.example.foodrecommend.entity.RecommendationRecord;
import com.example.foodrecommend.mapper.CustomerGlobalProfileMapper;
import com.example.foodrecommend.mapper.DiningSessionMapper;
import com.example.foodrecommend.mapper.DiningSessionMemberMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CustomerProfileLearningServiceImplTest {

    @Mock private DiningSessionMapper diningSessionMapper;
    @Mock private DiningSessionMemberMapper diningSessionMemberMapper;
    @Mock private CustomerGlobalProfileMapper customerGlobalProfileMapper;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void learnFromAdoptionMergesSessionTagsIntoEveryMemberGlobalProfile() throws Exception {
        CustomerProfileLearningServiceImpl service = new CustomerProfileLearningServiceImpl(
                diningSessionMapper,
                diningSessionMemberMapper,
                customerGlobalProfileMapper);

        RecommendationRecord record = new RecommendationRecord();
        record.setSessionId("sess_1");

        DiningSession session = new DiningSession();
        session.setId("sess_1");
        session.setAccumulatedTagsJson("{\"tastePreferences\":[\"清淡\"],\"avoidIngredients\":[\"香菜\"],"
                + "\"allergens\":[\"花生\"],\"diseases\":[\"高血压\"],\"dietLifestyles\":[\"低盐\"]}");

        DiningSessionMember member = new DiningSessionMember();
        member.setOpenid("openid-1");

        CustomerGlobalProfile profile = new CustomerGlobalProfile();
        profile.setOpenid("openid-1");
        profile.setAvoidIngredients("[\"牛肉\"]");
        profile.setAccumulatedTastesJson("{\"tastePreferences\":[\"酸\"]}");

        when(diningSessionMapper.selectById("sess_1")).thenReturn(session);
        when(diningSessionMemberMapper.selectList(any())).thenReturn(List.of(member));
        when(customerGlobalProfileMapper.selectById("openid-1")).thenReturn(profile);

        service.learnFromAdoption(record);

        ArgumentCaptor<CustomerGlobalProfile> profileCaptor = ArgumentCaptor.forClass(CustomerGlobalProfile.class);
        verify(customerGlobalProfileMapper).updateById(profileCaptor.capture());
        CustomerGlobalProfile saved = profileCaptor.getValue();
        assertThat(saved.getAvoidIngredients()).contains("牛肉", "香菜");
        assertThat(saved.getAllergens()).contains("花生");
        assertThat(saved.getDiseases()).contains("高血压");
        assertThat(saved.getDietLifestyles()).contains("低盐");

        JsonNode tastes = objectMapper.readTree(saved.getAccumulatedTastesJson());
        assertThat(tastes.path("tastePreferences")).extracting(JsonNode::asText)
                .containsExactlyInAnyOrder("酸", "清淡");
    }

    @Test
    void learnFromAdoptionDoesNothingWhenRecordHasNoSession() {
        CustomerProfileLearningServiceImpl service = new CustomerProfileLearningServiceImpl(
                diningSessionMapper,
                diningSessionMemberMapper,
                customerGlobalProfileMapper);

        service.learnFromAdoption(new RecommendationRecord());

        verify(diningSessionMapper, never()).selectById(any());
    }
}
