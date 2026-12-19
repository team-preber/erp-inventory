package com.preber.erpinventory.stock.domain.repository;

import com.preber.erpcommon.web.request.SortField;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
public enum StockItemOptionSortField implements SortField {
    STOCK_RATIO("stockRatio");

    private final String sortKey;

    @Override
    public String sortKey() {
        return sortKey;
    }
}
