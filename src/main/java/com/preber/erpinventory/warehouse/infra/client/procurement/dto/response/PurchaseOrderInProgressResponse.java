package com.preber.erpinventory.warehouse.infra.client.procurement.dto.response;

/** 창고의 진행 중(DRAFT, CONFIRMED) 구매 주문 존재 여부. */
public record PurchaseOrderInProgressResponse(Long warehouseId, boolean inProgress) {
}
