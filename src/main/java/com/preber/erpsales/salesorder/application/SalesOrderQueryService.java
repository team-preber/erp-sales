package com.preber.erpsales.salesorder.application;

import com.preber.erpcommon.web.exception.CommonErrorCode;
import com.preber.erpcommon.web.exception.CommonException;
import com.preber.erpcommon.web.request.PageRequestFactory;
import com.preber.erpcommon.web.request.SortParser;
import com.preber.erpcommon.web.request.SortSpec;
import com.preber.erpcommon.web.response.PageResponse;
import com.preber.erpsales.global.security.SalesUser;
import com.preber.erpsales.global.time.BusinessTime;
import com.preber.erpsales.salesorder.api.dto.request.SalesOrderSearchRequest;
import com.preber.erpsales.salesorder.api.dto.response.SalesOrderDetail;
import com.preber.erpsales.salesorder.api.dto.response.SalesOrderSummary;
import com.preber.erpsales.salesorder.domain.SalesOrder;
import com.preber.erpsales.salesorder.domain.SalesOrderActionPolicy;
import com.preber.erpsales.salesorder.domain.SalesOrderStatus;
import com.preber.erpsales.salesorder.domain.repository.SalesOrderRepository;
import com.preber.erpsales.salesorder.domain.repository.SalesOrderSearchCondition;
import com.preber.erpsales.salesorder.domain.repository.SalesOrderSortField;
import com.preber.erpsales.salesorder.exception.SalesErrorCode;
import com.preber.erpsales.salesorder.exception.SalesException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 발주 조회 (SO-01 목록, SO-03 상세)
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class SalesOrderQueryService {

    static final String DEFAULT_SORT = "requestedAt,desc";
    static final int DEFAULT_PERIOD_DAYS = 90;
    static final int MAX_PERIOD_DAYS = 365;
    private static final Set<SalesOrderStatus> DEFAULT_STATUSES =
            EnumSet.of(SalesOrderStatus.REQUESTED, SalesOrderStatus.APPROVED, SalesOrderStatus.RECEIVED);

    private final SalesOrderRepository salesOrderRepository;
    private final Clock clock;

    /**
     * SO-01 발주 목록
     * - 본사 역할은 전체, 그 외(지점 역할)는 토큰의 소속 지점 발주만. 지점 역할이 보낸 branchWarehouseId는 무시한다.
     * - 기간은 서울 날짜 기준 [from, to] 이고 최대 365일. 생략하면 오늘까지 최근 90일
     * - 허용하지 않는 정렬은 400 SORT_NOT_ALLOWED, 잘못된 기간은 400 INVALID_PERIOD
     */
    public PageResponse<SalesOrderSummary> search(SalesOrderSearchRequest request, SalesUser user) {
        LocalDate today = BusinessTime.today(clock);
        SortSpec<SalesOrderSortField> sort = parseSort(request.sort());
        LocalDate to = request.to() == null ? today : request.to();
        LocalDate from = request.from() == null ? to.minusDays(DEFAULT_PERIOD_DAYS - 1) : request.from();
        validatePeriod(from, to);
        Pageable pageable = PageRequestFactory.of(request.page(), request.size());

        boolean hq = SalesOrderActionPolicy.seesAllBranches(user);
        // 소속 창고가 없는 지점 사용자는 볼 수 있는 발주가 없다. 조건을 비우면 전체가 보이므로 쿼리하지 않는다.
        if (!hq && user.warehouseId() == null) {
            return PageResponse.from(Page.empty(pageable));
        }
        SalesOrderSearchCondition condition = new SalesOrderSearchCondition(
                request.keyword(),
                hq ? request.branchWarehouseId() : user.warehouseId(),
                statusesOf(request.statuses()),
                BusinessTime.startOf(from),
                BusinessTime.startOf(to.plusDays(1)),
                Boolean.TRUE.equals(request.overdue()) ? today : null);

        return PageResponse.from(salesOrderRepository.search(condition, sort, pageable)
                .map(row -> SalesOrderSummary.from(row, user, today)));
    }

    /**
     * SO-03 발주 상세
     * 없는 발주와 볼 수 없는 발주(다른 지점, 소속 창고 없는 지점 사용자)는 같은 404 SALES_ORDER_NOT_FOUND로 응답해 존재 여부를 숨긴다.
     * 쿼리: 발주와 라인을 fetch join으로 1번, 이력은 응답을 만들 때 지연 로딩으로 1번 (총 2번)
     */
    public SalesOrderDetail getDetail(Long salesOrderId, SalesUser user) {
        SalesOrder order = salesOrderRepository.findWithLinesById(salesOrderId)
                .filter(found -> SalesOrderActionPolicy.canView(found, user))
                .orElseThrow(() -> new SalesException(SalesErrorCode.SALES_ORDER_NOT_FOUND));
        return SalesOrderDetail.from(order, user, BusinessTime.today(clock));
    }

    // 필드마다 허용 방향이 하나다. 방향을 생략하면 그 필드의 허용 방향으로 본다.
    private static SortSpec<SalesOrderSortField> parseSort(String sort) {
        String value = sort == null || sort.isBlank() ? DEFAULT_SORT : sort;
        SortSpec<SalesOrderSortField> spec =
                SortParser.parse(value, SalesOrderSortField.class, SalesOrderSortField.REQUESTED_AT);
        if (!value.contains(",")) {
            return new SortSpec<>(spec.field(), spec.field().getAllowedDirection());
        }
        if (spec.direction() != spec.field().getAllowedDirection()) {
            throw new CommonException(CommonErrorCode.SORT_NOT_ALLOWED);
        }
        return spec;
    }

    private static void validatePeriod(LocalDate from, LocalDate to) {
        if (from.isAfter(to) || ChronoUnit.DAYS.between(from, to) + 1 > MAX_PERIOD_DAYS) {
            throw new SalesException(SalesErrorCode.INVALID_PERIOD);
        }
    }

    private static Set<SalesOrderStatus> statusesOf(List<SalesOrderStatus> statuses) {
        if (statuses == null || statuses.isEmpty()) {
            return DEFAULT_STATUSES;
        }
        return EnumSet.copyOf(statuses);
    }
}
