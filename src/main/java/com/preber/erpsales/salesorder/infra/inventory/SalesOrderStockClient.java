package com.preber.erpsales.salesorder.infra.inventory;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

/**
 * Inventory 판매 주문 재고 반영 (승인 출고, 도착 입고)
 *
 * Inventory 확정 전 가정 계약. 이미 구현된 구매 주문 입고(POST /internal/v1/stock-movements/purchase-receipts)와 같은 방식으로 둔다.
 * Inventory가 확정되면 이 인터페이스의 경로, SalesOrderStockRequest, SalesOrderStockResponse,
 * SalesOrderStockWriter.INSUFFICIENT_STOCK_CODE만 고치면 된다.
 * - Idempotency-Key 헤더 없음. salesOrderId가 멱등 키이고, 같은 내용 재요청은 처음 결과로 200
 * - 재고 부족: 409와 errors[{field, reason}]
 */
@FeignClient(
        name = "erp-inventory",
        contextId = "inventory-sales-order-stock",
        url = "${erp.clients.inventory.url}",
        path = "/internal/v1/stock-movements",
        fallbackFactory = SalesOrderStockClientFallbackFactory.class
)
public interface SalesOrderStockClient {

    // 승인: 출고 창고 재고 감소, 라인마다 OUTBOUND 원장
    @PostMapping("/sales-order-shipments")
    InventoryResponse<SalesOrderStockResponse> ship(@RequestBody SalesOrderStockRequest request);

    // 도착 확인: 지점 창고 재고 증가, 라인마다 INBOUND 원장
    @PostMapping("/sales-order-receipts")
    InventoryResponse<SalesOrderStockResponse> receive(@RequestBody SalesOrderStockRequest request);
}
