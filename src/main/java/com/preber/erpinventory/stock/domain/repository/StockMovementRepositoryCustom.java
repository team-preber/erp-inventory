package com.preber.erpinventory.stock.domain.repository;

import com.preber.erpcommon.web.request.SortSpec;
import com.preber.erpinventory.stock.domain.model.StockMovement;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface StockMovementRepositoryCustom {

    long countMatching(StockMovementSearchCondition condition);

    // pageable의 정렬은 쓰지 않고 sort로 정렬한다. 부품명은 부품 스냅샷에서 가져오고 keyword는 부품 코드나 부품명에 부분 일치한다.
    Page<StockMovementSummaryQueryDto> search(StockMovementSearchCondition condition, String keyword,
                                           SortSpec<StockMovementSortField> sort, Pageable pageable);

    long countMatching(StockMovementSearchCondition condition, String keyword);

    List<DailyMovementCountQueryDto> countByDays(StockMovementSearchCondition condition, String keyword,
                                                Collection<LocalDate> days);

    // 부품의 최근 이력을 기록 시각, ID 내림차순으로 limit건 가져온다. 비활성 창고의 이력도 포함한다.
    List<StockMovement> findRecentOfItem(Long itemId, Long scopeWarehouseId, int limit);

    // 창고의 현장 출고 이력을 작업 번호별로 집계한다. 기간은 from 이상, to 미만이다.
    List<FieldOutboundWorkOrderQueryDto> summarizeFieldOutboundWorkOrders(Long warehouseId, Instant from, Instant to);

    // 창고의 현장 출고 이력을 재고와 함께 기록 시각, ID 내림차순으로 limit건 가져온다. 기간은 from 이상, to 미만이다.
    List<StockMovement> findFieldOutbounds(Long warehouseId, Instant from, Instant to, int limit);

    // 창고의 현장 출고 수량을 부품별로 더한다. 기간은 from 이상, to 미만이며 이력이 없는 부품은 결과에 없다.
    List<ItemOutboundQuantityQueryDto> sumFieldOutboundQuantitiesByItem(Long warehouseId, Instant from, Instant to);
}
