package com.preber.erpinventory.stock.domain.repository;

import com.preber.erpcommon.web.request.SortSpec;
import com.preber.erpinventory.stock.domain.model.Stock;
import java.util.Collection;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface StockRepositoryCustom {

    Page<StockSummaryQueryDto> search(StockSearchCondition condition, SortSpec<StockSortField> sort, Pageable pageable);

    StockOverviewQueryDto aggregateActiveWarehouseStocks(Long scopeWarehouseId);

    // 활성 창고의 재고 행과 최근 조정 일시. scopeWarehouseId가 있으면 그 창고만, warehouseIds가 있으면 그중에서만 찾는다.
    // 지점 부족 재고 대시보드가 쓴다.
    List<StockQueryDto> findActiveWarehouseRows(Long scopeWarehouseId, Collection<Long> warehouseIds);

    // 부품의 활성 창고 재고 행을 창고와 함께 창고 ID 순서로 가져온다.
    List<Stock> findActiveWarehouseStocksOfItem(Long itemId, Long scopeWarehouseId);
}
