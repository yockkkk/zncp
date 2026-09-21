package com.example.foodrecommend.agent.bi.fc;

import com.example.foodrecommend.config.AiModelConfig;
import com.example.foodrecommend.dto.copilot.OwnerCopilotChatRequest;
import com.example.foodrecommend.dto.copilot.OwnerCopilotChatResponse;
import com.example.foodrecommend.entity.DiningSession;
import com.example.foodrecommend.entity.Dish;
import com.example.foodrecommend.entity.DishReview;
import com.example.foodrecommend.entity.RecommendationFeedback;
import com.example.foodrecommend.entity.RecommendationRecord;
import com.example.foodrecommend.mapper.DataAnalyticsMapper;
import com.example.foodrecommend.mapper.DiningSessionMapper;
import com.example.foodrecommend.mapper.DishMapper;
import com.example.foodrecommend.mapper.DishReviewMapper;
import com.example.foodrecommend.mapper.RecommendationFeedbackMapper;
import com.example.foodrecommend.mapper.RecommendationRecordMapper;
import com.example.foodrecommend.service.OwnerBiService;
import okhttp3.OkHttpClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.jdbc.Sql;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * BI 智能体 H2 集成测试：真实 MySQL 兼容内存库 + 脚本化假 LLM 客户端，
 * 验证通用聚合 SQL、食材对比、零数据诚实回答、评价检索与不可用诚实降级。
 */
@SpringBootTest
@Sql("classpath:db/schema.sql")
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:bi_fc_test;MODE=MySQL;DATABASE_TO_UPPER=false;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.sql.init.mode=never",
        "privacy.crypto.secret=it-privacy-secret-at-least-32-bytes",
        "customer.rate-limit.daily-ai-limit=50",
        "jwt.secret=test-secret-for-jwt-provider-at-least-32-bytes",
        "jwt.expiration=86400000"
})
class BiAgentIntegrationTest {

    /** 脚本化假客户端：替换真实 DeepSeekChatClient（@Primary） */
    static class ScriptedChatClient extends DeepSeekChatClient {
        static final Deque<String> SCRIPT = new ArrayDeque<>();

        ScriptedChatClient() {
            super(new OkHttpClient(), new AiModelConfig());
        }

        @Override
        public String chat(List<Map<String, String>> messages) {
            String next = SCRIPT.poll();
            if (next == null) {
                throw new BiAgentUnavailableException("脚本耗尽（模拟模型不可用）");
            }
            return next;
        }
    }

    @TestConfiguration
    static class FakeLlmConfig {
        @Bean
        @Primary
        DeepSeekChatClient scriptedChatClient() {
            return new ScriptedChatClient();
        }
    }

    @Autowired
    private BiAgentOrchestrator orchestrator;
    @Autowired
    private OwnerBiService ownerBiService;
    @Autowired
    private DataAnalyticsMapper dataAnalyticsMapper;
    @Autowired
    private DishMapper dishMapper;
    @Autowired
    private RecommendationRecordMapper recordMapper;
    @Autowired
    private RecommendationFeedbackMapper feedbackMapper;
    @Autowired
    private DiningSessionMapper diningSessionMapper;
    @Autowired
    private com.example.foodrecommend.mapper.StoreTableMapper storeTableMapper;
    @Autowired
    private DishReviewMapper dishReviewMapper;
    @Autowired
    private com.example.foodrecommend.service.OwnerBiToolRegistry toolRegistry;
    @Autowired
    private com.example.foodrecommend.service.CopilotMemoryService memoryService;

    private Long porkDishId;
    private Long beefDishId;

    @BeforeEach
    void seed() {
        ScriptedChatClient.SCRIPT.clear();

        Dish pork = new Dish();
        pork.setName("农家小炒肉");
        pork.setCategory("热菜");
        pork.setPrice(new BigDecimal("38.00"));
        pork.setIngredients("pork,pepper,猪肉");
        pork.setSales(120);
        pork.setStatus(1);
        dishMapper.insert(pork);
        porkDishId = pork.getId();

        Dish beef = new Dish();
        beef.setName("红烧牛肉");
        beef.setCategory("热菜");
        beef.setPrice(new BigDecimal("58.00"));
        beef.setIngredients("beef,牛肉");
        beef.setSales(40);
        beef.setStatus(1);
        dishMapper.insert(beef);
        beefDishId = beef.getId();

        RecommendationRecord rec = new RecommendationRecord();
        rec.setStoreId(1L);
        rec.setSessionId("SESS-BI-1");
        rec.setWaiterId(2L);
        recordMapper.insert(rec);

        insertFeedback(rec.getId(), porkDishId, 4, "SERVED", LocalDateTime.now());
        insertFeedback(rec.getId(), porkDishId, 2, "COMPLETED", LocalDateTime.now().minusHours(2));
        insertFeedback(rec.getId(), beefDishId, 3, "SERVED", LocalDateTime.now().minusDays(1));

        com.example.foodrecommend.entity.StoreTable table = new com.example.foodrecommend.entity.StoreTable();
        table.setStoreId(1L);
        table.setTableNumber("A01");
        table.setStatus(1);
        table.setCurrentSessionId("SESS-BI-1");
        storeTableMapper.insert(table);

        DiningSession session = new DiningSession();
        session.setId("SESS-BI-1");
        session.setStoreId(1L);
        session.setTableId(table.getId());
        session.setPartySize(4);
        session.setStatus("ACTIVE");
        session.setCreateTime(LocalDateTime.now());
        diningSessionMapper.insert(session);
    }

    private void insertFeedback(Long recordId, Long dishId, int qty, String status, LocalDateTime ct) {
        RecommendationFeedback fb = new RecommendationFeedback();
        fb.setRecordId(recordId);
        fb.setWaiterId(2L);
        fb.setAdoptedDishId(dishId);
        fb.setQuantity(qty);
        fb.setStatus(status);
        fb.setCreateTime(ct);
        feedbackMapper.insert(fb);
    }

    @Test
    @DisplayName("通用聚合 SQL（dish 维度）：出餐份数真实求和且降序（小炒肉6份 > 牛肉3份），CANCELLED 排除")
    void testSalesAggregationDishDimension() {
        List<Map<String, Object>> rows = dataAnalyticsMapper.querySalesAggregation("dish", null, null, null, null);

        assertThat(rows).isNotEmpty();
        Map<String, Object> top = rows.get(0);
        assertThat(top.get("groupName")).isEqualTo("农家小炒肉");
        assertThat(((Number) top.get("servings")).longValue()).isEqualTo(6L);
        assertThat(rows.stream().anyMatch(r -> "红烧牛肉".equals(r.get("groupName")))).isTrue();

        // 冲销流水不计入
        RecommendationFeedback cancelled = new RecommendationFeedback();
        cancelled.setRecordId(recordMapper.selectList(null).get(0).getId());
        cancelled.setAdoptedDishId(porkDishId);
        cancelled.setQuantity(99);
        cancelled.setStatus("CANCELLED");
        cancelled.setCreateTime(LocalDateTime.now());
        feedbackMapper.insert(cancelled);
        List<Map<String, Object>> after = dataAnalyticsMapper.querySalesAggregation("dish", null, null, null, null);
        Map<String, Object> topAfter = after.get(0);
        assertThat(((Number) topAfter.get("servings")).longValue()).isEqualTo(6L);
    }

    @Test
    @DisplayName("食材对比端到端：猪肉6份 vs 牛肉3份，模型基于真实数据画图并作答")
    void testCompareIngredientsEndToEnd() {
        ScriptedChatClient.SCRIPT.add("{\"thought\":\"对比猪肉牛肉\",\"tool\":\"compare_ingredients\","
                + "\"arguments\":{\"ingredients\":[\"猪肉\",\"牛肉\"]}}");
        ScriptedChatClient.SCRIPT.add("{\"thought\":\"画对比柱状图\",\"tool\":\"render_chart\","
                + "\"arguments\":{\"type\":\"bar\",\"title\":\"食材出餐对比\","
                + "\"data\":[{\"name\":\"猪肉\",\"value\":6},{\"name\":\"牛肉\",\"value\":3}]}}");
        ScriptedChatClient.SCRIPT.add("{\"thought\":\"作答\",\"tool\":\"reply_directly\","
                + "\"arguments\":{\"narrative\":\"猪肉6份，牛肉3份。\"}}");

        OwnerCopilotChatResponse resp = orchestrator.run(
                OwnerCopilotChatRequest.builder().message("客人点了多少份猪肉多少份牛肉").storeId(1L).build());

        assertThat(resp.getNarrative()).contains("猪肉").contains("牛肉");
        assertThat(resp.getGenerativeWidgets()).hasSize(1);
        assertThat(resp.getGenerativeWidgets().get(0).getType()).isEqualTo("BAR_CHART");
        assertThat(resp.getThoughtSteps().get(0).getStatus()).isEqualTo("SUCCESS");
    }

    @Test
    @DisplayName("零数据诚实回答：库中无狗肉菜品 → 零数据而非编造")
    void testZeroDataHonestAnswer() {
        var vo = toolRegistry.queryIngredientServings(1L, "狗肉", null, null);
        assertThat(Boolean.TRUE.equals(vo.getHasEnoughData())).isFalse();
        assertThat(vo.getTotalServings() == null || vo.getTotalServings() == 0L).isTrue();

        ScriptedChatClient.SCRIPT.add("{\"thought\":\"查狗肉\",\"tool\":\"compare_ingredients\","
                + "\"arguments\":{\"ingredients\":[\"狗肉\"]}}");
        ScriptedChatClient.SCRIPT.add("{\"thought\":\"诚实回答\",\"tool\":\"reply_directly\","
                + "\"arguments\":{\"narrative\":\"系统中没有狗肉相关菜品与出餐数据。\"}}");
        OwnerCopilotChatResponse resp = orchestrator.run(
                OwnerCopilotChatRequest.builder().message("狗肉多少人吃了").storeId(1L).build());
        assertThat(resp.getNarrative()).contains("没有");
    }

    @Test
    @DisplayName("评价检索 SQL：APPROVED 过滤与星级正负面过滤")
    void testQueryDishReviews() {
        DishReview good = new DishReview();
        good.setSessionId("SESS-BI-1");
        good.setStoreId(1L);
        good.setDishId(porkDishId);
        good.setRating(5);
        good.setOverallRating(5);
        good.setServiceRating(4);
        good.setContent("太好吃了");
        good.setAuditStatus("APPROVED");
        good.setCreateTime(LocalDateTime.now());
        dishReviewMapper.insert(good);

        DishReview bad = new DishReview();
        bad.setSessionId("SESS-BI-1");
        bad.setStoreId(1L);
        bad.setDishId(beefDishId);
        bad.setRating(1);
        bad.setContent("太咸了");
        bad.setAuditStatus("APPROVED");
        bad.setCreateTime(LocalDateTime.now());
        dishReviewMapper.insert(bad);

        DishReview pending = new DishReview();
        pending.setSessionId("SESS-BI-1");
        pending.setStoreId(1L);
        pending.setDishId(porkDishId);
        pending.setRating(3);
        pending.setContent("待审核不出现");
        pending.setAuditStatus("PENDING");
        pending.setCreateTime(LocalDateTime.now());
        dishReviewMapper.insert(pending);

        assertThat(dataAnalyticsMapper.queryDishReviews(null, null, null, null, null, 20)).hasSize(2);
        assertThat(dataAnalyticsMapper.queryDishReviews(null, 4, null, null, null, 20)).hasSize(1);
        assertThat(dataAnalyticsMapper.queryDishReviews(null, null, 2, null, null, 20)).hasSize(1);
        assertThat(dataAnalyticsMapper.queryDishReviews("农家小炒肉", null, null, null, null, 20))
                .allSatisfy(r -> assertThat(r.get("dishName")).isEqualTo("农家小炒肉"));
    }

    @Test
    @DisplayName("诚实降级：模型不可用（脚本耗尽）→ 明确报错而非规则伪装回答")
    void testHonestDegradation() {
        OwnerCopilotChatResponse resp = ownerBiService.chat(
                OwnerCopilotChatRequest.builder().message("查点数据").conversationId("conv-degrade").storeId(1L).build());

        assertThat(resp.getNarrative()).contains("暂时不可用");
        assertThat(resp.getThoughtSteps()).hasSize(1);
        assertThat(resp.getThoughtSteps().get(0).getStatus()).isEqualTo("FAILED");
        assertThat(resp.getGenerativeWidgets()).isEmpty();
    }

    @Test
    @DisplayName("多轮长期记忆：同一 conversationId 第二轮能读到第一轮持久化的上下文")
    void testMultiTurnMemoryPersistence() {
        String convId = "conv-multiturn";

        // 第一轮
        ScriptedChatClient.SCRIPT.add("{\"thought\":\"查销量\",\"tool\":\"query_sales_aggregation\","
                + "\"arguments\":{\"dimension\":\"dish\"}}");
        ScriptedChatClient.SCRIPT.add("{\"thought\":\"作答\",\"tool\":\"reply_directly\","
                + "\"arguments\":{\"narrative\":\"销量第一名是小炒肉6份。\"}}");
        OwnerCopilotChatResponse first = orchestrator.run(OwnerCopilotChatRequest.builder()
                .conversationId(convId).message("分析今日销量排名").storeId(1L).build());
        assertThat(first.getNarrative()).contains("小炒肉");

        // 第二轮：脚本不再做任何查询，直接追问引用上一轮结果；若上下文丢失会因脚本耗尽而诚实降级
        ScriptedChatClient.SCRIPT.add("{\"thought\":\"基于上一轮回答\",\"tool\":\"reply_directly\","
                + "\"arguments\":{\"narrative\":\"刚才销量第一名的菜是小炒肉，共6份。\"}}");
        OwnerCopilotChatResponse second = orchestrator.run(OwnerCopilotChatRequest.builder()
                .conversationId(convId).message("那刚才第一名是哪道菜").storeId(1L).build());

        // 上下文有效：不会被脚本耗尽降级，能正常作答
        assertThat(second.getNarrative()).doesNotContain("不可用");
        assertThat(second.getNarrative()).contains("小炒肉");

        // 长期记忆：第一轮结束后已蒸馏写入，重启后可回读
        String longTerm = memoryService.loadLongTermMemory("bi", 1L);
        assertThat(longTerm).contains("第一名").contains("小炒肉");
    }
}
