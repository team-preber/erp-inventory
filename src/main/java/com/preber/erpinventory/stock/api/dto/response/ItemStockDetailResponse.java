package com.preber.erpinventory.stock.api.dto.response;

import com.preber.erpinventory.stock.domain.model.Stock;
import com.preber.erpinventory.stock.domain.model.StockMovement;
import com.preber.erpinventory.stock.infra.client.item.dto.response.ItemResponse;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

@Schema(description = "부품별 재고 상세")
public record ItemStockDetailResponse(
        @Schema(description = "부품 ID (Item 서비스)", example = "214")
        Long itemId,

        @Schema(description = "부품 코드", example = "ENG-OIL-5W30-1L")
        String itemSku,

        @Schema(description = "부품명", example = "엔진오일 5W-30 1L")
        String itemName,

        @Schema(description = "부품 활성 여부 (비활성 부품은 조회만 할 수 있고 조정할 수 없다)", example = "true")
        boolean itemActive,

        @Schema(description = "분류 경로 (대분류부터 소속 분류까지의 이름)", example = "[\"엔진\", \"오일\"]")
        List<String> categoryPath,

        @Schema(description = "조회 범위 창고의 현재고 합계", example = "245")
        long totalCurrentQuantity,

        @Schema(description = "조회 범위 창고 행별 안전재고 합계 (부품 안전재고 x 창고 행 수)", example = "50")
        long totalSafetyQuantity,

        @Schema(description = "권한 범위 활성 창고의 재고 행 (창고 ID 순서, 없으면 빈 배열)")
        List<WarehouseStockResponse> warehouses,

        @Schema(description = "최근 이동 최대 5건 (기록 일시 내림차순, 비활성 창고 이력 포함, 없으면 빈 배열)")
        List<RecentStockMovementResponse> recentMovements
) {

    public static ItemStockDetailResponse of(ItemResponse item, List<Stock> stocks, List<StockMovement> movements) {
        List<WarehouseStockResponse> warehouses = stocks.stream()
                .map(stock -> WarehouseStockResponse.of(stock, item.safetyQuantity()))
                .toList();
        long totalCurrentQuantity = stocks.stream().mapToLong(Stock::getCurrentQuantity).sum();
        return new ItemStockDetailResponse(
                item.id(),
                item.sku(),
                item.name(),
                item.active(),
                item.categoryPath(),
                totalCurrentQuantity,
                item.safetyQuantity() * stocks.size(),
                warehouses,
                movements.stream().map(RecentStockMovementResponse::from).toList());
    }
}
