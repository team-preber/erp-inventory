package com.preber.erpinventory.stock.api.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "창고 부품 현재고 (서비스 간 조회)")
public record StockQuantityInternalResponse(
        @Schema(description = "부품 ID", example = "214")
        Long itemId,

        @Schema(description = "현재고. 재고 행이 없으면 0", example = "12")
        long currentQuantity
) {

    // 재고 행이 없는 부품도 0으로 응답하므로 Stock 대신 부품 ID와 수량으로 만든다.
    public static StockQuantityInternalResponse of(Long itemId, long currentQuantity) {
        return new StockQuantityInternalResponse(itemId, currentQuantity);
    }
}
