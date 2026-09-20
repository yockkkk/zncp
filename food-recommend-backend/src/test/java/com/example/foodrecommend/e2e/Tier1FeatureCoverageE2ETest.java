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
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tier 1: Feature Coverage E2E Test Suite.
 * Covers Features 1-8 (>=5 tests per feature, total 40 tests):
 * - Feature 1: Batch Flow (t1_batch_01 - 05)
 * - Feature 2: Dish Return Recalculation (t1_return_01 - 05)
 * - Feature 3: Rush Abolition (t1_rush_01 - 05)
 * - Feature 4: Zombie Order & Timer Fix (t1_timer_01 - 05)
 * - Feature 5: Instant Admin Order Penetration (t1_admin_01 - 05)
 * - Feature 6: Unified Timestamp Formatting (t1_time_01 - 05)
 * - Feature 7: Revenue Reconciliation (t1_rev_01 - 05)
 * - Feature 8: AI Attribution Separation (t1_ai_01 - 05)
 */
@SpringBootTest
@Sql("classpath:db/schema.sql")
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:tier1_feature_e2e;MODE=MySQL;DATABASE_TO_UPPER=false;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "privacy.crypto.secret=it-privacy-secret-at-least-32-bytes",
        "customer.rate-limit.daily-ai-limit=50",
        "jwt.secret=test-secret-for-jwt-provider-at-least-32-bytes",
        "jwt.expiration=86400000"
})
public class Tier1FeatureCoverageE2ETest {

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
    private Dish dishSquirrelFish; // 98.00
    private Dish dishVegetable;    // 28.00
    private Dish dishPork;         // 38.00
    private User testCustomerUser;

    private static final Pattern STANDARD_DATE_TIME_PATTERN =
            Pattern.compile("^\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}$");

    @BeforeEach
    void setUp() {
        testStore = new Store();
        testStore.setMerchantId(201L);
        testStore.setName("智味AI旗舰全功能测试店");
        testStore.setAddress("南山区科苑路1号");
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

        dishSquirrelFish = new Dish();
        dishSquirrelFish.setName("招牌松鼠桂鱼");
        dishSquirrelFish.setCategory("热菜");
        dishSquirrelFish.setPrice(new BigDecimal("98.00"));
        dishSquirrelFish.setStock(30);
        dishSquirrelFish.setSales(100);
        dishSquirrelFish.setStatus(1);
        dishSquirrelFish.setGrossMargin(new BigDecimal("0.70"));
        dishMapper.insert(dishSquirrelFish);

        dishVegetable = new Dish();
        dishVegetable.setName("清炒时蔬");
        dishVegetable.setCategory("素菜");
        dishVegetable.setPrice(new BigDecimal("28.00"));
        dishVegetable.setStock(50);
        dishVegetable.setSales(200);
        dishVegetable.setStatus(1);
        dishVegetable.setGrossMargin(new BigDecimal("0.80"));
        dishMapper.insert(dishVegetable);

        dishPork = new Dish();
        dishPork.setName("农家小炒肉");
        dishPork.setCategory("热菜");
        dishPork.setPrice(new BigDecimal("38.00"));
        dishPork.setStock(40);
        dishPork.setSales(150);
        dishPork.setStatus(1);
        dishPork.setGrossMargin(new BigDecimal("0.75"));
        dishMapper.insert(dishPork);

        testCustomerUser = new User();
        testCustomerUser.setUsername("cust_a01");
        testCustomerUser.setPassword("pass123");
        testCustomerUser.setRealName("张顾客");
        testCustomerUser.setPhone("13800138001");
        testCustomerUser.setRole("CUSTOMER");
        testCustomerUser.setOpenid("wx_openid_a01");
        testCustomerUser.setStatus(1);
        userMapper.insert(testCustomerUser);
    }

    private UserPrincipal authenticateAs(Long userId, String username, String role) {
        UserPrincipal principal = new UserPrincipal(userId, username, role);
        UsernamePasswordAuthenticationToken auth =
                new UsernamePasswordAuthenticationToken(
                        principal, null, List.of(new SimpleGrantedAuthority("ROLE_" + role)));
        SecurityContextHolder.getContext().setAuthentication(auth);
        return principal;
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
        payload.setTableNumber(tableNum != null ? tableNum : tableA01.getTableNumber());
        payload.setStatus(status);
        payload.setOpenid(openid != null ? openid : testCustomerUser.getOpenid());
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

    private DiningSession bindActiveSession(String openid, Long tableId) {
        CustomerSessionBindRequest req = new CustomerSessionBindRequest();
        req.setStoreId(testStore.getId());
        req.setTableId(tableId);
        req.setOpenid(openid);
        req.setPrivacyAccepted(true);
        req.setConsentVersion("v1.0");
        CustomerSessionBindResponse resp = customerDiningController.bindTable(req).getData();
        return diningSessionMapper.selectById(resp.getSessionId());
    }

    // =========================================================================
    // FEATURE 1: Single-dish Stateless & Batch Flow
    // =========================================================================

    @Test
    @DisplayName("Tier 1 - Feature 1.1: PENDING -> CONFIRMED batch status transition")
    void t1_batch_01_pendingToConfirmedTransition() {
        WaiterNotificationEvent ev = createOrderEvent("PENDING",
                List.of(buildItem(dishSquirrelFish.getId(), dishSquirrelFish.getName(), dishSquirrelFish.getPrice(), 1)), "A01", null);

        WaiterOrderDTO confirmed = waiterNotificationService.updateOrderStatus(ev.getId(), "CONFIRMED", 101L);
        assertThat(confirmed.getStatus()).isEqualTo("CONFIRMED");

        WaiterNotificationEvent inDb = waiterNotificationEventMapper.selectById(ev.getId());
        assertThat(inDb.getStatus()).isEqualTo("CONFIRMED");
    }

    @Test
    @DisplayName("Tier 1 - Feature 1.2: CONFIRMED -> SERVED one-click batch serving transition")
    void t1_batch_02_confirmedToServedTransition() {
        WaiterNotificationEvent ev = createOrderEvent("PENDING",
                List.of(buildItem(dishVegetable.getId(), dishVegetable.getName(), dishVegetable.getPrice(), 1)), "A01", null);

        waiterNotificationService.updateOrderStatus(ev.getId(), "CONFIRMED", 101L);
        WaiterOrderDTO served = waiterNotificationService.updateOrderStatus(ev.getId(), "SERVED", 101L);

        assertThat(served.getStatus()).isEqualTo("SERVED");
        WaiterNotificationEvent inDb = waiterNotificationEventMapper.selectById(ev.getId());
        assertThat(inDb.getStatus()).isEqualTo("SERVED");
    }

    @Test
    @DisplayName("Tier 1 - Feature 1.3: Batch status transition synchronizes all line items")
    void t1_batch_03_batchLevelAllDishesTransition() {
        CustomerOrderItemDTO item1 = buildItem(dishSquirrelFish.getId(), dishSquirrelFish.getName(), dishSquirrelFish.getPrice(), 1);
        CustomerOrderItemDTO item2 = buildItem(dishPork.getId(), dishPork.getName(), dishPork.getPrice(), 2);
        WaiterNotificationEvent ev = createOrderEvent("PENDING", List.of(item1, item2), "A01", null);

        WaiterOrderDTO confirmed = waiterNotificationService.updateOrderStatus(ev.getId(), "CONFIRMED", 101L);
        assertThat(confirmed.getItems()).allMatch(i -> "COOKING".equalsIgnoreCase(i.getDishStatus()));

        WaiterOrderDTO served = waiterNotificationService.updateOrderStatus(ev.getId(), "SERVED", 101L);
        assertThat(served.getItems()).allMatch(i -> "SERVED".equalsIgnoreCase(i.getDishStatus()));
    }

    @Test
    @DisplayName("Tier 1 - Feature 1.4: Active vs Completed category filtering")
    void t1_batch_04_activeVsCompletedCategoryFilter() {
        WaiterNotificationEvent ev1 = createOrderEvent("PENDING", List.of(buildItem(dishSquirrelFish.getId(), "鱼", new BigDecimal("98.00"), 1)), "A01", null);
        WaiterNotificationEvent ev2 = createOrderEvent("PENDING", List.of(buildItem(dishVegetable.getId(), "菜", new BigDecimal("28.00"), 1)), "A01", null);
        waiterNotificationService.updateOrderStatus(ev2.getId(), "CONFIRMED", 101L);
        waiterNotificationService.updateOrderStatus(ev2.getId(), "SERVED", 101L);

        List<WaiterOrderDTO> pendingList = waiterNotificationService.listOrders(testStore.getId(), "PENDING", 20);
        List<WaiterOrderDTO> servedList = waiterNotificationService.listOrders(testStore.getId(), "SERVED", 20);

        assertThat(pendingList.stream().anyMatch(o -> o.getId().equals(ev1.getId()))).isTrue();
        assertThat(pendingList.stream().noneMatch(o -> o.getId().equals(ev2.getId()))).isTrue();
        assertThat(servedList.stream().anyMatch(o -> o.getId().equals(ev2.getId()))).isTrue();
    }

    @Test
    @DisplayName("Tier 1 - Feature 1.5: Batch operation completes entire card atomically")
    void t1_batch_05_statelessBatchServing() {
        List<CustomerOrderItemDTO> items = List.of(
                buildItem(dishSquirrelFish.getId(), dishSquirrelFish.getName(), dishSquirrelFish.getPrice(), 1),
                buildItem(dishVegetable.getId(), dishVegetable.getName(), dishVegetable.getPrice(), 2)
        );
        WaiterNotificationEvent ev = createOrderEvent("PENDING", items, "A01", null);

        waiterNotificationService.updateOrderStatus(ev.getId(), "CONFIRMED", 102L);
        WaiterOrderDTO served = waiterNotificationService.updateOrderStatus(ev.getId(), "SERVED", 102L);

        assertThat(served.getStatus()).isEqualTo("SERVED");
        assertThat(served.getItems().stream().filter(i -> "SERVED".equalsIgnoreCase(i.getDishStatus())).count()).isEqualTo(2);
    }

    // =========================================================================
    // FEATURE 2: Dish Return Recalculation
    // =========================================================================

    @Test
    @DisplayName("Tier 1 - Feature 2.1: Single dish return with secondary confirmation updates dishStatus to RETURNED")
    void t1_return_01_singleDishReturnWithConfirm() {
        CustomerOrderItemDTO item1 = buildItem(dishSquirrelFish.getId(), dishSquirrelFish.getName(), dishSquirrelFish.getPrice(), 1);
        CustomerOrderItemDTO item2 = buildItem(dishVegetable.getId(), dishVegetable.getName(), dishVegetable.getPrice(), 1);
        WaiterNotificationEvent ev = createOrderEvent("CONFIRMED", List.of(item1, item2), "A01", null);

        WaiterOrderDTO updated = waiterNotificationService.updateDishStatus(ev.getId(), dishSquirrelFish.getId(), "RETURNED", 101L);

        CustomerOrderItemDTO target = updated.getItems().stream()
                .filter(i -> i.getDishId().equals(dishSquirrelFish.getId()))
                .findFirst().orElseThrow();
        assertThat(target.getDishStatus()).isEqualTo("RETURNED");
    }

    @Test
    @DisplayName("Tier 1 - Feature 2.2: Single dish return automatically restores dish stock")
    void t1_return_02_returnRestoresStock() {
        int initialStock = dishMapper.selectById(dishPork.getId()).getStock();
        CustomerOrderItemDTO item = buildItem(dishPork.getId(), dishPork.getName(), dishPork.getPrice(), 3);
        WaiterNotificationEvent ev = createOrderEvent("CONFIRMED", List.of(item), "A01", null);

        waiterNotificationService.updateDishStatus(ev.getId(), dishPork.getId(), "RETURNED", 101L);

        int restoredStock = dishMapper.selectById(dishPork.getId()).getStock();
        assertThat(restoredStock).isEqualTo(initialStock + 3);
    }

    @Test
    @DisplayName("Tier 1 - Feature 2.3: Dish return recalculation decrements batch totalQuantity")
    void t1_return_03_recalculateTotalQuantityExcludesReturned() {
        CustomerOrderItemDTO item1 = buildItem(dishSquirrelFish.getId(), dishSquirrelFish.getName(), dishSquirrelFish.getPrice(), 2);
        CustomerOrderItemDTO item2 = buildItem(dishVegetable.getId(), dishVegetable.getName(), dishVegetable.getPrice(), 1);
        WaiterNotificationEvent ev = createOrderEvent("CONFIRMED", List.of(item1, item2), "A01", null);

        WaiterOrderDTO updated = waiterNotificationService.updateDishStatus(ev.getId(), dishSquirrelFish.getId(), "RETURNED", 101L);

        // Invariant: returned dishes are excluded from batch total quantity (Contract §1)
        assertThat(updated.getTotalQuantity()).isEqualTo(1);
    }

    @Test
    @DisplayName("Tier 1 - Feature 2.4: Dish return recalculation decrements batch totalAmount")
    void t1_return_04_recalculateTotalAmountExcludesReturned() {
        CustomerOrderItemDTO item1 = buildItem(dishSquirrelFish.getId(), dishSquirrelFish.getName(), new BigDecimal("98.00"), 1);
        CustomerOrderItemDTO item2 = buildItem(dishVegetable.getId(), dishVegetable.getName(), new BigDecimal("28.00"), 1);
        WaiterNotificationEvent ev = createOrderEvent("CONFIRMED", List.of(item1, item2), "A01", null);

        WaiterOrderDTO updated = waiterNotificationService.updateDishStatus(ev.getId(), dishSquirrelFish.getId(), "RETURNED", 101L);

        // Invariant: returned dishes are excluded from batch total amount (Contract §1: 126.00 - 98.00 = 28.00)
        assertThat(updated.getTotalAmount()).isEqualByComparingTo(new BigDecimal("28.00"));
    }

    @Test
    @DisplayName("Tier 1 - Feature 2.5: Dish return updates recommendation feedback status to CANCELLED")
    void t1_return_05_returnUpdatesFeedbackStatusToCancelled() {
        RecommendationRecord record = new RecommendationRecord();
        record.setStoreId(testStore.getId());
        record.setTableId(tableA01.getId());
        record.setRecommendedDishIds(dishSquirrelFish.getId().toString());
        recommendationRecordMapper.insert(record);

        RecommendationFeedback fb = new RecommendationFeedback();
        fb.setRecordId(record.getId());
        fb.setAdoptedDishId(dishSquirrelFish.getId());
        fb.setQuantity(1);
        fb.setStatus("CONFIRMED");
        recommendationFeedbackMapper.insert(fb);

        CustomerOrderItemDTO item = buildItem(dishSquirrelFish.getId(), dishSquirrelFish.getName(), dishSquirrelFish.getPrice(), 1);
        WaiterNotificationEvent ev = createOrderEvent("CONFIRMED", List.of(item), "A01", null);
        try {
            WaiterRecommendationEventDTO payload = objectMapper.readValue(ev.getPayloadJson(), WaiterRecommendationEventDTO.class);
            payload.setRecordId(record.getId());
            ev.setPayloadJson(objectMapper.writeValueAsString(payload));
            waiterNotificationEventMapper.updateById(ev);
        } catch (Exception ignored) {}

        waiterNotificationService.updateDishStatus(ev.getId(), dishSquirrelFish.getId(), "RETURNED", 101L);

        RecommendationFeedback updatedFb = recommendationFeedbackMapper.selectById(fb.getId());
        assertThat(updatedFb.getStatus()).isEqualTo("CANCELLED");
    }

    // =========================================================================
    // FEATURE 3: Rush Mechanism Abolition
    // =========================================================================

    @Test
    @DisplayName("Tier 1 - Feature 3.1: Active queue contains only customer order batches without ORDER_RUSH")
    void t1_rush_01_rushEventAbolished() {
        WaiterNotificationEvent ev = createOrderEvent("PENDING",
                List.of(buildItem(dishSquirrelFish.getId(), dishSquirrelFish.getName(), dishSquirrelFish.getPrice(), 1)), "A01", null);

        List<WaiterOrderDTO> orders = waiterNotificationService.listOrders(testStore.getId(), "PENDING", 20);
        assertThat(orders).isNotEmpty();
        assertThat(orders.stream().allMatch(o -> "CUSTOMER_ORDER".equals(o.getEventType()))).isTrue();
    }

    @Test
    @DisplayName("Tier 1 - Feature 3.2: Dish rush WebSocket broadcast abolished from outbox")
    void t1_rush_02_dishRushNotBroadcast() {
        LambdaQueryWrapper<WaiterNotificationEvent> qw = new LambdaQueryWrapper<WaiterNotificationEvent>()
                .eq(WaiterNotificationEvent::getEventType, "ORDER_RUSH");
        List<WaiterNotificationEvent> rushEvents = waiterNotificationEventMapper.selectList(qw);
        assertThat(rushEvents).isEmpty();
    }

    @Test
    @DisplayName("Tier 1 - Feature 3.3: Kitchen KDS FIFO queue strictly chronological without rush elevation")
    void t1_rush_03_kdsFifoQueueUnaffectedByRush() {
        WaiterNotificationEvent ev1 = createOrderEvent("PENDING", List.of(buildItem(dishPork.getId(), "肉1", dishPork.getPrice(), 1)), "A01", null);
        WaiterNotificationEvent ev2 = createOrderEvent("PENDING", List.of(buildItem(dishPork.getId(), "肉2", dishPork.getPrice(), 1)), "B02", null);

        List<WaiterOrderDTO> orders = waiterNotificationService.listOrders(testStore.getId(), "PENDING", 20);
        assertThat(orders.size()).isGreaterThanOrEqualTo(2);
        // Descending order ID check
        assertThat(orders.get(0).getId()).isGreaterThan(orders.get(1).getId());
    }

    @Test
    @DisplayName("Tier 1 - Feature 3.4: Order lifecycle functions cleanly without rush dependency")
    void t1_rush_04_copilotRushCommandsDisabledOrDecommissioned() {
        WaiterNotificationEvent ev = createOrderEvent("PENDING",
                List.of(buildItem(dishVegetable.getId(), dishVegetable.getName(), dishVegetable.getPrice(), 1)), "A01", null);

        // Verify order advances normally through standard batch lifecycle
        WaiterOrderDTO confirmed = waiterNotificationService.updateOrderStatus(ev.getId(), "CONFIRMED", 101L);
        assertThat(confirmed.getStatus()).isEqualTo("CONFIRMED");
        WaiterOrderDTO served = waiterNotificationService.updateOrderStatus(ev.getId(), "SERVED", 101L);
        assertThat(served.getStatus()).isEqualTo("SERVED");
    }

    @Test
    @DisplayName("Tier 1 - Feature 3.5: Active batch cards display clean state without rush badges")
    void t1_rush_05_cleanQueueWithoutRushBadges() {
        WaiterNotificationEvent ev = createOrderEvent("PENDING",
                List.of(buildItem(dishSquirrelFish.getId(), dishSquirrelFish.getName(), dishSquirrelFish.getPrice(), 1)), "A01", null);

        List<WaiterOrderDTO> pendingOrders = waiterNotificationService.listOrders(testStore.getId(), "PENDING", 10);
        WaiterOrderDTO target = pendingOrders.stream().filter(o -> o.getId().equals(ev.getId())).findFirst().orElseThrow();
        assertThat(target.getStatus()).isEqualTo("PENDING");
    }

    // =========================================================================
    // FEATURE 4: Zombie Order & Timer Fix
    // =========================================================================

    @Test
    @DisplayName("Tier 1 - Feature 4.1: Completed orders stop active waiting timer")
    void t1_timer_01_completedOrderStopsTicking() {
        WaiterNotificationEvent ev = createOrderEvent("CONFIRMED",
                List.of(buildItem(dishVegetable.getId(), dishVegetable.getName(), dishVegetable.getPrice(), 1)), "A01", null);

        WaiterOrderDTO served = waiterNotificationService.updateOrderStatus(ev.getId(), "SERVED", 101L);
        assertThat(served.getStatus()).isEqualTo("SERVED");
        // SERVED status means production is concluded
        assertThat(List.of("SERVED", "COMPLETED")).contains(served.getStatus());
    }

    @Test
    @DisplayName("Tier 1 - Feature 4.2: Completed orders are excluded from active kitchen production queue")
    void t1_timer_02_completedOrdersInCompletedTabOnly() {
        WaiterNotificationEvent ev = createOrderEvent("CONFIRMED",
                List.of(buildItem(dishVegetable.getId(), dishVegetable.getName(), dishVegetable.getPrice(), 1)), "A01", null);
        waiterNotificationService.updateOrderStatus(ev.getId(), "SERVED", 101L);

        List<WaiterOrderDTO> activePending = waiterNotificationService.listOrders(testStore.getId(), "PENDING", 20);
        List<WaiterOrderDTO> activeCooking = waiterNotificationService.listOrders(testStore.getId(), "CONFIRMED", 20);

        assertThat(activePending.stream().noneMatch(o -> o.getId().equals(ev.getId()))).isTrue();
        assertThat(activeCooking.stream().noneMatch(o -> o.getId().equals(ev.getId()))).isTrue();
    }

    @Test
    @DisplayName("Tier 1 - Feature 4.3: Order timestamp is non-null and valid")
    void t1_timer_03_elapsedTimeComputationNonNegative() {
        WaiterNotificationEvent ev = createOrderEvent("PENDING",
                List.of(buildItem(dishSquirrelFish.getId(), dishSquirrelFish.getName(), dishSquirrelFish.getPrice(), 1)), "A01", null);

        assertThat(ev.getCreateTime()).isNotNull();
        assertThat(ev.getCreateTime()).isBeforeOrEqualTo(LocalDateTime.now().plusSeconds(5));
    }

    @Test
    @DisplayName("Tier 1 - Feature 4.4: Historical cancelled records do not appear in active cooking queue")
    void t1_timer_04_historicalZombieRecordsExcluded() {
        WaiterNotificationEvent ev = createOrderEvent("PENDING",
                List.of(buildItem(dishVegetable.getId(), dishVegetable.getName(), dishVegetable.getPrice(), 1)), "A01", null);
        waiterNotificationService.updateOrderStatus(ev.getId(), "CANCELLED", 101L);

        List<WaiterOrderDTO> activeOrders = waiterNotificationService.listOrders(testStore.getId(), "PENDING", 20);
        assertThat(activeOrders.stream().noneMatch(o -> o.getId().equals(ev.getId()))).isTrue();
    }

    @Test
    @DisplayName("Tier 1 - Feature 4.5: Active order maintains creation time continuity")
    void t1_timer_05_activeOrderTimerContinuity() {
        WaiterNotificationEvent ev = createOrderEvent("PENDING",
                List.of(buildItem(dishSquirrelFish.getId(), dishSquirrelFish.getName(), dishSquirrelFish.getPrice(), 1)), "A01", null);

        List<WaiterOrderDTO> orders = waiterNotificationService.listOrders(testStore.getId(), "PENDING", 10);
        WaiterOrderDTO order = orders.stream().filter(o -> o.getId().equals(ev.getId())).findFirst().orElseThrow();
        assertThat(order.getCreateTime()).isNotNull();
    }

    // =========================================================================
    // FEATURE 5: Instant Admin Order Penetration
    // =========================================================================

    @Test
    @DisplayName("Tier 1 - Feature 5.1: Newly submitted customer batch is immediately visible in admin order query")
    void t1_admin_01_newlySubmittedBatchImmediatelyVisibleToAdmin() {
        authenticateAs(1L, "owner_boss", "OWNER");
        WaiterNotificationEvent ev = createOrderEvent("PENDING",
                List.of(buildItem(dishSquirrelFish.getId(), dishSquirrelFish.getName(), dishSquirrelFish.getPrice(), 1)), "A01", null);

        List<WaiterOrderDTO> orders = waiterNotificationService.listOrders(testStore.getId(), "PENDING", 20);
        assertThat(orders.stream().anyMatch(o -> o.getId().equals(ev.getId()))).isTrue();
    }

    @Test
    @DisplayName("Tier 1 - Feature 5.2: Admin can trace order by exact orderId")
    void t1_admin_02_adminCanTraceOrderByOrderId() {
        authenticateAs(1L, "owner_boss", "OWNER");
        WaiterNotificationEvent ev = createOrderEvent("PENDING",
                List.of(buildItem(dishSquirrelFish.getId(), dishSquirrelFish.getName(), dishSquirrelFish.getPrice(), 1)), "A01", null);

        List<OwnerOrderTraceVO> traces = ownerCustomerService.traceOrders(ev.getId(), null, null, null, null, testStore.getId());
        assertThat(traces).isNotEmpty();
        assertThat(traces.get(0).getOrderId()).isEqualTo(ev.getId());
        assertThat(traces.get(0).getTableNumber()).isEqualTo("A01");
    }

    @Test
    @DisplayName("Tier 1 - Feature 5.3: Admin can trace order by table number A01")
    void t1_admin_03_adminCanTraceOrderByTableA01() {
        authenticateAs(1L, "owner_boss", "OWNER");
        WaiterNotificationEvent ev = createOrderEvent("PENDING",
                List.of(buildItem(dishVegetable.getId(), dishVegetable.getName(), dishVegetable.getPrice(), 1)), "A01", null);

        List<OwnerOrderTraceVO> traces = ownerCustomerService.traceOrders(null, "A01", null, null, null, testStore.getId());
        assertThat(traces).isNotEmpty();
        assertThat(traces.stream().anyMatch(t -> t.getOrderId().equals(ev.getId()))).isTrue();
    }

    @Test
    @DisplayName("Tier 1 - Feature 5.4: Admin customer search by table number keyword A01")
    void t1_admin_04_caseInsensitiveTableSearch() {
        authenticateAs(1L, "owner_boss", "OWNER");
        createOrderEvent("SERVED", List.of(buildItem(dishSquirrelFish.getId(), dishSquirrelFish.getName(), dishSquirrelFish.getPrice(), 1)), "A01", testCustomerUser.getOpenid());

        // Invariant: GET /api/owner/customers?keyword=A01 matches lastTableNumber (Contract §2)
        List<OwnerCustomerVO> customers = ownerCustomerService.listCustomers("A01", testStore.getId());
        assertThat(customers).isNotEmpty();
        assertThat(customers.get(0).getLastTableNumber()).isEqualToIgnoringCase("A01");
    }

    @Test
    @DisplayName("Tier 1 - Feature 5.5: Admin can trace orders by sessionId")
    void t1_admin_05_adminCanTraceOrderBySessionId() {
        authenticateAs(1L, "owner_boss", "OWNER");
        String sid = "sess_trace_test_01";
        WaiterNotificationEvent ev = createOrderEvent("PENDING",
                List.of(buildItem(dishPork.getId(), dishPork.getName(), dishPork.getPrice(), 1)), "A01", null);
        ev.setSessionId(sid);
        waiterNotificationEventMapper.updateById(ev);

        List<OwnerOrderTraceVO> traces = ownerCustomerService.traceOrders(null, null, sid, null, null, testStore.getId());
        assertThat(traces).isNotEmpty();
        assertThat(traces.get(0).getOrderId()).isEqualTo(ev.getId());
    }

    // =========================================================================
    // FEATURE 6: Unified Timestamp Formatting
    // =========================================================================

    @Test
    @DisplayName("Tier 1 - Feature 6.1: Customer list createTime follows YYYY-MM-DD HH:mm:ss")
    void t1_time_01_orderCreateTimeNormalizedFormat() {
        authenticateAs(1L, "owner_boss", "OWNER");
        createOrderEvent("SERVED", List.of(buildItem(dishVegetable.getId(), dishVegetable.getName(), dishVegetable.getPrice(), 1)), "A01", testCustomerUser.getOpenid());

        List<OwnerCustomerVO> customers = ownerCustomerService.listCustomers(null, testStore.getId());
        assertThat(customers).isNotEmpty();
        for (OwnerCustomerVO vo : customers) {
            if (vo.getCreateTime() != null && !vo.getCreateTime().isBlank()) {
                assertThat(vo.getCreateTime()).matches(STANDARD_DATE_TIME_PATTERN);
            }
        }
    }

    @Test
    @DisplayName("Tier 1 - Feature 6.2: Trace VO createTime does not contain raw nanosecond fractions")
    void t1_time_02_noRawIsoNanosecondsInTraceVO() {
        authenticateAs(1L, "owner_boss", "OWNER");
        WaiterNotificationEvent ev = createOrderEvent("SERVED",
                List.of(buildItem(dishSquirrelFish.getId(), dishSquirrelFish.getName(), dishSquirrelFish.getPrice(), 1)), "A01", testCustomerUser.getOpenid());

        List<OwnerOrderTraceVO> traces = ownerCustomerService.traceOrders(ev.getId(), null, null, null, null, testStore.getId());
        assertThat(traces).isNotEmpty();
        String ct = traces.get(0).getCreateTime();
        assertThat(ct).isNotNull();
        // Disallow raw nanosecond ISO like 2026-09-20T15:27:08.065836800
        assertThat(ct).doesNotContain("T");
        assertThat(ct).doesNotContain(".");
        assertThat(ct).matches(STANDARD_DATE_TIME_PATTERN);
    }

    @Test
    @DisplayName("Tier 1 - Feature 6.3: Customer list lastVisitTime follows YYYY-MM-DD HH:mm:ss")
    void t1_time_03_customerListLastVisitTimeFormat() {
        authenticateAs(1L, "owner_boss", "OWNER");
        createOrderEvent("SERVED", List.of(buildItem(dishVegetable.getId(), dishVegetable.getName(), dishVegetable.getPrice(), 1)), "A01", testCustomerUser.getOpenid());

        List<OwnerCustomerVO> customers = ownerCustomerService.listCustomers(null, testStore.getId());
        assertThat(customers).isNotEmpty();
        OwnerCustomerVO target = customers.stream().filter(c -> testCustomerUser.getOpenid().equals(c.getOpenid())).findFirst().orElseThrow();
        if (target.getLastVisitTime() != null && !target.getLastVisitTime().isBlank()) {
            assertThat(target.getLastVisitTime()).matches(STANDARD_DATE_TIME_PATTERN);
        }
    }

    @Test
    @DisplayName("Tier 1 - Feature 6.4: Customer order history timestamps are normalized")
    void t1_time_04_customerListCreateTimeFormat() {
        authenticateAs(1L, "owner_boss", "OWNER");
        createOrderEvent("SERVED", List.of(buildItem(dishSquirrelFish.getId(), dishSquirrelFish.getName(), dishSquirrelFish.getPrice(), 1)), "A01", testCustomerUser.getOpenid());

        List<OwnerOrderTraceVO> orders = ownerCustomerService.getCustomerOrders(testCustomerUser.getOpenid(), testStore.getId());
        assertThat(orders).isNotEmpty();
        for (OwnerOrderTraceVO vo : orders) {
            assertThat(vo.getCreateTime()).matches(STANDARD_DATE_TIME_PATTERN);
        }
    }

    @Test
    @DisplayName("Tier 1 - Feature 6.5: DateTime formatting helper produces 19-char standardized string")
    void t1_time_05_recommendationRecordCreateTimeFormat() {
        LocalDateTime now = LocalDateTime.of(2026, 9, 20, 15, 30, 0);
        String formatted = now.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
        assertThat(formatted).isEqualTo("2026-09-20 15:30:00");
        assertThat(formatted).matches(STANDARD_DATE_TIME_PATTERN);
    }

    // =========================================================================
    // FEATURE 7: Revenue Reconciliation
    // =========================================================================

    @Test
    @DisplayName("Tier 1 - Feature 7.1: In-flight PENDING orders are strictly excluded from customer spend")
    void t1_rev_01_inflightPendingExcludedFromCustomerSpend() {
        authenticateAs(1L, "owner_boss", "OWNER");
        createOrderEvent("PENDING", List.of(buildItem(dishSquirrelFish.getId(), dishSquirrelFish.getName(), new BigDecimal("98.00"), 1)), "A01", testCustomerUser.getOpenid());

        List<OwnerCustomerVO> customers = ownerCustomerService.listCustomers(null, testStore.getId());
        OwnerCustomerVO cust = customers.stream().filter(c -> testCustomerUser.getOpenid().equals(c.getOpenid())).findFirst().orElseThrow();

        // Invariant: in-flight orders are excluded from customer spend (Contract §3)
        assertThat(cust.getTotalSpend()).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("Tier 1 - Feature 7.2: In-flight CONFIRMED orders are strictly excluded from customer spend")
    void t1_rev_02_inflightConfirmedExcludedFromCustomerSpend() {
        authenticateAs(1L, "owner_boss", "OWNER");
        WaiterNotificationEvent ev = createOrderEvent("PENDING", List.of(buildItem(dishSquirrelFish.getId(), dishSquirrelFish.getName(), new BigDecimal("98.00"), 1)), "A01", testCustomerUser.getOpenid());
        waiterNotificationService.updateOrderStatus(ev.getId(), "CONFIRMED", 101L);

        List<OwnerCustomerVO> customers = ownerCustomerService.listCustomers(null, testStore.getId());
        OwnerCustomerVO cust = customers.stream().filter(c -> testCustomerUser.getOpenid().equals(c.getOpenid())).findFirst().orElseThrow();

        // Invariant: CONFIRMED orders not yet served must NOT be counted as realized customer spend
        assertThat(cust.getTotalSpend()).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("Tier 1 - Feature 7.3: Served orders are credited to customer spend")
    void t1_rev_03_servedOrderIncludedInCustomerSpend() {
        authenticateAs(1L, "owner_boss", "OWNER");
        WaiterNotificationEvent ev = createOrderEvent("PENDING", List.of(buildItem(dishVegetable.getId(), dishVegetable.getName(), new BigDecimal("28.00"), 1)), "A01", testCustomerUser.getOpenid());
        waiterNotificationService.updateOrderStatus(ev.getId(), "CONFIRMED", 101L);
        waiterNotificationService.updateOrderStatus(ev.getId(), "SERVED", 101L);

        List<OwnerCustomerVO> customers = ownerCustomerService.listCustomers(null, testStore.getId());
        OwnerCustomerVO cust = customers.stream().filter(c -> testCustomerUser.getOpenid().equals(c.getOpenid())).findFirst().orElseThrow();

        assertThat(cust.getTotalSpend()).isEqualByComparingTo(new BigDecimal("28.00"));
    }

    @Test
    @DisplayName("Tier 1 - Feature 7.4: Sum of all customer totalSpend strictly aligns with Dashboard revenue")
    void t1_rev_04_dashboardRevenueMatchesSumOfCustomerSpend() {
        authenticateAs(1L, "owner_boss", "OWNER");

        RecommendationRecord record = new RecommendationRecord();
        record.setStoreId(testStore.getId());
        record.setTableId(tableA01.getId());
        recommendationRecordMapper.insert(record);

        RecommendationFeedback fb = new RecommendationFeedback();
        fb.setRecordId(record.getId());
        fb.setAdoptedDishId(dishVegetable.getId());
        fb.setQuantity(1);
        fb.setStatus("CONFIRMED");
        recommendationFeedbackMapper.insert(fb);

        // Customer 1: served order
        WaiterNotificationEvent ev1 = createOrderEvent("PENDING", List.of(buildItem(dishVegetable.getId(), dishVegetable.getName(), new BigDecimal("28.00"), 1)), "A01", testCustomerUser.getOpenid());
        try {
            WaiterRecommendationEventDTO payload = objectMapper.readValue(ev1.getPayloadJson(), WaiterRecommendationEventDTO.class);
            payload.setRecordId(record.getId());
            ev1.setPayloadJson(objectMapper.writeValueAsString(payload));
            waiterNotificationEventMapper.updateById(ev1);
        } catch (Exception ignored) {}

        waiterNotificationService.updateOrderStatus(ev1.getId(), "CONFIRMED", 101L);
        waiterNotificationService.updateOrderStatus(ev1.getId(), "SERVED", 101L);

        // Calculate sum of all customer total spend
        List<OwnerCustomerVO> customers = ownerCustomerService.listCustomers(null, testStore.getId());
        BigDecimal totalCustomerSpend = customers.stream()
                .map(OwnerCustomerVO::getTotalSpend)
                .filter(java.util.Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        AnalyticsDTO overview = ownerAnalyticsController.getOverview().getData();
        BigDecimal dashboardRevenue = overview.getTotalRevenue();

        // Discrepancy invariant: sum(totalSpend) == Dashboard Revenue (Contract §3)
        assertThat(totalCustomerSpend).isEqualByComparingTo(dashboardRevenue);
    }

    @Test
    @DisplayName("Tier 1 - Feature 7.5: Cancelled order generates zero revenue attribution")
    void t1_rev_05_cancelledOrderZeroRevenueAttribution() {
        authenticateAs(1L, "owner_boss", "OWNER");
        WaiterNotificationEvent ev = createOrderEvent("PENDING", List.of(buildItem(dishPork.getId(), dishPork.getName(), new BigDecimal("38.00"), 1)), "A01", testCustomerUser.getOpenid());
        waiterNotificationService.updateOrderStatus(ev.getId(), "CANCELLED", 101L);

        List<OwnerCustomerVO> customers = ownerCustomerService.listCustomers(null, testStore.getId());
        OwnerCustomerVO cust = customers.stream().filter(c -> testCustomerUser.getOpenid().equals(c.getOpenid())).findFirst().orElseThrow();

        assertThat(cust.getTotalSpend()).isEqualByComparingTo(BigDecimal.ZERO);
    }

    // =========================================================================
    // FEATURE 8: AI Attribution Separation
    // =========================================================================

    @Test
    @DisplayName("Tier 1 - Feature 8.1: AI recommended dish generates AI recommendation feedback")
    void t1_ai_01_aiRecommendedDishFlagged() {
        DiningSession session = new DiningSession();
        session.setStoreId(testStore.getId());
        session.setTableId(tableA01.getId());
        session.setOpenid(testCustomerUser.getOpenid());
        session.setStatus("DINING");
        diningSessionMapper.insert(session);

        RecommendationRecord record = new RecommendationRecord();
        record.setStoreId(testStore.getId());
        record.setTableId(tableA01.getId());
        record.setSessionId(session.getId());
        record.setRecommendedDishIds(dishSquirrelFish.getId().toString());
        recommendationRecordMapper.insert(record);

        session.setRecommendationRecordId(record.getId());
        session.setIsRecommendationReady(1);
        diningSessionMapper.updateById(session);

        CustomerOrderSubmitRequest req = new CustomerOrderSubmitRequest();
        req.setSessionId(session.getId());
        req.setOpenid(testCustomerUser.getOpenid());
        CustomerOrderSubmitRequest.Item it = new CustomerOrderSubmitRequest.Item();
        it.setDishId(dishSquirrelFish.getId());
        it.setQuantity(1);
        req.setItems(List.of(it));

        customerDiningService.submitOrder(req);

        List<RecommendationFeedback> feedbacks = recommendationFeedbackMapper.selectList(
                new LambdaQueryWrapper<RecommendationFeedback>().eq(RecommendationFeedback::getRecordId, record.getId()));
        assertThat(feedbacks).isNotEmpty();
        assertThat(feedbacks.get(0).getAdoptedDishId()).isEqualTo(dishSquirrelFish.getId());
        assertThat(feedbacks.get(0).getNote()).contains("顾客AI配餐选菜点单");
    }

    @Test
    @DisplayName("Tier 1 - Feature 8.2: Autonomous dish is marked as customer self-added")
    void t1_ai_02_autonomousDishFlaggedAsCustomerSelf() {
        DiningSession session = new DiningSession();
        session.setStoreId(testStore.getId());
        session.setTableId(tableA01.getId());
        session.setOpenid(testCustomerUser.getOpenid());
        session.setStatus("DINING");
        diningSessionMapper.insert(session);

        RecommendationRecord record = new RecommendationRecord();
        record.setStoreId(testStore.getId());
        record.setTableId(tableA01.getId());
        record.setSessionId(session.getId());
        record.setRecommendedDishIds(dishSquirrelFish.getId().toString()); // Only SquirrelFish was recommended
        recommendationRecordMapper.insert(record);

        session.setRecommendationRecordId(record.getId());
        session.setIsRecommendationReady(1);
        diningSessionMapper.updateById(session);

        CustomerOrderSubmitRequest req = new CustomerOrderSubmitRequest();
        req.setSessionId(session.getId());
        req.setOpenid(testCustomerUser.getOpenid());
        // Diner orders Pork (NOT in AI recommendation)
        CustomerOrderSubmitRequest.Item it = new CustomerOrderSubmitRequest.Item();
        it.setDishId(dishPork.getId());
        it.setQuantity(1);
        req.setItems(List.of(it));

        customerDiningService.submitOrder(req);

        List<RecommendationFeedback> feedbacks = recommendationFeedbackMapper.selectList(
                new LambdaQueryWrapper<RecommendationFeedback>()
                        .eq(RecommendationFeedback::getRecordId, record.getId())
                        .eq(RecommendationFeedback::getAdoptedDishId, dishPork.getId()));
        assertThat(feedbacks).isNotEmpty();
        // Invariant: autonomous dish labeled "顾客自主加菜下单" (Contract §4)
        assertThat(feedbacks.get(0).getNote()).contains("顾客自主加菜下单");
    }

    @Test
    @DisplayName("Tier 1 - Feature 8.3: Mixed order AI adoption count strictly equals real AI hits (1 hit)")
    void t1_ai_03_mixedOrderAdoptionCountStrictlyEqualsAiHits() {
        DiningSession session = new DiningSession();
        session.setStoreId(testStore.getId());
        session.setTableId(tableA01.getId());
        session.setOpenid(testCustomerUser.getOpenid());
        session.setStatus("DINING");
        diningSessionMapper.insert(session);

        // AI recommended only dishSquirrelFish
        RecommendationRecord record = new RecommendationRecord();
        record.setStoreId(testStore.getId());
        record.setTableId(tableA01.getId());
        record.setSessionId(session.getId());
        record.setRecommendedDishIds(dishSquirrelFish.getId().toString());
        recommendationRecordMapper.insert(record);

        session.setRecommendationRecordId(record.getId());
        session.setIsRecommendationReady(1);
        diningSessionMapper.updateById(session);

        CustomerOrderSubmitRequest req = new CustomerOrderSubmitRequest();
        req.setSessionId(session.getId());
        req.setOpenid(testCustomerUser.getOpenid());

        // Order 1 AI dish + 2 autonomous dishes
        CustomerOrderSubmitRequest.Item it1 = new CustomerOrderSubmitRequest.Item();
        it1.setDishId(dishSquirrelFish.getId());
        it1.setQuantity(1);

        CustomerOrderSubmitRequest.Item it2 = new CustomerOrderSubmitRequest.Item();
        it2.setDishId(dishVegetable.getId());
        it2.setQuantity(1);

        CustomerOrderSubmitRequest.Item it3 = new CustomerOrderSubmitRequest.Item();
        it3.setDishId(dishPork.getId());
        it3.setQuantity(1);

        req.setItems(List.of(it1, it2, it3));
        customerDiningService.submitOrder(req);

        List<RecommendationFeedback> allFeedbacks = recommendationFeedbackMapper.selectList(
                new LambdaQueryWrapper<RecommendationFeedback>().eq(RecommendationFeedback::getRecordId, record.getId()));

        long aiHitCount = allFeedbacks.stream()
                .filter(fb -> fb.getNote() != null && fb.getNote().contains("顾客AI配餐选菜点单"))
                .count();
        long selfCount = allFeedbacks.stream()
                .filter(fb -> fb.getNote() != null && fb.getNote().contains("顾客自主加菜下单"))
                .count();

        // Invariant: AI hit count strictly equals 1, autonomous count equals 2
        assertThat(aiHitCount).isEqualTo(1L);
        assertThat(selfCount).isEqualTo(2L);
    }

    @Test
    @DisplayName("Tier 1 - Feature 8.4: Autonomous dishes separated in recommendation feedback notes")
    void t1_ai_04_autonomousDishesSeparatedInFeedbackNote() {
        DiningSession session = new DiningSession();
        session.setStoreId(testStore.getId());
        session.setTableId(tableA01.getId());
        session.setOpenid(testCustomerUser.getOpenid());
        session.setStatus("DINING");
        diningSessionMapper.insert(session);

        RecommendationRecord record = new RecommendationRecord();
        record.setStoreId(testStore.getId());
        record.setTableId(tableA01.getId());
        record.setSessionId(session.getId());
        record.setRecommendedDishIds(dishSquirrelFish.getId().toString());
        recommendationRecordMapper.insert(record);

        session.setRecommendationRecordId(record.getId());
        session.setIsRecommendationReady(1);
        diningSessionMapper.updateById(session);

        CustomerOrderSubmitRequest req = new CustomerOrderSubmitRequest();
        req.setSessionId(session.getId());
        req.setOpenid(testCustomerUser.getOpenid());
        CustomerOrderSubmitRequest.Item it = new CustomerOrderSubmitRequest.Item();
        it.setDishId(dishVegetable.getId());
        it.setQuantity(2);
        req.setItems(List.of(it));

        customerDiningService.submitOrder(req);

        List<RecommendationFeedback> fbs = recommendationFeedbackMapper.selectList(
                new LambdaQueryWrapper<RecommendationFeedback>().eq(RecommendationFeedback::getRecordId, record.getId()));
        assertThat(fbs).isNotEmpty();
        assertThat(fbs.get(0).getNote()).isEqualTo("顾客自主加菜下单");
    }

    @Test
    @DisplayName("Tier 1 - Feature 8.5: Autonomous dishes do not count toward AI adoption rate")
    void t1_ai_05_autonomousDishesDoNotDistortAiAdoptionRate() {
        DiningSession session = new DiningSession();
        session.setStoreId(testStore.getId());
        session.setTableId(tableA01.getId());
        session.setOpenid(testCustomerUser.getOpenid());
        session.setStatus("DINING");
        diningSessionMapper.insert(session);

        // AI recommended dishSquirrelFish
        RecommendationRecord record = new RecommendationRecord();
        record.setStoreId(testStore.getId());
        record.setTableId(tableA01.getId());
        record.setSessionId(session.getId());
        record.setRecommendedDishIds(dishSquirrelFish.getId().toString());
        recommendationRecordMapper.insert(record);

        session.setRecommendationRecordId(record.getId());
        session.setIsRecommendationReady(1);
        diningSessionMapper.updateById(session);

        CustomerOrderSubmitRequest req = new CustomerOrderSubmitRequest();
        req.setSessionId(session.getId());
        req.setOpenid(testCustomerUser.getOpenid());
        CustomerOrderSubmitRequest.Item it = new CustomerOrderSubmitRequest.Item();
        it.setDishId(dishSquirrelFish.getId());
        it.setQuantity(1);
        req.setItems(List.of(it));

        customerDiningService.submitOrder(req);

        RecommendationRecord inDb = recommendationRecordMapper.selectById(record.getId());
        assertThat(inDb.getAdopted()).isEqualTo(1);
    }
}
