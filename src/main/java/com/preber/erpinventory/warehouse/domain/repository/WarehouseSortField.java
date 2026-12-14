package com.preber.erpinventory.warehouse.domain.repository;

import com.preber.erpcommon.web.request.SortField;
import lombok.RequiredArgsConstructor;

/**
 * 창고 목록 검색의 정렬 허용 필드. sort 파라미터에 쓰는 정렬 키만 정하고, 정렬식은 WarehouseRepositoryImpl이 QueryDSL로 만든다.
 * 필드를 추가하면 WarehouseRepositoryImpl의 switch에 정렬식을 추가해야 컴파일된다.
 */
@RequiredArgsConstructor
public enum WarehouseSortField implements SortField {
    CODE("code"),
    NAME("name"),
    ACTIVE("active");

    private final String sortKey;

    @Override
    public String sortKey() {
        return sortKey;
    }
}
