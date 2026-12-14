package com.preber.erpinventory.stock.exception;

import com.preber.erpcommon.web.exception.BusinessException;

public class StockException extends BusinessException {

    public StockException(StockErrorCode errorCode) {
        super(errorCode);
    }
}
