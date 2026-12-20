package com.preber.erpsales.salesorder.api.dto.response;

import com.preber.erpsales.salesorder.domain.SalesOrder;
import com.preber.erpsales.salesorder.domain.SalesOrderStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.time.LocalDate;

/**
 * 처리 대기 발주 (DA-02, 본사 대시보드)
 * 대기 일수와 지연 일수는 화면이 요청 일시와 도착 희망일로 계산한다.
 */
@Schema(description = "처리 대기 발주")
public record PendingSalesOrder(
        @Schema(description = "발주 ID (상세, 승인 진입용)", example = "4")
        Long id,

        @Schema(description = "발주 번호", example = "SO-2026-0004")
        String orderNumber,

        @Schema(description = "요청 지점명", example = "서울 강남지점")
        String branchName,

        @Schema(description = "상태", example = "REQUESTED")
        SalesOrderStatus status,

        @Schema(description = "요청 일시 (서울 시간)", example = "2026-12-01T09:00:00+09:00")
        Instant requestedAt,

        @Schema(description = "도착 희망일", example = "2026-12-20")
        LocalDate desiredArrivalDate
) {

    public static PendingSalesOrder from(SalesOrder order) {
        return new PendingSalesOrder(
                order.getId(),
                order.getOrderNumber(),
                order.getBranchWarehouseName(),
                order.getStatus(),
                order.getRequestedAt(),
                order.getDesiredArrivalDate());
    }
}
