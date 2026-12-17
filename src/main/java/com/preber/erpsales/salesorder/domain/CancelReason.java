package com.preber.erpsales.salesorder.domain;

/**
 * 요청 취소 사유 (SO-07). OTHER면 메모 필수
 * 이력 reason_code(VARCHAR 20)에 이름 그대로 저장한다.
 */
public enum CancelReason {
    BRANCH_WITHDRAWN,
    INPUT_ERROR,
    DUPLICATE_REQUEST,
    STOCK_UNAVAILABLE,
    OTHER
}
