package com.preber.erpinventory.dashboard.infra.client.sales;

import com.preber.erpcommon.web.response.ErpResponse;
import com.preber.erpinventory.dashboard.infra.client.sales.dto.response.SalesOrderOverviewResponse;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * 발주 KPI 공개 API(SO-02)
 * SO-02는 허용 권한이 ALL이고, 목록의 기간, 상태 필터와 관계없이 지금 기준으로 센다.
 */
@FeignClient(name = "erp-sales",
        url = "${erp.clients.sales.url}",
        path = "/api/v1/sales-orders", fallbackFactory = SalesOrderOverviewClientFallbackFactory.class)
public interface SalesOrderOverviewClient {

    // 본사 역할은 요청 지점 조건(branchWarehouseId)을 보내지 않으면 전사 기준이다.
    @GetMapping("/overview")
    ErpResponse<SalesOrderOverviewResponse> getOverview();
}
