package com.preber.erpinventory.stock.domain.repository;

import com.querydsl.core.annotations.QueryProjection;

public record StockItemOptionCountQueryDto(long matchedCount, long shortageCount) {

    @QueryProjection
    public StockItemOptionCountQueryDto {
    }
}
