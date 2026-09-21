package com.example.foodrecommend.empirical;

import com.example.foodrecommend.common.BusinessException;
import com.example.foodrecommend.common.Result;
import com.example.foodrecommend.controller.WaiterNotificationController;
import com.example.foodrecommend.dto.CustomerOrderItemDTO;
import com.example.foodrecommend.dto.WaiterOrderDTO;
import com.example.foodrecommend.dto.WaiterRecommendationEventDTO;
import com.example.foodrecommend.dto.copilot.WaiterCopilotCommandRequest;
import com.example.foodrecommend.dto.copilot.WaiterCopilotCommandResponse;
import com.example.foodrecommend.agent.bi.fc.DeepSeekChatClient;
import com.example.foodrecommend.config.AiModelConfig;
import com.example.foodrecommend.engine.WaiterCommandParser;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.foodrecommend.entity.Dish;
import com.example.foodrecommend.entity.Store;
import com.example.foodrecommend.entity.StoreTable;
import com.example.foodrecommend.entity.WaiterNotificationEvent;
import com.example.foodrecommend.mapper.DishMapper;
import com.example.foodrecommend.mapper.StoreMapper;
import com.example.foodrecommend.mapper.StoreTableMapper;
import com.example.foodrecommend.mapper.WaiterNotificationEventMapper;
import com.example.foodrecommend.security.UserPrincipal;
import com.example.foodrecommend.service.DishService;
import com.example.foodrecommend.service.RecommendService;
import com.example.foodrecommend.service.VoiceUnderstandingService;
import com.example.foodrecommend.service.WaiterCopilotService;
import com.example.foodrecommend.service.WaiterNotificationService;
import com.fasterxml.jackson.databind.ObjectMapper;
import okhttp3.OkHttpClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Challenger M2-1 Empirical Stress Test Suite:
 * 1. Batch dish status updates via natural language ("3号桌的小炒肉已上桌", "A01牛肉制作中", "5号桌退菜鱼香肉丝").
 * 2. State machine transition ordering: PENDING -> COOKING -> READY -> SERVED, and PENDING -> RETURNED.
 * 3. Concurrency on dish status updates across multiple tables simultaneously.
 */
@SpringBootTest
@Sql("classpath:db/schema.sql")
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:milestone2_dish_stress_test;MODE=MySQL;DATABASE_TO_UPPER=false;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "privacy.crypto.secret=it-privacy-secret-at-least-32-bytes",
        "customer.rate-limit.daily-ai-limit=50",
        "jwt.secret=test-secret-for-jwt-provider-at-least-32-bytes",
        "jwt.expiration=86400000"
})
public class Milestone2DishStateStressTest {

    // =========================================================================
    // 测试专用：Parser 驱动的假 LLM
    // 复用仍保留的 WaiterCommandParser 将自然语言指令解析为意图，再按 FC 契约输出
    // {"thought","tool","arguments"}，驱动真实工具调度（mark_dish_status/transfer_table），
    // 从而让 legacy NL 断言（DISH_STATUS_UPDATE / 澄清 / 越界降级）重定向到真实 DB 效果。
    // =========================================================================
    static class ParserDrivenChatClient extends DeepSeekChatClient {
        private final WaiterCommandParser parser;
        private final StoreMapper storeMapper;
        private final ObjectMapper om = new ObjectMapper();

        ParserDrivenChatClient(WaiterCommandParser parser, StoreMapper storeMapper) {
            super(new OkHttpClient(), new AiModelConfig());
            this.parser = parser;
            this.storeMapper = storeMapper;
        }

        private Long resolveStoreId() {
            try {
                Store s = storeMapper.selectOne(new LambdaQueryWrapper<Store>()
                        .eq(Store::getMerchantId, 2001L)
                        .last("LIMIT 1"));
                return s != null ? s.getId() : 1L;
            } catch (Exception e) {
                return 1L;
            }
        }

        @Override
        public String chat(List<Map<String, String>> messages) {
            String command = null;
            boolean sawToolResult = false;
            String toolError = null;
            for (Map<String, String> m : messages) {
                if (!"user".equals(m.get("role"))) continue;
                String c = m.get("content");
                if (c == null) continue;
                if (command == null && !c.startsWith("工具 ")) {
                    command = c;
                }
                if (c.startsWith("工具 ")) {
                    sawToolResult = true;
                    int i = c.indexOf("调用失败：");
                    if (i >= 0) {
                        int j = c.indexOf("。", i);
                        toolError = j >= 0 ? c.substring(i + 5, j) : c.substring(i + 5);
                    }
                }
            }
            if (command == null) command = "";

            WaiterCommandParser.ParsedCommand pc;
            try {
                pc = parser.parse(resolveStoreId(), command);
            } catch (Exception e) {
                pc = null;
            }

            if (sawToolResult) {
                // 本回合工具已执行（成功或失败）→ 输出最终话术
                if (toolError != null) {
                    return reply(toolError, null);
                }
                return reply(describeResult(pc), null);
            }
            if (pc == null) {
                return reply("好的，我来帮您处理。", null);
            }
            switch (pc.getIntent()) {
                case "DISH_STATUS_UPDATE":
                    return "{\"thought\":\"更新菜品状态\",\"tool\":\"mark_dish_status\",\"arguments\":{"
                            + "\"table\":\"" + esc(pc.getTableNumber())
                            + "\",\"dish_name\":\"" + esc(pc.getDishName())
                            + "\",\"status\":\"" + esc(pc.getTargetDishStatus()) + "\"}}";
                case "TABLE_TRANSFER":
                    return "{\"thought\":\"执行换桌\",\"tool\":\"transfer_table\",\"arguments\":{"
                            + "\"from_table\":\"" + esc(pc.getFromTableNumber())
                            + "\",\"to_table\":\"" + esc(pc.getToTableNumber()) + "\"}}";
                case "CLARIFICATION_NEEDED":
                    return reply(pc.getClarifyPrompt() != null ? pc.getClarifyPrompt() : "请补充说明。",
                            "CLARIFICATION_NEEDED");
                case "OUT_OF_SCOPE_FALLBACK":
                    return reply("该操作超出服务员助手处理范围。", "OUT_OF_SCOPE_FALLBACK");
                default:
                    return reply("好的，我来帮您处理。", null);
            }
        }

        private String describeResult(WaiterCommandParser.ParsedCommand pc) {
            if (pc == null) return "好的，已按指令处理。";
            if ("DISH_STATUS_UPDATE".equals(pc.getIntent())) {
                String st;
                switch (pc.getTargetDishStatus() == null ? "" : pc.getTargetDishStatus()) {
                    case "SERVED": st = "已上桌"; break;
                    case "READY": st = "已出餐"; break;
                    case "COOKING": st = "制作中"; break;
                    case "RETURNED": st = "已退菜并回补库存"; break;
                    default: st = "已更新为" + pc.getTargetDishStatus(); break;
                }
                return "桌台【" + pc.getTableNumber() + "】菜品「" + pc.getDishName() + "」" + st;
            }
            if ("TABLE_TRANSFER".equals(pc.getIntent())) {
                return "已将" + pc.getFromTableNumber() + "换到" + pc.getToTableNumber() + "。";
            }
            return "好的，已按指令处理。";
        }

        private String esc(String s) {
            return (s == null ? "" : s).replace("\\", "\\\\").replace("\"", "\\\"");
        }

        private String reply(String narrative, String intent) {
            String intentPart = intent != null ? ",\"intent\":\"" + esc(intent) + "\"" : "";
            return "{\"thought\":\"告知结果\",\"tool\":\"reply_directly\",\"arguments\":"
                    + "{\"narrative\":\"" + esc(narrative) + "\"" + intentPart + "}}";
        }
    }

    @TestConfiguration
    static class ParserLlmConfig {
        @Bean
        @Primary
        DeepSeekChatClient parserChatClient(WaiterCommandParser parser, StoreMapper storeMapper) {
            return new ParserDrivenChatClient(parser, storeMapper);
        }
    }

    @Autowired private WaiterNotificationController waiterNotificationController;
    @Autowired private WaiterNotificationService waiterNotificationService;
    @Autowired private WaiterCopilotService waiterCopilotService;
    @Autowired private WaiterCommandParser waiterCommandParser;
    @Autowired private DishService dishService;
    @Autowired private DishMapper dishMapper;
    @Autowired private StoreMapper storeMapper;
    @Autowired private StoreTableMapper storeTableMapper;
    @Autowired private WaiterNotificationEventMapper waiterNotificationEventMapper;
    @Autowired private ObjectMapper objectMapper;

    @MockBean private VoiceUnderstandingService voiceUnderstandingService;
    @MockBean private RecommendService recommendService;
    @MockBean private OkHttpClient mockOkHttpClient;

    private Store testStore;
    private final Map<String, StoreTable> tableMap = new HashMap<>();
    private final Map<String, Dish> dishMap = new HashMap<>();
    private final UserPrincipal waiterPrincipal = new UserPrincipal(9001L, "waiter_challenger", "WAITER");

    @BeforeEach
    void setUp() {
        UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(
                waiterPrincipal, null, Collections.singletonList(new SimpleGrantedAuthority("ROLE_" + waiterPrincipal.getRole())));
        SecurityContextHolder.getContext().setAuthentication(auth);

        testStore = new Store();
        testStore.setMerchantId(2001L);
        testStore.setName("压力测试旗舰店");
        testStore.setAddress("深圳市南山区科技园");
        storeMapper.insert(testStore);

        // Pre-seed tables: A01 to A05 and T06 to T10
        String[] tableNumbers = {"A01", "A02", "A03", "A04", "A05", "T06", "T07", "T08", "T09", "T10"};
        tableMap.clear();
        for (String num : tableNumbers) {
            StoreTable table = new StoreTable();
            table.setStoreId(testStore.getId());
            table.setTableNumber(num);
            table.setStatus(1); // Occupied
            storeTableMapper.insert(table);
            tableMap.put(num, table);
        }

        // Pre-seed dishes with initial stock = 50
        dishMap.clear();
        createDish("小炒肉", "川湘菜", new BigDecimal("38.00"), 50);
        createDish("水煮牛肉", "川湘菜", new BigDecimal("52.00"), 50);
        createDish("鱼香肉丝", "川湘菜", new BigDecimal("32.00"), 50);
        createDish("剁椒鱼头", "川湘菜", new BigDecimal("68.00"), 50);
        createDish("清炒时蔬", "素菜", new BigDecimal("22.00"), 50);
        createDish("宫保鸡丁", "家常菜", new BigDecimal("36.00"), 50);
        createDish("松鼠桂鱼", "招牌菜", new BigDecimal("98.00"), 50);
    }

    private Dish createDish(String name, String category, BigDecimal price, int stock) {
        Dish d = new Dish();
        d.setName(name);
        d.setCategory(category);
        d.setPrice(price);
        d.setStock(stock);
        d.setSales(10);
        d.setStatus(1);
        dishMapper.insert(d);
        dishMap.put(name, d);
        return d;
    }

    private CustomerOrderItemDTO buildItem(Dish dish, int qty, String status) {
        CustomerOrderItemDTO item = new CustomerOrderItemDTO();
        item.setDishId(dish.getId());
        item.setName(dish.getName());
        item.setPrice(dish.getPrice());
        item.setQuantity(qty);
        item.setDishStatus(status != null ? status : "PENDING");
        return item;
    }

    private WaiterNotificationEvent createOrder(StoreTable table, List<CustomerOrderItemDTO> items, String initialStatus) {
        WaiterNotificationEvent event = new WaiterNotificationEvent();
        event.setStoreId(testStore.getId());
        event.setEventType("CUSTOMER_ORDER");
        event.setStatus(initialStatus != null ? initialStatus : "PENDING");
        event.setCreateTime(LocalDateTime.now());

        WaiterRecommendationEventDTO payload = new WaiterRecommendationEventDTO();
        payload.setType("CUSTOMER_ORDER");
        payload.setStoreId(testStore.getId());
        payload.setTableId(table.getId());
        payload.setTableNumber(table.getTableNumber());
        payload.setStatus(event.getStatus());
        payload.setStockDeducted(true);
        payload.setItems(items);

        int totalQty = items.stream().mapToInt(i -> i.getQuantity() != null ? i.getQuantity() : 1).sum();
        BigDecimal total = items.stream()
                .map(i -> (i.getPrice() != null ? i.getPrice() : BigDecimal.ZERO)
                        .multiply(BigDecimal.valueOf(i.getQuantity() != null ? i.getQuantity() : 1)))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        payload.setTotalQuantity(totalQty);
        payload.setTotalAmount(total);

        event.setPayloadJson("{}");
        waiterNotificationEventMapper.insert(event);
        payload.setOrderId(event.getId());
        try {
            event.setPayloadJson(objectMapper.writeValueAsString(payload));
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        waiterNotificationEventMapper.updateById(event);
        return event;
    }

    // =========================================================================
    // Dimension 1: Batch Natural Language Status Updates Stress Testing
    // =========================================================================

    @Nested
    @DisplayName("Dimension 1: Batch Natural Language Status Updates Stress")
    class NaturalLanguageBatchTests {

        @Test
        @DisplayName("1.1 Prompt Target: '3号桌的小炒肉已上桌' executes correctly via Copilot")
        void test3TableXiaoChaoRouServed() throws Exception {
            StoreTable tableA03 = tableMap.get("A03");
            Dish xiaoChaoRou = dishMap.get("小炒肉");
            Dish qingChaoShiShu = dishMap.get("清炒时蔬");

            CustomerOrderItemDTO item1 = buildItem(xiaoChaoRou, 1, "COOKING");
            CustomerOrderItemDTO item2 = buildItem(qingChaoShiShu, 1, "PENDING");
            WaiterNotificationEvent order = createOrder(tableA03, List.of(item1, item2), "CONFIRMED");

            WaiterCopilotCommandRequest req = WaiterCopilotCommandRequest.builder()
                    .storeId(testStore.getId())
                    .commandText("3号桌的小炒肉已上桌")
                    .build();

            WaiterCopilotCommandResponse resp = waiterCopilotService.executeCommand(req, waiterPrincipal);

            assertThat(resp).isNotNull();
            assertThat(resp.getExecuted()).isTrue();
            assertThat(resp.getIntent()).isEqualTo("DISH_STATUS_UPDATE");
            assertThat(resp.getReply()).contains("A03").contains("小炒肉").contains("已上桌");

            WaiterNotificationEvent reloaded = waiterNotificationEventMapper.selectById(order.getId());
            WaiterRecommendationEventDTO payload = objectMapper.readValue(reloaded.getPayloadJson(), WaiterRecommendationEventDTO.class);
            CustomerOrderItemDTO target = payload.getItems().stream()
                    .filter(i -> i.getDishId().equals(xiaoChaoRou.getId())).findFirst().orElseThrow();
            assertThat(target.getDishStatus()).isEqualTo("SERVED");

            // Since qingChaoShiShu is still PENDING, order should remain CONFIRMED
            assertThat(reloaded.getStatus()).isEqualTo("CONFIRMED");
        }

        @Test
        @DisplayName("1.2 Prompt Target: 'A01牛肉制作中' executes correctly via Copilot")
        void testA01BeefCooking() throws Exception {
            StoreTable tableA01 = tableMap.get("A01");
            Dish shuiZhuNiuRou = dishMap.get("水煮牛肉");
            CustomerOrderItemDTO item1 = buildItem(shuiZhuNiuRou, 2, "PENDING");
            WaiterNotificationEvent order = createOrder(tableA01, List.of(item1), "PENDING");

            WaiterCopilotCommandRequest req = WaiterCopilotCommandRequest.builder()
                    .storeId(testStore.getId())
                    .commandText("A01牛肉制作中")
                    .build();

            WaiterCopilotCommandResponse resp = waiterCopilotService.executeCommand(req, waiterPrincipal);

            assertThat(resp).isNotNull();
            assertThat(resp.getExecuted()).isTrue();
            assertThat(resp.getIntent()).isEqualTo("DISH_STATUS_UPDATE");
            assertThat(resp.getReply()).contains("A01").contains("制作中");

            WaiterNotificationEvent reloaded = waiterNotificationEventMapper.selectById(order.getId());
            WaiterRecommendationEventDTO payload = objectMapper.readValue(reloaded.getPayloadJson(), WaiterRecommendationEventDTO.class);
            CustomerOrderItemDTO target = payload.getItems().stream()
                    .filter(i -> i.getDishId().equals(shuiZhuNiuRou.getId())).findFirst().orElseThrow();
            assertThat(target.getDishStatus()).isEqualTo("COOKING");

            // Order status should automatically advance to CONFIRMED
            assertThat(reloaded.getStatus()).isEqualTo("CONFIRMED");
        }

        @Test
        @DisplayName("1.3 Prompt Target: '5号桌退菜鱼香肉丝' restores stock and marks RETURNED")
        void test5TableReturnYuXiangRouSi() throws Exception {
            StoreTable tableA05 = tableMap.get("A05");
            Dish yuXiangRouSi = dishMap.get("鱼香肉丝");
            int initialStock = dishMapper.selectById(yuXiangRouSi.getId()).getStock();

            CustomerOrderItemDTO item1 = buildItem(yuXiangRouSi, 3, "PENDING");
            WaiterNotificationEvent order = createOrder(tableA05, List.of(item1), "PENDING");

            WaiterCopilotCommandRequest req = WaiterCopilotCommandRequest.builder()
                    .storeId(testStore.getId())
                    .commandText("5号桌退菜鱼香肉丝")
                    .build();

            WaiterCopilotCommandResponse resp = waiterCopilotService.executeCommand(req, waiterPrincipal);

            assertThat(resp).isNotNull();
            assertThat(resp.getExecuted()).isTrue();
            assertThat(resp.getIntent()).isEqualTo("DISH_STATUS_UPDATE");
            assertThat(resp.getReply()).contains("A05").contains("鱼香肉丝").contains("已退菜并回补库存");

            // Verify stock restored by exactly 3 in database
            int stockAfter = dishMapper.selectById(yuXiangRouSi.getId()).getStock();
            assertThat(stockAfter).isEqualTo(initialStock + 3);

            WaiterNotificationEvent reloaded = waiterNotificationEventMapper.selectById(order.getId());
            WaiterRecommendationEventDTO payload = objectMapper.readValue(reloaded.getPayloadJson(), WaiterRecommendationEventDTO.class);
            CustomerOrderItemDTO target = payload.getItems().stream()
                    .filter(i -> i.getDishId().equals(yuXiangRouSi.getId())).findFirst().orElseThrow();
            assertThat(target.getDishStatus()).isEqualTo("RETURNED");

            // Since all dishes are returned, order status advances to CANCELLED
            assertThat(reloaded.getStatus()).isEqualTo("CANCELLED");
        }

        @Test
        @DisplayName("1.4 Batch sequence of 8 distinct NL commands applied sequentially without cross-table pollution")
        void testBatchNaturalLanguageSequence() throws Exception {
            // Setup orders for A01, A02, A03, A04, A05
            Dish xiaoChaoRou = dishMap.get("小炒肉");
            Dish niuRou = dishMap.get("水煮牛肉");
            Dish yuTou = dishMap.get("剁椒鱼头");
            Dish guiYu = dishMap.get("松鼠桂鱼");
            Dish shiShu = dishMap.get("清炒时蔬");

            WaiterNotificationEvent ord1 = createOrder(tableMap.get("A01"), List.of(buildItem(yuTou, 1, "COOKING")), "CONFIRMED");
            WaiterNotificationEvent ord2 = createOrder(tableMap.get("A02"), List.of(buildItem(niuRou, 1, "PENDING")), "PENDING");
            WaiterNotificationEvent ord3 = createOrder(tableMap.get("A03"), List.of(buildItem(xiaoChaoRou, 1, "READY")), "CONFIRMED");
            WaiterNotificationEvent ord4 = createOrder(tableMap.get("A04"), List.of(buildItem(guiYu, 1, "COOKING")), "CONFIRMED");
            WaiterNotificationEvent ord5 = createOrder(tableMap.get("A05"), List.of(buildItem(shiShu, 2, "PENDING")), "PENDING");

            List<String> batchCommands = List.of(
                    "A01的剁椒鱼头已出餐",
                    "2号桌牛肉制作中",
                    "3号桌的小炒肉已上桌",
                    "A04的松鼠桂鱼已上桌",
                    "5号桌退菜清炒时蔬",
                    "把A01桌的剁椒鱼头上桌",
                    "2号桌水煮鱼肉已做好", // testing fuzzy name "水煮鱼肉" matching "水煮牛肉" or variant
                    "查看所有就餐中桌位"
            );

            for (String cmdText : batchCommands) {
                WaiterCopilotCommandRequest req = WaiterCopilotCommandRequest.builder()
                        .storeId(testStore.getId())
                        .commandText(cmdText)
                        .build();
                WaiterCopilotCommandResponse resp = waiterCopilotService.executeCommand(req, waiterPrincipal);
                assertThat(resp).isNotNull();
            }

            // Verify A01: yuTou is SERVED
            WaiterNotificationEvent reloaded1 = waiterNotificationEventMapper.selectById(ord1.getId());
            WaiterRecommendationEventDTO p1 = objectMapper.readValue(reloaded1.getPayloadJson(), WaiterRecommendationEventDTO.class);
            assertThat(p1.getItems().get(0).getDishStatus()).isEqualTo("SERVED");
            assertThat(reloaded1.getStatus()).isEqualTo("SERVED");

            // Verify A03: xiaoChaoRou is SERVED
            WaiterNotificationEvent reloaded3 = waiterNotificationEventMapper.selectById(ord3.getId());
            WaiterRecommendationEventDTO p3 = objectMapper.readValue(reloaded3.getPayloadJson(), WaiterRecommendationEventDTO.class);
            assertThat(p3.getItems().get(0).getDishStatus()).isEqualTo("SERVED");
            assertThat(reloaded3.getStatus()).isEqualTo("SERVED");

            // Verify A04: guiYu is SERVED
            WaiterNotificationEvent reloaded4 = waiterNotificationEventMapper.selectById(ord4.getId());
            WaiterRecommendationEventDTO p4 = objectMapper.readValue(reloaded4.getPayloadJson(), WaiterRecommendationEventDTO.class);
            assertThat(p4.getItems().get(0).getDishStatus()).isEqualTo("SERVED");
            assertThat(reloaded4.getStatus()).isEqualTo("SERVED");

            // Verify A05: shiShu is RETURNED and order CANCELLED
            WaiterNotificationEvent reloaded5 = waiterNotificationEventMapper.selectById(ord5.getId());
            WaiterRecommendationEventDTO p5 = objectMapper.readValue(reloaded5.getPayloadJson(), WaiterRecommendationEventDTO.class);
            assertThat(p5.getItems().get(0).getDishStatus()).isEqualTo("RETURNED");
            assertThat(reloaded5.getStatus()).isEqualTo("CANCELLED");
        }

        @Test
        @DisplayName("1.5 Ambiguous and out-of-scope commands are correctly degraded")
        void testAmbiguousAndOutOfScopeCommands() {
            // 1. Bare "退菜" without table or dish
            WaiterCopilotCommandResponse resp1 = waiterCopilotService.executeCommand(
                    WaiterCopilotCommandRequest.builder().storeId(testStore.getId()).commandText("退菜").build(),
                    waiterPrincipal);
            assertThat(resp1.getIntent()).isEqualTo("CLARIFICATION_NEEDED");
            assertThat(resp1.getExecuted()).isFalse();

            // 2. Out of scope price alteration
            WaiterCopilotCommandResponse resp2 = waiterCopilotService.executeCommand(
                    WaiterCopilotCommandRequest.builder().storeId(testStore.getId()).commandText("帮我修改菜品价格").build(),
                    waiterPrincipal);
            assertThat(resp2.getIntent()).isEqualTo("OUT_OF_SCOPE_FALLBACK");

            // 3. Non-existent dish on table
            WaiterCopilotCommandResponse resp3 = waiterCopilotService.executeCommand(
                    WaiterCopilotCommandRequest.builder().storeId(testStore.getId()).commandText("3号桌的波士顿大龙虾已上桌").build(),
                    waiterPrincipal);
            assertThat(resp3.getExecuted()).isFalse();
            assertThat(resp3.getReply()).contains("未找到桌台");
        }
    }

    // =========================================================================
    // Dimension 2: State Machine Lifecycle Ordering & Guard Invalidation
    // =========================================================================

    @Nested
    @DisplayName("Dimension 2: State Machine Lifecycle Ordering & Guards")
    class StateMachineOrderingTests {

        @Test
        @DisplayName("2.1 Strict Order Lifecycle: PENDING -> COOKING -> READY -> SERVED with auto order state flow")
        void testStrictLifecycleOrdering() {
            StoreTable table = tableMap.get("A02");
            Dish d1 = dishMap.get("小炒肉");
            Dish d2 = dishMap.get("剁椒鱼头");

            CustomerOrderItemDTO item1 = buildItem(d1, 1, "PENDING");
            CustomerOrderItemDTO item2 = buildItem(d2, 1, "PENDING");
            WaiterNotificationEvent order = createOrder(table, List.of(item1, item2), "PENDING");

            // Step 1: Dish 1 moves PENDING -> COOKING
            WaiterOrderDTO res1 = waiterNotificationService.updateDishStatus(order.getId(), d1.getId(), "COOKING", 101L);
            assertThat(res1.getStatus()).isEqualTo("CONFIRMED"); // Auto-advanced to CONFIRMED
            assertThat(findDishStatus(res1, d1.getId())).isEqualTo("COOKING");
            assertThat(findDishStatus(res1, d2.getId())).isEqualTo("PENDING");

            // Step 2: Dish 1 moves COOKING -> READY
            WaiterOrderDTO res2 = waiterNotificationService.updateDishStatus(order.getId(), d1.getId(), "READY", 101L);
            assertThat(res2.getStatus()).isEqualTo("CONFIRMED");
            assertThat(findDishStatus(res2, d1.getId())).isEqualTo("READY");

            // Step 3: Dish 2 moves PENDING -> READY
            WaiterOrderDTO res3 = waiterNotificationService.updateDishStatus(order.getId(), d2.getId(), "READY", 101L);
            assertThat(res3.getStatus()).isEqualTo("CONFIRMED");
            assertThat(findDishStatus(res2, d1.getId())).isEqualTo("READY");
            assertThat(findDishStatus(res3, d2.getId())).isEqualTo("READY");

            // Step 4: Dish 1 moves READY -> SERVED (Dish 2 not served yet)
            WaiterOrderDTO res4 = waiterNotificationService.updateDishStatus(order.getId(), d1.getId(), "SERVED", 101L);
            assertThat(res4.getStatus()).isEqualTo("CONFIRMED"); // Still CONFIRMED since Dish 2 is READY
            assertThat(findDishStatus(res4, d1.getId())).isEqualTo("SERVED");

            // Step 5: Dish 2 moves READY -> SERVED (All dishes now served!)
            WaiterOrderDTO res5 = waiterNotificationService.updateDishStatus(order.getId(), d2.getId(), "SERVED", 101L);
            assertThat(res5.getStatus()).isEqualTo("SERVED"); // Auto-advanced to SERVED!
            assertThat(findDishStatus(res5, d1.getId())).isEqualTo("SERVED");
            assertThat(findDishStatus(res5, d2.getId())).isEqualTo("SERVED");
        }

        @Test
        @DisplayName("2.2 Terminal Guard: RETURNED dishes cannot undergo further state changes")
        void testReturnedDishTerminalState() {
            StoreTable table = tableMap.get("A03");
            Dish d1 = dishMap.get("宫保鸡丁");
            int initialStock = dishMapper.selectById(d1.getId()).getStock();

            CustomerOrderItemDTO item1 = buildItem(d1, 2, "PENDING");
            WaiterNotificationEvent order = createOrder(table, List.of(item1), "PENDING");

            // Move to RETURNED
            WaiterOrderDTO res = waiterNotificationService.updateDishStatus(order.getId(), d1.getId(), "RETURNED", 101L);
            assertThat(findDishStatus(res, d1.getId())).isEqualTo("RETURNED");
            assertThat(dishMapper.selectById(d1.getId()).getStock()).isEqualTo(initialStock + 2);

            // Attempting to move RETURNED -> COOKING MUST throw BusinessException
            assertThatThrownBy(() -> waiterNotificationService.updateDishStatus(order.getId(), d1.getId(), "COOKING", 101L))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("已退菜，不可修改状态");

            // Attempting to move RETURNED -> READY MUST throw BusinessException
            assertThatThrownBy(() -> waiterNotificationService.updateDishStatus(order.getId(), d1.getId(), "READY", 101L))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("已退菜，不可修改状态");

            // Attempting to move RETURNED -> SERVED MUST throw BusinessException
            assertThatThrownBy(() -> waiterNotificationService.updateDishStatus(order.getId(), d1.getId(), "SERVED", 101L))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("已退菜，不可修改状态");

            // Attempting to move RETURNED -> RETURNED MUST throw BusinessException (prevent double stock restoration)
            assertThatThrownBy(() -> waiterNotificationService.updateDishStatus(order.getId(), d1.getId(), "RETURNED", 101L))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("已退菜，不可修改状态");

            // Stock should not be incremented again
            assertThat(dishMapper.selectById(d1.getId()).getStock()).isEqualTo(initialStock + 2);
        }

        @Test
        @DisplayName("2.3 Partial Return + Partial Served: order correctly reaches SERVED when active items are served")
        void testPartialReturnPartialServed() {
            StoreTable table = tableMap.get("A04");
            Dish d1 = dishMap.get("小炒肉");
            Dish d2 = dishMap.get("水煮牛肉");

            CustomerOrderItemDTO item1 = buildItem(d1, 1, "COOKING");
            CustomerOrderItemDTO item2 = buildItem(d2, 1, "COOKING");
            WaiterNotificationEvent order = createOrder(table, List.of(item1, item2), "CONFIRMED");

            // Return Dish 1
            waiterNotificationService.updateDishStatus(order.getId(), d1.getId(), "RETURNED", 101L);

            // Serve Dish 2
            WaiterOrderDTO finalOrder = waiterNotificationService.updateDishStatus(order.getId(), d2.getId(), "SERVED", 101L);

            // Order should reach SERVED because all non-returned items are SERVED
            assertThat(finalOrder.getStatus()).isEqualTo("SERVED");
        }

        @Test
        @DisplayName("2.4 Invalid Target Statuses rejected with BusinessException")
        void testInvalidTargetStatuses() {
            StoreTable table = tableMap.get("A01");
            Dish d1 = dishMap.get("小炒肉");
            CustomerOrderItemDTO item1 = buildItem(d1, 1, "PENDING");
            WaiterNotificationEvent order = createOrder(table, List.of(item1), "PENDING");

            assertThatThrownBy(() -> waiterNotificationService.updateDishStatus(order.getId(), d1.getId(), "FLYING", 101L))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("非法菜品状态");

            assertThatThrownBy(() -> waiterNotificationService.updateDishStatus(order.getId(), d1.getId(), "", 101L))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("目标状态不能为空");
        }

        @Test
        @DisplayName("2.5 Completed Order cannot have dish statuses updated")
        void testCompletedOrderDishStatusUpdateRejected() {
            StoreTable table = tableMap.get("A01");
            Dish d1 = dishMap.get("小炒肉");
            CustomerOrderItemDTO item1 = buildItem(d1, 1, "SERVED");
            WaiterNotificationEvent order = createOrder(table, List.of(item1), "COMPLETED");

            assertThatThrownBy(() -> waiterNotificationService.updateDishStatus(order.getId(), d1.getId(), "COOKING", 101L))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("订单已结账完成");
        }

        @Test
        @DisplayName("2.6 Controller PUT endpoints direct execution validation")
        void testControllerPutEndpoints() {
            StoreTable table = tableMap.get("A02");
            Dish d1 = dishMap.get("小炒肉");
            CustomerOrderItemDTO item1 = buildItem(d1, 1, "PENDING");
            WaiterNotificationEvent order = createOrder(table, List.of(item1), "PENDING");

            // Test PUT /api/waiter/orders/{orderId}/items/{dishId}/status
            Result<WaiterOrderDTO> res1 = waiterNotificationController.updateDishStatus(
                    order.getId(), d1.getId(), "COOKING", waiterPrincipal);
            assertThat(res1.getCode()).isEqualTo(200);
            assertThat(findDishStatus(res1.getData(), d1.getId())).isEqualTo("COOKING");

            // Test PUT /api/waiter/orders/tables/{tableNumber}/items/{dishName}/status
            Result<WaiterOrderDTO> res2 = waiterNotificationController.updateDishStatusByTableAndDish(
                    "A02", "小炒肉", "READY", testStore.getId(), waiterPrincipal);
            assertThat(res2.getCode()).isEqualTo(200);
            assertThat(findDishStatus(res2.getData(), d1.getId())).isEqualTo("READY");
        }

        private String findDishStatus(WaiterOrderDTO orderDTO, Long dishId) {
            return orderDTO.getItems().stream()
                    .filter(i -> i.getDishId().equals(dishId))
                    .findFirst()
                    .map(CustomerOrderItemDTO::getDishStatus)
                    .orElse(null);
        }
    }

    // =========================================================================
    // Dimension 3: Concurrency on Multi-Table and Same-Table Updates
    // =========================================================================

    @Nested
    @DisplayName("Dimension 3: Concurrency on Multi-Table and Same-Table Updates")
    class ConcurrencyStressTests {

        @Test
        @DisplayName("3.1 30 Concurrent threads updating dishes across 10 distinct tables simultaneously")
        void testMultiTableConcurrentUpdates() throws InterruptedException {
            int tableCount = 10;
            List<WaiterNotificationEvent> orders = new ArrayList<>();
            List<Dish> dishList = List.of(
                    dishMap.get("小炒肉"),
                    dishMap.get("水煮牛肉"),
                    dishMap.get("剁椒鱼头")
            );

            String[] tableKeys = {"A01", "A02", "A03", "A04", "A05", "T06", "T07", "T08", "T09", "T10"};
            for (String tk : tableKeys) {
                StoreTable table = tableMap.get(tk);
                List<CustomerOrderItemDTO> items = new ArrayList<>();
                for (Dish d : dishList) {
                    items.add(buildItem(d, 1, "PENDING"));
                }
                orders.add(createOrder(table, items, "PENDING"));
            }

            int threadCount = 30;
            ExecutorService executor = Executors.newFixedThreadPool(threadCount);
            CountDownLatch latch = new CountDownLatch(threadCount);
            AtomicInteger successCount = new AtomicInteger(0);
            ConcurrentLinkedQueue<Throwable> errors = new ConcurrentLinkedQueue<>();

            // 30 operations: each thread picks an order and dish to advance
            for (int i = 0; i < threadCount; i++) {
                final int idx = i;
                executor.submit(() -> {
                    try {
                        int orderIndex = idx % tableCount;
                        WaiterNotificationEvent targetOrder = orders.get(orderIndex);
                        Dish targetDish = dishList.get(idx % dishList.size());
                        String targetStatus = (idx % 2 == 0) ? "COOKING" : "READY";

                        waiterNotificationService.updateDishStatus(
                                targetOrder.getId(),
                                targetDish.getId(),
                                targetStatus,
                                9000L + idx
                        );
                        successCount.incrementAndGet();
                    } catch (Throwable t) {
                        errors.add(t);
                    } finally {
                        latch.countDown();
                    }
                });
            }

            boolean completed = latch.await(15, TimeUnit.SECONDS);
            executor.shutdown();

            assertThat(completed).isTrue();
            assertThat(errors).as("No concurrency crashes allowed").isEmpty();
            assertThat(successCount.get()).isEqualTo(threadCount);

            // Re-verify that each table order is intact with no corrupted JSON
            for (WaiterNotificationEvent ord : orders) {
                WaiterNotificationEvent reloaded = waiterNotificationEventMapper.selectById(ord.getId());
                assertThat(reloaded).isNotNull();
                assertThat(reloaded.getPayloadJson()).isNotNull();
                assertThat(reloaded.getStatus()).isIn("PENDING", "CONFIRMED", "SERVED");
            }
        }

        @Test
        @DisplayName("3.2 Same-Table concurrent updates on different dishes does not corrupt state")
        void testSameTableConcurrentUpdates() throws InterruptedException {
            StoreTable table = tableMap.get("A01");
            Dish d1 = dishMap.get("小炒肉");
            Dish d2 = dishMap.get("水煮牛肉");
            Dish d3 = dishMap.get("鱼香肉丝");

            WaiterNotificationEvent order = createOrder(table, List.of(
                    buildItem(d1, 1, "PENDING"),
                    buildItem(d2, 1, "PENDING"),
                    buildItem(d3, 1, "PENDING")
            ), "PENDING");

            int threadCount = 6;
            ExecutorService executor = Executors.newFixedThreadPool(threadCount);
            CountDownLatch latch = new CountDownLatch(threadCount);
            ConcurrentLinkedQueue<Throwable> errors = new ConcurrentLinkedQueue<>();

            // Thread 1 & 2 update d1
            executor.submit(() -> {
                try {
                    waiterNotificationService.updateDishStatus(order.getId(), d1.getId(), "COOKING", 1L);
                } catch (Throwable t) { errors.add(t); } finally { latch.countDown(); }
            });
            executor.submit(() -> {
                try {
                    waiterNotificationService.updateDishStatus(order.getId(), d1.getId(), "READY", 1L);
                } catch (Throwable t) { errors.add(t); } finally { latch.countDown(); }
            });

            // Thread 3 & 4 update d2
            executor.submit(() -> {
                try {
                    waiterNotificationService.updateDishStatus(order.getId(), d2.getId(), "COOKING", 2L);
                } catch (Throwable t) { errors.add(t); } finally { latch.countDown(); }
            });
            executor.submit(() -> {
                try {
                    waiterNotificationService.updateDishStatus(order.getId(), d2.getId(), "SERVED", 2L);
                } catch (Throwable t) { errors.add(t); } finally { latch.countDown(); }
            });

            // Thread 5 & 6 update d3
            executor.submit(() -> {
                try {
                    waiterNotificationService.updateDishStatus(order.getId(), d3.getId(), "COOKING", 3L);
                } catch (Throwable t) { errors.add(t); } finally { latch.countDown(); }
            });
            executor.submit(() -> {
                try {
                    waiterNotificationService.updateDishStatus(order.getId(), d3.getId(), "READY", 3L);
                } catch (Throwable t) { errors.add(t); } finally { latch.countDown(); }
            });

            boolean completed = latch.await(10, TimeUnit.SECONDS);
            executor.shutdown();

            assertThat(completed).isTrue();
            // ARC-2 严格状态机：同菜品乱序并发（如 READY 抢先于 COOKING）会被判定为非法回退并拒绝，
            // 属预期行为；此处只要求所有异常都是状态机业务拒绝，而非并发崩溃
            assertThat(errors).allMatch(t -> t instanceof BusinessException);

            WaiterNotificationEvent reloaded = waiterNotificationEventMapper.selectById(order.getId());
            assertThat(reloaded).isNotNull();
            assertThat(reloaded.getStatus()).isIn("CONFIRMED", "SERVED");
        }

        @Test
        @DisplayName("3.3 20 Concurrent Copilot NL command executions without race condition crashes")
        void testConcurrentCopilotExecution() throws InterruptedException {
            int threadCount = 20;
            ExecutorService executor = Executors.newFixedThreadPool(threadCount);
            CountDownLatch latch = new CountDownLatch(threadCount);
            ConcurrentLinkedQueue<Throwable> errors = new ConcurrentLinkedQueue<>();
            AtomicInteger successCount = new AtomicInteger(0);

            // Pre-seed orders for A01 through A05
            for (int i = 1; i <= 5; i++) {
                String tableKey = "A0" + i;
                createOrder(tableMap.get(tableKey), List.of(
                        buildItem(dishMap.get("小炒肉"), 1, "PENDING"),
                        buildItem(dishMap.get("水煮牛肉"), 1, "PENDING")
                ), "PENDING");
            }

            String[] nlpCommands = {
                    "1号桌的小炒肉制作中",
                    "2号桌牛肉制作中",
                    "3号桌的小炒肉已上桌",
                    "4号桌牛肉制作中",
                    "5号桌退菜鱼香肉丝", // handles not found or success cleanly
                    "查看所有就餐中桌位",
                    "查看所有待清台桌位",
                    "A01牛肉制作中"
            };

            for (int i = 0; i < threadCount; i++) {
                final int idx = i;
                executor.submit(() -> {
                    try {
                        String text = nlpCommands[idx % nlpCommands.length];
                        WaiterCopilotCommandRequest req = WaiterCopilotCommandRequest.builder()
                                .storeId(testStore.getId())
                                .commandText(text)
                                .build();
                        WaiterCopilotCommandResponse resp = waiterCopilotService.executeCommand(req, waiterPrincipal);
                        if (resp != null) {
                            successCount.incrementAndGet();
                        }
                    } catch (Throwable t) {
                        errors.add(t);
                    } finally {
                        latch.countDown();
                    }
                });
            }

            boolean completed = latch.await(15, TimeUnit.SECONDS);
            executor.shutdown();

            assertThat(completed).isTrue();
            assertThat(errors).isEmpty();
            assertThat(successCount.get()).isEqualTo(threadCount);
        }
    }
}
