package com.example.foodrecommend.engine;

import com.example.foodrecommend.config.AiModelConfig;
import com.example.foodrecommend.dto.CustomerOrderItemDTO;
import com.example.foodrecommend.dto.WaiterOrderDTO;
import com.example.foodrecommend.dto.copilot.*;
import com.example.foodrecommend.entity.Dish;
import com.fasterxml.jackson.databind.ObjectMapper;
import okhttp3.OkHttpClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AgentB1CustomerCopilotEngineTest {

    private AgentB1CustomerCopilotEngine engine;
    private List<Dish> mockDishes;

    @BeforeEach
    void setUp() {
        AiModelConfig config = new AiModelConfig();
        OkHttpClient httpClient = new OkHttpClient();
        engine = new AgentB1CustomerCopilotEngine(config, httpClient);

        Dish pork = new Dish();
        pork.setId(102L);
        pork.setName("精品五花肉");
        pork.setPrice(new BigDecimal("32.00"));
        pork.setTaste("微甜咸香");
        pork.setCalories(450);

        Dish tea = new Dish();
        tea.setId(103L);
        tea.setName("冰摇柠檬茶");
        tea.setPrice(new BigDecimal("15.00"));
        tea.setCategory("冷饮");

        Dish chicken1 = new Dish();
        chicken1.setId(104L);
        chicken1.setName("宫保鸡丁");
        chicken1.setPrice(new BigDecimal("22.00"));
        chicken1.setTaste("微辣");

        Dish chicken2 = new Dish();
        chicken2.setId(105L);
        chicken2.setName("辣子鸡");
        chicken2.setPrice(new BigDecimal("38.00"));
        chicken2.setTaste("麻辣");

        mockDishes = List.of(pork, tea, chicken1, chicken2);
    }

    @Test
    @DisplayName("用户指令：帮我减5份五花肉 -> 触发 CART_MUTATION 并生成 delta=-5 的 Action Preview Card")
    void testReducePorkQuantity() {
        CustomerCartItemDTO cartItem = CustomerCartItemDTO.builder()
                .dishId(102L)
                .name("精品五花肉")
                .price(new BigDecimal("32.00"))
                .quantity(8)
                .build();

        CustomerCopilotChatRequest request = CustomerCopilotChatRequest.builder()
                .sessionId("SESS_001")
                .message("10多个人点菜点多了，帮我减5份五花肉")
                .cart(List.of(cartItem))
                .build();

        CustomerCopilotChatResponse response = engine.analyze(request, mockDishes, Collections.emptyList());

        assertNotNull(response);
        assertEquals(CustomerCopilotIntent.CART_MUTATION.name(), response.getIntent());
        assertNotNull(response.getActionCard());
        assertEquals("CART_UPDATE", response.getActionCard().getAction());
        assertEquals(102L, response.getActionCard().getDishId());
        assertEquals(-5, response.getActionCard().getDelta());
        assertEquals(8, response.getActionCard().getCurrentQty());
        assertEquals(3, response.getActionCard().getTargetQty());
        assertTrue(response.getActionCard().getRequireConfirm());
    }

    @Test
    @DisplayName("越界问题：我想买一张飞机票 -> 识别为 OUT_OF_BOUNDS 并友好拒答/追问")
    void testOutOfBoundsIntent() {
        CustomerCopilotChatRequest request = CustomerCopilotChatRequest.builder()
                .sessionId("SESS_002")
                .message("我想买一张去北京的飞机票")
                .cart(Collections.emptyList())
                .build();

        CustomerCopilotChatResponse response = engine.analyze(request, mockDishes, Collections.emptyList());

        assertNotNull(response);
        assertEquals(CustomerCopilotIntent.OUT_OF_SCOPE_FALLBACK.name(), response.getIntent());
        assertNull(response.getActionCard());
        assertNotNull(response.getReply());
        assertTrue(response.getReply().contains("餐厅点餐助手") || response.getReply().contains("点餐"));
    }

    @Test
    @DisplayName("后厨防卫：已提交后厨的菜品不可直接修改购物车，拦截为 DISH_RETURN_REQUEST 并呼叫服务员")
    void testSubmittedOrderGuard() {
        CustomerOrderItemDTO kitchenItem = new CustomerOrderItemDTO();
        kitchenItem.setDishId(102L);
        kitchenItem.setName("精品五花肉");
        kitchenItem.setQuantity(2);
        kitchenItem.setPrice(new BigDecimal("32.00"));

        WaiterOrderDTO order = new WaiterOrderDTO();
        order.setId(888L);
        order.setStatus("CONFIRMED"); // 后厨制作中
        order.setItems(List.of(kitchenItem));

        CustomerCopilotChatRequest request = CustomerCopilotChatRequest.builder()
                .sessionId("SESS_003")
                .message("刚刚点的五花肉不要了，退一份")
                .cart(Collections.emptyList())
                .build();

        CustomerCopilotChatResponse response = engine.analyze(request, mockDishes, List.of(order));

        assertNotNull(response);
        assertEquals(CustomerCopilotIntent.SUBMITTED_ORDER_GUARD.name(), response.getIntent());
        assertNotNull(response.getActionCard());
        assertEquals("DISH_RETURN_REQUEST", response.getActionCard().getAction());
        assertEquals(888L, response.getActionCard().getOrderId());
        assertEquals("CONFIRMED", response.getActionCard().getOrderStatus());
        assertEquals(-1, response.getActionCard().getDelta());
    }

    @Test
    @DisplayName("模糊指令：点冰摇柠檬茶未说冷热 -> 触发 CLARIFICATION_NEEDED 多轮澄清")
    void testClarificationNeededForTemperature() {
        CustomerCopilotChatRequest request = CustomerCopilotChatRequest.builder()
                .sessionId("SESS_004")
                .message("来一份冰摇柠檬茶")
                .cart(Collections.emptyList())
                .build();

        CustomerCopilotChatResponse response = engine.analyze(request, mockDishes, Collections.emptyList());

        assertNotNull(response);
        assertEquals(CustomerCopilotIntent.CLARIFICATION_NEEDED.name(), response.getIntent());
        assertNotNull(response.getClarificationContext());
        assertEquals("TEMPERATURE", response.getClarificationContext().getMissingSlot());
        assertNotNull(response.getClarificationOptions());
        assertTrue(response.getClarificationOptions().contains("正常冰") || response.getClarificationOptions().contains("去冰"));
    }

    @Test
    @DisplayName("购物车状态查询：查看购物车明细与总价 -> CART_QUERY")
    void testCartQuery() {
        CustomerCartItemDTO cartItem = CustomerCartItemDTO.builder()
                .dishId(102L)
                .name("精品五花肉")
                .price(new BigDecimal("32.00"))
                .quantity(2)
                .build();

        CustomerCopilotChatRequest request = CustomerCopilotChatRequest.builder()
                .sessionId("SESS_005")
                .message("查看我的购物车明细，现在一共多少钱")
                .cart(List.of(cartItem))
                .build();

        CustomerCopilotChatResponse response = engine.analyze(request, mockDishes, Collections.emptyList());

        assertNotNull(response);
        assertEquals(CustomerCopilotIntent.CART_QUERY.name(), response.getIntent());
        assertTrue(response.getReply().contains("精品五花肉"));
        assertTrue(response.getReply().contains("64.00"));
    }

    @Test
    @DisplayName("单品信息与价格咨询：五花肉多少钱一盘 -> DISH_INQUIRY")
    void testDishInquiry() {
        CustomerCopilotChatRequest request = CustomerCopilotChatRequest.builder()
                .sessionId("SESS_006")
                .message("精品五花肉多少钱一盘，热量高吗")
                .cart(Collections.emptyList())
                .build();

        CustomerCopilotChatResponse response = engine.analyze(request, mockDishes, Collections.emptyList());

        assertNotNull(response);
        assertEquals(CustomerCopilotIntent.DISH_INQUIRY.name(), response.getIntent());
        assertTrue(response.getReply().contains("精品五花肉"));
        assertTrue(response.getReply().contains("32.00"));
        assertTrue(response.getReply().contains("450"));
    }

    @Test
    @DisplayName("后厨出餐制作进度查询：菜做好了吗催一下 -> ORDER_STATUS_QUERY")
    void testOrderStatusQuery() {
        CustomerOrderItemDTO kitchenItem = new CustomerOrderItemDTO();
        kitchenItem.setDishId(102L);
        kitchenItem.setName("精品五花肉");
        kitchenItem.setQuantity(1);

        WaiterOrderDTO order = new WaiterOrderDTO();
        order.setId(999L);
        order.setStatus("CONFIRMED");
        order.setItems(List.of(kitchenItem));

        CustomerCopilotChatRequest request = CustomerCopilotChatRequest.builder()
                .sessionId("SESS_007")
                .tableNumber("A01")
                .message("催一下菜，后厨做好了吗？快点上菜")
                .cart(Collections.emptyList())
                .build();

        CustomerCopilotChatResponse response = engine.analyze(request, mockDishes, List.of(order));

        assertNotNull(response);
        assertEquals(CustomerCopilotIntent.ORDER_STATUS_QUERY.name(), response.getIntent());
        assertTrue(response.getReply().contains("A01"));
        assertTrue(response.getReply().contains("后厨制作中"));
    }

    @Test
    @DisplayName("结账买单意图：我要买单 -> CHECKOUT_QUERY")
    void testCheckoutQuery() {
        CustomerCopilotChatRequest request = CustomerCopilotChatRequest.builder()
                .sessionId("SESS_008")
                .message("我们吃好了，我要买单结账")
                .cart(Collections.emptyList())
                .build();

        CustomerCopilotChatResponse response = engine.analyze(request, mockDishes, Collections.emptyList());

        assertNotNull(response);
        assertEquals(CustomerCopilotIntent.CHECKOUT_QUERY.name(), response.getIntent());
        assertTrue(response.getReply().contains("买单") || response.getReply().contains("结算"));
    }

    @Test
    @DisplayName("店内服务呼叫：请帮我们加水拿纸巾 -> SERVICE_ASSISTANCE")
    void testServiceAssistance() {
        CustomerCopilotChatRequest request = CustomerCopilotChatRequest.builder()
                .sessionId("SESS_009")
                .tableNumber("A03")
                .message("服务员，麻烦加水并拿几张纸巾")
                .cart(Collections.emptyList())
                .build();

        CustomerCopilotChatResponse response = engine.analyze(request, mockDishes, Collections.emptyList());

        assertNotNull(response);
        assertEquals(CustomerCopilotIntent.SERVICE_ASSISTANCE.name(), response.getIntent());
        assertTrue(response.getReply().contains("服务员") || response.getReply().contains("纸巾"));
    }

    @Test
    @DisplayName("顾客用餐评价意图：我要评价菜品 -> REVIEW_FEEDBACK")
    void testReviewFeedback() {
        CustomerCopilotChatRequest request = CustomerCopilotChatRequest.builder()
                .sessionId("SESS_010")
                .message("菜品味道很好吃，我要评价")
                .cart(Collections.emptyList())
                .build();

        CustomerCopilotChatResponse response = engine.analyze(request, mockDishes, Collections.emptyList());

        assertNotNull(response);
        assertEquals(CustomerCopilotIntent.REVIEW_FEEDBACK.name(), response.getIntent());
        assertTrue(response.getReply().contains("反馈") || response.getReply().contains("评价"));
    }

    @Test
    @DisplayName("模糊粗粒度菜品歧义：来份鸡 -> 触发多轮澄清 CLARIFICATION_NEEDED 并在选项中提供宫保鸡丁与辣子鸡")
    void testAmbiguousDishChoiceClarification() {
        CustomerCopilotChatRequest request = CustomerCopilotChatRequest.builder()
                .sessionId("SESS_011")
                .message("来份鸡")
                .cart(Collections.emptyList())
                .build();

        CustomerCopilotChatResponse response = engine.analyze(request, mockDishes, Collections.emptyList());

        assertNotNull(response);
        assertEquals(CustomerCopilotIntent.CLARIFICATION_NEEDED.name(), response.getIntent());
        assertEquals("DISH_CHOICE", response.getClarificationContext().getMissingSlot());
        assertTrue(response.getClarificationOptions().contains("宫保鸡丁"));
        assertTrue(response.getClarificationOptions().contains("辣子鸡"));
    }

    @Test
    @DisplayName("减菜校验：减少未点选菜品 -> 返回礼貌提示并附带建议，严禁生成虚假加/减0份卡片")
    void testReduceDishNotPresentInCartOrOrders_returnsPoliteNoticeWithoutActionCard() {
        CustomerCopilotChatRequest request = CustomerCopilotChatRequest.builder()
                .sessionId("SESS_012")
                .message("帮我减5份五花肉")
                .cart(Collections.emptyList())
                .build();

        CustomerCopilotChatResponse response = engine.analyze(request, mockDishes, Collections.emptyList());

        assertNotNull(response);
        assertEquals(CustomerCopilotIntent.CART_MUTATION.name(), response.getIntent());
        assertNull(response.getActionCard(), "未点选菜品严禁生成行动卡片");
        assertNotNull(response.getReply());
        assertTrue(response.getReply().contains("您当前暂未点选【精品五花肉】，请确认菜品名称~"));
        assertNotNull(response.getSuggestionChips());
        assertFalse(response.getSuggestionChips().isEmpty());
    }

    @Test
    @DisplayName("减菜校验：减少非菜单菜品 -> 提取候选菜品名并返回礼貌未点选提示")
    void testReduceOffMenuDishNotPresent_returnsPoliteNoticeWithoutActionCard() {
        CustomerCopilotChatRequest request = CustomerCopilotChatRequest.builder()
                .sessionId("SESS_013")
                .message("减1份北京烤鸭")
                .cart(Collections.emptyList())
                .build();

        CustomerCopilotChatResponse response = engine.analyze(request, mockDishes, Collections.emptyList());

        assertNotNull(response);
        assertEquals(CustomerCopilotIntent.CART_MUTATION.name(), response.getIntent());
        assertNull(response.getActionCard());
        assertNotNull(response.getReply());
        assertTrue(response.getReply().contains("您当前暂未点选【北京烤鸭】，请确认菜品名称~"));
    }

    @Test
    @DisplayName("加菜流程：点选在售菜品 -> 生成 CART_ADD 行动卡片且 delta>0")
    void testAddDish_generatesCartAddActionCard() {
        CustomerCopilotChatRequest request = CustomerCopilotChatRequest.builder()
                .sessionId("SESS_014")
                .message("帮我加2份宫保鸡丁")
                .cart(Collections.emptyList())
                .build();

        CustomerCopilotChatResponse response = engine.analyze(request, mockDishes, Collections.emptyList());

        assertNotNull(response);
        assertEquals(CustomerCopilotIntent.CART_MUTATION.name(), response.getIntent());
        assertNotNull(response.getActionCard());
        assertEquals("CART_ADD", response.getActionCard().getAction());
        assertEquals(104L, response.getActionCard().getDishId());
        assertEquals("宫保鸡丁", response.getActionCard().getDishName());
        assertEquals(2, response.getActionCard().getDelta());
        assertEquals(0, response.getActionCard().getCurrentQty());
        assertEquals(2, response.getActionCard().getTargetQty());
        assertTrue(response.getActionCard().getConfirmText().contains("确认加2份"));
        assertTrue(response.getReply().contains("宫保鸡丁"));
    }

    @Test
    @DisplayName("加菜流程：点选非在售菜品 -> 礼貌回复未提供并推荐招牌菜")
    void testAddOffMenuDish_returnsPoliteDecline() {
        CustomerCopilotChatRequest request = CustomerCopilotChatRequest.builder()
                .sessionId("SESS_015")
                .message("来一份北京烤鸭")
                .cart(Collections.emptyList())
                .build();

        CustomerCopilotChatResponse response = engine.analyze(request, mockDishes, Collections.emptyList());

        assertNotNull(response);
        assertNull(response.getActionCard());
        assertNotNull(response.getReply());
        assertTrue(response.getReply().contains("本店暂未提供【北京烤鸭】，您可以看看我们的招牌菜~"));
    }

    @Test
    @DisplayName("反序列化别名：CustomerCartItemDTO 支持 dishName 与 name 互相兼容")
    void testCustomerCartItemDTOJsonAlias_deserializesDishName() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        String json = "{\"dishId\":102,\"dishName\":\"精品五花肉\",\"price\":32.00,\"quantity\":2}";
        CustomerCartItemDTO dto = mapper.readValue(json, CustomerCartItemDTO.class);

        assertNotNull(dto);
        assertEquals(102L, dto.getDishId());
        assertEquals("精品五花肉", dto.getName());
        assertEquals(new BigDecimal("32.00"), dto.getPrice());
        assertEquals(2, dto.getQuantity());
    }

    @Test
    @DisplayName("LLM 结构化抽取解析：支持 CART_UPDATE、CART_ADD 与 DISH_RETURN_REQUEST 卡片生成")
    void testLlmActionResponse_handlesCartMutationAndReturn() {
        CustomerCopilotChatRequest request = CustomerCopilotChatRequest.builder()
                .sessionId("SESS_016")
                .message("帮我减1份五花肉")
                .cart(List.of(CustomerCartItemDTO.builder().dishId(102L).name("精品五花肉").quantity(3).price(new BigDecimal("32.00")).build()))
                .build();

        // 1. 购物车存在菜品 -> CART_UPDATE 卡片
        CustomerCopilotChatResponse resp1 = engine.buildLlmActionResponse(
                "CART_MUTATION", "准备为您减少五花肉", "精品五花肉", -1, request, mockDishes, Collections.emptyList());
        assertNotNull(resp1);
        assertNotNull(resp1.getActionCard());
        assertEquals("CART_UPDATE", resp1.getActionCard().getAction());
        assertEquals(-1, resp1.getActionCard().getDelta());

        // 2. 购物车与后厨均不存在 -> 礼貌提示，actionCard 为 null
        CustomerCopilotChatRequest emptyCartRequest = CustomerCopilotChatRequest.builder()
                .sessionId("SESS_017")
                .message("帮我减1份五花肉")
                .cart(Collections.emptyList())
                .build();
        CustomerCopilotChatResponse resp2 = engine.buildLlmActionResponse(
                "CART_MUTATION", null, "精品五花肉", -1, emptyCartRequest, mockDishes, Collections.emptyList());
        assertNotNull(resp2);
        assertNull(resp2.getActionCard());
        assertTrue(resp2.getReply().contains("您当前暂未点选【精品五花肉】，请确认菜品名称~"));

        // 3. 已提交后厨订单中存在 -> DISH_RETURN_REQUEST 卡片
        CustomerOrderItemDTO kitchenItem = new CustomerOrderItemDTO();
        kitchenItem.setDishId(102L);
        kitchenItem.setName("精品五花肉");
        kitchenItem.setQuantity(2);
        kitchenItem.setPrice(new BigDecimal("32.00"));
        WaiterOrderDTO activeOrder = new WaiterOrderDTO();
        activeOrder.setId(777L);
        activeOrder.setStatus("CONFIRMED");
        activeOrder.setItems(List.of(kitchenItem));

        CustomerCopilotChatResponse resp3 = engine.buildLlmActionResponse(
                "CART_MUTATION", null, "精品五花肉", -1, emptyCartRequest, mockDishes, List.of(activeOrder));
        assertNotNull(resp3);
        assertNotNull(resp3.getActionCard());
        assertEquals("DISH_RETURN_REQUEST", resp3.getActionCard().getAction());
        assertEquals(777L, resp3.getActionCard().getOrderId());

        // 4. 加菜 -> CART_ADD 卡片
        CustomerCopilotChatResponse resp4 = engine.buildLlmActionResponse(
                "CART_MUTATION", null, "宫保鸡丁", 2, emptyCartRequest, mockDishes, Collections.emptyList());
        assertNotNull(resp4);
        assertNotNull(resp4.getActionCard());
        assertEquals("CART_ADD", resp4.getActionCard().getAction());
        assertEquals(2, resp4.getActionCard().getDelta());
        assertNotNull(resp4.getActionTrace());
        assertEquals("🔍 定位菜品: 宫保鸡丁", resp4.getActionTrace().get(0));
        assertEquals("🛒 加入购物车: 数量 x2", resp4.getActionTrace().get(1));
        assertEquals("⏳ 留存购物车待确认", resp4.getActionTrace().get(2));
        assertFalse(resp4.getActionCard().getAutoSubmit());
    }

    @Test
    @DisplayName("普通加菜指令：加2份精品五花肉 -> 生成 actionTrace (🔍 定位菜品 -> 🛒 加入购物车 -> ⏳ 留存购物车待确认) 且 autoSubmit=false")
    void testNormalDishAddition_generatesActionTraceAndRetainsCartAdd() {
        CustomerCopilotChatRequest request = CustomerCopilotChatRequest.builder()
                .sessionId("SESS_TRACE_001")
                .message("加2份精品五花肉")
                .cart(Collections.emptyList())
                .build();

        CustomerCopilotChatResponse response = engine.analyze(request, mockDishes, Collections.emptyList());

        assertNotNull(response);
        assertEquals(CustomerCopilotIntent.CART_MUTATION.name(), response.getIntent());
        assertNotNull(response.getActionCard());
        assertEquals("CART_ADD", response.getActionCard().getAction());
        assertEquals(102L, response.getActionCard().getDishId());
        assertEquals("精品五花肉", response.getActionCard().getDishName());
        assertEquals(2, response.getActionCard().getDelta());
        assertFalse(response.getActionCard().getAutoSubmit());

        List<String> trace = response.getActionTrace();
        assertNotNull(trace, "执行步骤跟踪列表不可为空");
        assertEquals(3, trace.size());
        assertEquals("🔍 定位菜品: 精品五花肉", trace.get(0));
        assertEquals("🛒 加入购物车: 数量 x2", trace.get(1));
        assertEquals("⏳ 留存购物车待确认", trace.get(2));
    }

    @Test
    @DisplayName("自动下单指令：加2份精品五花肉并下单 -> 生成 actionTrace (🔍 定位菜品 -> 🛒 加入购物车 -> 🧾 自动提交点单) 且 autoSubmit=true")
    void testAutoOrderDishAddition_generatesActionTraceAndSetsAutoSubmit() {
        CustomerCopilotChatRequest request = CustomerCopilotChatRequest.builder()
                .sessionId("SESS_TRACE_002")
                .message("加2份精品五花肉并下单")
                .cart(Collections.emptyList())
                .build();

        CustomerCopilotChatResponse response = engine.analyze(request, mockDishes, Collections.emptyList());

        assertNotNull(response);
        assertEquals(CustomerCopilotIntent.CART_MUTATION.name(), response.getIntent());
        assertNotNull(response.getActionCard());
        assertEquals("CART_ADD_AND_SUBMIT", response.getActionCard().getAction());
        assertEquals(102L, response.getActionCard().getDishId());
        assertEquals("精品五花肉", response.getActionCard().getDishName());
        assertEquals(2, response.getActionCard().getDelta());
        assertTrue(response.getActionCard().getAutoSubmit());

        List<String> trace = response.getActionTrace();
        assertNotNull(trace, "执行步骤跟踪列表不可为空");
        assertEquals(3, trace.size());
        assertEquals("🔍 定位菜品: 精品五花肉", trace.get(0));
        assertEquals("🛒 加入购物车: 数量 x2", trace.get(1));
        assertEquals("🧾 自动提交点单", trace.get(2));
    }

    @Test
    @DisplayName("自动下单变体指令：直接下单与下单短语测试")
    void testAutoOrderDishAdditionVariants() {
        // 变体 1: 来2份宫保鸡丁直接下单
        CustomerCopilotChatRequest req1 = CustomerCopilotChatRequest.builder()
                .sessionId("SESS_TRACE_003")
                .message("来2份宫保鸡丁直接下单")
                .cart(Collections.emptyList())
                .build();
        CustomerCopilotChatResponse resp1 = engine.analyze(req1, mockDishes, Collections.emptyList());
        assertNotNull(resp1);
        assertNotNull(resp1.getActionCard());
        assertTrue(resp1.getActionCard().getAutoSubmit());
        assertEquals("CART_ADD_AND_SUBMIT", resp1.getActionCard().getAction());
        assertEquals(List.of("🔍 定位菜品: 宫保鸡丁", "🛒 加入购物车: 数量 x2", "🧾 自动提交点单"), resp1.getActionTrace());

        // 变体 2: 点1份辣子鸡下单
        CustomerCopilotChatRequest req2 = CustomerCopilotChatRequest.builder()
                .sessionId("SESS_TRACE_004")
                .message("点1份辣子鸡下单")
                .cart(Collections.emptyList())
                .build();
        CustomerCopilotChatResponse resp2 = engine.analyze(req2, mockDishes, Collections.emptyList());
        assertNotNull(resp2);
        assertNotNull(resp2.getActionCard());
        assertTrue(resp2.getActionCard().getAutoSubmit());
        assertEquals("CART_ADD_AND_SUBMIT", resp2.getActionCard().getAction());
        assertEquals(List.of("🔍 定位菜品: 辣子鸡", "🛒 加入购物车: 数量 x1", "🧾 自动提交点单"), resp2.getActionTrace());
    }

    @Test
    @DisplayName("LLM 路径加菜自动下单支持：buildLlmActionResponse 生成 autoSubmit=true 与 actionTrace")
    void testLlmActionResponse_autoSubmitOrder() {
        CustomerCopilotChatRequest request = CustomerCopilotChatRequest.builder()
                .sessionId("SESS_TRACE_005")
                .message("点2份精品五花肉并下单")
                .cart(Collections.emptyList())
                .build();

        CustomerCopilotChatResponse resp = engine.buildLlmActionResponse(
                "CART_MUTATION", null, "精品五花肉", 2, request, mockDishes, Collections.emptyList());
        assertNotNull(resp);
        assertNotNull(resp.getActionCard());
        assertTrue(resp.getActionCard().getAutoSubmit());
        assertEquals("CART_ADD_AND_SUBMIT", resp.getActionCard().getAction());
        assertEquals(List.of("🔍 定位菜品: 精品五花肉", "🛒 加入购物车: 数量 x2", "🧾 自动提交点单"), resp.getActionTrace());
    }

    @Test
    @DisplayName("用户口味诉求：帮我点两份辣一点的、酸一点的、实惠一点的菜，三个人吃 -> 智能推荐在售酸辣实惠菜品，杜绝未提供报错")
    void testRecommendationForSourSpicyAffordableThreePeople() {
        Dish suancaiyu = new Dish();
        suancaiyu.setId(201L);
        suancaiyu.setName("酸菜鱼");
        suancaiyu.setPrice(new BigDecimal("42.00"));
        suancaiyu.setTaste("酸辣");
        suancaiyu.setCategory("川湘菜");

        Dish yuxiang = new Dish();
        yuxiang.setId(202L);
        yuxiang.setName("鱼香肉丝");
        yuxiang.setPrice(new BigDecimal("20.00"));
        yuxiang.setTaste("酸甜微辣");
        yuxiang.setCategory("家常菜");

        Dish gongbao = new Dish();
        gongbao.setId(203L);
        gongbao.setName("宫保鸡丁");
        gongbao.setPrice(new BigDecimal("22.00"));
        gongbao.setTaste("微辣");
        gongbao.setCategory("家常菜");

        Dish baiqie = new Dish();
        baiqie.setId(204L);
        baiqie.setName("白切鸡");
        baiqie.setPrice(new BigDecimal("38.00"));
        baiqie.setTaste("清淡");
        baiqie.setCategory("粤菜");

        List<Dish> menu = List.of(suancaiyu, yuxiang, gongbao, baiqie);

        CustomerCopilotChatRequest req = CustomerCopilotChatRequest.builder()
                .sessionId("SESS_REC_001")
                .message("帮我点两份辣一点的、酸一点的、实惠一点的菜，三个人吃")
                .cart(Collections.emptyList())
                .build();

        CustomerCopilotChatResponse resp = engine.analyze(req, menu, Collections.emptyList());

        assertNotNull(resp);
        assertEquals(CustomerCopilotIntent.RECOMMENDATION_QUERY.name(), resp.getIntent());
        assertNotNull(resp.getRecommendationCard());
        assertFalse(resp.getReply().contains("暂未提供"));
        assertTrue(resp.getReply().contains("鱼香肉丝") || resp.getReply().contains("酸菜鱼"));
        assertFalse(resp.getRecommendationCard().getItems().isEmpty());
    }

    @Test
    @DisplayName("用户点未在售但有近似同系菜品：点红烧肉 -> 自动匹配并推荐红烧排骨")
    void testSimilarDishRecommendation() {
        Dish paigu = new Dish();
        paigu.setId(301L);
        paigu.setName("红烧排骨");
        paigu.setPrice(new BigDecimal("35.00"));
        paigu.setTaste("咸甜");
        paigu.setCategory("家常菜");

        List<Dish> menu = List.of(paigu);

        CustomerCopilotChatRequest req = CustomerCopilotChatRequest.builder()
                .sessionId("SESS_REC_002")
                .message("帮我点两份红烧肉")
                .cart(Collections.emptyList())
                .build();

        // 模拟 LLM 解析将 candidateDish 设为 "红烧肉"，进入 buildLlmActionResponse
        CustomerCopilotChatResponse resp = engine.buildLlmActionResponse(
                "CART_MUTATION", null, "红烧肉", 2, req, menu, Collections.emptyList());

        assertNotNull(resp);
        assertEquals(CustomerCopilotIntent.RECOMMENDATION_QUERY.name(), resp.getIntent());
        assertNotNull(resp.getRecommendationCard());
        assertTrue(resp.getReply().contains("红烧排骨"));
        assertEquals("红烧排骨", resp.getRecommendationCard().getItems().get(0).getName());
    }
}
