package com.preber.erpinventory.stock.domain.repository;

import com.querydsl.core.annotations.QueryProjection;

public record StockItemOptionQueryDto(Long itemId, Long categoryId, boolean stocked, long currentQuantity,
                                      long safetyQuantity) {

    @QueryProjection
    public StockItemOptionQueryDto {
    }
}
