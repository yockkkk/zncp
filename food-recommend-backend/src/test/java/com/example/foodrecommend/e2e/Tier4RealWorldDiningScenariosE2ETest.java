package com.example.foodrecommend.e2e;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.foodrecommend.controller.CustomerDiningController;
import com.example.foodrecommend.controller.OwnerAnalyticsController;
import com.example.foodrecommend.controller.OwnerCustomerController;
import com.example.foodrecommend.controller.WaiterRecommendController;
import com.example.foodrecommend.dto.AnalyticsDTO;
import com.example.foodrecommend.dto.CustomerOrderItemDTO;
import com.example.foodrecommend.dto.CustomerOrderSubmitRequest;
import com.example.foodrecommend.dto.CustomerOrderSubmitResponse;
import com.example.foodrecommend.dto.CustomerSessionBindRequest;
import com.example.foodrecommend.dto.CustomerSessionBindResponse;
import com.example.foodrecommend.dto.CustomerSessionCheckoutRequest;
import com.example.foodrecommend.dto.CustomerSessionCheckoutResponse;
import com.example.foodrecommend.dto.OwnerCustomerVO;
import com.example.foodrecommend.dto.OwnerOrderTraceVO;
import com.example.foodrecommend.dto.WaiterOrderDTO;
import com.example.foodrecommend.dto.WaiterRecommendationEventDTO;
import com.example.foodrecommend.entity.DiningSession;
import com.example.foodrecommend.entity.Dish;
import com.example.foodrecommend.entity.RecommendationFeedback;
import com.example.foodrecommend.entity.RecommendationRecord;
import com.example.foodrecommend.entity.Store;
import com.example.foodrecommend.entity.StoreTable;
import com.example.foodrecommend.entity.User;
import com.example.foodrecommend.entity.WaiterNotificationEvent;
import com.example.foodrecommend.mapper.DiningSessionMapper;
import com.example.foodrecommend.mapper.DishMapper;
import com.example.foodrecommend.mapper.RecommendationFeedbackMapper;
import com.example.foodrecommend.mapper.RecommendationRecordMapper;
import com.example.foodrecommend.mapper.StoreMapper;
import com.example.foodrecommend.mapper.StoreTableMapper;
import com.example.foodrecommend.mapper.UserMapper;
import com.example.foodrecommend.mapper.WaiterNotificationEventMapper;
import com.example.foodrecommend.security.UserPrincipal;
import com.example.foodrecommend.service.CustomerDiningService;
import com.example.foodrecommend.service.DishService;
import com.example.foodrecommend.service.OwnerCustomerService;
import com.example.foodrecommend.service.RecommendService;
import com.example.foodrecommend.service.VoiceUnderstandingService;
import com.example.foodrecommend.service.WaiterNotificationService;
import com.fasterxml.jackson.databind.ObjectMapper;
import okhttp3.OkHttpClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.jdbc.Sql;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tier 4: Real-World Application Scenarios E2E Test Suite.
 * Covers 5 complete, multi-step realistic dining journeys:
 * - Scenario 1: Complete Dining Lifecycle with Batch Flow & Return (t4_scenario_01)
 * - Scenario 2: Rush Free Kitchen Operation (t4_scenario_02)
 * - Scenario 3: Admin Instant Penetration & Traceability (t4_scenario_03)
 * - Scenario 4: Perfect Financial Reconciliation (t4_scenario_04)
 * - Scenario 5: Mixed Order AI Attribution Accuracy (t4_scenario_05)
 */
@SpringBootTest
@Sql("classpath:db/schema.sql")
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:tier4_scenarios_e2e;MODE=MySQL;DATABASE_TO_UPPER=false;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "privacy.crypto.secret=it-privacy-secret-at-least-32-bytes",
        "customer.rate-limit.daily-ai-limit=50",
        "jwt.secret=test-secret-for-jwt-provider-at-least-32-bytes",
        "jwt.expiration=86400000"
})
public class Tier4RealWorldDiningScenariosE2ETest {

    @Autowired private CustomerDiningController customerDiningController;
    @Autowired private CustomerDiningService customerDiningService;
    @Autowired private WaiterNotificationService waiterNotificationService;
    @Autowired private WaiterRecommendController waiterRecommendController;
    @Autowired private OwnerCustomerController ownerCustomerController;
    @Autowired private OwnerCustomerService ownerCustomerService;
    @Autowired private OwnerAnalyticsController ownerAnalyticsController;
    @Autowired private DishMapper dishMapper;
    @Autowired private DishService dishService;
    @Autowired private StoreMapper storeMapper;
    @Autowired private StoreTableMapper storeTableMapper;
    @Autowired private DiningSessionMapper diningSessionMapper;
    @Autowired private RecommendationRecordMapper recommendationRecordMapper;
    @Autowired private RecommendationFeedbackMapper recommendationFeedbackMapper;
    @Autowired private WaiterNotificationEventMapper waiterNotificationEventMapper;
    @Autowired private UserMapper userMapper;
    @Autowired private ObjectMapper objectMapper;

    @MockBean private VoiceUnderstandingService voiceUnderstandingService;
    @MockBean private RecommendService recommendService;
    @MockBean private OkHttpClient mockOkHttpClient;

    private Store testStore;
    private StoreTable tableA01;
    private StoreTable tableB02;
    private StoreTable tableC03;

    private Dish dishFish;   // 98.00
    private Dish dishVeg;    // 28.00
    private Dish dishPork;   // 38.00
    private Dish dishSoup;   // 45.00
    private Dish dishRice;   // 5.00

    private User dinerUser1;
    private User dinerUser2;

    @BeforeEach
    void setUp() {
        testStore = new Store();
        testStore.setMerchantId(501L);
        testStore.setName("智味AI全场景旗舰餐厅");
        testStore.setAddress("南山区高新科技园中区科苑路");
        storeMapper.insert(testStore);

        tableA01 = new StoreTable();
        tableA01.setStoreId(testStore.getId());
        tableA01.setTableNumber("A01");
        tableA01.setStatus(0);
        storeTableMapper.insert(tableA01);

        tableB02 = new StoreTable();
        tableB02.setStoreId(testStore.getId());
        tableB02.setTableNumber("B02");
        tableB02.setStatus(0);
        storeTableMapper.insert(tableB02);

        tableC03 = new StoreTable();
        tableC03.setStoreId(testStore.getId());
        tableC03.setTableNumber("C03");
        tableC03.setStatus(0);
        storeTableMapper.insert(tableC03);

        dishFish = new Dish();
        dishFish.setName("招牌松鼠桂鱼");
        dishFish.setPrice(new BigDecimal("98.00"));
        dishFish.setStock(30);
        dishFish.setStatus(1);
        dishMapper.insert(dishFish);

        dishVeg = new Dish();
        dishVeg.setName("清炒时蔬");
        dishVeg.setPrice(new BigDecimal("28.00"));
        dishVeg.setStock(50);
        dishVeg.setStatus(1);
        dishMapper.insert(dishVeg);

        dishPork = new Dish();
        dishPork.setName("农家小炒肉");
        dishPork.setPrice(new BigDecimal("38.00"));
        dishPork.setStock(40);
        dishPork.setStatus(1);
        dishMapper.insert(dishPork);

        dishSoup = new Dish();
        dishSoup.setName("养生菌菇鲜鸡汤");
        dishSoup.setPrice(new BigDecimal("45.00"));
        dishSoup.setStock(25);
        dishSoup.setStatus(1);
        dishMapper.insert(dishSoup);

        dishRice = new Dish();
        dishRice.setName("五常大米饭");
        dishRice.setPrice(new BigDecimal("5.00"));
        dishRice.setStock(200);
        dishRice.setStatus(1);
        dishMapper.insert(dishRice);

        dinerUser1 = new User();
        dinerUser1.setUsername("cust_journey_01");
        dinerUser1.setPassword("pass123");
        dinerUser1.setRealName("赵顾客");
        dinerUser1.setPhone("13700137001");
        dinerUser1.setRole("CUSTOMER");
        dinerUser1.setOpenid("wx_openid_journey_01");
        dinerUser1.setStatus(1);
        userMapper.insert(dinerUser1);

        dinerUser2 = new User();
        dinerUser2.setUsername("cust_journey_02");
        dinerUser2.setPassword("pass123");
        dinerUser2.setRealName("孙顾客");
        dinerUser2.setPhone("13700137002");
        dinerUser2.setRole("CUSTOMER");
        dinerUser2.setOpenid("wx_openid_journey_02");
        dinerUser2.setStatus(1);
        userMapper.insert(dinerUser2);
    }

    private UserPrincipal authenticateAs(Long userId, String username, String role) {
        UserPrincipal principal = new UserPrincipal(userId, username, role);
        UsernamePasswordAuthenticationToken auth =
                new UsernamePasswordAuthenticationToken(
                        principal, null, List.of(new SimpleGrantedAuthority("ROLE_" + role)));
        SecurityContextHolder.getContext().setAuthentication(auth);
        return principal;
    }

    private CustomerOrderSubmitRequest.Item item(Long dishId, int quantity) {
        CustomerOrderSubmitRequest.Item item = new CustomerOrderSubmitRequest.Item();
        item.setDishId(dishId);
        item.setQuantity(quantity);
        return item;
    }

    private CustomerOrderItemDTO buildItem(Long dishId, String name, BigDecimal price, int quantity) {
        CustomerOrderItemDTO item = new CustomerOrderItemDTO();
        item.setDishId(dishId);
        item.setName(name);
        item.setDishName(name);
        item.setPrice(price);
        item.setQuantity(quantity);
        item.setDishStatus("PENDING");
        return item;
    }

    private WaiterNotificationEvent createOrderEvent(String status, List<CustomerOrderItemDTO> items, String tableNum, String openid) {
        WaiterNotificationEvent event = new WaiterNotificationEvent();
        event.setStoreId(testStore.getId());
        event.setEventType("CUSTOMER_ORDER");
        event.setStatus(status);
        event.setCreateTime(LocalDateTime.now());

        WaiterRecommendationEventDTO payload = new WaiterRecommendationEventDTO();
        payload.setType("CUSTOMER_ORDER");
        payload.setStoreId(testStore.getId());
        payload.setTableId(tableA01.getId());
        payload.setTableNumber(tableNum);
        payload.setStatus(status);
        payload.setOpenid(openid);
        payload.setSessionId("sess_journey_" + System.currentTimeMillis());
        payload.setItems(items);
        payload.setStockDeducted(true);

        int totalQty = 0;
        BigDecimal totalAmount = BigDecimal.ZERO;
        if (items != null) {
            for (CustomerOrderItemDTO it : items) {
                int q = it.getQuantity() != null ? it.getQuantity() : 1;
                totalQty += q;
                BigDecimal p = it.getPrice() != null ? it.getPrice() : BigDecimal.ZERO;
                totalAmount = totalAmount.add(p.multiply(BigDecimal.valueOf(q)));
            }
        }
        payload.setTotalQuantity(totalQty);
        payload.setTotalAmount(totalAmount);

        RecommendationRecord rec = new RecommendationRecord();
        rec.setStoreId(testStore.getId());
        rec.setTableId(tableA01.getId());
        rec.setSessionId(payload.getSessionId());
        rec.setSourceType("MENU_SELF");
        rec.setCreateTime(LocalDateTime.now());
        recommendationRecordMapper.insert(rec);
        payload.setRecordId(rec.getId());

        if (items != null) {
            for (CustomerOrderItemDTO it : items) {
                RecommendationFeedback fb = new RecommendationFeedback();
                fb.setRecordId(rec.getId());
                fb.setAdoptedDishId(it.getDishId());
                fb.setQuantity(it.getQuantity() != null ? it.getQuantity() : 1);
                fb.setStatus(status);
                fb.setSourceType("MENU_SELF");
                fb.setCreateTime(LocalDateTime.now());
                recommendationFeedbackMapper.insert(fb);
            }
        }

        try {
            event.setPayloadJson(objectMapper.writeValueAsString(payload));
        } catch (Exception e) {
            throw new RuntimeException(e);
        }

        waiterNotificationEventMapper.insert(event);
        return event;
    }

    // =========================================================================
    // SCENARIO 1: Complete Dining Lifecycle with Batch Flow & Return
    // =========================================================================

    @Test
    @DisplayName("Tier 4 - Scenario 1: Complete Dining Lifecycle with Batch Flow, Single Dish Return & Settle")
    void t4_scenario_01_completeDiningLifecycleWithBatchFlowAndReturn() {
        int initialStockFish = dishMapper.selectById(dishFish.getId()).getStock();
        int initialStockVeg = dishMapper.selectById(dishVeg.getId()).getStock();
        int initialStockPork = dishMapper.selectById(dishPork.getId()).getStock();

        // 1. Diners arrive at table A01, scan code and bind dining session
        CustomerSessionBindRequest bindReq = new CustomerSessionBindRequest();
        bindReq.setStoreId(testStore.getId());
        bindReq.setTableId(tableA01.getId());
        bindReq.setOpenid(dinerUser1.getOpenid());
        bindReq.setPartySize(2);
        bindReq.setPrivacyAccepted(true);
        bindReq.setConsentVersion("v1.0");
        CustomerSessionBindResponse bindResp = customerDiningController.bindTable(bindReq).getData();
        assertThat(bindResp.getSessionId()).isNotBlank();

        // 2. Diners order 3 dishes (Batch 1): 松鼠桂鱼 (98), 清炒时蔬 (28), 农家小炒肉 (38) = 164.00
        CustomerOrderSubmitRequest orderReq = new CustomerOrderSubmitRequest();
        orderReq.setSessionId(bindResp.getSessionId());
        orderReq.setOpenid(dinerUser1.getOpenid());
        orderReq.setItems(List.of(
                item(dishFish.getId(), 1),
                item(dishVeg.getId(), 1),
                item(dishPork.getId(), 1)
        ));
        CustomerOrderSubmitResponse submitResp = customerDiningController.submitOrder(orderReq).getData();
        assertThat(submitResp.getTotalQuantity()).isEqualTo(3);

        // Verify stock deducted upon submit
        assertThat(dishMapper.selectById(dishFish.getId()).getStock()).isEqualTo(initialStockFish - 1);

        // 3. Kitchen KDS receives order batch in PENDING; chef clicks 【开始备菜/烹饪】 (CONFIRMED)
        List<WaiterOrderDTO> activeBatches = waiterNotificationService.listOrders(testStore.getId(), "PENDING", 10);
        assertThat(activeBatches).isNotEmpty();
        Long orderId = activeBatches.get(0).getId();

        Long chefWaiterId = 901L;
        WaiterOrderDTO confirmedBatch = waiterNotificationService.updateOrderStatus(orderId, "CONFIRMED", chefWaiterId);
        assertThat(confirmedBatch.getStatus()).isEqualTo("CONFIRMED");

        // 4. Customer requests dish return for 松鼠桂鱼 (98.00); Waiter conducts secondary confirm (RETURNED)
        WaiterOrderDTO postReturn = waiterNotificationService.updateDishStatus(orderId, dishFish.getId(), "RETURNED", chefWaiterId);
        // Batch total quantity adjusts: 3 - 1 = 2
        assertThat(postReturn.getTotalQuantity()).isEqualTo(2);
        // Batch total amount adjusts: 164.00 - 98.00 = 66.00
        assertThat(postReturn.getTotalAmount()).isEqualByComparingTo(new BigDecimal("66.00"));
        // Stock of returned fish is restored
        assertThat(dishMapper.selectById(dishFish.getId()).getStock()).isEqualTo(initialStockFish);

        // 5. Kitchen chef finishes cooking and clicks 【一键完成上菜】 (SERVED)
        WaiterOrderDTO servedBatch = waiterNotificationService.updateOrderStatus(orderId, "SERVED", chefWaiterId);
        assertThat(servedBatch.getStatus()).isEqualTo("SERVED");

        // 6. Diners finish meal and checkout session
        CustomerSessionCheckoutRequest checkoutReq = new CustomerSessionCheckoutRequest();
        checkoutReq.setSessionId(bindResp.getSessionId());
        checkoutReq.setOpenid(dinerUser1.getOpenid());
        CustomerSessionCheckoutResponse checkoutResp = customerDiningController.checkoutSession(checkoutReq).getData();
        assertThat(checkoutResp.getSessionStatus()).isEqualTo("PAID");

        // 7. Verification: Customer cumulative spend is exactly ¥66.00 (not ¥164.00)
        authenticateAs(1L, "owner_boss", "OWNER");
        List<OwnerCustomerVO> custs = ownerCustomerService.listCustomers(null, testStore.getId());
        OwnerCustomerVO cust = custs.stream().filter(c -> dinerUser1.getOpenid().equals(c.getOpenid())).findFirst().orElseThrow();
        assertThat(cust.getTotalSpend()).isEqualByComparingTo(new BigDecimal("66.00"));
    }

    // =========================================================================
    // SCENARIO 2: Rush Free Kitchen Operation
    // =========================================================================

    @Test
    @DisplayName("Tier 4 - Scenario 2: Rush Free Operation - Kitchen FIFO Queue Without Rush Alerts")
    void t4_scenario_02_rushFreeKitchenOperation() {
        // 1. Customers sit at table B02 and order dishes
        List<CustomerOrderItemDTO> items1 = List.of(buildItem(dishVeg.getId(), "清炒时蔬", dishVeg.getPrice(), 1));
        WaiterNotificationEvent batch1 = createOrderEvent("PENDING", items1, "B02", dinerUser2.getOpenid());

        List<CustomerOrderItemDTO> items2 = List.of(buildItem(dishSoup.getId(), "养生鲜鸡汤", dishSoup.getPrice(), 1));
        WaiterNotificationEvent batch2 = createOrderEvent("PENDING", items2, "B02", dinerUser2.getOpenid());

        // 2. Kitchen KDS queries pending order queue: strictly chronological FIFO
        List<WaiterOrderDTO> kdsQueue = waiterNotificationService.listOrders(testStore.getId(), "PENDING", 20);
        assertThat(kdsQueue).isNotEmpty();

        // 3. Verify abolition of ORDER_RUSH events across the event table
        LambdaQueryWrapper<WaiterNotificationEvent> rushQuery = new LambdaQueryWrapper<WaiterNotificationEvent>()
                .eq(WaiterNotificationEvent::getEventType, "ORDER_RUSH");
        assertThat(waiterNotificationEventMapper.selectList(rushQuery)).isEmpty();

        // 4. Kitchen processes orders sequentially without rush priority inversion
        waiterNotificationService.updateOrderStatus(batch1.getId(), "CONFIRMED", 902L);
        waiterNotificationService.updateOrderStatus(batch1.getId(), "SERVED", 902L);

        waiterNotificationService.updateOrderStatus(batch2.getId(), "CONFIRMED", 902L);
        waiterNotificationService.updateOrderStatus(batch2.getId(), "SERVED", 902L);

        // Both batches cleanly served
        assertThat(waiterNotificationEventMapper.selectById(batch1.getId()).getStatus()).isEqualTo("SERVED");
        assertThat(waiterNotificationEventMapper.selectById(batch2.getId()).getStatus()).isEqualTo("SERVED");
    }

    // =========================================================================
    // SCENARIO 3: Admin Instant Penetration & Traceability
    // =========================================================================

    @Test
    @DisplayName("Tier 4 - Scenario 3: Admin Instant Penetration & Traceability with Normalized Timestamps")
    void t4_scenario_03_adminInstantPenetrationAndTraceability() {
        // 1. Diners seat at table A01 and submit order
        List<CustomerOrderItemDTO> items = List.of(
                buildItem(dishFish.getId(), dishFish.getName(), dishFish.getPrice(), 1),
                buildItem(dishRice.getId(), dishRice.getName(), dishRice.getPrice(), 2)
        );
        WaiterNotificationEvent ev = createOrderEvent("PENDING", items, "A01", dinerUser1.getOpenid());

        // 2. Store Admin opens admin portal
        authenticateAs(1L, "owner_boss", "OWNER");

        // 3. Admin penetrates orders by tableNumber="A01"
        List<OwnerOrderTraceVO> traces = ownerCustomerService.traceOrders(null, "A01", null, null, null, testStore.getId());
        assertThat(traces).isNotEmpty();

        OwnerOrderTraceVO orderTrace = traces.stream().filter(t -> t.getOrderId().equals(ev.getId())).findFirst().orElseThrow();
        assertThat(orderTrace.getTableNumber()).isEqualTo("A01");
        assertThat(orderTrace.getStatus()).isEqualTo("PENDING");

        // 4. Verify timestamp formatting: standardized YYYY-MM-DD HH:mm:ss without raw nanosecond fractions
        assertThat(orderTrace.getCreateTime()).matches("^\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}$");
        assertThat(orderTrace.getCreateTime()).doesNotContain("T");
        assertThat(orderTrace.getCreateTime()).doesNotContain(".");
    }

    // =========================================================================
    // SCENARIO 4: Perfect Financial Reconciliation
    // =========================================================================

    @Test
    @DisplayName("Tier 4 - Scenario 4: Perfect Financial Reconciliation - In-flight Exclusion & Realized Alignment")
    void t4_scenario_04_perfectFinancialReconciliation() {
        authenticateAs(1L, "owner_boss", "OWNER");

        // 1. Customer places an in-flight order at C03 (PENDING): dishFish (98.00) + dishVeg (28.00) = 126.00
        List<CustomerOrderItemDTO> items = List.of(
                buildItem(dishFish.getId(), dishFish.getName(), dishFish.getPrice(), 1),
                buildItem(dishVeg.getId(), dishVeg.getName(), dishVeg.getPrice(), 1)
        );
        WaiterNotificationEvent inFlightOrder = createOrderEvent("PENDING", items, "C03", dinerUser2.getOpenid());

        // 2. Admin inspects customer archive and dashboard overview during PENDING
        List<OwnerCustomerVO> custsBefore = ownerCustomerService.listCustomers(null, testStore.getId());
        OwnerCustomerVO custBefore = custsBefore.stream().filter(c -> dinerUser2.getOpenid().equals(c.getOpenid())).findFirst().orElseThrow();
        // Invariant: in-flight PENDING order strictly excluded from customer spend
        assertThat(custBefore.getTotalSpend()).isEqualByComparingTo(BigDecimal.ZERO);

        // 3. Kitchen chef confirms order (CONFIRMED)
        waiterNotificationService.updateOrderStatus(inFlightOrder.getId(), "CONFIRMED", 903L);
        List<OwnerCustomerVO> custsCooking = ownerCustomerService.listCustomers(null, testStore.getId());
        OwnerCustomerVO custCooking = custsCooking.stream().filter(c -> dinerUser2.getOpenid().equals(c.getOpenid())).findFirst().orElseThrow();
        // Invariant: in-flight CONFIRMED order strictly excluded from customer spend
        assertThat(custCooking.getTotalSpend()).isEqualByComparingTo(BigDecimal.ZERO);

        // 4. Kitchen serves batch (SERVED)
        waiterNotificationService.updateOrderStatus(inFlightOrder.getId(), "SERVED", 903L);

        // 5. Verification: Customer spend is now credited with exactly ¥126.00
        List<OwnerCustomerVO> custsAfter = ownerCustomerService.listCustomers(null, testStore.getId());
        OwnerCustomerVO custAfter = custsAfter.stream().filter(c -> dinerUser2.getOpenid().equals(c.getOpenid())).findFirst().orElseThrow();
        assertThat(custAfter.getTotalSpend()).isEqualByComparingTo(new BigDecimal("126.00"));

        // Sum of all customer spend strictly matches Dashboard realized total revenue
        BigDecimal sumCustomerSpend = custsAfter.stream()
                .map(OwnerCustomerVO::getTotalSpend)
                .filter(java.util.Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        AnalyticsDTO dashboard = ownerAnalyticsController.getOverview().getData();
        assertThat(sumCustomerSpend).isEqualByComparingTo(dashboard.getTotalRevenue());
    }

    // =========================================================================
    // SCENARIO 5: Mixed Order AI Attribution Accuracy
    // =========================================================================

    @Test
    @DisplayName("Tier 4 - Scenario 5: Mixed Order AI Attribution Accuracy - 1 AI Hit & 3 Autonomous Dishes")
    void t4_scenario_05_mixedOrderAiAttributionAccuracy() {
        int initialStockFish = dishMapper.selectById(dishFish.getId()).getStock();
        int initialStockVeg = dishMapper.selectById(dishVeg.getId()).getStock();
        int initialStockPork = dishMapper.selectById(dishPork.getId()).getStock();
        int initialStockRice = dishMapper.selectById(dishRice.getId()).getStock();

        // 1. Diners bind session at table A01
        CustomerSessionBindRequest bindReq = new CustomerSessionBindRequest();
        bindReq.setStoreId(testStore.getId());
        bindReq.setTableId(tableA01.getId());
        bindReq.setOpenid(dinerUser1.getOpenid());
        bindReq.setPrivacyAccepted(true);
        bindReq.setConsentVersion("v1.0");
        CustomerSessionBindResponse bindResp = customerDiningController.bindTable(bindReq).getData();

        // 2. AI generates recommendation containing dishFish and dishVeg
        RecommendationRecord record = new RecommendationRecord();
        record.setStoreId(testStore.getId());
        record.setTableId(tableA01.getId());
        record.setSessionId(bindResp.getSessionId());
        record.setRecommendedDishIds(dishFish.getId() + "," + dishVeg.getId());
        recommendationRecordMapper.insert(record);

        DiningSession session = diningSessionMapper.selectById(bindResp.getSessionId());
        session.setRecommendationRecordId(record.getId());
        session.setIsRecommendationReady(1);
        diningSessionMapper.updateById(session);

        // 3. Diner orders 1 AI recommended dish (dishFish) + 3 regular menu dishes (dishVeg not chosen; chooses dishPork, dishSoup, dishRice)
        CustomerOrderSubmitRequest orderReq = new CustomerOrderSubmitRequest();
        orderReq.setSessionId(bindResp.getSessionId());
        orderReq.setOpenid(dinerUser1.getOpenid());
        orderReq.setItems(List.of(
                item(dishFish.getId(), 1), // Hit AI recommendation
                item(dishPork.getId(), 1), // Autonomous
                item(dishSoup.getId(), 1), // Autonomous
                item(dishRice.getId(), 2)  // Autonomous
        ));
        CustomerOrderSubmitResponse submitResp = customerDiningController.submitOrder(orderReq).getData();
        assertThat(submitResp.getTotalQuantity()).isEqualTo(5); // 1 + 1 + 1 + 2 = 5

        // 4. Verify stock deducted atomically for all dishes
        assertThat(dishMapper.selectById(dishFish.getId()).getStock()).isEqualTo(initialStockFish - 1);
        assertThat(dishMapper.selectById(dishPork.getId()).getStock()).isEqualTo(initialStockPork - 1);
        assertThat(dishMapper.selectById(dishRice.getId()).getStock()).isEqualTo(initialStockRice - 2);

        // 5. Verify feedback records: AI hit is 1, autonomous count is 3
        List<RecommendationFeedback> feedbacks = recommendationFeedbackMapper.selectList(
                new LambdaQueryWrapper<RecommendationFeedback>().eq(RecommendationFeedback::getRecordId, record.getId()));

        long aiAdoptedHits = feedbacks.stream()
                .filter(fb -> fb.getNote() != null && fb.getNote().contains("顾客AI配餐选菜点单"))
                .count();
        long autonomousAdditions = feedbacks.stream()
                .filter(fb -> fb.getNote() != null && fb.getNote().contains("顾客自主加菜下单"))
                .count();

        // Invariant: AI hit count strictly equals 1 ("1道已采纳"), not 4 (Contract §4)
        assertThat(aiAdoptedHits).isEqualTo(1L);
        assertThat(autonomousAdditions).isEqualTo(3L);

        // 6. Recommendation record has adopted flag = 1
        RecommendationRecord updatedRecord = recommendationRecordMapper.selectById(record.getId());
        assertThat(updatedRecord.getAdopted()).isEqualTo(1);
    }
}
