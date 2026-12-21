package com.preber.erpsales.salesorder.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.then;

import com.preber.erpcommon.testsupport.container.EnablePostgresTestContainer;
import com.preber.erpsales.global.exception.SalesExceptionHandler;
import com.preber.erpsales.global.security.SalesTestTokens;
import com.preber.erpsales.salesorder.domain.Actor;
import com.preber.erpsales.salesorder.domain.SalesOrder;
import com.preber.erpsales.salesorder.domain.SalesOrderLineDraft;
import com.preber.erpsales.salesorder.domain.Urgency;
import com.preber.erpsales.salesorder.domain.repository.SalesOrderRepository;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * 발주 반려(SO-06), 요청 취소(SO-07)를 실제 DB(Testcontainers PostgreSQL), 실제 보안 필터, 실제 서명 토큰으로 확인하는 통합 테스트
 * 단위 테스트로는 볼 수 없는 것: 커밋된 상태와 이력, version 증가, 실패 시 롤백, 커밋 시점 낙관적 락 충돌, 조회 API 반영
 * 지금은 서울 2026-12-16 12:00. 강남 = 102, 잠실 = 103
 */
@ActiveProfiles("test")
@EnablePostgresTestContainer
@SpringBootTest
@AutoConfigureMockMvc
class SalesOrderDecisionApiIntegrationTest {

    private static final String BASE_PATH = "/api/v1/sales-orders";
    private static final Instant NOW = Instant.parse("2026-12-16T03:00:00Z");
    private static final Long GANGNAM = 102L;
    private static final Long JAMSIL = 103L;
    private static final Actor GANGNAM_STAFF = new Actor(20L, "이지점", "BRANCH_STAFF");
    private static final Actor JAMSIL_STAFF = new Actor(30L, "최잠실", "BRANCH_STAFF");
    private static final String REJECT_BODY = """
            {"version":0,"reasonCode":"OUT_OF_STOCK","memo":"출고 창고 재고 부족"}
            """;
    private static final String CANCEL_BODY = """
            {"version":0,"reasonCode":"BRANCH_WITHDRAWN"}
            """;

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private SalesOrderRepository salesOrderRepository;

    // 커밋 시점 충돌 경로가 실제로 낙관적 락 예외 처리로 응답했는지 확인하는 용도
    @MockitoSpyBean
    private SalesExceptionHandler salesExceptionHandler;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @TestBean
    private Clock clock;

    private int sequence;

    private static final HookClock CLOCK = new HookClock();

    static Clock clock() {
        return CLOCK;
    }

    @AfterEach
    void tearDown() {
        CLOCK.hook = null;
        jdbcTemplate.update("DELETE FROM sales_order_histories");
        jdbcTemplate.update("DELETE FROM sales_order_lines");
        jdbcTemplate.update("DELETE FROM sales_orders");
    }

    // 요청 상태 발주를 저장하고 id를 돌려준다. version은 0
    private Long requestedOrder(Long branchId, Actor requester) {
        sequence++;
        SalesOrder order = SalesOrder.builder()
                .orderNumber("SO-2026-%04d".formatted(sequence))
                .branchWarehouseId(branchId)
                .branchWarehouseName(branchId.equals(GANGNAM) ? "강남 지점" : "잠실 지점")
                .shippingWarehouseId(1L)
                .shippingWarehouseName("서울 창고")
                .desiredArrivalDate(LocalDate.of(2026, 12, 20))
                .requester(requester)
                .requestedAt(Instant.parse("2026-12-14T01:00:00Z"))
                .lines(List.of(new SalesOrderLineDraft(
                        214L, "EN-FLT-001", "오일필터", "EA", new BigDecimal("12000.00"), Urgency.NORMAL, 3L)))
                .build();
        return salesOrderRepository.save(order).getId();
    }

    private static String token(Long userId, String name, String role, Long warehouseId) {
        return SalesTestTokens.bearer(userId, name, role, warehouseId);
    }

    private static String hqManager() {
        return token(10L, "김본사", "HQ_MANAGER", null);
    }

    private static String requester() {
        return token(20L, "이지점", "BRANCH_STAFF", GANGNAM);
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
        return jdbcTemplate.queryForMap("SELECT status, version FROM sales_orders WHERE id = ?", id);
    }

    private List<String> historyActions(Long id) {
        return jdbcTemplate.queryForList(
                "SELECT action FROM sales_order_histories WHERE sales_order_id = ? ORDER BY id", String.class, id);
    }

    private void assertUnchanged(Long id) {
        assertThat(orderRow(id)).containsEntry("status", "REQUESTED").containsEntry("version", 0L);
        assertThat(historyActions(id)).containsExactly("REQUEST");
    }

    @Nested
    @DisplayName("반려")
    class Reject {

        @Test
        @DisplayName("HQ_MANAGER가 반려하면 REJECTED와 version 증가, REJECT 이력이 저장되고 상세와 현황에 반영된다")
        void rejects() {
            Long id = requestedOrder(GANGNAM, GANGNAM_STAFF);

            MvcTestResult result = post(hqManager(), id, "reject", REJECT_BODY);

            assertThat(result).hasStatusOk();
            assertThat(result).bodyJson().extractingPath("$.data.status").isEqualTo("REJECTED");
            assertThat(result).bodyJson().extractingPath("$.data.availableActions").isEqualTo(List.of());

            assertThat(orderRow(id)).containsEntry("status", "REJECTED").containsEntry("version", 1L);
            Map<String, Object> history = jdbcTemplate.queryForMap(
                    "SELECT * FROM sales_order_histories WHERE sales_order_id = ? AND action = 'REJECT'", id);
            assertThat(history)
                    .containsEntry("previous_status", "REQUESTED")
                    .containsEntry("new_status", "REJECTED")
                    .containsEntry("reason_code", "OUT_OF_STOCK")
                    .containsEntry("memo", "출고 창고 재고 부족")
                    .containsEntry("actor_user_id", 10L)
                    .containsEntry("actor_name", "김본사")
                    .containsEntry("actor_role", "HQ_MANAGER");
            assertThat(((Timestamp) history.get("created_at")).toInstant()).isEqualTo(NOW);

            MvcTestResult detail = get(requester(), "/" + id);
            assertThat(detail).bodyJson().extractingPath("$.data.status").isEqualTo("REJECTED");
            assertThat(detail).bodyJson().extractingPath("$.data.version").isEqualTo(1);
            assertThat(detail).bodyJson().extractingPath("$.data.histories[1].reasonCode").isEqualTo("OUT_OF_STOCK");
            assertThat(detail).bodyJson().extractingPath("$.data.histories[1].createdAt")
                    .isEqualTo("2026-12-16T12:00:00+09:00");
            assertThat(get(requester(), "/overview")).bodyJson()
                    .extractingPath("$.data.rejectedOrCanceledCount").isEqualTo(1);
        }

        @Test
        @DisplayName("HQ_STAFF, BRANCH_MANAGER는 403이고 아무것도 바뀌지 않는다")
        void deniesOtherRoles() {
            Long id = requestedOrder(GANGNAM, GANGNAM_STAFF);

            assertErrorCode(post(token(11L, "정본사", "HQ_STAFF", null), id, "reject", REJECT_BODY),
                    HttpStatus.FORBIDDEN, "ACCESS_DENIED");
            assertErrorCode(post(token(21L, "박지점", "BRANCH_MANAGER", GANGNAM), id, "reject", REJECT_BODY),
                    HttpStatus.FORBIDDEN, "ACCESS_DENIED");
            assertUnchanged(id);
        }
    }

    @Nested
    @DisplayName("취소")
    class Cancel {

        @Test
        @DisplayName("본인이 요청한 발주는 BRANCH_STAFF가 취소한다")
        void requesterCancels() {
            Long id = requestedOrder(GANGNAM, GANGNAM_STAFF);

            MvcTestResult result = post(requester(), id, "cancel", """
                    {"version":0,"reasonCode":"OTHER","memo":"다른 경로로 조달"}
                    """);

            assertThat(result).hasStatusOk();
            assertThat(result).bodyJson().extractingPath("$.data.status").isEqualTo("CANCELED");
            assertThat(orderRow(id)).containsEntry("status", "CANCELED").containsEntry("version", 1L);
            assertThat(jdbcTemplate.queryForMap(
                    "SELECT reason_code, memo, actor_user_id FROM sales_order_histories "
                            + "WHERE sales_order_id = ? AND action = 'CANCEL'", id))
                    .containsEntry("reason_code", "OTHER")
                    .containsEntry("memo", "다른 경로로 조달")
                    .containsEntry("actor_user_id", 20L);
        }

        @Test
        @DisplayName("같은 지점 BRANCH_MANAGER는 다른 직원이 요청한 발주도 취소한다")
        void branchManagerCancels() {
            Long id = requestedOrder(GANGNAM, GANGNAM_STAFF);

            assertThat(post(token(21L, "박지점", "BRANCH_MANAGER", GANGNAM), id, "cancel", CANCEL_BODY))
                    .hasStatusOk();
            assertThat(orderRow(id)).containsEntry("status", "CANCELED");
        }

        @Test
        @DisplayName("같은 지점 다른 BRANCH_STAFF와 HQ_STAFF는 403, 다른 지점 BRANCH_MANAGER는 404이고 아무것도 바뀌지 않는다")
        void deniesOrHides() {
            Long id = requestedOrder(GANGNAM, GANGNAM_STAFF);

            assertErrorCode(post(token(22L, "다른직원", "BRANCH_STAFF", GANGNAM), id, "cancel", CANCEL_BODY),
                    HttpStatus.FORBIDDEN, "ACCESS_DENIED");
            assertErrorCode(post(token(11L, "정본사", "HQ_STAFF", null), id, "cancel", CANCEL_BODY),
                    HttpStatus.FORBIDDEN, "ACCESS_DENIED");
            assertErrorCode(post(token(31L, "최잠실", "BRANCH_MANAGER", JAMSIL), id, "cancel", CANCEL_BODY),
                    HttpStatus.NOT_FOUND, "SALES_ORDER_NOT_FOUND");
            assertUnchanged(id);
        }
    }

    @Nested
    @DisplayName("상태, 버전, 입력 오류")
    class Errors {

        @Test
        @DisplayName("이미 반려된 발주를 최신 version으로 취소하면 409 INVALID_STATUS이고 이력은 그대로")
        void rejectsInvalidStatus() {
            Long id = requestedOrder(GANGNAM, GANGNAM_STAFF);
            assertThat(post(hqManager(), id, "reject", REJECT_BODY)).hasStatusOk();

            assertErrorCode(post(requester(), id, "cancel", """
                    {"version":1,"reasonCode":"BRANCH_WITHDRAWN"}
                    """), HttpStatus.CONFLICT, "INVALID_STATUS");
            assertThat(orderRow(id)).containsEntry("status", "REJECTED").containsEntry("version", 1L);
            assertThat(historyActions(id)).containsExactly("REQUEST", "REJECT");
        }

        @Test
        @DisplayName("오래된 version으로 요청하면 409 VERSION_CONFLICT이고 이력은 그대로")
        void rejectsStaleVersion() {
            Long id = requestedOrder(GANGNAM, GANGNAM_STAFF);
            assertThat(post(hqManager(), id, "reject", REJECT_BODY)).hasStatusOk();

            assertErrorCode(post(requester(), id, "cancel", CANCEL_BODY), HttpStatus.CONFLICT, "VERSION_CONFLICT");
            assertThat(historyActions(id)).containsExactly("REQUEST", "REJECT");
        }

        @Test
        @DisplayName("사유 OTHER에 메모가 없으면 400 MEMO_REQUIRED, 잘못된 사유 코드는 400 INVALID_INPUT_VALUE")
        void rejectsInvalidInput() {
            Long id = requestedOrder(GANGNAM, GANGNAM_STAFF);

            assertErrorCode(post(hqManager(), id, "reject", """
                    {"version":0,"reasonCode":"OTHER","memo":"  "}
                    """), HttpStatus.BAD_REQUEST, "MEMO_REQUIRED");
            assertErrorCode(post(requester(), id, "cancel", """
                    {"version":0,"reasonCode":"OUT_OF_STOCK"}
                    """), HttpStatus.BAD_REQUEST, "INVALID_INPUT_VALUE");
            assertUnchanged(id);
        }

        @Test
        @DisplayName("토큰이 없으면 401")
        void rejectsWithoutToken() {
            Long id = requestedOrder(GANGNAM, GANGNAM_STAFF);

            assertErrorCode(post(null, id, "reject", REJECT_BODY), HttpStatus.UNAUTHORIZED, "UNAUTHORIZED");
            assertErrorCode(post(null, id, "cancel", CANCEL_BODY), HttpStatus.UNAUTHORIZED, "UNAUTHORIZED");
            assertUnchanged(id);
        }
    }

    @Nested
    @DisplayName("동시 변경")
    class Concurrency {

        /**
         * 요청 version 검사를 통과한 뒤 커밋 전에 다른 트랜잭션이 먼저 바꾼 상황을 확실하게 만든다.
         * 서비스는 버전 검사를 마친 다음 clock.instant()로 실행 시각을 읽는다. 그 순간 다른 스레드(별도 트랜잭션)가
         * 같은 발주의 version을 올리고 커밋하면, 반려의 UPDATE ... WHERE version = 0 이 0건이 되어 커밋 시점 충돌이 난다.
         */
        @Test
        @DisplayName("요청 version 검사를 통과했어도 커밋 전에 다른 트랜잭션이 바꿨으면 409 VERSION_CONFLICT이고 반려는 저장되지 않는다")
        void respondsVersionConflictOnCommit() {
            Long id = requestedOrder(GANGNAM, GANGNAM_STAFF);
            CLOCK.hook = () -> runInOtherTransaction(
                    () -> jdbcTemplate.update("UPDATE sales_orders SET version = version + 1 WHERE id = ?", id));

            assertErrorCode(post(hqManager(), id, "reject", REJECT_BODY), HttpStatus.CONFLICT, "VERSION_CONFLICT");

            then(salesExceptionHandler).should().handleOptimisticLock(any());
            assertThat(orderRow(id)).containsEntry("status", "REQUESTED").containsEntry("version", 1L);
            assertThat(historyActions(id)).containsExactly("REQUEST");
        }

        @Test
        @DisplayName("같은 발주에 반려와 본인 취소를 동시에 보내면 하나만 성공하고 다른 하나는 409")
        void allowsOnlyOneOfConcurrentDecisions() throws Exception {
            Long id = requestedOrder(GANGNAM, GANGNAM_STAFF);
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch start = new CountDownLatch(1);
            ExecutorService executor = Executors.newFixedThreadPool(2);
            List<Future<MvcTestResult>> futures = new ArrayList<>();
            try {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    return post(hqManager(), id, "reject", REJECT_BODY);
                }));
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    return post(requester(), id, "cancel", CANCEL_BODY);
                }));
                ready.await(5, TimeUnit.SECONDS);
                start.countDown();

                MvcTestResult reject = futures.get(0).get(10, TimeUnit.SECONDS);
                MvcTestResult cancel = futures.get(1).get(10, TimeUnit.SECONDS);
                int rejectStatus = reject.getResponse().getStatus();
                int cancelStatus = cancel.getResponse().getStatus();

                assertThat(List.of(rejectStatus, cancelStatus)).containsExactlyInAnyOrder(200, 409);
                MvcTestResult loser = rejectStatus == 409 ? reject : cancel;
                assertThat(loser).bodyJson().extractingPath("$.code").isIn("VERSION_CONFLICT", "INVALID_STATUS");

                String winnerStatus = rejectStatus == 200 ? "REJECTED" : "CANCELED";
                String winnerAction = rejectStatus == 200 ? "REJECT" : "CANCEL";
                assertThat(orderRow(id)).containsEntry("status", winnerStatus).containsEntry("version", 1L);
                assertThat(historyActions(id)).containsExactly("REQUEST", winnerAction);
            } finally {
                executor.shutdownNow();
            }
        }
    }

    private static void runInOtherTransaction(Runnable work) {
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            executor.submit(work).get(5, TimeUnit.SECONDS);
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        } finally {
            executor.shutdownNow();
        }
    }

    /**
     * 고정 시각을 돌려주되, 지정한 동작을 다음 instant() 호출 한 번에 실행하는 시계
     */
    static final class HookClock extends Clock {

        private final Clock fixed = Clock.fixed(NOW, ZoneOffset.UTC);
        private volatile Runnable hook;

        @Override
        public Instant instant() {
            Runnable current = hook;
            hook = null;
            if (current != null) {
                current.run();
            }
            return fixed.instant();
        }

        @Override
        public ZoneId getZone() {
            return fixed.getZone();
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return fixed.withZone(zone);
        }
    }
}
