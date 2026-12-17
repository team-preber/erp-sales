package com.preber.erpsales.salesorder.domain.repository;

/**
 * 발주 현황(SO-02) 집계 결과. 대상 발주가 없으면 합계가 null로 오므로 0으로 바꿔 담는다.
 */
public record SalesOrderOverviewCounts(
        long requestedCount,
        long requestedUrgentCount,
        long approvedCount,
        long approvedOverdueCount,
        long overdueCount,
        long receivedCount,
        long rejectedOrCanceledCount
) {

    public static final SalesOrderOverviewCounts EMPTY = new SalesOrderOverviewCounts(0, 0, 0, 0, 0, 0, 0);

    // QueryDSL 생성자 projection용. sum 결과는 Long이고 대상이 없으면 null이다.
    public SalesOrderOverviewCounts(
            Long requestedCount,
            Long requestedUrgentCount,
            Long approvedCount,
            Long approvedOverdueCount,
            Long overdueCount,
            Long receivedCount,
            Long rejectedOrCanceledCount
    ) {
        this(zeroIfNull(requestedCount), zeroIfNull(requestedUrgentCount), zeroIfNull(approvedCount),
                zeroIfNull(approvedOverdueCount), zeroIfNull(overdueCount), zeroIfNull(receivedCount),
                zeroIfNull(rejectedOrCanceledCount));
    }

    private static long zeroIfNull(Long value) {
        return value == null ? 0 : value;
    }
}
