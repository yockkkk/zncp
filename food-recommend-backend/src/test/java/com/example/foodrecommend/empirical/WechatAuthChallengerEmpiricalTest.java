package com.example.foodrecommend.empirical;

import com.example.foodrecommend.common.BusinessException;
import com.example.foodrecommend.dto.CustomerWxLoginRequest;
import com.example.foodrecommend.dto.CustomerWxLoginResponse;
import com.example.foodrecommend.security.JwtTokenProvider;
import com.example.foodrecommend.service.impl.CustomerAuthServiceImpl;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import okhttp3.Call;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Empirical Adversarial Challenger Test Suite for WeChat Authentication & Dev Fallback:
 *
 * 1. Dev & Mock Code Matrix: dev_*, mock_* prefixes, sanitization, length truncations.
 * 2. Input Boundary Validation: null, empty, whitespace codes throw BusinessException.
 * 3. Configuration Permutations & Fallback Matrix: blank/null/YOUR_ secrets fallback cleanly.
 * 4. Real WeChat HTTP API Oracles: 200 OK with openid/unionid, errcode 40029/40125, timeouts, malformed JSON.
 * 5. Concurrency Stress Test: 50 concurrent threads verifying thread safety and determinism.
 * 6. DTO Validation Contract: CustomerWxLoginRequest @NotBlank enforcement.
 */
@ExtendWith(MockitoExtension.class)
public class WechatAuthChallengerEmpiricalTest {

    private static final String DEFAULT_APP_ID = "wxccfa9c28c40e97e7";
    private static final String DEFAULT_SECRET = "8a2e3bbbefeb418ee39815f3381fb696";
    private static final String TEST_JWT_SECRET = "unit-test-jwt-secret-key-please-32bytes-min";

    @Mock
    private OkHttpClient httpClient;

    private CustomerAuthServiceImpl authService;
    private Validator validator;

    @BeforeEach
    void setUp() {
        // SEC-1：CustomerAuthServiceImpl 现在依赖 JwtTokenProvider 以签发顾客令牌
        authService = new CustomerAuthServiceImpl(httpClient,
                new JwtTokenProvider(TEST_JWT_SECRET, 3_600_000L));
        ReflectionTestUtils.setField(authService, "wxAppId", DEFAULT_APP_ID);
        ReflectionTestUtils.setField(authService, "wxSecret", DEFAULT_SECRET);

        ValidatorFactory factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @Nested
    @DisplayName("Group 1: Dev/Mock Code Handling & Sanitization Matrix")
    class DevMockCodeMatrixTests {

        @ParameterizedTest(name = "Code \"{0}\" -> Expected OpenID \"{1}\"")
        @CsvSource({
                "dev_abc123, dev_devabc123",
                "mock_user_001, dev_mockuser001",
                "dev_123456, dev_dev123456",
                "dev_, dev_dev",
                "mock_, dev_mock",
                "dev_HELLO_WORLD, dev_devHELLOWORLD",
                "mock_test-code.v2, dev_mocktestcodev2",
                "dev_with_special!@#$%, dev_devwithspecial",
                "mock_123_456_789, dev_mock123456789"
        })
        @DisplayName("Empirical 1.1: dev_ and mock_ codes return deterministic mock openid without network calls")
        void devAndMockCodes_returnSanitizedOpenidWithoutHttpCall(String code, String expectedOpenid) {
            CustomerWxLoginResponse response = authService.wxLogin(code);

            assertThat(response).isNotNull();
            assertThat(response.getOpenid()).isEqualTo(expectedOpenid);
            assertThat(response.getUnionid()).isNull();

            // Adversarial Oracle: verify OkHttpClient was NOT contacted
            verifyNoInteractions(httpClient);
        }

        @Test
        @DisplayName("Empirical 1.2: Code exceeding 20 alphanumeric characters is safely truncated to max 20")
        void longCode_isSafelyTruncatedWithoutIndexOutOfBounds() {
            // "dev_" (3 chars) + 30 alphanumeric characters
            String code = "dev_123456789012345678901234567890";
            CustomerWxLoginResponse response = authService.wxLogin(code);

            assertThat(response).isNotNull();
            // "dev123456789012345678901234567890" truncated to 20 -> "dev12345678901234567"
            assertThat(response.getOpenid()).isEqualTo("dev_dev12345678901234567");
            assertThat(response.getOpenid().length()).isEqualTo(24);
            verifyNoInteractions(httpClient);
        }

        @Test
        @DisplayName("Empirical 1.3: Mock code with non-ASCII/Chinese characters has special chars stripped")
        void mockCodeWithUnicode_stripsNonAlphanumeric() {
            String code = "mock_用户001_VIP";
            CustomerWxLoginResponse response = authService.wxLogin(code);

            assertThat(response).isNotNull();
            // Chinese characters are removed by [^a-zA-Z0-9]
            assertThat(response.getOpenid()).isEqualTo("dev_mock001VIP");
            verifyNoInteractions(httpClient);
        }
    }

    @Nested
    @DisplayName("Group 2: Input Validation Boundaries")
    class InputBoundaryValidationTests {

        @Test
        @DisplayName("Empirical 2.1: Null code throws BusinessException(\"code 不能为空\")")
        void nullCode_throwsBusinessException() {
            assertThatThrownBy(() -> authService.wxLogin(null))
                    .isInstanceOf(BusinessException.class)
                    .hasMessage("code 不能为空");

            verifyNoInteractions(httpClient);
        }

        @ParameterizedTest(name = "Blank code \"{0}\" throws BusinessException")
        @ValueSource(strings = {"", " ", "   ", "\t", "\n", "\r\n", " \t \n "})
        @DisplayName("Empirical 2.2: Empty and whitespace-only codes throw BusinessException(\"code 不能为空\")")
        void emptyOrWhitespaceCode_throwsBusinessException(String blankCode) {
            assertThatThrownBy(() -> authService.wxLogin(blankCode))
                    .isInstanceOf(BusinessException.class)
                    .hasMessage("code 不能为空");

            verifyNoInteractions(httpClient);
        }
    }

    @Nested
    @DisplayName("Group 3: Configuration Permutations & Fallback Matrix")
    class ConfigPermutationFallbackTests {

        @ParameterizedTest(name = "Fallback triggered when wxSecret=\"{0}\"")
        @ValueSource(strings = {"", "   ", "YOUR_SECRET_KEY", "YOUR_WECHAT_APP_SECRET"})
        @DisplayName("Empirical 3.1: Blank or YOUR_* wxSecret triggers fallback for non-mock codes")
        void unconfiguredOrPlaceholderSecret_fallsBackToDevOpenid(String unconfiguredSecret) {
            ReflectionTestUtils.setField(authService, "wxSecret", unconfiguredSecret);

            CustomerWxLoginResponse response = authService.wxLogin("real_prod_code_999");

            assertThat(response).isNotNull();
            assertThat(response.getOpenid()).isEqualTo("dev_realprodcode999");
            assertThat(response.getUnionid()).isNull();
            verifyNoInteractions(httpClient);
        }

        @Test
        @DisplayName("Empirical 3.2: Null wxSecret triggers fallback to dev openid")
        void nullSecret_fallsBackToDevOpenid() {
            ReflectionTestUtils.setField(authService, "wxSecret", null);

            CustomerWxLoginResponse response = authService.wxLogin("prod_code_123");

            assertThat(response).isNotNull();
            assertThat(response.getOpenid()).isEqualTo("dev_prodcode123");
            verifyNoInteractions(httpClient);
        }

        @ParameterizedTest(name = "Fallback triggered when wxAppId=\"{0}\"")
        @ValueSource(strings = {"", "   "})
        @DisplayName("Empirical 3.3: Blank wxAppId triggers fallback to dev openid")
        void blankAppId_fallsBackToDevOpenid(String blankAppId) {
            ReflectionTestUtils.setField(authService, "wxAppId", blankAppId);

            CustomerWxLoginResponse response = authService.wxLogin("prod_code_456");

            assertThat(response).isNotNull();
            assertThat(response.getOpenid()).isEqualTo("dev_prodcode456");
            verifyNoInteractions(httpClient);
        }

        @Test
        @DisplayName("Empirical 3.4: Null wxAppId triggers fallback to dev openid")
        void nullAppId_fallsBackToDevOpenid() {
            ReflectionTestUtils.setField(authService, "wxAppId", null);

            CustomerWxLoginResponse response = authService.wxLogin("prod_code_789");

            assertThat(response).isNotNull();
            assertThat(response.getOpenid()).isEqualTo("dev_prodcode789");
            verifyNoInteractions(httpClient);
        }

        @Test
        @DisplayName("Empirical 3.5: Fallback code with only punctuation maps to \"dev_anonymous\"")
        void onlyPunctuationCode_fallsBackToDevAnonymous() {
            ReflectionTestUtils.setField(authService, "wxSecret", "");

            CustomerWxLoginResponse response = authService.wxLogin("!@#$%^&*()_+=-");

            assertThat(response).isNotNull();
            assertThat(response.getOpenid()).isEqualTo("dev_anonymous");
            verifyNoInteractions(httpClient);
        }
    }

    @Nested
    @DisplayName("Group 4: Real WeChat HTTP API Oracles")
    class RealWechatApiOracleTests {

        private void mockHttpResponse(int statusCode, String jsonBody) throws IOException {
            Call mockCall = mock(Call.class);
            Request dummyRequest = new Request.Builder().url("https://api.weixin.qq.com/sns/jscode2session").build();
            ResponseBody body = jsonBody == null ? null : ResponseBody.create(jsonBody, MediaType.get("application/json; charset=utf-8"));

            Response response = new Response.Builder()
                    .request(dummyRequest)
                    .protocol(Protocol.HTTP_1_1)
                    .code(statusCode)
                    .message(statusCode == 200 ? "OK" : "Error")
                    .body(body)
                    .build();

            when(httpClient.newCall(any(Request.class))).thenReturn(mockCall);
            when(mockCall.execute()).thenReturn(response);
        }

        @Test
        @DisplayName("Empirical 4.1: Successful WeChat response extracts openid and null unionid")
        void validWechatResponse_returnsOpenid() throws IOException {
            mockHttpResponse(200, "{\"openid\":\"ox_wx_test_openid_001\",\"session_key\":\"dummy_session_key\"}");

            CustomerWxLoginResponse response = authService.wxLogin("real_wechat_js_code");

            assertThat(response).isNotNull();
            assertThat(response.getOpenid()).isEqualTo("ox_wx_test_openid_001");
            assertThat(response.getUnionid()).isNull();

            ArgumentCaptor<Request> requestCaptor = ArgumentCaptor.forClass(Request.class);
            verify(httpClient).newCall(requestCaptor.capture());
            String url = requestCaptor.getValue().url().toString();
            assertThat(url).contains("appid=" + DEFAULT_APP_ID);
            assertThat(url).contains("secret=" + DEFAULT_SECRET);
            assertThat(url).contains("js_code=real_wechat_js_code");
            assertThat(url).contains("grant_type=authorization_code");
        }

        @Test
        @DisplayName("Empirical 4.2: Successful WeChat response extracts openid AND unionid when present")
        void validWechatResponseWithUnionid_returnsBoth() throws IOException {
            mockHttpResponse(200, "{\"openid\":\"ox_wx_002\",\"unionid\":\"ux_wx_union_002\",\"session_key\":\"key\"}");

            CustomerWxLoginResponse response = authService.wxLogin("real_code_union");

            assertThat(response).isNotNull();
            assertThat(response.getOpenid()).isEqualTo("ox_wx_002");
            assertThat(response.getUnionid()).isEqualTo("ux_wx_union_002");
        }

        @Test
        @DisplayName("Empirical 4.3: WeChat errcode 40029 (invalid code) throws BusinessException with message")
        void wechatError40029_throwsBusinessExceptionWithErrmsg() throws IOException {
            mockHttpResponse(200, "{\"errcode\":40029,\"errmsg\":\"js_code invalid, rid: 65123\"}");

            assertThatThrownBy(() -> authService.wxLogin("invalid_real_code"))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("微信登录失败: js_code invalid");
        }

        @Test
        @DisplayName("Empirical 4.4: WeChat errcode 40125 (invalid secret) throws BusinessException")
        void wechatError40125_throwsBusinessException() throws IOException {
            mockHttpResponse(200, "{\"errcode\":40125,\"errmsg\":\"invalid appsecret, view more at hint\"}");

            assertThatThrownBy(() -> authService.wxLogin("code_with_bad_secret"))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("微信登录失败: invalid appsecret");
        }

        @Test
        @DisplayName("Empirical 4.5: WeChat null response body throws BusinessException(\"微信登录失败：无响应\")")
        void nullResponseBody_throwsBusinessException() throws IOException {
            mockHttpResponse(200, null);

            assertThatThrownBy(() -> authService.wxLogin("real_code_null_body"))
                    .isInstanceOf(BusinessException.class)
                    .hasMessage("微信登录失败：无响应");
        }

        @Test
        @DisplayName("Empirical 4.6: Network timeout or connection failure throws user-friendly BusinessException")
        void networkTimeout_throwsFriendlyServiceUnavailableException() throws IOException {
            Call mockCall = mock(Call.class);
            when(httpClient.newCall(any(Request.class))).thenReturn(mockCall);
            when(mockCall.execute()).thenThrow(new SocketTimeoutException("Read timed out"));

            assertThatThrownBy(() -> authService.wxLogin("real_code_timeout"))
                    .isInstanceOf(BusinessException.class)
                    .hasMessage("微信登录服务不可用，请稍后重试");
        }

        @Test
        @DisplayName("Empirical 4.7: Malformed JSON response throws user-friendly BusinessException")
        void malformedJson_throwsFriendlyServiceUnavailableException() throws IOException {
            mockHttpResponse(200, "<html><body>502 Bad Gateway</body></html>");

            assertThatThrownBy(() -> authService.wxLogin("real_code_bad_json"))
                    .isInstanceOf(BusinessException.class)
                    .hasMessage("微信登录服务不可用，请稍后重试");
        }
    }

    @Nested
    @DisplayName("Group 5: Concurrency & Thread-Safety Stress Test")
    class ConcurrencyStressTests {

        @Test
        @DisplayName("Empirical 5.1: 50 concurrent threads invoking dev/mock logins execute deterministically with 0 race conditions")
        void highConcurrencyDevLogins_executeSafelyWithoutCrosstalk() throws InterruptedException, ExecutionException {
            int threadCount = 50;
            ExecutorService executor = Executors.newFixedThreadPool(10);

            try {
                List<Callable<CustomerWxLoginResponse>> tasks = new ArrayList<>();
                for (int i = 0; i < threadCount; i++) {
                    final int index = i;
                    tasks.add(() -> authService.wxLogin("dev_worker_" + index));
                }

                List<Future<CustomerWxLoginResponse>> futures = executor.invokeAll(tasks, 5, TimeUnit.SECONDS);

                assertThat(futures).hasSize(threadCount);
                for (int i = 0; i < threadCount; i++) {
                    CustomerWxLoginResponse response = futures.get(i).get();
                    assertThat(response).isNotNull();
                    assertThat(response.getOpenid()).isEqualTo("dev_devworker" + i);
                    assertThat(response.getUnionid()).isNull();
                }

                verifyNoInteractions(httpClient);
            } finally {
                executor.shutdownNow();
            }
        }
    }

    @Nested
    @DisplayName("Group 6: CustomerWxLoginRequest Validation Contract")
    class DtoValidationContractTests {

        @Test
        @DisplayName("Empirical 6.1: Valid code passes Jakarta validation")
        void validCode_passesValidation() {
            CustomerWxLoginRequest request = new CustomerWxLoginRequest();
            request.setCode("dev_valid_code_123");

            Set<ConstraintViolation<CustomerWxLoginRequest>> violations = validator.validate(request);
            assertThat(violations).isEmpty();
        }

        @ParameterizedTest(name = "Invalid code \"{0}\" violates @NotBlank constraint")
        @ValueSource(strings = {"", " ", "   ", "\t"})
        @DisplayName("Empirical 6.2: Blank or whitespace code fails @NotBlank constraint")
        void blankCode_failsValidation(String blankCode) {
            CustomerWxLoginRequest request = new CustomerWxLoginRequest();
            request.setCode(blankCode);

            Set<ConstraintViolation<CustomerWxLoginRequest>> violations = validator.validate(request);
            assertThat(violations).isNotEmpty();
            assertThat(violations).anyMatch(v -> v.getPropertyPath().toString().equals("code")
                    && v.getMessage().contains("code 不能为空"));
        }

        @Test
        @DisplayName("Empirical 6.3: Null code fails @NotBlank constraint")
        void nullCode_failsValidation() {
            CustomerWxLoginRequest request = new CustomerWxLoginRequest();
            request.setCode(null);

            Set<ConstraintViolation<CustomerWxLoginRequest>> violations = validator.validate(request);
            assertThat(violations).isNotEmpty();
            assertThat(violations).anyMatch(v -> v.getPropertyPath().toString().equals("code")
                    && v.getMessage().contains("code 不能为空"));
        }
    }
}
