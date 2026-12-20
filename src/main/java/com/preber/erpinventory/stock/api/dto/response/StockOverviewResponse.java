package com.preber.erpinventory.stock.api.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "재고 현황 KPI (권한 범위의 활성 창고 기준)")
public record StockOverviewResponse(
        @Schema(description = "재고 행이 있는 활성 부품 종류 수", example = "40")
        long totalSkuCount,

        @Schema(description = "부족 재고 행 수 (현재고가 안전재고 미만, 안전재고가 있는 무재고 포함)", example = "110")
        long lowStockCount,

        @Schema(description = "무재고(현재고 0) 재고 행 수", example = "49")
        long outOfStockCount,

        @Schema(description = "최근 7일(오늘 포함, 서울 달력 기준) 조정 이력 수", example = "0")
        long recentAdjustmentCount
) {

    public static StockOverviewResponse of(long totalSkuCount, long lowStockCount, long outOfStockCount,
                                           long recentAdjustmentCount) {
        return new StockOverviewResponse(totalSkuCount, lowStockCount, outOfStockCount, recentAdjustmentCount);
    }
}
