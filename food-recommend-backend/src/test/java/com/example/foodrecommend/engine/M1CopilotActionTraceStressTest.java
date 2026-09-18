package com.example.foodrecommend.engine;

import com.example.foodrecommend.config.AiModelConfig;
import com.example.foodrecommend.dto.CustomerOrderItemDTO;
import com.example.foodrecommend.dto.WaiterOrderDTO;
import com.example.foodrecommend.dto.copilot.CustomerCopilotChatRequest;
import com.example.foodrecommend.dto.copilot.CustomerCopilotChatResponse;
import com.example.foodrecommend.dto.copilot.CustomerCopilotIntent;
import com.example.foodrecommend.entity.Dish;
import okhttp3.OkHttpClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Empirical Stress Test Suite for Milestone M1 Challenger 2
 * Focus: AgentB1CustomerCopilotEngine actionTrace and autoSubmit across keyword variants.
 */
class M1CopilotActionTraceStressTest {

    private AgentB1CustomerCopilotEngine engine;
    private List<Dish> mockDishes;

    @BeforeEach
    void setUp() {
        AiModelConfig config = new AiModelConfig();
        OkHttpClient httpClient = new OkHttpClient();
        engine = new AgentB1CustomerCopilotEngine(config, httpClient);

        Dish rice = new Dish();
        rice.setId(101L);
        rice.setName("米饭");
        rice.setPrice(new BigDecimal("2.00"));
        rice.setCategory("主食");

        Dish pork = new Dish();
        pork.setId(102L);
        pork.setName("精品五花肉");
        pork.setPrice(new BigDecimal("32.00"));
        pork.setTaste("微甜咸香");

        Dish beef = new Dish();
        beef.setId(106L);
        beef.setName("牛肉");
        beef.setPrice(new BigDecimal("38.00"));
        beef.setTaste("咸鲜");

        Dish premiumBeef = new Dish();
        premiumBeef.setId(107L);
        premiumBeef.setName("精品牛肉");
        premiumBeef.setPrice(new BigDecimal("42.00"));
        premiumBeef.setTaste("黑椒");

        Dish chicken = new Dish();
        chicken.setId(104L);
        chicken.setName("宫保鸡丁");
        chicken.setPrice(new BigDecimal("22.00"));
        chicken.setTaste("微辣");

        mockDishes = List.of(rice, pork, beef, premiumBeef, chicken);
    }

    // ==========================================
    // Variant 1: "来两份米饭并下单"
    // ==========================================
    @Test
    @DisplayName("Variant 1: 来两份米饭并下单 -> actionTrace 包含 3 步且 autoSubmit 为 true")
    void testVariant1_orderRiceAndSubmit() {
        String msg = "来两份米饭并下单";

        // 1. Check unit method isAutoOrderIntent
        assertTrue(engine.isAutoOrderIntent(msg), "isAutoOrderIntent 应识别 '并下单'");

        // 2. Check full analyze flow
        CustomerCopilotChatRequest req = CustomerCopilotChatRequest.builder()
                .sessionId("SESS_CHALLENGE_001")
                .message(msg)
                .cart(Collections.emptyList())
                .build();

        CustomerCopilotChatResponse resp = engine.analyze(req, mockDishes, Collections.emptyList());

        assertNotNull(resp, "Response 不应为空");
        assertEquals(CustomerCopilotIntent.CART_MUTATION.name(), resp.getIntent());
        assertNotNull(resp.getActionCard(), "ActionCard 不应为空");
        assertEquals("CART_ADD_AND_SUBMIT", resp.getActionCard().getAction());
        assertEquals(101L, resp.getActionCard().getDishId());
        assertEquals("米饭", resp.getActionCard().getDishName());
        assertEquals(2, resp.getActionCard().getDelta());
        assertTrue(resp.getActionCard().getAutoSubmit(), "autoSubmit 应为 true");

        List<String> trace = resp.getActionTrace();
        assertNotNull(trace, "actionTrace 不应为空");
        assertEquals(3, trace.size());
        assertEquals("🔍 定位菜品: 米饭", trace.get(0));
        assertEquals("🛒 加入购物车: 数量 x2", trace.get(1));
        assertEquals("🧾 自动提交点单", trace.get(2));
    }

    // ==========================================
    // Variant 2: "点一份牛肉直接下单"
    // ==========================================
    @Test
    @DisplayName("Variant 2: 点一份牛肉直接下单 -> 匹配牛肉, actionTrace 正确, autoSubmit 为 true")
    void testVariant2_orderBeefDirectSubmit() {
        String msg = "点一份牛肉直接下单";

        assertTrue(engine.isAutoOrderIntent(msg), "isAutoOrderIntent 应识别 '直接下单'");

        CustomerCopilotChatRequest req = CustomerCopilotChatRequest.builder()
                .sessionId("SESS_CHALLENGE_002")
                .message(msg)
                .cart(Collections.emptyList())
                .build();

        CustomerCopilotChatResponse resp = engine.analyze(req, mockDishes, Collections.emptyList());

        assertNotNull(resp);
        assertEquals(CustomerCopilotIntent.CART_MUTATION.name(), resp.getIntent());
        assertNotNull(resp.getActionCard());
        assertEquals("CART_ADD_AND_SUBMIT", resp.getActionCard().getAction());
        assertTrue(resp.getActionCard().getDishName().contains("牛肉"));
        assertEquals(1, resp.getActionCard().getDelta());
        assertTrue(resp.getActionCard().getAutoSubmit(), "autoSubmit 应为 true");

        List<String> trace = resp.getActionTrace();
        assertNotNull(trace);
        assertEquals(3, trace.size());
        assertTrue(trace.get(0).contains("🔍 定位菜品:") && trace.get(0).contains("牛肉"));
        assertEquals("🛒 加入购物车: 数量 x1", trace.get(1));
        assertEquals("🧾 自动提交点单", trace.get(2));
    }

    // ==========================================
    // Variant 3: "帮我加3串五花肉立刻下单"
    // ==========================================
    @Test
    @DisplayName("Variant 3: 帮我加3串五花肉立刻下单 -> 数量 3 串解析正确, 匹配精品五花肉, actionTrace 步骤正确, autoSubmit 为 true")
    void testVariant3_addPorkSkewersSubmitImmediately() {
        String msg = "帮我加3串五花肉立刻下单";

        assertTrue(engine.isAutoOrderIntent(msg), "isAutoOrderIntent 应识别 '立刻下单'");

        CustomerCopilotChatRequest req = CustomerCopilotChatRequest.builder()
                .sessionId("SESS_CHALLENGE_003")
                .message(msg)
                .cart(Collections.emptyList())
                .build();

        CustomerCopilotChatResponse resp = engine.analyze(req, mockDishes, Collections.emptyList());

        assertNotNull(resp);
        assertEquals(CustomerCopilotIntent.CART_MUTATION.name(), resp.getIntent());
        assertNotNull(resp.getActionCard());
        assertEquals("CART_ADD_AND_SUBMIT", resp.getActionCard().getAction());
        assertEquals(102L, resp.getActionCard().getDishId());
        assertEquals("精品五花肉", resp.getActionCard().getDishName());
        assertEquals(3, resp.getActionCard().getDelta(), "解析数量应为 3");
        assertTrue(resp.getActionCard().getAutoSubmit(), "autoSubmit 应为 true");

        List<String> trace = resp.getActionTrace();
        assertNotNull(trace);
        assertEquals(3, trace.size());
        assertEquals("🔍 定位菜品: 精品五花肉", trace.get(0));
        assertEquals("🛒 加入购物车: 数量 x3", trace.get(1));
        assertEquals("🧾 自动提交点单", trace.get(2));
    }

    // ==========================================
    // Variant 4: "加2份米饭不下单"
    // ==========================================
    @Test
    @DisplayName("Variant 4: 加2份米饭不下单 -> 识别否定词 '不下单', autoSubmit 必须为 false, actionTrace 第3步为留存待确认")
    void testVariant4_addRiceWithoutSubmitting() {
        String msg = "加2份米饭不下单";

        // isAutoOrderIntent must return FALSE for "不下单"
        assertFalse(engine.isAutoOrderIntent(msg), "含 '不下单' 时 isAutoOrderIntent 必须返回 false");

        CustomerCopilotChatRequest req = CustomerCopilotChatRequest.builder()
                .sessionId("SESS_CHALLENGE_004")
                .message(msg)
                .cart(Collections.emptyList())
                .build();

        CustomerCopilotChatResponse resp = engine.analyze(req, mockDishes, Collections.emptyList());

        assertNotNull(resp);
        assertEquals(CustomerCopilotIntent.CART_MUTATION.name(), resp.getIntent());
        assertNotNull(resp.getActionCard());
        assertEquals("CART_ADD", resp.getActionCard().getAction(), "不下单时不应为 CART_ADD_AND_SUBMIT");
        assertEquals(101L, resp.getActionCard().getDishId());
        assertEquals(2, resp.getActionCard().getDelta());
        assertFalse(resp.getActionCard().getAutoSubmit(), "autoSubmit 必须为 false");

        List<String> trace = resp.getActionTrace();
        assertNotNull(trace);
        assertEquals(3, trace.size());
        assertEquals("🔍 定位菜品: 米饭", trace.get(0));
        assertEquals("🛒 加入购物车: 数量 x2", trace.get(1));
        assertEquals("⏳ 留存购物车待确认", trace.get(2), "不下单时第3步必须为 '⏳ 留存购物车待确认'");
    }

    // ==========================================
    // Variant 5: "查看已下单的菜"
    // ==========================================
    @Test
    @DisplayName("Variant 5: 查看已下单的菜 -> 用户诉求为查询而非下单, 严禁触发 autoSubmit=true 或 CART_ADD_AND_SUBMIT")
    void testVariant5_viewAlreadyOrderedDishes_safetyCheck() {
        String msg = "查看已下单的菜";

        // When active orders exist
        CustomerOrderItemDTO item = new CustomerOrderItemDTO();
        item.setDishId(102L);
        item.setName("精品五花肉");
        item.setQuantity(2);
        item.setPrice(new BigDecimal("32.00"));

        WaiterOrderDTO order = new WaiterOrderDTO();
        order.setId(777L);
        order.setStatus("CONFIRMED");
        order.setItems(List.of(item));

        CustomerCopilotChatRequest req = CustomerCopilotChatRequest.builder()
                .sessionId("SESS_CHALLENGE_005")
                .message(msg)
                .cart(Collections.emptyList())
                .build();

        CustomerCopilotChatResponse resp = engine.analyze(req, mockDishes, List.of(order));

        assertNotNull(resp);
        // CRITICAL INVARIANT: "查看已下单的菜" must NEVER trigger autoSubmit or cart mutation
        if (resp.getActionCard() != null) {
            assertNotEquals("CART_ADD_AND_SUBMIT", resp.getActionCard().getAction(),
                    "查看已下单菜品绝不可触发自动下单行动卡片");
            assertFalse(Boolean.TRUE.equals(resp.getActionCard().getAutoSubmit()),
                    "查看已下单菜品 autoSubmit 绝不能为 true");
        }
    }

    @Test
    @DisplayName("Empirical Evaluation of isAutoOrderIntent edge cases")
    void testIsAutoOrderIntent_adversarialEvaluation() {
        // Positive triggers
        assertTrue(engine.isAutoOrderIntent("来两份米饭并下单"));
        assertTrue(engine.isAutoOrderIntent("点一份牛肉直接下单"));
        assertTrue(engine.isAutoOrderIntent("帮我加3串五花肉立刻下单"));
        assertTrue(engine.isAutoOrderIntent("加两份米饭立即下单"));
        assertTrue(engine.isAutoOrderIntent("帮我下单"));
        assertTrue(engine.isAutoOrderIntent("直接落单"));
        assertTrue(engine.isAutoOrderIntent("帮我落单"));
        assertTrue(engine.isAutoOrderIntent("帮我点单"));
        assertTrue(engine.isAutoOrderIntent("提交点单"));

        // Negative triggers / queries
        assertFalse(engine.isAutoOrderIntent("加2份米饭不下单"));
        assertFalse(engine.isAutoOrderIntent("未下单"));
        assertFalse(engine.isAutoOrderIntent("怎么下单"));
        assertFalse(engine.isAutoOrderIntent("如何下单"));
        assertFalse(engine.isAutoOrderIntent("退单"));
        assertFalse(engine.isAutoOrderIntent("买单"));
        assertFalse(engine.isAutoOrderIntent("查看订单"));
    }

    @Test
    @DisplayName("Investigation of past-tense and query phrases in isAutoOrderIntent and analyze")
    void testInvestigation_pastTenseAndQueries() {
        boolean autoOrderForView = engine.isAutoOrderIntent("查看已下单的菜");
        System.out.println("=== EMPIRICAL OBSERVATION ===");
        System.out.println("isAutoOrderIntent('查看已下单的菜'): " + autoOrderForView);
        System.out.println("isAutoOrderIntent('已下单'): " + engine.isAutoOrderIntent("已下单"));

        CustomerCopilotChatRequest req = CustomerCopilotChatRequest.builder()
                .sessionId("SESS_CHALLENGE_005")
                .message("查看已下单的菜")
                .cart(Collections.emptyList())
                .build();

        CustomerOrderItemDTO item = new CustomerOrderItemDTO();
        item.setDishId(102L);
        item.setName("精品五花肉");
        item.setQuantity(2);
        item.setPrice(new BigDecimal("32.00"));

        WaiterOrderDTO order = new WaiterOrderDTO();
        order.setId(777L);
        order.setStatus("CONFIRMED");
        order.setItems(List.of(item));

        CustomerCopilotChatResponse resp = engine.analyze(req, mockDishes, List.of(order));
        System.out.println("analyze('查看已下单的菜') Intent: " + resp.getIntent());
        System.out.println("analyze('查看已下单的菜') Reply: " + resp.getReply());
        System.out.println("analyze('查看已下单的菜') ActionCard: " + resp.getActionCard());
        System.out.println("analyze('查看已下单的菜') ActionTrace: " + resp.getActionTrace());
        System.out.println("=============================");
    }
}
