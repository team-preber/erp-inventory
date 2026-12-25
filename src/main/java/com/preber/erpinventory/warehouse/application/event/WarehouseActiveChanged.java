package com.preber.erpinventory.warehouse.application.event;

/** 창고의 활성 상태가 바뀌었음을 서비스 안에 알린다. */
public record WarehouseActiveChanged(Long warehouseId) {
}
