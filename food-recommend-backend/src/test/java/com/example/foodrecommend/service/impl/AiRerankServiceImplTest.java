package com.example.foodrecommend.service.impl;

import com.example.foodrecommend.config.AiModelConfig;
import com.example.foodrecommend.dto.DishScriptDTO;
import com.example.foodrecommend.dto.RecommendDishDTO;
import com.example.foodrecommend.dto.RerankResultDTO;
import com.example.foodrecommend.dto.UserProfileDTO;
import com.example.foodrecommend.entity.Dish;
import com.example.foodrecommend.mapper.DishMapper;
import com.example.foodrecommend.mapper.PromptTemplateMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import okhttp3.*;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * 回归测试：repairTruncatedJson。
 *
 * 修复前的实现按 "删到最后一个逗号再重扫" 循环收缩：因为最外层 '{' 永远补不上，
 * braceDepth 恒 >= 1，循环会一路删到没有逗号为止，把已经完整生成的 recommendations
 * 全部丢掉；更糟的是随后 readValue("") 在 catch 块内再次抛异常，直接 500。
 *
 * 这里覆盖探针验证过的全部场景：正常截断、括号闭合顺序、字面反斜杠、转义引号、
 * 字符串内截断、多余闭合括号、以及本来就完整的输入。
 *
 * repairTruncatedJson 是纯函数、不读任何字段，因此直接以 null 依赖构造实例并反射调用——
 * 这是被测行为的最小切口，既不为可测性放宽生产代码可见性，也不引入无关的 mock。
 */
class AiRerankServiceImplTest {

    private final AiRerankServiceImpl service = new AiRerankServiceImpl(null, null, null, null);
    private final ObjectMapper mapper = new ObjectMapper();

    private String repair(String json) throws Exception {
        Method m = AiRerankServiceImpl.class.getDeclaredMethod("repairTruncatedJson", String.class);
        m.setAccessible(true);
        return (String) m.invoke(service, json);
    }

    /** 修复的核心：截断响应里已经完整生成的那几道菜必须保住。 */
    @Test
    void truncatedMidObject_keepsCompletedRecommendations() throws Exception {
        String truncated = "{\"summary\":\"balanced\",\"openingScript\":\"welcome\","
                + "\"recommendations\":[{\"dishId\":1,\"name\":\"A\",\"rank\":1,\"score\":95,\"reason\":\"good\"},"
                + "{\"dishId\":2,\"name\":\"B\",\"rank\":2,\"reas";

        JsonNode node = mapper.readTree(repair(truncated));

        assertThat(node.path("summary").asText()).isEqualTo("balanced");
        assertThat(node.path("recommendations").isArray()).isTrue();
        // 第一道菜已完整生成，必须被保留（修复前这里是 0 条）
        assertThat(node.path("recommendations")).hasSize(1);
        assertThat(node.path("recommendations").get(0).path("dishId").asInt()).isEqualTo(1);
    }

    /** 补全顺序必须是 LIFO：先 ']' 后 '}'，而不是 }}] 这种非法序列。 */
    @Test
    void truncatedInsideArray_closesBracketsInNestingOrder() throws Exception {
        assertThat(mapper.readTree(repair("{\"recommendations\":[{\"dishId\":1"))).isNotNull();
    }

    /** 字面反斜杠不能让 inString 状态错位。 */
    @Test
    void literalBackslashInString_doesNotDesyncStringState() throws Exception {
        String truncated = "{\"recommendations\":[{\"dishId\":1,\"reason\":\"path C:\\\\\",\"score\":90},"
                + "{\"dishId\":2";
        assertThat(mapper.readTree(repair(truncated)).path("recommendations")).hasSize(1);
    }

    /** 转义引号同理。 */
    @Test
    void escapedQuoteInString_doesNotDesyncStringState() throws Exception {
        String truncated = "{\"summary\":\"esc\",\"recommendations\":[{\"dishId\":1,\"reason\":\"say \\\"hi\\\"\"},"
                + "{\"dishId\":2";
        assertThat(mapper.readTree(repair(truncated)).path("recommendations")).hasSize(1);
    }

    /** 截断落在字符串字面量中间：没有完整容器可挽救，退化为可解析 JSON 而不是抛异常。 */
    @Test
    void truncatedInsideStringLiteral_yieldsParseableJson() throws Exception {
        String truncated = "{\"summary\":\"a,b,c plus trailing words\",\"recommendations\":[{\"dishId\":1,\"reason\":\"x";
        assertThat(mapper.readTree(repair(truncated))).isNotNull();
    }

    /** 多余的闭合括号被忽略，不产生负深度和尾部垃圾。 */
    @Test
    void strayClosingBrackets_areIgnored() throws Exception {
        assertThat(mapper.readTree(repair("{\"a\":1}}}[{\"b\":2"))).isNotNull();
    }

    /** 本来就平衡的输入必须原样返回。 */
    @Test
    void alreadyBalancedJson_returnedUnchanged() throws Exception {
        String balanced = "{\"summary\":\"ok\",\"recommendations\":[{\"dishId\":1,\"name\":\"A\"},{\"dishId\":2,\"name\":\"B\"}]}";
        assertThat(repair(balanced)).isEqualTo(balanced);
        assertThat(mapper.readTree(repair(balanced)).path("recommendations")).hasSize(2);
    }

    @Test
    void nullOrEmptyInput_yieldsEmptyObject() throws Exception {
        assertThat(repair(null)).isEqualTo("{}");
        assertThat(repair("")).isEqualTo("{}");
    }

    // =========================================================================
    // R1: 推荐高可用兜底与环境配置测试
    // =========================================================================

    private Dish createDish(Long id, String name, int sales, double margin, BigDecimal price) {
        Dish dish = new Dish();
        dish.setId(id);
        dish.setName(name);
        dish.setSales(sales);
        dish.setGrossMargin(BigDecimal.valueOf(margin));
        dish.setPrice(price);
        dish.setStatus(1);
        dish.setStock(100);
        dish.setCalories(500);
        dish.setProtein(BigDecimal.valueOf(25.0));
        dish.setImageUrl("http://img/" + id + ".jpg");
        return dish;
    }

    private AiModelConfig createAiModelConfig(String apiKey) {
        AiModelConfig config = new AiModelConfig();
        AiModelConfig.ModelProperties rerank = new AiModelConfig.ModelProperties();
        rerank.setApiKey(apiKey);
        rerank.setBaseUrl("https://api.deepseek.com");
        rerank.setModel("deepseek-chat");
        rerank.setMaxTokens(1000);
        config.setRerank(rerank);
        return config;
    }

    @Test
    void rerank_whenHttp401_returnsRuleBasedFallback() throws IOException {
        AiModelConfig config = createAiModelConfig("invalid-key-401");
        PromptTemplateMapper templateMapper = mock(PromptTemplateMapper.class);
        OkHttpClient httpClient = mock(OkHttpClient.class);
        Call call = mock(Call.class);
        when(httpClient.newCall(any(Request.class))).thenReturn(call);

        Request req = new Request.Builder().url("https://api.deepseek.com/chat/completions").build();
        Response resp401 = new Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(401)
                .message("Unauthorized")
                .body(ResponseBody.create("{\"error\":{\"message\":\"Invalid API Key\"}}", MediaType.parse("application/json")))
                .build();
        when(call.execute()).thenReturn(resp401);

        AiRerankServiceImpl rerankService = new AiRerankServiceImpl(config, templateMapper, mapper, httpClient);

        List<Dish> candidates = List.of(
                createDish(1L, "招牌烤鸭", 200, 0.70, BigDecimal.valueOf(88)),
                createDish(2L, "清蒸鲈鱼", 150, 0.65, BigDecimal.valueOf(68))
        );
        UserProfileDTO profile = new UserProfileDTO();
        profile.setPeopleCount(2);

        RerankResultDTO result = rerankService.rerank(profile, candidates);

        assertThat(result).isNotNull();
        assertThat(result.getSummary()).isEqualTo("为您优选了以下菜品");
        assertThat(result.getOpeningScript()).isEqualTo("您好，为您优选了以下招牌菜品，请您过目。");
        assertThat(result.getRecommendations()).hasSize(2);
        assertThat(result.getRecommendations().get(0).getDishId()).isEqualTo(1L);
        assertThat(result.getRecommendations().get(0).getName()).isEqualTo("招牌烤鸭");
        assertThat(result.getRecommendations().get(0).getRank()).isEqualTo(1);
        assertThat(result.getRecommendations().get(0).getScore()).isEqualTo(95);
        assertThat(result.getRecommendations().get(0).getReason()).isEqualTo("本店热销招牌，精选口碑推荐");
        assertThat(result.getDishScripts()).hasSize(2);
        assertThat(result.getDishScripts().get(0).getScript()).contains("招牌烤鸭");
    }

    @Test
    void rerank_whenTimeoutException_returnsRuleBasedFallback() throws IOException {
        AiModelConfig config = createAiModelConfig("valid-key");
        PromptTemplateMapper templateMapper = mock(PromptTemplateMapper.class);
        OkHttpClient httpClient = mock(OkHttpClient.class);
        Call call = mock(Call.class);
        when(httpClient.newCall(any(Request.class))).thenReturn(call);
        when(call.execute()).thenThrow(new SocketTimeoutException("Read timed out after 30000ms"));

        AiRerankServiceImpl rerankService = new AiRerankServiceImpl(config, templateMapper, mapper, httpClient);

        List<Dish> candidates = List.of(
                createDish(1L, "水煮牛肉", 180, 0.65, BigDecimal.valueOf(58))
        );
        UserProfileDTO profile = new UserProfileDTO();
        profile.setPeopleCount(1);

        RerankResultDTO result = rerankService.rerank(profile, candidates);

        assertThat(result).isNotNull();
        assertThat(result.getSummary()).isEqualTo("为您优选了以下菜品");
        assertThat(result.getRecommendations()).hasSize(1);
        assertThat(result.getRecommendations().get(0).getDishId()).isEqualTo(1L);
    }

    @Test
    void rerank_whenHttp429_returnsRuleBasedFallback() throws IOException {
        AiModelConfig config = createAiModelConfig("rate-limited-key");
        PromptTemplateMapper templateMapper = mock(PromptTemplateMapper.class);
        OkHttpClient httpClient = mock(OkHttpClient.class);
        Call call = mock(Call.class);
        when(httpClient.newCall(any(Request.class))).thenReturn(call);

        Request req = new Request.Builder().url("https://api.deepseek.com/chat/completions").build();
        Response resp429 = new Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(429)
                .message("Too Many Requests")
                .body(ResponseBody.create("{\"error\":{\"message\":\"Rate limit exceeded\"}}", MediaType.parse("application/json")))
                .build();
        when(call.execute()).thenReturn(resp429);

        AiRerankServiceImpl rerankService = new AiRerankServiceImpl(config, templateMapper, mapper, httpClient);

        List<Dish> candidates = List.of(
                createDish(3L, "麻婆豆腐", 300, 0.80, BigDecimal.valueOf(28))
        );
        UserProfileDTO profile = new UserProfileDTO();

        RerankResultDTO result = rerankService.rerank(profile, candidates);

        assertThat(result).isNotNull();
        assertThat(result.getSummary()).isEqualTo("为您优选了以下菜品");
        assertThat(result.getRecommendations()).hasSize(1);
        assertThat(result.getRecommendations().get(0).getDishId()).isEqualTo(3L);
    }

    @Test
    void rerank_whenHttp500_returnsRuleBasedFallback() throws IOException {
        AiModelConfig config = createAiModelConfig("key");
        PromptTemplateMapper templateMapper = mock(PromptTemplateMapper.class);
        OkHttpClient httpClient = mock(OkHttpClient.class);
        Call call = mock(Call.class);
        when(httpClient.newCall(any(Request.class))).thenReturn(call);

        Request req = new Request.Builder().url("https://api.deepseek.com/chat/completions").build();
        Response resp500 = new Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(500)
                .message("Internal Server Error")
                .body(ResponseBody.create("{\"error\":{\"message\":\"Server error\"}}", MediaType.parse("application/json")))
                .build();
        when(call.execute()).thenReturn(resp500);

        AiRerankServiceImpl rerankService = new AiRerankServiceImpl(config, templateMapper, mapper, httpClient);

        List<Dish> candidates = List.of(
                createDish(5L, "宫保鸡丁", 250, 0.68, BigDecimal.valueOf(38))
        );

        RerankResultDTO result = rerankService.rerank(new UserProfileDTO(), candidates);

        assertThat(result).isNotNull();
        assertThat(result.getSummary()).isEqualTo("为您优选了以下菜品");
        assertThat(result.getRecommendations()).hasSize(1);
        assertThat(result.getRecommendations().get(0).getDishId()).isEqualTo(5L);
    }

    @Test
    void rerank_whenBlankApiKey_returnsRuleBasedFallbackWithoutHttpCall() {
        AiModelConfig config = createAiModelConfig("   ");
        PromptTemplateMapper templateMapper = mock(PromptTemplateMapper.class);
        OkHttpClient httpClient = mock(OkHttpClient.class);

        AiRerankServiceImpl rerankService = new AiRerankServiceImpl(config, templateMapper, mapper, httpClient);

        List<Dish> candidates = List.of(
                createDish(10L, "红烧肉", 120, 0.60, BigDecimal.valueOf(58))
        );

        RerankResultDTO result = rerankService.rerank(new UserProfileDTO(), candidates);

        assertThat(result).isNotNull();
        assertThat(result.getSummary()).isEqualTo("为您优选了以下菜品");
        assertThat(result.getRecommendations()).hasSize(1);
        assertThat(result.getRecommendations().get(0).getDishId()).isEqualTo(10L);
        verify(httpClient, never()).newCall(any());
    }

    @Test
    void rerank_whenNullApiKey_returnsRuleBasedFallback() {
        AiModelConfig config = createAiModelConfig(null);
        OkHttpClient httpClient = mock(OkHttpClient.class);

        AiRerankServiceImpl rerankService = new AiRerankServiceImpl(config, null, mapper, httpClient);

        List<Dish> candidates = List.of(
                createDish(12L, "回锅肉", 160, 0.65, BigDecimal.valueOf(42))
        );

        RerankResultDTO result = rerankService.rerank(new UserProfileDTO(), candidates);

        assertThat(result).isNotNull();
        assertThat(result.getSummary()).isEqualTo("为您优选了以下菜品");
        assertThat(result.getRecommendations()).hasSize(1);
        verify(httpClient, never()).newCall(any());
    }

    @Test
    void buildRuleBasedFallback_sortsCandidateDishesBySalesThenGrossMargin() {
        AiRerankServiceImpl rerankService = new AiRerankServiceImpl(null, null, mapper, null);

        Dish d1 = createDish(1L, "销量中-毛利低", 100, 0.50, BigDecimal.valueOf(30));
        Dish d2 = createDish(2L, "销量高-毛利中", 200, 0.60, BigDecimal.valueOf(40));
        Dish d3 = createDish(3L, "销量高-毛利高", 200, 0.75, BigDecimal.valueOf(50));
        Dish d4 = createDish(4L, "销量低-毛利极高", 50, 0.90, BigDecimal.valueOf(60));

        List<Dish> candidates = List.of(d1, d2, d3, d4);
        UserProfileDTO profile = new UserProfileDTO();
        profile.setPeopleCount(4);

        RerankResultDTO result = rerankService.buildRuleBasedFallback(candidates, profile);

        assertThat(result).isNotNull();
        assertThat(result.getRecommendations()).hasSize(4);
        // d3 (200 sales, 0.75 margin) beats d2 (200 sales, 0.60 margin)
        assertThat(result.getRecommendations().get(0).getDishId()).isEqualTo(3L);
        assertThat(result.getRecommendations().get(0).getRank()).isEqualTo(1);
        assertThat(result.getRecommendations().get(0).getScore()).isEqualTo(95);

        // d2 is 2nd
        assertThat(result.getRecommendations().get(1).getDishId()).isEqualTo(2L);
        assertThat(result.getRecommendations().get(1).getRank()).isEqualTo(2);
        assertThat(result.getRecommendations().get(1).getScore()).isEqualTo(92);

        // d1 is 3rd (100 sales)
        assertThat(result.getRecommendations().get(2).getDishId()).isEqualTo(1L);
        assertThat(result.getRecommendations().get(2).getRank()).isEqualTo(3);
        assertThat(result.getRecommendations().get(2).getScore()).isEqualTo(89);

        // d4 is 4th (50 sales)
        assertThat(result.getRecommendations().get(3).getDishId()).isEqualTo(4L);
        assertThat(result.getRecommendations().get(3).getRank()).isEqualTo(4);
        assertThat(result.getRecommendations().get(3).getScore()).isEqualTo(86);
    }

    @Test
    void buildRuleBasedFallback_emptyCandidateDishes_queriesDishMapper() {
        DishMapper dishMapper = mock(DishMapper.class);
        Dish d1 = createDish(101L, "数据库招牌菜", 500, 0.75, BigDecimal.valueOf(98));
        when(dishMapper.selectList(any())).thenReturn(List.of(d1));

        AiRerankServiceImpl rerankService = new AiRerankServiceImpl(null, null, mapper, null, dishMapper);

        RerankResultDTO result = rerankService.buildRuleBasedFallback(new ArrayList<>(), new UserProfileDTO());

        assertThat(result).isNotNull();
        assertThat(result.getRecommendations()).hasSize(1);
        assertThat(result.getRecommendations().get(0).getDishId()).isEqualTo(101L);
        assertThat(result.getRecommendations().get(0).getName()).isEqualTo("数据库招牌菜");
        verify(dishMapper).selectList(any());
    }
}
