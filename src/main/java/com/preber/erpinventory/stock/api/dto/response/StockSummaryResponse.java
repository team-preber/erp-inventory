package com.preber.erpinventory.stock.api.dto.response;

import com.preber.erpinventory.stock.domain.model.Stock;
import com.preber.erpinventory.stock.domain.repository.StockQueryDto;
import com.preber.erpinventory.stock.infra.client.item.dto.response.ItemResponse;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

@Schema(description = "재고 요약 (창고별 부품 재고 한 행)")
public record StockSummaryResponse(
        @Schema(description = "재고 ID", example = "101")
        Long id,

        @Schema(description = "부품 ID (Item 서비스)", example = "214")
        Long itemId,

        @Schema(description = "부품 코드", example = "ENG-OIL-5W30-1L")
        String itemSku,

        @Schema(description = "부품명 (Item에서 부품을 찾지 못하면 null)", example = "엔진오일 5W-30 1L", nullable = true)
        String itemName,

        @Schema(description = "창고 ID", example = "1")
        Long warehouseId,

        @Schema(description = "창고명", example = "서울 창고")
        String warehouseName,

        @Schema(description = "현재고 (예약 포함)", example = "245")
        long currentQuantity,

        @Schema(description = "부품별 안전재고 (모든 창고 같은 값, Item에서 부품을 찾지 못하면 0)", example = "50")
        long safetyQuantity,

        @Schema(description = "재고 상태 (OUT_OF_STOCK: 없음, LOW: 부족, NORMAL: 정상, OVERSTOCK: 과잉)", example = "OVERSTOCK")
        StockStatus status,

        @Schema(description = "최근 조정 일시 (조정 이력이 없으면 null)", example = "2026-12-07T10:30:00+09:00", nullable = true)
        Instant lastAdjustedAt
) {

    // item이 null이면 Item에서 찾지 못한 부품이다. 현재 값으로 표시명을 꾸미지 않고 비워 둔다.
    public static StockSummaryResponse of(StockQueryDto stock, ItemResponse item) {
        long safetyQuantity = item == null ? 0 : item.safetyQuantity();
        return new StockSummaryResponse(
                stock.id(),
                stock.itemId(),
                stock.itemSku(),
                item == null ? null : item.name(),
                stock.warehouseId(),
                stock.warehouseName(),
                stock.currentQuantity(),
                safetyQuantity,
                StockStatus.of(stock.currentQuantity(), safetyQuantity),
                stock.lastAdjustedAt());
    }

    public static StockSummaryResponse of(Stock stock, ItemResponse item, Instant lastAdjustedAt) {
        return new StockSummaryResponse(
                stock.getId(),
                stock.getItemId(),
                stock.getItemSku(),
                item.name(),
                stock.getWarehouse().getId(),
                stock.getWarehouse().getName(),
                stock.getCurrentQuantity(),
                item.safetyQuantity(),
                StockStatus.of(stock.getCurrentQuantity(), item.safetyQuantity()),
                lastAdjustedAt);
    }
}
