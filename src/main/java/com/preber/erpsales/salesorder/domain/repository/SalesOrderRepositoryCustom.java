package com.preber.erpsales.salesorder.domain.repository;

import com.preber.erpcommon.web.request.SortSpec;
import java.time.Instant;
import java.time.LocalDate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface SalesOrderRepositoryCustom {

    // SO-01 발주 목록. 정렬은 pageable이 아니라 검증된 SortSpec으로 받는다.
    Page<SalesOrderListRow> search(
            SalesOrderSearchCondition condition, SortSpec<SalesOrderSortField> sort, Pageable pageable);

    /**
     * SO-02 발주 현황. 목록 필터와 무관하게 지금 기준으로 한 번에 집계한다.
     *
     * @param branchWarehouseId 요청 지점 창고 (null이면 전체)
     * @param today 지연 판단 기준 서울 날짜
     * @param recentFrom 최근 기간 시작 시각 (포함)
     * @param now 최근 기간 끝 시각 (포함)
     */
    SalesOrderOverviewCounts overview(Long branchWarehouseId, LocalDate today, Instant recentFrom, Instant now);
}
