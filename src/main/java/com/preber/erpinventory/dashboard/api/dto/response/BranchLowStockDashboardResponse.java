package com.preber.erpinventory.dashboard.api.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

@Schema(description = "지점 대시보드 부족 재고")
public record BranchLowStockDashboardResponse(
        @Schema(description = "부족 재고 행 수 (현재고가 안전재고 미만, 안전재고가 있는 무재고 포함). 재고 목록의 LOW 필터 결과 수와 같다",
                example = "3")
        long lowStockCount,

        @Schema(description = "부족 재고 중 무재고(현재고 0) 행 수. lowStockCount에 포함되며 안전재고 0인 무재고는 세지 않는다", example = "1")
        long outOfStockCount,

        @Schema(description = "부족 재고 목록 (lowStockCount와 같은 행, 무재고 먼저, 그다음 현재고/안전재고 비율 오름차순, 동률은 재고 ID 오름차순, 페이징 없음)")
        List<LowStockItemResponse> items
) {
}
