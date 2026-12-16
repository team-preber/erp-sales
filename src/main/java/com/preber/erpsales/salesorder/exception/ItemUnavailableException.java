package com.preber.erpsales.salesorder.exception;

import com.preber.erpcommon.web.response.ErpResponse.FieldErrorResponse;
import java.util.List;
import lombok.Getter;

/**
 * 400 ITEM_UNAVAILABLE: 미등록 또는 비활성 부품
 * 공통 BusinessException은 필드별 오류를 담지 못해, 문제 라인 목록(errors)을 따로 가진다.
 * SalesExceptionHandler가 errors 배열로 응답한다.
 */
@Getter
public class ItemUnavailableException extends SalesException {

    private final List<FieldErrorResponse> errors;

    public ItemUnavailableException(List<FieldErrorResponse> errors) {
        super(SalesErrorCode.ITEM_UNAVAILABLE);
        this.errors = List.copyOf(errors);
    }
}
