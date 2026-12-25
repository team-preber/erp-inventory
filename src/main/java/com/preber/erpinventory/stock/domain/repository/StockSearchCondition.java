package com.preber.erpinventory.stock.domain.repository;

import java.util.List;

/**
 * 재고 목록 검색 조건.
 */
public record StockSearchCondition(Long scopeWarehouseId, List<Long> warehouseIds, String keyword,
                                   StockStatusFilter status) {

    // 모든 본사 사용자에게 결과가 같은, 필터 없는 전사 조회인지 확인한다.
    public boolean isUnfilteredCompanyWide() {
        return scopeWarehouseId == null && (warehouseIds == null || warehouseIds.isEmpty())
                && keyword == null && status == null;
    }
}
