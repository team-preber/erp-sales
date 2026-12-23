package com.preber.erpsales.salesorder.application;

import com.preber.erpsales.global.security.SalesUser;
import com.preber.erpsales.global.time.BusinessTime;
import com.preber.erpsales.salesorder.domain.SalesOrder;
import com.preber.erpsales.salesorder.domain.SalesOrderAction;
import com.preber.erpsales.salesorder.domain.SalesOrderActionPolicy;
import com.preber.erpsales.salesorder.domain.repository.SalesOrderRepository;
import com.preber.erpsales.salesorder.exception.SalesErrorCode;
import com.preber.erpsales.salesorder.exception.SalesException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import org.springframework.security.access.AccessDeniedException;

/**
 * 상태 변경 전 공통 확인 (반려, 취소, 승인, 도착 확인)
 * 1. 없거나 볼 수 없으면(다른 지점) 404 SALES_ORDER_NOT_FOUND
 * 2. 역할과 소유 조건(상태 무관)이 아니면 403 ACCESS_DENIED
 * 3. 요청 version이 다르면 409 VERSION_CONFLICT
 * 호출하는 쪽의 트랜잭션 안에서 부른다.
 */
final class SalesOrderChangeGuard {

    private SalesOrderChangeGuard() {
    }

    // 응답에 품목 수와 총 수량이 필요해 라인을 함께 읽는다 (SO-03과 같은 조회).
    static SalesOrder load(SalesOrderRepository salesOrderRepository, Long salesOrderId, Long version,
                           SalesOrderAction action, SalesUser user) {
        SalesOrder order = salesOrderRepository.findWithLinesById(salesOrderId)
                .filter(found -> SalesOrderActionPolicy.canView(found, user))
                .orElseThrow(() -> new SalesException(SalesErrorCode.SALES_ORDER_NOT_FOUND));
        if (!SalesOrderActionPolicy.isPermitted(action, order, user)) {
            throw new AccessDeniedException("발주 " + action + " 권한이 없습니다.");
        }
        if (!Objects.equals(order.getVersion(), version)) {
            throw new SalesException(SalesErrorCode.VERSION_CONFLICT);
        }
        return order;
    }

    // 도착일은 한국 날짜 기준 승인일부터 오늘까지
    static void validateArrivalDate(SalesOrder order, LocalDate arrivalDate, Instant now) {
        LocalDate approvedDate = BusinessTime.dateOf(order.getApprovedAt());
        LocalDate today = BusinessTime.dateOf(now);
        if (arrivalDate.isBefore(approvedDate) || arrivalDate.isAfter(today)) {
            throw new SalesException(SalesErrorCode.ARRIVAL_DATE_OUT_OF_RANGE);
        }
    }
}
