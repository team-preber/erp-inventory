package com.preber.erpinventory.stock.domain.repository;

import com.preber.erpcommon.web.request.SortField;
import lombok.RequiredArgsConstructor;

/**
 * 재고 목록의 정렬 허용 필드.
 * 부품 정보와 재고 상태를 포함하여 정렬한다.
 */
@RequiredArgsConstructor
public enum StockSortField implements SortField {
    ITEM_SKU("itemSku"),
    ITEM_NAME("itemName"),
    WAREHOUSE_NAME("warehouseName"),
    CURRENT_QUANTITY("currentQuantity"),
    SAFETY_QUANTITY("safetyQuantity"),
    STATUS("status"),
    LAST_ADJUSTED_AT("lastAdjustedAt"),
    SHORTAGE_PRIORITY("shortagePriority");

    private final String sortKey;

    @Override
    public String sortKey() {
        return sortKey;
    }
}
