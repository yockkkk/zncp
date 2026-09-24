package com.example.foodrecommend.service.impl;

import com.example.foodrecommend.dto.CustomerOrderItemDTO;
import com.example.foodrecommend.dto.CustomerOrderSubmitRequest;
import com.example.foodrecommend.dto.CustomerOrderSubmitResponse;
import com.example.foodrecommend.dto.CustomerRecommendTriggerRequest;
import com.example.foodrecommend.dto.CustomerSessionCheckoutRequest;
import com.example.foodrecommend.dto.CustomerSessionCheckoutResponse;
import com.example.foodrecommend.dto.CustomerSessionBindRequest;
import com.example.foodrecommend.dto.CustomerSessionBindResponse;
import com.example.foodrecommend.dto.CustomerVoiceTextRequest;
import com.example.foodrecommend.dto.CustomerVoiceTextResponse;
import com.example.foodrecommend.dto.RecommendWithScriptDTO;
import com.example.foodrecommend.dto.TagInputDTO;
import com.example.foodrecommend.dto.WaiterOrderDTO;
import com.example.foodrecommend.entity.CustomerGlobalProfile;
import com.example.foodrecommend.common.BusinessException;
import com.example.foodrecommend.entity.DiningSession;
import com.example.foodrecommend.entity.DiningSessionMember;
import com.example.foodrecommend.entity.RecommendationRecord;
import com.example.foodrecommend.entity.StoreTable;
import com.example.foodrecommend.mapper.CustomerGlobalProfileMapper;
import com.example.foodrecommend.mapper.DiningSessionMapper;
import com.example.foodrecommend.mapper.DiningSessionMemberMapper;
import com.example.foodrecommend.mapper.RecommendationRecordMapper;
import com.example.foodrecommend.mapper.RecommendationFeedbackMapper;
import com.example.foodrecommend.mapper.StoreTableMapper;
import com.example.foodrecommend.entity.Dish;
import com.example.foodrecommend.service.DishService;
import com.example.foodrecommend.security.PrivacyCryptoService;
import com.example.foodrecommend.service.CustomerRateLimitService;
import com.example.foodrecommend.service.CustomerSessionLockService;
import com.example.foodrecommend.service.RecommendService;
import com.example.foodrecommend.service.WaiterNotificationService;
import com.example.foodrecommend.service.VoiceUnderstandingService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CustomerDiningServiceImplTest {

    @Mock private StoreTableMapper storeTableMapper;
    @Mock private DiningSessionMapper diningSessionMapper;
    @Mock private DiningSessionMemberMapper diningSessionMemberMapper;
    @Mock private CustomerGlobalProfileMapper customerGlobalProfileMapper;
    @Mock private VoiceUnderstandingService voiceUnderstandingService;
    @Mock private RecommendService recommendService;
    @Mock private WaiterNotificationService waiterNotificationService;
    @Mock private RecommendationRecordMapper recommendationRecordMapper;
    @Mock private RecommendationFeedbackMapper recommendationFeedbackMapper;
    @Mock private DishService dishService;
    @Mock private PrivacyCryptoService privacyCryptoService;
    @Mock private CustomerRateLimitService customerRateLimitService;
    @Mock private CustomerSessionLockService customerSessionLockService;
    @Mock private TransactionTemplate transactionTemplate;

    @InjectMocks
    private CustomerDiningServiceImpl service;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        lenient().when(customerRateLimitService.tryConsume(any())).thenReturn(true);
        lenient().when(customerSessionLockService.executeWithSessionLock(any(), any()))
                .thenAnswer(invocation -> ((Supplier<?>) invocation.getArgument(1)).get());
        // 事务模板在单测中直接执行回调，等价于"事务成功提交"
        lenient().when(transactionTemplate.execute(any()))
                .thenAnswer(invocation -> ((TransactionCallback<?>) invocation.getArgument(0)).doInTransaction(null));
    }

    @Test
    void bindTable_createsActiveSessionAndCreatorMemberWhenTableHasNoSession() {
        StoreTable table = new StoreTable();
        table.setId(12L);
        table.setStoreId(1L);
        table.setTableNumber("A03");
        table.setStatus(0);

        when(storeTableMapper.selectById(12L)).thenReturn(table);
        when(diningSessionMapper.selectOne(any())).thenReturn(null);
        when(diningSessionMemberMapper.selectCount(any())).thenReturn(0L);

        CustomerSessionBindRequest request = new CustomerSessionBindRequest();
        request.setStoreId(1L);
        request.setTableId(12L);
        request.setOpenid("openid-1");
        request.setNickName("Alice");
        request.setPhone("13812345678");
        request.setPrivacyAccepted(true);
        request.setConsentVersion("privacy-v1");

        when(privacyCryptoService.encryptNullable("13812345678")).thenReturn("enc:v1:phone");

        CustomerSessionBindResponse response = service.bindTable(request);

        assertThat(response.getSessionId()).startsWith("sess_");
        assertThat(response.getStoreId()).isEqualTo(1L);
        assertThat(response.getTableId()).isEqualTo(12L);
        assertThat(response.getTableNumber()).isEqualTo("A03");
        assertThat(response.getNewSession()).isTrue();

        ArgumentCaptor<DiningSession> sessionCaptor = ArgumentCaptor.forClass(DiningSession.class);
        verify(diningSessionMapper).insert(sessionCaptor.capture());
        DiningSession savedSession = sessionCaptor.getValue();
        assertThat(savedSession.getId()).isEqualTo(response.getSessionId());
        assertThat(savedSession.getStatus()).isEqualTo("ACTIVE");
        assertThat(savedSession.getStoreId()).isEqualTo(1L);
        assertThat(savedSession.getTableId()).isEqualTo(12L);

        ArgumentCaptor<DiningSessionMember> memberCaptor = ArgumentCaptor.forClass(DiningSessionMember.class);
        verify(diningSessionMemberMapper).insert(memberCaptor.capture());
        assertThat(memberCaptor.getValue().getSessionId()).isEqualTo(response.getSessionId());
        assertThat(memberCaptor.getValue().getOpenid()).isEqualTo("openid-1");
        assertThat(memberCaptor.getValue().getPhone()).isEqualTo("enc:v1:phone");
        assertThat(memberCaptor.getValue().getPhone()).doesNotContain("13812345678");
        assertThat(memberCaptor.getValue().getRole()).isEqualTo("CREATOR");

        ArgumentCaptor<StoreTable> tableCaptor = ArgumentCaptor.forClass(StoreTable.class);
        verify(storeTableMapper).updateById(tableCaptor.capture());
        assertThat(tableCaptor.getValue().getCurrentSessionId()).isEqualTo(response.getSessionId());
        assertThat(tableCaptor.getValue().getStatus()).isEqualTo(1);
    }

    @Test
    void bindTable_requiresPrivacyConsentBeforeOpeningSession() {
        CustomerSessionBindRequest request = new CustomerSessionBindRequest();
        request.setStoreId(1L);
        request.setTableId(12L);
        request.setOpenid("openid-1");
        request.setPrivacyAccepted(false);

        assertThatThrownBy(() -> service.bindTable(request))
                .isInstanceOf(com.example.foodrecommend.common.BusinessException.class)
                .hasMessageContaining("隐私授权");

        verifyNoInteractions(storeTableMapper);
        verifyNoInteractions(diningSessionMapper);
        verifyNoInteractions(diningSessionMemberMapper);
    }

    @Test
    void bindTable_recordsConsentAndEncryptedPhoneInGlobalProfile() {
        StoreTable table = new StoreTable();
        table.setId(12L);
        table.setStoreId(1L);
        table.setTableNumber("A03");

        when(storeTableMapper.selectById(12L)).thenReturn(table);
        when(diningSessionMapper.selectOne(any())).thenReturn(null);
        when(diningSessionMemberMapper.selectCount(any())).thenReturn(0L);
        when(customerGlobalProfileMapper.selectById("openid-1")).thenReturn(null);
        when(privacyCryptoService.encryptNullable("13812345678")).thenReturn("enc:v1:phone");

        CustomerSessionBindRequest request = new CustomerSessionBindRequest();
        request.setStoreId(1L);
        request.setTableId(12L);
        request.setOpenid("openid-1");
        request.setUnionid("union-1");
        request.setPhone("13812345678");
        request.setPrivacyAccepted(true);
        request.setConsentVersion("privacy-v1");

        service.bindTable(request);

        ArgumentCaptor<CustomerGlobalProfile> profileCaptor = ArgumentCaptor.forClass(CustomerGlobalProfile.class);
        verify(customerGlobalProfileMapper).insert(profileCaptor.capture());
        CustomerGlobalProfile saved = profileCaptor.getValue();
        assertThat(saved.getOpenid()).isEqualTo("openid-1");
        assertThat(saved.getUnionid()).isEqualTo("union-1");
        assertThat(saved.getPhone()).isEqualTo("enc:v1:phone");
        assertThat(saved.getPrivacyAccepted()).isEqualTo(1);
        assertThat(saved.getConsentVersion()).isEqualTo("privacy-v1");
        assertThat(saved.getConsentTime()).isNotNull();
    }

    @Test
    void bindTable_decryptsGlobalProfilePhoneBeforeMergingIntoSessionTags() {
        StoreTable table = new StoreTable();
        table.setId(12L);
        table.setStoreId(1L);
        table.setTableNumber("A03");

        DiningSession existing = new DiningSession();
        existing.setId("sess_existing");
        existing.setStoreId(1L);
        existing.setTableId(12L);
        existing.setStatus("ACTIVE");
        existing.setAccumulatedTagsJson("{}");

        CustomerGlobalProfile profile = new CustomerGlobalProfile();
        profile.setOpenid("openid-1");
        profile.setPhone("enc:v1:stored-phone");
        profile.setAvoidIngredients("[\"香菜\"]");

        when(storeTableMapper.selectById(12L)).thenReturn(table);
        when(diningSessionMapper.selectOne(any())).thenReturn(existing);
        when(diningSessionMemberMapper.selectCount(any())).thenReturn(1L);
        when(customerGlobalProfileMapper.selectById("openid-1")).thenReturn(profile);
        when(privacyCryptoService.decryptNullable("enc:v1:stored-phone")).thenReturn("13812345678");

        CustomerSessionBindRequest request = new CustomerSessionBindRequest();
        request.setStoreId(1L);
        request.setTableId(12L);
        request.setOpenid("openid-1");
        request.setPrivacyAccepted(true);
        request.setConsentVersion("privacy-v1");

        CustomerSessionBindResponse response = service.bindTable(request);

        assertThat(response.getAccumulatedTags().getPhone()).isEqualTo("13812345678");
        assertThat(response.getAccumulatedTags().getAvoidIngredients()).containsExactly("香菜");
        verify(diningSessionMapper).updateById(existing);
    }

    @Test
    void bindTable_reusesExistingActiveSessionAndDoesNotDuplicateMember() {
        StoreTable table = new StoreTable();
        table.setId(12L);
        table.setStoreId(1L);
        table.setTableNumber("A03");
        table.setCurrentSessionId("sess_existing");
        table.setStatus(1);

        DiningSession existing = new DiningSession();
        existing.setId("sess_existing");
        existing.setStoreId(1L);
        existing.setTableId(12L);
        existing.setStatus("ACTIVE");

        when(storeTableMapper.selectById(12L)).thenReturn(table);
        when(diningSessionMapper.selectOne(any())).thenReturn(existing);
        when(diningSessionMemberMapper.selectCount(any())).thenReturn(1L);

        CustomerSessionBindRequest request = new CustomerSessionBindRequest();
        request.setStoreId(1L);
        request.setTableId(12L);
        request.setOpenid("openid-1");
        request.setPrivacyAccepted(true);

        CustomerSessionBindResponse response = service.bindTable(request);

        assertThat(response.getSessionId()).isEqualTo("sess_existing");
        assertThat(response.getNewSession()).isFalse();
        verify(diningSessionMapper, never()).insert(any());
        verify(diningSessionMemberMapper, never()).insert(any());
    }

    @Test
    void collectVoiceText_mergesParsedTagsIntoSessionJsonAndMarksReadyWhenEnoughSignalsExist() throws Exception {
        DiningSession session = new DiningSession();
        session.setId("sess_1");
        session.setStoreId(1L);
        session.setTableId(12L);
        session.setStatus("ACTIVE");
        session.setAccumulatedTagsJson("{\"avoidIngredients\":[\"香菜\"],\"tastePreferences\":[\"酸\"]}");

        TagInputDTO parsed = new TagInputDTO();
        parsed.setPeopleCount("3-4");
        parsed.setDiningScene("朋友聚餐");
        parsed.setBudgetLevel("实惠");
        parsed.setAvoidIngredients(List.of("香菜", "牛肉"));
        parsed.setAllergens(List.of("花生"));

        when(diningSessionMapper.selectById("sess_1")).thenReturn(session);
        when(voiceUnderstandingService.parseVoiceText("我们三四个人，别放香菜和牛肉，有花生过敏，想吃实惠点"))
                .thenReturn(parsed);

        CustomerVoiceTextRequest request = new CustomerVoiceTextRequest();
        request.setSessionId("sess_1");
        request.setOpenid("openid-1");
        request.setVoiceText("我们三四个人，别放香菜和牛肉，有花生过敏，想吃实惠点");

        CustomerVoiceTextResponse response = service.collectVoiceText(request);

        assertThat(response.getRecommendationReady()).isTrue();
        assertThat(response.getAccumulatedTags().getPeopleCount()).isEqualTo("3-4");
        assertThat(response.getAccumulatedTags().getBudgetLevel()).isEqualTo("实惠");
        assertThat(response.getAccumulatedTags().getAvoidIngredients()).containsExactlyInAnyOrder("香菜", "牛肉");
        assertThat(response.getAccumulatedTags().getAllergens()).containsExactly("花生");

        ArgumentCaptor<DiningSession> sessionCaptor = ArgumentCaptor.forClass(DiningSession.class);
        verify(diningSessionMapper).updateById(sessionCaptor.capture());
        JsonNode saved = objectMapper.readTree(sessionCaptor.getValue().getAccumulatedTagsJson());
        assertThat(saved.path("avoidIngredients")).extracting(JsonNode::asText)
                .containsExactlyInAnyOrder("香菜", "牛肉");
        assertThat(sessionCaptor.getValue().getIsRecommendationReady()).isEqualTo(1);
    }

    @Test
    void updateStructuredTags_mergesStructuredTagsDirectlyWithoutLlm() throws Exception {
        DiningSession session = new DiningSession();
        session.setId("sess_opt");
        session.setStoreId(1L);
        session.setTableId(12L);
        session.setStatus("ACTIVE");
        session.setAccumulatedTagsJson("{\"peopleCount\":\"1\",\"diningScene\":\"便餐\"}");

        when(diningSessionMapper.selectById("sess_opt")).thenReturn(session);

        TagInputDTO directTags = new TagInputDTO();
        directTags.setPeopleCount("3-4");
        directTags.setDiningScene("生日派对");
        directTags.setBudgetLevel("品质适中");
        directTags.setTastePreferences(List.of("微辣酸香", "少油低卡"));
        directTags.setAvoidIngredients(List.of("香菜"));

        com.example.foodrecommend.dto.CustomerTagUpdateRequest request = new com.example.foodrecommend.dto.CustomerTagUpdateRequest();
        request.setSessionId("sess_opt");
        request.setOpenid("openid-test");
        request.setTags(directTags);

        CustomerVoiceTextResponse response = service.updateStructuredTags(request);

        assertThat(response.getRecommendationReady()).isTrue();
        assertThat(response.getAccumulatedTags().getPeopleCount()).isEqualTo("3-4");
        assertThat(response.getAccumulatedTags().getDiningScene()).isEqualTo("生日派对");
        assertThat(response.getAccumulatedTags().getBudgetLevel()).isEqualTo("品质适中");
        assertThat(response.getAccumulatedTags().getTastePreferences()).containsExactlyInAnyOrder("微辣酸香", "少油低卡");
        assertThat(response.getAccumulatedTags().getAvoidIngredients()).containsExactly("香菜");
    }

    @Test
    void updateStructuredTags_doesNotConsumeRateLimit_andSucceedsWhenDailyLimitExceeded() {
        DiningSession session = new DiningSession();
        session.setId("sess_rate_limit_exempt");
        session.setStatus("ACTIVE");
        session.setAccumulatedTagsJson("{}");

        when(diningSessionMapper.selectById("sess_rate_limit_exempt")).thenReturn(session);
        // 模拟 AI 日限流额度已耗尽（使用 lenient，因为业务代码已不再调用限流器）
        lenient().when(customerRateLimitService.tryConsume("openid-exempt")).thenReturn(false);

        com.example.foodrecommend.dto.CustomerTagUpdateRequest request = new com.example.foodrecommend.dto.CustomerTagUpdateRequest();
        request.setSessionId("sess_rate_limit_exempt");
        request.setOpenid("openid-exempt");
        TagInputDTO tags = new TagInputDTO();
        tags.setPeopleCount("2");
        request.setTags(tags);

        CustomerVoiceTextResponse response = service.updateStructuredTags(request);

        assertThat(response).isNotNull();
        assertThat(response.getAccumulatedTags().getPeopleCount()).isEqualTo("2");
        // 验证确实从未向 AI 限流器请求令牌，零额度消耗
        verify(customerRateLimitService, never()).tryConsume("openid-exempt");
    }

    @Test
    void collectVoiceText_rejectsBeforeParsingWhenCustomerDailyLimitExceeded() {
        DiningSession session = new DiningSession();
        session.setId("sess_1");
        session.setStatus("ACTIVE");
        session.setAccumulatedTagsJson("{}");

        when(diningSessionMapper.selectById("sess_1")).thenReturn(session);
        when(customerRateLimitService.tryConsume("openid-1")).thenReturn(false);

        CustomerVoiceTextRequest request = new CustomerVoiceTextRequest();
        request.setSessionId("sess_1");
        request.setOpenid("openid-1");
        request.setVoiceText("想吃清淡一点");

        assertThatThrownBy(() -> service.collectVoiceText(request))
                .isInstanceOf(com.example.foodrecommend.common.BusinessException.class)
                .hasMessageContaining("今日智能点餐次数已达上限");

        verifyNoInteractions(voiceUnderstandingService);
        verify(diningSessionMapper, never()).updateById(any());
    }

    @Test
    void collectVoiceText_returnsFallbackMessageWhenUnderstandingFails() {
        DiningSession session = new DiningSession();
        session.setId("sess_1");
        session.setStatus("ACTIVE");
        session.setAccumulatedTagsJson("{}");

        when(diningSessionMapper.selectById("sess_1")).thenReturn(session);
        doThrow(new BusinessException("上游模型超时"))
                .when(voiceUnderstandingService).parseVoiceText("想吃清淡一点");

        CustomerVoiceTextRequest request = new CustomerVoiceTextRequest();
        request.setSessionId("sess_1");
        request.setOpenid("openid-1");
        request.setVoiceText("想吃清淡一点");

        assertThatThrownBy(() -> service.collectVoiceText(request))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("偏好解析暂时不可用")
                .hasMessageContaining("文字输入");

        verify(diningSessionMapper, never()).updateById(any());
    }

    @Test
    void collectVoiceAudio_transcribesAudioThenMergesTagsIntoSession() {
        DiningSession session = new DiningSession();
        session.setId("sess_1");
        session.setStoreId(1L);
        session.setTableId(12L);
        session.setStatus("ACTIVE");
        session.setAccumulatedTagsJson("{}");

        TagInputDTO parsed = new TagInputDTO();
        parsed.setPeopleCount("2");
        parsed.setDiningScene("约会");
        parsed.setTastePreferences(List.of("清淡"));

        MockMultipartFile file = new MockMultipartFile(
                "file",
                "voice.mp3",
                "audio/mpeg",
                "fake audio".getBytes(java.nio.charset.StandardCharsets.UTF_8));

        when(recommendService.transcribeAudio(file)).thenReturn("两个人，想吃清淡一点");
        when(diningSessionMapper.selectById("sess_1")).thenReturn(session);
        when(voiceUnderstandingService.parseVoiceText("两个人，想吃清淡一点")).thenReturn(parsed);

        CustomerVoiceTextResponse response = service.collectVoiceAudio("sess_1", "openid-1", file);

        assertThat(response.getParsedText()).isEqualTo("两个人，想吃清淡一点");
        assertThat(response.getAccumulatedTags().getPeopleCount()).isEqualTo("2");
        assertThat(response.getAccumulatedTags().getDiningScene()).isEqualTo("约会");
        assertThat(response.getAccumulatedTags().getTastePreferences()).containsExactly("清淡");
        verify(recommendService).transcribeAudio(file);
        verify(voiceUnderstandingService).parseVoiceText("两个人，想吃清淡一点");
        verify(diningSessionMapper).updateById(any());
    }

    @Test
    void collectVoiceText_runsMergeInsideSessionLock() {
        DiningSession session = new DiningSession();
        session.setId("sess_1");
        session.setStatus("ACTIVE");
        session.setAccumulatedTagsJson("{}");

        TagInputDTO parsed = new TagInputDTO();
        parsed.setPeopleCount("2");
        parsed.setDiningScene("朋友聚餐");
        parsed.setTastePreferences(List.of("清淡"));

        when(diningSessionMapper.selectById("sess_1")).thenReturn(session);
        when(voiceUnderstandingService.parseVoiceText("两个人，想吃清淡一点")).thenReturn(parsed);

        CustomerVoiceTextRequest request = new CustomerVoiceTextRequest();
        request.setSessionId("sess_1");
        request.setOpenid("openid-1");
        request.setVoiceText("两个人，想吃清淡一点");

        service.collectVoiceText(request);

        verify(customerSessionLockService).executeWithSessionLock(eq("sess_1"), any());
    }

    @Test
    void collectVoiceAudio_rejectsBeforeTranscribingWhenCustomerDailyLimitExceeded() {
        DiningSession session = new DiningSession();
        session.setId("sess_1");
        session.setStatus("ACTIVE");
        session.setAccumulatedTagsJson("{}");

        MockMultipartFile file = new MockMultipartFile(
                "file",
                "voice.mp3",
                "audio/mpeg",
                "fake audio".getBytes(java.nio.charset.StandardCharsets.UTF_8));

        when(diningSessionMapper.selectById("sess_1")).thenReturn(session);
        when(customerRateLimitService.tryConsume("openid-1")).thenReturn(false);

        assertThatThrownBy(() -> service.collectVoiceAudio("sess_1", "openid-1", file))
                .isInstanceOf(com.example.foodrecommend.common.BusinessException.class)
                .hasMessageContaining("今日智能点餐次数已达上限");

        verifyNoInteractions(recommendService);
        verifyNoInteractions(voiceUnderstandingService);
        verify(diningSessionMapper, never()).updateById(any());
    }

    @Test
    void collectVoiceAudio_returnsFallbackMessageWhenTranscriptionFails() {
        DiningSession session = new DiningSession();
        session.setId("sess_1");
        session.setStatus("ACTIVE");
        session.setAccumulatedTagsJson("{}");

        MockMultipartFile file = new MockMultipartFile(
                "file",
                "voice.mp3",
                "audio/mpeg",
                "fake audio".getBytes(java.nio.charset.StandardCharsets.UTF_8));

        when(diningSessionMapper.selectById("sess_1")).thenReturn(session);
        doThrow(new BusinessException("ASR 上游失败"))
                .when(recommendService).transcribeAudio(file);

        assertThatThrownBy(() -> service.collectVoiceAudio("sess_1", "openid-1", file))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("语音识别暂时不可用")
                .hasMessageContaining("文字输入");

        verifyNoInteractions(voiceUnderstandingService);
        verify(diningSessionMapper, never()).updateById(any());
    }

    @Test
    void triggerRecommendation_callsExistingPipelineAndLinksRecordBackToSession() {
        DiningSession session = new DiningSession();
        session.setId("sess_1");
        session.setStoreId(1L);
        session.setTableId(12L);
        session.setStatus("ACTIVE");
        session.setAccumulatedTagsJson("{\"peopleCount\":\"2\",\"diningScene\":\"朋友聚餐\",\"budgetLevel\":\"中等\"}");

        RecommendWithScriptDTO pipelineResult = new RecommendWithScriptDTO();
        pipelineResult.setRecordId(99L);

        RecommendationRecord record = new RecommendationRecord();
        record.setId(99L);
        StoreTable table = new StoreTable();
        table.setId(12L);
        table.setStoreId(1L);
        table.setTableNumber("A03");

        when(diningSessionMapper.selectById("sess_1")).thenReturn(session);
        when(recommendService.recommendByTags(any(), eq(null), eq(null))).thenReturn(pipelineResult);
        when(recommendationRecordMapper.selectById(99L)).thenReturn(record);
        when(storeTableMapper.selectById(12L)).thenReturn(table);

        CustomerRecommendTriggerRequest request = new CustomerRecommendTriggerRequest();
        request.setSessionId("sess_1");
        request.setOpenid("openid-1");

        RecommendWithScriptDTO response = service.triggerRecommendation(request);

        assertThat(response.getRecordId()).isEqualTo(99L);

        ArgumentCaptor<DiningSession> sessionCaptor = ArgumentCaptor.forClass(DiningSession.class);
        verify(diningSessionMapper).updateById(sessionCaptor.capture());
        assertThat(sessionCaptor.getValue().getRecommendationRecordId()).isEqualTo(99L);
        assertThat(sessionCaptor.getValue().getIsRecommendationReady()).isEqualTo(1);

        ArgumentCaptor<RecommendationRecord> recordCaptor = ArgumentCaptor.forClass(RecommendationRecord.class);
        verify(recommendationRecordMapper).updateById(recordCaptor.capture());
        assertThat(recordCaptor.getValue().getStoreId()).isEqualTo(1L);
        assertThat(recordCaptor.getValue().getTableId()).isEqualTo(12L);
        assertThat(recordCaptor.getValue().getSessionId()).isEqualTo("sess_1");

        verify(waiterNotificationService).publishRecommendationReady(session, table, pipelineResult);
    }

    @Test
    void triggerRecommendation_rejectsBeforeCallingPipelineWhenCustomerDailyLimitExceeded() {
        DiningSession session = new DiningSession();
        session.setId("sess_1");
        session.setStatus("ACTIVE");
        session.setAccumulatedTagsJson("{\"peopleCount\":\"2\"}");

        when(diningSessionMapper.selectById("sess_1")).thenReturn(session);
        when(customerRateLimitService.tryConsume("openid-1")).thenReturn(false);

        CustomerRecommendTriggerRequest request = new CustomerRecommendTriggerRequest();
        request.setSessionId("sess_1");
        request.setOpenid("openid-1");

        assertThatThrownBy(() -> service.triggerRecommendation(request))
                .isInstanceOf(com.example.foodrecommend.common.BusinessException.class)
                .hasMessageContaining("今日智能点餐次数已达上限");

        verifyNoInteractions(recommendService);
        verifyNoInteractions(waiterNotificationService);
        verify(diningSessionMapper, never()).updateById(any());
    }

    @Test
    void checkoutSession_marksSessionPaidAndClearsTableCurrentSession() {
        DiningSession session = new DiningSession();
        session.setId("sess_1");
        session.setStoreId(1L);
        session.setTableId(12L);
        session.setStatus("ACTIVE");

        StoreTable table = new StoreTable();
        table.setId(12L);
        table.setStoreId(1L);
        table.setTableNumber("A03");
        table.setStatus(1);
        table.setCurrentSessionId("sess_1");

        when(diningSessionMapper.selectById("sess_1")).thenReturn(session);
        when(diningSessionMemberMapper.selectCount(any())).thenReturn(1L);
        when(storeTableMapper.selectById(12L)).thenReturn(table);
        // 实现使用带状态断言的原子更新（eq status=ACTIVE → set PAID），靠影响行数
        // 判断是否重复结账；未 stub 时 Mockito 返回 0，会被当成"已结账"。
        when(diningSessionMapper.update(eq(null), any())).thenReturn(1);

        CustomerSessionCheckoutRequest request = new CustomerSessionCheckoutRequest();
        request.setSessionId("sess_1");
        request.setOpenid("openid-1");

        CustomerSessionCheckoutResponse response = service.checkoutSession(request);

        assertThat(response.getSessionId()).isEqualTo("sess_1");
        assertThat(response.getSessionStatus()).isEqualTo("PAID");
        assertThat(response.getTableId()).isEqualTo(12L);
        assertThat(response.getTableStatus()).isEqualTo(2);

        @SuppressWarnings("rawtypes")
        ArgumentCaptor<com.baomidou.mybatisplus.core.conditions.Wrapper> sessionWrapperCaptor =
                ArgumentCaptor.forClass(com.baomidou.mybatisplus.core.conditions.Wrapper.class);
        verify(diningSessionMapper).update(eq(null), sessionWrapperCaptor.capture());
        assertThat(sessionWrapperCaptor.getValue().getSqlSet()).contains("status");

        @SuppressWarnings("rawtypes")
        ArgumentCaptor<com.baomidou.mybatisplus.core.conditions.Wrapper> wrapperCaptor =
                ArgumentCaptor.forClass(com.baomidou.mybatisplus.core.conditions.Wrapper.class);
        verify(storeTableMapper).update(eq(null), wrapperCaptor.capture());
        assertThat(wrapperCaptor.getValue().getSqlSet()).contains("status");
        assertThat(wrapperCaptor.getValue().getCustomSqlSegment()).contains("current_session_id");
    }

    @Test
    void checkoutSession_rejectsWhenOpenidIsNotSessionMember() {
        DiningSession session = new DiningSession();
        session.setId("sess_1");
        session.setStoreId(1L);
        session.setTableId(12L);
        session.setStatus("ACTIVE");

        when(diningSessionMapper.selectById("sess_1")).thenReturn(session);
        when(diningSessionMemberMapper.selectCount(any())).thenReturn(0L, 1L);

        CustomerSessionCheckoutRequest request = new CustomerSessionCheckoutRequest();
        request.setSessionId("sess_1");
        request.setOpenid("stranger");

        assertThatThrownBy(() -> service.checkoutSession(request))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("not a member");

        verify(diningSessionMapper, never()).updateById(any());
        verify(storeTableMapper, never()).update(any(), any());
    }

    @Test
    void checkoutSession_rejectsWhenActiveOrdersAreNotYetServed() {
        DiningSession session = new DiningSession();
        session.setId("sess_unserved");
        session.setStoreId(1L);
        session.setTableId(12L);
        session.setStatus("ACTIVE");

        when(diningSessionMapper.selectById("sess_unserved")).thenReturn(session);
        when(diningSessionMemberMapper.selectCount(any())).thenReturn(1L);

        StoreTable table = new StoreTable();
        table.setId(12L);
        table.setStoreId(1L);
        table.setStatus(1);
        table.setCurrentSessionId("sess_unserved");
        when(storeTableMapper.selectById(12L)).thenReturn(table);

        WaiterOrderDTO order1 = new WaiterOrderDTO();
        order1.setId(101L);
        order1.setStatus("CONFIRMED"); // Still cooking
        when(waiterNotificationService.listOrdersBySessionId("sess_unserved")).thenReturn(List.of(order1));

        CustomerSessionCheckoutRequest request = new CustomerSessionCheckoutRequest();
        request.setSessionId("sess_unserved");
        request.setOpenid("openid-1");

        assertThatThrownBy(() -> service.checkoutSession(request))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("尚有后厨制作中或待接单的菜品");

        verify(diningSessionMapper, never()).update(any(), any());
    }

    @Test
    void checkoutSession_succeedsWhenAllActiveOrdersAreServed() {
        DiningSession session = new DiningSession();
        session.setId("sess_all_served");
        session.setStoreId(1L);
        session.setTableId(12L);
        session.setStatus("ACTIVE");

        when(diningSessionMapper.selectById("sess_all_served")).thenReturn(session);
        when(diningSessionMemberMapper.selectCount(any())).thenReturn(1L);

        StoreTable table = new StoreTable();
        table.setId(12L);
        table.setStoreId(1L);
        table.setStatus(1);
        table.setCurrentSessionId("sess_all_served");
        when(storeTableMapper.selectById(12L)).thenReturn(table);

        WaiterOrderDTO servedOrder = new WaiterOrderDTO();
        servedOrder.setId(201L);
        servedOrder.setStatus("SERVED");

        WaiterOrderDTO cancelledOrder = new WaiterOrderDTO();
        cancelledOrder.setId(202L);
        cancelledOrder.setStatus("CANCELLED");

        when(waiterNotificationService.listOrdersBySessionId("sess_all_served"))
                .thenReturn(List.of(servedOrder, cancelledOrder));
        when(diningSessionMapper.update(eq(null), any())).thenReturn(1);

        CustomerSessionCheckoutRequest request = new CustomerSessionCheckoutRequest();
        request.setSessionId("sess_all_served");
        request.setOpenid("openid-1");

        CustomerSessionCheckoutResponse response = service.checkoutSession(request);
        assertThat(response.getSessionStatus()).isEqualTo("PAID");
        assertThat(response.getTableStatus()).isEqualTo(2);
    }

    @Test
    void submitOrder_capturesSpecificationAndDeductsStockAtomically() {
        DiningSession session = new DiningSession();
        session.setId("sess_spec_order");
        session.setStoreId(1L);
        session.setTableId(10L);
        session.setStatus("ACTIVE");
        // 提交订单需能取到合法就餐人数（Feature 5 强校验），否则会先于库存逻辑抛业务异常
        session.setPartySize(2);

        StoreTable table = new StoreTable();
        table.setId(10L);
        table.setStoreId(1L);
        table.setTableNumber("T10");
        table.setStatus(1);
        table.setCurrentSessionId("sess_spec_order");

        when(diningSessionMapper.selectById("sess_spec_order")).thenReturn(session);
        when(diningSessionMemberMapper.selectCount(any())).thenReturn(1L);
        when(storeTableMapper.selectById(10L)).thenReturn(table);

        Dish dish1 = new Dish();
        dish1.setId(101L);
        dish1.setName("小炒肉");
        dish1.setPrice(new java.math.BigDecimal("38.00"));
        dish1.setStock(20);
        dish1.setStatus(1);

        Dish dish2 = new Dish();
        dish2.setId(102L);
        dish2.setName("柠檬水");
        dish2.setPrice(new java.math.BigDecimal("12.00"));
        dish2.setStock(15);
        dish2.setStatus(1);

        when(dishService.getById(101L)).thenReturn(dish1);
        when(dishService.getById(102L)).thenReturn(dish2);

        CustomerOrderSubmitRequest.Item item1 = new CustomerOrderSubmitRequest.Item();
        item1.setDishId(101L);
        item1.setQuantity(2);
        item1.setSpecification("微辣");

        CustomerOrderSubmitRequest.Item item2 = new CustomerOrderSubmitRequest.Item();
        item2.setDishId(102L);
        item2.setQuantity(1);
        item2.setSpecification("去冰, 常温");

        CustomerOrderSubmitRequest request = new CustomerOrderSubmitRequest();
        request.setSessionId("sess_spec_order");
        request.setOpenid("openid-1");
        request.setItems(List.of(item1, item2));

        CustomerOrderSubmitResponse response = service.submitOrder(request);

        assertThat(response).isNotNull();
        assertThat(response.getItemCount()).isEqualTo(2);
        assertThat(response.getTotalQuantity()).isEqualTo(3);
        assertThat(response.getTotalAmount()).isEqualByComparingTo(new java.math.BigDecimal("88.00"));

        // 验证 specification 正确传递到 CustomerOrderItemDTO
        assertThat(response.getItems()).hasSize(2);
        CustomerOrderItemDTO outItem1 = response.getItems().stream()
                .filter(i -> i.getDishId().equals(101L)).findFirst().orElseThrow();
        assertThat(outItem1.getSpecification()).isEqualTo("微辣");
        assertThat(outItem1.getQuantity()).isEqualTo(2);

        CustomerOrderItemDTO outItem2 = response.getItems().stream()
                .filter(i -> i.getDishId().equals(102L)).findFirst().orElseThrow();
        assertThat(outItem2.getSpecification()).isEqualTo("去冰, 常温");
        assertThat(outItem2.getQuantity()).isEqualTo(1);

        // 验证原子库存扣减
        verify(dishService).deductStock(101L, 2);
        verify(dishService).deductStock(102L, 1);

        // 验证广播给服务员
        verify(waiterNotificationService).publishCustomerOrder(eq(session), eq(table), any(), eq(response.getItems()), eq("openid-1"));
    }

    @Test
    void submitOrder_insufficientStock_throwsBusinessException() {
        DiningSession session = new DiningSession();
        session.setId("sess_nostock");
        session.setStoreId(1L);
        session.setTableId(10L);
        session.setStatus("ACTIVE");
        // 同上：先满足就餐人数强校验，确保用例真正命中库存不足分支
        session.setPartySize(2);

        when(diningSessionMapper.selectById("sess_nostock")).thenReturn(session);
        when(diningSessionMemberMapper.selectCount(any())).thenReturn(1L);

        StoreTable table = new StoreTable();
        table.setId(10L);
        table.setStoreId(1L);
        table.setTableNumber("T10");
        table.setStatus(1);
        when(storeTableMapper.selectById(10L)).thenReturn(table);

        Dish dish = new Dish();
        dish.setId(101L);
        dish.setName("限量烤鸭");
        dish.setPrice(new java.math.BigDecimal("128.00"));
        dish.setStock(1);
        dish.setStatus(1);
        when(dishService.getById(101L)).thenReturn(dish);

        CustomerOrderSubmitRequest.Item item = new CustomerOrderSubmitRequest.Item();
        item.setDishId(101L);
        item.setQuantity(3);

        CustomerOrderSubmitRequest request = new CustomerOrderSubmitRequest();
        request.setSessionId("sess_nostock");
        request.setOpenid("openid-1");
        request.setItems(List.of(item));

        assertThatThrownBy(() -> service.submitOrder(request))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("库存不足");

        verify(dishService, never()).deductStock(any(), anyInt());
        verifyNoInteractions(waiterNotificationService);
    }
}


