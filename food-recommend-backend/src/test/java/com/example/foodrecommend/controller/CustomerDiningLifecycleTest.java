package com.example.foodrecommend.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.foodrecommend.dto.CustomerRecommendTriggerRequest;
import com.example.foodrecommend.dto.CustomerSessionBindRequest;
import com.example.foodrecommend.dto.CustomerSessionBindResponse;
import com.example.foodrecommend.dto.CustomerSessionCheckoutRequest;
import com.example.foodrecommend.dto.CustomerSessionCheckoutResponse;
import com.example.foodrecommend.dto.CustomerVoiceTextRequest;
import com.example.foodrecommend.dto.CustomerVoiceTextResponse;
import com.example.foodrecommend.dto.RecommendDishDTO;
import com.example.foodrecommend.dto.RecommendRequestDTO;
import com.example.foodrecommend.dto.RecommendWithScriptDTO;
import com.example.foodrecommend.dto.TagInputDTO;
import com.example.foodrecommend.entity.CustomerGlobalProfile;
import com.example.foodrecommend.entity.DiningSession;
import com.example.foodrecommend.entity.DiningSessionMember;
import com.example.foodrecommend.entity.RecommendationRecord;
import com.example.foodrecommend.entity.Store;
import com.example.foodrecommend.entity.StoreTable;
import com.example.foodrecommend.entity.WaiterNotificationEvent;
import com.example.foodrecommend.mapper.CustomerGlobalProfileMapper;
import com.example.foodrecommend.mapper.DiningSessionMapper;
import com.example.foodrecommend.mapper.DiningSessionMemberMapper;
import com.example.foodrecommend.mapper.RecommendationRecordMapper;
import com.example.foodrecommend.mapper.StoreMapper;
import com.example.foodrecommend.mapper.StoreTableMapper;
import com.example.foodrecommend.mapper.WaiterNotificationEventMapper;
import com.example.foodrecommend.service.RecommendService;
import com.example.foodrecommend.service.VoiceUnderstandingService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.jdbc.Sql;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@SpringBootTest
@Sql("classpath:db/schema.sql")
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:customer_lifecycle;MODE=MySQL;DATABASE_TO_UPPER=false;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "privacy.crypto.secret=it-privacy-secret-at-least-32-bytes",
        "customer.rate-limit.daily-ai-limit=30",
        "jwt.secret=test-secret-for-jwt-provider-at-least-32-bytes",
        "jwt.expiration=86400000"
})
class CustomerDiningLifecycleTest {

    @Autowired private CustomerDiningController controller;
    @Autowired private StoreMapper storeMapper;
    @Autowired private StoreTableMapper storeTableMapper;
    @Autowired private DiningSessionMapper diningSessionMapper;
    @Autowired private DiningSessionMemberMapper diningSessionMemberMapper;
    @Autowired private CustomerGlobalProfileMapper customerGlobalProfileMapper;
    @Autowired private RecommendationRecordMapper recommendationRecordMapper;
    @Autowired private WaiterNotificationEventMapper waiterNotificationEventMapper;

    @MockBean private VoiceUnderstandingService voiceUnderstandingService;
    @MockBean private RecommendService recommendService;

    @Test
    void customerDiningLifecycle_bindsCollectsRecommendsNotifiesAndChecksOut() {
        Store store = new Store();
        store.setMerchantId(100L);
        store.setName("Lifecycle Store");
        storeMapper.insert(store);

        StoreTable table = new StoreTable();
        table.setStoreId(store.getId());
        table.setTableNumber("A03");
        table.setStatus(0);
        storeTableMapper.insert(table);

        CustomerSessionBindRequest bindRequest = new CustomerSessionBindRequest();
        bindRequest.setStoreId(store.getId());
        bindRequest.setTableId(table.getId());
        bindRequest.setOpenid("openid-it");
        bindRequest.setPhone("13812345678");
        bindRequest.setPrivacyAccepted(true);
        bindRequest.setConsentVersion("privacy-v1");

        CustomerSessionBindResponse bindResponse = controller.bindTable(bindRequest).getData();

        assertThat(bindResponse.getSessionId()).startsWith("sess_");
        StoreTable diningTable = storeTableMapper.selectById(table.getId());
        assertThat(diningTable.getStatus()).isEqualTo(1);
        assertThat(diningTable.getCurrentSessionId()).isEqualTo(bindResponse.getSessionId());

        DiningSessionMember member = diningSessionMemberMapper.selectOne(
                new LambdaQueryWrapper<DiningSessionMember>()
                        .eq(DiningSessionMember::getSessionId, bindResponse.getSessionId())
                        .eq(DiningSessionMember::getOpenid, "openid-it"));
        assertThat(member).isNotNull();
        assertThat(member.getPhone()).startsWith("enc:v1:");
        assertThat(member.getPhone()).doesNotContain("13812345678");

        CustomerGlobalProfile profile = customerGlobalProfileMapper.selectById("openid-it");
        assertThat(profile).isNotNull();
        assertThat(profile.getPrivacyAccepted()).isEqualTo(1);
        assertThat(profile.getPhone()).startsWith("enc:v1:");

        TagInputDTO parsed = new TagInputDTO();
        parsed.setPeopleCount("2");
        parsed.setDiningScene("friends");
        parsed.setBudgetLevel("mid");
        parsed.setTastePreferences(List.of("light"));
        when(voiceUnderstandingService.parseVoiceText("two people, light food")).thenReturn(parsed);

        CustomerVoiceTextRequest voiceRequest = new CustomerVoiceTextRequest();
        voiceRequest.setSessionId(bindResponse.getSessionId());
        voiceRequest.setOpenid("openid-it");
        voiceRequest.setVoiceText("two people, light food");

        CustomerVoiceTextResponse voiceResponse = controller.collectVoiceText(voiceRequest).getData();

        assertThat(voiceResponse.getRecommendationReady()).isTrue();
        DiningSession readySession = diningSessionMapper.selectById(bindResponse.getSessionId());
        assertThat(readySession.getIsRecommendationReady()).isEqualTo(1);
        assertThat(readySession.getAccumulatedTagsJson()).contains("peopleCount");

        RecommendationRecord record = new RecommendationRecord();
        record.setQueryText("customer lifecycle");
        recommendationRecordMapper.insert(record);

        RecommendDishDTO dish = new RecommendDishDTO();
        dish.setDishId(9L);
        dish.setName("Lifecycle Dish");
        dish.setPrice(new BigDecimal("38.00"));
        dish.setScore(90);

        RecommendWithScriptDTO recommendResult = new RecommendWithScriptDTO();
        recommendResult.setRecordId(record.getId());
        recommendResult.setOpeningScript("Ready for table A03");
        recommendResult.setRecommendations(List.of(dish));
        when(recommendService.recommendByTags(any(RecommendRequestDTO.class), eq(null), eq(null)))
                .thenReturn(recommendResult);

        CustomerRecommendTriggerRequest recommendRequest = new CustomerRecommendTriggerRequest();
        recommendRequest.setSessionId(bindResponse.getSessionId());
        recommendRequest.setOpenid("openid-it");

        RecommendWithScriptDTO generated = controller.triggerRecommendation(recommendRequest).getData();

        assertThat(generated.getRecordId()).isEqualTo(record.getId());
        RecommendationRecord linkedRecord = recommendationRecordMapper.selectById(record.getId());
        assertThat(linkedRecord.getStoreId()).isEqualTo(store.getId());
        assertThat(linkedRecord.getTableId()).isEqualTo(table.getId());
        assertThat(linkedRecord.getSessionId()).isEqualTo(bindResponse.getSessionId());

        WaiterNotificationEvent event = waiterNotificationEventMapper.selectOne(
                new LambdaQueryWrapper<WaiterNotificationEvent>()
                        .eq(WaiterNotificationEvent::getStoreId, store.getId()));
        assertThat(event).isNotNull();
        assertThat(event.getEventType()).isEqualTo("RECOMMENDATION_READY");
        assertThat(event.getPayloadJson()).contains(bindResponse.getSessionId(), "Lifecycle Dish");

        CustomerSessionCheckoutRequest checkoutRequest = new CustomerSessionCheckoutRequest();
        checkoutRequest.setSessionId(bindResponse.getSessionId());
        checkoutRequest.setOpenid("openid-it");

        CustomerSessionCheckoutResponse checkoutResponse = controller.checkoutSession(checkoutRequest).getData();

        assertThat(checkoutResponse.getSessionStatus()).isEqualTo("PAID");
        assertThat(checkoutResponse.getTableStatus()).isEqualTo(2);
        DiningSession paidSession = diningSessionMapper.selectById(bindResponse.getSessionId());
        assertThat(paidSession.getStatus()).isEqualTo("PAID");
        StoreTable cleanupTable = storeTableMapper.selectById(table.getId());
        assertThat(cleanupTable.getCurrentSessionId()).isEqualTo(bindResponse.getSessionId());
        assertThat(cleanupTable.getStatus()).isEqualTo(2);
    }
}
