package com.example.foodrecommend.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.foodrecommend.common.BusinessException;
import com.example.foodrecommend.config.AiModelConfig;
import com.example.foodrecommend.dto.*;
import com.example.foodrecommend.entity.*;
import com.example.foodrecommend.mapper.*;
import com.example.foodrecommend.security.PrivacyCryptoService;
import com.example.foodrecommend.service.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import okhttp3.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.util.*;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Adversarial Stress Tests for Milestone 1 (R1 - Recommendation HA Fallback & Env Config).
 *
 * Covers:
 * 1. DeepSeek Outage Matrix:
 *    - Invalid API key ("invalid-key-xyz")
 *    - Blank / empty / null API keys
 *    - HTTP 401 Unauthorized
 *    - HTTP 429 Too Many Requests
 *    - HTTP 500 Internal Server Error
 *    - HTTP 502 Bad Gateway
 *    - HTTP 503 Service Unavailable
 *    - HTTP 504 Gateway Timeout
 *    - Network SocketTimeoutException
 *    - Connection refused ConnectException
 *    - Malformed / truncated / empty / HTML response bodies
 *    - Missing choices / empty choices / null content
 *    - Hallucinated dish IDs / manipulated dish names / unavailable dishes
 * 2. Downstream Pipeline Resilience:
 *    - RecommendationRankingServiceImpl catches unexpected AiRerankService exceptions
 *    - RecommendServiceImpl.saveRecommendationRecord generates non-null recordId and non-empty recommendedDishIds
 *    - Bypasses Agent 5 LLM script generation when fallback provides scripts
 * 3. End-to-End Customer Ordering Flow:
 *    - DeepSeek outage does NOT disrupt customer ordering flow
 *    - Customer dining session binds table -> triggers recommendation -> submits order successfully
 */
@ExtendWith(MockitoExtension.class)
public class AiRerankAdversarialStressTest {

    @Mock private PromptTemplateMapper promptTemplateMapper;
    @Mock private OkHttpClient httpClient;
    @Mock private Call call;
    @Mock private DishMapper dishMapper;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private Dish createDish(Long id, String name, int sales, double margin, BigDecimal price, int stock, int status) {
        Dish dish = new Dish();
        dish.setId(id);
        dish.setName(name);
        dish.setSales(sales);
        dish.setGrossMargin(BigDecimal.valueOf(margin));
        dish.setPrice(price);
        dish.setStock(stock);
        dish.setStatus(status);
        dish.setCalories(450);
        dish.setProtein(BigDecimal.valueOf(20.0));
        dish.setImageUrl("http://img/" + id + ".jpg");
        return dish;
    }

    private Dish createValidDish(Long id, String name, int sales, double margin) {
        return createDish(id, name, sales, margin, BigDecimal.valueOf(50), 100, 1);
    }

    private AiModelConfig createConfig(String apiKey) {
        AiModelConfig config = new AiModelConfig();
        AiModelConfig.ModelProperties rerank = new AiModelConfig.ModelProperties();
        rerank.setApiKey(apiKey);
        rerank.setBaseUrl("https://api.deepseek.com");
        rerank.setModel("deepseek-chat");
        rerank.setMaxTokens(1000);
        config.setRerank(rerank);
        return config;
    }

    private Response mockHttpResponse(int code, String message, String body) {
        Request req = new Request.Builder().url("https://api.deepseek.com/chat/completions").build();
        return new Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(code)
                .message(message)
                .body(ResponseBody.create(body, MediaType.parse("application/json")))
                .build();
    }

    // =========================================================================
    // 1. Stress Test: Simulated Outage Matrix
    // =========================================================================

    @Test
    @DisplayName("Outage Matrix: Blank API key triggers rule-based fallback without network call")
    void testBlankApiKey_returnsFallbackWithoutNetworkCall() {
        AiModelConfig config = createConfig("   ");
        AiRerankServiceImpl service = new AiRerankServiceImpl(config, promptTemplateMapper, objectMapper, httpClient, dishMapper);

        List<Dish> candidates = List.of(createValidDish(1L, "招牌烤鸭", 200, 0.75));
        RerankResultDTO result = service.rerank(new UserProfileDTO(), candidates);

        assertThat(result).isNotNull();
        assertThat(result.getSummary()).isEqualTo("为您优选了以下菜品");
        assertThat(result.getRecommendations()).hasSize(1);
        assertThat(result.getRecommendations().get(0).getDishId()).isEqualTo(1L);
        verifyNoInteractions(httpClient);
    }

    @Test
    @DisplayName("Outage Matrix: Null API key triggers rule-based fallback without network call")
    void testNullApiKey_returnsFallbackWithoutNetworkCall() {
        AiModelConfig config = createConfig(null);
        AiRerankServiceImpl service = new AiRerankServiceImpl(config, promptTemplateMapper, objectMapper, httpClient, dishMapper);

        List<Dish> candidates = List.of(createValidDish(2L, "水煮鱼", 180, 0.70));
        RerankResultDTO result = service.rerank(new UserProfileDTO(), candidates);

        assertThat(result).isNotNull();
        assertThat(result.getRecommendations()).hasSize(1);
        verifyNoInteractions(httpClient);
    }

    @Test
    @DisplayName("Outage Matrix: Invalid API key returning HTTP 401 Unauthorized falls back safely")
    void testInvalidApiKey_http401_returnsFallback() throws IOException {
        AiModelConfig config = createConfig("invalid-key-xyz");
        when(httpClient.newCall(any())).thenReturn(call);
        when(call.execute()).thenReturn(mockHttpResponse(401, "Unauthorized", "{\"error\":{\"message\":\"Invalid API Key\"}}"));

        AiRerankServiceImpl service = new AiRerankServiceImpl(config, promptTemplateMapper, objectMapper, httpClient, dishMapper);
        List<Dish> candidates = List.of(createValidDish(3L, "麻婆豆腐", 300, 0.85));

        RerankResultDTO result = service.rerank(new UserProfileDTO(), candidates);

        assertThat(result).isNotNull();
        assertThat(result.getSummary()).isEqualTo("为您优选了以下菜品");
        assertThat(result.getRecommendations()).hasSize(1);
        assertThat(result.getRecommendations().get(0).getName()).isEqualTo("麻婆豆腐");
    }

    @Test
    @DisplayName("Outage Matrix: HTTP 429 Too Many Requests (Rate Limit) falls back safely")
    void testHttp429_rateLimit_returnsFallback() throws IOException {
        AiModelConfig config = createConfig("valid-key");
        when(httpClient.newCall(any())).thenReturn(call);
        when(call.execute()).thenReturn(mockHttpResponse(429, "Too Many Requests", "{\"error\":{\"message\":\"Rate limit exceeded\"}}"));

        AiRerankServiceImpl service = new AiRerankServiceImpl(config, promptTemplateMapper, objectMapper, httpClient, dishMapper);
        List<Dish> candidates = List.of(createValidDish(4L, "回锅肉", 220, 0.65));

        RerankResultDTO result = service.rerank(new UserProfileDTO(), candidates);

        assertThat(result).isNotNull();
        assertThat(result.getRecommendations()).hasSize(1);
        assertThat(result.getRecommendations().get(0).getDishId()).isEqualTo(4L);
    }

    @Test
    @DisplayName("Outage Matrix: HTTP 500 Internal Server Error falls back safely")
    void testHttp500_serverError_returnsFallback() throws IOException {
        AiModelConfig config = createConfig("valid-key");
        when(httpClient.newCall(any())).thenReturn(call);
        when(call.execute()).thenReturn(mockHttpResponse(500, "Internal Server Error", "{\"error\":{\"message\":\"DeepSeek cluster error\"}}"));

        AiRerankServiceImpl service = new AiRerankServiceImpl(config, promptTemplateMapper, objectMapper, httpClient, dishMapper);
        List<Dish> candidates = List.of(createValidDish(5L, "鱼香肉丝", 190, 0.68));

        RerankResultDTO result = service.rerank(new UserProfileDTO(), candidates);

        assertThat(result).isNotNull();
        assertThat(result.getRecommendations()).hasSize(1);
    }

    @Test
    @DisplayName("Outage Matrix: HTTP 502 Bad Gateway falls back safely")
    void testHttp502_badGateway_returnsFallback() throws IOException {
        AiModelConfig config = createConfig("valid-key");
        when(httpClient.newCall(any())).thenReturn(call);
        when(call.execute()).thenReturn(mockHttpResponse(502, "Bad Gateway", "<html><body>502 Bad Gateway</body></html>"));

        AiRerankServiceImpl service = new AiRerankServiceImpl(config, promptTemplateMapper, objectMapper, httpClient, dishMapper);
        List<Dish> candidates = List.of(createValidDish(6L, "宫保鸡丁", 250, 0.70));

        RerankResultDTO result = service.rerank(new UserProfileDTO(), candidates);

        assertThat(result).isNotNull();
        assertThat(result.getRecommendations()).hasSize(1);
        assertThat(result.getRecommendations().get(0).getName()).isEqualTo("宫保鸡丁");
    }

    @Test
    @DisplayName("Outage Matrix: HTTP 503 Service Unavailable falls back safely")
    void testHttp503_serviceUnavailable_returnsFallback() throws IOException {
        AiModelConfig config = createConfig("valid-key");
        when(httpClient.newCall(any())).thenReturn(call);
        when(call.execute()).thenReturn(mockHttpResponse(503, "Service Unavailable", "Service Temporarily Unavailable"));

        AiRerankServiceImpl service = new AiRerankServiceImpl(config, promptTemplateMapper, objectMapper, httpClient, dishMapper);
        List<Dish> candidates = List.of(createValidDish(7L, "东坡肉", 170, 0.62));

        RerankResultDTO result = service.rerank(new UserProfileDTO(), candidates);

        assertThat(result).isNotNull();
        assertThat(result.getRecommendations()).hasSize(1);
    }

    @Test
    @DisplayName("Outage Matrix: HTTP 504 Gateway Timeout falls back safely")
    void testHttp504_gatewayTimeout_returnsFallback() throws IOException {
        AiModelConfig config = createConfig("valid-key");
        when(httpClient.newCall(any())).thenReturn(call);
        when(call.execute()).thenReturn(mockHttpResponse(504, "Gateway Timeout", "Gateway Timeout"));

        AiRerankServiceImpl service = new AiRerankServiceImpl(config, promptTemplateMapper, objectMapper, httpClient, dishMapper);
        List<Dish> candidates = List.of(createValidDish(8L, "糖醋里脊", 210, 0.66));

        RerankResultDTO result = service.rerank(new UserProfileDTO(), candidates);

        assertThat(result).isNotNull();
        assertThat(result.getRecommendations()).hasSize(1);
    }

    @Test
    @DisplayName("Outage Matrix: SocketTimeoutException during model call falls back safely")
    void testSocketTimeout_returnsFallback() throws IOException {
        AiModelConfig config = createConfig("valid-key");
        when(httpClient.newCall(any())).thenReturn(call);
        when(call.execute()).thenThrow(new SocketTimeoutException("Read timed out after 30000ms"));

        AiRerankServiceImpl service = new AiRerankServiceImpl(config, promptTemplateMapper, objectMapper, httpClient, dishMapper);
        List<Dish> candidates = List.of(createValidDish(9L, "辣子鸡", 240, 0.72));

        RerankResultDTO result = service.rerank(new UserProfileDTO(), candidates);

        assertThat(result).isNotNull();
        assertThat(result.getRecommendations()).hasSize(1);
    }

    @Test
    @DisplayName("Outage Matrix: ConnectException (Connection Refused) falls back safely")
    void testConnectionRefused_returnsFallback() throws IOException {
        AiModelConfig config = createConfig("valid-key");
        when(httpClient.newCall(any())).thenReturn(call);
        when(call.execute()).thenThrow(new ConnectException("Failed to connect to api.deepseek.com:443"));

        AiRerankServiceImpl service = new AiRerankServiceImpl(config, promptTemplateMapper, objectMapper, httpClient, dishMapper);
        List<Dish> candidates = List.of(createValidDish(10L, "口水鸡", 230, 0.69));

        RerankResultDTO result = service.rerank(new UserProfileDTO(), candidates);

        assertThat(result).isNotNull();
        assertThat(result.getRecommendations()).hasSize(1);
    }

    @Test
    @DisplayName("Outage Matrix: Malformed JSON response body falls back safely")
    void testMalformedJson_returnsFallback() throws IOException {
        AiModelConfig config = createConfig("valid-key");
        when(httpClient.newCall(any())).thenReturn(call);
        when(call.execute()).thenReturn(mockHttpResponse(200, "OK", "{ invalid json corrupt body..."));

        AiRerankServiceImpl service = new AiRerankServiceImpl(config, promptTemplateMapper, objectMapper, httpClient, dishMapper);
        List<Dish> candidates = List.of(createValidDish(11L, "蒜蓉西兰花", 280, 0.82));

        RerankResultDTO result = service.rerank(new UserProfileDTO(), candidates);

        assertThat(result).isNotNull();
        assertThat(result.getRecommendations()).hasSize(1);
    }

    @Test
    @DisplayName("Outage Matrix: Completely empty response body falls back safely")
    void testEmptyResponseBody_returnsFallback() throws IOException {
        AiModelConfig config = createConfig("valid-key");
        when(httpClient.newCall(any())).thenReturn(call);
        when(call.execute()).thenReturn(mockHttpResponse(200, "OK", ""));

        AiRerankServiceImpl service = new AiRerankServiceImpl(config, promptTemplateMapper, objectMapper, httpClient, dishMapper);
        List<Dish> candidates = List.of(createValidDish(12L, "手撕包菜", 290, 0.84));

        RerankResultDTO result = service.rerank(new UserProfileDTO(), candidates);

        assertThat(result).isNotNull();
        assertThat(result.getRecommendations()).hasSize(1);
    }

    @Test
    @DisplayName("Outage Matrix: HTTP 200 with missing choices array falls back safely")
    void testMissingChoices_returnsFallback() throws IOException {
        AiModelConfig config = createConfig("valid-key");
        when(httpClient.newCall(any())).thenReturn(call);
        when(call.execute()).thenReturn(mockHttpResponse(200, "OK", "{\"id\":\"chat-123\",\"usage\":{}}"));

        AiRerankServiceImpl service = new AiRerankServiceImpl(config, promptTemplateMapper, objectMapper, httpClient, dishMapper);
        List<Dish> candidates = List.of(createValidDish(13L, "酸菜鱼", 260, 0.73));

        RerankResultDTO result = service.rerank(new UserProfileDTO(), candidates);

        assertThat(result).isNotNull();
        assertThat(result.getRecommendations()).hasSize(1);
    }

    @Test
    @DisplayName("Outage Matrix: HTTP 200 with empty choices array falls back safely")
    void testEmptyChoices_returnsFallback() throws IOException {
        AiModelConfig config = createConfig("valid-key");
        when(httpClient.newCall(any())).thenReturn(call);
        when(call.execute()).thenReturn(mockHttpResponse(200, "OK", "{\"choices\":[]}"));

        AiRerankServiceImpl service = new AiRerankServiceImpl(config, promptTemplateMapper, objectMapper, httpClient, dishMapper);
        List<Dish> candidates = List.of(createValidDish(14L, "毛血旺", 195, 0.67));

        RerankResultDTO result = service.rerank(new UserProfileDTO(), candidates);

        assertThat(result).isNotNull();
        assertThat(result.getRecommendations()).hasSize(1);
    }

    @Test
    @DisplayName("Outage Matrix: Model hallucinates all dish IDs -> D ⊆ S assertion rejects all -> rule fallback")
    void testHallucinatedDishIds_rejectedByAssertion_returnsFallback() throws IOException {
        AiModelConfig config = createConfig("valid-key");
        when(httpClient.newCall(any())).thenReturn(call);
        String hallucinatedContent = "{\\\"summary\\\":\\\"hallucinated\\\",\\\"recommendations\\\":[{\\\"dishId\\\":99999,\\\"name\\\":\\\"幻觉菜品\\\",\\\"rank\\\":1,\\\"score\\\":99}]}";
        String responseJson = "{\"choices\":[{\"message\":{\"content\":\"" + hallucinatedContent + "\"}}]}";
        when(call.execute()).thenReturn(mockHttpResponse(200, "OK", responseJson));

        AiRerankServiceImpl service = new AiRerankServiceImpl(config, promptTemplateMapper, objectMapper, httpClient, dishMapper);
        List<Dish> candidates = List.of(createValidDish(15L, "真实菜品", 200, 0.70));

        RerankResultDTO result = service.rerank(new UserProfileDTO(), candidates);

        assertThat(result).isNotNull();
        assertThat(result.getRecommendations()).hasSize(1);
        assertThat(result.getRecommendations().get(0).getDishId()).isEqualTo(15L);
        assertThat(result.getRecommendations().get(0).getName()).isEqualTo("真实菜品");
    }

    @Test
    @DisplayName("Outage Matrix: Candidate dishes contain sold-out/offline dishes -> fallback filters them")
    void testFallbackFiltersUnavailableDishes() {
        AiRerankServiceImpl service = new AiRerankServiceImpl(null, null, objectMapper, null, dishMapper);

        Dish dAvailable = createDish(1L, "可售菜品", 100, 0.60, BigDecimal.valueOf(30), 50, 1);
        Dish dSoldOut = createDish(2L, "已售罄", 200, 0.70, BigDecimal.valueOf(40), 0, 1);
        Dish dDisabled = createDish(3L, "已下架", 300, 0.80, BigDecimal.valueOf(50), 50, 0);

        List<Dish> candidates = List.of(dAvailable, dSoldOut, dDisabled);
        RerankResultDTO result = service.buildRuleBasedFallback(candidates, new UserProfileDTO());

        assertThat(result).isNotNull();
        assertThat(result.getRecommendations()).hasSize(1);
        assertThat(result.getRecommendations().get(0).getDishId()).isEqualTo(1L);
    }

    @Test
    @DisplayName("Outage Matrix: People count scaling for fallback dish count")
    void testPeopleCountScalingInFallback() {
        AiRerankServiceImpl service = new AiRerankServiceImpl(null, null, objectMapper, null, dishMapper);

        List<Dish> candidates = new ArrayList<>();
        for (int i = 1; i <= 10; i++) {
            candidates.add(createValidDish((long) i, "菜品" + i, 100 + i * 10, 0.60));
        }

        // 1 person -> 2 dishes
        UserProfileDTO p1 = new UserProfileDTO();
        p1.setPeopleCount(1);
        assertThat(service.buildRuleBasedFallback(candidates, p1).getRecommendations()).hasSize(2);

        // 2 people -> 3 dishes
        UserProfileDTO p2 = new UserProfileDTO();
        p2.setPeopleCount(2);
        assertThat(service.buildRuleBasedFallback(candidates, p2).getRecommendations()).hasSize(3);

        // 4 people -> 4 dishes
        UserProfileDTO p4 = new UserProfileDTO();
        p4.setPeopleCount(4);
        assertThat(service.buildRuleBasedFallback(candidates, p4).getRecommendations()).hasSize(4);

        // 6 people -> up to 6 dishes
        UserProfileDTO p6 = new UserProfileDTO();
        p6.setPeopleCount(6);
        assertThat(service.buildRuleBasedFallback(candidates, p6).getRecommendations()).hasSize(6);
    }

    // =========================================================================
    // 2. Downstream Pipeline Resilience
    // =========================================================================

    @Test
    @DisplayName("Downstream: RecommendationRankingServiceImpl catches undeclared RuntimeException from rerank")
    void testRankingService_handlesUnexpectedException_returnsFallback() {
        AiRerankServiceImpl mockRerank = mock(AiRerankServiceImpl.class);
        RecommendationRankingServiceImpl rankingService = new RecommendationRankingServiceImpl(mockRerank);

        UserProfileDTO profile = new UserProfileDTO();
        List<Dish> candidates = List.of(createValidDish(101L, "招牌烤鸭", 500, 0.80));

        when(mockRerank.rerank(profile, candidates)).thenThrow(new NullPointerException("Unexpected NPE in model layer"));
        RerankResultDTO fallbackDto = new RerankResultDTO();
        fallbackDto.setSummary("为您优选了以下菜品");
        fallbackDto.setOpeningScript("开场白");
        RecommendDishDTO dish = new RecommendDishDTO();
        dish.setDishId(101L);
        dish.setName("招牌烤鸭");
        fallbackDto.setRecommendations(List.of(dish));
        when(mockRerank.buildRuleBasedFallback(candidates, profile)).thenReturn(fallbackDto);

        RerankResultDTO result = rankingService.rank(profile, candidates);

        assertThat(result).isNotNull();
        assertThat(result.getRecommendations()).hasSize(1);
        assertThat(result.getRecommendations().get(0).getDishId()).isEqualTo(101L);
    }

    @Test
    @DisplayName("Downstream: RecommendServiceImpl.saveRecommendationRecord guarantees non-null recordId and non-empty recommendedDishIds")
    void testRecommendService_saveRecommendationRecord_guaranteesRecordIdAndDishIds() {
        RecommendationRecordMapper recordMapper = mock(RecommendationRecordMapper.class);
        when(recordMapper.insert(any(RecommendationRecord.class))).thenAnswer(invocation -> {
            RecommendationRecord r = invocation.getArgument(0);
            r.setId(8888L);
            return 1;
        });

        UserProfileService userProfileService = mock(UserProfileService.class);
        DishMatchingService dishMatchingService = mock(DishMatchingService.class);
        RecommendationRankingService rankingService = mock(RecommendationRankingService.class);

        RecommendServiceImpl serviceWithMocks = new RecommendServiceImpl(
                null, null, null, null, null, null,
                recordMapper, null, null, null,
                userProfileService, dishMatchingService, rankingService,
                null, null
        );

        when(userProfileService.buildProfile(any(), isNull())).thenReturn(new UserProfileDTO());
        when(userProfileService.buildQueryText(any())).thenReturn("query");
        when(dishMatchingService.matchDishes(anyString(), any(), anyInt())).thenReturn(List.of());

        RerankResultDTO fallbackResult = new RerankResultDTO();
        fallbackResult.setSummary("为您优选了以下菜品");
        fallbackResult.setOpeningScript("开场话术");
        RecommendDishDTO d1 = new RecommendDishDTO();
        d1.setDishId(55L);
        d1.setName("宫保鸡丁");
        RecommendDishDTO d2 = new RecommendDishDTO();
        d2.setDishId(66L);
        d2.setName("麻婆豆腐");
        fallbackResult.setRecommendations(List.of(d1, d2));
        fallbackResult.setDishScripts(List.of(new DishScriptDTO(), new DishScriptDTO()));

        when(rankingService.rank(any(), any())).thenReturn(fallbackResult);

        RecommendRequestDTO req = new RecommendRequestDTO();
        req.setTagInputJson("{}");
        RecommendWithScriptDTO result = serviceWithMocks.recommendByTags(req, null, 1L);

        assertThat(result).isNotNull();
        assertThat(result.getRecordId()).isEqualTo(8888L);
        assertThat(result.getRecommendations()).hasSize(2);

        // Verify recordMapper insert received correctly formatted recommendedDishIds
        verify(recordMapper).insert(argThat(record ->
                "55,66".equals(record.getRecommendedDishIds()) &&
                record.getResultJson().contains("宫保鸡丁") &&
                record.getResultJson().contains("麻婆豆腐")
        ));
    }

    // =========================================================================
    // 3. Customer Ordering Flow During Simulated Outage
    // =========================================================================

    @Test
    @DisplayName("Ordering Flow: Customer Dining to Order Submit succeeds seamlessly during DeepSeek outage")
    void testCustomerOrderingFlowDuringDeepSeekOutage() {
        StoreTableMapper storeTableMapper = mock(StoreTableMapper.class);
        DiningSessionMapper diningSessionMapper = mock(DiningSessionMapper.class);
        DiningSessionMemberMapper diningSessionMemberMapper = mock(DiningSessionMemberMapper.class);
        CustomerGlobalProfileMapper profileMapper = mock(CustomerGlobalProfileMapper.class);
        RecommendService mockRecommendService = mock(RecommendService.class);
        WaiterNotificationService waiterNotificationService = mock(WaiterNotificationService.class);
        RecommendationRecordMapper recordMapper = mock(RecommendationRecordMapper.class);
        RecommendationFeedbackMapper feedbackMapper = mock(RecommendationFeedbackMapper.class);
        DishService dishService = mock(DishService.class);
        PrivacyCryptoService privacyCryptoService = mock(PrivacyCryptoService.class);
        CustomerRateLimitService rateLimitService = mock(CustomerRateLimitService.class);
        CustomerSessionLockService sessionLockService = mock(CustomerSessionLockService.class);
        TransactionTemplate transactionTemplate = mock(TransactionTemplate.class);

        when(rateLimitService.tryConsume(any())).thenReturn(true);
        when(sessionLockService.executeWithSessionLock(any(), any()))
                .thenAnswer(inv -> ((Supplier<?>) inv.getArgument(1)).get());
        when(transactionTemplate.execute(any()))
                .thenAnswer(inv -> ((TransactionCallback<?>) inv.getArgument(0)).doInTransaction(null));

        CustomerDiningServiceImpl diningService = new CustomerDiningServiceImpl(
                storeTableMapper, diningSessionMapper, diningSessionMemberMapper,
                profileMapper, null, mockRecommendService, waiterNotificationService,
                recordMapper, feedbackMapper, dishService, privacyCryptoService,
                rateLimitService, sessionLockService, transactionTemplate
        );

        // Step 1: Active session exists
        String sessionId = "sess_stress_test_1";
        DiningSession session = new DiningSession();
        session.setId(sessionId);
        session.setStoreId(10L);
        session.setTableId(20L);
        session.setPartySize(2);
        session.setStatus("ACTIVE");

        session.setAccumulatedTagsJson("{}");
        when(diningSessionMapper.selectById(sessionId)).thenReturn(session);

        StoreTable table = new StoreTable();
        table.setId(20L);
        table.setStoreId(10L);
        table.setTableNumber("T01");
        when(storeTableMapper.selectById(20L)).thenReturn(table);

        // Step 2: Customer triggers recommendation during DeepSeek outage
        // Fallback returns dishes [501, 502]
        Long fallbackRecordId = 777L;
        RecommendWithScriptDTO fallbackRecommend = new RecommendWithScriptDTO();
        fallbackRecommend.setRecordId(fallbackRecordId);
        fallbackRecommend.setSummary("为您优选了以下菜品");
        RecommendDishDTO recDish1 = new RecommendDishDTO();
        recDish1.setDishId(501L);
        recDish1.setName("招牌烤鸭");
        recDish1.setPrice(BigDecimal.valueOf(88));
        fallbackRecommend.setRecommendations(List.of(recDish1));

        when(mockRecommendService.recommendByTags(any(), isNull(), isNull())).thenReturn(fallbackRecommend);

        CustomerRecommendTriggerRequest triggerReq = new CustomerRecommendTriggerRequest();
        triggerReq.setSessionId(sessionId);
        triggerReq.setOpenid("openid_test");

        RecommendWithScriptDTO triggerResult = diningService.triggerRecommendation(triggerReq);

        assertThat(triggerResult).isNotNull();
        assertThat(triggerResult.getRecordId()).isEqualTo(fallbackRecordId);
        assertThat(session.getRecommendationRecordId()).isEqualTo(fallbackRecordId);
        assertThat(session.getIsRecommendationReady()).isEqualTo(1);

        // Step 3: Customer submits order with dish 501
        // Mock DB records for submitOrder verification
        DiningSessionMember member = new DiningSessionMember();
        member.setSessionId(sessionId);
        member.setOpenid("openid_test");
        when(diningSessionMemberMapper.selectCount(any())).thenReturn(1L);

        RecommendationRecord persistedRecord = new RecommendationRecord();
        persistedRecord.setId(fallbackRecordId);
        persistedRecord.setRecommendedDishIds("501,502");
        when(recordMapper.selectById(fallbackRecordId)).thenReturn(persistedRecord);

        Dish dish501 = new Dish();
        dish501.setId(501L);
        dish501.setName("招牌烤鸭");
        dish501.setPrice(BigDecimal.valueOf(88));
        dish501.setStock(20);
        dish501.setStatus(1);
        when(dishService.getById(501L)).thenReturn(dish501);

        CustomerOrderSubmitRequest submitReq = new CustomerOrderSubmitRequest();
        submitReq.setSessionId(sessionId);
        submitReq.setOpenid("openid_test");
        CustomerOrderSubmitRequest.Item orderItem = new CustomerOrderSubmitRequest.Item();
        orderItem.setDishId(501L);
        orderItem.setQuantity(2);
        submitReq.setItems(List.of(orderItem));

        CustomerOrderSubmitResponse orderResponse = diningService.submitOrder(submitReq);

        assertThat(orderResponse).isNotNull();
        assertThat(orderResponse.getRecordId()).isEqualTo(fallbackRecordId);
        assertThat(orderResponse.getItemCount()).isEqualTo(1);
        assertThat(orderResponse.getTotalQuantity()).isEqualTo(2);
        assertThat(orderResponse.getTotalAmount()).isEqualByComparingTo(BigDecimal.valueOf(176));
        verify(waiterNotificationService).publishCustomerOrder(eq(session), eq(table), eq(fallbackRecordId), anyList());
    }
}
