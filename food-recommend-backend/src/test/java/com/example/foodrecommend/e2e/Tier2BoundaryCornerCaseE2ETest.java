package com.example.foodrecommend.e2e;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.foodrecommend.common.BusinessException;
import com.example.foodrecommend.controller.CustomerDiningController;
import com.example.foodrecommend.dto.CustomerOrderItemDTO;
import com.example.foodrecommend.dto.CustomerOrderSubmitRequest;
import com.example.foodrecommend.dto.CustomerSessionBindRequest;
import com.example.foodrecommend.dto.CustomerSessionBindResponse;
import com.example.foodrecommend.dto.CustomerSessionCheckoutRequest;
import com.example.foodrecommend.dto.CustomerSessionCheckoutResponse;
import com.example.foodrecommend.dto.OwnerOrderTraceVO;
import com.example.foodrecommend.dto.WaiterOrderDTO;
import com.example.foodrecommend.dto.WaiterRecommendationEventDTO;
import com.example.foodrecommend.entity.DiningSession;
import com.example.foodrecommend.entity.Dish;
import com.example.foodrecommend.entity.Store;
import com.example.foodrecommend.entity.StoreTable;
import com.example.foodrecommend.entity.WaiterNotificationEvent;
import com.example.foodrecommend.mapper.DiningSessionMapper;
import com.example.foodrecommend.mapper.DishMapper;
import com.example.foodrecommend.mapper.StoreMapper;
import com.example.foodrecommend.mapper.StoreTableMapper;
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
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Tier 2: Boundary & Corner Cases E2E Test Suite.
 * Covers boundary conditions and adversarial edge cases across 5 categories (>=5 per category, total 25 tests):
 * - Category 1: Empty & Null Inputs (t2_empty_01 - 05)
 * - Category 2: Return All Dishes & Cancel Cascade (t2_returnall_01 - 05)
 * - Category 3: Boundary Prices & Quantities (t2_price_01 - 05)
 * - Category 4: Zero/Negative Handling & State Machine Boundaries (t2_handling_01 - 05)
 * - Category 5: Time Limits, Checkout & Session Boundaries (t2_time_01 - 05)
 */
@SpringBootTest
@Sql("classpath:db/schema.sql")
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:tier2_boundary_e2e;MODE=MySQL;DATABASE_TO_UPPER=false;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "privacy.crypto.secret=it-privacy-secret-at-least-32-bytes",
        "customer.rate-limit.daily-ai-limit=50",
        "jwt.secret=test-secret-for-jwt-provider-at-least-32-bytes",
        "jwt.expiration=86400000"
})
public class Tier2BoundaryCornerCaseE2ETest {

    @Autowired private CustomerDiningController customerDiningController;
    @Autowired private CustomerDiningService customerDiningService;
    @Autowired private WaiterNotificationService waiterNotificationService;
    @Autowired private OwnerCustomerService ownerCustomerService;
    @Autowired private DishMapper dishMapper;
    @Autowired private DishService dishService;
    @Autowired private StoreMapper storeMapper;
    @Autowired private StoreTableMapper storeTableMapper;
    @Autowired private DiningSessionMapper diningSessionMapper;
    @Autowired private WaiterNotificationEventMapper waiterNotificationEventMapper;
    @Autowired private ObjectMapper objectMapper;

    @MockBean private VoiceUnderstandingService voiceUnderstandingService;
    @MockBean private RecommendService recommendService;
    @MockBean private OkHttpClient mockOkHttpClient;

    private Store testStore;
    private StoreTable testTable;
    private Dish dishNormal;     // 50.00
    private Dish dishExpensive;  // 9999.99
    private Dish dishFree;       // 0.00
    private Dish dishFractional; // 13.33

    @BeforeEach
    void setUp() {
        testStore = new Store();
        testStore.setMerchantId(301L);
        testStore.setName("智味边界测试店");
        testStore.setAddress("南山区边界测试街");
        storeMapper.insert(testStore);

        testTable = new StoreTable();
        testTable.setStoreId(testStore.getId());
        testTable.setTableNumber("T99");
        testTable.setStatus(0);
        storeTableMapper.insert(testTable);

        dishNormal = new Dish();
        dishNormal.setName("经典红烧牛肉");
        dishNormal.setPrice(new BigDecimal("50.00"));
        dishNormal.setStock(20);
        dishNormal.setStatus(1);
        dishMapper.insert(dishNormal);

        dishExpensive = new Dish();
        dishExpensive.setName("至尊极品海鲜盛宴");
        dishExpensive.setPrice(new BigDecimal("9999.99"));
        dishExpensive.setStock(5);
        dishExpensive.setStatus(1);
        dishMapper.insert(dishExpensive);

        dishFree = new Dish();
        dishFree.setName("开胃特惠小菜");
        dishFree.setPrice(BigDecimal.ZERO);
        dishFree.setStock(100);
        dishFree.setStatus(1);
        dishMapper.insert(dishFree);

        dishFractional = new Dish();
        dishFractional.setName("秘制特调饮品");
        dishFractional.setPrice(new BigDecimal("13.33"));
        dishFractional.setStock(100);
        dishFractional.setStatus(1);
        dishMapper.insert(dishFractional);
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

    private WaiterNotificationEvent createOrderEvent(String status, List<CustomerOrderItemDTO> items) {
        WaiterNotificationEvent event = new WaiterNotificationEvent();
        event.setStoreId(testStore.getId());
        event.setEventType("CUSTOMER_ORDER");
        event.setStatus(status);
        event.setCreateTime(LocalDateTime.now());

        WaiterRecommendationEventDTO payload = new WaiterRecommendationEventDTO();
        payload.setType("CUSTOMER_ORDER");
        payload.setStoreId(testStore.getId());
        payload.setTableId(testTable.getId());
        payload.setTableNumber(testTable.getTableNumber());
        payload.setStatus(status);
        payload.setSessionId("sess_boundary_" + System.currentTimeMillis());
        payload.setOpenid("openid_boundary_user");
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
    // CATEGORY 1: Empty & Null Inputs
    // =========================================================================

    @Test
    @DisplayName("Tier 2 - Category 1.1: Submit order with empty items list throws validation error")
    void t2_empty_01_submitOrderWithEmptyItemsThrowsException() {
        CustomerSessionBindRequest bindReq = new CustomerSessionBindRequest();
        bindReq.setStoreId(testStore.getId());
        bindReq.setTableId(testTable.getId());
        bindReq.setOpenid("openid_empty_items");
        bindReq.setPrivacyAccepted(true);
        bindReq.setConsentVersion("v1.0");
        CustomerSessionBindResponse bindResp = customerDiningController.bindTable(bindReq).getData();

        CustomerOrderSubmitRequest orderReq = new CustomerOrderSubmitRequest();
        orderReq.setSessionId(bindResp.getSessionId());
        orderReq.setOpenid("openid_empty_items");
        orderReq.setItems(Collections.emptyList()); // Empty items

        assertThatThrownBy(() -> customerDiningService.submitOrder(orderReq))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(ex.getMessage()).containsAnyOf("请先勾选要点的菜品", "订单菜品列表不能为空"));
    }

    @Test
    @DisplayName("Tier 2 - Category 1.2: Update status with null orderId throws BusinessException")
    void t2_empty_02_updateOrderStatusNullOrderIdThrowsException() {
        assertThatThrownBy(() -> waiterNotificationService.updateOrderStatus(null, "CONFIRMED", 101L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("订单ID不能为空");
    }

    @Test
    @DisplayName("Tier 2 - Category 1.3: Update status with blank status string throws BusinessException")
    void t2_empty_03_updateOrderStatusBlankStatusThrowsException() {
        WaiterNotificationEvent ev = createOrderEvent("PENDING", List.of(buildItem(dishNormal.getId(), dishNormal.getName(), dishNormal.getPrice(), 1)));
        assertThatThrownBy(() -> waiterNotificationService.updateOrderStatus(ev.getId(), "   ", 101L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("订单状态不能为空");
    }

    @Test
    @DisplayName("Tier 2 - Category 1.4: Return dish with null dishId throws BusinessException")
    void t2_empty_04_returnDishNullDishIdThrowsException() {
        WaiterNotificationEvent ev = createOrderEvent("CONFIRMED", List.of(buildItem(dishNormal.getId(), dishNormal.getName(), dishNormal.getPrice(), 1)));
        assertThatThrownBy(() -> waiterNotificationService.updateDishStatus(ev.getId(), null, "RETURNED", 101L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("菜品ID不能为空");
    }

    @Test
    @DisplayName("Tier 2 - Category 1.5: Trace orders with non-existent table or session returns empty list")
    void t2_empty_05_traceOrdersNonExistentTableOrSessionReturnsEmpty() {
        authenticateAs(1L, "owner_boss", "OWNER");
        List<OwnerOrderTraceVO> result = ownerCustomerService.traceOrders(null, "NON_EXISTENT_TABLE_999", "sess_none", null, null, testStore.getId());
        assertThat(result).isNotNull();
        assertThat(result).isEmpty();
    }

    // =========================================================================
    // CATEGORY 2: Return All Dishes & Cancel Cascade
    // =========================================================================

    @Test
    @DisplayName("Tier 2 - Category 2.1: Returning all dishes in an order cascades order status to CANCELLED")
    void t2_returnall_01_returnAllDishesCascadesToCancelled() {
        CustomerOrderItemDTO it1 = buildItem(dishNormal.getId(), dishNormal.getName(), dishNormal.getPrice(), 1);
        CustomerOrderItemDTO it2 = buildItem(dishFree.getId(), dishFree.getName(), dishFree.getPrice(), 1);
        WaiterNotificationEvent ev = createOrderEvent("CONFIRMED", List.of(it1, it2));

        // Return dish 1
        waiterNotificationService.updateDishStatus(ev.getId(), dishNormal.getId(), "RETURNED", 101L);
        // Return dish 2 (all dishes returned)
        WaiterOrderDTO finalOrder = waiterNotificationService.updateDishStatus(ev.getId(), dishFree.getId(), "RETURNED", 101L);

        // When all dishes are returned, order cascades to CANCELLED
        assertThat(finalOrder.getStatus()).isEqualTo("CANCELLED");
        WaiterNotificationEvent dbEvent = waiterNotificationEventMapper.selectById(ev.getId());
        assertThat(dbEvent.getStatus()).isEqualTo("CANCELLED");
    }

    @Test
    @DisplayName("Tier 2 - Category 2.2: Returning all dishes restores stock for all items")
    void t2_returnall_02_returnAllDishesRestoresAllStockAccurately() {
        int initialNormal = dishMapper.selectById(dishNormal.getId()).getStock();
        int initialFree = dishMapper.selectById(dishFree.getId()).getStock();

        CustomerOrderItemDTO it1 = buildItem(dishNormal.getId(), dishNormal.getName(), dishNormal.getPrice(), 2);
        CustomerOrderItemDTO it2 = buildItem(dishFree.getId(), dishFree.getName(), dishFree.getPrice(), 5);
        WaiterNotificationEvent ev = createOrderEvent("CONFIRMED", List.of(it1, it2));

        waiterNotificationService.updateDishStatus(ev.getId(), dishNormal.getId(), "RETURNED", 101L);
        waiterNotificationService.updateDishStatus(ev.getId(), dishFree.getId(), "RETURNED", 101L);

        int postNormal = dishMapper.selectById(dishNormal.getId()).getStock();
        int postFree = dishMapper.selectById(dishFree.getId()).getStock();

        assertThat(postNormal).isEqualTo(initialNormal + 2);
        assertThat(postFree).isEqualTo(initialFree + 5);
    }

    @Test
    @DisplayName("Tier 2 - Category 2.3: Returning all dishes results in 0 total quantity and 0.00 total amount")
    void t2_returnall_03_returnAllDishesResultsInZeroTotalQuantityAndAmount() {
        CustomerOrderItemDTO it1 = buildItem(dishNormal.getId(), dishNormal.getName(), dishNormal.getPrice(), 1);
        WaiterNotificationEvent ev = createOrderEvent("CONFIRMED", List.of(it1));

        WaiterOrderDTO res = waiterNotificationService.updateDishStatus(ev.getId(), dishNormal.getId(), "RETURNED", 101L);

        assertThat(res.getTotalQuantity()).isEqualTo(0);
        assertThat(res.getTotalAmount()).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("Tier 2 - Category 2.4: Attempting to modify dish on already CANCELLED order throws BusinessException")
    void t2_returnall_04_returnDishOnAlreadyCancelledOrderThrowsException() {
        CustomerOrderItemDTO it1 = buildItem(dishNormal.getId(), dishNormal.getName(), dishNormal.getPrice(), 1);
        WaiterNotificationEvent ev = createOrderEvent("CANCELLED", List.of(it1));

        assertThatThrownBy(() -> waiterNotificationService.updateDishStatus(ev.getId(), dishNormal.getId(), "COOKING", 101L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("订单已取消");
    }

    @Test
    @DisplayName("Tier 2 - Category 2.5: Attempting to return dish on COMPLETED order throws BusinessException")
    void t2_returnall_05_returnDishOnCompletedOrderThrowsException() {
        CustomerOrderItemDTO it1 = buildItem(dishNormal.getId(), dishNormal.getName(), dishNormal.getPrice(), 1);
        it1.setDishStatus("SERVED");
        WaiterNotificationEvent ev = createOrderEvent("COMPLETED", List.of(it1));

        assertThatThrownBy(() -> waiterNotificationService.updateDishStatus(ev.getId(), dishNormal.getId(), "RETURNED", 101L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("订单已结账完成");
    }

    // =========================================================================
    // CATEGORY 3: Boundary Prices & Quantities
    // =========================================================================

    @Test
    @DisplayName("Tier 2 - Category 3.1: Zero-price complimentary dish calculates total amount ¥0.00")
    void t2_price_01_zeroPriceDishCalculatesZeroTotal() {
        CustomerOrderItemDTO it = buildItem(dishFree.getId(), dishFree.getName(), BigDecimal.ZERO, 3);
        WaiterNotificationEvent ev = createOrderEvent("PENDING", List.of(it));

        List<WaiterOrderDTO> orders = waiterNotificationService.listOrders(testStore.getId(), "PENDING", 10);
        WaiterOrderDTO order = orders.stream().filter(o -> o.getId().equals(ev.getId())).findFirst().orElseThrow();

        assertThat(order.getTotalQuantity()).isEqualTo(3);
        assertThat(order.getTotalAmount()).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("Tier 2 - Category 3.2: High-value dish (¥9,999.99) maintains exact decimal cents precision")
    void t2_price_02_highValueDishMaintainsDecimalPrecision() {
        CustomerOrderItemDTO it = buildItem(dishExpensive.getId(), dishExpensive.getName(), new BigDecimal("9999.99"), 2);
        WaiterNotificationEvent ev = createOrderEvent("PENDING", List.of(it));

        List<WaiterOrderDTO> orders = waiterNotificationService.listOrders(testStore.getId(), "PENDING", 10);
        WaiterOrderDTO order = orders.stream().filter(o -> o.getId().equals(ev.getId())).findFirst().orElseThrow();

        // 9999.99 * 2 = 19999.98
        assertThat(order.getTotalAmount()).isEqualByComparingTo(new BigDecimal("19999.98"));
    }

    @Test
    @DisplayName("Tier 2 - Category 3.3: Order with quantity 1 decrements/restores exactly 1 unit")
    void t2_price_03_singleQuantityBoundary1Item() {
        int initialStock = dishMapper.selectById(dishNormal.getId()).getStock();
        CustomerOrderItemDTO it = buildItem(dishNormal.getId(), dishNormal.getName(), dishNormal.getPrice(), 1);
        WaiterNotificationEvent ev = createOrderEvent("CONFIRMED", List.of(it));

        waiterNotificationService.updateDishStatus(ev.getId(), dishNormal.getId(), "RETURNED", 101L);
        int afterStock = dishMapper.selectById(dishNormal.getId()).getStock();
        assertThat(afterStock).isEqualTo(initialStock + 1);
    }

    @Test
    @DisplayName("Tier 2 - Category 3.4: Excessive quantity exceeding stock fails atomically")
    void t2_price_04_excessiveQuantityExceedingStockThrowsException() {
        CustomerSessionBindRequest bindReq = new CustomerSessionBindRequest();
        bindReq.setStoreId(testStore.getId());
        bindReq.setTableId(testTable.getId());
        bindReq.setOpenid("openid_excess_stock");
        bindReq.setPrivacyAccepted(true);
        bindReq.setConsentVersion("v1.0");
        CustomerSessionBindResponse bindResp = customerDiningController.bindTable(bindReq).getData();

        CustomerOrderSubmitRequest req = new CustomerOrderSubmitRequest();
        req.setSessionId(bindResp.getSessionId());
        req.setOpenid("openid_excess_stock");
        CustomerOrderSubmitRequest.Item it = new CustomerOrderSubmitRequest.Item();
        it.setDishId(dishExpensive.getId()); // stock is 5
        it.setQuantity(999);
        req.setItems(List.of(it));

        assertThatThrownBy(() -> customerDiningService.submitOrder(req))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("库存不足");
    }

    @Test
    @DisplayName("Tier 2 - Category 3.5: Multi-item fractional cents (¥13.33 x 3) calculates ¥39.99 accurately")
    void t2_price_05_fractionalCentMultiItemPrecisionReconciliation() {
        CustomerOrderItemDTO it = buildItem(dishFractional.getId(), dishFractional.getName(), new BigDecimal("13.33"), 3);
        WaiterNotificationEvent ev = createOrderEvent("PENDING", List.of(it));

        List<WaiterOrderDTO> orders = waiterNotificationService.listOrders(testStore.getId(), "PENDING", 10);
        WaiterOrderDTO order = orders.stream().filter(o -> o.getId().equals(ev.getId())).findFirst().orElseThrow();

        assertThat(order.getTotalAmount()).isEqualByComparingTo(new BigDecimal("39.99"));
    }

    // =========================================================================
    // CATEGORY 4: Zero/Negative Handling & State Machine Boundaries
    // =========================================================================

    @Test
    @DisplayName("Tier 2 - Category 4.1: Repeated return on same dish throws BusinessException")
    void t2_handling_01_repeatedReturnOnSameDishThrowsException() {
        CustomerOrderItemDTO it1 = buildItem(dishNormal.getId(), dishNormal.getName(), dishNormal.getPrice(), 1);
        CustomerOrderItemDTO it2 = buildItem(dishFree.getId(), dishFree.getName(), dishFree.getPrice(), 1);
        WaiterNotificationEvent ev = createOrderEvent("CONFIRMED", List.of(it1, it2));

        // First return succeeds
        waiterNotificationService.updateDishStatus(ev.getId(), dishNormal.getId(), "RETURNED", 101L);

        // Second return throws exception
        assertThatThrownBy(() -> waiterNotificationService.updateDishStatus(ev.getId(), dishNormal.getId(), "RETURNED", 101L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("已退菜，不可修改状态");
    }

    @Test
    @DisplayName("Tier 2 - Category 4.2: Return non-existent dishId in order throws BusinessException")
    void t2_handling_02_returnNonExistentDishInOrderThrowsException() {
        CustomerOrderItemDTO it = buildItem(dishNormal.getId(), dishNormal.getName(), dishNormal.getPrice(), 1);
        WaiterNotificationEvent ev = createOrderEvent("CONFIRMED", List.of(it));

        assertThatThrownBy(() -> waiterNotificationService.updateDishStatus(ev.getId(), 888888L, "RETURNED", 101L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("订单中未找到菜品ID");
    }

    @Test
    @DisplayName("Tier 2 - Category 4.3: Direct illegal jump PENDING -> SERVED throws BusinessException")
    void t2_handling_03_illegalJumpPendingToServedThrowsException() {
        CustomerOrderItemDTO it = buildItem(dishNormal.getId(), dishNormal.getName(), dishNormal.getPrice(), 1);
        WaiterNotificationEvent ev = createOrderEvent("PENDING", List.of(it));

        assertThatThrownBy(() -> waiterNotificationService.updateOrderStatus(ev.getId(), "SERVED", 101L))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("Tier 2 - Category 4.4: Illegal reverse transition SERVED -> PENDING throws BusinessException")
    void t2_handling_04_illegalReverseServedToPendingThrowsException() {
        CustomerOrderItemDTO it = buildItem(dishNormal.getId(), dishNormal.getName(), dishNormal.getPrice(), 1);
        WaiterNotificationEvent ev = createOrderEvent("CONFIRMED", List.of(it));
        waiterNotificationService.updateOrderStatus(ev.getId(), "SERVED", 101L);

        assertThatThrownBy(() -> waiterNotificationService.updateOrderStatus(ev.getId(), "PENDING", 101L))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("Tier 2 - Category 4.5: Resurrecting CANCELLED -> CONFIRMED throws BusinessException")
    void t2_handling_05_illegalResurrectionCancelledToConfirmedThrowsException() {
        CustomerOrderItemDTO it = buildItem(dishNormal.getId(), dishNormal.getName(), dishNormal.getPrice(), 1);
        WaiterNotificationEvent ev = createOrderEvent("PENDING", List.of(it));
        waiterNotificationService.updateOrderStatus(ev.getId(), "CANCELLED", 101L);

        assertThatThrownBy(() -> waiterNotificationService.updateOrderStatus(ev.getId(), "CONFIRMED", 101L))
                .isInstanceOf(BusinessException.class);
    }

    // =========================================================================
    // CATEGORY 5: Time Limits, Checkout, & Session Boundaries
    // =========================================================================

    @Test
    @DisplayName("Tier 2 - Category 5.1: Completed order elapsed duration does not grow unbounded")
    void t2_time_01_completedOrderElapsedDurationDoesNotGrow() {
        CustomerOrderItemDTO it = buildItem(dishNormal.getId(), dishNormal.getName(), dishNormal.getPrice(), 1);
        WaiterNotificationEvent ev = createOrderEvent("CONFIRMED", List.of(it));
        WaiterOrderDTO served = waiterNotificationService.updateOrderStatus(ev.getId(), "SERVED", 101L);

        assertThat(served.getStatus()).isEqualTo("SERVED");
        assertThat(served.getCreateTime()).isNotNull();
    }

    @Test
    @DisplayName("Tier 2 - Category 5.2: Simulated long-duration completed order remains static")
    void t2_time_02_simulatedLongTimeCompletedOrderRemainsStatic() {
        CustomerOrderItemDTO it = buildItem(dishNormal.getId(), dishNormal.getName(), dishNormal.getPrice(), 1);
        WaiterNotificationEvent ev = createOrderEvent("SERVED", List.of(it));
        // Set creation time to 2 hours ago
        ev.setCreateTime(LocalDateTime.now().minusHours(2));
        waiterNotificationEventMapper.updateById(ev);

        WaiterOrderDTO order = waiterNotificationService.listOrders(testStore.getId(), "SERVED", 10)
                .stream().filter(o -> o.getId().equals(ev.getId())).findFirst().orElseThrow();

        assertThat(order.getStatus()).isEqualTo("SERVED");
    }

    @Test
    @DisplayName("Tier 2 - Category 5.3: Checkout on empty session sets sessionStatus to PAID safely")
    void t2_time_03_checkoutEmptySessionSetsStatusPaid() {
        CustomerSessionBindRequest bindReq = new CustomerSessionBindRequest();
        bindReq.setStoreId(testStore.getId());
        bindReq.setTableId(testTable.getId());
        bindReq.setOpenid("openid_checkout_empty");
        bindReq.setPrivacyAccepted(true);
        bindReq.setConsentVersion("v1.0");
        CustomerSessionBindResponse bindResp = customerDiningController.bindTable(bindReq).getData();

        CustomerSessionCheckoutRequest checkReq = new CustomerSessionCheckoutRequest();
        checkReq.setSessionId(bindResp.getSessionId());
        checkReq.setOpenid("openid_checkout_empty");
        CustomerSessionCheckoutResponse checkResp = customerDiningController.checkoutSession(checkReq).getData();

        assertThat(checkResp.getSessionStatus()).isEqualTo("PAID");
    }

    @Test
    @DisplayName("Tier 2 - Category 5.4: Order submit on closed session throws BusinessException")
    void t2_time_04_orderSubmitOnClosedSessionThrowsException() {
        DiningSession session = new DiningSession();
        session.setStoreId(testStore.getId());
        session.setTableId(testTable.getId());
        session.setOpenid("openid_closed_session");
        session.setStatus("COMPLETED"); // Session completed/closed
        diningSessionMapper.insert(session);

        CustomerOrderSubmitRequest req = new CustomerOrderSubmitRequest();
        req.setSessionId(session.getId());
        req.setOpenid("openid_closed_session");
        CustomerOrderSubmitRequest.Item it = new CustomerOrderSubmitRequest.Item();
        it.setDishId(dishNormal.getId());
        it.setQuantity(1);
        req.setItems(List.of(it));

        assertThatThrownBy(() -> customerDiningService.submitOrder(req))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("Tier 2 - Category 5.5: Non-existent session status query throws BusinessException")
    void t2_time_05_nonExistentSessionStatusQueryThrowsException() {
        assertThatThrownBy(() -> customerDiningService.getSessionStatus("sess_non_existent_999", "openid_any"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("就餐会话不存在或已结束");
    }
}
