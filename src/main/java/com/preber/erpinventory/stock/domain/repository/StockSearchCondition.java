package com.preber.erpinventory.stock.domain.repository;

import java.util.List;

public record StockSearchCondition(Long scopeWarehouseId, List<Long> warehouseIds, String keyword,
                                   StockStatusFilter status) {
}
