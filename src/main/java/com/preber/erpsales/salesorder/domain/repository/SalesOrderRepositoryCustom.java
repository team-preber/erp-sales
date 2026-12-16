package com.preber.erpsales.salesorder.domain.repository;

import com.preber.erpcommon.web.request.SortSpec;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface SalesOrderRepositoryCustom {

    // SO-01 발주 목록. 정렬은 pageable이 아니라 검증된 SortSpec으로 받는다.
    Page<SalesOrderListRow> search(
            SalesOrderSearchCondition condition, SortSpec<SalesOrderSortField> sort, Pageable pageable);
}
