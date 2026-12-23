package com.preber.erpsales.salesorder.infra.messaging;

import com.preber.erpsales.salesorder.domain.SalesOrder;
import com.preber.erpsales.salesorder.domain.SalesOrderLine;
import java.util.List;

/**
 * OUTBOUND_REQUESTED, INBOUND_REQUESTED 명령의 payload (Sales -> Inventory)
 * 판매 주문 ID는 메시지 공통 형식의 aggregateId에 있으므로 여기에 다시 넣지 않는다.
 *
 * @param warehouseId 재고를 바꿀 창고. 출고는 출고 창고, 입고는 지점 창고
 * @param actorUserId 승인 또는 도착 확인을 한 사용자
 * @param memo        입고는 도착 메모, 출고는 null
 */
public record StockCommandPayload(
        String orderNumber,
        Long warehouseId,
        Long actorUserId,
        String memo,
        List<Line> lines
) {

    public StockCommandPayload {
        lines = List.copyOf(lines);
    }

    // 승인: 출고 창고에서 모든 라인 수량을 뺀다.
    public static StockCommandPayload outbound(SalesOrder order, Long approverUserId) {
        return new StockCommandPayload(
                order.getOrderNumber(), order.getShippingWarehouseId(), approverUserId, null, linesOf(order));
    }

    // 도착 확인: 지점 창고에 모든 라인 수량을 더한다.
    public static StockCommandPayload inbound(SalesOrder order, Long receiverUserId, String arrivalMemo) {
        return new StockCommandPayload(
                order.getOrderNumber(), order.getBranchWarehouseId(), receiverUserId, arrivalMemo, linesOf(order));
    }

    private static List<Line> linesOf(SalesOrder order) {
        return order.getLines().stream()
                .map(Line::from)
                .toList();
    }

    public record Line(
            Integer lineNumber,
            Long itemId,
            Long quantity
    ) {

        private static Line from(SalesOrderLine line) {
            return new Line(line.getLineNumber(), line.getItemId(), line.getQuantity());
        }
    }
}
