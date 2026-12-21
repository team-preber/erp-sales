package com.preber.erpsales.salesorder.exception;

import com.preber.erpcommon.web.response.ErpResponse.FieldErrorResponse;
import java.util.List;
import lombok.Getter;

/**
 * 문제 라인 목록(errors)을 함께 응답하는 Sales 예외
 * 공통 BusinessException은 필드별 오류를 담지 못해 따로 가진다. SalesExceptionHandler가 errors 배열로 응답한다.
 */
@Getter
public abstract class SalesLineErrorException extends SalesException {

    private final List<FieldErrorResponse> errors;

    protected SalesLineErrorException(SalesErrorCode errorCode, List<FieldErrorResponse> errors) {
        super(errorCode);
        this.errors = List.copyOf(errors);
    }
}
