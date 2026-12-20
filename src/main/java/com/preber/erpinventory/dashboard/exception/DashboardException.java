package com.preber.erpinventory.dashboard.exception;

import com.preber.erpcommon.web.exception.BusinessException;

public class DashboardException extends BusinessException {

    public DashboardException(DashboardErrorCode errorCode) {
        super(errorCode);
    }
}
