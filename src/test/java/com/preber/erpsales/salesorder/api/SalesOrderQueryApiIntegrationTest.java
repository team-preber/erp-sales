package com.preber.erpsales.salesorder.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.preber.erpcommon.testsupport.container.EnablePostgresTestContainer;
import com.preber.erpsales.global.security.SalesTestTokens;
import com.preber.erpsales.global.time.BusinessTime;
import com.preber.erpsales.salesorder.domain.Actor;
import com.preber.erpsales.salesorder.domain.SalesOrder;
import com.preber.erpsales.salesorder.domain.SalesOrderLineDraft;
import com.preber.erpsales.salesorder.domain.Urgency;
import com.preber.erpsales.salesorder.domain.repository.SalesOrderRepository;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 발주 조회(SO-01 목록, SO-02 현황, SO-03 상세)를 실제 DB(Testcontainers PostgreSQL), 실제 보안 필터, 실제 서명 토큰으로 확인하는 통합 테스트
 * 단위 테스트로는 볼 수 없는 것: 토큰에서 지점 범위까지 이어지는 흐름, 실제 쿼리 결과와 응답 직렬화의 일치
 *
 * 지금은 서울 2026-12-16 12:00. 발주 6건 (강남 = 102, 잠실 = 103)
 * - A1: 강남, 이지점 요청 12-10, 희망 12-20, 2행(오일필터 3 x 12000, 브레이크 패드 2 x 45000 긴급), REQUESTED
 * - A2: 강남, 박지점 요청 12-01, 희망 12-05, APPROVED (지연)
 * - A3: 강남, 이지점 요청 11-20, 희망 11-25, 11-21 승인, 11-24 도착 확인, RECEIVED (저장 뒤 변경해 version 1)
 * - A4: 강남, 이지점 요청 12-05, 12-06 반려, REJECTED
 * - B1: 잠실, 최잠실 요청 12-12, 희망 12-18, REQUESTED
 * - B2: 잠실, 최잠실 요청 12-03, 12-04 취소, CANCELED
 */
@ActiveProfiles("test")
@EnablePostgresTestContainer
@SpringBootTest
@AutoConfigureMockMvc
class SalesOrderQueryApiIntegrationTest {

    private static final String BASE_PATH = "/api/v1/sales-orders";
    private static final Instant NOW = Instant.parse("2026-12-16T03:00:00Z");
    private static final Long GANGNAM = 102L;
    private static final Long JAMSIL = 103L;
    private static final Actor GANGNAM_STAFF = new Actor(20L, "이지점", "BRANCH_STAFF");
    private static final Actor GANGNAM_MANAGER = new Actor(21L, "박지점", "BRANCH_MANAGER");
    private static final Actor JAMSIL_STAFF = new Actor(30L, "최잠실", "BRANCH_STAFF");
    private static final Actor HQ_MANAGER = new Actor(10L, "김본사", "HQ_MANAGER");

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private SalesOrderRepository salesOrderRepository;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @TestBean
    private Clock clock;

    private Long a1;
    private Long a3;
    private Long b1;
    private int sequence;

    static Clock clock() {
        return Clock.fixed(NOW, ZoneOffset.UTC);
    }

    // 서울 날짜 10:00
    private static Instant seoul(int month, int day) {
        return BusinessTime.startOf(LocalDate.of(2026, month, day)).plusSeconds(10 * 3600L);
    }

    private static SalesOrderLineDraft line(Long itemId, String sku, String name, String price, Urgency urgency,
            long quantity) {
        return new SalesOrderLineDraft(itemId, sku, name, "EA", new BigDecimal(price), urgency, quantity);
    }

    private SalesOrder order(Long branchId, Actor requester, Instant requestedAt, LocalDate desired,
            List<SalesOrderLineDraft> lines) {
        sequence++;
        return SalesOrder.builder()
                .orderNumber("SO-2026-%04d".formatted(sequence))
                .branchWarehouseId(branchId)
                .branchWarehouseName(branchId.equals(GANGNAM) ? "강남 지점" : "잠실 지점")
                .shippingWarehouseId(1L)
                .shippingWarehouseName("서울 창고")
                .desiredArrivalDate(desired)
                .requestMemo("요청 메모")
                .requester(requester)
                .requestedAt(requestedAt)
                .lines(lines)
                .build();
    }

    private SalesOrder simpleOrder(Long branchId, Actor requester, Instant requestedAt, LocalDate desired) {
        return order(branchId, requester, requestedAt, desired,
                List.of(line(214L, "EN-FLT-001", "오일필터", "12000.00", Urgency.NORMAL, 1L)));
    }

    @BeforeEach
    void setUp() {
        a1 = salesOrderRepository.save(order(GANGNAM, GANGNAM_STAFF, seoul(12, 10), LocalDate.of(2026, 12, 20),
                List.of(line(214L, "EN-FLT-001", "오일필터", "12000.00", Urgency.NORMAL, 3L),
                        line(215L, "BR-PAD-002", "브레이크 패드", "45000.00", Urgency.URGENT, 2L)))).getId();

        SalesOrder a2 = simpleOrder(GANGNAM, GANGNAM_MANAGER, seoul(12, 1), LocalDate.of(2026, 12, 5));
        a2.approve(HQ_MANAGER, seoul(12, 2));
        salesOrderRepository.save(a2);

        // 등록 뒤 다른 트랜잭션에서 승인과 도착 확인을 해 UPDATE로 version이 오른다.
        a3 = salesOrderRepository.save(
                simpleOrder(GANGNAM, GANGNAM_STAFF, seoul(11, 20), LocalDate.of(2026, 11, 25))).getId();
        transactionTemplate.executeWithoutResult(status -> {
            SalesOrder order = salesOrderRepository.findById(a3).orElseThrow();
            order.approve(HQ_MANAGER, seoul(11, 21));
            order.receive(GANGNAM_MANAGER, LocalDate.of(2026, 11, 24), "박스 1개 파손", seoul(11, 24));
        });

        SalesOrder a4 = simpleOrder(GANGNAM, GANGNAM_STAFF, seoul(12, 5), LocalDate.of(2026, 12, 15));
        a4.reject(HQ_MANAGER, "OUT_OF_STOCK", "재고 부족", seoul(12, 6));
        salesOrderRepository.save(a4);

        b1 = salesOrderRepository.save(
                simpleOrder(JAMSIL, JAMSIL_STAFF, seoul(12, 12), LocalDate.of(2026, 12, 18))).getId();

        SalesOrder b2 = simpleOrder(JAMSIL, JAMSIL_STAFF, seoul(12, 3), LocalDate.of(2026, 12, 10));
        b2.cancel(JAMSIL_STAFF, "CHANGED_PLAN", null, seoul(12, 4));
        salesOrderRepository.save(b2);
    }

    // MockMvc 요청과 저장은 각자 커밋되므로 테스트 트랜잭션 롤백 대신 직접 지운다. 자식 테이블부터 지운다.
    @AfterEach
    void tearDown() {
        jdbcTemplate.update("DELETE FROM sales_order_histories");
        jdbcTemplate.update("DELETE FROM sales_order_lines");
        jdbcTemplate.update("DELETE FROM sales_orders");
    }

    private static String gangnamStaff() {
        return SalesTestTokens.bearer(20L, "이지점", "BRANCH_STAFF", GANGNAM);
    }

    private static String hqStaff() {
        return SalesTestTokens.bearer(11L, "정본사", "HQ_STAFF", null);
    }

    private static String hqManager() {
        return SalesTestTokens.bearer(10L, "김본사", "HQ_MANAGER", null);
    }

    private MvcTestResult get(String authorization, String path) {
        MockMvcTester.MockMvcRequestBuilder request = mvc.get().uri(BASE_PATH + path);
        if (authorization != null) {
            request.header(HttpHeaders.AUTHORIZATION, authorization);
        }
        return request.exchange();
    }

    private static void assertOrderNumbers(MvcTestResult result, String... orderNumbers) {
        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.data.content[*].orderNumber").isEqualTo(List.of(orderNumbers));
    }

    private static void assertErrorCode(MvcTestResult result, HttpStatus status, String code) {
        assertThat(result).hasStatus(status);
        assertThat(result).bodyJson().extractingPath("$.code").isEqualTo(code);
    }

    private static String body(MvcTestResult result) {
        return new String(result.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
    }

    // 발주 번호: A1 0001, A2 0002, A3 0003, A4 0004, B1 0005, B2 0006

    @Nested
    @DisplayName("강남 지점 직원")
    class BranchStaff {

        @Test
        @DisplayName("목록은 강남 발주만이고, 잠실을 지정해도 강남만 보인다")
        void listsOwnBranchOnly() {
            assertOrderNumbers(get(gangnamStaff(), ""), "SO-2026-0001", "SO-2026-0002", "SO-2026-0003");
            assertOrderNumbers(get(gangnamStaff(), "?branchWarehouseId=" + JAMSIL),
                    "SO-2026-0001", "SO-2026-0002", "SO-2026-0003");
        }

        @Test
        @DisplayName("상세는 강남 발주만 200이고, 잠실 발주는 없는 발주와 똑같은 404")
        void hidesOtherBranchDetail() {
            assertThat(get(gangnamStaff(), "/" + a1)).hasStatusOk();

            MvcTestResult otherBranch = get(gangnamStaff(), "/" + b1);
            MvcTestResult missing = get(gangnamStaff(), "/999999");

            assertErrorCode(otherBranch, HttpStatus.NOT_FOUND, "SALES_ORDER_NOT_FOUND");
            assertThat(body(otherBranch)).isEqualTo(body(missing));
        }

        @Test
        @DisplayName("현황도 강남 발주만 집계한다")
        void countsOwnBranchOnly() {
            MvcTestResult result = get(gangnamStaff(), "/overview?branchWarehouseId=" + JAMSIL);

            assertThat(result).hasStatusOk();
            assertThat(result).bodyJson().extractingPath("$.data").isEqualTo(Map.of(
                    "activeCount", 2, "requestedCount", 1, "requestedUrgentCount", 1, "approvedCount", 1,
                    "approvedOverdueCount", 1, "overdueCount", 1, "receivedCount", 1, "rejectedOrCanceledCount", 1));
        }

        @Test
        @DisplayName("본인이 요청한 REQUESTED 발주에만 CANCEL이 보인다")
        void showsCancelOnOwnRequest() {
            assertThat(get(gangnamStaff(), "/" + a1)).bodyJson()
                    .extractingPath("$.data.availableActions").isEqualTo(List.of("CANCEL"));
        }
    }

    @Nested
    @DisplayName("본사 직원")
    class HqStaff {

        @Test
        @DisplayName("목록은 전체 지점이고, 지점을 지정하면 그 지점만")
        void listsAllBranches() {
            assertOrderNumbers(get(hqStaff(), ""), "SO-2026-0005", "SO-2026-0001", "SO-2026-0002", "SO-2026-0003");
            assertOrderNumbers(get(hqStaff(), "?branchWarehouseId=" + JAMSIL), "SO-2026-0005");
        }

        @Test
        @DisplayName("상세는 두 지점 모두 200")
        void readsBothBranches() {
            assertThat(get(hqStaff(), "/" + a1)).hasStatusOk();
            assertThat(get(hqStaff(), "/" + b1)).hasStatusOk();
        }

        @Test
        @DisplayName("현황은 전체와 지점별로 집계한다")
        void countsAllAndSelectedBranch() {
            assertThat(get(hqStaff(), "/overview")).bodyJson().extractingPath("$.data").isEqualTo(Map.of(
                    "activeCount", 3, "requestedCount", 2, "requestedUrgentCount", 1, "approvedCount", 1,
                    "approvedOverdueCount", 1, "overdueCount", 1, "receivedCount", 1, "rejectedOrCanceledCount", 2));
            assertThat(get(hqStaff(), "/overview?branchWarehouseId=" + JAMSIL)).bodyJson().extractingPath("$.data")
                    .isEqualTo(Map.of(
                            "activeCount", 1, "requestedCount", 1, "requestedUrgentCount", 0, "approvedCount", 0,
                            "approvedOverdueCount", 0, "overdueCount", 0, "receivedCount", 0,
                            "rejectedOrCanceledCount", 1));
        }

        @Test
        @DisplayName("본사 직원은 어떤 발주에도 할 수 있는 동작이 없다")
        void hasNoActions() {
            MvcTestResult result = get(hqStaff(), "");

            assertThat(result).bodyJson().extractingPath("$.data.content[*].availableActions")
                    .isEqualTo(List.of(List.of(), List.of(), List.of(), List.of()));
            assertThat(get(hqStaff(), "/" + a1)).bodyJson()
                    .extractingPath("$.data.availableActions").isEqualTo(List.of());
        }
    }

    @Test
    @DisplayName("본사 팀장은 요청 상태 발주에 승인, 반려, 취소를 할 수 있다")
    void hqManagerActions() {
        assertThat(get(hqManager(), "/" + a1)).bodyJson()
                .extractingPath("$.data.availableActions").isEqualTo(List.of("APPROVE", "REJECT", "CANCEL"));
        assertThat(get(hqManager(), "/" + a3)).bodyJson()
                .extractingPath("$.data.availableActions").isEqualTo(List.of());
    }

    @Nested
    @DisplayName("목록 조건")
    class ListConditions {

        @Test
        @DisplayName("상태를 주지 않으면 반려와 취소는 빠지고, 상태를 주면 그 상태만")
        void filtersStatuses() {
            assertOrderNumbers(get(hqStaff(), "?statuses=REJECTED,CANCELED"), "SO-2026-0004", "SO-2026-0006");
        }

        @Test
        @DisplayName("도착 희망일 오름차순")
        void sortsByDesiredArrivalDate() {
            assertOrderNumbers(get(hqStaff(), "?sort=desiredArrivalDate,asc"),
                    "SO-2026-0003", "SO-2026-0002", "SO-2026-0005", "SO-2026-0001");
        }

        @Test
        @DisplayName("긴급 먼저, 같은 긴급도는 최근 요청 순")
        void sortsByUrgency() {
            assertOrderNumbers(get(hqStaff(), "?sort=urgency,desc"),
                    "SO-2026-0001", "SO-2026-0005", "SO-2026-0002", "SO-2026-0003");
        }

        @Test
        @DisplayName("지연 발주만")
        void filtersOverdue() {
            assertOrderNumbers(get(hqStaff(), "?overdue=true"), "SO-2026-0002");
        }

        @Test
        @DisplayName("페이지 크기와 전체 개수, 다음 페이지 여부")
        void pages() {
            MvcTestResult first = get(hqStaff(), "?size=3");
            MvcTestResult second = get(hqStaff(), "?size=3&page=1");

            assertOrderNumbers(first, "SO-2026-0005", "SO-2026-0001", "SO-2026-0002");
            assertThat(first).bodyJson().extractingPath("$.data.totalElements").isEqualTo(4);
            assertThat(first).bodyJson().extractingPath("$.data.totalPages").isEqualTo(2);
            assertThat(first).bodyJson().extractingPath("$.data.hasNext").isEqualTo(true);
            assertOrderNumbers(second, "SO-2026-0003");
            assertThat(second).bodyJson().extractingPath("$.data.hasNext").isEqualTo(false);
        }

        @Test
        @DisplayName("요청일 기간으로 거른다 (서울 날짜, 양 끝 포함)")
        void filtersPeriod() {
            assertOrderNumbers(get(hqStaff(), "?from=2026-12-01&to=2026-12-10"), "SO-2026-0001", "SO-2026-0002");
        }

        @Test
        @DisplayName("잘못된 기간은 400 INVALID_PERIOD, 허용하지 않는 정렬은 400 SORT_NOT_ALLOWED")
        void rejectsInvalidConditions() {
            assertErrorCode(get(hqStaff(), "?from=2026-12-10&to=2026-12-01"), HttpStatus.BAD_REQUEST, "INVALID_PERIOD");
            assertErrorCode(get(hqStaff(), "?sort=requestedAt,asc"), HttpStatus.BAD_REQUEST, "SORT_NOT_ALLOWED");
        }
    }

    @Nested
    @DisplayName("상세 응답")
    class DetailResponse {

        @Test
        @DisplayName("라인은 라인 번호 순이고 라인 금액은 수량과 단가의 곱")
        void respondsLines() {
            MvcTestResult result = get(gangnamStaff(), "/" + a1);

            assertThat(result).bodyJson().extractingPath("$.data.urgency").isEqualTo("URGENT");
            assertThat(result).bodyJson().extractingPath("$.data.lineCount").isEqualTo(2);
            assertThat(result).bodyJson().extractingPath("$.data.totalQuantity").isEqualTo(5);
            assertThat(result).bodyJson().extractingPath("$.data.lines[*].itemSku")
                    .isEqualTo(List.of("EN-FLT-001", "BR-PAD-002"));
            assertThat(result).bodyJson().extractingPath("$.data.lines[0].lineAmount").isEqualTo(36000.0);
            assertThat(result).bodyJson().extractingPath("$.data.lines[1].lineAmount").isEqualTo(90000.0);
            assertThat(result).bodyJson().extractingPath("$.data.approvedAt").isNull();
        }

        @Test
        @DisplayName("도착 완료 발주는 승인과 도착 확인 정보, 기록 순 이력, 올라간 version을 담는다")
        void respondsReceivedOrder() {
            MvcTestResult result = get(gangnamStaff(), "/" + a3);

            assertThat(result).bodyJson().extractingPath("$.data.status").isEqualTo("RECEIVED");
            assertThat(result).bodyJson().extractingPath("$.data.approvedByName").isEqualTo("김본사");
            assertThat(result).bodyJson().extractingPath("$.data.approvedAt").isEqualTo("2026-11-21T10:00:00+09:00");
            assertThat(result).bodyJson().extractingPath("$.data.arrivalDate").isEqualTo("2026-11-24");
            assertThat(result).bodyJson().extractingPath("$.data.arrivalMemo").isEqualTo("박스 1개 파손");
            assertThat(result).bodyJson().extractingPath("$.data.receivedByName").isEqualTo("박지점");
            assertThat(result).bodyJson().extractingPath("$.data.receivedAt").isEqualTo("2026-11-24T10:00:00+09:00");
            assertThat(result).bodyJson().extractingPath("$.data.version").isEqualTo(1);
            assertThat(result).bodyJson().extractingPath("$.data.histories[*].action")
                    .isEqualTo(List.of("REQUEST", "APPROVE", "RECEIVE"));
            assertThat(result).bodyJson().extractingPath("$.data.histories[2].memo").isEqualTo("박스 1개 파손");
        }
    }

    @Test
    @DisplayName("토큰이 없으면 목록, 현황, 상세 모두 401")
    void rejectsWithoutToken() {
        assertErrorCode(get(null, ""), HttpStatus.UNAUTHORIZED, "UNAUTHORIZED");
        assertErrorCode(get(null, "/overview"), HttpStatus.UNAUTHORIZED, "UNAUTHORIZED");
        assertErrorCode(get(null, "/" + a1), HttpStatus.UNAUTHORIZED, "UNAUTHORIZED");
    }
}
