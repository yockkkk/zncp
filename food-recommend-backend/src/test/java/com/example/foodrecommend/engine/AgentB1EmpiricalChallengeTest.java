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

/**
 * Empirical Challenge Test Suite for AgentB1CustomerCopilotEngine
 */
class AgentB1EmpiricalChallengeTest {

    private AgentB1CustomerCopilotEngine engine;
    private List<Dish> mockDishes;
    private Dish porkDish;
    private Dish riceDish;
    private Dish chickenDish;

    @BeforeEach
    void setUp() {
        AiModelConfig config = new AiModelConfig();
        OkHttpClient httpClient = new OkHttpClient();
        engine = new AgentB1CustomerCopilotEngine(config, httpClient);

        porkDish = new Dish();
        porkDish.setId(102L);
        porkDish.setName("精品五花肉");
        porkDish.setPrice(new BigDecimal("32.00"));

        riceDish = new Dish();
        riceDish.setId(101L);
        riceDish.setName("米饭");
        riceDish.setPrice(new BigDecimal("2.00"));

        chickenDish = new Dish();
        chickenDish.setId(104L);
        chickenDish.setName("宫保鸡丁");
        chickenDish.setPrice(new BigDecimal("22.00"));

        mockDishes = List.of(porkDish, riceDish, chickenDish);
    }

    // ==========================================
    // 1. NON-ORDERED DISH REDUCTIONS
    // ==========================================

    @Test
    @DisplayName("Challenge 1.1: 帮我减5份五花肉 (在售但在购物车与订单中均不存在)")
    void challenge_reducePorkNotPresent() {
        CustomerCopilotChatRequest req = CustomerCopilotChatRequest.builder()
                .sessionId("CHALLENGE_001")
                .message("帮我减5份五花肉")
                .cart(Collections.emptyList())
                .build();

        CustomerCopilotChatResponse resp = engine.analyze(req, mockDishes, Collections.emptyList());

        assertNotNull(resp);
        assertEquals(CustomerCopilotIntent.CART_MUTATION.name(), resp.getIntent());
        assertNull(resp.getActionCard(), "Must NOT emit actionCard for non-ordered dish");
        assertNotNull(resp.getReply());
        assertTrue(resp.getReply().contains("您当前暂未点选【精品五花肉】，请确认菜品名称~"));
        assertNotNull(resp.getSuggestionChips());
        assertFalse(resp.getSuggestionChips().isEmpty());
    }

    @Test
    @DisplayName("Challenge 1.2: 减2份水煮鱼 (非菜单菜品且不在购物车或订单中)")
    void challenge_reduceOffMenuDish1() {
        CustomerCopilotChatRequest req = CustomerCopilotChatRequest.builder()
                .sessionId("CHALLENGE_002")
                .message("减2份水煮鱼")
                .cart(Collections.emptyList())
                .build();

        CustomerCopilotChatResponse resp = engine.analyze(req, mockDishes, Collections.emptyList());

        assertNotNull(resp);
        assertEquals(CustomerCopilotIntent.CART_MUTATION.name(), resp.getIntent());
        assertNull(resp.getActionCard(), "Must NOT emit actionCard for off-menu non-ordered dish");
        assertNotNull(resp.getReply());
        assertTrue(resp.getReply().contains("您当前暂未点选【水煮鱼】，请确认菜品名称~"));
        assertNotNull(resp.getSuggestionChips());
        assertFalse(resp.getSuggestionChips().isEmpty());
    }

    @Test
    @DisplayName("Challenge 1.3: 退一份红烧肉 (非菜单菜品且不在购物车或订单中)")
    void challenge_reduceOffMenuDish2() {
        CustomerCopilotChatRequest req = CustomerCopilotChatRequest.builder()
                .sessionId("CHALLENGE_003")
                .message("退一份红烧肉")
                .cart(Collections.emptyList())
                .build();

        CustomerCopilotChatResponse resp = engine.analyze(req, mockDishes, Collections.emptyList());

        assertNotNull(resp);
        assertEquals(CustomerCopilotIntent.CART_MUTATION.name(), resp.getIntent());
        assertNull(resp.getActionCard(), "Must NOT emit actionCard for off-menu non-ordered dish");
        assertNotNull(resp.getReply());
        assertTrue(resp.getReply().contains("您当前暂未点选【红烧肉】，请确认菜品名称~"));
        assertNotNull(resp.getSuggestionChips());
        assertFalse(resp.getSuggestionChips().isEmpty());
    }

    // ==========================================
    // 2. DISH ADDITIONS
    // ==========================================

    @Test
    @DisplayName("Challenge 2.1: 加2份米饭 -> CART_ADD card with delta=2, targetQty=2")
    void challenge_addTwoRice() {
        CustomerCopilotChatRequest req = CustomerCopilotChatRequest.builder()
                .sessionId("CHALLENGE_004")
                .message("加2份米饭")
                .cart(Collections.emptyList())
                .build();

        CustomerCopilotChatResponse resp = engine.analyze(req, mockDishes, Collections.emptyList());

        assertNotNull(resp);
        assertEquals(CustomerCopilotIntent.CART_MUTATION.name(), resp.getIntent());
        assertNotNull(resp.getActionCard());
        assertEquals("CART_ADD", resp.getActionCard().getAction());
        assertEquals(101L, resp.getActionCard().getDishId());
        assertEquals("米饭", resp.getActionCard().getDishName());
        assertEquals(2, resp.getActionCard().getDelta());
        assertEquals(0, resp.getActionCard().getCurrentQty());
        assertEquals(2, resp.getActionCard().getTargetQty());
        assertTrue(resp.getReply().contains("2 份"));
    }

    @Test
    @DisplayName("Challenge 2.2: 来一份宫保鸡丁 -> CART_ADD card with delta=1, targetQty=1")
    void challenge_addKungPaoChicken() {
        CustomerCopilotChatRequest req = CustomerCopilotChatRequest.builder()
                .sessionId("CHALLENGE_005")
                .message("来一份宫保鸡丁")
                .cart(Collections.emptyList())
                .build();

        CustomerCopilotChatResponse resp = engine.analyze(req, mockDishes, Collections.emptyList());

        assertNotNull(resp);
        assertEquals(CustomerCopilotIntent.CART_MUTATION.name(), resp.getIntent());
        assertNotNull(resp.getActionCard());
        assertEquals("CART_ADD", resp.getActionCard().getAction());
        assertEquals(104L, resp.getActionCard().getDishId());
        assertEquals("宫保鸡丁", resp.getActionCard().getDishName());
        assertEquals(1, resp.getActionCard().getDelta());
        assertEquals(0, resp.getActionCard().getCurrentQty());
        assertEquals(1, resp.getActionCard().getTargetQty());
        assertTrue(resp.getActionCard().getConfirmText().contains("确认加1份"));
    }

    @Test
    @DisplayName("Challenge 2.3: 加2份米饭 (当购物车中已有1份米饭) -> CART_ADD card with delta=2, currentQty=1, targetQty=3")
    void challenge_addRiceWhenCartAlreadyHasOne() {
        CustomerCartItemDTO existingRice = CustomerCartItemDTO.builder()
                .dishId(101L)
                .name("米饭")
                .price(new BigDecimal("2.00"))
                .quantity(1)
                .build();

        CustomerCopilotChatRequest req = CustomerCopilotChatRequest.builder()
                .sessionId("CHALLENGE_006")
                .message("加2份米饭")
                .cart(List.of(existingRice))
                .build();

        CustomerCopilotChatResponse resp = engine.analyze(req, mockDishes, Collections.emptyList());

        assertNotNull(resp);
        assertNotNull(resp.getActionCard());
        assertEquals("CART_ADD", resp.getActionCard().getAction());
        assertEquals(2, resp.getActionCard().getDelta());
        assertEquals(1, resp.getActionCard().getCurrentQty());
        assertEquals(3, resp.getActionCard().getTargetQty());
    }

    // ==========================================
    // 3. SUBMITTED KITCHEN ORDER RETURN GUARD
    // ==========================================

    @Test
    @DisplayName("Challenge 3.1: PENDING 状态已提交订单退菜 -> DISH_RETURN_REQUEST 卡片")
    void challenge_guard_pendingOrder() {
        CustomerOrderItemDTO item = new CustomerOrderItemDTO();
        item.setDishId(102L);
        item.setName("精品五花肉");
        item.setQuantity(2);
        item.setPrice(new BigDecimal("32.00"));

        WaiterOrderDTO order = new WaiterOrderDTO();
        order.setId(501L);
        order.setStatus("PENDING");
        order.setItems(List.of(item));

        CustomerCopilotChatRequest req = CustomerCopilotChatRequest.builder()
                .sessionId("CHALLENGE_007")
                .message("刚刚点的五花肉退一份")
                .cart(Collections.emptyList())
                .build();

        CustomerCopilotChatResponse resp = engine.analyze(req, mockDishes, List.of(order));

        assertNotNull(resp);
        assertEquals(CustomerCopilotIntent.SUBMITTED_ORDER_GUARD.name(), resp.getIntent());
        assertNotNull(resp.getActionCard());
        assertEquals("DISH_RETURN_REQUEST", resp.getActionCard().getAction());
        assertEquals(501L, resp.getActionCard().getOrderId());
        assertEquals("PENDING", resp.getActionCard().getOrderStatus());
        assertEquals("后厨待备菜", resp.getActionCard().getOrderStatusDesc());
        assertEquals(-1, resp.getActionCard().getDelta());
        assertEquals(new BigDecimal("32.00"), resp.getActionCard().getRefundAmount());
    }

    @Test
    @DisplayName("Challenge 3.2: CONFIRMED 状态已提交订单退菜 -> DISH_RETURN_REQUEST 卡片")
    void challenge_guard_confirmedOrder() {
        CustomerOrderItemDTO item = new CustomerOrderItemDTO();
        item.setDishId(102L);
        item.setName("精品五花肉");
        item.setQuantity(3);
        item.setPrice(new BigDecimal("32.00"));

        WaiterOrderDTO order = new WaiterOrderDTO();
        order.setId(502L);
        order.setStatus("CONFIRMED");
        order.setItems(List.of(item));

        CustomerCopilotChatRequest req = CustomerCopilotChatRequest.builder()
                .sessionId("CHALLENGE_008")
                .message("五花肉不要了退两份")
                .cart(Collections.emptyList())
                .build();

        CustomerCopilotChatResponse resp = engine.analyze(req, mockDishes, List.of(order));

        assertNotNull(resp);
        assertEquals(CustomerCopilotIntent.SUBMITTED_ORDER_GUARD.name(), resp.getIntent());
        assertNotNull(resp.getActionCard());
        assertEquals("DISH_RETURN_REQUEST", resp.getActionCard().getAction());
        assertEquals(502L, resp.getActionCard().getOrderId());
        assertEquals("CONFIRMED", resp.getActionCard().getOrderStatus());
        assertEquals("后厨制作中", resp.getActionCard().getOrderStatusDesc());
        assertEquals(-2, resp.getActionCard().getDelta());
        assertEquals(new BigDecimal("64.00"), resp.getActionCard().getRefundAmount());
    }

    @Test
    @DisplayName("Challenge 3.3: SERVED 状态已提交订单退菜 -> DISH_RETURN_REQUEST 卡片")
    void challenge_guard_servedOrder() {
        CustomerOrderItemDTO item = new CustomerOrderItemDTO();
        item.setDishId(102L);
        item.setName("精品五花肉");
        item.setQuantity(1);
        item.setPrice(new BigDecimal("32.00"));

        WaiterOrderDTO order = new WaiterOrderDTO();
        order.setId(503L);
        order.setStatus("SERVED");
        order.setItems(List.of(item));

        CustomerCopilotChatRequest req = CustomerCopilotChatRequest.builder()
                .sessionId("CHALLENGE_009")
                .message("服务员退一份五花肉")
                .cart(Collections.emptyList())
                .build();

        CustomerCopilotChatResponse resp = engine.analyze(req, mockDishes, List.of(order));

        assertNotNull(resp);
        assertEquals(CustomerCopilotIntent.SUBMITTED_ORDER_GUARD.name(), resp.getIntent());
        assertNotNull(resp.getActionCard());
        assertEquals("DISH_RETURN_REQUEST", resp.getActionCard().getAction());
        assertEquals(503L, resp.getActionCard().getOrderId());
        assertEquals("SERVED", resp.getActionCard().getOrderStatus());
        assertEquals("已上菜就餐中", resp.getActionCard().getOrderStatusDesc());
    }

    @Test
    @DisplayName("Challenge 3.4: COMPLETED 或 CANCELLED 订单不触发防卫卡片")
    void challenge_guard_completedOrCancelledOrderIgnored() {
        CustomerOrderItemDTO item = new CustomerOrderItemDTO();
        item.setDishId(102L);
        item.setName("精品五花肉");
        item.setQuantity(1);
        item.setPrice(new BigDecimal("32.00"));

        WaiterOrderDTO completedOrder = new WaiterOrderDTO();
        completedOrder.setId(504L);
        completedOrder.setStatus("COMPLETED");
        completedOrder.setItems(List.of(item));

        CustomerCopilotChatRequest req = CustomerCopilotChatRequest.builder()
                .sessionId("CHALLENGE_010")
                .message("退一份五花肉")
                .cart(Collections.emptyList())
                .build();

        CustomerCopilotChatResponse resp = engine.analyze(req, mockDishes, List.of(completedOrder));

        assertNotNull(resp);
        assertNotEquals(CustomerCopilotIntent.SUBMITTED_ORDER_GUARD.name(), resp.getIntent());
        assertNull(resp.getActionCard());
        assertTrue(resp.getReply().contains("您当前暂未点选【精品五花肉】，请确认菜品名称~"));
    }

    // ==========================================
    // 4. JSON ALIAS DESERIALIZATION
    // ==========================================

    @Test
    @DisplayName("Challenge 4.1: CustomerCartItemDTO 兼容 dishName 反序列化")
    void challenge_jsonAlias_dishName() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        String jsonWithDishName = "{\"dishId\":104,\"dishName\":\"宫保鸡丁\",\"price\":22.00,\"quantity\":3}";
        CustomerCartItemDTO dto = mapper.readValue(jsonWithDishName, CustomerCartItemDTO.class);

        assertNotNull(dto);
        assertEquals(104L, dto.getDishId());
        assertEquals("宫保鸡丁", dto.getName());
        assertEquals(new BigDecimal("22.00"), dto.getPrice());
        assertEquals(3, dto.getQuantity());
    }

    @Test
    @DisplayName("Challenge 4.2: CustomerCartItemDTO 兼容 name 反序列化")
    void challenge_jsonAlias_name() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        String jsonWithName = "{\"dishId\":104,\"name\":\"宫保鸡丁\",\"price\":22.00,\"quantity\":3}";
        CustomerCartItemDTO dto = mapper.readValue(jsonWithName, CustomerCartItemDTO.class);

        assertNotNull(dto);
        assertEquals(104L, dto.getDishId());
        assertEquals("宫保鸡丁", dto.getName());
        assertEquals(new BigDecimal("22.00"), dto.getPrice());
        assertEquals(3, dto.getQuantity());
    }

    @Test
    @DisplayName("Challenge 4.3: CustomerCartItemDTO 混合序列化与反序列化往返")
    void challenge_jsonAlias_roundTrip() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        CustomerCartItemDTO dto = CustomerCartItemDTO.builder()
                .dishId(102L)
                .name("精品五花肉")
                .price(new BigDecimal("32.00"))
                .quantity(5)
                .specification("标准")
                .build();

        String serialized = mapper.writeValueAsString(dto);
        CustomerCartItemDTO deserialized = mapper.readValue(serialized, CustomerCartItemDTO.class);

        assertEquals(dto.getDishId(), deserialized.getDishId());
        assertEquals(dto.getName(), deserialized.getName());
        assertEquals(dto.getPrice(), deserialized.getPrice());
        assertEquals(dto.getQuantity(), deserialized.getQuantity());
    }

    // ==========================================
    // 5. ADVERSARIAL STRESS CASES
    // ==========================================

    @Test
    @DisplayName("Adversarial 5.1: 用户输入 '帮我减5份五花肉' 当购物车只有2份时，卡片 targetQty 不得为负数，且 delta 应当安全计算")
    void challenge_reduceExceedingCartQty() {
        CustomerCartItemDTO cartPork = CustomerCartItemDTO.builder()
                .dishId(102L)
                .name("精品五花肉")
                .price(new BigDecimal("32.00"))
                .quantity(2)
                .build();

        CustomerCopilotChatRequest req = CustomerCopilotChatRequest.builder()
                .sessionId("CHALLENGE_011")
                .message("帮我减5份五花肉")
                .cart(List.of(cartPork))
                .build();

        CustomerCopilotChatResponse resp = engine.analyze(req, mockDishes, Collections.emptyList());

        assertNotNull(resp);
        assertNotNull(resp.getActionCard());
        assertEquals("CART_UPDATE", resp.getActionCard().getAction());
        assertEquals(2, resp.getActionCard().getCurrentQty());
        assertEquals(0, resp.getActionCard().getTargetQty(), "Target quantity must not be negative");
        assertEquals(-2, resp.getActionCard().getDelta(), "Delta must be clamped to -currentQty");
        assertTrue(resp.getActionCard().getConfirmText().contains("确认减2份"));
    }

    @Test
    @DisplayName("Adversarial 5.2: 输入非在售菜品添加 '来一份满汉全席' -> 礼貌回复未提供并推荐招牌菜，严禁生成添加卡片")
    void challenge_addOffMenuDish_neverEmitsActionCard() {
        CustomerCopilotChatRequest req = CustomerCopilotChatRequest.builder()
                .sessionId("CHALLENGE_012")
                .message("来一份满汉全席")
                .cart(Collections.emptyList())
                .build();

        CustomerCopilotChatResponse resp = engine.analyze(req, mockDishes, Collections.emptyList());

        assertNotNull(resp);
        assertNull(resp.getActionCard(), "Must NOT emit actionCard for unprovided dish");
        assertTrue(resp.getReply().contains("本店暂未提供【满汉全席】"));
    }

    @Test
    @DisplayName("Adversarial 5.3: 各种退菜表述验证：'不要五花肉了退1份' / '五花肉撤1份' / '五花肉取消1份'")
    void challenge_guard_variousReductionPhrasing() {
        CustomerOrderItemDTO item = new CustomerOrderItemDTO();
        item.setDishId(102L);
        item.setName("精品五花肉");
        item.setQuantity(3);
        item.setPrice(new BigDecimal("32.00"));

        WaiterOrderDTO order = new WaiterOrderDTO();
        order.setId(601L);
        order.setStatus("CONFIRMED");
        order.setItems(List.of(item));

        // Phrase 1: 不要...退1份
        CustomerCopilotChatRequest req1 = CustomerCopilotChatRequest.builder()
                .sessionId("CHALLENGE_013")
                .message("不要五花肉了退1份")
                .cart(Collections.emptyList())
                .build();
        CustomerCopilotChatResponse resp1 = engine.analyze(req1, mockDishes, List.of(order));
        assertNotNull(resp1.getActionCard());
        assertEquals("DISH_RETURN_REQUEST", resp1.getActionCard().getAction());

        // Phrase 2: 五花肉撤1份
        CustomerCopilotChatRequest req2 = CustomerCopilotChatRequest.builder()
                .sessionId("CHALLENGE_014")
                .message("五花肉撤1份")
                .cart(Collections.emptyList())
                .build();
        CustomerCopilotChatResponse resp2 = engine.analyze(req2, mockDishes, List.of(order));
        assertNotNull(resp2.getActionCard());
        assertEquals("DISH_RETURN_REQUEST", resp2.getActionCard().getAction());

        // Phrase 3: 五花肉取消1份
        CustomerCopilotChatRequest req3 = CustomerCopilotChatRequest.builder()
                .sessionId("CHALLENGE_015")
                .message("五花肉取消1份")
                .cart(Collections.emptyList())
                .build();
        CustomerCopilotChatResponse resp3 = engine.analyze(req3, mockDishes, List.of(order));
        assertNotNull(resp3.getActionCard());
        assertEquals("DISH_RETURN_REQUEST", resp3.getActionCard().getAction());
    }

    @Test
    @DisplayName("Adversarial 5.4: 购物车有五花肉，但用户明确说'退刚点的五花肉' -> 优先触发后厨 DISH_RETURN_REQUEST")
    void challenge_guard_prioritizesKitchenWhenUserSaysTuiGangDian() {
        CustomerCartItemDTO cartItem = CustomerCartItemDTO.builder()
                .dishId(102L)
                .name("精品五花肉")
                .quantity(1)
                .price(new BigDecimal("32.00"))
                .build();

        CustomerOrderItemDTO kitchenItem = new CustomerOrderItemDTO();
        kitchenItem.setDishId(102L);
        kitchenItem.setName("精品五花肉");
        kitchenItem.setQuantity(2);
        kitchenItem.setPrice(new BigDecimal("32.00"));

        WaiterOrderDTO order = new WaiterOrderDTO();
        order.setId(602L);
        order.setStatus("CONFIRMED");
        order.setItems(List.of(kitchenItem));

        CustomerCopilotChatRequest req = CustomerCopilotChatRequest.builder()
                .sessionId("CHALLENGE_016")
                .message("退刚点的五花肉1份")
                .cart(List.of(cartItem))
                .build();

        CustomerCopilotChatResponse resp = engine.analyze(req, mockDishes, List.of(order));
        assertNotNull(resp.getActionCard());
        assertEquals("DISH_RETURN_REQUEST", resp.getActionCard().getAction());
        assertEquals(602L, resp.getActionCard().getOrderId());
    }
}

