package com.example.foodrecommend.agent.bi.fc;

import com.example.foodrecommend.config.AiModelConfig;
import com.example.foodrecommend.dto.copilot.GenerativeWidgetVO;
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
                dishMapper, userMapper, aiModelConfig, tableService, new InMemoryCopilotMemoryService(),
                mock(com.example.foodrecommend.service.CopilotActionService.class));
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

    // =========================================================================
    // 生成式图表扩展：新增类型 / 多系列协议 / 选型与校验
    // =========================================================================

    /** 取 widget 的 exportData（Object）为 Map，便于断言表头与行 */
    @SuppressWarnings("unchecked")
    private Map<String, Object> exportDataOf(GenerativeWidgetVO widget) {
        return (Map<String, Object>) widget.getExportData();
    }

    /** 准备一次菜品聚合查询并压入首轮脚本，返回"农家小炒肉/红烧牛肉"两条真实数据 */
    private void scriptSalesQuery() {
        when(dataMapper.querySalesAggregation(eq("dish"), any(), any(), any(), any()))
                .thenReturn(List.of(salesRow("农家小炒肉", 12), salesRow("红烧牛肉", 5)));
        chatClient.script.add("{\"thought\":\"先查真实数据\",\"tool\":\"query_sales_aggregation\","
                + "\"arguments\":{\"dimension\":\"dish\"}}");
    }

    @Test
    @DisplayName("新增单系列类型：area/hbar/donut/rose 均渲染成功并返回对应 widget type")
    void testNewSingleSeriesChartTypes() {
        scriptSalesQuery();
        for (String t : List.of("area", "hbar", "donut", "rose")) {
            chatClient.script.add("{\"thought\":\"画" + t + "图\",\"tool\":\"render_chart\","
                    + "\"arguments\":{\"type\":\"" + t + "\",\"title\":\"" + t + "图\","
                    + "\"data\":[{\"name\":\"农家小炒肉\",\"value\":12},{\"name\":\"红烧牛肉\",\"value\":5}]}}");
        }
        chatClient.script.add("{\"thought\":\"作答\",\"tool\":\"reply_directly\","
                + "\"arguments\":{\"narrative\":\"已按不同图形展示。\"}}");

        OwnerCopilotChatResponse resp = orchestrator.run(request("画图看看", "conv-chart-new1"));

        assertThat(resp.getGenerativeWidgets()).extracting(GenerativeWidgetVO::getType)
                .containsExactly("AREA_CHART", "HBAR_CHART", "DONUT_CHART", "ROSE_CHART");
        assertThat(resp.getThoughtSteps()).hasSize(6);
        assertThat(resp.getThoughtSteps()).allSatisfy(s -> assertThat(s.getStatus()).isEqualTo("SUCCESS"));
    }

    @Test
    @DisplayName("非法 type：scatter 不在白名单 → 拒绝渲染并标注 FAILED")
    void testIllegalChartTypeRejected() {
        scriptSalesQuery();
        chatClient.script.add("{\"thought\":\"用非法类型\",\"tool\":\"render_chart\","
                + "\"arguments\":{\"type\":\"scatter\",\"title\":\"散点图\","
                + "\"data\":[{\"name\":\"农家小炒肉\",\"value\":12}]}}");
        chatClient.script.add("{\"thought\":\"改用合法类型\",\"tool\":\"reply_directly\","
                + "\"arguments\":{\"narrative\":\"暂不支持该图形。\"}}");

        OwnerCopilotChatResponse resp = orchestrator.run(request("画散点图", "conv-chart-illegal"));

        assertThat(resp.getGenerativeWidgets()).isEmpty();
        assertThat(resp.getThoughtSteps().get(1).getStatus()).isEqualTo("FAILED");
        assertThat(resp.getThoughtSteps().get(1).getDescription()).contains("type 必须为");
    }

    @Test
    @DisplayName("radar：indicators 与 series.values 对齐时渲染，exportData 表头为指标+各系列名")
    void testRadarChartRendered() {
        scriptSalesQuery();
        chatClient.script.add("{\"thought\":\"多维对比\",\"tool\":\"render_chart\","
                + "\"arguments\":{\"type\":\"radar\",\"title\":\"菜品多维对比\","
                + "\"indicators\":[{\"name\":\"servings\",\"max\":50},{\"name\":\"revenue\",\"max\":600},{\"name\":\"orders\",\"max\":50}],"
                + "\"series\":[{\"name\":\"农家小炒肉\",\"values\":[12,456,12]},{\"name\":\"红烧牛肉\",\"values\":[5,190,5]}]}}");
        chatClient.script.add("{\"thought\":\"作答\",\"tool\":\"reply_directly\","
                + "\"arguments\":{\"narrative\":\"多维对比已生成。\"}}");

        OwnerCopilotChatResponse resp = orchestrator.run(request("多维度对比一下", "conv-chart-radar"));

        assertThat(resp.getGenerativeWidgets()).hasSize(1);
        GenerativeWidgetVO widget = resp.getGenerativeWidgets().get(0);
        assertThat(widget.getType()).isEqualTo("RADAR_CHART");
        Map<String, Object> exportData = exportDataOf(widget);
        assertThat(exportData.get("headers")).isEqualTo(List.of("指标", "农家小炒肉", "红烧牛肉"));
        List<?> rows = (List<?>) exportData.get("rows");
        assertThat(rows).hasSize(3);
        assertThat(rows.get(0)).isEqualTo(List.of("servings", 12, 5));
        assertThat(rows.get(1)).isEqualTo(List.of("revenue", 456, 190));
    }

    @Test
    @DisplayName("radar：series.values 长度与 indicators 不一致 → 拒绝渲染并标注 FAILED")
    void testRadarLengthMismatchRejected() {
        scriptSalesQuery();
        chatClient.script.add("{\"thought\":\"长度写错\",\"tool\":\"render_chart\","
                + "\"arguments\":{\"type\":\"radar\",\"title\":\"长度错\","
                + "\"indicators\":[{\"name\":\"servings\",\"max\":50},{\"name\":\"revenue\",\"max\":600}],"
                + "\"series\":[{\"name\":\"农家小炒肉\",\"values\":[12]}]}}");
        chatClient.script.add("{\"thought\":\"作答\",\"tool\":\"reply_directly\","
                + "\"arguments\":{\"narrative\":\"长度不一致。\"}}");

        OwnerCopilotChatResponse resp = orchestrator.run(request("雷达图", "conv-chart-radar-bad"));

        assertThat(resp.getGenerativeWidgets()).isEmpty();
        assertThat(resp.getThoughtSteps().get(1).getStatus()).isEqualTo("FAILED");
        assertThat(resp.getThoughtSteps().get(1).getDescription()).contains("values 长度必须等于");
    }

    @Test
    @DisplayName("radar 防编造：指标名不在工具返回中 → 拒绝渲染")
    void testRadarFabricatedIndicatorRejected() {
        scriptSalesQuery();
        chatClient.script.add("{\"thought\":\"编造指标\",\"tool\":\"render_chart\","
                + "\"arguments\":{\"type\":\"radar\",\"title\":\"假指标\","
                + "\"indicators\":[{\"name\":\"毛利率\",\"max\":100},{\"name\":\"客单价\",\"max\":200}],"
                + "\"series\":[{\"name\":\"农家小炒肉\",\"values\":[12,456]}]}}");
        chatClient.script.add("{\"thought\":\"作答\",\"tool\":\"reply_directly\","
                + "\"arguments\":{\"narrative\":\"以真实数据为准。\"}}");

        OwnerCopilotChatResponse resp = orchestrator.run(request("指标雷达图", "conv-chart-radar-fake"));

        assertThat(resp.getGenerativeWidgets()).isEmpty();
        assertThat(resp.getThoughtSteps().get(1).getStatus()).isEqualTo("FAILED");
        assertThat(resp.getThoughtSteps().get(1).getDescription()).contains("疑似编造");
    }

    @Test
    @DisplayName("dual_axis：categories 与双系列对齐时渲染，exportData 表头为类目+系列名")
    void testDualAxisChartRendered() {
        scriptSalesQuery();
        chatClient.script.add("{\"thought\":\"份数与金额双轴\",\"tool\":\"render_chart\","
                + "\"arguments\":{\"type\":\"dual_axis\",\"title\":\"份数与销售额\","
                + "\"categories\":[\"农家小炒肉\",\"红烧牛肉\"],"
                + "\"series\":[{\"name\":\"份数\",\"type\":\"bar\",\"data\":[12,5]},"
                + "{\"name\":\"销售额\",\"type\":\"line\",\"data\":[456,190]}]}}");
        chatClient.script.add("{\"thought\":\"作答\",\"tool\":\"reply_directly\","
                + "\"arguments\":{\"narrative\":\"双轴图已生成。\"}}");

        OwnerCopilotChatResponse resp = orchestrator.run(request("份数和金额一起看", "conv-chart-dual"));

        assertThat(resp.getGenerativeWidgets()).hasSize(1);
        GenerativeWidgetVO widget = resp.getGenerativeWidgets().get(0);
        assertThat(widget.getType()).isEqualTo("DUAL_AXIS_CHART");
        Map<String, Object> exportData = exportDataOf(widget);
        assertThat(exportData.get("headers")).isEqualTo(List.of("类目", "份数", "销售额"));
        List<?> rows = (List<?>) exportData.get("rows");
        assertThat(rows).hasSize(2);
        assertThat(rows.get(0)).isEqualTo(List.of("农家小炒肉", 12, 456));
        assertThat(rows.get(1)).isEqualTo(List.of("红烧牛肉", 5, 190));
    }

    @Test
    @DisplayName("dual_axis 防编造：类目名不在工具返回中 → 拒绝渲染")
    void testDualAxisFabricatedCategoryRejected() {
        scriptSalesQuery();
        chatClient.script.add("{\"thought\":\"编造类目\",\"tool\":\"render_chart\","
                + "\"arguments\":{\"type\":\"dual_axis\",\"title\":\"假类目\","
                + "\"categories\":[\"不存在的菜\"],"
                + "\"series\":[{\"name\":\"份数\",\"type\":\"bar\",\"data\":[99]},"
                + "{\"name\":\"销售额\",\"type\":\"line\",\"data\":[999]}]}}");
        chatClient.script.add("{\"thought\":\"作答\",\"tool\":\"reply_directly\","
                + "\"arguments\":{\"narrative\":\"以真实数据为准。\"}}");

        OwnerCopilotChatResponse resp = orchestrator.run(request("双轴图", "conv-chart-dual-fake"));

        assertThat(resp.getGenerativeWidgets()).isEmpty();
        assertThat(resp.getThoughtSteps().get(1).getStatus()).isEqualTo("FAILED");
        assertThat(resp.getThoughtSteps().get(1).getDescription()).contains("疑似编造");
    }

    @Test
    @DisplayName("新类型防编造：hbar 引用工具结果外的 name → 拒绝渲染")
    void testHbarFabricatedNameRejected() {
        scriptSalesQuery();
        chatClient.script.add("{\"thought\":\"编造数据点\",\"tool\":\"render_chart\","
                + "\"arguments\":{\"type\":\"hbar\",\"title\":\"假排行\","
                + "\"data\":[{\"name\":\"不存在的菜\",\"value\":99}]}}");
        chatClient.script.add("{\"thought\":\"作答\",\"tool\":\"reply_directly\","
                + "\"arguments\":{\"narrative\":\"以真实数据为准。\"}}");

        OwnerCopilotChatResponse resp = orchestrator.run(request("排行榜", "conv-chart-hbar-fake"));

        assertThat(resp.getGenerativeWidgets()).isEmpty();
        assertThat(resp.getThoughtSteps()).anySatisfy(s -> assertThat(s.getStatus()).isEqualTo("FAILED"));
    }
}
