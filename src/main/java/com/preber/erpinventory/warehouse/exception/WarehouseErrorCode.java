package com.preber.erpinventory.warehouse.exception;

import com.preber.erpcommon.web.exception.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

@Getter
@RequiredArgsConstructor
public enum WarehouseErrorCode implements ErrorCode {
    WAREHOUSE_NOT_FOUND(HttpStatus.NOT_FOUND, "WAREHOUSE_NOT_FOUND", "창고를 찾을 수 없습니다."),
    BRANCH_WAREHOUSE_NOT_FOUND(HttpStatus.NOT_FOUND, "BRANCH_WAREHOUSE_NOT_FOUND", "소속 지점 창고를 찾을 수 없습니다."),
    WAREHOUSE_ACCESS_DENIED(HttpStatus.FORBIDDEN, "WAREHOUSE_ACCESS_DENIED", "소속 지점 창고만 조회할 수 있습니다."),
    INVALID_SUPPLY_WAREHOUSE(HttpStatus.BAD_REQUEST, "INVALID_SUPPLY_WAREHOUSE", "담당 공급 창고가 올바르지 않습니다."),
    SUPPLY_WAREHOUSE_NOT_FOUND(HttpStatus.BAD_REQUEST, "SUPPLY_WAREHOUSE_NOT_FOUND", "담당 공급 창고를 찾을 수 없습니다."),
    SUPPLY_WAREHOUSE_INACTIVE(HttpStatus.CONFLICT, "SUPPLY_WAREHOUSE_INACTIVE", "담당 공급 창고가 비활성 상태입니다."),
    WAREHOUSE_HAS_ACTIVE_BRANCHES(HttpStatus.CONFLICT, "WAREHOUSE_HAS_ACTIVE_BRANCHES", "활성 지점 창고가 담당하는 권역 창고는 비활성화할 수 없습니다."),
    LAST_ACTIVE_HQ_WAREHOUSE(HttpStatus.CONFLICT, "LAST_ACTIVE_HQ_WAREHOUSE", "마지막 활성 권역 창고는 비활성화할 수 없습니다."),
    WAREHOUSE_HAS_IN_PROGRESS_PURCHASE_ORDERS(HttpStatus.CONFLICT, "WAREHOUSE_HAS_IN_PROGRESS_PURCHASE_ORDERS", "진행 중인 구매 주문이 있는 창고는 비활성화할 수 없습니다."),
    PURCHASE_ORDER_CHECK_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "PURCHASE_ORDER_CHECK_UNAVAILABLE", "구매 주문 정보를 확인할 수 없어 처리하지 못했습니다. 잠시 후 다시 시도해 주세요.");

    private final HttpStatus status;
    private final String code;
    private final String message;
}
