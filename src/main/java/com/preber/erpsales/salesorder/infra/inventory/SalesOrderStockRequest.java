package com.preber.erpsales.salesorder.infra.inventory;

import java.util.List;

/**
 * 판매 주문 재고 반영 요청 (Inventory 확정 전 가정, 구매 주문 입고 요청과 같은 모양)
 * 같은 주문의 재시도는 같은 본문으로 보낸다.
 *
 * @param warehouseId 출고는 출고 창고, 입고는 지점 창고
 * @param memo        입고는 도착 메모, 출고는 null
 */
public record SalesOrderStockRequest(
        Long salesOrderId,
        String orderNumber,
        Long warehouseId,
        Long actorUserId,
        String memo,
        List<Line> lines
) {

    public SalesOrderStockRequest {
        lines = List.copyOf(lines);
    }

    public record Line(
            Integer lineNumber,
            Long itemId,
            Long quantity
    ) {
    }
}
