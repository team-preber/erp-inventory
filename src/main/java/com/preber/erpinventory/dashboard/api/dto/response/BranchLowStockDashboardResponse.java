package com.preber.erpinventory.dashboard.api.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

@Schema(description = "지점 대시보드 부족 재고")
public record BranchLowStockDashboardResponse(
        @Schema(description = "부족 재고 행 수 (무재고 포함, LOW + OUT_OF_STOCK). 재고 현황(IV-02)의 lowStockCount는 LOW만 세므로 값이 다르다",
                example = "3")
        long lowStockCount,

        @Schema(description = "무재고(OUT_OF_STOCK) 행 수", example = "1")
        long outOfStockCount,

        @Schema(description = "부족 재고 목록 (무재고 먼저, 그다음 현재고/안전재고 비율 오름차순, 동률은 재고 ID 오름차순, 페이징 없음)")
        List<LowStockItemResponse> items
) {
}
