package com.preber.erpsales.salesorder.api.dto.response;

import com.preber.erpsales.salesorder.domain.repository.SalesOrderOverviewCounts;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 발주 현황 KPI (SO-02)
 */
@Schema(description = "발주 현황 KPI")
public record SalesOrderOverview(
        @Schema(description = "진행 중 (요청 + 승인)", example = "12")
        Long activeCount,

        @Schema(description = "요청", example = "7")
        Long requestedCount,

        @Schema(description = "요청 중 긴급", example = "2")
        Long requestedUrgentCount,

        @Schema(description = "승인 (출고 완료, 도착 대기)", example = "5")
        Long approvedCount,

        @Schema(description = "승인 중 지연", example = "1")
        Long approvedOverdueCount,

        @Schema(description = "지연 전체 (요청 또는 승인이고 도착 희망일이 오늘보다 이전)", example = "3")
        Long overdueCount,

        @Schema(description = "도착 완료 (최근 30일)", example = "20")
        Long receivedCount,

        @Schema(description = "반려와 취소 (최근 30일)", example = "4")
        Long rejectedOrCanceledCount
) {

    public static SalesOrderOverview from(SalesOrderOverviewCounts counts) {
        return new SalesOrderOverview(
                counts.requestedCount() + counts.approvedCount(),
                counts.requestedCount(),
                counts.requestedUrgentCount(),
                counts.approvedCount(),
                counts.approvedOverdueCount(),
                counts.overdueCount(),
                counts.receivedCount(),
                counts.rejectedOrCanceledCount());
    }
}
