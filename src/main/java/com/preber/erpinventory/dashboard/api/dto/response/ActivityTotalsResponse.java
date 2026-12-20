package com.preber.erpinventory.dashboard.api.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

@Schema(description = "기간 전체 본사 입출고 주문 수")
public record ActivityTotalsResponse(
        @Schema(description = "PO 입고 주문 수 합계", example = "10")
        long inboundCount,

        @Schema(description = "SO 출고 주문 수 합계", example = "31")
        long outboundCount
) {

    public static ActivityTotalsResponse from(List<DailyActivityResponse> days) {
        return new ActivityTotalsResponse(
                days.stream().mapToLong(DailyActivityResponse::inboundCount).sum(),
                days.stream().mapToLong(DailyActivityResponse::outboundCount).sum());
    }
}
