package com.preber.erpinventory.stock.api.dto.response;

import com.preber.erpinventory.stock.domain.model.Stock;
import com.preber.erpinventory.warehouse.domain.model.WarehouseType;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "부품의 창고별 재고")
public record WarehouseStockResponse(
        @Schema(description = "재고 ID", example = "101")
        Long id,

        @Schema(description = "창고 ID", example = "1")
        Long warehouseId,

        @Schema(description = "창고명", example = "서울 창고")
        String warehouseName,

        @Schema(description = "창고 유형 (HQ: 권역 창고, BRANCH: 지점 창고)", example = "HQ")
        WarehouseType warehouseType,

        @Schema(description = "현재고 (예약 포함)", example = "245")
        long currentQuantity,

        @Schema(description = "부품별 안전재고 (모든 창고 행 같은 값)", example = "50")
        long safetyQuantity,

        @Schema(description = "재고 상태 (OUT_OF_STOCK: 없음, LOW: 부족, NORMAL: 정상, OVERSTOCK: 과잉)", example = "OVERSTOCK")
        StockStatus status
) {

    public static WarehouseStockResponse of(Stock stock, long safetyQuantity) {
        return new WarehouseStockResponse(
                stock.getId(),
                stock.getWarehouse().getId(),
                stock.getWarehouse().getName(),
                stock.getWarehouse().getType(),
                stock.getCurrentQuantity(),
                safetyQuantity,
                StockStatus.of(stock.getCurrentQuantity(), safetyQuantity));
    }
}
