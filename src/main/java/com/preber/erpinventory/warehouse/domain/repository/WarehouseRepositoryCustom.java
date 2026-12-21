package com.preber.erpinventory.warehouse.domain.repository;

import com.preber.erpcommon.web.request.SortSpec;
import com.preber.erpinventory.warehouse.domain.model.Warehouse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface WarehouseRepositoryCustom {

    // pageable의 정렬은 쓰지 않고 sort로 정렬한다. 담당 공급 창고를 함께 가져온다.
    Page<Warehouse> search(WarehouseSearchCondition condition, SortSpec<WarehouseSortField> sort, Pageable pageable);
}
