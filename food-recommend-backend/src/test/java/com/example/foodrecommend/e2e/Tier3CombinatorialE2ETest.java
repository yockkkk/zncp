package com.example.foodrecommend.e2e;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.foodrecommend.common.Result;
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
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tier 3: Combinatorial & Cross-Feature Interaction E2E Test Suite.
 * Covers pairwise and multi-feature interaction scenarios across R1 - R4:
 * - Scenario 1: Batch Flow + Dish Return + Revenue Closing (t3_combo_01)
 * - Scenario 2: AI Recommendation + Autonomous Self-Ordering + Admin Penetration (t3_combo_02)
 * - Scenario 3: Multi-Table Concurrent Dining + Table Search + Financial Isolation (t3_combo_03)
 * - Scenario 4: Batch Flow + Full Dish Return Cascade + Stock Restoration (t3_combo_04)
 * - Scenario 5: Multi-Batch Incremental Ordering + Partial Return + Session Closing (t3_combo_05)
 */
@SpringBootTest
@Sql("classpath:db/schema.sql")
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:tier3_combo_e2e;MODE=MySQL;DATABASE_TO_UPPER=false;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "privacy.crypto.secret=it-privacy-secret-at-least-32-bytes",
        "customer.rate-limit.daily-ai-limit=50",
        "jwt.secret=test-secret-for-jwt-provider-at-least-32-bytes",
        "jwt.expiration=86400000"
})
public class Tier3CombinatorialE2ETest {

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
    private Dish dishA; // 98.00
    private Dish dishB; // 28.00
    private Dish dishC; // 38.00
    private User customerUser1;
    private User customerUser2;

    @BeforeEach
    void setUp() {
        testStore = new Store();
        testStore.setMerchantId(401L);
        testStore.setName("智味组合测试店");
        testStore.setAddress("科技园南区组合大道");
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

        dishA = new Dish();
        dishA.setName("招牌松鼠桂鱼");
        dishA.setPrice(new BigDecimal("98.00"));
        dishA.setStock(30);
        dishA.setStatus(1);
        dishMapper.insert(dishA);

        dishB = new Dish();
        dishB.setName("清炒时蔬");
        dishB.setPrice(new BigDecimal("28.00"));
        dishB.setStock(50);
        dishB.setStatus(1);
        dishMapper.insert(dishB);

        dishC = new Dish();
        dishC.setName("农家小炒肉");
        dishC.setPrice(new BigDecimal("38.00"));
        dishC.setStock(40);
        dishC.setStatus(1);
        dishMapper.insert(dishC);

        customerUser1 = new User();
        customerUser1.setUsername("cust_combo_01");
        customerUser1.setPassword("pass123");
        customerUser1.setRealName("李顾客");
        customerUser1.setPhone("13900139001");
        customerUser1.setRole("CUSTOMER");
        customerUser1.setOpenid("wx_openid_combo_01");
        customerUser1.setStatus(1);
        userMapper.insert(customerUser1);

        customerUser2 = new User();
        customerUser2.setUsername("cust_combo_02");
        customerUser2.setPassword("pass123");
        customerUser2.setRealName("王顾客");
        customerUser2.setPhone("13900139002");
        customerUser2.setRole("CUSTOMER");
        customerUser2.setOpenid("wx_openid_combo_02");
        customerUser2.setStatus(1);
        userMapper.insert(customerUser2);
    }

    private UserPrincipal authenticateAs(Long userId, String username, String role) {
        UserPrincipal principal = new UserPrincipal(userId, username, role);
        UsernamePasswordAuthenticationToken auth =
                new UsernamePasswordAuthenticationToken(
                        principal, null, List.of(new SimpleGrantedAuthority("ROLE_" + role)));
        SecurityContextHolder.getContext().setAuthentication(auth);
        return principal;
    }

    private CustomerOrderSubmitRequest.Item submitItem(Long dishId, int quantity) {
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
        payload.setSessionId("sess_" + System.currentTimeMillis());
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

        try {
            event.setPayloadJson(objectMapper.writeValueAsString(payload));
        } catch (Exception e) {
            throw new RuntimeException(e);
        }

        waiterNotificationEventMapper.insert(event);
        return event;
    }

    // =========================================================================
    // SCENARIO 1: Batch Flow + Dish Return + Revenue Closing
    // =========================================================================

    @Test
    @DisplayName("Tier 3 - Scenario 1: Batch Flow + Single Dish Return + Exact Revenue Closing")
    void t3_combo_01_batchFlow_dishReturn_revenueClosing() {
        int initialStockA = dishMapper.selectById(dishA.getId()).getStock();

        // Step 1: Customer sits at A01, orders 3 dishes: dishA (98.00), dishB (28.00), dishC (38.00) = 164.00
        List<CustomerOrderItemDTO> items = List.of(
                buildItem(dishA.getId(), dishA.getName(), dishA.getPrice(), 1),
                buildItem(dishB.getId(), dishB.getName(), dishB.getPrice(), 1),
                buildItem(dishC.getId(), dishC.getName(), dishC.getPrice(), 1)
        );
        WaiterNotificationEvent ev = createOrderEvent("PENDING", items, "A01", customerUser1.getOpenid());
        Long orderId = ev.getId();

        // Step 2: Chef accepts order (CONFIRMED)
        Long waiterId = 801L;
        waiterNotificationService.updateOrderStatus(orderId, "CONFIRMED", waiterId);

        // Step 3: Customer returns dishA (98.00) with secondary confirmation
        WaiterOrderDTO postReturn = waiterNotificationService.updateDishStatus(orderId, dishA.getId(), "RETURNED", waiterId);
        // Recalculated total quantity: 3 - 1 = 2
        assertThat(postReturn.getTotalQuantity()).isEqualTo(2);
        // Recalculated total amount: 164.00 - 98.00 = 66.00
        assertThat(postReturn.getTotalAmount()).isEqualByComparingTo(new BigDecimal("66.00"));
        // Stock for dishA restored
        assertThat(dishMapper.selectById(dishA.getId()).getStock()).isEqualTo(initialStockA + 1);

        // Step 4: Waiter completes one-click batch serving (SERVED)
        WaiterOrderDTO served = waiterNotificationService.updateOrderStatus(orderId, "SERVED", waiterId);
        assertThat(served.getStatus()).isEqualTo("SERVED");

        // Step 5: Verify customer cumulative spend is exactly ¥66.00 (excluding the returned ¥98.00 dish)
        authenticateAs(1L, "owner_boss", "OWNER");
        List<OwnerCustomerVO> customers = ownerCustomerService.listCustomers(null, testStore.getId());
        OwnerCustomerVO cust = customers.stream().filter(c -> customerUser1.getOpenid().equals(c.getOpenid())).findFirst().orElseThrow();
        assertThat(cust.getTotalSpend()).isEqualByComparingTo(new BigDecimal("66.00"));
    }

    // =========================================================================
    // SCENARIO 2: AI Recommendation + Autonomous Self-Ordering + Admin Penetration
    // =========================================================================

    @Test
    @DisplayName("Tier 2 - Scenario 2: AI Recommendation + Self-Ordering + Instant Admin Penetration")
    void t3_combo_02_aiRecommendation_selfOrdering_adminPenetration() {
        // Step 1: Customer binds table A01
        CustomerSessionBindRequest bindReq = new CustomerSessionBindRequest();
        bindReq.setStoreId(testStore.getId());
        bindReq.setTableId(tableA01.getId());
        bindReq.setOpenid(customerUser1.getOpenid());
        bindReq.setPrivacyAccepted(true);
        bindReq.setConsentVersion("v1.0");
        CustomerSessionBindResponse bindResp = customerDiningController.bindTable(bindReq).getData();

        // Step 2: AI recommendation generated with dishA (98.00)
        RecommendationRecord record = new RecommendationRecord();
        record.setStoreId(testStore.getId());
        record.setTableId(tableA01.getId());
        record.setSessionId(bindResp.getSessionId());
        record.setRecommendedDishIds(dishA.getId().toString());
        recommendationRecordMapper.insert(record);

        DiningSession session = diningSessionMapper.selectById(bindResp.getSessionId());
        session.setRecommendationRecordId(record.getId());
        session.setIsRecommendationReady(1);
        diningSessionMapper.updateById(session);

        // Step 3: Customer submits mixed order: 1 AI dish (dishA) + 2 autonomous dishes (dishB, dishC)
        CustomerOrderSubmitRequest orderReq = new CustomerOrderSubmitRequest();
        orderReq.setSessionId(bindResp.getSessionId());
        orderReq.setOpenid(customerUser1.getOpenid());
        orderReq.setItems(List.of(
                submitItem(dishA.getId(), 1), // AI hit
                submitItem(dishB.getId(), 1), // autonomous
                submitItem(dishC.getId(), 1)  // autonomous
        ));
        CustomerOrderSubmitResponse submitResp = customerDiningController.submitOrder(orderReq).getData();
        assertThat(submitResp.getTotalQuantity()).isEqualTo(3);

        // Step 4: Admin immediately penetrates the order by table A01
        authenticateAs(1L, "owner_boss", "OWNER");
        List<OwnerOrderTraceVO> traces = ownerCustomerService.traceOrders(null, "A01", null, null, null, testStore.getId());
        assertThat(traces).isNotEmpty();
        OwnerOrderTraceVO trace = traces.get(0);

        // Verify table and normalized timestamp
        assertThat(trace.getTableNumber()).isEqualTo("A01");
        assertThat(trace.getCreateTime()).matches("^\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}$");

        // Step 5: Verify AI attribution separation
        List<RecommendationFeedback> fbs = recommendationFeedbackMapper.selectList(
                new LambdaQueryWrapper<RecommendationFeedback>().eq(RecommendationFeedback::getRecordId, record.getId()));
        long aiHits = fbs.stream().filter(f -> f.getNote() != null && f.getNote().contains("顾客AI配餐选菜点单")).count();
        long selfHits = fbs.stream().filter(f -> f.getNote() != null && f.getNote().contains("顾客自主加菜下单")).count();

        assertThat(aiHits).isEqualTo(1L);
        assertThat(selfHits).isEqualTo(2L);
    }

    // =========================================================================
    // SCENARIO 3: Multi-Table Concurrent Dining + Table Search + Financial Isolation
    // =========================================================================

    @Test
    @DisplayName("Tier 3 - Scenario 3: Multi-Table Concurrent Orders + Case-Insensitive Search + Financial Isolation")
    void t3_combo_03_multiTableConcurrentDining_tableSearch_financialIsolation() {
        authenticateAs(1L, "owner_boss", "OWNER");

        // Table A01: served batch of dishA (98.00) + dishB (28.00) = 126.00
        WaiterNotificationEvent evA = createOrderEvent("PENDING", List.of(
                buildItem(dishA.getId(), dishA.getName(), dishA.getPrice(), 1),
                buildItem(dishB.getId(), dishB.getName(), dishB.getPrice(), 1)
        ), "A01", customerUser1.getOpenid());
        waiterNotificationService.updateOrderStatus(evA.getId(), "CONFIRMED", 701L);
        waiterNotificationService.updateOrderStatus(evA.getId(), "SERVED", 701L);

        // Table B02: in-flight PENDING batch of dishC (38.00)
        WaiterNotificationEvent evB = createOrderEvent("PENDING", List.of(
                buildItem(dishC.getId(), dishC.getName(), dishC.getPrice(), 1)
        ), "B02", customerUser2.getOpenid());

        // Step 1: Case-insensitive search on table "a01" and "b02"
        List<OwnerCustomerVO> resA = ownerCustomerService.listCustomers("a01", testStore.getId());
        List<OwnerCustomerVO> resB = ownerCustomerService.listCustomers("B02", testStore.getId());
        assertThat(resA).isNotEmpty();
        assertThat(resA.get(0).getLastTableNumber()).isEqualToIgnoringCase("A01");

        // Step 2: Financial isolation: customerUser1 has 126.00, customerUser2 has 0.00 (in-flight PENDING excluded)
        List<OwnerCustomerVO> allCusts = ownerCustomerService.listCustomers(null, testStore.getId());
        OwnerCustomerVO cust1 = allCusts.stream().filter(c -> customerUser1.getOpenid().equals(c.getOpenid())).findFirst().orElseThrow();
        OwnerCustomerVO cust2 = allCusts.stream().filter(c -> customerUser2.getOpenid().equals(c.getOpenid())).findFirst().orElseThrow();

        assertThat(cust1.getTotalSpend()).isEqualByComparingTo(new BigDecimal("126.00"));
        assertThat(cust2.getTotalSpend()).isEqualByComparingTo(BigDecimal.ZERO);
    }

    // =========================================================================
    // SCENARIO 4: Batch Flow + Full Dish Return Cascade + Stock Restoration
    // =========================================================================

    @Test
    @DisplayName("Tier 3 - Scenario 4: Batch Flow + Full Dish Return Cascade + Complete Stock Restoration")
    void t3_combo_04_batchFlow_fullReturnCascade_stockRestoration() {
        int initialStockB = dishMapper.selectById(dishB.getId()).getStock();
        int initialStockC = dishMapper.selectById(dishC.getId()).getStock();

        List<CustomerOrderItemDTO> items = List.of(
                buildItem(dishB.getId(), dishB.getName(), dishB.getPrice(), 2),
                buildItem(dishC.getId(), dishC.getName(), dishC.getPrice(), 1)
        );
        WaiterNotificationEvent ev = createOrderEvent("PENDING", items, "A01", customerUser1.getOpenid());
        Long orderId = ev.getId();

        // Chef confirms order
        waiterNotificationService.updateOrderStatus(orderId, "CONFIRMED", 802L);

        // Customer returns dishB (qty 2)
        waiterNotificationService.updateDishStatus(orderId, dishB.getId(), "RETURNED", 802L);
        // Customer returns dishC (qty 1) -> all dishes returned!
        WaiterOrderDTO postReturn = waiterNotificationService.updateDishStatus(orderId, dishC.getId(), "RETURNED", 802L);

        // Cascade to CANCELLED
        assertThat(postReturn.getStatus()).isEqualTo("CANCELLED");
        assertThat(postReturn.getTotalQuantity()).isEqualTo(0);
        assertThat(postReturn.getTotalAmount()).isEqualByComparingTo(BigDecimal.ZERO);

        // Stock for both dishes fully restored
        assertThat(dishMapper.selectById(dishB.getId()).getStock()).isEqualTo(initialStockB + 2);
        assertThat(dishMapper.selectById(dishC.getId()).getStock()).isEqualTo(initialStockC + 1);

        // Verify zero customer spend
        authenticateAs(1L, "owner_boss", "OWNER");
        List<OwnerCustomerVO> custs = ownerCustomerService.listCustomers(null, testStore.getId());
        OwnerCustomerVO cust = custs.stream().filter(c -> customerUser1.getOpenid().equals(c.getOpenid())).findFirst().orElseThrow();
        assertThat(cust.getTotalSpend()).isEqualByComparingTo(BigDecimal.ZERO);
    }

    // =========================================================================
    // SCENARIO 5: Multi-Batch Incremental Ordering + Partial Return + Session Closing
    // =========================================================================

    @Test
    @DisplayName("Tier 3 - Scenario 5: Multi-Batch Incremental Ordering + Partial Return + Session Closing")
    void t3_combo_05_multiBatchIncrementalOrdering_partialReturn_sessionClosing() {
        // Customer sits at A01 and opens session
        CustomerSessionBindRequest bindReq = new CustomerSessionBindRequest();
        bindReq.setStoreId(testStore.getId());
        bindReq.setTableId(tableA01.getId());
        bindReq.setOpenid(customerUser1.getOpenid());
        bindReq.setPrivacyAccepted(true);
        bindReq.setConsentVersion("v1.0");
        CustomerSessionBindResponse bindResp = customerDiningController.bindTable(bindReq).getData();

        // Batch 1: dishA (98.00) + dishB (28.00) = 126.00
        WaiterNotificationEvent batch1 = createOrderEvent("PENDING", List.of(
                buildItem(dishA.getId(), dishA.getName(), dishA.getPrice(), 1),
                buildItem(dishB.getId(), dishB.getName(), dishB.getPrice(), 1)
        ), "A01", customerUser1.getOpenid());
        waiterNotificationService.updateOrderStatus(batch1.getId(), "CONFIRMED", 803L);
        waiterNotificationService.updateOrderStatus(batch1.getId(), "SERVED", 803L);

        // Batch 2 (add-on): dishB (28.00) + dishC (38.00) = 66.00
        WaiterNotificationEvent batch2 = createOrderEvent("PENDING", List.of(
                buildItem(dishB.getId(), dishB.getName(), dishB.getPrice(), 1),
                buildItem(dishC.getId(), dishC.getName(), dishC.getPrice(), 1)
        ), "A01", customerUser1.getOpenid());
        waiterNotificationService.updateOrderStatus(batch2.getId(), "CONFIRMED", 803L);

        // Return dishC (38.00) from Batch 2
        waiterNotificationService.updateDishStatus(batch2.getId(), dishC.getId(), "RETURNED", 803L);
        // Serve remaining dishB from Batch 2 (28.00)
        waiterNotificationService.updateOrderStatus(batch2.getId(), "SERVED", 803L);

        // Customer checkout
        CustomerSessionCheckoutRequest checkReq = new CustomerSessionCheckoutRequest();
        checkReq.setSessionId(bindResp.getSessionId());
        checkReq.setOpenid(customerUser1.getOpenid());
        CustomerSessionCheckoutResponse checkResp = customerDiningController.checkoutSession(checkReq).getData();
        assertThat(checkResp.getSessionStatus()).isEqualTo("PAID");

        // Total realized spend: Batch 1 (126.00) + Batch 2 after return (28.00) = 154.00
        authenticateAs(1L, "owner_boss", "OWNER");
        List<OwnerCustomerVO> custs = ownerCustomerService.listCustomers(null, testStore.getId());
        OwnerCustomerVO cust = custs.stream().filter(c -> customerUser1.getOpenid().equals(c.getOpenid())).findFirst().orElseThrow();
        assertThat(cust.getTotalSpend()).isEqualByComparingTo(new BigDecimal("154.00"));
    }
}
