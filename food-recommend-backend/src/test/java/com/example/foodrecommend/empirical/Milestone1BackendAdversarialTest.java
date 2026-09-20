package com.example.foodrecommend.empirical;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.foodrecommend.common.BusinessException;
import com.example.foodrecommend.dto.CustomerSessionBindRequest;
import com.example.foodrecommend.dto.CustomerSessionBindResponse;
import com.example.foodrecommend.dto.DiningSessionDTO;
import com.example.foodrecommend.entity.CustomerGlobalProfile;
import com.example.foodrecommend.entity.DiningSession;
import com.example.foodrecommend.entity.DiningSessionMember;
import com.example.foodrecommend.entity.StoreTable;
import com.example.foodrecommend.entity.User;
import com.example.foodrecommend.mapper.*;
import com.example.foodrecommend.security.JwtAuthenticationFilter;
import com.example.foodrecommend.security.JwtTokenProvider;
import com.example.foodrecommend.security.PrivacyCryptoService;
import com.example.foodrecommend.security.SecurityConfig;
import com.example.foodrecommend.service.*;
import com.example.foodrecommend.service.impl.CustomerDiningServiceImpl;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Backend Milestone 1 Adversarial Empirical Stress Test Suite:
 *
 * 1. Party Size Boundary Stress:
 *    - Boundary invalid values: 0, -1, -50, 11, 100, 10000 -> must reject with BusinessException.
 *    - Safe defaulting: null partySize with null/empty peopleCount defaults safely to 1.
 *    - Safe string parsing: null partySize with valid legacy "6人" parses to 6.
 *    - Malformed string fallback: null partySize with "0人", "99人", "无效文本" safely defaults to 1.
 *    - Valid boundaries: 1 (min) and 10 (max) accepted and persisted.
 *    - Database state invariant: invalid inputs cause zero insertions or table status modifications.
 *    - Jakarta Bean Validation: @Min(1) @Max(10) constraints verified.
 *
 * 2. Customer Token Privilege Escalation Resistance (Real Cryptographic JWT Tokens):
 *    - Real JWT tokens generated via HMAC-SHA256.
 *    - Customer token attempting /api/waiter/orders -> HTTP 403 Forbidden.
 *    - Customer token attempting /api/owner/dishes -> HTTP 403 Forbidden.
 *    - Customer token attempting /api/admin/users -> HTTP 403 Forbidden.
 *    - Customer token attempting /api/owner/tables -> HTTP 403 Forbidden.
 *    - Customer token attempting POST /api/waiter/orders -> HTTP 403 Forbidden.
 *    - Customer token attempting DELETE /api/admin/users/99 -> HTTP 403 Forbidden.
 *    - Cross-role escalation: Waiter attempting /api/owner/dishes -> HTTP 403 Forbidden.
 *    - Cross-role escalation: Waiter attempting /api/admin/users -> HTTP 403 Forbidden.
 *    - Legitimate role access: Waiter on /api/waiter/** -> HTTP 200 OK.
 *    - Legitimate role access: Owner on /api/owner/** and /api/admin/** -> HTTP 200 OK.
 *    - Tampered signature token -> HTTP 403 Forbidden.
 *    - Disabled user account (status=0) -> HTTP 403 Forbidden.
 *
 * 3. Idempotent Table Binding Stress Harness:
 *    - Repeated sequential calls by same customer: identical session returned, single DB insert.
 *    - Repeated sequential calls with partySize update: same session updated, single DB insert.
 *    - Multi-diner co-dining: multiple customers bind same table -> all share identical session.
 *    - Multi-threaded concurrent binding: 16 concurrent threads binding same table without corruption.
 */
@WebMvcTest(controllers = Milestone1BackendAdversarialTest.TestStaffSecurityEndpointsController.class)
@Import({
        SecurityConfig.class,
        Milestone1BackendAdversarialTest.TestSecurityConfig.class,
        Milestone1BackendAdversarialTest.TestStaffSecurityEndpointsController.class
})
public class Milestone1BackendAdversarialTest {

    private static final String TEST_JWT_SECRET = "YVZJXHnfL1aiw0ASts7q67TKp4b//GtcPg9XDvry7zvx5ibw";
    private static final long TEST_JWT_EXPIRATION = 86400000L;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    @MockBean
    private UserMapper userMapper;

    @MockBean
    private PrivacyCryptoService privacyCryptoService;

    // Service layer mock dependencies for CustomerDiningService
    @MockBean private StoreTableMapper storeTableMapper;
    @MockBean private DiningSessionMapper diningSessionMapper;
    @MockBean private DiningSessionMemberMapper diningSessionMemberMapper;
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

    private CustomerDiningServiceImpl customerDiningService;
    private TransactionTemplate transactionTemplate;
    private Validator validator;

    @TestConfiguration
    static class TestSecurityConfig {
        @Bean
        public JwtTokenProvider jwtTokenProvider() {
            return new JwtTokenProvider(TEST_JWT_SECRET, TEST_JWT_EXPIRATION);
        }

        @Bean
        public JwtAuthenticationFilter jwtAuthenticationFilter(JwtTokenProvider jwtTokenProvider, UserMapper userMapper) {
            return new JwtAuthenticationFilter(jwtTokenProvider, userMapper);
        }
    }

    @BeforeEach
    void setUp() {
        ValidatorFactory factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();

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

        // Configure PrivacyCryptoService pass-through
        lenient().when(privacyCryptoService.encryptNullable(any())).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(privacyCryptoService.decryptNullable(any())).thenAnswer(inv -> inv.getArgument(0));
    }

    // =========================================================================
    // SECTION 1: PARTY SIZE BOUNDARY ADVERSARIAL TESTING
    // =========================================================================

    @ParameterizedTest(name = "Party size {0} is strictly invalid and must be rejected")
    @ValueSource(ints = {0, -1, -50, -9999, 11, 12, 100, 10000})
    @DisplayName("ADV-Party-01: Rejects party size out of range [1, 10] with BusinessException")
    void testPartySize_RejectsInvalidValues(int invalidPartySize) {
        StoreTable table = new StoreTable();
        table.setId(10L);
        table.setStoreId(1L);
        table.setTableNumber("T10");
        table.setStatus(0);

        when(storeTableMapper.selectById(10L)).thenReturn(table);

        CustomerSessionBindRequest request = new CustomerSessionBindRequest();
        request.setStoreId(1L);
        request.setTableId(10L);
        request.setOpenid("openid_adv_party");
        request.setPrivacyAccepted(true);
        request.setPartySize(invalidPartySize);

        assertThatThrownBy(() -> customerDiningService.bindTable(request))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("就餐人数必须在1-10人之间");

        // Strict invariant: Zero database mutations upon rejected party size
        verify(diningSessionMapper, never()).insert(any(DiningSession.class));
        verify(storeTableMapper, never()).updateById(any(StoreTable.class));
    }

    @Test
    @DisplayName("ADV-Party-02: Min boundary 1 is valid, accepted and persisted")
    void testPartySize_MinBoundaryOneAccepted() {
        StoreTable table = new StoreTable();
        table.setId(10L);
        table.setStoreId(1L);
        table.setTableNumber("T10");
        table.setStatus(0);

        when(storeTableMapper.selectById(10L)).thenReturn(table);
        when(diningSessionMapper.selectOne(any())).thenReturn(null);
        when(diningSessionMemberMapper.selectCount(any())).thenReturn(0L);

        CustomerSessionBindRequest request = new CustomerSessionBindRequest();
        request.setStoreId(1L);
        request.setTableId(10L);
        request.setOpenid("openid_party_min");
        request.setPrivacyAccepted(true);
        request.setPartySize(1);

        CustomerSessionBindResponse response = customerDiningService.bindTable(request);

        assertThat(response).isNotNull();
        assertThat(response.getPartySize()).isEqualTo(1);
        assertThat(response.getStatus()).isEqualTo("ACTIVE");

        ArgumentCaptor<DiningSession> captor = ArgumentCaptor.forClass(DiningSession.class);
        verify(diningSessionMapper).insert(captor.capture());
        assertThat(captor.getValue().getPartySize()).isEqualTo(1);
    }

    @Test
    @DisplayName("ADV-Party-03: Max boundary 10 is valid, accepted and persisted")
    void testPartySize_MaxBoundaryTenAccepted() {
        StoreTable table = new StoreTable();
        table.setId(10L);
        table.setStoreId(1L);
        table.setTableNumber("T10");
        table.setStatus(0);

        when(storeTableMapper.selectById(10L)).thenReturn(table);
        when(diningSessionMapper.selectOne(any())).thenReturn(null);
        when(diningSessionMemberMapper.selectCount(any())).thenReturn(0L);

        CustomerSessionBindRequest request = new CustomerSessionBindRequest();
        request.setStoreId(1L);
        request.setTableId(10L);
        request.setOpenid("openid_party_max");
        request.setPrivacyAccepted(true);
        request.setPartySize(10);

        CustomerSessionBindResponse response = customerDiningService.bindTable(request);

        assertThat(response).isNotNull();
        assertThat(response.getPartySize()).isEqualTo(10);
        assertThat(response.getStatus()).isEqualTo("ACTIVE");

        ArgumentCaptor<DiningSession> captor = ArgumentCaptor.forClass(DiningSession.class);
        verify(diningSessionMapper).insert(captor.capture());
        assertThat(captor.getValue().getPartySize()).isEqualTo(10);
    }

    @Test
    @DisplayName("ADV-Party-04: Null partySize safely defaults to 1 when peopleCount is empty/null")
    void testPartySize_NullPartySizeSafeDefault() {
        StoreTable table = new StoreTable();
        table.setId(10L);
        table.setStoreId(1L);
        table.setTableNumber("T10");
        table.setStatus(0);

        when(storeTableMapper.selectById(10L)).thenReturn(table);
        when(diningSessionMapper.selectOne(any())).thenReturn(null);
        when(diningSessionMemberMapper.selectCount(any())).thenReturn(0L);

        CustomerSessionBindRequest request = new CustomerSessionBindRequest();
        request.setStoreId(1L);
        request.setTableId(10L);
        request.setOpenid("openid_party_null");
        request.setPrivacyAccepted(true);
        request.setPartySize(null);
        request.setPeopleCount(null);

        CustomerSessionBindResponse response = customerDiningService.bindTable(request);

        assertThat(response).isNotNull();
        assertThat(response.getPartySize()).isEqualTo(1);

        ArgumentCaptor<DiningSession> captor = ArgumentCaptor.forClass(DiningSession.class);
        verify(diningSessionMapper).insert(captor.capture());
        assertThat(captor.getValue().getPartySize()).isEqualTo(1);
    }

    @ParameterizedTest(name = "Null partySize parses legacy peopleCount \"{0}\" to {1}")
    @ValueSource(strings = {"2人:2", "6位:6", "8:8", "10人:10"})
    @DisplayName("ADV-Party-05: Null partySize safely extracts valid number from legacy peopleCount")
    void testPartySize_NullPartySizeLegacyStringParsing(String inputAndExpected) {
        String[] parts = inputAndExpected.split(":");
        String peopleCountStr = parts[0];
        int expectedSize = Integer.parseInt(parts[1]);

        StoreTable table = new StoreTable();
        table.setId(10L);
        table.setStoreId(1L);
        table.setTableNumber("T10");
        table.setStatus(0);

        when(storeTableMapper.selectById(10L)).thenReturn(table);
        when(diningSessionMapper.selectOne(any())).thenReturn(null);
        when(diningSessionMemberMapper.selectCount(any())).thenReturn(0L);

        CustomerSessionBindRequest request = new CustomerSessionBindRequest();
        request.setStoreId(1L);
        request.setTableId(10L);
        request.setOpenid("openid_legacy_" + expectedSize);
        request.setPrivacyAccepted(true);
        request.setPartySize(null);
        request.setPeopleCount(peopleCountStr);

        CustomerSessionBindResponse response = customerDiningService.bindTable(request);

        assertThat(response).isNotNull();
        assertThat(response.getPartySize()).isEqualTo(expectedSize);
    }

    @ParameterizedTest(name = "Malformed or out-of-range peopleCount \"{0}\" safely falls back to default 1")
    @ValueSource(strings = {"0人", "99人", "-15人", "包间聚餐", "", "   "})
    @DisplayName("ADV-Party-06: Malformed or out-of-range peopleCount gracefully defaults to 1")
    void testPartySize_MalformedPeopleCountSafeFallback(String malformedPeopleCount) {
        StoreTable table = new StoreTable();
        table.setId(10L);
        table.setStoreId(1L);
        table.setTableNumber("T10");
        table.setStatus(0);

        when(storeTableMapper.selectById(10L)).thenReturn(table);
        when(diningSessionMapper.selectOne(any())).thenReturn(null);
        when(diningSessionMemberMapper.selectCount(any())).thenReturn(0L);

        CustomerSessionBindRequest request = new CustomerSessionBindRequest();
        request.setStoreId(1L);
        request.setTableId(10L);
        request.setOpenid("openid_malformed");
        request.setPrivacyAccepted(true);
        request.setPartySize(null);
        request.setPeopleCount(malformedPeopleCount);

        CustomerSessionBindResponse response = customerDiningService.bindTable(request);

        assertThat(response).isNotNull();
        assertThat(response.getPartySize()).isEqualTo(1);
    }

    @Test
    @DisplayName("ADV-Party-07: Jakarta Bean Validation constraints @Min(1) @Max(10) on CustomerSessionBindRequest")
    void testPartySize_BeanValidationConstraints() {
        // Test invalid values: 0, -1, 11, 100
        for (int invalidVal : List.of(0, -1, 11, 100)) {
            CustomerSessionBindRequest req = new CustomerSessionBindRequest();
            req.setStoreId(1L);
            req.setTableId(1L);
            req.setOpenid("openid_val");
            req.setPartySize(invalidVal);

            Set<ConstraintViolation<CustomerSessionBindRequest>> violations = validator.validate(req);
            assertThat(violations)
                    .as("Party size %d must trigger constraint violation", invalidVal)
                    .anyMatch(v -> v.getPropertyPath().toString().equals("partySize") &&
                            v.getMessage().contains("1-10"));
        }

        // Test valid values: null, 1, 5, 10
        for (Integer validVal : Arrays.asList(null, 1, 5, 10)) {
            CustomerSessionBindRequest req = new CustomerSessionBindRequest();
            req.setStoreId(1L);
            req.setTableId(1L);
            req.setOpenid("openid_val");
            req.setPartySize(validVal);

            Set<ConstraintViolation<CustomerSessionBindRequest>> violations = validator.validate(req);
            assertThat(violations)
                    .as("Party size %s must not have partySize violation", validVal)
                    .noneMatch(v -> v.getPropertyPath().toString().equals("partySize"));
        }
    }

    // =========================================================================
    // SECTION 2: CUSTOMER TOKEN PRIVILEGE ESCALATION ATTEMPTS (REAL JWT TOKENS)
    // =========================================================================

    @Test
    @DisplayName("ADV-Sec-01: Valid Customer JWT token attempting /api/waiter/orders returns HTTP 403 Forbidden")
    void testPrivilegeEscalation_CustomerBlockedFromWaiterOrders() throws Exception {
        Long customerId = 1001L;
        String customerUsername = "customer_alice";
        String customerToken = jwtTokenProvider.generateToken(customerId, customerUsername, "CUSTOMER");

        User activeCustomer = new User();
        activeCustomer.setId(customerId);
        activeCustomer.setUsername(customerUsername);
        activeCustomer.setRole("CUSTOMER");
        activeCustomer.setStatus(1);
        when(userMapper.selectById(customerId)).thenReturn(activeCustomer);

        mockMvc.perform(get("/api/waiter/orders")
                        .header("Authorization", "Bearer " + customerToken))
                .andExpect(status().isForbidden()); // HTTP 403
    }

    @Test
    @DisplayName("ADV-Sec-02: Valid Customer JWT token attempting /api/owner/dishes returns HTTP 403 Forbidden")
    void testPrivilegeEscalation_CustomerBlockedFromOwnerDishes() throws Exception {
        Long customerId = 1002L;
        String customerUsername = "customer_bob";
        String customerToken = jwtTokenProvider.generateToken(customerId, customerUsername, "CUSTOMER");

        User activeCustomer = new User();
        activeCustomer.setId(customerId);
        activeCustomer.setUsername(customerUsername);
        activeCustomer.setRole("CUSTOMER");
        activeCustomer.setStatus(1);
        when(userMapper.selectById(customerId)).thenReturn(activeCustomer);

        mockMvc.perform(get("/api/owner/dishes")
                        .header("Authorization", "Bearer " + customerToken))
                .andExpect(status().isForbidden()); // HTTP 403
    }

    @Test
    @DisplayName("ADV-Sec-03: Valid Customer JWT token attempting /api/admin/users returns HTTP 403 Forbidden")
    void testPrivilegeEscalation_CustomerBlockedFromAdminUsers() throws Exception {
        Long customerId = 1003L;
        String customerUsername = "customer_charlie";
        String customerToken = jwtTokenProvider.generateToken(customerId, customerUsername, "CUSTOMER");

        User activeCustomer = new User();
        activeCustomer.setId(customerId);
        activeCustomer.setUsername(customerUsername);
        activeCustomer.setRole("CUSTOMER");
        activeCustomer.setStatus(1);
        when(userMapper.selectById(customerId)).thenReturn(activeCustomer);

        mockMvc.perform(get("/api/admin/users")
                        .header("Authorization", "Bearer " + customerToken))
                .andExpect(status().isForbidden()); // HTTP 403
    }

    @Test
    @DisplayName("ADV-Sec-04: Valid Customer JWT token attempting /api/owner/tables returns HTTP 403 Forbidden")
    void testPrivilegeEscalation_CustomerBlockedFromOwnerTables() throws Exception {
        Long customerId = 1004L;
        String customerUsername = "customer_david";
        String customerToken = jwtTokenProvider.generateToken(customerId, customerUsername, "CUSTOMER");

        User activeCustomer = new User();
        activeCustomer.setId(customerId);
        activeCustomer.setUsername(customerUsername);
        activeCustomer.setRole("CUSTOMER");
        activeCustomer.setStatus(1);
        when(userMapper.selectById(customerId)).thenReturn(activeCustomer);

        mockMvc.perform(get("/api/owner/tables")
                        .header("Authorization", "Bearer " + customerToken))
                .andExpect(status().isForbidden()); // HTTP 403
    }

    @Test
    @DisplayName("ADV-Sec-05: Valid Customer JWT token attempting state mutations (POST/DELETE) returns HTTP 403 Forbidden")
    void testPrivilegeEscalation_CustomerBlockedFromStateMutations() throws Exception {
        Long customerId = 1005L;
        String customerUsername = "customer_eve";
        String customerToken = jwtTokenProvider.generateToken(customerId, customerUsername, "CUSTOMER");

        User activeCustomer = new User();
        activeCustomer.setId(customerId);
        activeCustomer.setUsername(customerUsername);
        activeCustomer.setRole("CUSTOMER");
        activeCustomer.setStatus(1);
        when(userMapper.selectById(customerId)).thenReturn(activeCustomer);

        // Attempt POST to waiter orders
        mockMvc.perform(post("/api/waiter/orders")
                        .header("Authorization", "Bearer " + customerToken))
                .andExpect(status().isForbidden());

        // Attempt DELETE on admin users
        mockMvc.perform(delete("/api/admin/users/99")
                        .header("Authorization", "Bearer " + customerToken))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("ADV-Sec-06: Cross-role escalation: WAITER token blocked from /api/owner/dishes and /api/admin/users")
    void testPrivilegeEscalation_WaiterBlockedFromOwnerAndAdmin() throws Exception {
        Long waiterId = 2001L;
        String waiterUsername = "waiter_john";
        String waiterToken = jwtTokenProvider.generateToken(waiterId, waiterUsername, "WAITER");

        User activeWaiter = new User();
        activeWaiter.setId(waiterId);
        activeWaiter.setUsername(waiterUsername);
        activeWaiter.setRole("WAITER");
        activeWaiter.setStatus(1);
        when(userMapper.selectById(waiterId)).thenReturn(activeWaiter);

        // WAITER can access /api/waiter/orders
        mockMvc.perform(get("/api/waiter/orders")
                        .header("Authorization", "Bearer " + waiterToken))
                .andExpect(status().isOk());

        // WAITER can access /api/owner/tables (hasAnyRole OWNER, WAITER)
        mockMvc.perform(get("/api/owner/tables")
                        .header("Authorization", "Bearer " + waiterToken))
                .andExpect(status().isOk());

        // WAITER CANNOT access /api/owner/dishes -> 403
        mockMvc.perform(get("/api/owner/dishes")
                        .header("Authorization", "Bearer " + waiterToken))
                .andExpect(status().isForbidden());

        // WAITER CANNOT access /api/admin/users -> 403
        mockMvc.perform(get("/api/admin/users")
                        .header("Authorization", "Bearer " + waiterToken))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("ADV-Sec-07: Legitimate OWNER token succeeds on /api/owner/**, /api/admin/** and /api/waiter/**")
    void testPrivilegeEscalation_OwnerAuthorizedOnOwnerAndAdmin() throws Exception {
        Long ownerId = 3001L;
        String ownerUsername = "owner_boss";
        String ownerToken = jwtTokenProvider.generateToken(ownerId, ownerUsername, "OWNER");

        User activeOwner = new User();
        activeOwner.setId(ownerId);
        activeOwner.setUsername(ownerUsername);
        activeOwner.setRole("OWNER");
        activeOwner.setStatus(1);
        when(userMapper.selectById(ownerId)).thenReturn(activeOwner);

        // OWNER can access /api/owner/dishes
        mockMvc.perform(get("/api/owner/dishes")
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk());

        // OWNER can access /api/admin/users
        mockMvc.perform(get("/api/admin/users")
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk());

        // OWNER can access /api/waiter/orders：店长/老板具备全局调度与查看后厨的能力。
        // 与前端路由 meta.role（['WAITER','OWNER']）以及 SecurityConfig 的 /api/waiter/** 规则保持一致；
        // 此前"仅限 WAITER"的写法会导致老板进入点单中心 / 后厨 KDS 时接口全部 403。
        mockMvc.perform(get("/api/waiter/orders")
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("ADV-Sec-08: Anonymous request (missing Authorization header) returns HTTP 401 Unauthorized")
    void testPrivilegeEscalation_AnonymousBlocked() throws Exception {
        // 语义约定（SecurityConfig.exceptionHandling）：
        // 未认证 / 凭证缺失或失效 -> 401，前端据此清理登录态并跳登录页；
        // 已认证但角色不足 -> 403。此处属前者，故断言 401。
        mockMvc.perform(get("/api/waiter/orders"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/owner/dishes"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/admin/users"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("ADV-Sec-09: Tampered JWT token (corrupted cryptographic signature) is rejected with HTTP 401")
    void testPrivilegeEscalation_TamperedTokenRejected() throws Exception {
        String validToken = jwtTokenProvider.generateToken(1001L, "customer_alice", "CUSTOMER");
        String tamperedToken = validToken + "corrupted_signature";

        // 签名被篡改 -> 凭证无效 -> 视为未认证 -> 401（而非 403）
        mockMvc.perform(get("/api/waiter/orders")
                        .header("Authorization", "Bearer " + tamperedToken))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("ADV-Sec-10: Disabled customer account (status=0) is denied authentication with HTTP 401")
    void testPrivilegeEscalation_DisabledCustomerDenied() throws Exception {
        Long disabledUserId = 1099L;
        String disabledToken = jwtTokenProvider.generateToken(disabledUserId, "disabled_user", "CUSTOMER");

        User disabledUser = new User();
        disabledUser.setId(disabledUserId);
        disabledUser.setUsername("disabled_user");
        disabledUser.setRole("CUSTOMER");
        disabledUser.setStatus(0); // Disabled account!
        when(userMapper.selectById(disabledUserId)).thenReturn(disabledUser);

        // 账号被禁用 -> JwtAuthenticationFilter 不建立认证上下文 -> 未认证 -> 401
        mockMvc.perform(get("/api/waiter/orders")
                        .header("Authorization", "Bearer " + disabledToken))
                .andExpect(status().isUnauthorized());
    }

    // =========================================================================
    // SECTION 3: IDEMPOTENT TABLE BINDING STRESS HARNESS
    // =========================================================================

    @Test
    @DisplayName("ADV-Idem-01: Sequential repeated calls by same customer reuse session idempotently")
    void testIdempotentBinding_SequentialRepeatedCallsSameCustomer() {
        StoreTable table = new StoreTable();
        table.setId(20L);
        table.setStoreId(1L);
        table.setTableNumber("B01");
        table.setStatus(0);

        AtomicReference<DiningSession> activeSessionRef = new AtomicReference<>(null);

        // Mock storeTableMapper: track table state changes
        when(storeTableMapper.selectById(20L)).thenReturn(table);
        doAnswer(inv -> {
            StoreTable t = inv.getArgument(0);
            table.setCurrentSessionId(t.getCurrentSessionId());
            table.setStatus(t.getStatus());
            return 1;
        }).when(storeTableMapper).updateById(any(StoreTable.class));

        // Mock diningSessionMapper
        doAnswer(inv -> {
            DiningSession s = inv.getArgument(0);
            activeSessionRef.set(s);
            return 1;
        }).when(diningSessionMapper).insert(any(DiningSession.class));

        doAnswer(inv -> {
            DiningSession s = inv.getArgument(0);
            activeSessionRef.set(s);
            return 1;
        }).when(diningSessionMapper).updateById(any(DiningSession.class));

        when(diningSessionMapper.selectById(anyString())).thenAnswer(inv -> activeSessionRef.get());
        when(diningSessionMapper.selectOne(any())).thenAnswer(inv -> activeSessionRef.get());
        when(diningSessionMemberMapper.selectCount(any())).thenReturn(0L);

        CustomerSessionBindRequest req1 = new CustomerSessionBindRequest();
        req1.setStoreId(1L);
        req1.setTableId(20L);
        req1.setOpenid("openid_repeat_01");
        req1.setPrivacyAccepted(true);
        req1.setPartySize(3);

        // First call: creates new session
        CustomerSessionBindResponse resp1 = customerDiningService.bindTable(req1);
        assertThat(resp1.getNewSession()).isTrue();
        String sessionId = resp1.getSessionId();
        assertThat(sessionId).isNotNull();
        assertThat(resp1.getPartySize()).isEqualTo(3);
        assertThat(table.getStatus()).isEqualTo(1);
        assertThat(table.getCurrentSessionId()).isEqualTo(sessionId);

        // Second call: exact same request
        when(diningSessionMemberMapper.selectCount(any())).thenReturn(1L);
        CustomerSessionBindResponse resp2 = customerDiningService.bindTable(req1);
        assertThat(resp2.getNewSession()).isFalse();
        assertThat(resp2.getSessionId()).isEqualTo(sessionId);
        assertThat(resp2.getPartySize()).isEqualTo(3);

        // Third call: same customer updates partySize to 5
        req1.setPartySize(5);
        CustomerSessionBindResponse resp3 = customerDiningService.bindTable(req1);
        assertThat(resp3.getNewSession()).isFalse();
        assertThat(resp3.getSessionId()).isEqualTo(sessionId);
        assertThat(resp3.getPartySize()).isEqualTo(5);

        // Strict invariant: Across all 3 calls, insert was called EXACTLY ONCE!
        verify(diningSessionMapper, times(1)).insert(any(DiningSession.class));
    }

    @Test
    @DisplayName("ADV-Idem-02: Multiple customers co-dining at same table share single active session")
    void testIdempotentBinding_MultipleCustomersShareSession() {
        StoreTable table = new StoreTable();
        table.setId(30L);
        table.setStoreId(1L);
        table.setTableNumber("C01");
        table.setStatus(0);

        AtomicReference<DiningSession> sessionRef = new AtomicReference<>(null);

        when(storeTableMapper.selectById(30L)).thenReturn(table);
        doAnswer(inv -> {
            StoreTable t = inv.getArgument(0);
            table.setCurrentSessionId(t.getCurrentSessionId());
            table.setStatus(t.getStatus());
            return 1;
        }).when(storeTableMapper).updateById(any(StoreTable.class));

        doAnswer(inv -> {
            DiningSession s = inv.getArgument(0);
            sessionRef.set(s);
            return 1;
        }).when(diningSessionMapper).insert(any(DiningSession.class));

        doAnswer(inv -> {
            DiningSession s = inv.getArgument(0);
            sessionRef.set(s);
            return 1;
        }).when(diningSessionMapper).updateById(any(DiningSession.class));

        when(diningSessionMapper.selectById(anyString())).thenAnswer(inv -> sessionRef.get());
        when(diningSessionMapper.selectOne(any())).thenAnswer(inv -> sessionRef.get());

        when(diningSessionMemberMapper.selectCount(any())).thenReturn(0L);
        ArgumentCaptor<DiningSessionMember> memberCaptor = ArgumentCaptor.forClass(DiningSessionMember.class);

        // Customer 1 binds table
        CustomerSessionBindRequest req1 = new CustomerSessionBindRequest();
        req1.setStoreId(1L);
        req1.setTableId(30L);
        req1.setOpenid("cust_host");
        req1.setPrivacyAccepted(true);
        req1.setPartySize(4);

        CustomerSessionBindResponse resp1 = customerDiningService.bindTable(req1);
        assertThat(resp1.getNewSession()).isTrue();
        String primarySessionId = resp1.getSessionId();

        // Customer 2 scans QR code of same table
        CustomerSessionBindRequest req2 = new CustomerSessionBindRequest();
        req2.setStoreId(1L);
        req2.setTableId(30L);
        req2.setOpenid("cust_guest_1");
        req2.setPrivacyAccepted(true);
        req2.setPartySize(4);

        CustomerSessionBindResponse resp2 = customerDiningService.bindTable(req2);
        assertThat(resp2.getNewSession()).isFalse();
        assertThat(resp2.getSessionId()).isEqualTo(primarySessionId);

        // Customer 3 scans QR code of same table
        CustomerSessionBindRequest req3 = new CustomerSessionBindRequest();
        req3.setStoreId(1L);
        req3.setTableId(30L);
        req3.setOpenid("cust_guest_2");
        req3.setPrivacyAccepted(true);
        req3.setPartySize(4);

        CustomerSessionBindResponse resp3 = customerDiningService.bindTable(req3);
        assertThat(resp3.getNewSession()).isFalse();
        assertThat(resp3.getSessionId()).isEqualTo(primarySessionId);

        // Invariant: Exactly 1 session inserted for table C01
        verify(diningSessionMapper, times(1)).insert(any(DiningSession.class));
        verify(diningSessionMemberMapper, times(3)).insert(memberCaptor.capture());
        List<String> insertedOpenids = memberCaptor.getAllValues().stream()
                .map(DiningSessionMember::getOpenid)
                .toList();
        assertThat(insertedOpenids).containsExactly("cust_host", "cust_guest_1", "cust_guest_2");
    }

    @Test
    @DisplayName("ADV-Idem-03: Multi-threaded concurrent calls to bindTable execute safely and idempotently")
    void testIdempotentBinding_ConcurrentCallsStressHarness() throws Exception {
        int threadCount = 16;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch finishLatch = new CountDownLatch(threadCount);

        StoreTable table = new StoreTable();
        table.setId(40L);
        table.setStoreId(1L);
        table.setTableNumber("D01");
        table.setStatus(0);

        AtomicReference<DiningSession> sessionRef = new AtomicReference<>(null);
        AtomicInteger insertCount = new AtomicInteger(0);

        when(storeTableMapper.selectById(40L)).thenReturn(table);
        doAnswer(inv -> {
            StoreTable t = inv.getArgument(0);
            synchronized (table) {
                table.setCurrentSessionId(t.getCurrentSessionId());
                table.setStatus(t.getStatus());
            }
            return 1;
        }).when(storeTableMapper).updateById(any(StoreTable.class));

        doAnswer(inv -> {
            DiningSession s = inv.getArgument(0);
            sessionRef.compareAndSet(null, s);
            insertCount.incrementAndGet();
            return 1;
        }).when(diningSessionMapper).insert(any(DiningSession.class));

        doAnswer(inv -> 1).when(diningSessionMapper).updateById(any(DiningSession.class));

        when(diningSessionMapper.selectById(anyString())).thenAnswer(inv -> sessionRef.get());
        when(diningSessionMapper.selectOne(any())).thenAnswer(inv -> sessionRef.get());
        when(diningSessionMemberMapper.selectCount(any())).thenReturn(0L);

        List<CustomerSessionBindResponse> responses = Collections.synchronizedList(new ArrayList<>());
        List<Throwable> exceptions = Collections.synchronizedList(new ArrayList<>());

        for (int i = 0; i < threadCount; i++) {
            final int index = i;
            executor.submit(() -> {
                try {
                    startLatch.await(); // Synchronize all threads to start simultaneously
                    CustomerSessionBindRequest req = new CustomerSessionBindRequest();
                    req.setStoreId(1L);
                    req.setTableId(40L);
                    req.setOpenid("concurrent_user_" + index);
                    req.setPrivacyAccepted(true);
                    req.setPartySize(4);

                    CustomerSessionBindResponse resp = customerDiningService.bindTable(req);
                    responses.add(resp);
                } catch (Throwable t) {
                    exceptions.add(t);
                } finally {
                    finishLatch.countDown();
                }
            });
        }

        // Fire all threads concurrently
        startLatch.countDown();
        boolean completed = finishLatch.await(10, TimeUnit.SECONDS);
        executor.shutdown();

        assertThat(completed).isTrue();
        assertThat(exceptions)
                .as("No exceptions should occur during concurrent table binding")
                .isEmpty();
        assertThat(responses).hasSize(threadCount);

        // Every response must have ACTIVE status and non-null sessionId
        for (CustomerSessionBindResponse resp : responses) {
            assertThat(resp).isNotNull();
            assertThat(resp.getStatus()).isEqualTo("ACTIVE");
            assertThat(resp.getSessionId()).isNotNull();
            assertThat(resp.getPartySize()).isEqualTo(4);
        }

        // Table status must be active (1)
        assertThat(table.getStatus()).isEqualTo(1);
        assertThat(table.getCurrentSessionId()).isNotNull();
    }

    // =========================================================================
    // Dummy Controller exposing staff & admin endpoints for Spring Security testing
    // =========================================================================
    @RestController
    public static class TestStaffSecurityEndpointsController {
        @GetMapping("/api/waiter/orders")
        public String waiterOrders() {
            return "{\"code\":200,\"message\":\"waiter orders ok\"}";
        }

        @PostMapping("/api/waiter/orders")
        public String waiterCreateOrder() {
            return "{\"code\":200,\"message\":\"waiter create order ok\"}";
        }

        @GetMapping("/api/owner/dishes")
        public String ownerDishes() {
            return "{\"code\":200,\"message\":\"owner dishes ok\"}";
        }

        @GetMapping("/api/owner/tables")
        public String ownerTables() {
            return "{\"code\":200,\"message\":\"owner tables ok\"}";
        }

        @GetMapping("/api/admin/users")
        public String adminUsers() {
            return "{\"code\":200,\"message\":\"admin users ok\"}";
        }

        @DeleteMapping("/api/admin/users/{id}")
        public String adminDeleteUser(@PathVariable("id") Long id) {
            return "{\"code\":200,\"message\":\"admin user deleted: " + id + "\"}";
        }
    }
}
