package com.preber.erpinventory.dashboard.api.dto.response;

import com.preber.erpinventory.stock.api.dto.response.StockStatus;
import com.preber.erpinventory.stock.api.dto.response.StockSummaryResponse;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "부족 재고 한 행 (지점 창고의 부품 재고)")
public record LowStockItemResponse(
        @Schema(description = "재고 ID", example = "5012")
        Long stockId,

        @Schema(description = "부품 ID (발주 요청 등록에 사용)", example = "31")
        Long itemId,

        @Schema(description = "부품 코드", example = "ENG-OIL-5W30-1L")
        String itemSku,

        @Schema(description = "부품명 (Item에서 부품을 찾지 못하면 null)", example = "엔진오일 5W-30 1L", nullable = true)
        String itemName,

        @Schema(description = "부품 단위 (Item에서 부품을 찾지 못하면 null)", example = "EA", nullable = true)
        String unit,

        @Schema(description = "현재고 (예약 포함)", example = "0")
        long currentQuantity,

        @Schema(description = "부품별 안전재고 (Item에서 부품을 찾지 못하면 0)", example = "20")
        long safetyQuantity,

        @Schema(description = "재고 상태 (OUT_OF_STOCK: 없음, LOW: 부족). 부족 재고만 내려 주므로 두 값 중 하나다", example = "OUT_OF_STOCK")
        StockStatus status,

        @Schema(description = "오늘 포함 최근 7일(서울) 이 창고의 현장 출고 수량 합. 없으면 0", example = "6")
        long last7DaysOutboundQuantity
) {

    // 상태와 안전재고는 재고 목록(IV-01)과 같은 계산 결과를 그대로 쓴다.
    public static LowStockItemResponse of(StockSummaryResponse stock, String unit, long last7DaysOutboundQuantity) {
        return new LowStockItemResponse(
                stock.id(),
                stock.itemId(),
                stock.itemSku(),
                stock.itemName(),
                unit,
                stock.currentQuantity(),
                stock.safetyQuantity(),
                stock.status(),
                last7DaysOutboundQuantity);
    }
}
