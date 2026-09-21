package com.example.foodrecommend.controller;

import com.example.foodrecommend.dto.copilot.*;
import com.example.foodrecommend.mapper.*;
import com.example.foodrecommend.security.JwtAuthenticationFilter;
import com.example.foodrecommend.security.JwtTokenProvider;
import com.example.foodrecommend.security.SecurityConfig;
import com.example.foodrecommend.service.CustomerCopilotService;
import com.example.foodrecommend.service.OwnerBiService;
import com.example.foodrecommend.service.WaiterCopilotService;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.List;

import static org.hamcrest.Matchers.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = {CustomerCopilotController.class, WaiterCopilotController.class, OwnerCopilotController.class})
@Import(SecurityConfig.class)
public class CustomerAndOwnerCopilotIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockBean
    private CustomerCopilotService customerCopilotService;

    @MockBean
    private WaiterCopilotService waiterCopilotService;

    @MockBean
    private OwnerBiService ownerBiService;

    /** OwnerCopilotController 新增的写操作审批依赖（@WebMvcTest 不会自动扫描 Service） */
    @MockBean
    private com.example.foodrecommend.service.CopilotActionService copilotActionService;

    /** OwnerCopilotController 的 Excel 导入查重依赖 */
    @MockBean
    private com.example.foodrecommend.service.DishService dishService;

    @MockBean
    private JwtAuthenticationFilter jwtAuthenticationFilter;

    @MockBean
    private JwtTokenProvider jwtTokenProvider;

    @MockBean private RecommendationRecordMapper recordMapper;
    @MockBean private RecommendationFeedbackMapper feedbackMapper;
    @MockBean private StoreTableMapper storeTableMapper;
    @MockBean private DishMapper dishMapper;
    @MockBean private UserMapper userMapper;
    @MockBean private PromptTemplateMapper promptTemplateMapper;
    @MockBean private FeedbackIndexDlqMapper feedbackIndexDlqMapper;
    @MockBean private StoreMapper storeMapper;
    @MockBean private DiningSessionMapper diningSessionMapper;
    @MockBean private DiningSessionMemberMapper diningSessionMemberMapper;
    @MockBean private CustomerGlobalProfileMapper customerGlobalProfileMapper;
    @MockBean private WaiterNotificationEventMapper waiterNotificationEventMapper;
    @MockBean private AbnormalTableClearLogMapper abnormalTableClearLogMapper;
    @MockBean private DishAnomalyLogMapper dishAnomalyLogMapper;
    @MockBean private DishReviewMapper dishReviewMapper;
    @MockBean private DishReviewTagMapper dishReviewTagMapper;
    @MockBean private DishTagEvolutionMapper dishTagEvolutionMapper;
    @MockBean private DishTagMapper dishTagMapper;
    @MockBean private DataAnalyticsMapper dataAnalyticsMapper;

    @BeforeEach
    void configureFilterCallThrough() throws Exception {
        doAnswer(invocation -> {
            FilterChain chain = invocation.getArgument(2);
            chain.doFilter(invocation.getArgument(0), invocation.getArgument(1));
            return null;
        }).when(jwtAuthenticationFilter).doFilter(
                any(ServletRequest.class), any(ServletResponse.class), any(FilterChain.class));
    }

    @Test
    @WithMockUser(roles = "CUSTOMER")
    @DisplayName("R2 Customer Copilot: 帮我减5份五花肉 -> 生成标准 Action Preview Card")
    void testCustomerCopilotReduceDishActionCard() throws Exception {
        CustomerCartItemDTO item1 = CustomerCartItemDTO.builder()
                .dishId(102L)
                .name("精品五花肉")
                .price(new BigDecimal("32.00"))
                .quantity(8)
                .build();

        CustomerCopilotChatRequest request = CustomerCopilotChatRequest.builder()
                .sessionId("SESSION_TEST_101")
                .storeId(1L)
                .tableId(1L)
                .message("10多个人点菜点多了，帮我减5份五花肉")
                .cart(List.of(item1))
                .build();

        when(customerCopilotService.chat(any())).thenReturn(CustomerCopilotChatResponse.builder()
                .intent("CART_MUTATION")
                .actionCard(CopilotActionCardDTO.builder()
                        .action("CART_UPDATE")
                        .dishName("精品五花肉")
                        .delta(-5)
                        .currentQty(8)
                        .targetQty(3)
                        .requireConfirm(true)
                        .build())
                .reply("为您找到购物车中的精品五花肉，已生成调减 5 份的确认卡片。")
                .build());

        mockMvc.perform(post("/api/customer/copilot/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.intent").value("CART_MUTATION"))
                .andExpect(jsonPath("$.data.actionCard").exists())
                .andExpect(jsonPath("$.data.actionCard.action").value("CART_UPDATE"))
                .andExpect(jsonPath("$.data.actionCard.dishName").value("精品五花肉"))
                .andExpect(jsonPath("$.data.actionCard.delta").value(-5))
                .andExpect(jsonPath("$.data.actionCard.currentQty").value(8))
                .andExpect(jsonPath("$.data.actionCard.targetQty").value(3))
                .andExpect(jsonPath("$.data.actionCard.requireConfirm").value(true));
    }

    @Test
    @WithMockUser(roles = "CUSTOMER")
    @DisplayName("R2 Customer Copilot: 越界或无意义问题触发礼貌追问/拒答 (OUT_OF_BOUNDS)")
    void testCustomerCopilotOutOfBoundsClarification() throws Exception {
        CustomerCopilotChatRequest request = CustomerCopilotChatRequest.builder()
                .sessionId("SESSION_TEST_102")
                .storeId(1L)
                .message("我想买一张去北京的飞机票")
                .cart(List.of())
                .build();

        when(customerCopilotService.chat(any())).thenReturn(CustomerCopilotChatResponse.builder()
                .intent("OUT_OF_BOUNDS")
                .reply("抱歉，我是餐厅点餐助手，主要协助您加减菜品、了解菜品口味或呼叫服务。请问有餐饮相关的问题需要我协助吗？")
                .build());

        mockMvc.perform(post("/api/customer/copilot/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.intent").value("OUT_OF_BOUNDS"))
                .andExpect(jsonPath("$.data.actionCard").doesNotExist())
                .andExpect(jsonPath("$.data.reply").isNotEmpty());
    }

    @Test
    @WithMockUser(roles = "WAITER")
    @DisplayName("R3 Waiter Copilot: 批量查看待清台桌位指令 (FILTER_DIRTY_TABLES)")
    void testWaiterCopilotBatchTableCommand() throws Exception {
        WaiterCopilotCommandRequest request = WaiterCopilotCommandRequest.builder()
                .storeId(1L)
                .commandText("帮我查看所有待清理的脏台桌位")
                .build();

        when(waiterCopilotService.executeCommand(any(), any())).thenReturn(WaiterCopilotCommandResponse.builder()
                .intent("FILTER_DIRTY_TABLES")
                .executed(true)
                .actionType("FILTER_TABLES")
                .reply("当前共有 1 张桌位待清理（A02），已在上方全景视图为您高亮标出！")
                .build());

        mockMvc.perform(post("/api/waiter/copilot/command")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.intent").value("FILTER_DIRTY_TABLES"))
                .andExpect(jsonPath("$.data.reply").isNotEmpty());
    }

    @Test
    @WithMockUser(roles = "OWNER")
    @DisplayName("R4 Owner BI Copilot: 帮我统计这两天的销量高菜品和哪些菜品新增了哪些评论")
    void testOwnerBiCopilotMultiDimensionalQuery() throws Exception {
        OwnerCopilotChatRequest request = OwnerCopilotChatRequest.builder()
                .storeId(1L)
                .message("帮我统计这两天的销量高菜品和哪些菜品新增了哪些评论")
                .build();

        when(ownerBiService.chat(any())).thenReturn(OwnerCopilotChatResponse.builder()
                .narrative("这两天销量最高的菜品为麻婆豆腐...")
                .thoughtSteps(List.of(
                        ThoughtStepVO.builder().step(1).description("调用销量工具").build(),
                        ThoughtStepVO.builder().step(2).description("调用评论演化工具").build()
                ))
                .generativeWidgets(List.of(
                        GenerativeWidgetVO.builder().type("BAR_CHART").title("热销排行").build()
                ))
                .deepLinks(List.of(
                        DeepLinkVO.builder().title("菜品管理").path("/dishes").build()
                ))
                .build());

        mockMvc.perform(post("/api/owner/copilot/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.narrative").isNotEmpty())
                .andExpect(jsonPath("$.data.thoughtSteps", hasSize(greaterThanOrEqualTo(2))))
                .andExpect(jsonPath("$.data.generativeWidgets", hasSize(greaterThanOrEqualTo(1))))
                .andExpect(jsonPath("$.data.deepLinks", hasSize(greaterThanOrEqualTo(1))))
                .andExpect(jsonPath("$.data.deepLinks[0].path").isNotEmpty());
    }
}
