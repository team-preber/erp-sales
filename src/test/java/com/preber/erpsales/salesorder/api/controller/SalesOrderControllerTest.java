package com.preber.erpsales.salesorder.api.controller;

import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.line;
import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.requested;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;

import com.preber.erpcommon.security.autoconfigure.ErpSecurityAutoConfiguration;
import com.preber.erpcommon.web.autoconfigure.ErpCommonWebAutoConfiguration;
import com.preber.erpcommon.web.autoconfigure.ErpJacksonAutoConfiguration;
import com.preber.erpcommon.web.response.ErpResponse.FieldErrorResponse;
import com.preber.erpsales.global.security.SalesTestTokens;
import com.preber.erpsales.global.security.SalesUser;
import com.preber.erpsales.salesorder.api.dto.request.CreateSalesOrderRequest;
import com.preber.erpsales.salesorder.application.SalesOrderCreateService;
import com.preber.erpsales.salesorder.domain.SalesOrder;
import com.preber.erpsales.salesorder.domain.Urgency;
import com.preber.erpsales.salesorder.exception.ItemUnavailableException;
import com.preber.erpsales.salesorder.exception.SalesErrorCode;
import com.preber.erpsales.salesorder.exception.SalesException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * 발주 API의 요청 매핑, 입력 검증, 인가(401, 403), 응답 형식을 실제 보안 설정으로 확인한다.
 * 응답 시각의 서울 시간 직렬화를 확인하려고 공통 Jackson 설정(ErpJacksonAutoConfiguration)도 불러온다.
 * 업무 규칙은 SalesOrderCreateServiceTest가 맡고, 여기서는 서비스를 mock으로 둔다.
 */
@WebMvcTest(SalesOrderController.class)
@ImportAutoConfiguration({ErpCommonWebAutoConfiguration.class, ErpJacksonAutoConfiguration.class,
        ErpSecurityAutoConfiguration.class})
@ActiveProfiles("test")
class SalesOrderControllerTest {

    private static final String BASE_PATH = "/api/v1/sales-orders";
    // 서울 2026-12-14 10:00
    private static final Instant NOW = Instant.parse("2026-12-14T01:00:00Z");
    private static final String VALID_BODY = """
            {"desiredArrivalDate":"2026-12-20","requestMemo":"주말 전 도착 부탁드립니다",
             "lines":[{"itemId":100,"quantity":3},{"itemId":101,"quantity":3,"urgency":"URGENT"}]}
            """;

    @TestConfiguration
    static class FixedClockConfig {
        @Bean
        Clock clock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }
    }

    @Autowired
    private MockMvcTester mvc;

    @MockitoBean
    private SalesOrderCreateService salesOrderCreateService;

    private static String branchStaff() {
        return SalesTestTokens.bearer(20L, "이지점", "BRANCH_STAFF", 2L);
    }

    private MvcTestResult post(String authorization, String body) {
        MockMvcTester.MockMvcRequestBuilder request = mvc.post().uri(BASE_PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
        if (authorization != null) {
            request.header(HttpHeaders.AUTHORIZATION, authorization);
        }
        return request.exchange();
    }

    private static void assertErrorCode(MvcTestResult result, HttpStatus status, String code) {
        assertThat(result).hasStatus(status);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo(code);
    }

    private static SalesOrder savedOrder() {
        // 픽스처 요청 시각 2026-12-14T01:00:00Z, 지점 창고 2, 요청자 20
        return requested(List.of(line(100L, Urgency.NORMAL), line(101L, Urgency.URGENT)));
    }

    @Nested
    @DisplayName("인가")
    class Authorization {

        @Test
        @DisplayName("토큰이 없으면 401 UNAUTHORIZED")
        void rejectsWithoutToken() {
            assertErrorCode(post(null, VALID_BODY), HttpStatus.UNAUTHORIZED, "UNAUTHORIZED");
        }

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {"ADMIN", "HQ_MANAGER", "HQ_STAFF"})
        @DisplayName("지점 역할이 아니면 403 ACCESS_DENIED이고 서비스를 부르지 않는다")
        void rejectsNonBranchRole(String role) {
            MvcTestResult result = post(SalesTestTokens.bearer(10L, "김본사", role, null), VALID_BODY);

            assertErrorCode(result, HttpStatus.FORBIDDEN, "ACCESS_DENIED");
            then(salesOrderCreateService).shouldHaveNoInteractions();
        }

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {"BRANCH_MANAGER", "BRANCH_STAFF"})
        @DisplayName("지점 역할은 등록할 수 있다")
        void allowsBranchRole(String role) {
            given(salesOrderCreateService.create(any(), any())).willReturn(savedOrder());

            MvcTestResult result = post(SalesTestTokens.bearer(21L, "박지점", role, 2L), VALID_BODY);

            assertThat(result).hasStatus(HttpStatus.CREATED);
        }
    }

    @Nested
    @DisplayName("SO-04 발주 요청 등록")
    class Create {

        @Test
        @DisplayName("201과 발주 요약을 돌려주고, 요청 시각은 서울 시간(+09:00)으로 내려간다")
        void respondsCreatedSummary() {
            given(salesOrderCreateService.create(any(), any())).willReturn(savedOrder());

            MvcTestResult result = post(branchStaff(), VALID_BODY);

            assertThat(result).hasStatus(HttpStatus.CREATED);
            assertThat(result).bodyJson().extractingPath("$.status").isEqualTo(201);
            assertThat(result).bodyJson().extractingPath("$.data.orderNumber").isEqualTo("SO-2026-0001");
            assertThat(result).bodyJson().extractingPath("$.data.status").isEqualTo("REQUESTED");
            assertThat(result).bodyJson().extractingPath("$.data.urgency").isEqualTo("URGENT");
            assertThat(result).bodyJson().extractingPath("$.data.branchWarehouseId").isEqualTo(2);
            assertThat(result).bodyJson().extractingPath("$.data.branchWarehouseName").isEqualTo("강남지점");
            assertThat(result).bodyJson().extractingPath("$.data.requestedByUserId").isEqualTo(20);
            assertThat(result).bodyJson().extractingPath("$.data.requestedByName").isEqualTo("이지점");
            assertThat(result).bodyJson().extractingPath("$.data.requestedAt").isEqualTo("2026-12-14T10:00:00+09:00");
            assertThat(result).bodyJson().extractingPath("$.data.desiredArrivalDate").isEqualTo("2026-12-20");
            assertThat(result).bodyJson().extractingPath("$.data.overdue").isEqualTo(false);
            assertThat(result).bodyJson().extractingPath("$.data.overdueDays").isEqualTo(0);
            assertThat(result).bodyJson().extractingPath("$.data.lineCount").isEqualTo(2);
            assertThat(result).bodyJson().extractingPath("$.data.totalQuantity").isEqualTo(6);
            assertThat(result).bodyJson().extractingPath("$.data.availableActions").isEqualTo(List.of("CANCEL"));
        }

        @Test
        @DisplayName("요청 본문과 토큰의 로그인 사용자를 서비스에 넘긴다")
        void passesRequestAndUser() {
            given(salesOrderCreateService.create(any(), any())).willReturn(savedOrder());
            ArgumentCaptor<CreateSalesOrderRequest> request = ArgumentCaptor.forClass(CreateSalesOrderRequest.class);

            post(branchStaff(), VALID_BODY);

            then(salesOrderCreateService).should().create(request.capture(),
                    eq(new SalesUser(20L, "이지점", "BRANCH_STAFF", 2L)));
            assertThat(request.getValue().lines()).hasSize(2);
            assertThat(request.getValue().lines().get(0).urgency()).isEqualTo(Urgency.NORMAL);
        }

        @Test
        @DisplayName("필수 값이 없으면 400 INVALID_INPUT_VALUE이고 서비스를 부르지 않는다")
        void rejectsInvalidBody() {
            MvcTestResult result = post(branchStaff(), """
                    {"requestMemo":"메모","lines":[{"itemId":100,"quantity":0}]}
                    """);

            assertErrorCode(result, HttpStatus.BAD_REQUEST, "INVALID_INPUT_VALUE");
            then(salesOrderCreateService).shouldHaveNoInteractions();
        }

        @Test
        @DisplayName("미등록, 비활성 부품은 400 ITEM_UNAVAILABLE과 errors 배열로 응답한다")
        void respondsItemUnavailableWithErrors() {
            given(salesOrderCreateService.create(any(), any())).willThrow(new ItemUnavailableException(List.of(
                    new FieldErrorResponse("lines[1].itemId", "등록되지 않은 부품입니다. (부품 ID 101)"))));

            MvcTestResult result = post(branchStaff(), VALID_BODY);

            assertErrorCode(result, HttpStatus.BAD_REQUEST, "ITEM_UNAVAILABLE");
            assertThat(result).bodyJson().extractingPath("$.errors[0].field").isEqualTo("lines[1].itemId");
            assertThat(result).bodyJson().extractingPath("$.errors[0].reason")
                    .isEqualTo("등록되지 않은 부품입니다. (부품 ID 101)");
        }

        @Test
        @DisplayName("업무 오류는 오류 코드의 상태로 응답한다 (409 SHIP_WAREHOUSE_NOT_MAPPED)")
        void respondsBusinessError() {
            given(salesOrderCreateService.create(any(), any()))
                    .willThrow(new SalesException(SalesErrorCode.SHIP_WAREHOUSE_NOT_MAPPED));

            assertErrorCode(post(branchStaff(), VALID_BODY), HttpStatus.CONFLICT, "SHIP_WAREHOUSE_NOT_MAPPED");
        }
    }
}
