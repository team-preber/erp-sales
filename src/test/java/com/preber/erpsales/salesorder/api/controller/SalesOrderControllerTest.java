package com.preber.erpsales.salesorder.api.controller;

import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.line;
import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.requested;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;

import com.preber.erpcommon.security.autoconfigure.ErpSecurityAutoConfiguration;
import com.preber.erpcommon.web.autoconfigure.ErpCommonWebAutoConfiguration;
import com.preber.erpcommon.web.autoconfigure.ErpJacksonAutoConfiguration;
import com.preber.erpcommon.web.response.ErpResponse.FieldErrorResponse;
import com.preber.erpsales.global.security.SalesTestTokens;
import com.preber.erpsales.global.security.SalesUser;
import com.preber.erpsales.salesorder.api.dto.request.CreateSalesOrderRequest;
import com.preber.erpsales.salesorder.application.SalesOrderCommandService;
import com.preber.erpsales.salesorder.application.SalesOrderStockTransition;
import com.preber.erpsales.salesorder.api.dto.request.ApproveSalesOrderRequest;
import com.preber.erpsales.salesorder.api.dto.request.ReceiveSalesOrderRequest;
import com.preber.erpsales.salesorder.exception.InsufficientStockException;
import com.preber.erpsales.salesorder.application.SalesOrderCreateService;
import com.preber.erpsales.salesorder.api.dto.request.CancelSalesOrderRequest;
import com.preber.erpsales.salesorder.api.dto.request.RejectSalesOrderRequest;
import com.preber.erpsales.salesorder.domain.CancelReason;
import com.preber.erpsales.salesorder.domain.RejectReason;
import org.springframework.security.access.AccessDeniedException;
import com.preber.erpsales.salesorder.application.SalesOrderQueryService;
import com.preber.erpsales.salesorder.api.dto.request.PendingSalesOrderSearchRequest;
import com.preber.erpsales.salesorder.api.dto.request.PendingSalesOrderType;
import com.preber.erpsales.salesorder.api.dto.request.SalesOrderSearchRequest;
import com.preber.erpsales.salesorder.api.dto.response.PendingSalesOrder;
import com.preber.erpsales.salesorder.api.dto.response.SalesOrderDetail;
import com.preber.erpsales.salesorder.api.dto.response.SalesOrderOverview;
import com.preber.erpsales.salesorder.api.dto.response.SalesOrderSummary;
import com.preber.erpsales.salesorder.domain.SalesOrderStatus;
import com.preber.erpcommon.web.exception.CommonErrorCode;
import com.preber.erpcommon.web.exception.CommonException;
import com.preber.erpcommon.web.response.PageResponse;
import java.time.LocalDate;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import com.preber.erpsales.salesorder.domain.SalesOrder;
import com.preber.erpsales.salesorder.domain.Urgency;
import com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture;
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

    @MockitoBean
    private SalesOrderQueryService salesOrderQueryService;

    @MockitoBean
    private SalesOrderCommandService salesOrderCommandService;

    @MockitoBean
    private SalesOrderStockTransition salesOrderStockTransition;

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

    @Nested
    @DisplayName("SO-01 발주 목록")
    class Search {

        private MvcTestResult get(String authorization, String query) {
            MockMvcTester.MockMvcRequestBuilder request = mvc.get().uri(BASE_PATH + query);
            if (authorization != null) {
                request.header(HttpHeaders.AUTHORIZATION, authorization);
            }
            return request.exchange();
        }

        private void givenPage() {
            SalesOrderSummary summary = SalesOrderSummary.from(savedOrder(),
                    new SalesUser(20L, "이지점", "BRANCH_STAFF", 2L), LocalDate.of(2026, 12, 14));
            given(salesOrderQueryService.search(any(), any())).willReturn(
                    PageResponse.from(new PageImpl<>(List.of(summary), PageRequest.of(0, 10), 1)));
        }

        @Test
        @DisplayName("200과 공통 페이지 응답을 돌려준다")
        void respondsPage() {
            givenPage();

            MvcTestResult result = get(branchStaff(), "");

            assertThat(result).hasStatusOk();
            assertThat(result).bodyJson().extractingPath("$.data.content[0].orderNumber").isEqualTo("SO-2026-0001");
            assertThat(result).bodyJson().extractingPath("$.data.content[0].requestedAt")
                    .isEqualTo("2026-12-14T10:00:00+09:00");
            assertThat(result).bodyJson().extractingPath("$.data.content[0].availableActions")
                    .isEqualTo(List.of("CANCEL"));
            assertThat(result).bodyJson().extractingPath("$.data.page").isEqualTo(0);
            assertThat(result).bodyJson().extractingPath("$.data.size").isEqualTo(10);
            assertThat(result).bodyJson().extractingPath("$.data.totalElements").isEqualTo(1);
            assertThat(result).bodyJson().extractingPath("$.data.hasNext").isEqualTo(false);
        }

        @Test
        @DisplayName("쿼리 파라미터(쉼표 구분 상태, 날짜)를 검색 조건으로 바꾸고 토큰 사용자를 넘긴다")
        void bindsQueryParameters() {
            givenPage();
            ArgumentCaptor<SalesOrderSearchRequest> request = ArgumentCaptor.forClass(SalesOrderSearchRequest.class);

            get(branchStaff(), "?keyword=SO&branchWarehouseId=3&statuses=REQUESTED,APPROVED"
                    + "&from=2026-12-01&to=2026-12-10&overdue=true&page=1&size=20&sort=urgency,desc");

            then(salesOrderQueryService).should().search(request.capture(),
                    eq(new SalesUser(20L, "이지점", "BRANCH_STAFF", 2L)));
            assertThat(request.getValue()).isEqualTo(new SalesOrderSearchRequest("SO", 3L,
                    List.of(SalesOrderStatus.REQUESTED, SalesOrderStatus.APPROVED),
                    LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 10), true, 1, 20, "urgency,desc"));
        }

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {"ADMIN", "HQ_MANAGER", "HQ_STAFF", "BRANCH_MANAGER", "BRANCH_STAFF"})
        @DisplayName("모든 역할이 조회할 수 있다")
        void allowsAllRoles(String role) {
            givenPage();

            assertThat(get(SalesTestTokens.bearer(10L, "사용자", role, null), "")).hasStatusOk();
        }

        @Test
        @DisplayName("토큰이 없으면 401 UNAUTHORIZED")
        void rejectsWithoutToken() {
            assertErrorCode(get(null, ""), HttpStatus.UNAUTHORIZED, "UNAUTHORIZED");
        }

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {"?size=51", "?page=-1", "?statuses=DONE", "?from=2026-13-01", "?branchWarehouseId=0"})
        @DisplayName("검색 조건 형식이 틀리면 400 INVALID_INPUT_VALUE이고 서비스를 부르지 않는다")
        void rejectsInvalidQuery(String query) {
            assertErrorCode(get(branchStaff(), query), HttpStatus.BAD_REQUEST, "INVALID_INPUT_VALUE");
            then(salesOrderQueryService).shouldHaveNoInteractions();
        }

        @Test
        @DisplayName("허용하지 않는 정렬은 400 SORT_NOT_ALLOWED")
        void respondsSortNotAllowed() {
            given(salesOrderQueryService.search(any(), any()))
                    .willThrow(new CommonException(CommonErrorCode.SORT_NOT_ALLOWED));

            assertErrorCode(get(branchStaff(), "?sort=requestedAt,asc"), HttpStatus.BAD_REQUEST, "SORT_NOT_ALLOWED");
        }

        @Test
        @DisplayName("잘못된 기간은 400 INVALID_PERIOD")
        void respondsInvalidPeriod() {
            given(salesOrderQueryService.search(any(), any()))
                    .willThrow(new SalesException(SalesErrorCode.INVALID_PERIOD));

            assertErrorCode(get(branchStaff(), "?from=2026-12-10&to=2026-12-01"),
                    HttpStatus.BAD_REQUEST, "INVALID_PERIOD");
        }
    }

    @Nested
    @DisplayName("SO-03 발주 상세")
    class Detail {

        private MvcTestResult get(String authorization, String id) {
            MockMvcTester.MockMvcRequestBuilder request = mvc.get().uri(BASE_PATH + "/" + id);
            if (authorization != null) {
                request.header(HttpHeaders.AUTHORIZATION, authorization);
            }
            return request.exchange();
        }

        @Test
        @DisplayName("200과 상세(요약 필드, 라인, 이력)를 돌려주고 시각은 서울 시간(+09:00)")
        void respondsDetail() {
            given(salesOrderQueryService.getDetail(eq(1L), any())).willReturn(SalesOrderDetail.from(savedOrder(),
                    new SalesUser(20L, "이지점", "BRANCH_STAFF", 2L), LocalDate.of(2026, 12, 14)));

            MvcTestResult result = get(branchStaff(), "1");

            assertThat(result).hasStatusOk();
            assertThat(result).bodyJson().extractingPath("$.data.orderNumber").isEqualTo("SO-2026-0001");
            assertThat(result).bodyJson().extractingPath("$.data.requestedAt").isEqualTo("2026-12-14T10:00:00+09:00");
            assertThat(result).bodyJson().extractingPath("$.data.shippingWarehouseName").isEqualTo("본사 중앙창고");
            assertThat(result).bodyJson().extractingPath("$.data.approvedAt").isNull();
            assertThat(result).bodyJson().extractingPath("$.data.availableActions").isEqualTo(List.of("CANCEL"));
            assertThat(result).bodyJson().extractingPath("$.data.lines[1].lineNumber").isEqualTo(2);
            assertThat(result).bodyJson().extractingPath("$.data.lines[1].unitPrice").isEqualTo(1500.0);
            assertThat(result).bodyJson().extractingPath("$.data.lines[1].lineAmount").isEqualTo(4500.0);
            assertThat(result).bodyJson().extractingPath("$.data.histories[0].action").isEqualTo("REQUEST");
            assertThat(result).bodyJson().extractingPath("$.data.histories[0].createdAt")
                    .isEqualTo("2026-12-14T10:00:00+09:00");
            then(salesOrderQueryService).should().getDetail(1L, new SalesUser(20L, "이지점", "BRANCH_STAFF", 2L));
        }

        @Test
        @DisplayName("없거나 볼 수 없는 발주는 404 SALES_ORDER_NOT_FOUND")
        void respondsNotFound() {
            given(salesOrderQueryService.getDetail(any(), any()))
                    .willThrow(new SalesException(SalesErrorCode.SALES_ORDER_NOT_FOUND));

            MvcTestResult result = get(branchStaff(), "999");

            assertErrorCode(result, HttpStatus.NOT_FOUND, "SALES_ORDER_NOT_FOUND");
            assertThat(result).bodyJson().doesNotHavePath("$.data");
        }

        @Test
        @DisplayName("발주 ID가 숫자가 아니면 400 INVALID_INPUT_VALUE")
        void rejectsInvalidId() {
            assertErrorCode(get(branchStaff(), "abc"), HttpStatus.BAD_REQUEST, "INVALID_INPUT_VALUE");
            then(salesOrderQueryService).shouldHaveNoInteractions();
        }

        @Test
        @DisplayName("토큰이 없으면 401 UNAUTHORIZED")
        void rejectsWithoutToken() {
            assertErrorCode(get(null, "1"), HttpStatus.UNAUTHORIZED, "UNAUTHORIZED");
        }
    }

    @Nested
    @DisplayName("SO-02 발주 현황")
    class Overview {

        private MvcTestResult get(String authorization, String query) {
            MockMvcTester.MockMvcRequestBuilder request = mvc.get().uri(BASE_PATH + "/overview" + query);
            if (authorization != null) {
                request.header(HttpHeaders.AUTHORIZATION, authorization);
            }
            return request.exchange();
        }

        private void givenOverview() {
            given(salesOrderQueryService.getOverview(any(), any()))
                    .willReturn(new SalesOrderOverview(5L, 3L, 1L, 2L, 1L, 2L, 4L, 5L));
        }

        @Test
        @DisplayName("200과 KPI 숫자를 돌려준다")
        void respondsOverview() {
            givenOverview();

            MvcTestResult result = get(branchStaff(), "");

            assertThat(result).hasStatusOk();
            assertThat(result).bodyJson().extractingPath("$.data.activeCount").isEqualTo(5);
            assertThat(result).bodyJson().extractingPath("$.data.requestedCount").isEqualTo(3);
            assertThat(result).bodyJson().extractingPath("$.data.requestedUrgentCount").isEqualTo(1);
            assertThat(result).bodyJson().extractingPath("$.data.approvedCount").isEqualTo(2);
            assertThat(result).bodyJson().extractingPath("$.data.approvedOverdueCount").isEqualTo(1);
            assertThat(result).bodyJson().extractingPath("$.data.overdueCount").isEqualTo(2);
            assertThat(result).bodyJson().extractingPath("$.data.receivedCount").isEqualTo(4);
            assertThat(result).bodyJson().extractingPath("$.data.rejectedOrCanceledCount").isEqualTo(5);
        }

        @Test
        @DisplayName("/overview는 상세(/{salesOrderId})로 가지 않고, 지점 파라미터와 토큰 사용자를 넘긴다")
        void routesToOverview() {
            givenOverview();

            get(branchStaff(), "?branchWarehouseId=3");

            then(salesOrderQueryService).should()
                    .getOverview(3L, new SalesUser(20L, "이지점", "BRANCH_STAFF", 2L));
            then(salesOrderQueryService).should(never()).getDetail(any(), any());
        }

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {"ADMIN", "HQ_MANAGER", "HQ_STAFF", "BRANCH_MANAGER", "BRANCH_STAFF"})
        @DisplayName("모든 역할이 조회할 수 있다")
        void allowsAllRoles(String role) {
            givenOverview();

            assertThat(get(SalesTestTokens.bearer(10L, "사용자", role, null), "")).hasStatusOk();
        }

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {"?branchWarehouseId=0", "?branchWarehouseId=abc"})
        @DisplayName("창고 ID 형식이 틀리면 400 INVALID_INPUT_VALUE")
        void rejectsInvalidBranch(String query) {
            assertErrorCode(get(branchStaff(), query), HttpStatus.BAD_REQUEST, "INVALID_INPUT_VALUE");
            then(salesOrderQueryService).shouldHaveNoInteractions();
        }

        @Test
        @DisplayName("토큰이 없으면 401 UNAUTHORIZED")
        void rejectsWithoutToken() {
            assertErrorCode(get(null, ""), HttpStatus.UNAUTHORIZED, "UNAUTHORIZED");
        }
    }

    @Nested
    @DisplayName("DA-02 처리 대기 발주")
    class Pending {

        private static final PendingSalesOrder ORDER = new PendingSalesOrder(4L, "SO-2026-0004", "서울 강남지점",
                SalesOrderStatus.REQUESTED, Instant.parse("2026-12-01T00:00:00Z"), LocalDate.of(2026, 12, 20));

        private MvcTestResult get(String authorization, String query) {
            MockMvcTester.MockMvcRequestBuilder request = mvc.get().uri(BASE_PATH + "/pending" + query);
            if (authorization != null) {
                request.header(HttpHeaders.AUTHORIZATION, authorization);
            }
            return request.exchange();
        }

        private static String hqStaff() {
            return SalesTestTokens.bearer(11L, "정본사", "HQ_STAFF", null);
        }

        private static PageResponse<PendingSalesOrder> page(List<PendingSalesOrder> content) {
            return PageResponse.from(new PageImpl<>(content, PageRequest.of(0, 10), content.size()));
        }

        @Test
        @DisplayName("type, page, size를 생략하면 승인 대기 첫 페이지를 조회하고 요청 시각은 서울 시간으로 내려간다")
        void defaultsToRequestedFirstPage() {
            given(salesOrderQueryService.getPendingOrders(new PendingSalesOrderSearchRequest(null, null, null)))
                    .willReturn(page(List.of(ORDER)));

            MvcTestResult result = get(hqStaff(), "");

            assertThat(result).hasStatusOk();
            assertThat(result).bodyJson().extractingPath("$.data.content[0].id").isEqualTo(4);
            assertThat(result).bodyJson().extractingPath("$.data.content[0].orderNumber").isEqualTo("SO-2026-0004");
            assertThat(result).bodyJson().extractingPath("$.data.content[0].branchName").isEqualTo("서울 강남지점");
            assertThat(result).bodyJson().extractingPath("$.data.content[0].status").isEqualTo("REQUESTED");
            assertThat(result).bodyJson().extractingPath("$.data.content[0].requestedAt")
                    .isEqualTo("2026-12-01T09:00:00+09:00");
            assertThat(result).bodyJson().extractingPath("$.data.content[0].desiredArrivalDate").isEqualTo("2026-12-20");
            assertThat(result).bodyJson().extractingPath("$.data.page").isEqualTo(0);
            assertThat(result).bodyJson().extractingPath("$.data.size").isEqualTo(10);
            assertThat(result).bodyJson().extractingPath("$.data.totalElements").isEqualTo(1);
            then(salesOrderQueryService).should(never()).getDetail(any(), any());
        }

        @Test
        @DisplayName("type=OVERDUE와 page, size를 그대로 넘긴다")
        void overdue() {
            given(salesOrderQueryService.getPendingOrders(any())).willReturn(page(List.of()));

            MvcTestResult result = get(hqStaff(), "?type=OVERDUE&page=1&size=5");

            assertThat(result).hasStatusOk();
            assertThat(result).bodyJson().extractingPath("$.data.content").asArray().isEmpty();
            then(salesOrderQueryService).should()
                    .getPendingOrders(new PendingSalesOrderSearchRequest(PendingSalesOrderType.OVERDUE, 1, 5));
        }

        @Test
        @DisplayName("알 수 없는 type이면 400 INVALID_INPUT_VALUE")
        void rejectsUnknownType() {
            assertErrorCode(get(hqStaff(), "?type=SHIPPED"), HttpStatus.BAD_REQUEST, "INVALID_INPUT_VALUE");
            then(salesOrderQueryService).shouldHaveNoInteractions();
        }

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {"?page=-1", "?size=0", "?size=51"})
        @DisplayName("페이지 번호나 크기가 범위를 벗어나면 400 INVALID_INPUT_VALUE")
        void rejectsInvalidPaging(String query) {
            assertErrorCode(get(hqStaff(), query), HttpStatus.BAD_REQUEST, "INVALID_INPUT_VALUE");
            then(salesOrderQueryService).shouldHaveNoInteractions();
        }

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {"ADMIN", "HQ_MANAGER", "HQ_STAFF"})
        @DisplayName("본사 역할은 조회할 수 있다")
        void allowsHqRoles(String role) {
            given(salesOrderQueryService.getPendingOrders(any())).willReturn(page(List.of()));

            assertThat(get(SalesTestTokens.bearer(10L, "사용자", role, null), "")).hasStatusOk();
        }

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {"BRANCH_MANAGER", "BRANCH_STAFF"})
        @DisplayName("지점 역할은 403 ACCESS_DENIED")
        void deniesBranchRoles(String role) {
            assertErrorCode(get(SalesTestTokens.bearer(20L, "이지점", role, 2L), ""), HttpStatus.FORBIDDEN,
                    "ACCESS_DENIED");
            then(salesOrderQueryService).shouldHaveNoInteractions();
        }

        @Test
        @DisplayName("토큰이 없으면 401 UNAUTHORIZED")
        void rejectsWithoutToken() {
            assertErrorCode(get(null, ""), HttpStatus.UNAUTHORIZED, "UNAUTHORIZED");
        }
    }

    @Nested
    @DisplayName("SO-06 반려, SO-07 취소")
    class Decision {

        private static final String REJECT_BODY = """
                {"version":0,"reasonCode":"OUT_OF_STOCK","memo":"출고 창고 재고 부족"}
                """;
        private static final String CANCEL_BODY = """
                {"version":0,"reasonCode":"BRANCH_WITHDRAWN"}
                """;

        private MvcTestResult post(String authorization, String action, String body) {
            MockMvcTester.MockMvcRequestBuilder request = mvc.post().uri(BASE_PATH + "/1/" + action)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(body);
            if (authorization != null) {
                request.header(HttpHeaders.AUTHORIZATION, authorization);
            }
            return request.exchange();
        }

        private static SalesOrderSummary summary(SalesOrderStatus status) {
            return SalesOrderSummary.from(
                    SalesOrderFixture.inStatus(status),
                    new SalesUser(10L, "김본사", "HQ_MANAGER", null), LocalDate.of(2026, 12, 14));
        }

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {"ADMIN", "HQ_MANAGER"})
        @DisplayName("반려는 200과 반려된 발주 요약을 돌려주고 본문과 토큰 사용자를 넘긴다")
        void rejects(String role) {
            given(salesOrderCommandService.reject(eq(1L), any(), any())).willReturn(summary(SalesOrderStatus.REJECTED));

            MvcTestResult result = post(SalesTestTokens.bearer(10L, "김본사", role, null), "reject", REJECT_BODY);

            assertThat(result).hasStatusOk();
            assertThat(result).bodyJson().extractingPath("$.data.status").isEqualTo("REJECTED");
            assertThat(result).bodyJson().extractingPath("$.data.availableActions").isEqualTo(List.of());
            then(salesOrderCommandService).should().reject(1L,
                    new RejectSalesOrderRequest(0L, RejectReason.OUT_OF_STOCK, "출고 창고 재고 부족"),
                    new SalesUser(10L, "김본사", role, null));
        }

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {"HQ_STAFF", "BRANCH_MANAGER", "BRANCH_STAFF"})
        @DisplayName("반려는 ADMIN, HQ_MANAGER가 아니면 403이고 서비스를 부르지 않는다")
        void deniesReject(String role) {
            assertErrorCode(post(SalesTestTokens.bearer(20L, "사용자", role, 2L), "reject", REJECT_BODY),
                    HttpStatus.FORBIDDEN, "ACCESS_DENIED");
            then(salesOrderCommandService).shouldHaveNoInteractions();
        }

        @Test
        @DisplayName("취소는 200과 취소된 발주 요약을 돌려준다")
        void cancels() {
            given(salesOrderCommandService.cancel(eq(1L), any(), any())).willReturn(summary(SalesOrderStatus.CANCELED));

            MvcTestResult result = post(branchStaff(), "cancel", CANCEL_BODY);

            assertThat(result).hasStatusOk();
            assertThat(result).bodyJson().extractingPath("$.data.status").isEqualTo("CANCELED");
            then(salesOrderCommandService).should().cancel(1L,
                    new CancelSalesOrderRequest(0L, CancelReason.BRANCH_WITHDRAWN, null),
                    new SalesUser(20L, "이지점", "BRANCH_STAFF", 2L));
        }

        @Test
        @DisplayName("서비스가 권한 없음으로 판단하면 403 ACCESS_DENIED (HQ_STAFF, 다른 직원 요청)")
        void respondsAccessDeniedFromService() {
            given(salesOrderCommandService.cancel(any(), any(), any()))
                    .willThrow(new AccessDeniedException("권한 없음"));

            assertErrorCode(post(SalesTestTokens.bearer(11L, "정본사", "HQ_STAFF", null), "cancel", CANCEL_BODY),
                    HttpStatus.FORBIDDEN, "ACCESS_DENIED");
        }

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {
                "{\"version\":0,\"reasonCode\":\"WRONG\"}",
                "{\"version\":0}",
                "{\"reasonCode\":\"OUT_OF_STOCK\"}"})
        @DisplayName("사유 코드가 없거나 잘못됐거나 version이 없으면 400 INVALID_INPUT_VALUE")
        void rejectsInvalidBody(String body) {
            assertErrorCode(post(SalesTestTokens.bearer(10L, "김본사", "HQ_MANAGER", null), "reject", body),
                    HttpStatus.BAD_REQUEST, "INVALID_INPUT_VALUE");
            then(salesOrderCommandService).shouldHaveNoInteractions();
        }

        @Test
        @DisplayName("반려 사유 코드를 취소에 쓰면 400 INVALID_INPUT_VALUE")
        void rejectsReasonOfOtherAction() {
            assertErrorCode(post(branchStaff(), "cancel", "{\"version\":0,\"reasonCode\":\"OUT_OF_STOCK\"}"),
                    HttpStatus.BAD_REQUEST, "INVALID_INPUT_VALUE");
        }

        @Test
        @DisplayName("사유 OTHER에 메모가 없으면 400 MEMO_REQUIRED")
        void respondsMemoRequired() {
            given(salesOrderCommandService.cancel(any(), any(), any()))
                    .willThrow(new SalesException(SalesErrorCode.MEMO_REQUIRED));

            assertErrorCode(post(branchStaff(), "cancel", "{\"version\":0,\"reasonCode\":\"OTHER\"}"),
                    HttpStatus.BAD_REQUEST, "MEMO_REQUIRED");
        }

        @Test
        @DisplayName("상태 오류와 버전 충돌은 409")
        void respondsConflicts() {
            given(salesOrderCommandService.cancel(any(), any(), any()))
                    .willThrow(new SalesException(SalesErrorCode.INVALID_STATUS))
                    .willThrow(new SalesException(SalesErrorCode.VERSION_CONFLICT));

            assertErrorCode(post(branchStaff(), "cancel", CANCEL_BODY), HttpStatus.CONFLICT, "INVALID_STATUS");
            assertErrorCode(post(branchStaff(), "cancel", CANCEL_BODY), HttpStatus.CONFLICT, "VERSION_CONFLICT");
        }

        @Test
        @DisplayName("토큰이 없으면 401 UNAUTHORIZED")
        void rejectsWithoutToken() {
            assertErrorCode(post(null, "reject", REJECT_BODY), HttpStatus.UNAUTHORIZED, "UNAUTHORIZED");
            assertErrorCode(post(null, "cancel", CANCEL_BODY), HttpStatus.UNAUTHORIZED, "UNAUTHORIZED");
        }
    }

    @Nested
    @DisplayName("SO-05 승인, SO-08 도착 확인")
    class StockTransition {

        private static final String APPROVE_BODY = """
                {"version":0}
                """;
        private static final String RECEIVE_BODY = """
                {"version":1,"arrivalDate":"2026-12-14","arrivalMemo":" 포장 일부 파손 "}
                """;

        private MvcTestResult post(String authorization, String action, String body) {
            MockMvcTester.MockMvcRequestBuilder request = mvc.post().uri(BASE_PATH + "/1/" + action)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(body);
            if (authorization != null) {
                request.header(HttpHeaders.AUTHORIZATION, authorization);
            }
            return request.exchange();
        }

        private static SalesOrderSummary summary(SalesOrderStatus status) {
            return SalesOrderSummary.from(SalesOrderFixture.inStatus(status),
                    new SalesUser(10L, "김본사", "HQ_MANAGER", null), LocalDate.of(2026, 12, 14));
        }

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {"ADMIN", "HQ_MANAGER"})
        @DisplayName("승인은 200과 승인된 발주 요약을 돌려주고 본문과 토큰 사용자를 넘긴다")
        void approves(String role) {
            given(salesOrderStockTransition.approve(eq(1L), any(), any()))
                    .willReturn(summary(SalesOrderStatus.APPROVED));

            MvcTestResult result = post(SalesTestTokens.bearer(10L, "김본사", role, null), "approve", APPROVE_BODY);

            assertThat(result).hasStatusOk();
            assertThat(result).bodyJson().extractingPath("$.data.status").isEqualTo("APPROVED");
            then(salesOrderStockTransition).should().approve(1L, new ApproveSalesOrderRequest(0L),
                    new SalesUser(10L, "김본사", role, null));
        }

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {"HQ_STAFF", "BRANCH_MANAGER", "BRANCH_STAFF"})
        @DisplayName("승인은 ADMIN, HQ_MANAGER가 아니면 403이고 서비스를 부르지 않는다")
        void deniesApprove(String role) {
            assertErrorCode(post(SalesTestTokens.bearer(20L, "사용자", role, 2L), "approve", APPROVE_BODY),
                    HttpStatus.FORBIDDEN, "ACCESS_DENIED");
            then(salesOrderStockTransition).shouldHaveNoInteractions();
        }

        @Test
        @DisplayName("재고 부족이면 409 INSUFFICIENT_STOCK과 라인별 errors")
        void respondsInsufficientStockWithErrors() {
            given(salesOrderStockTransition.approve(any(), any(), any()))
                    .willThrow(new InsufficientStockException(
                            List.of(new FieldErrorResponse("lines[1].quantity", "현재고 2, 요청 3"))));

            MvcTestResult result = post(SalesTestTokens.bearer(10L, "김본사", "HQ_MANAGER", null), "approve", APPROVE_BODY);

            assertErrorCode(result, HttpStatus.CONFLICT, "INSUFFICIENT_STOCK");
            assertThat(result).bodyJson().extractingPath("$.errors[0].field").isEqualTo("lines[1].quantity");
            assertThat(result).bodyJson().extractingPath("$.errors[0].reason").isEqualTo("현재고 2, 요청 3");
        }

        @Test
        @DisplayName("승인 결과가 아직 처리 중이면 202")
        void respondsAcceptedWhileApproving() {
            given(salesOrderStockTransition.approve(any(), any(), any()))
                    .willReturn(summary(SalesOrderStatus.APPROVING));

            assertAccepted(post(SalesTestTokens.bearer(10L, "김본사", "HQ_MANAGER", null), "approve", APPROVE_BODY),
                    "APPROVING");
        }

        @Test
        @DisplayName("도착 확인 결과가 아직 처리 중이면 202")
        void respondsAcceptedWhileReceiving() {
            given(salesOrderStockTransition.receive(any(), any(), any()))
                    .willReturn(summary(SalesOrderStatus.RECEIVING));

            assertAccepted(post(branchStaff(), "receive", RECEIVE_BODY), "RECEIVING");
        }

        private static void assertAccepted(MvcTestResult result, String status) {
            assertThat(result).hasStatus(HttpStatus.ACCEPTED);
            assertThat(result).bodyJson().extractingPath("$.status").isEqualTo(202);
            assertThat(result).bodyJson().extractingPath("$.data.status").isEqualTo(status);
        }

        @Test
        @DisplayName("재고 반영 실패는 503 INVENTORY_SERVICE_UNAVAILABLE")
        void respondsStockServiceUnavailable() {
            given(salesOrderStockTransition.approve(any(), any(), any()))
                    .willThrow(new SalesException(SalesErrorCode.STOCK_SERVICE_UNAVAILABLE));

            assertErrorCode(post(SalesTestTokens.bearer(10L, "김본사", "HQ_MANAGER", null), "approve", APPROVE_BODY),
                    HttpStatus.SERVICE_UNAVAILABLE, "INVENTORY_SERVICE_UNAVAILABLE");
        }

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {"BRANCH_MANAGER", "BRANCH_STAFF"})
        @DisplayName("도착 확인은 200이고 메모 공백을 정리한 본문과 토큰 사용자를 넘긴다")
        void receives(String role) {
            given(salesOrderStockTransition.receive(eq(1L), any(), any()))
                    .willReturn(summary(SalesOrderStatus.RECEIVED));

            MvcTestResult result = post(SalesTestTokens.bearer(20L, "이지점", role, 2L), "receive", RECEIVE_BODY);

            assertThat(result).hasStatusOk();
            assertThat(result).bodyJson().extractingPath("$.data.status").isEqualTo("RECEIVED");
            then(salesOrderStockTransition).should().receive(1L,
                    new ReceiveSalesOrderRequest(1L, LocalDate.of(2026, 12, 14), "포장 일부 파손"),
                    new SalesUser(20L, "이지점", role, 2L));
        }

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {"ADMIN", "HQ_MANAGER", "HQ_STAFF"})
        @DisplayName("도착 확인은 지점 역할이 아니면 403")
        void deniesReceive(String role) {
            assertErrorCode(post(SalesTestTokens.bearer(10L, "본사", role, null), "receive", RECEIVE_BODY),
                    HttpStatus.FORBIDDEN, "ACCESS_DENIED");
            then(salesOrderStockTransition).shouldHaveNoInteractions();
        }

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {
                "{\"arrivalDate\":\"2026-12-14\"}",
                "{\"version\":1}",
                "{\"version\":1,\"arrivalDate\":\"2026-13-01\"}"})
        @DisplayName("도착 확인 본문에 version이나 도착일이 없거나 날짜 형식이 틀리면 400 INVALID_INPUT_VALUE")
        void rejectsInvalidReceiveBody(String body) {
            assertErrorCode(post(branchStaff(), "receive", body), HttpStatus.BAD_REQUEST, "INVALID_INPUT_VALUE");
            then(salesOrderStockTransition).shouldHaveNoInteractions();
        }

        @Test
        @DisplayName("승인 본문에 version이 없으면 400 INVALID_INPUT_VALUE")
        void rejectsApproveWithoutVersion() {
            assertErrorCode(post(SalesTestTokens.bearer(10L, "김본사", "HQ_MANAGER", null), "approve", "{}"),
                    HttpStatus.BAD_REQUEST, "INVALID_INPUT_VALUE");
        }

        @Test
        @DisplayName("도착일 범위 오류는 400 INVALID_ARRIVAL_DATE, 상태와 버전 오류는 409")
        void respondsBusinessErrors() {
            given(salesOrderStockTransition.receive(any(), any(), any()))
                    .willThrow(new SalesException(SalesErrorCode.ARRIVAL_DATE_OUT_OF_RANGE))
                    .willThrow(new SalesException(SalesErrorCode.INVALID_STATUS))
                    .willThrow(new SalesException(SalesErrorCode.VERSION_CONFLICT));

            assertErrorCode(post(branchStaff(), "receive", RECEIVE_BODY), HttpStatus.BAD_REQUEST, "INVALID_ARRIVAL_DATE");
            assertErrorCode(post(branchStaff(), "receive", RECEIVE_BODY), HttpStatus.CONFLICT, "INVALID_STATUS");
            assertErrorCode(post(branchStaff(), "receive", RECEIVE_BODY), HttpStatus.CONFLICT, "VERSION_CONFLICT");
        }

        @Test
        @DisplayName("토큰이 없으면 401")
        void rejectsWithoutToken() {
            assertErrorCode(post(null, "approve", APPROVE_BODY), HttpStatus.UNAUTHORIZED, "UNAUTHORIZED");
            assertErrorCode(post(null, "receive", RECEIVE_BODY), HttpStatus.UNAUTHORIZED, "UNAUTHORIZED");
        }
    }
}
