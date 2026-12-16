package com.preber.erpsales.salesorder.domain;

import java.util.EnumSet;
import java.util.Set;

/**
 * 지점 발주 상태와 전이 규칙.
 *
 * <pre>
 * REQUESTED → APPROVED : 승인(출고 창고 재고 차감, 도착 대기)
 * REQUESTED → REJECTED : 반려
 * REQUESTED → CANCELED : 요청 취소
 * APPROVED  → RECEIVED : 도착 확인(지점 창고 재고 증가)
 * REJECTED, CANCELED, RECEIVED 는 종료 상태
 * </pre>
 */
public enum SalesOrderStatus {
    REQUESTED,
    APPROVED,
    REJECTED,
    CANCELED,
    RECEIVED;

    // 도착 대기(REQUESTED, APPROVED): 도착 희망일이 지나면 지연으로 본다.
    public boolean isAwaitingArrival() {
        return this == REQUESTED || this == APPROVED;
    }

    public static Set<SalesOrderStatus> awaitingArrival() {
        return EnumSet.of(REQUESTED, APPROVED);
    }

    public boolean canTransitTo(SalesOrderStatus target) {
        return allowedTargets().contains(target);
    }

    private Set<SalesOrderStatus> allowedTargets() {
        return switch (this) {
            case REQUESTED -> EnumSet.of(APPROVED, REJECTED, CANCELED);
            case APPROVED -> EnumSet.of(RECEIVED);
            case REJECTED, CANCELED, RECEIVED -> EnumSet.noneOf(SalesOrderStatus.class);
        };
    }
}
