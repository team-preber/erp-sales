package com.preber.erpsales.salesorder.infra.messaging;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.time.Instant;

/**
 * OUTBOUND_COMPLETED, INBOUND_COMPLETED 답장의 payload 중 Sales가 읽는 부분 (Inventory -> Sales)
 * 창고와 라인별 재고 변화도 오지만, 수량은 Inventory를 믿고 읽지 않는다.
 *
 * @param appliedAt 재고 반영 시각
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record StockCompletedPayload(
        Instant appliedAt
) {
}
