package com.preber.erpinventory.stock.domain.repository;

import com.preber.erpcommon.web.request.SortSpec;
import com.preber.erpinventory.stock.domain.model.StockMovement;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface StockMovementRepositoryCustom {

    // pageable의 정렬은 쓰지 않고 sort로 정렬한다. 재고와 창고를 함께 가져온다.
    // 부품명 정렬은 DB에 부품명이 없으므로 itemNameOrder(부품 ID별 부품명 순위)로 정렬한다.
    Page<StockMovement> search(StockMovementSearchCondition condition, SortSpec<StockMovementSortField> sort,
                               Map<Long, Integer> itemNameOrder, Pageable pageable);

    long countMatching(StockMovementSearchCondition condition);

    // 부품의 최근 이력을 기록 시각, ID 내림차순으로 limit건 가져온다. 비활성 창고의 이력도 포함한다.
    List<StockMovement> findRecentOfItem(Long itemId, Long scopeWarehouseId, int limit);

    // 창고의 현장 출고 이력을 작업 번호별로 집계한다. 기간은 from 이상, to 미만이다.
    List<FieldOutboundWorkOrderQueryDto> summarizeFieldOutboundWorkOrders(Long warehouseId, Instant from, Instant to);

    // 창고의 현장 출고 이력을 재고와 함께 기록 시각, ID 내림차순으로 limit건 가져온다. 기간은 from 이상, to 미만이다.
    List<StockMovement> findFieldOutbounds(Long warehouseId, Instant from, Instant to, int limit);

    // 창고의 현장 출고 수량을 부품별로 더한다. 기간은 from 이상, to 미만이며 이력이 없는 부품은 결과에 없다.
    List<ItemOutboundQuantityQueryDto> sumFieldOutboundQuantitiesByItem(Long warehouseId, Instant from, Instant to);
}
