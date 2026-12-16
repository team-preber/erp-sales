package com.preber.erpsales.salesorder.infra.inventory;

/**
 * Inventory 공통 응답 중 이 서비스가 읽는 부분
 * 공통 ErpResponse는 직렬화 전용이므로 역직렬화 용도로 따로 사용
 */
public record InventoryResponse<T>(
        int status,
        String code,
        T data
) {
}
