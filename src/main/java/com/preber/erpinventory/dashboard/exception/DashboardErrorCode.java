package com.preber.erpinventory.dashboard.exception;

import com.preber.erpcommon.web.exception.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

@Getter
@RequiredArgsConstructor
public enum DashboardErrorCode implements ErrorCode {
    DASHBOARD_SERVICE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "DASHBOARD_SERVICE_UNAVAILABLE", "대시보드 지표를 조회하지 못했습니다. 잠시 후 다시 시도해 주세요.");

    private final HttpStatus status;
    private final String code;
    private final String message;
}
