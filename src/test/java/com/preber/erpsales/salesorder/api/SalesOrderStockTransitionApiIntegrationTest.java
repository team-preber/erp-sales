package com.preber.erpsales.salesorder.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.clearInvocations;

import com.preber.erpcommon.testsupport.container.EnablePostgresTestContainer;
import com.preber.erpsales.global.security.SalesTestTokens;
import com.preber.erpsales.salesorder.domain.Actor;
import com.preber.erpsales.salesorder.domain.SalesOrder;
import com.preber.erpsales.salesorder.domain.SalesOrderLineDraft;
import com.preber.erpsales.salesorder.domain.Urgency;
import com.preber.erpsales.salesorder.domain.repository.SalesOrderRepository;
import com.preber.erpsales.salesorder.infra.inventory.InventoryResponse;
import com.preber.erpsales.salesorder.infra.inventory.SalesOrderStockClient;
import com.preber.erpsales.salesorder.infra.inventory.SalesOrderStockRequest;
import com.preber.erpsales.salesorder.infra.inventory.SalesOrderStockResponse;
import feign.FeignException;
import feign.Request;
import feign.Request.HttpMethod;
import feign.Response;
import feign.RetryableException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * 발주 승인(SO-05), 도착 확인(SO-08)을 실제 DB(Testcontainers PostgreSQL), 실제 보안 필터, 실제 서명 토큰으로 확인하는 통합 테스트
 * Inventory는 Feign 클라이언트(SalesOrderStockClient)만 mock으로 바꾼다. 예외 변환(SalesOrderStockWriter)은 실제 빈을 거친다.
 * 지금은 서울 2026-12-16 12:00. 강남 = 102(출고 창고 1), 잠실 = 103
 */
@ActiveProfiles("test")
@EnablePostgresTestContainer
@SpringBootTest
@AutoConfigureMockMvc
class SalesOrderStockTransitionApiIntegrationTest {

    private static final String BASE_PATH = "/api/v1/sales-orders";
    private static final Instant NOW = Instant.parse("2026-12-16T03:00:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 16);
    private static final Long GANGNAM = 102L;
    private static final Long JAMSIL = 103L;
    private static final Long SHIPPING_WAREHOUSE = 1L;
    private static final Actor GANGNAM_STAFF = new Actor(20L, "이지점", "BRANCH_STAFF");
    private static final String APPROVE_BODY = """
            {"version":0}
            """;
    private static final String RECEIVE_BODY = """
            {"version":1,"arrivalDate":"2026-12-16","arrivalMemo":"포장 일부 파손"}
            """;
    private static final Request FEIGN_REQUEST = Request.create(
            HttpMethod.POST, "/internal/v1/stock-movements/sales-order-shipments", Map.of(), null,
            StandardCharsets.UTF_8, null);

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private SalesOrderRepository salesOrderRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private SalesOrderStockClient salesOrderStockClient;

    @TestBean
    private Clock clock;

    private int sequence;

    static Clock clock() {
        return Clock.fixed(NOW, ZoneOffset.UTC);
    }

    @AfterEach
    void tearDown() {
        jdbcTemplate.update("DELETE FROM sales_order_histories");
        jdbcTemplate.update("DELETE FROM sales_order_lines");
        jdbcTemplate.update("DELETE FROM sales_orders");
    }

    // 강남 지점 요청 상태 발주(라인 2개)를 저장하고 id를 돌려준다. version은 0
    private Long requestedOrder(Long branchId) {
        sequence++;
        SalesOrder order = SalesOrder.builder()
                .orderNumber("SO-2026-%04d".formatted(sequence))
                .branchWarehouseId(branchId)
                .branchWarehouseName(branchId.equals(GANGNAM) ? "강남 지점" : "잠실 지점")
                .shippingWarehouseId(SHIPPING_WAREHOUSE)
                .shippingWarehouseName("서울 창고")
                .desiredArrivalDate(LocalDate.of(2026, 12, 20))
                .requester(GANGNAM_STAFF)
                .requestedAt(Instant.parse("2026-12-14T01:00:00Z"))
                .lines(List.of(
                        new SalesOrderLineDraft(214L, "EN-FLT-001", "오일필터", "EA",
                                new BigDecimal("12000.00"), Urgency.NORMAL, 3L),
                        new SalesOrderLineDraft(215L, "BR-PAD-002", "브레이크 패드", "SET",
                                new BigDecimal("45000.00"), Urgency.URGENT, 2L)))
                .build();
        return salesOrderRepository.save(order).getId();
    }

    // Inventory가 요청한 라인을 그대로 반영했다고 응답한다.
    private static InventoryResponse<SalesOrderStockResponse> applied(SalesOrderStockRequest request, int sign) {
        List<SalesOrderStockResponse.Movement> movements = request.lines().stream()
                .map(line -> new SalesOrderStockResponse.Movement(
                        line.lineNumber(), line.itemId(), sign * line.quantity(), 50L, 50L + sign * line.quantity()))
                .toList();
        return new InventoryResponse<>(200, "OK", new SalesOrderStockResponse(
                request.salesOrderId(), request.orderNumber(), request.warehouseId(), NOW, movements));
    }

    private void givenShipmentApplied() {
        given(salesOrderStockClient.ship(any())).willAnswer(invocation -> applied(invocation.getArgument(0), -1));
    }

    private void givenReceiptApplied() {
        given(salesOrderStockClient.receive(any())).willAnswer(invocation -> applied(invocation.getArgument(0), 1));
    }

    private static FeignException inventoryError(int status, String body) {
        return FeignException.errorStatus("SalesOrderStockClient#ship", Response.builder()
                .status(status)
                .reason("error")
                .request(FEIGN_REQUEST)
                .headers(Map.of())
                .body(body, StandardCharsets.UTF_8)
                .build());
    }

    private static String token(Long userId, String name, String role, Long warehouseId) {
        return SalesTestTokens.bearer(userId, name, role, warehouseId);
    }

    private static String hqManager() {
        return token(10L, "김본사", "HQ_MANAGER", null);
    }

    private static String gangnamStaff() {
        return token(20L, "이지점", "BRANCH_STAFF", GANGNAM);
    }

    private static String gangnamManager() {
        return token(21L, "박지점", "BRANCH_MANAGER", GANGNAM);
    }

    private MvcTestResult post(String authorization, Long id, String action, String body) {
        MockMvcTester.MockMvcRequestBuilder request = mvc.post().uri(BASE_PATH + "/" + id + "/" + action)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
        if (authorization != null) {
            request.header(HttpHeaders.AUTHORIZATION, authorization);
        }
        return request.exchange();
    }

    private MvcTestResult get(String authorization, String path) {
        return mvc.get().uri(BASE_PATH + path).header(HttpHeaders.AUTHORIZATION, authorization).exchange();
    }

    private static void assertErrorCode(MvcTestResult result, HttpStatus status, String code) {
        assertThat(result).hasStatus(status);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo(code);
    }

    private Map<String, Object> orderRow(Long id) {
        return jdbcTemplate.queryForMap("SELECT * FROM sales_orders WHERE id = ?", id);
    }

    private List<String> historyActions(Long id) {
        return jdbcTemplate.queryForList(
                "SELECT action FROM sales_order_histories WHERE sales_order_id = ? ORDER BY id", String.class, id);
    }

    private void assertState(Long id, String status, long version, String... actions) {
        assertThat(orderRow(id)).containsEntry("status", status).containsEntry("version", version);
        assertThat(historyActions(id)).containsExactly(actions);
    }

    private void assertNoInventoryCall() {
        then(salesOrderStockClient).shouldHaveNoInteractions();
    }

    // 승인까지 마친 발주. version 1
    private Long approvedOrder() {
        Long id = requestedOrder(GANGNAM);
        givenShipmentApplied();
        assertThat(post(hqManager(), id, "approve", APPROVE_BODY)).hasStatusOk();
        clearInvocations(salesOrderStockClient);
        return id;
    }

    private static List<SalesOrderStockRequest.Line> expectedLines() {
        return List.of(new SalesOrderStockRequest.Line(1, 214L, 3L), new SalesOrderStockRequest.Line(2, 215L, 2L));
    }

    @Nested
    @DisplayName("성공")
    class Success {

        @Test
        @DisplayName("승인하면 출고 창고에서 전체 라인을 출고 요청하고 APPROVED, 승인자와 시각, APPROVE 이력이 저장된다")
        void approves() {
            Long id = requestedOrder(GANGNAM);
            givenShipmentApplied();

            MvcTestResult result = post(hqManager(), id, "approve", APPROVE_BODY);

            assertThat(result).hasStatusOk();
            assertThat(result).bodyJson().extractingPath("$.data.status").isEqualTo("APPROVED");
            ArgumentCaptor<SalesOrderStockRequest> request = ArgumentCaptor.forClass(SalesOrderStockRequest.class);
            then(salesOrderStockClient).should().ship(request.capture());
            assertThat(request.getValue()).isEqualTo(new SalesOrderStockRequest(
                    id, "SO-2026-%04d".formatted(sequence), SHIPPING_WAREHOUSE, 10L, null, expectedLines()));

            assertState(id, "APPROVED", 1L, "REQUEST", "APPROVE");
            Map<String, Object> row = orderRow(id);
            assertThat(row).containsEntry("approved_by_user_id", 10L).containsEntry("approved_by_name", "김본사");
            assertThat(((Timestamp) row.get("approved_at")).toInstant()).isEqualTo(NOW);
            assertThat(jdbcTemplate.queryForMap(
                    "SELECT actor_user_id, actor_role FROM sales_order_histories WHERE sales_order_id = ? AND action = 'APPROVE'",
                    id)).containsEntry("actor_user_id", 10L).containsEntry("actor_role", "HQ_MANAGER");
        }

        @Test
        @DisplayName("도착 확인하면 지점 창고로 입고 요청하고 RECEIVED, 도착일, 메모, 확인자, RECEIVE 이력이 저장된다")
        void receives() {
            Long id = approvedOrder();
            givenReceiptApplied();

            MvcTestResult result = post(gangnamManager(), id, "receive", RECEIVE_BODY);

            assertThat(result).hasStatusOk();
            assertThat(result).bodyJson().extractingPath("$.data.status").isEqualTo("RECEIVED");
            ArgumentCaptor<SalesOrderStockRequest> request = ArgumentCaptor.forClass(SalesOrderStockRequest.class);
            then(salesOrderStockClient).should().receive(request.capture());
            assertThat(request.getValue()).isEqualTo(new SalesOrderStockRequest(
                    id, "SO-2026-%04d".formatted(sequence), GANGNAM, 21L, "포장 일부 파손", expectedLines()));

            assertState(id, "RECEIVED", 2L, "REQUEST", "APPROVE", "RECEIVE");
            Map<String, Object> row = orderRow(id);
            assertThat(((Date) row.get("arrival_date")).toLocalDate()).isEqualTo(TODAY);
            assertThat(row).containsEntry("arrival_memo", "포장 일부 파손")
                    .containsEntry("received_by_user_id", 21L)
                    .containsEntry("received_by_name", "박지점");
            assertThat(((Timestamp) row.get("received_at")).toInstant()).isEqualTo(NOW);
        }

        @Test
        @DisplayName("요청부터 승인, 도착 확인까지 이어서 처리하면 상세와 현황에 단계마다 반영된다")
        void flowsFromRequestToReceipt() {
            Long id = requestedOrder(GANGNAM);
            givenShipmentApplied();
            givenReceiptApplied();
            assertThat(get(gangnamStaff(), "/overview")).bodyJson()
                    .extractingPath("$.data.requestedCount").isEqualTo(1);

            assertThat(post(hqManager(), id, "approve", APPROVE_BODY)).hasStatusOk();
            MvcTestResult approved = get(gangnamStaff(), "/" + id);
            assertThat(approved).bodyJson().extractingPath("$.data.status").isEqualTo("APPROVED");
            assertThat(approved).bodyJson().extractingPath("$.data.approvedByName").isEqualTo("김본사");
            assertThat(approved).bodyJson().extractingPath("$.data.version").isEqualTo(1);
            assertThat(approved).bodyJson().extractingPath("$.data.availableActions").isEqualTo(List.of("RECEIVE"));
            MvcTestResult approvedOverview = get(gangnamStaff(), "/overview");
            assertThat(approvedOverview).bodyJson().extractingPath("$.data.requestedCount").isEqualTo(0);
            assertThat(approvedOverview).bodyJson().extractingPath("$.data.approvedCount").isEqualTo(1);

            assertThat(post(gangnamStaff(), id, "receive", RECEIVE_BODY)).hasStatusOk();
            MvcTestResult received = get(gangnamStaff(), "/" + id);
            assertThat(received).bodyJson().extractingPath("$.data.status").isEqualTo("RECEIVED");
            assertThat(received).bodyJson().extractingPath("$.data.arrivalDate").isEqualTo("2026-12-16");
            assertThat(received).bodyJson().extractingPath("$.data.histories[2].action").isEqualTo("RECEIVE");
            assertThat(received).bodyJson().extractingPath("$.data.availableActions").isEqualTo(List.of());
            MvcTestResult receivedOverview = get(gangnamStaff(), "/overview");
            assertThat(receivedOverview).bodyJson().extractingPath("$.data.approvedCount").isEqualTo(0);
            assertThat(receivedOverview).bodyJson().extractingPath("$.data.receivedCount").isEqualTo(1);
        }
    }

    @Nested
    @DisplayName("Inventory 실패")
    class InventoryFailure {

        @Test
        @DisplayName("재고 부족(409 STOCK_INSUFFICIENT)이면 409 INSUFFICIENT_STOCK과 Inventory errors를 그대로 응답하고 발주는 그대로")
        void respondsInsufficientStock() {
            Long id = requestedOrder(GANGNAM);
            given(salesOrderStockClient.ship(any())).willThrow(inventoryError(409, """
                    {"status":409,"code":"STOCK_INSUFFICIENT","message":"재고가 부족합니다.",
                     "errors":[{"field":"lines[1].quantity","reason":"현재고 1, 요청 2"}]}
                    """));

            MvcTestResult result = post(hqManager(), id, "approve", APPROVE_BODY);

            assertErrorCode(result, HttpStatus.CONFLICT, "INSUFFICIENT_STOCK");
            assertThat(result).bodyJson().extractingPath("$.errors[0].field").isEqualTo("lines[1].quantity");
            assertThat(result).bodyJson().extractingPath("$.errors[0].reason").isEqualTo("현재고 1, 요청 2");
            assertState(id, "REQUESTED", 0L, "REQUEST");
        }

        @Test
        @DisplayName("Inventory 500이면 503이고 발주는 그대로, 같은 요청을 다시 보내 Inventory가 성공하면 승인된다")
        void retriesAfterServerError() {
            Long id = requestedOrder(GANGNAM);
            given(salesOrderStockClient.ship(any()))
                    .willThrow(inventoryError(500, "{\"status\":500,\"code\":\"INTERNAL_SERVER_ERROR\"}"))
                    .willAnswer(invocation -> applied(invocation.getArgument(0), -1));

            assertErrorCode(post(hqManager(), id, "approve", APPROVE_BODY),
                    HttpStatus.SERVICE_UNAVAILABLE, "INVENTORY_SERVICE_UNAVAILABLE");
            assertState(id, "REQUESTED", 0L, "REQUEST");

            assertThat(post(hqManager(), id, "approve", APPROVE_BODY)).hasStatusOk();
            assertState(id, "APPROVED", 1L, "REQUEST", "APPROVE");
        }

        @Test
        @DisplayName("Inventory 타임아웃이면 503이고 발주는 그대로, 재시도가 성공하면 도착 확인된다")
        void retriesAfterTimeout() {
            Long id = approvedOrder();
            given(salesOrderStockClient.receive(any()))
                    .willThrow(new RetryableException(-1, "Read timed out", HttpMethod.POST, (Long) null, FEIGN_REQUEST))
                    .willAnswer(invocation -> applied(invocation.getArgument(0), 1));

            assertErrorCode(post(gangnamStaff(), id, "receive", RECEIVE_BODY),
                    HttpStatus.SERVICE_UNAVAILABLE, "INVENTORY_SERVICE_UNAVAILABLE");
            assertState(id, "APPROVED", 1L, "REQUEST", "APPROVE");

            assertThat(post(gangnamStaff(), id, "receive", RECEIVE_BODY)).hasStatusOk();
            assertState(id, "RECEIVED", 2L, "REQUEST", "APPROVE", "RECEIVE");
        }

        /**
         * MVP 한계: 재고 반영(2단계)과 상태 변경(3단계)은 한 트랜잭션이 아니다.
         * Inventory가 출고를 반영하는 사이 지점이 발주를 취소하면, 승인은 409로 끝나지만 출고된 재고는 되돌리지 않는다.
         * 12/15 결정대로 보상하지 않으며, 이 경우 재고는 수동 조정이 필요하다.
         */
        @Test
        @DisplayName("Inventory 출고 중 지점이 취소하면 승인은 409 VERSION_CONFLICT, 발주는 CANCELED로 남고 출고 재고는 되돌리지 않는다(MVP 한계)")
        void leavesShippedStockWhenCanceledDuringShipment() {
            Long id = requestedOrder(GANGNAM);
            given(salesOrderStockClient.ship(any())).willAnswer(invocation -> {
                MvcTestResult cancel = inOtherThread(() -> post(gangnamStaff(), id, "cancel", """
                        {"version":0,"reasonCode":"BRANCH_WITHDRAWN"}
                        """));
                assertThat(cancel).hasStatusOk();
                return applied(invocation.getArgument(0), -1);
            });

            assertErrorCode(post(hqManager(), id, "approve", APPROVE_BODY), HttpStatus.CONFLICT, "VERSION_CONFLICT");

            then(salesOrderStockClient).should().ship(any());
            assertState(id, "CANCELED", 1L, "REQUEST", "CANCEL");
            assertThat(orderRow(id)).containsEntry("approved_by_user_id", null);
        }
    }

    @Nested
    @DisplayName("권한, 상태, 입력")
    class Rejections {

        @Test
        @DisplayName("승인은 HQ_STAFF와 지점 역할이 403이고 Inventory를 부르지 않는다")
        void deniesApprove() {
            Long id = requestedOrder(GANGNAM);

            assertErrorCode(post(token(11L, "정본사", "HQ_STAFF", null), id, "approve", APPROVE_BODY),
                    HttpStatus.FORBIDDEN, "ACCESS_DENIED");
            assertErrorCode(post(gangnamManager(), id, "approve", APPROVE_BODY), HttpStatus.FORBIDDEN, "ACCESS_DENIED");
            assertErrorCode(post(gangnamStaff(), id, "approve", APPROVE_BODY), HttpStatus.FORBIDDEN, "ACCESS_DENIED");
            assertNoInventoryCall();
            assertState(id, "REQUESTED", 0L, "REQUEST");
        }

        @Test
        @DisplayName("도착 확인은 본사 역할이 403, 다른 지점이 404이고 Inventory를 부르지 않는다")
        void deniesOrHidesReceive() {
            Long id = approvedOrder();

            assertErrorCode(post(hqManager(), id, "receive", RECEIVE_BODY), HttpStatus.FORBIDDEN, "ACCESS_DENIED");
            assertErrorCode(post(token(1L, "관리자", "ADMIN", null), id, "receive", RECEIVE_BODY),
                    HttpStatus.FORBIDDEN, "ACCESS_DENIED");
            assertErrorCode(post(token(31L, "최잠실", "BRANCH_MANAGER", JAMSIL), id, "receive", RECEIVE_BODY),
                    HttpStatus.NOT_FOUND, "SALES_ORDER_NOT_FOUND");
            assertNoInventoryCall();
            assertState(id, "APPROVED", 1L, "REQUEST", "APPROVE");
        }

        @Test
        @DisplayName("요청 상태 발주의 도착 확인과 승인된 발주의 재승인은 409 INVALID_STATUS이고 Inventory를 부르지 않는다")
        void rejectsInvalidStatus() {
            Long requested = requestedOrder(GANGNAM);
            Long approved = approvedOrder();

            assertErrorCode(post(gangnamStaff(), requested, "receive", """
                    {"version":0,"arrivalDate":"2026-12-16"}
                    """), HttpStatus.CONFLICT, "INVALID_STATUS");
            assertErrorCode(post(hqManager(), approved, "approve", """
                    {"version":1}
                    """), HttpStatus.CONFLICT, "INVALID_STATUS");
            assertNoInventoryCall();
            assertState(requested, "REQUESTED", 0L, "REQUEST");
            assertState(approved, "APPROVED", 1L, "REQUEST", "APPROVE");
        }

        @Test
        @DisplayName("도착일이 승인일 전이거나 미래면 400 INVALID_ARRIVAL_DATE이고 Inventory를 부르지 않는다")
        void rejectsArrivalDateOutOfRange() {
            Long id = approvedOrder();

            for (String arrivalDate : List.of("2026-12-15", "2026-12-17")) {
                assertErrorCode(post(gangnamStaff(), id, "receive",
                                "{\"version\":1,\"arrivalDate\":\"" + arrivalDate + "\"}"),
                        HttpStatus.BAD_REQUEST, "INVALID_ARRIVAL_DATE");
            }
            assertNoInventoryCall();
            assertState(id, "APPROVED", 1L, "REQUEST", "APPROVE");
        }

        @Test
        @DisplayName("토큰이 없으면 401")
        void rejectsWithoutToken() {
            Long id = requestedOrder(GANGNAM);

            assertErrorCode(post(null, id, "approve", APPROVE_BODY), HttpStatus.UNAUTHORIZED, "UNAUTHORIZED");
            assertErrorCode(post(null, id, "receive", RECEIVE_BODY), HttpStatus.UNAUTHORIZED, "UNAUTHORIZED");
            assertNoInventoryCall();
        }
    }

    private static <T> T inOtherThread(Callable<T> work) throws Exception {
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            return executor.submit(work).get(10, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }
    }
}
