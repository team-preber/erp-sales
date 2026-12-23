package com.preber.erpsales.salesorder.domain;

import java.util.EnumSet;
import java.util.Set;

/**
 * 지점 발주 상태와 전이 규칙.
 *
 * <pre>
 * REQUESTED -> APPROVED  : 승인(출고 창고 재고 차감, 도착 대기)
 * REQUESTED -> REJECTED  : 반려
 * REQUESTED -> CANCELED  : 요청 취소
 * APPROVED  -> RECEIVED  : 도착 확인(지점 창고 재고 증가)
 * REJECTED, CANCELED, RECEIVED 는 종료 상태
 *
 * 재고 반영을 메시지로 요청하면 결과가 올 때까지 처리 중 상태를 거친다.
 * REQUESTED -> APPROVING -> APPROVED, 출고 실패면 REQUESTED로 되돌림
 * APPROVED  -> RECEIVING -> RECEIVED, 입고 실패면 APPROVED로 되돌림
 * 처리 중에는 승인, 반려, 취소, 도착 확인을 새로 할 수 없다.
 * </pre>
 */
public enum SalesOrderStatus {
    REQUESTED,
    APPROVING,
    APPROVED,
    REJECTED,
    CANCELED,
    RECEIVING,
    RECEIVED;

    // 아직 도착 전인 상태: 도착 희망일이 지나면 지연으로 본다.
    public boolean isAwaitingArrival() {
        return awaitingArrival().contains(this);
    }

    public static Set<SalesOrderStatus> awaitingArrival() {
        return EnumSet.of(REQUESTED, APPROVING, APPROVED, RECEIVING);
    }

    // 메시지로 요청한 재고 반영의 결과를 기다리는 상태
    public boolean isProcessing() {
        return this == APPROVING || this == RECEIVING;
    }

    public boolean canTransitTo(SalesOrderStatus target) {
        return allowedTargets().contains(target);
    }

    // 처리 중 상태면 재고 반영을 요청하기 전 상태, 그 밖에는 자기 자신
    SalesOrderStatus beforeStockRequest() {
        return switch (this) {
            case APPROVING -> REQUESTED;
            case RECEIVING -> APPROVED;
            case REQUESTED, APPROVED, REJECTED, CANCELED, RECEIVED -> this;
        };
    }

    // 동작으로 갈 수 있는 상태. 실패로 되돌리는 것은 동작이 아니므로 넣지 않는다 (RECEIVING에서 승인되는 것을 막는다).
    private Set<SalesOrderStatus> allowedTargets() {
        return switch (this) {
            case REQUESTED -> EnumSet.of(APPROVING, APPROVED, REJECTED, CANCELED);
            case APPROVING -> EnumSet.of(APPROVED);
            case APPROVED -> EnumSet.of(RECEIVING, RECEIVED);
            case RECEIVING -> EnumSet.of(RECEIVED);
            case REJECTED, CANCELED, RECEIVED -> EnumSet.noneOf(SalesOrderStatus.class);
        };
    }
}
