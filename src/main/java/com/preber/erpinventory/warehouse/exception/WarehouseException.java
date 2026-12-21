package com.preber.erpinventory.warehouse.exception;

import com.preber.erpcommon.web.exception.BusinessException;

public class WarehouseException extends BusinessException {

    public WarehouseException(WarehouseErrorCode errorCode) {
        super(errorCode);
    }
}
