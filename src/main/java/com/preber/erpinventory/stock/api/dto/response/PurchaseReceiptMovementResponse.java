package com.preber.erpinventory.stock.api.dto.response;

import com.preber.erpinventory.stock.domain.model.StockMovement;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "구매 주문 입고 라인별 재고 변화")
public record PurchaseReceiptMovementResponse(
        @Schema(description = "주문 라인 번호", example = "1")
        int lineNumber,

        @Schema(description = "부품 ID", example = "214")
        Long itemId,

        @Schema(description = "증가 수량", example = "200")
        long deltaQuantity,

        @Schema(description = "반영 전 현재고", example = "12")
        long previousQuantity,

        @Schema(description = "반영 후 현재고", example = "212")
        long newQuantity
) {

    public static PurchaseReceiptMovementResponse from(StockMovement movement) {
        return new PurchaseReceiptMovementResponse(
                movement.getReferenceLineNumber(),
                movement.getStock().getItemId(),
                movement.getDeltaQuantity(),
                movement.getPreviousQuantity(),
                movement.getNewQuantity());
    }
}
