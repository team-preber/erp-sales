package com.preber.erpsales.salesorder.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static com.preber.erpsales.salesorder.domain.fixture.SalesOrderFixture.requested;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.times;

import com.preber.erpcommon.web.exception.BusinessException;
import com.preber.erpcommon.web.request.SortSpec;
import com.preber.erpcommon.web.response.PageResponse;
import com.preber.erpsales.global.security.SalesUser;
import com.preber.erpsales.global.time.BusinessTime;
import com.preber.erpsales.salesorder.api.dto.request.SalesOrderSearchRequest;
import com.preber.erpsales.salesorder.api.dto.response.SalesOrderDetail;
import com.preber.erpsales.salesorder.api.dto.response.SalesOrderOverview;
import com.preber.erpsales.salesorder.api.dto.response.SalesOrderSummary;
import com.preber.erpsales.salesorder.domain.SalesOrderAction;
import com.preber.erpsales.salesorder.domain.SalesOrderStatus;
import com.preber.erpsales.salesorder.domain.Urgency;
import com.preber.erpsales.salesorder.domain.repository.SalesOrderListRow;
import com.preber.erpsales.salesorder.domain.repository.SalesOrderOverviewCounts;
import com.preber.erpsales.salesorder.domain.repository.SalesOrderRepository;
import com.preber.erpsales.salesorder.domain.repository.SalesOrderSearchCondition;
import com.preber.erpsales.salesorder.domain.repository.SalesOrderSortField;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

@ExtendWith(MockitoExtension.class)
class SalesOrderQueryServiceTest {

    // 서울 2026-12-16 09:00 (UTC로는 12-16 00:00)
    private static final Instant NOW = Instant.parse("2026-12-16T00:00:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 16);
    private static final SalesUser HQ_STAFF = new SalesUser(11L, "정본사", "HQ_STAFF", null);
    private static final SalesUser BRANCH_STAFF = new SalesUser(20L, "이지점", "BRANCH_STAFF", 2L);

    @Mock
    private SalesOrderRepository salesOrderRepository;

    private SalesOrderQueryService service;

    @BeforeEach
    void setUp() {
        service = new SalesOrderQueryService(salesOrderRepository, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static SalesOrderSearchRequest request(Long branchId, List<SalesOrderStatus> statuses,
            LocalDate from, LocalDate to, Boolean overdue, String sort) {
        return new SalesOrderSearchRequest(null, branchId, statuses, from, to, overdue, null, null, sort);
    }

    private static SalesOrderSearchRequest empty() {
        return request(null, null, null, null, null, null);
    }

    private void givenRows(List<SalesOrderListRow> rows) {
        given(salesOrderRepository.search(any(), any(), any()))
                .willAnswer(invocation -> new PageImpl<>(rows, invocation.getArgument(2, Pageable.class), rows.size()));
    }

    private SalesOrderSearchCondition searchedCondition() {
        ArgumentCaptor<SalesOrderSearchCondition> condition = ArgumentCaptor.forClass(SalesOrderSearchCondition.class);
        then(salesOrderRepository).should().search(condition.capture(), any(), any());
        return condition.getValue();
    }

    @SuppressWarnings("unchecked")
    private SortSpec<SalesOrderSortField> searchedSort() {
        ArgumentCaptor<SortSpec<SalesOrderSortField>> sort = ArgumentCaptor.forClass(SortSpec.class);
        then(salesOrderRepository).should().search(any(), sort.capture(), any());
        return sort.getValue();
    }

    @Nested
    @DisplayName("기본값")
    class Defaults {

        @Test
        @DisplayName("조건이 없으면 반려와 취소를 뺀 상태, 오늘까지 최근 90일, 최근 요청 순, 0페이지 10개")
        void appliesDefaults() {
            givenRows(List.of());

            service.search(empty(), HQ_STAFF);

            SalesOrderSearchCondition condition = searchedCondition();
            assertThat(condition.statuses()).containsExactlyInAnyOrder(
                    SalesOrderStatus.REQUESTED, SalesOrderStatus.APPROVING, SalesOrderStatus.APPROVED,
                    SalesOrderStatus.RECEIVING, SalesOrderStatus.RECEIVED);
            assertThat(condition.requestedFrom()).isEqualTo(BusinessTime.startOf(TODAY.minusDays(89)));
            assertThat(condition.requestedTo()).isEqualTo(BusinessTime.startOf(TODAY.plusDays(1)));
            assertThat(condition.overdueAsOf()).isNull();
            assertThat(searchedSort()).isEqualTo(new SortSpec<>(SalesOrderSortField.REQUESTED_AT, Sort.Direction.DESC));
            ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
            then(salesOrderRepository).should().search(any(), any(), pageable.capture());
            assertThat(pageable.getValue().getPageNumber()).isZero();
            assertThat(pageable.getValue().getPageSize()).isEqualTo(10);
        }

        @Test
        @DisplayName("요청일 범위는 서울 날짜의 시작부터 종료일 다음 날 시작 전까지")
        void convertsPeriodToSeoulInstants() {
            givenRows(List.of());

            service.search(request(null, null, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 10), null, null),
                    HQ_STAFF);

            SalesOrderSearchCondition condition = searchedCondition();
            assertThat(condition.requestedFrom()).isEqualTo(Instant.parse("2026-11-30T15:00:00Z"));
            assertThat(condition.requestedTo()).isEqualTo(Instant.parse("2026-12-10T15:00:00Z"));
        }

        @Test
        @DisplayName("종료일만 주면 시작일은 종료일 포함 90일 전")
        void defaultsFromByTo() {
            givenRows(List.of());

            service.search(request(null, null, null, LocalDate.of(2026, 6, 30), null, null), HQ_STAFF);

            assertThat(searchedCondition().requestedFrom()).isEqualTo(BusinessTime.startOf(LocalDate.of(2026, 4, 2)));
        }

        @Test
        @DisplayName("상태를 주면 그 상태만, overdue=true면 오늘 기준 지연 조건")
        void passesStatusesAndOverdue() {
            givenRows(List.of());

            service.search(request(null, List.of(SalesOrderStatus.CANCELED), null, null, true, null), HQ_STAFF);

            SalesOrderSearchCondition condition = searchedCondition();
            assertThat(condition.statuses()).isEqualTo(EnumSet.of(SalesOrderStatus.CANCELED));
            assertThat(condition.overdueAsOf()).isEqualTo(TODAY);
        }

        @Test
        @DisplayName("조회 결과를 사용자 기준 availableActions와 지연 정보가 담긴 요약으로 바꾼다")
        void mapsRowsToSummaries() {
            givenRows(List.of(new SalesOrderListRow(1L, "SO-2026-0001", SalesOrderStatus.REQUESTED, Urgency.NORMAL,
                    2L, "강남지점", 20L, "이지점", Instant.parse("2026-12-01T01:00:00Z"),
                    LocalDate.of(2026, 12, 13), 2L, 6L)));

            PageResponse<SalesOrderSummary> page = service.search(empty(), BRANCH_STAFF);

            SalesOrderSummary summary = page.getContent().getFirst();
            assertThat(summary.lineCount()).isEqualTo(2);
            assertThat(summary.totalQuantity()).isEqualTo(6L);
            assertThat(summary.overdue()).isTrue();
            assertThat(summary.overdueDays()).isEqualTo(3L);
            assertThat(summary.availableActions()).containsExactly(SalesOrderAction.CANCEL);
            assertThat(page.getTotalElements()).isEqualTo(1L);
        }
    }

    @Nested
    @DisplayName("지점 범위")
    class BranchScope {

        @Test
        @DisplayName("지점 역할은 보낸 branchWarehouseId를 무시하고 본인 지점으로 고정한다")
        void fixesBranchForBranchRole() {
            givenRows(List.of());

            service.search(request(3L, null, null, null, null, null), BRANCH_STAFF);

            assertThat(searchedCondition().branchWarehouseId()).isEqualTo(2L);
        }

        @Test
        @DisplayName("지점 역할은 branchWarehouseId를 안 보내도 본인 지점만")
        void scopesBranchWithoutParameter() {
            givenRows(List.of());

            service.search(empty(), new SalesUser(21L, "박지점", "BRANCH_MANAGER", 2L));

            assertThat(searchedCondition().branchWarehouseId()).isEqualTo(2L);
        }

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {"ADMIN", "HQ_MANAGER", "HQ_STAFF"})
        @DisplayName("본사 역할은 보낸 branchWarehouseId를 그대로 쓰고, 없으면 전체")
        void usesRequestedBranchForHq(String role) {
            givenRows(List.of());
            SalesUser hq = new SalesUser(10L, "김본사", role, null);

            service.search(request(3L, null, null, null, null, null), hq);
            service.search(empty(), hq);

            ArgumentCaptor<SalesOrderSearchCondition> condition = ArgumentCaptor.forClass(SalesOrderSearchCondition.class);
            then(salesOrderRepository).should(times(2)).search(condition.capture(), any(), any());
            assertThat(condition.getAllValues()).extracting(SalesOrderSearchCondition::branchWarehouseId)
                    .containsExactly(3L, null);
        }

        @Test
        @DisplayName("소속 창고가 없는 지점 사용자는 조회하지 않고 빈 페이지")
        void returnsEmptyForBranchUserWithoutWarehouse() {
            PageResponse<SalesOrderSummary> page =
                    service.search(empty(), new SalesUser(20L, "이지점", "BRANCH_STAFF", null));

            assertThat(page.getContent()).isEmpty();
            assertThat(page.getTotalElements()).isZero();
            then(salesOrderRepository).shouldHaveNoInteractions();
        }
    }

    @Nested
    @DisplayName("기간 검증")
    class Period {

        @Test
        @DisplayName("시작일과 종료일이 같은 하루 조회는 허용")
        void allowsSingleDay() {
            givenRows(List.of());

            service.search(request(null, null, TODAY, TODAY, null, null), HQ_STAFF);

            then(salesOrderRepository).should().search(any(), any(), any());
        }

        @Test
        @DisplayName("365일(양 끝 포함)까지 허용")
        void allows365Days() {
            givenRows(List.of());

            service.search(request(null, null, TODAY.minusDays(364), TODAY, null, null), HQ_STAFF);

            then(salesOrderRepository).should().search(any(), any(), any());
        }

        @Test
        @DisplayName("366일이면 400 INVALID_PERIOD")
        void rejects366Days() {
            assertInvalidPeriod(request(null, null, TODAY.minusDays(365), TODAY, null, null));
        }

        @Test
        @DisplayName("시작일이 종료일보다 늦으면 400 INVALID_PERIOD")
        void rejectsReversedPeriod() {
            assertInvalidPeriod(request(null, null, TODAY, TODAY.minusDays(1), null, null));
        }

        @Test
        @DisplayName("시작일만 주고 오늘까지 365일을 넘으면 400 INVALID_PERIOD")
        void rejectsOldFromOnly() {
            assertInvalidPeriod(request(null, null, TODAY.minusDays(400), null, null, null));
        }

        private void assertInvalidPeriod(SalesOrderSearchRequest request) {
            assertThatThrownBy(() -> service.search(request, HQ_STAFF))
                    .isInstanceOf(BusinessException.class)
                    .extracting(exception -> ((BusinessException) exception).getErrorCode().getCode())
                    .isEqualTo("INVALID_PERIOD");
            then(salesOrderRepository).shouldHaveNoInteractions();
        }
    }

    @Nested
    @DisplayName("정렬")
    class Sorting {

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {"requestedAt,desc", "desiredArrivalDate,asc", "urgency,desc", "urgency", "desiredArrivalDate"})
        @DisplayName("허용 정렬과 방향 생략은 통과한다")
        void allowsSort(String sort) {
            givenRows(List.of());

            service.search(request(null, null, null, null, null, sort), HQ_STAFF);

            SortSpec<SalesOrderSortField> spec = searchedSort();
            assertThat(spec.direction()).isEqualTo(spec.field().getAllowedDirection());
        }

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {"requestedAt,asc", "desiredArrivalDate,desc", "urgency,asc", "orderNumber,asc",
                "requestedAt,down", "requestedAt,desc,id"})
        @DisplayName("허용하지 않는 필드나 방향은 400 SORT_NOT_ALLOWED")
        void rejectsSort(String sort) {
            assertThatThrownBy(() -> service.search(request(null, null, null, null, null, sort), HQ_STAFF))
                    .isInstanceOf(BusinessException.class)
                    .extracting(exception -> ((BusinessException) exception).getErrorCode().getCode())
                    .isEqualTo("SORT_NOT_ALLOWED");
            then(salesOrderRepository).shouldHaveNoInteractions();
        }
    }

    @Test
    @DisplayName("페이지 번호와 크기를 그대로 넘긴다")
    void passesPaging() {
        givenRows(List.of());

        service.search(new SalesOrderSearchRequest(null, null, null, null, null, null, 2, 20, null), HQ_STAFF);

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        then(salesOrderRepository).should().search(any(), any(), pageable.capture());
        assertThat(pageable.getValue().getPageNumber()).isEqualTo(2);
        assertThat(pageable.getValue().getPageSize()).isEqualTo(20);
    }

    @Nested
    @DisplayName("상세 (SO-03)")
    class Detail {

        // 픽스처 발주: 지점 창고 2, 요청자 20
        private void givenOrder() {
            given(salesOrderRepository.findWithLinesById(1L)).willReturn(Optional.of(requested()));
        }

        private void assertNotFound(SalesUser user) {
            assertThatThrownBy(() -> service.getDetail(1L, user))
                    .isInstanceOf(BusinessException.class)
                    .extracting(exception -> ((BusinessException) exception).getErrorCode().getCode())
                    .isEqualTo("SALES_ORDER_NOT_FOUND");
        }

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {"ADMIN", "HQ_MANAGER", "HQ_STAFF"})
        @DisplayName("본사 역할은 어느 지점 발주든 조회한다")
        void hqSeesAnyBranch(String role) {
            givenOrder();

            SalesOrderDetail detail = service.getDetail(1L, new SalesUser(10L, "김본사", role, null));

            assertThat(detail.orderNumber()).isEqualTo("SO-2026-0001");
        }

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {"BRANCH_MANAGER", "BRANCH_STAFF"})
        @DisplayName("지점 역할은 같은 지점 발주를 조회한다 (본인 요청이 아니어도)")
        void branchSeesOwnBranch(String role) {
            givenOrder();

            SalesOrderDetail detail = service.getDetail(1L, new SalesUser(99L, "다른직원", role, 2L));

            assertThat(detail.branchWarehouseId()).isEqualTo(2L);
        }

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {"BRANCH_MANAGER", "BRANCH_STAFF"})
        @DisplayName("지점 역할이 다른 지점 발주를 요청하면 없는 발주와 같은 404")
        void hidesOtherBranch(String role) {
            givenOrder();

            assertNotFound(new SalesUser(30L, "최잠실", role, 3L));
        }

        @Test
        @DisplayName("소속 창고가 없는 지점 사용자는 404")
        void hidesFromBranchUserWithoutWarehouse() {
            givenOrder();

            assertNotFound(new SalesUser(20L, "이지점", "BRANCH_STAFF", null));
        }

        @Test
        @DisplayName("없는 발주는 404 SALES_ORDER_NOT_FOUND")
        void notFound() {
            given(salesOrderRepository.findWithLinesById(1L)).willReturn(Optional.empty());

            assertNotFound(HQ_STAFF);
        }
    }

    @Nested
    @DisplayName("현황 (SO-02)")
    class Overview {

        private static final SalesOrderOverviewCounts COUNTS = new SalesOrderOverviewCounts(3, 1, 2, 1, 2, 4, 5);

        @Test
        @DisplayName("진행 중은 요청과 승인의 합이고, 최근 30일은 오늘 포함 30일 서울 00:00부터 지금까지")
        void mapsCountsAndPeriod() {
            given(salesOrderRepository.overview(any(), any(), any(), any())).willReturn(COUNTS);

            SalesOrderOverview overview = service.getOverview(null, HQ_STAFF);

            assertThat(overview).isEqualTo(new SalesOrderOverview(5L, 3L, 1L, 2L, 1L, 2L, 4L, 5L));
            then(salesOrderRepository).should().overview(null, TODAY,
                    BusinessTime.startOf(TODAY.minusDays(29)), NOW);
        }

        @Test
        @DisplayName("지점 역할은 보낸 지점을 무시하고 본인 지점으로 고정한다")
        void fixesBranch() {
            given(salesOrderRepository.overview(any(), any(), any(), any())).willReturn(COUNTS);

            service.getOverview(3L, BRANCH_STAFF);

            then(salesOrderRepository).should().overview(eq(2L), any(), any(), any());
        }

        @Test
        @DisplayName("본사 역할은 보낸 지점을 그대로 쓴다")
        void usesRequestedBranchForHq() {
            given(salesOrderRepository.overview(any(), any(), any(), any())).willReturn(COUNTS);

            service.getOverview(3L, HQ_STAFF);

            then(salesOrderRepository).should().overview(eq(3L), any(), any(), any());
        }

        @Test
        @DisplayName("소속 창고가 없는 지점 사용자는 조회하지 않고 모두 0")
        void returnsZerosForBranchUserWithoutWarehouse() {
            SalesOrderOverview overview = service.getOverview(null, new SalesUser(20L, "이지점", "BRANCH_STAFF", null));

            assertThat(overview).isEqualTo(new SalesOrderOverview(0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L));
            then(salesOrderRepository).shouldHaveNoInteractions();
        }
    }
}
