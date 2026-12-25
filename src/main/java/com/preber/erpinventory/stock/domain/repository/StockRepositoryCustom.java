package com.preber.erpinventory.stock.domain.repository;

import com.preber.erpcommon.web.request.SortSpec;
import com.preber.erpinventory.stock.domain.model.Stock;
import java.util.Collection;
import java.util.List;
import org.springframework.data.domain.Pageable;

public interface StockRepositoryCustom {

    List<StockSummaryQueryDto> search(StockSearchCondition condition, SortSpec<StockSortField> sort, Pageable pageable);

    long countMatching(StockSearchCondition condition);

    StockOverviewQueryDto aggregateActiveWarehouseStocks(Long scopeWarehouseId);

    // 활성 창고의 재고 행과 최근 조정 일시. scopeWarehouseId가 있으면 그 창고만, warehouseIds가 있으면 그중에서만 찾는다.
    // 지점 부족 재고 대시보드가 쓴다.
    List<StockQueryDto> findActiveWarehouseRows(Long scopeWarehouseId, Collection<Long> warehouseIds);

    // 활성 부품 스냅샷에 창고 재고를 붙여 재고 비율 순서로 한 페이지를 가져온다.
    List<StockItemOptionQueryDto> searchItemOptions(StockItemOptionCondition condition, boolean ascending,
                                                    Pageable pageable);

    // 부족 필터 전의 검색 일치 건수와 그중 부족 건수.
    StockItemOptionCountQueryDto countItemOptions(StockItemOptionCondition condition);

    // 부품의 활성 창고 재고 행을 창고와 함께 창고 ID 순서로 가져온다.
    List<Stock> findActiveWarehouseStocksOfItem(Long itemId, Long scopeWarehouseId);
}
