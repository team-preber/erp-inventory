package com.preber.erpinventory.stock.domain.repository;

import com.querydsl.core.annotations.QueryProjection;
import java.time.Instant;

public record StockSummaryQueryDto(Long id, Long itemId, String itemSku, String itemName, Long warehouseId,
                                String warehouseName, long currentQuantity, long safetyQuantity,
                                Instant lastAdjustedAt) {

    @QueryProjection
    public StockSummaryQueryDto {
    }
}
