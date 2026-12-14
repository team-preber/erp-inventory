package com.preber.erpinventory.stock.application.access;

import com.preber.erpinventory.global.security.AuthenticatedUser;
import com.preber.erpinventory.warehouse.exception.WarehouseErrorCode;
import com.preber.erpinventory.warehouse.exception.WarehouseException;

/**
 * 재고와 재고 이력을 볼 수 있는 창고 범위. 본사 역할은 전사, 지점 역할은 소속 창고 하나다.
 * 소속 창고를 확인하지 못한 지점 사용자는 전사 조회로 대신하지 않고 404로 막는다.
 *
 * @param warehouseId 지점 사용자의 소속 창고 ID. 전사 범위면 null
 */
public record StockAccessScope(Long warehouseId) {

    public static StockAccessScope of(AuthenticatedUser user) {
        if (!user.branchUser()) {
            return new StockAccessScope(null);
        }
        if (user.warehouseId() == null) {
            throw new WarehouseException(WarehouseErrorCode.BRANCH_WAREHOUSE_NOT_FOUND);
        }
            return new StockAccessScope(user.warehouseId());
    }

    public boolean isCompanyWide() {
        return warehouseId == null;
    }

    public boolean canAccess(Long targetWarehouseId) {
        return isCompanyWide() || warehouseId.equals(targetWarehouseId);
    }

    // 범위 밖 창고를 명시해 조회하면 존재 여부를 드러내지 않도록 창고 없음(404)으로 응답한다.
    public void validateAccess(Long targetWarehouseId) {
        if (!canAccess(targetWarehouseId)) {
            throw new WarehouseException(WarehouseErrorCode.WAREHOUSE_NOT_FOUND);
        }
    }
}
