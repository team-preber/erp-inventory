package com.preber.erpinventory.dashboard.infra.client.procurement.dto.response;

/** PO-02 응답 중 대시보드가 쓰는 값. 공개 API가 바뀌어 값이 빠지면 0으로 읽지 않도록 래퍼 타입으로 받는다. */
public record PurchaseOrderOverviewResponse(
        Long draftCount,
        Long confirmedCount,
        Long overdueCount
) {

    public boolean hasAllCounts() {
        return draftCount != null && confirmedCount != null && overdueCount != null;
    }
}
