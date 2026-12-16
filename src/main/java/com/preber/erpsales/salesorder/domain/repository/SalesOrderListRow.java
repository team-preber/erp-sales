package com.preber.erpsales.salesorder.domain.repository;

import com.preber.erpsales.salesorder.domain.SalesOrder;
import com.preber.erpsales.salesorder.domain.SalesOrderActionPolicy;
import com.preber.erpsales.salesorder.domain.SalesOrderLine;
import com.preber.erpsales.salesorder.domain.SalesOrderStatus;
import com.preber.erpsales.salesorder.domain.Urgency;
import java.time.Instant;
import java.time.LocalDate;

/**
 * 발주 목록 행 (조회용 projection)
 * 목록 쿼리는 라인을 엔티티로 읽지 않고 품목 수와 총 수량을 집계해서 이 형태로 바로 받는다.
 */
public record SalesOrderListRow(
        Long id,
        String orderNumber,
        SalesOrderStatus status,
        Urgency urgency,
        Long branchWarehouseId,
        String branchWarehouseName,
        Long requestedByUserId,
        String requestedByName,
        Instant requestedAt,
        LocalDate desiredArrivalDate,
        Long lineCount,
        Long totalQuantity
) {

    // 이미 읽은 엔티티(등록 직후 응답 등)를 같은 형태로 바꾼다. 라인을 읽으므로 목록 조회에는 쓰지 않는다.
    public static SalesOrderListRow from(SalesOrder order) {
        return new SalesOrderListRow(
                order.getId(),
                order.getOrderNumber(),
                order.getStatus(),
                order.getUrgency(),
                order.getBranchWarehouseId(),
                order.getBranchWarehouseName(),
                order.getRequestedByUserId(),
                order.getRequestedByName(),
                order.getRequestedAt(),
                order.getDesiredArrivalDate(),
                (long) order.getLines().size(),
                order.getLines().stream().mapToLong(SalesOrderLine::getQuantity).sum());
    }

    public SalesOrderActionPolicy.Target policyTarget() {
        return new SalesOrderActionPolicy.Target(status, branchWarehouseId, requestedByUserId);
    }
}
