package com.preber.erpinventory.stock.api.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.preber.erpinventory.stock.domain.model.StockInputMethod;
import com.preber.erpinventory.stock.domain.model.StockMovement;
import com.preber.erpinventory.stock.infra.client.item.dto.response.ItemResponse;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 현장 출고 품목 결과. 금액 조회 권한이 없으면(BRANCH_STAFF) 단가와 금액을 생략한다.
 */
public record FieldOutboundLineResponse(
        @Schema(description = "재고 이력 ID", example = "502")
        Long movementId,

        @Schema(description = "재고 ID", example = "1001")
        Long stockId,

        @Schema(description = "부품 ID (Item 서비스)", example = "214")
        Long itemId,

        @Schema(description = "부품 코드", example = "BRK-PAD-FR-001")
        String itemSku,

        @Schema(description = "부품명 (Item에서 부품을 찾지 못하면 null)", example = "브레이크 패드 (전륜)", nullable = true)
        String itemName,

        @Schema(description = "부품 단위 (Item에서 부품을 찾지 못하면 null)", example = "SET", nullable = true)
        String unit,

        @Schema(description = "등록 방식 (BARCODE_SCAN, MANUAL)", example = "BARCODE_SCAN")
        StockInputMethod inputMethod,

        @Schema(description = "출고 수량", example = "2")
        long quantity,

        @Schema(description = "출고 전 현재고", example = "12")
        long previousQuantity,

        @Schema(description = "출고 후 현재고", example = "10")
        long newQuantity,

        @Schema(description = "부품 안전재고 (Item에서 부품을 찾지 못하면 null)", example = "5", nullable = true)
        Long safetyQuantity,

        @Schema(description = "출고 시점 단가 (원). BRANCH_STAFF이면 생략",
                example = "38500", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
        @JsonInclude(JsonInclude.Include.NON_NULL)
        Long unitPrice,

        @Schema(description = "품목 금액 (원, 수량 x 단가). BRANCH_STAFF이면 생략",
                example = "77000", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
        @JsonInclude(JsonInclude.Include.NON_NULL)
        Long lineAmount
) {

    // item이 null이면 재응답 시 Item에서 찾지 못한 부품이다. 금액은 원장에 저장한 단가로 계산한다.
    public static FieldOutboundLineResponse of(StockMovement movement, ItemResponse item, boolean amountVisible) {
        long quantity = Math.abs(movement.getDeltaQuantity());
        Long unitPrice = amountVisible ? movement.getUnitPrice() : null;
        Long lineAmount = unitPrice == null ? null : quantity * unitPrice;
        return new FieldOutboundLineResponse(
                movement.getId(),
                movement.getStock().getId(),
                movement.getStock().getItemId(),
                movement.getStock().getItemSku(),
                item == null ? null : item.name(),
                item == null ? null : item.unit(),
                movement.getInputMethod(),
                quantity,
                movement.getPreviousQuantity(),
                movement.getNewQuantity(),
                item == null ? null : item.safetyQuantity(),
                unitPrice,
                lineAmount);
    }
}
