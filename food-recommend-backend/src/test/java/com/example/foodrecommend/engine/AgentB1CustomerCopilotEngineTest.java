package com.example.foodrecommend.engine;

import com.example.foodrecommend.config.AiModelConfig;
import com.example.foodrecommend.dto.CustomerOrderItemDTO;
import com.example.foodrecommend.dto.WaiterOrderDTO;
import com.example.foodrecommend.dto.copilot.*;
import com.example.foodrecommend.entity.Dish;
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

        Dish tea = new Dish();
        tea.setId(103L);
        tea.setName("冰摇柠檬茶");
        tea.setPrice(new BigDecimal("15.00"));
        tea.setCategory("冷饮");

        mockDishes = List.of(pork, tea);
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
}
