package com.example.foodrecommend.empirical;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.foodrecommend.common.BusinessException;
import com.example.foodrecommend.dto.CustomerSessionBindRequest;
import com.example.foodrecommend.dto.CustomerSessionBindResponse;
import com.example.foodrecommend.dto.DiningSessionDTO;
import com.example.foodrecommend.dto.LoginDTO;
import com.example.foodrecommend.dto.LoginResultDTO;
import com.example.foodrecommend.entity.DiningSession;
import com.example.foodrecommend.entity.StoreTable;
import com.example.foodrecommend.entity.User;
import com.example.foodrecommend.mapper.*;
import com.example.foodrecommend.security.JwtAuthenticationFilter;
import com.example.foodrecommend.security.JwtTokenProvider;
import com.example.foodrecommend.security.PrivacyCryptoService;
import com.example.foodrecommend.security.SecurityConfig;
import com.example.foodrecommend.service.CustomerRateLimitService;
import com.example.foodrecommend.service.CustomerSessionLockService;
import com.example.foodrecommend.service.DishService;
import com.example.foodrecommend.service.RecommendService;
import com.example.foodrecommend.service.VoiceUnderstandingService;
import com.example.foodrecommend.service.WaiterNotificationService;
import com.example.foodrecommend.service.impl.CustomerDiningServiceImpl;
import com.example.foodrecommend.service.impl.UserServiceImpl;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import okhttp3.OkHttpClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Milestone 1 Verification and Adversarial Test Suite:
 * 1. Customer WeChat login role assignment (ROLE_CUSTOMER).
 * 2. Strict Spring Security HTTP 403 boundary enforcement for CUSTOMER tokens against staff/owner endpoints.
 * 3. Staff password login success and role isolation (ROLE_WAITER / ROLE_OWNER).
 * 4. Dining table binding party size validation (1-10 accepted & persisted; 0, -1, 11+ rejected).
 */
@WebMvcTest(controllers = Milestone1AuthAndTableGuardTest.TestStaffSecurityEndpointsController.class)
@Import({SecurityConfig.class, Milestone1AuthAndTableGuardTest.TestStaffSecurityEndpointsController.class})
public class Milestone1AuthAndTableGuardTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private JwtAuthenticationFilter jwtAuthenticationFilter;

    @MockBean
    private JwtTokenProvider jwtTokenProvider;

    @MockBean
    private PrivacyCryptoService privacyCryptoService;

    // Mock MyBatis mappers for slice testing without database
    @MockBean private UserMapper userMapper;
    @MockBean private DiningSessionMapper diningSessionMapper;
    @MockBean private DiningSessionMemberMapper diningSessionMemberMapper;
    @MockBean private StoreTableMapper storeTableMapper;
    @MockBean private CustomerGlobalProfileMapper customerGlobalProfileMapper;
    @MockBean private DishMapper dishMapper;
    @MockBean private PromptTemplateMapper promptTemplateMapper;
    @MockBean private RecommendationRecordMapper recommendationRecordMapper;
    @MockBean private RecommendationFeedbackMapper recommendationFeedbackMapper;
    @MockBean private FeedbackIndexDlqMapper feedbackIndexDlqMapper;
    @MockBean private StoreMapper storeMapper;
    @MockBean private WaiterNotificationEventMapper waiterNotificationEventMapper;
    @MockBean private AbnormalTableClearLogMapper abnormalTableClearLogMapper;
    @MockBean private DishAnomalyLogMapper dishAnomalyLogMapper;
    @MockBean private DishReviewMapper dishReviewMapper;
    @MockBean private DishReviewTagMapper dishReviewTagMapper;
    @MockBean private DishTagEvolutionMapper dishTagEvolutionMapper;
    @MockBean private DishTagMapper dishTagMapper;

    private UserServiceImpl userService;
    private CustomerDiningServiceImpl customerDiningService;
    private PasswordEncoder passwordEncoder;
    private TransactionTemplate transactionTemplate;

    @BeforeEach
    void setUp() throws Exception {
        // Configure JwtAuthenticationFilter call-through for MockMvc slice testing
        doAnswer(invocation -> {
            FilterChain chain = invocation.getArgument(2);
            chain.doFilter(invocation.getArgument(0), invocation.getArgument(1));
            return null;
        }).when(jwtAuthenticationFilter).doFilter(
                any(ServletRequest.class), any(ServletResponse.class), any(FilterChain.class));

        passwordEncoder = new BCryptPasswordEncoder();

        // Instantiate UserServiceImpl with mocked dependencies
        userService = new UserServiceImpl(
                userMapper,
                passwordEncoder,
                jwtTokenProvider,
                mock(OkHttpClient.class),
                privacyCryptoService
        );
        ReflectionTestUtils.setField(userService, "wxAppId", "test_appid");
        ReflectionTestUtils.setField(userService, "wxSecret", "test_secret");

        // Instantiate CustomerDiningServiceImpl with mocked dependencies
        transactionTemplate = mock(TransactionTemplate.class);
        lenient().when(transactionTemplate.execute(any()))
                .thenAnswer(inv -> ((TransactionCallback<?>) inv.getArgument(0)).doInTransaction(null));

        customerDiningService = new CustomerDiningServiceImpl(
                storeTableMapper,
                diningSessionMapper,
                diningSessionMemberMapper,
                customerGlobalProfileMapper,
                mock(VoiceUnderstandingService.class),
                mock(RecommendService.class),
                mock(WaiterNotificationService.class),
                recommendationRecordMapper,
                recommendationFeedbackMapper,
                mock(DishService.class),
                privacyCryptoService,
                mock(CustomerRateLimitService.class),
                mock(CustomerSessionLockService.class),
                transactionTemplate
        );
    }

    // =========================================================================
    // Test 1: Customer WeChat login assigns and returns CUSTOMER role
    // =========================================================================
    @Test
    @DisplayName("M1-Auth-01: testCustomerWxLoginAssignsCustomerRole creates new customer with role CUSTOMER")
    void testCustomerWxLoginAssignsCustomerRole_NewCustomer() {
        String code = "dev_customer_auto_001";
        String expectedOpenid = "dev_devcustomerauto001";

        when(userMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(null);
        when(userMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(0L);
        when(privacyCryptoService.encryptNullable("微信顾客")).thenReturn("enc:v1:wechat_customer");
        when(jwtTokenProvider.generateToken(any(), any(), eq("CUSTOMER"))).thenReturn("mock-jwt-customer-token");
        when(privacyCryptoService.decryptNullable("enc:v1:wechat_customer")).thenReturn("微信顾客");

        LoginResultDTO result = userService.wxLogin(code);

        assertThat(result).isNotNull();
        assertThat(result.getRole())
                .as("Customer WeChat login must assign and return CUSTOMER role")
                .isEqualTo("CUSTOMER");
        assertThat(result.getToken()).isEqualTo("mock-jwt-customer-token");
        assertThat(result.getRealName()).isEqualTo("微信顾客");

        ArgumentCaptor<User> userCaptor = ArgumentCaptor.forClass(User.class);
        verify(userMapper).insert(userCaptor.capture());
        User insertedUser = userCaptor.getValue();
        assertThat(insertedUser.getRole())
                .as("Inserted database user must have role CUSTOMER")
                .isEqualTo("CUSTOMER");
        assertThat(insertedUser.getOpenid()).isEqualTo(expectedOpenid);
        assertThat(insertedUser.getStatus()).isEqualTo(1);
    }

    @Test
    @DisplayName("M1-Auth-02: testCustomerWxLoginAssignsCustomerRole authenticates existing customer as CUSTOMER")
    void testCustomerWxLoginAssignsCustomerRole_ExistingCustomer() {
        String code = "dev_customer_existing";
        User existingCustomer = new User();
        existingCustomer.setId(88L);
        existingCustomer.setUsername("wx_existing88");
        existingCustomer.setOpenid("dev_customerexisting");
        existingCustomer.setRole("CUSTOMER");
        existingCustomer.setStatus(1);
        existingCustomer.setRealName("enc:v1:cust");
        existingCustomer.setPhone("enc:v1:phone");

        when(userMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(existingCustomer);
        when(jwtTokenProvider.generateToken(88L, "wx_existing88", "CUSTOMER")).thenReturn("token-customer-existing");
        when(privacyCryptoService.decryptNullable("enc:v1:cust")).thenReturn("老顾客");
        when(privacyCryptoService.decryptNullable("enc:v1:phone")).thenReturn("13900008888");

        LoginResultDTO result = userService.wxLogin(code);

        assertThat(result).isNotNull();
        assertThat(result.getRole()).isEqualTo("CUSTOMER");
        assertThat(result.getUserId()).isEqualTo(88L);
        assertThat(result.getRealName()).isEqualTo("老顾客");
    }

    // =========================================================================
    // Test 2: Customer token receives HTTP 403 on staff & owner endpoints
    // =========================================================================
    @Test
    @WithMockUser(username = "customer_user", roles = {"CUSTOMER"})
    @DisplayName("M1-Sec-01: testCustomerTokenBlockedFromStaffEndpoints returns HTTP 403 on /api/waiter/**")
    void testCustomerTokenBlockedFromStaffEndpoints_WaiterPath() throws Exception {
        mockMvc.perform(get("/api/waiter/orders"))
                .andExpect(status().isForbidden()); // HTTP 403
    }

    @Test
    @WithMockUser(username = "customer_user", roles = {"CUSTOMER"})
    @DisplayName("M1-Sec-02: testCustomerTokenBlockedFromStaffEndpoints returns HTTP 403 on /api/owner/**")
    void testCustomerTokenBlockedFromStaffEndpoints_OwnerPath() throws Exception {
        mockMvc.perform(get("/api/owner/dishes"))
                .andExpect(status().isForbidden()); // HTTP 403

        mockMvc.perform(get("/api/owner/tables"))
                .andExpect(status().isForbidden()); // HTTP 403
    }

    @Test
    @WithMockUser(username = "waiter_user", roles = {"WAITER"})
    @DisplayName("M1-Sec-03: Authorized waiter accesses /api/waiter/** successfully")
    void testStaffEndpoints_WaiterAllowedOnWaiterPath() throws Exception {
        mockMvc.perform(get("/api/waiter/orders"))
                .andExpect(status().isOk());
    }

    @Test
    @WithMockUser(username = "owner_user", roles = {"OWNER"})
    @DisplayName("M1-Sec-04: Authorized owner accesses /api/owner/** successfully")
    void testStaffEndpoints_OwnerAllowedOnOwnerPath() throws Exception {
        mockMvc.perform(get("/api/owner/dishes"))
                .andExpect(status().isOk());
    }

    // =========================================================================
    // Test 3: Staff password login success (ROLE_WAITER & ROLE_OWNER)
    // =========================================================================
    @Test
    @DisplayName("M1-Auth-03: testStaffPasswordLoginSuccess grants ROLE_WAITER to waiter staff")
    void testStaffPasswordLoginSuccess_Waiter() {
        String encodedPwd = passwordEncoder.encode("waiter123");
        User waiterUser = new User();
        waiterUser.setId(10L);
        waiterUser.setUsername("waiter_john");
        waiterUser.setPassword(encodedPwd);
        waiterUser.setRole("WAITER");
        waiterUser.setStatus(1);
        waiterUser.setRealName("enc:v1:john");
        waiterUser.setPhone("enc:v1:phone");

        when(userMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(waiterUser);
        when(jwtTokenProvider.generateToken(10L, "waiter_john", "WAITER")).thenReturn("token-waiter-john");
        when(privacyCryptoService.decryptNullable("enc:v1:john")).thenReturn("服务员小张");

        LoginDTO loginDTO = new LoginDTO();
        loginDTO.setUsername("waiter_john");
        loginDTO.setPassword("waiter123");

        LoginResultDTO result = userService.login(loginDTO);

        assertThat(result).isNotNull();
        assertThat(result.getRole()).isEqualTo("WAITER");
        assertThat(result.getUsername()).isEqualTo("waiter_john");
        assertThat(result.getToken()).isEqualTo("token-waiter-john");
    }

    @Test
    @DisplayName("M1-Auth-04: testStaffPasswordLoginSuccess grants ROLE_OWNER to owner admin")
    void testStaffPasswordLoginSuccess_Owner() {
        String encodedPwd = passwordEncoder.encode("adminPass123");
        User ownerUser = new User();
        ownerUser.setId(1L);
        ownerUser.setUsername("owner_boss");
        ownerUser.setPassword(encodedPwd);
        ownerUser.setRole("OWNER");
        ownerUser.setStatus(1);
        ownerUser.setRealName("enc:v1:boss");
        ownerUser.setPhone("enc:v1:boss_phone");

        when(userMapper.selectOne(any(LambdaQueryWrapper.class))).thenReturn(ownerUser);
        when(jwtTokenProvider.generateToken(1L, "owner_boss", "OWNER")).thenReturn("token-owner-boss");
        when(privacyCryptoService.decryptNullable("enc:v1:boss")).thenReturn("店长");

        LoginDTO loginDTO = new LoginDTO();
        loginDTO.setUsername("owner_boss");
        loginDTO.setPassword("adminPass123");

        LoginResultDTO result = userService.login(loginDTO);

        assertThat(result).isNotNull();
        assertThat(result.getRole()).isEqualTo("OWNER");
        assertThat(result.getUsername()).isEqualTo("owner_boss");
        assertThat(result.getToken()).isEqualTo("token-owner-boss");
    }

    // =========================================================================
    // Test 4: Table binding partySize validation (1-10 valid, 0/-1/11+ rejected)
    // =========================================================================
    @ParameterizedTest(name = "Party size {0} is valid and persisted to dining_session")
    @ValueSource(ints = {1, 2, 5, 8, 10})
    @DisplayName("M1-Table-01: testPartySizeValidationInBindTable accepts partySize 1-10")
    void testPartySizeValidationInBindTable_ValidPartySizes(int validPartySize) {
        StoreTable table = new StoreTable();
        table.setId(1L);
        table.setStoreId(1L);
        table.setTableNumber("A01");
        table.setStatus(0);

        when(storeTableMapper.selectById(1L)).thenReturn(table);
        when(diningSessionMapper.selectOne(any())).thenReturn(null);
        when(diningSessionMemberMapper.selectCount(any())).thenReturn(0L);

        CustomerSessionBindRequest request = new CustomerSessionBindRequest();
        request.setStoreId(1L);
        request.setTableId(1L);
        request.setOpenid("openid_party_test");
        request.setPrivacyAccepted(true);
        request.setPartySize(validPartySize);

        CustomerSessionBindResponse response = customerDiningService.bindTable(request);

        assertThat(response).isNotNull();
        assertThat(response.getSessionId()).startsWith("sess_");
        assertThat(response).isInstanceOf(DiningSessionDTO.class);
        assertThat(response.getPartySize()).isEqualTo(validPartySize);
        assertThat(response.getStatus()).isEqualTo("ACTIVE");

        ArgumentCaptor<DiningSession> sessionCaptor = ArgumentCaptor.forClass(DiningSession.class);
        verify(diningSessionMapper, atLeastOnce()).insert(sessionCaptor.capture());
        DiningSession capturedSession = sessionCaptor.getValue();
        assertThat(capturedSession.getPartySize())
                .as("DiningSession entity party_size column must be persisted")
                .isEqualTo(validPartySize);
    }

    @ParameterizedTest(name = "Party size {0} is invalid and rejected with BusinessException")
    @ValueSource(ints = {0, -1, -5, 11, 12, 50})
    @DisplayName("M1-Table-02: testPartySizeValidationInBindTable rejects partySize 0, -1, 11+")
    void testPartySizeValidationInBindTable_RejectsInvalidPartySizes(int invalidPartySize) {
        StoreTable table = new StoreTable();
        table.setId(1L);
        table.setStoreId(1L);
        table.setTableNumber("A01");
        table.setStatus(0);

        when(storeTableMapper.selectById(1L)).thenReturn(table);

        CustomerSessionBindRequest request = new CustomerSessionBindRequest();
        request.setStoreId(1L);
        request.setTableId(1L);
        request.setOpenid("openid_party_test");
        request.setPrivacyAccepted(true);
        request.setPartySize(invalidPartySize);

        assertThatThrownBy(() -> customerDiningService.bindTable(request))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("就餐人数");

        verify(diningSessionMapper, never()).insert(any(DiningSession.class));
    }

    @Test
    @DisplayName("M1-Table-03: testPartySizeValidationInBindTable parses legacy peopleCount and defaults null to 1")
    void testPartySizeValidationInBindTable_LegacyAndDefault() {
        StoreTable table = new StoreTable();
        table.setId(1L);
        table.setStoreId(1L);
        table.setTableNumber("A02");
        table.setStatus(0);

        when(storeTableMapper.selectById(1L)).thenReturn(table);
        when(diningSessionMapper.selectOne(any())).thenReturn(null);
        when(diningSessionMemberMapper.selectCount(any())).thenReturn(0L);

        // Case A: legacy string "4人"
        CustomerSessionBindRequest reqLegacy = new CustomerSessionBindRequest();
        reqLegacy.setStoreId(1L);
        reqLegacy.setTableId(1L);
        reqLegacy.setOpenid("openid_legacy");
        reqLegacy.setPrivacyAccepted(true);
        reqLegacy.setPeopleCount("4人");

        CustomerSessionBindResponse respLegacy = customerDiningService.bindTable(reqLegacy);
        assertThat(respLegacy.getPartySize()).isEqualTo(4);

        // Case B: null partySize and null peopleCount defaults to 1
        CustomerSessionBindRequest reqDefault = new CustomerSessionBindRequest();
        reqDefault.setStoreId(1L);
        reqDefault.setTableId(1L);
        reqDefault.setOpenid("openid_default");
        reqDefault.setPrivacyAccepted(true);

        CustomerSessionBindResponse respDefault = customerDiningService.bindTable(reqDefault);
        assertThat(respDefault.getPartySize()).isEqualTo(1);
    }

    // =========================================================================
    // Dummy Controller mapping protected endpoints for Spring Security testing
    // =========================================================================
    @RestController
    public static class TestStaffSecurityEndpointsController {
        @GetMapping("/api/waiter/orders")
        public String waiterOrders() {
            return "{\"code\":200,\"message\":\"waiter orders ok\"}";
        }

        @GetMapping("/api/owner/dishes")
        public String ownerDishes() {
            return "{\"code\":200,\"message\":\"owner dishes ok\"}";
        }

        @GetMapping("/api/owner/tables")
        public String ownerTables() {
            return "{\"code\":200,\"message\":\"owner tables ok\"}";
        }
    }
}
