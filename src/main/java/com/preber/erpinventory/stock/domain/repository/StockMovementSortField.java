package com.preber.erpinventory.stock.domain.repository;

import com.preber.erpcommon.web.request.SortField;
import lombok.RequiredArgsConstructor;

/**
 * 재고 이력 목록의 정렬 허용 필드. 정렬식은 StockMovementRepositoryImpl이 QueryDSL로 만든다.
 * 필드를 추가하면 StockMovementRepositoryImpl의 switch에 정렬식을 추가해야 컴파일된다.
 */
@RequiredArgsConstructor
public enum StockMovementSortField implements SortField {
    CREATED_AT("createdAt"),
    ITEM_NAME("itemName"),
    WAREHOUSE_NAME("warehouseName"),
    MOVEMENT_TYPE("movementType"),
    DELTA_QUANTITY("deltaQuantity");

    private final String sortKey;

    @Override
    public String sortKey() {
        return sortKey;
    }
}
