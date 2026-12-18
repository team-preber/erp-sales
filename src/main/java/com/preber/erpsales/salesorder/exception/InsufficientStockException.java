package com.preber.erpsales.salesorder.exception;

import com.preber.erpcommon.web.response.ErpResponse.FieldErrorResponse;
import java.util.List;

/**
 * 409 INSUFFICIENT_STOCK: 승인 출고 시 출고 창고 재고 부족. Inventory가 준 라인별 errors를 그대로 응답한다.
 */
public class InsufficientStockException extends SalesLineErrorException {

    public InsufficientStockException(List<FieldErrorResponse> errors) {
        super(SalesErrorCode.INSUFFICIENT_STOCK, errors);
    }
}
