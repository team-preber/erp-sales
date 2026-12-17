package com.preber.erpsales.salesorder.api.dto.response;

import com.preber.erpsales.global.security.SalesUser;
import com.preber.erpsales.salesorder.domain.SalesOrder;
import com.preber.erpsales.salesorder.domain.SalesOrderAction;
import com.preber.erpsales.salesorder.domain.SalesOrderHistory;
import com.preber.erpsales.salesorder.domain.SalesOrderLine;
import com.preber.erpsales.salesorder.domain.SalesOrderStatus;
import com.preber.erpsales.salesorder.domain.Urgency;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

/**
 * 발주 상세 (SO-03)
 * 요약 필드(지연, 품목 수, 총 수량, availableActions)는 SalesOrderSummary가 계산한 값을 그대로 쓴다.
 * 승인, 도착 확인 관련 필드는 그 단계 전이면 null
 */
@Schema(description = "발주 상세")
public record SalesOrderDetail(
        @Schema(description = "발주 ID", example = "1")
        Long id,

        @Schema(description = "발주 번호", example = "SO-2026-0001")
        String orderNumber,

        @Schema(description = "상태", example = "APPROVED")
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

        @Schema(description = "지연 여부", example = "false")
        boolean overdue,

        @Schema(description = "지연 일수 (지연이 아니면 0)", example = "0")
        long overdueDays,

        @Schema(description = "품목 수", example = "2")
        int lineCount,

        @Schema(description = "총 수량", example = "5")
        long totalQuantity,

        @Schema(description = "현재 사용자가 지금 할 수 있는 동작", example = "[\"RECEIVE\"]")
        Set<SalesOrderAction> availableActions,

        @Schema(description = "출고 창고 ID", example = "1")
        Long shippingWarehouseId,

        @Schema(description = "출고 창고명", example = "서울 창고")
        String shippingWarehouseName,

        @Schema(description = "요청 메모", example = "주말 전 도착 부탁드립니다", nullable = true)
        String requestMemo,

        @Schema(description = "승인자 사원 ID (승인 전 null)", example = "10", nullable = true)
        Long approvedByUserId,

        @Schema(description = "승인자 이름 (승인 전 null)", example = "김본사", nullable = true)
        String approvedByName,

        @Schema(description = "승인 일시 (서울 시간, 승인 전 null)", example = "2026-12-14T12:00:00+09:00", nullable = true)
        Instant approvedAt,

        @Schema(description = "실제 도착일 (도착 확인 전 null)", example = "2026-12-15", nullable = true)
        LocalDate arrivalDate,

        @Schema(description = "도착 메모", example = "박스 1개 파손", nullable = true)
        String arrivalMemo,

        @Schema(description = "도착 확인자 사원 ID (도착 확인 전 null)", example = "21", nullable = true)
        Long receivedByUserId,

        @Schema(description = "도착 확인자 이름 (도착 확인 전 null)", example = "박지점", nullable = true)
        String receivedByName,

        @Schema(description = "도착 확인 일시 (서울 시간, 도착 확인 전 null)", example = "2026-12-15T14:00:00+09:00", nullable = true)
        Instant receivedAt,

        @Schema(description = "버전 (상태 변경 요청 시 동시 수정 확인용)", example = "1")
        Long version,

        @Schema(description = "품목 라인 (라인 번호 순)")
        List<Line> lines,

        @Schema(description = "처리 이력 (기록 순)")
        List<History> histories
) {

    // today는 서울 날짜 (BusinessTime.today). 라인과 이력은 이미 읽힌 것을 쓴다.
    public static SalesOrderDetail from(SalesOrder order, SalesUser user, LocalDate today) {
        SalesOrderSummary summary = SalesOrderSummary.from(order, user, today);
        return new SalesOrderDetail(
                summary.id(),
                summary.orderNumber(),
                summary.status(),
                summary.urgency(),
                summary.branchWarehouseId(),
                summary.branchWarehouseName(),
                summary.requestedByUserId(),
                summary.requestedByName(),
                summary.requestedAt(),
                summary.desiredArrivalDate(),
                summary.overdue(),
                summary.overdueDays(),
                summary.lineCount(),
                summary.totalQuantity(),
                summary.availableActions(),
                order.getShippingWarehouseId(),
                order.getShippingWarehouseName(),
                order.getRequestMemo(),
                order.getApprovedByUserId(),
                order.getApprovedByName(),
                order.getApprovedAt(),
                order.getArrivalDate(),
                order.getArrivalMemo(),
                order.getReceivedByUserId(),
                order.getReceivedByName(),
                order.getReceivedAt(),
                order.getVersion(),
                order.getLines().stream().map(Line::from).toList(),
                order.getHistories().stream().map(History::from).toList());
    }

    @Schema(description = "발주 품목 라인 (부품 정보는 요청 시점 스냅샷)")
    public record Line(
            @Schema(description = "라인 번호 (1부터)", example = "1")
            int lineNumber,

            @Schema(description = "부품 ID", example = "214")
            Long itemId,

            @Schema(description = "SKU", example = "EN-FLT-001")
            String itemSku,

            @Schema(description = "품명", example = "오일필터")
            String itemName,

            @Schema(description = "단위", example = "EA")
            String unit,

            @Schema(description = "긴급도", example = "NORMAL")
            Urgency urgency,

            @Schema(description = "수량", example = "3")
            long quantity,

            @Schema(description = "단가", example = "12000.00")
            BigDecimal unitPrice,

            @Schema(description = "라인 금액 (수량 × 단가)", example = "36000.00")
            BigDecimal lineAmount
    ) {

        static Line from(SalesOrderLine line) {
            return new Line(
                    line.getLineNumber(),
                    line.getItemId(),
                    line.getItemSku(),
                    line.getItemName(),
                    line.getUnit(),
                    line.getUrgency(),
                    line.getQuantity(),
                    line.getUnitPrice(),
                    line.getUnitPrice().multiply(BigDecimal.valueOf(line.getQuantity())));
        }
    }

    @Schema(description = "발주 처리 이력")
    public record History(
            @Schema(description = "동작 (REQUEST, APPROVE, REJECT, CANCEL, RECEIVE)", example = "APPROVE")
            SalesOrderAction action,

            @Schema(description = "이전 상태 (요청 등록은 null)", example = "REQUESTED", nullable = true)
            SalesOrderStatus previousStatus,

            @Schema(description = "바뀐 상태", example = "APPROVED")
            SalesOrderStatus newStatus,

            @Schema(description = "반려, 취소 사유 코드", example = "OUT_OF_STOCK", nullable = true)
            String reasonCode,

            @Schema(description = "메모 (반려, 취소 사유 메모 또는 도착 메모)", example = "재고 부족", nullable = true)
            String memo,

            @Schema(description = "처리자 사원 ID", example = "10")
            Long actorUserId,

            @Schema(description = "처리자 이름", example = "김본사")
            String actorName,

            @Schema(description = "처리자 역할", example = "HQ_MANAGER")
            String actorRole,

            @Schema(description = "처리 일시 (서울 시간)", example = "2026-12-14T12:00:00+09:00")
            Instant createdAt
    ) {

        static History from(SalesOrderHistory history) {
            return new History(
                    history.getAction(),
                    history.getPreviousStatus(),
                    history.getNewStatus(),
                    history.getReasonCode(),
                    history.getMemo(),
                    history.getActorUserId(),
                    history.getActorName(),
                    history.getActorRole(),
                    history.getCreatedAt());
        }
    }
}
