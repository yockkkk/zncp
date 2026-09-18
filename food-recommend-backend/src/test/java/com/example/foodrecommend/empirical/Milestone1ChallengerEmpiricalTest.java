package com.example.foodrecommend.empirical;

import com.example.foodrecommend.dto.CustomerOrderSubmitRequest;
import com.example.foodrecommend.dto.CustomerSessionBindRequest;
import com.example.foodrecommend.dto.CustomerSessionBindResponse;
import com.example.foodrecommend.dto.copilot.CustomerCopilotChatRequest;
import com.example.foodrecommend.entity.CustomerGlobalProfile;
import com.example.foodrecommend.entity.DiningSession;
import com.example.foodrecommend.entity.StoreTable;
import com.example.foodrecommend.mapper.CustomerGlobalProfileMapper;
import com.example.foodrecommend.mapper.DiningSessionMapper;
import com.example.foodrecommend.mapper.DiningSessionMemberMapper;
import com.example.foodrecommend.mapper.StoreTableMapper;
import com.example.foodrecommend.security.PrivacyCryptoService;
import com.example.foodrecommend.service.impl.CustomerDiningServiceImpl;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Collections;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Empirical Adversarial Challenger Test Suite for Milestone 1:
 * R3 (WeChat Auth & Frictionless Flow) and R4 (Copilot Chat Session Binding)
 */
@ExtendWith(MockitoExtension.class)
public class Milestone1ChallengerEmpiricalTest {

    @Mock
    private StoreTableMapper storeTableMapper;

    @Mock
    private DiningSessionMapper diningSessionMapper;

    @Mock
    private DiningSessionMemberMapper diningSessionMemberMapper;

    @Mock
    private CustomerGlobalProfileMapper customerGlobalProfileMapper;

    @Mock
    private PrivacyCryptoService privacyCryptoService;

    @Mock
    private TransactionTemplate transactionTemplate;

    @InjectMocks
    private CustomerDiningServiceImpl customerDiningService;

    private Validator validator;

    @BeforeEach
    void setUp() {
        ValidatorFactory factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();

        lenient().when(transactionTemplate.execute(any()))
                .thenAnswer(invocation -> ((TransactionCallback<?>) invocation.getArgument(0)).doInTransaction(null));
    }

    @ParameterizedTest(name = "Party size {0} persists to accumulatedTags and returns in response")
    @ValueSource(strings = {"1", "2", "3-4", "5+"})
    @DisplayName("Empirical Area 2: All party size values are stored and returned in session tags")
    void bindTable_persistsAllPartySizesToSessionTags(String partySize) {
        StoreTable table = new StoreTable();
        table.setId(1L);
        table.setStoreId(1L);
        table.setTableNumber("A01");
        table.setStatus(0);

        when(storeTableMapper.selectById(1L)).thenReturn(table);
        when(diningSessionMapper.selectOne(any())).thenReturn(null);
        when(diningSessionMemberMapper.selectCount(any())).thenReturn(0L);
        when(customerGlobalProfileMapper.selectById("emp_openid")).thenReturn(null);

        CustomerSessionBindRequest request = new CustomerSessionBindRequest();
        request.setStoreId(1L);
        request.setTableId(1L);
        request.setOpenid("emp_openid");
        request.setPrivacyAccepted(true);
        request.setPeopleCount(partySize);

        CustomerSessionBindResponse response = customerDiningService.bindTable(request);

        // 1. Assert response contains matching peopleCount in accumulatedTags
        assertThat(response.getAccumulatedTags()).isNotNull();
        assertThat(response.getAccumulatedTags().getPeopleCount()).isEqualTo(partySize);

        // 2. Assert database entity updated with accumulatedTagsJson containing peopleCount
        ArgumentCaptor<DiningSession> sessionCaptor = ArgumentCaptor.forClass(DiningSession.class);
        verify(diningSessionMapper).insert(sessionCaptor.capture());
        DiningSession inserted = sessionCaptor.getValue();
        assertThat(inserted.getAccumulatedTagsJson()).contains("\"peopleCount\":\"" + partySize + "\"");
    }

    @Test
    @DisplayName("Empirical Area 1: CustomerOrderSubmitRequest requires NO customer profile fields")
    void customerOrderSubmitRequest_succeedsWithoutProfileOrPhone() {
        CustomerOrderSubmitRequest request = new CustomerOrderSubmitRequest();
        request.setSessionId("sess_order_emp_001");
        request.setOpenid("openid_emp_001");

        CustomerOrderSubmitRequest.Item item = new CustomerOrderSubmitRequest.Item();
        item.setDishId(101L);
        item.setQuantity(2);
        request.setItems(List.of(item));

        Set<ConstraintViolation<CustomerOrderSubmitRequest>> violations = validator.validate(request);
        assertThat(violations).isEmpty();
    }

    @ParameterizedTest(name = "CustomerCopilotChatRequest rejects invalid sessionId: \"{0}\"")
    @ValueSource(strings = {"", " ", "   ", "\t", "\n"})
    @DisplayName("Empirical Area 3: Spring @NotBlank strictly rejects empty or blank sessionId")
    void customerCopilotChatRequest_rejectsBlankSessionId(String blankSessionId) {
        CustomerCopilotChatRequest request = CustomerCopilotChatRequest.builder()
                .sessionId(blankSessionId)
                .openid("openid_emp_002")
                .storeId(1L)
                .tableId(1L)
                .message("加2份米饭")
                .build();

        Set<ConstraintViolation<CustomerCopilotChatRequest>> violations = validator.validate(request);
        assertThat(violations).isNotEmpty();
        assertThat(violations).anyMatch(v -> v.getPropertyPath().toString().equals("sessionId")
                && v.getMessage().contains("sessionId 不能为空"));
    }

    @Test
    @DisplayName("Empirical Area 3: CustomerCopilotChatRequest rejects null sessionId")
    void customerCopilotChatRequest_rejectsNullSessionId() {
        CustomerCopilotChatRequest request = CustomerCopilotChatRequest.builder()
                .sessionId(null)
                .openid("openid_emp_002")
                .storeId(1L)
                .tableId(1L)
                .message("加2份米饭")
                .build();

        Set<ConstraintViolation<CustomerCopilotChatRequest>> violations = validator.validate(request);
        assertThat(violations).isNotEmpty();
        assertThat(violations).anyMatch(v -> v.getPropertyPath().toString().equals("sessionId"));
    }

    @Test
    @DisplayName("Empirical Area 3: CustomerCopilotChatRequest accepts valid non-empty sessionId")
    void customerCopilotChatRequest_acceptsValidSessionId() {
        CustomerCopilotChatRequest request = CustomerCopilotChatRequest.builder()
                .sessionId("sess_valid_emp_999")
                .openid("openid_emp_002")
                .storeId(1L)
                .tableId(1L)
                .message("加2份米饭")
                .build();

        Set<ConstraintViolation<CustomerCopilotChatRequest>> violations = validator.validate(request);
        assertThat(violations).isEmpty();
    }
}
