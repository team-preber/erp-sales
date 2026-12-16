package com.preber.erpsales.salesorder.infra.inventory;

/**
 * Inventory 창고 응답 중 발주 요청 등록에 필요한 필드
 * 지점 창고명과 출고 창고(담당 공급 창고) ID, 이름은 sales_orders에 스냅샷으로 저장
 * type은 Inventory 쪽 enum을 의존하지 않도록 문자열로 수신
 * 활성 여부와 공급 창고 유무 판단은 발주 서비스가 한다.
 */
public record InventoryWarehouse(
        Long id,
        String name,
        String type,
        Long supplyWarehouseId,
        String supplyWarehouseName,
        boolean active
) {
}
