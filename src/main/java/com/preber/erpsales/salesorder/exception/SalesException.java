package com.preber.erpsales.salesorder.exception;

import com.preber.erpcommon.web.exception.BusinessException;

public class SalesException extends BusinessException {
    public SalesException(SalesErrorCode errorCode) {
        super(errorCode);
    }
}
