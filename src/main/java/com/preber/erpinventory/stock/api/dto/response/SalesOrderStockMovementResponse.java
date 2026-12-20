package com.preber.erpinventory.stock.api.dto.response;

import com.preber.erpinventory.stock.domain.model.StockMovement;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "판매 주문 라인별 재고 변화")
public record SalesOrderStockMovementResponse(
        @Schema(description = "주문 라인 번호", example = "1")
        int lineNumber,

        @Schema(description = "부품 ID", example = "214")
        Long itemId,

        @Schema(description = "부호가 있는 증감 수량 (출고는 음수, 입고는 양수)", example = "-20")
        long deltaQuantity,

        @Schema(description = "반영 전 현재고", example = "120")
        long previousQuantity,

        @Schema(description = "반영 후 현재고", example = "100")
        long newQuantity
) {

    public static SalesOrderStockMovementResponse from(StockMovement movement) {
        return new SalesOrderStockMovementResponse(
                movement.getReferenceLineNumber(),
                movement.getStock().getItemId(),
                movement.getDeltaQuantity(),
                movement.getPreviousQuantity(),
                movement.getNewQuantity());
    }
}
