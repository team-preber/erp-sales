package com.preber.erpsales.salesorder.api.dto.response;

import com.preber.erpsales.global.security.SalesUser;
import com.preber.erpsales.salesorder.domain.SalesOrder;
import com.preber.erpsales.salesorder.domain.SalesOrderAction;
import com.preber.erpsales.salesorder.domain.SalesOrderActionPolicy;
import com.preber.erpsales.salesorder.domain.SalesOrderLine;
import com.preber.erpsales.salesorder.domain.SalesOrderStatus;
import com.preber.erpsales.salesorder.domain.Urgency;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Set;

/**
 * 발주 요약 (SO-01 목록 행, SO-04 등록 응답)
 */
@Schema(description = "발주 요약")
public record SalesOrderSummary(
        @Schema(description = "발주 ID", example = "1")
        Long id,

        @Schema(description = "발주 번호", example = "SO-2026-0001")
        String orderNumber,

        @Schema(description = "상태", example = "REQUESTED")
        SalesOrderStatus status,

        @Schema(description = "긴급도", example = "NORMAL")
        Urgency urgency,

        @Schema(description = "요청 지점 창고 ID", example = "102")
        Long branchWarehouseId,

        @Schema(description = "요청 지점 창고명", example = "강남 지점")
        String branchWarehouseName,

        @Schema(description = "요청자 사원 ID", example = "20")
        Long requestedByUserId,

        @Schema(description = "요청자 이름", example = "이지점")
        String requestedByName,

        @Schema(description = "요청 일시 (서울 시간)", example = "2026-12-14T10:00:00+09:00")
        Instant requestedAt,

        @Schema(description = "도착 희망일", example = "2026-12-20")
        LocalDate desiredArrivalDate,

        @Schema(description = "지연 여부 (요청 또는 승인 상태이고 도착 희망일이 오늘보다 이전)", example = "false")
        boolean overdue,

        @Schema(description = "지연 일수 (지연이 아니면 0)", example = "0")
        long overdueDays,

        @Schema(description = "품목 수", example = "2")
        int lineCount,

        @Schema(description = "총 수량", example = "5")
        long totalQuantity,

        @Schema(description = "현재 사용자가 지금 할 수 있는 동작 (APPROVE, REJECT, CANCEL, RECEIVE)", example = "[\"CANCEL\"]")
        Set<SalesOrderAction> availableActions
) {

    // today는 서울 날짜 (BusinessTime.today)
    public static SalesOrderSummary from(SalesOrder order, SalesUser user, LocalDate today) {
        long overdueDays = overdueDays(order, today);
        return new SalesOrderSummary(
                order.getId(),
                order.getOrderNumber(),
                order.getStatus(),
                order.getUrgency(),
                order.getBranchWarehouseId(),
                order.getBranchWarehouseName(),
                order.getRequestedByUserId(),
                order.getRequestedByName(),
                order.getRequestedAt(),
                order.getDesiredArrivalDate(),
                overdueDays > 0,
                overdueDays,
                order.getLines().size(),
                order.getLines().stream().mapToLong(SalesOrderLine::getQuantity).sum(),
                SalesOrderActionPolicy.availableActions(order, user));
    }

    // 도착 대기 중(REQUESTED, APPROVED)인데 도착 희망일이 지났으면 지난 일수
    private static long overdueDays(SalesOrder order, LocalDate today) {
        boolean waiting = order.getStatus() == SalesOrderStatus.REQUESTED
                || order.getStatus() == SalesOrderStatus.APPROVED;
        if (!waiting || !order.getDesiredArrivalDate().isBefore(today)) {
            return 0;
        }
        return ChronoUnit.DAYS.between(order.getDesiredArrivalDate(), today);
    }
}
