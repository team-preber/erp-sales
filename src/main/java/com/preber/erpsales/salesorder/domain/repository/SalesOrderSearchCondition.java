package com.preber.erpsales.salesorder.domain.repository;

import com.preber.erpsales.salesorder.domain.SalesOrderStatus;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Set;

/**
 * 발주 목록(SO-01) 검색 조건. null이거나 비어 있는 조건은 적용하지 않는다.
 * 날짜를 서울 기준 시각으로 바꾸는 일과 기본값, 지점 범위 고정은 서비스가 맡는다.
 *
 * @param keyword 발주 번호 또는 요청자 이름 부분 일치. 대소문자를 무시하고 %, _ 는 글자 그대로 찾는다.
 * @param requestedFrom 요청 시각 하한 (포함)
 * @param requestedTo 요청 시각 상한 (제외)
 * @param overdueAsOf 값이 있으면 이 날짜 기준 지연 발주만 (도착 대기 상태이고 도착 희망일이 이 날짜보다 이전)
 */
public record SalesOrderSearchCondition(
        String keyword,
        Long branchWarehouseId,
        Set<SalesOrderStatus> statuses,
        Instant requestedFrom,
        Instant requestedTo,
        LocalDate overdueAsOf
) {
}
