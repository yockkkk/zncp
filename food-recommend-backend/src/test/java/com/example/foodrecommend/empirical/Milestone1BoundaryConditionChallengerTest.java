package com.example.foodrecommend.empirical;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.foodrecommend.common.BusinessException;
import com.example.foodrecommend.dto.CustomerOrderItemDTO;
import com.example.foodrecommend.dto.CustomerOrderSubmitRequest;
import com.example.foodrecommend.dto.CustomerOrderSubmitResponse;
import com.example.foodrecommend.dto.WaiterOrderDTO;
import com.example.foodrecommend.dto.copilot.CustomerCopilotChatRequest;
import com.example.foodrecommend.dto.copilot.CustomerCopilotChatResponse;
import com.example.foodrecommend.dto.copilot.WaiterRealtimeEventDTO;
import com.example.foodrecommend.engine.AgentB1CustomerCopilotEngine;
import com.example.foodrecommend.entity.DiningSession;
import com.example.foodrecommend.entity.DiningSessionMember;
import com.example.foodrecommend.entity.Dish;
import com.example.foodrecommend.entity.StoreTable;
import com.example.foodrecommend.mapper.CustomerGlobalProfileMapper;
import com.example.foodrecommend.mapper.DiningSessionMapper;
import com.example.foodrecommend.mapper.DiningSessionMemberMapper;
import com.example.foodrecommend.mapper.DishMapper;
import com.example.foodrecommend.mapper.RecommendationFeedbackMapper;
import com.example.foodrecommend.mapper.RecommendationRecordMapper;
import com.example.foodrecommend.mapper.StoreTableMapper;
import com.example.foodrecommend.mapper.WaiterNotificationEventMapper;
import com.example.foodrecommend.security.PrivacyCryptoService;
import com.example.foodrecommend.service.CustomerRateLimitService;
import com.example.foodrecommend.service.CustomerSessionLockService;
import com.example.foodrecommend.service.DishService;
import com.example.foodrecommend.service.RecommendService;
import com.example.foodrecommend.service.VoiceUnderstandingService;
import com.example.foodrecommend.service.WaiterNotificationService;
import com.example.foodrecommend.service.impl.CustomerCopilotServiceImpl;
import com.example.foodrecommend.service.impl.CustomerDiningServiceImpl;
import com.example.foodrecommend.service.impl.DishServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * Empirical Adversarial Challenger Test Suite for Milestone 1:
 * Boundary Condition 1: Stock limit edge cases (stock == quantity, stock == 0, stock < quantity, multi-spec aggregation)
 * Boundary Condition 2: Urge dish intent vs non-urge messages (WebSocket STOMP event broadcast selectivity)
 * Boundary Condition 3: Customer session membership validation (legitimate member vs attacker openid)
 */
public class Milestone1BoundaryConditionChallengerTest {

    // =========================================================================
    // BOUNDARY CONDITION 1: Stock Limit Edge Cases
    // =========================================================================
    @Nested
    @ExtendWith(MockitoExtension.class)
    @DisplayName("Boundary 1: Order Submission Stock Limits & Atomic Deduction")
    class StockLimitBoundaryTests {

        @Mock private StoreTableMapper storeTableMapper;
        @Mock private DiningSessionMapper diningSessionMapper;
        @Mock private DiningSessionMemberMapper diningSessionMemberMapper;
        @Mock private CustomerGlobalProfileMapper customerGlobalProfileMapper;
        @Mock private VoiceUnderstandingService voiceUnderstandingService;
        @Mock private RecommendService recommendService;
        @Mock private WaiterNotificationService waiterNotificationService;
        @Mock private RecommendationRecordMapper recommendationRecordMapper;
        @Mock private RecommendationFeedbackMapper recommendationFeedbackMapper;
        @Mock private DishService dishService;
        @Mock private PrivacyCryptoService privacyCryptoService;
        @Mock private CustomerRateLimitService customerRateLimitService;
        @Mock private CustomerSessionLockService customerSessionLockService;
        @Mock private TransactionTemplate transactionTemplate;

        @InjectMocks
        private CustomerDiningServiceImpl customerDiningService;

        private DiningSession activeSession;
        private StoreTable storeTable;

        @BeforeEach
        void setUp() {
            lenient().when(customerSessionLockService.executeWithSessionLock(anyString(), any()))
                    .thenAnswer(inv -> ((java.util.function.Supplier<?>) inv.getArgument(1)).get());
            lenient().when(transactionTemplate.execute(any()))
                    .thenAnswer(inv -> ((TransactionCallback<?>) inv.getArgument(0)).doInTransaction(null));

            activeSession = new DiningSession();
            activeSession.setId("sess_stock_boundary");
            activeSession.setStoreId(1L);
            activeSession.setTableId(10L);
            activeSession.setStatus("ACTIVE");
            // Feature 5 强校验：提交订单时若请求未传 partySize，则回落到会话的 partySize，
            // 两者同时缺失会在库存校验之前先抛「就餐人数」业务异常，
            // 使本组库存边界用例偏离被测目标，故此处显式给出合法值（1-10）。
            activeSession.setPartySize(2);

            storeTable = new StoreTable();
            storeTable.setId(10L);
            storeTable.setStoreId(1L);
            storeTable.setTableNumber("T10");
            storeTable.setStatus(1);
            storeTable.setCurrentSessionId("sess_stock_boundary");

            lenient().when(diningSessionMapper.selectById("sess_stock_boundary")).thenReturn(activeSession);
            lenient().when(storeTableMapper.selectById(10L)).thenReturn(storeTable);
            lenient().when(diningSessionMemberMapper.selectCount(any())).thenReturn(1L);
        }

        @Test
        @DisplayName("BC1.1: Stock exactly equals requested quantity -> succeeds and stock deducted to 0")
        void orderSubmit_stockEqualToRequestedQuantity_succeeds() {
            Dish dish = new Dish();
            dish.setId(201L);
            dish.setName("招牌剁椒鱼头");
            dish.setPrice(new BigDecimal("88.00"));
            dish.setStock(5);
            dish.setStatus(1);
            when(dishService.getById(201L)).thenReturn(dish);

            CustomerOrderSubmitRequest.Item item = new CustomerOrderSubmitRequest.Item();
            item.setDishId(201L);
            item.setQuantity(5);
            item.setSpecification("微辣");

            CustomerOrderSubmitRequest request = new CustomerOrderSubmitRequest();
            request.setSessionId("sess_stock_boundary");
            request.setOpenid("openid_member_ok");
            request.setItems(List.of(item));

            CustomerOrderSubmitResponse response = customerDiningService.submitOrder(request);

            assertThat(response).isNotNull();
            assertThat(response.getTotalQuantity()).isEqualTo(5);
            assertThat(response.getItems()).hasSize(1);
            assertThat(response.getItems().get(0).getSpecification()).isEqualTo("微辣");

            verify(dishService).deductStock(201L, 5);
            verify(waiterNotificationService).publishCustomerOrder(eq(activeSession), eq(storeTable), any(), any());
        }

        @Test
        @DisplayName("BC1.2: Multi-specification items for same dish aggregate to exact stock -> succeeds")
        void orderSubmit_multipleSpecsAggregateEqualsStock_succeeds() {
            Dish dish = new Dish();
            dish.setId(202L);
            dish.setName("精品肥牛");
            dish.setPrice(new BigDecimal("48.00"));
            dish.setStock(10);
            dish.setStatus(1);
            when(dishService.getById(202L)).thenReturn(dish);

            CustomerOrderSubmitRequest.Item item1 = new CustomerOrderSubmitRequest.Item();
            item1.setDishId(202L);
            item1.setQuantity(6);
            item1.setSpecification("麻辣");

            CustomerOrderSubmitRequest.Item item2 = new CustomerOrderSubmitRequest.Item();
            item2.setDishId(202L);
            item2.setQuantity(4);
            item2.setSpecification("番茄");

            CustomerOrderSubmitRequest request = new CustomerOrderSubmitRequest();
            request.setSessionId("sess_stock_boundary");
            request.setOpenid("openid_member_ok");
            request.setItems(List.of(item1, item2));

            CustomerOrderSubmitResponse response = customerDiningService.submitOrder(request);

            assertThat(response).isNotNull();
            assertThat(response.getTotalQuantity()).isEqualTo(10);
            assertThat(response.getItems()).hasSize(2);

            // Deducts total aggregated quantity 10 for dish 202L exactly once
            verify(dishService).deductStock(202L, 10);
        }

        @Test
        @DisplayName("BC1.3: Stock is 0 and quantity is 1 -> throws BusinessException with stock 0")
        void orderSubmit_stockZero_throwsBusinessException() {
            Dish dish = new Dish();
            dish.setId(203L);
            dish.setName("清蒸石斑鱼");
            dish.setPrice(new BigDecimal("168.00"));
            dish.setStock(0);
            dish.setStatus(1);
            when(dishService.getById(203L)).thenReturn(dish);

            CustomerOrderSubmitRequest.Item item = new CustomerOrderSubmitRequest.Item();
            item.setDishId(203L);
            item.setQuantity(1);

            CustomerOrderSubmitRequest request = new CustomerOrderSubmitRequest();
            request.setSessionId("sess_stock_boundary");
            request.setOpenid("openid_member_ok");
            request.setItems(List.of(item));

            assertThatThrownBy(() -> customerDiningService.submitOrder(request))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("库存不足")
                    .hasMessageContaining("0");

            verify(dishService, never()).deductStock(anyLong(), anyInt());
            verifyNoInteractions(waiterNotificationService);
        }

        @Test
        @DisplayName("BC1.4: Stock is less than requested quantity (stock=3, qty=5) -> throws BusinessException")
        void orderSubmit_stockLessThanQuantity_throwsBusinessException() {
            Dish dish = new Dish();
            dish.setId(204L);
            dish.setName("波士顿龙虾");
            dish.setPrice(new BigDecimal("298.00"));
            dish.setStock(3);
            dish.setStatus(1);
            when(dishService.getById(204L)).thenReturn(dish);

            CustomerOrderSubmitRequest.Item item = new CustomerOrderSubmitRequest.Item();
            item.setDishId(204L);
            item.setQuantity(5);

            CustomerOrderSubmitRequest request = new CustomerOrderSubmitRequest();
            request.setSessionId("sess_stock_boundary");
            request.setOpenid("openid_member_ok");
            request.setItems(List.of(item));

            assertThatThrownBy(() -> customerDiningService.submitOrder(request))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("库存不足")
                    .hasMessageContaining("当前库存: 3");

            verify(dishService, never()).deductStock(anyLong(), anyInt());
            verifyNoInteractions(waiterNotificationService);
        }

        @Test
        @DisplayName("BC1.5: Multi-spec items aggregate to exceed stock (stock=5, 3+3=6) -> throws BusinessException")
        void orderSubmit_multiSpecAggregateExceedsStock_throwsBusinessException() {
            Dish dish = new Dish();
            dish.setId(205L);
            dish.setName("小炒黄牛肉");
            dish.setPrice(new BigDecimal("58.00"));
            dish.setStock(5);
            dish.setStatus(1);
            when(dishService.getById(205L)).thenReturn(dish);

            CustomerOrderSubmitRequest.Item item1 = new CustomerOrderSubmitRequest.Item();
            item1.setDishId(205L);
            item1.setQuantity(3);
            item1.setSpecification("微辣");

            CustomerOrderSubmitRequest.Item item2 = new CustomerOrderSubmitRequest.Item();
            item2.setDishId(205L);
            item2.setQuantity(3);
            item2.setSpecification("特辣");

            CustomerOrderSubmitRequest request = new CustomerOrderSubmitRequest();
            request.setSessionId("sess_stock_boundary");
            request.setOpenid("openid_member_ok");
            request.setItems(List.of(item1, item2));

            assertThatThrownBy(() -> customerDiningService.submitOrder(request))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("库存不足")
                    .hasMessageContaining("当前库存: 5");

            verify(dishService, never()).deductStock(anyLong(), anyInt());
            verifyNoInteractions(waiterNotificationService);
        }

        @Test
        @DisplayName("BC1.6: Stock is null -> throws BusinessException with current stock 0")
        void orderSubmit_stockNull_throwsBusinessException() {
            Dish dish = new Dish();
            dish.setId(206L);
            dish.setName("老火例汤");
            dish.setPrice(new BigDecimal("28.00"));
            dish.setStock(null);
            dish.setStatus(1);
            when(dishService.getById(206L)).thenReturn(dish);

            CustomerOrderSubmitRequest.Item item = new CustomerOrderSubmitRequest.Item();
            item.setDishId(206L);
            item.setQuantity(1);

            CustomerOrderSubmitRequest request = new CustomerOrderSubmitRequest();
            request.setSessionId("sess_stock_boundary");
            request.setOpenid("openid_member_ok");
            request.setItems(List.of(item));

            assertThatThrownBy(() -> customerDiningService.submitOrder(request))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("库存不足")
                    .hasMessageContaining("当前库存: 0");

            verify(dishService, never()).deductStock(anyLong(), anyInt());
        }

        @Test
        @DisplayName("BC1.7: DeductStock failure due to concurrent race -> wrapped into BusinessException")
        void orderSubmit_concurrentDeductionFailure_throwsWrappedBusinessException() {
            Dish dish = new Dish();
            dish.setId(207L);
            dish.setName("手撕包菜");
            dish.setPrice(new BigDecimal("22.00"));
            dish.setStock(2);
            dish.setStatus(1);
            when(dishService.getById(207L)).thenReturn(dish);
            doThrow(new BusinessException("库存不足，当前库存: 1")).when(dishService).deductStock(207L, 2);

            CustomerOrderSubmitRequest.Item item = new CustomerOrderSubmitRequest.Item();
            item.setDishId(207L);
            item.setQuantity(2);

            CustomerOrderSubmitRequest request = new CustomerOrderSubmitRequest();
            request.setSessionId("sess_stock_boundary");
            request.setOpenid("openid_member_ok");
            request.setItems(List.of(item));

            assertThatThrownBy(() -> customerDiningService.submitOrder(request))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("手撕包菜")
                    .hasMessageContaining("库存不足");

            verifyNoInteractions(waiterNotificationService);
        }
    }

    // =========================================================================
    // BOUNDARY CONDITION 2: Urge Dish Intent vs Non-Urge Messages Broadcast
    // =========================================================================
    @Nested
    @ExtendWith(MockitoExtension.class)
    @DisplayName("Boundary 2: Urge Dish Intent vs Non-Urge Messages WebSocket Broadcast")
    class UrgeDishBroadcastTests {

        @Mock private AgentB1CustomerCopilotEngine copilotEngine;
        @Mock private DishService dishService;
        @Mock private WaiterNotificationService waiterNotificationService;
        @Mock private DiningSessionMapper diningSessionMapper;
        @Mock private DiningSessionMemberMapper diningSessionMemberMapper;
        @Mock private StoreTableMapper storeTableMapper;
        @Mock private WaiterNotificationEventMapper notificationEventMapper;
        @Mock private SimpMessagingTemplate messagingTemplate;

        @InjectMocks
        private CustomerCopilotServiceImpl customerCopilotService;

        private DiningSession mockSession;

        @BeforeEach
        void setUp() {
            mockSession = new DiningSession();
            mockSession.setId("sess_rush_test");
            mockSession.setStoreId(1L);
            mockSession.setTableId(3L);

            lenient().when(diningSessionMemberMapper.selectCount(any())).thenReturn(1L);
            lenient().when(diningSessionMapper.selectById("sess_rush_test")).thenReturn(mockSession);
            lenient().when(dishService.listAvailable()).thenReturn(Collections.emptyList());
        }

        @ParameterizedTest(name = "Urge phrase \"{0}\" triggers STOMP DISH_RUSH broadcast")
        @ValueSource(strings = {
                "催单",
                "服务员帮我催一下",
                "催菜",
                "快点上菜啊，等了半小时了",
                "加急出餐一下",
                "上菜太慢了",
                "菜怎么还没上？",
                "RUSH_DISH"
        })
        @DisplayName("BC2.1: Urge dish intents broadcast DISH_RUSH event to /topic/store/{storeId}/waiters")
        void chat_urgeDishKeywords_broadcastsDishRush(String urgeMessage) {
            CustomerCopilotChatRequest request = CustomerCopilotChatRequest.builder()
                    .sessionId("sess_rush_test")
                    .openid("openid_rush_user")
                    .storeId(1L)
                    .tableId(3L)
                    .tableNumber("A03")
                    .message(urgeMessage)
                    .build();

            WaiterOrderDTO order = new WaiterOrderDTO();
            order.setId(881L);
            when(waiterNotificationService.listOrdersBySessionId("sess_rush_test")).thenReturn(List.of(order));

            CustomerCopilotChatResponse engineResponse = CustomerCopilotChatResponse.builder()
                    .intent("ORDER_STATUS_QUERY")
                    .reply("已向后厨催单，正在加急制作中！")
                    .build();
            when(copilotEngine.analyze(any(), any(), any())).thenReturn(engineResponse);

            CustomerCopilotChatResponse response = customerCopilotService.chat(request);
            assertThat(response).isNotNull();

            ArgumentCaptor<WaiterRealtimeEventDTO> captor = ArgumentCaptor.forClass(WaiterRealtimeEventDTO.class);
            verify(messagingTemplate, times(1)).convertAndSend(eq("/topic/store/1/waiters"), captor.capture());

            WaiterRealtimeEventDTO broadcasted = captor.getValue();
            assertThat(broadcasted.getType()).isEqualTo("DISH_RUSH");
            assertThat(broadcasted.getStoreId()).isEqualTo(1L);
            assertThat(broadcasted.getTableNumber()).isEqualTo("A03");
            assertThat(broadcasted.getOrderId()).isEqualTo(881L);
            assertThat(broadcasted.getOrderIds()).containsExactly(881L);
            assertThat(broadcasted.getMessage()).contains("A03").contains("催单");
            assertThat(broadcasted.getTimestamp()).isNotBlank();
        }

        @Test
        @DisplayName("BC2.2: Response containing '加急催促出餐' triggers broadcast even if message keyword differed")
        void chat_responseContainsRushConfirmation_triggersBroadcast() {
            CustomerCopilotChatRequest request = CustomerCopilotChatRequest.builder()
                    .sessionId("sess_rush_test")
                    .openid("openid_rush_user")
                    .storeId(1L)
                    .tableId(3L)
                    .tableNumber("A03")
                    .message("我们的菜做的怎么样了？")
                    .build();

            CustomerCopilotChatResponse engineResponse = CustomerCopilotChatResponse.builder()
                    .intent("ORDER_STATUS_QUERY")
                    .reply("已为您向后厨服务台加急催促出餐，请您稍候片刻~")
                    .build();
            when(copilotEngine.analyze(any(), any(), any())).thenReturn(engineResponse);

            customerCopilotService.chat(request);

            verify(messagingTemplate, times(1)).convertAndSend(eq("/topic/store/1/waiters"), any(WaiterRealtimeEventDTO.class));
        }

        @ParameterizedTest(name = "Non-urge message \"{0}\" must NOT broadcast DISH_RUSH")
        @ValueSource(strings = {
                "我想吃微辣的红烧牛肉",
                "推荐一份不辣的鲜鱼汤",
                "你们店招牌菜是什么？",
                "微辣和中辣有什么区别",
                "有没有儿童套餐？",
                "慢火炖老鸭汤好喝吗", // Contains "慢", but does NOT match "太慢"
                "你好，请问洗手间在哪里？",
                "米饭再加两碗"
        })
        @DisplayName("BC2.3: Non-urge messages do NOT trigger DISH_RUSH WebSocket broadcast")
        void chat_nonUrgeMessages_neverBroadcastDishRush(String nonUrgeMessage) {
            CustomerCopilotChatRequest request = CustomerCopilotChatRequest.builder()
                    .sessionId("sess_rush_test")
                    .openid("openid_regular_user")
                    .storeId(1L)
                    .tableId(3L)
                    .tableNumber("A03")
                    .message(nonUrgeMessage)
                    .build();

            CustomerCopilotChatResponse engineResponse = CustomerCopilotChatResponse.builder()
                    .intent("RECOMMEND")
                    .reply("推荐您品尝我们店的招牌菜品~")
                    .build();
            when(copilotEngine.analyze(any(), any(), any())).thenReturn(engineResponse);

            customerCopilotService.chat(request);

            // Verified: Zero DISH_RUSH broadcast calls to messagingTemplate
            verify(messagingTemplate, never()).convertAndSend(anyString(), any(WaiterRealtimeEventDTO.class));
        }

        @Test
        @DisplayName("BC2.4: Urge dish without active orders handles gracefully with null orderId")
        void chat_urgeDishWithoutActiveOrders_broadcastsGracefully() {
            CustomerCopilotChatRequest request = CustomerCopilotChatRequest.builder()
                    .sessionId("sess_rush_test")
                    .openid("openid_rush_user")
                    .storeId(1L)
                    .tableId(3L)
                    .tableNumber("A03")
                    .message("加急催单")
                    .build();

            when(waiterNotificationService.listOrdersBySessionId("sess_rush_test")).thenReturn(Collections.emptyList());

            CustomerCopilotChatResponse engineResponse = CustomerCopilotChatResponse.builder()
                    .intent("ORDER_STATUS_QUERY")
                    .reply("催单成功")
                    .build();
            when(copilotEngine.analyze(any(), any(), any())).thenReturn(engineResponse);

            customerCopilotService.chat(request);

            ArgumentCaptor<WaiterRealtimeEventDTO> captor = ArgumentCaptor.forClass(WaiterRealtimeEventDTO.class);
            verify(messagingTemplate).convertAndSend(eq("/topic/store/1/waiters"), captor.capture());

            WaiterRealtimeEventDTO broadcasted = captor.getValue();
            assertThat(broadcasted.getType()).isEqualTo("DISH_RUSH");
            assertThat(broadcasted.getOrderId()).isNull();
            assertThat(broadcasted.getOrderIds()).isEmpty();
        }
    }

    // =========================================================================
    // BOUNDARY CONDITION 3: Customer Session Membership Validation (Legit vs Attacker)
    // =========================================================================
    @Nested
    @ExtendWith(MockitoExtension.class)
    @DisplayName("Boundary 3: Customer Session Membership Validation (Legitimate vs Attacker)")
    class SessionMembershipBoundaryTests {

        @Mock private AgentB1CustomerCopilotEngine copilotEngine;
        @Mock private DishService dishService;
        @Mock private WaiterNotificationService waiterNotificationService;
        @Mock private DiningSessionMapper diningSessionMapper;
        @Mock private DiningSessionMemberMapper diningSessionMemberMapper;
        @Mock private StoreTableMapper storeTableMapper;
        @Mock private WaiterNotificationEventMapper notificationEventMapper;
        @Mock private SimpMessagingTemplate messagingTemplate;

        @InjectMocks
        private CustomerCopilotServiceImpl customerCopilotService;

        @Test
        @DisplayName("BC3.1: Legitimate member openid -> passes assertSessionMember and invokes Copilot engine")
        void copilotChat_legitMember_succeeds() {
            CustomerCopilotChatRequest request = CustomerCopilotChatRequest.builder()
                    .sessionId("sess_legit_100")
                    .openid("openid_legit_alice")
                    .storeId(1L)
                    .tableId(2L)
                    .tableNumber("A02")
                    .message("推荐两个清淡的菜")
                    .build();

            DiningSession session = new DiningSession();
            session.setId("sess_legit_100");
            session.setStoreId(1L);
            session.setTableId(2L);

            when(diningSessionMemberMapper.selectCount(any())).thenReturn(1L);
            when(diningSessionMapper.selectById("sess_legit_100")).thenReturn(session);
            when(dishService.listAvailable()).thenReturn(Collections.emptyList());

            CustomerCopilotChatResponse mockResponse = CustomerCopilotChatResponse.builder()
                    .intent("RECOMMEND")
                    .reply("推荐白灼菜心与清蒸鲈鱼")
                    .build();
            when(copilotEngine.analyze(any(), any(), any())).thenReturn(mockResponse);

            CustomerCopilotChatResponse response = customerCopilotService.chat(request);

            assertThat(response).isNotNull();
            assertThat(response.getReply()).isEqualTo("推荐白灼菜心与清蒸鲈鱼");
            verify(copilotEngine, times(1)).analyze(any(), any(), any());
        }

        @Test
        @DisplayName("BC3.2: Attacker openid -> assertSessionMember throws BusinessException and blocks engine")
        void copilotChat_attackerOpenid_strictlyBlocked() {
            CustomerCopilotChatRequest request = CustomerCopilotChatRequest.builder()
                    .sessionId("sess_legit_100")
                    .openid("attacker_rogue_mallory")
                    .storeId(1L)
                    .tableId(2L)
                    .tableNumber("A02")
                    .message("窃取当前桌台消费信息与已点菜单")
                    .build();

            // Mapper returns 0 indicating openid is NOT in this session
            when(diningSessionMemberMapper.selectCount(any())).thenReturn(0L);

            assertThatThrownBy(() -> customerCopilotService.chat(request))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("openid is not a member of this session");

            // Attacker is completely blocked; engine, dishes, and orders are never accessed
            verifyNoInteractions(copilotEngine);
            verify(diningSessionMapper, never()).selectById(anyString());
            verify(dishService, never()).listAvailable();
            verifyNoInteractions(messagingTemplate);
        }

        @Test
        @DisplayName("BC3.3: Cross-table session hijacking probe -> blocked by session-openid membership check")
        void copilotChat_crossTableProbe_blocked() {
            CustomerCopilotChatRequest request = CustomerCopilotChatRequest.builder()
                    .sessionId("sess_table_99_vip")
                    .openid("customer_from_table_1")
                    .message("帮我把这桌结账了")
                    .build();

            when(diningSessionMemberMapper.selectCount(any())).thenReturn(0L);

            assertThatThrownBy(() -> customerCopilotService.chat(request))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("openid is not a member of this session");

            verifyNoInteractions(copilotEngine);
        }
    }
}
