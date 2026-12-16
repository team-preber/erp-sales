package com.preber.erpsales.salesorder.exception;

import com.preber.erpcommon.web.exception.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

@Getter
@RequiredArgsConstructor
public enum SalesErrorCode implements ErrorCode {
    // 404 NOT_FOUND
    SALES_ORDER_NOT_FOUND(HttpStatus.NOT_FOUND, "SALES_ORDER_NOT_FOUND", "지점 발주를 찾을 수 없습니다."),
    // 409 CONFLICT
    INVALID_STATUS(HttpStatus.CONFLICT, "INVALID_STATUS", "현재 발주 상태에서는 할 수 없는 작업입니다."),
    VERSION_CONFLICT(HttpStatus.CONFLICT, "VERSION_CONFLICT", "다른 사용자가 먼저 발주를 변경했습니다. 새로고침 후 다시 시도해 주세요."),
    // 503 SERVICE_UNAVAILABLE
    INVENTORY_SERVICE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "INVENTORY_SERVICE_UNAVAILABLE", "창고 정보를 확인할 수 없습니다. 잠시 후 다시 시도해 주세요."),
    ITEM_SERVICE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "ITEM_SERVICE_UNAVAILABLE", "부품 정보를 확인할 수 없습니다. 잠시 후 다시 시도해 주세요.");

    private final HttpStatus status;
    private final String code;
    private final String message;
}
