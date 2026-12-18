package com.preber.erpsales.salesorder.exception;

import com.preber.erpcommon.web.exception.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

@Getter
@RequiredArgsConstructor
public enum SalesErrorCode implements ErrorCode {
    // 400 BAD_REQUEST
    INVALID_ARRIVAL_DATE(HttpStatus.BAD_REQUEST, "INVALID_ARRIVAL_DATE", "도착 희망일은 내일부터 60일 이내로 선택해 주세요."),
    // 도착 확인(SO-08)의 도착일. 응답 코드는 도착 희망일 오류와 같은 INVALID_ARRIVAL_DATE이고 안내 문구만 다르다.
    ARRIVAL_DATE_OUT_OF_RANGE(HttpStatus.BAD_REQUEST, "INVALID_ARRIVAL_DATE", "도착일은 승인일부터 오늘까지만 입력할 수 있습니다."),
    DUPLICATE_ITEM(HttpStatus.BAD_REQUEST, "DUPLICATE_ITEM", "같은 부품을 두 번 이상 요청할 수 없습니다. 수량을 합쳐 주세요."),
    TOO_MANY_LINES(HttpStatus.BAD_REQUEST, "TOO_MANY_LINES", "한 번에 요청할 수 있는 부품은 최대 50개입니다."),
    MEMO_REQUIRED(HttpStatus.BAD_REQUEST, "MEMO_REQUIRED", "사유가 기타(OTHER)이면 메모를 입력해 주세요."),
    INVALID_PERIOD(HttpStatus.BAD_REQUEST, "INVALID_PERIOD", "조회 기간은 시작일이 종료일보다 늦을 수 없고 최대 365일입니다."),
    ITEM_UNAVAILABLE(HttpStatus.BAD_REQUEST, "ITEM_UNAVAILABLE", "요청할 수 없는 부품이 있습니다. 표시된 부품을 확인해 주세요."),
    // 404 NOT_FOUND
    SALES_ORDER_NOT_FOUND(HttpStatus.NOT_FOUND, "SALES_ORDER_NOT_FOUND", "지점 발주를 찾을 수 없습니다."),
    // 409 CONFLICT
    SHIP_WAREHOUSE_NOT_MAPPED(HttpStatus.CONFLICT, "SHIP_WAREHOUSE_NOT_MAPPED", "지점 창고에 출고할 공급 창고가 지정되어 있지 않습니다. 관리자에게 문의해 주세요."),
    INVALID_STATUS(HttpStatus.CONFLICT, "INVALID_STATUS", "현재 발주 상태에서는 할 수 없는 작업입니다."),
    INSUFFICIENT_STOCK(HttpStatus.CONFLICT, "INSUFFICIENT_STOCK", "출고 창고의 재고가 부족한 부품이 있습니다. 표시된 부품을 확인해 주세요."),
    VERSION_CONFLICT(HttpStatus.CONFLICT, "VERSION_CONFLICT", "다른 사용자가 먼저 발주를 변경했습니다. 새로고침 후 다시 시도해 주세요."),
    // 503 SERVICE_UNAVAILABLE
    INVENTORY_SERVICE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "INVENTORY_SERVICE_UNAVAILABLE", "창고 정보를 확인할 수 없습니다. 잠시 후 다시 시도해 주세요."),
    // 재고 반영(승인 출고, 도착 입고) 실패. 응답 코드는 창고 조회 실패와 같고 안내 문구만 다르다.
    STOCK_SERVICE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "INVENTORY_SERVICE_UNAVAILABLE", "재고를 반영하지 못했습니다. 잠시 후 다시 시도해 주세요."),
    ITEM_SERVICE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "ITEM_SERVICE_UNAVAILABLE", "부품 정보를 확인할 수 없습니다. 잠시 후 다시 시도해 주세요.");

    private final HttpStatus status;
    private final String code;
    private final String message;
}
