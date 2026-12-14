package com.preber.erpinventory.stock.api.dto.response;

import com.preber.erpinventory.stock.domain.model.Stock;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "부품, 창고 현재고")
public record CurrentStockResponse(
        @Schema(description = "현재고 (예약 재고 포함, 재고 행이 없으면 0)", example = "195")
        long currentQuantity,

        @Schema(description = "재고 버전 (재고 조정 요청에 그대로 보낸다, 재고 행이 없으면 null)", example = "3", nullable = true)
        Long version
) {

    private static final CurrentStockResponse NO_STOCK = new CurrentStockResponse(0, null);

    public static CurrentStockResponse from(Stock stock) {
        return new CurrentStockResponse(stock.getCurrentQuantity(), stock.getVersion());
    }

    public static CurrentStockResponse noStock() {
        return NO_STOCK;
    }
}
