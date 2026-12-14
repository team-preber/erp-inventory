package com.preber.erpinventory.stock.domain.repository;

import com.preber.erpinventory.stock.domain.model.StockMovementResponseType;
import com.preber.erpinventory.warehouse.domain.model.WarehouseType;
import java.time.Instant;
import java.util.Collection;
import java.util.Set;

/**
 * 재고 이력 검색 조건. null인 조건은 적용하지 않는다. 비활성 창고와 부품의 이력도 찾는다.
 *
 * @param scopeWarehouseId 권한 범위. 지점 사용자는 소속 창고 ID, 본사 사용자는 null(전사)
 * @param itemIds          이 부품들의 이력만 찾는다(검색어에 맞는 부품). 빈 목록은 넘기지 않는다
 * @param movementTypes    화면 유형 중 하나라도 맞으면 찾는다. OUTBOUND는 현장 출고(FIELD_OUTBOUND)를 포함한다
 * @param createdFrom      기록 시각 하한 (포함)
 * @param createdTo        기록 시각 상한 (미포함)
 */
public record StockMovementSearchCondition(
        Long scopeWarehouseId,
        Collection<Long> itemIds,
        Long itemId,
        Long warehouseId,
        WarehouseType warehouseType,
        Set<StockMovementResponseType> movementTypes,
        Instant createdFrom,
        Instant createdTo
) {

    public StockMovementSearchCondition withCreatedPeriod(Instant from, Instant to) {
        return new StockMovementSearchCondition(
                scopeWarehouseId, itemIds, itemId, warehouseId, warehouseType, movementTypes, from, to);
    }
}
