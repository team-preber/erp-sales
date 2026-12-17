package com.preber.erpsales.salesorder.domain;

/**
 * 반려 사유 (SO-06). OTHER면 메모 필수
 * 이력 reason_code(VARCHAR 20)에 이름 그대로 저장한다.
 */
public enum RejectReason {
    OUT_OF_STOCK,
    POLICY_VIOLATION,
    DUPLICATE_REQUEST,
    OTHER
}
