package com.preber.erpsales.global.exception;

import com.preber.erpcommon.web.response.ErpResponse;
import com.preber.erpsales.salesorder.exception.ItemUnavailableException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 공통 GlobalExceptionHandler가 처리하지 못하는 Sales 예외 응답
 * BusinessException 처리보다 먼저 잡도록 우선순위를 높인다. HTTP 상태는 ErpResponseAdvice가 본문 status로 맞춘다.
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class SalesExceptionHandler {

    // 문제 부품 라인을 errors 배열에 담아 400 ITEM_UNAVAILABLE로 응답
    @ExceptionHandler(ItemUnavailableException.class)
    public ErpResponse<Void> handleItemUnavailable(ItemUnavailableException exception) {
        return ErpResponse.failure(exception.getErrorCode(), exception.getErrors());
    }
}
