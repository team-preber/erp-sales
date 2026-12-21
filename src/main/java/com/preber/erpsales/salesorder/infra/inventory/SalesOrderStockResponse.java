package com.preber.erpsales.salesorder.infra.inventory;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 판매 주문 재고 반영 결과 (Inventory 확정 전 가정, 구매 주문 입고 응답과 같은 모양)
 * Sales는 다른 주문이나 다른 라인의 결과가 아닌지만 확인하고 수량은 Inventory를 믿는다.
 */
public record SalesOrderStockResponse(
        Long salesOrderId,
        String orderNumber,
        Long warehouseId,
        Instant appliedAt,
        List<Movement> movements
) {

    // 같은 주문이고 라인 번호와 부품 ID 집합이 요청과 같은지
    public boolean matches(SalesOrderStockRequest request) {
        if (!Objects.equals(salesOrderId, request.salesOrderId()) || movements == null) {
            return false;
        }
        Set<LineKey> applied = movements.stream()
                .map(movement -> new LineKey(movement.lineNumber(), movement.itemId()))
                .collect(Collectors.toSet());
        Set<LineKey> requested = request.lines().stream()
                .map(line -> new LineKey(line.lineNumber(), line.itemId()))
                .collect(Collectors.toSet());
        return movements.size() == request.lines().size() && applied.equals(requested);
    }

    public record Movement(
            Integer lineNumber,
            Long itemId,
            Long deltaQuantity,
            Long previousQuantity,
            Long newQuantity
    ) {
    }

    private record LineKey(Integer lineNumber, Long itemId) {
    }
}
