package com.preber.erpinventory.dashboard.api.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

/** 지점 대시보드 현장 출고 KPI 카드. 조회 기간과 관계없이 항상 오늘과 최근 7일 값이다. */
@Schema(description = "현장 출고 KPI (조회 기간과 무관)")
public record FieldOutboundKpiResponse(
        @Schema(description = "오늘 현장 출고 건수 (고유 작업 번호 수)", example = "3")
        long todayWorkOrderCount,

        @Schema(description = "오늘 현장 출고 수량 합", example = "12")
        long todayTotalQuantity,

        @Schema(description = "최근 7일(오늘 포함) 현장 출고 건수 (고유 작업 번호 수)", example = "18")
        long last7DaysWorkOrderCount
) {
}
