package com.preber.erpinventory.stock.domain.repository;

import com.preber.erpinventory.stock.domain.model.Stock;
import java.util.Collection;
import java.util.List;

public interface StockRepositoryCustom {

    // 활성 창고의 재고 행과 최근 조정 일시. scopeWarehouseId가 있으면 그 창고만, warehouseIds가 있으면 그중에서만 찾는다.
    List<StockQueryDto> findActiveWarehouseRows(Long scopeWarehouseId, Collection<Long> warehouseIds);

    // 부품의 활성 창고 재고 행을 창고와 함께 창고 ID 순서로 가져온다.
    List<Stock> findActiveWarehouseStocksOfItem(Long itemId, Long scopeWarehouseId);

    // 범위 안(비활성 창고 포함) 재고 행의 부품 ID와 저장된 부품 코드. 중복 없이 반환한다.
    List<StockItemSkuQueryDto> findItemSkus(Long scopeWarehouseId);
}
