package com.preber.erpsales.salesorder.domain.fixture;

import com.preber.erpsales.salesorder.domain.Actor;
import com.preber.erpsales.salesorder.domain.SalesOrder;
import com.preber.erpsales.salesorder.domain.SalesOrderLineDraft;
import com.preber.erpsales.salesorder.domain.SalesOrderStatus;
import com.preber.erpsales.salesorder.domain.Urgency;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * 테스트용 지점 발주
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class SalesOrderFixture {

    public static final Actor BRANCH_STAFF = new Actor(20L, "이지점", "BRANCH_STAFF");
    public static final Actor HQ_MANAGER = new Actor(10L, "김본사", "HQ_MANAGER");
    public static final Actor BRANCH_MANAGER = new Actor(21L, "박지점", "BRANCH_MANAGER");

    public static final Instant REQUESTED_AT = Instant.parse("2026-12-14T01:00:00Z");
    public static final Instant APPROVED_AT = Instant.parse("2026-12-14T03:00:00Z");
    public static final Instant RECEIVED_AT = Instant.parse("2026-12-15T05:00:00Z");
    public static final LocalDate ARRIVAL_DATE = LocalDate.of(2026, 12, 15);

    public static SalesOrderLineDraft line(Long itemId, Urgency urgency) {
        return new SalesOrderLineDraft(
                itemId, "SKU-" + itemId, "부품" + itemId, "EA", new BigDecimal("1500.00"), urgency, 3L);
    }

    public static SalesOrder requested(List<SalesOrderLineDraft> lines) {
        return SalesOrder.builder()
                .orderNumber("SO-2026-0001")
                .branchWarehouseId(2L)
                .branchWarehouseName("강남지점")
                .shippingWarehouseId(1L)
                .shippingWarehouseName("본사 중앙창고")
                .desiredArrivalDate(LocalDate.of(2026, 12, 20))
                .requestMemo("주말 전 도착 부탁드립니다")
                .requester(BRANCH_STAFF)
                .requestedAt(REQUESTED_AT)
                .lines(lines)
                .build();
    }

    public static SalesOrder requested() {
        return requested(List.of(line(100L, Urgency.NORMAL), line(101L, Urgency.NORMAL)));
    }

    // 허용된 전이만 거쳐 원하는 상태의 발주를 만든다.
    public static SalesOrder inStatus(SalesOrderStatus status) {
        SalesOrder salesOrder = requested();
        switch (status) {
            case REQUESTED -> {
            }
            case APPROVING -> salesOrder.startApproval();
            case APPROVED -> salesOrder.approve(HQ_MANAGER, APPROVED_AT);
            case REJECTED -> salesOrder.reject(HQ_MANAGER, "OUT_OF_STOCK", null, APPROVED_AT);
            case CANCELED -> salesOrder.cancel(BRANCH_STAFF, "CHANGED_PLAN", null, APPROVED_AT);
            case RECEIVING -> {
                salesOrder.approve(HQ_MANAGER, APPROVED_AT);
                salesOrder.startReceiving();
            }
            case RECEIVED -> {
                salesOrder.approve(HQ_MANAGER, APPROVED_AT);
                salesOrder.receive(BRANCH_MANAGER, ARRIVAL_DATE, null, RECEIVED_AT);
            }
        }
        return salesOrder;
    }
}
