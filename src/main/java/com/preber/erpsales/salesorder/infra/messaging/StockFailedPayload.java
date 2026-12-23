package com.preber.erpsales.salesorder.infra.messaging;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.List;

/**
 * OUTBOUND_FAILED, INBOUND_FAILED 답장의 payload 중 Sales가 읽는 부분 (Inventory -> Sales)
 * Inventory가 재고를 하나도 바꾸지 않고 거절을 확정했을 때만 온다. 일시적인 장애나 응답 지연은 실패로 오지 않는다.
 *
 * @param errorCode Inventory 오류 코드 (예: STOCK_INSUFFICIENT)
 * @param message   Inventory 오류 문구
 * @param lines     재고가 부족한 라인. 라인과 상관없는 실패면 빈 목록
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record StockFailedPayload(
        String errorCode,
        String message,
        List<Line> lines
) {

    public static final String STOCK_INSUFFICIENT = "STOCK_INSUFFICIENT";

    public StockFailedPayload {
        lines = lines == null ? List.of() : List.copyOf(lines);
    }

    public boolean isStockInsufficient() {
        return STOCK_INSUFFICIENT.equals(errorCode);
    }

    /**
     * @param availableQuantity 실패 시점의 가용 재고
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Line(
            Integer lineNumber,
            Long itemId,
            Long availableQuantity
    ) {
    }
}
