package com.preber.erpinventory.dashboard.api.dto.response;

import com.preber.erpinventory.dashboard.api.dto.request.DashboardPeriod;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.util.List;

@Schema(description = "지점 대시보드 현장 출고 내역")
public record BranchFieldOutboundDashboardResponse(
        @Schema(description = "조회 기간 (TODAY: 오늘, LAST_7_DAYS: 오늘 포함 최근 7일)", example = "TODAY")
        DashboardPeriod period,

        @Schema(description = "조회 시작일 (서울 날짜, 포함)", example = "2026-12-20")
        LocalDate startDate,

        @Schema(description = "조회 종료일 (서울 날짜, 포함, 항상 오늘)", example = "2026-12-20")
        LocalDate endDate,

        @Schema(description = "KPI 카드 (조회 기간과 무관)")
        FieldOutboundKpiResponse kpi,

        @Schema(description = "선택 기간 요약")
        FieldOutboundSummaryResponse summary,

        @Schema(description = "선택 기간의 현장 출고 이력 (기록 일시 내림차순, 최대 100건)")
        List<FieldOutboundMovementResponse> movements,

        @Schema(description = "100건 밖에 이력이 더 있으면 true", example = "false")
        boolean hasMore
) {
}
