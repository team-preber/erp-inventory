package com.preber.erpinventory.dashboard.infra.client.procurement;

import com.preber.erpcommon.web.response.ErpResponse;
import com.preber.erpinventory.dashboard.infra.client.procurement.dto.response.PurchaseOrderOverviewResponse;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * 구매 주문 KPI 공개 API(PO-02). 같은 값을 주는 내부 API를 두지 않고 공개 조회 API를 재사용한다
 * 창고용 ProcurementClient와 빈 이름이 겹치지 않게 contextId를 나눈다.
 */
@FeignClient(name = "erp-procurement",
        contextId = "dashboardPurchaseOrderClient",
        url = "${erp.clients.procurement.url}",
        path = "/api/v1/purchase-orders", fallbackFactory = PurchaseOrderOverviewClientFallbackFactory.class)
public interface PurchaseOrderOverviewClient {

    // 등록일과 관계없이 전체 기간으로 센다. 공급사, 창고 조건을 보내지 않으면 전사 기준이다.
    @GetMapping("/overview")
    ErpResponse<PurchaseOrderOverviewResponse> getOverview();
}
