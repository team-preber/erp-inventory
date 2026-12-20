package com.preber.erpinventory.dashboard.api.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

@Schema(description = "최근 7일 본사 입출고 집계")
public record RecentActivitySummaryResponse(
        @Schema(description = "일별 건수, 날짜 오름차순, 항상 7개")
        List<DailyActivityResponse> days,

        @Schema(description = "7일 합계")
        ActivityTotalsResponse totals
) {

    public static RecentActivitySummaryResponse from(List<DailyActivityResponse> days) {
        return new RecentActivitySummaryResponse(days, ActivityTotalsResponse.from(days));
    }
}
