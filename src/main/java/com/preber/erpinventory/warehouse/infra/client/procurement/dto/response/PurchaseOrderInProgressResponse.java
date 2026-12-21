package com.preber.erpinventory.warehouse.infra.client.procurement.dto.response;

/**
 * 창고의 진행 중(DRAFT, CONFIRMED) 구매 주문 존재 여부.
 * 응답에서 inProgress가 빠졌을 때 false로 읽히지 않도록 Boolean으로 받는다.
 */
public record PurchaseOrderInProgressResponse(Long warehouseId, Boolean inProgress) {
}
