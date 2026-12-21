package com.preber.erpinventory.stock.domain.repository;

import com.querydsl.core.annotations.QueryProjection;

public record StockOverviewQueryDto(long totalSkuCount, long lowStockCount, long outOfStockCount) {

    @QueryProjection
    public StockOverviewQueryDto {
    }
}
