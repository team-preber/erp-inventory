package com.preber.erpinventory.dashboard.api.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;

@Schema(description = "일별 본사 입출고 주문 수")
public record DailyActivityResponse(
        @Schema(description = "날짜 (서울 기준)", example = "2026-12-20")
        LocalDate date,

        @Schema(description = "그날 PO 입고 주문 수", example = "2")
        long inboundCount,

        @Schema(description = "그날 SO 출고 주문 수", example = "5")
        long outboundCount
) {

    public static DailyActivityResponse of(LocalDate date, long inboundCount, long outboundCount) {
        return new DailyActivityResponse(date, inboundCount, outboundCount);
    }
}
