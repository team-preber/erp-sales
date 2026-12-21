package com.preber.erpsales.global.exception;

import com.preber.erpcommon.web.response.ErpResponse;
import com.preber.erpsales.salesorder.exception.SalesErrorCode;
import com.preber.erpsales.salesorder.exception.SalesLineErrorException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 공통 GlobalExceptionHandler가 처리하지 못하는 Sales 예외 응답
 * BusinessException 처리보다 먼저 잡도록 우선순위를 높인다. HTTP 상태는 ErpResponseAdvice가 본문 status로 맞춘다.
 */
@Slf4j
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class SalesExceptionHandler {

    // 문제 라인을 errors 배열에 담아 응답 (400 ITEM_UNAVAILABLE, 409 INSUFFICIENT_STOCK)
    @ExceptionHandler(SalesLineErrorException.class)
    public ErpResponse<Void> handleLineErrors(SalesLineErrorException exception) {
        return ErpResponse.failure(exception.getErrorCode(), exception.getErrors());
    }

    // 같은 발주를 다른 요청이 먼저 바꿔 버전이 맞지 않으면 409 VERSION_CONFLICT
    @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
    public ErpResponse<Void> handleOptimisticLock(ObjectOptimisticLockingFailureException exception) {
        log.info("발주 동시 변경 충돌. {}", exception.getMessage());
        return ErpResponse.failure(SalesErrorCode.VERSION_CONFLICT);
    }
}
