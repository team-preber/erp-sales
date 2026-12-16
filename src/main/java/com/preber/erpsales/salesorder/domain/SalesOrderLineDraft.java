package com.preber.erpsales.salesorder.domain;

import java.math.BigDecimal;

/**
 * 발주 요청 시 품목 한 줄의 입력값
 * 품목 정보(SKU, 이름, 단위, 단가)는 요청 시점 스냅샷이다.
 * 라인 번호는 SalesOrder가 입력 순서대로 부여한다.
 */
public record SalesOrderLineDraft(
        Long itemId,
        String itemSku,
        String itemName,
        String unit,
        BigDecimal unitPrice,
        Urgency urgency,
        Long quantity
) {
}
