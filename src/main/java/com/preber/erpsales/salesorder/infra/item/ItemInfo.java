package com.preber.erpsales.salesorder.infra.item;

/**
 * Item 부품 응답 중 발주 라인 스냅샷에 필요한 필드
 * unit은 Item 쪽 enum을 의존하지 않도록 문자열로 수신
 * 활성 여부 판단은 발주 서비스가 한다.
 */
public record ItemInfo(
        Long id,
        String sku,
        String name,
        String unit,
        long unitPrice,
        boolean active
) {
}
