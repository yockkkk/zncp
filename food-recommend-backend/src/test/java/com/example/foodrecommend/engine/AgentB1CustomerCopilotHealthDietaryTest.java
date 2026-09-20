package com.example.foodrecommend.engine;

import com.example.foodrecommend.config.AiModelConfig;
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

class AgentB1CustomerCopilotHealthDietaryTest {

    private AgentB1CustomerCopilotEngine engine;
    private List<Dish> mockDishes;

    @BeforeEach
    void setUp() {
        AiModelConfig config = new AiModelConfig();
        OkHttpClient httpClient = new OkHttpClient();
        engine = new AgentB1CustomerCopilotEngine(config, httpClient);

        Dish noodles = new Dish();
        noodles.setId(1L);
        noodles.setName("番茄鸡蛋面");
        noodles.setPrice(new BigDecimal("18.00"));
        noodles.setCategory("面食");
        noodles.setTaste("酸甜清淡");
        noodles.setDescription("经典家常面食，软烂易消化。");
        noodles.setSales(230);

        Dish veg = new Dish();
        veg.setId(2L);
        veg.setName("清炒时蔬");
        veg.setPrice(new BigDecimal("16.00"));
        veg.setCategory("素食餐");
        veg.setTaste("清淡");
        veg.setDescription("新鲜低脂蔬菜，清脆爽口少油少盐。");
        veg.setSales(150);

        Dish chicken = new Dish();
        chicken.setId(3L);
        chicken.setName("白切鸡");
        chicken.setPrice(new BigDecimal("38.00"));
        chicken.setCategory("粤菜");
        chicken.setTaste("清淡原味");
        chicken.setDescription("精选优质鲜鸡，保留鸡肉原味，皮爽肉滑。");
        chicken.setSales(140);

        Dish spicyFish = new Dish();
        spicyFish.setId(4L);
        spicyFish.setName("水煮鱼");
        spicyFish.setPrice(new BigDecimal("48.00"));
        spicyFish.setCategory("川湘菜");
        spicyFish.setTaste("麻辣");
        spicyFish.setSales(180);

        Dish pork = new Dish();
        pork.setId(5L);
        pork.setName("红烧五花肉");
        pork.setPrice(new BigDecimal("35.00"));
        pork.setCategory("家常菜");
        pork.setTaste("咸甜浓郁");
        pork.setSales(200);

        Dish riceMeal = new Dish();
        riceMeal.setId(6L);
        riceMeal.setName("黄焖鸡米饭");
        riceMeal.setPrice(new BigDecimal("24.00"));
        riceMeal.setCategory("米饭套餐");
        riceMeal.setTaste("咸香");
        riceMeal.setSales(260);

        mockDishes = List.of(noodles, veg, chicken, spicyFish, pork, riceMeal);
    }

    @Test
    @DisplayName("用户输入：我肚子不舒服，怎么吃 -> 识别为 HEALTH_DIETARY_ADVISORY，输出暖胃关怀与清淡菜单过滤")
    void testStomachDiscomfortDiningAdvice() {
        CustomerCopilotChatRequest req = CustomerCopilotChatRequest.builder()
                .sessionId("SESS_HEALTH_001")
                .message("我肚子不舒服，怎么吃")
                .build();

        CustomerCopilotChatResponse resp = engine.analyze(req, mockDishes, Collections.emptyList());

        assertNotNull(resp, "响应不可为空");
        assertEquals(CustomerCopilotIntent.HEALTH_DIETARY_ADVISORY.name(), resp.getIntent());
        assertTrue(resp.getReply().contains("肠胃呵护") || resp.getReply().contains("温和"), "需包含肠胃关怀建议");
        assertFalse(resp.getReply().contains("我是您的就餐管家。您可以直接吩咐我"), "绝对不能滑落进死板默认问候");

        // 验证推荐卡片与菜品过滤
        assertNotNull(resp.getRecommendationCard(), "需返回结构化推荐卡片");
        assertEquals("HEALTH_ADVISORY", resp.getRecommendationCard().getType());
        assertFalse(resp.getRecommendationCard().getItems().isEmpty(), "推荐菜品清单不可为空");

        // 验证绝对排除辣味与油腻
        for (var item : resp.getRecommendationCard().getItems()) {
            assertNotEquals("水煮鱼", item.getName(), "肠胃不适绝不可推荐水煮鱼");
            assertNotEquals("红烧五花肉", item.getName(), "肠胃不适绝不可推荐五花肉");
        }

        // 验证包含一键加购 chips
        assertNotNull(resp.getSuggestionChips());
        assertTrue(resp.getSuggestionChips().stream().anyMatch(chip -> chip.startsWith("来一份")), "需包含一键加购芯片");
        assertTrue(resp.getSuggestionChips().contains("倒一杯温水"), "需包含温水服务芯片");
    }

    @Test
    @DisplayName("用户输入：有阑尾炎怎么办，怎么吃 -> 识别为 HEALTH_DIETARY_ADVISORY，给出急症就医安全红线与少渣少油推荐")
    void testAppendicitisEmergencyAndDietaryCare() {
        CustomerCopilotChatRequest req = CustomerCopilotChatRequest.builder()
                .sessionId("SESS_HEALTH_002")
                .message("有阑尾炎怎么办，怎么吃")
                .build();

        CustomerCopilotChatResponse resp = engine.analyze(req, mockDishes, Collections.emptyList());

        assertNotNull(resp);
        assertEquals(CustomerCopilotIntent.HEALTH_DIETARY_ADVISORY.name(), resp.getIntent());
        assertTrue(resp.getReply().contains("阑尾炎"), "必须包含阑尾炎专业提示");
        assertTrue(resp.getReply().contains("就医") || resp.getReply().contains("禁食"), "必须包含急性期就医/禁食安全红线");
        assertTrue(resp.getReply().contains("清淡"), "必须包含清淡饮食原则");

        assertNotNull(resp.getRecommendationCard());
        assertTrue(resp.getRecommendationCard().getTitle().contains("阑尾炎"));
        assertTrue(resp.getRecommendationCard().getAvoidTip().contains("辛辣"));

        // 验证排除水煮鱼和五花肉
        var items = resp.getRecommendationCard().getItems();
        assertFalse(items.isEmpty());
        assertTrue(items.stream().allMatch(i -> !i.getName().contains("辣") && !i.getName().contains("五花肉")));
    }

    @Test
    @DisplayName("用户输入：今天吃什么 / 怎么吃 -> 识别为 RECOMMENDATION_QUERY，生成一荤一素一主食搭配卡片")
    void testGeneralDiningInquiryBalancedCombo() {
        CustomerCopilotChatRequest req = CustomerCopilotChatRequest.builder()
                .sessionId("SESS_COMBO_001")
                .message("今天吃什么，怎么搭配")
                .build();

        CustomerCopilotChatResponse resp = engine.analyze(req, mockDishes, Collections.emptyList());

        assertNotNull(resp);
        assertEquals(CustomerCopilotIntent.RECOMMENDATION_QUERY.name(), resp.getIntent());
        assertTrue(resp.getReply().contains("一荤一素一主食") || resp.getReply().contains("搭配"));
        assertNotNull(resp.getRecommendationCard());
        assertEquals("BALANCED_COMBO", resp.getRecommendationCard().getType());
        assertEquals(3, resp.getRecommendationCard().getItems().size(), "包含荤素主食三样精选");

        assertNotNull(resp.getSuggestionChips());
        assertTrue(resp.getSuggestionChips().stream().anyMatch(c -> c.startsWith("来一份")));
    }

    @Test
    @DisplayName("用户输入：不能吃辣，怎么吃 -> 识别为 HEALTH_DIETARY_ADVISORY，严格过滤完全不辣美味")
    void testNoSpicyDiningInquiry() {
        CustomerCopilotChatRequest req = CustomerCopilotChatRequest.builder()
                .sessionId("SESS_NOSPICY_001")
                .message("不能吃辣，怎么吃")
                .build();

        CustomerCopilotChatResponse resp = engine.analyze(req, mockDishes, Collections.emptyList());

        assertNotNull(resp);
        assertEquals(CustomerCopilotIntent.HEALTH_DIETARY_ADVISORY.name(), resp.getIntent());
        assertTrue(resp.getReply().contains("不辣"));
        assertNotNull(resp.getRecommendationCard());
        for (var item : resp.getRecommendationCard().getItems()) {
            assertNotEquals("水煮鱼", item.getName());
        }
    }
}
