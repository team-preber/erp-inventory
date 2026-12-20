package com.preber.erpinventory.dashboard.api.dto.response;

import com.preber.erpinventory.stock.domain.model.FieldOutboundReason;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.Map;

/** 선택한 기간의 현장 출고 요약. 건수는 고유 작업 번호 수이고, 사유는 등록마다 하나라 사유별 건수도 작업 번호로 센다. */
@Schema(description = "선택 기간의 현장 출고 요약")
public record FieldOutboundSummaryResponse(
        @Schema(description = "현장 출고 건수 (고유 작업 번호 수)", example = "5")
        long workOrderCount,

        @Schema(description = "현장 출고 수량 합", example = "21")
        long totalQuantity,

        @Schema(description = "사유별 건수 (REPAIR, REPLACEMENT, INSPECTION, OTHER 네 키 모두, 없으면 0)",
                example = "{\"REPAIR\": 2, \"REPLACEMENT\": 1, \"INSPECTION\": 2, \"OTHER\": 0}")
        Map<FieldOutboundReason, Long> reasonCounts,

        @Schema(description = "현장 출고 금액 합 (원, 출고 당시 단가 기준). BRANCH_STAFF이면 null",
                example = "385000", nullable = true)
        Long totalAmount
) {
}
