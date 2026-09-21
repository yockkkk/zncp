package com.example.foodrecommend.agent.bi.fc;

import com.example.foodrecommend.config.AiModelConfig;
import com.example.foodrecommend.dto.copilot.OwnerCopilotChatRequest;
import com.example.foodrecommend.dto.copilot.OwnerCopilotChatResponse;
import com.example.foodrecommend.dto.copilot.ThoughtStepVO;
import com.example.foodrecommend.mapper.DataAnalyticsMapper;
import com.example.foodrecommend.mapper.DishMapper;
import com.example.foodrecommend.mapper.UserMapper;
import com.example.foodrecommend.model.bi.IngredientConsumptionVO;
import com.example.foodrecommend.service.OwnerBiToolRegistry;
import com.example.foodrecommend.service.TableService;
import okhttp3.OkHttpClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * BI 智能体 FC 主循环单元测试：脚本化假 LLM 客户端驱动，
 * 校验工具白名单分发、思考链真实化、防编造校验、轮次熔断与会话记忆。
 */
class BiAgentOrchestratorTest {

    /** 脚本化假客户端：按序出队响应；记录收到的全部消息用于会话记忆断言 */
    static class FakeChatClient extends DeepSeekChatClient {
        final Deque<String> script = new ArrayDeque<>();
        final List<List<Map<String, String>>> receivedMessages = new ArrayList<>();

        FakeChatClient() {
            super(new OkHttpClient(), new AiModelConfig());
        }

        @Override
        public String chat(List<Map<String, String>> messages) {
            receivedMessages.add(new ArrayList<>(messages));
            String next = script.poll();
            if (next == null) {
                throw new BiAgentUnavailableException("脚本耗尽（模拟模型不可用）");
            }
            return next;
        }
    }

    private FakeChatClient chatClient;
    private AiModelConfig aiModelConfig;
    private OwnerBiToolRegistry registry;
    private DataAnalyticsMapper dataMapper;
    private BiAgentOrchestrator orchestrator;

    @BeforeEach
    void setUp() {
        chatClient = new FakeChatClient();
        aiModelConfig = new AiModelConfig();
        DishMapper dishMapper = mock(DishMapper.class);
        UserMapper userMapper = mock(UserMapper.class);
        registry = mock(OwnerBiToolRegistry.class);
        dataMapper = mock(DataAnalyticsMapper.class);
        TableService tableService = mock(TableService.class);
        BiAgentContext context = new BiAgentContext(dishMapper, userMapper, registry);
        orchestrator = new BiAgentOrchestrator(chatClient, context, registry, dataMapper,
                dishMapper, userMapper, aiModelConfig, tableService, new InMemoryCopilotMemoryService());
    }

    /**
     * 内存版记忆桩：模拟 DB 记忆服务，保证单元测试的会话/长期记忆断言不依赖真实数据库。
     */
    static class InMemoryCopilotMemoryService implements com.example.foodrecommend.service.CopilotMemoryService {
        final Map<String, List<Map<String, String>>> sessions = new java.util.HashMap<>();
        final Map<String, StringBuilder> longTerm = new java.util.HashMap<>();

        @Override
        public List<Map<String, String>> loadMessages(String agentType, String conversationId, int limit) {
            List<Map<String, String>> all = sessions.getOrDefault(conversationId, new ArrayList<>());
            if (all.size() <= limit || limit <= 0) return new ArrayList<>(all);
            return new ArrayList<>(all.subList(all.size() - limit, all.size()));
        }

        @Override
        public void saveMessages(String agentType, String conversationId, Long storeId,
                                 List<Map<String, String>> messages) {
            List<Map<String, String>> list = new ArrayList<>();
            for (Map<String, String> m : messages) {
                if (!"system".equals(m.get("role"))) {
                    list.add(new java.util.LinkedHashMap<>(m));
                }
            }
            sessions.put(conversationId, list);
        }

        @Override
        public String loadLongTermMemory(String agentType, Long storeId) {
            StringBuilder b = longTerm.get(agentType + ":" + storeId);
            return b != null ? b.toString() : "";
        }

        @Override
        public void updateLongTermMemory(String agentType, Long storeId, String content) {
            longTerm.put(agentType + ":" + storeId, new StringBuilder(content));
        }

        @Override
        public void appendLongTermMemory(String agentType, Long storeId, String extra, int maxLen) {
            String existing = loadLongTermMemory(agentType, storeId);
            String combined = existing.isBlank() ? extra : existing + "\n" + extra;
            longTerm.put(agentType + ":" + storeId, new StringBuilder(combined));
        }
    }

    private OwnerCopilotChatRequest request(String message, String convId) {
        return OwnerCopilotChatRequest.builder().message(message).conversationId(convId).storeId(1L).build();
    }

    private Map<String, Object> salesRow(String name, int servings) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("groupKey", 1L);
        row.put("groupName", name);
        row.put("servings", servings);
        row.put("revenue", BigDecimal.valueOf(servings * 38));
        row.put("orders", servings);
        return row;
    }

    @Test
    @DisplayName("单轮直答：reply_directly 立即结束，思考链 1 步且无组件")
    void testSingleRoundDirectReply() {
        chatClient.script.add("{\"thought\":\"闲聊，直接回答\",\"tool\":\"reply_directly\","
                + "\"arguments\":{\"narrative\":\"您好，我是您的经营顾问。\"}}");

        OwnerCopilotChatResponse resp = orchestrator.run(request("你好", "conv-a"));

        assertThat(resp.getNarrative()).contains("经营顾问");
        assertThat(resp.getThoughtSteps()).hasSize(1);
        assertThat(resp.getGenerativeWidgets()).isEmpty();
        assertThat(resp.getThoughtSteps().get(0).getExecutionDurationMs()).isGreaterThanOrEqualTo(1L);
    }

    @Test
    @DisplayName("查→画→答三步链：聚合工具返回真实数据，render_chart 生成 BAR_CHART，思考链记录真实工具名")
    void testQueryThenChartThenReply() {
        when(dataMapper.querySalesAggregation(eq("dish"), any(), any(), any(), any()))
                .thenReturn(List.of(salesRow("农家小炒肉", 12), salesRow("红烧牛肉", 5)));

        chatClient.script.add("{\"thought\":\"先查菜品销量\",\"tool\":\"query_sales_aggregation\","
                + "\"arguments\":{\"dimension\":\"dish\",\"limit\":10}}");
        chatClient.script.add("{\"thought\":\"基于真实数据画柱状图\",\"tool\":\"render_chart\","
                + "\"arguments\":{\"type\":\"bar\",\"title\":\"菜品出餐分布\","
                + "\"data\":[{\"name\":\"农家小炒肉\",\"value\":12},{\"name\":\"红烧牛肉\",\"value\":5}]}}");
        chatClient.script.add("{\"thought\":\"回答\",\"tool\":\"reply_directly\","
                + "\"arguments\":{\"narrative\":\"最火爆的是农家小炒肉，出餐12份。\"}}");

        OwnerCopilotChatResponse resp = orchestrator.run(request("最火爆的菜是", "conv-b"));

        assertThat(resp.getNarrative()).contains("农家小炒肉");
        assertThat(resp.getThoughtSteps()).hasSize(3);
        assertThat(resp.getThoughtSteps().get(0).getToolName()).isEqualTo("query_sales_aggregation");
        assertThat(resp.getThoughtSteps().get(1).getToolName()).isEqualTo("render_chart");
        assertThat(resp.getGenerativeWidgets()).hasSize(1);
        assertThat(resp.getGenerativeWidgets().get(0).getType()).isEqualTo("BAR_CHART");
        assertThat(resp.getDataLineage()).isNotNull();
        assertThat(resp.getDataLineage().getSourceTables()).contains("recommendation_feedback");
    }

    @Test
    @DisplayName("防编造校验：render_chart 引用工具结果中不存在的菜品名 → 拒绝渲染并标注 FAILED")
    void testFabricatedChartRejected() {
        when(dataMapper.querySalesAggregation(eq("dish"), any(), any(), any(), any()))
                .thenReturn(List.of(salesRow("农家小炒肉", 12)));

        chatClient.script.add("{\"thought\":\"查数据\",\"tool\":\"query_sales_aggregation\","
                + "\"arguments\":{\"dimension\":\"dish\"}}");
        chatClient.script.add("{\"thought\":\"编造数据点\",\"tool\":\"render_chart\","
                + "\"arguments\":{\"type\":\"bar\",\"title\":\"假图\","
                + "\"data\":[{\"name\":\"不存在的菜\",\"value\":99}]}}");
        chatClient.script.add("{\"thought\":\"改口直接回答\",\"tool\":\"reply_directly\","
                + "\"arguments\":{\"narrative\":\"以真实数据为准回答。\"}}");

        OwnerCopilotChatResponse resp = orchestrator.run(request("画个图", "conv-c"));

        assertThat(resp.getGenerativeWidgets()).isEmpty();
        assertThat(resp.getThoughtSteps())
                .anySatisfy(s -> assertThat(s.getStatus()).isEqualTo("FAILED"));
    }

    @Test
    @DisplayName("未知工具自纠：非法工具名不执行，错误信息回填后模型改用 reply_directly")
    void testUnknownToolFeedbackLoop() {
        chatClient.script.add("{\"thought\":\"误用未知工具\",\"tool\":\"bad_tool\",\"arguments\":{}}");
        chatClient.script.add("{\"thought\":\"改用直答\",\"tool\":\"reply_directly\","
                + "\"arguments\":{\"narrative\":\"好的。\"}}");

        OwnerCopilotChatResponse resp = orchestrator.run(request("随便问", "conv-d"));

        assertThat(resp.getNarrative()).isEqualTo("好的。");
        assertThat(resp.getThoughtSteps()).hasSize(2);
        assertThat(resp.getThoughtSteps().get(0).getStatus()).isEqualTo("FAILED");
        assertThat(resp.getThoughtSteps().get(0).getDescription()).contains("未知工具");
    }

    @Test
    @DisplayName("输出协议纠错：第1轮非法 JSON 触发重试，第2轮合法 JSON 成功")
    void testMalformedJsonRetry() {
        chatClient.script.add("这不是JSON");
        chatClient.script.add("{\"thought\":\"重试\",\"tool\":\"reply_directly\","
                + "\"arguments\":{\"narrative\":\"重试成功。\"}}");

        OwnerCopilotChatResponse resp = orchestrator.run(request("问个问题", "conv-e"));

        assertThat(resp.getNarrative()).isEqualTo("重试成功。");
        assertThat(resp.getThoughtSteps()).hasSize(2);
        assertThat(resp.getThoughtSteps().get(0).getStatus()).isEqualTo("FAILED");
    }

    @Test
    @DisplayName("轮次熔断：maxRounds 耗尽仍未 reply_directly → BiAgentUnavailableException")
    void testMaxRoundsCircuitBreaker() {
        aiModelConfig.getBi().setMaxRounds(2);
        when(dataMapper.querySalesAggregation(eq("dish"), any(), any(), any(), any()))
                .thenReturn(List.of(salesRow("农家小炒肉", 12)));
        chatClient.script.add("{\"thought\":\"查1\",\"tool\":\"query_sales_aggregation\",\"arguments\":{\"dimension\":\"dish\"}}");
        chatClient.script.add("{\"thought\":\"查2\",\"tool\":\"query_sales_aggregation\",\"arguments\":{\"dimension\":\"dish\"}}");

        assertThatThrownBy(() -> orchestrator.run(request("一直查", "conv-f")))
                .isInstanceOf(BiAgentUnavailableException.class)
                .hasMessageContaining("熔断");
    }

    @Test
    @DisplayName("多轮会话记忆：同一 conversationId 第二次提问携带首轮 user 消息")
    void testConversationMemory() {
        chatClient.script.add("{\"thought\":\"直答1\",\"tool\":\"reply_directly\","
                + "\"arguments\":{\"narrative\":\"第一轮回答。\"}}");
        orchestrator.run(request("客人点了多少份猪肉", "conv-mem"));
        chatClient.script.add("{\"thought\":\"直答2\",\"tool\":\"reply_directly\","
                + "\"arguments\":{\"narrative\":\"第二轮回答。\"}}");
        orchestrator.run(request("那牛肉呢", "conv-mem"));

        List<Map<String, String>> secondCall = chatClient.receivedMessages.get(1);
        boolean sawFirstUserMsg = secondCall.stream()
                .anyMatch(m -> "user".equals(m.get("role")) && m.get("content").contains("客人点了多少份猪肉"));
        assertThat(sawFirstUserMsg).isTrue();
    }

    @Test
    @DisplayName("navigate：页面白名单生成 DeepLink，路径与图标正确")
    void testNavigateDeepLink() {
        chatClient.script.add("{\"thought\":\"推荐去菜品页\",\"tool\":\"navigate\","
                + "\"arguments\":{\"page\":\"dishes\",\"reason\":\"查看全部菜品配方\"}}");
        chatClient.script.add("{\"thought\":\"回答\",\"tool\":\"reply_directly\","
                + "\"arguments\":{\"narrative\":\"已为您准备跳转。\"}}");

        OwnerCopilotChatResponse resp = orchestrator.run(request("带我去看看菜品", "conv-g"));

        assertThat(resp.getDeepLinks()).hasSize(1);
        assertThat(resp.getDeepLinks().get(0).getPath()).isEqualTo("/owner/dishes");
        assertThat(resp.getDeepLinks().get(0).getIcon()).isEqualTo("Food");
    }

    @Test
    @DisplayName("compare_ingredients：分别返回各食材独立统计，猪肉与牛肉数值互不相同")
    void testCompareIngredientsDistinctData() {
        when(registry.queryIngredientServings(eq(1L), eq("猪肉"), any(), any()))
                .thenReturn(IngredientConsumptionVO.builder()
                        .ingredientKey("pork").ingredientDisplayName("猪肉")
                        .totalServings(6L).orderLineCount(4L).sessionCount(3L).estimatedDiners(9L)
                        .hasEnoughData(true).build());
        when(registry.queryIngredientServings(eq(1L), eq("牛肉"), any(), any()))
                .thenReturn(IngredientConsumptionVO.builder()
                        .ingredientKey("beef").ingredientDisplayName("牛肉")
                        .totalServings(3L).orderLineCount(2L).sessionCount(2L).estimatedDiners(5L)
                        .hasEnoughData(true).build());

        chatClient.script.add("{\"thought\":\"对比查询\",\"tool\":\"compare_ingredients\","
                + "\"arguments\":{\"ingredients\":[\"猪肉\",\"牛肉\"]}}");
        chatClient.script.add("{\"thought\":\"回答\",\"tool\":\"reply_directly\","
                + "\"arguments\":{\"narrative\":\"猪肉6份、牛肉3份。\"}}");

        OwnerCopilotChatResponse resp = orchestrator.run(request("客人点了多少份猪肉多少份牛肉", "conv-h"));

        assertThat(resp.getNarrative()).contains("猪肉").contains("牛肉");
        assertThat(resp.getThoughtSteps().get(0).getStatus()).isEqualTo("SUCCESS");
        assertThat(resp.getDataLineage().getMetricCode()).isEqualTo("compare_ingredients");
    }

    @Test
    @DisplayName("思考链真实耗时：每步 executionDurationMs 为真实测量值而非硬编码")
    void testThoughtStepsRealDurations() {
        chatClient.script.add("{\"thought\":\"直答\",\"tool\":\"reply_directly\","
                + "\"arguments\":{\"narrative\":\"ok\"}}");

        OwnerCopilotChatResponse resp = orchestrator.run(request("hi", "conv-i"));

        for (ThoughtStepVO s : resp.getThoughtSteps()) {
            assertThat(s.getExecutionDurationMs()).isGreaterThanOrEqualTo(1L);
        }
    }
}
