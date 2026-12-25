package com.preber.erpsales.salesorder.domain.repository;

import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.APPROVED_AT;
import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.ARRIVAL_DATE;
import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.BRANCH_MANAGER;
import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.HQ_MANAGER;
import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.RECEIVED_AT;
import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.line;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.preber.erpcommon.querydsl.autoconfigure.ErpQuerydslAutoConfiguration;
import com.preber.erpcommon.testsupport.container.EnablePostgresTestContainer;
import com.preber.erpcommon.web.request.SortSpec;
import com.preber.erpsales.global.config.JpaAuditingConfig;
import com.preber.erpsales.global.time.BusinessTime;
import com.preber.erpsales.salesorder.domain.Actor;
import com.preber.erpsales.salesorder.domain.SalesOrder;
import com.preber.erpsales.salesorder.domain.SalesOrderLineDraft;
import com.preber.erpsales.salesorder.domain.SalesOrderStatus;
import com.preber.erpsales.salesorder.domain.Urgency;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.test.context.ActiveProfiles;

/**
 * 발주 목록(SO-01) 검색 쿼리를 실제 PostgreSQL로 검증한다.
 * 발주 4건 (요청 시각은 서울 날짜 기준)
 * - 0001: 강남(2), 이지점, 12-01 요청, 희망 12-05, 일반, 2행(수량 6), REQUESTED
 * - 0002: 강남(2), 박지점, 12-10 요청, 희망 12-20, 긴급, 1행(수량 3), APPROVED
 * - 0003: 잠실(3), 최잠실, 12-12 요청, 희망 12-18, 일반, 3행(수량 9), RECEIVED
 * - 0004: 잠실(3), 최잠실, 12-13 요청, 희망 12-15, 일반, 1행(수량 3), CANCELED
 */
@DataJpaTest(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@EnablePostgresTestContainer
@ImportAutoConfiguration(ErpQuerydslAutoConfiguration.class)
@Import(JpaAuditingConfig.class)
@ActiveProfiles("test")
class SalesOrderRepositorySearchTest {

    private static final PageRequest ALL = PageRequest.of(0, 50);
    private static final SortSpec<SalesOrderSortField> REQUESTED_AT_DESC =
            new SortSpec<>(SalesOrderSortField.REQUESTED_AT, Sort.Direction.DESC);
    private static final Long GANGNAM = 2L;
    private static final Long JAMSIL = 3L;
    private static final Set<SalesOrderStatus> ALL_STATUSES = EnumSet.allOf(SalesOrderStatus.class);

    @Autowired
    private SalesOrderRepository salesOrderRepository;

    @Autowired
    private EntityManager entityManager;

    // 서울 날짜 00:00에서 hours 시간 뒤
    private static Instant seoul(int month, int day, int hours) {
        return BusinessTime.startOf(LocalDate.of(2026, month, day)).plusSeconds(hours * 3600L);
    }

    private static SalesOrder order(String number, Long branchId, Actor requester, Instant requestedAt,
            LocalDate desired, Urgency urgency, int lineCount) {
        List<SalesOrderLineDraft> lines = new ArrayList<>();
        for (int i = 0; i < lineCount; i++) {
            lines.add(line(100L + i, i == 0 ? urgency : Urgency.NORMAL));
        }
        return SalesOrder.builder()
                .orderNumber(number)
                .branchWarehouseId(branchId)
                .branchWarehouseName(branchId.equals(GANGNAM) ? "강남지점" : "잠실지점")
                .shippingWarehouseId(1L)
                .shippingWarehouseName("본사 중앙창고")
                .desiredArrivalDate(desired)
                .requester(requester)
                .requestedAt(requestedAt)
                .lines(lines)
                .build();
    }

    private static SalesOrderSearchCondition condition(String keyword, Long branchId, Set<SalesOrderStatus> statuses) {
        return new SalesOrderSearchCondition(keyword, branchId, statuses, null, null, null);
    }

    private List<String> numbers(SalesOrderSearchCondition condition, SortSpec<SalesOrderSortField> sort) {
        return salesOrderRepository.search(condition, sort, ALL).getContent().stream()
                .map(SalesOrderListRow::orderNumber)
                .toList();
    }

    private List<String> numbers(SalesOrderSearchCondition condition) {
        return numbers(condition, REQUESTED_AT_DESC);
    }

    @BeforeEach
    void setUp() {
        Actor jamsil = new Actor(30L, "최잠실", "BRANCH_STAFF");
        salesOrderRepository.save(order("SO-2026-0001", GANGNAM, new Actor(20L, "이지점", "BRANCH_STAFF"),
                seoul(12, 1, 10), LocalDate.of(2026, 12, 5), Urgency.NORMAL, 2));
        SalesOrder approved = order("SO-2026-0002", GANGNAM, BRANCH_MANAGER,
                seoul(12, 10, 10), LocalDate.of(2026, 12, 20), Urgency.URGENT, 1);
        approved.approve(HQ_MANAGER, APPROVED_AT);
        salesOrderRepository.save(approved);
        SalesOrder received = order("SO-2026-0003", JAMSIL, jamsil,
                seoul(12, 12, 10), LocalDate.of(2026, 12, 18), Urgency.NORMAL, 3);
        received.approve(HQ_MANAGER, APPROVED_AT);
        received.receive(BRANCH_MANAGER, ARRIVAL_DATE, null, RECEIVED_AT);
        salesOrderRepository.save(received);
        SalesOrder canceled = order("SO-2026-0004", JAMSIL, jamsil,
                seoul(12, 13, 10), LocalDate.of(2026, 12, 15), Urgency.NORMAL, 1);
        canceled.cancel(jamsil, "CHANGED_PLAN", null, APPROVED_AT);
        salesOrderRepository.save(canceled);
        entityManager.flush();
        entityManager.clear();
    }

    @Nested
    @DisplayName("필터")
    class Filters {

        @Test
        @DisplayName("조건이 없으면 전체를 최근 요청 순으로 돌려준다")
        void returnsAllWithoutCondition() {
            assertThat(numbers(condition(null, null, null)))
                    .containsExactly("SO-2026-0004", "SO-2026-0003", "SO-2026-0002", "SO-2026-0001");
        }

        @Test
        @DisplayName("상태 목록에 있는 발주만 돌려준다")
        void filtersByStatuses() {
            assertThat(numbers(condition(null, null,
                    EnumSet.of(SalesOrderStatus.REQUESTED, SalesOrderStatus.APPROVED, SalesOrderStatus.RECEIVED))))
                    .containsExactly("SO-2026-0003", "SO-2026-0002", "SO-2026-0001");
        }

        @Test
        @DisplayName("요청 지점 창고로 거른다")
        void filtersByBranch() {
            assertThat(numbers(condition(null, JAMSIL, ALL_STATUSES)))
                    .containsExactly("SO-2026-0004", "SO-2026-0003");
        }

        @Test
        @DisplayName("검색어는 발주 번호 부분 일치이고 대소문자를 무시한다")
        void searchesOrderNumber() {
            assertThat(numbers(condition("0003", null, null))).containsExactly("SO-2026-0003");
            assertThat(numbers(condition("so-2026-000", null, null))).hasSize(4);
        }

        @Test
        @DisplayName("검색어는 요청자 이름 부분 일치이고, %, _ 는 글자 그대로 찾는다")
        void searchesRequesterName() {
            assertThat(numbers(condition("잠실", null, null))).containsExactly("SO-2026-0004", "SO-2026-0003");
            assertThat(numbers(condition("%", null, null))).isEmpty();
        }

        @Test
        @DisplayName("조건을 함께 주면 모두 만족하는 발주만 돌려준다")
        void combinesConditions() {
            assertThat(numbers(condition("잠실", JAMSIL, EnumSet.of(SalesOrderStatus.RECEIVED))))
                    .containsExactly("SO-2026-0003");
            assertThat(numbers(condition("이지점", JAMSIL, null))).isEmpty();
        }

        @Test
        @DisplayName("요청 시각은 하한을 포함하고 상한을 제외한다 (서울 날짜 경계)")
        void filtersByRequestedPeriod() {
            salesOrderRepository.save(order("SO-2026-0005", GANGNAM, BRANCH_MANAGER,
                    seoul(12, 10, 0), LocalDate.of(2026, 12, 20), Urgency.NORMAL, 1));
            salesOrderRepository.save(order("SO-2026-0006", GANGNAM, BRANCH_MANAGER,
                    seoul(12, 10, 0).minusSeconds(1), LocalDate.of(2026, 12, 20), Urgency.NORMAL, 1));
            entityManager.flush();

            SalesOrderSearchCondition period = new SalesOrderSearchCondition(null, null, null,
                    BusinessTime.startOf(LocalDate.of(2026, 12, 10)),
                    BusinessTime.startOf(LocalDate.of(2026, 12, 13)), null);

            // 12-10 00:00(포함)부터 12-13 00:00(제외)까지: 0005, 0002, 0003. 12-09 23:59:59인 0006과 12-13인 0004는 제외
            assertThat(numbers(period)).containsExactly("SO-2026-0003", "SO-2026-0002", "SO-2026-0005");
        }

        @Test
        @DisplayName("지연 조건은 요청 또는 승인 상태이고 도착 희망일이 기준일보다 이전인 발주만 돌려준다")
        void filtersOverdue() {
            SalesOrderSearchCondition asOfDec19 =
                    new SalesOrderSearchCondition(null, null, null, null, null, LocalDate.of(2026, 12, 19));
            SalesOrderSearchCondition asOfDec20 =
                    new SalesOrderSearchCondition(null, null, null, null, null, LocalDate.of(2026, 12, 20));
            SalesOrderSearchCondition asOfDec21 =
                    new SalesOrderSearchCondition(null, null, null, null, null, LocalDate.of(2026, 12, 21));

            // 0003(RECEIVED), 0004(CANCELED)는 희망일이 지나도 지연이 아니다.
            assertThat(numbers(asOfDec19)).containsExactly("SO-2026-0001");
            // 희망일 당일은 지연이 아니다.
            assertThat(numbers(asOfDec20)).containsExactly("SO-2026-0001");
            assertThat(numbers(asOfDec21)).containsExactly("SO-2026-0002", "SO-2026-0001");
        }
    }

    @Nested
    @DisplayName("정렬")
    class Sorting {

        @Test
        @DisplayName("도착 희망일 오름차순")
        void sortsByDesiredArrivalDate() {
            assertThat(numbers(condition(null, null, null),
                    new SortSpec<>(SalesOrderSortField.DESIRED_ARRIVAL_DATE, Sort.Direction.ASC)))
                    .containsExactly("SO-2026-0001", "SO-2026-0004", "SO-2026-0003", "SO-2026-0002");
        }

        @Test
        @DisplayName("긴급도 내림차순은 긴급이 먼저이고, 같은 긴급도는 최근 요청 순")
        void sortsByUrgency() {
            assertThat(numbers(condition(null, null, null),
                    new SortSpec<>(SalesOrderSortField.URGENCY, Sort.Direction.DESC)))
                    .containsExactly("SO-2026-0002", "SO-2026-0004", "SO-2026-0003", "SO-2026-0001");
        }
    }

    @Nested
    @DisplayName("집계와 쿼리 수")
    class Aggregation {

        @Test
        @DisplayName("품목 수와 총 수량을 발주별로 집계한다")
        void aggregatesLines() {
            List<SalesOrderListRow> rows = salesOrderRepository.search(
                    condition(null, null, null), REQUESTED_AT_DESC, ALL).getContent();

            assertThat(rows).extracting(SalesOrderListRow::orderNumber, SalesOrderListRow::lineCount,
                            SalesOrderListRow::totalQuantity)
                    .containsExactly(
                            tuple("SO-2026-0004", 1L, 3L),
                            tuple("SO-2026-0003", 3L, 9L),
                            tuple("SO-2026-0002", 1L, 3L),
                            tuple("SO-2026-0001", 2L, 6L));
            assertThat(rows.get(2).urgency()).isEqualTo(Urgency.URGENT);
            assertThat(rows.get(2).status()).isEqualTo(SalesOrderStatus.APPROVED);
        }

        @Test
        @DisplayName("페이지 하나를 읽는 데 발주 선택, 집계, 개수 조회를 1번씩만 하고 엔티티와 라인은 읽지 않는다")
        void runsThreeQueriesWithoutLoadingEntities() {
            Statistics statistics = entityManager.getEntityManagerFactory()
                    .unwrap(SessionFactory.class).getStatistics();
            statistics.clear();

            Page<SalesOrderListRow> page = salesOrderRepository.search(
                    condition(null, null, null), REQUESTED_AT_DESC, PageRequest.of(0, 2));

            assertThat(page.getContent()).hasSize(2);
            assertThat(page.getTotalElements()).isEqualTo(4);
            assertThat(statistics.getPrepareStatementCount()).isEqualTo(3);
            assertThat(statistics.getEntityLoadCount()).isZero();
            assertThat(statistics.getCollectionFetchCount()).isZero();
        }

        @Test
        @DisplayName("뒤 페이지도 정렬 순서와 집계가 이어진다")
        void aggregatesLinesOfLaterPage() {
            Page<SalesOrderListRow> page = salesOrderRepository.search(
                    condition(null, null, null),
                    new SortSpec<>(SalesOrderSortField.DESIRED_ARRIVAL_DATE, Sort.Direction.ASC),
                    PageRequest.of(1, 2));

            assertThat(page.getContent()).extracting(SalesOrderListRow::orderNumber, SalesOrderListRow::lineCount,
                            SalesOrderListRow::totalQuantity)
                    .containsExactly(tuple("SO-2026-0003", 3L, 9L), tuple("SO-2026-0002", 1L, 3L));
            assertThat(page.getTotalElements()).isEqualTo(4);
        }

        @Test
        @DisplayName("범위 밖 페이지는 빈 목록과 전체 건수를 돌려준다")
        void returnsEmptyContentBeyondLastPage() {
            Page<SalesOrderListRow> page = salesOrderRepository.search(
                    condition(null, null, null), REQUESTED_AT_DESC, PageRequest.of(5, 2));

            assertThat(page.getContent()).isEmpty();
            assertThat(page.getTotalElements()).isEqualTo(4);
        }
    }
}
