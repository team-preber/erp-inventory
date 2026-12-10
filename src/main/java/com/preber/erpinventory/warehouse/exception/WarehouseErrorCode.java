package com.preber.erpinventory.warehouse.exception;

import com.preber.erpcommon.web.exception.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

@Getter
@RequiredArgsConstructor
public enum WarehouseErrorCode implements ErrorCode {
    INVALID_SUPPLY_WAREHOUSE(HttpStatus.BAD_REQUEST, "INVALID_SUPPLY_WAREHOUSE", "담당 공급 창고가 올바르지 않습니다.");

    private final HttpStatus status;
    private final String code;
    private final String message;
}
