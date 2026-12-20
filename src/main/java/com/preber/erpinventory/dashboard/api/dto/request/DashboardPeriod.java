package com.preber.erpinventory.dashboard.api.dto.request;

import java.time.LocalDate;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** 대시보드 조회 기간. 서울 기준 오늘을 포함해 days일이다. */
@Getter
@RequiredArgsConstructor
public enum DashboardPeriod {
    TODAY(1),
    LAST_7_DAYS(7);

    private final int days;

    // 기간의 첫날. 마지막 날은 항상 오늘이다.
    public LocalDate startDate(LocalDate today) {
        return today.minusDays(days - 1L);
    }
}
