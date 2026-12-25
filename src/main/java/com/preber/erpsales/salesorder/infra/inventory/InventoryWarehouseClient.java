package com.preber.erpsales.salesorder.infra.inventory;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

/**
 * Inventory 창고 단건 조회
 * 지금은 외부 API(WH 상세, 모든 역할 허용)를 부르고, Inventory 내부 API INT-03이 준비되면 path만 /internal/v1/warehouses로 수정 예정
 * 서비스 디스커버리를 쓰기 전까지 주소는 erp.clients.inventory.url로 직접 요청
 */
@FeignClient(
        name = "erp-inventory",
        contextId = "inventory-warehouse",
        url = "${erp.clients.inventory.url}",
        path = "/api/v1/warehouses",
        fallbackFactory = InventoryWarehouseClientFallbackFactory.class
)
public interface InventoryWarehouseClient {

    @GetMapping("/{warehouseId}")
    InventoryResponse<InventoryWarehouse> getWarehouse(@PathVariable("warehouseId") Long warehouseId);
}
