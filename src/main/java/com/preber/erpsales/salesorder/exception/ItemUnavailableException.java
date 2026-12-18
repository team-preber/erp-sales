package com.preber.erpsales.salesorder.exception;

import com.preber.erpcommon.web.response.ErpResponse.FieldErrorResponse;
import java.util.List;

/**
 * 400 ITEM_UNAVAILABLE: 미등록 또는 비활성 부품. 문제 라인을 errors로 응답한다.
 */
public class ItemUnavailableException extends SalesLineErrorException {

    public ItemUnavailableException(List<FieldErrorResponse> errors) {
        super(SalesErrorCode.ITEM_UNAVAILABLE, errors);
    }
}
