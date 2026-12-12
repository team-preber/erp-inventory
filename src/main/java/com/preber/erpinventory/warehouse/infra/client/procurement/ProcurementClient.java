package com.preber.erpinventory.warehouse.infra.client.procurement;

import com.preber.erpinventory.warehouse.infra.client.procurement.dto.response.ProcurementResponse;
import com.preber.erpinventory.warehouse.infra.client.procurement.dto.response.PurchaseOrderInProgressResponse;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

@FeignClient(name = "erp-procurement", url = "${erp.clients.procurement.url}", path = "/internal/v1/purchase-orders")
public interface ProcurementClient {

    @GetMapping("/in-progress")
    ProcurementResponse<PurchaseOrderInProgressResponse> getInProgress(@RequestParam("warehouseId") Long warehouseId);
}
