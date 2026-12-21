package com.preber.erpsales.salesorder.domain.repository;

import com.preber.erpcommon.web.request.SortField;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;

/**
 * 발주 목록(SO-01) 정렬 허용 필드와 허용 방향
 * 명세는 requestedAt,desc, desiredArrivalDate,asc, urgency,desc 세 가지만 허용한다.
 * 정렬식은 SalesOrderRepositoryImpl이 만든다. 필드를 추가하면 그쪽 switch에 정렬식을 추가해야 컴파일된다.
 */
@Getter
@RequiredArgsConstructor
public enum SalesOrderSortField implements SortField {
    REQUESTED_AT("requestedAt", Sort.Direction.DESC),
    DESIRED_ARRIVAL_DATE("desiredArrivalDate", Sort.Direction.ASC),
    URGENCY("urgency", Sort.Direction.DESC);

    private final String sortKey;
    private final Sort.Direction allowedDirection;

    @Override
    public String sortKey() {
        return sortKey;
    }
}
